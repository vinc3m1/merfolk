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
// Hysteresis (FlipPolicy.swift, the rule every family shares): after a flip (prior decision flipped),
// rungs 1 to 3 must fit B / 1.15 to turn back, and rungs 4 and 5 stay while they fit B * 1.15; while
// streaming, rungs 1 to 3 are not tried at all (the flip holds until the source is complete; the
// narrowest flipped layout is kept). Wrap widths
// always aim at B, whatever the prior, so the prior moves only the bar a rung must clear, never the
// rungs themselves. Wrapped labels are first sized by arithmetic from the break
// widths measured with the first batch, and measured once more only if the layout that wraps them
// is kept; that layout runs again only if the measurer disagrees with the arithmetic. At most two
// measure rounds, and six layouts plus that one.
//
// The first layout is the diagram's own; the rungs after it are refits, optional work (Control.swift):
// they are laid out within a share of what the first layout left of the budget, half of it, and a
// rung the share has no room for ends the climb. The rungs laid out by then are chosen from by the
// same rules, so the diagram is drawn, at worst as authored (render-limits design, 2026-12-01).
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

/// The spacing and direction of a rung: rungs 1, 2 and 4; rungs 3 and 5 are 2 and 4 with labels wrapped.
enum Rung: Sendable {
    case asAuthored
    case compact
    case flipped

    /// Turned to run down, always with compact spacing.
    var flipped: Bool { self == .flipped }
    var compact: Bool { self != .asAuthored }
}

/// One rung of the ladder that was laid out; `wrap` only on a compact one (rungs 3 and 5).
struct Candidate: Sendable {
    let rung: Rung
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
    private let normalSpacing: LayoutSpacing
    private let compactSpacing: LayoutSpacing
    private var layouts = 0

    // Where the refits' share of the budget ends, set once the first layout is made (Control.shareEnd);
    // what the first layout cost, which a refit is expected to cost too; and whether a refit has
    // reached the end of the share: no rung is tried after that.
    private var refitEnd = Control.unlimited
    private var firstCost = 0
    private var cut = false

    /// What `candidate` came to: the rung laid out, the layout stopped or failed (the plan ends), or a
    /// refit the share has no room for (`.cut`: the climb ends, with the rungs laid out before it).
    private enum Laid {
        case done(Candidate)
        case stopped(String)
        case cut
    }

    /// What `wrapped` came to: the first wrapped rung that fits, none, or the work stopped or failed (the plan ends).
    private enum Fit {
        case fits(Candidate)
        case doesNotFit
        case stopped(String)
    }

    /// What `wrap` came to: labels wrapped narrower, nothing that would change, `control` said stop, or
    /// the refits' share has no room for it (`.cut`).
    private enum Wrapping {
        case wrapped(Wrap)
        case unchanged
        case stopped(String)
        case cut
    }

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
        self.normalSpacing = LayoutSpacing.of(planner.theme.metrics)
        self.compactSpacing = normalSpacing.compact()
    }

    /// Plans `model` from its first measurement, `measured` (the answers to `batch`, break widths included).
    mutating func plan(_ batch: LabelBatch, _ measured: [TextMeasurement], _ fallback: Bool) -> PlanOutcome {
        let budget = viewport.budget(metrics.fontSize)
        let natural = LabelSet.of(model, batch, measured)
        // The bars: an unflipped rung must clear `stayBar` to be kept, a flipped one `turnBar`.
        let flip = FlipPolicy.of(canFlip: Self.canFlip(model), budget: budget, streaming: viewport.streaming, prior: prior)

        var chosen: Candidate?
        var unflipped: [Candidate] = []
        if !flip.holds {
            let authored: Candidate
            switch candidate(.asAuthored, nil, natural) {
            case .done(let c): authored = c
            case .stopped(let error): return failed(error)
            case .cut: return failed("stopped") // the first layout is not a refit: never cut
            }
            unflipped.append(authored)
            if flip.keeps(authored.attempt.layout.width) { chosen = authored }
            if chosen == nil {
                let tight: Candidate?
                switch candidate(.compact, nil, natural) {
                case .done(let c): tight = c
                case .stopped(let error): return failed(error)
                case .cut: tight = nil
                }
                if let tight {
                    unflipped.append(tight)
                    if flip.keeps(tight.attempt.layout.width) { chosen = tight }
                    if chosen == nil {
                        switch wrapped(tight, Self.unflippedWraps, natural, batch, measured, budget, flip.stayBar, &unflipped) {
                        case .fits(let c): chosen = c
                        case .doesNotFit: break
                        case .stopped(let error): return failed(error)
                        }
                    }
                }
            }
        }
        var flipped: [Candidate] = []
        if chosen == nil && flip.canFlip {
            let turned: Candidate?
            switch candidate(.flipped, nil, natural) {
            case .done(let c): turned = c
            case .stopped(let error): return failed(error)
            case .cut: turned = nil
            }
            if let turned {
                flipped.append(turned)
                if flip.fits(turned.attempt.layout.width) { chosen = turned }
                if chosen == nil {
                    switch wrapped(turned, Self.flippedWraps, natural, batch, measured, budget, flip.turnBar, &flipped) {
                    case .fits(let c): chosen = c
                    case .doesNotFit: break
                    case .stopped(let error): return failed(error)
                    }
                }
            }
            if chosen == nil && flip.holds { chosen = narrowest(flipped) }
        }
        // A flipped diagram that cannot stay flipped turns back as soon as it fits at all.
        if chosen == nil {
            for c in unflipped where chosen == nil && flip.turnsBack(c.attempt.layout.width) {
                chosen = c
            }
        }
        guard let kept = chosen ?? narrowest(unflipped) else { return failed("stopped") }
        return realize(kept, batch, measured, fallback, budget)
    }

    /// Up to `tries` layouts of `from` with labels wrapped to fit `aim`, each wrap narrower than the
    /// one before and worked out from the last layout's overflow past `aim`; each is added to `tried`.
    /// The first no wider than `bar` (`.fits`); `.doesNotFit` when none is, nothing more would wrap,
    /// or the refits' share has no room for the next one.
    private mutating func wrapped(
        _ from: Candidate, _ tries: Int, _ natural: LabelSet, _ batch: LabelBatch, _ measured: [TextMeasurement], _ aim: Double,
        _ bar: Double, _ tried: inout [Candidate]
    ) -> Fit {
        var last = from
        for _ in 0..<tries {
            // Within the aim already: a narrower wrap is not worked out.
            if last.attempt.layout.width <= aim { return .doesNotFit }
            let wrap: Wrap
            switch self.wrap(last, natural, batch, measured, aim) {
            case .wrapped(let w): wrap = w
            case .unchanged, .cut: return .doesNotFit
            case .stopped(let error): return .stopped(error)
            }
            if let before = last.wrap, !(wrap.width < before.width) { return .doesNotFit }
            let c: Candidate
            switch candidate(from.rung, wrap, wrap.estimated) {
            case .done(let laid): c = laid
            case .stopped(let error): return .stopped(error)
            case .cut: return .doesNotFit
            }
            tried.append(c)
            if c.attempt.layout.width <= bar { return .fits(c) }
            last = c
        }
        return .doesNotFit
    }

    /// Lays out one rung, its labels wrapped by `wrap` if there is one. The first is the diagram's own
    /// layout; every later one is a refit, laid out within the refits' share (`refitEnd`): `.cut`,
    /// without starting it, when the share has less room left than the first layout cost, or when the
    /// share runs out before it is done, or ran out before.
    private mutating func candidate(_ rung: Rung, _ wrap: Wrap?, _ labels: LabelSet) -> Laid {
        if cut { return .cut }
        let refit = layouts > 0
        if refit && firstCost > refitEnd - control.workUsed {
            cut = true
            control.noteCut()
            return .cut
        }
        layouts += 1
        let before = control.workUsed
        let previous = refit ? control.openShare(refitEnd) : 0
        let outcome = planner.attempt(model, labels, spacing(rung), minLabelWidth(wrap), direction(rung), control)
        if refit { control.closeShare(previous) }
        guard let attempt = outcome.attempt else {
            if refit && outcome.error == "stopped" && control.stopReason == nil {
                cut = true
                return .cut
            }
            return .stopped(outcome.error ?? "layout failed")
        }
        if !refit {
            firstCost = control.workUsed - before
            refitEnd = control.shareEnd()
        }
        return .done(Candidate(rung: rung, wrap: wrap, attempt: attempt))
    }

    private func failed(_ error: String) -> PlanOutcome { PlanOutcome(nil, error) }

    /// The theme's spacing, or its compact variant.
    private func spacing(_ rung: Rung) -> LayoutSpacing { rung.compact ? compactSpacing : normalSpacing }

    /// Nodes are at least Mermaid's minimum width inside, or the wrap width when that is narrower.
    private func minLabelWidth(_ wrap: Wrap?) -> Double {
        let min = metrics.nodeLabelMinWidth
        if let wrap, wrap.width < min { return wrap.width }
        return min
    }

    /// The top-level direction of a rung: LR turns to TB and RL to BT.
    private func direction(_ rung: Rung) -> FlowDirection {
        if !rung.flipped { return model.direction }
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
    /// its break widths; the others stay `natural`. `.unchanged` when nothing would change.
    private mutating func wrap(_ from: Candidate, _ natural: LabelSet, _ batch: LabelBatch, _ measured: [TextMeasurement], _ budget: Double) -> Wrapping {
        let width = wrapWidth(from, budget)
        let nodeMax = metrics.nodeLabelMaxWidth
        let edgeMax = metrics.edgeLabelMaxWidth
        if !(width < metrics.nodeLabelMinWidth) && !(width < nodeMax) && !(width < edgeMax) { return .unchanged }
        // Re-wrapping is part of a refit: it has room in the refits' share, or it ends the climb.
        if cut { return .cut }
        if batch.requests.count > refitEnd - control.workUsed {
            cut = true
            control.noteCut()
            return .cut
        }
        if !control.charge(batch.requests.count) { return .stopped("stopped") }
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
        if count == 0 && !(width < metrics.nodeLabelMinWidth && narrows(nodes, width)) { return .unchanged }
        return .wrapped(
            Wrap(width: width, nodeRequests: nodeRequests, edgeRequests: edgeRequests, estimated: LabelSet(nodes, edges, natural.titles), count: count)
        )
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
        _ kept: Candidate, _ batch: LabelBatch, _ measured: [TextMeasurement], _ firstFallback: Bool, _ budget: Double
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
                let outcome = planner.attempt(model, real, spacing(kept.rung), minLabelWidth(wrap), direction(kept.rung), control)
                guard let a = outcome.attempt else { return PlanOutcome(nil, outcome.error ?? "layout failed") }
                attempt = a
            }
        }
        let wrapped = wrap.map { $0.count > 0 } ?? false
        let narrowed = wrap.map { narrows(attempt.labels.nodes, $0.width) } ?? false
        var adaptations: [String] = []
        if kept.rung.compact { adaptations.append(Adaptations.compactSpacing) }
        if wrapped { adaptations.append(Adaptations.wrapLabels) }
        if narrowed { adaptations.append(Adaptations.narrowNodes) }
        if kept.rung.flipped { adaptations.append(Adaptations.flipDirection) }
        let drawn = direction(kept.rung)
        let width = attempt.layout.width
        let report = AdaptationReport(
            adaptations, fallback, .adaptive, viewport.widthClass, drawn, wrapped || narrowed ? wrap?.width : nil, wrap?.count ?? 0,
            width <= budget, planner.fitTextSize(viewport, width), rounds, layouts, AdaptationDecision(flipped: kept.rung.flipped)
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

    /// Whether `model`'s top level may turn: it runs across (LR or RL), and no cluster's own
    /// `direction` would turn with it (one an edge crosses is drawn as the top level, Mermaid's rule).
    static func canFlip(_ model: FlowchartModel) -> Bool {
        if model.direction != .lr && model.direction != .rl { return false }
        return !LayoutFlowchart.ownDirectionFollowsTop(model)
    }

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
