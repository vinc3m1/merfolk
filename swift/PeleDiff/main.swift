// The differential runner for the Pele port (native architecture doc, section 6.5): the Swift twin of
// tools/layout-bakeoff/run_pele.ts and of the Kotlin PeleDiff.kt. It reads the bake-off's graph JSON,
// builds CNode/CEdge exactly as that runner does, lays out with PeleLayout, and writes the same result
// JSON, so tools/layout-bakeoff/compare.mjs and metrics.ts read all three alike. Not a product: never
// built for apps that use the package.
//
// Usage (see tools/layout-bakeoff/README.md; build with -c release for timings):
//   swift run -c release MerfolkPeleDiff <outDir> <reps> <input.json or directory>...
// Each input runs reps + 1 times; the first is not timed. `ms` lists the timed runs.

#if os(macOS)
import Foundation
import MerfolkCore

let NODE_SEP = 50.0
let RANK_SEP = 50.0
let PAD = 20.0 // group padding on every side

// Optional fields, as run_pele.ts reads them (variants.mjs writes them): an edge
// [s, d, labelW, labelH, minlen]; a node's `dir`; the graph's `style`, "tracks" or "straight";
// and (components.mjs) the graph's `apart` and `wrap`, [width, gap], for wrapComponents.
struct Input {
    let name: String
    let dir: String
    let style: String?
    let w: [Double]
    let h: [Double]
    let parent: [Int]
    let group: [Bool]
    let nodeDir: [String?]
    let ends: [Int]
    let label: [Double]
    let minlen: [Int]
    let apart: Bool
    let wrap: [Double]?
}

struct BadInput: Error, CustomStringConvertible {
    let description: String
}

func num(_ v: Any?) throws -> Double {
    guard let n = v as? NSNumber else { throw BadInput(description: "expected a number") }
    return n.doubleValue
}

func read(_ path: String) throws -> Input {
    let data = try Data(contentsOf: URL(fileURLWithPath: path))
    guard let g = try JSONSerialization.jsonObject(with: data) as? [String: Any],
        let nodes = g["nodes"] as? [Any], let edges = g["edges"] as? [Any], let name = g["name"] as? String
    else { throw BadInput(description: "\(path): not a bake-off graph") }
    var w: [Double] = []
    var h: [Double] = []
    var parent: [Int] = []
    var group: [Bool] = []
    var nodeDir: [String?] = []
    for item in nodes {
        guard let n = item as? [String: Any] else { throw BadInput(description: "\(path): bad node") }
        w.append(try num(n["w"]))
        h.append(try num(n["h"]))
        parent.append(Int(try num(n["parent"])))
        group.append((n["group"] as? Bool) ?? false)
        nodeDir.append(n["dir"] as? String)
    }
    var ends: [Int] = []
    var label: [Double] = []
    var minlen: [Int] = []
    for item in edges {
        guard let e = item as? [Any], e.count >= 2 else { throw BadInput(description: "\(path): bad edge") }
        ends.append(Int(try num(e[0])))
        ends.append(Int(try num(e[1])))
        label.append(e.count > 2 ? try num(e[2]) : 0)
        label.append(e.count > 3 ? try num(e[3]) : 0)
        minlen.append(e.count > 4 ? Int(try num(e[4])) : 1)
    }
    return Input(
        name: name, dir: (g["dir"] as? String) ?? "TB", style: g["style"] as? String, w: w, h: h, parent: parent, group: group,
        nodeDir: nodeDir, ends: ends, label: label, minlen: minlen, apart: (g["apart"] as? Bool) ?? false,
        wrap: try (g["wrap"] as? [Any]).map { [try num($0[0]), try num($0[1])] })
}

func build(_ g: Input) -> ([CNode], [CEdge]) {
    let sideways = g.dir == "LR" || g.dir == "RL"
    var nodes: [CNode] = []
    for i in 0..<g.w.count {
        let c = cnode(g.w[i], g.h[i], g.parent[i])
        c.seq = Double(i)
        if let nd = g.nodeDir[i] { c.dir = direction(nd) }
        if g.group[i] {
            c.isGroup = true
            c.padX = PAD
            c.padTop = PAD
            c.padBottom = PAD
            c.span = Double.infinity
        } else {
            c.span = Js.max(0.0, (sideways ? g.h[i] : g.w[i]) - 24)
        }
        nodes.append(c)
    }
    var edges: [CEdge] = []
    for k in 0..<(g.ends.count / 2) {
        edges.append(CEdge(g.ends[2 * k], g.ends[2 * k + 1], g.minlen[k], g.label[2 * k], g.label[2 * k + 1]))
    }
    return (nodes, edges)
}

/// A number as JSON.parse reads it back to the same double: integers plainly, others in Swift's
/// shortest round-trip form; null if not finite.
func number(_ v: Double) -> String {
    if !v.isFinite { return "null" }
    if v == v.rounded(.toNearestOrEven) && abs(v) < 1e15 { return String(Int(v)) }
    return "\(v)"
}

func string(_ s: String) -> String {
    var out = "\""
    for c in s.unicodeScalars {
        switch c {
        case "\"": out += "\\\""
        case "\\": out += "\\\\"
        default:
            if c.value < 0x20 {
                let hex = String(c.value, radix: 16)
                out += "\\u" + String(repeating: "0", count: 4 - hex.count) + hex
            } else {
                out.unicodeScalars.append(c)
            }
        }
    }
    return out + "\""
}

/// The drawn curve as tools/layout-bakeoff/common.ts `flattenPath` samples it: the path's numbers as
/// the SVG holds them (`written`), each C and Q cut into 8 pieces. Pairs of x, y.
func drawn(_ path: EdgePath) -> [Double] {
    let pieces = 8
    var pts: [Double] = []
    var atX = 0.0
    var atY = 0.0
    var a = 0
    for op in path.ops {
        if op == PathOp.MOVE || op == PathOp.LINE {
            atX = written(path.args[a])
            atY = written(path.args[a + 1])
            pts.append(atX)
            pts.append(atY)
            a += 2
            continue
        }
        if op == PathOp.CUBIC {
            let x1 = written(path.args[a])
            let y1 = written(path.args[a + 1])
            let x2 = written(path.args[a + 2])
            let y2 = written(path.args[a + 3])
            let x = written(path.args[a + 4])
            let y = written(path.args[a + 5])
            for i in 1...pieces {
                let t = Double(i) / Double(pieces)
                let u = 1 - t
                pts.append(u * u * u * atX + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * x)
                pts.append(u * u * u * atY + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * y)
            }
            atX = x
            atY = y
            a += 6
        } else {
            let x1 = written(path.args[a])
            let y1 = written(path.args[a + 1])
            let x = written(path.args[a + 2])
            let y = written(path.args[a + 3])
            for i in 1...pieces {
                let t = Double(i) / Double(pieces)
                let u = 1 - t
                pts.append(u * u * atX + 2 * u * t * x1 + t * t * x)
                pts.append(u * u * atY + 2 * u * t * y1 + t * t * y)
            }
            atX = x
            atY = y
            a += 4
        }
    }
    return pts
}

/// The harness's options (common.ts `opts`, headRoom 7), with the graph's style.
func options(_ style: String?, _ apart: Bool = false) -> LayeredOptions {
    LayeredOptions(
        nodeSep: NODE_SEP, edgeSep: 16.0, rankSep: RANK_SEP, portSep: 20.0, tracks: style == "tracks", straight: style == "straight",
        apart: apart, headRoom: 7.0)
}

/// The curve run_pele.ts draws a style with.
/// What `run_pele.ts` draws for a route of fewer than two points, which `routePath` is not written
/// for: a self-loop's empty route gives "MNaN,NaN"; one point gives "M" at it, or NaN with `linear`
/// (its end direction is 0/0 there). Both flatten to a single point.
func shortDrawn(_ route: [Double], _ curve: String?) -> [Double] {
    route.count < 3 || curve == "linear" ? [Double.nan, Double.nan] : [written(route[0]), written(route[1])]
}

func curve(_ style: String?) -> String? { style == "tracks" ? "step" : style == "straight" ? "linear" : nil }

func run(_ file: String, _ outDir: String, _ reps: Int) throws {
    let g = try read(file)
    var out = "{\"engine\":\"pele-swift\",\"name\":" + string(g.name)
    var ms: [Double] = []
    var nodes: [CNode] = []
    var edges: [CEdge] = []
    var result: CompoundResult?
    var wrapped: CompoundResult?
    var error: String?
    var spent = 0.0
    let clock = ContinuousClock()
    for r in 0...reps {
        let built = build(g)
        let t0 = clock.now
        let outcome = PeleLayout.layout(built.0, built.1, direction(g.dir), options(g.style, g.apart), Control())
        var w: CompoundResult?
        if let wrap = g.wrap, outcome.result != nil { w = wrapComponents(built.0, built.1, wrap[0], wrap[1]) }
        let d = clock.now - t0
        let took = Double(d.components.seconds) * 1e3 + Double(d.components.attoseconds) / 1e15
        if r == 0 {
            nodes = built.0
            edges = built.1
            result = outcome.result
            wrapped = w
            error = outcome.error
        } else {
            ms.append(took)
        }
        spent += took
        if spent > 20000 && r >= 1 { break }
    }
    let ok = result != nil && error == nil
    out += ",\"ok\":\(ok),\"ms\":[" + ms.map(number).joined(separator: ",") + "]"
    if let res = result, ok {
        out += ",\"width\":" + number(res.width) + ",\"height\":" + number(res.height)
        if g.wrap != nil {
            if let wr = wrapped {
                out += ",\"wrapped\":[" + number(wr.width) + "," + number(wr.height) + "]"
            } else {
                out += ",\"wrapped\":null"
            }
        }
        out += ",\"nodes\":[" + nodes.map { "[\(number($0.x)),\(number($0.y)),\(number($0.w)),\(number($0.h))]" }.joined(separator: ",")
        out += "],\"edges\":["
        var parts: [String] = []
        for e in edges {
            let r = e.route
            var s = "{\"pts\":["
            var pts: [String] = []
            var k = 0
            while k + 1 < r.count {
                pts.append("[\(number(r[k])),\(number(r[k + 1]))]")
                k += 3
            }
            s += pts.joined(separator: ",") + "],\"drawn\":["
            // A self-loop has no route: Pele draws it with `loopPath`, which is not ported.
            let flat = r.count >= 6 ? drawn(routePath(r, curve(g.style), 0.0, 0.0)) : shortDrawn(r, curve(g.style))
            var dp: [String] = []
            for j in 0..<(flat.count / 2) { dp.append("[\(number(flat[2 * j])),\(number(flat[2 * j + 1]))]") }
            s += dp.joined(separator: ",") + "],\"route\":[" + r.map(number).joined(separator: ",") + "]"
            s += ",\"labelX\":" + number(e.labelX) + ",\"labelY\":" + number(e.labelY) + "}"
            parts.append(s)
        }
        out += parts.joined(separator: ",") + "]"
    } else {
        out += ",\"error\":" + string(error ?? "no result")
    }
    out += "}"
    try out.write(toFile: (outDir as NSString).appendingPathComponent(g.name + ".json"), atomically: true, encoding: .utf8)
}

let args = Array(CommandLine.arguments.dropFirst())
if args.count < 3 {
    FileHandle.standardError.write("usage: MerfolkPeleDiff <outDir> <reps> <input.json or directory>...\n".data(using: .utf8) ?? Data())
    exit(2)
}
let outDir = args[0]
let reps = Int(args[1]) ?? 0
try FileManager.default.createDirectory(atPath: outDir, withIntermediateDirectories: true)
var files: [String] = []
for a in args.dropFirst(2) {
    var isDir: ObjCBool = false
    if FileManager.default.fileExists(atPath: a, isDirectory: &isDir), isDir.boolValue {
        let names = try FileManager.default.contentsOfDirectory(atPath: a).filter { $0.hasSuffix(".json") }.sorted()
        files += names.map { (a as NSString).appendingPathComponent($0) }
    } else {
        files.append(a)
    }
}
for f in files { try run(f, outDir, reps) }
print("pele-swift: \(files.count) inputs written to \(outDir)")
#else
print("MerfolkPeleDiff runs on macOS only")
#endif
