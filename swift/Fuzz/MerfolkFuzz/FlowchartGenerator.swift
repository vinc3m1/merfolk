// Structure-aware input: builds a flowchart source from tokens, steered by the fuzzer's bytes, so
// most inputs get past the header and into the statement, layout and scene code. Port of
// kotlin/merfolk-core/src/fuzz/.../FlowchartGenerator.kt; port changes line by line. Unlike Kotlin
// it has no lone surrogates (a Swift string cannot hold one).

/// The generator's choices, read from bytes: one byte for a choice among up to 256, two for more.
/// Returns 0 once the bytes run out, so generation ends.
struct ByteChoices {
    let bytes: [UInt8]
    var position = 0

    init(_ bytes: [UInt8]) {
        self.bytes = bytes
    }

    /// A number in 0..<n; n is at least 1.
    mutating func int(_ n: Int) -> Int {
        if n <= 1 { return 0 }
        var value = 0
        let width = n <= 256 ? 1 : 2
        for _ in 0..<width {
            if position >= bytes.count { return value % n }
            value = value << 8 | Int(bytes[position])
            position += 1
        }
        return value % n
    }

    mutating func bool() -> Bool { int(2) == 1 }

    mutating func pick<T>(_ list: [T]) -> T { list[int(list.count)] }
}

enum FlowchartGenerator {
    private static let preludes = [
        "", "", "", "%% a comment\n", "---\ntitle: T\n---\n", "%%{init: {\"theme\": \"dark\"}}%%\n", "\n  \n", "\u{FEFF}", "   ",
        // Frontmatter and directives: config merfolk reads, YAML it rejects or does not support, broken JSON.
        "---\nconfig:\n  themeVariables:\n    primaryColor: \"#ff0\"\n  flowchart:\n    curve: step\n    nodeSpacing: 10\n---\n",
        "---\ntitle: a: b\n---\n", "---\nx: &a 1\n---\n", "---\nconfig: {flowchart: {inheritDir: true}, [\n---\n",
        "%%{init: {'themeVariables': {'lineColor': 'tomato'}, 'markdownAutoWrap': false}}%%\n", "%%{init: {bad json}}%%\n",
        "%%{init: {\"flowchart\": {\"wrappingWidth\": 40, \"rankSpacing\": 200}}}%%\n",
        "---\nconfig:\n  pie:\n    donutHole: 0.4\n    legendPosition: left\n    highlightSlice: Dogs\n  themeVariables:\n    pieOpacity: \"0.5\"\n---\n",
        // XY charts millions of millions wide or tall with their bar values: no endless size search.
        "---\nconfig:\n  xyChart:\n    width: 100000000000000000000\n    showDataLabel: true\n---\n",
        "%%{init: {\"xyChart\": {\"height\": 1e300, \"showDataLabel\": true, \"showDataLabelOutsideBar\": true}}}%%\n",
    ]
    private static let headers = ["flowchart", "graph", "flowchart", "graph", "flowchart", "Flowchart", "GRAPH", "flowchart-elk", "sequenceDiagram", ""]
    private static let directions = ["TD", "TB", "BT", "LR", "RL", "TD", "LR", "", "XY", "td", "\tLR", " TB", "TD;"]
    private static let separators = ["\n", "\n", "\n", ";", ";\n", "\r\n", "\r", "  \n", "\n\n", " ;  ", "", " "]
    private static let ids = [
        "A", "B", "C", "D", "A", "B", "n1", "n2", "x", "o", "v", "end", "graph", "subgraph", "a-b", "a_b", "A1", "1", "-1", "中",
        "Ä", "e\u{301}", "😀", "x.y", "A&B", "id with space", "\u{5D0}", "A\u{200D}", "\u{661}", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
    ]
    private static let shapes: [(String, String)] = [
        ("[", "]"), ("(", ")"), ("([", "])"), ("{", "}"), ("((", "))"), ("[", "]"), ("(", ")"),
        ("[[", "]]"), ("[(", ")]"), ("{{", "}}"), ("[/", "/]"), ("[\\", "\\]"), (">", "]"), ("(((", ")))"), ("[/", "\\]"),
        ("[", ""), ("(", "]"), ("{", ")"), ("((", ")"),
    ]
    private static let shapeData = [
        "@{ shape: cyl }", "@{ shape: hex, label: \"x\" }", "@{ shape: nope }", "@{ shape: Rect }", "@{ label: |\n  a\n  b\n}", "@{ icon: \"fa:x\", form: circle }", "@{ img: \"u\", w: 40, h: 30, constraint: on }", "@{ shape: rect, shape: rect }",
        "@{ label: [x] }", "@{\n  shape: doc\n  label: \"a\n  b\"\n}", "@{ shape: bang, label: 'it''s' }", "@{", "@{ label: \"\\q\" }", "@{ shape: fork }", "@{}", "@{ shape: tri, label: \"a<br>b\" }@{ shape: cloud }",
        // Sizes past what can be laid out, negative, and too large for a double; lone surrogates.
        "@{ icon: \"fa:x\", form: circle, h: 800000, pos: t }", "@{ img: \"u\", w: 100000000000000000000000000000, h: -40, label: \"i\" }",
        "@{ icon: \"fa:x\", w: -50, h: \"-1000\", pos: t, label: \"n\" }", "@{ icon: \"fa:x\", h: 1" + String(repeating: "0", count: 400) + " }", "@{ icon: \"x\\uD800\", label: \"\\uDC00y\" }",
    ]
    private static let links = [
        "-->", "-->", "---", "-.->", "-.-", "==>", "===", "--->", "---->", "-..->", "====>", "--------------->", "~~~",
        "--x", "--o", "<-->", "x--x", "o--o", "<-.->", "<==>", "->", "-", "--", "==", "-.", ".-", "-->>", "--&gt;",
    ]
    private static let inlineLinks: [(String, String)] = [
        ("--", "-->"), ("-.", ".->"), ("==", "==>"), ("--", "---"), ("-.", ".-"), ("==", "==="), ("--", "--x"), ("<--", "-->"), ("x--", "--x"),
        ("o-.", ".-o"), ("<==", "==>"), ("x--", "-->"),
    ]
    private static let spaces = [" ", "", " ", "  ", "\t"]
    private static let textParts = [
        "Start", "a b c", "long label that wraps over several lines in a node", "", " ", "x", "end", "-->", "|", "[", "]", "(", ")", "{",
        "}", ";", "\"", "`", "#", "%%", "&", "<br>", "<br/>", "<BR >", "<b>bold</b>", "&amp;", "#quot;", "#35;", "\\n",
        "😀", "👩\u{200D}👩\u{200D}👧", "🇫🇷", "\u{FE0F}", "e\u{301}", "\u{301}", "\u{301}\u{302}\u{303}", "שלום", "مرحبا", "\u{200F}", "\u{202E}",
        "\u{200B}", "中文字符", "한국어", "\u{A0}", "\t", "\u{0}", "\u{2028}", "\u{FFFD}", "\u{1F600}\u{1F600}", "\u{10FFFF}", "\u{E000}",
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
    ]
    private static let otherStatements = [
        "subgraph X", "subgraph X [Title]", "end", "style A fill:#f00", "classDef c fill:#fff", "class A c", "click A call cb()",
        "click A \"https://example.com\"", "linkStyle 0 stroke:#f00", "direction LR", "accTitle: t", "accDescr: d", "accDescr { x }",
        "A:::cls", "A@{ shape: rect }", "A e1@--> B", "A --> B & C & D", "A & B --> C", "%%", "%% comment", "%%{init: {}}%%",
        "e1@{ animate: true }", "L_A_B_0@{ curve: linear, animation: fast }", "e1@{\n  curve: step\n}", "A e1@-.-x B & C", "A & B ~~~ C",
        "e1@{ a: 1, a: 2 }", "L_A_B_0 --> C",
        "flowchart TD", "graph LR",
        // Styles, clicks and accessibility, good and bad.
        "classDef c fill:#f9f,stroke:#333,stroke-width:4px,color:#fff,font-size:30px,font-weight:bold,font-style:italic",
        "classDef default fill:none,stroke-dasharray: 5 5", "classDef a,b fill:notacolor", "classDef c fill:#f9f;stroke:#333;",
        "class A,B c", "class L_A_B_0 c", "class X", "style A fill:none,stroke:none", "style X stroke-width:0", "style A fill:rgb(1,2,3)",
        "linkStyle 0,1 stroke:#f00,stroke-width:9px", "linkStyle default interpolate step", "linkStyle 99 stroke:red", "linkStyle 00 fill:x",
        "linkStyle 0 interpolate linear stroke:blue", "click A call cb(a, \"b,c\") \"tip\"", "click A href \"javascript:x\" _blank",
        "click B \"http://X.com:80/a/../b c\" \"t\" _self", "click A  x", "click A call", "accDescr {\n  a\n  b\n}", "accDescr {",
        "A[\"`**b** _i_ ***bi*** \\*x\\* a_b_c`\"]", "A -->|\"`**e**`\"| B", "A -- \"`*e*`\" --> B", "subgraph \"`**s**`\"",
    ]
    private static let garbage = [
        "graph", "flowchart", " TD", "\n", "\r\n", ";", " ", "A", "B1", "-", "--", "-->", "---", "-.", ".->", "==>", "~~~", "|", "[", "]",
        "(", ")", "{", "}", "((", "))", "\"", "`", "@", "@{", "&", ":::", "#", "%%", "end", "<br>", "中", "👋", "\u{1F44B}\u{1F3FD}", "<", ">", "\\",
    ]
    private static let subgraphHeaders = [
        "subgraph X", "subgraph A", "subgraph B", "subgraph X [Title]", "subgraph A[\"Quoted title\"]", "subgraph \"two words\"",
        "subgraph \"q\"", "subgraph A ", "subgraph  B", "subgraph A B[T]", "subgraph x[a<br>b]", "subgraph 1", "subgraph end",
        "subgraph style", "subgraph a-b:c", "subgraph", "subgraph ", "subgraph a,b", "subgraph default", "subgraph A-->B",
        "subgraph A [T] x", "subgraph A[]", "subgraph \"`md`\"", "subgraph \"open", "subgraph X[open", "subgraph subGraph0",
        "subgraph 中", "subgraph \u{FFFD}",
    ]
    private static let subgraphEnds = ["end", "end", "end", "end ", "  end", "end;", "end A --> B", "end-->x", "endx", ""]
    private static let directionStatements = [
        "direction LR", "direction TB", "direction TD", "direction BT", "direction RL", "  direction LR", "A --> B direction LR",
        "direction XY", "direction",
    ]
    private static let subgraphMembers = ["X", "A", "B", "subGraph0", "subGraph1"]
    private static let smallRepeatCounts = [2, 3, 5, 10, 30, 100]
    private static let bigRepeatCounts = [499, 500, 501, 700, 1_999, 2_000, 2_001, 3_000]
    private static let repeatSeparators = ["\n", ";", " "]

    // The other diagram families: their headers (and other types' and near misses), and statements of
    // each, which the family parsers will read (until then each source is one MF1001).
    private static let familyHeaders = [
        "sequenceDiagram",
        "stateDiagram",
        "stateDiagram-v2",
        "classDiagram",
        "classDiagram-v2",
        "erDiagram",
        "sequenceDiagram",
        "stateDiagram-v2",
        "classDiagram",
        "erDiagram",
        "pie",
        "gantt",
        "C4Context",
        "error",
        "sequenceDiagramX",
        "classDiagramX",
        "info",
        "erdiagram",
        "  stateDiagram",
        "pie showData",
        "pie title Pets",
        "pieX",
        "pie",
        "mindmap",
        "mindmap",
        "timeline",
        "timeline TD",
        "timeline LR",
        "mindmapX",
        "timelineX",
        "MindMap",
        "gitGraph",
        "gitGraph",
        "gitGraph:",
        "gitGraph TB:",
        "gitGraph BT:",
        "gitGraphX",
        "journey",
        "quadrantChart",
        "journey",
        "quadrantChart",
        "journeyX",
        "quadrantChart title T",
        "xychart-beta",
        "xychart",
        "xychart-beta horizontal",
        "xychart vertical",
        "xychart-betaX",
        "radar-beta",
        "radar-beta:",
        "radar-beta :",
        "radar-betaX",
        "sankey",
        "sankey-beta",
        "sankey",
        "sankey-BETA",
        "sankeyX",
        "sankey-beta ",
        "block-beta",
        "block",
        "block-beta",
        "block-beta columns 3",
        "blockX",
        "block-beta\n  a",
        "architecture-beta",
        "architecture-beta",
        "architecture",
        "architecture-betax",
        "architecture-beta service a(server)[A]",
        "packet",
        "packet-beta",
        "packet",
        "packetx",
        "packet-beta0: \"a\"",
        "packet title T",
        "kanban",
        "kanban",
        "kanbanX",
        "requirementDiagram",
        "requirementDiagram",
        "requirement",
        "C4Container",
        "C4Component",
        "C4Dynamic",
        "C4Deployment",
        "C4ContextX",
        "eventmodeling",
        "eventmodeling",
        "eventmodelingX",
        "eventModeling",
        "eventmodeling title Cart",
        "eventmodeling tf 01 ui A",
        "treemap",
        "treemap-beta",
        "treemap",
        "treemapX",
        "treemap-beta title T",
        "  treemap",
    ]
    // A git graph's statements: every statement and option, the database's errors, the Langium lexer's
    // quirks (a keyword at the start of a name, a number before a dot, `title` inside a word).
    private static let gitStatements = [
        "commit",
        "commit id: \"A\"",
        "commit id: \"B\" tag: \"v1\"",
        "commit type: HIGHLIGHT",
        "commit type: REVERSE msg: \"m\"",
        "commit 'bare' tag: 'x' tag: \"\"",
        "commit id: \"\"",
        "commit id: \"A\"",
        "commit type: normal",
        "commit msg:",
        "commit id: \"multi\\nline\"",
        "commit msg: \"two\nlines\"",
        "branch develop",
        "branch feature order: 2",
        "branch \"quoted name\"",
        "branch 1.0.1",
        "branch 12.0",
        "branch titles",
        "branch a.b-c/d",
        "branch develop",
        "branch x order: 01",
        "checkout develop",
        "checkout main",
        "switch feature",
        "checkout \"quoted name\"",
        "checkout nowhere",
        "merge develop",
        "merge feature id: \"M\" tag: \"rel\" type: HIGHLIGHT",
        "merge main",
        "merge \"quoted name\" type: REVERSE",
        "cherry-pick id: \"A\"",
        "cherry-pick id: \"B\" tag: \"picked\"",
        "cherry-pick id: \"M\" parent: \"A\"",
        "cherry-pick",
        "title Release",
        "title",
        "titlex",
        "accTitle: t",
        "accDescr: d",
        "accDescr {\n  a\n}",
        "accDescr {",
        "---\nfoo: 1\n---",
        "---",
        "commit %% c",
        "é",
        "\"",
        "gitGraph",
    ]
    private static let familyStatements = [
        "participant A as Alice",
        "actor B",
        "participant D@{ \"type\": \"database\" }",
        "A->>B: hi",
        "B-->>A: ok",
        "A->B: open",
        "A-)B: async",
        "A-xB: x",
        "A--xB: y",
        "A<<->>B: both",
        "A->>+B: on",
        "B-->>-A: off",
        "loop every minute",
        "alt ok",
        "else bad",
        "opt maybe",
        "par a",
        "and b",
        "critical c",
        "option o",
        "break b",
        "rect rgb(1,2,3)",
        "end",
        "Note right of A: n",
        "Note over A,B: n",
        "activate A",
        "deactivate A",
        "autonumber",
        "autonumber 10 5",
        "box Aqua Group",
        "create participant C",
        "destroy C",
        "link A: Dashboard @ https://example.com",
        "links A: {\"x\": \"https://example.com\"}",
        "title Sequence",
        "A->>B: a;b",
        "[*] --> S1",
        "S1 --> S2 : go",
        "S2 --> [*]",
        "state S {",
        "}",
        "state f <<fork>>",
        "state j <<join>>",
        "state c <<choice>>",
        "--",
        "note right of S1 : n",
        "note left of S2\n  multi\nend note",
        "S1 : description",
        "state \"Long name\" as L",
        "classDef bad fill:#f00",
        "class S1 bad",
        "S1:::bad",
        "direction LR",
        "click S1 \"https://example.com\" \"tip\"",
        "state S2 {\n  direction LR\n  a --> b\n  --\n  c --> [*]\n}",
        "state \"Desc\" as D:extra",
        "S1 --> S1 : again",
        "note \"floating\" as N1",
        "note right of [*] : on start",
        "accDescr {\n  long\n}",
        "hide empty description",
        "scale 100 width",
        "scale 10",
        "state a b {",
        "state ch [[choice]]",
        "classDef c fill:#f00,color:white;",
        "classDef default fill:#f00",
        "style S1 fill:#ff0,stroke:#333",
        "class S1,S2 bad",
        "S1:::bad --> S2:::bad",
        "S1 --> S2; S2 --> S3",
        "STATE X <<FORK>>",
        "NOTE LEFT OF S1:caps",
        "S1 : set direction TB",
        "state Outer {\n  state Inner {\n    x\n  }\n  note left of Inner : n\n}",
        "root --> S1",
        "class A",
        "class B {\n  +int x\n  +go() bool\n  <<interface>>\n}",
        "A <|-- B",
        "A *-- C : has",
        "A o-- D",
        "A ..> E",
        "A --() F",
        "A \"1\" --> \"*\" B : r",
        "namespace N {",
        "note for A \"n\"",
        "note \"general\"",
        "<<interface>> A",
        "A : +field",
        "A : +method(int a) String",
        "class G~T~",
        "cssClass \"A\" c",
        "click A href \"https://example.com\" \"tip\"",
        "callback A \"cb\"",
        "class A[\"Label\"]",
        "A <|..|> B",
        "A : +run)",
        "class C:::css {\n  -a\n}",
        "namespace A.B[\"L\"] {\n  class X\n}",
        "class D~K, V~ <<abstract>> {\n}",
        "link A \"https://example.com\" _self",
        "click A call cb(\"x\", 1) \"tip\"",
        "A `B c` --> C",
        "A -- A : self",
        "obj o-- o2",
        "A \"1\" ..|> \"many\" B",
        "class E {\n  +f(List~T~ a)$ Map~K, V~\n  #x; y\n}",
        "A ||--o{ B : has",
        "B }|..|{ C : uses",
        "A {\n  string name PK \"comment\"\n}",
        "p[Person] {\n  int age FK, UK\n}",
        "A |o--o| B : \"is a\"",
        "A one or more to zero or many B : r",
        "A }o--|| B : \"\"",
        "\"quoted entity\" ||--|| A : x",
        "A {",
        "style A fill:#f00",
        // ER: every cardinality word, MD_PARENT, aliases, generics, subgraph titles, styles, entity codes.
        "A u--o{ B : parent",
        "A many(0) optionally to 1+ B : w",
        "A only one to zero or one B : w",
        "1 ||--o{ 2.5 : n",
        "A:::hot ||..|{ B:::cold : c",
        "A ||--|{ A : self",
        "e[\"Alias\"]:::c {\n  List~int~ xs\n  int? n\n  `odd` `name` UK\n}",
        "subgraph S [Two words]",
        "subgraph \"Quoted id\"",
        "classDef hot fill:#f96,stroke:#333,color:#fff",
        "classDef c fill:#fff ",
        "class A,B hot",
        "style A fill:#f00;stroke:#0f0;",
        "A#quot;B ||--|| C : z",
        "title Some words",
        "A one B",
        // Names that join to the same relationship id; lines a later line turns into one token.
        "A- ||--o{ B : x",
        "A ||--o{ -B : y",
        "\"A--\" ||--|{ \"--B\" : z",
        "B direction",
        "LR",
        "accTitle",
        ": t",
        "**bold** ||--o{ *it* : \"**x** _y_\"",
        "accTitle: t",
        "accDescr: d",
        "accDescr {\n  a\n  b\n}",
        "accDescr {",
        "%% comment",
        "%%{init: {\"theme\": \"dark\"}}%%",
        // Gantt charts: every setting, dateFormat tokens (week tokens too, which Mermaid cannot use), task
        // states and fields, `after` and `until` (a cycle, an id that is not there), durations from a
        // millisecond to 275,000 years, `vert`, `click`.
        "dateFormat YYYY-MM-DD",
        "dateFormat X",
        "dateFormat x",
        "dateFormat YYYY-MM-DDTHH:mm:ss.SSSZ",
        "dateFormat gggg-ww",
        "dateFormat DD/MM/YY hh:mm A",
        "axisFormat %Y-%m-%d %H:%M",
        "axisFormat %a %e %b %U %W %j %Q %s %%",
        "tickInterval 1day",
        "tickInterval 3month",
        "tickInterval 10000000millisecond",
        "tickInterval 0week",
        "excludes weekends",
        "excludes 2024-01-03, friday, sunday",
        "includes 2024-01-06",
        "weekday monday",
        "weekend friday",
        "todayMarker off",
        "todayMarker stroke-width:5px,stroke:#00f",
        "inclusiveEndDates",
        "topAxis",
        "section Build",
        "section ",
        "Task one :done, t1, 2024-01-01, 3d",
        "Task two :active, crit, t2, after t1 t9, 12h",
        "Task three :milestone, t3, until t1, 0d",
        "Task four :t4, 2024-01-01T10:00, 2024-02-30",
        "Task five :1w",
        "Task six :t6, after t6, 1d",
        "Task seven :done, active, crit, milestone",
        "Marker :vert, v1, 2024-01-02, 0d",
        "Far :t8, 1715862896789, 99999y",
        "Back :2024-01-01, -3d",
        "Odd #59; name :t10, after __proto__, 1.5d",
        "Huge :t11, 1970-01-01, 275000y",
        "Late :after t1, until t3",
        "click t1 href \"https://example.com\"",
        "click t2 call cb(\"a\", 1)",
        "click t1 call cb() href \"javascript:alert(1)\"",
        "title A plan",
        "Task :a1, 2024-01-01, 30d\nTask :after a1, 30d\nTask :after a1, 2000d",
        // Mindmaps: indentation, every bracket shape, strings, decorations, a blank line, a lone brace.
        "root((The root))",
        "  child",
        "    grand(child)",
        "  sq[Square]",
        "  cl)Cloud(",
        "  bg))Bang((",
        "  hx{{Hexagon}}",
        "  (Text only)",
        "  mix(Cloud by closer]",
        "  q[\"`**md** _x_`\"]",
        "  s(\"quoted (text)\")",
        "  ::icon(fa fa-book)",
        "  :::urgent large",
        "::icon(x",
        "a}b",
        "  {",
        "\t\ttab",
        "x %% kept in the id",
        // Ids whose element ids could collide: a repeat's `#2` and a literal `a#2`, and ids holding `->`.
        "  a",
        "  a#2",
        "  a->b",
        "    b->c",
        "    c",
        "mindmap",
        // Timelines: periods, events, sections, titles, comments, colons, entity codes.
        "2002 : LinkedIn",
        "2004 : Facebook : Google",
        ": event",
        "    : more",
        "section Stone Age",
        "section",
        "title History",
        "title",
        "12:00 : lunch",
        "a : b: c : d:e",
        "100% done",
        "Tom #amp; Jerry : #35;1",
        "x :",
        "timeline",
        "section Go to work",
        "Make tea: 5: Me",
        "Do work: 1: Me, Cat",
        "Odd: 0x1F: A,  B ,",
        "Words: abc",
        "Empty person: 3:",
        "Extra: 2: Me: ignored",
        "Signed: -2.5e1: Me",
        "title",
        "section",
        "Journey word: 1",
        "No score:",
        "Task without colon",
        "x%% comment",
        "% one percent",
        "# hash comment",
        "Fish #amp; chips: 4: #quot;Zed#quot;",
        "x-axis Low Reach --> High Reach",
        "y-axis Low -->",
        "X-AXIS \"Quoted\" --> \"`md`\"",
        "quadrant-1 We should expand",
        "quadrant-4 May be improved",
        "quadrant-5 nope",
        "Campaign A: [0.3, 0.6]",
        "Point B:::cls: [0.8, 0.1] radius: 10, color: #ff3300",
        "Point C: [0.7, 0.2] stroke-color: #10f0f0, stroke-width: 5px",
        "Hex: [0x5, 0.5]",
        "Comma: [0,5, 0.5]",
        "Bad: [1.5, 0.5]",
        "Label \n : [\n 0.25 ,\n 0.75 ]",
        "classDef cls color: #109060, radius : 10",
        "classDef  c color: #fff",
        "classDef c fill: #fff",
        "A: [0.5, 0.5] radius: big",
        "\"open: [0.1, 0.1]",
        "quadrant-2 the x-axis label",
        "a+b=c*d.e_f!g$h'i?j/k: [1, 1]",
        "A,B,10",
        "B,C,5",
        "C,A,2",
        "A,A,1",
        "Bio-conversion,Liquid,0.597",
        "\"Name, with comma\",B,3",
        "\"Say \"\"hi\"\"\",C,4",
        " spaced , names , 7 ",
        "A,B,12abc",
        "A,B,abc",
        "A,B,1e400",
        "A,B,-3",
        "A,B,0",
        "A,B,\"1,5\"",
        "A,B,1,2",
        "A,B",
        ",B,1",
        "\"\",B,1",
        "\"open,B,1",
        "Caf\u{00e9},B,1",
        "A\t,B,1",
        "A #amp; B,C,1",
        "\"Line one\nline two\",B,2",
        "   ",
        "constructor,__proto__,1",
        "columns 3",
        "columns auto",
        "columns 0",
        "columns 1000000000000000000000",
        "a b c",
        "a[\"Square\"] b(\"Round\") c((\"Circle\"))",
        "d{\"Diamond\"} e{{\"Hex\"}} f([\"Stadium\"])",
        "g[[\"Sub\"]] h[(\"Cyl\")] i(((\"Dbl\")))",
        "j[/\"LeanR\"/] l[/\"Trap\"/] n>\"Odd\"]",
        "o<[\"Arrow\"]>(right, down) p<[\"x\"]>(x) q<[\"y\"]>( up ) r<[\"all\"]>(right,left,up,down)",
        "a:2 b:0 c:3",
        "w:1000000",
        "space",
        "space:3",
        "space:0",
        "space:200000",
        "block:g1:2",
        "block:g2[\"Title\"]",
        "block",
        "block-beta",
        "block:a-->b",
        "end",
        "end end",
        "a --> b",
        "a --- b",
        "a ==> b",
        "a -.-> b",
        "a --x b",
        "a --o b",
        "a <--> b",
        "x--xy",
        "a -- \"label\" --> b",
        "a == \"thick\" ==> b",
        "a -. \"dot\" .-> b",
        "a --> b --> c",
        "a --> a",
        "root --> a",
        "classDef red fill:#f99,stroke:#900,color:#300",
        "classDef c stroke-width:4px;",
        "classDef DEFAULT fill:#fff",
        "class a,b red",
        "class a, b red",
        "class q red",
        "style a fill:#9f9,stroke-dasharray:4 2",
        "style zz fill:#f00",
        "style a,b fill:#f00",
        "style c stroke:none,font-size:20px",
        "a[ \"x\" ]",
        "a[\"`md`\"]",
        "a[\"\"]",
        "a[\"open",
        "accTitle: t",
        "accDescr {}",
        "accDescr { x }",
        "a ~~~ b",
        "a; b",
        "a[\"#quot;q#quot;\"]",
        "a[\"one<br>two\"]",
        "a((\"x\"] b{\"y\")",
        "default",
        "linkStyle 0",
        "a:",
        "->",
        "block:g\n a\n end\n g --> a",
        "  Todo",
        "    [Create Documentation]",
        "    docs[Create Blog about the new diagram]@{ assigned: 'knsv' }",
        "    id2[Title]@{ ticket: MC-2036, priority: 'Very High'}",
        "    id3[Update DB]@{ ticket: 12, assigned: true, priority: 1 }",
        "  ::icon(fa fa-list)",
        "    c:::cls",
        "    :::urgent",
        "    b@{\n      ticket: MC-1\n      priority: Low\n    }",
        "    x@{ shape: kanbanItem }",
        "    y@{ ticket: x^y }",
        "    @{ label: x }",
        "    z@{ label: 0x10 }",
        "    q@{ label: \"two\n      lines\" }",
        " shallow",
        "    a card with a long label that wraps more than once inside its column",
        "requirement test_req {\nid: 1\ntext: the test text.\nrisk: high\nverifymethod: test\n}",
        "element test_entity {\ntype: simulation\ndocRef: reqs/x\n}",
        "functionalRequirement \"Quoted name\" {\n}",
        "designConstraint dc:::blue {\nrisk: urgent\ntext: kept\n}",
        "test_entity - satisfies -> test_req",
        "test_req <- copies - test_entity",
        "test_req - contains -> test_req",
        "test_req - traces -> ghost",
        "style test_req fill:#f9f,stroke:#333,stroke-width:4px",
        "classDef blue fill:#ccf, color:blue",
        "class test_req,test_entity blue",
        "test_req:::blue",
        "requirement test data {",
        "requirement a { id: 1 }",
        "title X",
        "style a fill:50%",
        "element \"a #amp; b\" {\n}",
        "Person(customer, \"Customer\", \"A customer\")",
        "Person_Ext(p2, \"Ext\")",
        "System(sys, \"System\", \"Does things\", $tags=\"cylinder\")",
        "SystemDb_Ext(db, \"Db #amp; more\")",
        "ContainerQueue(q, \"Queue\", \"Kafka\", \"Events\")",
        "Component(c, \"Part\", \"Swift\", $sprite=\"component\")",
        "Container(web, $label=\"Object label\")",
        "Person($alias=\"x\", \"Object alias\")",
        "Person(a, b)",
        "Person (a, \"space\")",
        "Person(a, , \"b\",, \"c\" ,\"d\")",
        "System_Boundary(sb, \"Boundary\") {",
        "Enterprise_Boundary(eb) {",
        "Deployment_Node(n, \"Node\", \"Linux\") {",
        "Node_L(nl, \"Left\")",
        "{",
        "}",
        "Boundary(global, \"G\") {",
        "Rel(customer, sys, \"Uses\", \"HTTPS\")",
        "BiRel(sys, db, \"Syncs\")",
        "Rel_Back(db, customer, \"Notifies\")",
        "Rel_U(sys, sys, \"Self\")",
        "RelIndex(1, web, q, \"Sends\")",
        "Rel(customer, sb, \"To a boundary\")",
        "UpdateElementStyle(customer, $bgColor=\"red\", $fontColor=\"white\")",
        "UpdateRelStyle(customer, sys, $offsetX=\"10\", $offsetY=\"-0x1F\")",
        "UpdateLayoutConfig($c4ShapeInRow=\"1\", $c4BoundaryInRow=\"3\")",
        "accTitle: C4 title",
        "accDescription a description",
        "direction LR",
        "$key=\"value\"",
        "Person(a, \"unclosed",
        "",
    ]

    // An XY chart's statements: titles of words and strings, band and linear axes, series with point
    // labels, keywords inside texts, the comment rule that takes a bracket, unclosed strings and blocks.
    private static let xyStatements = [
        "title \"Sales Revenue\"",
        "title Sales Revenue 2024",
        "title bar chart",
        "x-axis [jan, feb, mar, apr]",
        "x-axis \"Month\" [a, b, \"c d\"]",
        "x-axis Month 1 --> 12",
        "x-axis 0.2 --> 0.3",
        "x-axis []",
        "y-axis \"Revenue (in $)\" 4000 --> 11000",
        "y-axis Amount",
        "y-axis 1 -> 5",
        "y-axis [a, b]",
        "bar [5000, 6000, 7500, 8200]",
        "bar \"Sales\" [1, -2.5, +.5, 3]",
        "line [1, 2 \"two\", 3]",
        "line \"Trend\" [10, 20, 30, 40, 50, 60]",
        "bar [1, 2]%% comment",
        "line [99999999999999999999999, 1]",
        "bar [1,\n2]",
        "line \"\" [3]",
        "accTitle: Chart",
        "accDescr: About the chart",
        "accDescr {\n  multi\n  line\n}",
        "accDescr { open",
        "horizontal",
        "vertical bar [1]",
        "xychart-beta",
        "title \"a#amp;b\"",
        "title a#amp;b",
        "BAR [1]",
        "x-axis  \n[a, b]",
        ";",
        "",
    ]

    // A radar chart's statements: axes with labels, curves of numbers and of axis names, every option,
    // names a keyword or a value starts, Langium's number rule, titles and accessibility.
    private static let radarStatements = [
        "axis m[\"Math\"], s[\"Science\"], e[\"English\"]",
        "axis a, b, c, d, e",
        "axis maxi, mini",
        "axis circles",
        "axis title",
        "curve a[\"Alice\"]{85, 90, 80}",
        "curve b{1, 2, 3, 4, 5}",
        "curve c{m: 1, s 2, e: 3}",
        "curve d{\n1,\n2, 3\n}",
        "curve x{b: 1}",
        "curve y{1.}",
        "curve z{01, 2}",
        "curve w{-1}",
        "max 100",
        "min 0, max 10",
        "ticks 3.5",
        "ticks 40",
        "ticks 0",
        "graticule polygon",
        "graticule circle, showLegend false",
        "showLegend truex",
        "title Skills",
        "title",
        "accTitle: Radar",
        "accDescr { a\n b }",
        "radar-beta",
        "axis a[\"#amp; x\"]",
        "curve q['single']{1}",
        "%%{init: {}}%%",
        "",
    ]

    // An architecture diagram's statements: groups, services (icons, text, quoted titles), junctions, edges of every form, align hints, and Mermaid's rejects (ids that start with a side letter, keywords, `title` prefixes, letters outside ASCII).
    private static let architectureStatements = [
        "group api(cloud)[API]",
        "group inner(server)[Inner] in api",
        "group g",
        "group q['quoted']",
        "service db(database)[Database] in api",
        "service s1(server)[Server 1]",
        "service s2 \"Text icon\"[With text]",
        "service s3(logos:aws-s3)[\"The \\\"Main\\\" API\"] in inner",
        "service bare",
        "service Box(server)[B]",
        "service in(server)[I]",
        "service titles(server)[T]",
        "service café(server)[C]",
        "junction j1",
        "junction j2 in api",
        "db:L -- R:s1",
        "s1:R --> L:s2",
        "s2:B <-[label]-> T:j1",
        "j1:L <-- R:db",
        "db{group}:B --> T:s1{group}",
        "s1:T -- T:s2",
        "s1:R-[no space]-L:db",
        "ghost:L -- R:s1",
        "api:R -- L:s1",
        "db:X -- R:s1",
        "align row s1 s2 db",
        "align column s1 j1",
        "align row s1",
        "align column s1 s1",
        "title System",
        "title",
        "titlex",
        "accTitle: t",
        "accDescr: d",
        "accDescr {\n  a\n  b\n}",
        "accDescr",
        "[label only]",
        "(icon)",
        "{group}",
        "---\nhidden\n---",
        "%%{ \nservice x\n}%%",
        "%% c",
        "architecture-beta",
        "service s4(server)[Four] %% after",
        "",
    ]

    // A treemap's statements: sections and leaves at every indentation, both separators, Langium's number
    // rule, classes and `classDef` (one that takes the next line too), titles, accessibility, white space
    // at a line's end, unclosed strings and Mermaid's rejects.
    private static let treemapStatements = [
        "\"Section 1\"",
        "    \"Leaf 1.1\": 12",
        "    \"Leaf 1.2\", 3.5",
        "  \"Section 2\":::warm",
        "      \"Deep\": 1_000",
        "\t\"Tab\": 2",
        "\"A\": 1 \"B\": 2",
        "\"Comma\": 1,234.5",
        "\"Lone dot\": .",
        "\"Twice\": 1.2.3",
        "\"Exponent\": 1e3",
        "\"Huge\": 9999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999",
        "\"Zero\": 0",
        "\"Leaf\": 5:::cold",
        "\"No value\":",
        "\"Unclosed",
        "'single': 4",
        "\"two\nlines\": 1",
        "  ",
        "\"Trailing\"  ",
        "\"Empty section\"",
        "\"\"",
        "classDef warm fill:#f96,stroke:#333,stroke-width:4px;",
        "classDef cold color:#fff,font-size:20px,font-weight:bold,font-style:normal",
        "classDef spans",
        "classDef x fill:red;stroke:blue",
        "classDef c",
        "class a warm",
        ":::warm",
        "\"x\":::",
        "\"y\":::9",
        "title Budget",
        "title",
        "accTitle: Treemap",
        "accDescr {\n  a\n  b\n}",
        "accDescr: one line",
        "accDescr { open",
        "%% comment",
        "\"a <b x=\"1\">\": 2",
        "treemap",
        "treemap-beta",
        "@",
        "-1",
        "{",
        "",
    ]

    // A packet diagram's statements: fields of every form, numbers Mermaid's INT rejects, labels, titles, accessibility, hidden blocks and Mermaid's rejects.
    private static let packetStatements = [
        "0-15: \"Source Port\"",
        "16-31: \"Destination Port\"",
        "0: \"bit\"",
        "+8: \"byte\"",
        "+16: \"word\"",
        "+0: \"none\"",
        "5-3: \"backwards\"",
        "0-99999999999999999999: \"huge\"",
        "0.5: \"half\"",
        "01: \"octal\"",
        "0-7:",
        "0-7: label",
        "0-7: \"unclosed",
        "+4: 'single'",
        "+1: \"esc\\\"aped\"",
        "1 - 2 : \"spaced\"",
        "title TCP",
        "title",
        "accTitle: t",
        "accDescr {\n  a\n}",
        "packet",
        "packet-beta",
        "---\nhidden\n---",
        "%% c",
        "+2: \"c\" %% after",
        "",
    ]

    // An event modeling diagram's statements: frames of every keyword and entity type, sources, data references, inline values of every kind, data blocks (empty, running on, with comment lines, unclosed), notes, entities, GWT lists, titles and accessibility at a line's start and after a space, comments, long namespaced names, and Mermaid's rejects.
    private static let eventModelingStatements = [
        "tf 01 ui CartUI",
        "tf 02 cmd AddItem ->> 01",
        "tf 03 evt Cart.ItemAdded ->> 02 ->> 01",
        "timeframe 04 rmo CartView [[CartData]]",
        "timeframe 05 readmodel Totals [[ Missing ]]",
        "rf 06 pcr Checkout",
        "resetframe 07 processor Billing.Charge",
        "tf 08 command Pay `json` { \"total\": 1 }",
        "tf 09 event Paid \"quoted\"",
        "tf 10 evt Refund 'single'",
        "tf 11 evt A . B . C",
        "tf 12 ui Form `jsobj` {a} {b}",
        "tf 13 ui Sketch `figma` { unclosed",
        "tf 14 evt Done `yaml` {a:1}",
        "tf 1234 evt TooLong",
        "tf 01 evt Again",
        "rf 1 evt One",
        "tf x ui Bad",
        "tf 15 bogus Name",
        "tf 16 evt events",
        "tf 17 evt tf01",
        "tf 18 evt data",
        "tf 19 evt Late ->> 99",
        "tf 20 evt Back->>19",
        "tf 21 evt Shipping.AVeryLongNamespacedEventNameThatWrapsInsideItsBox",
        "tf 22 rmo LongNamespaceThatRunsOnPastTheFirstBoxOfItsLane.View",
        "tf 23 evt é",
        "data CartData {\n  a: 1\n}",
        "data Block `json` {\n  \"items\": [\n    1\n  ]\n}",
        "data Empty {\n}",
        "data RunsOn {\n}\n  x\n}",
        "data Commented {\n  %% kept\n  x\n}",
        "data Open {\n  a",
        "data Inline { a }",
        "note 01 {\n  remember\n}",
        "note 02 `md` {\n  *b*\n}",
        "entity Cart.Item",
        "entity Order",
        "gwt 02 given evt ItemAdded when cmd AddItem then evt ItemAdded",
        "gwt 03 given ui CartUI then rmo CartView",
        "gwt 04 given then evt X",
        "gwt 05 given evt A when then evt B",
        " title Cart",
        "title Cart",
        " accTitle: The cart",
        "accTitle: t",
        " accDescr: d",
        " accDescr {\n  a\n  b\n}",
        "// line comment",
        "/* block\n comment */",
        "/* unclosed",
        "%% c",
        "---\nhidden\n---",
        "%%{ \ntf 01 ui X\n}%%",
        "tf 24 evt After %% c",
        "eventmodeling",
        "",
    ]

    // A pie chart's statements: sections with every kind of number and label (escapes, line breaks, entity
    // codes, HTML attributes), titles, accessibility, the hidden YAML and directive blocks, Mermaid's rejects.
    private static let pieStatements = [
        "\"Dogs\" : 386",
        "\"Cats\" : 85",
        "'Rats' : 15",
        "\"a\\\"b\\n\" : 1",
        "\"\" : 0",
        "\"neg\" : -1",
        "\"z\" : -0",
        "\"big\" : 123456789012345678901234567890",
        "\"x\" : 0.5",
        "\"y\" : 00.5",
        "\"bad\" : 1.",
        "\"bad\" : .5",
        "\"e\" : 1e3",
        "\"two\nlines\" : 2",
        "\"a\" : 1 \"b\" : 2",
        "\"a\" : 1;",
        "\"a\" 1",
        "\"unclosed : 1",
        "\"esc\\",
        "title Pets",
        "title",
        "title  a   b",
        "titlex",
        "accTitle: t",
        "accTitle:",
        "accDescr: d",
        "accDescr {\n  a\n\n  b\n}",
        "accDescr {",
        "accDescr",
        "{\n  later\n}",
        "showData",
        "pie",
        "---\nhidden\n---",
        "---",
        "%%{ \n\"in\" : 1\n}%%",
        "%%{",
        "}%%",
        "%% c",
        "\"c\" : 3 %% after",
        "\"<b class=\"x\">\" : 4",
        "\"#quot;q\" : 5",
        "\"tab\t\" :\t6",
        "\"Dogs\" : 1",
        "\"long\" : " + String(repeating: "9", count: 330),
    ]

    // A sequence diagram's own statements, more of them than in familyStatements: every participant
    // type, create and destroy, the half arrows, notes, activations, autonumber, links, properties
    // (with deep and large JSON), details, wrap directives, entity codes and blocks nested a few deep
    // (with ends missing).
    private static let sequenceStatements = [
        "participant Alice as Alice<br/>Smith",
        "participant E@{ \"type\": \"entity\", \"alias\": \"Ent\" }",
        "participant Q@{ \"type\": \"queue\" }",
        "participant L@{ \"type\": \"collections\" }",
        "participant Bd@{ \"type\": \"boundary\" }",
        "participant Ct@{ \"type\": \"control\" }",
        "participant Y@{ \"type\": \"nope\" }",
        "participant Z@{ \"type\": ",
        "participant W@{ type: database }",
        "actor A as Alice",
        "participant A",
        "participant B as Bob",
        "create actor N",
        "create participant M as Mx",
        "A->>N: make",
        "A->>M: make",
        "destroy N",
        "N-xA: bye",
        "destroy A",
        "A-|\\B: half",
        "A--|/B: half",
        "A-\\\\B: half",
        "A--//B: half",
        "A/|-B: half",
        "A\\|--B: half",
        "A//-B: half",
        "A\\\\--B: half",
        "A<<-->>B: both",
        "A-->B: dotted",
        "A--)B: async",
        "A->>A: self",
        "A->>+A: self on",
        "A->>-B: off",
        "A->>B: ",
        "A->>B",
        "A->>B: line<br/>break",
        "A->>B: #9829; and #amp;",
        "A->>B:text;C->>D: two",
        "A->>B: wrap:a long message that will be wrapped onto more lines on a phone",
        "A->>B: nowrap:no",
        "A->>A: wrap:Fetch https://example.com/a/very/long/path/without/any/break/at/all and wait",
        "Note right of B: wrap:pneumonoultramicroscopicsilicovolcanoconiosis\u{0301}\u{0301} e\u{0301}e\u{0301}e\u{0301}e\u{0301}e\u{0301}e\u{0301}e\u{0301}e\u{0301}e\u{0301}e\u{0301}e\u{0301}e\u{0301}e\u{0301}e\u{0301}e\u{0301}e\u{0301}e\u{0301}e\u{0301}e\u{0301}e\u{0301}",
        "loop Supercalifragilisticexpialidocious中文😀😀😀😀😀😀😀😀😀😀😀😀😀😀 שלוםשלוםשלוםשלוםשלוםשלום",
        "Note left of A: left",
        "Note right of B: right<br/>two",
        "Note over A: over",
        "note over A,B: wide note that spans",
        "Note over A,Nobody: new",
        "Note right of A",
        "activate B",
        "deactivate B",
        "deactivate Nobody",
        "autonumber off",
        "autonumber 1",
        "autonumber 5 10",
        "link A: Mail @ mailto:a@example.com",
        "link A: Bad @ javascript:alert(1)",
        "links B: {\"Repo\": \"https://example.com/r\", \"Docs\": \"https://example.com/d\"}",
        "links B: {bad json",
        "properties A: {\"class\": \"x\"}",
        // Deep, wide and long JSON: nesting past JsJson.maxDepth, and many keys for one statement.
        "properties A: " + String(repeating: "[", count: 2500) + String(repeating: "]", count: 2500),
        "links B: {\"a\": " + String(repeating: "[", count: 70) + String(repeating: "]", count: 70) + "}",
        "properties A: [" + String(repeating: "1,", count: 4000) + "1]",
        "properties A: \"" + String(repeating: "x", count: 8000) + "\"",
        "details A: {\"x\": 1}",
        "box",
        "box transparent Team",
        "box rgb(255, 0, 0) Red",
        "end",
        "else",
        "and",
        "option",
        "wrap",
        "%%{wrap}%%",
        "%%{init: {\"sequence\": {\"mirrorActors\": false}}}%%",
        "%%{init: {\"sequence\": {\"showSequenceNumbers\": true, \"wrap\": true}}}%%",
        "title: Colon title",
        "Alice->>John: Hello John, how are you?",
        "John-->>Alice: Great!",
    ]
    private static let sequenceBlockOpeners = [
        "loop", "loop every second", "alt ok", "alt", "opt maybe", "par one", "par_over both", "critical c",
        "break b", "rect rgb(0, 0, 255, 0.1)", "rect", "box Aqua G", "box", "loop%%c",
    ]
    private static let sequenceBlockMiddles = ["else", "else no", "and", "and more", "option o", "option", ""]

    static func generate(_ bytes: [UInt8]) -> String {
        var c = ByteChoices(bytes)
        var sb = ""
        sb += c.pick(preludes)
        // One input in five is another diagram family.
        if c.int(5) == 0 {
            family(&c, &sb)
            if c.int(5) == 0 {
                let scalars = sb.unicodeScalars
                sb = String(String.UnicodeScalarView(scalars.prefix(c.int(scalars.count + 1))))
            }
            return sb
        }
        sb += c.pick(headers)
        let direction = c.pick(directions)
        if !direction.isEmpty { sb += " " + direction }
        sb += c.pick(separators)
        let count = c.int(40)
        for _ in 0..<count {
            statement(&c, &sb)
            sb += c.pick(separators)
        }
        // A cut, as when text is still streaming in (at a scalar boundary).
        if c.int(5) == 0 {
            let scalars = sb.unicodeScalars
            sb = String(String.UnicodeScalarView(scalars.prefix(c.int(scalars.count + 1))))
        }
        return sb
    }

    /// A source of another family: its header, then its statements, its blocks, flowchart tokens and garbage.
    private static func family(_ c: inout ByteChoices, _ sb: inout String) {
        let header = c.pick(familyHeaders)
        sb += header
        let sequence = header.utf16.elementsEqual("sequenceDiagram".utf16)
        let pie = header.hasPrefix("pie")
        let git = header.hasPrefix("gitGraph")
        let xy = header.hasPrefix("xychart")
        let radar = header.hasPrefix("radar")
        let arch = header.hasPrefix("architecture")
        let packet = header.hasPrefix("packet")
        let em = header.hasPrefix("eventmodeling")
        let treemap = header.hasPrefix("treemap")
        if c.int(4) == 0 { sb += " " + c.pick(directions) }
        sb += c.pick(separators)
        let count = c.int(40)
        for _ in 0..<count {
            switch c.int(8) {
            case 0:
                for _ in 0..<(1 + c.int(8)) { sb += c.pick(garbage) }
            case 1:
                chain(&c, &sb)
            case 2:
                // Many of one statement, towards the participant, message and member limits.
                let line = git ? c.pick(gitStatements) : c.pick(familyStatements)
                let times = c.pick(smallRepeatCounts)
                // A pie chart's sections, each its own label, towards the slice limit.
                if pie {
                    for k in 0..<times { sb += "\"s" + String(k) + "\" : " + String(k) + "\n" }
                } else if packet {
                    // Packet fields one after another, towards the field limit.
                    for k in 0..<times { sb += String(k) + ": \"f" + String(k) + "\"\n" }
                } else if em {
                    // Frames one after another, each from the one before, towards the frame and source limits.
                    for k in 0..<times {
                        sb += "tf " + String(k) + " evt E" + String(k)
                        if k > 0 { sb += " ->> " + String(k - 1) }
                        sb += "\n"
                    }
                } else if arch {
                    // A chain of services, towards the node and edge limits.
                    for k in 0..<times {
                        sb += "service s" + String(k) + "(server)[S" + String(k) + "]\n"
                        if k > 0 { sb += "s" + String(k - 1) + ":R --> L:s" + String(k) + "\n" }
                    }
                } else if treemap {
                    // Leaves under one section, towards the item limit, or sections each inside the
                    // last, towards the depth limit.
                    let nested = c.bool()
                    for k in 0..<times {
                        if nested {
                            for _ in 0..<k { sb += " " }
                            sb += "\"s" + String(k) + "\"\n"
                        } else {
                            sb += "  \"n" + String(k) + "\": " + String(k) + "\n"
                        }
                    }
                } else {
                    for k in 0..<times { sb += line + String(k) + "\n" }
                }
            case 3:
                if sequence { sequenceBlock(&c, &sb, 0) } else if header == "mindmap" { deepMindmap(&c, &sb) } else { deepStates(&c, &sb) }
            default:
                if sequence && c.bool() {
                    sb += c.pick(sequenceStatements)
                } else if pie && c.int(4) != 0 {
                    sb += c.pick(pieStatements)
                } else if git && c.int(4) != 0 {
                    sb += c.pick(gitStatements)
                } else if xy && c.int(4) != 0 {
                    sb += c.pick(xyStatements)
                } else if radar && c.int(4) != 0 {
                    sb += c.pick(radarStatements)
                } else if arch && c.int(4) != 0 {
                    sb += c.pick(architectureStatements)
                } else if packet && c.int(4) != 0 {
                    sb += c.pick(packetStatements)
                } else if em && c.int(4) != 0 {
                    sb += c.pick(eventModelingStatements)
                } else if treemap && c.int(4) != 0 {
                    sb += c.pick(treemapStatements)
                } else {
                    sb += c.pick(familyStatements)
                }
            }
            sb += c.pick(separators)
        }
    }

    /// A sequence diagram's block: an opener, statements, middles and nested blocks, and usually an `end`.
    private static func sequenceBlock(_ c: inout ByteChoices, _ sb: inout String, _ depth: Int) {
        sb += c.pick(sequenceBlockOpeners) + "\n"
        for _ in 0..<c.int(6) {
            switch c.int(4) {
            case 0: if depth < 4 { sequenceBlock(&c, &sb, depth + 1) } else { sb += c.pick(sequenceStatements) }
            case 1: sb += c.pick(sequenceBlockMiddles)
            default: sb += c.pick(sequenceStatements)
            }
            sb += "\n"
        }
        if c.int(6) != 0 { sb += "end" }
    }

    private static func statement(_ c: inout ByteChoices, _ sb: inout String) {
        switch c.int(14) {
        case 12, 13: subgraph(&c, &sb, 0)
        case 0, 1, 2, 3: chain(&c, &sb)
        case 4: node(&c, &sb)
        case 5: sb += "%%" + text(&c)
        case 6: sb += c.pick(otherStatements)
        case 7: for _ in 0..<(1 + c.int(8)) { sb += c.pick(garbage) }
        case 8: repeated(&c, &sb)
        case 9:
            // One long label: a long word, or many short ones.
            let word = c.pick(textParts)
            sb += c.pick(ids) + "["
            let n = c.int(8) == 0 ? c.int(3_000) : c.int(60)
            for _ in 0..<n { sb += word + (c.int(4) == 0 ? " " : "") }
            sb += "]"
        default:
            node(&c, &sb)
            sb += c.pick(spaces) + "&" + c.pick(spaces)
            node(&c, &sb)
            link(&c, &sb)
            node(&c, &sb)
        }
    }

    /// A `subgraph` block: a header, statements (nested blocks up to a small depth), and usually an
    /// `end`. Ids repeat the node ids so subgraph and node ids collide, and blocks list each other.
    private static func subgraph(_ c: inout ByteChoices, _ sb: inout String, _ depth: Int) {
        sb += c.pick(subgraphHeaders) + c.pick(separators)
        for _ in 0..<c.int(6) {
            switch c.int(6) {
            case 0: if depth < 3 { subgraph(&c, &sb, depth + 1) } else { node(&c, &sb) }
            case 1: sb += c.pick(directionStatements)
            case 2: node(&c, &sb)
            case 3: sb += c.pick(subgraphMembers)
            default: chain(&c, &sb)
            }
            sb += c.pick(separators)
        }
        sb += c.pick(subgraphEnds)
    }

    private static let deepCounts = [8, 33, 40, 66, 70]
    private static let deepInnermost = ["x\n", "x\nnote right of x : n\n", "x --> x\n", "[*] --> x\n", "state T {\n y\n}\nT --> T\n"]

    /// Deeply nested state diagrams, past the layout's nesting cap: composite states each used inside the
    /// one before (Mermaid nests a state where it is first used, so the chain has no bound in the
    /// source), or composites written inside each other, some with regions, with a note, a
    /// self-transition or a start innermost.
    /// A mindmap nested by indentation, one level a line (or a wide fan of one level), towards the node limits.
    private static func deepMindmap(_ c: inout ByteChoices, _ sb: inout String) {
        let n = c.pick(deepCounts)
        let wide = c.bool()
        for i in 0..<n {
            sb += String(repeating: " ", count: wide ? 2 : i + 1)
            if c.int(3) == 0 { sb += "n((" + String(i) + "))" } else { sb += "n" + String(i) }
            sb += "\n"
        }
    }

    private static func deepStates(_ c: inout ByteChoices, _ sb: inout String) {
        let n = c.pick(deepCounts)
        if c.bool() {
            for i in 0..<n {
                sb += "state C" + String(i) + " {\n a" + String(i) + " --> C" + String(i + 1) + "\n"
                if c.int(4) == 0 { sb += " --\n b" + String(i) + "\n" }
                sb += "}\n"
            }
            return
        }
        for i in 0..<n {
            sb += "state N" + String(i) + " {\n"
            if c.int(4) == 0 { sb += "r" + String(i) + "\n--\n" }
        }
        sb += c.pick(deepInnermost)
        for _ in 0..<n { sb += "}\n" }
    }

    private static func chain(_ c: inout ByteChoices, _ sb: inout String) {
        node(&c, &sb)
        for _ in 0..<(1 + c.int(4)) {
            link(&c, &sb)
            node(&c, &sb)
        }
    }

    /// Many numbered nodes or edges, to reach the node, edge and source-length limits.
    private static func repeated(_ c: inout ByteChoices, _ sb: inout String) {
        // Mostly small; one in eight reaches a limit, since those inputs are slow.
        let n = c.int(8) == 0 ? c.pick(bigRepeatCounts) : c.pick(smallRepeatCounts)
        // Deep or many subgraphs, to reach the nesting and count limits.
        switch c.int(6) {
        case 0:
            for i in 0..<n { sb += "subgraph s\(i)\n" }
            if c.bool() { for _ in 0..<n { sb += "end\n" } }
            return
        case 1:
            for i in 0..<n { sb += "subgraph s\(i);s\(i + 1);end\n" }
            return
        default:
            break
        }
        let edges = c.bool()
        let separator = c.pick(repeatSeparators)
        let link = c.pick(links)
        let step = 1 + c.int(3)
        for i in 0..<n {
            sb += "n\(i)"
            if edges { sb += link + "n\((i + step) % n)" }
            sb += separator
        }
    }

    private static func node(_ c: inout ByteChoices, _ sb: inout String) {
        sb += c.pick(ids)
        if c.bool() {
            let shape = c.pick(shapes)
            sb += shape.0 + label(&c) + shape.1
        }
        if c.int(4) == 0 { sb += c.pick(shapeData) }
    }

    private static func link(_ c: inout ByteChoices, _ sb: inout String) {
        sb += c.pick(spaces)
        switch c.int(5) {
        case 0: sb += c.pick(links) + "|" + text(&c) + "|"
        case 1:
            let inline = c.pick(inlineLinks)
            sb += inline.0 + " " + text(&c) + " " + inline.1
        default: sb += c.pick(links)
        }
        sb += c.pick(spaces)
    }

    private static func label(_ c: inout ByteChoices) -> String {
        switch c.int(5) {
        case 0: return "\"" + text(&c) + "\""
        case 1: return "\"`" + text(&c) + "`\""
        default: return text(&c)
        }
    }

    private static func text(_ c: inout ByteChoices) -> String {
        var sb = ""
        for _ in 0..<c.int(6) { sb += c.pick(textParts) }
        return sb
    }
}
