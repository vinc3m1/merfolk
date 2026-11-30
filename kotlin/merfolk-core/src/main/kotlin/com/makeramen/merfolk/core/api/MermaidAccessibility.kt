package com.makeramen.merfolk.core

// How a screen reader meets a diagram in its view: stable tier. A pure value; the views do the work.
// Port changes line by line to MermaidAccessibility.swift.

/**
 * How a screen reader (TalkBack, VoiceOver) meets a diagram in its view (list defaults design,
 * section 2). Either way the diagram is announced by its `accTitle` (or frontmatter title), else its
 * summary (`Pie chart, 3 slices`), with its `accDescr` as the description, and a diagram larger than
 * its view can be moved with the screen reader's scroll actions.
 *
 * An open value, not an enum: a later version may add modes, so a `when` over it keeps an `else`
 * branch. Hosts use the constants; equal by [id].
 *
 * @property id the mode's name: `elements` or `summary`.
 */
public class MermaidAccessibility private constructor(public val id: String) {
    override fun equals(other: Any?): Boolean = other is MermaidAccessibility && id == other.id

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = id

    public companion object {
        /**
         * Every element (node, edge, participant, slice, …) is a screen-reader stop of its own, in
         * reading order, with its label and role, activated as a tap on it; focusing one pans it into
         * view. The default, and what a full-screen viewer uses.
         */
        @JvmField
        public val ELEMENTS: MermaidAccessibility = MermaidAccessibility("elements")

        /**
         * The diagram is one stop: its summary, with the action that opens it (the tap on empty space,
         * "Open", while there is an `onBackgroundTap`), its long press while there is an `onLongPress`,
         * and the zoom actions while the gestures zoom. Its elements are not stops, so a long chat is not
         * a long swipe through every node; an element's `onTap` is then out of a screen reader's reach,
         * and "Open" (to a viewer showing the elements) is the way in. For list rows.
         */
        @JvmField
        public val SUMMARY: MermaidAccessibility = MermaidAccessibility("summary")
    }
}
