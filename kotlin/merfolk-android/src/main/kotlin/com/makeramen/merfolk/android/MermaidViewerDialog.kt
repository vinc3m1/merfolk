package com.makeramen.merfolk.android

import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.view.ViewGroup
import android.view.WindowManager
import androidx.annotation.MainThread
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidViewportSnapshot

/**
 * A [MermaidViewerView] in a framework [Dialog] that fills the window, edge to edge: the diagram full
 * screen, over the activity, with no AppCompat or fragment library. The close button calls
 * [dismiss] and back calls [cancel], so `setOnDismissListener` is the one place to hand the zoom
 * back to the row, however the viewer was closed:
 *
 * ```kotlin
 * view.onBackgroundTap = { event ->
 *     val dialog = MermaidViewerDialog(context, event.diagram, source)
 *     dialog.viewer.style = view.style
 *     view.viewportSnapshot?.let(dialog::restoreViewport)
 *     dialog.setOnDismissListener { dialog.viewportSnapshot?.let(view::restoreViewport) ?: view.resetZoom() }
 *     dialog.show()
 * }
 * ```
 *
 * A framework dialog does not survive the activity being recreated (a rotation, unless the activity
 * handles it): dismiss it in `onDestroy`, or put a [MermaidViewerView] in a `DialogFragment` of your
 * own (`kotlin/merfolk-android/README.md`, "Full screen").
 *
 * [source] and [asAuthored] are as for [MermaidViewerView.setDiagram].
 */
@MainThread
public class MermaidViewerDialog @JvmOverloads constructor(
    context: Context,
    diagram: MermaidDiagram,
    source: String? = null,
    asAuthored: Boolean = false,
) : Dialog(context, themeFor(context)) {

    /** The viewer the dialog shows: its style, zoom, share action, tap handler and diagram view. */
    public val viewer: MermaidViewerView = MermaidViewerView(getContext())

    /** The viewer's zoom ([MermaidViewerView.viewportSnapshot]): read it when the dialog is dismissed. */
    public val viewportSnapshot: MermaidViewportSnapshot? get() = viewer.viewportSnapshot

    /** Starts the viewer from the row's zoom ([MermaidViewerView.restoreViewport]). */
    public fun restoreViewport(snapshot: MermaidViewportSnapshot) {
        viewer.restoreViewport(snapshot)
    }

    init {
        viewer.setDiagram(diagram, source, asAuthored)
        viewer.onClose = { dismiss() }
        viewer.onColorsChanged = { dark -> systemBars(dark) }
        setContentView(viewer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        window?.let { w ->
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            // Edge to edge: the viewer pads its bar and diagram by the system bars and the cutout.
            WindowCompat.setDecorFitsSystemWindows(w, false)
            w.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            @Suppress("DEPRECATION")
            w.statusBarColor = Color.TRANSPARENT
            @Suppress("DEPRECATION")
            w.navigationBarColor = Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                w.attributes = w.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        systemBars(viewer.barIsDark)
    }

    /** Light system bar icons over a dark bar, dark ones over a light bar. */
    private fun systemBars(dark: Boolean) {
        val w = window ?: return
        val controller = WindowCompat.getInsetsController(w, w.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
    }

    private companion object {
        /** A full-window theme, light or dark with the night mode (for the buttons' ripples). */
        fun themeFor(context: Context): Int {
            val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            return if (night) android.R.style.Theme_DeviceDefault_NoActionBar else android.R.style.Theme_DeviceDefault_Light_NoActionBar
        }
    }
}
