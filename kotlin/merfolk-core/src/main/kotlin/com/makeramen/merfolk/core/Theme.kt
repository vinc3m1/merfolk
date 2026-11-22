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

    /** merfolk's own: the hard offset shadow under each node. */
    public const val SHADOW_COLOR: String = "shadowColor"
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
    /** Gap between neighbouring nodes in a rank (`nodeSpacing`). */
    public val nodeSpacing: Double = 50.0,
    /** Gap between ranks (`rankSpacing`). */
    public val rankSpacing: Double = 50.0,
    /** Gap next to edge bend points (dagre's `edgesep` default). */
    public val edgeSpacing: Double = 20.0,
    /** Margin around the whole diagram (`diagramPadding`, dagre's `marginx`/`marginy`). */
    public val diagramPadding: Double = 8.0,
    /** How far a self-loop reaches out from its node. */
    public val selfLoopSize: Double = 20.0,
)

/**
 * Geometry tokens: a change rebuilds the scene from the cached layout. One exception in v1:
 * [cornerRadius] is also read by the layout, which clips edge ends to the rounded outline.
 */
@MerfolkInternal
public class ThemeGeometry(
    /** Rounded node corners (`radius`, 12 in the redux themes). */
    public val cornerRadius: Double = 12.0,
    /** Node outlines and normal edges (`strokeWidth`). */
    public val strokeWidth: Double = 2.0,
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
)

/** A complete theme: sizes shared by both schemes, and one palette per scheme. */
@MerfolkInternal
public class Theme(
    public val metrics: ThemeMetrics,
    public val geometry: ThemeGeometry,
    public val light: Palette,
    public val dark: Palette,
) {
    public companion object {
        /**
         * neo-lite. Colours are what Mermaid 12.2.0 resolves for `redux-color` (light) and
         * `redux-dark-color` (dark) with no overrides, recorded with `mermaid.initialize({theme})` and
         * `mermaidAPI.getConfig().themeVariables`, converted to hex with khroma. The dark shadow is
         * merfolk's (black at 24%, theming doc section 2); Mermaid's is white at 6%.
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
                ),
            ),
        )
    }
}
