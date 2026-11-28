package com.makeramen.merfolk.core

// The C4 diagram database: internal. Port changes line by line to C4Db.swift.
//
// Mermaid 12.2.0's c4Db.ts (diagrams/c4/, MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see
// THIRD_PARTY_NOTICES.md), function by function: each element, boundary and relationship is a
// record of keys set in the order the database sets them, an argument is a string or a `$key="value"`
// object, and elements, boundaries and relationships are found by JavaScript's `===` on their
// `alias`, `from` and `to`. The parser calls these in the order Mermaid's grammar reduces.

/** One element, boundary or relationship as the database builds it: keys and values, in the order set. */
internal class C4Rec(val range: SourceRange) {
    val names = ArrayList<String>()
    val values = ArrayList<C4Value>()

    /** The value of [name], or null (JavaScript's undefined). */
    fun get(name: String): C4Value? {
        for (k in names.indices) if (names[k] == name) return values[k]
        return null
    }

    /** Sets [name]; null removes it (an assignment of undefined, which the projection leaves out). */
    fun set(name: String, v: C4Value?) {
        for (k in names.indices) {
            if (names[k] == name) {
                if (v == null) {
                    names.removeAt(k)
                    values.removeAt(k)
                } else {
                    values[k] = v
                }
                return
            }
        }
        if (v == null) return
        names.add(name)
        values.add(v)
    }

    fun fields(): List<C4Field> {
        val out = ArrayList<C4Field>(names.size)
        for (k in names.indices) out.add(C4Field(names[k], values[k]))
        return out
    }
}

internal class C4Db(private val wrap: C4Value?) {
    val shapes = ArrayList<C4Rec>()
    val boundaries = ArrayList<C4Rec>()
    val rels = ArrayList<C4Rec>()
    private val stack = ArrayList<C4Value>()
    private var current: C4Value = C4Value.str("global")
    private var parent: C4Value = C4Value.str("")
    var title: String? = null
    var accDescr: String? = null
    var shapeInRow = 4.0
    var boundaryInRow = 2.0

    /** How deep the boundary being parsed is (the parser's count, for the nesting limit). */
    var depth = 0
        private set

    init {
        // createGlobalBoundary: `tags` and `link` are null, which the projection leaves out.
        val g = C4Rec(SourceRange(0, 0, 1, 1, 1, 1))
        g.set("alias", C4Value.str("global"))
        g.set("label", C4Value.text("global"))
        g.set("type", C4Value.text("global"))
        g.set("parentBoundary", C4Value.str(""))
        boundaries.add(g)
        stack.add(C4Value.str(""))
    }

    /** `{text: v}`: a string's text, or an object inside a text. */
    private fun wrapText(v: C4Value): C4Value =
        if (v.form == C4ValueForm.OBJECT) C4Value(C4ValueForm.TEXT_OBJECT, v.text, v.key, 0.0, v.serial) else C4Value.text(v.text)

    private fun find(list: List<C4Rec>, alias: C4Value): C4Rec? {
        for (r in list) if (alias.same(r.get("alias"))) return r
        return null
    }

    /** A positional text argument [v] of [rec]'s [field]: unset keeps the earlier (`??=` an empty text). */
    private fun textSlot(rec: C4Rec, field: String, v: C4Value?) {
        if (v == null) {
            if (rec.get(field) == null) rec.set(field, C4Value.text(""))
        } else if (v.form == C4ValueForm.OBJECT) {
            rec.set(v.key, if (v.key in TEXT_FIELDS) C4Value.text(v.text) else C4Value.str(v.text))
        } else {
            rec.set(field, C4Value.text(v.text))
        }
    }

    /** assignAttributes: each given argument under its own name, or an object under its key. */
    private fun assign(rec: C4Rec, names: Array<String>, values: Array<C4Value?>) {
        for (k in names.indices) {
            val v = values[k] ?: continue
            if (v.form == C4ValueForm.OBJECT) {
                rec.set(v.key, if (v.key in TEXT_FIELDS) C4Value.text(v.text) else C4Value.str(v.text))
            } else {
                rec.set(names[k], v)
            }
        }
    }

    private fun arg(args: List<C4Value>, i: Int): C4Value? = if (i < args.size) args[i] else null

    /** The record the next shape with [alias] goes into: the one with that alias, else a new one. Null in [isNew] tells which. */
    private fun shapeFor(alias: C4Value, range: SourceRange): C4Rec {
        val old = find(shapes, alias)
        if (old != null) return old
        val r = C4Rec(range)
        r.set("alias", alias)
        shapes.add(r)
        return r
    }

    private fun boundaryFor(alias: C4Value, range: SourceRange): C4Rec {
        val old = find(boundaries, alias)
        if (old != null) return old
        val r = C4Rec(range)
        r.set("alias", alias)
        boundaries.add(r)
        return r
    }

    /** Whether a shape with [alias] exists: the next add would update it rather than add one. */
    fun hasShape(alias: C4Value): Boolean = find(shapes, alias) != null

    fun hasBoundary(alias: C4Value): Boolean = find(boundaries, alias) != null

    /** Whether a relationship from [from] to [to] exists. */
    fun hasRel(from: C4Value?, to: C4Value?): Boolean = findRel(from, to) != null

    private fun findRel(from: C4Value?, to: C4Value?): C4Rec? {
        if (from == null || to == null) return null
        for (r in rels) if (from.same(r.get("from")) && to.same(r.get("to"))) return r
        return null
    }

    /** addRel(type, from, to, label, techn, descr, sprite, tags, link). */
    fun addRel(type: String, args: List<C4Value>, range: SourceRange) {
        val from = arg(args, 0) ?: return
        val to = arg(args, 1) ?: return
        val label = arg(args, 2) ?: return
        var rel = findRel(from, to)
        if (rel == null) {
            rel = C4Rec(range)
            rels.add(rel)
        }
        rel.set("type", C4Value.str(type))
        rel.set("from", from)
        rel.set("to", to)
        rel.set("label", wrapText(label))
        textSlot(rel, "techn", arg(args, 3))
        textSlot(rel, "descr", arg(args, 4))
        assign(rel, ATTRS, arrayOf(arg(args, 5), arg(args, 6), arg(args, 7)))
        rel.set("wrap", wrap)
    }

    /** addPersonOrSystem(typeC4Shape, alias, label, descr, sprite, tags, link). */
    fun addPersonOrSystem(kind: String, args: List<C4Value>, range: SourceRange) {
        val alias = arg(args, 0) ?: return
        val s = shapeFor(alias, range)
        val label = arg(args, 1)
        s.set("label", if (label == null) C4Value.text("") else wrapText(label))
        textSlot(s, "descr", arg(args, 2))
        assign(s, ATTRS, arrayOf(arg(args, 3), arg(args, 4), arg(args, 5)))
        s.set("typeC4Shape", C4Value.text(kind))
        s.set("parentBoundary", current)
        s.set("wrap", wrap)
    }

    /** addContainer and addComponent(typeC4Shape, alias, label, techn, descr, sprite, tags, link). */
    fun addContainer(kind: String, args: List<C4Value>, range: SourceRange) {
        val alias = arg(args, 0) ?: return
        val s = shapeFor(alias, range)
        val label = arg(args, 1)
        s.set("label", if (label == null) C4Value.text("") else wrapText(label))
        textSlot(s, "techn", arg(args, 2))
        textSlot(s, "descr", arg(args, 3))
        assign(s, ATTRS, arrayOf(arg(args, 4), arg(args, 5), arg(args, 6)))
        s.set("wrap", wrap)
        s.set("typeC4Shape", C4Value.text(kind))
        s.set("parentBoundary", current)
    }

    /** addPersonOrSystemBoundary and addContainerBoundary(alias, label, type, tags, link), [defaultType] for no type. */
    fun addBoundary(defaultType: String, args: List<C4Value>, range: SourceRange) {
        val alias = arg(args, 0) ?: return
        val b = boundaryFor(alias, range)
        val label = arg(args, 1)
        b.set("label", if (label == null) C4Value.text("") else wrapText(label))
        val type = arg(args, 2)
        if (type == null) {
            b.set("type", C4Value.text(defaultType))
        } else if (type.form == C4ValueForm.OBJECT) {
            b.set(type.key, if (type.key in TEXT_FIELDS) C4Value.text(type.text) else C4Value.str(type.text))
        } else {
            b.set("type", C4Value.text(type.text))
        }
        assign(b, BOUNDARY_ATTRS, arrayOf(arg(args, 3), arg(args, 4)))
        b.set("parentBoundary", current)
        b.set("wrap", wrap)
        open(alias)
    }

    /** addDeploymentNode(nodeType, alias, label, type, descr, sprite, tags, link): its sprite is not kept. */
    fun addDeploymentNode(nodeType: String, args: List<C4Value>, range: SourceRange) {
        val alias = arg(args, 0) ?: return
        val b = boundaryFor(alias, range)
        val label = arg(args, 1)
        b.set("label", if (label == null) C4Value.text("") else wrapText(label))
        val type = arg(args, 2)
        if (type == null) {
            b.set("type", C4Value.text("node"))
        } else if (type.form == C4ValueForm.OBJECT) {
            b.set(type.key, if (type.key in TEXT_FIELDS) C4Value.text(type.text) else C4Value.str(type.text))
        } else {
            b.set("type", C4Value.text(type.text))
        }
        textSlot(b, "descr", arg(args, 3))
        assign(b, BOUNDARY_ATTRS, arrayOf(arg(args, 5), arg(args, 6)))
        b.set("nodeType", C4Value.str(nodeType))
        b.set("parentBoundary", current)
        b.set("wrap", wrap)
        open(alias)
    }

    private fun open(alias: C4Value) {
        parent = current
        current = alias
        stack.add(parent)
        depth++
    }

    /** popBoundaryParseStack. */
    fun close() {
        current = parent
        if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
        parent = if (stack.isNotEmpty()) stack.removeAt(stack.size - 1) else C4Value.str("")
        stack.add(parent)
        if (depth > 0) depth--
    }

    /** updateElStyle(typeC4Shape, elementName, bgColor, fontColor, borderColor, shadowing, shape, sprite, techn, legendText, legendSprite). */
    fun updateElementStyle(args: List<C4Value>) {
        val name = arg(args, 0) ?: return
        val old = find(shapes, name) ?: find(boundaries, name) ?: return
        for (k in STYLE_ATTRS.indices) {
            val v = arg(args, k + 1) ?: continue
            if (v.form == C4ValueForm.OBJECT) old.set(v.key, C4Value.str(v.text)) else old.set(STYLE_ATTRS[k], v)
        }
    }

    /** updateRelStyle(typeC4Shape, from, to, textColor, lineColor, offsetX, offsetY). */
    fun updateRelStyle(args: List<C4Value>) {
        val old = findRel(arg(args, 0), arg(args, 1)) ?: return
        for (k in REL_STYLE_ATTRS.indices) {
            val v = arg(args, k + 2) ?: continue
            val offset = k >= 2
            if (v.form == C4ValueForm.OBJECT) {
                old.set(v.key, if (offset) C4Value.number(JsNumber.parseInt(v.text)) else C4Value.str(v.text))
            } else {
                old.set(REL_STYLE_ATTRS[k], if (offset) C4Value.number(JsNumber.parseInt(v.text)) else v)
            }
        }
    }

    /** updateLayoutConfig(typeC4Shape, c4ShapeInRow, c4BoundaryInRow): `parseInt` of each, kept when at least 1. */
    fun updateLayoutConfig(args: List<C4Value>) {
        val a = arg(args, 0)
        val b = arg(args, 1)
        // parseInt(undefined) is NaN.
        val shapes = if (a == null) Double.NaN else JsNumber.parseInt(a.text)
        val bounds = if (b == null) Double.NaN else JsNumber.parseInt(b.text)
        if (shapes >= 1.0) shapeInRow = shapes
        if (bounds >= 1.0) boundaryInRow = bounds
    }

    private companion object {
        val TEXT_FIELDS = setOf("label", "descr", "techn", "type")
        val ATTRS = arrayOf("sprite", "tags", "link")
        val BOUNDARY_ATTRS = arrayOf("tags", "link")
        val STYLE_ATTRS = arrayOf("bgColor", "fontColor", "borderColor", "shadowing", "shape", "sprite", "techn", "legendText", "legendSprite")
        val REL_STYLE_ATTRS = arrayOf("textColor", "lineColor", "offsetX", "offsetY")
    }
}
