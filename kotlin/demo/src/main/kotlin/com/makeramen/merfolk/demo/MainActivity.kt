package com.makeramen.merfolk.demo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.makeramen.merfolk.android.MermaidView
import com.makeramen.merfolk.compose.Mermaid
import com.makeramen.merfolk.compose.MermaidViewportState
import com.makeramen.merfolk.compose.rememberMermaidViewportState
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidAdaptationKind
import com.makeramen.merfolk.core.MermaidColorScheme
import com.makeramen.merfolk.core.MermaidFit
import com.makeramen.merfolk.core.MermaidGestures
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidTapEvent
import com.makeramen.merfolk.core.MermaidZoom
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Which variant the demo shows. */
enum class Variant { Both, View, Compose }

class MainActivity : ComponentActivity() {
    /** The dark-mode toggle; null follows the system. Tests set it on the main thread. */
    var darkOverride by mutableStateOf<Boolean?>(null)

    var variant by mutableStateOf(Variant.Both)

    /** The initial fit of every diagram on this screen: readable (the default) or the whole diagram. */
    var fit by mutableStateOf(MermaidFit.READABLE)

    /** Whether every diagram on this screen is laid out for its width (the default) or as authored. */
    var adaptation by mutableStateOf(MermaidAdaptation.ADAPTIVE)

    /** When set, only the sample with this id is shown (tests and screenshots). */
    var only: String? = null

    /** The last tap, shown at the top. */
    var lastTap by mutableStateOf("Tap a node or an edge")

    /** The Stream button: how many times it was pressed, and the text typed out so far. */
    var streamRuns by mutableIntStateOf(0)
    var streamText by mutableStateOf("")
    var streamComplete by mutableStateOf(true)

    /** Milliseconds per character when streaming. Tests shorten it. */
    var streamDelayMs = 30L

    /** Every state the streaming MermaidView and Mermaid() reported, in order, with the completeness at the time. Main thread. */
    val streamViewStates = ArrayList<Pair<MermaidState, Boolean>>()
    val streamComposeStates = ArrayList<Pair<MermaidState, Boolean>>()

    /** Types [Samples.streaming] out again from the start. */
    fun startStream() {
        streamViewStates.clear()
        streamComposeStates.clear()
        streamRuns++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.getStringExtra(EXTRA_FIRST_RENDER)?.let { encoded ->
            FirstRender.start(this, encoded, intent.getStringExtra(EXTRA_FIRST_RENDER_WIDTH)?.toDoubleOrNull() ?: 360.0)
            return
        }
        intent?.getStringExtra(EXTRA_VARIANT)?.let { name -> variant = Variant.valueOf(name) }
        if (intent?.hasExtra(EXTRA_DARK) == true) darkOverride = intent.getBooleanExtra(EXTRA_DARK, false)
        intent?.getStringExtra(EXTRA_FIT)?.let { id -> FITS.firstOrNull { it.id == id }?.let { fit = it } }
        intent?.getStringExtra(EXTRA_ADAPTATION)?.let { id -> ADAPTATIONS.firstOrNull { it.id == id }?.let { adaptation = it } }
        only = intent?.getStringExtra(EXTRA_ONLY)
        setContent { DemoScreen() }
    }

    @Composable
    private fun DemoScreen() {
        val dark = darkOverride ?: isSystemInDarkTheme()
        val style = MermaidStyle(colorScheme = if (dark) MermaidColorScheme.DARK else MermaidColorScheme.LIGHT)
        val zoom = MermaidZoom(fit = fit)
        MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
            Surface(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("merfolk", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        Text("Dark")
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = dark, onCheckedChange = { darkOverride = it }, modifier = Modifier.testTag("dark-switch"))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (v in Variant.entries) {
                            FilterChip(selected = variant == v, onClick = { variant = v }, label = { Text(v.name) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (f in FITS) {
                            FilterChip(selected = fit == f, onClick = { fit = f }, label = { Text(if (f == MermaidFit.READABLE) "Readable" else "Fit width") })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (a in ADAPTATIONS) {
                            FilterChip(
                                selected = adaptation == a, onClick = { adaptation = a },
                                label = { Text(when (a) { MermaidAdaptation.ADAPTIVE -> "Adapt to width"; MermaidAdaptation.AS_AUTHORED -> "As authored"; MermaidAdaptation.TRANSCRIPT -> "Transcript"; else -> a.id }) },
                                modifier = Modifier.testTag("adaptation:${a.id}"),
                            )
                        }
                    }
                    Text(lastTap, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("last-tap"))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { startStream() }, modifier = Modifier.testTag("stream-button")) { Text("Stream") }
                        Button(onClick = { startActivity(ListActivity.intent(this@MainActivity, ListActivity.Kind.RecyclerView)) }) { Text("RecyclerView") }
                        Button(onClick = { startActivity(ListActivity.intent(this@MainActivity, ListActivity.Kind.LazyColumn)) }) { Text("LazyColumn") }
                    }
                    if (streamRuns > 0) StreamCard(style, zoom)
                    for (sample in Samples.all + Samples.sequence + Samples.states + Samples.wide + Samples.classes + Samples.er + Samples.pie + Samples.gantt + Samples.mindmapsAndTimelines + Samples.git + Samples.charts + Samples.sankey + Samples.blocks + Samples.boards + Samples.c4 + Samples.info + Samples.ishikawa + Samples.eventModeling + Samples.treemaps + Samples.broken) if (only == null || only == sample.id) SampleCard(sample, style, zoom)
                }
            }
        }
    }

    @Composable
    private fun SampleCard(sample: Sample, style: MermaidStyle, zoom: MermaidZoom) {
        Text(sample.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        if (variant != Variant.Compose) {
            var adapted by remember { mutableStateOf<List<MermaidAdaptationKind>>(emptyList()) }
            Caption("MermaidView" + adaptedNote(adapted))
            AndroidView(
                factory = { context ->
                    MermaidView(context).apply {
                        tag = viewTag(sample.id)
                        onTap = { lastTap = "View: ${describe(it)}" }
                        onStateChange = { (it as? MermaidState.Ready)?.let { r -> adapted = r.diagram.adaptations } }
                        setSource(sample.source)
                    }
                },
                update = { view ->
                    view.style = style
                    view.zoom = zoom
                    view.options = MermaidOptions(adaptation, now = Samples.ganttNow)
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (variant != Variant.View) {
            var adapted by remember { mutableStateOf<List<MermaidAdaptationKind>>(emptyList()) }
            Caption("Mermaid()" + adaptedNote(adapted))
            // Hoisted and saved: the zoom survives rotation, and the bar zooms and resets from code.
            val viewport = rememberMermaidViewportState()
            ViewportBar(sample.id, viewport, zoom.gestures == MermaidGestures.PAN_AND_ZOOM)
            Mermaid(
                source = sample.source,
                style = style,
                zoom = zoom,
                options = MermaidOptions(adaptation, now = Samples.ganttNow),
                viewportState = viewport,
                onTap = { lastTap = "Compose: ${describe(it)}" },
                onStateChange = { (it as? MermaidState.Ready)?.let { r -> adapted = r.diagram.adaptations } },
                modifier = Modifier.fillMaxWidth().testTag(composeTag(sample.id)),
            )
        }
    }

    /** What the planner changed for the width, for a caption. */
    private fun adaptedNote(adaptations: List<MermaidAdaptationKind>): String =
        if (adaptations.isEmpty()) "" else " · adapted for width: " + adaptations.joinToString(", ") { note(it) }

    /** The streaming sample in both views, fed one character at a time. */
    @Composable
    private fun StreamCard(style: MermaidStyle, zoom: MermaidZoom) {
        val sample = Samples.streaming
        LaunchedEffect(streamRuns) {
            streamComplete = false
            for (end in 0..sample.source.length) {
                streamText = sample.source.substring(0, end)
                delay(streamDelayMs)
            }
            streamComplete = true
        }
        Text(sample.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        if (variant != Variant.Compose) {
            Caption("MermaidView")
            AndroidView(
                factory = { context ->
                    MermaidView(context).apply {
                        tag = viewTag(sample.id)
                        onTap = { lastTap = "View: ${describe(it)}" }
                        onStateChange = { streamViewStates.add(it to isComplete) }
                    }
                },
                update = { view ->
                    view.style = style
                    view.zoom = zoom
                    view.options = MermaidOptions(adaptation)
                    view.setSource(streamText, streamComplete)
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (variant != Variant.View) {
            Caption("Mermaid()")
            Mermaid(
                source = streamText,
                isComplete = streamComplete,
                style = style,
                zoom = zoom,
                options = MermaidOptions(adaptation),
                onTap = { lastTap = "Compose: ${describe(it)}" },
                onStateChange = { streamComposeStates.add(it to streamComplete) },
                modifier = Modifier.fillMaxWidth().testTag(composeTag(sample.id)),
            )
        }
    }

    /**
     * The Compose caption, the current zoom and two buttons that set it from code. Its own
     * composable, so only it recomposes while a pinch changes the scale.
     */
    @Composable
    private fun ViewportBar(id: String, viewport: MermaidViewportState, gestures: Boolean) {
        val scope = rememberCoroutineScope()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Caption("Mermaid()")
            Spacer(Modifier.weight(1f))
            Text(
                "%.2fx".format(viewport.scale),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.testTag("scale:$id"),
            )
            TextButton(onClick = { scope.launch { viewport.animateZoomTo(2.0) } }, enabled = gestures) { Text("2x") }
            TextButton(
                onClick = { viewport.resetZoom() },
                enabled = viewport.isTransformed,
                modifier = Modifier.testTag("reset:$id"),
            ) { Text("Reset") }
        }
    }

    @Composable
    private fun Caption(text: String) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.background(MaterialTheme.colorScheme.surface),
        )
    }

    companion object {
        const val EXTRA_VARIANT = "variant"
        const val EXTRA_DARK = "dark"
        const val EXTRA_FIT = "fit"
        const val EXTRA_ONLY = "only"
        const val EXTRA_ADAPTATION = "adaptation"

        /** A source (Base64) to time the first render of instead of showing the screen ([FirstRender]). */
        const val EXTRA_FIRST_RENDER = "firstRender"
        const val EXTRA_FIRST_RENDER_WIDTH = "firstRenderWidthDp"

        /** The fits and adaptations the screen offers; an intent names one by its `id`. */
        val FITS: List<MermaidFit> = listOf(MermaidFit.WIDTH, MermaidFit.READABLE)
        val ADAPTATIONS: List<MermaidAdaptation> = listOf(MermaidAdaptation.ADAPTIVE, MermaidAdaptation.AS_AUTHORED, MermaidAdaptation.TRANSCRIPT)

        private fun note(kind: MermaidAdaptationKind): String = when (kind) {
            MermaidAdaptationKind.COMPACT_SPACING -> "tighter spacing"
            MermaidAdaptationKind.WRAP_LABELS -> "narrower labels"
            MermaidAdaptationKind.NARROW_NODES -> "narrower nodes"
            MermaidAdaptationKind.FLIP_DIRECTION -> "runs down"
            MermaidAdaptationKind.HIDE_FOOTER -> "participants pinned on top"
            MermaidAdaptationKind.LEGEND_BELOW -> "legend below"
            MermaidAdaptationKind.PINNED_COLUMN -> "task names pinned on the left"
            MermaidAdaptationKind.STACK_TASKS -> "tasks stacked"
            MermaidAdaptationKind.FIT_CHART -> "chart fitted to the width"
            MermaidAdaptationKind.REFLOW_COLUMNS -> "fewer columns"
            MermaidAdaptationKind.SPLIT_ROWS -> "rows split to fewer bits"
            MermaidAdaptationKind.TURN_GRID -> "grid turned to run down"
            MermaidAdaptationKind.STACK_COLUMNS -> "columns stacked"
            MermaidAdaptationKind.WRAP_ROWS -> "rows wrapped to the width"
            else -> kind.id
        }

        fun viewTag(id: String): String = "view:$id"

        fun composeTag(id: String): String = "compose:$id"
    }
}

/**
 * What the demo shows for a tap: the element, and a `click` link or callback as data (merfolk never
 * opens or calls it; a host would decide here).
 */
internal fun describe(tap: MermaidTapEvent): String {
    val what = "${tap.id} (${tap.label})"
    val link = tap.link
    val callback = tap.callback
    return when {
        link != null -> "$what links to $link" + (tap.tooltip?.let { ": $it" } ?: "")
        callback != null -> "$what calls $callback(${tap.callbackArguments.joinToString(", ")})"
        else -> what
    }
}
