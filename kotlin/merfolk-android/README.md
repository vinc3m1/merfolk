# merfolk-android

The Android View layer: `MermaidView`, with `StaticLayoutTextMeasurer` and the
`android.graphics.Canvas` renderer behind it. The Compose `Mermaid()` in `merfolk-compose` draws
through the same measurer and renderer and follows every rule below. Plan of record:
`docs/design/2026-11-16-native-architecture.md`, sections 8 and 9.

## API tiers

Stable: `MermaidView`, `Mermaid()` (from a source, and `Mermaid(state)` for a diagram the host
already has), the full-screen viewers (`MermaidViewerDialog`, `MermaidViewerView`, Compose's
`MermaidViewer`), `MermaidState`, `MermaidDiagram` (with the suspend `render` and
`bitmap`, their blocking `renderBlocking` and `bitmapBlocking`, and `draw`), `MermaidElement`, `MermaidTapEvent`, `MermaidStyle`, `MermaidZoom`, `MermaidOptions`,
`MermaidViewport`, `MermaidViewportSnapshot`, `MermaidConfiguration`, `MermaidStrings`, `MermaidFailure` and the values they use.
Preview (`@MerfolkPreview`, opt in): `MermaidLayoutTarget` and Compose's `rememberMermaidState`. Internal (`@MerfolkInternal`, a compile error in apps; merfolk's own modules and
tests opt in): the measurer, the renderer, `DiagramViewport`, `DiagramFit`, the viewers' bar
(`ViewerChrome`, `ViewerGlyph`), the streaming session
and render step (`MermaidStream`, `MermaidRequest`, `MermaidRendering`), `MermaidDebug` and the
views' test counters. iOS keeps the same split with `package` access and `@_spi`.

The values a view takes and gives back that hold no Android type are in merfolk-core, package
`com.makeramen.merfolk.core`, so a later view on another platform takes the same ones:
`MermaidStyle` (with `MermaidColorScheme`, `MermaidSourceStyles`, `MermaidContrast`, `MermaidToken`, `MermaidColor`,
`MermaidFont` and the presets `MermaidStyle.AUTOMATIC`, `LIGHT` and `DARK`), `MermaidOptions` (with
`MermaidAdaptation` and `MermaidAdaptationKind`), `MermaidZoom` (with `MermaidFit`), `MermaidFailure`,
`MermaidRenderException`, `MermaidState`, `MermaidDiagram`'s data (its elements, hit testing, summary
and accessibility title), `MermaidElement` and `MermaidElementKind`, `MermaidBounds`,
`MermaidTapEvent`, `MermaidPressEvent`, `MermaidViewport`, `MermaidViewportSnapshot` and `MermaidStrings`. Their Android
parts are extensions here. `MermaidDiagrams.kt` draws and renders a diagram: `diagram.draw(canvas,
context)`, `bitmap`, `bitmapBlocking`, `MermaidDiagram.render(context, source)`, `renderBlocking`,
and what TalkBack says for it with `MermaidConfiguration.strings`, `diagram.accessibilityLabel` and
`contentDescription`. `MermaidValues.kt` has `style.isDark(configuration)`,
`options.withNow(now, timeZone)`, `bounds.toRectF()`, and a snapshot's `toBundle()` and
`MermaidViewportSnapshot.fromBundle(bundle)` for saved state; merfolk-compose adds `bounds.toRect()`.
Kotlin reads them as members once they are imported (`import com.makeramen.merfolk.android.*`). From
Java they are static methods of `MermaidDiagrams` and `MermaidValues`
(`MermaidDiagrams.bitmapBlocking(diagram, context)`,
`MermaidDiagrams.renderBlocking(MermaidDiagram.Companion, context, source)`,
`MermaidValues.isDark(style, configuration)`); the values themselves are plain classes Java builds
directly (`new MermaidToken("pie1")`, `MermaidToken.borderColor(3)`,
`new MermaidStyle().withFontSize(16.0)`). `MermaidFit` and `MermaidAdaptation` are open values, not
enums: a `when` over one keeps an `else` branch, so a later fit or adaptation breaks no host.

One geometry vocabulary, the same on iOS: an element's box is `bounds`, a `MermaidBounds` (`left`,
`top`, `width`, `height`, `right`, `bottom`) in diagram dp, and an edge's label box is
`labelBounds`. A tap gives `x`, `y` (`Double`s) and `viewBounds` in the view's own pixels. Every
scale is a `Double`, Compose's `MermaidViewportState.scale`, `minScale`, `maxScale`, `zoomTo` and
`animateZoomTo` included.

A custom font is a name: register its typeface once at app start, then name it in the style.

```kotlin
MermaidConfiguration.registerFont("Inter", ResourcesCompat.getFont(context, R.font.inter)!!)
view.style = MermaidStyle(font = MermaidFont.Named("Inter"))
```

One name stands for one typeface, which is what lets the name key the scene cache. A name never
registered draws with the system family of that name (`serif`, `sans-serif-condensed`), or the
default font when there is none. Registering another typeface for a name empties the scene cache;
register before the first view renders with it.

## Colours, contrast and fonts

What the README's "Theming" says, with the Android parts ([design](../../docs/design/2026-11-30-host-styling.md)):

- **A style for a whole Compose screen**: `CompositionLocalProvider(LocalMermaidStyle provides style)`;
  `Mermaid()` and `MermaidViewer()` take it when given no `style`. `LocalMermaidDarkTheme provides
  darkTheme` makes `MermaidColorScheme.AUTOMATIC` follow an app's own dark setting instead of
  `isSystemInDarkTheme()` (null, the default, follows the system). Views read night mode from their
  configuration, which `AppCompatDelegate.setDefaultNightMode` already sets.
- **Material 3**: merfolk-compose has no Material dependency. Copy the recipe
  [`MermaidStyle.fromMaterial3(light, dark)`](../../docs/recipes/android-material3.md) and provide
  its result once: `LocalMermaidStyle provides MermaidStyle.fromMaterial3(lightScheme, darkScheme)`.
- **Fonts**: `MermaidFont.of("Inter", typeface)` registers the typeface and names it (Java:
  `MermaidValues.of(MermaidFont.Companion, "Inter", typeface)`); in Compose,
  `rememberMermaidFont("Inter", interFontFamily)` resolves a `FontFamily` with the composition's font
  resolver and registers it, again when a downloadable font loads.
- **Increased contrast**: with `MermaidContrast.AUTOMATIC` (the default) the views follow the
  system: `UiModeManager.getContrast()` at 0.5 or more (Android 14+, Settings > Accessibility >
  Color and motion > Contrast) or high-contrast text (Android 16+), each watched with its listener
  while the view is attached. They then draw the high-contrast variants of the style's colours with
  the contrast floor: a repaint. `HIGH` always does, `STANDARD` never. `MermaidView.isHighContrast`
  and `style.isHighContrast(context)` say which; `diagram.draw` and `bitmap` take `high`.
- **Bold Text** (`Configuration.fontWeightAdjustment`, Android 12+): the measurer adds it to every
  weight, as `TextView` does, so labels are measured and drawn bold; the views lay out again when it
  changes, as for the font scale.
- **Untrusted sources**: `sourceStyles` and `minFontSize`, as the README's "Theming" says. Both change
  the layout; `contrast` and colours only repaint.
- In a debuggable app, a colour token no diagram family reads is logged once, with the tag `Merfolk`.

## Laid out for the width

By default both views lay the diagram out for their width (`MermaidView.options` and
`Mermaid(options = …)`, a `MermaidOptions` whose `adaptation` is `MermaidAdaptation.ADAPTIVE`): when it would not be readable at that width, the core's planner tightens
the spacing, wraps long labels narrower and turns a left-to-right flowchart to run down, only as far
as needed. `MermaidView` reads its content width in `onMeasure`, `Mermaid()` the width inside its
`modifier`; both plan per width class, so a small resize only rescales, and a diagram seen before
draws from the cache in the same layout pass. `MermaidAdaptation.AS_AUTHORED` lays it out as the
source asks; `MermaidDiagram.adaptations` says what changed. The rules are in
[docs/design/2026-11-21-phone-fit-planner-tier-1.md](../../docs/design/2026-11-21-phone-fit-planner-tier-1.md).
Pan and zoom below apply to whatever layout results.

A Gantt chart on a phone keeps its task names in a column at the left and its time axis at the top
while the timeline, wider than the view, pans sideways (`MermaidAdaptationKind.PINNED_COLUMN`); both
views draw the pinned column and axis again over the chart as it pans, in the view or in a scrolling
parent. merfolk never
reads the clock: a Gantt chart's today line shows only when the host passes the time
(`MermaidOptions(now = System.currentTimeMillis())` for `MermaidView.options` or `Mermaid(options = …)`),
read in the options' time zone (`timeZoneId`, an IANA id such as `Europe/Berlin`; by default the
device's zone when the view renders; `options.withNow(now, timeZone)` takes a `java.util.TimeZone`),
and moves when the host passes a new one. Design: [docs/design/2026-11-22-gantt-charts.md](../../docs/design/2026-11-22-gantt-charts.md).

## Long lists

A list opened on many diagrams lays out only the rows that fit: a new diagram's placeholder has a
height from its first frame, guessed from the source's text before it is parsed (its type and number
of statements, a bounded read of at most 8,192 characters, about 5 µs for a chat-sized diagram), then
the parse's estimate, then the diagram. Two settings help further
([design](../../docs/design/2026-11-30-list-defaults.md)):

**One TalkBack stop per diagram.** `view.accessibility = MermaidAccessibility.SUMMARY` (Compose
`Mermaid(accessibility = MermaidAccessibility.SUMMARY)`) makes the diagram one stop, read as its
summary, with the click "Open" (`onBackgroundTap`, which can open `MermaidViewerDialog` or
`MermaidViewer`, where the elements are), the long click, the zoom and the scroll actions, and no
element nodes. An element's `onTap` is then out of TalkBack's reach. The default, `ELEMENTS`, keeps
every element a stop of its own.

**Prefetch.** `MermaidPrefetch.start(context, source, widthDp, style, zoom, options)` lays out a
diagram that is about to scroll into view, into the views' caches, under the key a view with the same
settings `widthDp` wide (its content width) uses, so the row shows it on its first frame with no
render. Prefetches run one at a time on a thread of their own at background priority, never on a
thread a view's render would use, and `cancel()` stops one. Give it the settings the rows' views have:

```kotlin
// RecyclerView: from a scroll listener, a few rows ahead.
val prefetched = HashSet<String>()                      // message ids
recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
    override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
        val last = (rv.layoutManager as LinearLayoutManager).findLastVisibleItemPosition()
        for (m in messages.subList(minOf(last + 1, messages.size), minOf(last + 5, messages.size))) {
            val source = m.diagram ?: continue
            if (prefetched.add(m.id)) MermaidPrefetch.start(rv.context, source, rowWidthDp, rowStyle, rowZoom)
        }
    }
})

// LazyColumn: it composes (and so renders) the items it prefetches itself; further ahead, from its state.
LaunchedEffect(listState) {
    snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
        for (m in messages.drop(last + 1).take(4)) m.diagram?.let { MermaidPrefetch.start(context, it, rowWidthDp, rowStyle, rowZoom) }
    }
}
```

A width anywhere in the row's width class matches (`MermaidLayoutTarget.widthClassName`, such as
`w360`). The scene cache keeps 64 diagrams, least recently used out first, so prefetch what is about
to show, not a whole history; a fresh history can prefetch its last screenful when it loads.

**Work budget.** Each render is bounded by `MermaidConfiguration.workBudget`, 1,000,000 work units
by default (`Control.DEFAULT_WORK_BUDGET`): about 6 to 8 seconds of work on an A53-class phone at
API 24, and at least twenty times what the largest Mermaid-harvested or chat-sized diagram uses. A render over it fails with `MF3004`, the same diagrams on every device and as
`Merfolk.validate` says, and is remembered, so the row does not spend it again; a slow device only
shows that it is still drawing. Raise it for larger diagrams on faster devices, or set `null` for no
limit (the 30-second backstop, `MF3014`, still stops a render).

## Compiled ahead of time

merfolk-android's AAR carries a Baseline Profile (`baseline-prof.txt`) that names all of merfolk's
code: merfolk-core's (a plain JVM jar, which cannot carry a profile of its own), the views' and
merfolk-compose's. The app's build merges it into the app's own profile with nothing to set up, and
ART compiles merfolk ahead of time, so the first diagram after the app is installed is not parsed and
laid out by the interpreter. Measured on emulators with an app built with R8, the first render (parse,
text measurement, layout and scene) of a 25-node flowchart in a fresh process takes about 8 ms instead
of 21 on Android 16 and 11 instead of 53 on Android 7; a 55-node one 13 instead of 69, and 20 instead
of 208. The cost is merfolk's compiled code in the app's odex on the phone: about 4 MB on Android 16
and 8 MB on Android 7. When it is compiled:

- **Installed from Google Play on Android 9 (API 28) or newer**: at install.
- **Otherwise** (another store, a sideloaded APK, and Android 7 to 8.1 from Play too): the
  `androidx.profileinstaller` library in the app writes the profile a few seconds after the app's
  first launch, and the phone compiles it at its next background dexopt, when it is idle and charging,
  usually overnight. Until then merfolk runs as it would without a profile. merfolk-android brings
  `profileinstaller` 1.4.1 at runtime only (Maven's `runtime` scope, as Compose and
  `androidx.activity` declare theirs: never on the app's compile classpath), so an app adds nothing
  of its own. Android 14 and newer need 1.4.0 or newer; the 1.3.0 that `androidx.core` brings
  writes nothing there. It adds an `androidx.startup` initializer that writes the profile once, a
  few seconds after the first launch, and about 400 bytes to an APK built with R8. An app that does
  not want it can leave it out:
  `implementation("com.makeramen:merfolk-android:0.1.0") { exclude(group = "androidx.profileinstaller") }`.
  Then only a Play install on Android 9 or newer compiles merfolk ahead of time, unless another
  library brings the installer (Compose and `androidx.activity` do).

How it is checked: [docs/testing.md](../../docs/testing.md), "Baseline Profile".

## In a list of the other toolkit

Either view works in the other toolkit's list. Both setups below are what the demo's tests run
(`AndroidViewInLazyColumnTest`, `ComposeViewInRecyclerViewTest`): rows as tall as their diagrams,
also when a diagram arrives while its row is off screen; a streamed diagram growing its row; a reused
row never showing another message's diagram; and drags, pinches and zoomed pans shared with the
list as in a list of the view's own toolkit.

**`MermaidView` in a Compose `LazyColumn`**, through `AndroidView`. Make the view in `factory`, bind
the message in `update` with its id as the content id, and clear it in `onReset`. With `onReset`
the list reuses a view for the next item (without it, every item makes a new one); `clear()` drops
the last message's diagram, zoom and render before `update` binds the next.

```kotlin
LazyColumn {
    items(messages, key = { it.id }) { message ->
        AndroidView(
            factory = { context -> MermaidView(context) },
            modifier = Modifier.fillMaxWidth(),
            onReset = { view -> view.clear() },
            update = { view -> view.setSource(message.text, message.done, contentId = message.id) },
        )
    }
}
```

A diagram can arrive while the list has measured its item ahead of time and not placed it yet (a
prefetch). The AndroidView's layout is then pending, and a plain `requestLayout()` stops there,
while Compose measures an AndroidView again only when a request reaches its own container; so
`MermaidView` sends the request on past it, and the item is placed at the diagram's height.

**`Mermaid()` in a `RecyclerView`**, with `ComposeView` rows. Set the composition strategy in
`onCreateViewHolder` (this one is Compose's default; it keeps a row's composition while the list
keeps the row, pooled ones included), and the content in `onBindViewHolder` with the message's id
as the content id. For a streamed message, `notifyItemChanged(position, payload)`: with a payload
the list binds the same row again in place, without the change animation's cross-fade.

```kotlin
override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
    val row = ComposeView(parent.context)
    row.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
    row.layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    return Holder(row)
}

override fun onBindViewHolder(holder: Holder, position: Int) {
    val message = messages[position]
    holder.row.setContent {
        Mermaid(message.text, Modifier.fillMaxWidth(), isComplete = message.done, contentId = message.id)
    }
}
```

A View list takes a drag as soon as it passes the touch slop, before Compose sees that move, and
Compose holds its View parents back only once it has used a move. So `Mermaid()` holds them back
itself while the diagram can pan, as `MermaidView` does (Gestures, below): a zoomed diagram pans to
its edge, then the list scrolls.

## Taps, long presses and the row around the view

A tap on an element goes to `onTap`; a tap that hits no element (empty space, or farther than
`tapTolerance` from every element) goes to `onBackgroundTap`; a long press, on an element or not, to
`onLongPress`. Both new ones give a `MermaidPressEvent`: the `diagram` on screen, the `element`
pressed (always null for a tap on empty space), and `x`, `y` and `viewBounds` in the view's pixels.
They are what a host builds "tap to open full screen" and a copy or share menu from.

```kotlin
// Compose: tap the diagram to open it full screen (MermaidViewer, "Full screen" below); hold it for
// a menu (a DropdownMenu of your own: Copy source, Share).
var open by remember { mutableStateOf<MermaidDiagram?>(null) }
var menu by remember { mutableStateOf(false) }
Mermaid(message.text, contentId = message.id, onBackgroundTap = { open = it.diagram }, onLongPress = { menu = true })

// Views: the same, with a menu anchored to the view. openViewer shows a MermaidViewerDialog
// ("Full screen" below), at the row's zoom.
view.onBackgroundTap = { event -> openViewer(event.diagram, view.viewportSnapshot) }
view.onLongPress = {
    val menu = PopupMenu(view.context, view)
    menu.menu.add("Copy source").setOnMenuItemClickListener {
        clipboard.setPrimaryClip(ClipData.newPlainText("Mermaid", message.text))
        true
    }
    menu.menu.add("Share").setOnMenuItemClickListener {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message.text)
        view.context.startActivity(Intent.createChooser(send, null))
        true
    }
    menu.show()
}
```

The rules, the same on every view:

- A tap on empty space waits for the double-tap timeout exactly when `onTap` does: with
  `PAN_AND_ZOOM` and `doubleTap` it waits, so a double tap can zoom; otherwise it fires on release.
- A long press is the platform's long-press timeout with one finger that has not passed the touch
  slop. Once it fires, the rest of that touch is neither a tap nor a pan, and the list around the
  view does not scroll.
- Long presses are detected only while something listens: `onLongPress`, or on the View a
  long-clickable view (a long-click listener or a context menu makes it so). With nothing listening
  a long hold is a tap, as on any view.
- Neither fires on a placeholder, or an error with no diagram; the View then handles touches as a
  plain `View`, and a touch that begins there stays the plain `View`'s to its end, even when the
  diagram lands under the finger: the platform sees the finger lift or the touch cancelled, so a
  long-clickable row's long press does not fire once the list takes the drag.

**The View's listeners.** `MermaidView` calls `performClick()` after every tap on the diagram, on an
element or not, so `setOnClickListener` hears every tap (before, it heard only taps on an element).
After `onLongPress` it calls `performLongClick(x, y)`: the long-click listener, or else a context menu
registered on the view or a parent. So `registerForContextMenu(recyclerView)` works for a row whose
diagram listens for long presses (`view.isLongClickable = true`, or an `onLongPress`). The long-press
haptic comes from the long-click listener's handling, else from the view's own when `onLongPress` is
set.

**A row's listeners.** The view takes the touch from its first finger down, to hold the list back while
the diagram may pan, as any clickable child (a `Button`) does. So the row's own click and long-click
listeners do not hear touches on the diagram; forward them:

```kotlin
view.onBackgroundTap = { row.performClick() }
view.onLongPress = { row.performLongClick() }
```

In Compose an outer `Modifier.clickable` does not fire on the diagram either (its tap detector consumes
the release): pass the same action as `onBackgroundTap`.

## Full screen

`MermaidViewerDialog` shows a diagram full screen: the row's, from the press event, as it was drawn, with no new render, as large as fits up to twice its size (`MermaidZoom.VIEWER`). A bar inside the system bars and the cutout has a close button on the leading side and, on the trailing side, copy source (when you pass the source; `viewer.showsCopySource` turns it off) and share (when you set `viewer.onShare`). The bar and the space around the diagram take the diagram's `background` colour and the glyphs its `lineColor`, for the style's scheme; the buttons are 48 dp, read as buttons by TalkBack, labelled with `MermaidStrings.close`, `copySource` and `share`. It is a framework `Dialog` that fills the window edge to edge, so it needs no AppCompat or fragment library. Its close button calls `dismiss()` and back calls `cancel()`, so the dismiss listener is the one place to hand the viewer's zoom back to the row, however it closed:

```kotlin
row.onBackgroundTap = { event ->
    val dialog = MermaidViewerDialog(context, event.diagram, message.text)
    dialog.viewer.style = row.style
    dialog.viewer.onShare = { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message.text), null)) }
    row.viewportSnapshot?.let(dialog::restoreViewport)
    dialog.setOnDismissListener {
        if (row.contentId != message.id) return@setOnDismissListener  // a recycled row shows another message now
        dialog.viewportSnapshot?.let(row::restoreViewport) ?: row.resetZoom()
    }
    dialog.show()
}
```

A viewer back at its fit hands nothing back (`viewportSnapshot` is null), and the row resets. With `asAuthored` (`MermaidViewerDialog(context, diagram, source, asAuthored = true)`) the viewer renders the source again laid out as authored, through `MermaidDiagram.render` and its caches, and swaps it in when it is ready; until then, and if that fails, it keeps the given diagram. A style with another font, font size, source styles or minimum font size lays it out again, with the last layout as authored on screen, and given to `onShare`, until the new one is ready; if that fails, the given diagram shows. So does a new system text size (`Configuration.fontScale`), Bold Text, density or locale, in an activity that handles the change itself (`MermaidViewerView.onConfigurationChanged`; Compose's `MermaidViewer` reads them from `LocalConfiguration`), as Dynamic Type does on iOS (until 2026-12-01 the Android viewers kept the old layout). Its layout differs from the row's, so it then starts at its fit and hands nothing back, after a failure too.

**Rotation.** A framework dialog does not survive its activity being recreated: dismiss it in `onDestroy`, or let the activity handle the change. For a viewer that does survive, put a `MermaidViewerView` (the dialog's content, public) in a `DialogFragment` of your own and keep the message and the zoom in its arguments and saved state:

```kotlin
class DiagramViewerFragment : DialogFragment() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NO_FRAME, android.R.style.Theme_DeviceDefault_NoActionBar)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val viewer = MermaidViewerView(requireContext())
        viewer.mermaidView.id = R.id.diagram_viewer  // an id of yours, so the diagram's view saves its zoom across the rotation
        viewer.onClose = { dismiss() }
        val source = requireArguments().getString("source")!!
        lifecycleScope.launch {
            // The row's diagram comes back from the views' caches; laid out as it was, at the row's width.
            val diagram = MermaidDiagram.render(requireContext(), source, widthDp = requireArguments().getDouble("widthDp"))
            viewer.setDiagram(diagram, source)
            if (savedInstanceState == null) MermaidViewportSnapshot.fromBundle(requireArguments().getBundle("zoom"))?.let(viewer::restoreViewport)
        }
        return viewer
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.let { WindowCompat.setDecorFitsSystemWindows(it, false) }
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        // Hand the zoom back, through the fragment result API, to the screen that owns the row.
        val viewer = view as? MermaidViewerView ?: return
        setFragmentResult("diagram_viewer", bundleOf("zoom" to viewer.viewportSnapshot?.toBundle()))
    }
}
```

`MermaidViewerView` also goes in a screen of your own (an activity, a navigation destination): it pads its bar and diagram by the window's insets, so it can be laid out edge to edge. `viewer.mermaidView` is the diagram's view, for what the viewer does not wrap (`onLongPress`, `onViewportChange`). In Compose, `MermaidViewer` is the same viewer, in a `Dialog` of yours (the main README's "Full screen").

## Pan and zoom

Decided 2026-11-21. Written for both Android views, and as the spec for the iOS views
(`MermaidUIView`, SwiftUI `MermaidView`), which behave the same. The iOS names, how iOS builds these
rules and the few places it differs on purpose are in
[docs/design/2026-11-21-pan-and-zoom.md](../../docs/design/2026-11-21-pan-and-zoom.md). The maths is in
`DiagramViewport` and `DiagramFit` (plain Kotlin, unit-tested in `DiagramViewportTest`).

**Zoom and pan are a view transform.** They never re-measure the text, re-lay out the diagram or
rebuild the scene, and the view keeps its size while the user zooms. Tests check this with
`MermaidDebug.sceneBuilds`, the view's render count and its height.

### Options: `MermaidZoom`

| Option | Default | Meaning |
|---|---|---|
| `fit` | `READABLE` | The initial fit. `WIDTH`: scaled down to fit the width (and a bounded height), never up past 1x. `READABLE`: the same, but never below `minTextSize`. `CONTAIN`: as large as fits both ways, up to 2x (`MermaidZoom.CONTAIN_MAX_SCALE`) and `maxScale`, with the view taking the width and height it is offered: for a diagram on a screen of its own. |
| `minTextSize` | 11 sp | The smallest body text (`MermaidStyle.fontSize`) the readable fit allows. 11 sp is Material's smallest type size. |
| `gestures` | `PAN_AND_ZOOM` | Which touches move the diagram (`MermaidGestures`). `PAN_AND_ZOOM`: drag, fling, pinch, double tap and the zoom actions. `PAN`: drag and fling pan a diagram larger than the view, with no pinch, no double-tap zoom and no zoom actions, so the scale stays at the initial fit. `NONE`: no touch moves the diagram, and every drag goes to the scrolling parent. |
| `pan` | `ONE_FINGER` | How many fingers pan (`MermaidPan`). `ONE_FINGER`: the drag rules below. `TWO_FINGERS`: every one-finger drag goes to the scrolling parent, whatever its direction, and two fingers pan (and pinch, with `PAN_AND_ZOOM`); see "Two fingers" below. Ignored with `NONE`. |
| `doubleTap` | true | With `PAN_AND_ZOOM`: a double tap zooms (and, on the View, a double tap and drag), so a single tap waits for the double-tap timeout. False, or any other `gestures`: no double-tap zoom, and taps fire at once. |
| `maxScale` | 4 | The most a pinch, a double tap or `zoomTo` enlarges, relative to the natural size (1 = one diagram point per dp). |

`MermaidZoom.INLINE` is the default, `MermaidZoom()`, for list rows. `MermaidZoom.FIXED` is fit width with no gestures and no double tap, for a picture: the list always scrolls. `MermaidZoom.VIEWER` is the contain fit with pan and zoom, for a full-screen viewer. All three pan with one finger. Change one field with the `with…` functions: `MermaidZoom.INLINE.withGestures(MermaidGestures.PAN)`, `MermaidZoom.INLINE.withPan(MermaidPan.TWO_FINGERS)`.

Whatever the gestures, taps and screen-reader activation work, and screen-reader scrolling and focus pan a diagram larger than the view, so no part of it is out of a screen reader's reach. With `PAN`, a wide diagram in a list row still pans sideways while the row never zooms: the choice for a row that should not zoom but must not cut a wide chart off.

Why readable by default: fitting the width shrinks a wide left-to-right chart to about 6 sp on a
phone, too small to read. With the readable fit the view is never wider than its parent offers;
the diagram pans sideways inside it, and the view grows taller instead of shrinking the text. In a
list that only makes the row taller, so it composes with `RecyclerView` and `LazyColumn` without a
scroll fight. A diagram that fits at its natural size looks exactly as before.

### Levels

All zooms are relative to the natural size. With `w`, `h` the view's content box and `W`, `H` the
diagram's natural size in pixels:

- **fit** = min(1, w / W, h / H): the whole diagram.
- **readable** = max(fit, min(1, `minTextSize` / `fontSize`)).
- **contain** = max(fit, min(w / W, h / H, 2, `maxScale`)), where an axis with no bound (a
  `wrap_content` height in a scrolling parent) does not limit it; with neither bounded, 1.
- **base** (the initial zoom) = readable for `Readable`, fit for `Width`, contain for `Contain`.
- Pinch stays within [min(fit, base), max(`maxScale`, base)]. Unless the gestures are
  `PAN_AND_ZOOM`, both bounds are base.

**Sizing** (`wrap_content` height, or Compose with no height constraint): width = min(offered
width, W); height = H × max(width / W, `initialFloor`), rounded up, where `initialFloor` is readable
for `Readable` and 0 for `Width`. So the view's height follows the base zoom, and nothing overflows
vertically at the base zoom. `Contain` takes the offered width and height on each axis that is
bounded (`match_parent`, or `wrap_content` in a parent that bounds it), and on an unbounded one (a
scrolling parent) the diagram's size there × contain, rounded up.

**Placement.** On an axis where the scaled diagram fits, it is centred. On an axis where it
overflows, the pan is clamped so no empty space shows past an edge. The initial pan centres the
viewport on the centre of the first node in reading order (the first element if there is no node;
subgraphs are passed over, since one can span the whole diagram), clamped, so a chart opens where it
starts: a left-to-right chart at its left edge, a right-to-left one at its right edge, a wide
top-down tree at its root.

**A given diagram.** `MermaidView.setDiagram(diagram, contentId)` and Compose's
`Mermaid(MermaidState.Ready(diagram))` show a diagram the host already has (a row's, for a viewer;
a headless `MermaidDiagram.render`'s) on the frame it is given, with no parse, no render and no
placeholder. It is drawn as it was laid out: the style's colour scheme, colours and background
apply, its font and font size, the view's width and the adaptation do not, since they would need a
new layout (pass the style it was rendered with: the readable fit reads its font size). Its text is
drawn from the diagram's own text layouts, so a second view draws exactly what the first one did.
On the View, `source` is then "" and `isComplete` true, a later `setSource` or `clear()` replaces it,
and a render still in flight for an older source never does.

**Keeping the transform.** Until the first gesture, any change (a streamed diagram that grows, a new
view size, rotation) re-places the initial fit. After a gesture, the zoom and pan are kept, clamped
to the new bounds. New content resets to the initial fit: a new content id, or with none a source
that does not start with the previous source (a recycled list row, a different chart); streaming
text that only grows does not, and with an id neither does an edit in the middle. A given diagram
(`MermaidView.setDiagram`, Compose's `Mermaid(state)`, the full-screen viewers) of the same stream as
the given diagram shown keeps the zoom on every view, as a source that grows does: the diagrams one
source's stream gives as it grows (another view's `diagram`, `rememberMermaidState`'s) are one
content. A given diagram of another stream is new content: any other diagram, and each headless
`MermaidDiagram.render`'s, which is a stream of its own; so, on the View, is a new content id
(decided 2026-12-01: until then the View took any other diagram object for new content). A given diagram after a source, and a
source after a given diagram, are new content on every view, also for a Compose or SwiftUI state
handed from one to the other. A failed render that keeps the last good
diagram keeps the transform too.

### Zoom from code

Decided 2026-11-21. All four views read and set the transform from code, never with a re-layout:

| | Android View | Compose | UIKit | SwiftUI |
|---|---|---|---|---|
| Holder | the view | `rememberMermaidViewportState()`, passed as `Mermaid(viewportState = …)` | the view | `MermaidViewportState` (`ObservableObject`), passed as `MermaidView(source, viewport: …)` |
| Reset | `resetZoom(animated)` | `resetZoom()` | `resetZoom(animated:)` | `resetZoom(animated:)` |
| Zoom | `zoomTo(scale, animated)` | `zoomTo(scale)`, `animateZoomTo(scale)` | `zoom(to:animated:)` | `zoom(to:animated:)` |
| Read | `scale`, `viewport`, `isTransformed`, `onViewportChange` | `scale`, `offset`, `minScale`, `maxScale`, `isTransformed` | `scale`, `viewport`, `isTransformed`, `onViewportChange` | `viewport`, `scale`, `isTransformed` (published) |
| Hand over | `viewportSnapshot`, `restoreViewport(snapshot)` | `snapshot`, `MermaidViewportState(restoring = …)`, `restore(snapshot)` | `viewportSnapshot`, `restoreViewport(_:)` | `snapshot`, `init(restoring:)`, `restore(_:)` |
| Keep across recreation | saved state (`onSaveInstanceState`; the view needs an id), or a snapshot's `toBundle()` | saved by `rememberSaveable`, also with no holder passed, or a snapshot's `toBundle()` | a snapshot (`Codable`) | a snapshot (`Codable`, for `@SceneStorage`) |

- **Scale** is relative to the natural size (1 = one diagram point per dp or pt), the same number
  as the pinch range. A zoom from code goes about the centre of the view and is clamped to the
  pinch range, [min(fit, base), max(`maxScale`, base)]; unless the gestures are `PAN_AND_ZOOM` the
  range is just the base zoom, so it does nothing. `resetZoom` always returns to the initial fit,
  and drops a zoom or a restore waiting for the diagram (below), on all four views (the View kept a
  waiting restore until 2026-12-01).
- **A call stops a fling.** A restore (`restoreViewport`, `restore`), a zoom (`zoomTo`,
  `animateZoomTo`, `zoom(to:)`) and `resetZoom` stop a fling where it is on every view, also a call
  that changes nothing (a zoom with `PAN`, a restore with `NONE`), so the call's outcome is where
  the diagram rests (decided 2026-12-01: until then a zoom on the View with `PAN` let the fling run
  on, and Compose let it run on over every call).
- **Before the diagram is laid out**, a zoom and a restore wait and are applied, without
  animation, once it is, with the outcome the same calls give on a laid-out view (decided
  2026-11-30): a restore replaces whatever waits, as it sets the scale and the centre both; a zoom
  replaces a waiting zoom; and a zoom after a waiting restore goes on it as on screen: the restore
  is placed first, its centre clamped to the view's edges at the restore's own scale, then the zoom
  goes about the centre of the view. Where no edge clamps the restore, that is the restored centre
  at the new zoom; where one does, it is the clamped centre, clamped again at the new zoom, not the
  restored centre clamped only at the new zoom (decided 2026-12-01: the outcome on a laid-out view
  is the rule; until then a waiting restore took the zoom's scale and kept its own centre). So
  `restoring = saved` and then a zoom from a `LaunchedEffect` (or `.onAppear`) show the saved
  centre at the new zoom, attached or not. All four views keep it by
  this one rule (Compose's state, the View's `Deferred`, iOS's `DeferredViewport`), and so do Compose's and
  SwiftUI's states with no view attached; a SwiftUI view that goes before its diagram came hands
  what waits in it to the next view of the same content. New content drops what is waiting (a
  source that does not continue the last, a given diagram of another stream), except a fresh view's first
  content: so set a viewer's diagram, then restore. What a Compose or SwiftUI state is asked while
  no view shows it (no `Mermaid()` composed with it, no SwiftUI view attached) is for whatever
  content comes next; Compose dropped it too until 2026-12-01. So is a call made in the same
  handler or action as new content (`source = b` and `restore(saved[b])`), which a Compose state
  takes at the composition that shows the new source and a SwiftUI state gives the view again at
  the update that sets it (or the view that update makes for it, as `.id(source)` does), as the View takes `setSource` and then `restoreViewport` (decided
  2026-12-01: until then the call went to the old content and the new one reset it). A new source
  not in the caches, or a given placeholder, shows a placeholder first: what is asked with it or
  while it shows is for the diagram that comes (in Compose the placeholder took it until 2026-12-01,
  and the diagram came at its fit). A call that
  composition, or the SwiftUI view's next update (which each call brings), has seen stays with its content. So does a call
  on a SwiftUI state whose view is out of a window, which SwiftUI updates only once it is back. A NaN zoom does nothing (an infinite one
  clamps to the largest).
- **What is saved** is the zoom and the diagram point at the centre of the view, nothing at the
  initial fit. Restoring puts that point back in the middle, clamped to the new view's edges and
  zoom range, so a rotated screen shows the same part of the diagram. Until the next gesture or
  call, every change of size or diagram puts the restored transform back (as the initial fit is put
  back before the first gesture): the view can still change size after the first layout. On
  `MermaidView`, `MermaidUIView` and SwiftUI's view a zoom from code is applied again the same way,
  and only a gesture or a reset ends either (a TalkBack or VoiceOver zoom, scroll or focus move is a
  gesture): a restore at its centre and then a zoom asked after it about the centre of the view
  (above), and a zoom alone from the initial fit at the new size, about the centre of the view. So a zoom asked while a list row
  still shows its diagram at the placeholder's height, or right after `setDiagram` on a view sized
  for another diagram, ends where the same zoom asked at the row's own height does (decided
  2026-12-01: until then the zoom kept the first size's zoom and pan, clamped, off-centre). A restore
  that lands on the initial fit leaves the view untransformed. With `PAN` the restored scale is
  clamped to the base zoom and the centre is put back; with `NONE`, where no touch moves the
  diagram, a restore is dropped. A zoom waiting for the first layout is saved (and read back from
  the snapshot) only as the scale of a restore waiting with it, at the restore's centre (the edges
  that would clamp that centre are not known before the layout): alone it has no centre. A saved
  scale that is not above 0, or a centre that
  is not finite (a corrupt Bundle, a hand-built or decoded snapshot), is dropped.
- **`isTransformed`** is true once a gesture or a call moved the diagram, until `resetZoom`, a new
  source, a new `fit`, or narrower `gestures` (`PAN_AND_ZOOM` to `PAN` or `NONE`, `PAN` to `NONE`):
  all four return to the initial fit, on Android and iOS alike. Wider gestures and a new
  `doubleTap` keep the transform.
- **Defaults.** With no holder passed, Compose keeps its own from `rememberMermaidViewportState()`,
  so the zoom survives rotation (decided 2026-11-22), and SwiftUI keeps its own (SwiftUI keeps a
  view across rotation; nothing is saved for a relaunch). Two changes
  made the views agree: Compose keeps the zoom when a failed render shows the last good diagram
  (it used to reset), and on Android a new `fit` returns to the initial fit (it used to keep the
  zoom, clamped).
- **When it is reported.** Compose's state is snapshot state, updated on every frame of a gesture
  (read it in a lambda or `derivedStateOf` to recompose less). SwiftUI's state is published when
  the diagram settles (as `onMermaidViewportChange`), never during a gesture, so a host view that
  shows it is not redrawn on every frame; it is nil while no diagram is on screen. The View's and
  UIKit's `onViewportChange` and the SwiftUI state report new content's first settle even where it
  rests as the last content did, so a reused row's new message, or a state newly given the view,
  hears of it.
- **Moving the holder.** A hoisted Compose state outlives its `Mermaid()`: a row that leaves a
  `LazyColumn` and comes back keeps its zoom, and so does a rotation while no `Mermaid()` shows
  the state (its zoom waits as a restore, and is saved as one). The SwiftUI state does the same for
  a view SwiftUI makes again. Either way, a source that does not continue the old one drops it.
  One holder belongs to one view at a time.
- **Handing the zoom over** (since 2026-11-30, closing the gap the surfaces had until then). A
  `MermaidViewportSnapshot` is the zoom and the diagram point at the centre of the view, the same
  two values on all four views: read it from one view and restore it on another, as a row hands its
  zoom to a full-screen viewer and takes the viewer's back when it closes, or a `ViewModel` keeps one
  per message in a plain map. It is not `Parcelable` (merfolk-core is plain JVM):
  `snapshot.toBundle()` and `MermaidViewportSnapshot.fromBundle(bundle)` put one in saved state, the
  latter null when the bundle holds none or an invalid one. `snapshot` is null at the initial fit;
  Compose's is not snapshot state, so read it when it is needed. A restore follows the rules of
  "What is saved" above (clamped; with `PAN` the centre only; dropped with `NONE`).
  `MermaidView`'s own saved instance state and Compose's `Saver` keep what they saved before.

### Gestures

`gestures` says which of these run: all of them with `PAN_AND_ZOOM`; drag and fling with `PAN`
(a second finger is no pinch: the first goes on with its drag); none with `NONE`, where the View
never holds the list back and its drags all go to the parent. The double tap (and quick scale) runs
only with `PAN_AND_ZOOM` and `doubleTap`. `pan` says whether one finger drags and flings (below) or
only two fingers pan ("Two fingers").

- **Drag** (one finger). Ownership is decided once the finger passes the touch slop and kept to the
  end of the gesture:
  - Mostly sideways, and the diagram overflows horizontally: the view pans. At the ends it shows
    the platform's overscroll (glow, or stretch on Android 12 and later).
  - Mostly up or down, and the zoomed diagram can move that way: the view pans until its edge, then
    hands the rest of the drag to the scrolling parent (View: it stops disallowing the parent's
    intercept; Compose: nested scrolling passes the unconsumed delta to the `LazyColumn`).
  - Anything else, including every vertical drag at the base zoom: the parent list scrolls.
  - A list intercepts once a drag passes the same touch slop, so while the diagram can pan at all
    the View asks its parent not to intercept on touch down, and lets go as soon as the drag turns
    out to be the parent's (the list then starts one move later). Compose does the same with the
    View parents of its composition (a `ComposeView` row of a `RecyclerView`, a `ViewPager`), also
    at a vertical drag's edge; since Compose holds them back again after each move it uses, the
    release is posted to run after that move. In a `LazyColumn` there is no View parent to hold.
- **Fling** after a drag the view owned, within the pan bounds; an edge hit absorbs into the edge effect.
  A finger down, new content and a reset, zoom or restore from code stop it where it is, so new
  content starts at its initial fit and a restore stays where it was put (in Compose the fling went
  on over them until 2026-12-01).
- **Pinch** (two fingers): zooms about the point between the fingers, and pans as they move together.
  Zooming starts with the first move, however close the fingers are (the View measures the span
  itself rather than waiting for `ScaleGestureDetector`'s ~27 mm minimum). Once a second finger is
  down, the gesture is a pinch to its end: there is no drag to decide, so the parent never takes it,
  and the finger left after it keeps panning.
- **Two fingers** (`pan = TWO_FINGERS`): the diagram never takes a one-finger drag, whatever its
  direction and zoom, and never holds the list back on touch down; `canScrollHorizontally` and
  `canScrollVertically` are false, so a `SwipeRefreshLayout` or `ViewPager2` around it takes
  one-finger drags too. A second finger down holds the list back and starts a two-finger move: it
  pans as the point between the fingers moves, and pinches too with `PAN_AND_ZOOM` (with `PAN` it
  only pans). On the View the finger left after it keeps panning; in Compose it does nothing. Taps,
  double taps, long presses and screen-reader scrolling are as with one finger.
  - **When the second finger lands late.** A list takes a drag once its first finger passes the touch
    slop (8 dp, about 1.3 mm). Fingers that land together, or a first finger that waits for the
    second, pan the diagram however far apart in time they land. A first finger already moving
    when it lands passes the slop in about 30 ms at a moderate pace (45 mm/s); measured on an API 36
    emulator with a 300 px drag over 400 ms (demo `ListScrollTest`, `MermaidComposeZoomTest`), the
    second finger landing 0, 50 and 100 ms later:

    | First finger | Second finger | `RecyclerView` of `MermaidView` | `LazyColumn` of `Mermaid()` |
    |---|---|---|---|
    | still until the second lands | 0, 50 or 100 ms later | the diagram pans, the list stays | the diagram pans, the list stays |
    | moving up | with it (0 ms) | the diagram pans, the list stays | the diagram pans, the list stays |
    | moving up | 50 or 100 ms later | the list scrolls to the end of the touch (313 and 351 px); the diagram does not move | the list scrolls 13 and 50 px, then stops with no fling, and the diagram pans the rest |
    | moving sideways | 0, 50 or 100 ms later | the diagram pans (a vertical list never takes a sideways drag) | the diagram pans |

    So what a user feels: in a `RecyclerView`, putting a finger down and scrolling, then
    adding a second, keeps scrolling the list, and a two-finger pan starts with both fingers down; in
    a `LazyColumn` a second finger stops the list and pans the diagram. A `ComposeView` row of a
    `RecyclerView` behaves as the `RecyclerView` does.
- **Double tap**: zooms about the tapped point to the first of fit, readable and 2 × readable (at
  most `maxScale`) that is at least 1.2 × the current zoom, or else back to fit. So it steps fit,
  readable, zoomed, and from any pinched-in zoom it returns to the whole diagram. With `Contain`,
  contain is a stop too and zoomed is 2 × the larger of readable and contain, so a small diagram's
  double tap zooms in from where it rests. Animated over 250 ms. A double tap and drag (quick scale) zooms continuously, on the View.
  With `doubleTap` false the View's gesture detector has no double-tap listener and its scale
  detector's quick scale is off, so neither waits for a second tap.
- **Tap**: hit-tested in diagram coordinates under the current transform. The tolerance
  (`tapTolerance`, 12 dp) is on screen, so it is divided by the zoom. With double-tap zoom on
  (`PAN_AND_ZOOM` and `doubleTap`), a tap fires once the double-tap timeout (300 ms) has passed;
  otherwise at once, on release. A tap that hits no element is a tap on empty space
  (`onBackgroundTap`). A finger that stops a fling is not a tap, nor is one that moved past the
  touch slop, whoever took the drag (Compose's own `detectTapGestures` would take a swipe that
  nothing consumed for a tap, so `Mermaid()` uses a tap detector of its own), nor a touch that had
  a second finger, however still: it is a pinch to its end (Compose took one for a tap until
  2026-12-01). A second press within the double-tap timeout that gets a second finger is a pinch
  too, and the tap waiting for it goes with it, unheard (Compose fired that tap until 2026-12-01).
- **Long press**, only while something listens (`onLongPress`; on the View also a long-clickable
  view): one finger still inside the touch slop at the platform's long-press timeout, not the second
  press of a double tap and with no second finger. A press is the second of a double tap only while a
  tap waits for it: one right after a double tap, a cancelled touch or a pinch is a first press, and
  can be a long press (in Compose it was neither until 2026-12-01). The View has `GestureDetector` report it and then
  ends the gesture as for new content (below), holding the parent back; Compose uses a detector of its
  own (`detectTapGestures`' long press ignores the slop and a second finger) that consumes the rest of
  the touch, which cancels the tap, the drags and the list.
- **New content under a finger** (both views, and iOS): when the content changes while a finger is
  down (a new content id, a source that does not continue the last, a given diagram from other
  content, `clear()`, or the diagram gone to a placeholder or an error), a new fit, or new
  `gestures`, `pan` or `doubleTap`, the rest of that gesture does nothing: no pan, zoom, fling or
  tap, on the old diagram or the new one, even one ready on the same frame from the caches. A tap
  whose finger has lifted but which still waits out the double-tap timeout goes with its content
  too, also while a second press is down (as it goes when that press is cancelled): the new
  diagram never hears it, and the next press, on the new diagram, is a first press of
  its own (a tap or a long press), never the second of a double tap (Compose heard nothing of that
  press until 2026-12-01). A
  stretched edge springs back, and the new diagram stays at its initial fit until the next finger
  down. A stream of the same content that grows keeps the gesture. A touch that began with no
  diagram under it (on a placeholder, an error, or before the view or composable was there, as when
  Compose's `Mermaid()` gives way to a placeholder or to the other `Mermaid()` call site) does
  nothing on the diagram that comes, until every finger lifts: its next move, a second finger and
  its lift are neither a pan, a pinch nor a tap (Compose gave them to the new composable until
  2026-12-01). In the View the gesture is one
  value (`Gesture` in `MermaidView`: idle, pending inside the touch slop, pan, the parent's, pinch,
  double tap, lost, a tap waiting, and a touch that began with no diagram, the platform's) with one place that ends it; Compose consumes the rest of the touch, as after a
  long press; iOS turns its recognizers off and on again, which cancels what they were recognizing.

### Accessibility

- `MermaidAccessibility.SUMMARY` (`MermaidView.accessibility`, `Mermaid(accessibility = …)`) makes the
  diagram one stop with no element nodes ("Long lists", above): the View's `ExploreByTouchHelper`
  reports no virtual views and its own node is screen-reader focusable; Compose's diagram node merges
  and has no element children. The points below are for `ELEMENTS`, the default.
- Element nodes (View: `ExploreByTouchHelper` virtual views; Compose: semantics children) take their
  bounds from the current transform, at least 12 dp on screen each way, clipped to the view
  (`DiagramFit.accessibilityBox`; unclipped, a long edge at 4x can pass 32767 px, past what Compose
  constraints hold). An element panned fully out of the view keeps a 1 px sliver at the nearest
  edge, so swiping through the elements still reaches it. On the View, screen-reader or keyboard focus on an element pans it into view, whatever the gestures.
- Each element is announced by its label, then its role description (`MermaidStrings.roleDescription`:
  `node`, `slice`, `message`, or `link` for an element with a `click` link). The View sets the
  virtual view's role description; Compose has none to set, so the role follows the label in the
  semantics child's content description (`Stadium, node`), which TalkBack reads the same way.
- The container is scrollable while the diagram overflows, whatever the gestures, so a screen
  reader reaches all of it even with `NONE`: scroll forward and backward (and left, right, up, down
  on the View) pan by 80 % of the view. Compose exposes the same through `scrollBy` and the
  horizontal and vertical scroll axis ranges. (Before the gesture value, the View dropped them with
  gestures off.)
- Two custom actions, **Zoom in** and **Zoom out**, zoom by 1.5 about the centre of the view, within
  the pinch bounds. They are there only with `PAN_AND_ZOOM`.
- The view itself is clickable, labelled `MermaidStrings.backgroundTapAction` ("Open"), while
  `onBackgroundTap` is set (or, on the View, the view is clickable): TalkBack's double tap calls it at
  the view's centre, then (View) `performClick()`. It is long-clickable while `onLongPress` is set (or
  the View is long-clickable): double-tap-and-hold calls it, then (View) `performLongClick()`. Each
  element is long-clickable while `onLongPress` is set, at its centre. The element nodes stay
  focusable on their own (`ExploreByTouchHelper` makes the View's so; Compose's are unmerged leaves),
  so a clickable diagram does not swallow them: TalkBack still stops on each and reads the summary
  once, on the view.

### Known differences and limits

- Compose has no hook for screen-reader focus, so focusing a sliver element does not pan it into
  view there; the scroll actions do.
- Quick scale (double tap and drag) is View-only; Compose's `detectTapGestures` has no equivalent.
- `MermaidView` does not save the transform across activity recreation; Compose's
  `rememberMermaidViewportState()` does.
- The words a screen reader hears (the summary, from the core's per-family `DiagramSummary`, the
  role descriptions, the failure text and the Zoom in and Zoom out action names) are English by
  default; a host sets its own with `MermaidConfiguration.strings` (`MermaidStrings`), here and on
  iOS. Elements are clickable only while there is an `onTap`, and long-clickable only while there is
  an `onLongPress`; an element with a `click` link is described as a link.
