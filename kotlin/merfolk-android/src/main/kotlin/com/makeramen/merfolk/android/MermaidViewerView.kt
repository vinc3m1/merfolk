package com.makeramen.merfolk.android

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.annotation.MainThread
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidRenderException
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidTapEvent
import com.makeramen.merfolk.core.MermaidViewportSnapshot
import com.makeramen.merfolk.core.MermaidZoom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * A diagram full screen: a bar at the top with a close button on the leading side and, on the
 * trailing side, copy source (when a source is given) and share (when the host gives [onShare]), and
 * the diagram under it, filling the rest with the [MermaidZoom.VIEWER] zoom inside a 16 dp margin
 * ([mermaidView]'s padding; view API design, section 3.5). [MermaidViewerDialog] shows it in a
 * full-window dialog; put it in a `DialogFragment` or a screen of your own for a viewer that survives
 * the activity being recreated (`kotlin/merfolk-android/README.md`, "Full screen").
 *
 * It shows the diagram it is given ([setDiagram]: a row's, from the press event's `diagram` or
 * [MermaidView.diagram]) without rendering it again. Hand it the row's zoom with [restoreViewport] and
 * read its own back from [viewportSnapshot] when it closes, however it was closed.
 *
 * The bar sits inside the system bars and the display cutout (the window's insets, so the viewer can
 * be laid out edge to edge), and takes the diagram's own colours: the bar and the space around the
 * diagram are its `background`, the glyphs its `lineColor`, for the colour scheme [style] picks.
 * The buttons are 48 dp, read as buttons by TalkBack, and labelled with [MermaidConfiguration.strings]
 * (`close`, `copySource`, `share`).
 *
 * Main thread only, as every `View`.
 */
@MainThread
public class MermaidViewerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    /** The diagram's view, for what the viewer does not wrap ([MermaidView.onLongPress], [MermaidView.onViewportChange], …). */
    public val mermaidView: MermaidView = MermaidView(context)

    /**
     * The look: the given diagram is drawn with its colour scheme and colours (pass the row's style;
     * its font and font size only matter for a layout as authored). The bar follows its palette.
     */
    public var style: MermaidStyle
        get() = mermaidView.style
        set(value) {
            val old = mermaidView.style
            if (old == value) return
            mermaidView.style = value
            // A layout as authored was measured with the old font: lay it out again, the one on
            // screen staying until the new one is ready.
            if (authoredMode && value.changesLayout(old)) {
                authored = authored.rendering()
                startAuthoredRender()
            }
            refreshColors()
        }

    /** The fit and the gestures: [MermaidZoom.VIEWER] by default (the diagram as large as fits, up to 2x). */
    public var zoom: MermaidZoom
        get() = mermaidView.zoom
        set(value) {
            mermaidView.zoom = value
        }

    /** Whether the copy-source button shows when a source is given. True by default. */
    public var showsCopySource: Boolean = true
        set(value) {
            field = value
            updateButtons()
        }

    /**
     * Called with the diagram on screen when the share button is pressed; null (the default) shows no
     * share button. What to share is the host's: the source as text, or an image from
     * `diagram.bitmap(context)` through a `FileProvider`.
     */
    public var onShare: ((MermaidDiagram) -> Unit)? = null
        set(value) {
            field = value
            updateButtons()
        }

    /** Called when the close button is pressed. [MermaidViewerDialog] dismisses itself. */
    public var onClose: (() -> Unit)? = null

    /** Called when an element of the diagram is tapped (or clicked through accessibility). */
    public var onTap: ((MermaidTapEvent) -> Unit)?
        get() = mermaidView.onTap
        set(value) {
            mermaidView.onTap = value
        }

    private val column = LinearLayout(context)
    private val bar = LinearLayout(context)
    private val closeButton = GlyphButton(context, ViewerGlyph.CLOSE)
    private val copyButton = GlyphButton(context, ViewerGlyph.COPY)
    private val shareButton = GlyphButton(context, ViewerGlyph.SHARE)

    /** The diagram given to [setDiagram], its source, and whether to lay the source out as authored. */
    private var given: MermaidDiagram? = null
    private var source: String? = null
    private var asAuthored = false

    /** The layout as authored: off, rendering with the last one kept, ready or failed. */
    private var authored: AuthoredLayout = AuthoredLayout.Off

    /** The latest render as authored: one that is not, when it ends, changes nothing. */
    private var authoredToken: Any? = null

    /**
     * What the latest render as authored was measured with (the measurer's fingerprint: font, font
     * scale, Bold Text, density, locale): a configuration change to any of them lays it out again.
     */
    private var authoredMeasure: String? = null

    /** A [restoreViewport] before the first [setDiagram]: passed on with the diagram unless it is laid out as authored. */
    private var heldRestore: MermaidViewportSnapshot? = null

    private var scope: CoroutineScope? = null
    private var authoredJob: Job? = null

    /** Called when the bar's colours change, with whether it is dark (the dialog's system bar icons follow). */
    internal var onColorsChanged: ((dark: Boolean) -> Unit)? = null

    /** True while the viewer lays the source out as authored: no snapshot goes in or comes out. */
    private val authoredMode: Boolean get() = asAuthored && source != null

    init {
        mermaidView.zoom = MermaidZoom.VIEWER
        val density = resources.displayMetrics.density
        val pad = (ViewerChrome.BAR_PADDING_DP * density).toInt()
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(pad, 0, pad, 0)
        val button = (ViewerChrome.BUTTON_DP * density).toInt()
        bar.addView(closeButton, LinearLayout.LayoutParams(button, button))
        bar.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
        bar.addView(copyButton, LinearLayout.LayoutParams(button, button))
        bar.addView(shareButton, LinearLayout.LayoutParams(button, button))
        closeButton.setOnClickListener { onClose?.invoke() }
        copyButton.setOnClickListener { copySource() }
        shareButton.setOnClickListener { shown()?.let { d -> onShare?.invoke(d) } }
        // A margin around the diagram: the contain fit is computed inside it.
        val inset = (ViewerChrome.DIAGRAM_INSET_DP * density).toInt()
        mermaidView.setPadding(inset, inset, inset, inset)
        column.orientation = LinearLayout.VERTICAL
        column.addView(bar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, (ViewerChrome.BAR_HEIGHT_DP * density).toInt()))
        column.addView(mermaidView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        // Inside the system bars and the cutout, however the window is laid out.
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            column.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            WindowInsetsCompat.CONSUMED
        }
        updateButtons()
        refreshColors()
    }

    /**
     * Shows [diagram] as it was laid out, with no render ([MermaidView.setDiagram]), at the viewer's
     * initial fit; a diagram of the same stream as the one shown (a streamed source's, as it grows)
     * keeps the zoom, as in [MermaidView.setDiagram]. [source] is the diagram's Mermaid source: the copy-source button copies it. With
     * [asAuthored] and a source, the source is rendered again laid out as authored
     * ([MermaidAdaptation.AS_AUTHORED], through `MermaidDiagram.render` and its caches) and shown
     * once ready, at its initial fit; until then, and if it fails, the given diagram stays. A [style]
     * with another font, font size, source styles or minimum font size, or a configuration change
     * that measures text anew (the system's font scale, Bold Text, density, locale), lays it out
     * again, the last layout as authored staying on screen (and going to [onShare]) until the new
     * one is ready; if that fails, the given diagram shows. A layout as authored takes no snapshot in and gives none
     * back, after a failure too. Call [restoreViewport] after this.
     */
    @JvmOverloads
    public fun setDiagram(diagram: MermaidDiagram, source: String? = null, asAuthored: Boolean = false) {
        authoredJob?.cancel()
        authoredJob = null
        authoredToken = null
        given = diagram
        this.source = source
        this.asAuthored = asAuthored
        authored = AuthoredLayout.start(authoredMode)
        mermaidView.setDiagram(diagram)
        val held = heldRestore
        heldRestore = null
        if (held != null && !authoredMode) mermaidView.restoreViewport(held)
        if (authoredMode) startAuthoredRender()
        updateButtons()
        refreshColors()
    }

    /**
     * The zoom to hand back to the row when the viewer closes: the scale and the diagram point at the
     * centre. Null at the initial fit (reset the row then) and with a layout as authored, whose points
     * mean nothing in the row.
     */
    public val viewportSnapshot: MermaidViewportSnapshot?
        get() {
            if (authoredMode) return null
            return heldRestore ?: mermaidView.viewportSnapshot
        }

    /**
     * Starts the viewer from the row's zoom ([MermaidView.viewportSnapshot]), clamped to its range and
     * edges, once the diagram is laid out. Ignored with a layout as authored.
     */
    public fun restoreViewport(snapshot: MermaidViewportSnapshot) {
        if (!snapshot.isValid) return
        if (given == null) {
            heldRestore = snapshot
            return
        }
        if (authoredMode) return
        mermaidView.restoreViewport(snapshot)
    }

    /** The diagram on screen: the one laid out as authored while there is one, else the given one. */
    private fun shown(): MermaidDiagram? = given?.let { authored.shown(it) }

    /** The latest render as authored, for tests. */
    internal val authoredRender: Job? get() = authoredJob

    /** Whether the diagram on screen is one laid out as authored, for tests. */
    internal val showsAuthored: Boolean get() = given != null && shown() !== given

    /** Whether the last render as authored failed, for tests. */
    internal val authoredFailed: Boolean get() = authored is AuthoredLayout.Failed

    /** The bar's colour and the glyphs', for tests. */
    internal val barColor: Int get() = closeButton.bar
    internal val iconColor: Int get() = closeButton.color

    /** The buttons, for tests: close, copy source, share. */
    internal val buttons: List<View> get() = listOf(closeButton, copyButton, shareButton)

    /** Lays the source out as authored with the style now, when a render is wanted and none runs. */
    private fun startAuthoredRender() {
        val s = scope ?: return
        val text = source ?: return
        if (authored !is AuthoredLayout.Rendering) return
        authoredJob?.cancel()
        val font = style
        val token = Any()
        authoredToken = token
        authoredMeasure = measurement()
        authoredJob = s.launch {
            val rendered = try {
                MermaidDiagram.render(context, text, style = font, options = MermaidOptions(MermaidAdaptation.AS_AUTHORED))
            } catch (_: MermaidRenderException) {
                null
            }
            // Nothing when another diagram, source or style was given meanwhile. The render may end
            // inside launch (a layout already done), before authoredJob is set: the token says.
            if (authoredToken !== token) return@launch
            authoredToken = null
            authored = if (rendered != null) AuthoredLayout.Ready(rendered) else AuthoredLayout.Failed
            showAuthored()
        }
    }

    /** Puts the diagram the layout as authored says on screen: the new one when ready, the given one after a failure. */
    private fun showAuthored() {
        val d = shown() ?: return
        if (mermaidView.diagram !== d) mermaidView.setDiagram(d)
        refreshColors()
    }

    private fun copySource() {
        val text = source ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(CLIP_LABEL, text))
    }

    private fun updateButtons() {
        val strings = MermaidConfiguration.strings
        closeButton.label(strings.close)
        copyButton.label(strings.copySource)
        shareButton.label(strings.share)
        copyButton.visibility = if (showsCopySource && source != null) View.VISIBLE else View.GONE
        shareButton.visibility = if (onShare != null) View.VISIBLE else View.GONE
    }

    private fun refreshColors() {
        val dark = style.isDark(resources.configuration)
        val d = shown()
        val barColor = ViewerChrome.barColor(style, d, dark)
        val iconColor = ViewerChrome.iconColor(style, d, dark)
        setBackgroundColor(barColor)
        for (b in listOf(closeButton, copyButton, shareButton)) b.paint(barColor, iconColor)
        onColorsChanged?.invoke(ColorUtils.calculateLuminance(barColor) < 0.5)
    }

    /** True when the bar is dark, for the dialog's system bar icons. */
    internal val barIsDark: Boolean get() = ColorUtils.calculateLuminance(closeButton.bar) < 0.5

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        // A render as authored cancelled by a detach starts again.
        startAuthoredRender()
        ViewCompat.requestApplyInsets(this)
    }

    override fun onDetachedFromWindow() {
        scope?.cancel()
        scope = null
        authoredJob = null
        authoredToken = null
        super.onDetachedFromWindow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // A new font scale (the system's text size), Bold Text, density or locale measures text
        // anew: a layout as authored is laid out again, the one on screen staying until the new one
        // is ready, as for a new font (iOS: Dynamic Type).
        if (authoredMode && authoredMeasure != null && measurement() != authoredMeasure) {
            authored = authored.rendering()
            startAuthoredRender()
        }
        // Night mode: the bar follows the diagram's palette.
        refreshColors()
    }

    /** The fingerprint of the measurer a render as authored would use now. */
    private fun measurement(): String = StaticLayoutTextMeasurer.create(context, style.font).fingerprint

    /** A 48 dp button drawing one glyph, read as a button. */
    @SuppressLint("ViewConstructor")
    private class GlyphButton(context: Context, private val glyph: ViewerGlyph) : View(context) {
        var color: Int = 0
            private set
        var bar: Int = 0
            private set
        private val glyphPx = ViewerChrome.GLYPH_DP * resources.displayMetrics.density

        init {
            isClickable = true
            isFocusable = true
            // The framework's borderless ripple: no AppCompat or Material needed.
            val value = TypedValue()
            if (context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, value, true) && value.resourceId != 0) {
                background = context.getDrawable(value.resourceId)
            }
        }

        fun label(text: String) {
            contentDescription = text
            ViewCompat.setTooltipText(this, text)
        }

        fun paint(bar: Int, color: Int) {
            this.bar = bar
            if (this.color == color) return
            this.color = color
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.withTranslation((width - glyphPx) / 2f, (height - glyphPx) / 2f) {
                ViewerChrome.draw(this, glyph, glyphPx, color)
            }
        }

        override fun getAccessibilityClassName(): CharSequence = Button::class.java.name
    }

    private companion object {
        /** The clipboard item's label (shown by some clipboard tools). */
        const val CLIP_LABEL = "Mermaid"
    }
}
