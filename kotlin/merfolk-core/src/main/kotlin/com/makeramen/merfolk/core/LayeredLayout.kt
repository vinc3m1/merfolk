package com.makeramen.merfolk.core

// The milestone 1 layout: a small layered (Sugiyama-style) layout for flowcharts without subgraphs.
// Internal; replaced by the Pele port in milestone 2. Port changes line by line to LayeredLayout.swift.
//
// Steps:
//  1. Break cycles: a depth-first search from each node in declaration order, following out-edges in
//     declaration order, reverses every edge that points back to a node on the search stack.
//  2. Rank: longest path, with each edge spanning at least 2 × its minLength internal ranks (dagre's
//     trick: real nodes sit on even ranks, the odd ranks between hold edge bend points and labels, and
//     the gap between internal ranks is half the rank spacing). Then sources move down as far as
//     their out-edges allow.
//  3. Split every edge into one segment per rank with bend points ("dummies"); a labelled edge's
//     label sits on the bend point in its middle rank.
//  4. Order each rank: depth-first initial order, then down-and-up barycentre sweeps, keeping the
//     order with the fewest crossings.
//  5. Coordinates: pack each rank, then alternately pull every node towards the mean of its
//     neighbours in the rank above (or below), solving the spacing constraints exactly with
//     pool-adjacent-violators. Ranks are stacked by their thickest member.
//  6. Rotate for the direction, route edges through their bend points (straight across each rank,
//     diagonal only between ranks), clip the ends to the node outlines, translate everything by the
//     padding.
//
// Rules for portability (native architecture doc, section 6.3): Double everywhere; + - * / and sqrt
// only; no hash-ordered iteration; every sort has a total order.

internal object LayeredLayout : LayoutEngine {
    /** Steps 1 and 2: which edges are reversed, each edge's tail and head after that, and the ranks. */
    private class Ranking(val reversed: BooleanArray, val tail: IntArray, val head: IntArray, val rank: IntArray, val maxRank: Int)

    /**
     * How many nodes plus bend points the layer graph of [nodeCount] nodes and [edges] has, or -1 when
     * an edge's ends or length are out of range (validation reports those). It depends only on the
     * edges' ends and lengths, not on any size, so the planner checks [LayoutOptions.maxLayerNodes]
     * with it before measuring.
     */
    fun layerNodeCount(nodeCount: Int, edges: List<LayoutEdgeInput>): Long {
        for (edge in edges) {
            if (edge.from < 0 || edge.from >= nodeCount || edge.to < 0 || edge.to >= nodeCount) return -1
            if (edge.minLength < 1 || edge.minLength > 10) return -1
        }
        val ranking = rankNodes(nodeCount, edges) ?: return -1
        return layerNodeCount(nodeCount, ranking)
    }

    private fun layerNodeCount(n: Int, ranking: Ranking): Long {
        var count = n.toLong()
        for (e in ranking.tail.indices) {
            if (ranking.tail[e] == ranking.head[e]) continue
            count += (ranking.rank[ranking.head[e]] - ranking.rank[ranking.tail[e]] - 1).toLong()
        }
        return count
    }

    /** Steps 1 and 2 for [n] nodes and [edges]; null if a cycle survived cycle breaking (a bug). */
    private fun rankNodes(n: Int, edges: List<LayoutEdgeInput>): Ranking? {
        val m = edges.size
        // 1. Break cycles.
        val outEdges = ArrayList<ArrayList<Int>>(n)
        for (i in 0 until n) outEdges.add(ArrayList())
        for (e in 0 until m) {
            val edge = edges[e]
            if (edge.from != edge.to) outEdges[edge.from].add(e)
        }
        val reversed = BooleanArray(m)
        val state = IntArray(n) // 0 unvisited, 1 on the stack, 2 done
        val stackNode = IntArray(n)
        val stackNext = IntArray(n)
        for (root in 0 until n) {
            if (state[root] != 0) continue
            stackNode[0] = root
            stackNext[0] = 0
            state[root] = 1
            var top = 1
            while (top > 0) {
                val v = stackNode[top - 1]
                val next = stackNext[top - 1]
                if (next < outEdges[v].size) {
                    stackNext[top - 1] = next + 1
                    val e = outEdges[v][next]
                    val w = edges[e].to
                    if (state[w] == 1) {
                        reversed[e] = true
                    } else if (state[w] == 0) {
                        state[w] = 1
                        stackNode[top] = w
                        stackNext[top] = 0
                        top++
                    }
                } else {
                    state[v] = 2
                    top--
                }
            }
        }
        val tail = IntArray(m)
        val head = IntArray(m)
        for (e in 0 until m) {
            val edge = edges[e]
            tail[e] = if (reversed[e]) edge.to else edge.from
            head[e] = if (reversed[e]) edge.from else edge.to
        }

        // 2. Rank: longest path over a topological order (Kahn, ready nodes in first-ready order).
        val forward = ArrayList<ArrayList<Int>>(n)
        for (i in 0 until n) forward.add(ArrayList())
        val inDegree = IntArray(n)
        for (e in 0 until m) {
            if (tail[e] == head[e]) continue
            forward[tail[e]].add(e)
            inDegree[head[e]]++
        }
        val remaining = inDegree.copyOf()
        val topo = IntArray(n)
        var topoCount = 0
        for (i in 0 until n) {
            if (remaining[i] == 0) {
                topo[topoCount] = i
                topoCount++
            }
        }
        var cursor = 0
        while (cursor < topoCount) {
            val v = topo[cursor]
            cursor++
            for (e in forward[v]) {
                val w = head[e]
                remaining[w]--
                if (remaining[w] == 0) {
                    topo[topoCount] = w
                    topoCount++
                }
            }
        }
        if (topoCount != n) return null
        val rank = IntArray(n)
        for (k in 0 until n) {
            val v = topo[k]
            for (e in forward[v]) {
                val w = head[e]
                val r = rank[v] + 2 * edges[e].minLength
                if (r > rank[w]) rank[w] = r
            }
        }
        // Sources move down to just above their nearest successor.
        for (k in n - 1 downTo 0) {
            val v = topo[k]
            if (inDegree[v] != 0 || forward[v].isEmpty()) continue
            var best = Int.MAX_VALUE
            for (e in forward[v]) {
                val r = rank[head[e]] - 2 * edges[e].minLength
                if (r < best) best = r
            }
            rank[v] = best
        }
        var minRank = Int.MAX_VALUE
        var maxRank = 0
        for (i in 0 until n) if (rank[i] < minRank) minRank = rank[i]
        if (n == 0) minRank = 0
        for (i in 0 until n) {
            rank[i] -= minRank
            if (rank[i] > maxRank) maxRank = rank[i]
        }
        return Ranking(reversed, tail, head, rank, maxRank)
    }

    override fun layout(graph: LayoutGraph, options: LayoutOptions, control: Control): LayoutOutcome {
        val n = graph.nodes.size
        val m = graph.edges.size
        // Work units (Control.kt): cycle breaking and ranking are linear in the graph.
        if (!control.charge(n.toLong() + m.toLong())) return stopped()
        val horizontal = graph.direction == FlowDirection.LR || graph.direction == FlowDirection.RL

        // Sizes in layout space: "order" runs along a rank (x in TB), "rank" across ranks (y in TB).
        val nodeOrderSize = DoubleArray(n)
        val nodeRankSize = DoubleArray(n)
        for (i in 0 until n) {
            val node = graph.nodes[i]
            nodeOrderSize[i] = if (horizontal) node.height else node.width
            nodeRankSize[i] = if (horizontal) node.width else node.height
        }
        val labelOrderSize = DoubleArray(m)
        val labelRankSize = DoubleArray(m)
        for (e in 0 until m) {
            val edge = graph.edges[e]
            if (edge.hasLabel) {
                labelOrderSize[e] = if (horizontal) edge.labelHeight else edge.labelWidth
                labelRankSize[e] = if (horizontal) edge.labelWidth else edge.labelHeight
            }
        }

        // 1 and 2. Break cycles and rank.
        val ranking = rankNodes(n, graph.edges) ?: return LayoutOutcome(null, "internal: a cycle survived cycle breaking")
        val reversed = ranking.reversed
        val tail = ranking.tail
        val head = ranking.head
        val rank = ranking.rank
        val maxRank = ranking.maxRank

        // Self-loops: drawn on the far side of their node (right in TB), nested outwards in
        // declaration order. A label is centred on its loop's far side and clears the node and the
        // loop inside it; the node reserves the room in its rank.
        val loopReach = DoubleArray(m)
        val extraAfter = DoubleArray(n)
        val rankSizeWithLoops = nodeRankSize.copyOf()
        for (e in 0 until m) {
            val edge = graph.edges[e]
            if (edge.from != edge.to) continue
            val v = edge.from
            loopReach[e] = extraAfter[v] + options.selfLoopSize + labelOrderSize[e] / 2.0
            extraAfter[v] = loopReach[e] + labelOrderSize[e] / 2.0
            if (labelRankSize[e] > rankSizeWithLoops[v]) rankSizeWithLoops[v] = labelRankSize[e]
        }

        // 3. The layer graph: real nodes first (ids 0 until n), then bend points edge by edge.
        val layerNodeCount = layerNodeCount(n, ranking)
        if (layerNodeCount > options.maxLayerNodes.toLong()) {
            return LayoutOutcome(null, "too many nodes and bend points to lay out ($layerNodeCount)", TooLarge(layerNodeCount, options.maxLayerNodes))
        }
        val total = layerNodeCount.toInt()
        if (!control.charge(layerNodeCount)) return stopped()
        val lnRank = IntArray(total)
        val lnOrderSize = DoubleArray(total)
        val lnRankSize = DoubleArray(total)
        val lnDummy = BooleanArray(total)
        val lnExtraAfter = DoubleArray(total)
        val up = ArrayList<ArrayList<Int>>(total)
        val down = ArrayList<ArrayList<Int>>(total)
        for (id in 0 until total) {
            up.add(ArrayList())
            down.add(ArrayList())
        }
        for (i in 0 until n) {
            lnRank[i] = rank[i]
            lnOrderSize[i] = nodeOrderSize[i]
            lnRankSize[i] = rankSizeWithLoops[i]
            lnExtraAfter[i] = extraAfter[i]
        }
        val chainStart = IntArray(m) // first bend point id of each edge; chains run tail to head
        val chainLength = IntArray(m)
        val labelNode = IntArray(m)
        var nextId = n
        for (e in 0 until m) {
            labelNode[e] = -1
            if (tail[e] == head[e]) continue
            val span = rank[head[e]] - rank[tail[e]]
            chainStart[e] = nextId
            chainLength[e] = span - 1
            var previous = tail[e]
            for (k in 1 until span) {
                val id = nextId
                nextId++
                lnRank[id] = rank[tail[e]] + k
                lnDummy[id] = true
                if (graph.edges[e].hasLabel && k == span / 2) {
                    lnOrderSize[id] = labelOrderSize[e]
                    lnRankSize[id] = labelRankSize[e]
                    labelNode[e] = id
                }
                down[previous].add(id)
                up[id].add(previous)
                previous = id
            }
            down[previous].add(head[e])
            up[head[e]].add(previous)
        }

        // 4. Order. Initial order: depth-first along down-segments, starting from every layer node
        // sorted by (rank, id).
        val layerCount = maxRank + 1
        val layers = ArrayList<ArrayList<Int>>(layerCount)
        for (r in 0 until layerCount) layers.add(ArrayList())
        val starts = ArrayList<Int>(total)
        for (id in 0 until total) starts.add(id)
        val byRankThenId = Comparator<Int> { a, b ->
            if (lnRank[a] != lnRank[b]) lnRank[a].compareTo(lnRank[b]) else a.compareTo(b)
        }
        val sortedStarts = starts.sortedWith(byRankThenId)
        val visited = BooleanArray(total)
        val dfs = ArrayList<Int>()
        for (start in sortedStarts) {
            if (visited[start]) continue
            dfs.add(start)
            while (dfs.isNotEmpty()) {
                val v = dfs.removeAt(dfs.size - 1)
                if (visited[v]) continue
                visited[v] = true
                layers[lnRank[v]].add(v)
                val children = down[v]
                for (k in children.size - 1 downTo 0) {
                    if (!visited[children[k]]) dfs.add(children[k])
                }
            }
        }
        val pos = IntArray(total)
        updatePositions(layers, pos)
        var best = copyLayers(layers)
        var bestCrossings = crossings(layers, down, pos, control)
        if (bestCrossings < 0L) return stopped()
        val bary = DoubleArray(total)
        for (iteration in 0 until options.orderingIterations) {
            if (bestCrossings == 0L) break
            if (!control.charge(total.toLong())) return stopped()
            for (r in 1 until layerCount) sortLayer(layers, r, up, pos, bary)
            for (r in layerCount - 2 downTo 0) sortLayer(layers, r, down, pos, bary)
            val c = crossings(layers, down, pos, control)
            if (c < 0L) return stopped()
            if (c < bestCrossings) {
                bestCrossings = c
                best = copyLayers(layers)
            }
        }
        for (r in 0 until layerCount) {
            layers[r].clear()
            layers[r].addAll(best[r])
        }
        updatePositions(layers, pos)

        // 5. Coordinates along each rank.
        val x = DoubleArray(total)
        for (r in 0 until layerCount) {
            val layer = layers[r]
            for (k in 0 until layer.size) {
                val v = layer[k]
                x[v] = if (k == 0) lnOrderSize[v] / 2.0 else x[layer[k - 1]] + gap(layer[k - 1], v, lnOrderSize, lnExtraAfter, lnDummy, options)
            }
        }
        for (iteration in 0 until options.coordinateIterations) {
            if (!control.charge(total.toLong())) return stopped()
            for (r in 1 until layerCount) placeLayer(layers[r], up, x, lnOrderSize, lnExtraAfter, lnDummy, options)
            for (r in layerCount - 2 downTo 0) placeLayer(layers[r], down, x, lnOrderSize, lnExtraAfter, lnDummy, options)
        }
        // Across ranks: each rank is as thick as its thickest member; internal ranks are half the
        // rank spacing apart.
        val rankCenter = DoubleArray(layerCount)
        val thickness = DoubleArray(layerCount)
        for (r in 0 until layerCount) {
            for (v in layers[r]) if (lnRankSize[v] > thickness[r]) thickness[r] = lnRankSize[v]
        }
        val halfRankGap = options.rankSpacing / 2.0
        for (r in 0 until layerCount) {
            rankCenter[r] = if (r == 0) thickness[0] / 2.0 else rankCenter[r - 1] + thickness[r - 1] / 2.0 + halfRankGap + thickness[r] / 2.0
        }
        val extent = if (n == 0) 0.0 else rankCenter[layerCount - 1] + thickness[layerCount - 1] / 2.0
        val flip = Flip(graph.direction, extent)

        // 6. Routes, in final coordinates before padding.
        if (!control.charge(n.toLong() + m.toLong())) return stopped()
        val centers = ArrayList<Point>(n)
        for (i in 0 until n) centers.add(flip.point(x[i], rankCenter[rank[i]]))
        val routes = ArrayList<List<Point>>(m)
        val labels = ArrayList<Box?>(m)
        for (e in 0 until m) {
            val edge = graph.edges[e]
            if (edge.from == edge.to) {
                routes.add(selfLoop(edge.from, loopReach[e], x[edge.from], rankCenter[rank[edge.from]], graph, nodeOrderSize, nodeRankSize, flip))
                if (edge.hasLabel) {
                    val reachX = x[edge.from] + nodeOrderSize[edge.from] / 2.0 + loopReach[e]
                    val c = flip.point(reachX, rankCenter[rank[edge.from]])
                    labels.add(Box(c.x - edge.labelWidth / 2.0, c.y - edge.labelHeight / 2.0, edge.labelWidth, edge.labelHeight))
                } else {
                    labels.add(null)
                }
                continue
            }
            // Built in layout space from tail to head, then flipped. A bend point crosses its whole
            // rank straight, entering and leaving at the rank's edges, so a route meets nothing in a
            // rank but its own column and runs diagonally only in the empty gaps between ranks.
            val t = tail[e]
            val h = head[e]
            val path = ArrayList<Point>()
            path.add(Point(x[t], rankCenter[rank[t]]))
            for (k in 0 until chainLength[e]) {
                val id = chainStart[e] + k
                val r = lnRank[id]
                val half = thickness[r] / 2.0
                if (half > 0.0) {
                    path.add(Point(x[id], rankCenter[r] - half))
                    path.add(Point(x[id], rankCenter[r] + half))
                } else {
                    path.add(Point(x[id], rankCenter[r]))
                }
            }
            path.add(Point(x[h], rankCenter[rank[h]]))
            // An end segment that would pass a neighbour in its node's rank first runs to the edge of
            // the node's column.
            val tailCorner = columnCorner(path[0], path[1], thickness[rank[t]] / 2.0, nodeOrderSize[t] / 2.0, t, layers[rank[t]], x, lnOrderSize)
            if (tailCorner != null) path.add(1, tailCorner)
            val headCorner = columnCorner(path[path.size - 1], path[path.size - 2], thickness[rank[h]] / 2.0, nodeOrderSize[h] / 2.0, h, layers[rank[h]], x, lnOrderSize)
            if (headCorner != null) path.add(path.size - 1, headCorner)
            val tailNode = graph.nodes[t]
            val headNode = graph.nodes[h]
            path[0] = Outline.clip(tailNode.boundary, tailNode.cornerRadius, path[0].x, path[0].y, nodeOrderSize[t] / 2.0, nodeRankSize[t] / 2.0, path[1].x, path[1].y)
            val last = path.size - 1
            path[last] = Outline.clip(headNode.boundary, headNode.cornerRadius, path[last].x, path[last].y, nodeOrderSize[h] / 2.0, nodeRankSize[h] / 2.0, path[last - 1].x, path[last - 1].y)
            val raw = ArrayList<Point>(path.size)
            for (p in path) raw.add(flip.point(p.x, p.y))
            if (reversed[e]) raw.reverse()
            routes.add(simplify(raw))
            val ln = labelNode[e]
            if (ln >= 0) {
                val c = flip.point(x[ln], rankCenter[lnRank[ln]])
                labels.add(Box(c.x - edge.labelWidth / 2.0, c.y - edge.labelHeight / 2.0, edge.labelWidth, edge.labelHeight))
            } else {
                labels.add(null)
            }
        }

        // Translate so the drawing starts at the padding.
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        fun include(px: Double, py: Double) {
            if (px < minX) minX = px
            if (py < minY) minY = py
            if (px > maxX) maxX = px
            if (py > maxY) maxY = py
        }
        for (i in 0 until n) {
            val node = graph.nodes[i]
            include(centers[i].x - node.width / 2.0, centers[i].y - node.height / 2.0)
            include(centers[i].x + node.width / 2.0, centers[i].y + node.height / 2.0)
        }
        for (e in 0 until m) {
            for (p in routes[e]) include(p.x, p.y)
            val label = labels[e]
            if (label != null) {
                include(label.x, label.y)
                include(label.x + label.width, label.y + label.height)
            }
        }
        if (minX > maxX) {
            minX = 0.0
            minY = 0.0
            maxX = 0.0
            maxY = 0.0
        }
        val dx = options.padding - minX
        val dy = options.padding - minY

        val orderInRank = IntArray(n)
        for (r in 0 until layerCount) {
            var k = 0
            for (v in layers[r]) {
                if (v < n) {
                    orderInRank[v] = k
                    k++
                }
            }
        }
        val nodes = ArrayList<PositionedNode>(n)
        for (i in 0 until n) {
            val node = graph.nodes[i]
            nodes.add(PositionedNode(centers[i].x + dx, centers[i].y + dy, node.width, node.height, rank[i] / 2, orderInRank[i]))
        }
        val edges = ArrayList<PositionedEdge>(m)
        for (e in 0 until m) {
            val moved = ArrayList<Point>(routes[e].size)
            for (p in routes[e]) moved.add(Point(p.x + dx, p.y + dy))
            val label = labels[e]
            val movedLabel = if (label == null) null else Box(label.x + dx, label.y + dy, label.width, label.height)
            edges.add(PositionedEdge(moved, movedLabel, reversed[e]))
        }
        val width = maxX - minX + 2.0 * options.padding
        val height = maxY - minY + 2.0 * options.padding
        return LayoutOutcome(PositionedLayout(width, height, nodes, edges), null)
    }

    /** Maps layout space (order axis, rank axis) to the direction's x and y. */
    private class Flip(val direction: FlowDirection, val extent: Double) {
        fun point(order: Double, rank: Double): Point = when (direction) {
            FlowDirection.TB -> Point(order, rank)
            FlowDirection.BT -> Point(order, extent - rank)
            FlowDirection.LR -> Point(rank, order)
            FlowDirection.RL -> Point(extent - rank, order)
        }
    }

    /** Centre distance between neighbours [a] (first) and [b] in a rank. */
    private fun gap(a: Int, b: Int, orderSize: DoubleArray, extraAfter: DoubleArray, dummy: BooleanArray, options: LayoutOptions): Double {
        val halfA = if (dummy[a]) options.edgeSpacing / 2.0 else options.nodeSpacing / 2.0
        val halfB = if (dummy[b]) options.edgeSpacing / 2.0 else options.nodeSpacing / 2.0
        return orderSize[a] / 2.0 + extraAfter[a] + halfA + halfB + orderSize[b] / 2.0
    }

    private fun updatePositions(layers: List<List<Int>>, pos: IntArray) {
        for (layer in layers) {
            for (k in 0 until layer.size) pos[layer[k]] = k
        }
    }

    private fun copyLayers(layers: List<List<Int>>): List<List<Int>> {
        val copy = ArrayList<List<Int>>(layers.size)
        for (layer in layers) copy.add(ArrayList(layer))
        return copy
    }

    /** Sorts rank [r] by the mean position of each node's neighbours in [adjacent]; ties keep the current order. */
    private fun sortLayer(layers: ArrayList<ArrayList<Int>>, r: Int, adjacent: List<List<Int>>, pos: IntArray, bary: DoubleArray) {
        val layer = layers[r]
        for (v in layer) {
            val neighbours = adjacent[v]
            if (neighbours.isEmpty()) {
                bary[v] = pos[v].toDouble()
            } else {
                var sum = 0.0
                for (w in neighbours) sum += pos[w].toDouble()
                bary[v] = sum / neighbours.size.toDouble()
            }
        }
        val sorted = layer.sortedWith(
            Comparator { a, b ->
                if (bary[a] < bary[b]) {
                    -1
                } else if (bary[a] > bary[b]) {
                    1
                } else {
                    pos[a].compareTo(pos[b])
                }
            },
        )
        layer.clear()
        layer.addAll(sorted)
        for (k in 0 until layer.size) pos[layer[k]] = k
    }

    private fun stopped(): LayoutOutcome = LayoutOutcome(null, "stopped")

    /**
     * Segment crossings between all neighbouring ranks, or -1 when [control] says stop. Each rank
     * pair costs the square of its segment count.
     */
    private fun crossings(layers: List<List<Int>>, down: List<List<Int>>, pos: IntArray, control: Control): Long {
        var count = 0L
        val ends = ArrayList<Int>()
        val starts = ArrayList<Int>()
        for (r in 0 until layers.size - 1) {
            starts.clear()
            ends.clear()
            for (v in layers[r]) {
                for (w in down[v]) {
                    starts.add(pos[v])
                    ends.add(pos[w])
                }
            }
            if (!control.charge(ends.size.toLong() * ends.size.toLong())) return -1L
            for (i in 0 until ends.size) {
                for (j in i + 1 until ends.size) {
                    if (starts[i] < starts[j] && ends[i] > ends[j]) count++
                }
            }
        }
        return count
    }

    /**
     * Moves the nodes of one rank as close as the spacing allows to the mean x of their neighbours
     * in [adjacent] (nodes without neighbours stay put): least squares under the minimum gaps, solved
     * exactly by pool-adjacent-violators.
     */
    private fun placeLayer(
        layer: List<Int>,
        adjacent: List<List<Int>>,
        x: DoubleArray,
        orderSize: DoubleArray,
        extraAfter: DoubleArray,
        dummy: BooleanArray,
        options: LayoutOptions,
    ) {
        val k = layer.size
        if (k == 0) return
        val offset = DoubleArray(k)
        for (i in 1 until k) offset[i] = offset[i - 1] + gap(layer[i - 1], layer[i], orderSize, extraAfter, dummy, options)
        val blockSum = DoubleArray(k)
        val blockCount = IntArray(k)
        val blockEnd = IntArray(k)
        var top = 0
        for (i in 0 until k) {
            val v = layer[i]
            val neighbours = adjacent[v]
            var desired = x[v]
            if (neighbours.isNotEmpty()) {
                var sum = 0.0
                for (w in neighbours) sum += x[w]
                desired = sum / neighbours.size.toDouble()
            }
            blockSum[top] = desired - offset[i]
            blockCount[top] = 1
            blockEnd[top] = i
            top++
            while (top >= 2 && blockSum[top - 2] / blockCount[top - 2].toDouble() > blockSum[top - 1] / blockCount[top - 1].toDouble()) {
                blockSum[top - 2] = blockSum[top - 2] + blockSum[top - 1]
                blockCount[top - 2] = blockCount[top - 2] + blockCount[top - 1]
                blockEnd[top - 2] = blockEnd[top - 1]
                top--
            }
        }
        var start = 0
        for (b in 0 until top) {
            val mean = blockSum[b] / blockCount[b].toDouble()
            for (i in start..blockEnd[b]) x[layer[i]] = mean + offset[i]
            start = blockEnd[b] + 1
        }
    }

    /** A loop from the far side of node [v] back to it, [reach] beyond its edge. */
    private fun selfLoop(
        v: Int,
        reach: Double,
        orderCenter: Double,
        rankCenter: Double,
        graph: LayoutGraph,
        orderSize: DoubleArray,
        rankSize: DoubleArray,
        flip: Flip,
    ): List<Point> {
        val node = graph.nodes[v]
        val halfOrder = orderSize[v] / 2.0
        val halfRank = rankSize[v] / 2.0
        val start = Outline.clip(node.boundary, node.cornerRadius, orderCenter, rankCenter, halfOrder, halfRank, orderCenter + halfOrder, rankCenter - halfRank / 2.0)
        val end = Outline.clip(node.boundary, node.cornerRadius, orderCenter, rankCenter, halfOrder, halfRank, orderCenter + halfOrder, rankCenter + halfRank / 2.0)
        val far = orderCenter + halfOrder + reach
        val points = ArrayList<Point>(4)
        points.add(flip.point(start.x, start.y))
        points.add(flip.point(far, start.y))
        points.add(flip.point(far, end.y))
        points.add(flip.point(end.x, end.y))
        return points
    }

    /**
     * Where the segment from a node's centre [center] to [toward] (in the next gap) leaves the node's
     * rank, which is [halfThickness] either side of the centre. When that is outside the node's own
     * column ([halfOrder] either side) and a sized member of the rank ([layer]) lies between, returns
     * the nearest point on the column's edge as an extra corner, so the segment cannot cross it.
     * Otherwise null: the straight segment is clear.
     */
    private fun columnCorner(
        center: Point,
        toward: Point,
        halfThickness: Double,
        halfOrder: Double,
        self: Int,
        layer: List<Int>,
        x: DoubleArray,
        orderSize: DoubleArray,
    ): Point? {
        val dy = toward.y - center.y
        if (dy == 0.0) return null
        val edgeY = if (dy > 0.0) center.y + halfThickness else center.y - halfThickness
        val crossX = center.x + (toward.x - center.x) * ((edgeY - center.y) / dy)
        val left = center.x - halfOrder
        val right = center.x + halfOrder
        if (crossX >= left && crossX <= right) return null
        val columnEdge = if (crossX < left) left else right
        val lo = if (crossX < columnEdge) crossX else columnEdge
        val hi = if (crossX < columnEdge) columnEdge else crossX
        for (w in layer) {
            if (w == self || orderSize[w] <= 0.0) continue
            if (x[w] + orderSize[w] / 2.0 > lo && x[w] - orderSize[w] / 2.0 < hi) return Point(columnEdge, edgeY)
        }
        return null
    }

    /** Drops interior points that lie exactly on the straight line between their neighbours. */
    private fun simplify(points: List<Point>): List<Point> {
        val out = ArrayList<Point>(points.size)
        out.add(points[0])
        for (i in 1 until points.size - 1) {
            val a = out[out.size - 1]
            val p = points[i]
            val b = points[i + 1]
            val cross = (p.x - a.x) * (b.y - a.y) - (p.y - a.y) * (b.x - a.x)
            val dot = (p.x - a.x) * (b.x - p.x) + (p.y - a.y) * (b.y - p.y)
            if (cross == 0.0 && dot >= 0.0) continue
            out.add(p)
        }
        out.add(points[points.size - 1])
        return out
    }
}
