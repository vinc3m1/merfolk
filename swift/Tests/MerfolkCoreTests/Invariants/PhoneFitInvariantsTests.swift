import Foundation
import Testing
@_spi(Preview) @testable import MerfolkCore

// The scene geometry a phone fit keeps, for every family: each family's seeded random sources
// (InvariantSources.swift, with the extra grids of InvariantSources.phoneFitFamilies) fitted to content widths of
// 240, 320, 358 and 390 points by the adaptive planner, the scenes the views draw on a phone. The universal and
// family invariants check the scene as authored; on a phone the planner reflows, wraps, stacks and turns it,
// and a reflow can put a block over its neighbour while every authored check passes (the Block reflow, before
// 964a4b39d, overlapped hundreds of pairs in 20,000 random sources). The same checks in the same order as
// kotlin/merfolk-core/src/test/.../invariants/PhoneFitInvariantsTest.kt; there one test per family and
// invariant, here one test per family (they run in parallel) that reports each invariant on its own.
// docs/testing.md, "Invariant tests", says what each one guards.
struct PhoneFitInvariantsTests {
    private typealias Check = @Sendable (InvariantCase, Scene, Failures) -> Void

    private static let invariants: [(String, Check)] = [
        ("geometry is finite and on the canvas", geometryIsFinite),
        ("parents hold their children", parentsHoldChildren),
        ("shapes do not overlap", shapesApart),
        ("labels inside their shapes", labelsInside),
        ("block rows and groups hold their blocks", blockGrid),
        ("its family's own invariants", familyInvariants),
    ]

    /// Content widths: a small phone, a narrow one, the corpus's phone and a large one.
    private static let widths: [Double] = [240.0, 320.0, 358.0, 390.0]

    private static let blockReflow = "reflowColumns"

    @Test(arguments: InvariantSources.families + InvariantSources.phoneFitFamilies)
    func everyFamily(_ family: InvariantFamily) {
        // Each source is fitted once per width, every invariant checked on it, and only the failures kept.
        let failures = Self.invariants.map { Failures("\(family.name): phone fit: \($0.0)") }
        for (i, s) in family.sources().enumerated() {
            let c = InvariantCase(family, i, s)
            if c.model == nil { continue }
            for width in Self.widths {
                let result = c.scene(Viewport(WidthClass.of(width)), .adaptive)
                let scene = result.scene
                for (k, (_, check)) in Self.invariants.enumerated() {
                    let f = failures[k]
                    f.context = "at \(width) points (\(scene?.report.adaptations.joined(separator: ", ") ?? "nil")): "
                    guard let scene else {
                        if k == 0 { f.add(c, "no scene: \(result.diagnostics)") }
                        continue
                    }
                    check(c, scene, f)
                }
            }
        }
        for f in failures { f.assertNone() }
    }

    private static func geometryIsFinite(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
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

    private static func parentsHoldChildren(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        var byId: [String: SceneElement] = [:]
        for el in scene.elements { byId[el.id] = el }
        for el in scene.elements {
            guard let p = el.parent else { continue }
            let parent = byId[p]
            f.check(c, parent != nil && parent?.kind == .cluster, "\(el.id)'s parent \(p) is not a cluster in the scene")
            if let parent { f.check(c, InvariantChecks.contains(parent.bounds, el.bounds), "\(el.id) \(el.bounds) is outside its parent \(p) \(parent.bounds)") }
        }
    }

    /// No two nodes with the same parent overlap: the boxes of their hit shapes, the shapes drawn without the labels some draw beside them.
    private static func shapesApart(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard let model = c.model, InvariantExceptions.shapesApartWhenFitted(model, scene) else { return }
        // Grouped by parent in the order the parents first come, as Kotlin's groupBy.
        var parents: [String?] = []
        var groups: [[SceneElement]] = []
        for el in scene.elements where el.kind == .node && InvariantExceptions.isShapeWhenFitted(model, el.id) {
            if let k = parents.firstIndex(where: { $0 == el.parent }) {
                groups[k].append(el)
            } else {
                parents.append(el.parent)
                groups.append([el])
            }
        }
        for els in groups {
            for i in els.indices {
                for j in (i + 1)..<els.count {
                    let a = InvariantChecks.shapeBounds(els[i].hitShape)
                    let b = InvariantChecks.shapeBounds(els[j].hitShape)
                    f.check(c, !InvariantChecks.overlap(a, b, 1e-6), "\(els[i].id) \(a) overlaps \(els[j].id) \(b)")
                }
            }
        }
    }

    /// A node's label box, and the text its own draw groups draw (not turned: the lines' extent across, the text
    /// box's down), are inside its bounds, within 0.5 (text is placed at the measurer's half points): a label
    /// wrapped for a narrower shape than it is drawn in reaches out of it.
    private static func labelsInside(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard let model = c.model, InvariantExceptions.labelsInsideWhenFitted(model) else { return }
        var text: [String: [DrawOp.Text]] = [:]
        func walk(_ op: DrawOp, _ owner: String?) {
            switch op {
            case .group(let g): for child in g.ops { walk(child, g.elementId) }
            case .text(let t): if let owner, t.rotation == nil, !t.lines.isEmpty { text[owner, default: []].append(t) }
            default: break
            }
        }
        for op in scene.ops { walk(op, nil) }
        for el in scene.elements where el.kind == .node {
            if let l = el.labelBounds { f.check(c, InvariantChecks.contains(el.bounds, l, 0.5), "\(el.id)'s label \(l) is outside its bounds \(el.bounds)") }
            for t in text[el.id] ?? [] {
                if InvariantExceptions.noteTextMayOverflow(model, el.id, t.lines.count) { continue }
                guard let first = t.lines.first else { continue }
                var x0 = first.x
                var x1 = x0 + first.width
                for line in t.lines {
                    if line.x < x0 { x0 = line.x }
                    if line.x + line.width > x1 { x1 = line.x + line.width }
                }
                let drawn = Box(x0, t.box.y, x1 - x0, t.box.height)
                f.check(c, InvariantChecks.contains(el.bounds, drawn, 0.5), "\(el.id)'s text \(drawn) (\"\(t.text)\") is outside its bounds \(el.bounds)")
            }
        }
    }

    /// Reflowed for a phone, a block diagram's grid holds its blocks: each block is inside the group the model
    /// puts it in (the scene's parent is only set where Mermaid's grid keeps it inside); no two blocks of a group
    /// overlap; and blocks in different rows do not overlap even in height, so no block reaches into the row
    /// below. Two blocks are in one row when each one's centre is within half the other's height (a block
    /// arrow sits 2 points off its row's centre). As authored the grid is Mermaid's arithmetic, overlaps and all.
    private static func blockGrid(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .block(let model) = c.model, scene.report.adaptations.contains(blockReflow) else { return }
        var byId: [String: SceneElement] = [:]
        for el in scene.elements where byId[el.id] == nil { byId[el.id] = el }
        for node in model.nodes where node.type == .composite {
            let outer = byId[node.elementId]?.bounds
            var kids: [SceneElement] = []
            for i in node.children where i >= 0 && i < model.nodes.count {
                if let k = byId[model.nodes[i].elementId], !kids.contains(where: { $0.id == k.id }) { kids.append(k) }
            }
            if let outer {
                for i in node.children where i >= 0 && i < model.nodes.count {
                    let child = model.nodes[i]
                    guard let k = byId[child.elementId] else { continue }
                    if InvariantExceptions.spanMayOverflowWhenReflowed(node, child) { continue }
                    f.check(c, InvariantChecks.contains(outer, k.bounds), "\(k.id) \(k.bounds) is outside its group \(node.elementId) \(outer)")
                }
            }
            for p in kids.indices {
                for q in (p + 1)..<kids.count {
                    let a = kids[p].bounds
                    let b = kids[q].bounds
                    let dy = abs(a.y + a.height / 2.0 - (b.y + b.height / 2.0))
                    if dy < min(a.height, b.height) / 2.0 {
                        f.check(c, !InvariantChecks.overlap(a, b), "\(kids[p].id) \(a) overlaps \(kids[q].id) \(b) in their row")
                    } else {
                        f.check(
                            c, a.y + a.height <= b.y + InvariantChecks.eps || b.y + b.height <= a.y + InvariantChecks.eps,
                            "\(kids[p].id) \(a) and \(kids[q].id) \(b) reach into each other's rows"
                        )
                    }
                }
            }
        }
    }

    /// The family's own invariants (FamilyInvariantsTests.swift) on an adapted scene, where the adaptation keeps the
    /// layout they describe (a scene not adapted is the one FamilyInvariantsTests checks). Not on the extra
    /// generators' sources, which the family's checks were not written for (a block arrow ends its links off its
    /// drawn outline, as in Mermaid); the checks above are theirs.
    private static func familyInvariants(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard let model = c.model else { return }
        if scene.report.adaptations.isEmpty || InvariantSources.phoneFitFamilies.contains(where: { $0.name == c.family.name }) { return }
        if !InvariantExceptions.familyInvariantsHoldWhenFitted(model, scene) { return }
        FamilyInvariantsTests.checks[c.family.name]?(c, scene, f)
    }
}
