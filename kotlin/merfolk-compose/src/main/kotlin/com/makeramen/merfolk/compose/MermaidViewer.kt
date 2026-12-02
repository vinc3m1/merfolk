package com.makeramen.merfolk.compose

import android.content.ClipData
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.makeramen.merfolk.android.AuthoredLayout
import com.makeramen.merfolk.android.MermaidConfiguration
import com.makeramen.merfolk.android.ViewerChrome
import com.makeramen.merfolk.android.ViewerGlyph
import com.makeramen.merfolk.android.render
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidRenderException
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidTapEvent
import com.makeramen.merfolk.core.MermaidZoom
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * A diagram full screen (view API design, section 3.5): a bar at the top with a close button on the
 * leading side and, on the trailing side, copy source (when [source] is given and [showsCopySource])
 * and the host's [share] slot, and the diagram under it, filling the rest with the
 * [MermaidZoom.VIEWER] zoom inside a 16 dp margin. It is a composable, not a screen: show it in your
 * own `Dialog` (with `DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows =
 * false)`) or screen, and close that in [onClose] and in the dialog's `onDismissRequest`, which back
 * calls.
 *
 * It shows [diagram] (a row's, from the press event or the state) as it was laid out, with no render.
 * Pass a [viewportState] restoring the row's zoom (`MermaidViewportState(restoring = row.snapshot)`)
 * and read its `snapshot` when the viewer closes, however it closed, to hand the zoom back to the
 * row (`row.restore(it)`, or `row.resetZoom()` when it is null).
 *
 * With [asAuthored] and a [source], the source is rendered again laid out as authored
 * ([MermaidAdaptation.AS_AUTHORED], through `MermaidDiagram.render` and its caches) and shown once
 * ready; until then, and if it fails, [diagram] stays. A [style] with another font, font size,
 * source styles or minimum font size lays it out again, the last layout as authored staying on screen
 * (and in [share]) until the new one is ready, and so does a configuration that measures text anew
 * (the system's font scale, Bold Text, density, locale); if that fails, [diagram] shows. Its layout differs from
 * the row's, so the viewer then keeps a zoom of its own, starting at its initial fit, and
 * [viewportState] hands back no snapshot, after a failure too.
 *
 * The bar sits inside `WindowInsets.safeDrawing` and takes the diagram's colours for [style]'s colour
 * scheme: the bar and the space around the diagram are its `background`, the glyphs its `lineColor`.
 * The buttons are 48 dp, with the button role and the labels in [MermaidConfiguration.strings]. Only
 * Compose foundation and UI: no Material.
 *
 * @param style the row's style: the diagram is drawn with its colour scheme and colours (its font and
 *   font size only matter for a layout as authored).
 * @param zoom the fit and the gestures; [MermaidZoom.VIEWER], the diagram as large as fits up to 2x.
 * @param share the host's share control, given the diagram on screen (a button that starts a share
 *   intent, say); with none there is no share button.
 */
@Composable
public fun MermaidViewer(
    diagram: MermaidDiagram,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    source: String? = null,
    asAuthored: Boolean = false,
    style: MermaidStyle = LocalMermaidStyle.current,
    zoom: MermaidZoom = MermaidZoom.VIEWER,
    viewportState: MermaidViewportState = rememberMermaidViewportState(),
    showsCopySource: Boolean = true,
    onTap: ((MermaidTapEvent) -> Unit)? = null,
    share: (@Composable (MermaidDiagram) -> Unit)? = null,
) {
    val context = LocalContext.current
    val authoredMode = asAuthored && source != null
    // The layout as authored: off, rendering with the last one kept, ready or failed (merfolk-android's
    // AuthoredLayout, as MermaidViewerView's; the iOS viewers' is the same).
    var authored by remember(diagram, source, asAuthored) { mutableStateOf(AuthoredLayout.start(authoredMode)) }
    if (authoredMode) {
        // What text is measured with now, as `Mermaid()` measures it: a new font scale (the system's
        // text size), Bold Text, density or locale lays the source out again (iOS: Dynamic Type).
        val measure = rememberMeasurer(style).fingerprint
        LaunchedEffect(diagram, source, style.font, style.fontSize, style.sourceStyles, style.minFontSize, measure) {
            // A new font: the layout on screen stays until the new one is ready.
            authored = authored.rendering()
            authored = try {
                AuthoredLayout.Ready(MermaidDiagram.render(context, source!!, style = style, options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)))
            } catch (_: MermaidRenderException) {
                AuthoredLayout.Failed
            }
            authoredRenders.incrementAndGet()
        }
        // The row's zoom means nothing in this layout: the host's state takes none and hands none back.
        LaunchedEffect(viewportState) { viewportState.resetZoom() }
    }
    val own = remember(diagram, source, asAuthored) { MermaidViewportState() }
    val shown = authored.shown(diagram)
    val dark = isDark(style)
    val bar = Color(ViewerChrome.barColor(style, shown, dark))
    val icon = Color(ViewerChrome.iconColor(style, shown, dark))
    val strings = MermaidConfiguration.strings
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Column(modifier.fillMaxSize().background(bar).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(
            Modifier.fillMaxWidth().height(ViewerChrome.BAR_HEIGHT_DP.dp).padding(horizontal = ViewerChrome.BAR_PADDING_DP.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ViewerButton(ViewerGlyph.CLOSE, strings.close, icon, onClose)
            Spacer(Modifier.weight(1f))
            if (showsCopySource && source != null) {
                ViewerButton(ViewerGlyph.COPY, strings.copySource, icon) {
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(CLIP_LABEL, source))) }
                }
            }
            share?.invoke(shown)
        }
        // A margin around the diagram: the contain fit is computed inside it.
        Mermaid(
            MermaidState.Ready(shown),
            Modifier.fillMaxWidth().weight(1f).padding(ViewerChrome.DIAGRAM_INSET_DP.dp),
            style = style,
            zoom = zoom,
            viewportState = if (authoredMode) own else viewportState,
            onTap = onTap,
        )
    }
}

/** A 48 dp button drawing one of merfolk-android's glyphs, with the button role and [label]. */
@Composable
private fun ViewerButton(glyph: ViewerGlyph, label: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(ViewerChrome.BUTTON_DP.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(ViewerChrome.GLYPH_DP.dp)) {
            drawIntoCanvas { ViewerChrome.draw(it.nativeCanvas, glyph, size.width, color.toArgb()) }
        }
    }
}

/** Renders as authored finished (laid out or failed), for tests. */
internal val authoredRenders = AtomicInteger()

/** The clipboard item's label (shown by some clipboard tools), as MermaidViewerView's. */
private const val CLIP_LABEL = "Mermaid"
