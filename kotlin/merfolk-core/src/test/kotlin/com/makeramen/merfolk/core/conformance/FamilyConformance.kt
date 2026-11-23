package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.BlockModel
import com.makeramen.merfolk.core.ArchitectureModel
import com.makeramen.merfolk.core.C4Model
import com.makeramen.merfolk.core.ClassModel
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.ErModel
import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.GanttModel
import com.makeramen.merfolk.core.GitGraphModel
import com.makeramen.merfolk.core.JourneyModel
import com.makeramen.merfolk.core.KanbanModel
import com.makeramen.merfolk.core.MindmapModel
import com.makeramen.merfolk.core.PacketModel
import com.makeramen.merfolk.core.PieModel
import com.makeramen.merfolk.core.QuadrantModel
import com.makeramen.merfolk.core.RadarModel
import com.makeramen.merfolk.core.SankeyModel
import com.makeramen.merfolk.core.RequirementModel
import com.makeramen.merfolk.core.SequenceModel
import com.makeramen.merfolk.core.StateModel
import com.makeramen.merfolk.core.TimelineModel
import com.makeramen.merfolk.core.XyChartModel

// What the conformance runner needs from each diagram family, by model type: the `model` object of
// `model.json`, the element ids of `stream.json`, and the `mermaidDb` comparison with Mermaid's
// recorded database. The flowchart's are in Fixtures.kt and MermaidOracle.kt (they predate families);
// each other family has its own file, <Family>Conformance.kt, which its agent fills in.
// Port changes line by line to swift/Tests/MerfolkCoreTests/FamilyConformance.swift.

/** One family's conformance hooks. */
internal interface FamilyConformance {
    /** The family's `model` object in `model.json` (its `type` first: `sequence`, `state`, `class`, `er`, `pie`, `gantt`, `mindmap`, `timeline`, `gitGraph`, `journey`, `quadrant`, `xychart`, `radar`, `sankey`, `block`, `packet`, `architecture`, `kanban`, `requirement`, `c4`). */
    fun modelJson(model: DiagramModel): JsonValue

    /** The model's element ids in `stream.json`, in the scene's element-table order. */
    fun elementIds(model: DiagramModel): List<String>

    /**
     * Compares Mermaid's recorded database [db] (`mermaid-db.json`, written by the family's projection
     * in tools/oracle/families/) with the strict [model], adding each difference to [c]: [c]'s `bug`
     * for a real difference, `html` for one only in labels where Mermaid's DOMPurify differs.
     */
    fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison)

    companion object {
        /** The hooks for [model]'s family. */
        fun of(model: DiagramModel): FamilyConformance = when (model) {
            is FlowchartModel -> FlowchartConformance
            is SequenceModel -> SequenceConformance
            is StateModel -> StateConformance
            is ClassModel -> ClassConformance
            is ErModel -> ErConformance
            is PieModel -> PieConformance
            is GanttModel -> GanttConformance
            is MindmapModel -> MindmapConformance
            is TimelineModel -> TimelineConformance
            is GitGraphModel -> GitGraphConformance
            is JourneyModel -> JourneyConformance
            is QuadrantModel -> QuadrantConformance
            is XyChartModel -> XyChartConformance
            is RadarModel -> RadarConformance
            is SankeyModel -> SankeyConformance
            is BlockModel -> BlockConformance
            is PacketModel -> PacketConformance
            is ArchitectureModel -> ArchitectureConformance
            is KanbanModel -> KanbanConformance
            is RequirementModel -> RequirementConformance
            is C4Model -> C4Conformance
        }
    }
}

/** The flowchart's hooks: the code that was there before families. */
internal object FlowchartConformance : FamilyConformance {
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
internal abstract class StubConformance(private val type: String) : FamilyConformance {
    override fun modelJson(model: DiagramModel): JsonValue = JsonObject(mapOf("type" to JsonString(type)))

    override fun elementIds(model: DiagramModel): List<String> = emptyList()

    override fun compareDb(db: JsonObject, model: DiagramModel, c: MermaidOracle.Comparison) {
        c.bug("merfolk models none of the $type diagram yet")
    }
}
