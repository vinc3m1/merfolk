// The size guess for placeholders: stable tier (EstimatedSize, Merfolk.estimatedSize); the
// model-based entry point is preview, the text-based one (ofText) internal. Port changes line by
// line to EstimatedSize.kt.
// Arithmetic only (+ - * /), so Kotlin and Swift agree to the bit.

/// A guessed diagram size in points, before any text is measured (native architecture doc,
/// section 8, "Before layout"). Zero for nothing to draw.
///
/// The guess uses only counts and the direction, with neo-lite's metrics: every node is a one-line
/// rectangle at its minimum width (152 × 41.5), nodes are packed into ranks of
/// `1 + (nodes - 1) / 6` (integer division) side by side, ranks are `rankSpacing` (48) apart plus
/// room for edge labels in proportion to the labelled edges (17.5 for TB and BT, 60 for LR and RL),
/// nodes in a rank `nodeSpacing` (40) apart, and `diagramPadding` (8) on every side.
///
/// For a view that adapts the layout to its width (`LayoutPolicy.adaptive`), the guess follows the
/// planner's ladder without measuring anything, each rung only when the one before is wider than the
/// width class's budget: Pele's tight spacing (half the node spacing, three quarters of the rank
/// spacing); then nodes narrower, as wrapped labels make them, just enough to fit (2 points under the
/// budget, as wrap widths aim) but never below the planner's wrap floor of 5 ems; then, for a
/// top-level `LR` or `RL` flowchart the planner may turn, running down (`TB` or `BT`) with tight
/// spacing, and then narrower too. Otherwise the narrowest guess across: as the planner, the guess
/// turns only when that makes it fit. Nodes stay one line tall.
///
/// Equality is Kotlin's `Double.equals`: by bit pattern, with every NaN equal.
public struct EstimatedSize: Hashable, Sendable, CustomStringConvertible {
    public let width: Double
    public let height: Double

    public init(width: Double, height: Double) {
        self.width = width
        self.height = height
    }

    /// Nothing to draw.
    public static let zero = EstimatedSize(width: 0.0, height: 0.0)

    /// The most of a source ``ofText(_:)`` reads, in UTF-16 code units.
    static let textScanUnits = 8_192

    /// The longest a source is counted when ``ofText(_:)`` scales its statements: twice the core's own limit.
    static let textCountUnits = 100_000

    /// The width of every ``ofText(_:)`` guess: views fit a guess to their width, so a phone row keeps its height.
    static let textWidth = 320.0

    /// A guess at the height `source` is drawn at in a phone's list row, from its text alone, before it
    /// is parsed: what a view's placeholder shows on its first frame (list defaults design, section 1).
    /// No parse; it reads at most ``textScanUnits`` code units (and counts at most ``textCountUnits``),
    /// so it is cheap on the main thread whatever the source.
    ///
    /// The header (the first line that is not blank, a `%%` comment or directive, or in a leading `---`
    /// frontmatter block) picks the diagram type by its first word, without regard to ASCII case. The
    /// statements are the lines after it that are not blank or `%%`, plus one for each part after a `;`
    /// (on the header's line too). The height is the type's base plus so much per statement
    /// (``textProfiles``, fitted to the Mermaid corpus); the width is ``textWidth``. A source longer than
    /// the scan has its statements scaled by its length (counted up to ``textCountUnits``) over the
    /// scan. No statement is ``zero``, as the parse gives for a header alone.
    ///
    /// It reads the source's UTF-8, which a native string holds, rather than copying out its UTF-16:
    /// everything it looks at (line breaks, blanks, `;`, `%`, `-`, the header's letters and digits) is
    /// ASCII, which both encode alike and which no other character's code units contain, and it stops
    /// after the character that brings the count of UTF-16 units to ``textScanUnits``, where Kotlin's scan
    /// of UTF-16 units stops. So the two cores agree.
    package static func ofText(_ source: String) -> EstimatedSize {
        if let guess = source.utf8.withContiguousStorageIfAvailable({ ofText(source, $0) }) { return guess }
        // A bridged string: a copy of its first bytes, enough for the scan (a UTF-16 unit is at most 3 bytes).
        let bytes = Array(source.utf8.prefix(3 * textScanUnits))
        return bytes.withUnsafeBufferPointer { ofText(source, $0) }
    }

    /// The UTF-8 bytes ``ofText(_:)`` reads of `source`, each read counted: its cost on a row's first frame,
    /// counted rather than timed (`EstimatedSizeTests`, `RowHeightTests`).
    package static func textReads(_ source: String) -> Int {
        let counted = CountedBytes(Array(source.utf8))
        _ = ofText(source, counted)
        return counted.reads.count
    }

    /// UTF-8 bytes that count how many times one of them is read.
    private struct CountedBytes: RandomAccessCollection {
        final class Reads {
            var count = 0
        }

        typealias Indices = Range<Int>
        let bytes: [UInt8]
        let reads = Reads()

        init(_ bytes: [UInt8]) { self.bytes = bytes }

        var startIndex: Int { 0 }
        var endIndex: Int { bytes.count }

        subscript(i: Int) -> UInt8 {
            reads.count += 1
            return bytes[i]
        }
    }

    /// ``ofText(_:)`` over `bytes`, the UTF-8 of `source` (all of it, or at least its first ``textScanUnits``
    /// UTF-16 units). Generic so ``textReads(_:)`` can count what it reads.
    private static func ofText<Bytes: RandomAccessCollection<UInt8>>(_ source: String, _ bytes: Bytes) -> EstimatedSize where Bytes.Index == Int {
        // A UTF-16 unit takes at least one byte: no more bytes than the scan, no more units.
        var end = bytes.count
        var length = 0
        if bytes.count > textScanUnits {
            length = min(source.utf16.count, textCountUnits)
            // The bytes of the first textScanUnits units: a lead byte starts a character, of 2 units from 4 bytes up.
            var units = 0
            var b = 0
            while b < bytes.count && units < textScanUnits {
                let c = bytes[b]
                if c & 0xC0 != 0x80 { units += c >= 0xF0 ? 2 : 1 }
                b += 1
            }
            while b < bytes.count && bytes[b] & 0xC0 == 0x80 { b += 1 }
            end = b
        }
        var profile = textGeneral
        var sawHeader = false
        // 0: a frontmatter block may start; 1: inside one; 2: none, or past it.
        var frontmatter = 0
        var statements = 0
        var i = 0
        while i < end {
            var e = i
            while e < end && bytes[e] != newline { e += 1 }
            var s = i
            i = e + 1
            while s < e && isTextBlank(bytes[s]) { s += 1 }
            while e > s && isTextBlank(bytes[e - 1]) { e -= 1 }
            if s == e { continue }
            if !sawHeader {
                let dashes = e - s == 3 && bytes[s] == dash && bytes[s + 1] == dash && bytes[s + 2] == dash
                if frontmatter == 1 {
                    if dashes { frontmatter = 2 }
                    continue
                }
                if frontmatter == 0 && dashes {
                    frontmatter = 1
                    continue
                }
                frontmatter = 2
                if isTextComment(bytes, s, e) { continue }
                var k = s
                while k < e && isTextWordUnit(bytes[k]) { k += 1 }
                profile = textProfile(bytes, s, k)
                sawHeader = true
                statements += textParts(bytes, k, e)
                continue
            }
            if isTextComment(bytes, s, e) { continue }
            statements += 1 + textParts(bytes, s, e)
        }
        if statements == 0 { return zero }
        if textScanUnits < length { statements = statements * length / textScanUnits }
        return EstimatedSize(width: textWidth, height: profile.base + profile.perStatement * Double(statements))
    }

    /// A diagram type's text guess: `base` points plus `perStatement` for each statement.
    struct TextProfile: Sendable {
        let keywords: [[UInt8]]
        let base: Double
        let perStatement: Double

        init(_ keywords: [String], _ base: Double, _ perStatement: Double) {
            self.keywords = keywords.map { Array($0.utf8) }
            self.base = base
            self.perStatement = perStatement
        }
    }

    /// For a header word no type has.
    static let textGeneral = TextProfile([], 84.0, 24.0)

    /// Each type's header words (lower case) and guess, fitted to the drawn heights of the 4,931 Mermaid
    /// corpus sources that lay out, in a 360-point row with the readable fit (list defaults design,
    /// section 1).
    static let textProfiles: [TextProfile] = [
        TextProfile(["graph", "flowchart", "flowchart-elk"], 128.0, 20.0),
        TextProfile(["sequencediagram"], 112.0, 34.0),
        TextProfile(["statediagram", "statediagram-v2"], 64.0, 26.0),
        TextProfile(["classdiagram", "classdiagram-v2"], 20.0, 27.0),
        TextProfile(["erdiagram"], 68.0, 26.0),
        TextProfile(["pie"], 352.0, 11.0),
        TextProfile(["gantt"], 48.0, 18.0),
        TextProfile(["mindmap"], 20.0, 41.0),
        TextProfile(["timeline"], 0.0, 61.0),
        TextProfile(["gitgraph"], 76.0, 16.0),
        TextProfile(["journey"], 0.0, 64.0),
        TextProfile(["quadrantchart"], 356.0, 6.0),
        TextProfile(["xychart", "xychart-beta"], 500.0, 0.0),
        TextProfile(["radar-beta"], 384.0, 0.0),
        TextProfile(["sankey", "sankey-beta"], 400.0, 0.0),
        TextProfile(["block", "block-beta"], 36.0, 14.0),
        TextProfile(["packet", "packet-beta"], 16.0, 62.0),
        TextProfile(["architecture-beta"], 108.0, 25.0),
        TextProfile(["kanban"], 32.0, 38.0),
        TextProfile(["requirementdiagram"], 0.0, 21.0),
        TextProfile(["c4context", "c4container", "c4component", "c4dynamic", "c4deployment"], 100.0, 53.0),
        // Mermaid's 400 by 100 picture in the row, whatever follows the header.
        TextProfile(["info"], 90.0, 0.0),
    ]

    /// The profile whose header word is `units[from..<to]`, without regard to ASCII case; ``textGeneral`` for none.
    private static func textProfile<Bytes: RandomAccessCollection<UInt8>>(_ units: Bytes, _ from: Int, _ to: Int) -> TextProfile where Bytes.Index == Int {
        for p in textProfiles {
            for k in p.keywords {
                if k.count != to - from { continue }
                var j = 0
                while j < k.count && lowerAscii(units[from + j]) == k[j] { j += 1 }
                if j == k.count { return p }
            }
        }
        return textGeneral
    }

    /// The parts after a `;` in `units[from..<to]`: each `;` followed, before the next one, by something not blank.
    private static func textParts<Bytes: RandomAccessCollection<UInt8>>(_ units: Bytes, _ from: Int, _ to: Int) -> Int where Bytes.Index == Int {
        var parts = 0
        var afterSemicolon = false
        for p in from..<to {
            let c = units[p]
            if c == semicolon {
                afterSemicolon = true
            } else if afterSemicolon && !isTextBlank(c) {
                parts += 1
                afterSemicolon = false
            }
        }
        return parts
    }

    /// True for a line `units[from..<to]` (not blank) that starts with `%%`: a comment or a directive.
    private static func isTextComment<Bytes: RandomAccessCollection<UInt8>>(_ units: Bytes, _ from: Int, _ to: Int) -> Bool where Bytes.Index == Int {
        to - from >= 2 && units[from] == percent && units[from + 1] == percent
    }

    private static func isTextBlank(_ c: UInt8) -> Bool { c == space || c == tab || c == carriageReturn }

    private static func isTextWordUnit(_ c: UInt8) -> Bool {
        (c >= lowerA && c <= lowerZ) || (c >= upperA && c <= upperZ) || (c >= digit0 && c <= digit9) || c == dash
    }

    private static func lowerAscii(_ c: UInt8) -> UInt8 { c >= upperA && c <= upperZ ? c + (lowerA - upperA) : c }

    private static let newline: UInt8 = 0x0A
    private static let carriageReturn: UInt8 = 0x0D
    private static let space: UInt8 = 0x20
    private static let tab: UInt8 = 0x09
    private static let dash: UInt8 = 0x2D
    private static let semicolon: UInt8 = 0x3B
    private static let percent: UInt8 = 0x25
    private static let lowerA: UInt8 = 0x61
    private static let lowerZ: UInt8 = 0x7A
    private static let upperA: UInt8 = 0x41
    private static let upperZ: UInt8 = 0x5A
    private static let digit0: UInt8 = 0x30
    private static let digit9: UInt8 = 0x39

    /// This size fitted to `width` as views fit diagrams: scaled down to fit, never up. An infinite or
    /// larger `width` keeps the size; a negative or NaN one gives zero.
    public func fitted(_ width: Double) -> EstimatedSize {
        if !(width >= 0.0) { return EstimatedSize.zero }
        if self.width <= width { return self }
        return EstimatedSize(width: width, height: height * width / self.width)
    }

    public static func == (a: EstimatedSize, b: EstimatedSize) -> Bool {
        bits(a.width) == bits(b.width) && bits(a.height) == bits(b.height)
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(Self.bits(width))
        hasher.combine(Self.bits(height))
    }

    private static func bits(_ v: Double) -> UInt64 { v.isNaN ? Double.nan.bitPattern : v.bitPattern }

    public var description: String { "EstimatedSize(\(width) × \(height))" }

    /// The natural-size guess for `model` (no width limit, as authored); ``zero`` for none or no nodes.
    @_spi(Preview)
    public static func of(_ model: DiagramModel?) -> EstimatedSize { of(model, viewport: .unbounded, policy: .asAuthored) }

    /// The guess for `model` laid out for `viewport` under `policy`, before it is fitted to a width:
    /// as authored, or with `.adaptive` following the planner's spacing and flip rungs (see the type).
    /// ``zero`` for none or no nodes.
    package static func of(_ model: DiagramModel?, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        guard let model else { return zero }
        return Families.estimate(model, viewport: viewport, policy: policy)
    }

    /// `of` for a flowchart: the guess the type describes.
    static func ofFlowchart(_ flowchart: FlowchartModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        if flowchart.nodes.isEmpty { return zero }
        let m = Theme.neoLite.metrics
        let normal = LayoutSpacing.of(m)
        let authored = guess(flowchart, flowchart.direction, normal, m.nodeLabelMinWidth)
        // A transcript is a sequence diagram's; a flowchart asked for one draws adaptive.
        if policy == .asAuthored { return authored }
        let budget = viewport.budget(m.fontSize)
        if authored.width <= budget { return authored }
        let compact = normal.compact()
        let tight = guess(flowchart, flowchart.direction, compact, m.nodeLabelMinWidth)
        if tight.width <= budget { return tight }
        let narrow = narrowed(flowchart, flowchart.direction, compact, budget)
        if narrow.width <= budget { return narrow }
        let across = flowchart.direction == .lr || flowchart.direction == .rl
        if !across || LayoutFlowchart.ownDirectionFollowsTop(flowchart) { return narrow }
        let down: FlowDirection = flowchart.direction == .rl ? .bt : .tb
        let turned = guess(flowchart, down, compact, m.nodeLabelMinWidth)
        if turned.width <= budget { return turned }
        let turnedNarrow = narrowed(flowchart, down, compact, budget)
        return turnedNarrow.width <= budget ? turnedNarrow : narrow
    }

    /// The guess for `flowchart` in `direction` with `spacing` and node labels as wide as fits
    /// 2 points under `budget`, between the wrap floor (5 ems) and the minimum label width.
    private static func narrowed(_ flowchart: FlowchartModel, _ direction: FlowDirection, _ spacing: LayoutSpacing, _ budget: Double) -> EstimatedSize {
        let m = Theme.neoLite.metrics
        let floor = m.fontSize * PlannerAdapt.wrapFloorEm
        let atFloor = guess(flowchart, direction, spacing, floor)
        let atMin = guess(flowchart, direction, spacing, m.nodeLabelMinWidth)
        // The width grows by the same amount for each point of label width: solve for the target.
        let perPoint = (atMin.width - atFloor.width) / (m.nodeLabelMinWidth - floor)
        var label = floor + (budget - PlannerAdapt.wrapMargin - atFloor.width) / perPoint
        if label < floor { label = floor }
        if label > m.nodeLabelMinWidth { label = m.nodeLabelMinWidth }
        return guess(flowchart, direction, spacing, label)
    }

    /// The guess for `flowchart` drawn in `direction` with `spacing` and node labels `labelWidth` wide.
    private static func guess(_ flowchart: FlowchartModel, _ direction: FlowDirection, _ spacing: LayoutSpacing, _ labelWidth: Double) -> EstimatedSize {
        let n = flowchart.nodes.count
        let e = flowchart.edges.count
        var labelled = 0
        for edge in flowchart.edges where edge.label != nil { labelled += 1 }
        let m = Theme.neoLite.metrics
        let nodeWidth = labelWidth + m.rectPaddingX * 2.0
        let lineHeight = m.fontSize * 1.25
        let nodeHeight = lineHeight + m.rectPaddingY * 2.0
        let breadth = 1 + (n - 1) / 6
        let ranks = (n + breadth - 1) / breadth
        let horizontal = direction == .lr || direction == .rl
        let labelRoom = horizontal ? m.nodeLabelMinWidth / 2.0 : lineHeight
        let share = e == 0 ? 0.0 : Double(labelled) / Double(e)
        let rankGap = spacing.rankSpacing + labelRoom * share
        let pad = m.diagramPadding * 2.0
        let across = Double(breadth)
        let along = Double(ranks)
        if horizontal {
            return EstimatedSize(
                width: pad + along * nodeWidth + (along - 1.0) * rankGap,
                height: pad + across * nodeHeight + (across - 1.0) * spacing.nodeSpacing
            )
        } else {
            return EstimatedSize(
                width: pad + across * nodeWidth + (across - 1.0) * spacing.nodeSpacing,
                height: pad + along * nodeHeight + (along - 1.0) * rankGap
            )
        }
    }
}
