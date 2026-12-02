import Testing
@_spi(Preview) @testable import MerfolkCore

// Inputs under the source length limit that once took seconds (the 2026-11-27 design review and the
// render-limits audit): each is parsed in both modes and drawn as authored and fitted to a phone, and
// charges exactly the work units it did, the same in Kotlin and Swift. A case's time is the performance
// gate's to check: each is an input of its coverage check (tools/perf/budget/inputs.py's hostile set,
// the same strings), which fails a stage whose time per unit is far over the corpus's, on any machine,
// so work that grows too fast either charges more units (here) or takes more time per unit (there).
// docs/design/2026-12-01-render-limits.md, test plan. Same cases, in the same order, as
// kotlin/merfolk-core/src/test/.../AdversarialInputTest.kt.
struct AdversarialInputTests {
    private static func md(_ body: String) -> String { "graph TD\nA[\"`\(body)`\"]" }

    private static func rep(_ s: String, _ n: Int) -> String { String(repeating: s, count: n) }

    private static func classDefs(_ header: String, _ node: (Int) -> String, _ nodes: Int, _ declaration: String = "stroke-width:1px") -> String {
        header + "\nclassDef c " + [String](repeating: declaration, count: 1_400).joined(separator: ",") + "\n"
            + (0..<nodes).map(node).joined()
    }

    /// `n` copies of `item` joined with commas.
    private static func list(_ item: String, _ n: Int) -> String { [String](repeating: item, count: n).joined(separator: ",") }

    /// `edges` edges `aN-->bN`, then one `linkStyle` naming them all with `count` × `declaration`.
    private static func linkStyles(_ edges: Int, _ declaration: String, _ count: Int, withDefault: Bool = false) -> String {
        let list = [String](repeating: declaration, count: count).joined(separator: ",")
        return "graph TD\n" + (0..<edges).map { "a\($0)-->b\($0)\n" }.joined() + (withDefault ? "linkStyle default " + list + "\n" : "")
            + "linkStyle " + (0..<edges).map { "\($0)" }.joined(separator: ",") + " " + list
    }

    /// Each case and its source; `units` has the units each charges.
    private struct Case {
        let name: String
        let source: String

        init(_ name: String, _ source: String) {
            self.name = name
            self.source = source
        }
    }

    /// One packet field of `bits` bits labelled `label`, in rows of 4,096 bits 1,000 points apart: no row fits a phone.
    private static func packet(_ bits: Int, _ label: String) -> String {
        "---\nconfig:\n  packet:\n    bitsPerRow: 4096\n    bitWidth: 1000\n---\npacket\n0-\(bits - 1): \"\(label)\"\n"
    }

    /// 2,000 participants named by 1,000 messages, then messages from the last to itself up to the source
    /// limit (the audit's ids with a `p` before them, so none is a keyword such as `alt` that strict mode rejects).
    private static func participantLookups() -> String {
        let letters = (UInt8(ascii: "a")...UInt8(ascii: "z")).map { String(UnicodeScalar($0)) }
        var ids: [String] = []
        for a in letters { for b in letters { for c in letters where ids.count < 2_000 { ids.append("p" + a + b + c) } } }
        var s = "sequenceDiagram\n"
        for k in stride(from: 0, to: 2_000, by: 2) { s += ids[k] + "->" + ids[k + 1] + ":\n" }
        let line = ids[1_999] + "->" + ids[1_999] + ":\n"
        var length = s.utf16.count
        var lines = 1_001
        while length + line.utf16.count <= 50_000 - 10 && lines < 4_991 {
            s += line
            length += line.utf16.count
            lines += 1
        }
        return s
    }

    private static let legendHead = "journey\n  title T\n  section S\n    Task: 5: "

    private static let cases: [Case] = [
        // Markdown labels: marked's rules scan ahead from every start on text that never closes. Cut to
        // the label length limit before they are lexed; the lexer alone on the whole text is
        // theLexerStaysNearLinearOnTextPastTheLimit.
        Case("emphasis that never closes", md(rep("**a ", 12_000))),
        Case("single emphasis", md(rep("*a ", 16_000))),
        Case("underscores", md(rep("_a ", 16_000))),
        Case("nested emphasis", md(rep("*", 20_000) + "a" + rep("*", 20_000))),
        Case("HTML comments never closed", md(rep("<!--", 12_000))),
        Case("processing instructions", md(rep("<?", 20_000))),
        Case("strikethrough never closed", md(rep("~~a~ ", 9_000))),
        Case("links never closed", md(rep("[a](", 12_000))),
        // A `"` or a backtick ends a flowchart Markdown string: these two are state descriptions.
        Case("a link title of escaped quotes", "stateDiagram-v2\ns1: [a](x \"" + rep("\\\"", 20_000)),
        Case("code spans in link labels", "stateDiagram-v2\ns1: " + rep("[`a", 15_000)),
        Case("escapes", md(rep("\\!", 20_000))),
        Case("URL trailing punctuation", md("www.a" + rep(")", 40_000))),
        Case("an address domain", md("a@" + rep("a.-", 15_000))),
        Case("autolink addresses", md(rep("<a@", 15_000))),
        Case("address characters", md(rep("~", 45_000) + "a")),
        Case("many long Markdown labels", "graph TD\n" + (0..<20).map { "n\($0)[\"`" + rep("**a ", 600) + "`\"]\n" }.joined()),
        Case("a state label read as Markdown", "stateDiagram-v2\ns1: " + rep("**a ", 12_000)),
        Case("a requirement text read as Markdown", "requirementDiagram\nrequirement r {\n  text: \"" + rep("**a ", 12_000) + "\"\n}"),
        // A label past the length limit is drawn cut.
        Case("a long plain label", "graph TD\nA[\"" + rep("x ", 24_000) + "\"]"),
        // classDef with thousands of declarations on thousands of elements.
        Case("flowchart classDef", classDefs("graph TD", { "n\($0):::c\n" }, 1_900)),
        // The class parser reads only colours in a classDef (no `stroke-width`).
        Case("class diagram classDef", classDefs("classDiagram", { "class n\($0):::c\n" }, 1_500, "fill:#fff")),
        Case("state classDef", classDefs("stateDiagram-v2", { "n\($0)\nclass n\($0) c\n" }, 1_200)),
        Case("ER classDef", classDefs("erDiagram", { "n\($0):::c\n" }, 1_900)),
        Case("block classDef", classDefs("block-beta", { "n\($0)\nclass n\($0) c\n" }, 1_000)),
        Case("requirement classDef", classDefs("requirementDiagram", { "element n\($0) {\n}\nclass n\($0) c\n" }, 700)),
        // One linkStyle of thousands of declarations on hundreds of edges.
        Case("linkStyle on many edges", linkStyles(490, "stroke:#000", 1_500)),
        Case("linkStyle of widths on many edges", linkStyles(490, "stroke-width:1px", 1_000, withDefault: true)),
        // Journeys with thousands of actors.
        Case("a task with thousands of actors", "journey\nsection S\nTask: 5: " + (0..<7_000).map { "a\($0)" }.joined(separator: ",")),
        Case(
            "many tasks with many actors",
            "journey\nsection S\n" + (0..<300).map { t in "T\(t): 5: " + (0..<20).map { a in "a\(a)\(t)" }.joined(separator: ",") + "\n" }.joined()
        ),
        // Sequence diagrams with thousands of nested activations.
        Case("nested activations", "sequenceDiagram\n" + rep("A->>+B: x\n", 4_900)),
        Case("activations between messages", "sequenceDiagram\n" + rep("activate B\nA->>B: x\n", 2_400)),
        Case(
            "activations ended in the middle",
            "sequenceDiagram\nA->>B: x\n" + rep("activate A\nactivate B\n", 1_100) + "A->>B: y\n" + rep("deactivate A\n", 1_100)
        ),
        Case("activations and deactivations", "sequenceDiagram\n" + rep("A->>+B: x\nB-->>-A: y\n", 2_300)),
        // Work the work budget did not see (the render-limits audit, tools/perf/budget/uncharged/, and the
        // perf gate's Regressions): each must draw within its units as well as its time.
        // A packet's rows split again for a phone: each piece measured the field's whole label (821
        // million units of text for 1 unit each, 17 s), and 8 million one-bit pieces ran out of memory.
        Case("packet pieces split again for a phone", packet(4_096 * 100, rep("x", 2_000))),
        Case("packet pieces of a label of many lines", packet(4_096 * 6, rep("x\n", 1_000))),
        Case("a packet of 2,000 rows split again for a phone", packet(4_096 * 2_000, "x")),
        // A journey actor's name cut a character at a time, each prefix measured: quadratic in zero-width marks.
        Case(
            "a journey legend cut a character at a time",
            legendHead + rep("a", 50) + rep("\u{0301}", 50_000 - legendHead.utf16.count - 60) + "\n"
        ),
        // A message names its participants: a scan of all of them for each.
        Case("participants named by thousands of messages", participantLookups()),
        // Each item of a themeVariables list is its own variable: a whole theme derivation for each.
        Case(
            "thousands of theme variables in one list",
            "%%{init: {\"themeVariables\": {\"pie1\": [" + [String](repeating: "\"!\"", count: 12_000).joined(separator: ",") + "]}}}%%\npie\n\"a\" : 1\n"
        ),
        // Statements whose items expand: an id list that is one token naming an id thousands of times,
        // or ids × items stored. Smaller than the audit's where Mermaid's model is ids × items itself.
        // A click's link sanitised (up to 33 decoding rounds) once per id.
        Case(
            "a click naming one node thousands of times with a long link",
            "flowchart TD\nA\nclick " + list("A", 12_000) + " href \"https://a.example/" + rep("%2541", 5_000) + "\"\n"
        ),
        // `classDef a,a,…` stores ids × declarations, as Mermaid does: charged per declaration stored and resolved.
        Case("a classDef naming one class many times", "flowchart TD\nclassDef " + list("a", 300) + " " + list("x:1", 300) + "\nA:::a\n"),
        // A class's cssClasses copied at each id it was appended to.
        Case("a cssClass naming one class many times", "classDiagram\nclass a\ncssClass \"" + list("a", 1_000) + "\" " + rep("x", 1_000) + "\n"),
        // Every class's cssClasses searched for an id once per repetition of the id.
        Case(
            "a classDef against long class lists",
            "classDiagram\n" + (0..<300).map { "class c\($0)\n" }.joined() + "cssClass \"" + (0..<300).map { "c\($0)" }.joined(separator: ",") + "\" "
                + rep("x", 4_000) + "\nclassDef " + list("y", 2_000) + " fill:#f00\n"
        ),
        // A fresh list of every style for each id.
        Case("a state style of many ids and styles", "stateDiagram-v2\nstyle a" + rep(",", 24_900) + " x" + rep(",", 24_900) + "x\n"),
        // The lexer's look-ahead rules scanned the line from every `state` keyword on it.
        Case("many state keywords on one line", "stateDiagram-v2\n" + rep("state a ", 6_200) + "\n"),
        // A state's classes joined at every visit.
        Case(
            "a state with thousands of classes visited thousands of times",
            "stateDiagram-v2\nclass " + list("a", 3_000) + " " + rep("c", 500) + "\n" + rep("a\n", 3_000)
        ),
        // A state's descriptions copied at every visit.
        Case("a state described thousands of times", "stateDiagram-v2\n" + rep("a:x\n", 6_000)),
        // ER `class` stores ids × names, as Mermaid does: charged per name stored and merged.
        Case("an ER class naming one entity many times", "erDiagram\na\nclass " + list("a", 300) + " " + list("x", 300) + "\n"),
        // `classes.includes(id)` a scan of ids × names for each classDef id.
        Case(
            "a requirement classDef against long class lists",
            "requirementDiagram\nelement a {\n}\nclass " + list("a", 400) + " " + list("x", 400) + "\nclassDef " + list("y", 200) + " fill:#f00\n"
        ),
        // Each classDef looked its name up among those before it.
        Case("thousands of quadrant classDefs", "quadrantChart\n" + (0..<2_000).map { "classDef c\($0) radius:1\n" }.joined()),
        // Gantt charts (the audit's, and the probe's charts at the limits): the schedule, its excluded-day
        // walks, the axis and the measuring charged as they go, dates read once and in linear time. The
        // axis cases are smaller than the audit's (ganttAxisWorkStopsAtTheBudget has those).
        // A date format of unclosed brackets: a scan to `]` from every `[`, at every date read.
        Case("a Gantt date format of unclosed brackets", "gantt\ndateFormat " + rep("[", 48_000) + "\nsection s\na :2020-01-01, 1d\n"),
        // A 45,000-digit date read for a word token, in each of the tolerant schedule's eleven passes.
        Case("a Gantt date of 45,000 digits", "gantt\ndateFormat MMMM\nsection s\na :" + rep("1", 45_000) + ", 1d\n"),
        // Each day walked formatted with a long format: excluded days, then the drawn ranges of included ones.
        Case("Gantt days excluded with a long format", "gantt\ndateFormat " + rep("[", 2_000) + "\nexcludes weekends\nsection s\na :2020-01-01, 1200d\n"),
        Case("Gantt days included with a long format", "gantt\ndateFormat " + rep("[", 3_000) + "\nincludes 2099-01-01\nsection s\na :2020-01-01, 1800d\n"),
        // Week ticks 99,999 weeks apart over JavaScript's whole date range.
        Case("Gantt week ticks far apart", "gantt\ndateFormat x\ntickInterval 99999week\nsection s\na :0, 8640000000000000\n"),
        // A click naming one task 12,000 times with long callback arguments, split for each id.
        Case(
            "a Gantt click naming one task thousands of times",
            "gantt\ndateFormat YYYY-MM-DD\nsection s\na :a, 2020-01-01, 1d\nclick " + list("a", 12_000) + " call f(" + rep("x", 25_000) + ")\n"
        ),
        // Axis labels of 91 `%c`, and of 2,000 `%c` (each label written only to its cut).
        Case(
            "Gantt axis labels of 2,000 units",
            "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + rep("%c", 91) + "\ntickInterval 1000day\nsection s\na :0500-01-01, 0516-09-01\n"
        ),
        Case(
            "Gantt axis labels written from 2,000 directives",
            "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + rep("%c", 2_000) + "\ntickInterval 1day\nsection s\na :2000-01-01, 199d\n"
        ),
        // The probe's: 2,000 chained tasks (cut to the source limit, so the last is not a date and the
        // tolerant schedule takes eleven passes), and 150 four-year tasks without weekends, about 307,000
        // days walked in each scene.
        Case(
            "2,000 chained Gantt tasks",
            utf16String(Array(("gantt\ndateFormat YYYY-MM-DD\nsection A\n" + (0..<2_000).map { $0 == 0 ? "t0 :t0, 2020-01-01, 1d\n" : "t\($0) :t\($0), after t\($0 - 1), 1d\n" }.joined()).utf16.prefix(50_000)))
        ),
        Case(
            "150 four-year Gantt tasks without weekends",
            "gantt\ndateFormat YYYY-MM-DD\nexcludes weekends\nsection A\n" + (0..<150).map { "t\($0) :t\($0), 2000-01-03, 1460d\n" }.joined()
        ),
    ]

    /// `source` parsed in strict mode, then its three stages as the performance gate runs them (the
    /// lenient parse, the scene as authored, the adaptive scene at 390 points): the units each charged,
    /// or what went wrong. Each parse must report no error, so a case that stops parsing (and so stops
    /// reaching the code it is for) fails instead of passing quickly.
    private func run(_ source: String) -> ([Int], String?) {
        let merfolk = Merfolk()
        let strict = merfolk.parse(source, mode: .strict)
        if strict.diagnostics.contains(where: { $0.severity == .error }) { return ([], "\(strict.diagnostics)") }
        let parse = Control()
        let lenient = merfolk.parse(source, mode: .lenient, control: parse)
        if lenient.diagnostics.contains(where: { $0.severity == .error }) { return ([], "\(lenient.diagnostics)") }
        guard let model = lenient.model else { return ([], "no model") }
        let scene = Control()
        let authored = merfolk.scene(model, TestTextMeasurer(), control: scene)
        if authored.scene == nil { return ([], "\(authored.diagnostics)") }
        let adaptive = Control()
        let fitted = merfolk.scene(model, TestTextMeasurer(), control: adaptive, viewport: Viewport(WidthClass.of(390)), policy: .adaptive)
        if fitted.scene == nil { return ([], "\(fitted.diagnostics)") }
        return ([parse.workUsed, scene.workUsed, adaptive.workUsed], nil)
    }

    /// The units each case's stages charge: the parse, the scene and the adaptive scene, as `hostile/<name>`
    /// in tools/perf/work-units.tsv (the last two cases as `gantt 2000 chained tasks` and `gantt 150
    /// four-year tasks without weekends`).
    private static let units: [String: [Int]] = [
        "emphasis that never closes": [8012, 254, 254],
        "single emphasis": [8012, 254, 254],
        "underscores": [8012, 254, 254],
        "nested emphasis": [5013, 254, 256],
        "HTML comments never closed": [8012, 254, 254],
        "processing instructions": [7012, 254, 256],
        "strikethrough never closed": [7637, 254, 254],
        "links never closed": [8012, 254, 256],
        "a link title of escaped quotes": [5013, 131, 131],
        "code spans in link labels": [5637, 256, 256],
        "escapes": [7012, 129, 131],
        "URL trailing punctuation": [7012, 254, 256],
        "an address domain": [7637, 254, 254],
        "autolink addresses": [7637, 254, 256],
        "address characters": [5638, 254, 256],
        "many long Markdown labels": [46149, 377, 842],
        "a state label read as Markdown": [6012, 256, 256],
        "a requirement text read as Markdown": [6021, 257, 513],
        "a long plain label": [6011, 254, 254],
        "flowchart classDef": [23123, 15323, 39369],
        "class diagram classDef": [19525, 12411, 12411],
        "state classDef": [21311, 13793, 13793],
        "ER classDef": [27422, 17223, 17223],
        "block classDef": [7202, 5003, 35013],
        "requirement classDef": [270184, 37155, 42984],
        "linkStyle on many edges": [14128, 10697, 29151],
        "linkStyle of widths on many edges": [18635, 10697, 29151],
        "a task with thousands of actors": [5120, 21003, 21003],
        "many tasks with many actors": [5530, 17791, 24692],
        "nested activations": [11029, 14704, 14704],
        "activations between messages": [10804, 7204, 7204],
        "activations ended in the middle": [8120, 42228, 120068],
        "activations and deactivations": [10641, 13804, 13804],
        "packet pieces split again for a phone": [363, 556, 51456],
        "packet pieces of a label of many lines": [269, 6274, 12304],
        "a packet of 2,000 rows split again for a phone": [2013, 6006, 64006],
        "a journey legend cut a character at a time": [6257, 2840, 3096],
        "participants named by thousands of messages": [10414, 12328, 12328],
        "thousands of theme variables in one list": [89943, 24005, 24005],
        "a click naming one node thousands of times with a long link": [18144, 4, 4],
        "a classDef naming one class many times": [92340, 90004, 90004],
        "a cssClass naming one class many times": [252393, 62567, 62567],
        "a classDef against long class lists": [386992, 79482, 79482],
        "a state style of many ids and styles": [56040, 0, 0],
        "many state keywords on one line": [31006, 0, 0],
        "a state with thousands of classes visited thousands of times": [392326, 3006, 3006],
        "a state described thousands of times": [33007, 6005, 6005],
        "an ER class naming one entity many times": [91662, 90004, 90004],
        "a requirement classDef against long class lists": [163076, 6, 6],
        "thousands of quadrant classDefs": [7865, 8, 8],
        "a Gantt date format of unclosed brackets": [6023, 3114, 3092],
        "a Gantt date of 45,000 digits": [5648, 135045, 135045],
        "Gantt days excluded with a long format": [280, 3707, 3927],
        "Gantt days included with a long format": [405, 2220, 2220],
        "Gantt week ticks far apart": [31, 1100, 1100],
        "a Gantt click naming one task thousands of times": [18158, 116, 94],
        "Gantt axis labels of 2,000 units": [61, 262407, 262407],
        "Gantt axis labels written from 2,000 directives": [537, 260846, 260846],
        "2,000 chained Gantt tasks": [15148, 99399, 99399],
        "150 four-year Gantt tasks without weekends": [1309, 310655, 310854],
    ]

    @Test func adversarialInputsChargeTheirUnits() {
        for c in Self.cases {
            #expect(c.source.utf16.count <= 50_000, "\(c.name): \(c.source.utf16.count) units")
            let (units, problem) = run(c.source)
            #expect(problem == nil, "\(c.name): \(problem ?? "")")
            #expect(units == Self.units[c.name], "\"\(c.name)\": \(units),")
        }
    }

    /// The audit's two Gantt axis inputs at their full size (the cases above are smaller): 20,000 ticks of
    /// 2,000-unit labels, and 10,000 written from 2,000 `%c` each. Seconds of CPU time for 32 units before
    /// their ticks, labels and measuring were charged; under a budget of `axisBudget` a stage, each scene
    /// now stops at it with `MF3004`, at the first check past it, having charged `axisUnits` in all. The
    /// views' budget stops them too; they are the performance gate's `audit` inputs, whose time per unit
    /// its coverage check bounds.
    private static let axisCases: [(String, String)] = [
        (
            "gantt-axis-20000-long-ticks",
            "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + rep("%c", 91) + "\ntickInterval 1000day\nsection s\na :0500-01-01, 2500-01-01\n"
        ),
        (
            "gantt-axis-format-expansion",
            "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + rep("%c", 2_000) + "\ntickInterval 1day\nsection s\na :2000-01-01, 9999d\n"
        ),
    ]

    /// The work budget of each stage of the full-size Gantt axis cases.
    private static let axisBudget = 200_000

    /// The lenient parse and both scenes of `source`, each with a Control of `axisBudget`: the units they
    /// use in all, and what went wrong, if anything.
    private func runToTheBudget(_ source: String) -> (units: Int, problem: String?) {
        let merfolk = Merfolk()
        let parseControl = Control(workBudget: Self.axisBudget)
        let parsed = merfolk.parse(source, control: parseControl)
        guard let model = parsed.model else { return (parseControl.workUsed, "\(parsed.diagnostics)") }
        var units = parseControl.workUsed
        for width in [Double.infinity, 358.0] {
            let control = Control(workBudget: Self.axisBudget)
            let result = merfolk.scene(model, TestTextMeasurer(), control: control, viewport: Viewport(WidthClass.of(width)), policy: .adaptive)
            if result.diagnostics.map(\.code) != [.workBudgetExceeded] { return (units, "\(result.diagnostics)") }
            // Stopped at the first check past the budget: no charge between two checks is this large.
            if control.workUsed > Self.axisBudget + 10_000 { return (units, "\(control.workUsed) units") }
            units += control.workUsed
        }
        return (units, nil)
    }

    @Test func ganttAxisWorkStopsAtTheBudget() {
        for (name, source) in Self.axisCases {
            #expect(source.utf16.count <= 50_000, "\(name): \(source.utf16.count) units")
            let result = runToTheBudget(source)
            #expect(result.problem == nil, "\(name): \(result.problem ?? "")")
            #expect(result.units == Self.axisUnits[name], "\(name): \(result.units)")
        }
    }

    /// The units `runToTheBudget` charges for each of `axisCases`.
    private static let axisUnits: [String: Int] = [
        "gantt-axis-20000-long-ticks": 400_483,
        "gantt-axis-format-expansion": 400_601,
    ]

    /// Markdown texts past the label length limit, which the parsers cut before lexing: the lexer itself
    /// on all of each. The lexer charges a unit per UTF-16 unit of its text before it lexes; these texts
    /// are the performance gate's `lexer` coverage entries, whose time per unit its coverage check
    /// bounds, so a lexer that went back to scanning ahead from every delimiter fails there.
    private static let lexerCases: [(String, String)] = [
        ("emphasis that never closes", rep("**a ", 12_000)),
        ("single emphasis", rep("*a ", 16_000)),
        ("underscores", rep("_a ", 16_000)),
        ("nested emphasis", rep("*", 20_000) + "a" + rep("*", 20_000)),
        ("HTML comments never closed", rep("<!--", 12_000)),
        ("processing instructions", rep("<?", 20_000)),
        ("strikethrough never closed", rep("~~a~ ", 9_000)),
        ("links never closed", rep("[a](", 12_000)),
        ("images never closed", rep("![a](", 9_600)),
        ("a link title of escaped quotes", "[a](x \"" + rep("\\\"", 20_000)),
        ("code spans in link labels", rep("[`a", 15_000)),
        ("escapes", rep("\\!", 20_000)),
        ("URL trailing punctuation", "www.a" + rep(")", 40_000)),
        ("an address domain", "a@" + rep("a.-", 15_000)),
        ("autolink addresses", rep("<a@", 15_000)),
        ("address characters", rep("~", 45_000) + "a"),
    ]

    @Test func theLexerStaysNearLinearOnTextPastTheLimit() {
        for (name, text) in Self.lexerCases {
            let units = Array(text.utf16)
            #expect((40_000...50_000).contains(units.count), "\(name): \(units.count) units")
            var out: [UInt16] = []
            var styles: [Int] = []
            let control = Control()
            MarkedInline.lex(units, &out, &styles, control)
            #expect(control.workUsed == units.count, "\(name)")
            #expect(!out.isEmpty, "\(name)")
        }
    }

    private func texts(_ ops: [DrawOp]) -> [String] {
        var out: [String] = []
        var stack: [DrawOp] = ops.reversed()
        while let op = stack.popLast() {
            switch op {
            case .text(let t): out.append(t.text)
            case .group(let g): stack.append(contentsOf: g.ops.reversed())
            default: break
            }
        }
        return out
    }

    /// Sources with thousands of diagnostics, each of which validate gives a hint and a source line: on
    /// many lines, on one long line (each hint and excerpt reads only near its diagnostic), and code
    /// fences, which the lint matches against the parse's diagnostics and nodes. Each finds the same
    /// diagnostics and writes the same texts in both languages (`validateSizes`); validate and its two
    /// texts on each are the performance gate's `validate` coverage entries, charged the source's length,
    /// so reading the whole line or every diagnostic for each, which was quadratic, fails there.
    private static let validateCases: [(String, String)] = [
        ("many unquoted labels", "flowchart TD\n" + rep("A[foo (bar)] --> B\n", 2_600)),
        ("one long line of icons", "flowchart TD\n" + (0..<2_000).map { "n\($0)@{ icon: 'x' };" }.joined()),
        ("many smart quotes", "flowchart TD\n" + rep("A[\u{201C}x (y)\u{201D}] --> B\n", 2_700)),
        ("many sequence messages with pipe labels", "sequenceDiagram\n" + rep("A->>|x| B\n", 4_900)),
        ("many sequence messages cut by a semicolon", "sequenceDiagram\n" + rep("A->>B: x; y\n", 4_000)),
        ("many code fences drawn as a node", "flowchart TD\n" + rep("```\n", 12_000)),
        ("many code fences the parse rejects", "sequenceDiagram\n" + rep("```\n", 12_000)),
    ]

    /// Each of `validateCases`: its diagnostics, and the UTF-16 units of its prompt text and of its JSON.
    private static let validateSizes: [String: [Int]] = [
        "many unquoted labels": [2_600, 438_761, 1_143_742],
        "one long line of icons": [2_000, 772_441, 1_010_576],
        "many smart quotes": [2_700, 609_661, 1_352_506],
        "many sequence messages with pipe labels": [4_900, 1_143_357, 2_492_502],
        "many sequence messages cut by a semicolon": [4_000, 1_124_789, 2_213_883],
        "many code fences drawn as a node": [12_000, 2_534_804, 5_974_199],
        "many code fences the parse rejects": [12_000, 1_586_763, 5_170_195],
    ]

    @Test func validateFindsThousandsOfDiagnosticsAndWritesThem() {
        for (name, source) in Self.validateCases {
            #expect(source.utf16.count <= 50_000, "\(name): \(source.utf16.count) units")
            let v = Merfolk().validate(source)
            #expect(v.diagnostics.count >= 2_000, "\(name): \(v.diagnostics.count) diagnostics")
            let sizes = [v.diagnostics.count, v.toPromptText().utf16.count, v.toJson().utf16.count]
            #expect(sizes == Self.validateSizes[name], "\(name): \(sizes)")
        }
    }

    private static func b36(_ n: Int) -> String { String(n, radix: 36) }

    /// The render-limits audit's architecture input: groups attached by like sides to a long aligned row.
    private static func architectureGroupSlide(line: Int = 1_150, groups: Int = 48, arm: Int = 9) -> String {
        var lines = ["architecture-beta"]
        for i in 0..<line { lines.append("service l" + b36(i)) }
        for g in 0..<groups { lines.append("group g" + b36(g)) }
        for g in 0..<groups {
            for j in 0..<(2 * arm - 1) { lines.append("service m\(b36(g))_\(b36(j)) in g\(b36(g))") }
        }
        lines.append("align row " + (0..<line).map { "l" + b36($0) }.joined(separator: " "))
        for g in 0..<groups {
            lines.append("align row " + (0..<arm).map { "m\(b36(g))_\(b36($0))" }.joined(separator: " "))
            lines.append("align column " + ((arm - 1)..<(2 * arm - 1)).map { "m\(b36(g))_\(b36($0))" }.joined(separator: " "))
        }
        for g in 0..<groups { lines.append("l\(b36(g)):T -- T:m\(b36(g))_0") }
        return lines.joined(separator: "\n") + "\n"
    }

    /// Inputs of the render-limits audit (docs/design/2026-12-01-render-limits.md, "Work the budget does
    /// not see"; tools/perf/budget/uncharged/, the same sources but where named): loops that took up to
    /// seconds while charging a few units. Each is now near-linear and charges its work: `units` are the
    /// parse's, the scene's as authored and the third stage's (the adaptive scene at 390 points, or the
    /// `transcript`), the same in Kotlin and Swift. Their time per unit is the performance gate's coverage
    /// check's (its `hostile` inputs, under these names).
    private struct Charged {
        let name: String
        let source: String
        let units: [Int]
        let transcript: Bool

        init(_ name: String, _ source: String, _ units: [Int], transcript: Bool = false) {
            self.name = name
            self.source = source
            self.units = units
            self.transcript = transcript
        }
    }

    private static let charged: [Charged] = {
        let radarHead = "radar-beta\nticks 0\naxis " + [String](repeating: "a", count: 2_000).joined(separator: ",") + "\ncurve c{"
        let radarCurves = "curve " + (0..<1_999).map { "c\($0){1}" }.joined(separator: ",") + "\n"
        return [
            // Mermaid's encodeEntities, before every family: from every `:` a scan to the line's last `;`.
            Charged("a pie title of colons", "pie title style classDef" + rep(":", 49_900) + ";\n\"a\" : 1\n", [6245, 255, 255]),
            Charged("a style line of colons", "flowchart TD\nA\nstyle A classDef" + rep(":", 49_900) + ";\n", [22_891, 4, 4]),
            // A ticket of `$`` patterns, each the base URL's 24,000-unit prefix again: cut at 50,000 units,
            // made and sanitised once for the cards that share it.
            Charged(
                "kanban ticket patterns",
                "---\nconfig:\n  kanban:\n    ticketBaseUrl: 'https://e.x/" + rep("a", 24_000) + "#TICKET#'\n---\nkanban\n  todo[Todo]\n"
                    + (0..<38).map { "    c\($0)[C]@{ ticket: \"" + rep("$`", 300) + "\" }\n" }.joined(),
                [6063, 52_891, 52_891]
            ),
            // A long base URL of nested entities (33 rounds of decoding) on 1,980 cards with one ticket.
            Charged(
                "kanban cards sharing a long link",
                "---\nconfig:\n  kanban:\n    ticketBaseUrl: 'https://e.x/&" + rep("#38;", 40) + rep("a", 20_000) + "'\n---\nkanban\ntodo\n"
                    + rep(" a@{ticket: x}\n", 1_980),
                [10_206, 22_156, 22_156]
            ),
            // Sankey's prefix and suffix on every node's label and every node's and link's spoken text;
            // 100 links, not the audit's 500, so the test measurer's 2,000-unit labels do not dominate.
            Charged(
                "sankey prefix and suffix",
                "---\nconfig:\n  sankey:\n    prefix: '" + rep("p", 23_800) + "'\n    suffix: '" + rep("s", 23_800) + "'\n---\nsankey-beta\n"
                    + (0..<100).map { "a\($0),b\($0),1\n" }.joined(),
                [6179, 92_920, 147_132]
            ),
            // Groups wider than 64 cells sliding along a row of 1,150 services.
            Charged("architecture groups sliding along a row", architectureGroupSlide(), [11_374, 64_629, 126_999]),
            // A git graph string scan from every `"` of `"\"\…` to the end.
            Charged("git graph quotes never closed", "gitGraph\n" + rep("\"\\", (50_000 - 20 - 9) / 2), [6251, 2, 2]),
            // js-yaml's duplicated-key check on a flow map of 4,500 keys (the audit's are theme variables,
            // each also checked by deriving the whole theme; these are a key merfolk ignores).
            Charged(
                "a YAML flow map of many keys",
                "---\nconfig:\n  extra: {" + (0..<4_500).map { "v\($0): 1" }.joined(separator: ", ") + "}\n---\npie\n\"a\" : 1\n",
                [9972, 5, 5]
            ),
            // One curve's 11,500 entries searched for each of 2,000 axes, all named `a`.
            Charged(
                "radar entries by name",
                radarHead + rep("z 1,", (50_000 - 10 - radarHead.utf16.count - 5) / 4) + "a 1}\n",
                [19_925, 6141, 6141]
            ),
            // A 38,000-unit axis label in every one of 1,999 curves' spoken text.
            Charged(
                "radar axis label in every curve",
                "radar-beta\naxis a[\"" + rep("x", 50_000 - 10 - 11 - radarCurves.utf16.count - 20) + "\"]\n" + radarCurves,
                [6254, 252_147, 252_147]
            ),
            // A mindmap blank line before a token: a search for `%%` to the end of the text, each time.
            Charged("mindmap blank lines", "mindmap\nroot\n" + rep(":::%\n:::\n \n", (50_000 - 13) / 11), [15_343, 2, 2]),
            // A 33,500-unit category in every one of 1,990 bars' spoken text.
            Charged("xy chart category in every bar", "xychart-beta\nx-axis [" + rep("a", 33_500) + "]\n" + rep("bar [1]\n", 1_990), [10_165, 251_007, 251_007]),
            // The transcript's block end: a search of every element for its own.
            Charged(
                "sequence transcript of many blocks",
                "sequenceDiagram\nA->B:x\nalt\n" + rep("else\n", (50_000 - 27 - 4 - 9 * 999) / 5) + "end\n" + rep("loop\nend\n", 999),
                [16_447, 10_201, 10_199], transcript: true
            ),
            // An early activation ended after 1,135 later ones, 520 times: each later one moves, and the moves
            // are charged, a unit per 32 (the audit's input is twice the size each way, 152,034 units for
            // its scene).
            Charged(
                "sequence activations ended out of order",
                "sequenceDiagram\nparticipant a\nparticipant b\n" + rep("activate a\n", 520) + rep("activate b\n", 1_135) + rep("deactivate a\n", 520),
                [5305, 39_619, 114_499]
            ),
        ]
    }()

    /// `c`'s three stages, as the performance gate runs them: the units each charged, or what went wrong.
    private func chargedRun(_ c: Charged) -> ([Int], String?) {
        let merfolk = Merfolk()
        let parse = Control()
        guard let model = merfolk.parse(c.source, control: parse).model else { return ([], "no model") }
        let scene = Control()
        let authored = merfolk.scene(model, TestTextMeasurer(), control: scene)
        if authored.scene == nil { return ([], "\(authored.diagnostics)") }
        let third = Control()
        let fitted = merfolk.scene(
            model, TestTextMeasurer(), control: third, viewport: Viewport(WidthClass.of(390.0)), policy: c.transcript ? .transcript : .adaptive
        )
        if fitted.scene == nil { return ([], "\(fitted.diagnostics)") }
        return ([parse.workUsed, scene.workUsed, third.workUsed], nil)
    }

    @Test func workTheBudgetDidNotSeeIsCharged() {
        for c in Self.charged {
            #expect(c.source.utf16.count <= 50_000, "\(c.name): \(c.source.utf16.count) units")
            let (units, problem) = chargedRun(c)
            #expect(problem == nil, "\(c.name): \(problem ?? "")")
            #expect(units == c.units, "\(c.name)")
        }
    }

    @Test func aLabelPastTheLimitIsDrawnCutWithAWarning() throws {
        let source = "graph TD\nA[\"" + Self.rep("x", 2_500) + "\"]\nB[\"" + Self.rep("y", 2_000) + "\"]"
        for mode in [ParseMode.strict, .lenient] {
            let parsed = Merfolk().parse(source, mode: mode)
            let warnings = parsed.diagnostics.filter { $0.code == .labelTooLong }
            #expect(warnings.count == 1, "\(parsed.diagnostics)")
            let w = try #require(warnings.first)
            #expect(w.severity == .warning)
            #expect(w.message == "A label is longer than the limit of 2000 characters; it is drawn cut, ending in …")
            #expect(w.range.start == 9)
        }
        guard case .flowchart(let model) = try #require(Merfolk().parse(source).model) else {
            Issue.record("not a flowchart")
            return
        }
        // The model keeps the whole text.
        #expect(model.nodes.first?.label.utf16.count == 2_500)
        let scene = try #require(Merfolk().scene(.flowchart(model), TestTextMeasurer()).scene)
        let drawn = texts(scene.ops)
        #expect(drawn.first { $0.utf16HasPrefix("x") } == Self.rep("x", 1_999) + "…")
        #expect(drawn.first { $0.utf16HasPrefix("y") } == Self.rep("y", 2_000))
        // A surrogate pair at the cut is kept whole or left out, never split.
        #expect(TextRequest(Self.rep("a", 1_998) + Self.rep("😀", 10), size: 16.0).text == Self.rep("a", 1_998) + "…")
        #expect(TextRequest(Self.rep("a", 1_997) + Self.rep("😀", 10), size: 16.0).text == Self.rep("a", 1_997) + "😀…")
    }

    @Test func aMarkdownLabelIsLexedOnlyToTheLimit() throws {
        let parsed = Merfolk().parse(Self.md("**bold** " + Self.rep("x", 3_000)))
        #expect(parsed.diagnostics.contains { $0.code == .labelTooLong })
        guard case .flowchart(let model) = try #require(parsed.model), let node = model.nodes.first else {
            Issue.record("no flowchart node")
            return
        }
        #expect(node.label.utf16.count == 2_000 - 4)
        #expect(node.label.utf16HasSuffix("x…"))
        #expect(node.labelSpans == [TextSpan(0, 4, TextStyle(weight: 700, italic: false))])
    }

    @Test func theLexerChargesTheWorkBudget() {
        // One unit per unit of a Markdown label's text, where the parser reads it: a budget that the
        // statements alone fit stops on the label.
        let source = Self.md(Self.rep("**a ", 500))
        let used = Control()
        _ = Merfolk().parse(source, control: used)
        let withoutLabel = Control()
        _ = Merfolk().parse("graph TD\nA[\"`a`\"]", control: withoutLabel)
        #expect(used.workUsed >= withoutLabel.workUsed + 1_900, "\(used.workUsed) and \(withoutLabel.workUsed)")
        let tight = Control(workBudget: withoutLabel.workUsed + 100)
        let stopped = Merfolk().parse(source, control: tight)
        #expect(stopped.diagnostics.map(\.code) == [.workBudgetExceeded])
    }

    @Test func anOversizedSourceIsRejectedReadingOnlyTheLimit() throws {
        // A smoke timing, the one CPU-time bound left in this file: no work is charged before the
        // length check, so units cannot tell reading 50,000 units from reading 20 million. The bound is
        // generous: a scan of the whole text is over it.
        let huge = "graph TD\n" + Self.rep("x", 20_000_000)
        var diagnostics: [Diagnostic] = []
        let (ms, bound) = cpuTime(bound: 200) { diagnostics = Merfolk().parse(huge).diagnostics }
        #expect(ms < bound, "took \(ms) ms, bound \(bound)")
        #expect(diagnostics.map(\.code) == [.sourceTooLong])
        let d = try #require(diagnostics.first)
        #expect(d.message == "The source is longer than the limit of 50000 characters")
        #expect(d.range == SourceRange(start: 50_000, end: 50_001, startLine: 2, startColumn: 49_992, endLine: 2, endColumn: 49_993))
        // A surrogate pair at the limit is the character past it, whole.
        let pair = Self.rep("x", 10) + "😀"
        let limits = try Limits(maxSourceLength: 10)
        #expect(Merfolk(limits: limits).parse(pair).diagnostics.first?.range == SourceRange(start: 10, end: 12, startLine: 1, startColumn: 11, endLine: 1, endColumn: 13))
    }
}
