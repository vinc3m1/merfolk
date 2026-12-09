import Foundation
import Testing
@_spi(Preview) @testable import MerfolkCore

// Each diagram family's own invariants, on its seeded random sources (InvariantSources.swift): what its
// layout promises beyond the universal checks (UniversalInvariantsTests.swift). The same checks in the
// same order as kotlin/merfolk-core/src/test/.../invariants/FamilyInvariantsTest.kt. Tolerances are in
// diagram points; where one is above 1e-6 its comment says why.
struct FamilyInvariantsTests {
    typealias Check = @Sendable (InvariantCase, Scene, Failures) -> Void

    @Test(arguments: InvariantSources.families)
    func everyFamily(_ family: InvariantFamily) throws {
        let failures = Failures("\(family.name): its own invariants")
        let check = try #require(Self.checks[family.name])
        for (i, s) in family.sources().enumerated() {
            let c = InvariantCase(family, i, s)
            guard let scene = c.authored else { continue }
            check(c, scene, failures)
        }
        failures.assertNone()
    }

    static let checks: [String: Check] = [
        "flowchart": flowchart,
        "sequence": sequence,
        "state": state,
        "class": classDiagram,
        "er": er,
        "pie": pie,
        "gantt": gantt,
        "mindmap": mindmap,
        "timeline": timeline,
        "gitGraph": gitGraph,
        "journey": journey,
        "quadrant": quadrant,
        "xychart": xyChart,
        "radar": radar,
        "sankey": sankey,
        "block": block,
        "packet": packet,
        "architecture": architecture,
        "kanban": kanban,
        "requirement": requirement,
        "c4": c4,
        "info": info,
        "ishikawa": ishikawa,
        "eventmodeling": eventModeling,
        "treemap": treemap,
    ]

    private static let eps = InvariantChecks.eps

    // ---- shared checks ----

    private static func byId(_ scene: Scene) -> [String: SceneElement] {
        var out: [String: SceneElement] = [:]
        for el in scene.elements where out[el.id] == nil { out[el.id] = el }
        return out
    }

    /// No two of `els` overlap, by `box` (their hit shapes' boxes by default).
    private static func noOverlap(_ c: InvariantCase, _ f: Failures, _ els: [SceneElement], _ what: String, _ box: (SceneElement) -> Box = { InvariantChecks.shapeBounds($0.hitShape) }) {
        for i in els.indices {
            for j in (i + 1)..<els.count {
                let a = box(els[i])
                let b = box(els[j])
                f.check(c, !InvariantChecks.overlap(a, b, 1e-6), "\(what): \(els[i].id) \(a) overlaps \(els[j].id) \(b)")
            }
        }
    }

    /// Each edge in `ends` (edge id to its two ends' ids) starts on its first end's outline and ends on
    /// its second's, within `tol`; self-loops are left out. With `drawn`, an end on an outline the end's
    /// draw group paints (a person's head, a cylinder's curved top) counts too.
    private static func edgeEnds(_ c: InvariantCase, _ f: Failures, _ scene: Scene, _ ends: [(String, String, String)], _ tol: Double, drawn: Bool = false) {
        let els = byId(scene)
        for (edgeId, from, to) in ends {
            if from == to { continue }
            guard let edge = els[edgeId], let (p, q) = InvariantChecks.ends(edge) else { continue }
            for (endId, point) in [(from, p), (to, q)] {
                guard let end = els[endId] else {
                    f.add(c, "\(edgeId) ends at \(endId), which is not in the scene")
                    continue
                }
                var d = InvariantChecks.outlineDistance(end, point)
                if drawn && d > tol { d = min(d, InvariantChecks.drawnOutlineDistance(groupOps(scene, endId), point)) }
                f.check(c, d <= tol, "\(edgeId)'s end (\(point.x), \(point.y)) is \(d) from \(endId)'s outline")
            }
        }
    }

    /// Each edge's ends lie on the outline of some node or cluster, within `tol`.
    private static func edgeEndsOnSomeOutline(_ c: InvariantCase, _ f: Failures, _ scene: Scene, _ tol: Double) {
        let shapes = scene.elements.filter { $0.kind != .edge }
        for edge in scene.elements where edge.kind == .edge {
            guard let (p, q) = InvariantChecks.ends(edge) else { continue }
            for point in [p, q] {
                var best = Double.infinity
                for s in shapes { best = min(best, InvariantChecks.outlineDistance(s, point)) }
                f.check(c, best <= tol, "\(edge.id)'s end (\(point.x), \(point.y)) is \(best) from every outline")
            }
        }
    }

    /// The ops of `id`'s groups, opened.
    private static func groupOps(_ scene: Scene, _ id: String) -> [DrawOp] {
        var out: [DrawOp] = []
        func walk(_ op: DrawOp, _ inGroup: Bool) {
            if case .group(let g) = op {
                for child in g.ops { walk(child, inGroup || g.elementId == id) }
            } else if inGroup {
                out.append(op)
            }
        }
        for op in scene.ops { walk(op, false) }
        return out
    }

    private static func rects(_ ops: [DrawOp]) -> [DrawOp.Rect] {
        ops.compactMap { if case .rect(let r) = $0 { return r } else { return nil } }
    }

    private static func ellipses(_ ops: [DrawOp]) -> [DrawOp.Ellipse] {
        ops.compactMap { if case .ellipse(let e) = $0 { return e } else { return nil } }
    }

    /// `values` map to `coords` by one increasing (or, with `decreasing`, decreasing) straight line, within `tol`.
    private static func linear(_ c: InvariantCase, _ f: Failures, _ values: [Double], _ coords: [Double], _ tol: Double, _ what: String, decreasing: Bool = false) {
        // The line through the smallest and the largest value: rounding moves each end by at most half
        // of what it moves any point, so `tol` can be what the rounding allows.
        var a = -1
        var b = -1
        for i in values.indices {
            if a < 0 || values[i] < values[a] { a = i }
            if b < 0 || values[i] > values[b] { b = i }
        }
        if a >= 0 && b >= 0 && values[a] == values[b] { b = -1 }
        for i in values.indices {
            for j in values.indices where values[i] < values[j] {
                let ok = decreasing ? coords[i] >= coords[j] - tol : coords[i] <= coords[j] + tol
                f.check(c, ok, "\(what): value \(values[i]) at \(coords[i]) but \(values[j]) at \(coords[j])")
            }
        }
        if a < 0 || b < 0 { return }
        let k = (coords[b] - coords[a]) / (values[b] - values[a])
        for i in values.indices {
            let expected = coords[a] + (values[i] - values[a]) * k
            f.check(c, abs(coords[i] - expected) <= tol, "\(what): value \(values[i]) at \(coords[i]), off the line through the others by \(coords[i] - expected)")
        }
    }

    private static func centerX(_ b: Box) -> Double { b.x + b.width / 2.0 }

    /// A screen reader reaches `ids` (those in the scene) in this order.
    private static func readingOrder(_ c: InvariantCase, _ f: Failures, _ scene: Scene, _ ids: [String], _ what: String) {
        let els = byId(scene)
        let order = ids.compactMap { els[$0] }
        if order.count < 2 { return }
        for i in 1..<order.count {
            f.check(c, order[i].accessibilityOrder > order[i - 1].accessibilityOrder, "\(what): \(order[i].id) is read before \(order[i - 1].id)")
        }
    }

    // ---- graphs ----

    private static func flowchart(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .flowchart(let model) = c.model else { return }
        noOverlap(c, f, scene.elements.filter { $0.kind == .node }, "nodes") { $0.bounds }
        let nodes = Set(model.nodes.map(\.id))
        func element(_ id: String) -> String { nodes.contains(id) ? "node:\(id)" : "cluster:\(id)" }
        // Ends are on the outline exactly (LayoutTests checks the layout's to 1e-6); 0.5 for the hit
        // shapes, which approximate curved outlines.
        edgeEnds(c, f, scene, model.edges.map { ($0.elementId, element($0.from), element($0.to)) }, 0.5)
    }

    private static func state(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .state(let model) = c.model else { return }
        noOverlap(c, f, scene.elements.filter { $0.kind == .node }, "states")
        var ids: [String: String] = [:]
        for n in model.nodes where ids[n.id] == nil { ids[n.id] = n.elementId }
        edgeEnds(c, f, scene, model.edges.map { ($0.elementId, ids[$0.from] ?? $0.from, ids[$0.to] ?? $0.to) }, 0.5)
    }

    private static func classDiagram(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .classDiagram(let model) = c.model else { return }
        noOverlap(c, f, scene.elements.filter { $0.kind == .node }, "classes and notes")
        // A relation runs between its classes (or, at a lollipop end with no other marker, the
        // interface), as ClassScene's graph joins them; a note's link from the note to its class.
        var classes: [String: String] = [:]
        for k in model.classes where classes[k.id] == nil { classes[k.id] = k.elementId }
        var interfaces: [String: String] = [:]
        for i in model.interfaces where interfaces[i.id] == nil { interfaces[i.id] = i.elementId }
        var ends: [(String, String, String)] = []
        for n in model.notes {
            if let k = n.forClass, let target = classes[k] { ends.append(("link:" + n.id, n.elementId, target)) }
        }
        for r in model.relations {
            let startIsInterface = r.type1 == .lollipop && r.type2 == .none
            let endIsInterface = !startIsInterface && r.type2 == .lollipop && r.type1 == .none
            let from = (startIsInterface ? interfaces[r.id1] : classes[r.id1]) ?? r.id1
            let to = (endIsInterface ? interfaces[r.id2] : classes[r.id2]) ?? r.id2
            ends.append((r.elementId, from, to))
        }
        edgeEnds(c, f, scene, ends, 0.5)
    }

    private static func er(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .er(let model) = c.model else { return }
        noOverlap(c, f, scene.elements.filter { $0.kind == .node }, "entities")
        var ids: [String: String] = [:]
        for e in model.entities { ids[e.name] = e.elementId }
        edgeEnds(c, f, scene, model.relationships.map { ($0.elementId, ids[$0.entityA] ?? $0.entityA, ids[$0.entityB] ?? $0.entityB) }, 0.5)
    }

    private static func requirement(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .requirement(let model) = c.model else { return }
        noOverlap(c, f, scene.elements.filter { $0.kind == .node }, "requirements and elements")
        // A relationship runs from its source's outline to its target's (names, a requirement's first).
        var ids: [String: String] = [:]
        for e in model.elements { ids[e.name] = e.elementId }
        for r in model.requirements { ids[r.name] = r.elementId }
        edgeEnds(c, f, scene, model.relationships.map { ($0.elementId, ids[$0.source] ?? $0.source, ids[$0.target] ?? $0.target) }, 0.5)
    }

    private static func block(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .block(let model) = c.model else { return }
        // Siblings (blocks with the same parent) never overlap; children are inside (universal).
        var byParent: [String: [SceneElement]] = [:]
        var parents: [String] = []
        for el in scene.elements where el.kind != .edge {
            let key = el.parent ?? ""
            if byParent[key] == nil { parents.append(key) }
            byParent[key, default: []].append(el)
        }
        for p in parents { noOverlap(c, f, byParent[p] ?? [], "blocks") }
        // An edge runs between its blocks' outlines (an edge from a block to itself has no extent, as in
        // Mermaid), within 1: the round and diamond outlines' hit shapes sit half a point off Mermaid's intersections.
        var ids: [String: String] = [:]
        for n in model.nodes { if let id = n.id { ids[id] = n.elementId } }
        edgeEnds(c, f, scene, model.edges.map { ($0.elementId, ids[$0.start ?? ""] ?? "", ids[$0.end ?? ""] ?? "") }, 1.0)
    }

    private static func architecture(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .architecture(let model) = c.model else { return }
        let els = byId(scene)
        noOverlap(c, f, scene.elements.filter { $0.kind == .node }, "services")
        // Each edge leaves and enters a service at the side it names: the icon's left or right side at
        // its middle height, the middle of its top, or under its label (Pele's ports).
        var ids: [String: String] = [:]
        for n in model.nodes { ids[n.id] = n.elementId }
        let size = model.iconSize
        for e in model.edges {
            guard let edge = els[e.elementId], let (p, q) = InvariantChecks.ends(edge) else { continue }
            for (id, side, point) in [(e.lhsId, e.lhsSide, p), (e.rhsId, e.rhsSide, q)] {
                guard let box = els[ids[id] ?? ""]?.bounds else { continue }
                let cx = centerX(box)
                let ok: Bool
                switch side {
                case .left: ok = abs(point.x - (cx - size / 2.0)) < eps && abs(point.y - (box.y + size / 2.0)) < eps
                case .right: ok = abs(point.x - (cx + size / 2.0)) < eps && abs(point.y - (box.y + size / 2.0)) < eps
                case .top: ok = abs(point.x - cx) < eps && abs(point.y - box.y) < eps
                case .bottom: ok = abs(point.x - cx) < eps && point.y >= box.y + size - eps && point.y <= box.y + box.height + 2.0 + eps
                }
                f.check(c, ok, "\(edge.id)'s end (\(point.x), \(point.y)) is not on \(id)'s \(side) side (box \(box))")
            }
        }
    }

    private static func c4(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .c4(let model) = c.model else { return }
        noOverlap(c, f, scene.elements.filter { $0.kind == .node }, "elements")
        // A relationship runs from where the line between the centres leaves one shape to where it
        // enters the other: on each one's outline, its box's or (a person's head and body, a cylinder's
        // or a queue's curved end) one its group paints.
        var ids: [String: String] = [:]
        for el in model.elements { if let a = el.alias { ids[a] = el.elementId } }
        for b in model.boundaries { if let a = b.alias { ids[a] = b.elementId } }
        edgeEnds(c, f, scene, model.rels.map { ($0.elementId, ids[$0.string("from") ?? ""] ?? "", ids[$0.string("to") ?? ""] ?? "") }, 0.5, drawn: true)
    }

    private static func eventModeling(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .eventModeling(let model) = c.model else { return }
        let els = byId(scene)
        // Time runs right: each frame's box starts right of the one before (Mermaid's 70 overlap still
        // moves it at least 30); turned for a phone, it runs down: each starts below the one before.
        let down = scene.report.adaptations.contains(Adaptations.flipDirection)
        var last: Box?
        for fr in model.frames {
            guard let el = els[fr.elementId] else { continue }
            if let l = last {
                let after = down ? el.bounds.y > l.y : el.bounds.x > l.x
                f.check(c, after, "\(el.id) \(el.bounds) does not start \(down ? "below" : "right of") the frame before it \(l)")
            }
            last = el.bounds
        }
        // A relation runs from its source's box to its target's box.
        let s = EventModelingLayout.structure(model)
        for r in 0..<s.relations {
            let id = "relation:\(r)"
            guard let from = els[model.frames[s.source[r]].elementId]?.bounds, let to = els[model.frames[s.target[r]].elementId]?.bounds else { continue }
            var line: DrawOp.Path?
            for op in groupOps(scene, id) {
                if case .path(let p) = op {
                    line = p
                    break
                }
            }
            guard let line, line.commands.count >= 2, case .moveTo(let ax, let ay) = line.commands[0], case .lineTo(let bx, let by) = line.commands[1] else {
                f.add(c, "\(id) draws no line")
                continue
            }
            f.check(c, InvariantChecks.contains(from, Box(ax, ay, 0.0, 0.0), 1e-6), "\(id) starts at (\(ax), \(ay)), off its source \(from)")
            f.check(c, InvariantChecks.contains(to, Box(bx, by, 0.0, 0.0), 1e-6), "\(id) ends at (\(bx), \(by)), off its target \(to)")
        }
        // Read: the swimlanes, then each frame followed by the relations into it.
        var order: [String] = []
        for k in 0..<s.lanes { order.append(EventModelingScene.laneId(s, k)) }
        for i in model.frames.indices {
            order.append(model.frames[i].elementId)
            for r in 0..<s.relations where s.target[r] == i { order.append("relation:\(r)") }
        }
        readingOrder(c, f, scene, order, "swimlanes, then frames each with the relations into it")
    }

    private static func treemap(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .treemap(let model) = c.model else { return }
        let els = byId(scene)
        // d3's tiles: the leaves apart, each item inside its section, siblings apart.
        noOverlap(c, f, scene.elements.filter { $0.kind == .node }, "leaves")
        for node in model.nodes {
            guard let el = els[node.elementId] else { continue }
            let parent = node.parent < 0 ? nil : els[model.nodes[node.parent].elementId]
            if let parent {
                let a = el.bounds
                let b = parent.bounds
                f.check(
                    c, a.x >= b.x - eps && a.y >= b.y - eps && a.x + a.width <= b.x + b.width + eps && a.y + a.height <= b.y + b.height + eps,
                    "\(node.elementId) \(a) is not inside \(parent.id) \(b)"
                )
            }
            f.check(c, el.parent == parent?.id, "\(node.elementId)'s parent is \(el.parent ?? "nil"), not \(parent?.id ?? "nil")")
        }
        for node in model.nodes {
            let siblings = node.children.compactMap { els[model.nodes[$0].elementId] }
            noOverlap(c, f, siblings, "\(node.elementId)'s items")
        }
        noOverlap(c, f, model.roots.compactMap { els[model.nodes[$0].elementId] }, "top-level items")
        readingOrder(c, f, scene, model.nodes.map(\.elementId), "items")
    }

    private static func mindmap(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .mindmap(let model) = c.model else { return }
        noOverlap(c, f, scene.elements.filter { $0.kind == .node }, "nodes") { $0.bounds }
        edgeEnds(c, f, scene, model.edges.map { ($0.elementId, $0.from.elementId, $0.to.elementId) }, 0.5)
        readingOrder(c, f, scene, model.nodes.map(\.elementId), "nodes, depth first")
    }

    private static func gitGraph(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .gitGraph(let model) = c.model else { return }
        let els = byId(scene)
        let commits = model.commits.compactMap { commit in els[commit.elementId].map { (commit, $0) } }
        noOverlap(c, f, commits.map(\.1), "commit dots")
        // Along the flow, commits are in their order; across it, each branch keeps one lane.
        let down = model.direction == .tb || model.direction == .bt
        func along(_ el: SceneElement) -> Double { let p = InvariantChecks.interiorPoint(el.hitShape)!; return down ? p.y : p.x }
        func across(_ el: SceneElement) -> Double { let p = InvariantChecks.interiorPoint(el.hitShape)!; return down ? p.x : p.y }
        let sign = model.direction == .bt ? -1.0 : 1.0
        if commits.count > 1 {
            for i in 1..<commits.count {
                let (a, ea) = commits[i - 1]
                let (b, eb) = commits[i]
                if a.seq < b.seq { f.check(c, sign * (along(eb) - along(ea)) > eps, "commit \(b.id) is not after \(a.id) along the flow") }
            }
        }
        var lanes: [String: Double] = [:]
        for (commit, el) in commits {
            let lane = lanes[commit.branch] ?? across(el)
            lanes[commit.branch] = lane
            f.check(c, abs(across(el) - lane) <= eps, "commit \(commit.id) is off its branch \(commit.branch)'s lane")
        }
        f.check(c, Set(lanes.values).count == lanes.count, "two branches share a lane")
        // Lines run between commit dots (from centre to centre, as Mermaid draws them).
        edgeEndsOnSomeOutline(c, f, scene, 9.0 + eps)
    }

    // ---- sequence diagrams ----

    private static func sequence(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .sequence(let model) = c.model else { return }
        let els = byId(scene)
        let participants = model.participants.compactMap { els[$0.elementId] }
        noOverlap(c, f, participants, "participants")
        if participants.count > 1 {
            for i in 1..<participants.count {
                f.check(c, participants[i].bounds.x > participants[i - 1].bounds.x, "\(participants[i].id) is not right of \(participants[i - 1].id)")
            }
        }
        var lifeline: [String: Double] = [:]
        for p in model.participants { if let el = els[p.elementId] { lifeline[p.id] = centerX(el.bounds) } }
        let headBottom = participants.map { $0.bounds.y + $0.bounds.height }.max() ?? 0.0
        // Messages run top to bottom in their order, below the participants, each from one lifeline to the
        // other (an end moved by at most the activation boxes it starts or ends on, 10 wide each, and
        // the arrowhead's room).
        var lastY = -Double.infinity
        for e in model.events where e.kind.isMessage {
            guard let el = els[e.elementId ?? ""], let (p, q) = InvariantChecks.ends(el) else { continue }
            f.check(c, p.y > lastY, "\(el.id) at \(p.y) is not below the message before it (\(lastY))")
            f.check(c, p.y > headBottom, "\(el.id) at \(p.y) is above the participants' bottom \(headBottom)")
            lastY = p.y
            guard let from = e.from, let to = e.to, let a = lifeline[from], let b = lifeline[to] else { continue }
            if from == to { continue }
            f.check(c, abs(p.x - a) <= 40.0, "\(el.id) starts at \(p.x), \(p.x - a) from \(from)'s lifeline")
            f.check(c, abs(q.x - b) <= 40.0, "\(el.id) ends at \(q.x), \(q.x - b) from \(to)'s lifeline")
        }
        // Activations: each is its lifeline's box, shifted right by whole half widths for nesting, below the
        // head. Within 10: one opened before the first message starts 2 below Mermaid's vertical position,
        // which is 8 above a stick-figure actor's drawn bottom (as Mermaid draws it).
        for p in model.participants {
            guard let head = els[p.elementId], let x = lifeline[p.id] else { continue }
            for r in rects(groupOps(scene, p.elementId)) {
                guard case .token(let name) = r.fill, name.hasPrefix("activationFill") else { continue }
                let shift = (r.x - (x - r.width / 2.0)) / (r.width / 2.0)
                f.check(c, shift > -eps && abs(shift - shift.rounded()) < 1e-6, "\(p.id)'s activation at \(r.x) is not on its lifeline \(x)")
                f.check(c, r.y >= head.bounds.y + head.bounds.height - 10.0 - eps && r.height >= 0.0, "\(p.id)'s activation at \(r.y) starts above its lifeline")
            }
        }
        // Notes sit where they say: left of, right of, or over their participants' lifelines.
        for e in model.events {
            guard let placement = e.placement, let el = els[e.elementId ?? ""], let from = e.from, let a = lifeline[from] else { continue }
            let b = lifeline[e.to ?? from] ?? a
            let box = el.bounds
            switch placement {
            case .leftOf: f.check(c, box.x + box.width <= a + eps, "\(el.id) is not left of \(from)")
            case .rightOf: f.check(c, box.x >= a - eps, "\(el.id) is not right of \(from)")
            case .over: f.check(c, box.x <= min(a, b) + eps && box.x + box.width >= max(a, b) - eps, "\(el.id) is not over \(from)..\(e.to ?? "")")
            }
        }
        // A block's frame holds the messages inside it.
        var open: [Int] = []
        for e in model.events {
            if SequenceKinds.isBlockStart(e.kind) {
                open.append(e.index)
            } else if SequenceKinds.isBlockEnd(e.kind) {
                if !open.isEmpty { open.removeLast() }
            } else if e.kind.isMessage {
                guard let el = els[e.elementId ?? ""] else { continue }
                let line = InvariantChecks.shapeBounds(el.hitShape)
                for b in open {
                    guard let frame = els["block:\(b)"] else { continue }
                    f.check(c, InvariantChecks.contains(frame.bounds, line, eps), "\(el.id) \(line) is outside its block block:\(b) \(frame.bounds)")
                }
            }
        }
    }

    // ---- charts ----

    private static func pie(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .pie(let model) = c.model else { return }
        let els = byId(scene)
        guard let circle = scene.ops.lazy.compactMap({ op -> DrawOp.Ellipse? in if case .ellipse(let e) = op { return e } else { return nil } }).first else {
            f.add(c, "no outer circle")
            return
        }
        let cx = circle.centerX
        let cy = circle.centerY
        var sum = 0.0
        for s in model.sections { sum += s.value }
        var drawnSum = 0.0
        for s in model.sections where s.value / sum * 100.0 >= 1.0 { drawnSum += s.value }
        var total = 0.0
        for s in model.sections {
            guard let el = els[s.elementId] else { continue }
            let span: Double
            switch el.hitShape {
            case .ellipse: span = 2.0 * Double.pi
            case .polygon(let p): span = sweep(p.points, cx, cy)
            default: span = 0.0
            }
            // Mermaid draws slices of at least 1% only; the rest have their legend row alone.
            if s.value / sum * 100.0 < 1.0 {
                if case .roundedRect = el.hitShape {} else { f.add(c, "\(el.id) under 1% has a slice") }
                continue
            }
            let expected = 2.0 * Double.pi * s.value / drawnSum
            f.check(c, abs(span - expected) < 1e-6, "\(el.id)'s slice spans \(span), not \(expected)")
            total += span
        }
        f.check(c, drawnSum == 0.0 || abs(total - 2.0 * Double.pi) < 1e-6, "the slices span \(total), not a full turn")
        // The legend lists the sections top to bottom in order.
        let legend = model.sections.compactMap { els[$0.elementId]?.labelBounds }
        if legend.count > 1 {
            for i in 1..<legend.count { f.check(c, legend[i].y > legend[i - 1].y, "legend row \(i) is not below row \(i - 1)") }
        }
    }

    /// The angle a slice's outline sweeps around (`cx`, `cy`), its points at the centre left out.
    private static func sweep(_ points: [Point], _ cx: Double, _ cy: Double) -> Double {
        let rim = points.filter { abs($0.x - cx) > 1e-9 || abs($0.y - cy) > 1e-9 }
        var total = 0.0
        if rim.count < 2 { return 0.0 }
        for i in 1..<rim.count {
            let ax = rim[i - 1].x - cx
            let ay = rim[i - 1].y - cy
            let bx = rim[i].x - cx
            let by = rim[i].y - cy
            total += abs(atan2(ax * by - ay * bx, ax * bx + ay * by))
        }
        return total
    }

    private static func gantt(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .gantt(let model) = c.model else { return }
        let els = byId(scene)
        let schedule = GanttSchedule.schedule(model, 0.0).tasks
        // Rows run top to bottom in task order.
        let tasks = model.tasks.compactMap { t in els[t.elementId].map { (t, $0) } }
        if tasks.count > 1 {
            for i in 1..<tasks.count {
                let a = InvariantChecks.shapeBounds(tasks[i - 1].1.hitShape)
                let b = InvariantChecks.shapeBounds(tasks[i].1.hitShape)
                f.check(c, b.y > a.y, "\(tasks[i].1.id) is not below \(tasks[i - 1].1.id)")
            }
        }
        // Bars map time to x by one line (d3's scale rounds to whole points: 1), and sit right of the
        // axis's start; a task after another starts where that one ends, or later.
        var starts: [Double] = []
        var xs: [Double] = []
        var bars: [String: Box] = [:]
        for (k, t) in model.tasks.enumerated() {
            guard let el = els[t.elementId], let bar = rects(groupOps(scene, t.elementId)).first, k < schedule.count else { continue }
            let s = schedule[k]
            if t.milestone { continue }
            starts.append(s.start)
            xs.append(bar.x)
            starts.append(s.renderEnd.isNaN ? s.end : s.renderEnd)
            xs.append(bar.x + bar.width)
            if let id = t.id { bars[id] = Box(bar.x, bar.y, bar.width, bar.height) }
            f.check(c, bar.x >= 0.0 && bar.width >= 0.0 && bar.x + bar.width <= scene.width + eps, "\(el.id)'s bar \(bar.x)..\(bar.x + bar.width) is off the axis")
        }
        linear(c, f, starts, xs, 1.0 + eps, "bars")
        let after = try! NSRegularExpression(pattern: "t(\\d+), after t(\\d+)")
        let ns = c.source as NSString
        for m in after.matches(in: c.source, range: NSRange(location: 0, length: ns.length)) {
            let task = ns.substring(with: m.range(at: 1))
            let before = ns.substring(with: m.range(at: 2))
            guard let tb = bars["t" + task], let bb = bars["t" + before] else { continue }
            f.check(c, tb.x >= bb.x + bb.width - 1.0 - eps, "t\(task) starts at \(tb.x), before t\(before) ends at \(bb.x + bb.width)")
        }
    }

    private static func timeline(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .timeline(let model) = c.model else { return }
        let els = byId(scene)
        noOverlap(c, f, scene.elements.filter { $0.kind == .node }, "periods and events") { $0.bounds }
        var last: Box?
        for p in model.periods {
            guard let period = els[p.elementId]?.bounds else { continue }
            if let l = last { f.check(c, period.x > l.x, "\(p.elementId) is not right of the period before it") }
            last = period
            var above = period
            for e in p.events {
                guard let event = els[e.elementId]?.bounds else { continue }
                f.check(c, event.y >= above.y + above.height - eps, "\(e.elementId) is not below what comes before it in \(p.elementId)")
                f.check(c, abs(centerX(event) - centerX(period)) < eps, "\(e.elementId) is not under \(p.elementId)")
                above = event
            }
        }
        readingOrder(c, f, scene, model.periods.flatMap { p in [p.elementId] + p.events.map(\.elementId) }, "periods, each with its events")
    }

    private static func journey(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .journey(let model) = c.model else { return }
        let els = byId(scene)
        let tasks = model.tasks.compactMap { t in els[t.elementId].map { (t, $0) } }
        noOverlap(c, f, tasks.map(\.1), "tasks")
        if tasks.count > 1 {
            for i in 1..<tasks.count {
                let a = InvariantChecks.shapeBounds(tasks[i - 1].1.hitShape)
                let b = InvariantChecks.shapeBounds(tasks[i].1.hitShape)
                f.check(c, b.x > a.x, "\(tasks[i].1.id) is not right of the task before it")
            }
        }
        // The face sits higher for a higher score: one line, 30 points a score step (Mermaid's).
        var scores: [Double] = []
        var faces: [Double] = []
        for (t, el) in tasks {
            guard let face = ellipses(groupOps(scene, el.id)).max(by: { $0.radiusX < $1.radiusX }) else { continue }
            scores.append(t.score)
            faces.append(face.centerY)
        }
        linear(c, f, scores, faces, eps, "faces", decreasing: true)
        readingOrder(c, f, scene, model.tasks.map(\.elementId), "tasks")
    }

    private static func quadrant(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .quadrant(let model) = c.model else { return }
        let els = byId(scene)
        let quadrants = (1...4).compactMap { els["quadrant:\($0)"]?.bounds }
        if quadrants.count < 4 { return }
        let left = quadrants.map(\.x).min()!
        let top = quadrants.map(\.y).min()!
        let right = quadrants.map { $0.x + $0.width }.max()!
        let bottom = quadrants.map { $0.y + $0.height }.max()!
        // Each point's dot is where its x and y put it in the plot: x from the left, y from the bottom.
        for p in model.points {
            guard let dot = ellipses(groupOps(scene, p.elementId)).first else { continue }
            let x = left + p.x * (right - left)
            let y = bottom - p.y * (bottom - top)
            f.check(c, abs(dot.centerX - x) < 1e-6 && abs(dot.centerY - y) < 1e-6, "\(p.elementId) (\(p.x), \(p.y)) is at (\(dot.centerX), \(dot.centerY)), not (\(x), \(y))")
        }
    }

    private static func xyChart(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .xyChart(let model) = c.model else { return }
        let els = byId(scene)
        let horizontal = (model.orientation ?? model.settings.chartOrientation) == .horizontal
        // A bar's length and a line point's place follow its value by one line, for every series.
        var values: [Double] = []
        var lengths: [Double] = []
        var linePoints: [Double] = []
        var lineValues: [Double] = []
        for (s, plot) in model.plots.enumerated() {
            if plot.kind == .bar {
                for (i, d) in plot.data.enumerated() {
                    guard let v = d.value, let bar = rects(groupOps(scene, "plot:\(s):\(i)")).first else { continue }
                    values.append(v)
                    lengths.append(horizontal ? bar.width : bar.height)
                }
            } else {
                guard case .polyline(let line) = els["plot:\(s)"]?.hitShape else { continue }
                var k = 0
                for d in plot.data {
                    guard let v = d.value else { continue }
                    if k >= line.points.count { break }
                    lineValues.append(v)
                    linePoints.append(horizontal ? line.points[k].x : line.points[k].y)
                    k += 1
                }
                // Categories run left to right (top to bottom when horizontal).
                if line.points.count > 1 {
                    for j in 1..<line.points.count {
                        let a = line.points[j - 1]
                        let b = line.points[j]
                        f.check(c, horizontal ? b.y > a.y : b.x > a.x, "plot:\(s)'s points are not in category order")
                    }
                }
            }
        }
        linear(c, f, values, lengths, 1e-6, "bars")
        linear(c, f, lineValues, linePoints, 1e-6, "line points", decreasing: !horizontal)
    }

    private static func radar(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .radar(let model) = c.model else { return }
        let els = byId(scene)
        // Each curve's points sit on their axes, as far out as their values (one scale for all curves).
        var values: [Double] = []
        var radii: [Double] = []
        let polygons = model.curves.compactMap { curve -> (RadarCurve, [Point])? in
            guard case .polygon(let p) = els[curve.elementId]?.hitShape else { return nil }
            return (curve, p.points)
        }
        if polygons.isEmpty { return }
        // The centre: where the axis lines start.
        guard let center = radarCenter(scene, model) else { return }
        for (curve, points) in polygons {
            if points.count != curve.entries.count {
                f.add(c, "\(curve.elementId) has \(points.count) points for \(curve.entries.count) values")
                continue
            }
            for (i, p) in points.enumerated() {
                values.append(curve.entries[i])
                radii.append(((p.x - center.x) * (p.x - center.x) + (p.y - center.y) * (p.y - center.y)).squareRoot())
            }
        }
        linear(c, f, values, radii, 1e-6, "curve points")
    }

    /// Where the radar's axis lines start: the first point of the path in axis 0's group.
    private static func radarCenter(_ scene: Scene, _ model: RadarModel) -> Point? {
        guard let axis = model.axes.first else { return nil }
        for op in groupOps(scene, axis.elementId) {
            if case .path(let p) = op, case .moveTo(let x, let y)? = p.commands.first { return Point(x, y) }
        }
        return nil
    }

    private static func sankey(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .sankey(let model) = c.model else { return }
        let els = byId(scene)
        var inflow = [Double](repeating: 0.0, count: model.nodes.count)
        var outflow = [Double](repeating: 0.0, count: model.nodes.count)
        for l in model.links {
            outflow[l.source] += l.value
            inflow[l.target] += l.value
        }
        // A node is as tall as its larger flow, a link as wide as its value, on one scale.
        var values: [Double] = []
        var sizes: [Double] = []
        var boxes: [Int: Box] = [:]
        for (i, n) in model.nodes.enumerated() {
            guard let el = els[n.elementId] else { continue }
            let box = InvariantChecks.shapeBounds(el.hitShape)
            boxes[i] = box
            values.append(max(inflow[i], outflow[i]))
            sizes.append(box.height)
        }
        // Mermaid draws a link at least 1 wide (`Math.max(1, d.width)`): one drawn 1 wide is checked below to be
        // at most 1 on the scale, not on it (a small value on a phone's narrower scale).
        var thin: [Double] = []
        for l in model.links {
            guard let el = els[l.elementId], case .polyline(let line) = el.hitShape else { continue }
            if 2.0 * line.halfWidth == 1.0 {
                thin.append(l.value)
            } else {
                values.append(l.value)
                sizes.append(2.0 * line.halfWidth)
            }
            // A link runs from its source's right side to its target's left side.
            guard let a = boxes[l.source], let b = boxes[l.target], let p = line.points.first, let q = line.points.last else { continue }
            f.check(c, abs(p.x - (a.x + a.width)) < 1e-6 && abs(q.x - b.x) < 1e-6, "\(el.id) runs from \(p.x) to \(q.x), not \(a.x + a.width) to \(b.x)")
            f.check(c, p.y >= a.y - 1e-6 && p.y <= a.y + a.height + 1e-6 && q.y >= b.y - 1e-6 && q.y <= b.y + b.height + 1e-6, "\(el.id) leaves or reaches its node outside it")
        }
        // Proportional: a straight line through 0.
        values.append(0.0)
        sizes.append(0.0)
        linear(c, f, values, sizes, 1e-6, "node heights and link widths")
        var top = 0
        for i in values.indices where values[i] > values[top] { top = i }
        if values[top] > 0.0 {
            let scale = sizes[top] / values[top]
            for v in thin { f.check(c, v * scale <= 1.0 + 1e-6, "node heights and link widths: value \(v) drawn 1 wide, \(v * scale) on the scale") }
        }
    }

    private static func packet(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .packet(let model) = c.model else { return }
        // Each row's pieces, in bit order, as drawn: one rectangle each in its field's group.
        var pieces: [(String, Double)] = []
        for row in model.rows { for block in row { pieces.append((model.fields[block.field].elementId, block.end - block.start + 1.0)) } }
        var drawnRects: [String: [DrawOp.Rect]] = [:]
        for fl in model.fields { drawnRects[fl.elementId] = rects(groupOps(scene, fl.elementId)) }
        var drawn: [(Box, Double)] = []
        for (id, bits) in pieces {
            guard var list = drawnRects[id] else { continue }
            if list.isEmpty {
                f.add(c, "\(id) has fewer pieces drawn than its rows hold")
                break
            }
            let r = list.removeFirst()
            drawnRects[id] = list
            drawn.append((Box(r.x, r.y, r.width, r.height), bits))
        }
        for i in drawn.indices {
            for j in (i + 1)..<drawn.count { f.check(c, !InvariantChecks.overlap(drawn[i].0, drawn[j].0), "pieces \(i) and \(j) overlap") }
        }
        // Bit order: each piece is right of the one before on its row (left of it, descending), or on a later row.
        let sign = model.descending ? -1.0 : 1.0
        if drawn.count > 1 {
            for i in 1..<drawn.count {
                let a = drawn[i - 1].0
                let b = drawn[i].0
                f.check(c, b.y > a.y + eps || (abs(b.y - a.y) < eps && sign * (b.x - a.x) > 0.0), "piece \(i) \(b) does not follow piece \(i - 1) \(a)")
            }
        }
        // A piece is as wide as its bits, on one scale.
        linear(c, f, drawn.map(\.1), drawn.map(\.0.width), 1e-6, "piece widths")
        readingOrder(c, f, scene, model.fields.map(\.elementId), "fields")
    }

    private static func info(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .info(let model) = c.model else { return }
        // One element, the version, drawn whole inside the canvas as `v` and the version.
        f.check(c, scene.elements.count == 1 && scene.elements.first?.id == model.elementId, "the version is not the one element")
        var texts: [DrawOp.Text] = []
        for op in groupOps(scene, model.elementId) { if case .text(let t) = op { texts.append(t) } }
        f.check(c, texts.count == 1 && texts.first?.text == "v" + model.version, "the version text is not drawn once")
        for t in texts {
            f.check(
                c, t.box.x >= 0.0 && t.box.y >= 0.0 && t.box.x + t.box.width <= scene.width && t.box.y + t.box.height <= scene.height,
                "the version text \(t.box) leaves the \(scene.width) by \(scene.height) canvas"
            )
        }
        readingOrder(c, f, scene, [model.elementId], "the version")
    }

    private static func kanban(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .kanban(let model) = c.model else { return }
        let els = byId(scene)
        var last: Box?
        for col in model.columns {
            guard let column = els[col.item.elementId] else { continue }
            if let l = last { f.check(c, column.bounds.x >= l.x + l.width - eps, "\(column.id) is not right of the column before it") }
            last = column.bounds
            var above: Box?
            for card in col.cards {
                guard let el = els[card.elementId] else { continue }
                f.check(c, InvariantChecks.contains(column.bounds, el.bounds), "\(el.id) is outside its column \(column.id)")
                if let a = above { f.check(c, el.bounds.y >= a.y + a.height - eps, "\(el.id) is not below the card before it") }
                above = el.bounds
            }
        }
        readingOrder(c, f, scene, model.columns.flatMap { col in [col.item.elementId] + col.cards.map(\.elementId) }, "columns, each with its cards")
    }

    private static func ishikawa(_ c: InvariantCase, _ scene: Scene, _ f: Failures) {
        guard case .ishikawa(let model) = c.model else { return }
        let els = byId(scene)
        // Every node is drawn, inside the canvas, and read in source order: the effect, then its causes.
        for n in model.nodes {
            let el = els[n.elementId]
            f.check(c, el != nil, "\(n.elementId) is not in the scene")
            guard let el else { continue }
            let b = el.bounds
            f.check(c, b.x >= -eps && b.y >= -eps && b.x + b.width <= scene.width + eps && b.y + b.height <= scene.height + eps, "\(el.id) \(b) is outside the canvas")
        }
        readingOrder(c, f, scene, model.nodes.map(\.elementId), "the effect, then the causes in source order")
    }
}
