// The sequence diagram layout: Mermaid 12.2.0's sequenceRenderer.ts arithmetic under the `neo` look
// (its `bounds` model, getMaxMessageWidthPerActor, calculateActorMargins, addActorRenderingData,
// calculateLoopBounds, buildMessageModel, buildNoteModel, boundMessage, drawNote's bounds, the
// activations, adjustCreatedDestroyedData, the footer row, the boxes and the final view box), with
// merfolk's text measurement in place of the browser's. Internal. Port changes line by line to
// SequenceLayout.kt. Arithmetic, floor and the allowed functions only (tools/check-float-ops.sh), in
// the same order as Mermaid's code.
//
// Mermaid's sequenceRenderer.ts and svgDraw.js are (c) 2014 - 2022 Knut Sveidqvist, MIT licence;
// see THIRD_PARTY_NOTICES.md.
//
// Where Mermaid's maths gives NaN or crashes (an empty block, an activation on a participant no
// statement declared), merfolk draws what it can: the conformance README's sequence choices.

/// Measures one text: the layout's only use of the host measurer. Throws to start over with the test measurer.
protocol SequenceMeasure {
    func measure(_ request: TextRequest) throws -> TextMeasurement
}

/// One participant's place: the header box (and the footer, when mirrored) and its lifeline.
final class SeqActorGeo {
    let index: Int
    var x = 0.0
    var width = 0.0
    var height = 0.0
    var margin: Double?
    var starty = 0.0
    var stopy: Double?
    var labelRequest: TextRequest?
    var label: TextMeasurement?
    var shown = true
    var lifelineEnd = 0.0
    var footerY: Double?

    init(_ index: Int) { self.index = index }
}

final class SeqBoxGeo {
    let index: Int
    var x = 0.0
    var y = 0.0
    var width = 0.0
    var height = 0.0
    var margin = 0.0
    var startx = 0.0
    var starty = 0.0
    var stopx = 0.0
    var stopy = 0.0
    var nameRequest: TextRequest?
    var name: TextMeasurement?
    var textMaxHeight = 0.0

    init(_ index: Int) { self.index = index }
}

/// A message: its line (or self-message loop), its text and its number.
final class SeqMessageGeo {
    let event: Int
    var startx = 0.0
    var stopx = 0.0
    var starty = 0.0
    var stopy = 0.0
    var height = 0.0
    var width = 0.0
    var lineStartY = 0.0
    var fromBounds = 0.0
    var toBounds = 0.0
    var textRequest: TextRequest?
    var text: TextMeasurement?
    var sequenceIndex = 0.0
    var sequenceVisible = false

    init(_ event: Int) { self.event = event }
}

final class SeqNoteGeo {
    let event: Int
    var startx = 0.0
    var starty = 0.0
    var stopx = 0.0
    var stopy = 0.0
    var width = 0.0
    var height = 0.0
    var textRequest: TextRequest?
    var text: TextMeasurement?

    init(_ event: Int) { self.event = event }
}

/// A block (`loop`, `alt`, …, `rect`): Mermaid's loop model, with its sections.
final class SeqLoopGeo {
    let event: Int
    let kind: SequenceEventKind
    var startx: Double?
    var starty: Double?
    var stopx: Double?
    var stopy: Double?
    var titleRequest: TextRequest?
    var title: TextMeasurement?
    var fill: String?
    var sectionY: [Double] = []
    var sectionEvents: [Int] = []
    var sectionRequests: [TextRequest?] = []
    var sectionTitles: [TextMeasurement?] = []
    var endEvent = -1

    init(_ event: Int, _ kind: SequenceEventKind) {
        self.event = event
        self.kind = kind
    }
}

final class SeqActivationGeo {
    let actor: Int
    var startx = 0.0
    var starty: Double?
    var stopx = 0.0
    var endY = 0.0
    var drawn = false
    var depth = 0

    /// The least `startx` and the greatest `stopx` of this activation and those under it on its actor.
    var lowest = 0.0
    var highest = 0.0

    /// The first bounds update (``SequenceLayout``'s log of them) not yet in `starty`.
    var since = 0

    init(_ actor: Int) { self.actor = actor }
}

/// Everything the scene draws, in Mermaid's diagram coordinates; `originX`, `originY` are the view box's corner.
struct SequenceGeometry {
    let actors: [SeqActorGeo]
    let boxes: [SeqBoxGeo]
    let messages: [SeqMessageGeo]
    let notes: [SeqNoteGeo]
    let loops: [SeqLoopGeo]
    let activations: [SeqActivationGeo]
    let originX: Double
    let originY: Double
    let width: Double
    let height: Double
    let titleRequest: TextRequest?
    let title: TextMeasurement?
    let titleY: Double
    let boundsStartX: Double
    let boundsStopX: Double
    let conf: SequenceConfig
    let rowHeight: Double
    let messageFontSize: Double
    /// Block keywords (`loop`, `alt`, …) and autonumber labels, measured for the label tabs and number circles.
    // parity: block keywords and sequence numbers, ASCII.
    let keywords: [String: TextMeasurement]
    // parity: block keywords and sequence numbers, ASCII.
    let numbers: [String: TextMeasurement]
}

final class SequenceLayout {
    private let model: SequenceModel
    private let measurer: any SequenceMeasure
    private let conf0: SequenceConfig
    /// The phone fit's wrap: every message, note and participant name wraps, as Mermaid's `wrap: true` does.
    private let forceWrap: Bool
    /// Charged for what the layout's own count of events does not cover (`endActivation`).
    private let control: Control
    private let actorFont: Double
    private let noteFont: Double
    private let messageFont: Double

    init(
        _ model: SequenceModel, _ measurer: any SequenceMeasure, _ conf: SequenceConfig, _ baseFontSize: Double, _ forceWrap: Bool,
        _ control: Control
    ) {
        self.model = model
        self.measurer = measurer
        conf0 = conf
        self.forceWrap = forceWrap
        self.control = control
        // Mermaid's setConf copies the top-level fontSize (16, here 8/7 of neo-lite's 14) onto the
        // participant, note and message fonts alike.
        messageFont = baseFontSize * 8.0 / 7.0
        actorFont = messageFont
        noteFont = messageFont
    }

    private func wraps(_ e: SequenceEvent) -> Bool { e.wrap || forceWrap }

    private func wraps(_ p: SequenceParticipant) -> Bool { p.wrap || forceWrap }

    // By UTF-16 text, as Kotlin's `TextRequest.equals` compares (a `TextRequest` key would merge canonically
    // equivalent labels: `é` written precomposed and decomposed measured once, with the wrong offsets).
    private var cache: [Planner.RequestKey: TextMeasurement] = [:] // lookup only, never iterated

    /// A label as Mermaid's `wrapLabel` wraps it to `maxWidth`: a word too wide for a line is broken
    /// with hyphens, and a label with a line break of its own is not wrapped at all. The phone fit's
    /// wrap never splits a word: a line is as wide as its widest word instead.
    private func request(_ text: String, _ size: Double, _ maxWidth: Double) -> TextRequest {
        let lines = MermaidLexing.breakLines(text)
        if maxWidth == .infinity || lines.utf16.contains(0x0A) { return TextRequest(lines, size: size) }
        return TextRequest(lines, size: size, maxWidth: maxWidth, breakWords: !forceWrap)
    }

    private func measure(_ r: TextRequest) throws -> TextMeasurement {
        let key = Planner.RequestKey(r)
        if let hit = cache[key] { return hit }
        let m = try measurer.measure(r)
        cache[key] = m
        return m
    }

    /// calculateTextDimensions: nothing for empty text.
    private func dims(_ text: String?, _ size: Double, _ maxWidth: Double = .infinity) throws -> TextMeasurement? {
        guard let text, !text.isEmpty else { return nil }
        return try measure(request(text, size, maxWidth > 1.0 ? maxWidth : 1.0))
    }

    private func widthOf(_ m: TextMeasurement?) -> Double { m?.width ?? 0.0 }

    private func heightOf(_ m: TextMeasurement?) -> Double { m?.height ?? 0.0 }

    // MARK: Mermaid's `bounds`

    private var startx: Double?
    private var starty: Double?
    private var stopx: Double?
    private var stopy: Double?
    private var verticalPos = 0.0
    private var sequenceItems: [SeqLoopGeo] = []
    private var activations: [SeqActivationGeo] = []

    private func minOf2(_ a: Double?, _ b: Double) -> Double { a.map { min(b, $0) } ?? b }

    private func maxOf2(_ a: Double?, _ b: Double) -> Double { a.map { max(b, $0) } ?? b }

    private func updateBounds(_ sx: Double, _ sy: Double, _ ex: Double, _ ey: Double) {
        let m = conf0.boxMargin
        var cnt = 0
        for item in sequenceItems {
            cnt += 1
            let n = Double(sequenceItems.count - cnt + 1)
            item.starty = minOf2(item.starty, sy - n * m)
            item.stopy = maxOf2(item.stopy, ey + n * m)
            startx = minOf2(startx, sx - n * m)
            stopx = maxOf2(stopx, ex + n * m)
            item.startx = minOf2(item.startx, sx - n * m)
            item.stopx = maxOf2(item.stopx, ex + n * m)
            starty = minOf2(starty, sy - n * m)
            stopy = maxOf2(stopy, ey + n * m)
        }
        // Mermaid updates every open activation too: activation k (from 0) takes sy - n * m into its
        // starty and ey + n * m into its stopy, with n = -k, and the diagram's startx and stopx take
        // sx - n * m and ex + n * m. Done that way, thousands of nested activations cost the square of
        // their number. So: the diagram's extremes are activation 0's (m is 0 to 1,000, so n = -k
        // only moves sx right and ex left); each activation's starty is applied when it is read or
        // its k changes (`settle`), from the least sy logged since, which is exact (adding the same
        // n * m keeps the order); its stopy is never read.
        if !activations.isEmpty {
            cnt += 1
            let n = Double(sequenceItems.count - cnt + 1)
            startx = minOf2(startx, sx - n * m)
            stopx = maxOf2(stopx, ex + n * m)
            logY(sy)
        }
    }

    // The sy of every bounds update while an activation is open, and the indices of its suffix
    // minima (values rising), so the least sy since any update is a binary search.
    private var yLog: [Double] = []
    private var minima: [Int] = []

    private func logY(_ sy: Double) {
        while let last = minima.last, !(yLog[last] < sy) { minima.removeLast() }
        minima.append(yLog.count)
        yLog.append(sy)
    }

    /// The least sy logged at or after update `from`, or nil when none was.
    private func leastY(_ from: Int) -> Double? {
        if from >= yLog.count { return nil }
        var lo = 0
        var hi = minima.count - 1
        while lo < hi {
            let mid = (lo + hi) / 2
            if minima[mid] >= from { hi = mid } else { lo = mid + 1 }
        }
        return yLog[minima[lo]]
    }

    /// Applies the updates since `act`'s last to its starty, as activation `k` (its place among the open ones).
    private func settle(_ act: SeqActivationGeo, _ k: Int) {
        if let least = leastY(act.since) {
            let n = Double(-k)
            act.starty = minOf2(act.starty, least - n * conf0.boxMargin)
        }
        act.since = yLog.count
    }

    private func insert(_ sx0: Double, _ sy0: Double, _ ex0: Double, _ ey0: Double) {
        let sx = min(sx0, ex0)
        let ex = max(sx0, ex0)
        let sy = min(sy0, ey0)
        let ey = max(sy0, ey0)
        startx = minOf2(startx, sx)
        starty = minOf2(starty, sy)
        stopx = maxOf2(stopx, ex)
        stopy = maxOf2(stopy, ey)
        updateBounds(sx, sy, ex, ey)
    }

    private func bump(_ by: Double) {
        verticalPos += by
        stopy = maxOf2(stopy, verticalPos)
    }

    // MARK: the actors

    private var actors: [SeqActorGeo] = []
    private var boxes: [SeqBoxGeo] = []
    private var byId: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var rowHeight = 0.0

    private func actor(_ id: String?) -> SeqActorGeo? {
        guard let id, let i = byId[Array(id.utf16)], i < actors.count else { return nil }
        return actors[i]
    }

    private func index(_ id: String?) -> Int? {
        guard let id else { return nil }
        return byId[Array(id.utf16)]
    }

    private func participant(_ i: Int) -> SequenceParticipant { model.participants[i] }

    private func same(_ a: String?, _ b: String?) -> Bool {
        switch (a, b) {
        case (nil, nil): return true
        case let (x?, y?): return x.utf16.elementsEqual(y.utf16)
        default: return false
        }
    }

    /// Each actor's open activations, oldest first: Mermaid ends an actor's latest, so each is a stack.
    private var stacks: [[SeqActivationGeo]] = []

    private func actorActivations(_ id: Int) -> Int { id >= 0 && id < stacks.count ? stacks[id].count : 0 }

    /// Opens `act`: on its actor's stack, with the extremes of the stack so far, and last among the open ones.
    private func push(_ act: SeqActivationGeo) {
        guard act.actor >= 0 && act.actor < stacks.count else { return }
        act.lowest = act.startx
        act.highest = act.stopx
        if let under = stacks[act.actor].last {
            act.lowest = min(under.lowest, act.startx)
            act.highest = max(under.highest, act.stopx)
        }
        act.since = yLog.count
        stacks[act.actor].append(act)
        activations.append(act)
    }

    /// activationBounds: the lifeline's x and the stacked activations on it.
    private func activationBounds(_ a: SeqActorGeo) -> (Double, Double) {
        var left = a.x + a.width / 2.0 - 1.0
        var right = a.x + a.width / 2.0 + 1.0
        if a.index >= 0 && a.index < stacks.count, let top = stacks[a.index].last {
            left = min(left, top.lowest)
            right = max(right, top.highest)
        }
        return (left, right)
    }

    func run() throws -> SequenceGeometry {
        let conf = conf0
        for i in 0..<model.participants.count {
            actors.append(SeqActorGeo(i))
            stacks.append([])
            byId[Array(model.participants[i].id.utf16)] = i
        }
        for i in 0..<model.boxes.count { boxes.append(SeqBoxGeo(i)) }

        let events = model.events
        let messageWidths = try maxMessageWidthPerActor()
        rowHeight = try actorMargins(messageWidths)

        let hasBoxes = !boxes.isEmpty
        var hasBoxTitles = false
        for b in model.boxes where !(b.name ?? "").isEmpty { hasBoxTitles = true }
        if hasBoxes {
            bump(conf.boxMargin)
            if hasBoxTitles, let first = boxes.first { bump(first.textMaxHeight) }
        }

        // hideUnusedParticipants: only the participants a message, note or activation names.
        var keys: [Int] = []
        if conf.hideUnusedParticipants {
            var used = Set<[UInt16]>() // lookup only, never iterated
            for e in events {
                if let f = e.from { used.insert(Array(f.utf16)) }
                if let t = e.to { used.insert(Array(t.utf16)) }
            }
            for i in 0..<actors.count {
                if used.contains(Array(participant(i).id.utf16)) { keys.append(i) } else { actors[i].shown = false }
            }
        } else {
            for i in 0..<actors.count { keys.append(i) }
        }
        try addActorRenderingData(keys)
        let loopWidths = try calculateLoopBounds()

        // The events, in order.
        var sequenceIndex = 1.0
        var sequenceStep = 1.0
        // The database's showSequenceNumbers, which `autonumber` turns on and off; the scene also
        // numbers every message when the config's showSequenceNumbers is set.
        var numbersVisible = false
        var messages: [SeqMessageGeo] = []
        var notes: [SeqNoteGeo] = []
        var loops: [SeqLoopGeo] = []
        var drawnActivations: [SeqActivationGeo] = []
        for index in 0..<events.count {
            let e = events[index]
            if e.kind == .note {
                if let note = noteModels[index] {
                    try drawNote(note)
                    notes.append(note)
                }
            } else if e.kind == .activeStart || e.kind == .centralConnection || e.kind == .centralConnectionReverse {
                newActivation(e)
            } else if e.kind == .activeEnd {
                if let act = activeEnd(e, verticalPos) { drawnActivations.append(act) }
            } else if e.kind == .rectStart {
                let loop = SeqLoopGeo(index, e.kind)
                loop.fill = e.text ?? ""
                try loopStart(loopWidths, e, conf.boxMargin, conf.boxMargin, loop)
            } else if SequenceKinds.isBlockStart(e.kind) {
                try loopStart(loopWidths, e, conf.boxMargin, conf.boxMargin + conf.boxTextMargin, SeqLoopGeo(index, e.kind))
                // PAR_START, PAR_OVER_START: saveVerticalPos, which does nothing (no loop sets `overlap`).
            } else if SequenceKinds.isDivider(e.kind) {
                try section(loopWidths, e, conf.boxMargin + conf.boxTextMargin, conf.boxMargin)
            } else if SequenceKinds.isBlockEnd(e.kind) {
                if let loop = sequenceItems.popLast() {
                    loop.endEvent = index
                    loops.append(loop)
                    // An empty block has no bounds (Mermaid's NaN); it moves nothing.
                    if let s = loop.stopy { bump(s - verticalPos) }
                }
            } else if e.kind == .autonumber {
                if let start = e.autonumberStart, start != 0.0 { sequenceIndex = start }
                if let step = e.autonumberStep, step != 0.0 { sequenceStep = step }
                numbersVisible = e.autonumberVisible
            } else if e.kind.isMessage {
                if let m = messageModels[index] {
                    m.starty = verticalPos
                    m.sequenceIndex = sequenceIndex
                    m.sequenceVisible = numbersVisible
                    let lineStartY = boundMessage(m)
                    m.lineStartY = lineStartY
                    adjustCreatedDestroyed(e, m, lineStartY, index)
                    messages.append(m)
                }
            }
            if e.kind.isMessage {
                // Mermaid rounds to two decimals against floating point error (JavaScript's round).
                sequenceIndex = ((sequenceIndex + sequenceStep) * 100.0 + 0.5).rounded(.down) / 100.0
            }
        }
        // Blocks still open (lenient mode closes them in the model, so only on a hand-made model).
        while let loop = sequenceItems.popLast() { loops.append(loop) }

        // The footer row.
        if conf.mirrorActors {
            bump(conf.boxMargin * 2.0)
            var maxHeight = 0.0
            for k in keys {
                let a = actors[k]
                if a.stopy == nil { a.stopy = verticalPos }
                a.footerY = a.stopy
                maxHeight = max(maxHeight, a.height)
            }
            bump(maxHeight + conf.boxMargin)
        }

        // fixLifeLineHeights.
        for k in keys {
            let a = actors[k]
            if !conf.mirrorActors, let s = a.stopy {
                a.lifelineEnd = s + a.height / 2.0
            } else if conf.mirrorActors, let s = a.stopy {
                a.lifelineEnd = s
            } else {
                // Mermaid leaves the line at y 2000, cut by the view box; merfolk ends it at the bottom.
                a.lifelineEnd = -1.0
            }
        }

        // The boxes.
        for b in placedBoxes {
            b.height = verticalPos - b.y
            insert(b.x, b.y, b.x + b.width, b.height)
            let boxPadding = conf.boxMargin * 2.0
            b.startx = b.x - boxPadding
            b.starty = b.y - boxPadding * 0.25
            b.stopx = b.startx + b.width + 2.0 * boxPadding
            b.stopy = b.starty + b.height + boxPadding * 0.75
        }
        if hasBoxes { bump(conf.boxMargin) }

        let bx = startx ?? 0.0
        let by = starty ?? 0.0
        let ex = stopx ?? 0.0
        let ey = stopy ?? 0.0
        var height = ey - by + 2.0 * conf.diagramMarginY
        if conf.mirrorActors { height = height - conf.boxMargin + conf.bottomMarginAdj }
        let width = ex - bx + 2.0 * conf.diagramMarginX
        var titleRequest: TextRequest?
        var titleMeasured: TextMeasurement?
        if let title = model.title, !title.isEmpty {
            let r = request(title, messageFont, .infinity)
            titleRequest = r
            titleMeasured = try measure(r)
        }
        let extraForTitle = titleRequest != nil ? 40.0 : 0.0
        let extraForNeoActors = !model.participants.isEmpty ? 30.0 : 0.0
        for a in actors where a.lifelineEnd < 0.0 { a.lifelineEnd = ey }
        // parity: block keywords, ASCII.
        var keywords: [String: TextMeasurement] = [:] // lookup only, never iterated
        for loop in loops {
            let kw = SequenceScene.keyword(loop.kind)
            if keywords[kw] == nil { keywords[kw] = try measure(TextRequest(kw, size: messageFont)) }
        }
        // parity: sequence numbers, ASCII digits.
        var numbers: [String: TextMeasurement] = [:] // lookup only, never iterated
        for m in messages {
            if !(m.sequenceVisible || conf.showSequenceNumbers) { continue }
            let label = JsNumber.string(m.sequenceIndex)
            if numbers[label] == nil { numbers[label] = try measure(TextRequest(label, size: SequenceScene.numberSize(label))) }
        }

        return SequenceGeometry(
            actors: actors, boxes: boxes, messages: messages, notes: notes, loops: loops, activations: drawnActivations,
            originX: bx - conf.diagramMarginX, originY: -(conf.diagramMarginY + extraForTitle), width: width,
            height: height + extraForTitle + extraForNeoActors, titleRequest: titleRequest, title: titleMeasured, titleY: -25.0,
            boundsStartX: bx, boundsStopX: ex, conf: conf, rowHeight: rowHeight,
            messageFontSize: messageFont, keywords: keywords, numbers: numbers
        )
    }

    // MARK: getMaxMessageWidthPerActor

    private func maxMessageWidthPerActor() throws -> [Int: Double] {
        let conf = conf0
        var widths: [Int: Double] = [:] // lookup only; each key is read by actorMargins on its own
        func raise(_ i: Int?, _ w: Double) {
            guard let i else { return }
            widths[i] = max(widths[i] ?? 0.0, w)
        }
        for e in model.events {
            guard let toIndex = index(e.to), let fromIndex = index(e.from), toIndex < model.participants.count else { continue }
            let to = participant(toIndex)
            let isNote = e.placement != nil
            if e.placement == .leftOf && to.prevActor == nil { continue }
            if e.placement == .rightOf && to.nextActor == nil { continue }
            let size = isNote ? noteFont : messageFont
            let text = e.text ?? ""
            let measured = wraps(e) ? try dims(text, size, conf.width - 2.0 * conf.wrapPadding) : try dims(text, size)
            let messageWidth = widthOf(measured) + 2.0 * conf.wrapPadding
            let prev = index(to.prevActor)
            if !isNote && same(e.from, to.nextActor) {
                raise(toIndex, messageWidth)
            } else if !isNote && same(e.from, to.prevActor) {
                raise(fromIndex, messageWidth)
            } else if !isNote && same(e.from, e.to) {
                raise(fromIndex, messageWidth / 2.0)
                raise(toIndex, messageWidth / 2.0)
            } else if e.placement == .rightOf {
                raise(fromIndex, messageWidth)
            } else if e.placement == .leftOf {
                raise(prev, messageWidth)
            } else if e.placement == .over {
                if to.prevActor != nil { raise(prev, messageWidth / 2.0) }
                if to.nextActor != nil { raise(fromIndex, messageWidth / 2.0) }
            }
        }
        return widths
    }

    // MARK: calculateActorMargins

    private func actorMargins(_ messageWidths: [Int: Double]) throws -> Double {
        let conf = conf0
        var maxHeight = 0.0
        for a in actors {
            let p = participant(a.index)
            let wrapWidth = wraps(p) ? conf.width - 2.0 * conf.wrapPadding : .infinity
            let r = request(p.label, actorFont, wraps(p) ? max(wrapWidth, 1.0) : .infinity)
            let m = p.label.isEmpty ? nil : try measure(r)
            a.labelRequest = p.label.isEmpty ? nil : r
            a.label = m
            a.width = wraps(p) ? conf.width : max(conf.width, widthOf(m) + 2.0 * conf.wrapPadding)
            // The neo band model: glyph band 44, gaps 6 and 6, and the label.
            a.height = max(44.0 + 6.0 + heightOf(m) + 6.0, conf.height)
            maxHeight = max(maxHeight, a.height)
        }
        for i in 0..<actors.count {
            guard let w = messageWidths[i] else { continue }
            let a = actors[i]
            guard let next = actor(participant(i).nextActor) else {
                a.margin = max(w + conf.actorMargin - a.width / 2.0, conf.actorMargin)
                continue
            }
            a.margin = max(w + conf.actorMargin - a.width / 2.0 - next.width / 2.0, conf.actorMargin)
        }
        var maxBoxHeight = 0.0
        for b in boxes {
            let box = model.boxes[b.index]
            var total = 0.0
            for key in box.participants {
                guard let a = actor(key) else { continue }
                total += a.width + (a.margin ?? 0.0)
            }
            total += conf.boxMargin * 8.0
            total -= 2.0 * conf.boxTextMargin
            var m: TextMeasurement?
            if let name = box.name, !name.isEmpty {
                m = box.wrap ? try dims(name, messageFont, total - 2.0 * conf.wrapPadding) : try dims(name, messageFont)
                if m != nil {
                    b.nameRequest = request(name, messageFont, box.wrap ? max(total - 2.0 * conf.wrapPadding, 1.0) : .infinity)
                }
            }
            b.name = m
            maxBoxHeight = max(heightOf(m), maxBoxHeight)
            let minWidth = max(total, widthOf(m) + 2.0 * conf.wrapPadding)
            b.margin = conf.boxTextMargin
            if total < minWidth { b.margin += (minWidth - total) / 2.0 }
        }
        for b in boxes { b.textMaxHeight = maxBoxHeight }
        return max(maxHeight, conf.height)
    }

    // MARK: addActorRenderingData

    private var placedBoxes: [SeqBoxGeo] = []

    private func addActorRenderingData(_ keys: [Int]) throws {
        let conf = conf0
        var prevWidth = 0.0
        var prevMargin = 0.0
        var prevBox: Int?
        var maxHeight = 0.0
        for k in keys {
            let a = actors[k]
            let box = participant(k).box.flatMap { $0 < boxes.count ? $0 : nil }
            if let pb = prevBox, pb != box {
                placedBoxes.append(boxes[pb])
                prevMargin += conf.boxMargin + boxes[pb].margin
            }
            if let b = box, b != prevBox {
                boxes[b].x = prevWidth + prevMargin
                boxes[b].y = 0.0
                prevMargin += boxes[b].margin
            }
            a.width = max(a.width != 0.0 ? a.width : conf.width, conf.width)
            a.height = max(a.height != 0.0 ? a.height : rowHeight, rowHeight)
            if let margin = a.margin, margin != 0.0 { a.margin = margin } else { a.margin = conf.actorMargin }
            maxHeight = max(maxHeight, a.height)
            // A participant a message creates gets room for its box to come in (Mermaid tests the
            // index's truthiness, so one created before any message gets none).
            if let created = participant(k).createdAt, created != 0 { prevMargin += a.width / 2.0 }
            a.x = prevWidth + prevMargin
            a.starty = verticalPos
            insert(a.x, 0.0, a.x + a.width, a.height)
            prevWidth += a.width + prevMargin
            if let b = box { boxes[b].width = prevWidth + boxes[b].margin - boxes[b].x }
            prevMargin = a.margin ?? conf.actorMargin
            prevBox = box
        }
        if let pb = prevBox { placedBoxes.append(boxes[pb]) }
        bump(maxHeight)
    }

    // MARK: calculateLoopBounds, buildMessageModel, buildNoteModel

    private var messageModels: [Int: SeqMessageGeo] = [:] // lookup only, never iterated
    private var noteModels: [Int: SeqNoteGeo] = [:] // lookup only, never iterated

    /// One block's width for wrapping its label (calculateLoopBounds' `loops[id].width`).
    private final class LoopWidth {
        var from = 9_007_199_254_740_991.0
        var to = -9_007_199_254_740_991.0
        var width = 0.0
    }

    /// A block's running label width after one more message or note `extent` wide. Mermaid's
    /// `max(width, extent) - labelBoxWidth` takes the label box off again at every message, so a
    /// block's label wraps narrower the more the block holds; the phone fit's wrap takes it off each
    /// extent once.
    private func loopWidth(_ width: Double, _ extent: Double) -> Double {
        forceWrap ? max(width, extent - conf0.labelBoxWidth) : max(width, extent) - conf0.labelBoxWidth
    }

    /// The wrap width of a block's label (Mermaid's `loopWidth - 2 * wrapPadding`). The phone fit's
    /// wrap gives it at least a participant's width, as it gives every message.
    private func blockLabelWidth(_ loopWidth: Double) -> Double {
        let w = forceWrap ? max(loopWidth, conf0.width) : loopWidth
        return max(w - 2.0 * conf0.wrapPadding, 1.0)
    }

    private func calculateLoopBounds() throws -> [Int: LoopWidth] {
        let conf = conf0
        var loops: [Int: LoopWidth] = [:] // lookup only, never iterated
        var stack: [(Int, LoopWidth)] = []
        for index in 0..<model.events.count {
            let e = model.events[index]
            switch e.kind {
            case .loopStart, .altStart, .optStart, .parStart, .parOverStart, .criticalStart, .breakStart:
                stack.append((index, LoopWidth()))
            case .altElse, .parAnd, .criticalOption:
                if !(e.text ?? "").isEmpty, let current = stack.last {
                    loops[current.0] = current.1
                    loops[index] = current.1
                }
            case .loopEnd, .altEnd, .optEnd, .parEnd, .criticalEnd, .breakEnd:
                if let current = stack.popLast() { loops[current.0] = current.1 }
            case .activeStart:
                if let a = actor(e.from) {
                    let stacked = actorActivations(a.index)
                    let x = a.x + a.width / 2.0 + (Double(stacked - 1) * conf.activationWidth) / 2.0
                    let act = SeqActivationGeo(a.index)
                    act.startx = x
                    act.stopx = x + conf.activationWidth
                    push(act)
                }
            case .activeEnd:
                // These activations are only for widths: no starty is read.
                _ = endActivation(e.from, false)
            default:
                break
            }
            if e.placement != nil {
                guard let note = try buildNoteModel(index, e) else { continue }
                noteModels[index] = note
                for (_, current) in stack {
                    current.from = min(current.from, note.startx)
                    current.to = max(current.to, note.startx + note.width)
                    current.width = loopWidth(current.width, abs(current.from - current.to))
                }
            } else if e.kind.isMessage {
                guard let m = try buildMessageModel(index, e) else { continue }
                messageModels[index] = m
                if m.startx != 0.0 && m.stopx != 0.0 && !stack.isEmpty {
                    for (_, current) in stack {
                        if m.startx == m.stopx {
                            guard let from = actor(e.from), let to = actor(e.to) else { continue }
                            current.from = min(min(from.x - m.width / 2.0, from.x - from.width / 2.0), current.from)
                            current.to = max(max(to.x + m.width / 2.0, to.x + from.width / 2.0), current.to)
                            current.width = loopWidth(current.width, abs(current.to - current.from))
                        } else {
                            current.from = min(m.startx, current.from)
                            current.to = max(m.stopx, current.to)
                            current.width = loopWidth(current.width, m.width)
                        }
                    }
                }
            }
        }
        activations.removeAll()
        for k in stacks.indices { stacks[k].removeAll() }
        return loops
    }

    /// endActivation: the actor's latest activation (Mermaid's `splice(lastIndexOf)`, which takes the last
    /// one when there is none); with `settling`, the starty of each open one is brought up to date.
    private func endActivation(_ id: String?, _ settling: Bool = true) -> SeqActivationGeo? {
        guard var target = activations.last else { return nil }
        // The actor's latest is the top of its stack; the last open one is the top of its actor's.
        if let a = actor(id), a.index >= 0, a.index < stacks.count, let top = stacks[a.index].last { target = top }
        var i = activations.count - 1
        while i > 0 && activations[i] !== target { i -= 1 }
        // It and those after it change places: their starty takes the updates at their old ones. Those
        // after it are charged, in the width pre-pass too (finding it walks past them and removing it
        // moves them): activations ended out of order move all those opened after them, the product of
        // their numbers in all, and an exact starty needs each move. A move takes about 10 ns on the
        // API 24 emulator and in the iOS Simulator, a thirtieth of the corpus's median unit: one unit
        // per `movesPerUnit` moved, or part of it. Once stopped, the layout is not used, so it does
        // not settle them.
        let moved = activations.count - 1 - i
        let going = moved == 0 || control.charge((moved + Self.movesPerUnit - 1) / Self.movesPerUnit)
        if settling && going {
            for k in i..<activations.count { settle(activations[k], k) }
        }
        if target.actor >= 0 && target.actor < stacks.count { _ = stacks[target.actor].popLast() }
        return activations.remove(at: i)
    }

    /// Activations moved a unit, as one ends before those opened after it (`endActivation`).
    private static let movesPerUnit = 32

    private func buildNoteModel(_ index: Int, _ e: SequenceEvent) throws -> SeqNoteGeo? {
        let conf = conf0
        guard let from = actor(e.from), let to = actor(e.to) else { return nil }
        let sx = from.x
        let ex = to.x
        let text = e.text ?? ""
        let shouldWrap = wraps(e) && !text.isEmpty
        var measured = shouldWrap ? try dims(text, noteFont, conf.width) : try dims(text, noteFont)
        let n = SeqNoteGeo(index)
        n.width = shouldWrap ? conf.width : max(conf.width, widthOf(measured) + 2.0 * conf.noteMargin)
        n.startx = from.x
        if e.placement == .rightOf {
            n.width = shouldWrap
                ? max(conf.width, widthOf(measured))
                : max(from.width / 2.0 + to.width / 2.0, widthOf(measured) + 2.0 * conf.noteMargin)
            n.startx = sx + (from.width + conf.actorMargin) / 2.0
        } else if e.placement == .leftOf {
            n.width = shouldWrap
                ? max(conf.width, widthOf(measured) + 2.0 * conf.noteMargin)
                : max(from.width / 2.0 + to.width / 2.0, widthOf(measured) + 2.0 * conf.noteMargin)
            n.startx = sx - n.width + (from.width - conf.actorMargin) / 2.0
        } else if same(e.to, e.from) {
            measured = shouldWrap ? try dims(text, noteFont, max(conf.width, from.width)) : try dims(text, noteFont)
            n.width = shouldWrap ? max(conf.width, from.width) : max(max(from.width, conf.width), widthOf(measured) + 2.0 * conf.noteMargin)
            n.startx = sx + (from.width - n.width) / 2.0
        } else {
            n.width = abs(sx + from.width / 2.0 - (ex + to.width / 2.0)) + conf.actorMargin
            n.startx = sx < ex ? sx + from.width / 2.0 - conf.actorMargin / 2.0 : ex + to.width / 2.0 - conf.actorMargin / 2.0
        }
        let wrapWidth = shouldWrap ? n.width - 2.0 * conf.wrapPadding : .infinity
        if !text.isEmpty {
            n.textRequest = request(text, noteFont, shouldWrap ? max(wrapWidth, 1.0) : .infinity)
        }
        return n
    }

    private func buildMessageModel(_ index: Int, _ e: SequenceEvent) throws -> SeqMessageGeo? {
        let conf = conf0
        guard let fromA = actor(e.from), let toA = actor(e.to) else { return nil }
        let (fromLeft, fromRight) = activationBounds(fromA)
        let (toLeft, toRight) = activationBounds(toA)
        let toRightward = fromLeft <= toLeft
        var sx = toRightward ? fromRight : fromLeft
        var ex = toRightward ? toLeft : toRight
        // The neo look's 3-unit offset.
        if e.kind != .solidOpen { ex += toRightward ? -3.0 : 3.0 }
        if SequenceKinds.isBidirectional(e.kind) { sx += toRightward ? 3.0 : -3.0 }
        sx += centralOffset(e, toRightward)
        let toActivation = abs(toLeft - toRight) > 2.0
        let adjust = toRightward ? -1.0 : 1.0
        if same(e.from, e.to) {
            ex = sx
        } else {
            if e.activate && !toActivation { ex += adjust * (conf.activationWidth / 2.0 - 1.0) }
            if !noHeadOffset(e.kind) { ex += adjust * 3.0 }
            if startOffset(e.kind) { sx -= adjust * 3.0 }
        }
        let bounded = abs(sx - ex)
        let text = e.text ?? ""
        let wrapWidth = max(bounded + 2.0 * conf.wrapPadding, conf.width)
        let m = SeqMessageGeo(index)
        if !text.isEmpty {
            m.textRequest = request(text, messageFont, wraps(e) ? wrapWidth : .infinity)
        }
        let measured = try m.textRequest.map { try measure($0) }
        m.text = measured
        m.width = max(max(wraps(e) ? 0.0 : widthOf(measured) + 2.0 * conf.wrapPadding, bounded + 2.0 * conf.wrapPadding), conf.width)
        m.startx = sx
        m.stopx = ex
        m.fromBounds = min(min(fromLeft, fromRight), min(toLeft, toRight))
        m.toBounds = max(max(fromLeft, fromRight), max(toLeft, toRight))
        return m
    }

    /// calculateCentralConnectionOffset.
    private func centralOffset(_ e: SequenceEvent, _ toRightward: Bool) -> Double {
        var offset = 0.0
        let reverse = e.centralConnection == .centralConnectionReverse || e.centralConnection == .centralConnectionDual
        if reverse { offset += 4.0 }
        if reverse && SequenceKinds.isBidirectional(e.kind) { offset += toRightward ? 0.0 : -6.0 }
        return offset
    }

    /// The kinds whose end Mermaid does not pull back 3 units for an arrowhead.
    private func noHeadOffset(_ k: SequenceEventKind) -> Bool {
        switch k {
        case .solidOpen, .dottedOpen, .stickTop, .stickBottom, .stickTopDotted, .stickBottomDotted, .solidArrowTopReverseDotted,
             .solidArrowBottomReverseDotted, .stickArrowTopReverse, .stickArrowBottomReverse, .stickArrowTopReverseDotted,
             .stickArrowBottomReverseDotted, .solidArrowTopReverse, .solidArrowBottomReverse:
            return true
        default:
            return false
        }
    }

    /// The kinds whose start Mermaid moves 3 units in for a head at the sender.
    private func startOffset(_ k: SequenceEventKind) -> Bool {
        switch k {
        case .bidirectionalSolid, .bidirectionalDotted, .solidArrowTopReverseDotted, .solidArrowBottomReverseDotted, .solidArrowTopReverse,
             .solidArrowBottomReverse:
            return true
        default:
            return false
        }
    }

    // MARK: the render loop's pieces

    private func drawNote(_ n: SeqNoteGeo) throws {
        let conf = conf0
        bump(conf.boxMargin)
        n.height = conf.boxMargin
        n.starty = verticalPos
        if n.width == 0.0 { n.width = conf.width }
        let measured = try n.textRequest.map { try measure($0) }
        n.text = measured
        let textHeight = heightOf(measured)
        n.height += textHeight + 2.0 * conf.noteMargin
        bump(textHeight + 2.0 * conf.noteMargin)
        n.stopy = n.starty + textHeight + 2.0 * conf.noteMargin
        n.stopx = n.startx + n.width
        insert(n.startx, n.starty, n.stopx, n.stopy)
    }

    private func newActivation(_ e: SequenceEvent) {
        guard let a = actor(e.from) else { return }
        let stacked = actorActivations(a.index)
        let x = a.x + a.width / 2.0 + (Double(stacked - 1) * conf0.activationWidth) / 2.0
        let act = SeqActivationGeo(a.index)
        act.startx = x
        act.starty = verticalPos + 2.0
        act.stopx = x + conf0.activationWidth
        push(act)
    }

    private func activeEnd(_ e: SequenceEvent, _ at: Double) -> SeqActivationGeo? {
        guard let act = endActivation(e.from) else { return nil }
        var y = at
        let sy = act.starty ?? y
        if sy + 18.0 > y {
            act.starty = y - 6.0
            y += 12.0
        }
        act.endY = y
        act.depth = actorActivations(act.actor)
        act.drawn = true
        insert(act.startx, y - 10.0, act.stopx, y)
        return act
    }

    private func loopStart(_ widths: [Int: LoopWidth], _ e: SequenceEvent, _ pre: Double, _ post: Double, _ loop: SeqLoopGeo) throws {
        bump(pre)
        var heightAdjust = post
        let w = widths[e.index]
        let text = e.text ?? ""
        if !text.isEmpty, let w, loop.kind != .rectStart {
            // Mermaid wraps the label, in brackets, to the block's width.
            let r = request("[" + text + "]", messageFont, blockLabelWidth(w.width))
            loop.titleRequest = r
            let m = try measure(r)
            loop.title = m
            heightAdjust = post + max(m.height, conf0.labelBoxHeight)
        } else if !text.isEmpty && loop.kind != .rectStart {
            let r = request(text, messageFont, .infinity)
            loop.titleRequest = r
            loop.title = try measure(r)
        }
        loop.starty = verticalPos
        sequenceItems.append(loop)
        bump(heightAdjust)
    }

    private func section(_ widths: [Int: LoopWidth], _ e: SequenceEvent, _ pre: Double, _ post: Double) throws {
        bump(pre)
        var heightAdjust = post
        let w = widths[e.index]
        let text = e.text ?? ""
        var r: TextRequest?
        var m: TextMeasurement?
        if !text.isEmpty, let w {
            let req = request("[" + text + "]", messageFont, blockLabelWidth(w.width))
            r = req
            let mm = try measure(req)
            m = mm
            heightAdjust = post + max(mm.height, conf0.labelBoxHeight)
        } else if !text.isEmpty {
            let req = request(text, messageFont, .infinity)
            r = req
            m = try measure(req)
        }
        if let loop = sequenceItems.last {
            loop.sectionY.append(verticalPos)
            loop.sectionEvents.append(e.index)
            loop.sectionRequests.append(r)
            loop.sectionTitles.append(m)
        }
        bump(heightAdjust)
    }

    /// boundMessage: the message's rows; returns where its line is.
    private func boundMessage(_ m: SeqMessageGeo) -> Double {
        let conf = conf0
        bump(10.0)
        let measured = m.text
        let lines = measured?.lines.count ?? 1
        let textHeight = heightOf(measured)
        let lineHeight = textHeight / Double(lines > 0 ? lines : 1)
        m.height += lineHeight
        bump(lineHeight)
        var totalOffset = textHeight - 10.0
        let textWidth = widthOf(measured)
        let lineStartY: Double
        if m.startx == m.stopx {
            var y = verticalPos + totalOffset
            if !conf.rightAngles {
                totalOffset += conf.boxMargin
                y = verticalPos + totalOffset
            }
            lineStartY = y
            totalOffset += 30.0
            let dx = max(textWidth / 2.0, conf.width / 2.0)
            insert(m.startx - dx, verticalPos - 10.0 + totalOffset, m.stopx + dx, verticalPos + 30.0 + totalOffset)
        } else {
            totalOffset += conf.boxMargin
            lineStartY = verticalPos + totalOffset
            insert(m.startx, lineStartY - 10.0, m.stopx, lineStartY)
        }
        bump(totalOffset)
        m.height += totalOffset
        m.stopy = m.starty + m.height
        insert(m.fromBounds, m.starty, m.toBounds, m.stopy)
        return lineStartY
    }

    /// adjustCreatedDestroyedData.
    private func adjustCreatedDestroyed(_ e: SequenceEvent, _ m: SeqMessageGeo, _ lineStartY: Double, _ index: Int) {
        let conf = conf0
        guard let from = actor(e.from), let to = actor(e.to) else { return }
        func receiver(_ a: SeqActorGeo, _ adjustment: Double) {
            if a.x < from.x {
                insert(m.stopx - adjustment, m.starty, m.startx, m.stopy + a.height / 2.0 + conf.noteMargin)
                m.stopx = m.stopx + adjustment
            } else {
                insert(m.startx, m.starty, m.stopx + adjustment, m.stopy + a.height / 2.0 + conf.noteMargin)
                m.stopx = m.stopx - adjustment
            }
        }
        func sender(_ a: SeqActorGeo, _ adjustment: Double) {
            if a.x < to.x {
                insert(m.startx - adjustment, m.starty, m.stopx, m.stopy + a.height / 2.0 + conf.noteMargin)
                m.startx = m.startx + adjustment
            } else {
                insert(m.stopx, m.starty, m.startx + adjustment, m.stopy + a.height / 2.0 + conf.noteMargin)
                m.startx = m.startx - adjustment
            }
        }
        func glyph(_ a: SeqActorGeo) -> Bool {
            let t = participant(a.index).type
            return t == "actor" || t == "control" || t == "entity" || t == "database"
        }
        let toP = participant(to.index)
        let fromP = participant(from.index)
        if toP.createdAt == index {
            let adjustment = glyph(to) ? 36.0 / 2.0 + 3.0 : to.width / 2.0 + 3.0
            receiver(to, adjustment)
            to.starty = lineStartY - to.height / 2.0
            bump(to.height / 2.0)
        } else if fromP.destroyedAt == index {
            if conf.mirrorActors {
                let adjustment = glyph(from) ? 36.0 / 2.0 : from.width / 2.0
                sender(from, adjustment)
            }
            from.stopy = lineStartY - from.height / 2.0
            bump(from.height / 2.0)
        } else if toP.destroyedAt == index {
            if conf.mirrorActors {
                let adjustment = glyph(to) ? 36.0 / 2.0 + 3.0 : to.width / 2.0 + 3.0
                receiver(to, adjustment)
            }
            to.stopy = lineStartY - to.height / 2.0
            bump(to.height / 2.0)
        }
    }
}
