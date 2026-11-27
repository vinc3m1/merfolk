// Reads a conformance `scene.json` (conformance/README.md, "layout.json and scene.json") back into a
// Scene, so the platform renderers can be tested on committed scenes without the parser and layout
// (docs/testing.md, "Golden images"). The inverse of the conformance runner's SceneJson writer:
// MerfolkCoreTests' SceneJsonReaderTests writes every scene it reads back and checks the bytes match.
// Port changes line by line to kotlin/merfolk-core/src/testFixtures/.../scenejson/SceneJsonReader.kt.
//
// What `scene.json` does not hold is left at its default: the scene's source `themeVariables`
// (already resolved into its palettes) and the planner's report beyond its adaptations and
// measurer fallback. A renderer reads neither.
import Foundation
@_spi(Preview) import MerfolkCore

/// A malformed `scene.json`: what was wrong and where (a JSON path such as `.ops[3].stroke`).
package struct SceneJsonError: Error, CustomStringConvertible {
    package let message: String
    package var description: String { message }
    init(_ message: String) { self.message = message }
}

package enum SceneJsonReader {
    /// The scene in `text`, the contents of a `scene.json`.
    package static func read(_ text: String) throws -> Scene {
        try scene(MiniJson.parse(text), "")
    }

    private static func scene(_ v: MiniJson.Value, _ at: String) throws -> Scene {
        let o = try obj(v, at)
        let palettes = try obj(o["palettes"], "\(at).palettes")
        let report = try obj(o["report"], "\(at).report")
        let accessibility = try o["accessibility"].map { try obj($0, "\(at).accessibility") }
        var stickyHeader: StickyHeader?
        if let s = o["stickyHeader"] {
            let s = try obj(s, "\(at).stickyHeader")
            stickyHeader = StickyHeader(
                try num(s["top"], "\(at).stickyHeader.top"), try num(s["bottom"], "\(at).stickyHeader.bottom"),
                try ops(s["ops"], "\(at).stickyHeader.ops")
            )
        }
        var stickyColumn: StickyColumn?
        if let s = o["stickyColumn"] {
            let s = try obj(s, "\(at).stickyColumn")
            stickyColumn = StickyColumn(
                try num(s["left"], "\(at).stickyColumn.left"), try num(s["right"], "\(at).stickyColumn.right"),
                try ops(s["ops"], "\(at).stickyColumn.ops"),
                corner: s["corner"] == nil ? [] : try ops(s["corner"], "\(at).stickyColumn.corner")
            )
        }
        return Scene(
            try num(o["width"], "\(at).width"),
            try num(o["height"], "\(at).height"),
            try palette(palettes["light"], "\(at).palettes.light"),
            try palette(palettes["dark"], "\(at).palettes.dark"),
            try ops(o["ops"], "\(at).ops"),
            try arr(o["elements"], "\(at).elements").enumerated().map { try element($1, "\(at).elements[\($0)]") },
            AdaptationReport(
                try arr(report["adaptations"], "\(at).report.adaptations").enumerated().map { try str($1, "\(at).report.adaptations[\($0)]") },
                try bool(report["measurerFallback"], "\(at).report.measurerFallback")
            ),
            accessibilityTitle: try accessibility.flatMap { try optStr($0["title"], "\(at).accessibility.title") },
            accessibilityDescription: try accessibility.flatMap { try optStr($0["description"], "\(at).accessibility.description") },
            stickyHeader: stickyHeader,
            stickyColumn: stickyColumn
        )
    }

    private static func palette(_ v: MiniJson.Value?, _ at: String) throws -> Palette {
        guard case .object(let pairs) = v else { throw SceneJsonError("\(at): expected an object, got \(MiniJson.describe(v))") }
        return Palette(try pairs.map { PaletteEntry($0.key, try rgba($0.value, "\(at).\($0.key)")) })
    }

    private static func rgba(_ v: MiniJson.Value?, _ at: String) throws -> Rgba {
        let s = try str(v, at)
        let u = Array(s.utf8)
        guard u.count == 9, u[0] == UInt8(ascii: "#") else { throw SceneJsonError("\(at): expected #rrggbbaa, got \"\(s)\"") }
        func channel(_ i: Int) throws -> Int {
            guard let n = Int(String(decoding: u[i..<(i + 2)], as: UTF8.self), radix: 16) else { throw SceneJsonError("\(at): bad hex \"\(s)\"") }
            return n
        }
        return Rgba(try channel(1), try channel(3), try channel(5), try channel(7))
    }

    private static func color(_ v: MiniJson.Value?, _ at: String) throws -> ColorRef? {
        if v == nil || v == .null { return nil }
        let o = try obj(v, at)
        if let t = o["token"] { return .token(try str(t, "\(at).token")) }
        if let l = o["literal"] { return .literal(try rgba(l, "\(at).literal")) }
        throw SceneJsonError("\(at): expected {\"token\"} or {\"literal\"}")
    }

    private static func required(_ c: ColorRef?, _ at: String) throws -> ColorRef {
        guard let c else { throw SceneJsonError("\(at): null") }
        return c
    }

    private static func stroke(_ v: MiniJson.Value?, _ at: String) throws -> Stroke? {
        if v == nil || v == .null { return nil }
        let o = try obj(v, at)
        var gradient: StrokeGradient?
        if let g = o["gradient"] {
            let g = try obj(g, "\(at).gradient")
            gradient = StrokeGradient(
                try num(g["x1"], "\(at).gradient.x1"), try num(g["y1"], "\(at).gradient.y1"),
                try num(g["x2"], "\(at).gradient.x2"), try num(g["y2"], "\(at).gradient.y2"),
                try required(try color(g["from"], "\(at).gradient.from"), "\(at).gradient.from"),
                try required(try color(g["to"], "\(at).gradient.to"), "\(at).gradient.to")
            )
        }
        return Stroke(
            try required(try color(o["color"], "\(at).color"), "\(at).color"),
            try num(o["width"], "\(at).width"),
            try arr(o["dash"], "\(at).dash").enumerated().map { try num($1, "\(at).dash[\($0)]") },
            gradient
        )
    }

    private static func ops(_ v: MiniJson.Value?, _ at: String) throws -> [DrawOp] {
        try arr(v, at).enumerated().map { try op($1, "\(at)[\($0)]") }
    }

    private static func op(_ v: MiniJson.Value, _ at: String) throws -> DrawOp {
        let o = try obj(v, at)
        let kind = try str(o["op"], "\(at).op")
        switch kind {
        case "group":
            return .group(DrawOp.Group(try str(o["element"], "\(at).element"), try ops(o["ops"], "\(at).ops")))
        case "path":
            return .path(
                DrawOp.Path(
                    try arr(o["commands"], "\(at).commands").enumerated().map { try command($1, "\(at).commands[\($0)]") },
                    try color(o["fill"], "\(at).fill"),
                    try stroke(o["stroke"], "\(at).stroke")
                )
            )
        case "rect":
            return .rect(
                DrawOp.Rect(
                    try num(o["x"], "\(at).x"), try num(o["y"], "\(at).y"), try num(o["width"], "\(at).width"),
                    try num(o["height"], "\(at).height"), try num(o["cornerRadius"], "\(at).cornerRadius"),
                    try color(o["fill"], "\(at).fill"), try stroke(o["stroke"], "\(at).stroke")
                )
            )
        case "ellipse":
            return .ellipse(
                DrawOp.Ellipse(
                    try num(o["centerX"], "\(at).centerX"), try num(o["centerY"], "\(at).centerY"),
                    try num(o["radiusX"], "\(at).radiusX"), try num(o["radiusY"], "\(at).radiusY"),
                    try color(o["fill"], "\(at).fill"), try stroke(o["stroke"], "\(at).stroke")
                )
            )
        case "text":
            return .text(try text(o, at))
        default:
            throw SceneJsonError("\(at).op: unknown op \"\(kind)\"")
        }
    }

    private static func text(_ o: [String: MiniJson.Value], _ at: String) throws -> DrawOp.Text {
        var direction = TextDirection.auto
        if let d = o["direction"] {
            switch try str(d, "\(at).direction") {
            case "ltr": direction = .ltr
            case "rtl": direction = .rtl
            case let other: throw SceneJsonError("\(at).direction: unknown direction \"\(other)\"")
            }
        }
        var rotation: TextRotation?
        if let r = o["rotation"] {
            let r = try obj(r, "\(at).rotation")
            rotation = TextRotation(try num(r["degrees"], "\(at).rotation.degrees"), try num(r["x"], "\(at).rotation.x"), try num(r["y"], "\(at).rotation.y"))
        }
        let lines = try arr(o["lines"], "\(at).lines").enumerated().map { i, l -> TextLine in
            let p = "\(at).lines[\(i)]"
            let line = try obj(l, p)
            return TextLine(
                try int(line["start"], "\(p).start"), try int(line["end"], "\(p).end"),
                try num(line["x"], "\(p).x"), try num(line["baseline"], "\(p).baseline"), try num(line["width"], "\(p).width"),
                try line["rtl"].map { try bool($0, "\(p).rtl") } ?? false,
                try line["hyphen"].map { try bool($0, "\(p).hyphen") } ?? false
            )
        }
        let spans = try o["spans"].map { s in try arr(s, "\(at).spans").enumerated().map { try span($1, "\(at).spans[\($0)]") } } ?? []
        return DrawOp.Text(
            try str(o["text"], "\(at).text"),
            try num(o["size"], "\(at).size"),
            try int(o["weight"], "\(at).weight"),
            try required(try color(o["color"], "\(at).color"), "\(at).color"),
            try box(o["box"], "\(at).box"),
            lines,
            spans,
            direction,
            rotation: rotation
        )
    }

    private static func span(_ v: MiniJson.Value, _ at: String) throws -> TextSpan {
        let o = try obj(v, at)
        let role: FontRole
        switch try str(o["role"], "\(at).role") {
        case "body": role = .body
        case "monospace": role = .monospace
        case let other: throw SceneJsonError("\(at).role: unknown role \"\(other)\"")
        }
        return TextSpan(
            try int(o["start"], "\(at).start"), try int(o["end"], "\(at).end"),
            TextStyle(weight: try int(o["weight"], "\(at).weight"), italic: try bool(o["italic"], "\(at).italic"), role: role)
        )
    }

    private static func command(_ v: MiniJson.Value, _ at: String) throws -> PathCommand {
        let o = try obj(v, at)
        switch try str(o["cmd"], "\(at).cmd") {
        case "M": return .moveTo(x: try num(o["x"], "\(at).x"), y: try num(o["y"], "\(at).y"))
        case "L": return .lineTo(x: try num(o["x"], "\(at).x"), y: try num(o["y"], "\(at).y"))
        case "C":
            return .cubicTo(
                x1: try num(o["x1"], "\(at).x1"), y1: try num(o["y1"], "\(at).y1"), x2: try num(o["x2"], "\(at).x2"),
                y2: try num(o["y2"], "\(at).y2"), x: try num(o["x"], "\(at).x"), y: try num(o["y"], "\(at).y")
            )
        case "Z": return .close
        case let other: throw SceneJsonError("\(at).cmd: unknown command \"\(other)\"")
        }
    }

    private static func element(_ v: MiniJson.Value, _ at: String) throws -> SceneElement {
        let o = try obj(v, at)
        let kind: ElementKind
        switch try str(o["kind"], "\(at).kind") {
        case "node": kind = .node
        case "edge": kind = .edge
        case "cluster": kind = .cluster
        case let other: throw SceneJsonError("\(at).kind: unknown kind \"\(other)\"")
        }
        var click: FlowClick?
        if let c = o["click"] {
            let c = try obj(c, "\(at).click")
            click = FlowClick(
                link: try optStr(c["link"], "\(at).click.link"),
                target: try optStr(c["target"], "\(at).click.target"),
                callback: try optStr(c["callback"], "\(at).click.callback"),
                callbackArgs: try c["callbackArgs"].map { a in
                    try arr(a, "\(at).click.callbackArgs").enumerated().map { try str($1, "\(at).click.callbackArgs[\($0)]") }
                } ?? []
            )
        }
        let labelBounds: Box? = o["labelBounds"] == nil || o["labelBounds"] == .null ? nil : try box(o["labelBounds"], "\(at).labelBounds")
        return SceneElement(
            try str(o["id"], "\(at).id"),
            kind,
            try box(o["bounds"], "\(at).bounds"),
            try hitShape(o["hitShape"], "\(at).hitShape"),
            labelBounds,
            try str(o["accessibilityLabel"], "\(at).accessibilityLabel"),
            try int(o["accessibilityOrder"], "\(at).accessibilityOrder"),
            try optStr(o["parent"], "\(at).parent"),
            try range(o["sourceRange"], "\(at).sourceRange"),
            click: click,
            tooltip: try optStr(o["tooltip"], "\(at).tooltip")
        )
    }

    private static func hitShape(_ v: MiniJson.Value?, _ at: String) throws -> HitShape {
        let o = try obj(v, at)
        switch try str(o["type"], "\(at).type") {
        case "roundedRect": return .roundedRect(HitShape.RoundedRect(try box(o["box"], "\(at).box"), try num(o["cornerRadius"], "\(at).cornerRadius")))
        case "ellipse":
            return .ellipse(
                HitShape.Ellipse(
                    try num(o["centerX"], "\(at).centerX"), try num(o["centerY"], "\(at).centerY"),
                    try num(o["radiusX"], "\(at).radiusX"), try num(o["radiusY"], "\(at).radiusY")
                )
            )
        case "polygon": return .polygon(HitShape.Polygon(try points(o["points"], "\(at).points")))
        case "polyline": return .polyline(HitShape.Polyline(try points(o["points"], "\(at).points"), try num(o["halfWidth"], "\(at).halfWidth")))
        case let other: throw SceneJsonError("\(at).type: unknown hit shape \"\(other)\"")
        }
    }

    private static func range(_ v: MiniJson.Value?, _ at: String) throws -> SourceRange {
        let o = try obj(v, at)
        return SourceRange(
            start: try int(o["start"], "\(at).start"), end: try int(o["end"], "\(at).end"),
            startLine: try int(o["startLine"], "\(at).startLine"), startColumn: try int(o["startColumn"], "\(at).startColumn"),
            endLine: try int(o["endLine"], "\(at).endLine"), endColumn: try int(o["endColumn"], "\(at).endColumn")
        )
    }

    private static func points(_ v: MiniJson.Value?, _ at: String) throws -> [Point] {
        try arr(v, at).enumerated().map { i, p in
            let o = try obj(p, "\(at)[\(i)]")
            return Point(try num(o["x"], "\(at)[\(i)].x"), try num(o["y"], "\(at)[\(i)].y"))
        }
    }

    private static func box(_ v: MiniJson.Value?, _ at: String) throws -> Box {
        let o = try obj(v, at)
        return Box(try num(o["x"], "\(at).x"), try num(o["y"], "\(at).y"), try num(o["width"], "\(at).width"), try num(o["height"], "\(at).height"))
    }

    private static func obj(_ v: MiniJson.Value?, _ at: String) throws -> [String: MiniJson.Value] {
        guard case .object(let pairs) = v else { throw SceneJsonError("\(at): expected an object, got \(MiniJson.describe(v))") }
        var out: [String: MiniJson.Value] = [:]
        for (k, value) in pairs { out[k] = value }
        return out
    }

    private static func arr(_ v: MiniJson.Value?, _ at: String) throws -> [MiniJson.Value] {
        guard case .array(let items) = v else { throw SceneJsonError("\(at): expected an array, got \(MiniJson.describe(v))") }
        return items
    }

    private static func str(_ v: MiniJson.Value?, _ at: String) throws -> String {
        guard case .string(let s) = v else { throw SceneJsonError("\(at): expected a string, got \(MiniJson.describe(v))") }
        return s
    }

    private static func optStr(_ v: MiniJson.Value?, _ at: String) throws -> String? {
        if v == nil || v == .null { return nil }
        return try str(v, at)
    }

    private static func bool(_ v: MiniJson.Value?, _ at: String) throws -> Bool {
        guard case .bool(let b) = v else { throw SceneJsonError("\(at): expected a boolean, got \(MiniJson.describe(v))") }
        return b
    }

    private static func num(_ v: MiniJson.Value?, _ at: String) throws -> Double {
        guard case .number(let token) = v, let d = Double(token) else { throw SceneJsonError("\(at): expected a number, got \(MiniJson.describe(v))") }
        return d
    }

    private static func int(_ v: MiniJson.Value?, _ at: String) throws -> Int {
        guard case .number(let token) = v else { throw SceneJsonError("\(at): expected an integer, got \(MiniJson.describe(v))") }
        guard let n = Int(token) else { throw SceneJsonError("\(at): expected an integer, got \(token)") }
        return n
    }
}

/// A minimal JSON reader: objects keep their key order, numbers keep the token as written (so an
/// integer and a decimal stay apart).
enum MiniJson {
    indirect enum Value: Equatable {
        case object([(key: String, value: Value)])
        case array([Value])
        case string(String)
        case number(String)
        case bool(Bool)
        case null

        static func == (a: Value, b: Value) -> Bool {
            switch (a, b) {
            case (.null, .null): true
            case (.bool(let x), .bool(let y)): x == y
            case (.number(let x), .number(let y)): x == y
            case (.string(let x), .string(let y)): x == y
            case (.array(let x), .array(let y)): x == y
            case (.object(let x), .object(let y)): x.count == y.count && zip(x, y).allSatisfy { $0.key == $1.key && $0.value == $1.value }
            default: false
            }
        }
    }

    static func describe(_ v: Value?) -> String {
        switch v {
        case nil, .null: "null"
        case .object: "an object"
        case .array: "an array"
        case .string(let s): "\"\(s)\""
        case .number(let t): t
        case .bool(let b): b ? "true" : "false"
        }
    }

    static func parse(_ text: String) throws -> Value {
        var p = Parser(Array(text.utf8))
        p.ws()
        let v = try p.value()
        p.ws()
        if p.i != p.s.count { throw p.error("trailing characters") }
        return v
    }

    private struct Parser {
        let s: [UInt8]
        var i = 0

        init(_ s: [UInt8]) { self.s = s }

        func error(_ message: String) -> SceneJsonError { SceneJsonError("JSON: \(message) at offset \(i)") }

        mutating func ws() {
            while i < s.count, s[i] == 0x20 || s[i] == 0x0A || s[i] == 0x0D || s[i] == 0x09 { i += 1 }
        }

        mutating func value() throws -> Value {
            guard i < s.count else { throw error("unexpected end") }
            switch s[i] {
            case UInt8(ascii: "{"): return try object()
            case UInt8(ascii: "["): return try array()
            case UInt8(ascii: "\""): return .string(try string())
            case UInt8(ascii: "t"): return try word("true", .bool(true))
            case UInt8(ascii: "f"): return try word("false", .bool(false))
            case UInt8(ascii: "n"): return try word("null", .null)
            default: return try number()
            }
        }

        private mutating func word(_ w: String, _ v: Value) throws -> Value {
            let bytes = Array(w.utf8)
            guard i + bytes.count <= s.count, Array(s[i..<(i + bytes.count)]) == bytes else { throw error("unexpected character") }
            i += bytes.count
            return v
        }

        private mutating func object() throws -> Value {
            var out: [(key: String, value: Value)] = []
            var seen = Set<String>()
            i += 1
            ws()
            if i < s.count, s[i] == UInt8(ascii: "}") {
                i += 1
                return .object(out)
            }
            while true {
                ws()
                guard i < s.count, s[i] == UInt8(ascii: "\"") else { throw error("expected a key") }
                let key = try string()
                ws()
                guard i < s.count, s[i] == UInt8(ascii: ":") else { throw error("expected ':'") }
                i += 1
                ws()
                guard seen.insert(key).inserted else { throw error("duplicate key \"\(key)\"") }
                out.append((key, try value()))
                ws()
                if i < s.count, s[i] == UInt8(ascii: ",") {
                    i += 1
                    continue
                }
                if i < s.count, s[i] == UInt8(ascii: "}") {
                    i += 1
                    return .object(out)
                }
                throw error("expected ',' or '}'")
            }
        }

        private mutating func array() throws -> Value {
            var out: [Value] = []
            i += 1
            ws()
            if i < s.count, s[i] == UInt8(ascii: "]") {
                i += 1
                return .array(out)
            }
            while true {
                ws()
                out.append(try value())
                ws()
                if i < s.count, s[i] == UInt8(ascii: ",") {
                    i += 1
                    continue
                }
                if i < s.count, s[i] == UInt8(ascii: "]") {
                    i += 1
                    return .array(out)
                }
                throw error("expected ',' or ']'")
            }
        }

        private mutating func hex4() throws -> UInt16 {
            guard i + 4 <= s.count, let n = UInt16(String(decoding: s[i..<(i + 4)], as: UTF8.self), radix: 16) else { throw error("bad \\u escape") }
            i += 4
            return n
        }

        private mutating func string() throws -> String {
            var units: [UInt16] = []
            var bytes: [UInt8] = []
            func flush() {
                if !bytes.isEmpty {
                    units.append(contentsOf: String(decoding: bytes, as: UTF8.self).utf16)
                    bytes.removeAll()
                }
            }
            i += 1
            while true {
                guard i < s.count else { throw error("unterminated string") }
                let c = s[i]
                i += 1
                switch c {
                case UInt8(ascii: "\""):
                    flush()
                    return String(decoding: units, as: UTF16.self)
                case UInt8(ascii: "\\"):
                    guard i < s.count else { throw error("unterminated escape") }
                    let e = s[i]
                    i += 1
                    flush()
                    switch e {
                    case UInt8(ascii: "\""): units.append(0x22)
                    case UInt8(ascii: "\\"): units.append(0x5C)
                    case UInt8(ascii: "/"): units.append(0x2F)
                    case UInt8(ascii: "b"): units.append(0x08)
                    case UInt8(ascii: "f"): units.append(0x0C)
                    case UInt8(ascii: "n"): units.append(0x0A)
                    case UInt8(ascii: "r"): units.append(0x0D)
                    case UInt8(ascii: "t"): units.append(0x09)
                    case UInt8(ascii: "u"): units.append(try hex4())
                    default: throw error("bad escape")
                    }
                default:
                    bytes.append(c)
                }
            }
        }

        private mutating func number() throws -> Value {
            let start = i
            while i < s.count {
                let c = s[i]
                let numeric = (c >= UInt8(ascii: "0") && c <= UInt8(ascii: "9")) || c == UInt8(ascii: ".") || c == UInt8(ascii: "e")
                    || c == UInt8(ascii: "E") || c == UInt8(ascii: "+") || c == UInt8(ascii: "-")
                if !numeric { break }
                i += 1
            }
            guard i > start else { throw error("unexpected character") }
            let token = String(decoding: s[start..<i], as: UTF8.self)
            guard Double(token) != nil else { throw error("bad number \(token)") }
            return .number(token)
        }
    }
}
