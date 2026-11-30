package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.ContrastFloor
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.MermaidColor
import com.makeramen.merfolk.core.MermaidSourceStyles
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidToken
import com.makeramen.merfolk.core.Palette
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.TestTextMeasurer
import com.makeramen.merfolk.core.ThemeColor
import java.io.File

// The `styled` stage (conformance/README.md): `source.mmd` drawn under each host style of `host.json`
// (docs/design/2026-11-30-host-styling.md): the scene built under the style's source policy and text
// floor, and the colours the contrast floor paints its ops with, light and dark. Port changes line by
// line to swift/Tests/MerfolkCoreTests/Conformance/StyledStage.swift.

internal object StyledStage {
    const val STAGE = "styled"

    private val POLICIES = listOf(
        MermaidSourceStyles.ALL, MermaidSourceStyles.THEME_FROM_HOST, MermaidSourceStyles.COLORS_FROM_HOST, MermaidSourceStyles.NONE,
    )

    fun json(fixture: Fixtures.Fixture): JsonValue {
        val model = Fixtures.parseSource(fixture).lenient.model ?: throw IllegalStateException("source.mmd has no model")
        val cases = Json.parse(File(fixture.dir, "host.json").readText(Charsets.UTF_8)) as? JsonArray
            ?: throw JsonException("host.json is not an array")
        if (cases.items.isEmpty()) throw JsonException("host.json has no cases")
        val out = ArrayList<JsonValue>()
        for (c in cases.items) {
            val case = c as? JsonObject ?: throw JsonException("host.json: a case is not an object")
            val style = style(case)
            val result = Merfolk(fixture.limits).scene(model, TestTextMeasurer(), style.theme(), now = fixture.now)
            val scene = result.scene ?: throw IllegalStateException("no scene: ${result.diagnostics}")
            out.add(
                JsonObject(
                    mapOf(
                        "case" to case,
                        "scene" to SceneJson.scene(scene),
                        "floor" to JsonObject(mapOf("light" to floor(style, scene, false), "dark" to floor(style, scene, true))),
                    ),
                ),
            )
        }
        return JsonArray(out)
    }

    /** A case's style: `sourceStyles` (an id, default `all`), `minFontSize` (default 0) and `colors` ({token: "#rrggbb[aa]"}). */
    private fun style(case: JsonObject): MermaidStyle {
        for (key in case.members.keys) {
            if (key != "sourceStyles" && key != "minFontSize" && key != "colors") throw JsonException("host.json: unknown key $key")
        }
        val id = (case.members["sourceStyles"] as? JsonString)?.value ?: "all"
        val styles = POLICIES.firstOrNull { it.id == id } ?: throw JsonException("host.json: unknown sourceStyles $id")
        val floor = (case.members["minFontSize"] as? JsonNumber)?.token?.toDouble() ?: 0.0
        val colors = LinkedHashMap<MermaidToken, MermaidColor>()
        val given = case.members["colors"]
        if (given != null) {
            val obj = given as? JsonObject ?: throw JsonException("host.json: colors must be an object")
            for (name in obj.members.keys.sorted()) {
                val text = (obj.members[name] as? JsonString)?.value ?: throw JsonException("host.json: colors.$name must be a string")
                val rgba = ThemeColor.parseOverride(text)?.toRgba() ?: throw JsonException("host.json: colors.$name is not a colour")
                val argb = (rgba.alpha shl 24) or (rgba.red shl 16) or (rgba.green shl 8) or rgba.blue
                colors[MermaidToken(name)] = MermaidColor(argb)
            }
        }
        return MermaidStyle(colors = colors, sourceStyles = styles, minFontSize = floor)
    }

    /** The floor's colours for [scene]'s ops under [style], [dark] or light: `{"op", "color"}` for a text, `{"op", "stroke"}` for a shape, only where it changes one. */
    private fun floor(style: MermaidStyle, scene: Scene, dark: Boolean): JsonValue {
        var cache: Array<Palette>? = null
        val palette = style.palette(dark, true, scene) { _, resolve -> cache ?: resolve().also { cache = it } }
        val painted = ContrastFloor.paint(scene.ops, palette, dark)
        val out = ArrayList<JsonValue>()
        var i = 0
        while (i * 2 < painted.size) {
            val color = painted[i * 2]
            val stroke = painted[i * 2 + 1]
            if (color != null || stroke != null) {
                val entry = LinkedHashMap<String, JsonValue>()
                entry["op"] = Json.integer(i)
                if (color != null) entry["color"] = JsonString(color.hex())
                if (stroke != null) entry["stroke"] = JsonString(stroke.hex())
                out.add(JsonObject(entry))
            }
            i++
        }
        return JsonArray(out)
    }
}
