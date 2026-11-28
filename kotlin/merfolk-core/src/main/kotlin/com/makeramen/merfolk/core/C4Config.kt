package com.makeramen.merfolk.core

// The C4 diagram's settings: internal. Port changes line by line to C4Config.swift.
//
// Mermaid 12.2.0's `c4:` config (schemas/config.schema.yaml, C4DiagramConfig) as its C4 renderer and
// shapes read it, and the top-level `wrap`, which its database records on every element, boundary
// and relationship (`setWrap` in the diagram's init). The per-type colours are c4ShapeAdapter.ts's
// `elementCssStyles`: `<type>_bg_color` and `<type>_border_color` for each of its C4_ELEMENT_TYPES.

/**
 * The `c4:` object of the frontmatter `config:` and of directives (where Mermaid moves a directive's
 * top-level `config`, the detected id `c4` being a config key): the margins, paddings and sizes the
 * layout uses, `wrap`, and the per-type colours (`person_bg_color`, `external_system_border_color`, …)
 * read as CSS colours. The fonts are the host's; a colour merfolk cannot read and anything else are
 * `MF2008`.
 */
internal class C4ConfigSection : ConfigSection() {
    override val key: String get() = "c4"
    override val directiveConfigKey: String get() = "c4"

    private val numbers = HashMap<String, Double>() // lookup only, never iterated
    private var wrap: Boolean? = null

    /** The per-type colours by [C4Settings.colorSlot]. */
    private val colors = arrayOfNulls<Rgba>(2 * C4Settings.ELEMENT_TYPES.size)

    /** The top-level `wrap` as written (a boolean, number or string), or null. */
    private var topWrap: C4Value? = null
    private var wrapDirectives = 0
    private var anyWrapDirective = false

    override fun clear() {
        numbers.clear()
        wrap = null
        colors.fill(null)
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            if (v.kind == ConfigValue.NULL) {
                if (clearOnNull) {
                    numbers.remove(key)
                    if (key == "wrap") wrap = null
                    val slot = C4Settings.colorSlot(key)
                    if (slot >= 0) colors[slot] = null
                }
                continue
            }
            val slot = C4Settings.colorSlot(key)
            if (slot >= 0) {
                // elementCssStyles writes the value into the element's style: a CSS colour.
                val c = if (v.kind == ConfigValue.STRING) ThemeColor.parseOverride(v.text)?.toRgba() else null
                if (c != null) {
                    colors[slot] = c
                } else {
                    reader.ignoredValue("c4.$key", "it is not a colour merfolk can read", map.keyStarts[i], map.keyEnds[i])
                }
                continue
            }
            when (key) {
                "diagramMarginX", "diagramMarginY", "c4ShapeMargin", "c4ShapePadding", "width", "height", "nextLinePaddingX" -> {
                    // A shape's width and height up to 10,000, margins and paddings up to 1,000.
                    val d = reader.clamped("c4.$key", v, 0.0, if (key == "width" || key == "height") ConfigLimits.MAX_EXTENT else ConfigLimits.MAX_GAP)
                    if (d != null) numbers[key] = d else reader.ignored("c4.$key", map.keyStarts[i], map.keyEnds[i])
                }
                // c4LabelHelper's `config.c4?.wrap ?? true`, tested for truthiness.
                "wrap" -> wrap = v.truthy()
                else -> {
                    if (key.endsWith("FontSize") || key.endsWith("FontFamily") || key.endsWith("FontWeight")) {
                        reader.problems.add(
                            ConfigReader.Problem(
                                DiagnosticCode.IGNORED_CONFIG, Severity.INFO,
                                "The config key 'c4.$key' is ignored: the host sets the font", map.keyStarts[i], map.keyEnds[i],
                            ),
                        )
                    } else {
                        reader.ignored("c4.$key", map.keyStarts[i], map.keyEnds[i])
                    }
                }
            }
        }
    }

    override fun readTopLevel(key: String, value: ConfigValue, reader: ConfigReader): Boolean {
        if (key != "wrap") return false
        topWrap = when (value.kind) {
            ConfigValue.BOOL -> C4Value.bool(value.text == "true")
            ConfigValue.NUMBER -> C4Value.number(JsNumber.parse(value.text))
            ConfigValue.STRING -> C4Value.str(value.text)
            else -> null
        }
        return true
    }

    override fun readDirective(type: String, start: Int, end: Int, reader: ConfigReader): Boolean {
        if (type.indexOf("wrap") < 0) return false
        wrapDirectives++
        if (type == "wrap") anyWrapDirective = true
        return true
    }

    /**
     * What the database's autoWrap() gives, the top-level `wrap` (null when unset): `%%{wrap}%%` makes
     * it true, as for sequence diagrams.
     */
    fun wrapValue(): C4Value? = when {
        wrapDirectives == 1 && anyWrapDirective -> C4Value.bool(true)
        wrapDirectives > 1 -> if (anyWrapDirective) C4Value.bool(true) else topWrap
        else -> topWrap
    }

    fun settings(): C4Settings {
        val d = C4Settings.DEFAULT
        return C4Settings(
            diagramMarginX = numbers["diagramMarginX"] ?: d.diagramMarginX,
            diagramMarginY = numbers["diagramMarginY"] ?: d.diagramMarginY,
            shapeMargin = numbers["c4ShapeMargin"] ?: d.shapeMargin,
            shapePadding = numbers["c4ShapePadding"] ?: d.shapePadding,
            width = numbers["width"] ?: d.width,
            height = numbers["height"] ?: d.height,
            nextLinePaddingX = numbers["nextLinePaddingX"] ?: d.nextLinePaddingX,
            wrap = wrap ?: d.wrap,
            colors = if (colors.any { it != null }) colors.toList() else emptyList(),
        )
    }
}
