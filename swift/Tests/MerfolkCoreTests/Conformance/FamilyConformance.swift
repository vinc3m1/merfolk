@_spi(Preview) @testable import MerfolkCore

// What the conformance runner needs from each diagram family, by model type: the `model` object of
// `model.json`, the element ids of `stream.json`, and the `mermaidDb` comparison with Mermaid's
// recorded database. The flowchart's are in Fixtures.swift and MermaidOracle.swift (they predate
// families); each other family has its own file, <Family>Conformance.swift. FamilyConformanceHooks.all
// lists every family's hooks in registry order (Families.all's, as FamilyRegistryTests checks).
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/FamilyConformance.kt.

/// One family's conformance hooks.
protocol FamilyConformance: Sendable {
    /// The family these are the hooks of.
    var family: any DiagramFamily.Type { get }

    /// The family's `model` object in `model.json` (its `type` first: `sequence`, `state`, `class`, `er`, `pie`, `gantt`, `mindmap`, `timeline`, `gitGraph`, `journey`, `quadrant`, `xychart`, `radar`, `sankey`, `block`, `packet`, `architecture`, `kanban`, `requirement`, `c4`, `treemap`).
    func modelJson(_ model: DiagramModel) -> JsonValue

    /// The model's element ids in `stream.json`, in the scene's element-table order.
    func elementIds(_ model: DiagramModel) -> [String]

    /// Compares Mermaid's recorded database `db` (`mermaid-db.json`, written by the family's projection
    /// in tools/oracle/families/) with the strict `model`, adding each difference to `c`: `c`'s `string`
    /// for two strings (equal when Mermaid's is merfolk's as DOMPurify writes it), `bug` for any other
    /// difference.
    func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws
}

enum FamilyConformanceHooks {
    /// Every family's hooks, in registry order.
    static let all: [any FamilyConformance] = [
        FlowchartConformance(),
        SequenceConformance.hooks,
        StateConformance.hooks,
        ClassConformance.hooks,
        ErConformance.hooks,
        PieConformance.hooks,
        GanttConformance.hooks,
        MindmapConformance.hooks,
        TimelineConformance.hooks,
        GitGraphConformance.hooks,
        JourneyConformance.hooks,
        QuadrantConformance.hooks,
        XyChartConformance.hooks,
        RadarConformance.hooks,
        SankeyConformance.hooks,
        BlockConformance.hooks,
        PacketConformance.hooks,
        ArchitectureConformance.hooks,
        KanbanConformance.hooks,
        RequirementConformance.hooks,
        C4Conformance.hooks,
        InfoConformance.hooks,
        IshikawaConformance.hooks,
        EventModelingConformance.hooks,
        TreemapConformance.hooks,
    ]

    /// The hooks for `model`'s family; a stub's for a family with none in `all` (FamilyRegistryTests fails then).
    static func of(_ model: DiagramModel) -> any FamilyConformance {
        for h in all where h.family.owns(model) { return h }
        return StubConformance(family: Families.of(model) ?? FlowchartFamily.self)
    }
}

/// The flowchart's hooks: the code that was there before families.
struct FlowchartConformance: FamilyConformance {
    var family: any DiagramFamily.Type { FlowchartFamily.self }

    func modelJson(_ model: DiagramModel) -> JsonValue {
        guard case .flowchart(let m) = model else { return .null }
        return Fixtures.flowchartModelJson(m)
    }

    func elementIds(_ model: DiagramModel) -> [String] {
        guard case .flowchart(let m) = model else { return [] }
        var ids: [String] = []
        for node in m.nodes { ids.append(node.elementId) }
        for edge in m.edges { ids.append(edge.elementId) }
        for cluster in m.clusters { ids.append(cluster.elementId) }
        return ids
    }

    func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
        guard case .flowchart(let m) = model else {
            c.bug("strict mode has no flowchart model")
            return
        }
        try MermaidOracle.compareModel(db, m, &c)
    }
}

/// The hooks of a family that does not parse yet: no parser makes its model, so none of these runs;
/// a model that did appear would be written as its type alone and differ from any database.
struct StubConformance: FamilyConformance {
    let family: any DiagramFamily.Type

    var type: String { family.diagramType.name }

    func modelJson(_ model: DiagramModel) -> JsonValue { .object(["type": .string(type)]) }

    func elementIds(_ model: DiagramModel) -> [String] { [] }

    func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
        c.bug("merfolk models none of the \(type) diagram yet")
    }
}
