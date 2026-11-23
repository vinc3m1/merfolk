package com.makeramen.merfolk.core

// The requirement diagram model: preview tier. Port changes line by line to RequirementModel.swift.
//
// The model keeps what Mermaid 12.2.0's RequirementDB holds after a parse (diagrams/requirement/
// requirementDb.ts): the requirements and the elements, each by name in the order first declared (a
// name declared again keeps its first fields), with the classes and styles the database gave them;
// the relationships in source order; the classDefs; the direction and the accessibility texts. Element
// ids come from the source (names, the relationship's place), which a line appended later never changes.

/**
 * A requirement (`requirement`, `functionalRequirement`, … `designConstraint`).
 *
 * @property name its name, as written (a quoted name without its quotes).
 * @property elementId the scene element's id: `requirement:` + [name].
 * @property type Mermaid's name for the kind: `Requirement`, `Functional Requirement`, `Interface
 *   Requirement`, `Performance Requirement`, `Physical Requirement` or `Design Constraint`.
 * @property requirementId the `id:` field, `""` for none.
 * @property text the `text:` field, `""` for none; Mermaid draws it as Markdown.
 * @property risk the `risk:` field as Mermaid names it (`Low`, `Medium`, `High`), `""` for none.
 * @property verifyMethod the `verifymethod:` field (`Analysis`, `Demonstration`, `Inspection`,
 *   `Test`), `""` for none.
 * @property classes its classes, `default` first, as Mermaid's database lists them.
 * @property styles its style declarations (`fill:#f9f`), from `style` and from its classes, in the
 *   order Mermaid's database added them.
 */
@MerfolkPreview
public class Requirement internal constructor(
    public val name: String,
    public val elementId: String,
    public val type: String,
    public val requirementId: String,
    public val text: String,
    public val risk: String,
    public val verifyMethod: String,
    public val classes: List<String>,
    public val styles: List<String>,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is Requirement && name == other.name && elementId == other.elementId && type == other.type &&
            requirementId == other.requirementId && text == other.text && risk == other.risk &&
            verifyMethod == other.verifyMethod && classes == other.classes && styles == other.styles && range == other.range

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + type.hashCode()
        result = 31 * result + requirementId.hashCode()
        result = 31 * result + text.hashCode()
        result = 31 * result + risk.hashCode()
        result = 31 * result + verifyMethod.hashCode()
        result = 31 * result + classes.hashCode()
        result = 31 * result + styles.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "Requirement($elementId, $type)"
}

/**
 * An element (`element`): [name], [type] and [docRef] (`""` for none), its [classes] and [styles] as
 * for a [Requirement]. [elementId] is `element:` + [name].
 */
@MerfolkPreview
public class RequirementElement internal constructor(
    public val name: String,
    public val elementId: String,
    public val type: String,
    public val docRef: String,
    public val classes: List<String>,
    public val styles: List<String>,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is RequirementElement && name == other.name && elementId == other.elementId && type == other.type &&
            docRef == other.docRef && classes == other.classes && styles == other.styles && range == other.range

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + type.hashCode()
        result = 31 * result + docRef.hashCode()
        result = 31 * result + classes.hashCode()
        result = 31 * result + styles.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "RequirementElement($elementId)"
}

/**
 * A relationship from [source] to [target] (names, as written; `a <- copies - b` is from `b` to `a`):
 * [type] is `contains`, `copies`, `derives`, `satisfies`, `verifies`, `refines` or `traces`.
 * [elementId] is `relationship:` + its place among the relationships (0 first).
 */
@MerfolkPreview
public class RequirementRelationship internal constructor(
    public val type: String,
    public val source: String,
    public val target: String,
    public val elementId: String,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is RequirementRelationship && type == other.type && source == other.source && target == other.target &&
            elementId == other.elementId && range == other.range

    override fun hashCode(): Int {
        var result = type.hashCode()
        result = 31 * result + source.hashCode()
        result = 31 * result + target.hashCode()
        result = 31 * result + elementId.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "RequirementRelationship($source -$type-> $target)"
}

/** A `classDef`: its [id], [styles], and the [textStyles] Mermaid's database keeps (those with `color`, `fill` as `bgFill`). */
@MerfolkPreview
public class RequirementClassDef internal constructor(
    public val id: String,
    public val styles: List<String>,
    public val textStyles: List<String>,
) {
    override fun equals(other: Any?): Boolean =
        other is RequirementClassDef && id == other.id && styles == other.styles && textStyles == other.textStyles

    override fun hashCode(): Int = 31 * (31 * id.hashCode() + styles.hashCode()) + textStyles.hashCode()

    override fun toString(): String = "RequirementClassDef($id)"
}

/**
 * A requirement diagram (`requirementDiagram`): [requirements] and [elements] in the order first
 * declared, [relationships] in source order, [classDefs] in first-definition order, the [direction]
 * (`TB` unless a `direction` statement says otherwise), `accTitle`, `accDescr`, the frontmatter `title`
 * and the source's `themeVariables`.
 */
@MerfolkPreview
public class RequirementModel internal constructor(
    override val direction: FlowDirection,
    public val requirements: List<Requirement>,
    public val elements: List<RequirementElement>,
    public val relationships: List<RequirementRelationship>,
    public val classDefs: List<RequirementClassDef> = emptyList(),
    public val accTitle: String? = null,
    public val accDescr: String? = null,
    public val title: String? = null,
    public val themeVariables: List<ThemeVariable> = emptyList(),
) : DiagramModel {
    override val isEmpty: Boolean
        get() = requirements.isEmpty() && elements.isEmpty()

    override fun equals(other: Any?): Boolean =
        other is RequirementModel && direction == other.direction && requirements == other.requirements &&
            elements == other.elements && relationships == other.relationships && classDefs == other.classDefs &&
            accTitle == other.accTitle && accDescr == other.accDescr && title == other.title && themeVariables == other.themeVariables

    override fun hashCode(): Int {
        var result = direction.hashCode()
        result = 31 * result + requirements.hashCode()
        result = 31 * result + elements.hashCode()
        result = 31 * result + relationships.hashCode()
        result = 31 * result + classDefs.hashCode()
        result = 31 * result + (accTitle?.hashCode() ?: 0)
        result = 31 * result + (accDescr?.hashCode() ?: 0)
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + themeVariables.hashCode()
        return result
    }

    override fun toString(): String = "RequirementModel($direction, requirements=$requirements, elements=$elements, relationships=$relationships)"
}
