// Phone fit, tier 1 (layout strategy doc, section 4.2; decision record 0007): internal tier. Port
// changes line by line to PlannerAdapt.kt. Arithmetic only (tools/check-float-ops.sh).
//
// The ladder, given the width class's budget B (the widest layout that is readable when scaled to
// the class's floor) and the prior decision:
//
//   1. as authored                          kept if it fits
//   2. compact spacing                      kept if it fits
//   3. compact spacing + labels wrapped     kept if it fits; a second, narrower wrap if not
//   4. flipped + compact spacing            only an LR or RL top level whose clusters' own
//                                           directions all stay; kept if it fits
//   5. flipped + compact + labels wrapped   kept if it fits
//   otherwise the narrowest of 1 to 3: a flip is made only when it makes the diagram fit.
//
// Hysteresis: after a flip (prior decision flipped), rungs 1 to 3 must fit B / 1.15 to turn back,
// and rungs 4 and 5 stay while they fit B * 1.15; while streaming, rungs 1 to 3 are not tried at all
// (the flip holds until the source is complete; the narrowest flipped layout is kept). Wrap widths
// always aim at B, whatever the prior, so the prior moves only the bar a rung must clear, never the
// rungs themselves. Wrapped labels are first sized by arithmetic from the break
// widths measured with the first batch, and measured once more only if the layout that wraps them
// is kept; that layout runs again only if the measurer disagrees with the arithmetic. At most two
// measure rounds, and six layouts plus that one.
//
// Swift notes: every index read here is built here, by the batch, or by a layout of this model.
// Sorts compare with a total order (the index last), as Swift's sort is not stable.

/// Labels re-wrapped narrower: the new request and its estimated size per node and edge, nil where unchanged.
struct Wrap: Sendable {
    /// The wrap width the labels were fitted to.
    let width: Double
    let nodeRequests: [TextRequest?]
    let edgeRequests: [TextRequest?]
    /// The labels with the estimates in place of the re-wrapped ones; for trying layouts only.
    let estimated: LabelSet
    /// How many labels were re-wrapped.
    let count: Int
}

/// One rung of the ladder that was laid out.
struct Candidate: Sendable {
    let flipped: Bool
    let compact: Bool
    let wrap: Wrap?
    let attempt: Attempt
}

struct PlannerAdapt {
    private let planner: Planner
    private let model: FlowchartModel
    private let measurer: any TextMeasurer
    private let control: Control
    private let viewport: Viewport
    private let prior: AdaptationDecision?
    private let styles: ResolvedStyles
    private let metrics: ThemeMetrics
    private var layouts = 0
    private var error: String?

    init(
        _ planner: Planner, _ model: FlowchartModel, _ measurer: any TextMeasurer, _ control: Control, _ viewport: Viewport, _ prior: AdaptationDecision?,
        _ styles: ResolvedStyles
    ) {
        self.styles = styles
        self.planner = planner
        self.model = model
        self.measurer = measurer
        self.control = control
        self.viewport = viewport
        self.prior = prior
        self.metrics = planner.theme.metrics
    }

    /// Plans `model` from its first measurement, `measured` (the answers to `batch`, break widths included).
    mutating func plan(_ batch: LabelBatch, _ measured: [TextMeasurement], _ fallback: Bool) -> PlanOutcome {
        let budget = viewport.budget(metrics.fontSize)
        let natural = LabelSet.of(model, batch, measured)
        let normal = LayoutSpacing.of(metrics)
        let compact = normal.compact()
        let canFlip = canFlip()
        let priorFlipped = canFlip && prior != nil && (prior?.flipped ?? false)
        let hold = priorFlipped && viewport.streaming
        // The bars: an unflipped rung must clear `stay` to be kept, a flipped one `flip`.
        let stay = priorFlipped ? budget / Self.hysteresis : budget
        let flip = priorFlipped ? budget * Self.hysteresis : budget

        var chosen: Candidate?
        var unflipped: [Candidate] = []
        if !hold {
            guard let authored = candidate(false, false, nil, natural, normal) else { return failed() }
            unflipped.append(authored)
            if authored.attempt.layout.width <= stay { chosen = authored }
            if chosen == nil {
                guard let tight = candidate(false, true, nil, natural, compact) else { return failed() }
                unflipped.append(tight)
                if tight.attempt.layout.width <= stay { chosen = tight }
                if chosen == nil { chosen = wrapped(tight, Self.unflippedWraps, natural, batch, measured, compact, budget, stay, &unflipped) }
                if error != nil { return failed() }
            }
        }
        var flipped: [Candidate] = []
        if chosen == nil && canFlip {
            guard let turned = candidate(true, true, nil, natural, compact) else { return failed() }
            flipped.append(turned)
            if turned.attempt.layout.width <= flip { chosen = turned }
            if chosen == nil { chosen = wrapped(turned, Self.flippedWraps, natural, batch, measured, compact, budget, flip, &flipped) }
            if error != nil { return failed() }
            if chosen == nil && hold { chosen = narrowest(flipped) }
        }
        // A flipped diagram that cannot stay flipped turns back as soon as it fits at all.
        if chosen == nil && priorFlipped {
            for c in unflipped where chosen == nil && c.attempt.layout.width <= budget {
                chosen = c
            }
        }
        guard let kept = chosen ?? narrowest(unflipped) else { return failed() }
        return realize(kept, batch, measured, fallback, kept.compact ? compact : normal, budget)
    }

    /// Up to `tries` layouts of `from` with labels wrapped to fit `aim`, each wrap narrower than the
    /// one before and worked out from the last layout's overflow past `aim`; each is added to `tried`.
    /// The first no wider than `bar`, or nil (with `error` set if the work stopped).
    private mutating func wrapped(
        _ from: Candidate, _ tries: Int, _ natural: LabelSet, _ batch: LabelBatch, _ measured: [TextMeasurement], _ spacing: LayoutSpacing,
        _ aim: Double, _ bar: Double, _ tried: inout [Candidate]
    ) -> Candidate? {
        var last = from
        for _ in 0..<tries {
            // Within the aim already: a narrower wrap is not worked out.
            if last.attempt.layout.width <= aim { return nil }
            guard let wrap = wrap(last, natural, batch, measured, aim) else { return nil }
            if let before = last.wrap, !(wrap.width < before.width) { return nil }
            guard let c = candidate(from.flipped, true, wrap, wrap.estimated, spacing) else { return nil }
            tried.append(c)
            if c.attempt.layout.width <= bar { return c }
            last = c
        }
        return nil
    }

    /// Lays out one rung; nil (with `error` set) when the layout stopped or failed.
    private mutating func candidate(_ flipped: Bool, _ compact: Bool, _ wrap: Wrap?, _ labels: LabelSet, _ spacing: LayoutSpacing) -> Candidate? {
        layouts += 1
        let outcome = planner.attempt(model, labels, spacing, minLabelWidth(wrap), direction(flipped), control)
        guard let attempt = outcome.attempt else {
            error = outcome.error ?? "layout failed"
            return nil
        }
        return Candidate(flipped: flipped, compact: compact, wrap: wrap, attempt: attempt)
    }

    private func failed() -> PlanOutcome { PlanOutcome(nil, error ?? "stopped") }

    /// Nodes are at least Mermaid's minimum width inside, or the wrap width when that is narrower.
    private func minLabelWidth(_ wrap: Wrap?) -> Double {
        let min = metrics.nodeLabelMinWidth
        if let wrap, wrap.width < min { return wrap.width }
        return min
    }

    /// Whether the top level may turn: it runs across (LR or RL), and no cluster's own `direction`
    /// would turn with it (one an edge crosses is drawn as the top level, Mermaid's rule).
    private func canFlip() -> Bool {
        if model.direction != .lr && model.direction != .rl { return false }
        return !LayoutFlowchart.ownDirectionFollowsTop(model)
    }

    /// The top-level direction of a rung: LR turns to TB and RL to BT.
    private func direction(_ flipped: Bool) -> FlowDirection {
        if !flipped { return model.direction }
        return model.direction == .rl ? .bt : .tb
    }

    /// The narrowest of `list`, the first of equals; nil when it is empty.
    private func narrowest(_ list: [Candidate]) -> Candidate? {
        var best: Candidate?
        for c in list {
            if let b = best, !(c.attempt.layout.width < b.attempt.layout.width) { continue }
            best = c
        }
        return best
    }

    /// Labels wrapped so that `from`, `budget` overflowed, would fit: a wrap width from the widest row
    /// across it (``wrapWidth(_:_:)``), then each node and edge label wider than that re-wrapped from
    /// its break widths; the others stay `natural`. Nil when nothing would change, or when `control`
    /// said stop (`error` set).
    private mutating func wrap(_ from: Candidate, _ natural: LabelSet, _ batch: LabelBatch, _ measured: [TextMeasurement], _ budget: Double) -> Wrap? {
        let width = wrapWidth(from, budget)
        let nodeMax = metrics.nodeLabelMaxWidth
        let edgeMax = metrics.edgeLabelMaxWidth
        if !(width < metrics.nodeLabelMinWidth) && !(width < nodeMax) && !(width < edgeMax) { return nil }
        if !control.charge(batch.requests.count) {
            error = "stopped"
            return nil
        }
        var count = 0
        var nodeRequests: [TextRequest?] = []
        nodeRequests.reserveCapacity(model.nodes.count)
        var nodes: [TextMeasurement] = []
        nodes.reserveCapacity(model.nodes.count)
        for i in model.nodes.indices {
            let r = batch.nodeRequest[i]
            let rewrapped = width < nodeMax ? rewrap(batch.requests[r], measured[r], width) : nil
            nodeRequests.append(rewrapped?.request)
            nodes.append(rewrapped?.estimate ?? natural.nodes[i])
            if rewrapped != nil { count += 1 }
        }
        var edgeRequests: [TextRequest?] = []
        edgeRequests.reserveCapacity(model.edges.count)
        var edges: [TextMeasurement?] = []
        edges.reserveCapacity(model.edges.count)
        for e in model.edges.indices {
            let r = batch.edgeRequest[e]
            let rewrapped = r >= 0 && width < edgeMax ? rewrap(batch.requests[r], measured[r], width) : nil
            edgeRequests.append(rewrapped?.request)
            edges.append(rewrapped?.estimate ?? natural.edges[e])
            if rewrapped != nil { count += 1 }
        }
        // Lowering the minimum node width alone changes the layout too, if a node is narrower for it.
        if count == 0 && !(width < metrics.nodeLabelMinWidth && narrows(nodes, width)) { return nil }
        return Wrap(width: width, nodeRequests: nodeRequests, edgeRequests: edgeRequests, estimated: LabelSet(nodes, edges, natural.titles), count: count)
    }

    /// Whether a node with `labels` is narrower when its minimum width inside is `min`: a box, its label narrower than Mermaid's minimum.
    private func narrows(_ labels: [TextMeasurement], _ min: Double) -> Bool {
        if !(min < metrics.nodeLabelMinWidth) { return false }
        for i in model.nodes.indices where model.nodes[i].shape != .circle && labels[i].width < metrics.nodeLabelMinWidth {
            return true
        }
        return false
    }

    /// The wrap width that takes `from`'s overflow out of its widest row: the horizontal line through
    /// the most label width (node label boxes, at least the minimum node width, and edge labels). The
    /// row's widest boxes are cut down to a common width until their total shrinks by the overflow,
    /// as water levels; at least `wrapFloorEm` ems.
    private func wrapWidth(_ from: Candidate, _ budget: Double) -> Double {
        let layout = from.attempt.layout
        let labels = from.attempt.labels
        let min = minLabelWidth(from.wrap)
        let nn = model.nodes.count
        // Items: node i is i, the label of edge e is nn + e.
        var top: [Double] = []
        var bottom: [Double] = []
        var box: [Double] = []
        for i in 0..<nn {
            let n = layout.nodes[i]
            top.append(n.centerY - n.height / 2.0)
            bottom.append(n.centerY + n.height / 2.0)
            let w = labels.nodes[i].width
            box.append(model.nodes[i].shape != .circle && w < min ? min : w)
        }
        for e in model.edges.indices {
            if let patch = layout.edges[e].label, let label = labels.edges[e] {
                top.append(patch.y)
                bottom.append(patch.y + patch.height)
                box.append(label.width)
            } else {
                top.append(0.0)
                bottom.append(-1.0) // never on a row
                box.append(0.0)
            }
        }
        let row = Self.widestRow(top, bottom, box)
        let floor = metrics.fontSize * Self.wrapFloorEm
        // Widest first, the first of equals first.
        // parity: a total order: the index breaks ties.
        let sorted = row.sorted { a, b in box[a] != box[b] ? box[a] > box[b] : a < b }
        // A little more than the overflow, so a measurer that rounds up cannot tip it back over.
        let overflow = layout.width - budget + Self.wrapMargin
        var sum = 0.0
        var width = floor
        for k in sorted.indices {
            sum += box[sorted[k]]
            let level = (sum - overflow) / Double(k + 1)
            let next = k + 1 < sorted.count ? box[sorted[k + 1]] : 0.0
            if level >= next {
                width = level
                break
            }
        }
        return width < floor ? floor : width
    }

    /// Rows of `top`..`bottom` intervals (an item with bottom < top is on none): the items a
    /// horizontal line crosses where their `box` widths add up the most. Ties go to the higher line.
    private static func widestRow(_ top: [Double], _ bottom: [Double], _ box: [Double]) -> [Int] {
        let n = top.count
        // Events: 2i enters at top[i], 2i + 1 leaves at bottom[i]; at one height entries come first.
        var events: [Int] = []
        events.reserveCapacity(2 * n)
        for i in 0..<n where !(bottom[i] < top[i]) {
            events.append(2 * i)
            events.append(2 * i + 1)
        }
        func at(_ ev: Int) -> Double { ev % 2 == 0 ? top[ev / 2] : bottom[ev / 2] }
        // parity: a total order: the index breaks ties.
        let sorted = events.sorted { a, b in
            let ya = at(a)
            let yb = at(b)
            if ya != yb { return ya < yb }
            if a % 2 != b % 2 { return a % 2 < b % 2 }
            return a < b
        }
        var sum = 0.0
        var best = -1.0
        var bestY = 0.0
        for ev in sorted {
            if ev % 2 == 0 {
                sum += box[ev / 2]
                if sum > best {
                    best = sum
                    bestY = at(ev)
                }
            } else {
                sum -= box[ev / 2]
            }
        }
        var row: [Int] = []
        if best < 0.0 { return row }
        for i in 0..<n where !(bottom[i] < top[i]) && top[i] <= bestY && bestY <= bottom[i] {
            row.append(i)
        }
        return row
    }

    /// A label's new request and its estimated size.
    private struct Rewrapped {
        let request: TextRequest
        let estimate: TextMeasurement
    }

    /// `request` (measured as `m`) wrapped to at most `width`, with balanced lines: by arithmetic on
    /// its break widths, sized as `m`'s lines are spaced. Nil when it is no wider than `width`, has no
    /// break widths, or would not get narrower.
    private func rewrap(_ request: TextRequest, _ m: TextMeasurement, _ width: Double) -> Rewrapped? {
        if !(m.width > width) { return nil }
        guard let breaks = m.breaks else { return nil }
        if m.lines.isEmpty { return nil }
        let wrapAt = LabelWrap.balanced(breaks, width)
        let lines = LabelWrap.lines(breaks, wrapAt)
        if !(lines.width < m.width) { return nil }
        let pitch = m.height / Double(m.lines.count)
        let estimate = TextMeasurement(width: lines.width, height: Double(lines.count) * pitch, lines: [], overflowed: lines.overflowed)
        return Rewrapped(
            request: TextRequest(
                request.text, size: request.size, maxWidth: wrapAt, weight: request.weight, spans: request.spans,
                direction: request.direction, breakWords: request.breakWords
            ),
            estimate: estimate
        )
    }

    /// `kept` with its labels measured for real: as it is when nothing was re-wrapped, otherwise
    /// after one more measure round for the re-wrapped labels and one more layout.
    private mutating func realize(
        _ kept: Candidate, _ batch: LabelBatch, _ measured: [TextMeasurement], _ firstFallback: Bool, _ spacing: LayoutSpacing, _ budget: Double
    ) -> PlanOutcome {
        var fallback = firstFallback
        var rounds = 1
        var finalBatch = batch
        var attempt = kept.attempt
        let wrap = kept.wrap
        if let wrap {
            var requests = batch.requests
            var index: [Planner.RequestKey: Int] = [:] // lookup only, never iterated
            var added: [TextRequest] = []
            func add(_ request: TextRequest) -> Int {
                let key = Planner.RequestKey(request)
                if let existing = index[key] { return existing }
                let i = requests.count
                requests.append(request)
                added.append(request)
                index[key] = i
                return i
            }
            var nodeRequest: [Int] = []
            nodeRequest.reserveCapacity(model.nodes.count)
            for i in model.nodes.indices {
                if let r = wrap.nodeRequests[i] { nodeRequest.append(add(r)) } else { nodeRequest.append(batch.nodeRequest[i]) }
            }
            var edgeRequest: [Int] = []
            edgeRequest.reserveCapacity(model.edges.count)
            for e in model.edges.indices {
                if let r = wrap.edgeRequests[e] { edgeRequest.append(add(r)) } else { edgeRequest.append(batch.edgeRequest[e]) }
            }
            finalBatch = LabelBatch(requests, nodeRequest, edgeRequest, batch.clusterRequest)
            if !control.charge(added.count) { return PlanOutcome(nil, "stopped") }
            var all: [TextMeasurement] = []
            all.reserveCapacity(requests.count)
            all.append(contentsOf: measured)
            // Only narrower nodes, no label re-wrapped: nothing to measure.
            if !added.isEmpty {
                var second: [TextMeasurement]?
                if !fallback {
                    rounds = 2
                    second = Planner.measureOnce(measurer, added)
                    if !control.charge(0) { return PlanOutcome(nil, "stopped") }
                }
                if let second {
                    all.append(contentsOf: second)
                } else {
                    // One metric system per layout: if the second round fails, the test measurer measures it all.
                    fallback = true
                    all = TestTextMeasurer().measure(requests)
                }
            }
            let real = LabelSet.of(model, finalBatch, all)
            if Self.sameSizes(real, kept.attempt.labels) {
                // The arithmetic was exact: the layout tried is the layout of the real labels.
                attempt = Attempt(labels: real, shapes: kept.attempt.shapes, layout: kept.attempt.layout)
            } else {
                layouts += 1
                let outcome = planner.attempt(model, real, spacing, minLabelWidth(wrap), direction(kept.flipped), control)
                guard let a = outcome.attempt else { return PlanOutcome(nil, outcome.error ?? "layout failed") }
                attempt = a
            }
        }
        let wrapped = wrap.map { $0.count > 0 } ?? false
        let narrowed = wrap.map { narrows(attempt.labels.nodes, $0.width) } ?? false
        var adaptations: [String] = []
        if kept.compact { adaptations.append(Adaptations.compactSpacing) }
        if wrapped { adaptations.append(Adaptations.wrapLabels) }
        if narrowed { adaptations.append(Adaptations.narrowNodes) }
        if kept.flipped { adaptations.append(Adaptations.flipDirection) }
        let drawn = direction(kept.flipped)
        let width = attempt.layout.width
        let report = AdaptationReport(
            adaptations, fallback, .adaptive, viewport.widthClass, drawn, wrapped || narrowed ? wrap?.width : nil, wrap?.count ?? 0,
            width <= budget, planner.fitTextSize(viewport, width), rounds, layouts, AdaptationDecision(flipped: kept.flipped)
        )
        let labels = attempt.labels
        return PlanOutcome(
            PlannedLayout(
                model, labels.nodes, labels.edges, labels.titles, attempt.shapes, attempt.layout, report, finalBatch, drawn,
                styles.nodes, styles.edges, styles.clusters
            ),
            nil
        )
    }

    /// Whether every label of `a` has the same width and height as in `b`: the layout would not change.
    private static func sameSizes(_ a: LabelSet, _ b: LabelSet) -> Bool {
        for i in a.nodes.indices where a.nodes[i].width != b.nodes[i].width || a.nodes[i].height != b.nodes[i].height {
            return false
        }
        for e in a.edges.indices {
            switch (a.edges[e], b.edges[e]) {
            case (nil, nil): continue
            case let (x?, y?): if x.width != y.width || x.height != y.height { return false }
            default: return false
            }
        }
        for j in a.titles.indices {
            switch (a.titles[j], b.titles[j]) {
            case (nil, nil): continue
            case let (x?, y?): if x.width != y.width || x.height != y.height { return false }
            default: return false
            }
        }
        return true
    }

    /// How much narrower than the budget an unflipped layout must be to turn a flipped diagram back.
    static let hysteresis: Double = 1.15

    /// Labels never wrap narrower than this many ems (70 points at 14).
    static let wrapFloorEm: Double = 5.0

    /// Points a wrap width aims below the budget by.
    static let wrapMargin: Double = 2.0

    /// Wrap widths tried before flipping, each narrower than the last; and after flipping.
    static let unflippedWraps = 2
    static let flippedWraps = 1
}

/// Line breaking by arithmetic on a measurement's break widths (``Break``): what the measurer would
/// do at another wrap width, greedily, as the test measurer and the platforms' line breakers fill lines.
enum LabelWrap {
    /// Room added to a balanced wrap width so the measurer's own rounding cannot add a line.
    static let slack: Double = 1.0

    /// Halving steps when searching for the balanced width.
    static let balanceSteps = 16

    struct Lines {
        let count: Int
        let width: Double
        let overflowed: Bool
    }

    /// The widest word in `breaks`: the widest run from one break (or a paragraph start) to the
    /// next, without its trailing spaces.
    static func widestWord(_ breaks: [Break]) -> Double {
        var widest = 0.0
        var start = 0.0
        for b in breaks {
            let w = b.widthBefore - start
            if w > widest { widest = w }
            start = b.forced ? 0.0 : b.widthBefore + b.trailingSpace
        }
        return widest
    }

    /// The lines `breaks` fill at `maxWidth`: how many, the widest, and whether one is wider. As a
    /// request that does not break words, they fill to the widest word when that is wider.
    static func lines(_ breaks: [Break], _ maxWidth: Double) -> Lines {
        let longest = widestWord(breaks)
        let fill = longest > maxWidth ? longest : maxWidth
        var count = 0
        var widest = 0.0
        var overflowed = false
        var start = 0.0 // where the line starts, from the paragraph start
        var open = false // the line has a break it may end at
        var endWidth = 0.0
        var nextStart = 0.0
        for b in breaks {
            if open && b.widthBefore - start > fill {
                let w = endWidth - start
                count += 1
                if w > widest { widest = w }
                if w > maxWidth { overflowed = true }
                start = nextStart
            }
            open = true
            endWidth = b.widthBefore
            nextStart = b.widthBefore + b.trailingSpace
            if b.forced {
                let w = b.widthBefore - start
                count += 1
                if w > widest { widest = w }
                if w > maxWidth { overflowed = true }
                start = 0.0
                open = false
            }
        }
        return Lines(count: count, width: widest, overflowed: overflowed)
    }

    /// The wrap width at most `target` that keeps the line count `breaks` fill at `target` with the
    /// narrowest widest line (balanced lines, as CSS `text-wrap: balance`), plus `slack`.
    static func balanced(_ breaks: [Break], _ target: Double) -> Double {
        let count = lines(breaks, target).count
        var lo = 0.0
        var hi = target
        for _ in 0..<balanceSteps {
            let mid = (lo + hi) / 2.0
            if lines(breaks, mid).count <= count { hi = mid } else { lo = mid }
        }
        let width = lines(breaks, hi).width + slack
        return width < target ? width : target
    }
}
