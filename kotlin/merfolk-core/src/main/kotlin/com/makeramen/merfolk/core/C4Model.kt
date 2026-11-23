package com.makeramen.merfolk.core

// The C4 diagram model: preview tier. Port changes line by line to C4Model.swift.
//
// The fields are what Mermaid 12.2.0's C4 database (diagrams/c4/c4Db.ts) holds after a parse: every
// element, boundary and relationship as the JavaScript object it builds, key by key, because a
// `$key="value"` argument can set any key on it (`$sprite`, `$tags`, `$link`, a colour, `$alias`, a
// key nothing reads), and a positional argument keeps the shape it was written in (a `$key` where a
// text belongs is stored whole). Texts are as written, with Mermaid's entity placeholders turned back
// into the source's `#name;` (as the oracle's projection does).

/** The shape of a [C4Value], as JavaScript holds it. */
@MerfolkPreview
public enum class C4ValueForm {
    /** A string: an alias, a colour, `$sprite`, a relationship's `type`. */
    STRING,

    /** `{text: string}`: a label, description, technology or boundary type. */
    TEXT,

    /** `{key: value}`: a `$key="value"` argument stored whole where a positional one belongs. */
    OBJECT,

    /** `{text: {key: value}}`: such an argument where a text belongs (`Person(a, $label="L")`). */
    TEXT_OBJECT,

    /** A number: a relationship's offset after `parseInt` (NaN when it reads none). */
    NUMBER,

    /** A boolean: the root `wrap` setting, which every element and relationship records. */
    BOOLEAN,
}

/**
 * One value of a C4 element, boundary or relationship: [form], the string [text] (the value of a
 * string, a text, an object's or a text object's inner value; `true` or `false` for a boolean), [key]
 * (an object's key, else empty) and [number] (for a number). Two objects are the same JavaScript value
 * only when they are the same argument ([serial]): the database finds an element by `===`.
 */
@MerfolkPreview
public class C4Value internal constructor(
    public val form: C4ValueForm,
    public val text: String,
    public val key: String = "",
    public val number: Double = 0.0,
    internal val serial: Int = 0,
) {
    /** The string of a [C4ValueForm.STRING], or null. */
    public val string: String?
        get() = if (form == C4ValueForm.STRING) text else null

    /** The text of a [C4ValueForm.TEXT] (`{text}` with a string inside), or null. */
    public val plainText: String?
        get() = if (form == C4ValueForm.TEXT) text else null

    /** JavaScript's `===`: strings by content, numbers by value (NaN is never equal), objects by identity. */
    internal fun same(other: C4Value?): Boolean {
        if (other == null || other.form != form) return false
        return when (form) {
            C4ValueForm.STRING, C4ValueForm.BOOLEAN -> text == other.text
            C4ValueForm.NUMBER -> number == other.number
            else -> serial == other.serial
        }
    }

    override fun equals(other: Any?): Boolean =
        other is C4Value && form == other.form && text == other.text && key == other.key &&
            number.toBits() == other.number.toBits() && serial == other.serial

    override fun hashCode(): Int {
        var result = form.hashCode()
        result = 31 * result + text.hashCode()
        result = 31 * result + key.hashCode()
        result = 31 * result + number.toBits().hashCode()
        result = 31 * result + serial
        return result
    }

    override fun toString(): String = when (form) {
        C4ValueForm.STRING -> "\"$text\""
        C4ValueForm.TEXT -> "{text: \"$text\"}"
        C4ValueForm.OBJECT -> "{$key: \"$text\"}"
        C4ValueForm.TEXT_OBJECT -> "{text: {$key: \"$text\"}}"
        C4ValueForm.NUMBER -> JsNumber.string(number)
        C4ValueForm.BOOLEAN -> text
    }

    internal companion object {
        fun str(s: String): C4Value = C4Value(C4ValueForm.STRING, s)

        fun text(s: String): C4Value = C4Value(C4ValueForm.TEXT, s)

        fun number(d: Double): C4Value = C4Value(C4ValueForm.NUMBER, "", "", d)

        fun bool(b: Boolean): C4Value = C4Value(C4ValueForm.BOOLEAN, if (b) "true" else "false")
    }
}

/** One key of a C4 element, boundary or relationship and its [value]. */
@MerfolkPreview
public class C4Field internal constructor(public val name: String, public val value: C4Value) {
    override fun equals(other: Any?): Boolean = other is C4Field && name == other.name && value == other.value

    override fun hashCode(): Int = 31 * name.hashCode() + value.hashCode()

    override fun toString(): String = "$name=$value"
}

/**
 * What a C4 element, boundary and relationship share: their [fields] in the order the database first
 * set them, and readers for the ones the renderer uses.
 */
@MerfolkPreview
public abstract class C4Record internal constructor(public val fields: List<C4Field>) {
    /** The value of [name], or null when the database never set it. */
    public fun field(name: String): C4Value? {
        for (f in fields) if (f.name == name) return f.value
        return null
    }

    /** [name] as a string ([C4ValueForm.STRING]), or null. */
    public fun string(name: String): String? = field(name)?.string

    /** [name] as a text (`{text}` with a string), or null. */
    public fun text(name: String): String? = field(name)?.plainText

    /** `alias` when it is a string (an alias written as `$key="value"` is an object), else null. */
    public val alias: String?
        get() = string("alias")

    /** The label's text: `label.text` when it is a string, else empty. */
    public val label: String
        get() = text("label") ?: ""

    /** The description's text, or null when there is none (or it is not a string). */
    public val descr: String?
        get() = text("descr")
}

/**
 * A person, system, container or component ([kind], Mermaid's `typeC4Shape`: `person`,
 * `external_system_db`, `container_queue`, …), with its [elementId] (`element:` + its alias, or
 * `element:#` + its index for an alias that is not a string) and the [range] of the statement that
 * declared it first.
 */
@MerfolkPreview
public class C4Element internal constructor(
    public val elementId: String,
    fields: List<C4Field>,
    public val range: SourceRange,
) : C4Record(fields) {
    /** Mermaid's `typeC4Shape.text`, or empty. */
    public val kind: String
        get() = text("typeC4Shape") ?: ""

    /** `techn.text` (containers and components), or null. */
    public val techn: String?
        get() = text("techn")

    override fun equals(other: Any?): Boolean =
        other is C4Element && elementId == other.elementId && fields == other.fields && range == other.range

    override fun hashCode(): Int = 31 * (31 * elementId.hashCode() + fields.hashCode()) + range.hashCode()

    override fun toString(): String = "C4Element($elementId, $fields)"
}

/**
 * A boundary or deployment node ([elementId] `boundary:` + its alias, or `boundary:#` + its index), or
 * the unnamed `global` boundary the database starts with (index 0, [elementId] `boundary:global`,
 * never drawn), with the [range] of the statement that opened it first.
 */
@MerfolkPreview
public class C4Boundary internal constructor(
    public val elementId: String,
    fields: List<C4Field>,
    public val range: SourceRange,
) : C4Record(fields) {
    /** `type.text` (`system`, `ENTERPRISE`, `node`, …), or null. */
    public val type: String?
        get() = text("type")

    /** A deployment node's `nodeType` (`node`, `nodeL` or `nodeR`), or null for a boundary. */
    public val nodeType: String?
        get() = string("nodeType")

    override fun equals(other: Any?): Boolean =
        other is C4Boundary && elementId == other.elementId && fields == other.fields && range == other.range

    override fun hashCode(): Int = 31 * (31 * elementId.hashCode() + fields.hashCode()) + range.hashCode()

    override fun toString(): String = "C4Boundary($elementId, $fields)"
}

/** A relationship (`Rel`, `BiRel`, `Rel_U`, …), [elementId] `rel:` + its index, from the statement at [range]. */
@MerfolkPreview
public class C4Rel internal constructor(
    public val elementId: String,
    fields: List<C4Field>,
    public val range: SourceRange,
) : C4Record(fields) {
    /** Mermaid's `type`: `rel`, `birel`, `rel_u`, `rel_d`, `rel_l`, `rel_r` or `rel_b`, or null when a `$type` replaced it. */
    public val type: String?
        get() = string("type")

    /** `techn.text`, or null. */
    public val techn: String?
        get() = text("techn")

    override fun equals(other: Any?): Boolean =
        other is C4Rel && elementId == other.elementId && fields == other.fields && range == other.range

    override fun hashCode(): Int = 31 * (31 * elementId.hashCode() + fields.hashCode()) + range.hashCode()

    override fun toString(): String = "C4Rel($elementId, $fields)"
}

/**
 * The `c4:` settings merfolk draws with, Mermaid 12.2.0's defaults unless the source's configuration
 * sets them: the margins around the diagram ([diagramMarginX], [diagramMarginY]), between elements
 * ([shapeMargin]) and inside them ([shapePadding]), an element's [width] and [height], the extra indent
 * of a wrapped row ([nextLinePaddingX]), and [wrap] (an element's text wraps at its width). The
 * `<type>_bg_color` and `<type>_border_color` keys set are in [colors].
 */
@MerfolkPreview
public class C4Settings internal constructor(
    public val diagramMarginX: Double = 50.0,
    public val diagramMarginY: Double = 10.0,
    public val shapeMargin: Double = 50.0,
    public val shapePadding: Double = 20.0,
    public val width: Double = 216.0,
    public val height: Double = 60.0,
    public val nextLinePaddingX: Double = 0.0,
    public val wrap: Boolean = true,
    /**
     * The per-type colours the configuration sets: empty, or one slot per [ELEMENT_TYPES] entry and
     * key (`2 × type + 0` for `_bg_color`, `+ 1` for `_border_color`), null where it is not set.
     */
    internal val colors: List<Rgba?> = emptyList(),
) {
    override fun equals(other: Any?): Boolean =
        other is C4Settings && diagramMarginX == other.diagramMarginX && diagramMarginY == other.diagramMarginY &&
            shapeMargin == other.shapeMargin && shapePadding == other.shapePadding && width == other.width &&
            height == other.height && nextLinePaddingX == other.nextLinePaddingX && wrap == other.wrap && colors == other.colors

    override fun hashCode(): Int {
        var result = diagramMarginX.hashCode()
        result = 31 * result + diagramMarginY.hashCode()
        result = 31 * result + shapeMargin.hashCode()
        result = 31 * result + shapePadding.hashCode()
        result = 31 * result + width.hashCode()
        result = 31 * result + height.hashCode()
        result = 31 * result + nextLinePaddingX.hashCode()
        result = 31 * result + wrap.hashCode()
        result = 31 * result + colors.hashCode()
        return result
    }

    override fun toString(): String = "C4Settings(width=$width, height=$height, wrap=$wrap)"

    /** The configured `<kind>_bg_color` ([border] false) or `<kind>_border_color`, else null. */
    internal fun color(kind: String, border: Boolean): Rgba? {
        if (colors.isEmpty()) return null
        val k = ELEMENT_TYPES.indexOf(kind)
        if (k < 0) return null
        return colors.getOrNull(2 * k + (if (border) 1 else 0))
    }

    internal companion object {
        val DEFAULT = C4Settings()

        /** Mermaid's C4_ELEMENT_TYPES (c4ShapeAdapter.ts), in its order: each type, then its `external_` one. */
        val ELEMENT_TYPES: List<String> = listOf(
            "person", "external_person", "system", "external_system", "system_db", "external_system_db",
            "system_queue", "external_system_queue", "container", "external_container", "container_db",
            "external_container_db", "container_queue", "external_container_queue", "component",
            "external_component", "component_db", "external_component_db", "component_queue",
            "external_component_queue",
        )

        /** The [colors] slot of config key [key] (`<type>_bg_color` or `<type>_border_color`), else -1. */
        fun colorSlot(key: String): Int {
            val border = key.endsWith("_border_color")
            val type = if (border) key.substring(0, key.length - 13) else if (key.endsWith("_bg_color")) key.substring(0, key.length - 9) else return -1
            val k = ELEMENT_TYPES.indexOf(type)
            return if (k < 0) -1 else 2 * k + (if (border) 1 else 0)
        }
    }
}

/**
 * A C4 diagram (`C4Context`, `C4Container`, `C4Component`, `C4Dynamic` or `C4Deployment`, its
 * [c4Type]): the [elements], the [boundaries] (the `global` one first), the [rels], the title
 * ([title]: Mermaid's C4 title, which both `title` and `accTitle` set), [accDescr], how many elements
 * and boundaries a row holds ([shapeInRow], [boundaryInRow], after `UpdateLayoutConfig`), the
 * [settings], the frontmatter `title` (not drawn: Mermaid's C4 renderer draws only its own) and the
 * source's `themeVariables`.
 */
@MerfolkPreview
public class C4Model internal constructor(
    public val c4Type: String,
    public val elements: List<C4Element>,
    public val boundaries: List<C4Boundary>,
    public val rels: List<C4Rel>,
    public val title: String? = null,
    public val accDescr: String? = null,
    public val shapeInRow: Double = 4.0,
    public val boundaryInRow: Double = 2.0,
    public val settings: C4Settings = C4Settings.DEFAULT,
    public val frontmatterTitle: String? = null,
    public val themeVariables: List<ThemeVariable> = emptyList(),
) : DiagramModel {
    override val direction: FlowDirection?
        get() = null

    override val isEmpty: Boolean
        get() = elements.isEmpty() && boundaries.size <= 1 && rels.isEmpty() && title.isNullOrEmpty()

    override fun equals(other: Any?): Boolean =
        other is C4Model && c4Type == other.c4Type && elements == other.elements && boundaries == other.boundaries &&
            rels == other.rels && title == other.title && accDescr == other.accDescr && shapeInRow.toBits() == other.shapeInRow.toBits() &&
            boundaryInRow.toBits() == other.boundaryInRow.toBits() && settings == other.settings &&
            frontmatterTitle == other.frontmatterTitle && themeVariables == other.themeVariables

    override fun hashCode(): Int {
        var result = c4Type.hashCode()
        result = 31 * result + elements.hashCode()
        result = 31 * result + boundaries.hashCode()
        result = 31 * result + rels.hashCode()
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + (accDescr?.hashCode() ?: 0)
        result = 31 * result + shapeInRow.toBits().hashCode()
        result = 31 * result + boundaryInRow.toBits().hashCode()
        result = 31 * result + settings.hashCode()
        result = 31 * result + (frontmatterTitle?.hashCode() ?: 0)
        result = 31 * result + themeVariables.hashCode()
        return result
    }

    override fun toString(): String = "C4Model($c4Type, elements=$elements, boundaries=$boundaries, rels=$rels)"
}
