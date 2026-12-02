# The view API before 1.0: shared values in the cores, one gesture value, the viewer

- **Status**: Accepted
- **Date**: 2026-11-29T23:26-08:00
- **Revised**: 2026-12-01T05:55-08:00 (section 3.5: an iOS viewer's renders as authored are numbered, so a cancelled render that ends after its request came back no longer leaves the SwiftUI viewer on the given diagram)
- **Revised**: 2026-12-01T09:10-08:00 (section 3.5: the UIKit viewer renders as authored only while it is open)
- **Revised**: 2026-12-01T20:24-08:00 (section 3.5: the UIKit viewer's `onClose` also runs as it is let go, for the two ways out UIKit says nothing of: hidden under another screen of a dismissed stack, and moved while hidden into a container thrown away)
- **Decides how to build**: items 1 to 3 of [the decision record on the view API's shape](../decisions/0010-api-shape-before-1-0.md) (one gesture value, a full-screen viewer, the shared value types in the cores). Validation, its item 4, is a separate design.
- **Builds on**: [the API review by use case](../research/2026-11-29-api-use-case-review.md) (sections 1.2, 2, 3, 7 and 8), [pan and zoom on iOS](2026-11-21-pan-and-zoom.md), the "Pan and zoom" rules in [`kotlin/merfolk-android/README.md`](../../kotlin/merfolk-android/README.md#pan-and-zoom), [the views' render loop](2026-11-27-view-render-loop.md) and [the native architecture](2026-11-16-native-architecture.md), section 8.
- **Port rule**: every name and signature below is given in both languages. Kotlin lands first, Swift follows line by line, as everywhere else in merfolk.

## The choices in brief

1. The platform-neutral values move to `com.makeramen.merfolk.core` (merfolk-core) and `MerfolkCore`. `MerfolkCore` stays free of Foundation, so the moved values use `Double` and a `MermaidBounds` value instead of `CGFloat`, `CGPoint` and `CGRect`. Drawing, rendering and the `UIColor` and `Typeface` parts stay in the UI modules as extensions, so most call sites only need an import.
2. A font is a name on both platforms. Android resolves the name through a font registry on `MermaidConfiguration`, so `MermaidFont` is the same closed type in both cores.
3. `MermaidZoom` gets six fields and three presets, and its new choices are open values, not enums. Every gesture rule maps onto code that exists today (section 2.5). The two-finger pan is the one rule that needs device tests before it ships.
4. Tapping empty space and long-pressing are reported to the host. The Android View now runs its own click and long-click listeners. A row's listeners still need a one-line forward from the host.
5. A bounded proposed height caps the SwiftUI view by default. With the contain fit, the view fills the proposal.
6. The viewer has a built-in close button and copy-source button, and a share slot that the host fills. Its chrome is drawn by merfolk, so `merfolk-compose` needs no Material dependency.

## 1. Shared value types into the cores

### 1.1 Where they go

**Kotlin: `com.makeramen.merfolk.core`, the package merfolk-core already uses.**
- It keeps one package per artifact, and so the one-to-one mapping the port relies on: merfolk-core with `MerfolkCore`, merfolk-android with `MerfolkUIKit`, merfolk-compose with `MerfolkSwiftUI`.
- Hosts already import this package for `Diagnostic`, `DiagramType`, `ElementRole`, `DiagramSummary`, `SourceRange`, `EstimatedSize` and `Limits`.
- A new `com.makeramen.merfolk` package would give shorter imports and keep the host values apart from the engine's roughly 240 public types. But it would put two packages in one artifact for no gain, also in a later multiplatform build. The engine's types are already marked preview or internal, so the host values are the unmarked ones in the API docs.

**Swift: `MerfolkCore`, which imports no Foundation** ([docs/testing.md](../testing.md); its tests run in the plain `swift:6.3.3-noble` container).
- `CGFloat`, `CGPoint`, `CGSize` and `CGRect` are not in the standard library. On Apple platforms they come from CoreGraphics. On Linux they exist only in swift-corelibs-foundation. `Date`, `TimeZone` and `UIColor` are not in the standard library either. None of these may appear in a moved type.
- `Codable` and `Hashable` are standard library protocols, so the values keep them.

**Re-exports keep Swift hosts' imports as they are.**
- `MerfolkUIKit` gets `@_exported import MerfolkCore`, next to its existing `@_spi(Preview) import MerfolkCore`.
- `MerfolkSwiftUI` gets `@_exported import MerfolkUIKit`.
- After this, `import MerfolkUIKit` or `import MerfolkSwiftUI` is the only import a host needs. The README's second SwiftUI import can go. (This is open question 3.)

### 1.2 Every public type of merfolk-android and MerfolkUIKit

"Unchanged" means the same members, in the new module. Types marked internal (`@MerfolkInternal` in Kotlin, `package` in Swift) are not listed. They all stay where they are: `DiagramFit`, `DiagramViewport`, `MermaidRenderLoop`, `MermaidRendering`, `MermaidRequest`, `MermaidStream`, `SceneRenderer`, `StaticLayoutTextMeasurer`, `CoreTextMeasurer`, `MermaidZoomLevels` and `MermaidDebug`.

| Kotlin type | Swift type | Verdict | Left behind in the UI module |
|---|---|---|---|
| `MermaidColorScheme` | same | move, unchanged | — |
| `MermaidSourceTheme` | same | move, unchanged | — |
| `MermaidToken` | same | move; in Kotlin, a plain class instead of a value class (section 1.3) | — |
| `MermaidColor` | same | move | Swift: `init(_: UIColor)` and `init(light: UIColor, dark: UIColor)` become a MerfolkUIKit extension. SwiftUI's `Color` initialisers stay in MerfolkSwiftUI and Compose's `MermaidColor(Color, Color)` stays in merfolk-compose, as now. |
| `MermaidFont` | same | move; Kotlin's `Named(name, typeface)` becomes `Named(name)` | Android: `MermaidConfiguration.registerFont(name, typeface)` |
| `MermaidStyle` | same | move; Kotlin gains `AUTOMATIC`, `LIGHT` and `DARK` | `isDark(Configuration)` and `isDark(UITraitCollection)` become extensions |
| `MermaidAdaptation`, `MermaidAdaptationKind` | same | move, unchanged | — |
| `MermaidOptions` | same | move; the clock is held as plain values (section 1.3) | Swift: `init(adaptation:now: Date, timeZone:)`. Kotlin: `withNow(now, timeZone: TimeZone)`. |
| `MermaidLayoutTarget` (preview tier) | internal | stays: it is the views' cache key and wraps the core's `WidthClass` | — |
| `MermaidFit` | same | move; becomes an open value and gains `CONTAIN` | — |
| `MermaidZoom` | (new) | move; new fields (section 2); Swift gets the same value | — |
| `MermaidFailure` | same | move, unchanged (Swift's `isCancelled` moves with it) | — |
| `MermaidRenderException` | — | move, unchanged | — |
| `MermaidStrings` | same | move; gains the viewer's words | — |
| `MermaidConfiguration` | same | **stays**: it configures the platform's render pipeline and cache | — |
| `MermaidElementKind` | same | move, unchanged | — |
| `MermaidBounds` | (new) | move; Swift gets it | `toRectF()` (Android), `toRect()` (Compose), `cgRect` and `init(_: CGRect)` (UIKit) |
| `MermaidElement` | same | move; its box becomes `bounds: MermaidBounds` | UIKit: `frame` and `labelFrame`, the `CGRect` forms of `bounds` and `labelBounds` |
| `MermaidTapEvent` | same | move; `x` and `y` are `Double` | UIKit: `location: CGPoint`, and `viewFrame`, `frame` and `labelFrame` as `CGRect`s, for a popover's anchor |
| (new) | (new) | `MermaidPressEvent`, in the cores (section 3.1) | — |
| `MermaidDiagram` | same | **the data moves**; drawing and rendering stay (section 1.3) | Kotlin: `draw`, `bitmap`, `bitmapBlocking`, `render`, `renderBlocking`, `accessibilityLabel` and `contentDescription`. Swift: `render`, `renderSync`, `draw(in:)`, `image`, `imageSync`, `size` and `accessibilityLabel`. |
| `MermaidState` | same | move, unchanged; Kotlin gains `diagram` | — |
| `MermaidViewport` | same | move; Swift takes Kotlin's names | UIKit: `visibleRect`, the `CGRect` form of `visibleBounds` |
| (new) | `MermaidViewportSnapshot` | move; Kotlin gets it; its fields are `Double` | Android: `toBundle()` and `fromBundle(bundle)`. UIKit: `center: CGPoint` and `init(scale: CGFloat, center: CGPoint)` |
| `MermaidView` | `MermaidUIView` | stay | — |
| Compose `Mermaid`, `MermaidViewportState` | SwiftUI `MermaidView`, `MermaidViewportState` | stay | — |

### 1.3 The hard cases

**`MermaidFont`.** Kotlin's `Named(name, typeface)` holds a `Typeface`. Swift's `.named(String)` holds only a name, which CoreText resolves among the app's registered fonts and the system's.
- Option (a): an open core font type with an Android subclass that holds the `Typeface`.
- Option (b): a font is a name in both cores, and each platform resolves the name.
- **Chosen: (b).** The scene cache's key has always been the font's name ("equal names are assumed to measure the same"). A registry makes that true by construction, the type stays the same closed type in both languages, and no core type holds a platform object. The cost is global state, a second line in host code for a custom font, and having to register before the first render. That trade-off is open question 5.

```kotlin
// merfolk-core: unchanged apart from the typeface
public sealed class MermaidFont {
    public abstract val key: String
    public object System : MermaidFont()                              // key "system"
    public class Named(public val name: String) : MermaidFont()       // key "named:<length>:<name>"; equal by name
}
// merfolk-android
public object MermaidConfiguration {
    /** The typeface [MermaidFont.Named] ([name]) draws with. Thread-safe. A new typeface for a registered name empties the scene cache. */
    @JvmStatic public fun registerFont(name: String, typeface: Typeface)
    // limits, cacheSize, clearCache(), workBudget, strings: unchanged
}
```
Android resolves a name in this order: the registered typeface, then `Typeface.create(name, Typeface.NORMAL)` (system families such as `serif` or `sans-serif-condensed`). It never fails. `MermaidFont.typeface` goes away; an internal resolver in merfolk-android replaces it. Swift's `MermaidFont` moves unchanged.

**`MermaidDiagram`.** The data is all core types: the scene, the diagnostics, the elements, the type, the summary, the adaptations, hit testing, and the source's accessibility title and description.
- What is platform is the renderer's preparation (paths, text layouts) and the measurer a headless render used. These become one opaque slot, `drawing`, in the internal tier.
- Drawing and rendering become extension functions in the UI modules. **Kotlin source keeps `diagram.bitmap(context)` and `MermaidDiagram.render(context, source)` as written**, once `import com.makeramen.merfolk.android.bitmap` (or `.*`) is added. For `render`, the core class declares an empty `companion object` so merfolk-android can extend it.
- Swift call sites do not change at all, because extensions are visible with `import MerfolkUIKit`.
- Java spellings change, since extensions compile to static methods on the file's class (section 1.4).

```kotlin
// merfolk-core
public class MermaidDiagram @MerfolkInternal public constructor(
    @property:MerfolkInternal public val scene: Scene,
    public val diagnostics: List<Diagnostic>,
    public val isPartial: Boolean = false,
    @property:MerfolkInternal public val stream: Long = 0L,
    @property:MerfolkInternal public val lineage: Long = 0L,
    public val type: DiagramType = DiagramType("diagram"),
) {
    /** The UI module's paths, text layouts and measurer for [scene]; opaque to the core. */
    @MerfolkInternal @Volatile public var drawing: Any? = null
    public val width: Double
    public val height: Double
    public val adaptations: List<MermaidAdaptationKind>
    public val hasStickyHeader: Boolean
    public val hasStickyColumn: Boolean
    public val elements: List<MermaidElement>
    public fun hitTest(x: Double, y: Double, tolerance: Double): MermaidElement?
    public val accessibilityTitle: String?
    public val accessibilityDescription: String?
    public val summary: DiagramSummary
    /** [accessibilityTitle], else [strings]' summary: what a screen reader says for the diagram. */
    public fun accessibilityLabel(strings: MermaidStrings): String
    @MerfolkInternal public val decision: AdaptationDecision
    @MerfolkInternal public fun palettes(key: Any, resolve: () -> Array<Palette>): Array<Palette>
    public companion object
}
```
```swift
// MerfolkCore
public final class MermaidDiagram: Hashable, Sendable {          // equality is identity, as now
    package let scene: Scene
    public let diagnostics: [Diagnostic]
    public let isPartial: Bool
    public let elements: [MermaidElement]
    package let stream: Int
    package let lineage: Int
    package let drawing: (any Sendable)?                         // the renderer's preparation and measurer
    public let type: DiagramType
    public let summary: DiagramSummary
    package init(_ scene: Scene, _ diagnostics: [Diagnostic], isPartial: Bool = false, stream: Int = 0, lineage: Int = 0,
                 drawing: (any Sendable)? = nil, type: DiagramType = DiagramType("diagram"))
    public var adaptations: [MermaidAdaptationKind] { get }
    public var hasStickyHeader: Bool { get }
    public var hasStickyColumn: Bool { get }
    public var width: Double { get }
    public var height: Double { get }
    public func hitTest(x: Double, y: Double, tolerance: Double) -> MermaidElement?
    public var accessibilityTitle: String? { get }
    public var accessibilityDescription: String? { get }
    public func accessibilityLabel(strings: MermaidStrings) -> String
    package var decision: AdaptationDecision { get }
}
```
One port difference: Kotlin's `drawing` is a `var`, because the headless render attaches its measurer after the pipeline has made the diagram, while Swift passes both at init, as it does today.

**`MermaidState`** holds a `MermaidDiagram`, `Diagnostic`s, a `MermaidFailure` and an `EstimatedSize`. All of these are core types after the move, so the state moves unchanged. Kotlin gains `public val diagram: MermaidDiagram?` (the ready diagram, or the last good one behind an error), as Swift has.

**`MermaidColor`.** Kotlin's colour is two ARGB `Int`s, with no Android type, and moves unchanged. Swift's `UInt32` storage and its `init(lightARGB:darkARGB:)` and `init(argb:)` move. The `UIColor` initialisers need `UITraitCollection` and `CGColorSpace`, so they stay in MerfolkUIKit as an extension.

**Tap event, element and viewport.** In Swift these use `CGPoint`, `CGRect` and `CGFloat`, which the core cannot import (section 1.1). Kotlin uses `Double`s, `Float`s and `MermaidBounds`. Both cores take one shape: `Double`s and `MermaidBounds`, with conversions in the UI modules.

| Value | Kotlin today | Swift today | Both cores |
|---|---|---|---|
| an element's box | `left`, `top`, `width`, `height` | `frame: CGRect` | `bounds: MermaidBounds` |
| an edge's label box | `labelBounds: MermaidBounds?` | `labelFrame: CGRect?` | `labelBounds: MermaidBounds?` |
| the tap point | `x`, `y: Float` | `location: CGPoint` | `x`, `y: Double` (pixels on Android, points on iOS) |
| the element's box on screen | `viewBounds` | `viewFrame` | `viewBounds: MermaidBounds` |
| the element's box, on the event | `bounds` | `frame` | `bounds` |
| the visible part | `visibleBounds` | `visibleRect` | `visibleBounds: MermaidBounds` |
| the zoom range | `minScale`, `maxScale` | `minimumScale`, `maximumScale` | `minScale`, `maxScale` |
| the scale's type | `Double` | `CGFloat` | `Double` |
| the snapshot | — | `scale: CGFloat`, `center: CGPoint` | `scale`, `centerX`, `centerY: Double` |

The UIKit views keep `CGFloat` for their own `scale` and `zoom(to:)`, as `UIScrollView` does; Swift converts `CGFloat` and `Double` implicitly.

**`MermaidStrings` and `MermaidConfiguration`.**
- `MermaidConfiguration` **stays**. Its `limits`, `cacheSize`, `clearCache()` and `workBudget` configure each platform's render pipeline: coroutines and `RenderPipeline` on Android, the render pool and `os` locks on iOS. A later view on another platform has its own pipeline, and so its own configuration.
- `MermaidStrings` **moves**. It is words built from core values (`DiagramSummary`, `MermaidElement`, `MermaidFailure`), and a later view says the same words. The one process-wide instance stays `MermaidConfiguration.strings`.
- `MermaidDiagram.accessibilityLabel` and Kotlin's `contentDescription` read that instance. They become UI-module extension properties over the core's `accessibilityLabel(strings)`.

**`MermaidOptions`' clock** (not in the review's list, but the same problem).
- Swift's `now: Date?` and `timeZone: TimeZone` are Foundation. Kotlin's `java.util.TimeZone` would be the core's first JDK type besides one `BigDecimal`, which a multiplatform core cannot keep.
- So the cores hold the clock as plain values: `now`, in milliseconds since 1970 UTC (as Kotlin's is already), and an IANA zone id, where null means the device's zone when the view renders.
- `MermaidLayoutTarget.withClock` turns these into wall-clock time in the UI modules, unchanged.
- An id that neither platform knows reads as UTC on both. Kotlin's `TimeZone.getTimeZone` already does this; Swift falls back to `TimeZone(secondsFromGMT: 0)`.

**`MermaidToken` and Java.** A Kotlin value class has no constructor Java can call, and its functions get mangled names. It becomes a plain class, as `MermaidElementKind` is, and Kotlin source does not change.

**Open values.** The moved enums stay enums: `MermaidColorScheme`, `MermaidSourceTheme` and `MermaidAdaptation` (open question 2). `MermaidFit` grows a value in this work, so it becomes an open value, as do the two new choices, `MermaidGestures` and `MermaidPan`. Each is a class (Kotlin) or struct (Swift) with a private constructor and named constants. Hosts cannot make unknown values, and adding a constant later breaks no `when` or `switch`.

### 1.4 Signatures of the moved values whose shape changes

```kotlin
// merfolk-core, com.makeramen.merfolk.core
public class MermaidToken(public val name: String) {              // was a value class; equals/hashCode by name; toString = name
    public companion object {
        @JvmField public val BACKGROUND: MermaidToken             // … every constant as now, @JvmField
        @JvmStatic public fun borderColor(slot: Int): MermaidToken
        @JvmStatic public fun clusterFill(slot: Int): MermaidToken
    }
}
public class MermaidStyle /* constructor and withers unchanged */ {
    public companion object {
        @JvmField public val AUTOMATIC: MermaidStyle; @JvmField public val LIGHT: MermaidStyle; @JvmField public val DARK: MermaidStyle
    }
}
public class MermaidOptions @JvmOverloads constructor(
    public val adaptation: MermaidAdaptation = MermaidAdaptation.ADAPTIVE,
    public val now: Long? = null,                                 // ms since 1970 UTC, as System.currentTimeMillis()
    public val timeZoneId: String? = null,                        // IANA id; null: the device's zone at render time
) {
    public fun withAdaptation(adaptation: MermaidAdaptation): MermaidOptions
    @JvmOverloads public fun withNow(now: Long?, timeZoneId: String? = this.timeZoneId): MermaidOptions
}
public class MermaidFit private constructor(public val id: String) {   // equals/hashCode by id
    public companion object {
        @JvmField public val WIDTH: MermaidFit          // "width"
        @JvmField public val READABLE: MermaidFit       // "readable"
        @JvmField public val CONTAIN: MermaidFit        // "contain" (section 2)
    }
}
public class MermaidBounds(public val left: Double, public val top: Double, public val width: Double, public val height: Double) {
    public val right: Double; public val bottom: Double
}
public class MermaidElement internal constructor(/* … */ public val bounds: MermaidBounds, public val labelBounds: MermaidBounds?, /* … */)
public class MermaidTapEvent internal constructor(
    public val element: MermaidElement, public val x: Double, public val y: Double, public val viewBounds: MermaidBounds,
) {
    // id, kind, role, label, sourceRange, bounds, labelBounds, link, linkTarget, tooltip, callback, callbackArguments: unchanged
    public companion object {
        @MerfolkInternal @JvmStatic public fun of(element: MermaidElement, x: Double, y: Double, viewBounds: MermaidBounds): MermaidTapEvent
        @MerfolkInternal @JvmStatic public fun centred(element: MermaidElement, viewBounds: MermaidBounds): MermaidTapEvent
    }
}
public class MermaidViewport @MerfolkInternal public constructor(
    public val scale: Double, public val visibleBounds: MermaidBounds, public val minScale: Double, public val maxScale: Double,
    public val isTransformed: Boolean, public val isAtRest: Boolean,
)
public class MermaidViewportSnapshot(public val scale: Double, public val centerX: Double, public val centerY: Double) {
    public companion object                                       // for Android's fromBundle
}
public sealed class MermaidState { /* unchanged */ public val diagram: MermaidDiagram? }
public open class MermaidStrings {
    /* summary, roleDescription, failure, zoomIn, zoomOut: unchanged */
    public open val backgroundTapAction: String get() = "Open"    // section 3.1
    public open val close: String get() = "Close"
    public open val share: String get() = "Share"
    public open val copySource: String get() = "Copy source"
}

// merfolk-android, file MermaidDiagrams.kt, @file:JvmName("MermaidDiagrams")
@JvmOverloads public fun MermaidDiagram.draw(canvas: Canvas, context: Context, style: MermaidStyle = MermaidStyle(), dark: Boolean = style.isDark(context.resources.configuration))
public suspend fun MermaidDiagram.bitmap(context: Context, style: MermaidStyle = MermaidStyle(), dark: Boolean = …, scale: Float = …): Bitmap
@JvmOverloads @WorkerThread public fun MermaidDiagram.bitmapBlocking(context: Context, style: MermaidStyle = MermaidStyle(), dark: Boolean = …, scale: Float = …): Bitmap
public suspend fun MermaidDiagram.Companion.render(context: Context, source: String, widthDp: Double = Double.POSITIVE_INFINITY, style: MermaidStyle = MermaidStyle(), options: MermaidOptions = MermaidOptions()): MermaidDiagram
@JvmOverloads @WorkerThread @Throws(MermaidRenderException::class, InterruptedException::class)
public fun MermaidDiagram.Companion.renderBlocking(context: Context, source: String, widthDp: Double = …, style: MermaidStyle = …, options: MermaidOptions = …): MermaidDiagram
public val MermaidDiagram.accessibilityLabel: String              // accessibilityLabel(MermaidConfiguration.strings)
public val MermaidDiagram.contentDescription: String
// merfolk-android, file MermaidValues.kt, @file:JvmName("MermaidValues")
public fun MermaidStyle.isDark(configuration: Configuration): Boolean
public fun MermaidOptions.withNow(now: Long?, timeZone: TimeZone): MermaidOptions   // stores timeZone.id
public fun MermaidBounds.toRectF(): RectF
public fun MermaidViewportSnapshot.toBundle(): Bundle
public fun MermaidViewportSnapshot.Companion.fromBundle(bundle: Bundle?): MermaidViewportSnapshot?   // null if missing or invalid
// merfolk-compose
public fun MermaidBounds.toRect(): Rect                           // androidx.compose.ui.geometry.Rect
```
Java: `MermaidDiagrams.bitmapBlocking(diagram, context)`, `MermaidDiagrams.draw(diagram, canvas, context)`, `MermaidDiagrams.renderBlocking(MermaidDiagram.Companion, context, source)`. The last one is awkward, but there is one API to keep. A separate Java facade would also be visible from Kotlin.

```swift
// MerfolkCore
public struct MermaidBounds: Hashable, Sendable, Codable, CustomStringConvertible {
    public let left: Double, top: Double, width: Double, height: Double
    public init(left: Double, top: Double, width: Double, height: Double)
    public var right: Double { get }
    public var bottom: Double { get }
}
public struct MermaidOptions: Hashable, Sendable {
    public var adaptation: MermaidAdaptation
    public var now: Int?                         // ms since 1970 UTC
    public var timeZoneID: String?               // nil: the device's zone at render time
    public init(adaptation: MermaidAdaptation = .adaptive, now: Int? = nil, timeZoneID: String? = nil)
}
public struct MermaidFit: Hashable, Sendable, CustomStringConvertible { public let id: String; public static let width, readable, contain: MermaidFit }
public struct MermaidElement { /* … */ public let bounds: MermaidBounds; public let labelBounds: MermaidBounds? /* … */ }
public struct MermaidTapEvent { public let element: MermaidElement; public let x: Double; public let y: Double; public let viewBounds: MermaidBounds
    package init(_ element: MermaidElement, x: Double, y: Double, viewBounds: MermaidBounds)
    /* id, kind, role, label, sourceRange, bounds, labelBounds, link, …: as now */ }
public struct MermaidViewport { public let scale: Double; public let visibleBounds: MermaidBounds; public let minScale: Double
    public let maxScale: Double; public let isTransformed: Bool; public var isAtRest: Bool { get }
    package init(scale: Double, visibleBounds: MermaidBounds, minScale: Double, maxScale: Double, restScale: Double, isTransformed: Bool) }
public struct MermaidViewportSnapshot: Hashable, Sendable, Codable {
    public var scale: Double, centerX: Double, centerY: Double
    public init(scale: Double, centerX: Double, centerY: Double)
    package var isValid: Bool { get }
}
public struct MermaidStrings: Sendable { /* summary, failure, zoomIn, zoomOut, scrolledAcross: as now */
    public var backgroundTapAction: String       // "Open"
    public var close: String                     // "Close"
    public var share: String                     // "Share"
    public var copySource: String                // "Copy source"
}
// MerfolkUIKit
extension MermaidBounds { public var cgRect: CGRect { get }; public init(_ rect: CGRect) }
// The CoreGraphics forms, under the names the values had in MerfolkUIKit, so iOS call sites that
// anchor a popover or a highlight keep compiling with the same meaning:
extension MermaidElement { public var frame: CGRect { get }; public var labelFrame: CGRect? { get } }
extension MermaidTapEvent { public var location: CGPoint { get }; public var viewFrame: CGRect { get }
    public var frame: CGRect { get }; public var labelFrame: CGRect? { get } }
extension MermaidViewport { public var visibleRect: CGRect { get } }
extension MermaidViewportSnapshot { public var center: CGPoint { get }; public init(scale: CGFloat, center: CGPoint) }
extension MermaidColor { public init(_ color: UIColor); public init(light: UIColor, dark: UIColor) }
extension MermaidStyle { public func isDark(_ traits: UITraitCollection) -> Bool }
extension MermaidOptions { public init(adaptation: MermaidAdaptation = .adaptive, now: Date, timeZone: TimeZone? = nil) }
extension MermaidDiagram { public var size: CGSize { get }; public var accessibilityLabel: String { get } /* render, renderSync, draw(in:), image, imageSync: unchanged */ }
```
The `Date` initialiser's `now` has no default, so `MermaidOptions()` and `MermaidOptions(now: nil)` resolve to the core's initialiser.

### 1.5 What a host's imports change

| Host | Before | After |
|---|---|---|
| Android View or Compose | `import com.makeramen.merfolk.android.MermaidStyle` (and the other moved types) | `import com.makeramen.merfolk.core.MermaidStyle`; plus `import com.makeramen.merfolk.android.bitmap` (or `draw`, `bitmapBlocking`, `render`, `renderBlocking`, `isDark`) wherever those are called. `com.makeramen.merfolk.android.*` covers both. |
| Java | `diagram.bitmapBlocking(ctx)`, `MermaidDiagram.renderBlocking(ctx, src)` | `MermaidDiagrams.bitmapBlocking(diagram, ctx)`, `MermaidDiagrams.renderBlocking(MermaidDiagram.Companion, ctx, src)` |
| UIKit or SwiftUI | `import MerfolkUIKit` (plus `import MerfolkSwiftUI`) | unchanged; `import MerfolkSwiftUI` alone is now enough. Module-qualified names change: `MerfolkUIKit.MermaidStyle` becomes `MerfolkCore.MermaidStyle`. |

### 1.6 CHANGELOG migration notes

These go in `CHANGELOG.md`, under "Unreleased", as a new section after "Changed since the development snapshots: the public API":

```markdown
### Changed since the development snapshots: the view API's shape

Breaking changes from the [view API design](docs/design/2026-11-29-view-api-before-1-0.md); each line names the old and the new spelling.

- **The shared values are in the cores.** Kotlin: `MermaidStyle`, `MermaidColorScheme`, `MermaidSourceTheme`, `MermaidToken`, `MermaidColor`, `MermaidFont`, `MermaidOptions`, `MermaidAdaptation`, `MermaidAdaptationKind`, `MermaidFit`, `MermaidZoom`, `MermaidFailure`, `MermaidRenderException`, `MermaidStrings`, `MermaidDiagram`, `MermaidState`, `MermaidElement`, `MermaidElementKind`, `MermaidBounds`, `MermaidTapEvent` and `MermaidViewport` moved from `com.makeramen.merfolk.android` to `com.makeramen.merfolk.core` (merfolk-core): change the imports. Drawing and rendering stay in merfolk-android as extensions and read the same with `import com.makeramen.merfolk.android.*`: `diagram.draw(…)`, `bitmap(…)`, `bitmapBlocking(…)`, `MermaidDiagram.render(…)`, `renderBlocking(…)`, `diagram.accessibilityLabel`, `contentDescription`, `style.isDark(configuration)`. From Java: `MermaidDiagrams.draw(diagram, …)`, `MermaidDiagrams.bitmapBlocking(diagram, …)`, `MermaidDiagrams.renderBlocking(MermaidDiagram.Companion, context, source)`. Swift: the same types and `MermaidViewportSnapshot` moved from `MerfolkUIKit` to `MerfolkCore`, which `MerfolkUIKit` re-exports (and `MerfolkSwiftUI` re-exports `MerfolkUIKit`), so imports stay; module-qualified names change. `MermaidColor`'s `UIColor` initialisers, `MermaidStyle.isDark(_:)`, `MermaidDiagram.size`, `accessibilityLabel`, `render`, `renderSync`, `draw(in:)`, `image` and `imageSync` are MerfolkUIKit extensions, so their call sites do not change.
- **Fonts are names (Android)**: `MermaidFont.Named(name, typeface)` is `MermaidFont.Named(name)`, with the typeface registered once by `MermaidConfiguration.registerFont(name, typeface)`; an unregistered name is a system family. `MermaidFont.typeface` is gone.
- **`MermaidToken` (Kotlin) is a plain class**, so Java can make one: `new MermaidToken("pie1")`, `MermaidToken.PRIMARY_COLOR`, `MermaidToken.borderColor(3)`. Kotlin source is unchanged. New `MermaidStyle.AUTOMATIC`, `LIGHT` and `DARK`, as Swift's `.automatic`, `.light`, `.dark`.
- **The Gantt clock is plain values**: `MermaidOptions(adaptation, now, timeZoneId)`; `timeZone: TimeZone` is `timeZoneId: String?`, an IANA id, null (the default) for the device's zone when the view renders. `options.withNow(now, timeZone)` still takes a `TimeZone` (an Android extension). Swift: `MermaidOptions(adaptation:now:timeZoneID:)` with `now` in milliseconds since 1970, and `MermaidOptions(adaptation:now:timeZone:)` (MerfolkUIKit) from a `Date`; `options.now` is the milliseconds, `timeZone` is `timeZoneID`. An unknown id reads as UTC on both.
- **`MermaidFit` is an open value**, not an enum: a `when` or `switch` over it needs an `else` or `default` branch; Kotlin's `values()` and `entries` are gone.
- **One geometry vocabulary.** Elements: Kotlin `left`, `top`, `width`, `height` are `bounds` (a `MermaidBounds`, now with `right` and `bottom`); Swift `frame` is `bounds`, `labelFrame` is `labelBounds`. Tap events: Kotlin `x` and `y` are `Double` (were `Float`); Swift `location` is `x` and `y`, `viewFrame` is `viewBounds`, `frame` is `bounds`, `labelFrame` is `labelBounds`. `MermaidViewport` (Swift): `visibleRect` is `visibleBounds`, `minimumScale` is `minScale`, `maximumScale` is `maxScale`, and `scale` is a `Double`. `MermaidViewportSnapshot` (Swift): `center` is `centerX` and `centerY`, `Double`s; a snapshot a development build saved no longer decodes (`try?` gives nil). Conversions: `bounds.cgRect` and `MermaidBounds(rect)` (UIKit), `bounds.toRectF()` (Android), `bounds.toRect()` (Compose). New `MermaidState.diagram` (Kotlin), as in Swift.
- **Names**: `MermaidView.tapToleranceDp` is `tapTolerance` (Android, still dp); Compose's `contentId` parameter comes right after `isComplete`; Compose `MermaidViewportState.scale`, `minScale`, `maxScale`, `zoomTo` and `animateZoomTo` are `Double` (were `Float`).
- **One gesture value on every view**: `MermaidZoom(fit, minTextSize, gestures, pan, doubleTap, maxScale)`, with `MermaidZoom.INLINE` (the default; nothing changes), `FIXED` and `VIEWER` (Swift `.inline`, `.fixed`, `.viewer`). Android: `isEnabled` and `withEnabled(false)` are `gestures = MermaidGestures.NONE` (nothing moves) or `MermaidGestures.PAN` (no zoom, but a wide diagram still pans: with zoom off it used to be cut off and unreachable). iOS: `MermaidUIView.fit`, `minimumTextSize`, `isZoomEnabled` and `maximumScale` are one `zoom` (`view.zoom = .fixed`, `view.zoom.maxScale = 3`); `isZoomEnabled = false` is `zoom.gestures = .pan`; `MermaidUIView.defaultMaximumScale` is `MermaidZoom.defaultMaxScale`. SwiftUI: `.mermaidFit(_:minimumTextSize:)` and `.mermaidZoom(_:maximumScale:)` are `.mermaidZoom(_:)` taking a `MermaidZoom`, and an inner one replaces an outer one whole. New: `pan = TWO_FINGERS` (one finger always scrolls the list), `doubleTap = false` (element taps fire at once), `MermaidFit.CONTAIN`. Screen-reader scroll actions pan an overflowing diagram whatever the gestures (Android dropped them with zoom off).
- **Taps on empty space and long presses** reach the host: `onBackgroundTap` and `onLongPress`, with a `MermaidPressEvent`, on all four views (SwiftUI `.onMermaidBackgroundTap`, `.onMermaidLongPress`). Android `MermaidView`: a click listener now hears every tap on the diagram (it heard only taps on an element), and `setOnLongClickListener` and context menus work (a long press was a tap).
- **SwiftUI keeps to a bounded height**: `.frame(height: 200)` makes `MermaidView` 200 points tall, with the diagram panning inside (it stayed the diagram's full height and drew over its neighbours); with `MermaidFit.contain` it fills the proposed size.
```
Each step in section 4 adds its own lines to this section in the same commit, so the section is always true of main. The additive changes (showing a given diagram, the Kotlin snapshot and the viewers) go in the release's "Highlights".

## 2. The one gesture value

### 2.1 Signatures

```kotlin
// merfolk-core
public class MermaidGestures private constructor(public val id: String) {
    public companion object {
        @JvmField public val NONE: MermaidGestures          // "none"
        @JvmField public val PAN: MermaidGestures           // "pan"
        @JvmField public val PAN_AND_ZOOM: MermaidGestures  // "panAndZoom"
    }
}
public class MermaidPan private constructor(public val id: String) {
    public companion object {
        @JvmField public val ONE_FINGER: MermaidPan         // "oneFinger"
        @JvmField public val TWO_FINGERS: MermaidPan        // "twoFingers"
    }
}
public class MermaidZoom @JvmOverloads constructor(
    public val fit: MermaidFit = MermaidFit.READABLE,
    public val minTextSize: Double = DEFAULT_MIN_TEXT_SIZE,
    public val gestures: MermaidGestures = MermaidGestures.PAN_AND_ZOOM,
    public val pan: MermaidPan = MermaidPan.ONE_FINGER,
    public val doubleTap: Boolean = true,
    public val maxScale: Double = DEFAULT_MAX_SCALE,
) {
    public fun withFit(fit: MermaidFit): MermaidZoom
    public fun withMinTextSize(minTextSize: Double): MermaidZoom
    public fun withGestures(gestures: MermaidGestures): MermaidZoom
    public fun withPan(pan: MermaidPan): MermaidZoom
    public fun withDoubleTap(doubleTap: Boolean): MermaidZoom
    public fun withMaxScale(maxScale: Double): MermaidZoom
    // equals, hashCode, toString; readableZoom(fontSize) and initialFloor(fontSize) stay @MerfolkInternal
    public companion object {
        public const val DEFAULT_MIN_TEXT_SIZE: Double = 11.0
        public const val DEFAULT_MAX_SCALE: Double = 4.0
        public const val CONTAIN_MAX_SCALE: Double = 2.0
        @JvmField public val INLINE: MermaidZoom
        @JvmField public val FIXED: MermaidZoom
        @JvmField public val VIEWER: MermaidZoom
    }
}
```
```swift
// MerfolkCore
public struct MermaidGestures: Hashable, Sendable, CustomStringConvertible { public let id: String; public static let none, pan, panAndZoom: MermaidGestures }
public struct MermaidPan: Hashable, Sendable, CustomStringConvertible { public let id: String; public static let oneFinger, twoFingers: MermaidPan }
public struct MermaidZoom: Hashable, Sendable {
    public var fit: MermaidFit
    public var minTextSize: Double
    public var gestures: MermaidGestures
    public var pan: MermaidPan
    public var doubleTap: Bool
    public var maxScale: Double
    public init(fit: MermaidFit = .readable, minTextSize: Double = MermaidZoom.defaultMinTextSize, gestures: MermaidGestures = .panAndZoom,
                pan: MermaidPan = .oneFinger, doubleTap: Bool = true, maxScale: Double = MermaidZoom.defaultMaxScale)
    public static let defaultMinTextSize: Double = 11, defaultMaxScale: Double = 4, containMaxScale: Double = 2
    public static let inline: MermaidZoom, fixed: MermaidZoom, viewer: MermaidZoom
}
```
The parameter order keeps today's Kotlin first two, `fit` and `minTextSize`, so `MermaidZoom(fit, minTextSize)` still compiles with the same meaning. An old third positional argument (`maxScale`) is now a type error, not a silent change. Swift's `MermaidGestures.none` is only ever used where the type is not optional, so it never meets `Optional.none`.

The views:
- **Android View**: `public var zoom: MermaidZoom = MermaidZoom.INLINE`, as now.
- **Compose**: `zoom: MermaidZoom = MermaidZoom.INLINE`.
- **UIKit**: `public var zoom: MermaidZoom = .inline`, replacing `fit`, `minimumTextSize`, `isZoomEnabled` and `maximumScale`. `MermaidUIView`'s private `zoom` (its `DiagramViewport`) is renamed `transform`, as Kotlin's is.
- **SwiftUI**: `func mermaidZoom(_ zoom: MermaidZoom) -> some View`. It replaces `.mermaidFit(_:minimumTextSize:)` and `.mermaidZoom(_:maximumScale:)`. The environment holds one `MermaidZoom`, so the review's bug of one modifier resetting the other's fields goes away.

### 2.2 What each field means

| Field | Values | Meaning |
|---|---|---|
| `fit` | `WIDTH`, `READABLE` (default), `CONTAIN` | the scale the view rests at (section 2.3) |
| `minTextSize` | 11 | the readable fit's floor, in sp or pt. It also sets the double-tap "readable" stop and the adaptive layout's target. |
| `gestures` | `NONE`, `PAN`, `PAN_AND_ZOOM` (default) | `NONE`: no touch moves the diagram. `PAN`: drag and fling pan an overflowing diagram, with no pinch, no double-tap zoom and no zoom actions; the scale stays at rest. `PAN_AND_ZOOM`: today's behaviour. |
| `pan` | `ONE_FINGER` (default), `TWO_FINGERS` | `ONE_FINGER`: today's rules for which drags pan. `TWO_FINGERS`: a one-finger drag always goes to the parent (the list); a two-finger drag pans, and pinches with `PAN_AND_ZOOM`. Ignored with `NONE`. |
| `doubleTap` | true (default) | Only with `PAN_AND_ZOOM`: a double tap steps through the zoom stops, and a single tap waits for the double-tap timeout. False, or any other `gestures`: no double-tap zoom, and taps fire at once. Android's double-tap-and-drag zoom goes with it. |
| `maxScale` | 4 | the most a pinch, a double tap or `zoomTo` enlarges the diagram; never below the rest scale |

Whatever the gestures:
- taps (`onTap`, `onBackgroundTap`), long presses and screen-reader activation work;
- screen-reader scroll actions and focus pan an overflowing diagram, so nothing is out of a screen reader's reach;
- the zoom actions are there only with `PAN_AND_ZOOM`.

| Preset | fit | minTextSize | gestures | pan | doubleTap | maxScale | For |
|---|---|---|---|---|---|---|---|
| `INLINE` | `READABLE` | 11 | `PAN_AND_ZOOM` | `ONE_FINGER` | true | 4 | list rows; equals `MermaidZoom()`, today's default, which the list tests hold |
| `FIXED` | `WIDTH` | 11 | `NONE` | `ONE_FINGER` | false | 4 | a picture; the list always scrolls (today's `FIXED`) |
| `VIEWER` | `CONTAIN` | 11 | `PAN_AND_ZOOM` | `ONE_FINGER` | true | 4 | full screen |

### 2.3 The levels, with the contain fit

All levels are relative to the natural size. `w` and `h` are the view's content box, and `W` and `H` the diagram's natural size, in the same units.

- **fit** = min(1, w/W, h/H). Unchanged.
- **readable** = max(fit, min(1, minTextSize / fontSize)). Unchanged.
- **contain** = max(fit, min(w/W, h/H, `CONTAIN_MAX_SCALE`, maxScale)). An unbounded axis does not limit it; with both axes unbounded it is 1.
- **rest** is fit for `WIDTH`, readable for `READABLE` and contain for `CONTAIN`.
- **The pinch range** is [min(fit, rest), max(maxScale, rest)] with `PAN_AND_ZOOM`. Otherwise both ends are rest.
- **The double-tap stops** are fit, readable, contain (with `CONTAIN` only) and zoomed, where zoomed = min(2 × max(readable, contain), max). Without `CONTAIN` this is today's 2 × readable. With it, a small diagram's double tap zooms in from its contain scale instead of out.
- **The view's own size** (wrap content, Compose with no height constraint, UIKit intrinsic size): unchanged for `WIDTH` and `READABLE`. With `CONTAIN`, the view takes the offered width. Its height is the offered height if that is bounded, else H × contain.

**The cap is 2×**, the double-tap close-up of a diagram drawn at its natural size. At 2× the default 14-point body text is 28 points, about the size of the largest system title. A tiny diagram in a full-screen viewer reads as a diagram, not a poster. Taking `maxScale` (4) as the cap would make a two-node flowchart's 56-point labels fill a tablet. Taking 1 would leave a pie chart small in the middle of the screen.

### 2.4 One vocabulary

| | Android View | Compose | UIKit | SwiftUI |
|---|---|---|---|---|
| gesture settings | `zoom` (new fields) | `zoom` (new fields) | `fit`, `minimumTextSize`, `isZoomEnabled`, `maximumScale` become `zoom` | `.mermaidFit`, `.mermaidZoom(_:maximumScale:)` become `.mermaidZoom(_:)` |
| largest zoom | `maxScale` | `maxScale` | `maximumScale` becomes `zoom.maxScale` | `maximumScale:` becomes `zoom.maxScale` |
| readable floor | `minTextSize` | `minTextSize` | `minimumTextSize` becomes `zoom.minTextSize` | `minimumTextSize:` becomes `zoom.minTextSize` |
| zoom off | `isEnabled = false` becomes `gestures = NONE` or `PAN` | same | `isZoomEnabled = false` becomes `gestures = .pan` | `.mermaidZoom(false)` becomes `.mermaidZoom(MermaidZoom(gestures: .pan))` |
| tap tolerance | `tapToleranceDp: Float` becomes `tapTolerance: Float` (dp) | `tapTolerance: Dp` | `tapTolerance: CGFloat` | `.mermaidTapTolerance(_:)` |
| scale's type | `Double` | `Float` becomes `Double` | `CGFloat` on the view, `Double` in values | as UIKit |
| viewport range | `minScale`, `maxScale` | `minScale`, `maxScale` | `minimumScale`, `maximumScale` become `minScale`, `maxScale` | same |
| content id | `setSource(source, isComplete, contentId)` | after `modifier`, `isComplete` | `setSource(_:isComplete:contentID:)` | `MermaidView(_:isComplete:contentID:)` |

**Why `maxScale`, `minScale` and `minTextSize`, not the longer iOS names.** They are fields of one value, and the value's Kotlin original already uses them. SwiftUI's own `frame(minWidth:maxWidth:)` uses min and max. The iOS properties that had the long names are being replaced anyway.

**Why `Double` on Kotlin.** Every scale in the cores and in `MermaidView` is a `Double`. Compose's `Float` is the odd one out, and Kotlin has no implicit conversion between the two.

The new Compose signature:
```kotlin
@Composable public fun Mermaid(
    source: String, modifier: Modifier = Modifier, isComplete: Boolean = true, contentId: Any? = null,
    style: MermaidStyle = MermaidStyle(), zoom: MermaidZoom = MermaidZoom.INLINE, options: MermaidOptions = MermaidOptions(),
    viewportState: MermaidViewportState = rememberMermaidViewportState(),
    onTap: ((MermaidTapEvent) -> Unit)? = null, onBackgroundTap: ((MermaidPressEvent) -> Unit)? = null,
    onLongPress: ((MermaidPressEvent) -> Unit)? = null, onStateChange: ((MermaidState) -> Unit)? = null,
    tapTolerance: Dp = 12.dp, placeholder: @Composable (estimatedHeight: Dp) -> Unit = …, error: @Composable (MermaidFailure) -> Unit = …,
)
```

### 2.5 How each rule maps onto the gesture code

In the table, *pans* means `gestures != NONE`, *zooms* means `gestures == PAN_AND_ZOOM`, *two* means `pan == TWO_FINGERS`, and *dt* means zooms and `doubleTap`.

| Rule | Android View (`MermaidView.kt`, `DiagramViewport.kt`) | Compose (`Mermaid.kt`, `MermaidViewportState.kt`) | UIKit (`MermaidUIView.swift`, `DiagramViewport.swift`) |
|---|---|---|---|
| Pinch only when zooms | Feed `scaleDetector` and take the `ACTION_POINTER_DOWN` pinch branch only when zooms. `DiagramViewport.minZoom` and `maxZoom` test zooms instead of `options.isEnabled`. | The two-finger `pointerInput` applies `calculateZoom()` only when zooms. | `scrollView.pinchGestureRecognizer?.isEnabled = zooms`. Otherwise the zoom bounds are both rest, as `isZoomEnabled` false sets them now. |
| Pan unless `NONE` | `onTouchEvent`'s `if (!gesturesOn) return true` becomes `if (!pans)`. Drag, fling and the `ACTION_DOWN` hold-back (`requestDisallowInterceptTouchEvent(true)` while it overflows) run for `PAN` too. **This is the fix for the unreachable wide diagram.** | `scrollable(enabled = pans && !two && holder.pansHorizontally)`, and the same vertically. Today these test `zoom.isEnabled`. | `scrollView.isScrollEnabled = pans` (today it is always on). |
| Two fingers | No hold-back at `ACTION_DOWN`. `dragMove` gives every one-finger drag to the parent (`Drag.PARENT`) unless `multiTouch`. `ACTION_POINTER_DOWN` holds the parent back and starts the two-finger move (`pinchMove`, with `zoomBy` skipped unless zooms). The finger left after it keeps panning, as now. `canScrollHorizontally` and `canScrollVertically` return false, because the view never scrolls with one finger. | The one-finger `scrollable`s are off. The two-finger `pointerInput` already consumes once two pointers are down; it pans with `calculatePan()`. | `scrollView.panGestureRecognizer.minimumNumberOfTouches = 2`. `DiagramScrollView.gestureRecognizerShouldBegin` skips `takesDrag` when two touches pan, because a two-finger drag is the diagram's. |
| Double tap off (not dt) | `tapDetector.setOnDoubleTapListener(null)`. `onSingleTapUp` fires the tap (today it does so only with gestures off). `scaleDetector.isQuickScaleEnabled = false`. | `detectTapGestures(onDoubleTap = null)`: taps then fire on release, as now with gestures off. | `gestureRecognizer(_:shouldRequireFailureOf:)` returns false, and `doubleTap.isEnabled = false`. |
| Contain fit | `DiagramViewport.computeLevels` adds `containZoom`. `baseZoom` and `doubleTapLevels` use it. `DiagramFit.desiredSize` and `onMeasure` get the contain branch. | The same `DiagramViewport`. The `Layout` measure block calls `DiagramFit.desiredSize`. | `MermaidZoomLevels.init` adds `contain`, and `rest`, `stops` and `zoomed` use it. `intrinsicContentSize` and `sizeThatFits` get the contain branch. |
| Back to the initial fit | `DiagramViewport.update`'s `dropTransform` holds when `fit` changes or the gestures narrow (from `PAN_AND_ZOOM`, or from `PAN` to `NONE`). | The same. | `zoom.didSet` calls `transform.forgetTransform(dropPending: false)` on the same conditions. |
| Screen reader | `scrollForAccessibility`, `reveal` and `onPopulateNodeForHost` drop their `zoom.isEnabled` test. `updateZoomActions` and `zoomStep` test zooms. | `scrollBy` and the scroll axis ranges move out of `if (gestures)`; `customActions` stay inside, tested on zooms. | `scrollPage` and `scrollToVisible` already ignore zoom. `zoomActions(for:)` and `accessibilityZoom` test zooms. |

**Risks found in the gesture code.**
1. **Android, two fingers.** A `RecyclerView` intercepts as soon as one pointer passes the touch slop. If the first finger moves past it before the second lands, the list owns the gesture, and the view gets `ACTION_CANCEL` before its `ACTION_POINTER_DOWN`. Holding the list back at `ACTION_POINTER_DOWN` is then too late. This is expected behaviour, but it needs device tests with the fingers landing 0, 50 and 100 ms apart. iOS has the same race between the list's one-touch pan and the diagram's two-touch pan.
2. **Android, double tap off.** `ScaleGestureDetector`'s quick scale has its own double-tap detector. Left on, a double-tap-and-drag would still zoom, and its first tap would also fire as an element tap. It must be turned off with the double-tap listener.
3. **Android, long press on** (section 3.1). `GestureDetector` stops reporting after a long press, but `MermaidView` drags and pans with its own code. That code must ignore the rest of the gesture itself, or a hold-then-drag would open a menu and pan.
4. **iOS, PAN and NONE.** Equal zoom bounds stop zooming, but may leave the pinch recognizer able to begin and claim a two-finger touch. It must be disabled explicitly. For `NONE`, `isScrollEnabled = false` is what hands drags to the list.
5. **iOS, two fingers and pointers.** Trackpad and mouse-wheel scrolling on iPad reaches the pan recognizer as scroll events. `minimumNumberOfTouches` may not apply to them. Test on iPad before claiming the mode there.
6. **Compose.** The `pointerInput` keys are `(holder, gestures)` and `(holder, diagram, gestures)`, where `gestures` is today's boolean. They must become `zoom.gestures`, `zoom.pan`, `zoom.doubleTap`, and whether `onLongPress` is set. Otherwise a changed `zoom` keeps the old handler.
7. **Compose.** A second finger that lands while the `LazyColumn` is already dragging is consumed by the diagram, which cancels the list's drag. Check that no fling is left behind.
8. **Android, two fingers, nested parents.** `canScrollHorizontally` and `canScrollVertically` returning false changes what `SwipeRefreshLayout` and `ViewPager2` see. In this mode that is intended: one finger belongs to them.

## 3. The viewer's building blocks, and the viewer

### 3.1 A tap on empty space, and a long press

```kotlin
// merfolk-core
public class MermaidPressEvent @MerfolkInternal public constructor(
    public val diagram: MermaidDiagram,        // the diagram on screen: hand it to the viewer, share it
    public val element: MermaidElement?,       // the element pressed, or null on empty space (always null for a background tap)
    public val x: Double, public val y: Double, // where, in the view's own pixels or points, under the current zoom
    public val viewBounds: MermaidBounds?,     // the element's box on screen, or null
)   // equals, hashCode, toString
```
```swift
// MerfolkCore
public struct MermaidPressEvent: Hashable, Sendable {
    public let diagram: MermaidDiagram; public let element: MermaidElement?; public let x: Double; public let y: Double; public let viewBounds: MermaidBounds?
    package init(diagram: MermaidDiagram, element: MermaidElement?, x: Double, y: Double, viewBounds: MermaidBounds?)
}
```
| | Android View | Compose | UIKit | SwiftUI |
|---|---|---|---|---|
| background tap | `var onBackgroundTap: ((MermaidPressEvent) -> Unit)?` | `onBackgroundTap` parameter | `var onBackgroundTap: ((MermaidPressEvent) -> Void)?` | `func onMermaidBackgroundTap(_ action: @escaping @MainActor (MermaidPressEvent) -> Void) -> some View` |
| long press | `var onLongPress: ((MermaidPressEvent) -> Unit)?` | `onLongPress` parameter | `var onLongPress: ((MermaidPressEvent) -> Void)?` | `func onMermaidLongPress(_ action: @escaping @MainActor (MermaidPressEvent) -> Void) -> some View` |

**The same on all four views:**
- A background tap is a single tap that hits no element (within `tapTolerance`) while a diagram is shown. It waits for the double-tap timeout exactly when `onTap` does.
- A long press is the platform's long-press timeout with one finger that has not passed the touch slop. It fires on an element or on empty space. Once it has fired, the rest of that touch is neither a tap nor a pan, and the list does not scroll either.
- Long presses are detected only while something listens: `onLongPress`, or on Android a long-clickable view. With nothing listening, a long hold stays a tap, as today and as on any Android view. This also leaves a host's `UIContextMenuInteraction` or SwiftUI `.contextMenu` working when it does not use `onLongPress`.
- On a placeholder, or an error with no diagram, neither fires. The Android View then handles touches as a plain `View` (it calls `super.onTouchEvent`), as now.

**Android View: what stops being swallowed.**
- Today `GestureDetector` has long press off (`MermaidView.kt:214`), and `onTouchEvent` never calls `super` once a diagram shows. `View`'s own click and long-click handling never runs.
- From now on, `tapAt` calls `performClick()` after every tap, on an element or not. So `setOnClickListener` hears any tap on the diagram; today it hears only taps on an element, together with `onTap`.
- Long-press detection follows `onLongPress != null || isLongClickable`. The view overrides `setLongClickable` to keep the detector in step; `setOnLongClickListener` sets it.
- On a long press the view calls `onLongPress`, then `performLongClick(x, y)`. That runs the view's `OnLongClickListener`. If no listener handles it, Android opens a context menu for the view (`showContextMenu(x, y)`, which goes up through `showContextMenuForChild`, so `registerForContextMenu` on the view or on the `RecyclerView` works).
- The long-press haptic comes from `performLongClick` when a listener handled the press, else from `performHapticFeedback(LONG_PRESS)` when `onLongPress` handled it.
- **A row's own listeners still do not fire for touches on the diagram.** The view has to take `ACTION_DOWN` to hold the list back while it may pan, so the touch is the view's, as with any clickable child such as a `Button`. A row forwards with `view.onBackgroundTap = { row.performClick() }` and `view.onLongPress = { row.performLongClick() }`. Passing unhandled taps through by itself is open question 1.
- **Accessibility.**
  - The view's own node gets `ACTION_CLICK`, labelled `MermaidStrings.backgroundTapAction`, while `onBackgroundTap` is set or the view is clickable. It calls `onBackgroundTap` (no element, at the view's centre), then `performClick()`.
  - The same node gets `ACTION_LONG_CLICK` while `onLongPress` is set or the view is long-clickable.
  - Each element's virtual node gets `ACTION_LONG_CLICK` while `onLongPress` is set (that element, at its centre).
  - TalkBack's double tap and double-tap-and-hold then reach both.
  - Risk: a clickable host node can change how TalkBack groups the summary and the elements. Test that both are reachable and the summary is read once.

**Compose.**
- `detectTapGestures(onLongPress = …)` is passed only when `onLongPress` is set. Its `onTap` calls `onBackgroundTap` when the hit test finds nothing.
- The container's semantics get `onClick(label = strings.backgroundTapAction)` and `onLongClick`. The element children get `onLongClick`.
- An outer `Modifier.clickable` still does not fire, because `detectTapGestures` consumes the release.

**UIKit.**
- `handleTap(at:)` calls `onBackgroundTap` when `element(at:tolerance:)` finds nothing.
- A `UILongPressGestureRecognizer` on the scroll view is added only while `onLongPress` is set. The single tap requires it to fail, which adds no delay, because a long press fails as soon as the finger lifts early. The pan and pinch recognizers already exclude it once they begin.
- **VoiceOver.** Double-tap-and-hold passes a real long press to the element's activation point. `onBackgroundTap` has no empty space to activate, so while it is set every element carries a custom action named `MermaidStrings.backgroundTapAction`.

**SwiftUI.** The modifiers set environment values, which the representable copies onto `MermaidUIView`, as `onMermaidTap` does.

### 3.2 Showing a given diagram

```kotlin
// MermaidView
@JvmOverloads public fun setDiagram(diagram: MermaidDiagram, contentId: Any? = null)
// Compose: Mermaid(state: MermaidState, modifier, style, zoom, viewportState, onTap, onBackgroundTap, onLongPress, tapTolerance, placeholder, error)
//          loses @MerfolkPreview (rememberMermaidState stays preview); a host passes MermaidState.Ready(diagram).
```
```swift
// MermaidUIView
public func setDiagram(_ diagram: MermaidDiagram, contentID: AnyHashable? = nil)
// SwiftUI
extension MermaidView where Placeholder == EmptyView, ErrorContent == EmptyView {
    public init(diagram: MermaidDiagram, contentID: AnyHashable? = nil, viewport: MermaidViewportState? = nil)
}
```
- **What it shows.** The diagram is `Ready` at once: no parse, no render and no placeholder. Afterwards `source` is "" and `isComplete` is true. A later `setSource` or `clear()` replaces it.
- **Content identity.** A different diagram object, or a new content id, is new content, so the zoom returns to the initial fit unless a restore is waiting. The viewer restores the row's snapshot after setting the diagram.
- **How it is drawn.** The diagram is drawn as it was laid out. The style's colour scheme, colours and background apply. Its font and font size, the view's width and the adaptation do not, since they would need a new layout; pass the style the diagram was rendered with.
- **Text.** Text is drawn from the diagram's `drawing` (the text layouts made by the measurer that measured it), so a second view draws exactly the row's text.

### 3.3 A viewport snapshot on Kotlin

- **The type.** `MermaidViewportSnapshot` is in the cores (section 1.4): the zoom and the diagram point at the view's centre, the same two values iOS saves.
- **Not `Parcelable`.** merfolk-core is plain JVM. Android's `toBundle()` and `fromBundle()` cover saved state and `rememberSaveable`. A `ViewModel` keeps one snapshot per message in a plain map.

```kotlin
// MermaidView (same names as MermaidUIView)
public val viewportSnapshot: MermaidViewportSnapshot?        // null at the initial fit and before a diagram
public fun restoreViewport(snapshot: MermaidViewportSnapshot) // waits for a diagram; clamped; an invalid one is dropped
// Compose (same names as SwiftUI's MermaidViewportState)
public class MermaidViewportState(restoring: MermaidViewportSnapshot? = null) {
    public val snapshot: MermaidViewportSnapshot?
    public fun restore(snapshot: MermaidViewportSnapshot)
    // scale, minScale, maxScale (Double), offset, isTransformed, resetZoom(), zoomTo(Double), animateZoomTo(Double)
}
```
- `MermaidView.onSaveInstanceState` keeps its `Bundle` keys and its content fingerprint, built from the same values.
- Compose's `Saver` keeps its three numbers.
- This closes the "Known gap" in the Android README's "Zoom from code", and the iOS snapshot API stops being provisional.

### 3.4 SwiftUI and a proposed height

**Decision: a bounded proposed height is respected by default, as a cap. Filling it is for the contain fit.** `MermaidRepresentable.sizeThatFits` changes as follows, where `desired` is today's height at the proposed width:

| Proposed height | `WIDTH`, `READABLE` | `CONTAIN` |
|---|---|---|
| nil or infinite (`List`, `LazyVStack`, `ScrollView`, `.fixedSize()`) | `desired`, as today | `desired` (contain on the width) |
| 0 (SwiftUI's smallest-size probe) | `desired`, so stacks treat the view as rigid and give it its height first | `desired` |
| finite, less than `desired` | the proposal: the view is that tall and the diagram fits or pans inside (`MermaidUIView` already does this for a bounded height) | the proposal |
| finite, `desired` or more | `desired` | the proposal: the view fills the box |

**Why by default, not as an opt-in.**
- The other three views already behave this way: a fixed height caps them and the diagram pans inside.
- The review's `.frame(height: 200)` case is a drawing bug, not a preference: the view drew 328 points over its neighbours and could not pan inside its box.
- The containers chat apps use (`List`, `LazyVStack`, `ScrollView`) propose no height, so their rows do not change.
- An opt-in would leave `.frame(height:)` broken by default, and every host that caps a height would have to learn a merfolk-only modifier.

**The risk** is a hosting container that proposes a small, finite height while sizing itself, such as an estimated row height in `UIHostingConfiguration` or a `UIHostingController` cell. The step that makes this change runs the review's hosting checks again (section 4).

**Found while building step 6 (2026-11-30T00:55-08:00): the table above cannot be built as written. Step 6 is on hold for a decision.** Measured on an iPhone 17 Pro simulator (iOS 26.2), logging every height SwiftUI proposed:
- **Frames work.** With the table's rule, `.frame(height: 200)` and `.frame(maxHeight: 200)`, in a `VStack` and in a `ScrollView`, make the view 200 points tall, and the diagram pans inside. A frame taller than the diagram leaves the view at the diagram's height.
- **A stack does not give a rigid view its height first.** In `VStack { Text; MermaidView; Spacer(); Text }` on an 844-point screen, the stack asks for the view's height at 0 and at infinity (both answered 678, the diagram's height), then offers it its share, 408 points. The rule takes the share, so the view is 408 points tall with the spacer beside it. A diagram shorter than its share gets its whole height.
- **`List` rows break.** `List` lays a row out at its cell's current height, and the row's `VStack` passes its share of that height down. When a diagram arrives while its row is hidden, that height is stale: the view was offered 304, then 173 points for a 566-point diagram, kept 173, and the row never grew. The demo's `testListRowsAreAsTallAsTheirDiagramsOnASlowMachine` fails (2 of 2 runs): a vertical drag on the row pans the diagram instead of scrolling the list. Today's sizing passes it on the same code. Before, the view ignored the stale height, and the cell was sized again once it showed.
- **The other hosts pass.** UIHostingConfiguration cells and the table cell pass `MerfolkDemoHostUITests` with the rule. The UIHostingController-in-a-cell test failed once (12 flings did not reach the bottom); that failure was not isolated.
- **A history-based rule is not reliable.** Treating a finite height offered in the same main-queue turn as a probe at infinity as a stack's share (so: `desired`) passed every test above, `List` included. But when the hosting view is laid out again at another height (a keyboard, a resize), the stack offers the share again without asking at infinity first. The view then flips between 678 points and the share (335 to 375 points).

No rule that looks only at the proposal tells a frame's 200 points from a stack's or a list's share: all three are a finite height smaller than the diagram. The options for the owner:
1. **Opt in.** Keep today's sizing by default, and cap only when the host asks: a merfolk modifier, or the zoom value's contain fit. This is safe in lists and stacks, but leaves a plain `.frame(height:)` drawing over its neighbours.
2. **By default, as written.** Fix `List` rows some other way. No such fix is known.
3. **Layout priority.** `MermaidView` gives itself `.layoutPriority(1)`, so a stack offers it everything but the other views' smallest sizes. That fixes the `Spacer` case, but not `List` rows, and it changes how a horizontal stack shares its width with the view.

The attempt (the rule, its tests and the history-based variant) is not on main.

**Decided (2026-11-30T00:54-08:00): opt in, with a height the host states.** Today's sizing stays the default, because the default must not break `List` rows, the main use. Two opt-ins cap the view, and neither reads the proposal to guess who sent it:

```swift
// MerfolkSwiftUI
extension View {
    /// Caps a MermaidView at `height` points: a taller diagram fits or pans inside, as MermaidUIView does
    /// under a fixed height. nil removes the cap.
    public func mermaidMaxHeight(_ height: CGFloat?) -> some View
}
```

| Proposed height | default (`WIDTH`, `READABLE`) | with `.mermaidMaxHeight(m)` | `CONTAIN` |
|---|---|---|---|
| nil or infinite | `desired`, as today | min(`desired`, m) | `desired` (contain on the width) |
| 0 | `desired` | min(`desired`, m) | `desired` |
| finite | `desired`, as today | min(`desired`, m) | the proposal: the view fills the box (the viewer) |

- **What a host writes.** `.mermaidMaxHeight(200)` caps the view. A plain `.frame(height: 200)` still lets a tall diagram draw past the frame, because SwiftUI gives a frame's height and a stack's or list row's share in the same form.
  - `docs/ios.md` says this next to the other sizing notes.
  - The modifier's documentation says it in one line.
- **Why a stated height.** It is the one rule that passed every measurement above: `.frame` and stacks, `List` rows with stale heights, and the hosting cells. It cannot flip on a relayout, because nothing depends on the order of proposals.
- **The contain fit** fills a finite proposal, because it is meant for a screen of its own (the viewer), not a list row. It lands with the contain fit (step 3c).
- **The other views** need nothing new. Compose already caps from its constraints (`Modifier.heightIn(max = …)`), and the Android View and UIKit from a height constraint.
- **Step 6 becomes `.mermaidMaxHeight`**, with these tests:
  - `.mermaidMaxHeight(200)` is 200 tall and a tall diagram pans inside, in a `VStack` and in a `ScrollView`;
  - a shorter diagram keeps its own height;
  - nil removes the cap;
  - `RowHeightTests` and the demo's list and host UI tests are unchanged.

### 3.5 The viewer

**Behaviour shared by all four:**
- **Presented by the host.** The viewer is a view: the host shows it with its own `Dialog`, `fullScreenCover` or `present`. It never navigates.
- **What it shows.** It shows the given diagram with `MermaidZoom.VIEWER` and does not render it again.
- **Laying it out as written.** With `asAuthored` and a `source`, it renders the source again with `MermaidAdaptation.AS_AUTHORED`, through the cached `MermaidDiagram.render`, and swaps it in when it is ready. Until then it keeps showing the given diagram; if the render fails, it keeps the given diagram. Without a source, `asAuthored` is ignored.
  - The layout as authored is one value in all four viewers: Off, Rendering(previous), Ready(diagram) or Failed. The Kotlin `AuthoredLayout` is in merfolk-android's internal tier and shared with Compose; the Swift `AuthoredState` lives in MerfolkUIKit at package level and is shared with SwiftUI. What is on screen and what share gets both follow from it.
  - A style with another font, font size, source styles or minimum font size lays the source out again, and so does a new text size on iOS (Dynamic Type). Colours alone do not. While it renders, the last layout as authored of the same diagram and source stays on screen, so the zoom resets once, when the new one lands. If the new render fails, the given diagram shows.
  - After a failure the viewer hands nothing back, as it does while rendering: the row's snapshot was never taken, and the given diagram shows at the viewer's own fit, so the host resets the row.
  - On iOS a render in flight stops when the viewer goes, and starts again if it is shown again. The UIKit viewer renders only while it is open: from its first appearance until it goes, so not when a host loads its view before presenting it, nor for a style set after it went. Each render is numbered: one stopped, or replaced by a newer one, changes nothing when it ends, even when the request it was for has come back (a text size and back, or a SwiftUI viewer that leaves its window and comes back, whose task starts again for the same request), so it never holds up the render that replaced it. SwiftUI cancels a viewer's render task itself, so the viewer counts that render as stopped as soon as the next task starts.
- **The zoom.** It starts from the row's snapshot, which the host passes. Its own snapshot is readable on close, however it was closed, so the host restores the row with it, or resets the row when it is nil. With `asAuthored` the layout differs, so a snapshot's diagram point means nothing there: the viewer starts at its initial fit and hands back nothing.
- **Chrome.** A bar at the top, inside the safe area; the diagram fills the rest.
  - The diagram sits inside a 16 dp (16-point) margin on every side, below the bar and above the bottom of the safe area too, and the contain fit is computed in the box inside it: the diagram view's padding on Android and in Compose, its frame inset on iOS. Zoomed in, the diagram pans within that box.
  - Close is on the leading side and is always there.
  - Copy source and share are on the trailing side. Copy source is built in: it is shown when `source` is given and `showsCopySource` is true, and copies to the system clipboard. Share is the host's slot, shown only when the host fills it. What to share needs the host: an image needs a `FileProvider` on Android, and SwiftUI shares through the host's `ShareLink`.
  - The labels are `MermaidStrings.close`, `copySource` and `share`.
  - Colours come from the style's palette for the current scheme: the bar has the diagram's background colour and the icons its line colour. The bar matches the diagram in light and dark with no Material theme.
- **Customising.** A host that wants other chrome builds its own viewer from the public building blocks; this one is about a hundred lines of them.

**Compose: no new dependency.**
- The chrome uses only foundation and ui: `Row`, `Box`, `Modifier.clickable(role = Role.Button, onClickLabel = …)`, 48 dp targets, `Modifier.windowInsetsPadding(WindowInsets.safeDrawing)`, and compose-ui's clipboard.
- The icons are three glyphs (close, copy, share) drawn as paths. Their geometry is shared with the Android View, in merfolk-android's internal tier.
- Back is the host's `Dialog`'s `onDismissRequest`, so no activity-compose `BackHandler` is needed.
- iOS uses SF Symbols (`xmark`, `doc.on.doc`, `square.and.arrow.up`).

```kotlin
// merfolk-compose
@Composable public fun MermaidViewer(
    diagram: MermaidDiagram,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    source: String? = null,
    asAuthored: Boolean = false,
    style: MermaidStyle = MermaidStyle(),
    zoom: MermaidZoom = MermaidZoom.VIEWER,
    viewportState: MermaidViewportState = rememberMermaidViewportState(),
    showsCopySource: Boolean = true,
    onTap: ((MermaidTapEvent) -> Unit)? = null,
    share: (@Composable (MermaidDiagram) -> Unit)? = null,
)
```
```swift
// MerfolkSwiftUI. Style from .mermaidStyle, as MermaidView; apply the row's to the cover.
public struct MermaidViewer<Share: View>: View {
    public init(_ diagram: MermaidDiagram, source: String? = nil, asAuthored: Bool = false, zoom: MermaidZoom = .viewer,
                viewport: MermaidViewportState? = nil, showsCopySource: Bool = true,
                onClose: (@MainActor () -> Void)? = nil,          // nil: the environment's dismiss()
                @ViewBuilder share: @escaping (MermaidDiagram) -> Share)
}
extension MermaidViewer where Share == EmptyView {
    public init(_ diagram: MermaidDiagram, source: String? = nil, asAuthored: Bool = false, zoom: MermaidZoom = .viewer,
                viewport: MermaidViewportState? = nil, showsCopySource: Bool = true, onClose: (@MainActor () -> Void)? = nil)
}
```
```swift
// MerfolkUIKit
public final class MermaidViewerController: UIViewController {
    public init(diagram: MermaidDiagram, source: String? = nil, style: MermaidStyle = MermaidStyle(), zoom: MermaidZoom = .viewer, asAuthored: Bool = false)
    public var mermaidView: MermaidUIView { get }
    public var showsCopySource: Bool                                   // default true
    public var onShare: ((MermaidDiagram) -> Void)?                   // nil: no share button; the host presents its UIActivityViewController
    public var onTap: ((MermaidTapEvent) -> Void)?
    public var onClose: ((MermaidViewportSnapshot?) -> Void)?         // once each time it goes, however it went
    public var viewportSnapshot: MermaidViewportSnapshot? { get }
    public func restoreViewport(_ snapshot: MermaidViewportSnapshot)
}
```
```kotlin
// merfolk-android
public class MermaidViewerView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    public val mermaidView: MermaidView
    @JvmOverloads public fun setDiagram(diagram: MermaidDiagram, source: String? = null, asAuthored: Boolean = false)
    public var style: MermaidStyle
    public var zoom: MermaidZoom                                       // MermaidZoom.VIEWER
    public var showsCopySource: Boolean                                // true
    public var onShare: ((MermaidDiagram) -> Unit)?                    // null: no share button
    public var onClose: (() -> Unit)?
    public var onTap: ((MermaidTapEvent) -> Unit)?
    public val viewportSnapshot: MermaidViewportSnapshot?
    public fun restoreViewport(snapshot: MermaidViewportSnapshot)
}
public class MermaidViewerDialog @JvmOverloads constructor(context: Context, diagram: MermaidDiagram, source: String? = null, asAuthored: Boolean = false) : Dialog(context) {
    public val viewer: MermaidViewerView
    public val viewportSnapshot: MermaidViewportSnapshot?
    public fun restoreViewport(snapshot: MermaidViewportSnapshot)
}
```
**Platform details:**
- **UIKit.** `MermaidViewerController` sets `modalPresentationStyle = .fullScreen` in its init. A page sheet's swipe-down would fight the diagram's vertical pan. VoiceOver's escape gesture first returns a zoomed diagram to its fit (`MermaidUIView` already does), then closes.
  - **Closing.** Pushed onto a navigation stack and not its root, the close button and the escape go back to the screen under it. Otherwise they dismiss it, or the presented container it is the root of. `presentingViewController` is no test, because UIKit sets it for a controller pushed inside a presented stack too.
  - **`onClose`.** One latch, fed by every way out, runs it once each time the viewer goes. The ways out are the viewer or any container of it being dismissed or taken out of its parent when it disappears (a presented tab bar controller, a navigation stack, and a cover dismissed with it from below), and being taken out of its container while another screen hides it. Where UIKit says nothing (the viewer hidden under another pushed screen when its presented stack is dismissed, which UIKit tells only the screen on top; or taken out of its stack while hidden and put in a container that is thrown away), `deinit` feeds the latch as the viewer is let go, on the main actor. The latch opens again when the viewer is shown again.
- **Android: the dialog.** `MermaidViewerDialog` is a framework `Dialog` (merfolk-android has no AppCompat), full window and edge to edge. `WindowCompat` and `ViewCompat` insets from androidx.core pad the bar. Its close button calls `dismiss()`, and back calls `cancel()`, so the host's `setOnDismissListener` is the one place to hand the zoom back.
- **Android: rotation.** A framework `Dialog` does not survive the activity being recreated. A viewer is where people turn the phone, so `MermaidViewerView` is public too: a host can put it in its own `DialogFragment` or screen (open question 4).

A Compose host:
```kotlin
val row = rememberMermaidViewportState()
var open by remember { mutableStateOf<MermaidDiagram?>(null) }
Mermaid(message.text, isComplete = message.done, contentId = message.id, viewportState = row, onBackgroundTap = { open = it.diagram })
open?.let { diagram ->
    val viewer = remember(diagram) { MermaidViewportState(restoring = row.snapshot) }
    val close = { viewer.snapshot?.let(row::restore) ?: row.resetZoom(); open = null }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        MermaidViewer(diagram, onClose = close, source = message.text, viewportState = viewer)
    }
}
```

## 4. Order of work

Each step lands in this order: Kotlin commit, then Swift commit. Each commit includes its own tests, its API dump (`./gradlew updateKotlinAbi`; the regenerated `swift/api/*.swiftinterface`), its CHANGELOG lines (section 1.6) and its doc edits (README, docs/ios.md, the Android README, the iOS pan-and-zoom names table). Main stays green after every commit, because the two languages build and test separately.

| Step | What | Breaks | Tests it adds |
|---|---|---|---|
| 1. Style and option values into the cores | `MermaidColorScheme`, `MermaidSourceTheme`, `MermaidToken` (plain class), `MermaidColor`, `MermaidFont` and `registerFont`, `MermaidStyle` (with the presets), `MermaidAdaptation`, `MermaidAdaptationKind`, `MermaidOptions` (with the plain clock), `MermaidFit` (an open value: `WIDTH`, `READABLE`), `MermaidZoom` (moved with today's fields), `MermaidFailure`, `MermaidRenderException`; the Swift re-exports | imports (Kotlin); `MermaidFont.Named`; `MermaidOptions.timeZone` and Swift's `now`; `MermaidFit` is no longer an enum | The style's core-only tests move to merfolk-core and MerfolkCoreTests, so they run on Linux. A Java test in merfolk-core (`MermaidTokenJavaTest.java`) builds tokens and a style. Robolectric `FontRegistryTest`: a registered typeface is measured, registering again empties the cache, an unknown name falls back. `MermaidOptionsTest` in both languages: the Gantt today line through `timeZoneId` equals the old `TimeZone` path (goldens unchanged), and an unknown id is UTC. |
| 2. Diagram, state and geometry into the cores | `MermaidStrings` (Kotlin's `roleDescription` takes a `MermaidElement`), `MermaidDiagram` (data, the `drawing` slot, the extensions), `MermaidState.diagram`, `MermaidElementKind`, `MermaidElement.bounds`, `MermaidBounds` (Swift gets it), `MermaidTapEvent` (`Double` `x` and `y`, `viewBounds`), `MermaidViewport` (Swift names), `MermaidViewportSnapshot` (core, `Double` fields); `tapTolerance`, Compose's `contentId` position, Compose's `Double` scales | imports; Java spellings; the geometry names; the snapshot's fields and Codable keys | `MermaidBoundsTest` in both cores. Conversions: `toRectF`, `toRect`, `cgRect`. The Swift snapshot's Codable round trip with the new keys. A Java test calling `MermaidDiagrams.renderBlocking` and `bitmapBlocking`. The existing tap and hit-test tests are updated to the new fields. The headless goldens stay unchanged, which proves the drawing extensions are a move. |
| 3a. The gesture value | `gestures`, `doubleTap`, `INLINE` and `FIXED`; `MermaidUIView.zoom`; `.mermaidZoom(_:)`; Android `PAN`; screen-reader scroll whatever the gestures | `isEnabled`; the four iOS properties; the two SwiftUI modifiers | `DiagramViewportTest` and `ZoomTests`: the range for each `gestures`, and narrowing returns to the fit. Demo `ListScrollTest`: with `PAN`, a sideways drag pans a wide diagram and the list stays still (**the regression test for the unreachable diagram**); with `NONE`, the drag scrolls the list. `MermaidViewContentTest`: with `doubleTap` false an element tap fires before the timeout, and quick scale is off. `MermaidUIViewTests`: with `NONE`, `isScrollEnabled` is false and the pinch recognizer is disabled; with `doubleTap` false the tap does not require the double tap's failure. A SwiftUI test that an inner `.mermaidZoom` replaces an outer one whole. |
| 3b. Two-finger pan | `pan`, `TWO_FINGERS` | none (additive) | Demo `ListScrollTest` and `MermaidComposeZoomTest`: on a zoomed wide diagram a one-finger drag in any direction scrolls the list, a two-finger drag pans, and a pinch zooms; fingers landing 0, 50 and 100 ms apart. `MermaidUIViewTests`: the recognizer settings. A manual check on an iPhone and an iPad (XCUITest has no two-finger drag). |
| 3c. Contain fit | `MermaidFit.CONTAIN`, `VIEWER` | none (additive) | `DiagramViewportTest` and `ZoomTests`: a small diagram rests at 2×, capped by `maxScale`; a large one rests at fit; an unbounded axis; the double-tap stops with contain. `DiagramFitTest`: the contain size. A golden of a small diagram under `VIEWER` at phone size, on both platforms. |
| 4. Taps on empty space and long presses | `MermaidPressEvent`; `onBackgroundTap` and `onLongPress` on all four; Android `performClick` and long press; the accessibility actions | Android: a click listener hears background taps; a long hold is a long press while something listens | `MermaidViewContentTest`: a background tap calls `onBackgroundTap` and the click listener, not `onTap`; a long press calls `onLongPress` with the element, then the long-click listener, then neither a tap nor a pan; with nothing listening a long hold is a tap; the host node's actions appear only with a handler, and TalkBack's `ACTION_CLICK` and `ACTION_LONG_CLICK` call them. Demo: a context menu registered on the `RecyclerView` opens. `MermaidSemanticsTest`: `onClick` and `onLongClick` semantics and `longClick()`. `MermaidUIViewTests`: the recognizer exists only with `onLongPress`, and the VoiceOver custom action exists only with `onBackgroundTap`. Demo UI test: a cell's `UIContextMenuInteraction` still opens when `onLongPress` is nil. |
| 5. A given diagram, and the Kotlin snapshot | `setDiagram` (Android, UIKit); `MermaidView(diagram:)`; Compose `Mermaid(state)` stable; `viewportSnapshot` and `restoreViewport` on `MermaidView`; `MermaidViewportState(restoring)`, `snapshot` and `restore`; `toBundle` and `fromBundle` | none (additive) | `setDiagram` shows `Ready` on the same frame with `renderCount` 0, and a later `setSource` replaces it (both platforms). A snapshot from one `MermaidView` restored on another gives the same scale and centre. Demo `MermaidViewportStateTest`: snapshot and restore. The `Bundle` round trip, and an invalid bundle gives null. The UIKit restore rules (invalid dropped, waits for a diagram) mirrored on Android. |
| 6. SwiftUI keeps to a stated height | `.mermaidMaxHeight(_:)` per section 3.4 (as decided); `CONTAIN` filling a finite proposal comes with step 3c | none (additive) | `MaxHeightTests`: `.mermaidMaxHeight(200)` is 200 tall and a tall diagram pans inside, in a `VStack` and in a `ScrollView`; a shorter diagram keeps its own height; nil removes the cap; an inner modifier overrides an outer one. `RowHeightTests` (`List`, `LazyVStack`) unchanged. The demo's slow-machine list test and its host UI tests (`UIHostingConfiguration` cells, a `UIHostingController` in a table cell) unchanged. |
| 7. The viewers | `MermaidViewer` (Compose, SwiftUI), `MermaidViewerController`, `MermaidViewerView`, `MermaidViewerDialog`; the new `MermaidStrings` | none (additive) | Each viewer shows the given diagram with `renderCount` 0. Each starts from a snapshot and hands it back on close, on back (Android) and on dismissal from code (iOS). Copy puts the source on the clipboard. Share appears only when given. `asAuthored` renders as authored, keeps the given diagram on failure, and starts at the fit. The bar's accessibility labels. Light and dark goldens of the viewer (Compose golden test, iOS `ViewGoldenTests`). merfolk-compose's dependencies are unchanged in review. |

**Public names that break** are the ones listed in section 1.6: steps 1, 2, 3a and 4 (step 6 became an addition when section 3.4 was decided). All of them are recorded under "Changed since the development snapshots: the view API's shape" in `CHANGELOG.md`, in the commit that breaks them. 0.1.0 is not released yet, so they are listed against the development snapshots, like the other sections there.

**API dumps.**
- `kotlin/merfolk-core/api/merfolk-core.api` gains every moved type under `com/makeramen/merfolk/core/`, plus `MermaidGestures`, `MermaidPan`, `MermaidPressEvent` and `MermaidViewportSnapshot`.
- `merfolk-android.api` loses them. It gains the `MermaidDiagrams` and `MermaidValues` file classes, `MermaidConfiguration.registerFont`, `MermaidView`'s new members, `MermaidViewerView` and `MermaidViewerDialog`.
- `merfolk-compose.api` gets the new `Mermaid` parameters and order, `MermaidViewportState`'s `Double` members and its snapshot, `MermaidViewer` and the `toRect` file class.
- `MerfolkCore.swiftinterface` gains the moved types.
- `MerfolkUIKit.swiftinterface` loses them. It shows `@_exported import MerfolkCore`, the extensions, `zoom`, `onBackgroundTap`, `onLongPress`, `setDiagram` and `MermaidViewerController`.
- `MerfolkSwiftUI.swiftinterface` shows the one `.mermaidZoom(_:)`, the two new modifiers, `.mermaidMaxHeight(_:)`, `MermaidView(diagram:)` and `MermaidViewer`.

## 5. Open questions for the owner

1. **Should a tap or long press that merfolk has no handler for pass through to the row?**
   - On iOS and in Compose, the view could decline the touch when nothing listens, and a cell's selection or an outer `clickable` would fire.
   - The Android View cannot decline: it must take `ACTION_DOWN` before it knows. It could only imitate this by calling the nearest clickable ancestor.
   - **Recommendation: not now.** The explicit hooks behave the same on all four views. Pass-through can be added later without a break, because it would apply only while no handler is set.
2. **Should `MermaidAdaptation` and `MermaidSourceTheme` become open values in the same move?** `MermaidAdaptation` has grown once already (`TRANSCRIPT`), and the styling review proposes a three-way source-style policy that may replace `MermaidSourceTheme`.
   - **Recommendation:** convert `MermaidAdaptation` in step 1, where it costs one class. Leave `MermaidSourceTheme` until the styling decision. Keep `MermaidColorScheme` an enum, since automatic, light and dark is a closed set.
3. **Should the Swift modules re-export with `@_exported import`?** It is an underscored attribute, though widely used. The alternative is that every iOS host adds `import MerfolkCore`.
   - **Recommendation: re-export.** No host changes its imports, and CI's interface check would catch a toolchain that changes the attribute.
4. **Should the Android viewer survive rotation by itself?** A `DialogFragment` would, but needs androidx.fragment, a new dependency for merfolk-android.
   - **Recommendation:** ship `MermaidViewerDialog` and the public `MermaidViewerView`, with a recipe for putting the view in a host's own `DialogFragment`. No new dependency.
5. **Should custom fonts on Android go through a registry?** The registry is process-wide state, and adds a second line of host code for a custom font: `registerFont`, then `Named(name)`. The alternative is an Android-only `MermaidFont` subclass that holds the `Typeface`, which makes Kotlin's `MermaidFont` an open type and unlike Swift's.
   - **Recommendation: the registry.** The name is already the cache key, and the registry makes "one name, one typeface" true by construction. It also matches how iOS resolves `.named(_:)`.

## History

- 2026-11-29T23:26-08:00: proposed.
- 2026-11-29T23:39-08:00: accepted; the five open questions settled on their recommendations (the owner may reopen any).
- 2026-11-30T00:11-08:00: step 1 landed. Two changes to the plan: `MermaidStrings` moves in step 2, not step 1, because Kotlin's `roleDescription(element)` takes a `MermaidElement`, which moves then; and Swift's `MermaidOptions(adaptation:now:timeZone:)` takes `timeZone: TimeZone? = nil`, so the `Date` form, like the core's, reads the device's zone when the view renders unless given one.
- 2026-11-30T00:55-08:00: section 3.4: building step 6 showed that the rule as written breaks `List` rows whose diagrams arrive while hidden, and that a stack offers the view only its share; step 6 is on hold for a decision.
- 2026-11-30T00:54-08:00: section 3.4 decided: today's SwiftUI sizing stays the default; `.mermaidMaxHeight(_:)` caps the view, and the contain fit fills a finite proposal. Step 6 becomes that modifier.
- 2026-11-30T01:04-08:00: step 2 landed (the diagram, state and geometry values in the cores). Two changes to the plan. iOS hosts anchor popovers and highlights with `CGPoint` and `CGRect`, so MerfolkUIKit gives every point and rectangle of the moved values its CoreGraphics form, under the name it had before (`event.location`, `event.viewFrame`, `event.frame`, `event.labelFrame`, `element.frame`, `element.labelFrame`, `viewport.visibleRect`, `snapshot.center`, `MermaidViewportSnapshot(scale:center:)`), beside `bounds.cgRect` and `MermaidBounds(rect)`; code that reads them compiles with the same meaning, and the shared names are the `MermaidBounds` and `Double` ones (sections 1.2 and 1.4). Kotlin's snapshot comes with its `Bundle` conversions now, as step 2's scope asked, while `MermaidView.viewportSnapshot`, `restoreViewport` and the Compose state's `snapshot` and `restore` stay in step 5. As planned, the `drawing` slot is opaque to the cores; it holds a small internal value on each platform (`DiagramDrawing`: the renderer's preparation and the measurer a headless render used), so one slot keeps both, and Swift's `MermaidDiagram` takes it at init.
- 2026-11-30T01:27-08:00: step 3c landed (the contain fit and `MermaidZoom.VIEWER`), before step 3a, so `VIEWER` is today's `MermaidZoom` with `fit = CONTAIN` and every other field at its default; it takes the gesture fields' viewer values (section 2.2) when step 3a adds them. One change to the plan: Swift gets its `MermaidZoom` value now, in `MerfolkCore`, with Kotlin's fields of today (`fit`, `minTextSize`, `maxScale`, `isEnabled`), the three presets and the constants, so both languages name `containMaxScale` and `.viewer`; `MermaidUIView` and the SwiftUI modifiers still take their own properties, and step 3a makes them take the value. Both languages also gain `INLINE` and the `DEFAULT_MIN_TEXT_SIZE` and `DEFAULT_MAX_SCALE` constants of section 2.1. With the contain fit the SwiftUI view fills a finite proposed height (section 3.4, "Decided"), and `MermaidUIView.sizeThatFits(_:)` takes a given height the same way, a height of 0 or none being unbounded.
- 2026-11-30T01:34-08:00: step 6 landed: `.mermaidMaxHeight(_:)` caps a SwiftUI `MermaidView` at min(the diagram's height, the cap), whatever height SwiftUI proposes, and the placeholder is given the capped height; with no cap the sizing is today's. Under the contain fit the cap also bounds the box it fills, so the diagram fits whole in min(proposed height, cap). `MaxHeightTests` adds the section 3.4 tests; `RowHeightTests`, the slow-machine list test, and the table and `UIHostingConfiguration` host tests pass. The `UIHostingController` host test fails in about half the runs on a busy machine (12 flings stop with row 29 not wholly on screen), on main without this step as well (5 of 10 runs; 6 of 9 with it), so that failure is not the sizing; with no cap, the view's sizes are the same as before. Section 4's table now shows step 6 as an addition.
- 2026-11-30T04:22-08:00: step 5 landed (a given diagram, and the snapshot on Kotlin), Kotlin then Swift. A given diagram is one more state of the render loop's `Applied` type (`Given`), with no source pending and no request, so a restart, an attach or a new width has nothing to render; and it starts a new stream, so a render still in flight for an older source is no longer current and changes nothing. Three changes to the plan. Compose's `Mermaid(state)` resets the zoom for a diagram from other content, as `setDiagram` does: another diagram object, unless both come from one source's stream (the same lineage), so a hoisted `rememberMermaidState` keeps its zoom as it streams. On Kotlin a restore with `MermaidGestures.PAN` puts back the centre at the initial zoom, as step 3a made the saved state do, and is dropped only with `NONE` (iOS still drops one with zoom off, until its step 3a). And `MermaidView`'s restore, from saved state or `restoreViewport`, is put back again at a new size until the next move, as Compose's and iOS's were, since a viewer's diagram can arrive before its view's final size.
- 2026-11-30T04:25-08:00: step 3a landed (the gesture value: `MermaidGestures`, `gestures` and `doubleTap`, `MermaidUIView.zoom` and one `.mermaidZoom(_:)`). Until step 3b adds `pan`, the order is `MermaidZoom(fit, minTextSize, gestures, doubleTap, maxScale)`; 3b puts `pan` after `gestures`, which turns an old positional `doubleTap` into a type error, not a silent change. Four choices the plan left open. `MermaidUIView`'s private viewport is `diagramTransform`, not `transform`, which `UIView` already has. A saved or restored zoom is put back unless the gestures are `NONE` (with `PAN`, at the rest scale), on all four views; before, both platforms dropped it with zoom off. iOS's `MermaidViewport.minScale` and `maxScale` are the range the gestures allow, as Android's were (with zoom off iOS gave the pinch range). And with `PAN` on the Android View a second finger is no pinch: the first finger goes on with its drag, and if it lifts the drag follows the one left. On iOS 26.2 the scroll view's pinch recognizer after `.none` and back to `.panAndZoom` is a new object (UIKit makes one when the zoom bounds differ again), so the view sets it after every change of the bounds, not once.
- 2026-11-30T05:24-08:00: step 4 landed (taps on empty space and long presses: `MermaidPressEvent`, `onBackgroundTap` and `onLongPress` on all four views, `MermaidStrings.backgroundTapAction`), Kotlin then Swift. Five choices the plan left open. Compose's long press is a detector of its own, not `detectTapGestures(onLongPress = …)`: that one fires however far the finger has moved inside the composable and with two fingers down, and on a double tap's held second press it also fires the first tap. Once it fires it consumes the rest of the touch, which cancels the tap, the drags and a `LazyColumn`; the pinch and the hold on View parents (`shareDragsWithViewParent`) read a flag so the rest neither zooms nor lets a `RecyclerView` take it. On every view the second press of a double tap (with the double tap on) is no long press: the View ignores a long press that is not still the pending one-finger gesture, Compose skips a press that comes within the double-tap timeout, and iOS's recognizer does not receive a touch whose `tapCount` is 2. The View ends the gesture after a long press as it does for new content (`Gesture.Lost`), with the parent held back. A TalkBack click on an element also calls `performClick()`, as a tap on it does. And iOS's `MermaidPressEvent` has `location` and `viewFrame`, as the tap event does. TalkBack itself was not run: tests check that with the view clickable every element node stays focusable on its own (ExploreByTouchHelper's; Compose's are unmerged leaves) and only the view's node carries the summary. On iOS 26.2 a cell's `UIContextMenuInteraction` also opened with the long-press recognizer always attached, so attaching it only with `onLongPress` is what keeps a long hold a tap with nothing listening, rather than what lets the menu open.
- 2026-11-30T06:38-08:00: step 7 landed (the full-screen viewers: Compose and SwiftUI `MermaidViewer`, `MermaidViewerController`, `MermaidViewerView` and `MermaidViewerDialog`, and `MermaidStrings.close`, `copySource` and `share`), Kotlin then Swift, with the demos' lists opening a row's diagram on a tap on its empty space. The signatures are section 3.5's. Four choices the plan left open. The glyphs and the bar's colours are `ViewerChrome` and `ViewerGlyph` in merfolk-android's internal tier, and a package-tier `ViewerChrome` in MerfolkUIKit for the two iOS viewers; a bar's colour falls back to white or black when the style's background is clear. Compose's share slot is the host's composable as designed, so Compose draws only the close and copy glyphs; the Android View draws all three. With `asAuthored` the Compose and SwiftUI viewers keep a zoom state of their own and reset the host's, so it hands nothing back, and a viewer given no source ignores `asAuthored`. In SwiftUI a tap on the viewer's empty space opens nothing and `.mermaidMaxHeight` does not apply, even when the cover inherits the row's modifiers. The package's iOS tests run with no `UIApplication`, so presenting and dismissing are tested in a new hosted test target in the demo, `MerfolkDemoTests`. The Android size baseline was behind before this step (merfolk-compose's classes +29.8%); it now records the earlier steps and the viewers (+53 KB merfolk-android, +59 KB merfolk-compose).
- 2026-11-30T06:45-08:00: step 3b landed (the two-finger pan: `MermaidPan`, `MermaidZoom.pan` and `withPan`), Kotlin then Swift, as section 2.5's "Two fingers" row says. Four things the plan did not say. Compose's `detectTapGestures` has no touch slop: a swipe that nothing consumed was a tap, and two were a double tap that zoomed, which every one-finger swipe is in this mode (and was before, with `NONE` or across a list on a diagram that does not pan sideways); `Mermaid()` now has a tap detector of its own that drops a press past the touch slop, as the View's `GestureDetector` does. In Compose the finger left after a two-finger move does nothing (the View's keeps panning). On iOS a pan with no touches (trackpad or mouse-wheel scrolling on iPad, which `minimumNumberOfTouches` may not hold back) follows the one-finger rules, so it cannot take every vertical scroll from the list; that is untested on an iPad. And risks 1 and 7, measured on the API 36 emulator with the second finger landing 0, 50 and 100 ms after the first (demo `ListScrollTest`, the table in the Android README's "Two fingers"): the diagram pans in every case but one, a first finger already moving up past the touch slop (8 dp) before the second lands, at 50 and 100 ms with a 750 px/s drag. Then a `RecyclerView` keeps the drag to the end (313 and 351 px, the diagram still), and a `LazyColumn` scrolls 13 and 50 px, stops with no fling, and the diagram pans the rest. The same race on iOS follows UIKit's rules (the list's pan, once begun, keeps the touch) but is not checked with real touches: XCUITest has no two-finger drag, so `MermaidUIViewTests` checks the recognizer settings and the rule for when the pan begins. The manual check on an iPhone and an iPad (section 4) is still to do.
- 2026-11-30T07:15-08:00: section 3.5: the viewers keep a 16 dp (16-point) margin around the diagram, which the contain fit is computed inside: on a phone a tall flowchart's nodes and shadows touched the screen's edges.
- 2026-12-01T01:50-08:00: the iOS two-finger pan checked with real two-finger touches on an iOS 26.2 simulator (risks 1 and 5). XCUITest has no two-finger drag; the demo's `MerfolkDemoTwoFingerUITests` sends them through XCTest's private event synthesis (`XCSynthesizedEventRecord`, one `XCPointerEventPath` per finger), from one file of its UI-test target that skips the tests on an Xcode without it. They found one bug: a `UITableView`'s pan took two-finger drags up from the diagram, with the fingers landing together or the first one still (the list scrolled 263 to 269 pt, the diagram stayed), because the list's pan tracks the touches from the first finger down and reached its slop first. A collection view list of SwiftUI rows did not. `DiagramScrollView.gestureRecognizerShouldBegin` now holds an enclosing scroll view's pan back while two or more touches are down, all on the diagram, the iOS counterpart of the View's hold-back at `ACTION_POINTER_DOWN`. The race of risk 1 then comes out as on Android's `RecyclerView`: a first finger moving up 19 or 38 pt before the second lands leaves the drag to the list, and every other case pans the diagram (docs/ios.md, "Two fingers", has the table). Trackpad scrolling on an iPad simulator (`XCUICoordinate.scroll(byDeltaX:deltaY:)`, risk 5) reaches the pan recognizer however many touches it needs, and the one-finger rules decide, as step 3b made them; the manual check on a real iPad with a trackpad is still to do.
- 2026-12-01T02:16-08:00: section 3.5, from the second pass over implicit state machines (its items V7 and V8):
  - The layout as authored is one value on all four viewers. It is laid out again for a new font, and on iOS for a new text size, with the last one kept on screen meanwhile.
  - It hands nothing back after a failure.
  - On iOS a render in flight stops when the viewer goes.
  - The UIKit viewer goes back when it was pushed, and its `onClose` has one latch fed by every way out.
