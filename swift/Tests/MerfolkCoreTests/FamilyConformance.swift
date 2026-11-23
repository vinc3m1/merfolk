@_spi(Preview) @testable import MerfolkCore

// What the conformance runner needs from each diagram family, by model type: the `model` object of
// `model.json`, the element ids of `stream.json`, and the `mermaidDb` comparison with Mermaid's
// recorded database. The flowchart's are in Fixtures.swift and MermaidOracle.swift (they predate
// families); each other family has its own file, <Family>Conformance.swift, which its agent fills in.
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/FamilyConformance.kt.

/// One family's conformance hooks.
protocol FamilyConformance {
    /// The family's `model` object in `model.json` (its `type` first: `sequence`, `state`, `class`, `er`, `pie`, `gantt`, `mindmap`, `timeline`, `gitGraph`, `journey`, `quadrant`, `xychart`, `radar`, `sankey`, `block`, `packet`, `architecture`, `kanban`, `requirement`, `c4`).
    func modelJson(_ model: DiagramModel) -> JsonValue

    /// The model's element ids in `stream.json`, in the scene's element-table order.
    func elementIds(_ model: DiagramModel) -> [String]

    /// Compares Mermaid's recorded database `db` (`mermaid-db.json`, written by the family's projection
    /// in tools/oracle/families/) with the strict `model`, adding each difference to `c`: `c`'s `bug`
    /// for a real difference, `html` for one only in labels where Mermaid's DOMPurify differs.
    func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws
}

enum FamilyConformanceHooks {
    /// The hooks for `model`'s family.
    static func of(_ model: DiagramModel) -> any FamilyConformance {
        switch model {
        case .flowchart: FlowchartConformance()
        case .sequence: SequenceConformance.hooks
        case .state: StateConformance.hooks
        case .classDiagram: ClassConformance.hooks
        case .er: ErConformance.hooks
        case .pie: PieConformance.hooks
        case .gantt: GanttConformance.hooks
        case .mindmap: MindmapConformance.hooks
        case .timeline: TimelineConformance.hooks
        case .gitGraph: GitGraphConformance.hooks
        case .journey: JourneyConformance.hooks
        case .quadrant: QuadrantConformance.hooks
        case .xyChart: XyChartConformance.hooks
        case .radar: RadarConformance.hooks
        case .sankey: SankeyConformance.hooks
        case .block: BlockConformance.hooks
        case .packet: PacketConformance.hooks
        case .architecture: ArchitectureConformance.hooks
        case .kanban: KanbanConformance.hooks
        case .requirement: RequirementConformance.hooks
        case .c4: C4Conformance.hooks
        }
    }
}

/// The flowchart's hooks: the code that was there before families.
struct FlowchartConformance: FamilyConformance {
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
    let type: String

    func modelJson(_ model: DiagramModel) -> JsonValue { .object(["type": .string(type)]) }

    func elementIds(_ model: DiagramModel) -> [String] { [] }

    func compareDb(_ db: [String: JsonValue], _ model: DiagramModel, _ c: inout MermaidOracle.Comparison) throws {
        c.bug("merfolk models none of the \(type) diagram yet")
    }
}
