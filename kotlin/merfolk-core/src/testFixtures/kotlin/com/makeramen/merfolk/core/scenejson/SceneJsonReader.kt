package com.makeramen.merfolk.core.scenejson

import com.makeramen.merfolk.core.AdaptationReport
import com.makeramen.merfolk.core.Box
import com.makeramen.merfolk.core.ColorRef
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.ElementKind
import com.makeramen.merfolk.core.FlowClick
import com.makeramen.merfolk.core.FontRole
import com.makeramen.merfolk.core.HitShape
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MerfolkPreview
import com.makeramen.merfolk.core.Palette
import com.makeramen.merfolk.core.PaletteEntry
import com.makeramen.merfolk.core.PathCommand
import com.makeramen.merfolk.core.Point
import com.makeramen.merfolk.core.Rgba
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.SceneElement
import com.makeramen.merfolk.core.SourceRange
import com.makeramen.merfolk.core.StickyColumn
import com.makeramen.merfolk.core.StickyHeader
import com.makeramen.merfolk.core.Stroke
import com.makeramen.merfolk.core.StrokeGradient
import com.makeramen.merfolk.core.TextDirection
import com.makeramen.merfolk.core.TextLine
import com.makeramen.merfolk.core.TextRotation
import com.makeramen.merfolk.core.TextSpan
import com.makeramen.merfolk.core.TextStyle

// Reads a conformance `scene.json` (conformance/README.md, "layout.json and scene.json") back into a
// Scene, so the platform renderers can be tested on committed scenes without the parser and layout
// (docs/testing.md, "Golden images"). The inverse of the conformance runner's SceneJson writer:
// merfolk-core's SceneJsonReaderTest writes every scene it reads back and checks the bytes match.
// Port changes line by line to swift/TestSupport/MerfolkGoldenSupport/SceneJsonReader.swift.
//
// What `scene.json` does not hold is left at its default: the scene's source `themeVariables`
// (already resolved into its palettes) and the planner's report beyond its adaptations and
// measurer fallback. A renderer reads neither.

/** A malformed `scene.json`: what was wrong and where (a JSON path such as `ops[3].stroke`). */
public class SceneJsonException(message: String) : Exception(message)

@OptIn(MerfolkInternal::class, MerfolkPreview::class)
public object SceneJsonReader {
    /** The scene in [text], the contents of a `scene.json`. */
    @MerfolkInternal
    public fun read(text: String): Scene = scene(MiniJson.parse(text), "")

    private fun scene(v: Any?, at: String): Scene {
        val o = obj(v, at)
        val palettes = obj(o["palettes"], "$at.palettes")
        val report = obj(o["report"], "$at.report")
        val accessibility = o["accessibility"]?.let { obj(it, "$at.accessibility") }
        return Scene(
            width = num(o["width"], "$at.width"),
            height = num(o["height"], "$at.height"),
            light = palette(palettes["light"], "$at.palettes.light"),
            dark = palette(palettes["dark"], "$at.palettes.dark"),
            ops = ops(o["ops"], "$at.ops"),
            elements = arr(o["elements"], "$at.elements").mapIndexed { i, e -> element(e, "$at.elements[$i]") },
            report = AdaptationReport(
                adaptations = arr(report["adaptations"], "$at.report.adaptations").mapIndexed { i, a -> str(a, "$at.report.adaptations[$i]") },
                measurerFallback = bool(report["measurerFallback"], "$at.report.measurerFallback"),
            ),
            accessibilityTitle = accessibility?.let { optStr(it["title"], "$at.accessibility.title") },
            accessibilityDescription = accessibility?.let { optStr(it["description"], "$at.accessibility.description") },
            stickyHeader = o["stickyHeader"]?.let {
                val s = obj(it, "$at.stickyHeader")
                StickyHeader(num(s["top"], "$at.stickyHeader.top"), num(s["bottom"], "$at.stickyHeader.bottom"), ops(s["ops"], "$at.stickyHeader.ops"))
            },
            stickyColumn = o["stickyColumn"]?.let {
                val s = obj(it, "$at.stickyColumn")
                StickyColumn(
                    num(s["left"], "$at.stickyColumn.left"),
                    num(s["right"], "$at.stickyColumn.right"),
                    ops(s["ops"], "$at.stickyColumn.ops"),
                    if (s.containsKey("corner")) ops(s["corner"], "$at.stickyColumn.corner") else emptyList(),
                )
            },
        )
    }

    private fun palette(v: Any?, at: String): Palette =
        Palette(obj(v, at).map { (name, hex) -> PaletteEntry(name, rgba(hex, "$at.$name")) })

    private fun rgba(v: Any?, at: String): Rgba {
        val s = str(v, at)
        if (s.length != 9 || s[0] != '#') throw SceneJsonException("$at: expected #rrggbbaa, got \"$s\"")
        fun channel(i: Int): Int = s.substring(i, i + 2).toIntOrNull(16) ?: throw SceneJsonException("$at: bad hex \"$s\"")
        return Rgba(channel(1), channel(3), channel(5), channel(7))
    }

    private fun color(v: Any?, at: String): ColorRef? {
        if (v == null) return null
        val o = obj(v, at)
        o["token"]?.let { return ColorRef.Token(str(it, "$at.token")) }
        o["literal"]?.let { return ColorRef.Literal(rgba(it, "$at.literal")) }
        throw SceneJsonException("$at: expected {\"token\"} or {\"literal\"}")
    }

    private fun stroke(v: Any?, at: String): Stroke? {
        if (v == null) return null
        val o = obj(v, at)
        val gradient = o["gradient"]?.let {
            val g = obj(it, "$at.gradient")
            StrokeGradient(
                num(g["x1"], "$at.gradient.x1"), num(g["y1"], "$at.gradient.y1"),
                num(g["x2"], "$at.gradient.x2"), num(g["y2"], "$at.gradient.y2"),
                color(g["from"], "$at.gradient.from") ?: throw SceneJsonException("$at.gradient.from: null"),
                color(g["to"], "$at.gradient.to") ?: throw SceneJsonException("$at.gradient.to: null"),
            )
        }
        return Stroke(
            color(o["color"], "$at.color") ?: throw SceneJsonException("$at.color: null"),
            num(o["width"], "$at.width"),
            arr(o["dash"], "$at.dash").mapIndexed { i, d -> num(d, "$at.dash[$i]") },
            gradient,
        )
    }

    private fun ops(v: Any?, at: String): List<DrawOp> = arr(v, at).mapIndexed { i, op -> op(op, "$at[$i]") }

    private fun op(v: Any?, at: String): DrawOp {
        val o = obj(v, at)
        return when (val kind = str(o["op"], "$at.op")) {
            "group" -> DrawOp.Group(str(o["element"], "$at.element"), ops(o["ops"], "$at.ops"))
            "path" -> DrawOp.Path(
                arr(o["commands"], "$at.commands").mapIndexed { i, c -> command(c, "$at.commands[$i]") },
                color(o["fill"], "$at.fill"),
                stroke(o["stroke"], "$at.stroke"),
            )
            "rect" -> DrawOp.Rect(
                num(o["x"], "$at.x"), num(o["y"], "$at.y"), num(o["width"], "$at.width"), num(o["height"], "$at.height"),
                num(o["cornerRadius"], "$at.cornerRadius"), color(o["fill"], "$at.fill"), stroke(o["stroke"], "$at.stroke"),
            )
            "ellipse" -> DrawOp.Ellipse(
                num(o["centerX"], "$at.centerX"), num(o["centerY"], "$at.centerY"),
                num(o["radiusX"], "$at.radiusX"), num(o["radiusY"], "$at.radiusY"),
                color(o["fill"], "$at.fill"), stroke(o["stroke"], "$at.stroke"),
            )
            "text" -> text(o, at)
            else -> throw SceneJsonException("$at.op: unknown op \"$kind\"")
        }
    }

    private fun text(o: Map<String, Any?>, at: String): DrawOp.Text {
        val direction = when (val d = o["direction"]?.let { str(it, "$at.direction") }) {
            null -> TextDirection.AUTO
            "ltr" -> TextDirection.LTR
            "rtl" -> TextDirection.RTL
            else -> throw SceneJsonException("$at.direction: unknown direction \"$d\"")
        }
        val rotation = o["rotation"]?.let {
            val r = obj(it, "$at.rotation")
            TextRotation(num(r["degrees"], "$at.rotation.degrees"), num(r["x"], "$at.rotation.x"), num(r["y"], "$at.rotation.y"))
        }
        return DrawOp.Text(
            text = str(o["text"], "$at.text"),
            size = num(o["size"], "$at.size"),
            weight = int(o["weight"], "$at.weight"),
            color = color(o["color"], "$at.color") ?: throw SceneJsonException("$at.color: null"),
            box = box(o["box"], "$at.box"),
            lines = arr(o["lines"], "$at.lines").mapIndexed { i, l ->
                val p = "$at.lines[$i]"
                val line = obj(l, p)
                TextLine(
                    int(line["start"], "$p.start"), int(line["end"], "$p.end"),
                    num(line["x"], "$p.x"), num(line["baseline"], "$p.baseline"), num(line["width"], "$p.width"),
                    line["rtl"]?.let { bool(it, "$p.rtl") } ?: false,
                    line["hyphen"]?.let { bool(it, "$p.hyphen") } ?: false,
                )
            },
            spans = o["spans"]?.let { s -> arr(s, "$at.spans").mapIndexed { i, sp -> span(sp, "$at.spans[$i]") } } ?: emptyList(),
            direction = direction,
            rotation = rotation,
        )
    }

    private fun span(v: Any?, at: String): TextSpan {
        val o = obj(v, at)
        val role = when (val r = str(o["role"], "$at.role")) {
            "body" -> FontRole.BODY
            "monospace" -> FontRole.MONOSPACE
            else -> throw SceneJsonException("$at.role: unknown role \"$r\"")
        }
        return TextSpan(int(o["start"], "$at.start"), int(o["end"], "$at.end"), TextStyle(int(o["weight"], "$at.weight"), bool(o["italic"], "$at.italic"), role))
    }

    private fun command(v: Any?, at: String): PathCommand {
        val o = obj(v, at)
        return when (val c = str(o["cmd"], "$at.cmd")) {
            "M" -> PathCommand.MoveTo(num(o["x"], "$at.x"), num(o["y"], "$at.y"))
            "L" -> PathCommand.LineTo(num(o["x"], "$at.x"), num(o["y"], "$at.y"))
            "C" -> PathCommand.CubicTo(
                num(o["x1"], "$at.x1"), num(o["y1"], "$at.y1"), num(o["x2"], "$at.x2"), num(o["y2"], "$at.y2"),
                num(o["x"], "$at.x"), num(o["y"], "$at.y"),
            )
            "Z" -> PathCommand.Close
            else -> throw SceneJsonException("$at.cmd: unknown command \"$c\"")
        }
    }

    private fun element(v: Any?, at: String): SceneElement {
        val o = obj(v, at)
        val kind = when (val k = str(o["kind"], "$at.kind")) {
            "node" -> ElementKind.NODE
            "edge" -> ElementKind.EDGE
            "cluster" -> ElementKind.CLUSTER
            else -> throw SceneJsonException("$at.kind: unknown kind \"$k\"")
        }
        val click = o["click"]?.let {
            val c = obj(it, "$at.click")
            FlowClick(
                optStr(c["link"], "$at.click.link"),
                optStr(c["target"], "$at.click.target"),
                optStr(c["callback"], "$at.click.callback"),
                c["callbackArgs"]?.let { a -> arr(a, "$at.click.callbackArgs").mapIndexed { i, s -> str(s, "$at.click.callbackArgs[$i]") } } ?: emptyList(),
            )
        }
        return SceneElement(
            id = str(o["id"], "$at.id"),
            kind = kind,
            bounds = box(o["bounds"], "$at.bounds"),
            hitShape = hitShape(o["hitShape"], "$at.hitShape"),
            labelBounds = o["labelBounds"]?.let { box(it, "$at.labelBounds") },
            accessibilityLabel = str(o["accessibilityLabel"], "$at.accessibilityLabel"),
            accessibilityOrder = int(o["accessibilityOrder"], "$at.accessibilityOrder"),
            parent = optStr(o["parent"], "$at.parent"),
            sourceRange = range(o["sourceRange"], "$at.sourceRange"),
            click = click,
            tooltip = optStr(o["tooltip"], "$at.tooltip"),
        )
    }

    private fun hitShape(v: Any?, at: String): HitShape {
        val o = obj(v, at)
        return when (val t = str(o["type"], "$at.type")) {
            "roundedRect" -> HitShape.RoundedRect(box(o["box"], "$at.box"), num(o["cornerRadius"], "$at.cornerRadius"))
            "ellipse" -> HitShape.Ellipse(
                num(o["centerX"], "$at.centerX"), num(o["centerY"], "$at.centerY"),
                num(o["radiusX"], "$at.radiusX"), num(o["radiusY"], "$at.radiusY"),
            )
            "polygon" -> HitShape.Polygon(points(o["points"], "$at.points"))
            "polyline" -> HitShape.Polyline(points(o["points"], "$at.points"), num(o["halfWidth"], "$at.halfWidth"))
            else -> throw SceneJsonException("$at.type: unknown hit shape \"$t\"")
        }
    }

    private fun range(v: Any?, at: String): SourceRange {
        val o = obj(v, at)
        return SourceRange(
            int(o["start"], "$at.start"), int(o["end"], "$at.end"),
            int(o["startLine"], "$at.startLine"), int(o["startColumn"], "$at.startColumn"),
            int(o["endLine"], "$at.endLine"), int(o["endColumn"], "$at.endColumn"),
        )
    }

    private fun points(v: Any?, at: String): List<Point> = arr(v, at).mapIndexed { i, p ->
        val o = obj(p, "$at[$i]")
        Point(num(o["x"], "$at[$i].x"), num(o["y"], "$at[$i].y"))
    }

    private fun box(v: Any?, at: String): Box {
        val o = obj(v, at)
        return Box(num(o["x"], "$at.x"), num(o["y"], "$at.y"), num(o["width"], "$at.width"), num(o["height"], "$at.height"))
    }

    @Suppress("UNCHECKED_CAST")
    private fun obj(v: Any?, at: String): Map<String, Any?> =
        v as? Map<String, Any?> ?: throw SceneJsonException("$at: expected an object, got ${MiniJson.describe(v)}")

    private fun arr(v: Any?, at: String): List<Any?> = v as? List<Any?> ?: throw SceneJsonException("$at: expected an array, got ${MiniJson.describe(v)}")

    private fun str(v: Any?, at: String): String = v as? String ?: throw SceneJsonException("$at: expected a string, got ${MiniJson.describe(v)}")

    private fun optStr(v: Any?, at: String): String? = if (v == null) null else str(v, at)

    private fun bool(v: Any?, at: String): Boolean = v as? Boolean ?: throw SceneJsonException("$at: expected a boolean, got ${MiniJson.describe(v)}")

    private fun num(v: Any?, at: String): Double = (v as? MiniJson.Number)?.value ?: throw SceneJsonException("$at: expected a number, got ${MiniJson.describe(v)}")

    private fun int(v: Any?, at: String): Int {
        val n = v as? MiniJson.Number ?: throw SceneJsonException("$at: expected an integer, got ${MiniJson.describe(v)}")
        if (!n.integer) throw SceneJsonException("$at: expected an integer, got ${n.token}")
        return n.token.toInt()
    }
}

/**
 * A minimal JSON reader: objects become insertion-ordered maps, arrays lists, numbers [Number]
 * (the token as written, so an integer and a decimal stay apart), and `null` Kotlin's null.
 */
public object MiniJson {
    public class Number(public val token: String) {
        public val value: Double = token.toDouble()
        public val integer: Boolean = token.none { it == '.' || it == 'e' || it == 'E' }
    }

    public fun describe(v: Any?): String = when (v) {
        null -> "null"
        is Map<*, *> -> "an object"
        is List<*> -> "an array"
        is String -> "\"$v\""
        is Number -> v.token
        else -> v.toString()
    }

    public fun parse(text: String): Any? {
        val p = Parser(text)
        p.ws()
        val v = p.value()
        p.ws()
        if (p.i != text.length) throw p.error("trailing characters")
        return v
    }

    private class Parser(private val s: String) {
        var i = 0

        fun error(message: String) = SceneJsonException("JSON: $message at offset $i")

        fun ws() {
            while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++
        }

        fun value(): Any? {
            if (i >= s.length) throw error("unexpected end")
            return when (s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> num()
            }
        }

        private fun word(w: String, v: Any?): Any? {
            if (!s.startsWith(w, i)) throw error("unexpected character")
            i += w.length
            return v
        }

        private fun obj(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            i++
            ws()
            if (i < s.length && s[i] == '}') {
                i++
                return out
            }
            while (true) {
                ws()
                if (i >= s.length || s[i] != '"') throw error("expected a key")
                val key = str()
                ws()
                if (i >= s.length || s[i] != ':') throw error("expected ':'")
                i++
                ws()
                if (out.containsKey(key)) throw error("duplicate key \"$key\"")
                out[key] = value()
                ws()
                if (i < s.length && s[i] == ',') {
                    i++
                    continue
                }
                if (i < s.length && s[i] == '}') {
                    i++
                    return out
                }
                throw error("expected ',' or '}'")
            }
        }

        private fun arr(): List<Any?> {
            val out = ArrayList<Any?>()
            i++
            ws()
            if (i < s.length && s[i] == ']') {
                i++
                return out
            }
            while (true) {
                ws()
                out.add(value())
                ws()
                if (i < s.length && s[i] == ',') {
                    i++
                    continue
                }
                if (i < s.length && s[i] == ']') {
                    i++
                    return out
                }
                throw error("expected ',' or ']'")
            }
        }

        private fun str(): String {
            val out = StringBuilder()
            i++
            while (true) {
                if (i >= s.length) throw error("unterminated string")
                val c = s[i++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (i >= s.length) throw error("unterminated escape")
                        when (val e = s[i++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) throw error("short \\u escape")
                                out.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: throw error("bad \\u escape"))
                                i += 4
                            }
                            else -> throw error("bad escape \\$e")
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun num(): Number {
            val start = i
            if (i < s.length && s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] == '.' || s[i] == 'e' || s[i] == 'E' || s[i] == '+' || s[i] == '-')) i++
            if (i == start) throw error("unexpected character")
            val token = s.substring(start, i)
            if (token.toDoubleOrNull() == null) throw error("bad number $token")
            return Number(token)
        }
    }
}
