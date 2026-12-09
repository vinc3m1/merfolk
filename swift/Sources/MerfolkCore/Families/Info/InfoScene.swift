// The info diagram's scene: internal. Port changes line by line to InfoScene.kt. Arithmetic only
// (tools/check-float-ops.sh).
//
// Mermaid 12.2.0's info renderer (diagrams/info/infoRenderer.ts, MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist; see THIRD_PARTY_NOTICES.md) sizes the picture 400 wide and 100 tall
// (`configureSvgSize(svg, 100, 400, true)`) and draws one text, `v` and its version, 32 points,
// centred on x 100 with its baseline at y 40, in the theme's `textColor` (the diagram's own fill).
// merfolk draws the same, with the version it follows. Adaptive, at a width the 400 points cannot be
// shown at with the text readable, the canvas is its left half (200 points), which holds the text
// centred where Mermaid draws it (Adaptations.fitChart).

enum InfoScene {
    /// Mermaid's canvas width and height.
    static let width = 400.0
    static let height = 100.0

    /// The centre of the version text and its baseline.
    static let textX = 100.0
    static let baseline = 40.0

    /// The version text's size.
    static let size = 32.0

    /// The adaptive canvas for a narrow width: the left half of Mermaid's, the text centred in it.
    static let fittedWidth = 200.0

    /// The text's colour: Mermaid's theme variable, which the diagram's root style fills text with.
    static let textToken = "textColor"

    /// What the diagram draws: `v` and the version, as Mermaid's renderer writes it.
    static func text(_ model: InfoModel) -> String { "v" + model.version }

    /// `theme`'s palette for `dark` with the text colour added, resolved with `source` overrides.
    static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ control: Control) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.forScene(dark, source, control)
        var entries: [PaletteEntry] = []
        entries.reserveCapacity(base.entries.count + 1)
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        entries.append(PaletteEntry(textToken, resolved.color(textToken) ?? Rgba(0, 0, 0, 0xff)))
        return Palette(entries)
    }

    private struct MeasurerFailed: Error {}

    static func scene(
        _ model: InfoModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy
    ) -> SceneResult {
        var scene: Scene?
        do {
            scene = try build(model, measurer, false, theme, control, viewport, policy)
        } catch {
            do {
                scene = try build(model, TestTextMeasurer(), true, theme, control, viewport, policy)
            } catch {
                return SceneResult(nil, [Merfolk.tooLargeToLayOutDiagnostic()])
            }
        }
        guard control.stopReason == nil, let scene else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        return SceneResult(scene, [])
    }

    /// The canvas width: Mermaid's, or adaptive at a bounded width it cannot be read at, its left half.
    private static func canvasWidth(_ viewport: Viewport, _ policy: LayoutPolicy) -> Double {
        policy == .adaptive && width > viewport.budget(size) ? fittedWidth : width
    }

    private static func build(
        _ model: InfoModel, _ measurer: any TextMeasurer, _ fallback: Bool, _ theme: Theme, _ control: Control, _ viewport: Viewport,
        _ policy: LayoutPolicy
    ) throws -> Scene? {
        if !control.charge(2) { return nil }
        let request = TextRequest(text(model), size: size)
        guard let measured = Planner.measureOnce(measurer, [request]), measured.count == 1 else { throw MeasurerFailed() }
        let m = measured[0]
        let w = canvasWidth(viewport, policy)
        let top = baseline - (m.lines.first?.baseline ?? 0.0)
        let op = SceneText.placed(request, m, left: textX - m.width / 2.0, top: top, width: m.width, align: .center, color: .token(textToken))
        let ops: [DrawOp] = [.group(DrawOp.Group(model.elementId, [.text(op)]))]
        let spoken = "Version " + model.version
        let elements = [
            SceneElement(model.elementId, .node, op.box, .roundedRect(HitShape.RoundedRect(op.box, 0.0)), op.box, spoken, 0, nil, model.range)
        ]

        var source: [ThemeOverride] = []
        for v in theme.sources.variables(model.themeVariables) { source.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let light = palette(theme, false, source, control)
        let dark = palette(theme, true, source, control)
        let budget = viewport.budget(size)
        let widthClass = policy == .adaptive ? viewport.widthClass : WidthClass.unbounded
        let fits = !viewport.widthClass.isBounded || w <= budget
        let fitScale = viewport.widthClass.isBounded && w > viewport.widthClass.floor ? viewport.widthClass.floor / w : 1.0
        let report = AdaptationReport(
            w == fittedWidth ? [Adaptations.fitChart] : [], fallback, policy, widthClass, nil, nil, 0, fits, size * fitScale, 1, 1, .none
        )
        return Scene(
            w, height, light, dark, ops, elements, report, accessibilityTitle: model.accessibilityTitle,
            accessibilityDescription: model.accDescr, sourceTheme: source
        )
    }

    /// `EstimatedSize.of` for `model`: the canvas the scene draws, which no text changes.
    static func estimate(_ model: InfoModel, _ viewport: Viewport, _ policy: LayoutPolicy) -> EstimatedSize {
        EstimatedSize(width: canvasWidth(viewport, policy), height: height)
    }
}
