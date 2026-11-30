package com.makeramen.merfolk.demo

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.ContextMenu
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.makeramen.merfolk.android.MermaidView
import com.makeramen.merfolk.compose.Mermaid
import com.makeramen.merfolk.compose.MermaidViewportState
import com.makeramen.merfolk.compose.rememberMermaidViewportState
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidGestures
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidPan
import com.makeramen.merfolk.core.MermaidZoom

/**
 * Thirty diagrams in one scrolling list, as MermaidView rows in a RecyclerView or Mermaid() items in a
 * LazyColumn: vertical drags scroll the list, horizontal drags pan a wide diagram, pinch zooms one.
 * Rows are laid out for their width unless the intent asks for them as authored (the pan tests do).
 * The intent's [Presses] say what listens for taps on empty space and long presses (the press tests).
 */
class ListActivity : ComponentActivity() {
    enum class Kind { RecyclerView, LazyColumn }

    /**
     * What listens for presses: nothing ([NONE], the default); `onBackgroundTap` and `onLongPress` on
     * every row ([HANDLERS]); or, in the RecyclerView, a context menu registered on the list, with the
     * rows' diagrams long-clickable ([MENU]).
     */
    enum class Presses { NONE, HANDLERS, MENU }

    /** The last tap, for tests. */
    var lastTap by mutableStateOf<String?>(null)

    /** The last tap on a row's empty space (the row) and the last long press (`row: element`, or `row: empty`), for tests. */
    var lastBackgroundTap by mutableStateOf<String?>(null)
    var lastLongPress by mutableStateOf<String?>(null)

    /** Context menus opened on the list, for tests (main thread). */
    var contextMenus = 0
        private set

    /** The RecyclerView, for tests (null in the LazyColumn variant). */
    var recycler: RecyclerView? = null
        private set

    /** The LazyColumn's state, for tests (null in the RecyclerView variant). */
    var lazyState: LazyListState? = null
        private set

    /** The LazyColumn rows' viewport states by sample id, for tests (main thread). */
    val lazyViewports = HashMap<String, MermaidViewportState>()

    private var adaptation = MermaidAdaptation.ADAPTIVE

    /** The rows' zoom: the default, or other gestures or the two-finger pan when the intent asks (the gesture tests do). */
    private var zoom = MermaidZoom.INLINE

    private var presses = Presses.NONE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val kind = Kind.valueOf(intent?.getStringExtra(EXTRA_KIND) ?: Kind.RecyclerView.name)
        adaptation = intent?.getStringExtra(EXTRA_ADAPTATION)?.let { id -> MainActivity.ADAPTATIONS.firstOrNull { it.id == id } } ?: MermaidAdaptation.ADAPTIVE
        intent?.getStringExtra(EXTRA_GESTURES)?.let { id -> GESTURES.firstOrNull { it.id == id } }?.let { zoom = zoom.withGestures(it) }
        intent?.getStringExtra(EXTRA_PAN)?.let { id -> PANS.firstOrNull { it.id == id } }?.let { zoom = zoom.withPan(it) }
        presses = intent?.getStringExtra(EXTRA_PRESSES)?.let { Presses.valueOf(it) } ?: Presses.NONE
        title = "merfolk: ${Samples.list.size} diagrams in a $kind"
        if (kind == Kind.RecyclerView) showRecyclerView() else showLazyColumn()
    }

    private fun showRecyclerView() {
        val list = RecyclerView(this)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = Adapter()
        list.clipToPadding = false
        list.tag = RECYCLER_TAG
        list.setBackgroundColor(if (isNight()) 0xFF141218.toInt() else 0xFFFFFBFE.toInt())
        ViewCompat.setOnApplyWindowInsetsListener(list) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        recycler = list
        // A context menu for the whole list: a row's long press opens it, through the row's diagram.
        if (presses == Presses.MENU) registerForContextMenu(list)
        setContentView(list)
    }

    override fun onCreateContextMenu(menu: ContextMenu, v: View, menuInfo: ContextMenu.ContextMenuInfo?) {
        super.onCreateContextMenu(menu, v, menuInfo)
        contextMenus++
        menu.setHeaderTitle("Diagram")
        menu.add(0, 1, 0, "Copy source")
        menu.add(0, 2, 0, "Share")
    }

    private fun isNight(): Boolean =
        (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES

    private class Holder(val root: LinearLayout, val title: TextView, val diagram: MermaidView) : RecyclerView.ViewHolder(root)

    private inner class Adapter : RecyclerView.Adapter<Holder>() {
        override fun getItemCount(): Int = Samples.list.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val context = parent.context
            val pad = dp(context, 16f)
            val root = LinearLayout(context)
            root.orientation = LinearLayout.VERTICAL
            root.setPadding(pad, pad / 2, pad, pad / 2)
            root.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            val title = TextView(context)
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            title.setTextColor(if (isNight()) 0xFFE6E0E9.toInt() else 0xFF1D1B20.toInt())
            root.addView(title)
            val diagram = MermaidView(context)
            diagram.options = MermaidOptions(adaptation)
            diagram.zoom = zoom
            // The list's context menu needs a long press on the diagram, which takes the row's touches.
            if (presses == Presses.MENU) diagram.isLongClickable = true
            root.addView(diagram, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return Holder(root, title, diagram)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val sample = Samples.list[position]
            holder.title.text = sample.title
            holder.diagram.tag = rowTag(sample.id)
            holder.diagram.onTap = { lastTap = "${sample.id}: ${it.id}" }
            if (presses == Presses.HANDLERS) {
                holder.diagram.onBackgroundTap = { lastBackgroundTap = sample.id }
                holder.diagram.onLongPress = { lastLongPress = "${sample.id}: ${it.element?.id ?: "empty"}" }
            }
            // A recycled row is new content (its sample's id): the previous row's diagram, zoom and
            // pan are gone at once, even while the new one renders or if it fails.
            holder.diagram.setSource(sample.source, contentId = sample.id)
        }
    }

    private fun showLazyColumn() {
        setContent {
            val dark = isSystemInDarkTheme()
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    val state = rememberLazyListState()
                    lazyState = state
                    LazyColumn(
                        state = state,
                        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).testTag(LAZY_TAG),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(Samples.list, key = { it.id }) { sample ->
                            Column {
                                Text(sample.title, style = MaterialTheme.typography.titleMedium)
                                val viewport = rememberMermaidViewportState()
                                SideEffect { lazyViewports[sample.id] = viewport }
                                Mermaid(
                                    source = sample.source,
                                    options = MermaidOptions(adaptation),
                                    zoom = zoom,
                                    viewportState = viewport,
                                    onTap = { lastTap = "${sample.id}: ${it.id}" },
                                    onBackgroundTap = if (presses == Presses.HANDLERS) { _ -> lastBackgroundTap = sample.id } else null,
                                    onLongPress = if (presses == Presses.HANDLERS) {
                                        { lastLongPress = "${sample.id}: ${it.element?.id ?: "empty"}" }
                                    } else {
                                        null
                                    },
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag(rowTag(sample.id)),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_KIND = "kind"
        const val EXTRA_ADAPTATION = "adaptation"
        const val EXTRA_GESTURES = "gestures"
        const val EXTRA_PRESSES = "presses"
        const val EXTRA_PAN = "pan"
        const val RECYCLER_TAG = "recycler"
        const val LAZY_TAG = "lazy"

        private val GESTURES = listOf(MermaidGestures.NONE, MermaidGestures.PAN, MermaidGestures.PAN_AND_ZOOM)
        private val PANS = listOf(MermaidPan.ONE_FINGER, MermaidPan.TWO_FINGERS)

        fun rowTag(id: String): String = "row:$id"

        fun intent(
            context: Context,
            kind: Kind,
            adaptation: MermaidAdaptation = MermaidAdaptation.ADAPTIVE,
            gestures: MermaidGestures = MermaidGestures.PAN_AND_ZOOM,
            presses: Presses = Presses.NONE,
            pan: MermaidPan = MermaidPan.ONE_FINGER,
        ): Intent =
            Intent(context, ListActivity::class.java).putExtra(EXTRA_KIND, kind.name).putExtra(EXTRA_ADAPTATION, adaptation.id)
                .putExtra(EXTRA_GESTURES, gestures.id).putExtra(EXTRA_PRESSES, presses.name).putExtra(EXTRA_PAN, pan.id)

        private fun dp(context: Context, value: Float): Int =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics).toInt()
    }
}
