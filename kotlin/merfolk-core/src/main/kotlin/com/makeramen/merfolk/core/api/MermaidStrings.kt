package com.makeramen.merfolk.core

// The words merfolk's views say: stable tier. Built from core values, so a later view on another
// platform says the same; the one instance a process uses is the UI module's
// `MermaidConfiguration.strings`. Port changes line by line to MermaidStrings.swift.

/**
 * The words merfolk's views give TalkBack (and the full-screen viewer's buttons, and the default
 * placeholder's "Drawing…"), in English by
 * default. Subclass it, override what you
 * translate or reword, and set `MermaidConfiguration.strings` (merfolk-android). Mirrored by
 * MerfolkCore's `MermaidStrings` in Swift.
 */
public open class MermaidStrings {
    /**
     * What a diagram is called when its source has no `accTitle` or `title`: by default the core's
     * English [DiagramSummary.text] (`Pie chart, 3 slices`). Build your own from its `type` and `counts`.
     */
    public open fun summary(summary: DiagramSummary): String = summary.text

    /**
     * An element's role description: `link` for an element with a `click` link (TalkBack then
     * announces it as one), else its role's English `displayName` (`slice`, `message`, `connection`).
     * MermaidView sets it as the virtual view's role description; Compose's `Mermaid()`, which has
     * no role description, puts it after the label in the element's content description
     * (`Stadium, node`). An empty string leaves the label alone.
     */
    public open fun roleDescription(element: MermaidElement): String = if (element.link != null) "link" else element.role.displayName

    /** What TalkBack says for a view whose source failed. */
    public open fun failure(failure: MermaidFailure): String = "Diagram error. ${failure.message}"

    /**
     * What a view shows beside its progress indicator, and TalkBack says once, while a render it asked
     * for has not come back after a second ([MermaidState.Placeholder.isDrawing]).
     */
    public open val drawing: String get() = "Drawing…"

    /** The accessibility action that zooms in. */
    public open val zoomIn: String get() = "Zoom in"

    /** The accessibility action that zooms out. */
    public open val zoomOut: String get() = "Zoom out"

    /**
     * The accessibility action that taps the diagram's empty space (the views' `onBackgroundTap`),
     * such as opening it full screen: TalkBack's click on the view itself. Name what your handler does.
     */
    public open val backgroundTapAction: String get() = "Open"

    /** The full-screen viewer's button that closes it. */
    public open val close: String get() = "Close"

    /** The full-screen viewer's button that copies the diagram's Mermaid source to the clipboard. */
    public open val copySource: String get() = "Copy source"

    /** The full-screen viewer's share button (shown when the host gives it a share action). */
    public open val share: String get() = "Share"
}
