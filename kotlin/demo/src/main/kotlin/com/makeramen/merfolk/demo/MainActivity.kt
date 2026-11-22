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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.makeramen.merfolk.android.MermaidColorScheme
import com.makeramen.merfolk.android.MermaidFit
import com.makeramen.merfolk.android.MermaidState
import com.makeramen.merfolk.android.MermaidStyle
import com.makeramen.merfolk.android.MermaidView
import com.makeramen.merfolk.android.MermaidZoom
import com.makeramen.merfolk.compose.Mermaid
import com.makeramen.merfolk.compose.MermaidViewportState
import com.makeramen.merfolk.compose.rememberMermaidViewportState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Which variant the demo shows. */
enum class Variant { Both, View, Compose }

class MainActivity : ComponentActivity() {
    /** The dark-mode toggle; null follows the system. Tests set it on the main thread. */
    var darkOverride by mutableStateOf<Boolean?>(null)

    var variant by mutableStateOf(Variant.Both)

    /** The initial fit of every diagram on this screen: readable (the default) or the whole diagram. */
    var fit by mutableStateOf(MermaidFit.Readable)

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
        intent?.getStringExtra(EXTRA_VARIANT)?.let { name -> variant = Variant.valueOf(name) }
        if (intent?.hasExtra(EXTRA_DARK) == true) darkOverride = intent.getBooleanExtra(EXTRA_DARK, false)
        intent?.getStringExtra(EXTRA_FIT)?.let { name -> fit = MermaidFit.valueOf(name) }
        only = intent?.getStringExtra(EXTRA_ONLY)
        setContent { DemoScreen() }
    }

    @Composable
    private fun DemoScreen() {
        val dark = darkOverride ?: isSystemInDarkTheme()
        val style = MermaidStyle(colorScheme = if (dark) MermaidColorScheme.Dark else MermaidColorScheme.Light)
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
                        for (f in MermaidFit.entries) {
                            FilterChip(selected = fit == f, onClick = { fit = f }, label = { Text(if (f == MermaidFit.Readable) "Readable" else "Fit width") })
                        }
                    }
                    Text(lastTap, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("last-tap"))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { startStream() }, modifier = Modifier.testTag("stream-button")) { Text("Stream") }
                        Button(onClick = { startActivity(ListActivity.intent(this@MainActivity, ListActivity.Kind.RecyclerView)) }) { Text("RecyclerView") }
                        Button(onClick = { startActivity(ListActivity.intent(this@MainActivity, ListActivity.Kind.LazyColumn)) }) { Text("LazyColumn") }
                    }
                    if (streamRuns > 0) StreamCard(style, zoom)
                    for (sample in Samples.all + Samples.broken) if (only == null || only == sample.id) SampleCard(sample, style, zoom)
                }
            }
        }
    }

    @Composable
    private fun SampleCard(sample: Sample, style: MermaidStyle, zoom: MermaidZoom) {
        Text(sample.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        if (variant != Variant.Compose) {
            Caption("MermaidView")
            AndroidView(
                factory = { context ->
                    MermaidView(context).apply {
                        tag = viewTag(sample.id)
                        onTap = { lastTap = "View: ${it.id} (${it.label})" }
                        setSource(sample.source)
                    }
                },
                update = { view ->
                    view.style = style
                    view.zoom = zoom
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (variant != Variant.View) {
            // Hoisted and saved: the zoom survives rotation, and the bar zooms and resets from code.
            val viewport = rememberMermaidViewportState()
            ViewportBar(sample.id, viewport, zoom.gestures)
            Mermaid(
                source = sample.source,
                style = style,
                zoom = zoom,
                viewportState = viewport,
                onTap = { lastTap = "Compose: ${it.id} (${it.label})" },
                modifier = Modifier.fillMaxWidth().testTag(composeTag(sample.id)),
            )
        }
    }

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
                        onTap = { lastTap = "View: ${it.id} (${it.label})" }
                        onStateChange = { streamViewStates.add(it to isComplete) }
                    }
                },
                update = { view ->
                    view.style = style
                    view.zoom = zoom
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
                onTap = { lastTap = "Compose: ${it.id} (${it.label})" },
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
            TextButton(onClick = { scope.launch { viewport.animateZoomTo(2f) } }, enabled = gestures) { Text("2x") }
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

        fun viewTag(id: String): String = "view:$id"

        fun composeTag(id: String): String = "compose:$id"
    }
}
