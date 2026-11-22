// The v1 theme, "neo-lite": internal tier (`package` access, Kotlin's @MerfolkInternal).
// Port changes line by line to Theme.kt.
//
// The palettes below are constant tables recorded from Mermaid; ThemeResolver.swift derives the same
// colours (khroma and the redux themes, ported) and must give exactly these with no overrides, so
// they stay as a regression check (ThemeResolverTests, conformance/README.md "Theme colours").

/// An sRGB colour, each channel 0–255.
package struct Rgba: Hashable, Sendable, CustomStringConvertible {
    package let red: Int
    package let green: Int
    package let blue: Int
    package let alpha: Int

    package init(_ red: Int, _ green: Int, _ blue: Int, _ alpha: Int) {
        self.red = red
        self.green = green
        self.blue = blue
        self.alpha = alpha
    }

    /// `#rrggbbaa`, lowercase.
    package func hex() -> String { "#" + Self.hex2(red) + Self.hex2(green) + Self.hex2(blue) + Self.hex2(alpha) }

    package var description: String { hex() }

    private static let digits: [Character] = Array("0123456789abcdef")

    private static func hex2(_ v: Int) -> String { String(digits[(v >> 4) & 15]) + String(digits[v & 15]) }
}

/// A colour in the scene: a theme token, looked up in the light or dark palette when drawing (so a
/// scheme switch is a repaint), or a literal from an element style such as `classDef` (not used yet).
package enum ColorRef: Hashable, Sendable, CustomStringConvertible {
    case token(String)
    case literal(Rgba)

    package var description: String {
        switch self {
        case .token(let name): "token(\(name))"
        case .literal(let color): "literal(\(color))"
        }
    }
}

/// Theme token names. All but `shadowColor` are Mermaid `themeVariables` names.
package enum Tokens {
    /// The page behind the diagram. Views may draw it; the scene does not.
    package static let background = "background"

    /// Node fill.
    package static let mainBkg = "mainBkg"

    /// Node outline.
    package static let nodeBorder = "nodeBorder"

    /// Node and edge label text (Mermaid's `.label text, span` rule).
    package static let nodeTextColor = "nodeTextColor"

    /// Edge lines and arrowheads (Mermaid's `.flowchart-link` and `.marker` rules).
    package static let lineColor = "lineColor"

    /// The box behind an edge label.
    package static let edgeLabelBackground = "edgeLabelBackground"

    /// merfolk's own: the hard offset shadow under each node.
    package static let shadowColor = "shadowColor"
}

/// One resolved token.
package struct PaletteEntry: Hashable, Sendable {
    package let name: String
    package let color: Rgba

    package init(_ name: String, _ color: Rgba) {
        self.name = name
        self.color = color
    }
}

/// Resolved colours for one scheme, in a fixed order.
package struct Palette: Hashable, Sendable {
    package let entries: [PaletteEntry]

    package init(_ entries: [PaletteEntry]) {
        self.entries = entries
    }

    /// The colour of `name`, or nil if this palette has no such token.
    package func color(_ name: String) -> Rgba? {
        for entry in entries {
            if entry.name.utf16.elementsEqual(name.utf16) { return entry.color }
        }
        return nil
    }
}

/// Metric tokens: a change re-runs measurement and layout. Values are Mermaid 12.2.0's for the `neo`
/// look in flowcharts (the shape files in `rendering-util/rendering-elements/shapes/` and the
/// `flowchart` config defaults), in points.
package struct ThemeMetrics: Hashable, Sendable {
    /// Label font size (`fontSize`, 14px).
    package let fontSize: Double
    /// Node labels wrap at this width (`flowchart.wrappingWidth`, 120 in 12.2.0).
    package let nodeLabelMaxWidth: Double
    /// Node labels count as at least this wide, except in circles (`flowchart.minNodeWidth`).
    package let nodeLabelMinWidth: Double
    /// Edge labels wrap at this width (`createText`'s default, 200).
    package let edgeLabelMaxWidth: Double
    /// `squareRect` under neo: 16 × 12 on each side.
    package let rectPaddingX: Double
    package let rectPaddingY: Double
    /// `roundedRect`: `flowchart.padding` (15) on each side.
    package let roundPadding: Double
    /// `stadium` under neo: 40 and 24 in total (not per side).
    package let stadiumPaddingX: Double
    package let stadiumPaddingY: Double
    /// `question` (diamond): `flowchart.padding` added once to the label width and height.
    package let diamondPadding: Double
    /// `circle` under neo: added to the label's half diagonal.
    package let circlePadding: Double
    /// Gap between neighbouring nodes in a rank (`nodeSpacing`).
    package let nodeSpacing: Double
    /// Gap between ranks (`rankSpacing`).
    package let rankSpacing: Double
    /// Gap next to edge bend points (dagre's `edgesep` default).
    package let edgeSpacing: Double
    /// Margin around the whole diagram (`diagramPadding`, dagre's `marginx`/`marginy`).
    package let diagramPadding: Double
    /// How far a self-loop reaches out from its node.
    package let selfLoopSize: Double

    package init(
        fontSize: Double = 14.0,
        nodeLabelMaxWidth: Double = 120.0,
        nodeLabelMinWidth: Double = 120.0,
        edgeLabelMaxWidth: Double = 200.0,
        rectPaddingX: Double = 16.0,
        rectPaddingY: Double = 12.0,
        roundPadding: Double = 15.0,
        stadiumPaddingX: Double = 40.0,
        stadiumPaddingY: Double = 24.0,
        diamondPadding: Double = 15.0,
        circlePadding: Double = 16.0,
        nodeSpacing: Double = 50.0,
        rankSpacing: Double = 50.0,
        edgeSpacing: Double = 20.0,
        diagramPadding: Double = 8.0,
        selfLoopSize: Double = 20.0
    ) {
        self.fontSize = fontSize
        self.nodeLabelMaxWidth = nodeLabelMaxWidth
        self.nodeLabelMinWidth = nodeLabelMinWidth
        self.edgeLabelMaxWidth = edgeLabelMaxWidth
        self.rectPaddingX = rectPaddingX
        self.rectPaddingY = rectPaddingY
        self.roundPadding = roundPadding
        self.stadiumPaddingX = stadiumPaddingX
        self.stadiumPaddingY = stadiumPaddingY
        self.diamondPadding = diamondPadding
        self.circlePadding = circlePadding
        self.nodeSpacing = nodeSpacing
        self.rankSpacing = rankSpacing
        self.edgeSpacing = edgeSpacing
        self.diagramPadding = diagramPadding
        self.selfLoopSize = selfLoopSize
    }
}

/// Geometry tokens: a change rebuilds the scene from the cached layout. One exception in v1:
/// `cornerRadius` is also read by the layout, which clips edge ends to the rounded outline.
package struct ThemeGeometry: Hashable, Sendable {
    /// Rounded node corners (`radius`, 12 in the redux themes).
    package let cornerRadius: Double
    /// Node outlines and normal edges (`strokeWidth`).
    package let strokeWidth: Double
    /// `==>` edges (`.edge-thickness-thick`).
    package let thickStrokeWidth: Double
    /// `-.->` edges: dash and gap (neo's `generateDashArray`).
    package let dottedDash: Double
    package let dottedGap: Double
    /// The hard shadow's offset (`feDropShadow dx=4 dy=4`).
    package let shadowOffsetX: Double
    package let shadowOffsetY: Double
    /// Arrowhead length and base width (neo's `pointEnd-margin` marker: 11.5 × 14 drawn 10.5 long).
    package let arrowLength: Double
    package let arrowWidth: Double
    /// An edge line stops this far before the arrow tip (neo's `arrow_point` offset).
    package let arrowLineInset: Double

    package init(
        cornerRadius: Double = 12.0,
        strokeWidth: Double = 2.0,
        thickStrokeWidth: Double = 3.5,
        dottedDash: Double = 2.0,
        dottedGap: Double = 2.0,
        shadowOffsetX: Double = 4.0,
        shadowOffsetY: Double = 4.0,
        arrowLength: Double = 10.5,
        arrowWidth: Double = 12.8,
        arrowLineInset: Double = 4.0
    ) {
        self.cornerRadius = cornerRadius
        self.strokeWidth = strokeWidth
        self.thickStrokeWidth = thickStrokeWidth
        self.dottedDash = dottedDash
        self.dottedGap = dottedGap
        self.shadowOffsetX = shadowOffsetX
        self.shadowOffsetY = shadowOffsetY
        self.arrowLength = arrowLength
        self.arrowWidth = arrowWidth
        self.arrowLineInset = arrowLineInset
    }
}

/// A complete theme: sizes shared by both schemes, and one palette per scheme.
package struct Theme: Hashable, Sendable {
    package let metrics: ThemeMetrics
    package let geometry: ThemeGeometry
    package let light: Palette
    package let dark: Palette

    package init(metrics: ThemeMetrics, geometry: ThemeGeometry, light: Palette, dark: Palette) {
        self.metrics = metrics
        self.geometry = geometry
        self.light = light
        self.dark = dark
    }

    /// neo-lite. Colours are what Mermaid 12.2.0 resolves for `redux-color` (light) and
    /// `redux-dark-color` (dark) with no overrides, recorded with `mermaid.initialize({theme})` and
    /// `mermaidAPI.getConfig().themeVariables`, converted to hex with khroma. The dark shadow is
    /// merfolk's (black at 24%, theming doc section 2); Mermaid's is white at 6%.
    package static let neoLite = Theme(
        metrics: ThemeMetrics(),
        geometry: ThemeGeometry(),
        light: Palette([
            PaletteEntry(Tokens.background, Rgba(0xff, 0xff, 0xff, 0xff)), // #ffffff
            PaletteEntry(Tokens.mainBkg, Rgba(0xff, 0xff, 0xff, 0xff)), // #ffffff
            PaletteEntry(Tokens.nodeBorder, Rgba(0x28, 0x25, 0x3d, 0xff)), // #28253D
            PaletteEntry(Tokens.nodeTextColor, Rgba(0x28, 0x25, 0x3d, 0xff)), // #28253D
            PaletteEntry(Tokens.lineColor, Rgba(0x00, 0x00, 0x00, 0xff)), // #000000
            PaletteEntry(Tokens.edgeLabelBackground, Rgba(0xcc, 0xcc, 0xcc, 0xff)), // hsl(-120, 0%, 80%)
            PaletteEntry(Tokens.shadowColor, Rgba(0x00, 0x00, 0x00, 0x0f)), // black, flood-opacity 0.06
        ]),
        dark: Palette([
            PaletteEntry(Tokens.background, Rgba(0x33, 0x33, 0x33, 0xff)), // #333
            PaletteEntry(Tokens.mainBkg, Rgba(0x11, 0x11, 0x13, 0xff)), // #111113
            PaletteEntry(Tokens.nodeBorder, Rgba(0xff, 0xff, 0xff, 0xff)), // #FFFFFF
            PaletteEntry(Tokens.nodeTextColor, Rgba(0xe0, 0xdf, 0xdf, 0xff)), // #e0dfdf
            PaletteEntry(Tokens.lineColor, Rgba(0xcc, 0xcc, 0xcc, 0xff)), // #cccccc
            PaletteEntry(Tokens.edgeLabelBackground, Rgba(0x47, 0x49, 0x49, 0xff)), // hsl(180, 1.587%, 28.353%)
            PaletteEntry(Tokens.shadowColor, Rgba(0x00, 0x00, 0x00, 0x3d)), // merfolk: black at 24%
        ])
    )
}
