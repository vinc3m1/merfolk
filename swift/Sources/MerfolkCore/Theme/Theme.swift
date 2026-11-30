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

    /// merfolk's own: the hard offset shadow under each node and cluster.
    package static let shadowColor = "shadowColor"

    /// Cluster titles (Mermaid's `.cluster-label` rule).
    package static let titleColor = "titleColor"

    /// A subgraph's fill in an entity relationship diagram: Mermaid's ER styles paint `.cluster rect`
    /// with `clusterBkg`, and stamp no palette slot on clusters (its outline is ``nodeBorder``).
    package static let clusterBkg = "clusterBkg"

    /// The box behind a relationship label in an entity relationship diagram (`erEdgeLabelBackground`).
    package static let erEdgeLabelBackground = "erEdgeLabelBackground"

    /// How many cluster colour slots the palettes hold (Mermaid's 12-colour `borderColorArray`).
    package static let clusterSlots = 12

    /// The outline of a cluster in colour slot `slot` (0 to ``clusterSlots`` - 1): `borderColorArray[slot]`.
    /// Mermaid 12.2.0 colours each subgraph from the palette, by its declaration index mod 12.
    package static func clusterBorder(_ slot: Int) -> String { "borderColorArray[\(slot)]" }

    /// The fill of a cluster in colour slot `slot`: `bkgColorArray[slot]`.
    package static func clusterFill(_ slot: Int) -> String { "bkgColorArray[\(slot)]" }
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
    /// Gap between neighbouring nodes in a rank. Pele's flowchart default (40), not Mermaid's 50 for
    /// dagre: the spacings below are the layout engine's, and Pele's are tuned for its routing.
    package let nodeSpacing: Double
    /// Gap between ranks: Pele's 48 (Mermaid's `rankSpacing` is 50 for dagre).
    package let rankSpacing: Double
    /// Gap between edges side by side: Pele's 16.
    package let edgeSpacing: Double
    /// Gap between edges that cross a cluster's border side by side: Pele's 20.
    package let portSpacing: Double
    /// Room inside a cluster around its contents, on the sides and at the bottom: Pele's 20.
    package let clusterPadding: Double
    /// Margin around the whole diagram (`diagramPadding`, dagre's `marginx`/`marginy`; Pele's 8 too).
    package let diagramPadding: Double
    /// How far the first self-loop on a node reaches out from it; each further one 8 more (Pele's 26).
    package let selfLoopSize: Double
    /// `flowchart.padding` (15), which most of Mermaid's other shapes pad their labels by (NodeShapes.swift).
    package let nodePadding: Double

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
        nodeSpacing: Double = 40.0,
        rankSpacing: Double = 48.0,
        edgeSpacing: Double = 16.0,
        portSpacing: Double = 20.0,
        clusterPadding: Double = 20.0,
        diagramPadding: Double = 8.0,
        selfLoopSize: Double = 26.0,
        nodePadding: Double = 15.0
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
        self.portSpacing = portSpacing
        self.clusterPadding = clusterPadding
        self.diagramPadding = diagramPadding
        self.selfLoopSize = selfLoopSize
        self.nodePadding = nodePadding
    }
}

/// Geometry tokens: a change rebuilds the scene from the cached layout. Two exceptions in v1:
/// `cornerRadius` is also read by the layout, which moves edge ends onto the rounded outline, and
/// `arrowLength` is the room the layout leaves for an arrowhead when it places edge labels.
package struct ThemeGeometry: Hashable, Sendable {
    /// Rounded node corners (`radius`, 12 in the redux themes).
    package let cornerRadius: Double
    /// Node outlines and normal edges (`strokeWidth`).
    package let strokeWidth: Double
    /// Cluster outlines (Mermaid's `.cluster rect`, 1px). Clusters have square corners, as in Mermaid.
    package let clusterStrokeWidth: Double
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
    /// An arrowhead at the start of an edge (`<-->`): neo's `pointStart-margin` marker, 11.5 × 14 at scale 1.
    package let startArrowLength: Double
    package let startArrowWidth: Double
    /// Circle ends (`--o`): neo's `circleEnd-margin` and `circleStart-margin` markers, a filled circle
    /// of radius 5 drawn at 1.4: radius 7, its centre 10.15 from the end at the end of an edge and
    /// 9.8 from it at the start.
    package let circleRadius: Double
    package let circleEndOffset: Double
    package let circleStartOffset: Double
    /// Cross ends (`--x`): neo's `crossEnd-margin` and `crossStart-margin` markers, two strokes 13 long
    /// drawn at 0.8: each reaches 5.2 along and 5.2 across from its centre, 2 wide (2.5 at 0.8), the
    /// centre 8.16 from the end at the end of an edge and 8.8 from it at the start.
    package let crossHalf: Double
    package let crossStrokeWidth: Double
    package let crossEndOffset: Double
    package let crossStartOffset: Double
    /// An edge line stops this far before a cross or a circle end (neo's `arrow_cross`, `arrow_circle` offsets).
    package let markLineInset: Double

    package init(
        cornerRadius: Double = 12.0,
        strokeWidth: Double = 2.0,
        clusterStrokeWidth: Double = 1.0,
        thickStrokeWidth: Double = 3.5,
        dottedDash: Double = 2.0,
        dottedGap: Double = 2.0,
        shadowOffsetX: Double = 4.0,
        shadowOffsetY: Double = 4.0,
        arrowLength: Double = 10.5,
        arrowWidth: Double = 12.8,
        arrowLineInset: Double = 4.0,
        startArrowLength: Double = 11.5,
        startArrowWidth: Double = 14.0,
        circleRadius: Double = 7.0,
        circleEndOffset: Double = 10.15,
        circleStartOffset: Double = 9.8,
        crossHalf: Double = 5.2,
        crossStrokeWidth: Double = 2.0,
        crossEndOffset: Double = 8.16,
        crossStartOffset: Double = 8.8,
        markLineInset: Double = 12.5
    ) {
        self.cornerRadius = cornerRadius
        self.strokeWidth = strokeWidth
        self.clusterStrokeWidth = clusterStrokeWidth
        self.thickStrokeWidth = thickStrokeWidth
        self.dottedDash = dottedDash
        self.dottedGap = dottedGap
        self.shadowOffsetX = shadowOffsetX
        self.shadowOffsetY = shadowOffsetY
        self.arrowLength = arrowLength
        self.arrowWidth = arrowWidth
        self.arrowLineInset = arrowLineInset
        self.startArrowLength = startArrowLength
        self.startArrowWidth = startArrowWidth
        self.circleRadius = circleRadius
        self.circleEndOffset = circleEndOffset
        self.circleStartOffset = circleStartOffset
        self.crossHalf = crossHalf
        self.crossStrokeWidth = crossStrokeWidth
        self.crossEndOffset = crossEndOffset
        self.crossStartOffset = crossStartOffset
        self.markLineInset = markLineInset
    }
}

/// A complete theme: sizes shared by both schemes, one palette per scheme, and what the scene takes from
/// the source's own styling (`sources`; by default every style as written).
package struct Theme: Hashable, Sendable {
    package let metrics: ThemeMetrics
    package let geometry: ThemeGeometry
    package let light: Palette
    package let dark: Palette
    package let sources: SourceFilter

    package init(metrics: ThemeMetrics, geometry: ThemeGeometry, light: Palette, dark: Palette, sources: SourceFilter = .all) {
        self.metrics = metrics
        self.geometry = geometry
        self.light = light
        self.dark = dark
        self.sources = sources
    }

    /// neo-lite. Colours are what Mermaid 12.2.0 resolves for `redux-color` (light) and
    /// `redux-dark-color` (dark) with no overrides, recorded with `mermaid.initialize({theme})` and
    /// `mermaidAPI.getConfig().themeVariables`, converted to hex with khroma. The dark shadow is
    /// merfolk's (black at 24%, theming doc section 2); Mermaid's is white at 6%. Clusters take
    /// the palette slots Mermaid stamps on them (`data-color-id`, declaration index mod 12):
    /// `borderColorArray` for the outline and `bkgColorArray` for the fill. `redux-dark-color`
    /// has no `bkgColorArray`, so its clusters fall back to `clusterBkg`, which the dark
    /// palette's fill slots hold.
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
            PaletteEntry(Tokens.titleColor, Rgba(0x00, 0x00, 0x00, 0xff)), // #000000
            PaletteEntry(Tokens.clusterBkg, Rgba(0xf9, 0xf9, 0xfb, 0xff)), // #F9F9FB
            PaletteEntry(Tokens.erEdgeLabelBackground, Rgba(0xff, 0xff, 0xff, 0xff)), // #FFFFFF
            PaletteEntry(Tokens.clusterBorder(0), Rgba(0xe8, 0x79, 0xf9, 0xff)), // #E879F9
            PaletteEntry(Tokens.clusterBorder(1), Rgba(0x2d, 0xd4, 0xbf, 0xff)), // #2DD4BF
            PaletteEntry(Tokens.clusterBorder(2), Rgba(0xfb, 0x92, 0x3c, 0xff)), // #FB923C
            PaletteEntry(Tokens.clusterBorder(3), Rgba(0x22, 0xd3, 0xee, 0xff)), // #22D3EE
            PaletteEntry(Tokens.clusterBorder(4), Rgba(0x4a, 0xde, 0x80, 0xff)), // #4ADE80
            PaletteEntry(Tokens.clusterBorder(5), Rgba(0xa7, 0x8b, 0xfa, 0xff)), // #A78BFA
            PaletteEntry(Tokens.clusterBorder(6), Rgba(0xf8, 0x71, 0x71, 0xff)), // #F87171
            PaletteEntry(Tokens.clusterBorder(7), Rgba(0xfa, 0xcc, 0x15, 0xff)), // #FACC15
            PaletteEntry(Tokens.clusterBorder(8), Rgba(0x81, 0x8c, 0xf8, 0xff)), // #818CF8
            PaletteEntry(Tokens.clusterBorder(9), Rgba(0xa3, 0xe6, 0x35, 0xff)), // #A3E635 (the theme has a trailing space)
            PaletteEntry(Tokens.clusterBorder(10), Rgba(0x38, 0xbd, 0xf8, 0xff)), // #38BDF8
            PaletteEntry(Tokens.clusterBorder(11), Rgba(0xfb, 0x71, 0x85, 0xff)), // #FB7185
            PaletteEntry(Tokens.clusterFill(0), Rgba(0xfd, 0xf4, 0xff, 0xff)), // #FDF4FF
            PaletteEntry(Tokens.clusterFill(1), Rgba(0xf0, 0xfd, 0xfa, 0xff)), // #F0FDFA
            PaletteEntry(Tokens.clusterFill(2), Rgba(0xff, 0xf7, 0xed, 0xff)), // #FFF7ED
            PaletteEntry(Tokens.clusterFill(3), Rgba(0xec, 0xfe, 0xff, 0xff)), // #ECFEFF
            PaletteEntry(Tokens.clusterFill(4), Rgba(0xf0, 0xfd, 0xf4, 0xff)), // #F0FDF4
            PaletteEntry(Tokens.clusterFill(5), Rgba(0xf5, 0xf3, 0xff, 0xff)), // #F5F3FF
            PaletteEntry(Tokens.clusterFill(6), Rgba(0xfe, 0xf2, 0xf2, 0xff)), // #FEF2F2
            PaletteEntry(Tokens.clusterFill(7), Rgba(0xfe, 0xfc, 0xe8, 0xff)), // #FEFCE8
            PaletteEntry(Tokens.clusterFill(8), Rgba(0xee, 0xf2, 0xff, 0xff)), // #EEF2FF
            PaletteEntry(Tokens.clusterFill(9), Rgba(0xf7, 0xfe, 0xe7, 0xff)), // #F7FEE7
            PaletteEntry(Tokens.clusterFill(10), Rgba(0xf0, 0xf9, 0xff, 0xff)), // #F0F9FF
            PaletteEntry(Tokens.clusterFill(11), Rgba(0xff, 0xf1, 0xf2, 0xff)), // #FFF1F2
        ]),
        dark: Palette([
            PaletteEntry(Tokens.background, Rgba(0x33, 0x33, 0x33, 0xff)), // #333
            PaletteEntry(Tokens.mainBkg, Rgba(0x11, 0x11, 0x13, 0xff)), // #111113
            PaletteEntry(Tokens.nodeBorder, Rgba(0xff, 0xff, 0xff, 0xff)), // #FFFFFF
            PaletteEntry(Tokens.nodeTextColor, Rgba(0xe0, 0xdf, 0xdf, 0xff)), // #e0dfdf
            PaletteEntry(Tokens.lineColor, Rgba(0xcc, 0xcc, 0xcc, 0xff)), // #cccccc
            PaletteEntry(Tokens.edgeLabelBackground, Rgba(0x47, 0x49, 0x49, 0xff)), // hsl(180, 1.587%, 28.353%)
            PaletteEntry(Tokens.shadowColor, Rgba(0x00, 0x00, 0x00, 0x3d)), // merfolk: black at 24%
            PaletteEntry(Tokens.titleColor, Rgba(0xdf, 0xe0, 0xe0, 0xff)), // rgb(223, 223.67, 224)
            PaletteEntry(Tokens.clusterBkg, Rgba(0x1e, 0x1a, 0x2e, 0xff)), // #1E1A2E
            PaletteEntry(Tokens.erEdgeLabelBackground, Rgba(0x16, 0x14, 0x1f, 0xff)), // #16141F
            PaletteEntry(Tokens.clusterBorder(0), Rgba(0xe8, 0x79, 0xf9, 0xff)), // #E879F9
            PaletteEntry(Tokens.clusterBorder(1), Rgba(0x2d, 0xd4, 0xbf, 0xff)), // #2DD4BF
            PaletteEntry(Tokens.clusterBorder(2), Rgba(0xfb, 0x92, 0x3c, 0xff)), // #FB923C
            PaletteEntry(Tokens.clusterBorder(3), Rgba(0x22, 0xd3, 0xee, 0xff)), // #22D3EE
            PaletteEntry(Tokens.clusterBorder(4), Rgba(0x4a, 0xde, 0x80, 0xff)), // #4ADE80
            PaletteEntry(Tokens.clusterBorder(5), Rgba(0xa7, 0x8b, 0xfa, 0xff)), // #A78BFA
            PaletteEntry(Tokens.clusterBorder(6), Rgba(0xf8, 0x71, 0x71, 0xff)), // #F87171
            PaletteEntry(Tokens.clusterBorder(7), Rgba(0xfa, 0xcc, 0x15, 0xff)), // #FACC15
            PaletteEntry(Tokens.clusterBorder(8), Rgba(0x81, 0x8c, 0xf8, 0xff)), // #818CF8
            PaletteEntry(Tokens.clusterBorder(9), Rgba(0xa3, 0xe6, 0x35, 0xff)), // #A3E635 (the theme has a trailing space)
            PaletteEntry(Tokens.clusterBorder(10), Rgba(0x38, 0xbd, 0xf8, 0xff)), // #38BDF8
            PaletteEntry(Tokens.clusterBorder(11), Rgba(0xfb, 0x71, 0x85, 0xff)), // #FB7185
            PaletteEntry(Tokens.clusterFill(0), Rgba(0x1e, 0x1a, 0x2e, 0xff)), // clusterBkg #1E1A2E: the dark theme has no bkgColorArray
            PaletteEntry(Tokens.clusterFill(1), Rgba(0x1e, 0x1a, 0x2e, 0xff)), // clusterBkg #1E1A2E: the dark theme has no bkgColorArray
            PaletteEntry(Tokens.clusterFill(2), Rgba(0x1e, 0x1a, 0x2e, 0xff)), // clusterBkg #1E1A2E: the dark theme has no bkgColorArray
            PaletteEntry(Tokens.clusterFill(3), Rgba(0x1e, 0x1a, 0x2e, 0xff)), // clusterBkg #1E1A2E: the dark theme has no bkgColorArray
            PaletteEntry(Tokens.clusterFill(4), Rgba(0x1e, 0x1a, 0x2e, 0xff)), // clusterBkg #1E1A2E: the dark theme has no bkgColorArray
            PaletteEntry(Tokens.clusterFill(5), Rgba(0x1e, 0x1a, 0x2e, 0xff)), // clusterBkg #1E1A2E: the dark theme has no bkgColorArray
            PaletteEntry(Tokens.clusterFill(6), Rgba(0x1e, 0x1a, 0x2e, 0xff)), // clusterBkg #1E1A2E: the dark theme has no bkgColorArray
            PaletteEntry(Tokens.clusterFill(7), Rgba(0x1e, 0x1a, 0x2e, 0xff)), // clusterBkg #1E1A2E: the dark theme has no bkgColorArray
            PaletteEntry(Tokens.clusterFill(8), Rgba(0x1e, 0x1a, 0x2e, 0xff)), // clusterBkg #1E1A2E: the dark theme has no bkgColorArray
            PaletteEntry(Tokens.clusterFill(9), Rgba(0x1e, 0x1a, 0x2e, 0xff)), // clusterBkg #1E1A2E: the dark theme has no bkgColorArray
            PaletteEntry(Tokens.clusterFill(10), Rgba(0x1e, 0x1a, 0x2e, 0xff)), // clusterBkg #1E1A2E: the dark theme has no bkgColorArray
            PaletteEntry(Tokens.clusterFill(11), Rgba(0x1e, 0x1a, 0x2e, 0xff)), // clusterBkg #1E1A2E: the dark theme has no bkgColorArray
        ])
    )
}
