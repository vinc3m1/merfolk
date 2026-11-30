package com.makeramen.merfolk.core

// The v1 theme, "neo-lite": internal tier. Port changes line by line to Theme.swift.
//
// The palettes below are constant tables recorded from Mermaid; ThemeResolver.kt derives the same
// colours (khroma and the redux themes, ported) and must give exactly these with no overrides, so
// they stay as a regression check (ThemeResolverTest, conformance/README.md "Theme colours").

/** An sRGB colour, each channel 0–255. */
@MerfolkInternal
public class Rgba(public val red: Int, public val green: Int, public val blue: Int, public val alpha: Int) {
    /** `#rrggbbaa`, lowercase. */
    public fun hex(): String = "#" + hex2(red) + hex2(green) + hex2(blue) + hex2(alpha)

    override fun equals(other: Any?): Boolean =
        other is Rgba && red == other.red && green == other.green && blue == other.blue && alpha == other.alpha

    override fun hashCode(): Int {
        var result = red
        result = 31 * result + green
        result = 31 * result + blue
        result = 31 * result + alpha
        return result
    }

    override fun toString(): String = hex()

    private companion object {
        private const val DIGITS = "0123456789abcdef"

        fun hex2(v: Int): String = DIGITS[(v shr 4) and 15].toString() + DIGITS[v and 15].toString()
    }
}

/**
 * A colour in the scene: a theme token, looked up in the light or dark palette when drawing (so a
 * scheme switch is a repaint), or a literal from an element style such as `classDef` (not used yet).
 */
@MerfolkInternal
public sealed interface ColorRef {
    public class Token(public val name: String) : ColorRef {
        override fun equals(other: Any?): Boolean = other is Token && name == other.name

        override fun hashCode(): Int = name.hashCode()

        override fun toString(): String = "token($name)"
    }

    public class Literal(public val color: Rgba) : ColorRef {
        override fun equals(other: Any?): Boolean = other is Literal && color == other.color

        override fun hashCode(): Int = color.hashCode()

        override fun toString(): String = "literal($color)"
    }
}

/** Theme token names. All but [SHADOW_COLOR] are Mermaid `themeVariables` names. */
@MerfolkInternal
public object Tokens {
    /** The page behind the diagram. Views may draw it; the scene does not. */
    public const val BACKGROUND: String = "background"

    /** Node fill. */
    public const val MAIN_BKG: String = "mainBkg"

    /** Node outline. */
    public const val NODE_BORDER: String = "nodeBorder"

    /** Node and edge label text (Mermaid's `.label text, span` rule). */
    public const val NODE_TEXT_COLOR: String = "nodeTextColor"

    /** Edge lines and arrowheads (Mermaid's `.flowchart-link` and `.marker` rules). */
    public const val LINE_COLOR: String = "lineColor"

    /** The box behind an edge label. */
    public const val EDGE_LABEL_BACKGROUND: String = "edgeLabelBackground"

    /** merfolk's own: the hard offset shadow under each node and cluster. */
    public const val SHADOW_COLOR: String = "shadowColor"

    /** Cluster titles (Mermaid's `.cluster-label` rule). */
    public const val TITLE_COLOR: String = "titleColor"

    /**
     * A subgraph's fill in an entity relationship diagram: Mermaid's ER styles paint `.cluster rect`
     * with `clusterBkg`, and stamp no palette slot on clusters (its outline is [NODE_BORDER]).
     */
    internal const val CLUSTER_BKG: String = "clusterBkg"

    /** The box behind a relationship label in an entity relationship diagram (`erEdgeLabelBackground`). */
    internal const val ER_EDGE_LABEL_BACKGROUND: String = "erEdgeLabelBackground"

    /** How many cluster colour slots the palettes hold (Mermaid's 12-colour `borderColorArray`). */
    public const val CLUSTER_SLOTS: Int = 12

    /**
     * The outline of a cluster in colour slot [slot] (0 to [CLUSTER_SLOTS] - 1): `borderColorArray[slot]`.
     * Mermaid 12.2.0 colours each subgraph from the palette, by its declaration index mod 12.
     */
    public fun clusterBorder(slot: Int): String = "borderColorArray[$slot]"

    /** The fill of a cluster in colour slot [slot]: `bkgColorArray[slot]`. */
    public fun clusterFill(slot: Int): String = "bkgColorArray[$slot]"
}

/** One resolved token. */
@MerfolkInternal
public class PaletteEntry(public val name: String, public val color: Rgba)

/** Resolved colours for one scheme, in a fixed order. */
@MerfolkInternal
public class Palette(public val entries: List<PaletteEntry>) {
    /** The colour of [name], or null if this palette has no such token. */
    public fun color(name: String): Rgba? {
        for (entry in entries) {
            if (entry.name == name) return entry.color
        }
        return null
    }
}

/**
 * Metric tokens: a change re-runs measurement and layout. Values are Mermaid 12.2.0's for the `neo`
 * look in flowcharts (the shape files in `rendering-util/rendering-elements/shapes/` and the
 * `flowchart` config defaults), in points.
 */
@MerfolkInternal
public class ThemeMetrics(
    /** Label font size (`fontSize`, 14px). */
    public val fontSize: Double = 14.0,
    /** Node labels wrap at this width (`flowchart.wrappingWidth`, 120 in 12.2.0). */
    public val nodeLabelMaxWidth: Double = 120.0,
    /** Node labels count as at least this wide, except in circles (`flowchart.minNodeWidth`). */
    public val nodeLabelMinWidth: Double = 120.0,
    /** Edge labels wrap at this width (`createText`'s default, 200). */
    public val edgeLabelMaxWidth: Double = 200.0,
    /** `squareRect` under neo: 16 × 12 on each side. */
    public val rectPaddingX: Double = 16.0,
    public val rectPaddingY: Double = 12.0,
    /** `roundedRect`: `flowchart.padding` (15) on each side. */
    public val roundPadding: Double = 15.0,
    /** `stadium` under neo: 40 and 24 in total (not per side). */
    public val stadiumPaddingX: Double = 40.0,
    public val stadiumPaddingY: Double = 24.0,
    /** `question` (diamond): `flowchart.padding` added once to the label width and height. */
    public val diamondPadding: Double = 15.0,
    /** `circle` under neo: added to the label's half diagonal. */
    public val circlePadding: Double = 16.0,
    /**
     * Gap between neighbouring nodes in a rank. Pele's flowchart default (40), not Mermaid's 50 for
     * dagre: the spacings below are the layout engine's, and Pele's are tuned for its routing.
     */
    public val nodeSpacing: Double = 40.0,
    /** Gap between ranks: Pele's 48 (Mermaid's `rankSpacing` is 50 for dagre). */
    public val rankSpacing: Double = 48.0,
    /** Gap between edges side by side: Pele's 16. */
    public val edgeSpacing: Double = 16.0,
    /** Gap between edges that cross a cluster's border side by side: Pele's 20. */
    public val portSpacing: Double = 20.0,
    /** Room inside a cluster around its contents, on the sides and at the bottom: Pele's 20. */
    public val clusterPadding: Double = 20.0,
    /** Margin around the whole diagram (`diagramPadding`, dagre's `marginx`/`marginy`; Pele's 8 too). */
    public val diagramPadding: Double = 8.0,
    /** How far the first self-loop on a node reaches out from it; each further one 8 more (Pele's 26). */
    public val selfLoopSize: Double = 26.0,
    /** `flowchart.padding` (15), which most of Mermaid's other shapes pad their labels by (NodeShapes.kt). */
    public val nodePadding: Double = 15.0,
)

/**
 * Geometry tokens: a change rebuilds the scene from the cached layout. Two exceptions in v1:
 * [cornerRadius] is also read by the layout, which moves edge ends onto the rounded outline, and
 * [arrowLength] is the room the layout leaves for an arrowhead when it places edge labels.
 */
@MerfolkInternal
public class ThemeGeometry(
    /** Rounded node corners (`radius`, 12 in the redux themes). */
    public val cornerRadius: Double = 12.0,
    /** Node outlines and normal edges (`strokeWidth`). */
    public val strokeWidth: Double = 2.0,
    /** Cluster outlines (Mermaid's `.cluster rect`, 1px). Clusters have square corners, as in Mermaid. */
    public val clusterStrokeWidth: Double = 1.0,
    /** `==>` edges (`.edge-thickness-thick`). */
    public val thickStrokeWidth: Double = 3.5,
    /** `-.->` edges: dash and gap (neo's `generateDashArray`). */
    public val dottedDash: Double = 2.0,
    public val dottedGap: Double = 2.0,
    /** The hard shadow's offset (`feDropShadow dx=4 dy=4`). */
    public val shadowOffsetX: Double = 4.0,
    public val shadowOffsetY: Double = 4.0,
    /** Arrowhead length and base width (neo's `pointEnd-margin` marker: 11.5 × 14 drawn 10.5 long). */
    public val arrowLength: Double = 10.5,
    public val arrowWidth: Double = 12.8,
    /** An edge line stops this far before the arrow tip (neo's `arrow_point` offset). */
    public val arrowLineInset: Double = 4.0,
    /** An arrowhead at the start of an edge (`<-->`): neo's `pointStart-margin` marker, 11.5 × 14 at scale 1. */
    public val startArrowLength: Double = 11.5,
    public val startArrowWidth: Double = 14.0,
    /**
     * Circle ends (`--o`): neo's `circleEnd-margin` and `circleStart-margin` markers, a filled circle
     * of radius 5 drawn at 1.4: radius 7, its centre 10.15 from the end at the end of an edge and
     * 9.8 from it at the start.
     */
    public val circleRadius: Double = 7.0,
    public val circleEndOffset: Double = 10.15,
    public val circleStartOffset: Double = 9.8,
    /**
     * Cross ends (`--x`): neo's `crossEnd-margin` and `crossStart-margin` markers, two strokes 13 long
     * drawn at 0.8: each reaches 5.2 along and 5.2 across from its centre, 2 wide (2.5 at 0.8), the
     * centre 8.16 from the end at the end of an edge and 8.8 from it at the start.
     */
    public val crossHalf: Double = 5.2,
    public val crossStrokeWidth: Double = 2.0,
    public val crossEndOffset: Double = 8.16,
    public val crossStartOffset: Double = 8.8,
    /** An edge line stops this far before a cross or a circle end (neo's `arrow_cross`, `arrow_circle` offsets). */
    public val markLineInset: Double = 12.5,
)

/**
 * A complete theme: sizes shared by both schemes, one palette per scheme, and what the scene takes from
 * the source's own styling ([sources]; by default every style as written).
 */
@MerfolkInternal
public class Theme(
    public val metrics: ThemeMetrics,
    public val geometry: ThemeGeometry,
    public val light: Palette,
    public val dark: Palette,
    public val sources: SourceFilter = SourceFilter.ALL,
) {
    public companion object {
        /**
         * neo-lite. Colours are what Mermaid 12.2.0 resolves for `redux-color` (light) and
         * `redux-dark-color` (dark) with no overrides, recorded with `mermaid.initialize({theme})` and
         * `mermaidAPI.getConfig().themeVariables`, converted to hex with khroma. The dark shadow is
         * merfolk's (black at 24%, theming doc section 2); Mermaid's is white at 6%. Clusters take
         * the palette slots Mermaid stamps on them (`data-color-id`, declaration index mod 12):
         * `borderColorArray` for the outline and `bkgColorArray` for the fill. `redux-dark-color`
         * has no `bkgColorArray`, so its clusters fall back to `clusterBkg`, which the dark
         * palette's fill slots hold.
         */
        public val NEO_LITE: Theme = Theme(
            ThemeMetrics(),
            ThemeGeometry(),
            Palette(
                listOf(
                    PaletteEntry(Tokens.BACKGROUND, Rgba(0xff, 0xff, 0xff, 0xff)), // #ffffff
                    PaletteEntry(Tokens.MAIN_BKG, Rgba(0xff, 0xff, 0xff, 0xff)), // #ffffff
                    PaletteEntry(Tokens.NODE_BORDER, Rgba(0x28, 0x25, 0x3d, 0xff)), // #28253D
                    PaletteEntry(Tokens.NODE_TEXT_COLOR, Rgba(0x28, 0x25, 0x3d, 0xff)), // #28253D
                    PaletteEntry(Tokens.LINE_COLOR, Rgba(0x00, 0x00, 0x00, 0xff)), // #000000
                    PaletteEntry(Tokens.EDGE_LABEL_BACKGROUND, Rgba(0xcc, 0xcc, 0xcc, 0xff)), // hsl(-120, 0%, 80%)
                    PaletteEntry(Tokens.SHADOW_COLOR, Rgba(0x00, 0x00, 0x00, 0x0f)), // black, flood-opacity 0.06
                    PaletteEntry(Tokens.TITLE_COLOR, Rgba(0x00, 0x00, 0x00, 0xff)), // #000000
                    PaletteEntry(Tokens.CLUSTER_BKG, Rgba(0xf9, 0xf9, 0xfb, 0xff)), // #F9F9FB
                    PaletteEntry(Tokens.ER_EDGE_LABEL_BACKGROUND, Rgba(0xff, 0xff, 0xff, 0xff)), // #FFFFFF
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
                ),
            ),
            Palette(
                listOf(
                    PaletteEntry(Tokens.BACKGROUND, Rgba(0x33, 0x33, 0x33, 0xff)), // #333
                    PaletteEntry(Tokens.MAIN_BKG, Rgba(0x11, 0x11, 0x13, 0xff)), // #111113
                    PaletteEntry(Tokens.NODE_BORDER, Rgba(0xff, 0xff, 0xff, 0xff)), // #FFFFFF
                    PaletteEntry(Tokens.NODE_TEXT_COLOR, Rgba(0xe0, 0xdf, 0xdf, 0xff)), // #e0dfdf
                    PaletteEntry(Tokens.LINE_COLOR, Rgba(0xcc, 0xcc, 0xcc, 0xff)), // #cccccc
                    PaletteEntry(Tokens.EDGE_LABEL_BACKGROUND, Rgba(0x47, 0x49, 0x49, 0xff)), // hsl(180, 1.587%, 28.353%)
                    PaletteEntry(Tokens.SHADOW_COLOR, Rgba(0x00, 0x00, 0x00, 0x3d)), // merfolk: black at 24%
                    PaletteEntry(Tokens.TITLE_COLOR, Rgba(0xdf, 0xe0, 0xe0, 0xff)), // rgb(223, 223.67, 224)
                    PaletteEntry(Tokens.CLUSTER_BKG, Rgba(0x1e, 0x1a, 0x2e, 0xff)), // #1E1A2E
                    PaletteEntry(Tokens.ER_EDGE_LABEL_BACKGROUND, Rgba(0x16, 0x14, 0x1f, 0xff)), // #16141F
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
                ),
            ),
        )
    }
}
