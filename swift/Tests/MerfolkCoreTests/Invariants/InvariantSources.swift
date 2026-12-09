import Foundation
import Testing

// Seeded random sources for the invariant tests, one generator per diagram family. Ported line by line
// from kotlin/merfolk-core/src/test/.../invariants/InvariantSources.kt: draws come from KotlinRandom
// (Kotlin's Random, FlowParserTests.swift), so both languages test the same sources, and
// InvariantSourcesTests pins every family's total length and hash in both.
//
// The generators write sources Mermaid accepts (no errors in the lenient parse), with each family's
// main features: shapes, labels long enough to wrap, nesting, every edge kind, the usual options.
// Only nextInt(n) is drawn, so the twins stay in step. Swift evaluates `a + b` left to right, as
// Kotlin evaluates a chain of appends, so each draw keeps its place.

/// A family's generator: its name, its seed and how many sources it writes (`count`, pinned by
/// InvariantSourcesTests; the `MERFOLK_INVARIANT_COUNT` environment variable asks for more or fewer).
struct InvariantFamily: Sendable, CustomStringConvertible, CustomTestStringConvertible {
    let name: String
    let seed: Int32
    let count: Int
    let generate: @Sendable (Gen) -> String

    /// The sources, in order: the first `n`, from the seed moved by `offset`.
    func sources(_ n: Int? = nil, offset: Int32 = InvariantSources.offset) -> [String] {
        let g = Gen(seed &+ offset)
        return (0..<(n ?? InvariantSources.count ?? count)).map { _ in generate(g) }
    }

    var description: String { name }
    var testDescription: String { name }
}

/// The random draws every generator makes, through one KotlinRandom.
final class Gen {
    private var random: KotlinRandom

    init(_ seed: Int32) { random = KotlinRandom(seed: seed) }

    /// 0 until `n`.
    func int(_ n: Int) -> Int { Int(random.nextInt(Int32(n))) }

    /// True one time in `n`.
    func chance(_ n: Int) -> Bool { random.nextInt(Int32(n)) == 0 }

    func pick<T>(_ list: [T]) -> T { list[Int(random.nextInt(Int32(list.count)))] }

    func word() -> String { pick(Gen.words) }

    /// One to three words, or one time in ten a long label that wraps.
    func label() -> String {
        let n = chance(10) ? 6 + int(5) : 1 + int(3)
        var sb = ""
        for i in 0..<n {
            if i > 0 { sb += " " }
            sb += word()
        }
        return sb
    }

    private static let words = [
        "alpha", "beta", "gamma", "delta", "epsilon", "zeta", "eta", "theta", "iota", "kappa", "lambda", "mu",
        "Order", "Customer", "Payment", "Shipping", "Login", "Cache", "Queue", "Report", "x", "a long-word",
    ]
}

enum InvariantSources {
    private static let dirs = ["TB", "BT", "LR", "RL"]

    /// What the `MERFOLK_INVARIANT_OFFSET` environment variable adds to every family's seed, 0 without it:
    /// the scheduled runs set the run number, so each run tests sources no run tested before. A failure
    /// prints the offset with the source.
    static let offset: Int32 = {
        guard let text = ProcessInfo.processInfo.environment["MERFOLK_INVARIANT_OFFSET"], let n = Int32(text) else { return 0 }
        return n
    }()

    /// How many sources each family writes when the `MERFOLK_INVARIANT_COUNT` environment variable sets it (the nightly run).
    static let count: Int? = {
        guard let text = ProcessInfo.processInfo.environment["MERFOLK_INVARIANT_COUNT"], let n = Int(text), n > 0 else { return nil }
        return n
    }()

    static let families: [InvariantFamily] = [
        InvariantFamily(name: "flowchart", seed: 20_261_201, count: 50, generate: flowchart),
        InvariantFamily(name: "sequence", seed: 20_261_202, count: 50, generate: sequence),
        InvariantFamily(name: "state", seed: 20_261_203, count: 50, generate: state),
        InvariantFamily(name: "class", seed: 20_261_204, count: 50, generate: classDiagram),
        InvariantFamily(name: "er", seed: 20_261_205, count: 50, generate: er),
        InvariantFamily(name: "pie", seed: 20_261_206, count: 50, generate: pie),
        InvariantFamily(name: "gantt", seed: 20_261_207, count: 50, generate: gantt),
        InvariantFamily(name: "mindmap", seed: 20_261_208, count: 50, generate: mindmap),
        InvariantFamily(name: "timeline", seed: 20_261_209, count: 50, generate: timeline),
        InvariantFamily(name: "gitGraph", seed: 20_261_210, count: 50, generate: gitGraph),
        InvariantFamily(name: "journey", seed: 20_261_211, count: 50, generate: journey),
        InvariantFamily(name: "quadrant", seed: 20_261_212, count: 50, generate: quadrant),
        InvariantFamily(name: "xychart", seed: 20_261_213, count: 50, generate: xyChart),
        InvariantFamily(name: "radar", seed: 20_261_214, count: 50, generate: radar),
        InvariantFamily(name: "sankey", seed: 20_261_215, count: 50, generate: sankey),
        InvariantFamily(name: "block", seed: 20_261_216, count: 50, generate: block),
        InvariantFamily(name: "packet", seed: 20_261_217, count: 50, generate: packet),
        InvariantFamily(name: "architecture", seed: 20_261_218, count: 50, generate: architecture),
        InvariantFamily(name: "kanban", seed: 20_261_219, count: 50, generate: kanban),
        InvariantFamily(name: "requirement", seed: 20_261_220, count: 50, generate: requirement),
        InvariantFamily(name: "c4", seed: 20_261_221, count: 50, generate: c4),
        InvariantFamily(name: "info", seed: 20_261_223, count: 50, generate: info),
        InvariantFamily(name: "ishikawa", seed: 20_261_223, count: 50, generate: ishikawa),
        InvariantFamily(name: "eventmodeling", seed: 20_261_223, count: 50, generate: eventModeling),
        InvariantFamily(name: "treemap", seed: 20_261_223, count: 50, generate: treemap),
    ]

    /// Generators the phone-fit invariants (PhoneFitInvariantsTests.swift) run beside `families`: shapes and
    /// grids that a family's own generator leaves out because as authored they draw as Mermaid does,
    /// overlaps and all, and only a phone's adaptation must keep them apart.
    static let phoneFitFamilies: [InvariantFamily] = [
        InvariantFamily(name: "block grids", seed: 20_261_222, count: 50, generate: blockGrid),
    ]

    static func family(_ name: String) -> InvariantFamily { families.first { $0.name == name }! }

    static func flowchart(_ g: Gen) -> String {
        let shapes = ["[", "]", "(", ")", "([", "])", "{", "}", "((", "))", "[[", "]]", "[(", ")]", "{{", "}}", ">", "]", "[/", "/]"]
        let links = ["-->", "---", "-.->", "==>", "--o", "--x", "<-->", "--->"]
        var sb = "flowchart " + g.pick(dirs) + "\n"
        let n = 1 + g.int(10)
        var open = 0
        var groups = 0
        for i in 0..<n {
            if g.chance(4) && open < 2 {
                sb += "  subgraph g\(groups) [" + g.label() + "]\n"
                groups += 1
                if g.chance(3) { sb += "  direction " + g.pick(dirs) + "\n" }
                open += 1
            }
            sb += "  n\(i)"
            if !g.chance(4) {
                let s = 2 * g.int(shapes.count / 2)
                sb += shapes[s] + g.label() + shapes[s + 1]
            }
            sb += "\n"
            if open > 0 && g.chance(3) {
                sb += "  end\n"
                open -= 1
            }
        }
        while open > 0 {
            sb += "  end\n"
            open -= 1
        }
        // Some edges break across lines (before the link, or after one with no label: Mermaid joins
        // the lines into one statement, which streaming sees as a boundary swallowed, and which first
        // mentions a node when an end is new); some end with `;` and run on; some sources use CRLF.
        var fresh = 0
        func end() -> String {
            if g.chance(8) {
                fresh += 1
                return "m\(fresh - 1)"
            }
            return flowEnd(g, n, groups)
        }
        let edges = g.int(2 * n + 1)
        for _ in 0..<edges {
            sb += "  " + end()
            let split = g.int(8)
            sb += (split == 0 ? "\n  " : " ") + g.pick(links)
            let labelled = g.chance(3)
            if labelled { sb += "|" + g.label() + "|" }
            sb += (split == 1 && !labelled ? "\n  " : " ") + end()
            sb += g.chance(5) ? "; " : "\n"
        }
        return crlf(g, sb)
    }

    /// `source` with CRLF line ends, one time in four.
    private static func crlf(_ g: Gen, _ source: String) -> String {
        guard g.chance(4) else { return source }
        var out = ""
        for ch in source.unicodeScalars { if ch == "\n" { out += "\r\n" } else { out.unicodeScalars.append(ch) } }
        return out
    }

    private static func flowEnd(_ g: Gen, _ n: Int, _ groups: Int) -> String {
        groups > 0 && g.chance(6) ? "g\(g.int(groups))" : "n\(g.int(n))"
    }

    static func sequence(_ g: Gen) -> String {
        let arrows = ["->>", "-->>", "->", "-->", "-x", "--x", "-)", "--)"]
        var sb = "sequenceDiagram\n"
        if g.chance(3) { sb += "  autonumber\n" }
        if g.chance(4) { sb += "  title " + g.label() + "\n" }
        let np = 2 + g.int(4)
        let boxed = g.chance(4)
        if boxed { sb += "  box " + g.pick(["Aqua", "LightBlue", "rgb(240, 240, 255)"]) + " " + g.word() + "\n" }
        for i in 0..<np {
            sb += "  " + g.pick(["participant", "actor"]) + " P\(i)"
            if g.chance(3) { sb += " as " + g.label() }
            sb += "\n"
            if boxed && i == 1 { sb += "  end\n" }
        }
        var active = [Int](repeating: 0, count: np)
        var open: [String] = []
        let steps = 1 + g.int(14)
        for _ in 0..<steps {
            let r = g.int(10)
            if r == 0 && open.count < 2 {
                let kind = g.pick(["loop", "alt", "opt", "par", "critical", "break", "rect"])
                if kind == "rect" { sb += "  rect rgb(200, 220, 255)\n" } else { sb += "  " + kind + " " + g.label() + "\n" }
                open.append(kind)
            } else if r == 1 && !open.isEmpty {
                let top = open[open.count - 1]
                if top == "alt" && g.chance(2) {
                    sb += "  else " + g.label() + "\n"
                } else if top == "par" && g.chance(2) {
                    sb += "  and " + g.label() + "\n"
                } else if top == "critical" && g.chance(2) {
                    sb += "  option " + g.label() + "\n"
                } else {
                    sb += "  end\n"
                    open.removeLast()
                }
            } else if r == 2 {
                let a = g.int(np)
                let pos = g.pick(["left of", "right of", "over"])
                if pos == "over" && g.chance(2) {
                    sb += "  Note over P\(a),P\(g.int(np)): " + g.label() + "\n"
                } else {
                    sb += "  Note " + pos + " P\(a): " + g.label() + "\n"
                }
            } else if r == 3 {
                let a = g.int(np)
                if active[a] > 0 && g.chance(2) {
                    sb += "  deactivate P\(a)\n"
                    active[a] -= 1
                } else {
                    sb += "  activate P\(a)\n"
                    active[a] += 1
                }
            } else {
                let a = g.int(np)
                let b = g.int(np)
                sb += "  P\(a)" + g.pick(arrows)
                if g.chance(4) {
                    sb += "+"
                    active[b] += 1
                } else if active[a] > 0 && g.chance(2) {
                    sb += "-"
                    active[a] -= 1
                }
                sb += "P\(b): " + g.label() + "\n"
            }
        }
        while !open.isEmpty {
            sb += "  end\n"
            open.removeLast()
        }
        return sb
    }

    static func state(_ g: Gen) -> String {
        var sb = "stateDiagram-v2\n"
        if g.chance(3) { sb += "  direction " + g.pick(dirs) + "\n" }
        let n = 2 + g.int(8)
        sb += "  [*] --> S0\n"
        let composite = g.chance(3)
        if composite {
            sb += "  state C0 {\n    [*] --> C0a\n    C0a --> C0b"
            if g.chance(2) { sb += " : " + g.label() }
            sb += "\n"
            if g.chance(3) { sb += "    --\n    [*] --> C0c\n" }
            sb += "  }\n"
        }
        if g.chance(3) {
            let kind = g.pick(["fork", "join"])
            sb += "  state F0 <<" + kind + ">>\n"
            sb += "  S\(g.int(n)) --> F0\n"
            sb += "  F0 --> S\(g.int(n))\n"
            sb += "  F0 --> S\(g.int(n))\n"
        }
        if g.chance(3) {
            sb += "  state Q0 <<choice>>\n"
            sb += "  S\(g.int(n)) --> Q0\n"
            sb += "  Q0 --> S\(g.int(n)) : " + g.word() + "\n"
            sb += "  Q0 --> S\(g.int(n)) : " + g.word() + "\n"
        }
        let edges = g.int(2 * n)
        for _ in 0..<edges {
            sb += "  S\(g.int(n)) --> S\(g.int(n))"
            if g.chance(2) { sb += " : " + g.label() }
            sb += "\n"
        }
        if composite && g.chance(2) { sb += "  S\(g.int(n)) --> C0\n" }
        if g.chance(3) { sb += "  S\(g.int(n)) --> [*]\n" }
        if g.chance(3) { sb += "  S\(g.int(n)) : " + g.label() + "\n" }
        if g.chance(4) { sb += "  note " + g.pick(["left of", "right of"]) + " S\(g.int(n)) : " + g.label() + "\n" }
        // State diagrams join no lines into one statement and take `;` as part of a name (as Mermaid),
        // so only the line ends vary.
        return crlf(g, sb)
    }

    static func classDiagram(_ g: Gen) -> String {
        let members = ["+int count", "-String name", "#List~int~ items", "+run()", "+get(int key) bool", "~helper()$", "+area()*"]
        let relations = ["<|--", "*--", "o--", "-->", "--", "..>", "..|>", ".."]
        var sb = "classDiagram\n"
        if g.chance(3) { sb += "  direction " + g.pick(dirs) + "\n" }
        let n = 2 + g.int(7)
        for i in 0..<n {
            if g.chance(2) {
                sb += "  class C\(i) {\n"
                let m = 1 + g.int(3)
                for _ in 0..<m { sb += "    " + g.pick(members) + "\n" }
                sb += "  }\n"
            } else if g.chance(3) {
                sb += "  class C\(i)\n"
            }
        }
        if g.chance(4) { sb += "  <<interface>> C\(g.int(n))\n" }
        if g.chance(4) { sb += "  namespace N0 {\n    class D0\n    class D1\n  }\n" }
        let rels = 1 + g.int(n + 1)
        for _ in 0..<rels {
            sb += "  C\(g.int(n)) "
            let card = g.chance(5)
            if card { sb += "\"1\" " }
            sb += g.pick(relations)
            if card { sb += " \"*\"" }
            sb += " C\(g.int(n))"
            if g.chance(3) { sb += " : " + g.label() }
            sb += "\n"
        }
        if g.chance(3) { sb += "  C\(g.int(n)) : +" + g.pick(["open", "close", "size"]) + "()\n" }
        if g.chance(4) { sb += "  note for C\(g.int(n)) \"" + g.label() + "\"\n" }
        if g.chance(6) { sb += "  note \"" + g.label() + "\"\n" }
        return sb
    }

    static func er(_ g: Gen) -> String {
        let left = ["||", "|o", "}|", "}o"]
        let right = ["||", "o|", "|{", "o{"]
        let keys = ["", "", "", " PK", " FK", " UK", " PK, FK"]
        var sb = "erDiagram\n"
        if g.chance(4) { sb += "  direction " + g.pick(dirs) + "\n" }
        let n = 2 + g.int(6)
        let rels = 1 + g.int(n + 1)
        for _ in 0..<rels {
            sb += "  E\(g.int(n)) " + g.pick(left) + g.pick(["--", ".."]) + g.pick(right)
            sb += " E\(g.int(n)) : "
            if g.chance(3) { sb += "\"" + g.label() + "\"" } else { sb += g.pick(["has", "places", "owns", "uses"]) }
            sb += "\n"
        }
        for i in 0..<n {
            if !g.chance(2) { continue }
            sb += "  E\(i) {\n"
            let m = 1 + g.int(4)
            for k in 0..<m {
                sb += "    " + g.pick(["string", "int", "float", "date"]) + " " + g.pick(["id", "name", "total", "createdAt", "code"]) + "\(k)"
                sb += g.pick(keys)
                if g.chance(4) { sb += " \"" + g.label() + "\"" }
                sb += "\n"
            }
            sb += "  }\n"
        }
        return sb
    }

    static func pie(_ g: Gen) -> String {
        var sb = "pie"
        if g.chance(3) { sb += " showData" }
        if g.chance(2) { sb += " title " + g.label() }
        sb += "\n"
        let k = 1 + g.int(8)
        for i in 0..<k {
            sb += "  \"" + g.label() + " \(i)\" : \(1 + g.int(500))"
            if g.chance(3) { sb += ".\(g.int(100))" }
            sb += "\n"
        }
        return sb
    }

    static func gantt(_ g: Gen) -> String {
        let tags = ["", "", "crit, ", "done, ", "active, ", "crit, done, "]
        var sb = "gantt\n  dateFormat YYYY-MM-DD\n"
        if g.chance(3) { sb += "  title " + g.label() + "\n" }
        if g.chance(3) { sb += "  axisFormat %m-%d\n" }
        if g.chance(4) { sb += "  excludes weekends\n" }
        let sections = 1 + g.int(3)
        var task = 0
        for _ in 0..<sections {
            sb += "  section " + g.label() + "\n"
            let tasks = 1 + g.int(4)
            for _ in 0..<tasks {
                let milestone = g.chance(8)
                sb += "    " + g.label() + " :" + g.pick(tags)
                if milestone { sb += "milestone, " }
                sb += "t\(task), "
                if task > 0 && g.chance(2) {
                    sb += "after t\(g.int(task))"
                } else {
                    let day = 1 + g.int(28)
                    sb += "2024-0\(1 + g.int(3))-" + (day < 10 ? "0" : "") + "\(day)"
                }
                sb += ", \(milestone ? 0 : 1 + g.int(10))d\n"
                task += 1
            }
        }
        return sb
    }

    static func mindmap(_ g: Gen) -> String {
        let shapes = ["[", "]", "(", ")", "((", "))", "))", "((", ")", "(", "{{", "}}"]
        var sb = "mindmap\n  root((" + g.label() + "))\n"
        let n = 1 + g.int(12)
        var depth = 0
        for i in 0..<n {
            depth = 1 + g.int(min(depth + 1, 4))
            for _ in 0...depth { sb += "  " }
            if g.chance(3) {
                sb += g.label()
            } else {
                let s = 2 * g.int(shapes.count / 2)
                sb += "m\(i)" + shapes[s] + g.label() + shapes[s + 1]
            }
            sb += "\n"
        }
        return sb
    }

    static func timeline(_ g: Gen) -> String {
        var sb = "timeline\n"
        if g.chance(2) { sb += "  title " + g.label() + "\n" }
        let periods = 1 + g.int(6)
        for _ in 0..<periods {
            if g.chance(3) { sb += "  section " + g.label() + "\n" }
            sb += "    " + (g.chance(2) ? "\(2000 + g.int(25))" : g.label())
            let events = g.int(3)
            for _ in 0..<events { sb += " : " + g.label() }
            sb += "\n"
            if g.chance(4) { sb += "         : " + g.label() + "\n" }
        }
        return sb
    }

    static func gitGraph(_ g: Gen) -> String {
        var sb = "gitGraph"
        if g.chance(2) { sb += " " + g.pick(["LR", "TB", "BT"]) + ":" }
        sb += "\n"
        var branches = ["main"]
        var heads = [-1]
        var current = 0
        var commits = 0
        func commit() {
            sb += "  commit"
            if g.chance(2) { sb += " id: \"c\(commits)\"" }
            if g.chance(5) { sb += " tag: \"v\(commits)\"" }
            if g.chance(5) { sb += " type: " + g.pick(["HIGHLIGHT", "REVERSE", "NORMAL"]) }
            sb += "\n"
            heads[current] = commits
            commits += 1
        }
        commit()
        let steps = 2 + g.int(14)
        for _ in 0..<steps {
            let r = g.int(5)
            if r == 0 && branches.count < 5 {
                let name = "b\(branches.count)"
                sb += "  branch " + name + "\n"
                branches.append(name)
                heads.append(heads[current])
                current = branches.count - 1
            } else if r == 1 && branches.count > 1 {
                var other = g.int(branches.count - 1)
                if other >= current { other += 1 }
                sb += "  checkout " + branches[other] + "\n"
                current = other
            } else if r == 2 {
                var candidates: [Int] = []
                for b in branches.indices where b != current && heads[b] >= 0 && heads[b] != heads[current] { candidates.append(b) }
                if candidates.isEmpty {
                    commit()
                } else {
                    sb += "  merge " + branches[g.pick(candidates)] + "\n"
                    heads[current] = commits
                    commits += 1
                }
            } else {
                commit()
            }
        }
        return sb
    }

    static func journey(_ g: Gen) -> String {
        let actors = ["Me", "Cat", "Dog", "Bob"]
        var sb = "journey\n"
        if g.chance(2) { sb += "  title " + g.label() + "\n" }
        let sections = 1 + g.int(3)
        for _ in 0..<sections {
            sb += "  section " + g.label() + "\n"
            let tasks = 1 + g.int(4)
            for _ in 0..<tasks {
                sb += "    " + g.label() + ": \(1 + g.int(5)): "
                let first = g.int(actors.count)
                let count = 1 + g.int(3)
                for a in 0..<count {
                    if a > 0 { sb += ", " }
                    sb += actors[(first + a) % actors.count]
                }
                sb += "\n"
            }
        }
        return sb
    }

    static func quadrant(_ g: Gen) -> String {
        var sb = "quadrantChart\n"
        if g.chance(2) { sb += "  title " + g.label() + "\n" }
        sb += "  x-axis " + g.word()
        if !g.chance(4) { sb += " --> " + g.word() }
        sb += "\n"
        sb += "  y-axis " + g.word()
        if !g.chance(4) { sb += " --> " + g.word() }
        sb += "\n"
        for q in 1...4 where !g.chance(3) { sb += "  quadrant-\(q) " + g.label() + "\n" }
        let points = g.int(9)
        for i in 0..<points {
            sb += "  P\(i): [" + unit(g) + ", " + unit(g) + "]\n"
        }
        return sb
    }

    /// A number from 0.00 to 0.99, two decimals.
    private static func unit(_ g: Gen) -> String {
        let v = g.int(100)
        return "0." + (v < 10 ? "0" : "") + "\(v)"
    }

    static func xyChart(_ g: Gen) -> String {
        var sb = "xychart-beta"
        if g.chance(4) { sb += " horizontal" }
        sb += "\n"
        if g.chance(2) { sb += "  title \"" + g.label() + "\"\n" }
        let n = 2 + g.int(8)
        sb += "  x-axis ["
        for i in 0..<n {
            if i > 0 { sb += ", " }
            sb += "c\(i)"
        }
        sb += "]\n"
        if g.chance(2) { sb += "  y-axis \"" + g.word() + "\" 0 --> 1000\n" }
        let series = 1 + g.int(3)
        for _ in 0..<series {
            sb += "  " + g.pick(["bar", "line"])
            if g.chance(3) { sb += " \"" + g.word() + "\"" }
            sb += " ["
            for i in 0..<n {
                if i > 0 { sb += ", " }
                sb += "\(g.int(1000))"
            }
            sb += "]\n"
        }
        return sb
    }

    static func radar(_ g: Gen) -> String {
        var sb = "radar-beta\n"
        if g.chance(2) { sb += "  title " + g.label() + "\n" }
        let axes = 3 + g.int(5)
        sb += "  axis "
        for i in 0..<axes {
            if i > 0 { sb += ", " }
            sb += "a\(i)[\"" + g.word() + "\"]"
        }
        sb += "\n"
        let curves = 1 + g.int(3)
        for k in 0..<curves {
            sb += "  curve c\(k)[\"" + g.word() + "\"]{"
            for i in 0..<axes {
                if i > 0 { sb += ", " }
                sb += "\(g.int(100))"
            }
            sb += "}\n"
        }
        if g.chance(2) { sb += "  max 100\n" }
        if g.chance(3) { sb += "  min 0\n" }
        if g.chance(3) { sb += "  graticule " + g.pick(["circle", "polygon"]) + "\n" }
        return sb
    }

    static func sankey(_ g: Gen) -> String {
        var sb = g.chance(2) ? "sankey-beta\n" : "sankey\n"
        let n = 2 + g.int(7)
        var links = 0
        for i in 0..<n {
            for j in (i + 1)..<n {
                if !g.chance(3) { continue }
                sb += "N\(i),N\(j),\(1 + g.int(50))\n"
                links += 1
            }
        }
        if links == 0 { sb += "N0,N1,5\n" }
        return sb
    }

    static func block(_ g: Gen) -> String {
        let shapes = ["[\"", "\"]", "(\"", "\")", "((\"", "\"))", "{\"", "\"}", "{{\"", "\"}}", "([\"", "\"])"]
        var sb = "block-beta\n"
        if g.chance(2) { sb += "  columns \(1 + g.int(4))\n" }
        let n = 1 + g.int(8)
        var ids: [String] = []
        for i in 0..<n {
            if g.chance(7) {
                sb += "  space\n"
            } else if g.chance(6) {
                sb += "  block:g\(i)\n"
                if g.chance(2) { sb += "    columns 2\n" }
                let inner = 1 + g.int(3)
                for k in 0..<inner {
                    let id = "g\(i)x\(k)"
                    sb += "    " + id + "[\"" + g.label() + "\"]\n"
                    ids.append(id)
                }
                sb += "  end\n"
            } else {
                let id = "b\(i)"
                sb += "  " + id
                if !g.chance(4) {
                    let s = 2 * g.int(shapes.count / 2)
                    sb += shapes[s] + g.label() + shapes[s + 1]
                }
                if g.chance(4) { sb += ":\(1 + g.int(2))" }
                sb += "\n"
                ids.append(id)
            }
        }
        if ids.count > 1 {
            let edges = g.int(4)
            for _ in 0..<edges {
                sb += "  " + g.pick(ids)
                if g.chance(3) { sb += " -- \"" + g.word() + "\" -->" } else { sb += " " + g.pick(["-->", "---", "==>", "-.->"]) }
                sb += " " + g.pick(ids) + "\n"
            }
        }
        return sb
    }

    /// Block diagrams as grids to reflow for a phone: every shape, spans, spaces, groups in groups, block
    /// arrows, several blocks on a line, and a class list written with a space (`class a, b foo`), which
    /// puts a new block in the database for the id after the space, so a drawn block takes another's id.
    static func blockGrid(_ g: Gen) -> String {
        let shapes = [
            "[\"", "\"]", "(\"", "\")", "((\"", "\"))", "{\"", "\"}", "{{\"", "\"}}", "([\"", "\"])", "[[\"", "\"]]",
            "[(\"", "\")]", "(((\"", "\")))", "[/\"", "\"/]", "[\\\"", "\"\\]", "[/\"", "\"\\]", "[\\\"", "\"/]", ">\"", "\"]",
        ]
        var sb = "block-beta\n"
        sb += "  columns " + (g.chance(5) ? "auto" : "\(1 + g.int(6))") + "\n"
        var ids: [String] = []
        var next = 0
        func items(_ indent: String, _ depth: Int, _ n: Int) {
            var onLine = false
            for _ in 0..<n {
                let k = g.int(10)
                if k == 0 && depth < 2 {
                    if onLine { sb += "\n" }
                    onLine = false
                    sb += indent + "block:g\(next)"
                    next += 1
                    if g.chance(2) { sb += ":\(1 + g.int(4))" }
                    sb += "\n"
                    if g.chance(2) { sb += indent + "  columns \(1 + g.int(4))\n" }
                    items(indent + "  ", depth + 1, 1 + g.int(4))
                    sb += indent + "end\n"
                    continue
                }
                sb += onLine ? " " : indent
                if k == 1 {
                    sb += "space"
                    if g.chance(2) { sb += ":\(1 + g.int(3))" }
                } else {
                    let id = "b\(next)"
                    next += 1
                    ids.append(id)
                    sb += id
                    if k == 2 {
                        sb += "<[\"" + g.label() + "\"]>(" + g.pick(["right", "left", "up", "down", "x", "y"]) + ")"
                    } else if !g.chance(5) {
                        let s = 2 * g.int(shapes.count / 2)
                        sb += shapes[s] + g.label() + shapes[s + 1]
                    }
                    if g.chance(3) { sb += ":\(1 + g.int(6))" }
                }
                onLine = !g.chance(2)
                if !onLine { sb += "\n" }
            }
            if onLine { sb += "\n" }
        }
        items("  ", 0, 2 + g.int(9))
        if ids.count > 1 {
            for _ in 0..<g.int(3) { sb += "  " + g.pick(ids) + " --> " + g.pick(ids) + "\n" }
            if g.chance(2) {
                sb += "  classDef foo fill:#f96\n"
                sb += "  class " + g.pick(ids) + (g.chance(2) ? ", " : ",") + g.pick(ids) + " foo\n"
            }
        }
        return sb
    }

    static func packet(_ g: Gen) -> String {
        var sb = g.chance(2) ? "packet-beta\n" : "packet\n"
        if g.chance(3) { sb += "  title " + g.label() + "\n" }
        let n = 1 + g.int(8)
        var bits = 0
        for _ in 0..<n {
            let size = g.chance(3) ? 1 + g.int(32) : 1 + g.int(16)
            sb += "  \(bits)"
            if size > 1 { sb += "-\(bits + size - 1)" }
            sb += ": \"" + g.label() + "\"\n"
            bits += size
        }
        return sb
    }

    static func info(_ g: Gen) -> String {
        var sb = ""
        if g.chance(3) { sb += "\n" }
        sb += "info"
        if g.chance(2) { sb += g.chance(2) ? " showInfo" : "\nshowInfo" }
        sb += "\n"
        if g.chance(2) { sb += "  title " + g.label() + "\n" }
        if g.chance(3) { sb += "  accTitle: " + g.label() + "\n" }
        if g.chance(3) { sb += "  accDescr: " + g.label() + "\n" }
        return sb
    }

    static func architecture(_ g: Gen) -> String {
        let icons = ["cloud", "server", "database", "disk", "internet"]
        let sides = ["L", "R", "T", "B"]
        var sb = "architecture-beta\n"
        let groups = g.int(3)
        for k in 0..<groups {
            sb += "  group g\(k)(" + g.pick(icons) + ")[" + g.label() + "]"
            if k > 0 && g.chance(2) { sb += " in g\(g.int(k))" }
            sb += "\n"
        }
        let n = 1 + g.int(6)
        for i in 0..<n {
            sb += "  service s\(i)(" + g.pick(icons) + ")[" + g.label() + "]"
            if groups > 0 && g.chance(2) { sb += " in g\(g.int(groups))" }
            sb += "\n"
        }
        if n > 1 {
            let edges = g.int(n + 1)
            for _ in 0..<edges {
                let a = g.int(n)
                var b = g.int(n - 1)
                if b >= a { b += 1 }
                sb += "  s\(a):" + g.pick(sides) + " " + g.pick(["--", "-->", "<--", "<-->"])
                sb += " " + g.pick(sides) + ":s\(b)\n"
            }
        }
        return sb
    }

    static func kanban(_ g: Gen) -> String {
        var sb = "kanban\n"
        let columns = 1 + g.int(4)
        var card = 0
        for c in 0..<columns {
            sb += "  col\(c)[" + g.label() + "]\n"
            let cards = g.int(5)
            for _ in 0..<cards {
                sb += "    k\(card)[" + g.label() + "]"
                card += 1
                if g.chance(4) {
                    sb += "@{ priority: '" + g.pick(["High", "Low", "Very High", "Very Low"]) + "', assigned: '" + g.word() + "' }"
                }
                sb += "\n"
            }
        }
        return sb
    }

    static func requirement(_ g: Gen) -> String {
        let kinds = ["requirement", "functionalRequirement", "performanceRequirement", "interfaceRequirement", "physicalRequirement", "designConstraint"]
        let relations = ["contains", "copies", "derives", "satisfies", "verifies", "refines", "traces"]
        var sb = "requirementDiagram\n"
        if g.chance(3) { sb += "  direction " + g.pick(dirs) + "\n" }
        var names: [String] = []
        let reqs = 1 + g.int(3)
        for i in 0..<reqs {
            sb += "  " + g.pick(kinds) + " r\(i) {\n"
            sb += "    id: \(i + 1)\n"
            sb += "    text: " + g.label() + "\n"
            sb += "    risk: " + g.pick(["low", "medium", "high"]) + "\n"
            sb += "    verifymethod: " + g.pick(["analysis", "inspection", "test", "demonstration"]) + "\n"
            sb += "  }\n"
            names.append("r\(i)")
        }
        let elements = g.int(3)
        for i in 0..<elements {
            sb += "  element e\(i) {\n    type: " + g.word() + "\n"
            if g.chance(2) { sb += "    docRef: " + g.word() + "/" + g.word() + "\n" }
            sb += "  }\n"
            names.append("e\(i)")
        }
        let rels = g.int(4)
        for _ in 0..<rels {
            sb += "  " + g.pick(names) + " - " + g.pick(relations) + " -> " + g.pick(names) + "\n"
        }
        return sb
    }

    static func ishikawa(_ g: Gen) -> String {
        var sb = g.pick(["ishikawa", "ishikawa-beta"]) + "\n"
        sb += "  " + g.label() + "\n"
        let causes = g.int(7)
        for _ in 0..<causes {
            sb += "  " + g.label() + "\n"
            // Descendants: each one deeper than the one before it, or back up to any level above.
            var depth = 1
            let n = g.int(6)
            for _ in 0..<n {
                depth = g.chance(2) ? depth + 1 : 2 + g.int(depth)
                for _ in 0..<depth { sb += "  " }
                sb += g.label() + "\n"
            }
        }
        return sb
    }

    static func eventModeling(_ g: Gen) -> String {
        let types = ["ui", "pcr", "processor", "rmo", "readmodel", "cmd", "command", "evt", "event"]
        let names = ["AddItem", "ItemAdded", "CartScreen", "Checkout", "OrderPlaced", "Inventory", "PaymentTaken", "AFrameWithAVeryLongNameThatWraps"]
        let spaces = ["Cart", "Inventory", "Billing"]
        var sb = "eventmodeling\n"
        let frames = 1 + g.int(9)
        var data: [String] = []
        for i in 0..<frames {
            sb += "  " + (i > 0 && g.chance(6) ? "rf 0" : "tf 0") + String(i + 1) + " " + g.pick(types) + " "
            if g.chance(5) { sb += g.pick(spaces) + "." }
            sb += g.pick(names)
            if i > 0 && g.chance(3) { sb += " ->> 0" + String(1 + g.int(i)) }
            switch g.int(5) {
            case 0: sb += " { " + g.label() + " }"
            case 1:
                data.append("D\(i)")
                sb += " [[D" + String(i) + "]]"
            default: break
            }
            sb += "\n"
        }
        for d in data {
            sb += "data " + d + " {\n"
            let lines = 1 + g.int(3)
            for _ in 0..<lines { sb += "  " + g.word() + ": " + g.label() + "\n" }
            sb += "}\n"
        }
        return sb
    }

    static func c4(_ g: Gen) -> String {
        let kinds = ["Person", "Person_Ext", "System", "System_Ext", "SystemDb", "Container", "ContainerDb", "Component"]
        let boundaries = ["Boundary", "System_Boundary", "Enterprise_Boundary", "Container_Boundary"]
        let rels = ["Rel", "BiRel", "Rel_U", "Rel_D", "Rel_L", "Rel_R", "Rel_Back"]
        var sb = g.pick(["C4Context", "C4Container", "C4Component"]) + "\n"
        if g.chance(2) { sb += "  title " + g.label() + "\n" }
        let n = 1 + g.int(6)
        var open = 0
        var b = 0
        for i in 0..<n {
            if g.chance(4) && open < 2 {
                sb += "  " + g.pick(boundaries) + "(b\(b), \"" + g.label() + "\") {\n"
                b += 1
                open += 1
            }
            sb += "  " + g.pick(kinds) + "(e\(i), \"" + g.label() + "\""
            if g.chance(2) { sb += ", \"" + g.label() + "\"" }
            sb += ")\n"
            if open > 0 && g.chance(3) {
                sb += "  }\n"
                open -= 1
            }
        }
        while open > 0 {
            sb += "  }\n"
            open -= 1
        }
        let links = g.int(n + 1)
        for _ in 0..<links {
            sb += "  " + g.pick(rels) + "(e\(g.int(n)), e\(g.int(n)), \"" + g.label() + "\")\n"
        }
        return sb
    }

    static func treemap(_ g: Gen) -> String {
        var sb = g.chance(2) ? "treemap-beta\n" : "treemap\n"
        if g.chance(3) { sb += "title " + g.label() + "\n" }
        let classed = g.chance(3)
        if classed { sb += "classDef hot fill:#f96,color:#000\n" }
        let n = 1 + g.int(14)
        // The level of the last section, which the next item may go inside.
        var open = -1
        for _ in 0..<n {
            let level = g.int(open + 2)
            for _ in 0..<level { sb += "  " }
            sb += "\"" + g.label() + "\""
            if g.chance(3) {
                open = level
            } else {
                open = level - 1
                sb += (g.chance(4) ? ", " : ": ") + String(1 + g.int(500))
                if g.chance(4) { sb += "." + String(g.int(100)) }
            }
            if classed && g.chance(4) { sb += ":::hot" }
            sb += "\n"
        }
        return sb
    }
}
