// What a diagram family is (DiagramFamily, the registry's descriptor; Families lists them) and which
// diagram a source is: Mermaid 12.2.0's detectType and its detectors, in their order. Internal.
// Port changes line by line to DiagramFamily.kt.
//
// The detector table is taken from mermaid-js/mermaid@12.2.0 (MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist): `diagram-api/diagram-orchestration.ts` (the order), `diagram-api/detectType.ts`, and
// each family's `*Detector.ts` (the patterns). See THIRD_PARTY_NOTICES.md.

/// One diagram family as the rest of the core sees it: what it is called, which Mermaid detectors mean
/// it, its diagnostic codes, and its parser, scene, size guess and streaming rules. Each family is one
/// caseless enum (`FlowchartFamily`, `SequenceFamily`, … in `<Name>Family.swift`) and `Families.all`
/// lists them all, in registry order; everything that works per family (`Families`, `DiagramType`,
/// `ResolvedColors.scenePalette`) goes through that list, so a family adds its own files and one line
/// there (conformance/README.md, "Adding a diagram family"). `Model` is the family's model, the
/// payload of its `DiagramModel` case.
protocol DiagramFamily: SendableMetatype {
    associatedtype Model

    /// The model's type: its `type` in `model.json`, one of `DiagramType`'s constants.
    static var diagramType: DiagramType { get }

    /// The family's name in the conformance corpus (its folders `<name>-*` and `mermaid-<name>`), in
    /// tools/oracle/families.mjs, in tools/ci/stages.yml and in `MERFOLK_FAMILIES`: `diagramType`'s
    /// name in lower case.
    static var corpusName: String { get }

    /// The Mermaid detector ids (`DiagramDetector`) that mean this family.
    static var mermaidIds: [String] { get }

    /// What `DiagramType.displayName` says for it, capitalised: `Pie chart`.
    static var displayName: String { get }

    /// `ElementRole.of` for the family's generic `node:` ids: a pie chart's are slices.
    static var nodeRole: ElementRole { get }

    /// `ElementRole.of` for the family's generic `edge:` ids: a state diagram's are transitions.
    static var edgeRole: ElementRole { get }

    /// `ElementRole.of` for the family's generic `cluster:` ids: a class diagram's are namespaces.
    static var clusterRole: ElementRole { get }

    /// The roles `DiagramSummary` counts for the family's diagrams, in order, with their English words.
    static var summaryNouns: [SummaryNoun] { get }

    /// The family's block of diagnostic codes (`DiagnosticCodeBlock`), the same in each of `MF1xxx` to
    /// `MF4xxx`, as conformance/diagnostics.md's table of families reserves it; nil for the flowchart,
    /// whose codes are the shared ones. A new family takes the next free block before it adds a code.
    static var codeBlock: DiagnosticCodeBlock? { get }

    /// The family's own diagnostic codes, in registry order: they join `DiagnosticCode.all`, each in `codeBlock`.
    static var codes: [DiagnosticCode] { get }

    /// True once the family parses its diagrams. Until then the conformance runners count its oracle
    /// fixtures as `unsupported-family`.
    static var supported: Bool { get }

    /// Whether the family draws `.transcript` itself (sequence diagrams); every other family is given
    /// `.adaptive` for it.
    static var hasTranscript: Bool { get }

    /// The family's settings: its object of the frontmatter `config:` and of directives.
    static func configSection() -> ConfigSection

    /// `model`'s payload if it is this family's, else nil.
    static func model(_ model: DiagramModel) -> Model?

    /// `model` as a `DiagramModel`: the family's case.
    static func wrap(_ model: Model) -> DiagramModel

    /// Parses `context`'s source, which Mermaid detects as one of `mermaidIds` (`ParseContext.detected`
    /// has the header word). Strict mode accepts and rejects as Mermaid 12.2.0 does; lenient mode skips
    /// bad statements with a warning. An index out of range sets `context`'s fault.
    static func parse(_ context: ParseContext) -> ParseResult

    /// `Merfolk.scene` for `model`: measure, lay out and build the scene, or say why not. `prior` is the
    /// streaming session's earlier adaptation, `now` the host's clock (Gantt charts' today line).
    static func scene(
        _ model: Model, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: Model, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize

    /// `model` drawn in `direction` instead of its own, for the streaming session's direction hold. Only
    /// called for a model whose `DiagramModel.direction` is not nil; a family with no direction keeps
    /// the default, the model as it is.
    static func withDirection(_ model: Model, _ direction: FlowDirection) -> Model

    /// Whether the scene may turn `model` to fit a narrow width (`FlipPolicy`), so it reads the prior
    /// decision: none for most families.
    static func canFlip(_ model: Model) -> Bool

    /// Each of `model`'s drawn texts, for `Families.longLabels`: one `LongLabels.check` per element, over
    /// its range, in model order, then one over no range for the diagram-level texts (titles, axes,
    /// sections).
    static func longLabels(_ model: Model, _ labels: inout LongLabels)

    /// What `model` has that merfolk reads and Mermaid draws but merfolk does not (icons and images), for
    /// `Merfolk.validate`: one `NotDrawn` call per element, over its range, in model order. None for most
    /// families.
    static func notDrawn(_ model: Model, _ out: inout NotDrawn)

    /// The colours the family's scenes derive from others, for `ResolvedColors.scenePalette`, so host
    /// colours reach them: none for most families.
    static func derivedColors(_ resolved: ResolvedColors, _ base: Palette, dark: Bool) -> [PaletteEntry]
}

extension DiagramFamily {
    static var nodeRole: ElementRole { .node }
    static var edgeRole: ElementRole { .edge }
    static var clusterRole: ElementRole { .subgraph }
    static var supported: Bool { true }
    static var hasTranscript: Bool { false }

    static func withDirection(_ model: Model, _ direction: FlowDirection) -> Model { model }

    static func canFlip(_ model: Model) -> Bool { false }

    static func derivedColors(_ resolved: ResolvedColors, _ base: Palette, dark: Bool) -> [PaletteEntry] { [] }

    static func notDrawn(_ model: Model, _ out: inout NotDrawn) {}

    // What Families calls: the typed entry points above for a model of any family, nil when `model`
    // is not this family's.

    static func owns(_ model: DiagramModel) -> Bool { self.model(model) != nil }

    static func sceneOf(
        _ model: DiagramModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult? {
        guard let m = self.model(model) else { return nil }
        return scene(m, measurer, theme, control, viewport: viewport, policy: ownPolicy(policy), prior: prior, now: now)
    }

    static func estimateOf(_ model: DiagramModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize? {
        guard let m = self.model(model) else { return nil }
        return estimate(m, viewport: viewport, policy: ownPolicy(policy))
    }

    static func withDirectionOf(_ model: DiagramModel, _ direction: FlowDirection) -> DiagramModel? {
        guard let m = self.model(model) else { return nil }
        return wrap(withDirection(m, direction))
    }

    static func canFlipOf(_ model: DiagramModel) -> Bool? {
        guard let m = self.model(model) else { return nil }
        return canFlip(m)
    }

    static func longLabelsOf(_ model: DiagramModel, _ labels: inout LongLabels) -> Bool {
        guard let m = self.model(model) else { return false }
        longLabels(m, &labels)
        return true
    }

    static func notDrawnOf(_ model: DiagramModel, _ out: inout NotDrawn) -> Bool {
        guard let m = self.model(model) else { return false }
        notDrawn(m, &out)
        return true
    }

    /// `policy` as the family draws it: `.transcript` is `.adaptive` unless `hasTranscript`.
    static func ownPolicy(_ policy: LayoutPolicy) -> LayoutPolicy {
        policy == .transcript && !hasTranscript ? .adaptive : policy
    }
}

/// A family's block of diagnostic codes: `MFx<first>` to `MFx<first + size - 1>` in each thousand
/// (`MF1xxx` syntax, `MF2xxx` differences from Mermaid, `MF3xxx` limits, `MF4xxx` styles). The first
/// four families have a hundred each (sequence `MFx100`), the others twenty (pie `MFx500`); the shared
/// codes are `MFx001` to `MFx099`.
struct DiagnosticCodeBlock: Sendable, CustomStringConvertible {
    let first: Int
    let size: Int

    init(_ first: Int, _ size: Int) {
        self.first = first
        self.size = size
    }

    /// Whether `code` is in this block, in any of the four thousands.
    func contains(_ code: DiagnosticCode) -> Bool {
        let units = Array(code.code.utf16)
        guard units.count > 2, units[0] == 0x4D, units[1] == 0x46 else { return false }
        var n = 0
        for u in units.dropFirst(2) {
            guard u >= 0x30, u <= 0x39, n < 100_000 else { return false }
            n = n * 10 + Int(u - 0x30)
        }
        let inThousand = n % 1000
        return n >= 1000 && n <= 4999 && inThousand >= first && inThousand < first + size
    }

    /// Whether this block and `other` share a code.
    func overlaps(_ other: DiagnosticCodeBlock) -> Bool { first < other.first + other.size && other.first < first + size }

    /// `MFx500 to MFx519`, as conformance/diagnostics.md writes the block of each thousand.
    var description: String { "MFx\(first) to MFx\(first + size - 1)" }
}

/// What `DiagramDetector.detect` found: the Mermaid detector `mermaidId` that matched (Mermaid's
/// `diagramType` before the diagram is loaded, such as `sequence` or `stateDiagram`), its `family`
/// (nil when merfolk has none for it), and `keywordStart` to `keywordEnd`, the first word of the
/// diagram in `MermaidSource.text` (`stateDiagram-v2`, `classDiagram`, …), which a family parser reads
/// as its header.
struct DetectedDiagram {
    let mermaidId: String
    let family: (any DiagramFamily.Type)?
    let keywordStart: Int
    let keywordEnd: Int

    /// What the diagram is called in messages, such as `sequence diagrams`.
    var displayName: String { DiagramDetector.displayName(mermaidId) }
}

/// Mermaid 12.2.0's `detectType`, run on the text `mermaid.parse` gives it (Mermaid's `code.cleaned`:
/// `MermaidSource.detectionText`). It removes a frontmatter block at the start, every directive and
/// every `%%` comment once more (`stripAnyComments`), then tries each detector in Mermaid's order; the
/// first that matches names the diagram. No match is Mermaid's `UnknownDiagramError`.
///
/// Most detectors test the first word (`/^\s*sequenceDiagram/`, a prefix: `sequenceDiagramX` is a
/// sequence diagram that its parser then rejects). Two quirks are kept on purpose: C4's pattern
/// `/^\s*C4Context|C4Container|C4Component|C4Dynamic|C4Deployment/` anchors only its first word, so
/// `C4Container` anywhere in the text (after comments are removed) makes a C4 diagram; and `error`
/// alone (any case, trimmed) is Mermaid's error diagram, which it accepts.
enum DiagramDetector {
    // Pattern kinds: a prefix after `^\s*`; the same, ASCII case-insensitive; then the special ones.
    private static let prefix = 0
    private static let prefixIgnoreCase = 1
    private static let prefixWordEnd = 2 // then `\b`
    private static let prefixWordEndIgnoreCase = 3
    private static let prefixSpaceColonOrEnd = 4 // then `(?:[\s:]|$)`
    private static let prefixSpaceOrEnd = 5 // then `(?:\s|$)`
    private static let error = 6
    private static let frontmatter = 7
    private static let c4 = 8

    /// One detector: Mermaid's id, its pattern kind and the words it tests (any one of them).
    private struct Detector {
        let id: String
        let kind: Int
        let words: [[UInt16]]

        init(_ id: String, _ kind: Int, _ words: [String]) {
            self.id = id
            self.kind = kind
            self.words = words.map { Array($0.utf16) }
        }
    }

    /// In Mermaid's order: `addDiagrams` registers `error` and `---`, then the large features, then the rest.
    private static let detectors: [Detector] = [
        Detector("error", error, ["error"]),
        Detector("---", frontmatter, ["---"]),
        Detector("flowchart-elk", prefix, ["flowchart-elk"]),
        Detector("mindmap", prefix, ["mindmap"]),
        Detector("architecture", prefix, ["architecture"]),
        Detector("agentflow", prefixWordEnd, ["agentflow-beta"]),
        Detector("c4", c4, ["C4Context", "C4Container", "C4Component", "C4Dynamic", "C4Deployment"]),
        Detector("kanban", prefix, ["kanban"]),
        Detector("classDiagram", prefix, ["classDiagram"]),
        Detector("er", prefix, ["erDiagram"]),
        Detector("gantt", prefix, ["gantt"]),
        Detector("info", prefix, ["info"]),
        Detector("pie", prefix, ["pie"]),
        Detector("requirement", prefix, ["requirement"]),
        Detector("sequence", prefix, ["sequenceDiagram"]),
        Detector("swimlane", prefixWordEnd, ["swimlane-beta"]),
        Detector("flowchart-v2", prefix, ["graph", "flowchart"]),
        Detector("timeline", prefix, ["timeline"]),
        Detector("gitGraph", prefix, ["gitGraph"]),
        Detector("stateDiagram", prefix, ["stateDiagram"]),
        Detector("journey", prefix, ["journey"]),
        Detector("quadrantChart", prefix, ["quadrantChart"]),
        Detector("sankey", prefix, ["sankey"]),
        Detector("packet", prefix, ["packet"]),
        Detector("xychart", prefix, ["xychart"]),
        Detector("block", prefix, ["block"]),
        Detector("eventmodeling", prefix, ["eventmodeling"]),
        Detector("treeView", prefix, ["treeView-beta"]),
        Detector("radar", prefix, ["radar-beta"]),
        Detector("ishikawa", prefixWordEndIgnoreCase, ["ishikawa"]),
        Detector("treemap", prefix, ["treemap"]),
        Detector("railroad", prefixIgnoreCase, ["railroad-beta"]),
        Detector("railroadEbnf", prefixIgnoreCase, ["railroad-ebnf-beta"]),
        Detector("railroadAbnf", prefixIgnoreCase, ["railroad-abnf-beta"]),
        Detector("railroadPeg", prefixIgnoreCase, ["railroad-peg-beta"]),
        Detector("venn", prefix, ["venn-beta"]),
        Detector("wardley", prefixIgnoreCase, ["wardley-beta"]),
        Detector("cynefin", prefixSpaceColonOrEnd, ["cynefin-beta"]),
        Detector("usecase", prefixSpaceOrEnd, ["usecase-beta"]),
    ]

    /// Every Mermaid detector id, in Mermaid's order.
    static let mermaidIds: [String] = detectors.map { $0.id }

    /// The diagram `detectionText` is, or nil when no detector matches (Mermaid's
    /// `UnknownDiagramError`). `detectionText` is Mermaid's `code.cleaned`; offsets in the result are
    /// into `text`, the parser's `MermaidSource.text`, which starts with the same first word.
    static func detect(_ detectionText: [UInt16], _ text: [UInt16]) -> DetectedDiagram? {
        let t = stripped(detectionText)
        var p = 0
        while p < t.count && CharClasses.isJsSpace(t[p]) { p += 1 }
        for d in detectors {
            if !matches(d, t, p) { continue }
            let family = Families.forMermaidId(d.id)
            // The first word of the parser's text, for the family parser's header and for messages.
            var s = 0
            while s < text.count && CharClasses.isJsSpace(text[s]) { s += 1 }
            var e = s
            while e < text.count && !CharClasses.isJsSpace(text[e]) { e += 1 }
            return DetectedDiagram(mermaidId: d.id, family: family, keywordStart: s, keywordEnd: e)
        }
        return nil
    }

    /// What a diagram type is called in messages: `sequence diagrams`, `pie charts`, …
    static func displayName(_ mermaidId: String) -> String {
        switch mermaidId {
        case "flowchart-v2", "flowchart-elk": "flowcharts"
        case "sequence": "sequence diagrams"
        case "stateDiagram": "state diagrams"
        case "classDiagram": "class diagrams"
        case "er": "entity relationship diagrams"
        case "error": "error diagrams"
        case "---": "diagrams that start with '---'"
        case "c4": "C4 diagrams"
        case "gantt": "Gantt charts"
        case "info": "info diagrams"
        case "pie": "pie charts"
        case "requirement": "requirement diagrams"
        case "gitGraph": "git graphs"
        case "journey": "user journeys"
        case "quadrantChart": "quadrant charts"
        case "sankey": "Sankey diagrams"
        case "packet": "packet diagrams"
        case "xychart": "XY charts"
        case "block": "block diagrams"
        case "treeView": "tree views"
        case "radar": "radar charts"
        case "ishikawa": "Ishikawa diagrams"
        case "treemap": "treemaps"
        case "railroad", "railroadEbnf", "railroadAbnf", "railroadPeg": "railroad diagrams"
        case "venn": "Venn diagrams"
        case "wardley": "Wardley maps"
        case "cynefin": "Cynefin diagrams"
        case "usecase": "use case diagrams"
        case "swimlane": "swimlane diagrams"
        case "agentflow": "agent flow diagrams"
        case "eventmodeling": "event modeling diagrams"
        case "mindmap": "mindmaps"
        case "architecture": "architecture diagrams"
        case "kanban": "kanban boards"
        case "timeline": "timelines"
        default: "'\(mermaidId)' diagrams"
        }
    }

    /// detectType's own clean-up of `text`: a frontmatter block at the start goes (`matchFrontMatter`,
    /// `MermaidSource.frontmatterEnd`), every directive goes (none is left in `code.cleaned`: it already
    /// went through `removeDirectives`), and each `%%` up to the next `\n`, with the white space before
    /// it, becomes `\n` (`stripAnyComments`; a `%%` with no `\n` after it stays).
    static func stripped(_ text: [UInt16]) -> [UInt16] {
        let fm = MermaidSource.frontmatterEnd(text)
        let t = fm > 0 && fm <= text.count ? Array(text[fm...]) : text
        if MermaidSource.indexOf(t, "%%", 0) < 0 { return t }
        var out: [UInt16] = []
        out.reserveCapacity(t.count)
        var consumed = 0
        var searchFrom = 0
        while searchFrom < t.count {
            let marker = MermaidSource.indexOf(t, "%%", searchFrom)
            if marker < 0 { break }
            let lineEnd = MermaidSource.indexOf(t, ch("\n"), marker)
            if lineEnd < 0 { break }
            var start = marker
            while start > consumed && CharClasses.isJsSpace(t[start - 1]) { start -= 1 }
            out.append(contentsOf: t[consumed..<start])
            out.append(ch("\n"))
            consumed = lineEnd + 1
            searchFrom = consumed
        }
        if consumed < t.count { out.append(contentsOf: t[consumed...]) }
        return out
    }

    private static func matches(_ d: Detector, _ t: [UInt16], _ p: Int) -> Bool {
        switch d.kind {
        case error:
            // `txt.toLowerCase().trim() === 'error'`: only ASCII letters lower-case to these.
            var e = t.count
            while e > p && CharClasses.isJsSpace(t[e - 1]) { e -= 1 }
            return e - p == 5 && startsWithAscii(t, d.words[0], p, true)
        case frontmatter:
            // `txt.toLowerCase().trimStart().startsWith('---')`.
            return MermaidSource.startsWith(t, d.words[0], p)
        case c4:
            return MermaidSource.startsWith(t, d.words[0], p) || containsAny(t, d.words, 1)
        default:
            for w in d.words {
                let ignoreCase = d.kind == prefixIgnoreCase || d.kind == prefixWordEndIgnoreCase
                if !startsWithAscii(t, w, p, ignoreCase) { continue }
                let after = p + w.count
                let found: Bool
                switch d.kind {
                case prefixWordEnd, prefixWordEndIgnoreCase: found = after >= t.count || !CharClasses.isWord(t[after])
                case prefixSpaceColonOrEnd: found = after >= t.count || CharClasses.isJsSpace(t[after]) || t[after] == ch(":")
                case prefixSpaceOrEnd: found = after >= t.count || CharClasses.isJsSpace(t[after])
                default: found = true
                }
                if found { return true }
            }
            return false
        }
    }

    /// `word` at `at` in `t`. With `ignoreCase`, as a JavaScript `i` pattern without `u` matches: ASCII
    /// letters in either case (a non-ASCII letter whose upper case is ASCII, such as `ı`, does not count).
    private static func startsWithAscii(_ t: [UInt16], _ word: [UInt16], _ at: Int, _ ignoreCase: Bool) -> Bool {
        if at < 0 || at + word.count > t.count { return false }
        for i in 0..<word.count {
            let a = t[at + i]
            let b = word[i]
            if a == b { continue }
            if !ignoreCase || a >= 128 { return false }
            if lower(a) != lower(b) { return false }
        }
        return true
    }

    private static func lower(_ c: UInt16) -> UInt16 { c >= ch("A") && c <= ch("Z") ? c + 32 : c }

    /// Whether any of `words` from index `from` occurs anywhere in `t`.
    private static func containsAny(_ t: [UInt16], _ words: [[UInt16]], _ from: Int) -> Bool {
        for i in from..<words.count where indexOf(t, words[i]) >= 0 { return true }
        return false
    }

    private static func indexOf(_ t: [UInt16], _ needle: [UInt16]) -> Int {
        var i = 0
        while i + needle.count <= t.count {
            if MermaidSource.startsWith(t, needle, i) { return i }
            i += 1
        }
        return -1
    }
}
