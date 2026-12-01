// A git graph's layout and scene: internal. Port changes line by line to GitGraphScene.kt.
// Arithmetic, square roots and rounding only (tools/check-float-ops.sh).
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

enum GitGraphScene {
    private static let dot = 7.0
    private static let step = 44.0
    private static let lane = 44.0
    private static let curveRoom = 36.0
    private static let gap = 8.0
    private static let labelGap = 20.0
    private static let tail = 20.0
    private static let notch = 7.0
    private static let tagGap = 6.0
    private static let half = (0.5).squareRoot()

    /// Mermaid's commit colours cycle through 8 classes (the first the main branch's), its branch labels through 12.
    private static let commitColors = 8
    private static let labelColors = 12

    // Theme tokens: Mermaid's own names, so host and source overrides of them apply.
    static let commitLine = "commitLineColor"
    static let tagText = "tagLabelColor"
    static let textColor = "textColor"

    /// A branch label's fill: `borderColorArray[k]` in light; Mermaid's dark colour themes fill it with `mainBkg`.
    static func branchLabelFill(_ slot: Int) -> String { "gitBranchLabelFill[\(slot)]" }

    private static let tokens = [commitLine, tagText, textColor]

    /// `theme`'s palette for `dark` with the git graph tokens added, resolved with `source` overrides.
    static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ control: Control) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.forScene(dark, source, control)
        var entries: [PaletteEntry] = []
        entries.reserveCapacity(base.entries.count + tokens.count + Tokens.clusterSlots)
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        for t in tokens { entries.append(PaletteEntry(t, resolved.color(t) ?? Rgba(0, 0, 0, 0xff))) }
        entries.append(contentsOf: derived(resolved, dark))
        return Palette(entries)
    }

    /// The tokens a git graph derives from others, from `resolved` for `dark`: each slot's branch label
    /// fill. `ResolvedColors.scenePalette` derives them again when a view resolves host colours.
    static func derived(_ resolved: ResolvedColors, _ dark: Bool) -> [PaletteEntry] {
        var entries: [PaletteEntry] = []
        entries.reserveCapacity(Tokens.clusterSlots)
        let mainBkg = resolved.color(Tokens.mainBkg) ?? Rgba(0xff, 0xff, 0xff, 0xff)
        for k in 0..<Tokens.clusterSlots {
            let slot = resolved.color(Tokens.clusterBorder(k)) ?? mainBkg
            entries.append(PaletteEntry(branchLabelFill(k), dark ? mainBkg : slot))
        }
        return entries
    }

    private static func tok(_ name: String) -> ColorRef { .token(name) }

    /// Mermaid's calcColorIndex with avoidDefaultColor: the main branch 0, the others cycle through 1 to `limit` - 1.
    private static func colorIndex(_ lane: Int, _ limit: Int) -> Int { lane > 0 ? (lane - 1) % (limit - 1) + 1 : 0 }

    /// A lane's commit and line colour.
    private static func laneColor(_ lane: Int) -> ColorRef {
        let k = colorIndex(lane, commitColors)
        return k == 0 ? tok(Tokens.nodeBorder) : tok(Tokens.clusterBorder(k % Tokens.clusterSlots))
    }

    // ---- Measuring ----

    /// One measured text.
    private struct Label {
        let request: TextRequest
        let measured: TextMeasurement
        var width: Double { measured.width }
        var height: Double { measured.height }
        var drawn: Bool { !measured.lines.isEmpty && !request.text.isEmpty }
    }

    /// Every text of `model`, measured once: branch names, commit ids, tags and the title.
    private struct Measured {
        let names: [Label?]
        let ids: [Label?]
        let tags: [[Label]]
        let title: Label?
        let fallback: Bool
    }

    private static let maxText = 4000.0
    private static let branchWeight = 600
    private static let commitWeight = 600
    private static let titleWeight = 700

    /// Measures with `measurer`, or with no measurer (the size guess) by counting: each UTF-16 unit
    /// 0.6 em wide (1.1 times that at weight 600 or more), one line 1.25 em tall, as the test measurer
    /// measures Latin text.
    private static func measure(_ model: GitGraphModel, _ measurer: (any TextMeasurer)?, _ theme: Theme, _ control: Control) -> Measured? {
        let size = theme.metrics.fontSize
        let small = (size * 0.75 + 0.5).rounded(.down)
        let medium = (size * 0.875 + 0.5).rounded(.down)
        var requests: [TextRequest] = []
        var nameAt = [Int](repeating: -1, count: model.branches.count)
        if model.config.showBranches {
            for i in 0..<model.branches.count {
                let name = model.branches[i].name
                if name.isEmpty { continue }
                nameAt[i] = requests.count
                requests.append(TextRequest(name, size: medium, maxWidth: maxText, weight: branchWeight))
            }
        }
        var idAt = [Int](repeating: -1, count: model.commits.count)
        var tagAt: [[Int]] = []
        tagAt.reserveCapacity(model.commits.count)
        for k in 0..<model.commits.count {
            let c = model.commits[k]
            if labelled(model, c) {
                idAt[k] = requests.count
                requests.append(TextRequest(c.id, size: small, maxWidth: maxText, weight: commitWeight))
            }
            var at = [Int](repeating: -1, count: c.tags.count)
            for t in 0..<c.tags.count {
                if c.tags[t].isEmpty { continue }
                at[t] = requests.count
                requests.append(TextRequest(c.tags[t], size: small, maxWidth: maxText))
            }
            tagAt.append(at)
        }
        let title = model.drawnTitle
        let titleAt = title == nil || title?.isEmpty == true ? -1 : requests.count
        if titleAt >= 0 { requests.append(TextRequest(title ?? "", size: size, maxWidth: maxText, weight: titleWeight)) }
        if !control.charge(requests.count) { return nil }
        var fallback = false
        var measured: [TextMeasurement]
        if measurer == nil {
            measured = requests.map { counted($0) }
        } else if let measurer, let m = Planner.measureOnce(measurer, requests) {
            measured = m
        } else {
            fallback = true
            measured = TestTextMeasurer().measure(requests)
        }
        if !control.charge(0) { return nil }
        func label(_ at: Int) -> Label? {
            if at < 0 || at >= requests.count || at >= measured.count { return nil }
            let l = Label(request: requests[at], measured: measured[at])
            return l.drawn ? l : nil
        }
        var names: [Label?] = []
        for i in 0..<model.branches.count { names.append(label(nameAt[i])) }
        var ids: [Label?] = []
        var tags: [[Label]] = []
        for k in 0..<model.commits.count {
            ids.append(label(idAt[k]))
            var list: [Label] = []
            for at in tagAt[k] {
                if let l = label(at) { list.append(l) }
            }
            tags.append(list)
        }
        return Measured(names: names, ids: ids, tags: tags, title: label(titleAt), fallback: fallback)
    }

    private static func counted(_ r: TextRequest) -> TextMeasurement {
        let n = r.text.utf16.count
        let width = Double(n) * r.size * 0.6 * (r.weight >= 600 ? 1.1 : 1.0)
        let height = 1.25 * r.size
        return TextMeasurement(
            width: width, height: height,
            lines: [Line(start: 0, end: n, width: width, ascent: 0.8 * r.size, descent: 0.2 * r.size, baseline: 0.8 * r.size)],
            overflowed: false)
    }

    /// Whether a commit's id is drawn: Mermaid draws none for a cherry-pick, nor for a merge without its own id.
    static func labelled(_ model: GitGraphModel, _ c: GitCommit) -> Bool {
        model.config.showCommitLabel && c.type != .cherryPick && (c.type != .merge || c.customId)
    }

    // ---- Layout ----

    /// Where everything is, in Pele's coordinates (before the shift to the diagram's top-left).
    private struct Placed {
        let vertical: Bool
        let flip: Bool
        let lane: [Int]
        let m: [Double]
        let cross: [Double]
        let lo: [Double]
        let hi: [Double]
        let lead: [Double]
        let end: Double
        let taken: [[Double]]
        let width: Double
        let height: Double
        let dx: Double
        let dy: Double
        let titleHeight: Double
    }

    private struct Bounds {
        var minX = Double.infinity
        var minY = Double.infinity
        var maxX = -Double.infinity
        var maxY = -Double.infinity

        mutating func grow(_ x0: Double, _ y0: Double, _ x1: Double, _ y1: Double) {
            if x0 < minX { minX = x0 }
            if y0 < minY { minY = y0 }
            if x1 > maxX { maxX = x1 }
            if y1 > maxY { maxY = y1 }
        }
    }

    private static func tagWidth(_ tag: Label) -> Double { notch + 4.0 + tag.width + 6.0 }

    private static func place(_ model: GitGraphModel, _ texts: Measured, _ direction: FlowDirection, _ pad: Double) -> Placed {
        let vertical = direction != .lr
        let flip = direction == .bt
        let rotate = model.config.rotateCommitLabel
        var laneOf: [[UInt16]: Int] = [:] // lookup only, never iterated
        for i in 0..<model.branches.count { laneOf[Array(model.branches[i].name.utf16)] = i }
        let laneCount = model.branches.count
        let count = model.commits.count
        var byId: [[UInt16]: Int] = [:] // lookup only, never iterated
        for k in 0..<count { byId[Array(model.commits[k].id.utf16)] = k }
        var laneIndex = [Int](repeating: 0, count: count)
        for k in 0..<count { laneIndex[k] = laneOf[Array(model.commits[k].branch.utf16)] ?? 0 }

        // Room each commit needs along the main axis on either side, and across it towards the
        // previous lane (lo) and the next (hi). Tags sit on one side of a lane and ids on the other.
        var halfRoom = [Double](repeating: 0.0, count: count)
        var tagHalf = [Double](repeating: 0.0, count: count)
        var lo = [Double](repeating: dot, count: laneCount)
        var hi = [Double](repeating: dot, count: laneCount)
        for k in 0..<count {
            let tags = texts.tags[k]
            var tagsMain = 0.0
            var tagsCross = 0.0
            for tag in tags {
                let w = tagWidth(tag)
                if vertical {
                    tagsMain = max(tagsMain, tag.height)
                    tagsCross += w + 4.0
                } else {
                    tagsMain = max(tagsMain, w)
                    tagsCross += tag.height + 3.0
                }
            }
            var labelMain = 0.0
            var labelCross = 0.0
            if let label = texts.ids[k] {
                if rotate {
                    labelCross = 3.0 + half * (label.width + label.height)
                } else {
                    labelMain = vertical ? label.height : label.width
                    labelCross = 6.0 + (vertical ? label.width : label.height)
                }
            }
            halfRoom[k] = max(dot, max(tagsMain / 2.0, labelMain / 2.0))
            tagHalf[k] = tagsMain / 2.0
            let tagSide = dot + (!tags.isEmpty ? tagGap + tagsCross : 0.0)
            let labelSide = dot + labelCross
            if laneCount > 0 {
                let l = laneIndex[k]
                lo[l] = max(lo[l], vertical ? labelSide : tagSide)
                hi[l] = max(hi[l], vertical ? tagSide : labelSide)
            }
        }

        // Across, tags stand over their commit: a line coming down from a lane above joins the
        // commit's lane this far before it, clear of the tags, and the commit is placed far enough
        // along to leave room for that.
        var lead = [Double](repeating: 0.0, count: count)
        if !vertical {
            for k in 0..<count {
                if tagHalf[k] == 0.0 { continue }
                for id in model.commits[k].parents {
                    guard let p = byId[Array(id.utf16)] else { continue }
                    if laneIndex[p] < laneIndex[k] { lead[k] = tagHalf[k] + 4.0 }
                }
            }
        }
        func space(_ p: Int, _ k: Int) -> Double {
            max(step, max(halfRoom[p] + halfRoom[k] + gap, lead[k] > 0.0 ? halfRoom[p] + curveRoom + lead[k] : 0.0))
        }

        var m = [Double](repeating: 0.0, count: count)
        for k in 0..<count {
            if !model.config.parallelCommits {
                m[k] = k == 0 ? 0.0 : m[k - 1] + space(k - 1, k)
                continue
            }
            // Mermaid's parallelCommits: one step after the furthest parent, so branches that grow
            // side by side share positions instead of taking turns.
            var at = 0.0
            for id in model.commits[k].parents {
                guard let p = byId[Array(id.utf16)] else { continue }
                if p >= k { continue }
                at = max(at, m[p] + space(p, k))
            }
            m[k] = at
        }
        var end = 0.0
        for k in 0..<count { end = max(end, m[k]) }

        var cross = [Double](repeating: 0.0, count: laneCount)
        for i in 0..<laneCount {
            let reach: Double
            if let name = texts.names[i] {
                reach = vertical ? name.width / 2.0 + 8.0 : name.height / 2.0 + 2.0
            } else {
                reach = 0.0
            }
            lo[i] = max(lo[i], reach)
            hi[i] = max(hi[i], reach)
            if i > 0 { cross[i] = cross[i - 1] + max(lane, hi[i - 1] + lo[i] + gap) }
        }

        // The extent, as Pele grows it while drawing.
        var b = Bounds()
        func px(_ mm: Double, _ c: Double) -> Double { vertical ? c : mm }
        func py(_ mm: Double, _ c: Double) -> Double { vertical ? (flip ? -mm : mm) : c }
        if model.config.showBranches {
            for i in 0..<laneCount {
                let c = cross[i]
                b.grow(px(-labelGap, c), py(-labelGap, c), px(-labelGap, c), py(-labelGap, c))
                b.grow(px(end + tail, c), py(end + tail, c), px(end + tail, c), py(end + tail, c))
                guard let name = texts.names[i] else { continue }
                let box = branchLabelBox(name, c, vertical, flip)
                b.grow(box.x, box.y, box.x + box.width, box.y + box.height)
            }
        }
        for k in 0..<count {
            let c = laneCount > 0 ? cross[laneIndex[k]] : 0.0
            let x = px(m[k], c)
            let y = py(m[k], c)
            b.grow(x - dot - 1.0, y - dot - 1.0, x + dot + 1.0, y + dot + 1.0)
            if let label = texts.ids[k] {
                let box = labelExtent(label, x, y, vertical, flip, rotate)
                b.grow(box.x, box.y, box.x + box.width, box.y + box.height)
            }
            for box in tagBoxes(texts.tags[k], x, y, vertical) { b.grow(box.x, box.y, box.x + box.width, box.y + box.height) }
        }
        if b.minX > b.maxX { b.grow(0.0, 0.0, 0.0, 0.0) }
        let titleHeight: Double
        if let title = texts.title, title.height > 0.0 {
            titleHeight = title.height + 16.0
        } else {
            titleHeight = 0.0
        }
        let titleWidth = texts.title?.width ?? 0.0
        let inner = max(b.maxX - b.minX, titleWidth)
        let width = (inner + 2.0 * pad).rounded(.up)
        let height = (b.maxY - b.minY + titleHeight + 2.0 * pad).rounded(.up)
        let dx = pad - b.minX + (inner - (b.maxX - b.minX)) / 2.0
        let dy = pad + titleHeight - b.minY

        // Positions of the commits on each lane, to tell whether a line may run along it.
        var taken = [[Double]](repeating: [], count: laneCount)
        if laneCount > 0 {
            for k in 0..<count { taken[laneIndex[k]].append(m[k]) }
        }
        if model.config.parallelCommits {
            // parity: Doubles of commit positions: equal elements cannot be told apart.
            for i in 0..<laneCount { taken[i].sort() }
        }
        return Placed(
            vertical: vertical, flip: flip, lane: laneIndex, m: m, cross: cross, lo: lo, hi: hi, lead: lead, end: end, taken: taken,
            width: width, height: height, dx: dx, dy: dy, titleHeight: titleHeight
        )
    }

    /// A branch label's box: before the lane's start, the name plus 16 across and 4 down.
    private static func branchLabelBox(_ name: Label, _ c: Double, _ vertical: Bool, _ flip: Bool) -> Box {
        let w = name.width + 16.0
        let h = name.height + 4.0
        let along = vertical ? h : w
        let mid = -labelGap - along + along / 2.0
        let cx = vertical ? c : mid
        let cy = vertical ? (flip ? -mid : mid) : c
        return Box(cx - w / 2.0, cy - h / 2.0, w, h)
    }

    /// Where a commit id goes. Turned: its end beside the commit (below it across, left of it down) and
    /// trailing back the way the history came, turned 45 degrees about that end (`labelAnchor`); the
    /// extent is Pele's. Not turned: centred below the commit, or left of it.
    private static func labelExtent(_ label: Label, _ x: Double, _ y: Double, _ vertical: Bool, _ flip: Bool, _ rotate: Bool) -> Box {
        let w = label.width
        let h = label.height
        if rotate {
            let k = half * h / 2.0
            let ax = vertical ? x - dot - 3.0 - k : x + 3.0
            let ay = vertical ? y : y + dot + 3.0 + k
            let reach = half * w + k
            let top = flip ? ay - reach : ay - k
            let bottom = flip ? ay + k : ay + reach
            return Box(ax - reach, top, reach + k, bottom - top)
        }
        let cx = vertical ? x - dot - 6.0 - w / 2.0 : x
        let cy = vertical ? y : y + dot + 6.0 + h / 2.0
        return Box(cx - w / 2.0, cy - h / 2.0, w, h)
    }

    /// The anchor a turned id turns about.
    private static func labelAnchor(_ label: Label, _ x: Double, _ y: Double, _ vertical: Bool) -> Point {
        let k = half * label.height / 2.0
        return vertical ? Point(x - dot - 3.0 - k, y) : Point(x + 3.0, y + dot + 3.0 + k)
    }

    /// Each tag's flag box: beside the lane in a row (down), or stacked over the commit with the first furthest out (across).
    private static func tagBoxes(_ tags: [Label], _ x: Double, _ y: Double, _ vertical: Bool) -> [Box] {
        var out = [Box?](repeating: nil, count: tags.count)
        var offset = dot + tagGap
        var t = vertical ? 0 : tags.count - 1
        while t >= 0 && t < tags.count {
            let tag = tags[t]
            let w = tagWidth(tag)
            let h = tag.height
            let left = vertical ? x + offset : x - w / 2.0
            let cy = vertical ? y : y - offset - h / 2.0
            offset += vertical ? w + 4.0 : h + 3.0
            out[t] = Box(left, cy - h / 2.0, w, h)
            t += vertical ? 1 : -1
        }
        var list: [Box] = []
        for box in out {
            if let box { list.append(box) }
        }
        return list
    }

    // ---- The scene ----

    static func scene(
        _ model: GitGraphModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?
    ) -> SceneResult {
        guard let texts = measure(model, measurer, theme, control) else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        let pad = theme.metrics.diagramPadding
        let budget = viewport.budget(theme.metrics.fontSize)
        var direction = model.direction
        var placed = place(model, texts, direction, pad)
        var layouts = 1
        var adaptations: [String] = []
        var decision = AdaptationDecision.none
        let flip = FlipPolicy.of(
            canFlip: policy == .adaptive && GitGraphFamily.canFlip(model), budget: budget, streaming: viewport.streaming, prior: prior
        )
        if flip.tries(placed.width) {
            let down = place(model, texts, .tb, pad)
            layouts += 1
            if flip.narrower(down.width, placed.width) {
                placed = down
                direction = .tb
                adaptations.append(Adaptations.flipDirection)
                decision = AdaptationDecision.flippedDecision
            }
        }
        if !control.charge(model.commits.count + 1) { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        let size = theme.metrics.fontSize
        let floor = viewport.widthClass.floor
        let fitTextSize = !viewport.widthClass.isBounded || !(placed.width > floor) ? size : size * (floor / placed.width)
        let report = AdaptationReport(
            adaptations, texts.fallback, policy, viewport.widthClass, direction, nil, 0,
            placed.width <= budget, fitTextSize, layouts, layouts, decision
        )
        return SceneResult(build(model, texts, placed, theme, report, control), [])
    }

    private static func build(_ model: GitGraphModel, _ texts: Measured, _ p: Placed, _ theme: Theme, _ report: AdaptationReport, _ control: Control) -> Scene {
        let g = theme.geometry
        let dx = p.dx
        let dy = p.dy
        let vertical = p.vertical
        let flip = p.flip
        let rotate = model.config.rotateCommitLabel
        let laneCount = model.branches.count
        func px(_ mm: Double, _ c: Double) -> Double { (vertical ? c : mm) + dx }
        func py(_ mm: Double, _ c: Double) -> Double { (vertical ? (flip ? -mm : mm) : c) + dy }
        func at(_ k: Int) -> Double { laneCount > 0 ? p.cross[p.lane[k]] : 0.0 }
        let nodeBorder = tok(Tokens.nodeBorder)
        let mainBkg = tok(Tokens.mainBkg)
        let shadow = tok(Tokens.shadowColor)
        let sx = g.shadowOffsetX
        let sy = g.shadowOffsetY
        let thin = 1.0

        var laneOps: [DrawOp] = []
        var curveOps: [DrawOp] = []
        var lineOps: [DrawOp] = []
        var commitOps: [DrawOp] = []
        var commitElements: [SceneElement] = []
        var linkElements: [SceneElement] = []
        var branchElements: [SceneElement] = []

        // Branch lanes and their labels.
        if model.config.showBranches {
            for i in 0..<laneCount {
                let branch = model.branches[i]
                let c = p.cross[i]
                var ops: [DrawOp] = []
                let x0 = px(-labelGap, c)
                let y0 = py(-labelGap, c)
                let x1 = px(p.end + tail, c)
                let y1 = py(p.end + tail, c)
                ops.append(.path(DrawOp.Path([.moveTo(x: x0, y: y0), .lineTo(x: x1, y: y1)], nil, Stroke(tok(commitLine), g.strokeWidth, [4.0, 2.0]))))
                var bounds = Box(min(x0, x1), min(y0, y1), abs(x1 - x0), abs(y1 - y0))
                var hit = HitShape.polyline(HitShape.Polyline([Point(x0, y0), Point(x1, y1)], g.strokeWidth / 2.0))
                if let name = texts.names[i] {
                    let local = branchLabelBox(name, c, vertical, flip)
                    let box = Box(local.x + dx, local.y + dy, local.width, local.height)
                    let slot = colorIndex(i, labelColors)
                    let fill = slot == 0 ? mainBkg : tok(branchLabelFill(slot % Tokens.clusterSlots))
                    let border = slot == 0 ? nodeBorder : tok(Tokens.clusterBorder(slot % Tokens.clusterSlots))
                    ops.append(.rect(DrawOp.Rect(box.x + sx, box.y + sy, box.width, box.height, 0.0, shadow, nil)))
                    ops.append(.rect(DrawOp.Rect(box.x, box.y, box.width, box.height, 0.0, fill, Stroke(border, g.strokeWidth, []))))
                    ops.append(
                        .text(SceneText.centered(name.request, name.measured, centerX: box.x + box.width / 2.0, centerY: box.y + box.height / 2.0, color: nodeBorder))
                    )
                    bounds = union(bounds, box)
                    hit = .roundedRect(HitShape.RoundedRect(box, 0.0))
                }
                laneOps.append(.group(DrawOp.Group(branch.elementId, ops)))
                branchElements.append(SceneElement(branch.elementId, .cluster, bounds, hit, nil, "Branch " + branch.name, 0, nil, branch.range ?? noRange))
            }
        }

        // Lines from each parent.
        let links = GitGraphFamily.links(model)
        var linksOf = [[Int]](repeating: [], count: model.commits.count)
        for n in 0..<links.count {
            let link = links[n]
            let child = link.child
            let parent = link.parent
            let commit = model.commits[child]
            let c2 = at(child)
            let m2 = p.m[child]
            let c1 = at(parent)
            let m1 = p.m[parent]
            var cmds: [PathCommand] = []
            var points: [Point] = []
            func move(_ mm: Double, _ c: Double) {
                cmds.append(.moveTo(x: px(mm, c), y: py(mm, c)))
                points.append(Point(px(mm, c), py(mm, c)))
            }
            func line(_ mm: Double, _ c: Double) {
                cmds.append(.lineTo(x: px(mm, c), y: py(mm, c)))
                points.append(Point(px(mm, c), py(mm, c)))
            }
            func curve(_ ma: Double, _ ca: Double, _ mb: Double, _ cb: Double, _ mm: Double, _ c: Double) {
                let last = points.last ?? Point(0.0, 0.0)
                let x0 = last.x
                let y0 = last.y
                let x1 = px(ma, ca)
                let y1 = py(ma, ca)
                let x2 = px(mb, cb)
                let y2 = py(mb, cb)
                let x3 = px(mm, c)
                let y3 = py(mm, c)
                cmds.append(.cubicTo(x1: x1, y1: y1, x2: x2, y2: y2, x: x3, y: y3))
                // Points on the curve, for the tap area.
                for q in 1...3 {
                    let t = Double(q) / 4.0
                    let u = 1.0 - t
                    let a = u * u * u
                    let bb = 3.0 * u * u * t
                    let cc = 3.0 * u * t * t
                    let d = t * t * t
                    points.append(Point(a * x0 + bb * x1 + cc * x2 + d * x3, a * y0 + bb * y1 + cc * y2 + d * y3))
                }
                points.append(Point(x3, y3))
            }
            move(m1, c1)
            let lane2 = p.lane[child]
            let lane1 = p.lane[parent]
            let merged = link.index > 0 && commit.type == .merge
            let picked = link.index > 0 && !merged
            let straight = lane1 == lane2
            if straight {
                line(m2, c2)
            } else if m2 <= m1 {
                let mid = (m1 + m2) / 2.0
                curve(mid, c1, mid, c2, m2, c2)
            } else if !merged && !busy(p, lane2, m1, m2) {
                // Leaves the parent at once and runs along the child's lane.
                let s = min(curveRoom, m2 - m1)
                curve(m1 + s / 2.0, c1, m1 + s / 2.0, c2, m1 + s, c2)
                line(m2, c2)
            } else {
                // Turns in just before the child, or before its tags when it comes from their side.
                let to = lane1 < lane2 && m2 - p.lead[child] > m1 ? m2 - p.lead[child] : m2
                var s = min(curveRoom, to - m1)
                var along = c1
                if !merged || busy(p, lane1, m1, m2) {
                    // Neither lane is free to run along. Between two lanes, past the ids of one and
                    // before the tags of the next, a strip stays empty, and the line takes that.
                    along = c1 > c2 ? c2 + p.hi[lane2] + gap / 2.0 : c2 - p.lo[lane2] - gap / 2.0
                    s = min(curveRoom, (to - m1) / 2.0)
                    curve(m1 + s / 2.0, c1, m1 + s / 2.0, along, m1 + s, along)
                }
                line(to - s, along)
                curve(to - s / 2.0, along, to - s / 2.0, c2, to, c2)
                if to < m2 { line(m2, c2) }
            }
            let color = laneColor(merged ? lane1 : lane2)
            let stroke = Stroke(color, g.strokeWidth, picked ? [4.0, 3.0] : [])
            let group = DrawOp.group(DrawOp.Group(link.elementId, [.path(DrawOp.Path(cmds, nil, stroke))]))
            if straight {
                lineOps.append(group)
            } else {
                curveOps.append(group)
            }
            let parentCommit = model.commits[parent]
            let kind = merged ? ", merge" : (picked ? ", cherry-pick" : "")
            linkElements.append(
                SceneElement(
                    link.elementId, .edge, boundsOf(points), .polyline(HitShape.Polyline(points, g.strokeWidth / 2.0)), nil,
                    parentCommit.id + " to " + commit.id + kind, 0, nil, commit.range
                )
            )
            linksOf[child].append(n)
        }

        // The commits, with their ids and tags.
        for k in 0..<model.commits.count {
            let commit = model.commits[k]
            let x = px(p.m[k], at(k))
            let y = py(p.m[k], at(k))
            var ops: [DrawOp] = []
            symbol(commit, p.lane[k], x, y, &ops, g.strokeWidth, thin)
            var bounds = Box(x - dot - 1.0, y - dot - 1.0, 2.0 * dot + 2.0, 2.0 * dot + 2.0)
            if let label = texts.ids[k] {
                let localX = x - dx
                let localY = y - dy
                let extent = labelExtent(label, localX, localY, vertical, flip, rotate)
                bounds = union(bounds, Box(extent.x + dx, extent.y + dy, extent.width, extent.height))
                if rotate {
                    let anchor = labelAnchor(label, localX, localY, vertical)
                    let ax = anchor.x + dx
                    let ay = anchor.y + dy
                    let t = SceneText.centered(label.request, label.measured, centerX: ax - label.width / 2.0, centerY: ay, color: nodeBorder)
                    ops.append(
                        .text(DrawOp.Text(t.text, t.size, t.weight, t.color, t.box, t.lines, t.spans, t.direction, rotation: TextRotation(flip ? 45.0 : -45.0, ax, ay)))
                    )
                } else {
                    ops.append(
                        .text(
                            SceneText.centered(
                                label.request, label.measured, centerX: extent.x + dx + extent.width / 2.0, centerY: extent.y + dy + extent.height / 2.0,
                                color: nodeBorder
                            )
                        )
                    )
                }
            }
            let tags = texts.tags[k]
            let boxes = tagBoxes(tags, x - dx, y - dy, vertical)
            for t in 0..<min(tags.count, boxes.count) {
                let tag = tags[t]
                let local = boxes[t]
                let left = local.x + dx
                let top = local.y + dy
                let w = local.width
                let h = local.height
                let cy = top + h / 2.0
                let flag: [PathCommand] = [
                    .moveTo(x: left, y: cy), .lineTo(x: left + notch, y: top), .lineTo(x: left + w, y: top),
                    .lineTo(x: left + w, y: top + h), .lineTo(x: left + notch, y: top + h), .close,
                ]
                // No shadow: Mermaid's tag rule names a filter (`#drop-shadow`) its git graphs never define.
                ops.append(.path(DrawOp.Path(flag, mainBkg, Stroke(nodeBorder, thin, []))))
                ops.append(.ellipse(DrawOp.Ellipse(left + notch, cy, 1.5, 1.5, tok(textColor), nil)))
                ops.append(
                    .text(SceneText.centered(tag.request, tag.measured, centerX: left + notch + 4.0 + tag.width / 2.0, centerY: cy, color: tok(tagText)))
                )
                bounds = union(bounds, Box(left, top, w, h))
            }
            commitOps.append(.group(DrawOp.Group(commit.elementId, ops)))
            let parent = model.config.showBranches && laneCount > 0 ? model.branches[p.lane[k]].elementId : nil
            commitElements.append(
                SceneElement(
                    commit.elementId, .node, bounds, .ellipse(HitShape.Ellipse(x, y, dot + 2.0, dot + 2.0)), nil, speakable(commit), 0, parent,
                    commit.range
                )
            )
        }

        // A branch's element holds its commits, ids and tags too, so each commit is inside the branch it is in.
        if model.config.showBranches {
            for k in 0..<commitElements.count {
                let l = p.lane[k]
                if l >= branchElements.count { continue }
                let b = branchElements[l]
                branchElements[l] = SceneElement(
                    b.id, b.kind, union(b.bounds, commitElements[k].bounds), b.hitShape, b.labelBounds, b.accessibilityLabel,
                    b.accessibilityOrder, b.parent, b.sourceRange
                )
            }
        }

        var ops: [DrawOp] = []
        if let title = texts.title {
            ops.append(
                .text(
                    SceneText.centered(
                        title.request, title.measured, centerX: p.width / 2.0, centerY: theme.metrics.diagramPadding + title.height / 2.0,
                        color: tok(textColor)
                    )
                )
            )
        }
        ops.append(contentsOf: laneOps)
        ops.append(contentsOf: curveOps)
        ops.append(contentsOf: lineOps)
        ops.append(contentsOf: commitOps)

        // Reading order: the branches, then each commit followed by the lines into it.
        var elements: [SceneElement] = []
        elements.reserveCapacity(commitElements.count + linkElements.count + branchElements.count)
        var order = 0
        var branchOrder = [Int](repeating: 0, count: branchElements.count)
        for i in 0..<branchElements.count {
            branchOrder[i] = order
            order += 1
        }
        var commitOrder = [Int](repeating: 0, count: commitElements.count)
        var linkOrder = [Int](repeating: 0, count: linkElements.count)
        for k in 0..<commitElements.count {
            commitOrder[k] = order
            order += 1
            for n in linksOf[k] {
                linkOrder[n] = order
                order += 1
            }
        }
        for k in 0..<commitElements.count { elements.append(withOrder(commitElements[k], commitOrder[k])) }
        for n in 0..<linkElements.count { elements.append(withOrder(linkElements[n], linkOrder[n])) }
        for i in 0..<branchElements.count { elements.append(withOrder(branchElements[i], branchOrder[i])) }

        var source: [ThemeOverride] = []
        for v in theme.sources.variables(model.themeVariables) { source.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let light = palette(theme, false, source, control)
        let dark = palette(theme, true, source, control)
        return Scene(
            p.width, p.height, light, dark, ops, elements, report, accessibilityTitle: model.accTitle ?? model.drawnTitle,
            accessibilityDescription: model.accDescr, sourceTheme: source
        )
    }

    /// Whether a commit of `lane` sits strictly between `from` and `to` along the main axis.
    private static func busy(_ p: Placed, _ lane: Int, _ from: Double, _ to: Double) -> Bool {
        let list = p.taken[lane]
        var low = 0
        var high = list.count
        while low < high {
            let mid = (low + high) >> 1
            if list[mid] <= from { low = mid + 1 } else { high = mid }
        }
        return low < list.count && list[low] < to
    }

    /// A commit's symbol, as Mermaid's redux themes draw it at (x, y): a dot; a ring for a merge; a dot
    /// crossed out for a reversed commit; a square with a hole for a highlighted one (outlined on the
    /// main branch); a cherry-pick in `nodeBorder` with two cherries on their stalks.
    private static func symbol(_ commit: GitCommit, _ lane: Int, _ x: Double, _ y: Double, _ ops: inout [DrawOp], _ width: Double, _ thin: Double) {
        let color = laneColor(lane)
        let mainBkg = tok(Tokens.mainBkg)
        let nodeBorder = tok(Tokens.nodeBorder)
        switch commit.symbol {
        case .highlight:
            let outerFill = lane == 0 ? mainBkg : color
            ops.append(.rect(DrawOp.Rect(x - dot, y - dot, 2.0 * dot, 2.0 * dot, 0.0, outerFill, Stroke(color, thin, []))))
            ops.append(.rect(DrawOp.Rect(x - 4.0, y - 4.0, 8.0, 8.0, 0.0, mainBkg, Stroke(mainBkg, thin, []))))
        case .cherryPick:
            ops.append(.ellipse(DrawOp.Ellipse(x, y, dot, dot, nodeBorder, nil)))
            ops.append(.ellipse(DrawOp.Ellipse(x - 3.0, y + 2.0, 2.5, 2.5, mainBkg, nil)))
            ops.append(.ellipse(DrawOp.Ellipse(x + 3.0, y + 2.0, 2.5, 2.5, mainBkg, nil)))
            ops.append(
                .path(
                    DrawOp.Path(
                        [.moveTo(x: x + 3.0, y: y + 1.0), .lineTo(x: x, y: y - 5.0), .moveTo(x: x - 3.0, y: y + 1.0), .lineTo(x: x, y: y - 5.0)],
                        nil, Stroke(mainBkg, thin, [])
                    )
                )
            )
        default:
            ops.append(.ellipse(DrawOp.Ellipse(x, y, dot, dot, color, Stroke(color, thin, []))))
            if commit.symbol == .merge {
                ops.append(.ellipse(DrawOp.Ellipse(x, y, 5.0, 5.0, mainBkg, Stroke(mainBkg, thin, []))))
            }
            if commit.symbol == .reverse {
                ops.append(
                    .path(
                        DrawOp.Path(
                            [.moveTo(x: x - 4.0, y: y - 4.0), .lineTo(x: x + 4.0, y: y + 4.0), .moveTo(x: x - 4.0, y: y + 4.0), .lineTo(x: x + 4.0, y: y - 4.0)],
                            nil, Stroke(mainBkg, width, [])
                        )
                    )
                )
            }
        }
    }

    /// What a screen reader says for a commit.
    private static func speakable(_ c: GitCommit) -> String {
        var s = ""
        switch c.type {
        case .merge:
            s += "Merge of " + (c.mergedBranch ?? "") + " into " + c.branch
            if c.customId { s += ", " + c.id }
        case .cherryPick:
            s += "Cherry-pick of " + (c.pickedCommit ?? "") + " onto " + c.branch
        default:
            s += "Commit " + c.id + " on " + c.branch
            if !c.message.isEmpty { s += ": " + c.message }
        }
        switch c.symbol {
        case .reverse: s += ", reverse"
        case .highlight: s += ", highlighted"
        default: break
        }
        if !c.tags.isEmpty {
            s += c.tags.count == 1 ? ", tag " : ", tags "
            for t in 0..<c.tags.count {
                if t > 0 { s += ", " }
                s += c.tags[t]
            }
        }
        return s
    }

    private static func withOrder(_ e: SceneElement, _ order: Int) -> SceneElement {
        SceneElement(
            e.id, e.kind, e.bounds, e.hitShape, e.labelBounds, e.accessibilityLabel, order, e.parent, e.sourceRange, click: e.click, tooltip: e.tooltip
        )
    }

    private static func union(_ a: Box, _ b: Box) -> Box {
        let x0 = min(a.x, b.x)
        let y0 = min(a.y, b.y)
        let x1 = max(a.x + a.width, b.x + b.width)
        let y1 = max(a.y + a.height, b.y + b.height)
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    private static func boundsOf(_ points: [Point]) -> Box {
        var x0 = Double.infinity
        var y0 = Double.infinity
        var x1 = -Double.infinity
        var y1 = -Double.infinity
        for pt in points {
            if pt.x < x0 { x0 = pt.x }
            if pt.y < y0 { y0 = pt.y }
            if pt.x > x1 { x1 = pt.x }
            if pt.y > y1 { y1 = pt.y }
        }
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    private static let noRange = SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)

    // ---- The size guess ----

    /// The layout itself on counted text (see `measure`): commits spaced along the main axis by what
    /// hangs off them (or by their parent chains, with `parallelCommits`), lanes spaced across by
    /// their ids, tags and branch labels, the title above, Pele's padding; under `.adaptive`, turned
    /// down when across does not fit and down is narrower, as the scene does.
    static func estimate(_ model: GitGraphModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return .zero }
        let theme = Theme.neoLite
        guard let texts = measure(model, nil, theme, Control()) else { return .zero }
        let pad = theme.metrics.diagramPadding
        let authored = place(model, texts, model.direction, pad)
        if policy == .adaptive && model.direction == .lr && authored.width > viewport.budget(theme.metrics.fontSize) {
            let turned = place(model, texts, .tb, pad)
            if turned.width < authored.width { return EstimatedSize(width: turned.width, height: turned.height) }
        }
        return EstimatedSize(width: authored.width, height: authored.height)
    }
}
