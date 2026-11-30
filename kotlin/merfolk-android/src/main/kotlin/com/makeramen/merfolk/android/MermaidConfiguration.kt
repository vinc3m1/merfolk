package com.makeramen.merfolk.android

import android.graphics.Typeface
import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.DiagramSummary
import com.makeramen.merfolk.core.Limits
import com.makeramen.merfolk.core.MermaidFailure
import com.makeramen.merfolk.core.MermaidFont

/**
 * The words merfolk's views give TalkBack, in English by default. Subclass it, override what you
 * translate or reword, and set [MermaidConfiguration.strings]. Mirrored by MerfolkUIKit's
 * `MermaidStrings`.
 */
public open class MermaidStrings {
    /**
     * What a diagram is called when its source has no `accTitle` or `title`: by default the core's
     * English [DiagramSummary.text] (`Pie chart, 3 slices`). Build your own from its `type` and `counts`.
     */
    public open fun summary(summary: DiagramSummary): String = summary.text

    /**
     * An element's role description: `link` for an element with a `click` link (TalkBack then
     * announces it as one), else its role's English `displayName` (`slice`, `message`, `connection`).
     * MermaidView sets it as the virtual view's role description; Compose's `Mermaid()`, which has
     * no role description, puts it after the label in the element's content description
     * (`Stadium, node`). An empty string leaves the label alone.
     */
    public open fun roleDescription(element: MermaidElement): String = if (element.link != null) "link" else element.role.displayName

    /** What TalkBack says for a view whose source failed. */
    public open fun failure(failure: MermaidFailure): String = "Diagram error. ${failure.message}"

    /** The accessibility action that zooms in. */
    public open val zoomIn: String get() = "Zoom in"

    /** The accessibility action that zooms out. */
    public open val zoomOut: String get() = "Zoom out"
}

/**
 * Settings for every merfolk view in the process, in one place: the core's [limits], the shared
 * scene cache ([cacheSize], [clearCache]), the default [workBudget] of a render, the [strings]
 * TalkBack hears and the typefaces of named fonts ([registerFont]). Set them once at app start,
 * before the first view renders; a change applies to the renders that start after it. Thread-safe.
 * Mirrored by MerfolkUIKit's `MermaidConfiguration` (iOS resolves a font's name itself).
 */
public object MermaidConfiguration {
    /**
     * The core's limits (source length, nodes, edges, …), for the sources views set from now on. A
     * new value also empties the scene cache, whose scenes were made under the old one.
     */
    public var limits: Limits
        get() = RenderPipeline.merfolk.limits
        set(value) {
            if (value == RenderPipeline.merfolk.limits) return
            RenderPipeline.configure(value)
        }

    /**
     * How many scenes the process-wide cache keeps (64 by default; 0 keeps none). The cache is also
     * bounded by weight, about 12 MB of scenes. A smaller value evicts the least recently used at once.
     */
    public var cacheSize: Int
        get() = RenderPipeline.cacheCapacity
        set(value) {
            require(value >= 0) { "cacheSize must not be negative, was $value" }
            RenderPipeline.cacheCapacity = value
        }

    /** Forgets every cached scene and parse; the views on screen keep what they show. */
    @JvmStatic
    public fun clearCache() {
        RenderPipeline.clearCache()
    }

    /**
     * The most work one render of a view may do (its parse, then measure, layout and scene), in the
     * core's work units ([Control.workBudget]), or null for no limit. By default 50,000,000, about 90
     * times what the largest of the Mermaid corpus's diagrams uses. A complete source whose render
     * goes over fails with `MF3004` and caches nothing; a streaming one keeps what is on screen. Every
     * render also has a 2-second deadline (`MF3012`), whatever the budget.
     */
    @Volatile
    public var workBudget: Long? = RenderLimits.WORK_BUDGET
        set(value) {
            require(value == null || value >= 0) { "workBudget must not be negative, was $value" }
            field = value
        }

    /** The words TalkBack hears; English by default. */
    @Volatile
    public var strings: MermaidStrings = MermaidStrings()

    /**
     * The typeface [MermaidFont.Named] ([name]) draws with. Register it once at app start, before the
     * first view renders with that name. A name never registered draws with the system family of that
     * name (`Typeface.create(name, Typeface.NORMAL)`, such as `serif` or `sans-serif-condensed`), or
     * the default typeface. Registering a different typeface for a name empties the scene cache,
     * whose scenes were measured with the old one; views that already measured with it keep their
     * measurements until they lay out again. Thread-safe.
     */
    @JvmStatic
    public fun registerFont(name: String, typeface: Typeface) {
        FontRegistry.register(name, typeface)
    }
}

/**
 * The typefaces [MermaidFont.Named] fonts draw with: [MermaidConfiguration.registerFont]'s, else the
 * system family of the name. One name, one typeface, so the font's name can key the scene cache.
 */
internal object FontRegistry {
    private val fonts = java.util.concurrent.ConcurrentHashMap<String, Typeface>()

    fun register(name: String, typeface: Typeface) {
        val old = fonts.put(name, typeface)
        if (old != typeface) RenderPipeline.clearCache()
    }

    /** The typeface [font] draws with. Never fails: an unknown name is the system's default. */
    fun typeface(font: MermaidFont): Typeface = when (font) {
        is MermaidFont.Named -> fonts[font.name] ?: Typeface.create(font.name, Typeface.NORMAL)
        else -> Typeface.DEFAULT
    }

    /** Forgets every registered typeface, for tests. */
    fun clear() {
        fonts.clear()
    }
}
