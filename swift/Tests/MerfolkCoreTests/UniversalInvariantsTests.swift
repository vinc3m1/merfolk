import Foundation
import Testing
@_spi(Preview) @testable import MerfolkCore

// The invariants every diagram family keeps, checked on each family's seeded random sources
// (InvariantSources.swift). The same checks in the same order as
// kotlin/merfolk-core/src/test/.../invariants/UniversalInvariantsTest.kt; there one test per family and
// invariant, here one test per family (they run in parallel) that reports each invariant on its own.
// docs/testing.md, "Invariant tests", says what each one guards.
struct UniversalInvariantsTests {
    private typealias Check = @Sendable (InvariantCase, Failures) throws -> Void

    private static let invariants: [(String, Check)] = [
        ("parses without errors", parsesWithoutErrors),
        ("draws a scene", drawsAScene),
        ("ids are unique and are the model's", idsAreUniqueAndTheModels),
        ("accessibility labels and order", accessibility),
        ("geometry is finite and on the canvas", geometryIsFinite),
        ("parents hold their children", parentsHoldChildren),
        ("every element is drawn", everyElementIsDrawn),
        ("hit testing finds each element", hitTesting),
        ("deterministic", deterministic),
        ("theme colours change only colours", themeChangesOnlyColours),
        ("estimated size is finite", estimatedSize),
        ("phone fit keeps every element", phoneFitKeepsEveryElement),
        ("streaming only grows", streamingOnlyGrows),
    ]

    @Test(arguments: InvariantSources.families)
    func everyFamily(_ family: InvariantFamily) throws {
        let cases = family.sources().enumerated().map { InvariantCase(family, $0.offset, $0.element) }
        for (name, check) in Self.invariants {
            let failures = Failures("\(family.name): \(name)")
            for c in cases { try check(c, failures) }
            failures.assertNone()
        }
    }

    private static func blank(_ s: String) -> Bool { s.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

    private static func parsesWithoutErrors(_ c: InvariantCase, _ f: Failures) {
        let errors = InvariantChecks.errors(c.parse)
        f.check(c, c.model != nil && errors.isEmpty, "parse: model \(c.model.map { "\($0)".prefix(40) } ?? "nil"), errors \(errors)")
        guard let model = c.model else { return }
        guard case .object(let members) = FamilyConformanceHooks.of(model).modelJson(model) else { return }
        if c.family.name != "flowchart" {
            f.check(c, members["type"] == .string(c.family.name), "parse: a \(members["type"].map { Json.write($0) } ?? "null") model")
        }
    }

    private static func drawsAScene(_ c: InvariantCase, _ f: Failures) {
        if c.model == nil { return }
        let r = c.authoredResult
        f.check(c, r.scene != nil && !r.diagnostics.contains { $0.severity == .error }, "scene: \(r.scene != nil), diagnostics \(r.diagnostics)")
    }

    private static func idsAreUniqueAndTheModels(_ c: InvariantCase, _ f: Failures) {
        guard let scene = c.authored, let model = c.model else { return }
        let ids = scene.elements.map(\.id)
        var seen = Set<String>()
        for id in ids {
            f.check(c, !id.isEmpty, "an element with an empty id")
            f.check(c, seen.insert(id).inserted, "duplicate element id '\(id)'")
        }
        let expected = InvariantExceptions.drawnModelIds(model, Set(ids))
        f.check(c, ids == expected, "scene ids \(ids) are not the model's \(expected)")
    }

    private static func accessibility(_ c: InvariantCase, _ f: Failures) {
        guard let scene = c.authored else { return }
        for el in scene.elements { f.check(c, !blank(el.accessibilityLabel), "\(el.id) has a blank accessibility label") }
        let order = scene.elements.map(\.accessibilityOrder).sorted()
        f.check(c, order == Array(scene.elements.indices), "accessibility order is not a permutation: \(orderProblems(scene.elements))")
    }

    /// The elements that break the reading order: those that share an order, and those out of range.
    private static func orderProblems(_ elements: [SceneElement]) -> String {
        var byOrder: [Int: [String]] = [:]
        for el in elements { byOrder[el.accessibilityOrder, default: []].append(el.id) }
        let shared = byOrder.filter { $0.value.count > 1 }.sorted { $0.key < $1.key }.map { "\($0.key): \($0.value)" }
        let outside = elements.filter { !elements.indices.contains($0.accessibilityOrder) }.map { "\($0.id) (\($0.accessibilityOrder))" }
        return "shared \((shared.isEmpty ? ["none"] : shared).joined(separator: "; ")), out of 0..\(elements.count - 1) \(outside.isEmpty ? ["none"] : outside)"
    }

    private static func geometryIsFinite(_ c: InvariantCase, _ f: Failures) {
        guard let scene = c.authored else { return }
        f.check(c, scene.width.isFinite && scene.height.isFinite && scene.width >= 0.0 && scene.height >= 0.0, "size \(scene.width) x \(scene.height)")
        var bad: String?
        for op in InvariantChecks.allOps(scene) {
            InvariantChecks.numbers(op) { v, what in if !v.isFinite && bad == nil { bad = "\(what) is \(v)" } }
        }
        for el in scene.elements {
            InvariantChecks.box(el.bounds, "\(el.id) bounds") { v, what in if !v.isFinite && bad == nil { bad = "\(what) is \(v)" } }
            InvariantChecks.hitShapeNumbers(el.hitShape) { v, what in if !v.isFinite && bad == nil { bad = "\(el.id) \(what) is \(v)" } }
            if let label = el.labelBounds {
                InvariantChecks.box(label, "\(el.id) label") { v, what in if !v.isFinite && bad == nil { bad = "\(what) is \(v)" } }
            }
        }
        f.check(c, bad == nil, "non-finite: \(bad ?? "")")
        let canvas = Box(0.0, 0.0, scene.width, scene.height)
        for el in scene.elements {
            f.check(c, el.bounds.width >= 0.0 && el.bounds.height >= 0.0, "\(el.id) has negative bounds \(el.bounds)")
            let box = InvariantExceptions.onCanvas(c.model, el)
            f.check(c, InvariantChecks.contains(canvas, box, 0.5), "\(el.id) bounds \(box) are off the \(scene.width) x \(scene.height) canvas")
        }
    }

    private static func parentsHoldChildren(_ c: InvariantCase, _ f: Failures) {
        guard let scene = c.authored else { return }
        var byId: [String: SceneElement] = [:]
        for el in scene.elements { byId[el.id] = el }
        for el in scene.elements {
            guard let p = el.parent else { continue }
            let parent = byId[p]
            f.check(c, parent != nil && parent?.kind == .cluster, "\(el.id)'s parent \(p) is not a cluster in the scene")
            if let parent { f.check(c, InvariantChecks.contains(parent.bounds, el.bounds), "\(el.id) \(el.bounds) is outside its parent \(p) \(parent.bounds)") }
        }
    }

    private static func everyElementIsDrawn(_ c: InvariantCase, _ f: Failures) {
        guard let scene = c.authored else { return }
        var drawn = Set<String>()
        for op in InvariantChecks.allOps(scene) {
            if case .group(let g) = op { drawn.insert(g.elementId) }
        }
        let ids = Set(scene.elements.map(\.id))
        guard let model = c.model else { return }
        let undrawn = InvariantExceptions.drawnByAnother(model)
        for el in scene.elements { f.check(c, drawn.contains(el.id) || undrawn.contains(el.id), "\(el.id) has no draw group") }
        for id in drawn { f.check(c, ids.contains(id), "a draw group for \(id), which is not an element") }
    }

    private static func hitTesting(_ c: InvariantCase, _ f: Failures) {
        guard let scene = c.authored else { return }
        var byId: [String: SceneElement] = [:]
        for el in scene.elements { byId[el.id] = el }
        for el in scene.elements {
            var points: [Point] = []
            if let p = InvariantChecks.interiorPoint(el.hitShape) { points.append(p) }
            if let label = el.labelBounds { points.append(InvariantChecks.center(label)) }
            f.check(c, !points.isEmpty || el.kind == .edge, "\(el.id) has no point inside its hit shape \(el.hitShape)")
            for p in points {
                let hit = scene.hitTest(p.x, p.y, 0.0)
                if hit == el.id { continue }
                guard let id = hit, let other = byId[id] else {
                    f.add(c, "hit test at (\(p.x), \(p.y)) inside \(el.id) found nothing")
                    continue
                }
                // Another element may win only by hit testing's priority (HitTest.hitTest): a higher
                // tier, or the same tier and at least as near (a cluster: also inside, and smaller).
                let mine = InvariantChecks.tier(el, p.x, p.y)
                let theirs = InvariantChecks.tier(other, p.x, p.y)
                let ok: Bool
                if theirs < mine {
                    ok = true
                } else if theirs > mine {
                    ok = false
                } else if mine == 3 {
                    ok = HitTest.distance(other.hitShape, p.x, p.y) <= 0.0 &&
                        other.bounds.width * other.bounds.height <= el.bounds.width * el.bounds.height + InvariantChecks.eps
                } else {
                    ok = InvariantChecks.tierDistance(other, mine, p.x, p.y) <= InvariantChecks.tierDistance(el, mine, p.x, p.y) + InvariantChecks.eps
                }
                f.check(c, ok, "hit test at (\(p.x), \(p.y)) inside \(el.id) found \(other.id), which does not come first")
            }
        }
    }

    private static func deterministic(_ c: InvariantCase, _ f: Failures) throws {
        guard let scene = c.authored else { return }
        let again = c.scene(merfolk: Merfolk()).scene
        f.check(c, try again.map { try InvariantChecks.sceneJson($0) } == (try InvariantChecks.sceneJson(scene)), "a second run drew a different scene")
        let reparsed = Merfolk().parse(c.source).model
        guard let model = c.model else { return }
        let first = Json.write(FamilyConformanceHooks.of(model).modelJson(model))
        f.check(c, reparsed.map { Json.write(FamilyConformanceHooks.of($0).modelJson($0)) } == first, "a second parse made a different model")
        guard let phone = c.phoneResult.scene else { return }
        let phoneAgain = c.scene(InvariantCase.phone, .adaptive).scene
        f.check(c, try phoneAgain.map { try InvariantChecks.sceneJson($0) } == (try InvariantChecks.sceneJson(phone)), "a second phone fit drew a different scene")
    }

    /// What differs between the palettes' token lists: the tokens only one has, or only the order.
    private static func paletteDifference(_ light: [String], _ dark: [String]) -> String {
        let l = Set(light)
        let d = Set(dark)
        if l == d { return "the light and dark palettes list the same tokens in different orders" }
        return "the light and dark palettes have different tokens: only light \(light.filter { !d.contains($0) }), only dark \(dark.filter { !l.contains($0) })"
    }

    private static func themeChangesOnlyColours(_ c: InvariantCase, _ f: Failures) throws {
        guard let scene = c.authored else { return }
        let light = scene.light.entries.map(\.name)
        let dark = scene.dark.entries.map(\.name)
        f.check(c, light == dark, paletteDifference(light, dark))
        // Every token the scene paints with has a colour in both schemes. (Literal colours are the same
        // in both: Mermaid's fixed colours, as for C4 elements, and the source's own styles.)
        let names = Set(light)
        for op in InvariantChecks.allOps(scene) {
            for color in InvariantChecks.colors(op) {
                if case .token(let name) = color { f.check(c, names.contains(name), "token \(name) is in neither palette") }
            }
        }
        // Swapping the theme's palettes changes the palettes and nothing else.
        let t = Theme.neoLite
        let swapped = c.scene(theme: Theme(metrics: t.metrics, geometry: t.geometry, light: t.dark, dark: t.light)).scene
        f.check(c, try swapped.map { try InvariantChecks.geometryJson($0) } == (try InvariantChecks.geometryJson(scene)), "other theme colours changed more than the palettes")
    }

    private static func estimatedSize(_ c: InvariantCase, _ f: Failures) {
        let merfolk = Merfolk()
        let natural = merfolk.estimatedSize(c.source)
        f.check(c, natural.width.isFinite && natural.height.isFinite && natural.width >= 0.0 && natural.height >= 0.0, "estimated size \(natural)")
        for w in [358.0, 120.0] {
            let fitted = merfolk.estimatedSize(c.source, width: w)
            f.check(c, fitted.width.isFinite && fitted.height.isFinite && fitted.width <= w + InvariantChecks.eps && fitted.height >= 0.0, "estimated size at \(w): \(fitted)")
        }
        guard let scene = c.authored else { return }
        if !scene.elements.isEmpty { f.check(c, natural.width > 0.0 && natural.height > 0.0, "estimated size \(natural) for a scene with \(scene.elements.count) elements") }
    }

    private static func phoneFitKeepsEveryElement(_ c: InvariantCase, _ f: Failures) {
        guard let scene = c.authored, let model = c.model else { return }
        let ids = scene.elements.map(\.id)
        var fits: [(String, Scene?)] = []
        fits.append(("phone", c.phoneResult.scene))
        fits.append(("narrow, streaming, turned", c.scene(Viewport(WidthClass.of(200.0), streaming: true), .adaptive, prior: .flippedDecision).scene))
        if case .sequence = model { fits.append(("transcript", c.scene(InvariantCase.phone, .transcript).scene)) }
        for (what, fitted) in fits {
            guard let fitted else {
                f.add(c, "\(what): no scene")
                continue
            }
            let kept = InvariantExceptions.keptWhenFitted(model, what, fitted, ids)
            f.check(c, fitted.elements.map(\.id) == kept, "\(what): ids \(fitted.elements.map(\.id)), as authored \(ids)")
            for el in fitted.elements { f.check(c, !blank(el.accessibilityLabel), "\(what): \(el.id) has a blank accessibility label") }
        }
        guard let phone = c.phoneResult.scene else { return }
        // The report agrees with itself: it fits exactly when its text, scaled to the width class's
        // floor, is still readable; and a diagram that fits as authored is not adapted.
        let r = phone.report
        let readable = r.fitTextSize >= InvariantCase.phone.minTextSize - InvariantChecks.eps
        f.check(c, r.fits == readable, "phone: the report says fits=\(r.fits) with text at \(r.fitTextSize) when fitted (width \(phone.width))")
        if let authoredReport = c.scene(InvariantCase.phone, .asAuthored).scene?.report, authoredReport.fitTextSize >= InvariantCase.phone.minTextSize {
            f.check(c, r.adaptations.isEmpty, "phone: readable as authored (text at \(authoredReport.fitTextSize)) but adapted \(r.adaptations)")
        }
    }

    private static func streamingOnlyGrows(_ c: InvariantCase, _ f: Failures) throws {
        guard let authored = c.authored else { return }
        let session = StreamingSession()
        // Every other source streams with the fast path off, so each prefix is parsed: as when a token
        // brings a line break into a statement that is still open (`A\n--> B` cut after the `-`),
        // which is where the session must hold its last render rather than draw less.
        session.fastPath = c.index % 2 == 0
        var last: Scene?
        var lastIds: [String] = []
        let units = Array(c.source.utf16)
        for end in 1...max(1, units.count) where units.count > 0 {
            // A prefix in UTF-16 units, as Kotlin's substring; the generators write ASCII only.
            let prefix = String(decoding: units[0..<end], as: UTF16.self)
            guard case .render(let request) = session.update(prefix, isComplete: false), let model = request.model else { continue }
            let result = Merfolk().scene(model, TestTextMeasurer())
            guard let scene = result.scene else {
                f.add(c, "streaming: no scene at \(end) of \(units.count): \(result.diagnostics)")
                return
            }
            let ids = scene.elements.map(\.id)
            let now = Set(ids)
            let lost = lastIds.filter { !now.contains($0) }
            f.check(c, lost.isEmpty, "streaming: at \(end) of \(units.count) the ids \(lost) went away")
            var kinds: [String: ElementKind] = [:]
            for el in scene.elements { kinds[el.id] = el.kind }
            for el in last?.elements ?? [] {
                guard let k = kinds[el.id] else { continue }
                f.check(c, k == el.kind, "streaming: \(el.id) changed from \(el.kind) to \(k)")
            }
            last = scene
            lastIds = ids
        }
        let step = session.update(c.source, isComplete: true)
        guard case .render(let request) = step, request.isComplete else {
            f.add(c, "streaming: the final update did not render")
            return
        }
        guard let model = request.model else { return }
        let scene = Merfolk().scene(model, TestTextMeasurer()).scene
        f.check(c, try scene.map { try InvariantChecks.sceneJson($0) } == (try InvariantChecks.sceneJson(authored)), "streaming: the final scene is not the authored one")
        let finalIds = Set(authored.elements.map(\.id))
        f.check(c, lastIds.allSatisfy { finalIds.contains($0) }, "streaming: ids \(lastIds.filter { !finalIds.contains($0) }) are gone from the final scene")
    }
}
