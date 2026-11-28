package com.makeramen.merfolk.core

// The class diagram model: preview tier (the class itself; its parts are internal until their API
// settles). Port changes line by line to ClassModel.swift.
//
// The fields follow Mermaid 12.2.0's ClassDB (diagrams/class/classDb.ts and classTypes.ts, MIT,
// Copyright (c) 2014 - 2022 Knut Sveidqvist), in its order, as `model.json` writes them.

/** A relation end's marker, Mermaid's `relationType` (or none). */
internal enum class ClassRelationType(val mermaidName: String) {
    AGGREGATION("AGGREGATION"),
    EXTENSION("EXTENSION"),
    COMPOSITION("COMPOSITION"),
    DEPENDENCY("DEPENDENCY"),
    LOLLIPOP("LOLLIPOP"),
    NONE("none"),
}

/**
 * A class member, as Mermaid's `ClassMember` parses it: [id] (the name, or for an attribute its
 * whole text without visibility and classifier), [memberType] `attribute` or `method`, [visibility]
 * (`+`, `-`, `#`, `~` or empty), [classifier] (`$` static, `*` abstract, or empty), and for a method
 * its [parameters] and [returnType] (null for an attribute).
 */
internal class ClassMemberModel(
    val id: String,
    val isMethod: Boolean,
    val visibility: String,
    val classifier: String,
    val parameters: String?,
    val returnType: String?,
) {
    /** This member with Mermaid's entity placeholders turned back ([ClassEntityText.decode]). */
    fun decoded(): ClassMemberModel = ClassMemberModel(
        ClassEntityText.decode(id), isMethod, visibility, classifier, parameters?.let { ClassEntityText.decode(it) },
        returnType?.let { ClassEntityText.decode(it) },
    )

    /** Mermaid's `getDisplayDetails().displayText`: what the box shows. */
    val displayText: String
        get() {
            var text = visibility + ClassText.parseGenericTypes(id)
            if (isMethod) {
                text += "(" + ClassText.parseGenericTypes(MermaidLexing.jsTrim(parameters ?: "")) + ")"
                val r = returnType ?: ""
                if (r.isNotEmpty()) text += " : " + ClassText.parseGenericTypes(r)
            }
            return MermaidLexing.jsTrim(text)
        }

    /** Mermaid's `text` field: the display text with `\` before the visibility and `<`, `>` escaped. */
    val mermaidText: String
        get() {
            var t = (if (visibility.isNotEmpty()) "\\" + visibility else "") + ClassText.parseGenericTypes(id)
            if (isMethod) {
                val r = returnType ?: ""
                t += "(" + ClassText.parseGenericTypes(parameters ?: "") + ")" + (if (r.isNotEmpty()) " : " + ClassText.parseGenericTypes(r) else "")
            }
            t = t.replace("<", "&lt;").replace(">", "&gt;")
            if (t.startsWith("\\&lt;")) t = "~" + t.substring(5)
            return t
        }

    override fun equals(other: Any?): Boolean =
        other is ClassMemberModel && id == other.id && isMethod == other.isMethod && visibility == other.visibility &&
            classifier == other.classifier && parameters == other.parameters && returnType == other.returnType

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + isMethod.hashCode()
        result = 31 * result + visibility.hashCode()
        result = 31 * result + classifier.hashCode()
        result = 31 * result + (parameters?.hashCode() ?: 0)
        result = 31 * result + (returnType?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String = "ClassMember($visibility$id${if (isMethod) "($parameters)" else ""}$classifier)"
}

/**
 * A class: Mermaid's `ClassNode`. [id] without its generic, [type] the generic (`Shape~T~` gives
 * `T`, empty for none), [label] (the id, or `class A["label"]`'s), [cssClasses] as Mermaid keeps
 * them (`default`, then each added one after a space), [parent] the namespace, [link], [linkTarget],
 * [haveCallback], [tooltip]; [callback] and [callbackArgs] for `click … call` and `callback`.
 * [elementId] is `class:` + [id]; [range] the first mention.
 */
internal class ClassNodeModel(
    val id: String,
    val elementId: String,
    val type: String,
    val label: String,
    val cssClasses: String,
    val members: List<ClassMemberModel>,
    val methods: List<ClassMemberModel>,
    val annotations: List<String>,
    val styles: List<String>,
    val parent: String?,
    val link: String?,
    val linkTarget: String?,
    val haveCallback: Boolean,
    val tooltip: String?,
    val callback: String?,
    val callbackArgs: List<String>,
    val range: SourceRange,
    /** Whether a `class A["label"]` set the label (Mermaid's setClassLabel writes `text` without escapes). */
    val labelSet: Boolean,
) {
    /** Mermaid's `text`: the label, then the generic in `&lt;` and `&gt;` (`<` and `>` after `class A["l"]`). */
    val text: String
        get() = if (labelSet) label + (if (type.isNotEmpty()) "<$type>" else "") else label + (if (type.isNotEmpty()) "&lt;$type&gt;" else "")

    override fun equals(other: Any?): Boolean =
        other is ClassNodeModel && id == other.id && elementId == other.elementId && type == other.type && label == other.label &&
            cssClasses == other.cssClasses && members == other.members && methods == other.methods && annotations == other.annotations &&
            styles == other.styles && parent == other.parent && link == other.link && linkTarget == other.linkTarget &&
            haveCallback == other.haveCallback && tooltip == other.tooltip && callback == other.callback &&
            callbackArgs == other.callbackArgs && range == other.range && labelSet == other.labelSet

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + members.hashCode()
        result = 31 * result + methods.hashCode()
        result = 31 * result + cssClasses.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "ClassNode($id, \"$label\", ${members.size} members, ${methods.size} methods)"
}

/**
 * A relation: Mermaid's `ClassRelation`. [id1] and [id2] are class ids (or an interface's id, for
 * the lollipop end of `I ()-- A`), [type1] and [type2] the markers at each end, [dotted] for `..`,
 * [title1] and [title2] the cardinalities (`"1"`, empty for none: Mermaid's `none`), [title] the
 * label. [elementId] is `edge:` + id1 + `->` + id2 + `#n`, n counting earlier relations between the
 * same two ids; [mermaidId] Mermaid's `id_<id1>_<id2>_<k>` (k from 1, over all relations).
 */
internal class ClassRelationModel(
    val id1: String,
    val id2: String,
    val elementId: String,
    val mermaidId: String,
    val type1: ClassRelationType,
    val type2: ClassRelationType,
    val dotted: Boolean,
    val title1: String,
    val title2: String,
    val title: String?,
    val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is ClassRelationModel && id1 == other.id1 && id2 == other.id2 && elementId == other.elementId &&
            mermaidId == other.mermaidId && type1 == other.type1 && type2 == other.type2 && dotted == other.dotted &&
            title1 == other.title1 && title2 == other.title2 && title == other.title && range == other.range

    override fun hashCode(): Int {
        var result = elementId.hashCode()
        result = 31 * result + type1.hashCode()
        result = 31 * result + type2.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "ClassRelation($elementId, $type1, $type2, dotted=$dotted)"
}

/**
 * A note: [id] `note<n>`, [forClass] the class it is for as written (null for a free note), [text],
 * [parent] the namespace it is in. [elementId] `note:` + [id].
 */
internal class ClassNoteModel(
    val id: String,
    val elementId: String,
    val forClass: String?,
    val text: String,
    val parent: String?,
    val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is ClassNoteModel && id == other.id && forClass == other.forClass && text == other.text && parent == other.parent &&
            range == other.range

    override fun hashCode(): Int = 31 * id.hashCode() + text.hashCode()

    override fun toString(): String = "ClassNote($id, $forClass)"
}

/**
 * A namespace: [id] its full dotted name, [label], [parent], [explicit] (false for an ancestor made
 * on the way to a dotted name), [classes], [notes] and [children] (ids, in Mermaid's order).
 * [elementId] `cluster:` + [id].
 */
internal class ClassNamespaceModel(
    val id: String,
    val elementId: String,
    val label: String,
    val parent: String?,
    val explicit: Boolean,
    val classes: List<String>,
    val notes: List<String>,
    val children: List<String>,
    val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is ClassNamespaceModel && id == other.id && label == other.label && parent == other.parent && explicit == other.explicit &&
            classes == other.classes && notes == other.notes && children == other.children && range == other.range

    override fun hashCode(): Int = 31 * id.hashCode() + classes.hashCode()

    override fun toString(): String = "ClassNamespace($id)"
}

/** A lollipop interface: [id] `interface<n>`, [label] its name, [classId] the class that provides it. */
internal class ClassInterfaceModel(val id: String, val elementId: String, val label: String, val classId: String, val range: SourceRange) {
    override fun equals(other: Any?): Boolean =
        other is ClassInterfaceModel && id == other.id && label == other.label && classId == other.classId && range == other.range

    override fun hashCode(): Int = 31 * id.hashCode() + label.hashCode()

    override fun toString(): String = "ClassInterface($id, $label)"
}

/** The `class:` settings merfolk draws with. */
internal class ClassConfig(
    val themeVariables: List<ThemeVariable> = emptyList(),
    val hideEmptyMembersBox: Boolean = false,
    val hierarchicalNamespaces: Boolean = true,
    val nodeSpacing: Double? = null,
    val rankSpacing: Double? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is ClassConfig && themeVariables == other.themeVariables && hideEmptyMembersBox == other.hideEmptyMembersBox &&
            hierarchicalNamespaces == other.hierarchicalNamespaces && nodeSpacing == other.nodeSpacing && rankSpacing == other.rankSpacing

    override fun hashCode(): Int {
        var result = themeVariables.hashCode()
        result = 31 * result + hideEmptyMembersBox.hashCode()
        result = 31 * result + hierarchicalNamespaces.hashCode()
        result = 31 * result + (nodeSpacing?.hashCode() ?: 0)
        result = 31 * result + (rankSpacing?.hashCode() ?: 0)
        return result
    }

    companion object {
        val DEFAULT = ClassConfig()
    }
}

/**
 * A class diagram: classes with their members, methods, generics and annotations, relations with
 * their markers, cardinalities and labels, namespaces, notes, lollipop interfaces, `classDef`s,
 * `cssClass`, `style`, `click`, `link`, `callback`, `direction`, `accTitle` and `accDescr`, as
 * Mermaid 12.2.0's ClassDB holds them for `classDiagram` and `classDiagram-v2` (Mermaid draws both
 * with the same renderer). Its parts are internal while their API settles.
 */
@MerfolkPreview
public class ClassModel internal constructor(
    private val dir: FlowDirection,
    internal val classes: List<ClassNodeModel>,
    internal val relations: List<ClassRelationModel>,
    internal val notes: List<ClassNoteModel>,
    internal val namespaces: List<ClassNamespaceModel>,
    internal val interfaces: List<ClassInterfaceModel>,
    internal val classDefs: List<FlowClassDef>,
    internal val accTitle: String? = null,
    internal val accDescr: String? = null,
    internal val title: String? = null,
    internal val config: ClassConfig = ClassConfig.DEFAULT,
) : DiagramModel {
    override val direction: FlowDirection
        get() = dir

    /** True when there is nothing to draw: no class, note, interface or namespace. */
    override val isEmpty: Boolean
        get() = classes.isEmpty() && notes.isEmpty() && interfaces.isEmpty() && namespaces.isEmpty()

    /** This model drawn in [direction]. */
    internal fun withDirection(direction: FlowDirection): ClassModel =
        ClassModel(direction, classes, relations, notes, namespaces, interfaces, classDefs, accTitle, accDescr, title, config)

    override fun equals(other: Any?): Boolean =
        other is ClassModel && dir == other.dir && classes == other.classes && relations == other.relations && notes == other.notes &&
            namespaces == other.namespaces && interfaces == other.interfaces && classDefs == other.classDefs &&
            accTitle == other.accTitle && accDescr == other.accDescr && title == other.title && config == other.config

    override fun hashCode(): Int {
        var result = dir.hashCode()
        result = 31 * result + classes.hashCode()
        result = 31 * result + relations.hashCode()
        result = 31 * result + notes.hashCode()
        result = 31 * result + namespaces.hashCode()
        return result
    }

    override fun toString(): String =
        "ClassModel($dir, ${classes.size} classes, ${relations.size} relations, ${notes.size} notes, ${namespaces.size} namespaces)"
}
