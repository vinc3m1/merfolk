@file:JvmName("MermaidValues")

package com.makeramen.merfolk.android

import android.content.Context
import android.content.res.Configuration
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidBounds
import com.makeramen.merfolk.core.MermaidColorScheme
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidFont
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidViewportSnapshot
import com.makeramen.merfolk.core.Palette
import java.util.TimeZone

// The Android parts of merfolk-core's values (MermaidStyle, MermaidOptions, MermaidFont, MermaidBounds,
// MermaidViewportSnapshot): what needs a Configuration, a TimeZone, a Typeface, a RectF or a Bundle.
// From Java, static methods of MermaidValues (`MermaidValues.isDark(style, configuration)`). Mirrored
// by MerfolkUIKit's MermaidValues.swift.

/** True when this style draws with the dark palette under [configuration] (its night mode, for [MermaidColorScheme.AUTOMATIC]). */
public fun MermaidStyle.isDark(configuration: Configuration): Boolean = when (colorScheme) {
    MermaidColorScheme.LIGHT -> false
    MermaidColorScheme.DARK -> true
    MermaidColorScheme.AUTOMATIC ->
        (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
}

/**
 * True when this style draws with increased contrast in [context]: [MermaidStyle.contrast]'s `HIGH`, or
 * `AUTOMATIC` while the system asks for more contrast (Android 14's contrast level at 0.5 or more, or
 * Android 16's high-contrast text).
 */
public fun MermaidStyle.isHighContrast(context: Context): Boolean = isHighContrast(SystemContrast.isHigh(context))

/**
 * A font for [name] that draws with [typeface]: registers it ([MermaidConfiguration.registerFont]) and
 * gives `MermaidFont.Named(name)`. One name stands for one typeface: registering another for the same
 * name empties the scene cache. From Java: `MermaidValues.of(MermaidFont.Companion, name, typeface)`.
 */
public fun MermaidFont.Companion.of(name: String, typeface: Typeface): MermaidFont {
    MermaidConfiguration.registerFont(name, typeface)
    return MermaidFont.Named(name)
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
 * `themeVariables` (those the style's `sourceStyles` kept), with [high] contrast or not. Cached on the
 * diagram for this style. For the views.
 */
@MerfolkInternal
@JvmOverloads
public fun MermaidStyle.palette(dark: Boolean, diagram: MermaidDiagram?, high: Boolean = false): Palette =
    if (diagram == null) palette(dark, high) else palette(dark, high, diagram.scene, diagram::palettes)

/** The typeface this font draws with ([MermaidConfiguration.registerFont]). */
internal val MermaidFont.typeface: Typeface get() = FontRegistry.typeface(this)

/** These bounds as a [RectF] (`left`, `top`, `right`, `bottom`), for a canvas or a popup's anchor. */
public fun MermaidBounds.toRectF(): RectF = RectF(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())

/**
 * This snapshot in a [Bundle], for saved state (`onSaveInstanceState`, a `SavedStateHandle`); read it
 * back with [MermaidViewportSnapshot.Companion.fromBundle]. The keys are `scale`, `centerX` and
 * `centerY`, as iOS's `Codable` snapshot has.
 */
public fun MermaidViewportSnapshot.toBundle(): Bundle = Bundle().apply {
    putDouble(SNAPSHOT_SCALE, scale)
    putDouble(SNAPSHOT_CENTER_X, centerX)
    putDouble(SNAPSHOT_CENTER_Y, centerY)
}

/**
 * The snapshot [toBundle] put in [bundle], or null when there is none: no bundle, a key missing, or
 * values no view can restore (a scale of 0 or less, a centre that is not finite).
 */
public fun MermaidViewportSnapshot.Companion.fromBundle(bundle: Bundle?): MermaidViewportSnapshot? {
    if (bundle == null) return null
    if (!bundle.containsKey(SNAPSHOT_SCALE) || !bundle.containsKey(SNAPSHOT_CENTER_X) || !bundle.containsKey(SNAPSHOT_CENTER_Y)) return null
    val snapshot = MermaidViewportSnapshot(
        bundle.getDouble(SNAPSHOT_SCALE, Double.NaN), bundle.getDouble(SNAPSHOT_CENTER_X, Double.NaN), bundle.getDouble(SNAPSHOT_CENTER_Y, Double.NaN),
    )
    return snapshot.takeIf { it.isValid }
}

private const val SNAPSHOT_SCALE = "scale"
private const val SNAPSHOT_CENTER_X = "centerX"
private const val SNAPSHOT_CENTER_Y = "centerY"
