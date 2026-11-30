package com.makeramen.merfolk.demo

import android.app.Instrumentation
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent

/**
 * Real touch input in screen pixels, injected through the instrumentation so it goes through the
 * whole window, parent and nested-scrolling path a finger would.
 */
class Touch(private val instrumentation: Instrumentation) {
    private fun event(down: Long, time: Long, action: Int, points: List<FloatArray>): MotionEvent {
        val properties = Array(points.size) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(points.size) { i ->
            MotionEvent.PointerCoords().apply {
                x = points[i][0]
                y = points[i][1]
                pressure = 1f
                size = 1f
            }
        }
        return MotionEvent.obtain(down, time, action, points.size, properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
    }

    private fun send(e: MotionEvent) {
        instrumentation.sendPointerSync(e)
        e.recycle()
    }

    fun tap(x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        send(event(t, t, MotionEvent.ACTION_DOWN, listOf(floatArrayOf(x, y))))
        send(event(t, t + 40, MotionEvent.ACTION_UP, listOf(floatArrayOf(x, y))))
    }

    fun doubleTap(x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        send(event(t, t, MotionEvent.ACTION_DOWN, listOf(floatArrayOf(x, y))))
        send(event(t, t + 30, MotionEvent.ACTION_UP, listOf(floatArrayOf(x, y))))
        val t2 = t + 120
        send(event(t2, t2, MotionEvent.ACTION_DOWN, listOf(floatArrayOf(x, y))))
        send(event(t2, t2 + 30, MotionEvent.ACTION_UP, listOf(floatArrayOf(x, y))))
    }

    /** One finger from ([x0], [y0]) to ([x1], [y1]) over [durationMs], then held still before lifting when [hold]. */
    fun swipe(x0: Float, y0: Float, x1: Float, y1: Float, durationMs: Long = 300, steps: Int = 20, hold: Boolean = false) {
        val t = SystemClock.uptimeMillis()
        send(event(t, t, MotionEvent.ACTION_DOWN, listOf(floatArrayOf(x0, y0))))
        for (i in 1..steps) {
            val f = i.toFloat() / steps
            send(event(t, t + durationMs * i / steps, MotionEvent.ACTION_MOVE, listOf(floatArrayOf(x0 + (x1 - x0) * f, y0 + (y1 - y0) * f))))
        }
        var end = t + durationMs
        if (hold) {
            // Still for a while, so the release has no fling velocity.
            for (i in 1..5) send(event(t, end + 40L * i, MotionEvent.ACTION_MOVE, listOf(floatArrayOf(x1, y1))))
            end += 200
        }
        send(event(t, end + 10, MotionEvent.ACTION_UP, listOf(floatArrayOf(x1, y1))))
    }

    /**
     * One finger down at ([x], [y]), still while [hold] runs (past the long-press timeout, say: real
     * time for a View, the compose rule's clock for Compose, whose timeouts run on it under test), then
     * moved by ([dx], [dy]) over 300 ms, held still and lifted.
     */
    fun holdThenDrag(x: Float, y: Float, dx: Float = 0f, dy: Float = 0f, steps: Int = 20, hold: () -> Unit) {
        val t = SystemClock.uptimeMillis()
        send(event(t, t, MotionEvent.ACTION_DOWN, listOf(floatArrayOf(x, y))))
        hold()
        val start = SystemClock.uptimeMillis()
        var end = start
        if (dx != 0f || dy != 0f) {
            for (i in 1..steps) {
                val f = i.toFloat() / steps
                send(event(t, start + 300L * i / steps, MotionEvent.ACTION_MOVE, listOf(floatArrayOf(x + dx * f, y + dy * f))))
            }
            for (i in 1..5) send(event(t, start + 300 + 40L * i, MotionEvent.ACTION_MOVE, listOf(floatArrayOf(x + dx, y + dy))))
            end = start + 500
        }
        send(event(t, end + 10, MotionEvent.ACTION_UP, listOf(floatArrayOf(x + dx, y + dy))))
    }

    /**
     * Two fingers [gap] px apart side by side, the first at ([x], [y]), dragged together by ([dx],
     * [dy]) over [durationMs] once both are down. The second lands [lagMs] after the first: until then
     * the first holds still, or, when [firstMoves], it is already moving at the drag's speed (as a
     * finger that lands first and goes straight on). Lifted [hold] (still for a while, so nothing
     * flings) or straight from the move (so a list that still owned the drag would fling).
     */
    fun twoFingerDrag(
        x: Float, y: Float, dx: Float, dy: Float, lagMs: Long, firstMoves: Boolean = false, gap: Float = 200f,
        durationMs: Long = 400, steps: Int = 20, hold: Boolean = true,
    ) {
        val t = SystemClock.uptimeMillis()
        val vx = dx / durationMs
        val vy = dy / durationMs
        // Where the first finger is when the second lands.
        val x0 = if (firstMoves) x + vx * lagMs else x
        val y0 = if (firstMoves) y + vy * lagMs else y
        send(event(t, t, MotionEvent.ACTION_DOWN, listOf(floatArrayOf(x, y))))
        // Moves every 10 ms until the second finger lands.
        var at = 10L
        while (at < lagMs) {
            val px = if (firstMoves) x + vx * at else x
            val py = if (firstMoves) y + vy * at else y
            send(event(t, t + at, MotionEvent.ACTION_MOVE, listOf(floatArrayOf(px, py))))
            at += 10
        }
        fun both(fx: Float, fy: Float) = listOf(floatArrayOf(fx, fy), floatArrayOf(fx + gap, fy))
        val landed = t + lagMs
        send(event(t, landed, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), both(x0, y0)))
        for (i in 1..steps) {
            val f = i.toFloat() / steps
            send(event(t, landed + durationMs * i / steps, MotionEvent.ACTION_MOVE, both(x0 + dx * f, y0 + dy * f)))
        }
        var end = landed + durationMs
        if (hold) {
            for (i in 1..5) send(event(t, end + 40L * i, MotionEvent.ACTION_MOVE, both(x0 + dx, y0 + dy)))
            end += 200
        }
        send(event(t, end + 10, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), both(x0 + dx, y0 + dy)))
        send(event(t, end + 20, MotionEvent.ACTION_UP, both(x0 + dx, y0 + dy).take(1)))
    }

    /**
     * Two fingers either side of ([cx], [cy]) on a horizontal line (a vertical one when [vertical]),
     * from [startSpan] apart to [endSpan] apart.
     */
    fun pinch(cx: Float, cy: Float, startSpan: Float, endSpan: Float, durationMs: Long = 400, steps: Int = 20, vertical: Boolean = false) {
        val t = SystemClock.uptimeMillis()
        fun points(span: Float) = if (vertical) {
            listOf(floatArrayOf(cx, cy - span / 2), floatArrayOf(cx, cy + span / 2))
        } else {
            listOf(floatArrayOf(cx - span / 2, cy), floatArrayOf(cx + span / 2, cy))
        }
        send(event(t, t, MotionEvent.ACTION_DOWN, points(startSpan).take(1)))
        send(event(t, t + 10, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), points(startSpan)))
        for (i in 1..steps) {
            val span = startSpan + (endSpan - startSpan) * i / steps
            send(event(t, t + 10 + durationMs * i / steps, MotionEvent.ACTION_MOVE, points(span)))
        }
        // Held still at the end span before lifting: the input pipeline resamples moves at the frame
        // rate and can extrapolate the last one past where the fingers stopped (seen as a 1 % larger
        // zoom on a busy emulator); identical points leave nothing to extrapolate.
        for (i in 1..3) send(event(t, t + 10 + durationMs + 16L * i, MotionEvent.ACTION_MOVE, points(endSpan)))
        val end = t + 70 + durationMs
        send(event(t, end, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), points(endSpan)))
        send(event(t, end + 10, MotionEvent.ACTION_UP, points(endSpan).take(1)))
    }
}
