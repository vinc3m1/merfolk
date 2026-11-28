package com.makeramen.merfolk.core

// The sequence diagram's settings: the `sequence:` object of the frontmatter `config:` and of
// `%%{init}%%` directives (a directive's top-level `config` moves here, as Mermaid's detectInit does),
// the top-level `wrap` and the `%%{wrap}%%` directive. Internal. Port changes line by line to
// SequenceConfig.swift.
//
// Defaults are Mermaid 12.2.0's (`config.schema.yaml`, SequenceDiagramConfig).

/** The settings the sequence layout uses. */
internal class SequenceConfig(
    val mirrorActors: Boolean = true,
    val wrap: Boolean = false,
    val showSequenceNumbers: Boolean = false,
    val rightAngles: Boolean = false,
    val hideUnusedParticipants: Boolean = false,
    val activationWidth: Double = 10.0,
    val diagramMarginX: Double = 50.0,
    val diagramMarginY: Double = 10.0,
    val actorMargin: Double = 50.0,
    val width: Double = 150.0,
    val height: Double = 65.0,
    val boxMargin: Double = 10.0,
    val boxTextMargin: Double = 5.0,
    val noteMargin: Double = 10.0,
    val messageMargin: Double = 35.0,
    val messageAlign: String = "center",
    val noteAlign: String = "center",
    val bottomMarginAdj: Double = 1.0,
    val wrapPadding: Double = 10.0,
    val labelBoxWidth: Double = 50.0,
    val labelBoxHeight: Double = 20.0,
) {
    override fun equals(other: Any?): Boolean =
        other is SequenceConfig && mirrorActors == other.mirrorActors && wrap == other.wrap &&
            showSequenceNumbers == other.showSequenceNumbers && rightAngles == other.rightAngles &&
            hideUnusedParticipants == other.hideUnusedParticipants && activationWidth == other.activationWidth &&
            diagramMarginX == other.diagramMarginX && diagramMarginY == other.diagramMarginY && actorMargin == other.actorMargin &&
            width == other.width && height == other.height && boxMargin == other.boxMargin && boxTextMargin == other.boxTextMargin &&
            noteMargin == other.noteMargin && messageMargin == other.messageMargin && messageAlign == other.messageAlign &&
            noteAlign == other.noteAlign && bottomMarginAdj == other.bottomMarginAdj && wrapPadding == other.wrapPadding &&
            labelBoxWidth == other.labelBoxWidth && labelBoxHeight == other.labelBoxHeight

    override fun hashCode(): Int = changed().hashCode()

    /** The values that are not the defaults, for `model.json`, as (name, value) pairs in a fixed order. */
    fun changed(): List<Pair<String, Any>> {
        val d = DEFAULT
        val out = ArrayList<Pair<String, Any>>()
        if (mirrorActors != d.mirrorActors) out.add("mirrorActors" to mirrorActors)
        if (wrap != d.wrap) out.add("wrap" to wrap)
        if (showSequenceNumbers != d.showSequenceNumbers) out.add("showSequenceNumbers" to showSequenceNumbers)
        if (rightAngles != d.rightAngles) out.add("rightAngles" to rightAngles)
        if (hideUnusedParticipants != d.hideUnusedParticipants) out.add("hideUnusedParticipants" to hideUnusedParticipants)
        if (activationWidth != d.activationWidth) out.add("activationWidth" to activationWidth)
        if (diagramMarginX != d.diagramMarginX) out.add("diagramMarginX" to diagramMarginX)
        if (diagramMarginY != d.diagramMarginY) out.add("diagramMarginY" to diagramMarginY)
        if (actorMargin != d.actorMargin) out.add("actorMargin" to actorMargin)
        if (width != d.width) out.add("width" to width)
        if (height != d.height) out.add("height" to height)
        if (boxMargin != d.boxMargin) out.add("boxMargin" to boxMargin)
        if (boxTextMargin != d.boxTextMargin) out.add("boxTextMargin" to boxTextMargin)
        if (noteMargin != d.noteMargin) out.add("noteMargin" to noteMargin)
        if (messageMargin != d.messageMargin) out.add("messageMargin" to messageMargin)
        if (messageAlign != d.messageAlign) out.add("messageAlign" to messageAlign)
        if (noteAlign != d.noteAlign) out.add("noteAlign" to noteAlign)
        if (bottomMarginAdj != d.bottomMarginAdj) out.add("bottomMarginAdj" to bottomMarginAdj)
        if (wrapPadding != d.wrapPadding) out.add("wrapPadding" to wrapPadding)
        if (labelBoxWidth != d.labelBoxWidth) out.add("labelBoxWidth" to labelBoxWidth)
        if (labelBoxHeight != d.labelBoxHeight) out.add("labelBoxHeight" to labelBoxHeight)
        return out
    }

    /** These settings with [mirror] for `mirrorActors` (the phone fit drops the bottom row). */
    fun withMirrorActors(mirror: Boolean): SequenceConfig = SequenceConfig(
        mirror, wrap, showSequenceNumbers, rightAngles, hideUnusedParticipants, activationWidth, diagramMarginX,
        diagramMarginY, actorMargin, width, height, boxMargin, boxTextMargin, noteMargin, messageMargin, messageAlign,
        noteAlign, bottomMarginAdj, wrapPadding, labelBoxWidth, labelBoxHeight,
    )

    /**
     * The phone fit's compact spacing: participants 100 wide (Mermaid's 150) and 20 apart (50), so a
     * wrapped diagram is about two thirds as wide.
     */
    fun compact(): SequenceConfig = SequenceConfig(
        mirrorActors, wrap, showSequenceNumbers, rightAngles, hideUnusedParticipants, activationWidth, diagramMarginX / 2.0,
        diagramMarginY, min(actorMargin, 20.0), min(width, 100.0), height, boxMargin, boxTextMargin, noteMargin, messageMargin,
        messageAlign, noteAlign, bottomMarginAdj, wrapPadding, labelBoxWidth, labelBoxHeight,
    )

    private fun min(a: Double, b: Double): Double = if (a < b) a else b

    companion object {
        val DEFAULT = SequenceConfig()
    }
}

/**
 * The `sequence:` settings. Numbers must be positive and finite (others are ignored, `MF2008`); the
 * booleans take JavaScript truthiness, as Mermaid's renderer tests them. Fonts are the host's.
 */
internal class SequenceConfigSection : ConfigSection() {
    override val key: String get() = "sequence"
    override val directiveConfigKey: String get() = "sequence"

    private val numbers = HashMap<String, Double>() // lookup only, never iterated
    private val flags = HashMap<String, Boolean>() // lookup only, never iterated
    private val texts = HashMap<String, String>() // lookup only, never iterated

    /** The top-level `wrap` (frontmatter `config.wrap` or an init directive's), JavaScript truthiness. */
    private var topWrap = false

    /** The `%%{…wrap…}%%` directives (their type holds `wrap`, as Mermaid's detectDirective filter tests). */
    private var wrapDirectives = 0
    private var anyWrapDirective = false

    override fun clear() {
        numbers.clear()
        flags.clear()
        texts.clear()
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            if (v.kind == ConfigValue.NULL) {
                if (clearOnNull) {
                    numbers.remove(key)
                    flags.remove(key)
                    texts.remove(key)
                }
                continue
            }
            when (key) {
                "mirrorActors", "showSequenceNumbers", "rightAngles", "hideUnusedParticipants" -> flags[key] = v.truthy()
                // Mermaid's DB takes `sequence.wrap` as it is (`?? false`); only `true` reads as true.
                "wrap" -> flags[key] = v.kind == ConfigValue.BOOL && v.text == "true"
                "activationWidth", "diagramMarginX", "diagramMarginY", "actorMargin", "width", "height", "boxMargin",
                "boxTextMargin", "noteMargin", "messageMargin", "bottomMarginAdj", "wrapPadding", "labelBoxWidth",
                "labelBoxHeight",
                -> {
                    // Widths and heights of actors and label boxes up to 10,000, margins and gaps up to 1,000.
                    val most = if (key == "width" || key == "height" || key == "labelBoxWidth" || key == "labelBoxHeight") ConfigLimits.MAX_EXTENT else ConfigLimits.MAX_GAP
                    val d = reader.clamped("sequence.$key", v, 0.0, most)
                    if (d != null) numbers[key] = d else reader.ignored("sequence.$key", map.keyStarts[i], map.keyEnds[i])
                }
                "messageAlign", "noteAlign" -> {
                    if (v.kind == ConfigValue.STRING && (v.text == "left" || v.text == "center" || v.text == "right")) {
                        texts[key] = v.text
                    } else {
                        reader.ignored("sequence.$key", map.keyStarts[i], map.keyEnds[i])
                    }
                }
                "actorFontSize", "actorFontFamily", "actorFontWeight", "noteFontSize", "noteFontFamily", "noteFontWeight",
                "messageFontSize", "messageFontFamily", "messageFontWeight",
                -> reader.problems.add(
                    ConfigReader.Problem(
                        DiagnosticCode.IGNORED_CONFIG, Severity.INFO,
                        "The config key 'sequence.$key' is ignored: the host sets the font", map.keyStarts[i], map.keyEnds[i],
                    ),
                )
                else -> reader.ignored("sequence.$key", map.keyStarts[i], map.keyEnds[i])
            }
        }
    }

    override fun readTopLevel(key: String, value: ConfigValue, reader: ConfigReader): Boolean {
        if (key != "wrap") return false
        topWrap = value.truthy()
        return true
    }

    override fun readDirective(type: String, start: Int, end: Int, reader: ConfigReader): Boolean {
        if (type.indexOf("wrap") < 0) return false
        wrapDirectives++
        if (type == "wrap") anyWrapDirective = true
        return true
    }

    /**
     * The settings. Mermaid's wrap: the `%%{wrap}%%` directives set the top-level `wrap` (one: true
     * when it is `wrap`; more: true when any is), else the config's; a truthy top-level `wrap` makes
     * `sequence.wrap` true (the diagram's init), else `sequence.wrap` stands.
     */
    fun config(): SequenceConfig {
        val top = when {
            wrapDirectives == 1 -> anyWrapDirective || topWrap
            wrapDirectives > 1 -> anyWrapDirective
            else -> topWrap
        }
        val d = SequenceConfig.DEFAULT
        return SequenceConfig(
            mirrorActors = flags["mirrorActors"] ?: d.mirrorActors,
            wrap = top || (flags["wrap"] ?: d.wrap),
            showSequenceNumbers = flags["showSequenceNumbers"] ?: d.showSequenceNumbers,
            rightAngles = flags["rightAngles"] ?: d.rightAngles,
            hideUnusedParticipants = flags["hideUnusedParticipants"] ?: d.hideUnusedParticipants,
            activationWidth = numbers["activationWidth"] ?: d.activationWidth,
            diagramMarginX = numbers["diagramMarginX"] ?: d.diagramMarginX,
            diagramMarginY = numbers["diagramMarginY"] ?: d.diagramMarginY,
            actorMargin = numbers["actorMargin"] ?: d.actorMargin,
            width = numbers["width"] ?: d.width,
            height = numbers["height"] ?: d.height,
            boxMargin = numbers["boxMargin"] ?: d.boxMargin,
            boxTextMargin = numbers["boxTextMargin"] ?: d.boxTextMargin,
            noteMargin = numbers["noteMargin"] ?: d.noteMargin,
            messageMargin = numbers["messageMargin"] ?: d.messageMargin,
            messageAlign = texts["messageAlign"] ?: d.messageAlign,
            noteAlign = texts["noteAlign"] ?: d.noteAlign,
            bottomMarginAdj = numbers["bottomMarginAdj"] ?: d.bottomMarginAdj,
            wrapPadding = numbers["wrapPadding"] ?: d.wrapPadding,
            labelBoxWidth = numbers["labelBoxWidth"] ?: d.labelBoxWidth,
            labelBoxHeight = numbers["labelBoxHeight"] ?: d.labelBoxHeight,
        )
    }
}
