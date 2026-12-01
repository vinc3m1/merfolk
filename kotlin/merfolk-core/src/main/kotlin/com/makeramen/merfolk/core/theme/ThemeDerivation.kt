package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.ThemeColor.Companion.adjustHsl
import com.makeramen.merfolk.core.ThemeColor.Companion.adjustRgb
import com.makeramen.merfolk.core.ThemeColor.Companion.darken
import com.makeramen.merfolk.core.ThemeColor.Companion.invert
import com.makeramen.merfolk.core.ThemeColor.Companion.isDark
import com.makeramen.merfolk.core.ThemeColor.Companion.lighten
import com.makeramen.merfolk.core.ThemeColor.Companion.mkBorder

// Mermaid 12.2.0's theme derivation: theme-redux-color.js (light) and theme-redux-dark-color.js
// (dark), one to one, bugs included (Mermaid: MIT License, Copyright (c) 2014 - 2022 Knut
// Sveidqvist; the full notice is in THIRD_PARTY_NOTICES.md). Internal. Port changes line by line to
// ThemeDerivation.swift.
//
// Only colour variables are ported; sizes and fonts are metric tokens elsewhere. Arrays are flattened
// to `name[i]` and the `xyChart` object to `xyChart.key`. Neither theme sets `darkMode`, so both
// derive as Mermaid's light branch does (dark-mode `git` colours are darkened, as in Mermaid).

/**
 * A theme's colour variables by name, in the order they were first set (JavaScript key order). With
 * [accessed], every name read, set or removed is added to it.
 */
internal class ThemeVariables(private val accessed: HashSet<String>? = null) {
    private val order = ArrayList<String>()
    private val listed = HashSet<String>()
    private val values = HashMap<String, ThemeColor>()

    /**
     * The override khroma failed on first (the `origin` of the first [ThemeColor.FAILED] value set),
     * or -1. Mermaid throws there.
     */
    var khromaFailure: Int = -1
        private set

    operator fun get(name: String): ThemeColor? {
        accessed?.add(name)
        return values[name]
    }

    operator fun set(name: String, value: ThemeColor) {
        accessed?.add(name)
        if (value.kind == ThemeColor.FAILED && khromaFailure < 0) khromaFailure = value.origin
        if (values.put(name, value) == null && !listed.contains(name)) {
            listed.add(name)
            order.add(name)
        }
    }

    fun remove(name: String) {
        accessed?.add(name)
        values.remove(name)
    }

    /** `this.name = this.name || derive()`: sets [name] when it has no value yet, or an empty one. */
    inline fun or(name: String, derive: () -> ThemeColor?) {
        if (truthy(name) != null) return
        val value = derive() ?: return
        set(name, value)
    }

    /** `this.name = this.name ?? derive()`: sets [name] when it has no value yet (an empty one stays). */
    inline fun nullish(name: String, derive: () -> ThemeColor?) {
        if (get(name) != null) return
        val value = derive() ?: return
        set(name, value)
    }

    /** The value of [name] where JavaScript reads it as true: null when there is none or it is empty. */
    fun truthy(name: String): ThemeColor? {
        accessed?.add(name)
        val value = values[name] ?: return null
        return if (value.kind == ThemeColor.EMPTY) null else value
    }

    /** A variable every theme sets before it is read. */
    fun need(name: String): ThemeColor {
        accessed?.add(name)
        return values[name] ?: MISSING
    }

    /** Names with a value, in order. */
    fun names(): List<String> = order.filter { values[it] != null }

    private companion object {
        val MISSING: ThemeColor = ThemeColor.rgbChannels(0.0, 0.0, 0.0, 0.0)
    }
}

internal object ThemeDerivation {
    /** Neither redux theme sets `darkMode`. */
    private const val DARK_MODE = false

    /** `THEME_COLOR_LIMIT`. */
    private const val COLOR_LIMIT = 12

    /** A colour literal from the theme source. */
    private fun lit(text: String): ThemeColor = ThemeColor.parse(text) ?: ThemeColor.rgbChannels(0.0, 0.0, 0.0, 0.0)

    /**
     * Mermaid's `getThemeVariables(overrides)` for redux-color, or redux-dark-color when [dark]:
     * the constructor's values, then the overrides, then `updateColors()`, then the overrides again.
     */
    fun calculate(dark: Boolean, overrides: List<Pair<String, ThemeColor>>): ThemeVariables {
        val v = ThemeVariables()
        if (dark) darkConstructor(v) else lightConstructor(v)
        for ((name, color) in overrides) v[name] = color
        if (dark) darkUpdateColors(v) else lightUpdateColors(v)
        for ((name, color) in overrides) v[name] = color
        return v
    }

    /**
     * Every name the light derivation reads, sets or removes with no overrides: derived once. An
     * override of any other name is never read, so the derivation runs as without it, and khroma
     * never fails on it ([ThemeResolver.rejectedByMermaid] needs no probe for it).
     */
    val LIGHT_NAMES: Set<String> by lazy {
        val accessed = HashSet<String>() // lookup only, never iterated
        val v = ThemeVariables(accessed)
        lightConstructor(v)
        lightUpdateColors(v)
        accessed
    }

    private val BORDER_COLORS = listOf(
        "#E879F9", "#2DD4BF", "#FB923C", "#22D3EE", "#4ADE80", "#A78BFA",
        "#F87171", "#FACC15", "#818CF8", "#A3E635 ", "#38BDF8", "#FB7185",
    )

    private val C_SCALE = listOf(
        "#f4a8ff", "#46ecd5", "#ffb86a", "#dab2ff", "#7bf1a8", "#c4b4ff",
        "#ffa2a2", "#ffdf20", "#a3b3ff", "#bbf451", "#74d4ff", "#ffa1ad",
    )

    private val XY_CHART_TEXT = listOf(
        "titleColor", "legendTextColor", "xAxisTitleColor", "xAxisLabelColor", "xAxisTickColor", "xAxisLineColor",
        "yAxisTitleColor", "yAxisLabelColor", "yAxisTickColor", "yAxisLineColor",
    )

    // theme-redux-color.js

    private fun lightConstructor(v: ThemeVariables) {
        v["background"] = lit("#ffffff")
        v["primaryColor"] = lit("#cccccc")
        v["mainBkg"] = lit("#ffffff")
        v["noteBkgColor"] = lit("#fff5ad")
        v["noteTextColor"] = lit("#28253D")
        v["primaryBorderColor"] = mkBorder(lit("#28253D"), DARK_MODE)
        v["nodeBorder"] = lit("#28253D")
        v["stateBorder"] = lit("#28253D")
        v["gradientStart"] = lit("#0042eb")
        v["gradientStop"] = lit("#eb0042")
        v["tertiaryColor"] = lit("#ffffff")
        v["clusterBkg"] = lit("#F9F9FB")
        v["clusterBorder"] = lit("#BDBCCC")
        // archEdgeColor and archEdgeArrowColor are 'calculated' until updateColors() sets them.
        v["archGroupBorderColor"] = v.need("primaryBorderColor")
        v["actorBorder"] = lit("#28253D")
        v["noteBorderColor"] = lit("#FACC15")
        for (i in BORDER_COLORS.indices) v["borderColorArray[$i]"] = lit(BORDER_COLORS[i])
        val bkgColors = listOf(
            "#FDF4FF", "#F0FDFA", "#FFF7ED", "#ECFEFF", "#F0FDF4", "#F5F3FF",
            "#FEF2F2", "#FEFCE8", "#EEF2FF", "#F7FEE7", "#F0F9FF", "#FFF1F2",
        )
        for (i in bkgColors.indices) v["bkgColorArray[$i]"] = lit(bkgColors[i])
        v["usecaseActorBorder"] = lit("#A78BFA")
        v["usecaseActorBkg"] = lit("#F5F3FF")
        v["usecaseBorder"] = lit("#2DD4BF")
        v["usecaseBkg"] = lit("#F0FDFA")
        v["usecaseBoundaryBorder"] = lit("#BDBCCC")
        v["usecaseBoundaryBkg"] = lit("#FAFAFC")
        v["usecaseIncludeLine"] = lit("#38BDF8")
        v["usecaseExtendLine"] = lit("#FB923C")
        v["filterColor"] = lit("#000000")
    }

    private fun lightUpdateColors(v: ThemeVariables) {
        /* Main */
        v.or("primaryTextColor") { lit(if (DARK_MODE) "#eee" else "#28253D") }
        v.or("secondaryColor") { adjustHsl(v.need("primaryColor"), -120.0, 0.0, 0.0) }
        v.or("tertiaryColor") { adjustHsl(v.need("primaryColor"), 180.0, 0.0, 5.0) }
        v.or("primaryBorderColor") { mkBorder(v.need("primaryColor"), DARK_MODE) }
        v.or("secondaryBorderColor") { mkBorder(v.need("secondaryColor"), DARK_MODE) }
        v.or("tertiaryBorderColor") { mkBorder(v.need("tertiaryColor"), DARK_MODE) }
        v.or("noteBorderColor") { mkBorder(v.need("noteBkgColor"), DARK_MODE) }
        v.or("noteBkgColor") { lit("#fff5ad") }
        v.or("noteTextColor") { lit("#28253D") }
        v.or("secondaryTextColor") { invert(v.need("secondaryColor")) }
        v.or("tertiaryTextColor") { invert(v.need("tertiaryColor")) }
        v.or("lineColor") { invert(v.need("background")) }
        v.or("arrowheadColor") { invert(v.need("background")) }
        v.or("textColor") { v.need("primaryTextColor") }
        v.or("border2") { v.need("tertiaryBorderColor") }

        /* Flowchart variables */
        v.or("nodeBkg") { v.need("primaryColor") }
        v.or("mainBkg") { v.need("primaryColor") }
        v.or("nodeBorder") { v.need("primaryBorderColor") }
        v.or("clusterBkg") { v.need("tertiaryColor") }
        v.or("clusterBorder") { v.need("tertiaryBorderColor") }
        v.or("defaultLinkColor") { v.need("lineColor") }
        v.or("titleColor") { v.need("tertiaryTextColor") }
        v.or("edgeLabelBackground") { if (DARK_MODE) darken(v.need("secondaryColor"), 30.0) else v.need("secondaryColor") }
        v.or("nodeTextColor") { v.need("primaryTextColor") }
        /* Agentflow variables */
        v.or("flowContainerStroke") { v.need("secondaryBorderColor") }

        /* Sequence Diagram variables */
        v.or("actorBorder") { v.need("primaryBorderColor") }
        v.or("actorBkg") { v.need("mainBkg") }
        v.or("actorTextColor") { v.need("primaryTextColor") }
        v.or("actorLineColor") { v.need("actorBorder") }
        v.or("labelBoxBkgColor") { v.need("actorBkg") }
        v.or("signalColor") { v.need("textColor") }
        v.or("signalTextColor") { v.need("textColor") }
        v.or("labelBoxBorderColor") { v.need("actorBorder") }
        v.or("labelTextColor") { v.need("actorTextColor") }
        v.or("loopTextColor") { v.need("actorTextColor") }
        v.or("activationBorderColor") { darken(v.need("secondaryColor"), 10.0) }
        v.or("activationBkgColor") { v.need("secondaryColor") }
        v.or("sequenceNumberColor") { invert(v.need("lineColor")) }
        v.or("rectBkgColor") {
            val background = v.need("background")
            if (isDark(background)) lighten(background, 4.0) else darken(background, 4.0)
        }

        /* Gantt chart variables */
        val primaryColor = lit("#ECECFE")
        val secondaryColor = lit("#E9E9F1")
        val tertiaryColor = adjustHsl(primaryColor, 180.0, 0.0, 5.0)
        v.or("excludeBkgColor") { lit("#eeeeee") }
        v.or("taskBorderColor") { v.need("primaryBorderColor") }
        v.or("taskBkgColor") { primaryColor }
        v.or("activeTaskBorderColor") { primaryColor }
        v.or("activeTaskBkgColor") { lighten(primaryColor, 23.0) }
        v.or("gridColor") { lit("lightgrey") }
        v.or("doneTaskBkgColor") { lit("lightgrey") }
        v.or("doneTaskBorderColor") { lit("grey") }
        v.or("critBorderColor") { lit("#ff8888") }
        v.or("critBkgColor") { lit("red") }
        v.or("todayLineColor") { lit("red") }
        v.or("taskTextColor") { v.need("textColor") }
        v.or("vertLineColor") { v.need("primaryBorderColor") }
        v.or("taskTextOutsideColor") { v.need("textColor") }
        v.or("taskTextLightColor") { v.need("textColor") }
        v.or("taskTextColor") { v.need("primaryTextColor") }
        v.or("taskTextDarkColor") { v.need("textColor") }
        v.or("taskTextClickableColor") { lit("#003163") }

        /* Architecture Diagram variables */
        v["archEdgeColor"] = v.need("lineColor")
        v["archEdgeArrowColor"] = v.need("lineColor")

        /* Sequence Diagram variables */
        v.or("personBorder") { v.need("primaryBorderColor") }
        v.or("personBkg") { v.need("mainBkg") }

        /* state colors */
        v.or("transitionColor") { v.need("lineColor") }
        v.or("transitionLabelColor") { v.need("textColor") }
        v.or("stateLabelColor") { v.truthy("stateBkg") ?: v.need("primaryTextColor") }
        v.or("stateEdgeLabelBackground") { lit("#FFFFFF") }
        v.or("stateBkg") { v.need("mainBkg") }
        v.or("labelBackgroundColor") { v.need("stateBkg") }
        v.or("compositeBackground") { v.truthy("background") ?: v.need("tertiaryColor") }
        v.or("altBackground") { lit("#F9F9FB") }
        v.or("compositeTitleBackground") { lit("#F9F9FB") }
        v.or("compositeBorder") { v.need("nodeBorder") }
        v["innerEndBackground"] = v.need("nodeBorder")
        v.or("errorBkgColor") { v.need("tertiaryColor") }
        v.or("errorTextColor") { v.need("tertiaryTextColor") }
        v.or("transitionColor") { v.need("lineColor") }
        v["specialStateColor"] = v.need("lineColor")

        /* Color Scale */
        for (i in C_SCALE.indices) v.or("cScale$i") { lit(C_SCALE[i]) }

        /* Gantt chart section banding */
        v.or("sectionBkgColor") { v.need("cScale0") }
        v.or("sectionBkgColor2") { v.need("cScale1") }
        v.or("altSectionBkgColor") { lit("white") }

        for (i in 0 until COLOR_LIMIT) v.or("cScaleInv$i") { invert(v.need("cScale$i")) }
        for (i in 0 until COLOR_LIMIT) {
            if (DARK_MODE) {
                v.or("cScalePeer$i") { lighten(v.need("cScale$i"), 10.0) }
            } else {
                v.or("cScalePeer$i") { darken(v.need("cScale$i"), 10.0) }
            }
        }
        v.or("scaleLabelColor") { v.need("labelTextColor") }
        for (i in 0 until COLOR_LIMIT) v.or("cScaleLabel$i") { v.need("scaleLabelColor") }

        val multiplier = if (DARK_MODE) -4.0 else -1.0
        for (i in 0 until 5) {
            v.or("surface$i") { adjustHsl(v.need("mainBkg"), 180.0, -15.0, multiplier * (5.0 + i * 3.0)) }
            v.or("surfacePeer$i") { adjustHsl(v.need("mainBkg"), 180.0, -15.0, multiplier * (8.0 + i * 3.0)) }
        }

        /* class */
        v.or("classText") { v.need("textColor") }

        /* user-journey */
        for (i in 0 until 8) v.or("fillType$i") { v["bkgColorArray[$i]"] }

        /* pie */
        for (i in 0 until COLOR_LIMIT) v.or("pie${i + 1}") { v.need("cScale$i") }
        v.or("pieTitleTextColor") { v.need("taskTextDarkColor") }
        v.or("pieSectionTextColor") { v.need("textColor") }
        v.or("pieLegendTextColor") { v.need("taskTextDarkColor") }
        v.or("pieStrokeColor") { lit("black") }
        v.or("pieOuterStrokeColor") { lit("black") }

        /* venn */
        for (i in 0 until 8) v.nullish("venn${i + 1}") { v["borderColorArray[$i]"] }
        v.nullish("vennTitleTextColor") { v.need("titleColor") }
        v.nullish("vennSetTextColor") { v.need("textColor") }

        /* quadrant-graph */
        v.or("quadrant1Fill") { primaryColor }
        v.or("quadrant2Fill") { adjustRgb(primaryColor, 5.0, 5.0, 5.0) }
        v.or("quadrant3Fill") { adjustRgb(primaryColor, 10.0, 10.0, 10.0) }
        v.or("quadrant4Fill") { adjustRgb(primaryColor, 15.0, 15.0, 15.0) }
        quadrantText(v)

        /* xychart */
        xyChart(v)

        /* requirement-diagram */
        v.or("requirementBackground") { primaryColor }
        v.or("requirementBorderColor") { v.need("primaryBorderColor") }
        v.or("requirementTextColor") { v.need("primaryTextColor") }
        v.or("relationColor") { v.need("lineColor") }
        v.or("relationLabelBackground") { if (DARK_MODE) darken(v.need("secondaryColor"), 30.0) else v.need("secondaryColor") }
        v.or("relationLabelColor") { v.need("actorTextColor") }
        v["requirementEdgeLabelBackground"] = lit("#FFFFFF")

        /* git */
        v.or("git0") { primaryColor }
        v.or("git1") { secondaryColor }
        v.or("git2") { tertiaryColor }
        gitHues(v, primaryColor)
        git(v)
        v.nullish("commitLineColor") { lit("#BDBCCC") }

        /* EntityRelationship diagrams */
        v["erEdgeLabelBackground"] = lit("#FFFFFF")
        v.or("attributeBackgroundColorOdd") { lit("#ffffff") }
        v.or("attributeBackgroundColorEven") { lit("#f2f2f2") }
    }

    // theme-redux-dark-color.js

    private fun darkConstructor(v: ThemeVariables) {
        v["background"] = lit("#333")
        v["primaryColor"] = lit("#1f2020")
        v["secondaryColor"] = lighten(v.need("primaryColor"), 16.0)
        v["tertiaryColor"] = adjustHsl(v.need("primaryColor"), -160.0, 0.0, 0.0)
        v["primaryBorderColor"] = invert(v.need("background"))
        v["secondaryBorderColor"] = mkBorder(v.need("secondaryColor"), DARK_MODE)
        v["tertiaryBorderColor"] = mkBorder(v.need("tertiaryColor"), DARK_MODE)
        v["primaryTextColor"] = invert(v.need("primaryColor"))
        v["secondaryTextColor"] = invert(v.need("secondaryColor"))
        v["tertiaryTextColor"] = invert(v.need("tertiaryColor"))
        v["mainBkg"] = lit("#111113")
        // secondBkg is 'calculated' until updateColors() sets it.
        v["mainContrastColor"] = lit("lightgrey")
        v["darkTextColor"] = lighten(invert(lit("#323D47")), 10.0)
        v["border1"] = lit("#ccc")
        v["border2"] = ThemeColor.rgba(255.0, 255.0, 255.0, 0.25)
        v["arrowheadColor"] = invert(v.need("background"))
        v["labelBackground"] = lit("#111113")
        v["textColor"] = lit("#ccc")
        v.nullish("noteBkgColor") { lit("#FEF9C3") }
        v.nullish("noteTextColor") { lit("#28253D") }
        v["nodeBorder"] = lit("#FFFFFF")
        v["stateBorder"] = lit("#FFFFFF")
        v["gradientStart"] = lit("#0042eb")
        v["gradientStop"] = lit("#eb0042")
        // archEdgeColor and archEdgeArrowColor are 'calculated' until updateColors() sets them.
        v["archGroupBorderColor"] = v.need("primaryBorderColor")
        v["clusterBkg"] = lit("#1E1A2E")
        v["clusterBorder"] = lit("#BDBCCC")
        v["noteBorderColor"] = lit("#FACC15")
        for (i in BORDER_COLORS.indices) v["borderColorArray[$i]"] = lit(BORDER_COLORS[i])
        // bkgColorArray is empty.
        v["usecaseActorBorder"] = lit("#A78BFA")
        v["usecaseBorder"] = lit("#2DD4BF")
        v["usecaseBoundaryBorder"] = lit("#BDBCCC")
        v["usecaseIncludeLine"] = lit("#38BDF8")
        v["usecaseExtendLine"] = lit("#FB923C")
        v["filterColor"] = lit("#FFFFFF")
    }

    private fun darkUpdateColors(v: ThemeVariables) {
        /* Main */
        v.or("primaryTextColor") { lit(if (DARK_MODE) "#eee" else "#FFFFFF") }
        v.or("secondaryColor") { adjustHsl(v.need("primaryColor"), -120.0, 0.0, 0.0) }
        v.or("tertiaryColor") { adjustHsl(v.need("primaryColor"), 180.0, 0.0, 5.0) }
        v.or("primaryBorderColor") { mkBorder(v.need("primaryColor"), DARK_MODE) }
        v.or("secondaryBorderColor") { mkBorder(v.need("secondaryColor"), DARK_MODE) }
        v.or("tertiaryBorderColor") { mkBorder(v.need("tertiaryColor"), DARK_MODE) }
        v.or("noteBorderColor") { mkBorder(v.need("noteBkgColor"), DARK_MODE) }
        v.or("noteBkgColor") { lit("#fff5ad") }
        v.or("noteTextColor") { lit("#FFFFFF") }
        v.or("secondaryTextColor") { invert(v.need("secondaryColor")) }
        v.or("tertiaryTextColor") { invert(v.need("tertiaryColor")) }
        v.or("lineColor") { invert(v.need("background")) }
        v.or("arrowheadColor") { invert(v.need("background")) }
        v.or("textColor") { v.need("primaryTextColor") }
        v.or("border2") { v.need("tertiaryBorderColor") }

        /* Flowchart variables */
        v.or("nodeBkg") { v.need("primaryColor") }
        v.or("mainBkg") { v.need("primaryColor") }
        v.or("secondBkg") { lighten(v.need("mainBkg"), 16.0) }
        v.or("nodeBorder") { v.need("border1") }
        v.or("clusterBkg") { v.need("tertiaryColor") }
        v.or("clusterBorder") { v.need("tertiaryBorderColor") }
        v.or("defaultLinkColor") { v.need("lineColor") }
        v.or("titleColor") { v.need("tertiaryTextColor") }
        v.or("edgeLabelBackground") { if (DARK_MODE) darken(v.need("secondaryColor"), 30.0) else v.need("secondaryColor") }
        v.or("nodeTextColor") { v.need("primaryTextColor") }
        /* Agentflow variables */
        v.or("flowContainerStroke") { v.need("secondaryBorderColor") }

        /* Sequence Diagram variables */
        v["actorBorder"] = lit("#FFFFFF")
        v["signalColor"] = lit("#FFFFFF")
        v["labelBoxBorderColor"] = lit("#BDBCCC")
        v.or("actorBorder") { v.need("primaryBorderColor") }
        v.or("actorBkg") { v.need("mainBkg") }
        v.or("actorTextColor") { v.need("primaryTextColor") }
        v.or("actorLineColor") { v.need("actorBorder") }
        v.or("labelBoxBkgColor") { v.need("actorBkg") }
        v.or("signalColor") { v.need("textColor") }
        v.or("signalTextColor") { v.need("textColor") }
        v.or("labelBoxBorderColor") { v.need("actorBorder") }
        v.or("labelTextColor") { v.need("actorTextColor") }
        v.or("loopTextColor") { v.need("actorTextColor") }
        v.or("activationBorderColor") { darken(v.need("secondaryColor"), 10.0) }
        v.or("activationBkgColor") { v.need("secondaryColor") }
        v.or("sequenceNumberColor") { invert(v.need("lineColor")) }
        v.or("rectBkgColor") { v.need("tertiaryColor") }

        /* Mindmap Diagram variables */
        v["rootLabelColor"] = lit("#FFFFFF")

        /* Gantt chart variables */
        v.or("excludeBkgColor") { lit("#eeeeee") }
        v.or("taskBorderColor") { v.need("primaryBorderColor") }
        v.or("taskBkgColor") { v.need("primaryColor") }
        v.or("activeTaskBorderColor") { v.need("primaryColor") }
        v.or("activeTaskBkgColor") { lighten(v.need("primaryColor"), 23.0) }
        v.or("gridColor") { lit("lightgrey") }
        v.or("doneTaskBkgColor") { v.need("secondBkg") }
        v.or("doneTaskBorderColor") { lit("grey") }
        v.or("critBorderColor") { lit("#ff8888") }
        v.or("critBkgColor") { lit("red") }
        v.or("todayLineColor") { lit("red") }
        v.or("taskTextColor") { v.need("textColor") }
        v.or("vertLineColor") { v.need("primaryBorderColor") }
        v.or("taskTextOutsideColor") { v.need("textColor") }
        v.or("taskTextLightColor") { v.need("textColor") }
        v.or("taskTextColor") { v.need("primaryTextColor") }
        v.or("taskTextDarkColor") { v.need("textColor") }
        v.or("taskTextClickableColor") { lit("#003163") }

        /* Architecture Diagram variables */
        v["archEdgeColor"] = v.need("lineColor")
        v["archEdgeArrowColor"] = v.need("lineColor")

        /* Sequence Diagram variables */
        v.or("personBorder") { v.need("primaryBorderColor") }
        v.or("personBkg") { v.need("mainBkg") }

        /* state colors */
        v.or("transitionColor") { v.need("lineColor") }
        v.or("transitionLabelColor") { v.need("textColor") }
        v.or("stateLabelColor") { v.truthy("stateBkg") ?: v.need("primaryTextColor") }
        v.or("stateEdgeLabelBackground") { lit("#16141F") }
        v.or("stateBkg") { v.need("mainBkg") }
        v.or("labelBackgroundColor") { v.need("stateBkg") }
        v.or("compositeBackground") { lit("#16141F") }
        v.or("altBackground") { lit("#16141F") }
        v.or("compositeTitleBackground") { lit("#16141F") }
        v.or("compositeBorder") { v.need("nodeBorder") }
        v["innerEndBackground"] = v.need("nodeBorder")
        v.or("errorBkgColor") { v.need("tertiaryColor") }
        v.or("errorTextColor") { v.need("tertiaryTextColor") }
        v.or("transitionColor") { v.need("lineColor") }
        v["specialStateColor"] = v.need("lineColor")

        /* Color Scale */
        for (i in C_SCALE.indices) v.or("cScale$i") { lit(C_SCALE[i]) }

        /* Gantt chart section banding */
        v.or("sectionBkgColor") { v.need("cScale0") }
        v.or("sectionBkgColor2") { v.need("cScale1") }
        v.or("altSectionBkgColor") { v.need("background") }

        for (i in 0 until COLOR_LIMIT) v.or("cScaleInv$i") { invert(v.need("cScale$i")) }
        for (i in 0 until COLOR_LIMIT) {
            if (DARK_MODE) {
                v.or("cScalePeer$i") { lighten(v.need("cScale$i"), 10.0) }
            } else {
                v.or("cScalePeer$i") { darken(v.need("cScale$i"), 10.0) }
            }
        }
        v.or("scaleLabelColor") { v.need("labelTextColor") }
        for (i in 0 until COLOR_LIMIT) v["cScaleLabel$i"] = darken(v.need("cScale$i"), 75.0)

        val multiplier = if (DARK_MODE) -4.0 else -1.0
        for (i in 0 until 5) {
            v.or("surface$i") { adjustHsl(v.need("mainBkg"), 180.0, -15.0, multiplier * (5.0 + i * 3.0)) }
            v.or("surfacePeer$i") { adjustHsl(v.need("mainBkg"), 180.0, -15.0, multiplier * (8.0 + i * 3.0)) }
        }

        /* class */
        v.or("classText") { v.need("textColor") }

        /* user-journey */
        val journeyFills = listOf("#701a75", "#134e4a", "#7c2d12", "#581c87", "#14532d", "#4c1d95", "#7f1d1d", "#713f12")
        for (i in journeyFills.indices) v.or("fillType$i") { lit(journeyFills[i]) }

        /* pie */
        for (i in 0 until COLOR_LIMIT) v.or("pie${i + 1}") { v.need("cScale$i") }
        v.or("pieTitleTextColor") { v.need("taskTextDarkColor") }
        v.or("pieSectionTextColor") { lit("#28253D") }
        v.or("pieLegendTextColor") { v.need("taskTextDarkColor") }
        v.or("pieStrokeColor") { lit("black") }
        v.or("pieOuterStrokeColor") { lit("black") }

        /* venn */
        for (i in 0 until 8) v.nullish("venn${i + 1}") { v["borderColorArray[$i]"] }
        v.nullish("vennTitleTextColor") { v.need("titleColor") }
        v.nullish("vennSetTextColor") { v.need("textColor") }

        /* quadrant-graph */
        v.or("quadrant1Fill") { v.need("primaryColor") }
        v.or("quadrant2Fill") { adjustRgb(v.need("primaryColor"), 5.0, 5.0, 5.0) }
        v.or("quadrant3Fill") { adjustRgb(v.need("primaryColor"), 10.0, 10.0, 10.0) }
        v.or("quadrant4Fill") { adjustRgb(v.need("primaryColor"), 15.0, 15.0, 15.0) }
        quadrantText(v)

        /* xychart */
        xyChart(v)

        /* requirement-diagram */
        v.or("requirementBackground") { v.need("primaryColor") }
        v.or("requirementBorderColor") { v.need("primaryBorderColor") }
        v.or("requirementTextColor") { v.need("primaryTextColor") }
        v.or("relationColor") { v.need("lineColor") }
        v.or("relationLabelBackground") { if (DARK_MODE) darken(v.need("secondaryColor"), 30.0) else v.need("secondaryColor") }
        v.or("relationLabelColor") { v.need("actorTextColor") }
        v["requirementEdgeLabelBackground"] = lit("#16141F")

        /* git */
        v.or("git0") { v.need("primaryColor") }
        v.or("git1") { v.need("secondaryColor") }
        v.or("git2") { v.need("tertiaryColor") }
        gitHues(v, v.need("primaryColor"))
        git(v)
        v.nullish("commitLineColor") { lit("#BDBCCC") }

        /* EntityRelationship diagrams */
        v["erEdgeLabelBackground"] = lit("#16141F")
        v.or("attributeBackgroundColorOdd") { lit("#ffffff") }
        v.or("attributeBackgroundColorEven") { lit("#f2f2f2") }
    }

    // Blocks the two themes share word for word.

    private fun quadrantText(v: ThemeVariables) {
        v.or("quadrant1TextFill") { v.need("primaryTextColor") }
        v.or("quadrant2TextFill") { adjustRgb(v.need("primaryTextColor"), -5.0, -5.0, -5.0) }
        v.or("quadrant3TextFill") { adjustRgb(v.need("primaryTextColor"), -10.0, -10.0, -10.0) }
        v.or("quadrant4TextFill") { adjustRgb(v.need("primaryTextColor"), -15.0, -15.0, -15.0) }
        // `this.quadrantPointFill || isDark(…) ? lighten(…) : darken(…)` groups as `(a || b) ? …`,
        // and lighten and darken get no amount, so Mermaid's value is `hsl(…, NaN%)`: not a colour.
        // Only an override, applied again after this, gives it one.
        v.remove("quadrantPointFill")
        v.or("quadrantPointTextFill") { v.need("primaryTextColor") }
        v.or("quadrantXAxisTextFill") { v.need("primaryTextColor") }
        v.or("quadrantYAxisTextFill") { v.need("primaryTextColor") }
        v.or("quadrantInternalBorderStrokeFill") { v.need("primaryBorderColor") }
        v.or("quadrantExternalBorderStrokeFill") { v.need("primaryBorderColor") }
        v.or("quadrantTitleFill") { v.need("primaryTextColor") }
    }

    private fun xyChart(v: ThemeVariables) {
        v.or("xyChart.backgroundColor") { v.need("background") }
        for (key in XY_CHART_TEXT) v.or("xyChart.$key") { v.need("primaryTextColor") }
        // plotColorPalette is a list of colours in one string, not a colour.
    }

    private fun gitHues(v: ThemeVariables, primaryColor: ThemeColor) {
        v.or("git3") { adjustHsl(primaryColor, -30.0, 0.0, 0.0) }
        v.or("git4") { adjustHsl(primaryColor, -60.0, 0.0, 0.0) }
        v.or("git5") { adjustHsl(primaryColor, -90.0, 0.0, 0.0) }
        v.or("git6") { adjustHsl(primaryColor, 60.0, 0.0, 0.0) }
        v.or("git7") { adjustHsl(primaryColor, 120.0, 0.0, 0.0) }
    }

    private fun git(v: ThemeVariables) {
        for (i in 0 until 8) {
            v["git$i"] = if (DARK_MODE) lighten(v.need("git$i"), 25.0) else darken(v.need("git$i"), 25.0)
        }
        for (i in 0 until 8) v.or("gitInv$i") { invert(v.need("git$i")) }
        v.or("branchLabelColor") { if (DARK_MODE) lit("black") else v.need("labelTextColor") }
        for (i in 0 until 8) v.or("gitBranchLabel$i") { v.need("branchLabelColor") }
        v.or("tagLabelColor") { v.need("primaryTextColor") }
        v.or("tagLabelBackground") { v.need("primaryColor") }
        v["tagLabelBorder"] = v.truthy("tagBorder") ?: v.need("primaryBorderColor")
        v.or("commitLabelColor") { v.need("secondaryTextColor") }
        v.or("commitLabelBackground") { v.need("secondaryColor") }
    }
}
