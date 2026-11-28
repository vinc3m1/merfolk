package com.makeramen.merfolk.core

// The Gantt chart's settings: the `gantt:` object of the frontmatter `config:` and of `%%{init}%%`
// directives (a directive's top-level `config` moves here, as Mermaid's detectInit does), and the
// frontmatter's top-level `displayMode`. Internal. Port changes line by line to GanttConfig.swift.
//
// Mermaid 12.2.0's GanttDiagramConfig (`config.schema.yaml`); the renderer reads these as given.

/**
 * The `gantt:` settings. Numbers must be finite and not negative (others are ignored, `MF2008`);
 * `topAxis` takes JavaScript truthiness, as Mermaid's renderer tests it. Fonts are the host's.
 */
internal class GanttConfigSection : ConfigSection() {
    override val key: String get() = "gantt"
    override val directiveConfigKey: String get() = "gantt"

    private val numbers = HashMap<String, Double>() // lookup only, never iterated
    private val texts = HashMap<String, String>() // lookup only, never iterated
    private var topAxis = false

    override fun clear() {
        numbers.clear()
        texts.clear()
        topAxis = false
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            if (v.kind == ConfigValue.NULL) {
                if (clearOnNull) {
                    numbers.remove(key)
                    texts.remove(key)
                    if (key == "topAxis") topAxis = false
                }
                continue
            }
            when (key) {
                "barHeight", "barGap", "topPadding", "rightPadding", "leftPadding", "gridLineStartPadding", "numberSectionStyles",
                "useWidth", "titleTopMargin",
                -> {
                    // The chart's width up to 10,000, the section colours 1 to 1,000, the rest up to 1,000.
                    val d = when (key) {
                        "useWidth" -> reader.clamped("gantt.$key", v, 1.0, ConfigLimits.MAX_EXTENT)
                        "numberSectionStyles" -> reader.clamped("gantt.$key", v, 1.0, 1000.0)
                        else -> reader.clamped("gantt.$key", v, 0.0, ConfigLimits.MAX_GAP)
                    }
                    if (d != null) numbers[key] = d else reader.ignored("gantt.$key", map.keyStarts[i], map.keyEnds[i])
                }
                "axisFormat", "tickInterval", "displayMode" -> {
                    if (v.kind == ConfigValue.STRING) texts[key] = v.text else reader.ignored("gantt.$key", map.keyStarts[i], map.keyEnds[i])
                }
                "topAxis" -> topAxis = v.truthy()
                "fontSize", "sectionFontSize" -> reader.problems.add(
                    ConfigReader.Problem(
                        DiagnosticCode.IGNORED_CONFIG, Severity.INFO,
                        "The config key 'gantt.$key' is ignored: the host sets the font", map.keyStarts[i], map.keyEnds[i],
                    ),
                )
                "weekday" -> reader.problems.add(
                    ConfigReader.Problem(
                        DiagnosticCode.IGNORED_CONFIG, Severity.INFO,
                        "The config key 'gantt.weekday' is ignored, as in Mermaid: the chart's own weekday (Sunday by default) always wins",
                        map.keyStarts[i], map.keyEnds[i],
                    ),
                )
                else -> reader.ignored("gantt.$key", map.keyStarts[i], map.keyEnds[i])
            }
        }
    }

    override fun readFrontmatterKey(key: String, value: ConfigValue, reader: ConfigReader): Boolean {
        if (key != "displayMode") return false
        // Mermaid's `if (parsed.displayMode) metadata.displayMode = parsed.displayMode.toString()`, put
        // over the frontmatter's `gantt.displayMode` (the reader calls this after `config:`); a
        // directive's comes later and wins.
        if (value.kind != ConfigValue.MAP && value.kind != ConfigValue.LIST && value.truthy()) texts["displayMode"] = value.text
        return true
    }

    /** The settings read. */
    fun settings(): GanttSettings {
        val display = texts["displayMode"] ?: ""
        if (numbers.isEmpty() && texts.isEmpty() && !topAxis && display.isEmpty()) return GanttSettings.DEFAULT
        return GanttSettings(
            barHeight = numbers["barHeight"],
            barGap = numbers["barGap"],
            topPadding = numbers["topPadding"],
            rightPadding = numbers["rightPadding"],
            leftPadding = numbers["leftPadding"],
            gridLineStartPadding = numbers["gridLineStartPadding"],
            numberSectionStyles = numbers["numberSectionStyles"],
            axisFormat = texts["axisFormat"],
            tickInterval = texts["tickInterval"],
            topAxis = topAxis,
            displayMode = display,
            useWidth = numbers["useWidth"],
            titleTopMargin = numbers["titleTopMargin"],
        )
    }
}
