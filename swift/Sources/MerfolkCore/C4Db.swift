// The C4 diagram database: internal. Port changes line by line to C4Db.kt.
//
// Mermaid 12.2.0's c4Db.ts (diagrams/c4/, MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see
// THIRD_PARTY_NOTICES.md), function by function: each element, boundary and relationship is a
// record of keys set in the order the database sets them, an argument is a string or a `$key="value"`
// object, and elements, boundaries and relationships are found by JavaScript's `===` on their
// `alias`, `from` and `to`. The parser calls these in the order Mermaid's grammar reduces.

/// One element, boundary or relationship as the database builds it: keys and values, in the order set.
final class C4Rec {
    let range: SourceRange
    var names: [String] = []
    var values: [C4Value] = []

    init(_ range: SourceRange) {
        self.range = range
    }

    /// The value of `name`, or nil (JavaScript's undefined).
    func get(_ name: String) -> C4Value? {
        for k in names.indices where names[k].utf16.elementsEqual(name.utf16) { return values[k] }
        return nil
    }

    /// Sets `name`; nil removes it (an assignment of undefined, which the projection leaves out).
    func set(_ name: String, _ v: C4Value?) {
        for k in names.indices where names[k].utf16.elementsEqual(name.utf16) {
            if let v {
                values[k] = v
            } else {
                names.remove(at: k)
                values.remove(at: k)
            }
            return
        }
        guard let v else { return }
        names.append(name)
        values.append(v)
    }

    func fields() -> [C4Field] {
        var out: [C4Field] = []
        for k in names.indices { out.append(C4Field(names[k], values[k])) }
        return out
    }
}

final class C4Db {
    private let wrap: C4Value?
    private(set) var shapes: [C4Rec] = []
    private(set) var boundaries: [C4Rec] = []
    private(set) var rels: [C4Rec] = []
    private var stack: [C4Value] = []
    private var current = C4Value.str("global")
    private var parent = C4Value.str("")
    var title: String?
    var accDescr: String?
    var shapeInRow = 4.0
    var boundaryInRow = 2.0

    /// How deep the boundary being parsed is (the parser's count, for the nesting limit).
    private(set) var depth = 0

    init(_ wrap: C4Value?) {
        self.wrap = wrap
        // createGlobalBoundary: `tags` and `link` are null, which the projection leaves out.
        let g = C4Rec(SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1))
        g.set("alias", C4Value.str("global"))
        g.set("label", C4Value.text("global"))
        g.set("type", C4Value.text("global"))
        g.set("parentBoundary", C4Value.str(""))
        boundaries.append(g)
        stack.append(C4Value.str(""))
    }

    /// `{text: v}`: a string's text, or an object inside a text.
    private func wrapText(_ v: C4Value) -> C4Value {
        v.form == .object ? C4Value(.textObject, v.text, v.key, 0.0, v.serial) : C4Value.text(v.text)
    }

    private func find(_ list: [C4Rec], _ alias: C4Value) -> C4Rec? {
        for r in list where alias.same(r.get("alias")) { return r }
        return nil
    }

    private func textFieldValue(_ v: C4Value) -> C4Value {
        C4Db.textFields.contains(v.key) ? C4Value.text(v.text) : C4Value.str(v.text)
    }

    /// A positional text argument `v` of `rec`'s `field`: unset keeps the earlier (`??=` an empty text).
    private func textSlot(_ rec: C4Rec, _ field: String, _ v: C4Value?) {
        guard let v else {
            if rec.get(field) == nil { rec.set(field, C4Value.text("")) }
            return
        }
        if v.form == .object {
            rec.set(v.key, textFieldValue(v))
        } else {
            rec.set(field, C4Value.text(v.text))
        }
    }

    /// assignAttributes: each given argument under its own name, or an object under its key.
    private func assign(_ rec: C4Rec, _ names: [String], _ values: [C4Value?]) {
        for k in names.indices where k < values.count {
            guard let v = values[k] else { continue }
            if v.form == .object {
                rec.set(v.key, textFieldValue(v))
            } else {
                rec.set(names[k], v)
            }
        }
    }

    private func arg(_ args: [C4Value], _ i: Int) -> C4Value? { i < args.count ? args[i] : nil }

    /// The record the next shape with `alias` goes into: the one with that alias, else a new one.
    private func shapeFor(_ alias: C4Value, _ range: SourceRange) -> C4Rec {
        if let old = find(shapes, alias) { return old }
        let r = C4Rec(range)
        r.set("alias", alias)
        shapes.append(r)
        return r
    }

    private func boundaryFor(_ alias: C4Value, _ range: SourceRange) -> C4Rec {
        if let old = find(boundaries, alias) { return old }
        let r = C4Rec(range)
        r.set("alias", alias)
        boundaries.append(r)
        return r
    }

    /// Whether a shape with `alias` exists: the next add would update it rather than add one.
    func hasShape(_ alias: C4Value) -> Bool { find(shapes, alias) != nil }

    func hasBoundary(_ alias: C4Value) -> Bool { find(boundaries, alias) != nil }

    /// Whether a relationship from `from` to `to` exists.
    func hasRel(_ from: C4Value?, _ to: C4Value?) -> Bool { findRel(from, to) != nil }

    private func findRel(_ from: C4Value?, _ to: C4Value?) -> C4Rec? {
        guard let from, let to else { return nil }
        for r in rels where from.same(r.get("from")) && to.same(r.get("to")) { return r }
        return nil
    }

    /// addRel(type, from, to, label, techn, descr, sprite, tags, link).
    func addRel(_ type: String, _ args: [C4Value], _ range: SourceRange) {
        guard let from = arg(args, 0), let to = arg(args, 1), let label = arg(args, 2) else { return }
        let rel: C4Rec
        if let old = findRel(from, to) {
            rel = old
        } else {
            rel = C4Rec(range)
            rels.append(rel)
        }
        rel.set("type", C4Value.str(type))
        rel.set("from", from)
        rel.set("to", to)
        rel.set("label", wrapText(label))
        textSlot(rel, "techn", arg(args, 3))
        textSlot(rel, "descr", arg(args, 4))
        assign(rel, C4Db.attrs, [arg(args, 5), arg(args, 6), arg(args, 7)])
        rel.set("wrap", wrap)
    }

    /// addPersonOrSystem(typeC4Shape, alias, label, descr, sprite, tags, link).
    func addPersonOrSystem(_ kind: String, _ args: [C4Value], _ range: SourceRange) {
        guard let alias = arg(args, 0) else { return }
        let s = shapeFor(alias, range)
        let label = arg(args, 1)
        s.set("label", label.map { wrapText($0) } ?? C4Value.text(""))
        textSlot(s, "descr", arg(args, 2))
        assign(s, C4Db.attrs, [arg(args, 3), arg(args, 4), arg(args, 5)])
        s.set("typeC4Shape", C4Value.text(kind))
        s.set("parentBoundary", current)
        s.set("wrap", wrap)
    }

    /// addContainer and addComponent(typeC4Shape, alias, label, techn, descr, sprite, tags, link).
    func addContainer(_ kind: String, _ args: [C4Value], _ range: SourceRange) {
        guard let alias = arg(args, 0) else { return }
        let s = shapeFor(alias, range)
        let label = arg(args, 1)
        s.set("label", label.map { wrapText($0) } ?? C4Value.text(""))
        textSlot(s, "techn", arg(args, 2))
        textSlot(s, "descr", arg(args, 3))
        assign(s, C4Db.attrs, [arg(args, 4), arg(args, 5), arg(args, 6)])
        s.set("wrap", wrap)
        s.set("typeC4Shape", C4Value.text(kind))
        s.set("parentBoundary", current)
    }

    /// The `type` argument of a boundary: given, an object under its key, or `defaultType`.
    private func typeSlot(_ b: C4Rec, _ type: C4Value?, _ defaultType: String) {
        guard let type else {
            b.set("type", C4Value.text(defaultType))
            return
        }
        if type.form == .object {
            b.set(type.key, textFieldValue(type))
        } else {
            b.set("type", C4Value.text(type.text))
        }
    }

    /// addPersonOrSystemBoundary and addContainerBoundary(alias, label, type, tags, link), `defaultType` for no type.
    func addBoundary(_ defaultType: String, _ args: [C4Value], _ range: SourceRange) {
        guard let alias = arg(args, 0) else { return }
        let b = boundaryFor(alias, range)
        let label = arg(args, 1)
        b.set("label", label.map { wrapText($0) } ?? C4Value.text(""))
        typeSlot(b, arg(args, 2), defaultType)
        assign(b, C4Db.boundaryAttrs, [arg(args, 3), arg(args, 4)])
        b.set("parentBoundary", current)
        b.set("wrap", wrap)
        open(alias)
    }

    /// addDeploymentNode(nodeType, alias, label, type, descr, sprite, tags, link): its sprite is not kept.
    func addDeploymentNode(_ nodeType: String, _ args: [C4Value], _ range: SourceRange) {
        guard let alias = arg(args, 0) else { return }
        let b = boundaryFor(alias, range)
        let label = arg(args, 1)
        b.set("label", label.map { wrapText($0) } ?? C4Value.text(""))
        typeSlot(b, arg(args, 2), "node")
        textSlot(b, "descr", arg(args, 3))
        assign(b, C4Db.boundaryAttrs, [arg(args, 5), arg(args, 6)])
        b.set("nodeType", C4Value.str(nodeType))
        b.set("parentBoundary", current)
        b.set("wrap", wrap)
        open(alias)
    }

    private func open(_ alias: C4Value) {
        parent = current
        current = alias
        stack.append(parent)
        depth += 1
    }

    /// popBoundaryParseStack.
    func close() {
        current = parent
        _ = stack.popLast()
        parent = stack.popLast() ?? C4Value.str("")
        stack.append(parent)
        if depth > 0 { depth -= 1 }
    }

    /// updateElStyle(typeC4Shape, elementName, bgColor, fontColor, borderColor, shadowing, shape, sprite, techn, legendText, legendSprite).
    func updateElementStyle(_ args: [C4Value]) {
        guard let name = arg(args, 0), let old = find(shapes, name) ?? find(boundaries, name) else { return }
        for k in C4Db.styleAttrs.indices {
            guard let v = arg(args, k + 1) else { continue }
            if v.form == .object { old.set(v.key, C4Value.str(v.text)) } else { old.set(C4Db.styleAttrs[k], v) }
        }
    }

    /// updateRelStyle(typeC4Shape, from, to, textColor, lineColor, offsetX, offsetY).
    func updateRelStyle(_ args: [C4Value]) {
        guard let old = findRel(arg(args, 0), arg(args, 1)) else { return }
        for k in C4Db.relStyleAttrs.indices {
            guard let v = arg(args, k + 2) else { continue }
            let offset = k >= 2
            if v.form == .object {
                old.set(v.key, offset ? C4Value.number(JsNumber.parseInt(v.text)) : C4Value.str(v.text))
            } else {
                old.set(C4Db.relStyleAttrs[k], offset ? C4Value.number(JsNumber.parseInt(v.text)) : v)
            }
        }
    }

    /// updateLayoutConfig(typeC4Shape, c4ShapeInRow, c4BoundaryInRow): `parseInt` of each, kept when at least 1.
    func updateLayoutConfig(_ args: [C4Value]) {
        // parseInt(undefined) is NaN.
        let shapesInRow = arg(args, 0).map { JsNumber.parseInt($0.text) } ?? Double.nan
        let bounds = arg(args, 1).map { JsNumber.parseInt($0.text) } ?? Double.nan
        if shapesInRow >= 1.0 { shapeInRow = shapesInRow }
        if bounds >= 1.0 { boundaryInRow = bounds }
    }

    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private static let textFields: Set<String> = ["label", "descr", "techn", "type"]
    private static let attrs = ["sprite", "tags", "link"]
    private static let boundaryAttrs = ["tags", "link"]
    private static let styleAttrs = ["bgColor", "fontColor", "borderColor", "shadowing", "shape", "sprite", "techn", "legendText", "legendSprite"]
    private static let relStyleAttrs = ["textColor", "lineColor", "offsetX", "offsetY"]
}
