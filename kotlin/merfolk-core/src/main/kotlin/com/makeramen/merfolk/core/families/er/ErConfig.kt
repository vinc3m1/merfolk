package com.makeramen.merfolk.core

// The entity relationship diagram's settings: internal. Port changes line by line to ErConfig.swift.
//
// Mermaid 12.2.0's `er:` config (schemas/config.schema.yaml, ErDiagramConfig) as its ER renderer
// reads it: `erRenderer-unified.ts` (`nodeSpacing`, `rankSpacing`, `titleTopMargin`, `useMaxWidth`) and
// the `erBox` shape (rendering-elements/shapes/erBox.ts: `diagramPadding`, `entityPadding`,
// `minEntityWidth`). Its other keys (`layoutDirection`, `minEntityHeight`, `stroke`, `fill`,
// `fontSize`) were read by the old ER renderer, which 12.2.0 no longer uses.

/**
 * The `er:` object of the frontmatter `config:` and of directives (where Mermaid moves a directive's
 * top-level `config`, the detected id `er` being a config key): the paddings and minimum width of an
 * entity box and the layout's spacing, numbers from 0 (the spacing up to 2,000, as for class
 * diagrams). What merfolk does not draw, and the keys Mermaid 12.2.0 does not read, are `MF2008`.
 */
internal class ErConfigSection : ConfigSection() {
    private companion object {
        /** Mermaid's `nodeSpacing` and `rankSpacing`, at most: as flowcharts and class diagrams take them. */
        const val MAX_SPACING = 2000.0
    }

    override val key: String get() = "er"
    override val directiveConfigKey: String get() = "er"

    private var diagramPadding: Double? = null
    private var entityPadding: Double? = null
    private var minEntityWidth: Double? = null
    private var nodeSpacing: Double? = null
    private var rankSpacing: Double? = null

    override fun clear() {
        diagramPadding = null
        entityPadding = null
        minEntityWidth = null
        nodeSpacing = null
        rankSpacing = null
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            val ks = map.keyStarts[i]
            val ke = map.keyEnds[i]
            if (v.kind == ConfigValue.NULL) {
                if (!clearOnNull) continue
                when (key) {
                    "diagramPadding" -> diagramPadding = null
                    "entityPadding" -> entityPadding = null
                    "minEntityWidth" -> minEntityWidth = null
                    "nodeSpacing" -> nodeSpacing = null
                    "rankSpacing" -> rankSpacing = null
                }
                continue
            }
            when (key) {
                "diagramPadding", "entityPadding", "minEntityWidth", "nodeSpacing", "rankSpacing" -> {
                    val max = when (key) {
                        "minEntityWidth" -> ConfigLimits.MAX_EXTENT
                        "nodeSpacing", "rankSpacing" -> MAX_SPACING
                        else -> ConfigLimits.MAX_GAP
                    }
                    val d = reader.clamped("er.$key", v, 0.0, max)
                    if (d == null) {
                        reader.ignoredValue("er.$key", "it is not a number", v.start, v.end)
                        continue
                    }
                    when (key) {
                        "diagramPadding" -> diagramPadding = d
                        "entityPadding" -> entityPadding = d
                        "minEntityWidth" -> minEntityWidth = d
                        "nodeSpacing" -> nodeSpacing = d
                        else -> rankSpacing = d
                    }
                }
                "titleTopMargin" -> reader.ignoredKey("er.$key", "merfolk does not draw the title of an entity relationship diagram", ks, ke)
                "useMaxWidth" -> reader.ignoredKey("er.$key", "the views fit the diagram to their width", ks, ke)
                "theme", "look" -> reader.ignoredKey("er.$key", "merfolk draws one look, in light or dark", ks, ke)
                "layoutDirection", "minEntityHeight", "stroke", "fill", "fontSize", "useWidth" ->
                    reader.ignoredKey("er.$key", "Mermaid 12.2.0 does not use it either", ks, ke)
                else -> reader.ignored("er.$key", ks, ke)
            }
        }
    }

    /** The settings read, Mermaid's defaults where the source sets none. */
    fun settings(): ErSettings {
        if (diagramPadding == null && entityPadding == null && minEntityWidth == null && nodeSpacing == null && rankSpacing == null) {
            return ErSettings.DEFAULT
        }
        val d = ErSettings.DEFAULT
        return ErSettings(
            diagramPadding ?: d.diagramPadding, entityPadding ?: d.entityPadding, minEntityWidth ?: d.minEntityWidth, nodeSpacing,
            rankSpacing,
        )
    }
}
