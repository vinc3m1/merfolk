package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagramFamily
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.Families
import com.makeramen.merfolk.core.FlowchartFamily
import com.makeramen.merfolk.core.FlowchartModel

// What the conformance runner needs from each diagram family, by model type: the `model` object of
// `model.json`, the element ids of `stream.json`, and the `mermaidDb` comparison with Mermaid's
// recorded database. The flowchart's are in Fixtures.kt and MermaidOracle.kt (they predate families);
// each other family has its own file, <Family>Conformance.kt. FamilyConformance.ALL lists every
// family's hooks in registry order (Families.ALL's, as FamilyRegistryTest checks).
// Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/FamilyConformance.swift.

/** One family's conformance hooks. */
internal interface FamilyConformance {
    /** The family these are the hooks of. */
    val family: DiagramFamily<*>

    /** The family's `model` object in `model.json` (its `type` first: `sequence`, `state`, `class`, `er`, `pie`, `gantt`, `mindmap`, `timeline`, `gitGraph`, `journey`, `quadrant`, `xychart`, `radar`, `sankey`, `block`, `packet`, `architecture`, `kanban`, `requirement`, `c4`, `info`, `ishikawa`, `eventmodeling`, `treemap`). */
    fun modelJson(model: DiagramModel): JsonValue

    /** The model's element ids in `stream.json`, in the scene's element-table order. */
    fun elementIds(model: DiagramModel): List<String>

    /**
     * Compares Mermaid's recorded database [db] (`mermaid-db.json`, written by the family's projection
     * in tools/oracle/families/) with the strict [model], adding each difference to [c]: [c]'s `string`
     * for two strings (equal when Mermaid's is merfolk's as DOMPurify writes it), `bug` for any other
     * difference.
     */
    fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison)

    companion object {
        /** Every family's hooks, in registry order. */
        val ALL: List<FamilyConformance> = listOf(
            FlowchartConformance,
            SequenceConformance,
            StateConformance,
            ClassConformance,
            ErConformance,
            PieConformance,
            GanttConformance,
            MindmapConformance,
            TimelineConformance,
            GitGraphConformance,
            JourneyConformance,
            QuadrantConformance,
            XyChartConformance,
            RadarConformance,
            SankeyConformance,
            BlockConformance,
            PacketConformance,
            ArchitectureConformance,
            KanbanConformance,
            RequirementConformance,
            C4Conformance,
            InfoConformance,
            IshikawaConformance,
            EventModelingConformance,
            TreemapConformance,
        )

        /** The hooks for [model]'s family; a stub's for a family with none in [ALL] (FamilyRegistryTest fails then). */
        fun of(model: DiagramModel): FamilyConformance {
            for (h in ALL) {
                if (h.family.model(model) != null) return h
            }
            return StubConformance(Families.of(model) ?: FlowchartFamily)
        }
    }
}

/** The flowchart's hooks: the code that was there before families. */
internal object FlowchartConformance : FamilyConformance {
    override val family: DiagramFamily<*> get() = FlowchartFamily

    override fun modelJson(model: DiagramModel): JsonValue = Fixtures.flowchartModelJson(model as FlowchartModel)

    override fun elementIds(model: DiagramModel): List<String> {
        val m = model as FlowchartModel
        val ids = ArrayList<String>()
        for (node in m.nodes) ids.add(node.elementId)
        for (edge in m.edges) ids.add(edge.elementId)
        for (cluster in m.clusters) ids.add(cluster.elementId)
        return ids
    }

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        MermaidOracle.compareModel(db, model as FlowchartModel, c)
    }
}

/**
 * The hooks of a family that does not parse yet: no parser makes its model, so none of these runs;
 * a model that did appear would be written as its type alone and differ from any database.
 */
internal class StubConformance(override val family: DiagramFamily<*>) : FamilyConformance {
    private val type: String get() = family.diagramType.name

    override fun modelJson(model: DiagramModel): JsonValue = JsonObject(mapOf("type" to JsonString(type)))

    override fun elementIds(model: DiagramModel): List<String> = emptyList()

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        c.bug("merfolk models none of the $type diagram yet")
    }
}
