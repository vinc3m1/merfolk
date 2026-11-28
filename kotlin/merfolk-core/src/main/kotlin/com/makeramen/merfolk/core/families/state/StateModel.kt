package com.makeramen.merfolk.core

// The state diagram model: preview tier. Port changes line by line to StateModel.swift.
//
// The nodes and edges are what Mermaid 12.2.0's StateDB hands its renderer (`getData()`, after
// `dataFetcher` walked the documents), in its order and with its ids, so the model can be compared
// with Mermaid's database field by field (StateConformance). Shared code only uses [DiagramModel]'s
// members.

/** The shape Mermaid gives a state diagram node (`NodeData.shape`). */
@MerfolkPreview
public enum class StateShape {
    /** `rect`: a state, drawn as a rounded box with its label. */
    RECT,

    /** `rectWithTitle`: a state with descriptions, its label above a rule and the descriptions below. */
    RECT_WITH_TITLE,

    /** `stateStart`: a start state, `[*]` on the left of a transition. */
    START,

    /** `stateEnd`: an end state, `[*]` on the right of a transition. */
    END,

    /** `fork`: `state x <<fork>>`, a bar. */
    FORK,

    /** `join`: `state x <<join>>`, a bar. */
    JOIN,

    /** `choice`: `state x <<choice>>`, a diamond. */
    CHOICE,

    /**
     * `divider`: one concurrency region of a composite state (between `--` lines), a group; also, as
     * Mermaid has it, a `--` that ends a composite's last region, a node of its own that is not drawn.
     */
    DIVIDER,

    /** `roundedWithTitle`: a composite state (`state x { … }`), a group with its label as a title. */
    COMPOSITE,

    /** `note`: a note's box. */
    NOTE,

    /** `noteGroup`: the group Mermaid puts a note in, named after its state (`x----parent`). Not drawn. */
    NOTE_GROUP,
    ;

    /** Mermaid's name for the shape. */
    public val mermaidName: String
        get() = when (this) {
            RECT -> "rect"
            RECT_WITH_TITLE -> "rectWithTitle"
            START -> "stateStart"
            END -> "stateEnd"
            FORK -> "fork"
            JOIN -> "join"
            CHOICE -> "choice"
            DIVIDER -> "divider"
            COMPOSITE -> "roundedWithTitle"
            NOTE -> "note"
            NOTE_GROUP -> "noteGroup"
        }
}

/**
 * One node of a state diagram, as Mermaid's `getData()` has it.
 *
 * @property id Mermaid's id: the state's name, `<scope>_start` and `<scope>_end` for `[*]` (the
 *   scope is `root`, the composite state's id or the concurrency region's), `divider-id-<n>` for a
 *   region a `--` ends and `id-region-<n>` for a composite's last region (Mermaid makes up a random id
 *   for it), `<state>----note-<n>` and `<state>----parent` for a note and its group.
 * @property elementId the scene element's id: `node:` + a name that a stream never changes (a region's
 *   is its composite's and its place among the regions, `node:A/region-2`), or `cluster:` + that name
 *   for a composite state; for a region and a note's group, which have no element, the name they would have.
 * @property shape Mermaid's shape; null for a state that a note named first (Mermaid leaves its shape unset
 *   and draws it as a state).
 * @property label the label as Mermaid holds it (its `<br>` and Markdown are drawn): the first description,
 *   or the id; empty for a region.
 * @property descriptions the other descriptions (`x : text` given more than once), drawn below the label.
 * @property parent the id of the group the node is in: a composite state, a region, or a note's group.
 * @property isGroup a composite state, a region or a note's group.
 * @property direction a group's own direction (its last `direction` statement, else TB); null for others.
 * @property notePosition a note's and its group's position as written (`left of`, `right of`, in any
 *   case: only `left of` puts the note on the left).
 * @property noteFor the id of the state a note is for; null for other nodes.
 * @property classes the classes given with `class` and `:::` at the top level, in order (Mermaid's `cssClasses`
 *   without its own `statediagram-*` names).
 * @property styles the declarations of the last top-level `style` statement naming the state.
 * @property colorIndex the palette slot of a composite state or region (Mermaid's `colorIndex`): null for
 *   other nodes and for a composite given a class or style.
 * @property range the statement that first named the node.
 */
@MerfolkPreview
public class StateNode internal constructor(
    public val id: String,
    public val elementId: String,
    public val shape: StateShape?,
    public val label: String,
    public val descriptions: List<String>,
    public val parent: String?,
    public val isGroup: Boolean,
    public val direction: FlowDirection?,
    public val notePosition: String?,
    public val noteFor: String?,
    public val classes: List<String>,
    public val styles: List<String>,
    public val colorIndex: Int?,
    public val range: SourceRange,
    internal val mermaidClasses: List<String> = emptyList(),
) {
    override fun equals(other: Any?): Boolean =
        other is StateNode && id == other.id && elementId == other.elementId && shape == other.shape && label == other.label &&
            descriptions == other.descriptions && parent == other.parent && isGroup == other.isGroup &&
            direction == other.direction && notePosition == other.notePosition && noteFor == other.noteFor &&
            classes == other.classes && styles == other.styles && colorIndex == other.colorIndex && range == other.range &&
            mermaidClasses == other.mermaidClasses

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + elementId.hashCode()
        result = 31 * result + (shape?.hashCode() ?: 0)
        result = 31 * result + label.hashCode()
        result = 31 * result + descriptions.hashCode()
        result = 31 * result + (parent?.hashCode() ?: 0)
        result = 31 * result + isGroup.hashCode()
        result = 31 * result + (direction?.hashCode() ?: 0)
        result = 31 * result + (notePosition?.hashCode() ?: 0)
        result = 31 * result + (noteFor?.hashCode() ?: 0)
        result = 31 * result + classes.hashCode()
        result = 31 * result + styles.hashCode()
        result = 31 * result + (colorIndex ?: -1)
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "StateNode($id, $shape, \"$label\", parent=$parent)"
}

/**
 * One edge of a state diagram: a transition, or the dashed line from a state to its note.
 *
 * @property elementId the scene element's id: `edge:` + [id].
 * @property id Mermaid's id: `edge<n>` for a transition, `<from>-<to>` for a note's line.
 * @property from the id of the node it starts at; for a note on the left, the note.
 * @property to the id of the node it ends at.
 * @property label the transition's label as Mermaid holds it (empty for none); null for a note's line.
 * @property isNote a note's line: dashed, with no arrowhead.
 * @property range the statement it is from.
 */
@MerfolkPreview
public class StateEdge(
    public val elementId: String,
    public val id: String,
    public val from: String,
    public val to: String,
    public val label: String?,
    public val isNote: Boolean,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is StateEdge && elementId == other.elementId && id == other.id && from == other.from && to == other.to &&
            label == other.label && isNote == other.isNote && range == other.range

    override fun hashCode(): Int {
        var result = elementId.hashCode()
        result = 31 * result + id.hashCode()
        result = 31 * result + from.hashCode()
        result = 31 * result + to.hashCode()
        result = 31 * result + (label?.hashCode() ?: 0)
        result = 31 * result + isNote.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "StateEdge($id, $from -> $to, label=$label)"
}

/** A `classDef`: its declarations, and those that colour text (`color` as `fill`), as Mermaid's `getClasses()` holds them. */
@MerfolkPreview
public class StateClassDef(public val id: String, public val styles: List<String>, public val textStyles: List<String>) {
    override fun equals(other: Any?): Boolean =
        other is StateClassDef && id == other.id && styles == other.styles && textStyles == other.textStyles

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + styles.hashCode()
        result = 31 * result + textStyles.hashCode()
        return result
    }

    override fun toString(): String = "StateClassDef($id, $styles)"
}

/** A `click` statement: the state's id, and the URL and tooltip as written, quotes included. */
@MerfolkPreview
public class StateLink(public val id: String, public val url: String, public val tooltip: String) {
    override fun equals(other: Any?): Boolean = other is StateLink && id == other.id && url == other.url && tooltip == other.tooltip

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + url.hashCode()
        result = 31 * result + tooltip.hashCode()
        return result
    }

    override fun toString(): String = "StateLink($id, $url, $tooltip)"
}

/**
 * A state diagram (`stateDiagram` or `stateDiagram-v2`; Mermaid draws both with the same renderer):
 * states and their descriptions, start and end states, composite states with their own direction,
 * concurrency regions, forks, joins, choices, notes, transitions, `classDef`, `class`, `:::`, `style`,
 * `click`, `direction`, `accTitle` and `accDescr`.
 *
 * @property direction the direction the diagram is drawn in: the last top-level `direction`, else TB.
 * @property nodes every node in Mermaid's order (first mention).
 * @property edges transitions and note lines in Mermaid's order.
 * @property title the frontmatter `title`.
 * @property themeVariables the source's `themeVariables`.
 * @property markdownAutoWrap `markdownAutoWrap`: false keeps labels on the lines they are written on.
 */
@MerfolkPreview
public class StateModel internal constructor(
    override val direction: FlowDirection,
    public val nodes: List<StateNode>,
    public val edges: List<StateEdge>,
    public val classDefs: List<StateClassDef> = emptyList(),
    public val links: List<StateLink> = emptyList(),
    public val accTitle: String? = null,
    public val accDescr: String? = null,
    public val title: String? = null,
    public val themeVariables: List<ThemeVariable> = emptyList(),
    public val markdownAutoWrap: Boolean = true,
    /** Mermaid's `getDirection()`: the first top-level `direction`, else TB (what its database reports). */
    internal val declaredDirection: FlowDirection = direction,
) : DiagramModel {
    override val isEmpty: Boolean
        get() = nodes.isEmpty()

    override fun equals(other: Any?): Boolean =
        other is StateModel && direction == other.direction && nodes == other.nodes && edges == other.edges &&
            classDefs == other.classDefs && links == other.links && accTitle == other.accTitle && accDescr == other.accDescr &&
            title == other.title && themeVariables == other.themeVariables && markdownAutoWrap == other.markdownAutoWrap &&
            declaredDirection == other.declaredDirection

    override fun hashCode(): Int {
        var result = direction.hashCode()
        result = 31 * result + nodes.hashCode()
        result = 31 * result + edges.hashCode()
        result = 31 * result + classDefs.hashCode()
        result = 31 * result + links.hashCode()
        result = 31 * result + (accTitle?.hashCode() ?: 0)
        result = 31 * result + (accDescr?.hashCode() ?: 0)
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + themeVariables.hashCode()
        result = 31 * result + markdownAutoWrap.hashCode()
        return result
    }

    override fun toString(): String = "StateModel($direction, ${nodes.size} nodes, ${edges.size} edges)"
}
