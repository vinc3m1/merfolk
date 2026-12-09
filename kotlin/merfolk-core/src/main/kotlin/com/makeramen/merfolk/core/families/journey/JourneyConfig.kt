package com.makeramen.merfolk.core

// The user journey's settings: internal. Port changes line by line to JourneyConfig.swift.
//
// Mermaid 12.2.0's `journey:` config (schemas/config.schema.yaml, JourneyDiagramConfig) as its journey
// renderer reads it (diagrams/user-journey/journeyRenderer.ts and svgDraw.js): the margins, the task
// boxes' size and spacing, the legend's wrapping width and text margin, the title's colour and size,
// and where task and section names go (`textPlacement`, with `taskFontSize`). `actorColours`,
// `sectionFills` and `sectionColours` are not Mermaid config keys, so its sanitizer drops them before
// the renderer sees them (ConfigReader reports them); the sequence diagram's keys the schema shares
// (`boxMargin`, `noteMargin`, `messageMargin`, `messageAlign`, `bottomMarginAdj`, `rightAngles`,
// `activationWidth`) change nothing in a journey.

/**
 * The `journey:` object of the frontmatter `config:` and of directives (where Mermaid moves a
 * directive's top-level `config`, the detected id `journey` being a config key). Numbers are taken
 * from 0 (a task's width from 1), sizes up to 10,000 and margins up to 1,000; the font sizes as a
 * number or a CSS size in `px`, `em` or `ex` ([JourneySettings]). The fonts are the host's; what
 * merfolk does not draw, and the keys that change nothing in a journey, are `MF2008`.
 */
internal class JourneyConfigSection : ConfigSection() {
    override val key: String get() = "journey"
    override val directiveConfigKey: String get() = "journey"

    private var diagramMarginX: Double? = null
    private var diagramMarginY: Double? = null
    private var leftMargin: Double? = null
    private var maxLabelWidth: Double? = null
    private var width: Double? = null
    private var height: Double? = null
    private var boxTextMargin: Double? = null
    private var taskMargin: Double? = null
    private var taskFontSize: Double? = null
    private var textPlacement: String? = null
    private var titleFontSize: Double? = null
    private var titleColor: Rgba? = null
    private var titleColorSet = false

    override fun clear() {
        diagramMarginX = null
        diagramMarginY = null
        leftMargin = null
        maxLabelWidth = null
        width = null
        height = null
        boxTextMargin = null
        taskMargin = null
        taskFontSize = null
        textPlacement = null
        titleFontSize = null
        titleColor = null
        titleColorSet = false
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            val ks = map.keyStarts[i]
            val ke = map.keyEnds[i]
            if (v.kind == ConfigValue.NULL) {
                if (clearOnNull) set(key, null)
                continue
            }
            when (key) {
                "diagramMarginX", "diagramMarginY", "boxTextMargin", "taskMargin", "leftMargin", "maxLabelWidth", "width", "height" -> {
                    // A task's width from 1 (its name wraps there); sizes up to 10,000, margins up to 1,000.
                    val min = if (key == "width") 1.0 else 0.0
                    val max = when (key) {
                        "leftMargin", "maxLabelWidth", "width", "height" -> ConfigLimits.MAX_EXTENT
                        else -> ConfigLimits.MAX_GAP
                    }
                    val d = reader.clamped("journey.$key", v, min, max)
                    if (d == null) reader.ignoredValue("journey.$key", "it is not a number", v.start, v.end) else set(key, d)
                }
                "taskFontSize", "titleFontSize" -> {
                    val d = fontSize("journey.$key", v, reader)
                    if (d != null) set(key, d)
                }
                "titleColor" -> {
                    // The title's `fill`: an empty string (the default) or a colour SVG cannot read leaves it
                    // the text colour, as in Mermaid.
                    val empty = v.kind == ConfigValue.STRING && MermaidLexing.jsTrim(v.text).isEmpty()
                    val c = if (v.kind == ConfigValue.STRING && !empty) ThemeColor.parseOverride(v.text)?.toRgba() else null
                    if (c == null && !empty) {
                        reader.ignoredValue("journey.$key", "it is not a colour merfolk can read, so the title is drawn in the text colour, as in Mermaid", v.start, v.end)
                    }
                    titleColor = c
                    titleColorSet = true
                }
                // svgDraw's `textPlacement === 'fo' ? byFo : textPlacement === 'old' ? byText : byTspan`:
                // any other value, of any type, is `tspan`.
                "textPlacement" -> textPlacement = if (v.kind == ConfigValue.STRING && (v.text == JourneySettings.FO || v.text == JourneySettings.OLD)) {
                    v.text
                } else {
                    JourneySettings.TSPAN
                }
                "taskFontFamily", "titleFontFamily" -> reader.ignoredKey("journey.$key", "the host sets the font", ks, ke)
                "useMaxWidth" -> reader.ignoredKey("journey.$key", "the views fit the diagram to their width", ks, ke)
                "theme", "look" -> reader.ignoredKey("journey.$key", "merfolk draws one look, in light or dark", ks, ke)
                "boxMargin", "noteMargin", "messageMargin", "messageAlign", "bottomMarginAdj", "rightAngles", "activationWidth", "useWidth" ->
                    reader.ignoredKey("journey.$key", "Mermaid 12.2.0 does not use it in a journey either", ks, ke)
                else -> reader.ignored("journey.$key", ks, ke)
            }
        }
    }

    /** Sets the number [key] to [d], or clears it (null); a null for `textPlacement` or `titleColor` clears those. */
    private fun set(key: String, d: Double?) {
        when (key) {
            "diagramMarginX" -> diagramMarginX = d
            "diagramMarginY" -> diagramMarginY = d
            "leftMargin" -> leftMargin = d
            "maxLabelWidth" -> maxLabelWidth = d
            "width" -> width = d
            "height" -> height = d
            "boxTextMargin" -> boxTextMargin = d
            "taskMargin" -> taskMargin = d
            "taskFontSize" -> taskFontSize = d
            "titleFontSize" -> titleFontSize = d
            "textPlacement" -> textPlacement = null
            "titleColor" -> {
                titleColor = null
                titleColorSet = false
            }
        }
    }

    /**
     * A font size Mermaid writes into the SVG as given: a number, or text that is a CSS size, digits
     * with at most one `.` and then `px`, `em`, `ex` or nothing (any case), from 1 to 200. merfolk's
     * `em` is 14 and its `ex` 7, so the default title, `4ex`, is 28 (twice the text). Else null, with
     * an `MF2008`.
     */
    private fun fontSize(name: String, v: ConfigValue, reader: ConfigReader): Double? {
        if (v.kind == ConfigValue.NUMBER) {
            val d = reader.clamped(name, v, ConfigLimits.MIN_FONT, ConfigLimits.MAX_FONT)
            if (d == null) reader.ignoredValue(name, "it is not a number", v.start, v.end)
            return d
        }
        val size = if (v.kind == ConfigValue.STRING) cssSize(v.text) else null
        if (size == null || size < ConfigLimits.MIN_FONT || size > ConfigLimits.MAX_FONT) {
            reader.ignoredValue(name, "it is not a font size from 1 to 200 in px, em or ex", v.start, v.end)
            return null
        }
        return size
    }

    /** The settings read, Mermaid's defaults where the source sets none. */
    fun settings(): JourneySettings {
        val d = JourneySettings.DEFAULT
        if (diagramMarginX == null && diagramMarginY == null && leftMargin == null && maxLabelWidth == null && width == null &&
            height == null && boxTextMargin == null && taskMargin == null && taskFontSize == null && textPlacement == null &&
            titleFontSize == null && !titleColorSet
        ) {
            return d
        }
        return JourneySettings(
            diagramMarginX ?: d.diagramMarginX, diagramMarginY ?: d.diagramMarginY, leftMargin ?: d.leftMargin,
            maxLabelWidth ?: d.maxLabelWidth, width ?: d.width, height ?: d.height, boxTextMargin ?: d.boxTextMargin,
            taskMargin ?: d.taskMargin, taskFontSize ?: d.taskFontSize, textPlacement ?: d.textPlacement,
            titleFontSize ?: d.titleFontSize, titleColor,
        )
    }

    internal companion object {
        /** [text] as a CSS size in merfolk's units (`px` or none 1, `em` 14, `ex` 7), or null when it is not one. */
        fun cssSize(text: String): Double? {
            val s = MermaidLexing.jsTrim(text)
            var end = s.length
            var unit = 1.0
            if (end >= 2) {
                val u = s.substring(end - 2).asciiLower()
                if (u == "px" || u == "em" || u == "ex") {
                    unit = if (u == "em") 14.0 else if (u == "ex") 7.0 else 1.0
                    end -= 2
                }
            }
            if (end == 0) return null
            var dots = 0
            var digits = 0
            for (k in 0 until end) {
                val c = s[k]
                if (c == '.') dots++ else if (c >= '0' && c <= '9') digits++ else return null
            }
            if (dots > 1 || digits == 0) return null
            val d = s.substring(0, end).toDoubleOrNull() ?: return null
            return d * unit
        }
    }
}
