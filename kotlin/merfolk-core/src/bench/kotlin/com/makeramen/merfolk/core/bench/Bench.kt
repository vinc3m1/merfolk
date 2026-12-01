package com.makeramen.merfolk.core.bench

import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.LayoutPolicy
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.TestTextMeasurer
import com.makeramen.merfolk.core.Viewport
import com.makeramen.merfolk.core.WidthClass
import java.io.File
import kotlin.system.exitProcess

// The core's benchmark (docs/research/2026-11-22-performance.md): the Kotlin twin of
// swift/Bench/main.swift. Times parse, the as-authored scene and the adaptive scene at a phone width
// (390 points) for every source.mmd under the Mermaid oracle corpora (conformance/fixtures/mermaid-*),
// with the test measurer, so the numbers are the core's own and the same work in both languages.
//
//   ./gradlew :merfolk-core:bench -Pbench.args="time <out.tsv or -> [rounds] [warmups]"
//   ./gradlew :merfolk-core:bench -Pbench.args="cold"
//   ./gradlew :merfolk-core:bench -Pbench.args="memory [count] [files...]"
//   ./gradlew :merfolk-core:perfGate [-Pperf.update]    (Gate.kt)
//   ./gradlew :merfolk-core:bench -Pbench.args="budget <bundle.tsv> <out.tsv or -> [rounds]"   (Budget.kt)
//   ./gradlew :merfolk-core:bench -Pbench.args="clocks"                                      (Budget.kt)
//
// Any other mode is refused with this usage, so a forgotten mode word cannot shift the arguments.
//
// Each round runs every fixture once, in corpus order; the warm-up rounds are not timed (the JIT).
// The TSV holds each fixture's median per stage, in microseconds. Not a test and never published.

internal object Bench {
    private const val USAGE = "usage: -Pbench.args=\"time <out.tsv or -> [rounds] [warmups]\"\n" +
        "       -Pbench.args=\"cold\"\n" +
        "       -Pbench.args=\"memory [count] [files...]\"\n" +
        "       -Pbench.args=\"gate <baseline dir> [update] [rounds] [warmups]\" (or ./gradlew :merfolk-core:perfGate)\n" +
        "       -Pbench.args=\"budget <bundle.tsv> <out.tsv or -> [rounds]\"\n" +
        "       -Pbench.args=\"clocks\""

    private class Case(val family: String, val name: String, val source: String)

    private val merfolk = Merfolk()
    private val measurer = TestTextMeasurer()
    private val phone = Viewport(WidthClass.of(390.0))

    @JvmStatic
    fun main(args: Array<String>) {
        // The render-limits probe needs no conformance directory: it reads a bundle (Budget.kt).
        when (args.getOrNull(0)) {
            "budget" -> {
                val bundle = args.getOrNull(1)?.let(::File) ?: run {
                    System.err.println(USAGE)
                    exitProcess(2)
                }
                val out = args.getOrNull(2)?.takeIf { it != "-" }?.let(::File)
                val platform = System.getProperty("merfolk.platform") ?: "${System.getProperty("java.vm.name")} ${System.getProperty("java.version")} ${System.getProperty("os.arch")}"
                Budget.run(bundle, out, args.getOrNull(3)?.toInt() ?: 3, platform)
                return
            }
            "clocks" -> {
                Budget.clocks()
                return
            }
        }
        val dir = File(System.getProperty("merfolk.conformanceDir") ?: run {
            System.err.println("merfolk.conformanceDir is not set")
            exitProcess(2)
        }).resolve("fixtures")
        when (args.getOrNull(0) ?: "time") {
            "time" -> {}
            "memory" -> {
                memory(dir, args.getOrNull(1)?.toInt() ?: 10, args.drop(2))
                return
            }
            "cold" -> {
                cold(dir)
                return
            }
            "gate" -> {
                val baseline = args.getOrNull(1)?.let(::File) ?: run {
                    System.err.println(USAGE)
                    exitProcess(2)
                }
                val update = args.getOrNull(2) == "update"
                val rest = args.drop(if (update) 3 else 2)
                exitProcess(Gate.run(dir, baseline, update, rest.getOrNull(0)?.toInt() ?: 5, rest.getOrNull(1)?.toInt() ?: 5))
            }
            else -> {
                System.err.println(USAGE)
                exitProcess(2)
            }
        }
        val out = args.getOrNull(1)?.takeIf { it != "-" }?.let(::File)
        val rounds = args.getOrNull(2)?.toInt() ?: 9
        val warmups = args.getOrNull(3)?.toInt() ?: 5
        val cases = cases(dir)
        val stages = 3
        val times = Array(cases.size) { Array(stages) { LongArray(rounds) } }
        for (round in -warmups until rounds) {
            for ((i, c) in cases.withIndex()) {
                val t0 = System.nanoTime()
                val parsed = merfolk.parse(c.source)
                val t1 = System.nanoTime()
                val model = parsed.model
                var t2 = t1
                var t3 = t1
                if (model != null) {
                    sink += merfolk.scene(model, measurer).scene?.ops?.size ?: 0
                    t2 = System.nanoTime()
                    sink += merfolk.scene(model, measurer, viewport = phone, policy = LayoutPolicy.ADAPTIVE).scene?.ops?.size ?: 0
                    t3 = System.nanoTime()
                }
                if (round >= 0) {
                    times[i][0][round] = t1 - t0
                    times[i][1][round] = t2 - t1
                    times[i][2][round] = t3 - t2
                }
            }
        }
        val medians = Array(cases.size) { i -> DoubleArray(stages) { s -> median(times[i][s]) } }
        report(cases, medians)
        if (out != null) {
            out.parentFile?.mkdirs()
            out.bufferedWriter().use { w ->
                w.write("fixture\tparse_us\tscene_us\tadaptive_us\n")
                for ((i, c) in cases.withIndex()) {
                    w.write("${c.family}/${c.name}\t${"%.2f".format(medians[i][0])}\t${"%.2f".format(medians[i][1])}\t${"%.2f".format(medians[i][2])}\n")
                }
            }
        }
        if (sink == -1L) println(sink)
    }

    @Volatile
    private var sink = 0L

    private fun cases(dir: File): List<Case> {
        val result = ArrayList<Case>()
        val families = dir.listFiles { f -> f.isDirectory && f.name.startsWith("mermaid-") }.orEmpty().sortedBy { it.name }
        for (family in families) {
            for (fixture in family.listFiles { f -> f.isDirectory }.orEmpty().sortedBy { it.name }) {
                val source = fixture.resolve("source.mmd")
                if (source.isFile) result.add(Case(family.name.removePrefix("mermaid-"), fixture.name, source.readText(Charsets.UTF_8)))
            }
        }
        return result
    }

    /** The median of [values], in microseconds. */
    private fun median(values: LongArray): Double {
        val sorted = values.sorted()
        return sorted[sorted.size / 2] / 1000.0
    }

    private fun quantile(values: List<Double>, q: Double): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        return sorted[minOf(sorted.size - 1, (q * sorted.size).toInt())]
    }

    private fun report(cases: List<Case>, medians: Array<DoubleArray>) {
        println("family        n   parse med/p90/sum us        scene med/p90/sum us        adaptive med/p90/sum us")
        val byFamily = cases.indices.groupBy { cases[it].family }
        val rows = byFamily.keys.sorted().map { it to byFamily.getValue(it) } + listOf("ALL" to cases.indices.toList())
        for ((family, indices) in rows) {
            val cols = (0 until 3).joinToString("   ") { s ->
                val v = indices.map { medians[it][s] }
                "%7.1f %7.1f %9.0f".format(quantile(v, 0.5), quantile(v, 0.9), v.sum())
            }
            println("%-12s %4d   %s".format(family, indices.size, cols))
        }
        println("slowest (scene + adaptive):")
        cases.indices.sortedByDescending { medians[it][1] + medians[it][2] }.take(8).forEach {
            println("  %-40s parse %8.1f  scene %8.1f  adaptive %8.1f".format("${cases[it].family}/${cases[it].name}", medians[it][0], medians[it][1], medians[it][2]))
        }
    }

    // One-time costs: in a fresh process, the first scene of each family's first corpus source that
    // has a model, then the same again. Run it once per process.
    private fun cold(dir: File) {
        val seen = HashSet<String>()
        val picks = cases(dir).filter { c -> c.family !in seen && merfolk.parse(c.source).model != null && seen.add(c.family) }
        println("family        first scene us   second scene us")
        for (c in picks) {
            val model = merfolk.parse(c.source).model ?: continue
            val t0 = System.nanoTime()
            sink += merfolk.scene(model, measurer).scene?.ops?.size ?: 0
            val t1 = System.nanoTime()
            sink += merfolk.scene(model, measurer).scene?.ops?.size ?: 0
            val t2 = System.nanoTime()
            println("%-12s %14.1f %17.1f".format(c.family, (t1 - t0) / 1000.0, (t2 - t1) / 1000.0))
        }
    }

    // Scene size: the [count] largest scenes by op count, with their retained heap per copy.
    private fun memory(dir: File, count: Int, files: List<String> = emptyList()) {
        val cases = if (files.isEmpty()) cases(dir) else files.map { Case("file", File(it).name, File(it).readText(Charsets.UTF_8)) }
        val sized = cases.mapNotNull { c ->
            val model = merfolk.parse(c.source).model ?: return@mapNotNull null
            val scene = merfolk.scene(model, measurer).scene ?: return@mapNotNull null
            Triple(c, scene, opCount(scene))
        }.sortedByDescending { it.third }.take(count)
        println("fixture                                   ops   elements  retained bytes per scene (as authored)")
        for ((c, _, ops) in sized) {
            val model = merfolk.parse(c.source).model ?: continue
            val copies = 50
            val held = arrayOfNulls<Scene>(copies)
            val before = usedHeap()
            for (k in 0 until copies) held[k] = merfolk.scene(model, measurer).scene
            val after = usedHeap()
            val elements = held[0]?.elements?.size ?: 0
            println("%-40s %6d %8d   %10d".format("${c.family}/${c.name}", ops, elements, (after - before) / copies))
            held.fill(null)
        }
    }

    private fun usedHeap(): Long {
        val rt = Runtime.getRuntime()
        repeat(4) {
            System.gc()
            Thread.sleep(30)
        }
        return rt.totalMemory() - rt.freeMemory()
    }

    /** The scene caches' weight (SceneCache.weight in merfolk-android and MerfolkUIKit): draw ops, path commands, text lines and elements. */
    fun opCount(scene: Scene): Int {
        var n = scene.elements.size
        val stack = ArrayList<List<DrawOp>>()
        stack.add(scene.ops)
        scene.stickyHeader?.let { stack.add(it.ops) }
        scene.stickyColumn?.let {
            stack.add(it.ops)
            stack.add(it.corner)
        }
        while (stack.isNotEmpty()) {
            for (op in stack.removeAt(stack.size - 1)) {
                n++
                when (op) {
                    is DrawOp.Group -> stack.add(op.ops)
                    is DrawOp.Path -> n += op.commands.size
                    is DrawOp.Text -> n += op.lines.size
                    else -> {}
                }
            }
        }
        return n
    }
}
