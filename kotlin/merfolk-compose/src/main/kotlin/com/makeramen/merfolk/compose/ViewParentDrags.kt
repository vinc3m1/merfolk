package com.makeramen.merfolk.compose

import android.view.View
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.makeramen.merfolk.android.DiagramViewport

/**
 * Shares one-finger drags with a scrolling View around the composition (a RecyclerView whose rows are
 * ComposeViews, a ViewPager), as MermaidView does with its parent. A View list takes a drag as soon as
 * it passes the touch slop, before Compose sees that move, so Compose's own rule (hold the View
 * parents back once a move is consumed) comes too late: a zoomed diagram never got a vertical drag.
 * So, while the diagram can pan with one finger ([oneFinger]), the View parents are held back from the
 * first touch, and from a second finger on when [twoFingers] (two fingers pinch, or pan with the
 * two-finger pan); a drag the diagram cannot take ([DiagramViewport.dragOwner] says the parent's), or
 * a vertical one that has reached the diagram's edge, lets them go. Without [oneFinger] (the
 * two-finger pan) a one-finger drag is never held: the list may take it before a second finger lands. Compose holds them again after
 * every move it consumes, inside the same dispatch, so the release is posted to run after it: the
 * list takes the drag from the next move. Inside a Compose list this changes nothing: no View parent
 * takes drags there, and the diagram's edge hands the drag on by nested scroll. On with [pans] (the
 * gestures pan). Once [longPressed] says the touch turned into a long press, its rest is the diagram's:
 * the parents stay held back. [viewport] gives the diagram's viewport now; [key] is what it reads that
 * can change (the viewport state).
 */
internal fun Modifier.shareDragsWithViewParent(
    view: View,
    key: Any?,
    pans: Boolean,
    oneFinger: Boolean,
    twoFingers: Boolean,
    longPressed: () -> Boolean,
    viewport: () -> DiagramViewport,
): Modifier =
    if (!pans) {
        this
    } else {
        pointerInput(view, key, oneFinger, twoFingers) {
            val release = Runnable { view.parent?.requestDisallowInterceptTouchEvent(false) }
            fun hold() = view.parent?.requestDisallowInterceptTouchEvent(true)
            awaitEachGesture {
                // The initial pass: before the diagram's own drags and pinch see the event.
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val start = viewport()
                var held = oneFinger && (start.overflowsHorizontally || start.overflowsVertically)
                if (held) hold()
                var owner = DiagramViewport.Drag.UNDECIDED
                var lastY = down.position.y
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pressed = event.changes.count { it.pressed }
                    if (pressed == 0) break
                    if (longPressed()) {
                        // The long press holds the parents back itself; nothing lets them go.
                        held = true
                        owner = DiagramViewport.Drag.HORIZONTAL
                        continue
                    }
                    if (pressed >= 2 && twoFingers) {
                        // A pinch (or a two-finger pan) is the diagram's, and so is the finger left after it.
                        if (!held) hold()
                        held = true
                        owner = DiagramViewport.Drag.HORIZONTAL
                        continue
                    }
                    val change = event.changes.firstOrNull { it.id == down.id } ?: continue
                    val p = change.position
                    if (held && owner == DiagramViewport.Drag.UNDECIDED) {
                        owner = viewport().dragOwner((p.x - down.position.x).toDouble(), (p.y - down.position.y).toDouble(), viewConfiguration.touchSlop.toDouble())
                        if (owner == DiagramViewport.Drag.PARENT) {
                            view.post(release)
                            held = false
                        }
                    } else if (held && owner == DiagramViewport.Drag.VERTICAL) {
                        // A finger moving up (dy < 0) brings in what is below: at that edge, the list's.
                        val dy = p.y - lastY
                        if (dy != 0f && !viewport().canPanVertically(if (dy < 0f) 1 else -1)) {
                            view.post(release)
                            held = false
                        }
                    }
                    lastY = p.y
                }
            }
        }
    }
