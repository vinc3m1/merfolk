package com.makeramen.merfolk.core.layout.pele

import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.conformance.Json
import com.makeramen.merfolk.core.conformance.JsonArray
import com.makeramen.merfolk.core.conformance.JsonBool
import com.makeramen.merfolk.core.conformance.JsonNumber
import com.makeramen.merfolk.core.conformance.JsonObject
import com.makeramen.merfolk.core.conformance.JsonString
import com.makeramen.merfolk.core.conformance.JsonValue
import java.io.File
import kotlin.math.max

// The differential runner for the Pele port (native architecture doc, section 6.5): the JVM twin of
// tools/layout-bakeoff/run_pele.ts. It reads the bake-off's graph JSON, builds CNode/CEdge exactly as
// that runner does, lays out with PeleLayout, and writes the same result JSON, so
// tools/layout-bakeoff/compare.mjs and metrics.ts read both alike. Test code, never published.
//
// Usage (see tools/layout-bakeoff/README.md):
//   ./gradlew :merfolk-core:peleDiff -Ppele.args="<outDir> <reps> <input.json or directory>..."
// Each input runs reps + 1 times; the first is not timed. `ms` lists the timed runs.

private const val NODE_SEP = 50.0
private const val RANK_SEP = 50.0
private const val PAD = 20.0 // group padding on every side

// Optional fields, as run_pele.ts reads them (variants.mjs writes them): an edge
// [s, d, labelW, labelH, minlen]; a node's `dir`; the graph's `style`, "tracks" or "straight";
// and (components.mjs) the graph's `apart` and `wrap`, [width, gap], for wrapComponents.
private class Input(
    val name: String,
    val dir: String,
    val style: String?,
    val w: DoubleArray,
    val h: DoubleArray,
    val parent: IntArray,
    val group: BooleanArray,
    val nodeDir: Array<String?>,
    val ends: IntArray,
    val label: DoubleArray,
    val minlen: IntArray,
    val apart: Boolean,
    val wrap: DoubleArray?,
)

private fun num(v: JsonValue?): Double = (v as JsonNumber).token.toDouble()

private fun read(file: File): Input {
    val g = Json.parse(file.readText()) as JsonObject
    val nodes = (g.members["nodes"] as JsonArray).items
    val edges = (g.members["edges"] as JsonArray).items
    val w = DoubleArray(nodes.size)
    val h = DoubleArray(nodes.size)
    val parent = IntArray(nodes.size)
    val group = BooleanArray(nodes.size)
    val nodeDir = arrayOfNulls<String>(nodes.size)
    for (i in nodes.indices) {
        val n = nodes[i] as JsonObject
        w[i] = num(n.members["w"])
        h[i] = num(n.members["h"])
        parent[i] = num(n.members["parent"]).toInt()
        group[i] = (n.members["group"] as JsonBool).value
        nodeDir[i] = (n.members["dir"] as? JsonString)?.value
    }
    val ends = IntArray(edges.size * 2)
    val label = DoubleArray(edges.size * 2)
    val minlen = IntArray(edges.size) { 1 }
    for (k in edges.indices) {
        val item = (edges[k] as JsonArray).items
        ends[2 * k] = num(item[0]).toInt()
        ends[2 * k + 1] = num(item[1]).toInt()
        if (item.size > 2) label[2 * k] = num(item[2])
        if (item.size > 3) label[2 * k + 1] = num(item[3])
        if (item.size > 4) minlen[k] = num(item[4]).toInt()
    }
    val name = (g.members["name"] as JsonString).value
    val dir = (g.members["dir"] as? JsonString)?.value ?: "TB"
    val style = (g.members["style"] as? JsonString)?.value
    val apart = (g.members["apart"] as? JsonBool)?.value ?: false
    val wrap = (g.members["wrap"] as? JsonArray)?.let { doubleArrayOf(num(it.items[0]), num(it.items[1])) }
    return Input(name, dir, style, w, h, parent, group, nodeDir, ends, label, minlen, apart, wrap)
}

private fun build(g: Input): Pair<List<CNode>, List<CEdge>> {
    val sideways = g.dir == "LR" || g.dir == "RL"
    val nodes = ArrayList<CNode>(g.w.size)
    for (i in g.w.indices) {
        val c = cnode(g.w[i], g.h[i], g.parent[i])
        c.seq = i.toDouble()
        val nd = g.nodeDir[i]
        if (nd != null) c.dir = direction(nd)
        if (g.group[i]) {
            c.isGroup = true
            c.padX = PAD
            c.padTop = PAD
            c.padBottom = PAD
            c.span = Double.POSITIVE_INFINITY
        } else {
            c.span = max(0.0, (if (sideways) g.h[i] else g.w[i]) - 24)
        }
        nodes.add(c)
    }
    val edges = ArrayList<CEdge>(g.ends.size / 2)
    for (k in 0 until g.ends.size / 2) edges.add(CEdge(g.ends[2 * k], g.ends[2 * k + 1], g.minlen[k], g.label[2 * k], g.label[2 * k + 1]))
    return Pair(nodes, edges)
}

/** A number as JSON.stringify would accept back: the shortest round-trip form, null if not finite. */
private fun StringBuilder.number(v: Double): StringBuilder {
    if (!v.isFinite()) return append("null")
    if (v == Math.rint(v) && kotlin.math.abs(v) < 1e15) return append(v.toLong())
    return append(v.toString())
}

private fun StringBuilder.string(s: String): StringBuilder {
    append('"')
    for (c in s) {
        when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c.code < 0x20 -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
    }
    return append('"')
}

/**
 * The drawn curve as tools/layout-bakeoff/common.ts `flattenPath` samples it: the path's numbers as
 * the SVG holds them ([written]), each C and Q cut into 8 pieces. Pairs of x, y.
 */
internal fun drawn(path: EdgePath): DoubleArray {
    val pieces = 8
    val pts = DoubleList()
    var atX = 0.0
    var atY = 0.0
    var a = 0
    for (op in path.ops) {
        if (op == PathOp.MOVE || op == PathOp.LINE) {
            atX = written(path.args[a])
            atY = written(path.args[a + 1])
            pts.add(atX)
            pts.add(atY)
            a += 2
            continue
        }
        if (op == PathOp.CUBIC) {
            val x1 = written(path.args[a])
            val y1 = written(path.args[a + 1])
            val x2 = written(path.args[a + 2])
            val y2 = written(path.args[a + 3])
            val x = written(path.args[a + 4])
            val y = written(path.args[a + 5])
            for (i in 1..pieces) {
                val t = i.toDouble() / pieces
                val u = 1 - t
                pts.add(u * u * u * atX + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * x)
                pts.add(u * u * u * atY + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * y)
            }
            atX = x
            atY = y
            a += 6
        } else {
            val x1 = written(path.args[a])
            val y1 = written(path.args[a + 1])
            val x = written(path.args[a + 2])
            val y = written(path.args[a + 3])
            for (i in 1..pieces) {
                val t = i.toDouble() / pieces
                val u = 1 - t
                pts.add(u * u * atX + 2 * u * t * x1 + t * t * x)
                pts.add(u * u * atY + 2 * u * t * y1 + t * t * y)
            }
            atX = x
            atY = y
            a += 4
        }
    }
    return pts.toArray()
}

/** The harness's options (common.ts `opts`, headRoom 7), with the graph's style. */
internal fun options(style: String?, apart: Boolean = false): LayeredOptions = LayeredOptions(
    nodeSep = NODE_SEP,
    edgeSep = 16.0,
    rankSep = RANK_SEP,
    portSep = 20.0,
    tracks = style == "tracks",
    straight = style == "straight",
    apart = apart,
    headRoom = 7.0,
)

/** The curve run_pele.ts draws a style with. */
/**
 * What `run_pele.ts` draws for a route of fewer than two points, which `routePath` is not written
 * for: a self-loop's empty route gives "MNaN,NaN"; one point gives "M" at it, or NaN with `linear`
 * (its end direction is 0/0 there). Both flatten to a single point.
 */
internal fun shortDrawn(route: DoubleArray, curve: String?): DoubleArray =
    if (route.size < 3 || curve == "linear") doubleArrayOf(Double.NaN, Double.NaN) else doubleArrayOf(written(route[0]), written(route[1]))

internal fun curve(style: String?): String? = if (style == "tracks") "step" else if (style == "straight") "linear" else null

private fun run(file: File, outDir: File, reps: Int) {
    val g = read(file)
    val out = StringBuilder()
    out.append("{\"engine\":\"pele-kotlin\",\"name\":").string(g.name)
    val ms = ArrayList<Double>()
    var nodes: List<CNode>? = null
    var edges: List<CEdge>? = null
    var result: CompoundResult? = null
    var wrapped: CompoundResult? = null
    var error: String? = null
    var spent = 0.0
    try {
        for (r in 0..reps) {
            val built = build(g)
            val t0 = System.nanoTime()
            val outcome = PeleLayout.layout(built.first, built.second, direction(g.dir), options(g.style, g.apart), Control())
            val wrap = g.wrap
            val w = if (wrap != null && outcome.result != null) wrapComponents(built.first, built.second, wrap[0], wrap[1]) else null
            val took = (System.nanoTime() - t0) / 1e6
            if (r == 0) {
                nodes = built.first
                edges = built.second
                result = outcome.result
                wrapped = w
                error = outcome.error
            } else {
                ms.add(took)
            }
            spent += took
            if (spent > 20000 && r >= 1) break
        }
    } catch (e: Exception) {
        error = e.toString() + " at " + e.stackTrace.take(4).joinToString(" < ")
    }
    val res = result
    out.append(",\"ok\":").append(res != null && error == null)
    out.append(",\"ms\":[")
    for (i in ms.indices) {
        if (i > 0) out.append(',')
        out.number(ms[i])
    }
    out.append(']')
    if (res != null && error == null) {
        out.append(",\"width\":").number(res.width).append(",\"height\":").number(res.height)
        if (g.wrap != null) {
            val wr = wrapped
            if (wr == null) out.append(",\"wrapped\":null") else out.append(",\"wrapped\":[").number(wr.width).append(',').number(wr.height).append(']')
        }
        out.append(",\"nodes\":[")
        for (i in nodes!!.indices) {
            val c = nodes[i]
            if (i > 0) out.append(',')
            out.append('[').number(c.x).append(',').number(c.y).append(',').number(c.w).append(',').number(c.h).append(']')
        }
        out.append("],\"edges\":[")
        for (i in edges!!.indices) {
            val r = edges[i].route
            if (i > 0) out.append(',')
            out.append("{\"pts\":[")
            var k = 0
            while (k < r.size) {
                if (k > 0) out.append(',')
                out.append('[').number(r[k]).append(',').number(r[k + 1]).append(']')
                k += 3
            }
            out.append("],\"drawn\":[")
            // A self-loop has no route: Pele draws it with `loopPath`, which is not ported.
            val drawn = if (r.size >= 6) drawn(routePath(r, curve(g.style), 0.0, 0.0)) else shortDrawn(r, curve(g.style))
            for (j in 0 until drawn.size / 2) {
                if (j > 0) out.append(',')
                out.append('[').number(drawn[2 * j]).append(',').number(drawn[2 * j + 1]).append(']')
            }
            out.append("],\"route\":[")
            for (j in r.indices) {
                if (j > 0) out.append(',')
                out.number(r[j])
            }
            out.append("],\"labelX\":").number(edges[i].labelX).append(",\"labelY\":").number(edges[i].labelY).append('}')
        }
        out.append(']')
    } else {
        out.append(",\"error\":").string(error ?: "no result")
    }
    out.append('}')
    File(outDir, g.name + ".json").writeText(out.toString())
}

internal object PeleDiff {
    @JvmStatic
    fun main(args: Array<String>) {
        if (args.size < 3) {
            System.err.println("usage: PeleDiff <outDir> <reps> <input.json or directory>...")
            System.exit(2)
        }
        val outDir = File(args[0])
        outDir.mkdirs()
        val reps = args[1].toInt()
        val files = ArrayList<File>()
        for (a in args.drop(2)) {
            val f = File(a)
            if (f.isDirectory) {
                files.addAll(f.listFiles { x -> x.name.endsWith(".json") }!!.sortedBy { it.name })
            } else {
                files.add(f)
            }
        }
        for (f in files) run(f, outDir, reps)
        println("pele-kotlin: ${files.size} inputs written to $outDir")
    }
}
