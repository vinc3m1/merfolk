package com.makeramen.merfolk.core.scenejson

import java.io.File

// The renderer's own test set, conformance/render/ (its README.md): committed scenes that the
// platform renderers draw into golden images. Port changes line by line to
// swift/TestSupport/MerfolkGoldenSupport/RenderCases.swift.

/**
 * One case: [name] is its directory relative to conformance/render/ (`flowchart/edge-labels`), [scene]
 * its `scene.json`. Each case is drawn once per scheme in [schemes] (`light`, `dark`) at [scale] pixels
 * per diagram point. With [scrollX] or [scrollY] (diagram points) it is drawn as a view shows it scrolled
 * that far left and up, with its pinned header and column (a sequence diagram's participants, a Gantt
 * chart's task names) drawn over it. With [high] it is drawn with high contrast: the contrast floor
 * (docs/design/2026-11-30-host-styling.md, section 3).
 */
public class RenderCase(
    public val name: String,
    public val description: String,
    public val from: String?,
    public val scene: File,
    public val schemes: List<String>,
    public val scale: Double,
    public val scrollX: Double,
    public val scrollY: Double,
    public val high: Boolean = false,
) {
    override fun toString(): String = name
}

public object RenderCases {
    /** Every directory under [renderDir] that holds a `case.json`, sorted by name. */
    public fun load(renderDir: File): List<RenderCase> {
        require(renderDir.isDirectory) { "no render cases at $renderDir" }
        return renderDir.walkTopDown()
            .filter { it.isFile && it.name == "case.json" }
            .map { load(renderDir, it.parentFile) }
            .sortedBy { it.name }
            .toList()
    }

    private fun load(renderDir: File, dir: File): RenderCase {
        val name = dir.relativeTo(renderDir).invariantSeparatorsPath
        val o = MiniJson.parse(File(dir, "case.json").readText()) as? Map<*, *> ?: throw SceneJsonException("$name/case.json: expected an object")
        val known = setOf("description", "from", "fromAdapt", "schemes", "scale", "scrollX", "scrollY", "contrast")
        val unknown = o.keys.filter { it !in known }
        if (unknown.isNotEmpty()) throw SceneJsonException("$name/case.json: unknown keys $unknown")
        val schemes = (o["schemes"] as? List<*>)?.map { it as? String ?: throw SceneJsonException("$name/case.json: schemes must be strings") }
            ?: listOf("light", "dark")
        if (schemes.isEmpty() || schemes.any { it != "light" && it != "dark" }) throw SceneJsonException("$name/case.json: schemes must be light and/or dark")
        val contrast = o["contrast"] as? String ?: "standard"
        if (contrast != "standard" && contrast != "high") throw SceneJsonException("$name/case.json: contrast must be standard or high")
        val scene = File(dir, "scene.json")
        if (!scene.isFile) throw SceneJsonException("$name: no scene.json")
        return RenderCase(
            name = name,
            description = o["description"] as? String ?: throw SceneJsonException("$name/case.json: description is required"),
            from = o["from"] as? String,
            scene = scene,
            schemes = schemes,
            scale = (o["scale"] as? MiniJson.Number)?.value ?: 2.0,
            scrollX = (o["scrollX"] as? MiniJson.Number)?.value ?: 0.0,
            scrollY = (o["scrollY"] as? MiniJson.Number)?.value ?: 0.0,
            high = contrast == "high",
        )
    }
}

/**
 * One end-to-end case in conformance/render/views/: [source] drawn by the platform's real view (the
 * parser, the platform measurer, the planner, the renderer) [width] points wide, once per scheme in
 * [schemes]. [name] is its directory name.
 */
public class ViewCase(
    public val name: String,
    public val description: String,
    public val source: String,
    public val width: Double,
    public val schemes: List<String>,
) {
    override fun toString(): String = name
}

public object ViewCases {
    /** Every directory under [renderDir]/views that holds a `view.json`, sorted by name. */
    public fun load(renderDir: File): List<ViewCase> {
        val views = File(renderDir, "views")
        require(views.isDirectory) { "no view cases at $views" }
        return (views.listFiles() ?: emptyArray()).filter { File(it, "view.json").isFile }.map { dir ->
            val name = dir.name
            val o = MiniJson.parse(File(dir, "view.json").readText()) as? Map<*, *> ?: throw SceneJsonException("views/$name/view.json: expected an object")
            val unknown = o.keys.filter { it !in setOf("description", "schemes", "width") }
            if (unknown.isNotEmpty()) throw SceneJsonException("views/$name/view.json: unknown keys $unknown")
            val schemes = (o["schemes"] as? List<*>)?.map { it as? String ?: throw SceneJsonException("views/$name/view.json: schemes must be strings") }
                ?: listOf("light")
            if (schemes.isEmpty() || schemes.any { it != "light" && it != "dark" }) throw SceneJsonException("views/$name/view.json: schemes must be light and/or dark")
            ViewCase(
                name = name,
                description = o["description"] as? String ?: throw SceneJsonException("views/$name/view.json: description is required"),
                source = File(dir, "source.mmd").readText(),
                width = (o["width"] as? MiniJson.Number)?.value ?: throw SceneJsonException("views/$name/view.json: width is required"),
                schemes = schemes,
            )
        }.sortedBy { it.name }
    }
}
