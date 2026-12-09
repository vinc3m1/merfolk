package com.makeramen.merfolk.core

// The info diagram's scene: internal. Port changes line by line to InfoScene.swift. Arithmetic only
// (tools/check-float-ops.sh).
//
// Mermaid 12.2.0's info renderer (diagrams/info/infoRenderer.ts, MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist; see THIRD_PARTY_NOTICES.md) sizes the picture 400 wide and 100 tall
// (`configureSvgSize(svg, 100, 400, true)`) and draws one text, `v` and its version, 32 points,
// centred on x 100 with its baseline at y 40, in the theme's `textColor` (the diagram's own fill).
// merfolk draws the same, with the version it follows. Adaptive, at a width the 400 points cannot be
// shown at with the text readable, the canvas is its left half (200 points), which holds the text
// centred where Mermaid draws it (Adaptations.FIT_CHART).

internal object InfoScene {
    /** Mermaid's canvas width and height. */
    const val WIDTH = 400.0
    const val HEIGHT = 100.0

    /** The centre of the version text and its baseline. */
    const val TEXT_X = 100.0
    const val BASELINE = 40.0

    /** The version text's size. */
    const val SIZE = 32.0

    /** The adaptive canvas for a narrow width: the left half of Mermaid's, the text centred in it. */
    const val FITTED_WIDTH = 200.0

    /** The text's colour: Mermaid's theme variable, which the diagram's root style fills text with. */
    const val TEXT = "textColor"

    /** What the diagram draws: `v` and the version, as Mermaid's renderer writes it. */
    fun text(model: InfoModel): String = "v" + model.version

    /** [theme]'s palette for [dark] with the text colour added, resolved with [source] overrides. */
    fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val entries = ArrayList<PaletteEntry>(base.entries.size + 1)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        entries.add(PaletteEntry(TEXT, resolved.color(TEXT) ?: Rgba(0, 0, 0, 0xff)))
        return Palette(entries)
    }

    private class MeasurerFailed : RuntimeException()

    fun scene(model: InfoModel, measurer: TextMeasurer, theme: Theme, control: Control, viewport: Viewport, policy: LayoutPolicy): SceneResult {
        var scene: Scene?
        try {
            scene = build(model, measurer, false, theme, control, viewport, policy)
        } catch (e: MeasurerFailed) {
            scene = try {
                build(model, TestTextMeasurer(), true, theme, control, viewport, policy)
            } catch (e: MeasurerFailed) {
                return SceneResult(null, listOf(Merfolk.tooLargeToLayOutDiagnostic()))
            }
        }
        if (control.stopReason != null || scene == null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        return SceneResult(scene, emptyList())
    }

    /** The canvas width: Mermaid's, or adaptive at a bounded width it cannot be read at, its left half. */
    private fun width(viewport: Viewport, policy: LayoutPolicy): Double =
        if (policy == LayoutPolicy.ADAPTIVE && WIDTH > viewport.budget(SIZE)) FITTED_WIDTH else WIDTH

    private fun build(
        model: InfoModel,
        measurer: TextMeasurer,
        fallback: Boolean,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
    ): Scene? {
        if (!control.charge(2)) return null
        val request = TextRequest(text(model), SIZE)
        val measured = Planner.measureOnce(measurer, listOf(request)) ?: throw MeasurerFailed()
        val m = measured[0]
        val width = width(viewport, policy)
        val top = BASELINE - (if (m.lines.isEmpty()) 0.0 else m.lines[0].baseline)
        val op = SceneText.placed(request, m, TEXT_X - m.width / 2.0, top, m.width, TextAlign.CENTER, ColorRef.Token(TEXT))
        val ops = listOf<DrawOp>(DrawOp.Group(model.elementId, listOf(op)))
        val spoken = "Version " + model.version
        val elements = listOf(
            SceneElement(model.elementId, ElementKind.NODE, op.box, HitShape.RoundedRect(op.box, 0.0), op.box, spoken, 0, null, model.range),
        )

        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) source.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, source, control)
        val dark = palette(theme, true, source, control)
        val budget = viewport.budget(SIZE)
        val widthClass = if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED
        val fits = !viewport.widthClass.isBounded || width <= budget
        val fitScale = if (viewport.widthClass.isBounded && width > viewport.widthClass.floor) viewport.widthClass.floor / width else 1.0
        val report = AdaptationReport(
            if (width == FITTED_WIDTH) listOf(Adaptations.FIT_CHART) else emptyList(), fallback, policy, widthClass, null, null, 0, fits,
            SIZE * fitScale, 1, 1, AdaptationDecision.NONE,
        )
        return Scene(width, HEIGHT, light, dark, ops, elements, report, model.accessibilityTitle, model.accDescr, source)
    }

    /** [EstimatedSize.of] for [model]: the canvas the scene draws, which no text changes. */
    @Suppress("UNUSED_PARAMETER")
    fun estimate(model: InfoModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize =
        EstimatedSize(width(viewport, policy), HEIGHT)
}
