package com.makeramen.merfolk.core

// The sequence diagram model: preview tier. Port changes line by line to SequenceModel.swift.
//
// The model keeps what Mermaid 12.2.0's SequenceDB holds after a parse (sequenceDb.ts): the actors in
// declaration order, the boxes, and one flat list of events ([SequenceModel.events], Mermaid's
// `getMessages()`) that holds the messages and everything else in source order: notes, block starts,
// dividers and ends, activations and `autonumber`. The layout walks that list as Mermaid's renderer
// does. Element ids come from the source (participant ids) or from an event's index, which a statement
// appended later never changes.

/**
 * What one entry of [SequenceModel.events] is: Mermaid's `LINETYPE` name, as `model.json` writes it.
 * The message kinds say the line and its heads: `SOLID` is `->>`, `DOTTED` `-->>`, `SOLID_OPEN` `->`,
 * `DOTTED_OPEN` `-->`, `SOLID_CROSS` `-x`, `DOTTED_CROSS` `--x`, `SOLID_POINT` `-)`, `DOTTED_POINT`
 * `--)`, `BIDIRECTIONAL_SOLID` `<<->>`, `BIDIRECTIONAL_DOTTED` `<<-->>`, and the half arrows (`-|\`,
 * `-|/`, `-\\`, `-//`, their reverse forms `/|-`, `\|-`, `//-`, `\\-` and the dotted `--` versions).
 */
@MerfolkPreview
public enum class SequenceEventKind {
    SOLID, DOTTED, NOTE, SOLID_CROSS, DOTTED_CROSS, SOLID_OPEN, DOTTED_OPEN,
    LOOP_START, LOOP_END, ALT_START, ALT_ELSE, ALT_END, OPT_START, OPT_END,
    ACTIVE_START, ACTIVE_END, PAR_START, PAR_AND, PAR_END, RECT_START, RECT_END,
    SOLID_POINT, DOTTED_POINT, AUTONUMBER, CRITICAL_START, CRITICAL_OPTION, CRITICAL_END,
    BREAK_START, BREAK_END, PAR_OVER_START, BIDIRECTIONAL_SOLID, BIDIRECTIONAL_DOTTED,
    SOLID_TOP, SOLID_BOTTOM, STICK_TOP, STICK_BOTTOM,
    SOLID_ARROW_TOP_REVERSE, SOLID_ARROW_BOTTOM_REVERSE, STICK_ARROW_TOP_REVERSE, STICK_ARROW_BOTTOM_REVERSE,
    SOLID_TOP_DOTTED, SOLID_BOTTOM_DOTTED, STICK_TOP_DOTTED, STICK_BOTTOM_DOTTED,
    SOLID_ARROW_TOP_REVERSE_DOTTED, SOLID_ARROW_BOTTOM_REVERSE_DOTTED, STICK_ARROW_TOP_REVERSE_DOTTED,
    STICK_ARROW_BOTTOM_REVERSE_DOTTED,
    CENTRAL_CONNECTION, CENTRAL_CONNECTION_REVERSE, CENTRAL_CONNECTION_DUAL,
    ;

    /** True for a message between participants (a line Mermaid draws and numbers). */
    public val isMessage: Boolean
        get() = SequenceKinds.isMessage(this)
}

/** Where a note is: `left of`, `right of` or `over` its participants. */
@MerfolkPreview
public enum class SequenceNotePlacement { LEFT_OF, RIGHT_OF, OVER }

/**
 * A participant: `participant`, `actor`, a participant with metadata (`participant A@{ "type":
 * "database" }`), or one a message, note or link first names.
 *
 * @property id the id as written (Mermaid's actor key and name).
 * @property label what is drawn: the alias (`participant A as Alice`), else the id.
 * @property type Mermaid's type: `participant`, `actor`, `boundary`, `control`, `entity`, `database`,
 *   `collections` or `queue`; metadata can give any text, which is drawn as a participant box.
 * @property links the link menu (`link A: Dashboard @ https://…`, `links A: {…}`), name and URL, in
 *   Mermaid's key order; only text values (a host opens them, merfolk never does).
 * @property box the index in [SequenceModel.boxes] of the box it is in, or null.
 * @property createdAt the index in [SequenceModel.events] of the message that creates it (`create`), or null.
 * @property destroyedAt the index in [SequenceModel.events] of the message that destroys it (`destroy`), or null.
 */
@MerfolkPreview
public class SequenceParticipant internal constructor(
    public val id: String,
    public val label: String,
    public val type: String,
    public val wrap: Boolean,
    public val links: List<SequenceLink>,
    public val box: Int?,
    public val createdAt: Int?,
    public val destroyedAt: Int?,
    public val range: SourceRange,
    /** Every link value as Mermaid holds it (JSON values from `links`), for the oracle. */
    internal val linkValues: JsObject,
    /** `properties A: {…}`, as Mermaid's JSON.parse gives it. */
    internal val properties: JsObject,
    /** Mermaid's `prevActor` and `nextActor`: the actor declared before and after, which its layout uses. */
    internal val prevActor: String?,
    internal val nextActor: String?,
) {
    /** The scene element id: `participant:` + [id]. */
    public val elementId: String
        get() = "participant:$id"

    override fun equals(other: Any?): Boolean =
        other is SequenceParticipant && id == other.id && label == other.label && type == other.type && wrap == other.wrap &&
            links == other.links && box == other.box && createdAt == other.createdAt && destroyedAt == other.destroyedAt &&
            range == other.range && linkValues == other.linkValues && properties == other.properties &&
            prevActor == other.prevActor && nextActor == other.nextActor

    override fun hashCode(): Int = (id.hashCode() * 31 + label.hashCode()) * 31 + range.hashCode()

    override fun toString(): String = "SequenceParticipant($id, $type)"
}

/** One entry of a participant's link menu. */
@MerfolkPreview
public class SequenceLink internal constructor(public val name: String, public val url: String) {
    override fun equals(other: Any?): Boolean = other is SequenceLink && name == other.name && url == other.url

    override fun hashCode(): Int = name.hashCode() * 31 + url.hashCode()

    override fun toString(): String = "SequenceLink($name, $url)"
}

/**
 * A `box`: participants grouped under a title and a fill.
 *
 * @property name the title, or null.
 * @property fill the fill as written (a CSS colour), or `transparent`.
 * @property participants the ids of the participants declared inside, in order (Mermaid lists one again
 *   when it is declared twice).
 */
@MerfolkPreview
public class SequenceBox internal constructor(
    public val name: String?,
    public val fill: String,
    public val wrap: Boolean,
    public val participants: List<String>,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is SequenceBox && name == other.name && fill == other.fill && wrap == other.wrap && participants == other.participants &&
            range == other.range

    override fun hashCode(): Int = (fill.hashCode() * 31 + participants.hashCode()) * 31 + range.hashCode()

    override fun toString(): String = "SequenceBox($name, $fill, $participants)"
}

/**
 * One entry of Mermaid's message list, in source order.
 *
 * @property index its position in [SequenceModel.events] (Mermaid's message id).
 * @property from the sender of a message, a note's first participant, the participant an activation
 *   is on; null for blocks and `autonumber`.
 * @property to a message's receiver, a note's last participant (its only one for `left of`, `right of`
 *   and `over A`); null otherwise.
 * @property text a message's or note's text, a block's or divider's label, a `rect`'s colour; empty for
 *   ends and activations, null for `autonumber`.
 * @property wrap Mermaid's `wrap`: `wrap:` or `nowrap:` before the text, else the diagram's setting.
 * @property activate a message with `+` (or a central connection `()` at its receiver).
 * @property placement a note's placement.
 * @property centralConnection a message drawn with a circle at an end: `CENTRAL_CONNECTION` (`->>()`),
 *   `CENTRAL_CONNECTION_REVERSE` (`()->>`) or `CENTRAL_CONNECTION_DUAL` (`()->>()`); null for none.
 * @property autonumberStart, autonumberStep, autonumberVisible `autonumber`'s values (null when not given).
 * @property range the statement that made it.
 */
@MerfolkPreview
public class SequenceEvent internal constructor(
    public val index: Int,
    public val kind: SequenceEventKind,
    public val from: String?,
    public val to: String?,
    public val text: String?,
    public val wrap: Boolean,
    public val activate: Boolean,
    public val placement: SequenceNotePlacement?,
    public val centralConnection: SequenceEventKind?,
    public val autonumberStart: Double?,
    public val autonumberStep: Double?,
    public val autonumberVisible: Boolean,
    public val range: SourceRange,
    /** Lenient mode closed a block the source left open, at the end of the input; strict mode never does. */
    internal val implicit: Boolean = false,
) {
    /**
     * The scene element id for a message (`message:<index>`), a note (`note:<index>`), a block start
     * or a block's `else`, `and` or `option` (`block:<index>`); null otherwise.
     */
    public val elementId: String?
        get() = when {
            kind.isMessage -> "message:$index"
            kind == SequenceEventKind.NOTE -> "note:$index"
            SequenceKinds.isBlockStart(kind) || SequenceKinds.isDivider(kind) -> "block:$index"
            else -> null
        }

    override fun equals(other: Any?): Boolean =
        other is SequenceEvent && index == other.index && kind == other.kind && from == other.from && to == other.to &&
            text == other.text && wrap == other.wrap && activate == other.activate && placement == other.placement &&
            centralConnection == other.centralConnection && autonumberStart == other.autonumberStart &&
            autonumberStep == other.autonumberStep && autonumberVisible == other.autonumberVisible && range == other.range &&
            implicit == other.implicit

    override fun hashCode(): Int = (index * 31 + kind.hashCode()) * 31 + range.hashCode()

    override fun toString(): String = "SequenceEvent($index, $kind, $from, $to, $text)"
}

/**
 * A sequence diagram: participants and actors, boxes, and the events in source order (messages, notes,
 * `loop`, `alt`/`else`, `opt`, `par`/`and`, `critical`/`option`, `break` and `rect` blocks,
 * activations and `autonumber`), with the diagram's `title`, `accTitle` and `accDescr`.
 */
@MerfolkPreview
public class SequenceModel internal constructor(
    public val participants: List<SequenceParticipant>,
    public val boxes: List<SequenceBox>,
    public val events: List<SequenceEvent>,
    /** The `title` statement, drawn above the diagram. */
    public val title: String?,
    public val accTitle: String?,
    public val accDescr: String?,
    /** The frontmatter `title`, for accessibility only (Mermaid's sequence renderer draws the `title` statement). */
    public val frontmatterTitle: String?,
    internal val config: SequenceConfig,
    /** The source's `themeVariables`, for the scene's palettes and the views. */
    internal val sourceTheme: List<ThemeOverride> = emptyList(),
) : DiagramModel {
    override val direction: FlowDirection?
        get() = null

    override val isEmpty: Boolean
        get() = participants.isEmpty() && events.isEmpty()

    /** The participant with [id], or null. */
    public fun participant(id: String): SequenceParticipant? {
        for (p in participants) {
            if (p.id == id) return p
        }
        return null
    }

    override fun equals(other: Any?): Boolean {
        if (other !is SequenceModel) return false
        if (participants != other.participants || boxes != other.boxes || events != other.events) return false
        if (title != other.title || accTitle != other.accTitle || accDescr != other.accDescr || frontmatterTitle != other.frontmatterTitle) return false
        if (config != other.config || sourceTheme.size != other.sourceTheme.size) return false
        for (i in sourceTheme.indices) {
            val a = sourceTheme[i]
            val b = other.sourceTheme[i]
            if (a.name != b.name || a.value != b.value || a.range != b.range) return false
        }
        return true
    }

    override fun hashCode(): Int = (participants.hashCode() * 31 + events.hashCode()) * 31 + boxes.hashCode()

    override fun toString(): String = "SequenceModel(${participants.size} participants, ${events.size} events)"
}

/** Which kinds are what, as Mermaid's renderer lists them. */
internal object SequenceKinds {
    fun isMessage(k: SequenceEventKind): Boolean = when (k) {
        SequenceEventKind.SOLID_OPEN, SequenceEventKind.DOTTED_OPEN, SequenceEventKind.SOLID,
        SequenceEventKind.SOLID_TOP, SequenceEventKind.SOLID_BOTTOM, SequenceEventKind.STICK_TOP, SequenceEventKind.STICK_BOTTOM,
        SequenceEventKind.SOLID_TOP_DOTTED, SequenceEventKind.SOLID_BOTTOM_DOTTED, SequenceEventKind.STICK_TOP_DOTTED,
        SequenceEventKind.STICK_BOTTOM_DOTTED,
        SequenceEventKind.SOLID_ARROW_TOP_REVERSE, SequenceEventKind.SOLID_ARROW_BOTTOM_REVERSE,
        SequenceEventKind.STICK_ARROW_TOP_REVERSE, SequenceEventKind.STICK_ARROW_BOTTOM_REVERSE,
        SequenceEventKind.SOLID_ARROW_TOP_REVERSE_DOTTED, SequenceEventKind.SOLID_ARROW_BOTTOM_REVERSE_DOTTED,
        SequenceEventKind.STICK_ARROW_TOP_REVERSE_DOTTED, SequenceEventKind.STICK_ARROW_BOTTOM_REVERSE_DOTTED,
        SequenceEventKind.DOTTED, SequenceEventKind.SOLID_CROSS, SequenceEventKind.DOTTED_CROSS,
        SequenceEventKind.SOLID_POINT, SequenceEventKind.DOTTED_POINT,
        SequenceEventKind.BIDIRECTIONAL_SOLID, SequenceEventKind.BIDIRECTIONAL_DOTTED,
        -> true
        else -> false
    }

    fun isBlockStart(k: SequenceEventKind): Boolean = when (k) {
        SequenceEventKind.LOOP_START, SequenceEventKind.ALT_START, SequenceEventKind.OPT_START,
        SequenceEventKind.PAR_START, SequenceEventKind.PAR_OVER_START, SequenceEventKind.CRITICAL_START,
        SequenceEventKind.BREAK_START, SequenceEventKind.RECT_START,
        -> true
        else -> false
    }

    fun isBlockEnd(k: SequenceEventKind): Boolean = when (k) {
        SequenceEventKind.LOOP_END, SequenceEventKind.ALT_END, SequenceEventKind.OPT_END, SequenceEventKind.PAR_END,
        SequenceEventKind.CRITICAL_END, SequenceEventKind.BREAK_END, SequenceEventKind.RECT_END,
        -> true
        else -> false
    }

    fun isDivider(k: SequenceEventKind): Boolean =
        k == SequenceEventKind.ALT_ELSE || k == SequenceEventKind.PAR_AND || k == SequenceEventKind.CRITICAL_OPTION

    /** A dashed line (Mermaid's `messageLine1`, `stroke-dasharray: 3, 3`). */
    fun isDotted(k: SequenceEventKind): Boolean = when (k) {
        SequenceEventKind.DOTTED, SequenceEventKind.DOTTED_CROSS, SequenceEventKind.DOTTED_POINT, SequenceEventKind.DOTTED_OPEN,
        SequenceEventKind.BIDIRECTIONAL_DOTTED, SequenceEventKind.SOLID_TOP_DOTTED, SequenceEventKind.SOLID_BOTTOM_DOTTED,
        SequenceEventKind.STICK_TOP_DOTTED, SequenceEventKind.STICK_BOTTOM_DOTTED,
        SequenceEventKind.SOLID_ARROW_TOP_REVERSE_DOTTED, SequenceEventKind.SOLID_ARROW_BOTTOM_REVERSE_DOTTED,
        SequenceEventKind.STICK_ARROW_TOP_REVERSE_DOTTED, SequenceEventKind.STICK_ARROW_BOTTOM_REVERSE_DOTTED,
        -> true
        else -> false
    }

    /** The half-arrow kinds whose head is at the sender (Mermaid's `isReverseArrowType`). */
    fun isReverse(k: SequenceEventKind): Boolean = when (k) {
        SequenceEventKind.SOLID_ARROW_TOP_REVERSE, SequenceEventKind.SOLID_ARROW_TOP_REVERSE_DOTTED,
        SequenceEventKind.SOLID_ARROW_BOTTOM_REVERSE, SequenceEventKind.SOLID_ARROW_BOTTOM_REVERSE_DOTTED,
        SequenceEventKind.STICK_ARROW_TOP_REVERSE, SequenceEventKind.STICK_ARROW_TOP_REVERSE_DOTTED,
        SequenceEventKind.STICK_ARROW_BOTTOM_REVERSE, SequenceEventKind.STICK_ARROW_BOTTOM_REVERSE_DOTTED,
        -> true
        else -> false
    }

    fun isBidirectional(k: SequenceEventKind): Boolean =
        k == SequenceEventKind.BIDIRECTIONAL_SOLID || k == SequenceEventKind.BIDIRECTIONAL_DOTTED

    /** Mermaid's LINETYPE number for [k]. */
    fun number(k: SequenceEventKind): Int = when (k) {
        SequenceEventKind.SOLID -> 0
        SequenceEventKind.DOTTED -> 1
        SequenceEventKind.NOTE -> 2
        SequenceEventKind.SOLID_CROSS -> 3
        SequenceEventKind.DOTTED_CROSS -> 4
        SequenceEventKind.SOLID_OPEN -> 5
        SequenceEventKind.DOTTED_OPEN -> 6
        SequenceEventKind.LOOP_START -> 10
        SequenceEventKind.LOOP_END -> 11
        SequenceEventKind.ALT_START -> 12
        SequenceEventKind.ALT_ELSE -> 13
        SequenceEventKind.ALT_END -> 14
        SequenceEventKind.OPT_START -> 15
        SequenceEventKind.OPT_END -> 16
        SequenceEventKind.ACTIVE_START -> 17
        SequenceEventKind.ACTIVE_END -> 18
        SequenceEventKind.PAR_START -> 19
        SequenceEventKind.PAR_AND -> 20
        SequenceEventKind.PAR_END -> 21
        SequenceEventKind.RECT_START -> 22
        SequenceEventKind.RECT_END -> 23
        SequenceEventKind.SOLID_POINT -> 24
        SequenceEventKind.DOTTED_POINT -> 25
        SequenceEventKind.AUTONUMBER -> 26
        SequenceEventKind.CRITICAL_START -> 27
        SequenceEventKind.CRITICAL_OPTION -> 28
        SequenceEventKind.CRITICAL_END -> 29
        SequenceEventKind.BREAK_START -> 30
        SequenceEventKind.BREAK_END -> 31
        SequenceEventKind.PAR_OVER_START -> 32
        SequenceEventKind.BIDIRECTIONAL_SOLID -> 33
        SequenceEventKind.BIDIRECTIONAL_DOTTED -> 34
        SequenceEventKind.SOLID_TOP -> 41
        SequenceEventKind.SOLID_BOTTOM -> 42
        SequenceEventKind.STICK_TOP -> 43
        SequenceEventKind.STICK_BOTTOM -> 44
        SequenceEventKind.SOLID_ARROW_TOP_REVERSE -> 45
        SequenceEventKind.SOLID_ARROW_BOTTOM_REVERSE -> 46
        SequenceEventKind.STICK_ARROW_TOP_REVERSE -> 47
        SequenceEventKind.STICK_ARROW_BOTTOM_REVERSE -> 48
        SequenceEventKind.SOLID_TOP_DOTTED -> 51
        SequenceEventKind.SOLID_BOTTOM_DOTTED -> 52
        SequenceEventKind.STICK_TOP_DOTTED -> 53
        SequenceEventKind.STICK_BOTTOM_DOTTED -> 54
        SequenceEventKind.SOLID_ARROW_TOP_REVERSE_DOTTED -> 55
        SequenceEventKind.SOLID_ARROW_BOTTOM_REVERSE_DOTTED -> 56
        SequenceEventKind.STICK_ARROW_TOP_REVERSE_DOTTED -> 57
        SequenceEventKind.STICK_ARROW_BOTTOM_REVERSE_DOTTED -> 58
        SequenceEventKind.CENTRAL_CONNECTION -> 59
        SequenceEventKind.CENTRAL_CONNECTION_REVERSE -> 60
        SequenceEventKind.CENTRAL_CONNECTION_DUAL -> 61
    }
}

/**
 * A JavaScript value as `JSON.parse` gives it (`links` and `properties` statements). Objects keep
 * JavaScript's key order: keys that are array indices first, in numeric order, then the others in the
 * order they were first set.
 */
internal sealed class JsValue {
    object Null : JsValue()

    class Bool(val value: Boolean) : JsValue() {
        override fun equals(other: Any?): Boolean = other is Bool && value == other.value

        override fun hashCode(): Int = value.hashCode()
    }

    class Num(val value: Double) : JsValue() {
        override fun equals(other: Any?): Boolean = other is Num && value == other.value

        override fun hashCode(): Int = value.hashCode()
    }

    class Str(val value: String) : JsValue() {
        override fun equals(other: Any?): Boolean = other is Str && value == other.value

        override fun hashCode(): Int = value.hashCode()
    }

    class Arr(val items: List<JsValue>) : JsValue() {
        override fun equals(other: Any?): Boolean = other is Arr && items == other.items

        override fun hashCode(): Int = items.hashCode()
    }

    class Obj(val value: JsObject) : JsValue() {
        override fun equals(other: Any?): Boolean = other is Obj && value == other.value

        override fun hashCode(): Int = value.hashCode()
    }
}

/**
 * A JavaScript object's own properties, in JavaScript's order ([JsValue]): the array-index keys in
 * numeric order, then the other keys in the order they were first set. The two runs are kept apart,
 * with a table from each other key to its place, so setting a new key at the end of its run (the next
 * index, as `for…in` over an array or a string gives, or any new other key) is O(1), as in V8.
 */
internal class JsObject {
    private val indexNumbers = ArrayList<Long>()
    private val indexNames = ArrayList<String>()
    private val indexValues = ArrayList<JsValue>()
    private val otherNames = ArrayList<String>()
    private val otherValues = ArrayList<JsValue>()
    private val otherSlots = HashMap<String, Int>()

    val size: Int
        get() = indexNames.size + otherNames.size

    /** The [i]th key in JavaScript's order. */
    fun key(i: Int): String = if (i < indexNames.size) indexNames[i] else otherNames[i - indexNames.size]

    /** The [i]th value in JavaScript's order. */
    fun value(i: Int): JsValue = if (i < indexValues.size) indexValues[i] else otherValues[i - indexValues.size]

    fun get(key: String): JsValue? {
        val index = arrayIndex(key)
        if (index >= 0) {
            val at = indexSlot(index)
            return if (at < indexNumbers.size && indexNumbers[at] == index) indexValues[at] else null
        }
        val slot = otherSlots[key] ?: return null
        return otherValues[slot]
    }

    /** `object[key] = value`: an existing key keeps its place; a new array index goes in numeric order. */
    fun set(key: String, value: JsValue) {
        val index = arrayIndex(key)
        if (index >= 0) {
            val n = indexNumbers.size
            if (n == 0 || indexNumbers[n - 1] < index) {
                indexNumbers.add(index)
                indexNames.add(key)
                indexValues.add(value)
                return
            }
            val at = indexSlot(index)
            if (indexNumbers[at] == index) {
                indexValues[at] = value
                return
            }
            indexNumbers.add(at, index)
            indexNames.add(at, key)
            indexValues.add(at, value)
            return
        }
        val slot = otherSlots[key]
        if (slot != null) {
            otherValues[slot] = value
            return
        }
        otherSlots[key] = otherNames.size
        otherNames.add(key)
        otherValues.add(value)
    }

    /** The first place in the index run whose number is at least [index] (the run's size if none is). */
    private fun indexSlot(index: Long): Int {
        var lo = 0
        var hi = indexNumbers.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (indexNumbers[mid] < index) lo = mid + 1 else hi = mid
        }
        return lo
    }

    override fun equals(other: Any?): Boolean =
        other is JsObject && indexNames == other.indexNames && otherNames == other.otherNames &&
            indexValues == other.indexValues && otherValues == other.otherValues

    override fun hashCode(): Int = indexNames.hashCode() * 31 + otherNames.hashCode()

    fun copy(): JsObject {
        val c = JsObject()
        c.indexNumbers.addAll(indexNumbers)
        c.indexNames.addAll(indexNames)
        c.indexValues.addAll(indexValues)
        c.otherNames.addAll(otherNames)
        c.otherValues.addAll(otherValues)
        c.otherSlots.putAll(otherSlots)
        return c
    }

    companion object {
        /** [key] as an array index (a canonical decimal below 2^32 - 1), or -1. */
        fun arrayIndex(key: String): Long {
            if (key.isEmpty() || key.length > 10) return -1
            if (key.length > 1 && key[0] == '0') return -1
            var v = 0L
            for (c in key) {
                if (c < '0' || c > '9') return -1
                v = v * 10 + (c - '0')
            }
            return if (v < 4294967295L) v else -1
        }
    }
}
