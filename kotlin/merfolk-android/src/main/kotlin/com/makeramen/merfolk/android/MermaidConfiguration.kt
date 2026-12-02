package com.makeramen.merfolk.android

import android.graphics.Typeface
import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.Limits
import com.makeramen.merfolk.core.MermaidFont
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStrings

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
     * core's work units ([Control.workBudget]), or null for no limit. By default
     * [Control.DEFAULT_WORK_BUDGET] (1,000,000), the budget `Merfolk.validate` checks against: about 6
     * to 8 seconds of work on an A53-class phone at API 24, at least twenty times what the largest of
     * the Mermaid corpus's diagrams uses, and three times merfolk's largest fixture; raise it for
     * larger diagrams on faster devices. It is the one limit
     * that fails a diagram, the same on every device: a complete source whose render goes over fails
     * with `MF3004` (and is not worked on again under the same budget); a streaming one keeps what is
     * on screen. A slow device only shows that it is still drawing ([MermaidState.Placeholder.isDrawing]);
     * a backstop of 30 seconds of the render thread's CPU time (`MF3014`), whatever the budget, stops
     * only work the budget did not count, a bug.
     */
    @Volatile
    public var workBudget: Long? = Control.DEFAULT_WORK_BUDGET
        set(value) {
            require(value == null || value >= 0) { "workBudget must not be negative, was $value" }
            field = value
        }

    /** The words TalkBack hears, and the default placeholder's "Drawing…"; English by default. */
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
