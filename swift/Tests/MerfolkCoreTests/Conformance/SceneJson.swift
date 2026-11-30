@_spi(Preview) @testable import MerfolkCore

// `layout.json` and `scene.json` (conformance/README.md, "layout.json and scene.json").
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/SceneJson.kt.

enum SceneJson {
    static func layout(_ planned: PlannedLayout) throws -> JsonValue {
        let model = planned.model
        let layout = planned.layout
        var nodes: [JsonValue] = []
        for i in model.nodes.indices {
            let n = layout.nodes[i]
            nodes.append(
                .object([
                    "id": .string(model.nodes[i].elementId),
                    "centerX": try Json.decimal(n.centerX),
                    "centerY": try Json.decimal(n.centerY),
                    "width": try Json.decimal(n.width),
                    "height": try Json.decimal(n.height),
                ])
            )
        }
        var clusters: [JsonValue] = []
        for j in model.clusters.indices {
            let c = layout.clusters[j]
            clusters.append(
                .object([
                    "id": .string(model.clusters[j].elementId),
                    "box": try box(c.box),
                    "titleX": try Json.decimal(c.titleX),
                    "titleY": try Json.decimal(c.titleY),
                    "titleOverEdges": .bool(c.titleOverEdges),
                    "direction": .string(c.direction.rawValue),
                ])
            )
        }
        var edges: [JsonValue] = []
        for e in model.edges.indices {
            let edge = layout.edges[e]
            var route: PositionedEdge.Route?
            var loop: PositionedEdge.Loop?
            switch edge {
            case .route(let r): route = r
            case .loop(let l): loop = l
            }
            edges.append(
                .object([
                    "id": .string(model.edges[e].elementId),
                    "points": try points(edge.points),
                    "axes": .array((route?.axes ?? []).map { Json.integer($0) }),
                    "sides": .array([Json.integer(route?.startSide ?? -1), Json.integer(route?.endSide ?? -1)]),
                    "loop": loop.map { Json.integer($0.index) } ?? .null,
                    "loopSideways": .bool(loop?.sideways ?? false),
                    "label": try edge.label.map { try box($0) } ?? .null,
                ])
            )
        }
        return .object([
            "width": try Json.decimal(layout.width),
            "height": try Json.decimal(layout.height),
            "nodes": .array(nodes),
            "clusters": .array(clusters),
            "edges": .array(edges),
        ])
    }

    /// `scene.json`. An element's `click` and `tooltip`, and the scene's `accessibility` (its title and
    /// description), are written only when set, so scenes without them are written as before.
    static func scene(_ scene: Scene) throws -> JsonValue {
        var members: [String: JsonValue] = [
            "width": try Json.decimal(scene.width),
            "height": try Json.decimal(scene.height),
            "palettes": .object(["light": palette(scene.light), "dark": palette(scene.dark)]),
            "ops": .array(try scene.ops.map { try op($0) }),
            "elements": .array(
                try scene.elements.map { el in
                    var m: [String: JsonValue] = [
                        "id": .string(el.id),
                        "kind": .string(kind(el.kind)),
                        "bounds": try box(el.bounds),
                        "hitShape": try hitShape(el.hitShape),
                        "labelBounds": try el.labelBounds.map { try box($0) } ?? .null,
                        "accessibilityLabel": .string(el.accessibilityLabel),
                        "accessibilityOrder": Json.integer(el.accessibilityOrder),
                        "parent": el.parent.map { .string($0) } ?? .null,
                        "sourceRange": Fixtures.rangeJson(el.sourceRange),
                    ]
                    if let click = el.click {
                        var c: [String: JsonValue] = [:]
                        if let link = click.link { c["link"] = .string(link) }
                        if let target = click.target { c["target"] = .string(target) }
                        if let callback = click.callback {
                            c["callback"] = .string(callback)
                            c["callbackArgs"] = .array(click.callbackArgs.map { .string($0) })
                        }
                        m["click"] = .object(c)
                    }
                    if let tooltip = el.tooltip { m["tooltip"] = .string(tooltip) }
                    return .object(m)
                }
            ),
            "report": .object([
                "adaptations": .array(scene.report.adaptations.map { .string($0) }),
                "measurerFallback": .bool(scene.report.measurerFallback),
            ]),
        ]
        if let sticky = scene.stickyHeader {
            members["stickyHeader"] = .object([
                "top": try Json.decimal(sticky.top), "bottom": try Json.decimal(sticky.bottom), "ops": .array(try sticky.ops.map { try op($0) }),
            ])
        }
        if let column = scene.stickyColumn {
            var fields: [String: JsonValue] = [
                "left": try Json.decimal(column.left), "right": try Json.decimal(column.right), "ops": .array(try column.ops.map { try op($0) }),
            ]
            if !column.corner.isEmpty { fields["corner"] = .array(try column.corner.map { try op($0) }) }
            members["stickyColumn"] = .object(fields)
        }
        if scene.accessibilityTitle != nil || scene.accessibilityDescription != nil {
            members["accessibility"] = .object([
                "title": scene.accessibilityTitle.map { .string($0) } ?? .null,
                "description": scene.accessibilityDescription.map { .string($0) } ?? .null,
            ])
        }
        return .object(members)
    }

    private static func kind(_ k: ElementKind) -> String {
        switch k {
        case .node: "node"
        case .edge: "edge"
        case .cluster: "cluster"
        }
    }

    private static func palette(_ p: Palette) -> JsonValue {
        var members: [String: JsonValue] = [:]
        for entry in p.entries { members[entry.name] = .string(entry.color.hex()) }
        return .object(members)
    }

    private static func color(_ c: ColorRef?) -> JsonValue {
        switch c {
        case nil: .null
        case .token(let name): .object(["token": .string(name)])
        case .literal(let color): .object(["literal": .string(color.hex())])
        }
    }

    private static func stroke(_ s: Stroke?) throws -> JsonValue {
        guard let s else { return .null }
        var members: [String: JsonValue] = [
            "color": color(s.color),
            "width": try Json.decimal(s.width),
            "dash": .array(try s.dash.map { try Json.decimal($0) }),
        ]
        // Only a gradient stroke has the key, so scenes from before gradients are unchanged.
        if let g = s.gradient {
            members["gradient"] = .object([
                "x1": try Json.decimal(g.x1),
                "y1": try Json.decimal(g.y1),
                "x2": try Json.decimal(g.x2),
                "y2": try Json.decimal(g.y2),
                "from": color(g.from),
                "to": color(g.to),
            ])
        }
        return .object(members)
    }

    private static func op(_ op: DrawOp) throws -> JsonValue {
        switch op {
        case .group(let op):
            return .object(["op": .string("group"), "element": .string(op.elementId), "ops": .array(try op.ops.map { try self.op($0) })])
        case .path(let op):
            return .object([
                "op": .string("path"),
                "commands": .array(try op.commands.map { try command($0) }),
                "fill": color(op.fill),
                "stroke": try stroke(op.stroke),
            ])
        case .rect(let op):
            return .object([
                "op": .string("rect"),
                "x": try Json.decimal(op.x),
                "y": try Json.decimal(op.y),
                "width": try Json.decimal(op.width),
                "height": try Json.decimal(op.height),
                "cornerRadius": try Json.decimal(op.cornerRadius),
                "fill": color(op.fill),
                "stroke": try stroke(op.stroke),
            ])
        case .ellipse(let op):
            return .object([
                "op": .string("ellipse"),
                "centerX": try Json.decimal(op.centerX),
                "centerY": try Json.decimal(op.centerY),
                "radiusX": try Json.decimal(op.radiusX),
                "radiusY": try Json.decimal(op.radiusY),
                "fill": color(op.fill),
                "stroke": try stroke(op.stroke),
            ])
        case .text(let op):
            return try text(op)
        }
    }

    /// A text op. `spans` is written only when there are some, `direction` only when it is not
    /// `auto`, a line's `rtl` only when true and `rotation` only when set, so files from before
    /// these existed stay as they were.
    private static func text(_ op: DrawOp.Text) throws -> JsonValue {
        var members: [String: JsonValue] = [:]
        members["op"] = .string("text")
        members["text"] = .string(op.text)
        members["size"] = try Json.decimal(op.size)
        members["weight"] = Json.integer(op.weight)
        members["color"] = color(op.color)
        members["box"] = try box(op.box)
        members["lines"] = .array(
            try op.lines.map { line in
                var l: [String: JsonValue] = [:]
                l["start"] = Json.integer(line.start)
                l["end"] = Json.integer(line.end)
                l["x"] = try Json.decimal(line.x)
                l["baseline"] = try Json.decimal(line.baseline)
                l["width"] = try Json.decimal(line.width)
                if line.rtl { l["rtl"] = .bool(true) }
                if line.hyphen { l["hyphen"] = .bool(true) }
                return .object(l)
            }
        )
        if !op.spans.isEmpty { members["spans"] = .array(op.spans.map { span($0) }) }
        switch op.direction {
        case .auto: break
        case .ltr: members["direction"] = .string("ltr")
        case .rtl: members["direction"] = .string("rtl")
        }
        if let r = op.rotation {
            members["rotation"] = .object(["degrees": try Json.decimal(r.degrees), "x": try Json.decimal(r.pivotX), "y": try Json.decimal(r.pivotY)])
        }
        return .object(members)
    }

    static func span(_ span: TextSpan) -> JsonValue {
        .object([
            "start": Json.integer(span.start),
            "end": Json.integer(span.end),
            "weight": Json.integer(span.style.weight),
            "italic": .bool(span.style.italic),
            "role": .string(span.style.role == .monospace ? "monospace" : "body"),
        ])
    }

    private static func command(_ c: PathCommand) throws -> JsonValue {
        switch c {
        case .moveTo(let x, let y): .object(["cmd": .string("M"), "x": try Json.decimal(x), "y": try Json.decimal(y)])
        case .lineTo(let x, let y): .object(["cmd": .string("L"), "x": try Json.decimal(x), "y": try Json.decimal(y)])
        case .cubicTo(let x1, let y1, let x2, let y2, let x, let y):
            .object([
                "cmd": .string("C"),
                "x1": try Json.decimal(x1),
                "y1": try Json.decimal(y1),
                "x2": try Json.decimal(x2),
                "y2": try Json.decimal(y2),
                "x": try Json.decimal(x),
                "y": try Json.decimal(y),
            ])
        case .close: .object(["cmd": .string("Z")])
        }
    }

    private static func hitShape(_ h: HitShape) throws -> JsonValue {
        switch h {
        case .roundedRect(let h):
            .object(["type": .string("roundedRect"), "box": try box(h.box), "cornerRadius": try Json.decimal(h.cornerRadius)])
        case .ellipse(let h):
            .object([
                "type": .string("ellipse"),
                "centerX": try Json.decimal(h.centerX),
                "centerY": try Json.decimal(h.centerY),
                "radiusX": try Json.decimal(h.radiusX),
                "radiusY": try Json.decimal(h.radiusY),
            ])
        case .polygon(let h): .object(["type": .string("polygon"), "points": try points(h.points)])
        case .polyline(let h):
            .object(["type": .string("polyline"), "points": try points(h.points), "halfWidth": try Json.decimal(h.halfWidth)])
        }
    }

    private static func points(_ list: [Point]) throws -> JsonValue {
        .array(try list.map { .object(["x": try Json.decimal($0.x), "y": try Json.decimal($0.y)]) })
    }

    private static func box(_ b: Box) throws -> JsonValue {
        .object(["x": try Json.decimal(b.x), "y": try Json.decimal(b.y), "width": try Json.decimal(b.width), "height": try Json.decimal(b.height)])
    }
}
