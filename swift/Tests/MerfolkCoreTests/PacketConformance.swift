@_spi(Preview) @testable import MerfolkCore

// The packet diagram family's conformance hooks (see FamilyConformance.swift): its `model.json` model,
// its element ids, and the comparison with Mermaid's PacketDB as tools/oracle/families.mjs records it
// (the rows of pieces, the settings the renderer reads, the title and the accessibility texts). Port
// changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/packet/PacketConformance.kt.

enum PacketConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { PacketFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .packet(let m) = model else { return .null }
            typealias X = Conformance
            var members: [String: JsonValue] = [:]
            members["type"] = .string("packet")
            if let v = m.title { members["title"] = .string(v) }
            members["fields"] = .array(
                m.fields.map { f in
                    .object([
                        "elementId": .string(f.elementId),
                        "start": X.number(f.start),
                        "end": X.number(f.end),
                        "label": .string(f.label),
                        "range": Fixtures.rangeJson(f.range),
                    ])
                }
            )
            members["rows"] = .array(
                m.rows.map { row in
                    .array(
                        row.map { b in
                            .object(["start": X.number(b.start), "end": X.number(b.end), "bits": X.number(b.bits), "field": .number(String(b.field))])
                        }
                    )
                }
            )
            if m.bitsPerRow != 32 { members["bitsPerRow"] = .number(String(m.bitsPerRow)) }
            if m.bitWidth != 32.0 { members["bitWidth"] = X.number(m.bitWidth) }
            if m.rowHeight != 32.0 { members["rowHeight"] = X.number(m.rowHeight) }
            if m.paddingX != 5.0 { members["paddingX"] = X.number(m.paddingX) }
            if m.paddingY != 5.0 { members["paddingY"] = X.number(m.paddingY) }
            if !m.showBits { members["showBits"] = .bool(false) }
            if m.descending { members["bitOrder"] = .string("descending") }
            if let v = m.accTitle { members["accTitle"] = .string(v) }
            if let v = m.accDescr { members["accDescr"] = .string(v) }
            if let v = m.frontmatterTitle { members["frontmatterTitle"] = .string(v) }
            X.themeVariables(m.themeVariables, &members)
            return .object(members)
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .packet(let m) = model else { return [] }
            return PacketFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .packet(let m) = model else {
                c.bug("strict mode has no packet model")
                return
            }
            typealias X = Conformance
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            X.compare("title", X.optional(db, "title"), m.title, &c)
            X.compare("accTitle", X.optional(db, "accTitle"), m.accTitle, &c)
            X.compare("accDescr", X.optional(db, "accDescr"), m.accDescr, &c)
            let words = X.array(db, "words")
            if words.count != m.rows.count { c.bug("words: Mermaid has \(words.count), merfolk \(m.rows.count)") }
            for r in 0..<min(words.count, m.rows.count) {
                guard case .array(let word) = words[r] else { continue }
                let row = m.rows[r]
                if word.count != row.count { c.bug("word \(r): Mermaid has \(word.count) blocks, merfolk \(row.count)") }
                for k in 0..<min(word.count, row.count) {
                    guard case .object(let d) = word[k] else { continue }
                    let b = row[k]
                    let at = "word \(r) block \(k)"
                    X.compare("\(at) start", X.numberText(d, "start"), JsNumber.string(b.start), &c)
                    X.compare("\(at) end", X.numberText(d, "end"), JsNumber.string(b.end), &c)
                    X.compare("\(at) bits", X.numberText(d, "bits"), JsNumber.string(b.bits), &c)
                    X.compare("\(at) label", X.text(d, "label"), b.label, &c)
                }
            }
            var config: [String: JsonValue] = [:]
            if case .object(let o) = db["config"] { config = o }
            var showBits = false
            if case .bool(let b) = config["showBits"] { showBits = b }
            if showBits != m.showBits { c.bug("config showBits: Mermaid \(showBits), merfolk \(m.showBits)") }
            X.compare("config bitsPerRow", X.numberText(config, "bitsPerRow"), String(m.bitsPerRow), &c)
            X.compare("config bitWidth", X.numberText(config, "bitWidth"), JsNumber.string(m.bitWidth), &c)
            X.compare("config rowHeight", X.numberText(config, "rowHeight"), JsNumber.string(m.rowHeight), &c)
            X.compare("config paddingX", X.numberText(config, "paddingX"), JsNumber.string(m.paddingX), &c)
            let paddingY = m.paddingY + (m.showBits ? 10.0 : 0.0)
            X.compare("config paddingY", X.numberText(config, "paddingY"), JsNumber.string(paddingY), &c)
            X.compare("config bitOrder", X.text(config, "bitOrder"), m.descending ? "descending" : "ascending", &c)
        }

        private let topKeys: Set<String> = ["accDescr", "accTitle", "config", "diagramType", "title", "words"]
    }
}
