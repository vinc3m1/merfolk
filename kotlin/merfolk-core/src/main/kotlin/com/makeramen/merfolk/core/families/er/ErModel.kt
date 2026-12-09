package com.makeramen.merfolk.core

// The entity relationship diagram model: preview tier. Port changes line by line to ErModel.swift.
//
// The fields are Mermaid 12.2.0's ErDB (diagrams/er/erDb.ts), in its order: entities by first
// mention, relationships in source order, subgraphs in the order their `end` closes them, classDefs
// in first-definition order. Names are kept as written (`#quot;` stays as it is, as Mermaid's
// database holds it after its entity placeholders are turned back).

/**
 * A relationship end's cardinality, as Mermaid's ErDB names it. The symbols and words for each are
 * erDiagram.jison's: [ZERO_OR_ONE] `|o`, `o|`, `zero or one`, `one or zero`; [ZERO_OR_MORE] `}o`,
 * `o{`, `zero or more`, `zero or many`, `many`, `many(0)`, `0+`; [ONE_OR_MORE] `}|`, `|{`,
 * `one or more`, `one or many`, `many(1)`, `1+`; [ONLY_ONE] `||`, `one`, `only one`, `1`;
 * [MD_PARENT] `u`, which Mermaid 12.2.0 parses but draws no marker for.
 */
@MerfolkPreview
public enum class ErCardinality { ZERO_OR_ONE, ZERO_OR_MORE, ONE_OR_MORE, ONLY_ONE, MD_PARENT }

/**
 * One attribute row: its [type] (with a trailing `?` when written), [name], [keys] (`PK`, `FK`,
 * `UK` as written, in order) and [comment] (empty for none).
 */
@MerfolkPreview
public class ErAttribute internal constructor(
    public val type: String,
    public val name: String,
    public val keys: List<String>,
    public val comment: String,
) {
    override fun equals(other: Any?): Boolean =
        other is ErAttribute && type == other.type && name == other.name && keys == other.keys && comment == other.comment

    override fun hashCode(): Int {
        var result = type.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + keys.hashCode()
        result = 31 * result + comment.hashCode()
        return result
    }

    override fun toString(): String = "ErAttribute($type $name" + (if (keys.isEmpty()) "" else " $keys") +
        (if (comment.isEmpty()) "" else " \"$comment\"") + ")"
}

/**
 * An entity: its [name] (as written, without the quotes), [elementId] (`node:` + name), its [alias]
 * (`name["Alias"]`, the text drawn in its header; null for none), its [attributes] in order (every
 * block of the entity adds to them), the [classes] given by `:::` and `class` (Mermaid's `default`
 * class is not listed), its `style` declarations, and the [range] of its first mention.
 */
@MerfolkPreview
public class ErEntity internal constructor(
    public val name: String,
    public val elementId: String,
    public val alias: String?,
    public val attributes: List<ErAttribute>,
    public val classes: List<String>,
    public val styles: List<String>,
    public val range: SourceRange,
) {
    /** What the header shows: the alias, else the name. */
    public val label: String
        get() = alias ?: name

    override fun equals(other: Any?): Boolean =
        other is ErEntity && name == other.name && elementId == other.elementId && alias == other.alias &&
            attributes == other.attributes && classes == other.classes && styles == other.styles && range == other.range

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + elementId.hashCode()
        result = 31 * result + (alias?.hashCode() ?: 0)
        result = 31 * result + attributes.hashCode()
        result = 31 * result + classes.hashCode()
        result = 31 * result + styles.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "ErEntity($elementId" + (if (alias == null) "" else ", alias=$alias") +
        ", attributes=$attributes" + (if (classes.isEmpty()) "" else ", classes=$classes") +
        (if (styles.isEmpty()) "" else ", styles=$styles") + ", $range)"
}

/**
 * A relationship `entityA cardB--cardA entityB : role`. [entityA] and [entityB] are entity names, or
 * the id of a subgraph that existed when it was written (Mermaid then links the subgraph).
 * [cardA] is the cardinality at [entityB]'s end and [cardB] the one at [entityA]'s, as Mermaid names
 * them (`A |o--|{ B` has `cardB` ZERO_OR_ONE and `cardA` ONE_OR_MORE). [identifying] is `--` (or
 * `to`), drawn solid; `..`, `.-`, `-.` and `optionally to` are non-identifying, drawn dashed.
 * [elementId] is `edge:` + entityA + `--` + entityB + `#` and how many relationships between the two
 * came before it, raised past any id an earlier relationship has (names may begin or end with `-`,
 * so `A-` with `B` and `A` with `-B` join to the same text).
 */
@MerfolkPreview
public class ErRelationship internal constructor(
    public val elementId: String,
    public val entityA: String,
    public val entityB: String,
    public val role: String,
    public val cardA: ErCardinality,
    public val cardB: ErCardinality,
    public val identifying: Boolean,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is ErRelationship && elementId == other.elementId && entityA == other.entityA && entityB == other.entityB &&
            role == other.role && cardA == other.cardA && cardB == other.cardB && identifying == other.identifying &&
            range == other.range

    override fun hashCode(): Int {
        var result = elementId.hashCode()
        result = 31 * result + entityA.hashCode()
        result = 31 * result + entityB.hashCode()
        result = 31 * result + role.hashCode()
        result = 31 * result + cardA.hashCode()
        result = 31 * result + cardB.hashCode()
        result = 31 * result + identifying.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String =
        "ErRelationship($elementId, $cardB ${if (identifying) "--" else ".."} $cardA, \"$role\", $range)"
}

/**
 * A subgraph (`subgraph id [title] … end`): its [id], [elementId] (`cluster:` + id), [title], the
 * [members] Mermaid's grammar lists for it (entity names and the ids of the subgraphs inside, but also
 * what other statements inside hand up, such as `classDef` or an accessibility title, as Mermaid's
 * database holds them; a name already in an earlier subgraph is left out), its own [direction] (null
 * for none), its [classes] and `style` declarations, and the [range] from `subgraph` through `end`.
 */
@MerfolkPreview
public class ErSubgraph internal constructor(
    public val id: String,
    public val elementId: String,
    public val title: String,
    public val members: List<String>,
    public val direction: FlowDirection?,
    public val classes: List<String>,
    public val styles: List<String>,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is ErSubgraph && id == other.id && elementId == other.elementId && title == other.title &&
            members == other.members && direction == other.direction && classes == other.classes &&
            styles == other.styles && range == other.range

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + elementId.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + members.hashCode()
        result = 31 * result + (direction?.hashCode() ?: 0)
        result = 31 * result + classes.hashCode()
        result = 31 * result + styles.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "ErSubgraph($elementId, \"$title\", members=$members, direction=$direction, $range)"
}

/**
 * The `er:` settings merfolk draws with, Mermaid 12.2.0's defaults unless the source's configuration
 * sets them: the padding beside an entity's texts ([diagramPadding], Mermaid's name for erBox's
 * column padding), the padding above and below them ([entityPadding]; an entity with attributes
 * takes both 1.25 times, as erBox does), the width a box without attributes is at least
 * ([minEntityWidth]), and the layout's [nodeSpacing] and [rankSpacing] (null,
 * or 0 as Mermaid's `||` reads it, for merfolk's own: 48 and 80).
 */
@MerfolkPreview
public class ErSettings internal constructor(
    public val diagramPadding: Double = 20.0,
    public val entityPadding: Double = 15.0,
    public val minEntityWidth: Double = 100.0,
    public val nodeSpacing: Double? = null,
    public val rankSpacing: Double? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is ErSettings && diagramPadding == other.diagramPadding && entityPadding == other.entityPadding &&
            minEntityWidth == other.minEntityWidth && nodeSpacing == other.nodeSpacing && rankSpacing == other.rankSpacing

    override fun hashCode(): Int {
        var result = diagramPadding.hashCode()
        result = 31 * result + entityPadding.hashCode()
        result = 31 * result + minEntityWidth.hashCode()
        result = 31 * result + (nodeSpacing?.hashCode() ?: 0)
        result = 31 * result + (rankSpacing?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "ErSettings(diagramPadding=$diagramPadding, entityPadding=$entityPadding, minEntityWidth=$minEntityWidth, " +
            "nodeSpacing=$nodeSpacing, rankSpacing=$rankSpacing)"

    internal companion object {
        val DEFAULT = ErSettings()
    }
}

/**
 * An entity relationship diagram (`erDiagram`): [entities], [relationships], [subgraphs] and
 * [classDefs] as Mermaid 12.2.0's ErDB holds them, the [direction] (`direction` outside a subgraph;
 * TB by default), `accTitle`, `accDescr`, the frontmatter `title`, the source's `themeVariables` and
 * the `er:` [settings].
 */
@MerfolkPreview
public class ErModel internal constructor(
    override val direction: FlowDirection,
    public val entities: List<ErEntity>,
    public val relationships: List<ErRelationship>,
    public val subgraphs: List<ErSubgraph> = emptyList(),
    public val classDefs: List<FlowClassDef> = emptyList(),
    public val accTitle: String? = null,
    public val accDescr: String? = null,
    public val title: String? = null,
    public val themeVariables: List<ThemeVariable> = emptyList(),
    public val settings: ErSettings = ErSettings.DEFAULT,
) : DiagramModel {
    override val isEmpty: Boolean
        get() = entities.isEmpty() && subgraphs.isEmpty()

    override fun equals(other: Any?): Boolean =
        other is ErModel && direction == other.direction && entities == other.entities &&
            relationships == other.relationships && subgraphs == other.subgraphs && classDefs == other.classDefs &&
            accTitle == other.accTitle && accDescr == other.accDescr && title == other.title &&
            themeVariables == other.themeVariables && settings == other.settings

    override fun hashCode(): Int {
        var result = direction.hashCode()
        result = 31 * result + entities.hashCode()
        result = 31 * result + relationships.hashCode()
        result = 31 * result + subgraphs.hashCode()
        result = 31 * result + classDefs.hashCode()
        result = 31 * result + (accTitle?.hashCode() ?: 0)
        result = 31 * result + (accDescr?.hashCode() ?: 0)
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + themeVariables.hashCode()
        result = 31 * result + settings.hashCode()
        return result
    }

    override fun toString(): String =
        "ErModel($direction, entities=$entities, relationships=$relationships" +
            (if (subgraphs.isEmpty()) "" else ", subgraphs=$subgraphs") + ")"
}
