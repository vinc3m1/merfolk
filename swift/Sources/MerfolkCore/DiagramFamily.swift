// Which diagram a source is: Mermaid 12.2.0's detectType and its detectors, in their order. Internal.
// Port changes line by line to DiagramFamily.kt.
//
// The detector table is taken from mermaid-js/mermaid@12.2.0 (MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist): `diagram-api/diagram-orchestration.ts` (the order), `diagram-api/detectType.ts`, and
// each family's `*Detector.ts` (the patterns). See THIRD_PARTY_NOTICES.md.

/// The diagram families merfolk parses, or will: each has a parser, a model, a scene builder, a size
/// guess and streaming rules of its own, reached through `Families`. The raw value is the model's
/// `type` in `model.json`; `mermaidIds` are the Mermaid detector ids that mean this family.
enum DiagramFamily: String, CaseIterable {
    case flowchart = "flowchart"
    case sequence = "sequence"
    case state = "state"
    case classDiagram = "class"
    case er = "er"
    case pie = "pie"
    case gantt = "gantt"
    case mindmap = "mindmap"
    case timeline = "timeline"
    case gitGraph = "gitGraph"
    case journey = "journey"
    case quadrant = "quadrant"
    case xyChart = "xychart"
    case radar = "radar"
    case sankey = "sankey"
    case block = "block"
    case packet = "packet"
    case architecture = "architecture"
    case kanban = "kanban"
    case requirement = "requirement"
    case c4 = "c4"

    var modelType: String { rawValue }

    var mermaidIds: [String] {
        switch self {
        case .flowchart: ["flowchart-v2", "flowchart-elk"]
        case .sequence: ["sequence"]
        case .state: ["stateDiagram"]
        case .classDiagram: ["classDiagram"]
        case .er: ["er"]
        case .pie: ["pie"]
        case .gantt: ["gantt"]
        case .mindmap: ["mindmap"]
        case .timeline: ["timeline"]
        case .gitGraph: ["gitGraph"]
        case .journey: ["journey"]
        case .quadrant: ["quadrantChart"]
        case .xyChart: ["xychart"]
        case .radar: ["radar"]
        case .sankey: ["sankey"]
        case .block: ["block"]
        case .packet: ["packet"]
        case .architecture: ["architecture"]
        case .kanban: ["kanban"]
        case .requirement: ["requirement"]
        case .c4: ["c4"]
        }
    }

    /// The family Mermaid's detector `id` means, or nil for a diagram type merfolk has no family for.
    static func forMermaidId(_ id: String) -> DiagramFamily? {
        for f in allCases where f.mermaidIds.contains(id) { return f }
        return nil
    }
}

/// What `DiagramDetector.detect` found: the Mermaid detector `mermaidId` that matched (Mermaid's
/// `diagramType` before the diagram is loaded, such as `sequence` or `stateDiagram`), its `family`
/// (nil when merfolk has none for it), and `keywordStart` to `keywordEnd`, the first word of the
/// diagram in `MermaidSource.text` (`stateDiagram-v2`, `classDiagram`, …), which a family parser reads
/// as its header.
struct DetectedDiagram {
    let mermaidId: String
    let family: DiagramFamily?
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
            let family = DiagramFamily.forMermaidId(d.id)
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
