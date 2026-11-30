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
            if (a11y != null) {
                val listener = AccessibilityManager.HighContrastTextStateChangeListener { onChange() }
                a11y.addHighContrastTextStateChangeListener(executor, listener)
                stops.add { a11y.removeHighContrastTextStateChangeListener(listener) }
            }
        }
        return { for (stop in stops) stop() }
    }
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
        if (style.colors.isEmpty()) return
        if ((context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) == 0) return
        val fresh = synchronized(warned) { style.colors.keys.map { it.name }.filter { it !in warned }.onEach { warned.add(it) } }
        if (fresh.isEmpty()) return
        for (token in style.copyWithOnly(fresh).unreadTokens()) {
            Log.w(
                TAG,
                "MermaidStyle colour token '${token.name}' is drawn by no diagram family, so it changes nothing: a misspelt " +
                    "name, or one Mermaid's default theme does not use (such as git0). The README's Theming table says which token paints what.",
            )
        }
    }

    private fun MermaidStyle.copyWithOnly(names: List<String>): MermaidStyle = withColors(colors.filterKeys { it.name in names })

    private const val TAG = "Merfolk"
}
