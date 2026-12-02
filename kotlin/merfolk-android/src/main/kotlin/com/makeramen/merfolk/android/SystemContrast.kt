package com.makeramen.merfolk.android

import android.app.UiModeManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.core.content.ContextCompat
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidStyle
import java.lang.reflect.Proxy
import java.util.concurrent.Executor

/**
 * The system's increased-contrast settings, which [com.makeramen.merfolk.core.MermaidContrast.AUTOMATIC]
 * follows (docs/design/2026-11-30-host-styling.md, section 6): Android 14's contrast level
 * (`UiModeManager.getContrast()`, from -1 to 1) at 0.5 or more, the system's "medium" step, or Android
 * 16's high-contrast text. For merfolk's views; hosts read it with `style.isHighContrast(context)`.
 *
 * Internal tier (`@MerfolkInternal`): it changes without notice.
 */
@MerfolkInternal
public object SystemContrast {
    /** The contrast level at which the system asks for more contrast (the theming doc's threshold). */
    private const val THRESHOLD = 0.5f

    /** True when the system asks for more contrast. Cheap: both settings are cached by their managers. */
    public fun isHigh(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 34) {
            val ui = context.getSystemService(UiModeManager::class.java)
            if (ui != null && ui.contrast >= THRESHOLD) return true
        }
        if (Build.VERSION.SDK_INT >= 36) {
            val a11y = context.getSystemService(AccessibilityManager::class.java)
            if (a11y != null && a11y.isHighContrastTextEnabled) return true
        }
        return false
    }

    /** Calls [onChange] on the main thread whenever [isHigh] may have changed, until the returned function is called. */
    public fun watch(context: Context, onChange: () -> Unit): () -> Unit {
        val stops = ArrayList<() -> Unit>(2)
        val executor = ContextCompat.getMainExecutor(context)
        if (Build.VERSION.SDK_INT >= 34) {
            val ui = context.getSystemService(UiModeManager::class.java)
            if (ui != null) {
                val listener = UiModeManager.ContrastChangeListener { onChange() }
                ui.addContrastChangeListener(executor, listener)
                stops.add { ui.removeContrastChangeListener(listener) }
            }
        }
        if (Build.VERSION.SDK_INT >= 36) {
            val a11y = context.getSystemService(AccessibilityManager::class.java)
            if (a11y != null) watchHighContrastText(a11y, executor, onChange)?.let(stops::add)
        }
        return { for (stop in stops) stop() }
    }

    /**
     * Android 16's high-contrast text listener (API 36), through reflection and a [Proxy]: apps build with
     * compileSdk 35 (README.md, "Install"), whose SDK has no `AccessibilityManager.HighContrastTextStateChangeListener`.
     * Named in the bytecode, that class stops an app's R8 (a missing class); and told to ignore it, R8 strips the
     * listener's `onHighContrastTextStateChanged`, which it cannot see is the platform's, so Android 16 would call
     * a method the listener lacks. A proxy names no class R8 can miss or strip (tools/floor-app checks the build).
     * Null, and the setting is read only on attach, if reflection fails.
     */
    private fun watchHighContrastText(a11y: AccessibilityManager, executor: Executor, onChange: () -> Unit): (() -> Unit)? = try {
        val type = Class.forName(HIGH_CONTRAST_TEXT_LISTENER)
        val add = AccessibilityManager::class.java.getMethod("addHighContrastTextStateChangeListener", Executor::class.java, type)
        val remove = AccessibilityManager::class.java.getMethod("removeHighContrastTextStateChangeListener", type)
        // The manager keeps its listeners in a map, so equals and hashCode answer as an ordinary object's would.
        val listener = Proxy.newProxyInstance(SystemContrast::class.java.classLoader, arrayOf(type)) { proxy, method, args ->
            when (method.name) {
                "onHighContrastTextStateChanged" -> { onChange(); null }
                "equals" -> proxy === args?.getOrNull(0)
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "SystemContrast.highContrastText"
                else -> null
            }
        }
        add.invoke(a11y, executor, listener)
        val stop = { remove.invoke(a11y, listener); Unit }
        stop
    } catch (e: Exception) {
        Log.w("Merfolk", "Cannot watch high-contrast text; it is read when a view is attached", e)
        null
    }

    private const val HIGH_CONTRAST_TEXT_LISTENER = "android.view.accessibility.AccessibilityManager\$HighContrastTextStateChangeListener"
}

/**
 * The views' warning about host colour tokens no diagram family reads (docs/design/2026-11-30-host-styling.md,
 * section 4): a log line, once per token name, in debuggable apps only. Internal tier.
 */
@MerfolkInternal
public object UnreadTokens {
    private val warned = HashSet<String>()

    /** Logs each of [style]'s colour tokens no family draws with or derives from, once a process, if the app is debuggable. */
    public fun warn(context: Context, style: MermaidStyle) {
        if (style.colors.isEmpty() || (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) == 0) return
        for (token in style.unreadTokens()) {
            if (synchronized(warned) { warned.add(token.name) }) Log.w("Merfolk", MESSAGE.replace("%s", token.name))
        }
    }

    private const val MESSAGE = "MermaidStyle colour token '%s' is drawn by no diagram family, so it changes nothing: a misspelt name, " +
        "or one Mermaid's default theme does not use (such as git0). The README's Theming table says which token paints what."
}
