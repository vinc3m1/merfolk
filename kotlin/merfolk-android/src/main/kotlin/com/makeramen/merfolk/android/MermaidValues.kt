@file:JvmName("MermaidValues")

package com.makeramen.merfolk.android

import android.content.res.Configuration
import android.graphics.Typeface
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidColorScheme
import com.makeramen.merfolk.core.MermaidFont
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.Palette
import java.util.TimeZone

// The Android parts of merfolk-core's values (MermaidStyle, MermaidOptions, MermaidFont): what needs
// a Configuration, a TimeZone or a Typeface. From Java, static methods of MermaidValues
// (`MermaidValues.isDark(style, configuration)`). Mirrored by MerfolkUIKit's MermaidValues.swift.

/** True when this style draws with the dark palette under [configuration] (its night mode, for [MermaidColorScheme.AUTOMATIC]). */
public fun MermaidStyle.isDark(configuration: Configuration): Boolean = when (colorScheme) {
    MermaidColorScheme.LIGHT -> false
    MermaidColorScheme.DARK -> true
    MermaidColorScheme.AUTOMATIC ->
        (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
}

/**
 * These options with the clock at [now] (null for none), read in [timeZone]: it keeps the zone's id
 * ([MermaidOptions.timeZoneId]), so a zone made by hand with an id no platform knows reads as UTC.
 */
public fun MermaidOptions.withNow(now: Long?, timeZone: TimeZone): MermaidOptions = withNow(now, timeZone.id)

/** The zone [MermaidOptions.now] is read in: [MermaidOptions.timeZoneId]'s (UTC for an id Android does not know), else the device's now. */
internal fun MermaidOptions.zone(): TimeZone = timeZoneId?.let { TimeZone.getTimeZone(it) } ?: TimeZone.getDefault()

/** The layout target for content [widthDp] dp wide, readable at [minTextSize]: the planner's input. For the views. */
@MerfolkInternal
public fun MermaidOptions.target(widthDp: Double, minTextSize: Double): MermaidLayoutTarget =
    MermaidLayoutTarget.of(widthDp, adaptation, minTextSize).withClock(now, zone())

/**
 * The colours to draw [diagram] with: neo-lite's, then the style's colours, then the diagram's source
 * `themeVariables` unless the style drops them. Cached on the diagram for this style. For the views.
 */
@MerfolkInternal
public fun MermaidStyle.palette(dark: Boolean, diagram: MermaidDiagram?): Palette =
    if (diagram == null) palette(dark) else palette(dark, diagram.scene, diagram::palettes)

/** The typeface this font draws with ([MermaidConfiguration.registerFont]). */
internal val MermaidFont.typeface: Typeface get() = FontRegistry.typeface(this)
