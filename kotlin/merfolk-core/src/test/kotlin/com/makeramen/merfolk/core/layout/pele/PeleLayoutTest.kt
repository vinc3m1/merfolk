package com.makeramen.merfolk.core.layout.pele

import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.Js
import com.makeramen.merfolk.core.LayoutValidation
import com.makeramen.merfolk.core.StableSort
import com.makeramen.merfolk.core.StopReason
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

// The Pele port: determinism, finite output, nesting, validation, work budget and cancellation, and
// the JavaScript helpers. Exactness against Pele itself is the differential test
// (tools/layout-bakeoff/README.md). The Swift twin's tests should run the same cases in this order.
class PeleLayoutTest {
    private val opt = LayeredOptions(nodeSep = 50.0, edgeSep = 16.0, rankSep = 50.0, portSep = 20.0, headRoom = 7.0)

    /** A random compound graph, like Pele's own fuzz test: up to 5 groups, 3 to 33 leaves, labels on 30%. */
    private class Graph(val nodes: List<CNode>, val edges: List<CEdge>, val dir: Dir)

    private fun randomGraph(random: Random): Graph {
        val groups = random.nextInt(6)
        val leaves = 3 + random.nextInt(31)
        val nodes = ArrayList<CNode>()
        val dirs = Dir.entries
        for (g in 0 until groups) {
            val c = cnode(0.0, 0.0, if (g > 0 && random.nextBoolean()) random.nextInt(g) else -1)
            c.isGroup = true
            c.padX = 20.0
            c.padTop = 30.0
            c.padBottom = 20.0
            c.span = Double.POSITIVE_INFINITY
            if (random.nextInt(3) == 0) c.dir = dirs[random.nextInt(4)]
            nodes.add(c)
        }
        for (i in 0 until leaves) {
            val c = cnode(40.0 + random.nextInt(120), 30.0 + random.nextInt(40), if (groups > 0 && random.nextBoolean()) random.nextInt(groups) else -1)
            c.span = c.w - 24
            nodes.add(c)
        }
        for (i in nodes.indices) nodes[i].seq = i.toDouble()
        val edges = ArrayList<CEdge>()
        val m = random.nextInt(2 * leaves + 1)
        for (k in 0 until m) {
            val a = groups + random.nextInt(leaves)
            val b = groups + random.nextInt(leaves)
            val labelled = random.nextInt(10) < 3
            edges.add(CEdge(a, b, 1 + random.nextInt(2), if (labelled) 40.0 else 0.0, if (labelled) 20.0 else 0.0))
        }
        return Graph(nodes, edges, dirs[random.nextInt(4)])
    }

    private fun lay(g: Graph, options: LayeredOptions = opt, control: Control = Control()): PeleOutcome =
        PeleLayout.layout(g.nodes, g.edges, g.dir, options, control)

    private fun geometry(g: Graph): List<Double> {
        val v = ArrayList<Double>()
        for (c in g.nodes) {
            v.add(c.x)
            v.add(c.y)
            v.add(c.w)
            v.add(c.h)
        }
        for (e in g.edges) {
            for (x in e.route) v.add(x)
            v.add(e.labelX)
            v.add(e.labelY)
        }
        return v
    }

    @Test
    fun theSameGraphGivesTheSameBitsEveryTime() {
        for (seed in 0 until 40) {
            val a = randomGraph(Random(seed))
            val b = randomGraph(Random(seed))
            assertNotNull(lay(a).result)
            assertNotNull(lay(b).result)
            val ga = geometry(a)
            val gb = geometry(b)
            assertEquals(ga.size, gb.size)
            for (i in ga.indices) assertEquals(ga[i].toBits(), gb[i].toBits(), "seed $seed, value $i")
        }
    }

    @Test
    fun randomCompoundGraphsKeepPelesInvariants() {
        for (seed in 0 until 300) {
            for (style in listOf(opt, LayeredOptions(50.0, 16.0, 50.0, 20.0, tracks = true), LayeredOptions(50.0, 16.0, 50.0, 20.0, straight = true))) {
                val g = randomGraph(Random(1000 + seed))
                val result = lay(g, style).result ?: fail("seed $seed: no layout")
                val where = "seed $seed, tracks ${style.tracks}, straight ${style.straight}"
                assertTrue(result.width.isFinite() && result.height.isFinite(), where)
                for (i in g.nodes.indices) {
                    val c = g.nodes[i]
                    assertTrue(c.x.isFinite() && c.y.isFinite() && c.w.isFinite() && c.h.isFinite(), "$where: node $i")
                    // Inside the bounds, and inside its parent.
                    assertTrue(c.x - c.w / 2 >= -0.01 && c.x + c.w / 2 <= result.width + 0.01, "$where: node $i out of bounds")
                    assertTrue(c.y - c.h / 2 >= -0.01 && c.y + c.h / 2 <= result.height + 0.01, "$where: node $i out of bounds")
                    val p = c.parent
                    if (p >= 0) {
                        val q = g.nodes[p]
                        assertTrue(c.x - c.w / 2 >= q.x - q.w / 2 - 0.01 && c.x + c.w / 2 <= q.x + q.w / 2 + 0.01, "$where: node $i outside $p")
                        assertTrue(c.y - c.h / 2 >= q.y - q.h / 2 - 0.01 && c.y + c.h / 2 <= q.y + q.h / 2 + 0.01, "$where: node $i outside $p")
                    }
                }
                // No two siblings overlap.
                for (i in g.nodes.indices) for (j in i + 1 until g.nodes.size) {
                    val a = g.nodes[i]
                    val b = g.nodes[j]
                    if (a.parent != b.parent) continue
                    val apart = abs(a.x - b.x) >= (a.w + b.w) / 2 - 0.01 || abs(a.y - b.y) >= (a.h + b.h) / 2 - 0.01
                    assertTrue(apart, "$where: siblings $i and $j overlap")
                }
                for (k in g.edges.indices) {
                    val e = g.edges[k]
                    for (x in e.route) assertTrue(x.isFinite(), "$where: edge $k")
                    if (e.src == e.dst) continue
                    assertTrue(e.route.size >= 6, "$where: edge $k has fewer than two points")
                    // Ends on the borders of their nodes.
                    assertTrue(onBorder(e.route[0], e.route[1], g.nodes[e.src]), "$where: edge $k does not start on its node")
                    assertTrue(onBorder(e.route[e.route.size - 3], e.route[e.route.size - 2], g.nodes[e.dst]), "$where: edge $k does not end on its node")
                }
            }
        }
    }

    private fun onBorder(x: Double, y: Double, c: CNode): Boolean {
        val dx = abs(x - c.x)
        val dy = abs(y - c.y)
        val tol = 0.5
        return (abs(dx - c.w / 2) <= tol && dy <= c.h / 2 + tol) || (abs(dy - c.h / 2) <= tol && dx <= c.w / 2 + tol)
    }

    @Test
    fun groupsThatContainEachOtherAreLiftedOut() {
        val a = cnode(0.0, 0.0, 1)
        a.isGroup = true
        val b = cnode(0.0, 0.0, 0)
        b.isGroup = true
        val x = cnode(60.0, 40.0, 0)
        val y = cnode(60.0, 40.0, 1)
        val nodes = listOf(a, b, x, y)
        // Validation rejects the cycle, as a bug (not too large); compoundLayout itself survives it, as upstream does.
        assertEquals("node 0: groups in a cycle", PeleLayout.validate(nodes, listOf(CEdge(2, 3)), opt))
        val result = compoundLayout(nodes, listOf(CEdge(2, 3)), Dir.TB, opt, Work(Control()))
        assertTrue(result.width.isFinite() && result.height.isFinite())
        for (c in nodes) assertTrue(c.x.isFinite() && c.y.isFinite())
    }

    @Test
    fun aLongGraphPastTheDummyCapStillFinishes() {
        // A chain of 400 nodes with an edge from the first to every one: about 80,000 bend points,
        // far past MAX_DUMMIES, so the longest edges are drawn as single curves.
        val nodes = ArrayList<CNode>()
        for (i in 0 until 400) nodes.add(cnode(80.0, 40.0).also { it.seq = i.toDouble() })
        val edges = ArrayList<CEdge>()
        for (i in 1 until 400) edges.add(CEdge(i - 1, i))
        for (i in 2 until 400) edges.add(CEdge(0, i))
        val outcome = PeleLayout.layout(nodes, edges, Dir.TB, opt, Control())
        val result = outcome.result ?: fail("no layout: ${outcome.error}")
        assertTrue(result.width.isFinite() && result.height.isFinite())
        for (e in edges) for (v in e.route) assertTrue(v.isFinite())
    }

    @Test
    fun aStrayEdgeInAFlatLayoutIsLaidOutAsPeleDoes() {
        // Group G {a, b} and node c, with c -> a, c -> b and G -> a: the edge from G to its own member
        // has no route yet when the flat layout counts crossings. Pele gives 250 x 190.
        val nodes = listOf(cnode(0.0, 0.0), cnode(80.0, 40.0, 0), cnode(80.0, 40.0, 0), cnode(80.0, 40.0))
        nodes[0].isGroup = true
        nodes[0].padX = 20.0
        nodes[0].padTop = 20.0
        nodes[0].padBottom = 20.0
        nodes[0].span = Double.POSITIVE_INFINITY
        for (i in 1 until 4) nodes[i].span = 56.0
        for (i in nodes.indices) nodes[i].seq = i.toDouble()
        val outcome = PeleLayout.layout(nodes, listOf(CEdge(3, 1), CEdge(3, 2), CEdge(0, 1)), Dir.TB, opt, Control())
        val result = outcome.result ?: fail("no layout: ${outcome.error}")
        assertEquals(250.0, result.width)
        assertEquals(190.0, result.height)
    }

    // Validation: every bad input gets a message and no layout, never a hang or a crash.

    private fun simple(): Pair<List<CNode>, List<CEdge>> {
        val nodes = listOf(cnode(60.0, 40.0), cnode(60.0, 40.0), cnode(60.0, 40.0))
        nodes[1].seq = 1.0
        nodes[2].seq = 2.0
        return Pair(nodes, listOf(CEdge(0, 1), CEdge(1, 2)))
    }

    private fun rejected(nodes: List<CNode>, edges: List<CEdge>, options: LayeredOptions = opt): String {
        val outcome = PeleLayout.layout(nodes, edges, Dir.TB, options, Control())
        assertNull(outcome.result)
        return outcome.error ?: fail("no error")
    }

    @Test
    fun validInputIsAccepted() {
        val (nodes, edges) = simple()
        assertNull(PeleLayout.validate(nodes, edges, opt))
        assertNotNull(PeleLayout.layout(nodes, edges, Dir.TB, opt, Control()).result)
    }

    @Test
    fun nonFiniteOrNegativeSizesAreRejected() {
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0, 2e6)) {
            val (nodes, edges) = simple()
            nodes[1].w = bad
            assertTrue(rejected(nodes, edges).contains("node 1: sizes"), "width $bad")
            val (nodes2, edges2) = simple()
            nodes2[2].padTop = bad
            assertTrue(rejected(nodes2, edges2).contains("node 2: sizes"), "padTop $bad")
        }
        // Pele hangs on many NaN sizes (layout bake-off): they never reach it.
        val nodes = ArrayList<CNode>()
        for (i in 0 until 40) nodes.add(cnode(if (i % 3 == 0) Double.NaN else 60.0, 40.0))
        val edges = ArrayList<CEdge>()
        for (i in 1 until 40) edges.add(CEdge(i - 1, i))
        assertTrue(rejected(nodes, edges).contains("sizes"))
    }

    @Test
    fun anInfiniteSpanIsAcceptedButNaNIsNot() {
        val (nodes, edges) = simple()
        nodes[0].span = Double.POSITIVE_INFINITY
        assertNull(PeleLayout.validate(nodes, edges, opt))
        nodes[0].span = Double.NaN
        assertTrue(rejected(nodes, edges).contains("span"))
    }

    @Test
    fun edgeEndsOutOfRangeAreRejected() {
        for (end in listOf(-1, 3, 1000)) {
            val (nodes, _) = simple()
            assertTrue(rejected(nodes, listOf(CEdge(0, end))).contains("edge 0: end out of range"), "end $end")
            assertTrue(rejected(nodes, listOf(CEdge(end, 0))).contains("edge 0: end out of range"), "end $end")
        }
    }

    @Test
    fun badParentsAndNestingAreRejected() {
        val (nodes, edges) = simple()
        nodes[1].parent = 7
        assertTrue(rejected(nodes, edges).contains("parent out of range"))
        // A chain of 65 groups is one too deep: too large to lay out, which only raised limits allow.
        val deep = ArrayList<CNode>()
        for (i in 0 until 66) deep.add(cnode(0.0, 0.0, i - 1).also { it.isGroup = i < 65 })
        assertEquals(LayoutValidation.TOO_DEEP, rejected(deep, emptyList()))
        assertTrue(LayoutValidation.isTooLarge(LayoutValidation.TOO_DEEP))
        val ok = ArrayList<CNode>()
        for (i in 0 until 65) ok.add(cnode(10.0, 10.0, i - 1).also { it.isGroup = i < 64 })
        assertNull(PeleLayout.validate(ok, emptyList(), opt))
    }

    @Test
    fun badLengthsSpacingAndLabelsAreRejected() {
        val (nodes, _) = simple()
        assertTrue(rejected(nodes, listOf(CEdge(0, 1, minlen = 0))).contains("minlen"))
        assertTrue(rejected(nodes, listOf(CEdge(0, 1, minlen = 11))).contains("minlen"))
        assertTrue(rejected(nodes, listOf(CEdge(0, 1, labelW = Double.NaN))).contains("label sizes"))
        assertTrue(rejected(nodes, listOf(CEdge(0, 1)), LayeredOptions(Double.NaN, 16.0, 50.0, 20.0)).contains("spacing"))
        assertTrue(rejected(nodes, listOf(CEdge(0, 1)), LayeredOptions(50.0, 16.0, 50.0, 20.0, headRoom = -1.0)).contains("spacing"))
    }

    @Test
    fun sizesPastTheCapAreTooLargeAndOthersInvalid() {
        // Finite sizes past 1e6 are a diagram too large to lay out (MF3006); NaN, infinite or
        // negative ones are a bug (MF9001).
        val (nodes, _) = simple()
        val wide = rejected(nodes, listOf(CEdge(0, 1, labelW = 2e6)))
        assertTrue(LayoutValidation.isTooLarge(wide), wide)
        val spaced = rejected(nodes, listOf(CEdge(0, 1)), LayeredOptions(50.0, 16.0, 2e6, 20.0))
        assertTrue(LayoutValidation.isTooLarge(spaced), spaced)
        val (big, edges) = simple()
        big[0].w = 1e6 + 1.0
        assertTrue(LayoutValidation.isTooLarge(rejected(big, edges)))
        big[0].h = -1.0
        assertFalse(LayoutValidation.isTooLarge(rejected(big, edges)))
        assertFalse(LayoutValidation.isTooLarge(rejected(nodes, listOf(CEdge(0, 1, labelW = Double.POSITIVE_INFINITY)))))
    }

    @Test
    fun aCallersGroupsAndOrderOnlyAreRejected() {
        // Only the compound layout sets these, per group. A caller's could index out of range
        // (`of` 5 in a graph of 3), loop for ever (groups that are each other's parent) or return
        // an empty layout (orderOnly), so the entry rejects them.
        val bad = listOf(
            opt.withGroups(LayeredGroups(intArrayOf(5, 5, 5), intArrayOf(0)), false),
            opt.withGroups(LayeredGroups(intArrayOf(0, 0, 1), intArrayOf(1, 0)), false),
            LayeredOptions(50.0, 16.0, 50.0, 20.0, orderOnly = true),
        )
        for (options in bad) {
            val (nodes, edges) = simple()
            assertTrue(rejected(nodes, edges, options).contains("groups and orderOnly"))
        }
    }

    @Test
    fun tooManyItemsAreRejected() {
        val nodes = ArrayList<CNode>()
        for (i in 0 until PeleLayout.MAX_ITEMS + 1) nodes.add(cnode(1.0, 1.0))
        assertTrue(rejected(nodes, emptyList()).contains("too many"))
    }

    // Work budget and cancellation.

    @Test
    fun workIsChargedTheSameEveryTime() {
        val used = LongArray(2)
        for (k in 0 until 2) {
            val g = randomGraph(Random(7))
            val control = Control()
            assertNotNull(lay(g, control = control).result)
            used[k] = control.workUsed
        }
        assertTrue(used[0] > 0)
        assertEquals(used[0], used[1])
    }

    /** A fixed compound graph, built the same way in the Swift test: two groups (one LR inside one TB), eight leaves. */
    private fun fixedGraph(): Graph {
        val nodes = ArrayList<CNode>()
        for (g in 0 until 2) {
            val c = cnode(0.0, 0.0, g - 1)
            c.isGroup = true
            c.padX = 20.0
            c.padTop = 30.0
            c.padBottom = 20.0
            c.span = Double.POSITIVE_INFINITY
            if (g == 1) c.dir = Dir.LR
            nodes.add(c)
        }
        for (i in 2 until 10) {
            val c = cnode(40.0 + (i * 37) % 120, 30.0 + (i * 11) % 40, if (i % 3 == 0) 1 else if (i % 3 == 1) 0 else -1)
            c.span = c.w - 24
            nodes.add(c)
        }
        for (i in nodes.indices) nodes[i].seq = i.toDouble()
        val edges = ArrayList<CEdge>()
        for (i in 2 until 9) edges.add(CEdge(i, i + 1, if (i == 4) 2 else 1, if (i % 2 == 0) 40.0 else 0.0, if (i % 2 == 0) 20.0 else 0.0))
        edges.add(CEdge(2, 9))
        edges.add(CEdge(3, 7))
        edges.add(CEdge(9, 2))
        return Graph(nodes, edges, Dir.TB)
    }

    @Test
    fun workUnitsMatchTheSwiftPort() {
        // The same constant is in the Swift test: a budget stops both ports at the same place only
        // while they charge the same units. Change both, and this number, together.
        val control = Control()
        assertNotNull(lay(fixedGraph(), control = control).result)
        assertEquals(FIXED_GRAPH_WORK, control.workUsed)
    }

    @Test
    fun aBudgetStopsTheLayoutAtTheSamePlace() {
        val g0 = randomGraph(Random(11))
        val full = Control()
        assertNotNull(lay(g0, control = full).result)
        for (budget in listOf(0L, 10L, full.workUsed / 2, full.workUsed - 1)) {
            val control = Control(workBudget = budget)
            val outcome = lay(randomGraph(Random(11)), control = control)
            assertNull(outcome.result, "budget $budget")
            assertEquals("stopped", outcome.error)
            assertEquals(StopReason.WORK_BUDGET, control.stopReason)
        }
        val exact = Control(workBudget = full.workUsed)
        assertNotNull(lay(randomGraph(Random(11)), control = exact).result)
    }

    @Test
    fun cancellingStopsTheLayout() {
        val cancelled = Control()
        cancelled.cancel()
        val outcome = lay(randomGraph(Random(3)), control = cancelled)
        assertNull(outcome.result)
        assertEquals(StopReason.CANCELLED, cancelled.stopReason)
        // A host check that says stop part of the way through.
        var checks = 0
        val partway = Control(isCancelled = { ++checks > 5 })
        assertNull(lay(randomGraph(Random(3)), control = partway).result)
        assertEquals(StopReason.CANCELLED, partway.stopReason)
    }

    // The JavaScript helpers.

    @Test
    fun roundIsJavaScriptsRound() {
        val cases = listOf(0.5 to 1.0, -0.5 to -0.0, 1.5 to 2.0, -1.5 to -1.0, 2.5 to 3.0, -2.5 to -2.0, 0.49999999999999994 to 0.0, -0.3 to -0.0, 4503599627370495.5 to 4503599627370496.0)
        for ((x, want) in cases) assertEquals(want.toBits(), Js.round(x).toBits(), "round($x)")
        assertTrue(Js.round(Double.NaN).isNaN())
    }

    @Test
    fun hypotMatchesV8() {
        // Values V8's Math.hypot gives (node 24).
        assertEquals(5.0, Js.hypotOf(3.0, 4.0))
        assertEquals(0.0, Js.hypotOf(0.0, -0.0))
        assertEquals(Double.POSITIVE_INFINITY, Js.hypotOf(Double.NaN, Double.NEGATIVE_INFINITY))
        assertTrue(Js.hypotOf(Double.NaN, 1.0).isNaN())
        assertEquals(1.4142135623730951, Js.hypotOf(1.0, 1.0))
        assertEquals(1e300 * 1.4142135623730951, Js.hypotOf(1e300, 1e300))
    }

    @Test
    fun stableSortKeepsTiesInOrder() {
        val random = Random(5)
        for (size in listOf(0, 1, 7, 8, 9, 31, 100, 1000)) {
            val keys = IntArray(size) { random.nextInt(10) }
            val list = IntArray(size) { it }
            StableSort.sort(list, 0, size) { a, b -> keys[a] - keys[b] }
            val want = (0 until size).sortedWith(compareBy({ keys[it] }, { it })).toIntArray()
            assertContentEquals(want, list, "size $size")
        }
    }

    @Test
    fun routePathDrawsAnSBetweenPointsOutOfLine() {
        val path = routePath(doubleArrayOf(0.0, 0.0, 0.0, 40.0, 100.0, 0.0), null, 0.0, 0.0)
        assertContentEquals(intArrayOf(PathOp.MOVE, PathOp.CUBIC), path.ops)
        assertContentEquals(doubleArrayOf(0.0, 0.0, 0.0, 50.0, 40.0, 50.0, 40.0, 100.0), path.args)
        val straight = routePath(doubleArrayOf(0.0, 0.0, 0.0, 0.0, 100.0, 0.0), null, 7.0, 7.0)
        assertContentEquals(intArrayOf(PathOp.MOVE, PathOp.LINE), straight.ops)
        assertContentEquals(doubleArrayOf(0.0, 7.0, 0.0, 93.0), straight.args)
        assertEquals(1.0, written(1.005))
        assertEquals(0.0.toBits(), written(-0.004).toBits())
    }

    @Test
    fun aSelfLoopLeavesAcrossTheFlowAndComesBack() {
        val c = cnode(80.0, 40.0)
        c.x = 100.0
        c.y = 50.0
        val e = CEdge(0, 0, 1, 30.0, 14.0)
        val path = loopPath(c, 80.0, 40.0, 0, false, 26.0, 7.0, e)
        val len = Js.hypotOf(26.0, 8.0)
        assertContentEquals(intArrayOf(PathOp.MOVE, PathOp.CUBIC), path.ops)
        assertContentEquals(doubleArrayOf(140.0, 42.0, 166.0, 34.0, 166.0, 66.0, 140.0 + 26.0 / len * 7.0, 58.0 + 8.0 / len * 7.0), path.args)
        assertEquals(140.0, path.ex)
        assertEquals(58.0, path.ey)
        assertEquals(-26.0 / len, path.edx)
        assertEquals(-8.0 / len, path.edy)
        // The label sits beyond the loop.
        assertEquals(140.0 + 26.0 + 4.0 + 15.0, e.labelX)
        assertEquals(50.0, e.labelY)
        // Across the flow, the loop hangs below the node; a second loop reaches further.
        val below = loopPath(c, 80.0, 40.0, 1, true, 26.0, 0.0, e)
        assertContentEquals(doubleArrayOf(86.0, 70.0, 72.0, 104.0, 128.0, 104.0, 114.0, 70.0), below.args)
        assertEquals(100.0, e.labelX)
        assertEquals(70.0 + 34.0 + 4.0 + 7.0, e.labelY)
    }

    @Test
    fun aClusterTitleMovesOutOfTheWayOfEdgesThroughTheTop() {
        val c = cnode(200.0, 100.0)
        c.x = 100.0
        c.y = 100.0
        val none = Crossings()
        assertEquals(34.0, clusterTitleX(c, 40.0, none, 20.0))
        assertEquals(100.0, clusterTitleX(c, 0.0, none, 20.0))
        val one = Crossings()
        markCrossings(one, doubleArrayOf(34.0, 20.0, 0.0, 34.0, 50.2, 0.0))
        assertEquals(100.0, clusterTitleX(c, 40.0, one, 20.0))
        assertFalse(titleCrossed(c, 40.0, 100.0, one))
        assertTrue(titleCrossed(c, 40.0, 34.0, one))
        val all = Crossings()
        markCrossings(all, doubleArrayOf(34.0, 50.0, 0.0, 100.0, 49.6, 0.0, 166.0, 50.0, 0.0))
        assertEquals(34.0, clusterTitleX(c, 40.0, all, 20.0))
        assertTrue(titleCrossed(c, 40.0, 34.0, all))
    }

    @Test
    fun routeEndsAreOnTheSideTheyTouch() {
        val c = cnode(100.0, 40.0)
        c.x = 50.0
        c.y = 20.0
        assertEquals(0, endSide(doubleArrayOf(60.0, 0.2, 0.0), 0, c))
        assertEquals(2, endSide(doubleArrayOf(0.0, 0.0, 0.0, 60.0, 40.0, 0.0), 3, c))
        assertEquals(1, endSide(doubleArrayOf(100.4, 20.0, 1.0), 0, c))
        assertEquals(3, endSide(doubleArrayOf(0.0, 10.0, 1.0), 0, c))
        assertEquals(-1, endSide(doubleArrayOf(50.0, 20.0, 0.0), 0, c))
    }

    private companion object {
        const val FIXED_GRAPH_WORK: Long = 610L
    }
}
