import Foundation
@_spi(Preview) @testable import MerfolkCore

// The event modeling family's conformance hooks (see FamilyConformance.swift): its `model.json` model, its
// element ids, and the comparison with Mermaid's database as tools/oracle/families.mjs records it: the
// Langium tree's statements, then what getState() makes of them that no text measurement decides (the
// swimlanes, each frame's lane, the relations) and the padding. Port changes line by line to
// kotlin/merfolk-core/src/test/.../conformance/families/eventmodeling/EventModelingConformance.kt.

enum EventModelingConformance {
    static let hooks = Hooks()

    struct Hooks: FamilyConformance {
        var family: any DiagramFamily.Type { EventModelingFamily.self }

        func modelJson(_ model: DiagramModel) -> JsonValue {
            guard case .eventModeling(let m) = model else { return .null }
            var members: [String: JsonValue] = [:]
            members["type"] = .string("eventmodeling")
            members["frames"] = .array(
                m.frames.map { f in
                    var o: [String: JsonValue] = [:]
                    o["elementId"] = .string(f.elementId)
                    o["name"] = .string(f.name)
                    if f.reset { o["reset"] = .bool(true) }
                    o["entityType"] = .string(f.entityType)
                    o["identifier"] = .string(f.identifier)
                    if !f.sources.isEmpty { o["sources"] = .array(f.sources.map { .string($0) }) }
                    if let v = f.dataReference { o["dataReference"] = .string(v) }
                    if let v = f.dataType { o["dataType"] = .string(v) }
                    if let v = f.dataInline { o["dataInline"] = .string(v) }
                    o["range"] = Fixtures.rangeJson(f.range)
                    return .object(o)
                }
            )
            if !m.data.isEmpty {
                members["data"] = .array(
                    m.data.map { d in
                        var o: [String: JsonValue] = [:]
                        o["name"] = .string(d.name)
                        if let v = d.dataType { o["dataType"] = .string(v) }
                        o["block"] = .string(d.block)
                        o["range"] = Fixtures.rangeJson(d.range)
                        return .object(o)
                    }
                )
            }
            if !m.notes.isEmpty {
                members["notes"] = .array(
                    m.notes.map { n in
                        var o: [String: JsonValue] = [:]
                        o["frame"] = .string(n.frame)
                        if let v = n.dataType { o["dataType"] = .string(v) }
                        o["block"] = .string(n.block)
                        o["range"] = Fixtures.rangeJson(n.range)
                        return .object(o)
                    }
                )
            }
            if !m.entities.isEmpty {
                members["entities"] = .array(m.entities.map { .object(["name": .string($0.name), "range": Fixtures.rangeJson($0.range)]) })
            }
            if !m.gwts.isEmpty {
                members["gwts"] = .array(
                    m.gwts.map { g in
                        var o: [String: JsonValue] = [:]
                        o["frame"] = .string(g.frame)
                        o["given"] = entries(g.givenEntries)
                        if !g.whenEntries.isEmpty { o["when"] = entries(g.whenEntries) }
                        o["then"] = entries(g.thenEntries)
                        o["range"] = Fixtures.rangeJson(g.range)
                        return .object(o)
                    }
                )
            }
            if let v = m.title { members["title"] = .string(v) }
            if let v = m.accTitle { members["accTitle"] = .string(v) }
            if let v = m.accDescr { members["accDescr"] = .string(v) }
            if m.padding != 30.0 { members["padding"] = Conformance.number(m.padding) }
            if let v = m.frontmatterTitle { members["frontmatterTitle"] = .string(v) }
            Conformance.themeVariables(m.themeVariables, &members)
            return .object(members)
        }

        private func entries(_ list: [EventModelingGwtEntry]) -> JsonValue {
            .array(list.map { .object(["entityType": .string($0.entityType), "entity": .string($0.entity)]) })
        }

        func elementIds(_ model: DiagramModel) -> [String] {
            guard case .eventModeling(let m) = model else { return [] }
            return EventModelingFamily.elementIds(m)
        }

        func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
            guard case .eventModeling(let m) = model else {
                c.bug("strict mode has no event modeling model")
                return
            }
            typealias X = Conformance
            for key in db.keys.sorted() where !topKeys.contains(key) {
                c.bug("Mermaid recorded '\(key)', which merfolk does not model")
            }
            X.compare("title", X.optional(db, "title"), m.title, &c)
            X.compare("accTitle", X.optional(db, "accTitle"), m.accTitle, &c)
            X.compare("accDescr", X.optional(db, "accDescr"), m.accDescr, &c)
            let frames = X.array(db, "frames")
            if frames.count != m.frames.count { c.bug("frames: Mermaid has \(frames.count), merfolk \(m.frames.count)") }
            for k in 0..<min(frames.count, m.frames.count) {
                guard case .object(let d) = frames[k] else { continue }
                let f = m.frames[k]
                let at = "frame \(k)"
                X.compare("\(at) name", X.optional(d, "name"), f.name, &c)
                var reset = false
                if case .bool(let b) = d["reset"] { reset = b }
                if reset != f.reset { c.bug("\(at) reset: Mermaid \(reset), merfolk \(f.reset)") }
                X.compare("\(at) modelEntityType", X.optional(d, "modelEntityType"), f.entityType, &c)
                X.compare("\(at) entityIdentifier", X.optional(d, "entityIdentifier"), f.identifier, &c)
                X.compareList("\(at) sourceFrames", X.strings(d, "sourceFrames"), f.sources, &c)
                X.compare("\(at) dataReference", X.optional(d, "dataReference"), f.dataReference, &c)
                X.compare("\(at) dataType", X.optional(d, "dataType"), f.dataType, &c)
                X.compare("\(at) dataInlineValue", X.optional(d, "dataInlineValue"), f.dataInline, &c)
            }
            let data = X.array(db, "dataEntities")
            if data.count != m.data.count { c.bug("dataEntities: Mermaid has \(data.count), merfolk \(m.data.count)") }
            for k in 0..<min(data.count, m.data.count) {
                guard case .object(let d) = data[k] else { continue }
                X.compare("data \(k) name", X.optional(d, "name"), m.data[k].name, &c)
                X.compare("data \(k) dataType", X.optional(d, "dataType"), m.data[k].dataType, &c)
                X.compare("data \(k) dataBlockValue", X.optional(d, "dataBlockValue"), m.data[k].block, &c)
            }
            let notes = X.array(db, "noteEntities")
            if notes.count != m.notes.count { c.bug("noteEntities: Mermaid has \(notes.count), merfolk \(m.notes.count)") }
            for k in 0..<min(notes.count, m.notes.count) {
                guard case .object(let d) = notes[k] else { continue }
                X.compare("note \(k) sourceFrame", X.optional(d, "sourceFrame"), m.notes[k].frame, &c)
                X.compare("note \(k) dataType", X.optional(d, "dataType"), m.notes[k].dataType, &c)
                X.compare("note \(k) dataBlockValue", X.optional(d, "dataBlockValue"), m.notes[k].block, &c)
            }
            let entityNames: [String] = X.array(db, "modelEntities").map { v in
                if case .object(let o) = v { return X.text(o, "name") }
                return X.text([:], "name")
            }
            X.compareList("modelEntities", entityNames, m.entities.map { $0.name }, &c)
            let gwts = X.array(db, "gwtEntities")
            if gwts.count != m.gwts.count { c.bug("gwtEntities: Mermaid has \(gwts.count), merfolk \(m.gwts.count)") }
            for k in 0..<min(gwts.count, m.gwts.count) {
                guard case .object(let d) = gwts[k] else { continue }
                let g = m.gwts[k]
                X.compare("gwt \(k) sourceFrame", X.optional(d, "sourceFrame"), g.frame, &c)
                X.compareList("gwt \(k) given", X.strings(d, "given"), g.givenEntries.map { $0.entity }, &c)
                X.compareList("gwt \(k) when", X.strings(d, "when"), g.whenEntries.map { $0.entity }, &c)
                X.compareList("gwt \(k) then", X.strings(d, "then"), g.thenEntries.map { $0.entity }, &c)
            }
            // What getState() makes of the tree.
            let s = EventModelingLayout.structure(m)
            let lanes = X.array(db, "swimlanes")
            if lanes.count != s.lanes { c.bug("swimlanes: Mermaid has \(lanes.count), merfolk \(s.lanes)") }
            for k in 0..<min(lanes.count, s.lanes) {
                guard case .object(let d) = lanes[k] else { continue }
                X.compare("swimlane \(k) index", X.numberText(d, "index"), String(s.laneIndex[k]), &c)
                X.compare("swimlane \(k) label", X.optional(d, "label"), s.laneLabel[k], &c)
            }
            let boxes = X.array(db, "boxes")
            if boxes.count != m.frames.count { c.bug("boxes: Mermaid has \(boxes.count), merfolk \(m.frames.count)") }
            for k in 0..<min(boxes.count, m.frames.count) {
                guard case .object(let d) = boxes[k] else { continue }
                X.compare("box \(k) frame", X.optional(d, "frame"), m.frames[k].name, &c)
                X.compare("box \(k) swimlane", X.numberText(d, "swimlane"), String(s.laneIndex[s.laneOf[k]]), &c)
            }
            let relations = X.array(db, "relations")
            if relations.count != s.relations { c.bug("relations: Mermaid has \(relations.count), merfolk \(s.relations)") }
            for k in 0..<min(relations.count, s.relations) {
                guard case .object(let d) = relations[k] else { continue }
                X.compare("relation \(k) source", X.optional(d, "source"), m.frames[s.source[k]].name, &c)
                X.compare("relation \(k) target", X.optional(d, "target"), m.frames[s.target[k]].name, &c)
            }
            var config: [String: JsonValue] = [:]
            if case .object(let o) = db["config"] { config = o }
            X.compare("config padding", X.numberText(config, "padding"), JsNumber.string(m.padding), &c)
        }

        private let topKeys: Set<String> = [
            "accDescr", "accTitle", "boxes", "config", "dataEntities", "diagramType", "frames", "gwtEntities", "modelEntities", "noteEntities",
            "relations", "swimlanes", "title",
        ]
    }
}
