package com.makeramen.merfolk.core

// A git graph's layout and scene: internal. Port changes line by line to GitGraphScene.swift.
// Arithmetic, sqrt, floor and ceil only (tools/check-float-ops.sh).
//
// The geometry is Pele's git renderer (obsidianmd/pele@3a2f075, src/diagrams/git/render.ts; MIT,
// Copyright (c) 2026 kepano; see THIRD_PARTY_NOTICES.md): commits along the main axis, one step apart
// or further where their labels and tags need room (with `parallelCommits`, one step after their
// furthest parent), lanes across it spaced by what hangs off each, branch labels before the lanes,
// curves between lanes that keep off the lanes they cross, commit ids turned 45 degrees (-45 as in
// Mermaid, except BT, which Pele draws as TB reflected, ids turned +45; Mermaid turns them -45 there
// too: see the git graph design, choice 5), tags as notched flags. The colours and symbols are Mermaid 12.2.0's for the redux-color themes
// (diagrams/git/styles.js and gitGraphRenderer.ts; MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist):
// the main branch in `nodeBorder` and branch k in `borderColorArray[(k - 1) mod 7 + 1]`, branch
// labels filled with `borderColorArray[(k - 1) mod 11 + 1]` (`mainBkg` in dark), lanes dashed in
// `commitLineColor`, merges as rings, reversed commits crossed, highlighted ones as squares,
// cherry-picks in `nodeBorder` with their cherries, branch labels with the neo look's shadow, tags
// on `mainBkg`.
//
// The 45-degree turn needs no trigonometry: its sine and cosine are both sqrt(1/2).

internal object GitGraphScene {
    private const val DOT = 7.0
    private const val STEP = 44.0
    private const val LANE = 44.0
    private const val CURVE = 36.0
    private const val GAP = 8.0
    private const val LABEL_GAP = 20.0
    private const val TAIL = 20.0
    private const val NOTCH = 7.0
    private const val TAG_GAP = 6.0
    private val HALF = kotlin.math.sqrt(0.5)

    /** Mermaid's commit colours cycle through 8 classes (the first the main branch's), its branch labels through 12. */
    private const val COMMIT_COLORS = 8
    private const val LABEL_COLORS = 12

    // Theme tokens: Mermaid's own names, so host and source overrides of them apply.
    const val COMMIT_LINE = "commitLineColor"
    const val TAG_TEXT = "tagLabelColor"
    const val TEXT = "textColor"

    /** A branch label's fill: `borderColorArray[k]` in light; Mermaid's dark colour themes fill it with `mainBkg`. */
    fun branchLabelFill(slot: Int): String = "gitBranchLabelFill[$slot]"

    private val TOKENS = arrayOf(COMMIT_LINE, TAG_TEXT, TEXT)

    /** [theme]'s palette for [dark] with the git graph tokens added, resolved with [source] overrides. */
    fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val entries = ArrayList<PaletteEntry>(base.entries.size + TOKENS.size + Tokens.CLUSTER_SLOTS)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        for (t in TOKENS) entries.add(PaletteEntry(t, resolved.color(t) ?: Rgba(0, 0, 0, 0xff)))
        entries.addAll(derived(resolved, dark))
        return Palette(entries)
    }

    /**
     * The tokens a git graph derives from others, from [resolved] for [dark]: each slot's branch label
     * fill. [ResolvedColors.scenePalette] derives them again when a view resolves host colours.
     */
    fun derived(resolved: ResolvedColors, dark: Boolean): List<PaletteEntry> {
        val entries = ArrayList<PaletteEntry>(Tokens.CLUSTER_SLOTS)
        val mainBkg = resolved.color(Tokens.MAIN_BKG) ?: Rgba(0xff, 0xff, 0xff, 0xff)
        for (k in 0 until Tokens.CLUSTER_SLOTS) {
            val slot = resolved.color(Tokens.clusterBorder(k)) ?: mainBkg
            entries.add(PaletteEntry(branchLabelFill(k), if (dark) mainBkg else slot))
        }
        return entries
    }

    private fun tok(name: String): ColorRef = ColorRef.Token(name)

    /** Mermaid's calcColorIndex with avoidDefaultColor: the main branch 0, the others cycle through 1 to [limit] - 1. */
    private fun colorIndex(lane: Int, limit: Int): Int = if (lane > 0) (lane - 1) % (limit - 1) + 1 else 0

    /** A lane's commit and line colour. */
    private fun laneColor(lane: Int): ColorRef {
        val k = colorIndex(lane, COMMIT_COLORS)
        return if (k == 0) tok(Tokens.NODE_BORDER) else tok(Tokens.clusterBorder(k % Tokens.CLUSTER_SLOTS))
    }

    // ---- Measuring ----

    /** One measured text. */
    private class Label(val request: TextRequest, val measured: TextMeasurement) {
        val width: Double get() = measured.width
        val height: Double get() = measured.height
        val drawn: Boolean get() = measured.lines.isNotEmpty() && request.text.isNotEmpty()
    }

    /** Every text of [model], measured once: branch names, commit ids, tags and the title. */
    private class Measured(
        val names: List<Label?>,
        val ids: List<Label?>,
        val tags: List<List<Label>>,
        val title: Label?,
        val fallback: Boolean,
    )

    /**
     * Measures with [measurer], or with no measurer (the size guess) by counting: each UTF-16 unit
     * 0.6 em wide (1.1 times that at weight 600 or more), one line 1.25 em tall, as the test measurer
     * measures Latin text.
     */
    private fun measure(model: GitGraphModel, measurer: TextMeasurer?, theme: Theme, control: Control): Measured? {
        val size = theme.metrics.fontSize
        val small = kotlin.math.floor(size * 0.75 + 0.5)
        val medium = kotlin.math.floor(size * 0.875 + 0.5)
        val requests = ArrayList<TextRequest>()
        val nameAt = IntArray(model.branches.size) { -1 }
        if (model.config.showBranches) {
            for (i in model.branches.indices) {
                val name = model.branches[i].name
                if (name.isEmpty()) continue
                nameAt[i] = requests.size
                requests.add(TextRequest(name, medium, MAX_TEXT, BRANCH_WEIGHT))
            }
        }
        val idAt = IntArray(model.commits.size) { -1 }
        val tagAt = ArrayList<IntArray>(model.commits.size)
        for (k in model.commits.indices) {
            val c = model.commits[k]
            if (labelled(model, c)) {
                idAt[k] = requests.size
                requests.add(TextRequest(c.id, small, MAX_TEXT, COMMIT_WEIGHT))
            }
            val at = IntArray(c.tags.size) { -1 }
            for (t in c.tags.indices) {
                if (c.tags[t].isEmpty()) continue
                at[t] = requests.size
                requests.add(TextRequest(c.tags[t], small, MAX_TEXT))
            }
            tagAt.add(at)
        }
        val title = model.drawnTitle
        val titleAt = if (title.isNullOrEmpty()) -1 else requests.size
        if (titleAt >= 0) requests.add(TextRequest(title ?: "", size, MAX_TEXT, TITLE_WEIGHT))
        if (!control.charge(requests.size.toLong())) return null
        var fallback = false
        var measured = if (measurer == null) requests.map { counted(it) } else Planner.measureOnce(measurer, requests)
        if (!control.charge(0)) return null
        if (measured == null) {
            fallback = true
            measured = TestTextMeasurer().measure(requests)
        }
        fun label(at: Int): Label? = if (at < 0) null else Label(requests[at], measured[at]).takeIf { it.drawn }
        val names = ArrayList<Label?>(model.branches.size)
        for (i in model.branches.indices) names.add(label(nameAt[i]))
        val ids = ArrayList<Label?>(model.commits.size)
        val tags = ArrayList<List<Label>>(model.commits.size)
        for (k in model.commits.indices) {
            ids.add(label(idAt[k]))
            val list = ArrayList<Label>()
            for (at in tagAt[k]) label(at)?.let { list.add(it) }
            tags.add(list)
        }
        return Measured(names, ids, tags, label(titleAt), fallback)
    }

    private fun counted(r: TextRequest): TextMeasurement {
        val n = r.text.length
        val width = n.toDouble() * r.size * 0.6 * (if (r.weight >= 600) 1.1 else 1.0)
        val height = 1.25 * r.size
        return TextMeasurement(width, height, listOf(Line(0, n, width, 0.8 * r.size, 0.2 * r.size, 0.8 * r.size)), false)
    }

    /** Whether a commit's id is drawn: Mermaid draws none for a cherry-pick, nor for a merge without its own id. */
    fun labelled(model: GitGraphModel, c: GitCommit): Boolean =
        model.config.showCommitLabel && c.type != GitCommitType.CHERRY_PICK && (c.type != GitCommitType.MERGE || c.customId)

    private const val MAX_TEXT = 4000.0
    private const val BRANCH_WEIGHT = 600
    private const val COMMIT_WEIGHT = 600
    private const val TITLE_WEIGHT = 700

    // ---- Layout ----

    /** Where everything is, in Pele's coordinates (before the shift to the diagram's top-left). */
    private class Placed(
        val vertical: Boolean,
        val flip: Boolean,
        val lane: IntArray,
        val m: DoubleArray,
        val cross: DoubleArray,
        val lo: DoubleArray,
        val hi: DoubleArray,
        val lead: DoubleArray,
        val end: Double,
        val taken: List<DoubleArray>,
        val minX: Double,
        val minY: Double,
        val maxX: Double,
        val maxY: Double,
        val width: Double,
        val height: Double,
        val dx: Double,
        val dy: Double,
        val titleHeight: Double,
    )

    private class Bounds {
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY

        fun grow(x0: Double, y0: Double, x1: Double, y1: Double) {
            if (x0 < minX) minX = x0
            if (y0 < minY) minY = y0
            if (x1 > maxX) maxX = x1
            if (y1 > maxY) maxY = y1
        }
    }

    private fun tagWidth(tag: Label): Double = NOTCH + 4.0 + tag.width + 6.0

    private fun place(model: GitGraphModel, texts: Measured, direction: FlowDirection, pad: Double): Placed {
        val vertical = direction != FlowDirection.LR
        val flip = direction == FlowDirection.BT
        val rotate = model.config.rotateCommitLabel
        val laneOf = HashMap<String, Int>() // lookup only, never iterated
        for (i in model.branches.indices) laneOf[model.branches[i].name] = i
        val laneCount = model.branches.size
        val count = model.commits.size
        val byId = HashMap<String, Int>() // lookup only, never iterated
        for (k in 0 until count) byId[model.commits[k].id] = k
        val lane = IntArray(count)
        for (k in 0 until count) lane[k] = laneOf[model.commits[k].branch] ?: 0

        // Room each commit needs along the main axis on either side, and across it towards the
        // previous lane (lo) and the next (hi). Tags sit on one side of a lane and ids on the other.
        val half = DoubleArray(count)
        val tagHalf = DoubleArray(count)
        val lo = DoubleArray(laneCount) { DOT }
        val hi = DoubleArray(laneCount) { DOT }
        for (k in 0 until count) {
            val tags = texts.tags[k]
            var tagsMain = 0.0
            var tagsCross = 0.0
            for (tag in tags) {
                val w = tagWidth(tag)
                if (vertical) {
                    tagsMain = maxOf(tagsMain, tag.height)
                    tagsCross += w + 4.0
                } else {
                    tagsMain = maxOf(tagsMain, w)
                    tagsCross += tag.height + 3.0
                }
            }
            var labelMain = 0.0
            var labelCross = 0.0
            val label = texts.ids[k]
            if (label != null) {
                if (rotate) {
                    labelCross = 3.0 + HALF * (label.width + label.height)
                } else {
                    labelMain = if (vertical) label.height else label.width
                    labelCross = 6.0 + (if (vertical) label.width else label.height)
                }
            }
            half[k] = maxOf(DOT, maxOf(tagsMain / 2.0, labelMain / 2.0))
            tagHalf[k] = tagsMain / 2.0
            val tagSide = DOT + (if (tags.isNotEmpty()) TAG_GAP + tagsCross else 0.0)
            val labelSide = DOT + labelCross
            if (laneCount > 0) {
                val l = lane[k]
                lo[l] = maxOf(lo[l], if (vertical) labelSide else tagSide)
                hi[l] = maxOf(hi[l], if (vertical) tagSide else labelSide)
            }
        }

        // Across, tags stand over their commit: a line coming down from a lane above joins the
        // commit's lane this far before it, clear of the tags, and the commit is placed far enough
        // along to leave room for that.
        val lead = DoubleArray(count)
        if (!vertical) {
            for (k in 0 until count) {
                if (tagHalf[k] == 0.0) continue
                for (id in model.commits[k].parents) {
                    val p = byId[id] ?: continue
                    if (lane[p] < lane[k]) lead[k] = tagHalf[k] + 4.0
                }
            }
        }
        fun space(p: Int, k: Int): Double =
            maxOf(STEP, maxOf(half[p] + half[k] + GAP, if (lead[k] > 0.0) half[p] + CURVE + lead[k] else 0.0))

        val m = DoubleArray(count)
        for (k in 0 until count) {
            if (!model.config.parallelCommits) {
                m[k] = if (k == 0) 0.0 else m[k - 1] + space(k - 1, k)
                continue
            }
            // Mermaid's parallelCommits: one step after the furthest parent, so branches that grow
            // side by side share positions instead of taking turns.
            var at = 0.0
            for (id in model.commits[k].parents) {
                val p = byId[id] ?: continue
                if (p >= k) continue
                at = maxOf(at, m[p] + space(p, k))
            }
            m[k] = at
        }
        var end = 0.0
        for (k in 0 until count) end = maxOf(end, m[k])

        val cross = DoubleArray(laneCount)
        for (i in 0 until laneCount) {
            val name = texts.names[i]
            val reach = if (name == null) 0.0 else if (vertical) name.width / 2.0 + 8.0 else name.height / 2.0 + 2.0
            lo[i] = maxOf(lo[i], reach)
            hi[i] = maxOf(hi[i], reach)
            if (i > 0) cross[i] = cross[i - 1] + maxOf(LANE, hi[i - 1] + lo[i] + GAP)
        }

        // The extent, as Pele grows it while drawing.
        val b = Bounds()
        fun px(mm: Double, c: Double): Double = if (vertical) c else mm
        fun py(mm: Double, c: Double): Double = if (vertical) (if (flip) -mm else mm) else c
        if (model.config.showBranches) {
            for (i in 0 until laneCount) {
                val c = cross[i]
                b.grow(px(-LABEL_GAP, c), py(-LABEL_GAP, c), px(-LABEL_GAP, c), py(-LABEL_GAP, c))
                b.grow(px(end + TAIL, c), py(end + TAIL, c), px(end + TAIL, c), py(end + TAIL, c))
                val name = texts.names[i] ?: continue
                val box = branchLabelBox(name, c, vertical, flip)
                b.grow(box.x, box.y, box.x + box.width, box.y + box.height)
            }
        }
        for (k in 0 until count) {
            val x = px(m[k], if (laneCount > 0) cross[lane[k]] else 0.0)
            val y = py(m[k], if (laneCount > 0) cross[lane[k]] else 0.0)
            b.grow(x - DOT - 1.0, y - DOT - 1.0, x + DOT + 1.0, y + DOT + 1.0)
            val label = texts.ids[k]
            if (label != null) {
                val box = labelExtent(label, x, y, vertical, flip, rotate)
                b.grow(box.x, box.y, box.x + box.width, box.y + box.height)
            }
            for (box in tagBoxes(texts.tags[k], x, y, vertical)) b.grow(box.x, box.y, box.x + box.width, box.y + box.height)
        }
        if (b.minX > b.maxX) b.grow(0.0, 0.0, 0.0, 0.0)
        val title = texts.title
        val titleHeight = if (title != null && title.height > 0.0) title.height + 16.0 else 0.0
        val titleWidth = title?.width ?: 0.0
        val inner = maxOf(b.maxX - b.minX, titleWidth)
        val width = kotlin.math.ceil(inner + 2.0 * pad)
        val height = kotlin.math.ceil(b.maxY - b.minY + titleHeight + 2.0 * pad)
        val dx = pad - b.minX + (inner - (b.maxX - b.minX)) / 2.0
        val dy = pad + titleHeight - b.minY

        // Positions of the commits on each lane, to tell whether a line may run along it.
        val taken = ArrayList<DoubleArray>(laneCount)
        val counts = IntArray(laneCount)
        for (k in 0 until count) if (laneCount > 0) counts[lane[k]]++
        for (i in 0 until laneCount) taken.add(DoubleArray(counts[i]))
        val fill = IntArray(laneCount)
        for (k in 0 until count) {
            if (laneCount == 0) break
            val l = lane[k]
            taken[l][fill[l]++] = m[k]
        }
        if (model.config.parallelCommits) for (list in taken) list.sort()
        return Placed(vertical, flip, lane, m, cross, lo, hi, lead, end, taken, b.minX, b.minY, b.maxX, b.maxY, width, height, dx, dy, titleHeight)
    }

    /** A branch label's box: before the lane's start, the name plus 16 across and 4 down. */
    private fun branchLabelBox(name: Label, c: Double, vertical: Boolean, flip: Boolean): Box {
        val w = name.width + 16.0
        val h = name.height + 4.0
        val along = if (vertical) h else w
        val mid = -LABEL_GAP - along + along / 2.0
        val cx = if (vertical) c else mid
        val cy = if (vertical) (if (flip) -mid else mid) else c
        return Box(cx - w / 2.0, cy - h / 2.0, w, h)
    }

    /**
     * Where a commit id goes. Turned: its end beside the commit (below it across, left of it down) and
     * trailing back the way the history came, turned 45 degrees about that end ([anchor]); the extent
     * is Pele's. Not turned: centred below the commit, or left of it.
     */
    private fun labelExtent(label: Label, x: Double, y: Double, vertical: Boolean, flip: Boolean, rotate: Boolean): Box {
        val w = label.width
        val h = label.height
        if (rotate) {
            val k = HALF * h / 2.0
            val ax = if (vertical) x - DOT - 3.0 - k else x + 3.0
            val ay = if (vertical) y else y + DOT + 3.0 + k
            val reach = HALF * w + k
            val top = if (flip) ay - reach else ay - k
            val bottom = if (flip) ay + k else ay + reach
            return Box(ax - reach, top, reach + k, bottom - top)
        }
        val cx = if (vertical) x - DOT - 6.0 - w / 2.0 else x
        val cy = if (vertical) y else y + DOT + 6.0 + h / 2.0
        return Box(cx - w / 2.0, cy - h / 2.0, w, h)
    }

    /** The anchor a turned id turns about. */
    private fun labelAnchor(label: Label, x: Double, y: Double, vertical: Boolean): Point {
        val k = HALF * label.height / 2.0
        return if (vertical) Point(x - DOT - 3.0 - k, y) else Point(x + 3.0, y + DOT + 3.0 + k)
    }

    /** Each tag's flag box: beside the lane in a row (down), or stacked over the commit with the first furthest out (across). */
    private fun tagBoxes(tags: List<Label>, x: Double, y: Double, vertical: Boolean): List<Box> {
        val out = arrayOfNulls<Box>(tags.size)
        var offset = DOT + TAG_GAP
        var t = if (vertical) 0 else tags.size - 1
        while (t >= 0 && t < tags.size) {
            val tag = tags[t]
            val w = tagWidth(tag)
            val h = tag.height
            val left = if (vertical) x + offset else x - w / 2.0
            val cy = if (vertical) y else y - offset - h / 2.0
            offset += if (vertical) w + 4.0 else h + 3.0
            out[t] = Box(left, cy - h / 2.0, w, h)
            t += if (vertical) 1 else -1
        }
        val list = ArrayList<Box>(tags.size)
        for (box in out) if (box != null) list.add(box)
        return list
    }

    // ---- The scene ----

    fun scene(
        model: GitGraphModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult {
        val texts = measure(model, measurer, theme, control) ?: return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        val pad = theme.metrics.diagramPadding
        val budget = viewport.budget(theme.metrics.fontSize)
        var direction = model.direction
        var placed = place(model, texts, direction, pad)
        var layouts = 1
        val adaptations = ArrayList<String>()
        var decision = AdaptationDecision.NONE
        val flip = FlipPolicy.of(policy == LayoutPolicy.ADAPTIVE && GitGraphFamily.canFlip(model), budget, viewport.streaming, prior)
        if (flip.tries(placed.width)) {
            val down = place(model, texts, FlowDirection.TB, pad)
            layouts++
            if (flip.narrower(down.width, placed.width)) {
                placed = down
                direction = FlowDirection.TB
                adaptations.add(Adaptations.FLIP_DIRECTION)
                decision = AdaptationDecision.FLIPPED
            }
        }
        if (!control.charge(model.commits.size.toLong() + 1)) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        val size = theme.metrics.fontSize
        val floor = viewport.widthClass.floor
        val fitTextSize = if (!viewport.widthClass.isBounded || !(placed.width > floor)) size else size * (floor / placed.width)
        val report = AdaptationReport(
            adaptations, texts.fallback, policy, viewport.widthClass, direction, null, 0,
            placed.width <= budget, fitTextSize, layouts, layouts, decision,
        )
        return SceneResult(build(model, texts, placed, theme, report, control), emptyList())
    }

    private fun build(model: GitGraphModel, texts: Measured, p: Placed, theme: Theme, report: AdaptationReport, control: Control): Scene {
        val g = theme.geometry
        val dx = p.dx
        val dy = p.dy
        val vertical = p.vertical
        val flip = p.flip
        val rotate = model.config.rotateCommitLabel
        val laneCount = model.branches.size
        fun px(mm: Double, c: Double): Double = (if (vertical) c else mm) + dx
        fun py(mm: Double, c: Double): Double = (if (vertical) (if (flip) -mm else mm) else c) + dy
        fun at(k: Int): Double = if (laneCount > 0) p.cross[p.lane[k]] else 0.0
        val nodeBorder = tok(Tokens.NODE_BORDER)
        val mainBkg = tok(Tokens.MAIN_BKG)
        val shadow = tok(Tokens.SHADOW_COLOR)
        val sx = g.shadowOffsetX
        val sy = g.shadowOffsetY
        val thin = 1.0

        val laneOps = ArrayList<DrawOp>()
        val curveOps = ArrayList<DrawOp>()
        val lineOps = ArrayList<DrawOp>()
        val commitOps = ArrayList<DrawOp>()
        val commitElements = ArrayList<SceneElement>(model.commits.size)
        val linkElements = ArrayList<SceneElement>()
        val branchElements = ArrayList<SceneElement>()

        // Branch lanes and their labels.
        if (model.config.showBranches) {
            for (i in 0 until laneCount) {
                val branch = model.branches[i]
                val c = p.cross[i]
                val ops = ArrayList<DrawOp>()
                val x0 = px(-LABEL_GAP, c)
                val y0 = py(-LABEL_GAP, c)
                val x1 = px(p.end + TAIL, c)
                val y1 = py(p.end + TAIL, c)
                ops.add(
                    DrawOp.Path(
                        listOf(PathCommand.MoveTo(x0, y0), PathCommand.LineTo(x1, y1)), null,
                        Stroke(tok(COMMIT_LINE), g.strokeWidth, listOf(4.0, 2.0)),
                    ),
                )
                var bounds = Box(minOf(x0, x1), minOf(y0, y1), kotlin.math.abs(x1 - x0), kotlin.math.abs(y1 - y0))
                var hit: HitShape = HitShape.Polyline(listOf(Point(x0, y0), Point(x1, y1)), g.strokeWidth / 2.0)
                val name = texts.names[i]
                if (name != null) {
                    val local = branchLabelBox(name, c, vertical, flip)
                    val box = Box(local.x + dx, local.y + dy, local.width, local.height)
                    val slot = colorIndex(i, LABEL_COLORS)
                    val fill = if (slot == 0) mainBkg else tok(branchLabelFill(slot % Tokens.CLUSTER_SLOTS))
                    val border = if (slot == 0) nodeBorder else tok(Tokens.clusterBorder(slot % Tokens.CLUSTER_SLOTS))
                    ops.add(DrawOp.Rect(box.x + sx, box.y + sy, box.width, box.height, 0.0, shadow, null))
                    ops.add(DrawOp.Rect(box.x, box.y, box.width, box.height, 0.0, fill, Stroke(border, g.strokeWidth, emptyList())))
                    ops.add(SceneText.centered(name.request, name.measured, box.x + box.width / 2.0, box.y + box.height / 2.0, nodeBorder))
                    bounds = union(bounds, box)
                    hit = HitShape.RoundedRect(box, 0.0)
                }
                laneOps.add(DrawOp.Group(branch.elementId, ops))
                branchElements.add(
                    SceneElement(branch.elementId, ElementKind.CLUSTER, bounds, hit, null, "Branch " + branch.name, 0, null, branch.range ?: NO_RANGE),
                )
            }
        }

        // Lines from each parent.
        val links = GitGraphFamily.links(model)
        val linksOf = HashMap<Int, ArrayList<Int>>() // lookup only, never iterated
        for (n in links.indices) {
            val link = links[n]
            val child = link.child
            val parent = link.parent
            val commit = model.commits[child]
            val c2 = at(child)
            val m2 = p.m[child]
            val c1 = at(parent)
            val m1 = p.m[parent]
            val cmds = ArrayList<PathCommand>()
            val points = ArrayList<Point>()
            fun move(mm: Double, c: Double) {
                cmds.add(PathCommand.MoveTo(px(mm, c), py(mm, c)))
                points.add(Point(px(mm, c), py(mm, c)))
            }
            fun line(mm: Double, c: Double) {
                cmds.add(PathCommand.LineTo(px(mm, c), py(mm, c)))
                points.add(Point(px(mm, c), py(mm, c)))
            }
            fun curve(ma: Double, ca: Double, mb: Double, cb: Double, mm: Double, c: Double) {
                val x0 = points[points.size - 1].x
                val y0 = points[points.size - 1].y
                val x1 = px(ma, ca)
                val y1 = py(ma, ca)
                val x2 = px(mb, cb)
                val y2 = py(mb, cb)
                val x3 = px(mm, c)
                val y3 = py(mm, c)
                cmds.add(PathCommand.CubicTo(x1, y1, x2, y2, x3, y3))
                // Points on the curve, for the tap area.
                for (q in 1..3) {
                    val t = q / 4.0
                    val u = 1.0 - t
                    val a = u * u * u
                    val bb = 3.0 * u * u * t
                    val cc = 3.0 * u * t * t
                    val d = t * t * t
                    points.add(Point(a * x0 + bb * x1 + cc * x2 + d * x3, a * y0 + bb * y1 + cc * y2 + d * y3))
                }
                points.add(Point(x3, y3))
            }
            move(m1, c1)
            val lane2 = p.lane[child]
            val lane1 = p.lane[parent]
            val merged = link.index > 0 && commit.type == GitCommitType.MERGE
            val picked = link.index > 0 && !merged
            val straight = lane1 == lane2
            if (straight) {
                line(m2, c2)
            } else if (m2 <= m1) {
                val mid = (m1 + m2) / 2.0
                curve(mid, c1, mid, c2, m2, c2)
            } else if (!merged && !busy(p, lane2, m1, m2)) {
                // Leaves the parent at once and runs along the child's lane.
                val s = minOf(CURVE, m2 - m1)
                curve(m1 + s / 2.0, c1, m1 + s / 2.0, c2, m1 + s, c2)
                line(m2, c2)
            } else {
                // Turns in just before the child, or before its tags when it comes from their side.
                val to = if (lane1 < lane2 && m2 - p.lead[child] > m1) m2 - p.lead[child] else m2
                var s = minOf(CURVE, to - m1)
                var along = c1
                if (!merged || busy(p, lane1, m1, m2)) {
                    // Neither lane is free to run along. Between two lanes, past the ids of one and
                    // before the tags of the next, a strip stays empty, and the line takes that.
                    along = if (c1 > c2) c2 + p.hi[lane2] + GAP / 2.0 else c2 - p.lo[lane2] - GAP / 2.0
                    s = minOf(CURVE, (to - m1) / 2.0)
                    curve(m1 + s / 2.0, c1, m1 + s / 2.0, along, m1 + s, along)
                }
                line(to - s, along)
                curve(to - s / 2.0, along, to - s / 2.0, c2, to, c2)
                if (to < m2) line(m2, c2)
            }
            val color = laneColor(if (merged) lane1 else lane2)
            val stroke = Stroke(color, g.strokeWidth, if (picked) listOf(4.0, 3.0) else emptyList())
            val group = DrawOp.Group(link.elementId, listOf(DrawOp.Path(cmds, null, stroke)))
            if (straight) lineOps.add(group) else curveOps.add(group)
            val parentCommit = model.commits[parent]
            val kind = if (merged) ", merge" else if (picked) ", cherry-pick" else ""
            linkElements.add(
                SceneElement(
                    link.elementId, ElementKind.EDGE, boundsOf(points), HitShape.Polyline(points, g.strokeWidth / 2.0), null,
                    parentCommit.id + " to " + commit.id + kind, 0, null, commit.range,
                ),
            )
            linksOf.getOrPut(child) { ArrayList() }.add(n)
        }

        // The commits, with their ids and tags.
        for (k in model.commits.indices) {
            val commit = model.commits[k]
            val x = px(p.m[k], at(k))
            val y = py(p.m[k], at(k))
            val ops = ArrayList<DrawOp>()
            symbol(commit, p.lane[k], x, y, ops, g.strokeWidth, thin)
            var bounds = Box(x - DOT - 1.0, y - DOT - 1.0, 2.0 * DOT + 2.0, 2.0 * DOT + 2.0)
            val label = texts.ids[k]
            if (label != null) {
                val localX = x - dx
                val localY = y - dy
                val extent = labelExtent(label, localX, localY, vertical, flip, rotate)
                bounds = union(bounds, Box(extent.x + dx, extent.y + dy, extent.width, extent.height))
                if (rotate) {
                    val anchor = labelAnchor(label, localX, localY, vertical)
                    val ax = anchor.x + dx
                    val ay = anchor.y + dy
                    val t = SceneText.centered(label.request, label.measured, ax - label.width / 2.0, ay, nodeBorder)
                    ops.add(DrawOp.Text(t.text, t.size, t.weight, t.color, t.box, t.lines, t.spans, t.direction, TextRotation(if (flip) 45.0 else -45.0, ax, ay)))
                } else {
                    ops.add(SceneText.centered(label.request, label.measured, extent.x + dx + extent.width / 2.0, extent.y + dy + extent.height / 2.0, nodeBorder))
                }
            }
            val tags = texts.tags[k]
            val boxes = tagBoxes(tags, x - dx, y - dy, vertical)
            for (t in tags.indices) {
                val tag = tags[t]
                val local = boxes[t]
                val left = local.x + dx
                val top = local.y + dy
                val w = local.width
                val h = local.height
                val cy = top + h / 2.0
                val flag = listOf(
                    PathCommand.MoveTo(left, cy), PathCommand.LineTo(left + NOTCH, top), PathCommand.LineTo(left + w, top),
                    PathCommand.LineTo(left + w, top + h), PathCommand.LineTo(left + NOTCH, top + h), PathCommand.Close,
                )
                // No shadow: Mermaid's tag rule names a filter (`#drop-shadow`) its git graphs never define.
                ops.add(DrawOp.Path(flag, mainBkg, Stroke(nodeBorder, thin, emptyList())))
                ops.add(DrawOp.Ellipse(left + NOTCH, cy, 1.5, 1.5, tok(TEXT), null))
                ops.add(SceneText.centered(tag.request, tag.measured, left + NOTCH + 4.0 + tag.width / 2.0, cy, tok(TAG_TEXT)))
                bounds = union(bounds, Box(left, top, w, h))
            }
            commitOps.add(DrawOp.Group(commit.elementId, ops))
            val parent = if (model.config.showBranches && laneCount > 0) model.branches[p.lane[k]].elementId else null
            commitElements.add(
                SceneElement(
                    commit.elementId, ElementKind.NODE, bounds, HitShape.Ellipse(x, y, DOT + 2.0, DOT + 2.0), null,
                    speakable(model, commit), 0, parent, commit.range,
                ),
            )
        }

        // A branch's element holds its commits, ids and tags too, so each commit is inside the branch it is in.
        if (model.config.showBranches) {
            for (k in commitElements.indices) {
                val l = p.lane[k]
                if (l >= branchElements.size) continue
                val b = branchElements[l]
                branchElements[l] = SceneElement(
                    b.id, b.kind, union(b.bounds, commitElements[k].bounds), b.hitShape, b.labelBounds, b.accessibilityLabel,
                    b.accessibilityOrder, b.parent, b.sourceRange,
                )
            }
        }

        val ops = ArrayList<DrawOp>()
        val title = texts.title
        if (title != null) {
            ops.add(SceneText.centered(title.request, title.measured, p.width / 2.0, theme.metrics.diagramPadding + title.height / 2.0, tok(TEXT)))
        }
        ops.addAll(laneOps)
        ops.addAll(curveOps)
        ops.addAll(lineOps)
        ops.addAll(commitOps)

        // Reading order: the branches, then each commit followed by the lines into it.
        val elements = ArrayList<SceneElement>(commitElements.size + linkElements.size + branchElements.size)
        var order = 0
        val branchOrder = IntArray(branchElements.size)
        for (i in branchElements.indices) branchOrder[i] = order++
        val commitOrder = IntArray(commitElements.size)
        val linkOrder = IntArray(linkElements.size)
        for (k in commitElements.indices) {
            commitOrder[k] = order++
            val into = linksOf[k] ?: continue
            for (n in into) linkOrder[n] = order++
        }
        for (k in commitElements.indices) elements.add(withOrder(commitElements[k], commitOrder[k]))
        for (n in linkElements.indices) elements.add(withOrder(linkElements[n], linkOrder[n]))
        for (i in branchElements.indices) elements.add(withOrder(branchElements[i], branchOrder[i]))

        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) source.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, source, control)
        val dark = palette(theme, true, source, control)
        return Scene(p.width, p.height, light, dark, ops, elements, report, model.accTitle ?: model.drawnTitle, model.accDescr, source)
    }

    /** Whether a commit of [lane] sits strictly between [from] and [to] along the main axis. */
    private fun busy(p: Placed, lane: Int, from: Double, to: Double): Boolean {
        val list = p.taken[lane]
        var low = 0
        var high = list.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (list[mid] <= from) low = mid + 1 else high = mid
        }
        return low < list.size && list[low] < to
    }

    /**
     * A commit's symbol, as Mermaid's redux themes draw it at (x, y): a dot; a ring for a merge; a dot
     * crossed out for a reversed commit; a square with a hole for a highlighted one (outlined on the
     * main branch); a cherry-pick in `nodeBorder` with two cherries on their stalks.
     */
    private fun symbol(commit: GitCommit, lane: Int, x: Double, y: Double, ops: MutableList<DrawOp>, width: Double, thin: Double) {
        val color = laneColor(lane)
        val mainBkg = tok(Tokens.MAIN_BKG)
        val nodeBorder = tok(Tokens.NODE_BORDER)
        when (commit.symbol) {
            GitCommitType.HIGHLIGHT -> {
                val outerFill = if (lane == 0) mainBkg else color
                ops.add(DrawOp.Rect(x - DOT, y - DOT, 2.0 * DOT, 2.0 * DOT, 0.0, outerFill, Stroke(color, thin, emptyList())))
                ops.add(DrawOp.Rect(x - 4.0, y - 4.0, 8.0, 8.0, 0.0, mainBkg, Stroke(mainBkg, thin, emptyList())))
            }
            GitCommitType.CHERRY_PICK -> {
                ops.add(DrawOp.Ellipse(x, y, DOT, DOT, nodeBorder, null))
                ops.add(DrawOp.Ellipse(x - 3.0, y + 2.0, 2.5, 2.5, mainBkg, null))
                ops.add(DrawOp.Ellipse(x + 3.0, y + 2.0, 2.5, 2.5, mainBkg, null))
                ops.add(
                    DrawOp.Path(
                        listOf(
                            PathCommand.MoveTo(x + 3.0, y + 1.0), PathCommand.LineTo(x, y - 5.0),
                            PathCommand.MoveTo(x - 3.0, y + 1.0), PathCommand.LineTo(x, y - 5.0),
                        ),
                        null, Stroke(mainBkg, thin, emptyList()),
                    ),
                )
            }
            else -> {
                ops.add(DrawOp.Ellipse(x, y, DOT, DOT, color, Stroke(color, thin, emptyList())))
                if (commit.symbol == GitCommitType.MERGE) {
                    ops.add(DrawOp.Ellipse(x, y, 5.0, 5.0, mainBkg, Stroke(mainBkg, thin, emptyList())))
                }
                if (commit.symbol == GitCommitType.REVERSE) {
                    ops.add(
                        DrawOp.Path(
                            listOf(
                                PathCommand.MoveTo(x - 4.0, y - 4.0), PathCommand.LineTo(x + 4.0, y + 4.0),
                                PathCommand.MoveTo(x - 4.0, y + 4.0), PathCommand.LineTo(x + 4.0, y - 4.0),
                            ),
                            null, Stroke(mainBkg, width, emptyList()),
                        ),
                    )
                }
            }
        }
    }

    /** What a screen reader says for a commit. */
    private fun speakable(model: GitGraphModel, c: GitCommit): String {
        val sb = StringBuilder()
        when (c.type) {
            GitCommitType.MERGE -> {
                sb.append("Merge of ").append(c.mergedBranch ?: "").append(" into ").append(c.branch)
                if (c.customId) sb.append(", ").append(c.id)
            }
            GitCommitType.CHERRY_PICK -> sb.append("Cherry-pick of ").append(c.pickedCommit ?: "").append(" onto ").append(c.branch)
            else -> {
                sb.append("Commit ").append(c.id).append(" on ").append(c.branch)
                if (c.message.isNotEmpty()) sb.append(": ").append(c.message)
            }
        }
        when (c.symbol) {
            GitCommitType.REVERSE -> sb.append(", reverse")
            GitCommitType.HIGHLIGHT -> sb.append(", highlighted")
            else -> {}
        }
        if (c.tags.isNotEmpty()) {
            sb.append(if (c.tags.size == 1) ", tag " else ", tags ")
            for (t in c.tags.indices) {
                if (t > 0) sb.append(", ")
                sb.append(c.tags[t])
            }
        }
        return sb.toString()
    }

    private fun withOrder(e: SceneElement, order: Int): SceneElement =
        SceneElement(e.id, e.kind, e.bounds, e.hitShape, e.labelBounds, e.accessibilityLabel, order, e.parent, e.sourceRange, e.click, e.tooltip)

    private fun union(a: Box, b: Box): Box {
        val x0 = minOf(a.x, b.x)
        val y0 = minOf(a.y, b.y)
        val x1 = maxOf(a.x + a.width, b.x + b.width)
        val y1 = maxOf(a.y + a.height, b.y + b.height)
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    private fun boundsOf(points: List<Point>): Box {
        var x0 = Double.POSITIVE_INFINITY
        var y0 = Double.POSITIVE_INFINITY
        var x1 = Double.NEGATIVE_INFINITY
        var y1 = Double.NEGATIVE_INFINITY
        for (pt in points) {
            if (pt.x < x0) x0 = pt.x
            if (pt.y < y0) y0 = pt.y
            if (pt.x > x1) x1 = pt.x
            if (pt.y > y1) y1 = pt.y
        }
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    private val NO_RANGE = SourceRange(0, 0, 1, 1, 1, 1)

    // ---- The size guess ----

    /**
     * The layout itself on counted text (see [measure]): commits spaced along the main axis by what
     * hangs off them (or by their parent chains, with `parallelCommits`), lanes spaced across by
     * their ids, tags and branch labels, the title above, Pele's padding; under
     * [LayoutPolicy.ADAPTIVE], turned down when across does not fit and down is narrower, as the
     * scene does.
     */
    fun estimate(model: GitGraphModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val theme = Theme.NEO_LITE
        val texts = measure(model, null, theme, Control()) ?: return EstimatedSize.ZERO
        val pad = theme.metrics.diagramPadding
        val authored = place(model, texts, model.direction, pad)
        if (policy == LayoutPolicy.ADAPTIVE && model.direction == FlowDirection.LR &&
            authored.width > viewport.budget(theme.metrics.fontSize)
        ) {
            val turned = place(model, texts, FlowDirection.TB, pad)
            if (turned.width < authored.width) return EstimatedSize(turned.width, turned.height)
        }
        return EstimatedSize(authored.width, authored.height)
    }
}
