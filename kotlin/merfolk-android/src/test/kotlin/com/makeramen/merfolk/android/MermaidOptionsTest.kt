package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.ColorRef
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.PathCommand
import com.makeramen.merfolk.core.TestTextMeasurer
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

// MermaidOptions' clock on Android: a zone id reads as the TimeZone it names, when the view renders,
// so the Gantt today line is where the TimeZone path drew it; an id Android does not know is UTC.
// MerfolkUIKit's MermaidOptionsTests checks the same on iOS.
class MermaidOptionsTest {
    private val measurer = TestTextMeasurer()
    private val style = MermaidStyle()
    private val phone = MermaidLayoutTarget.of(358.0, MermaidAdaptation.ADAPTIVE, 11.0)
    private val gantt = "gantt\n  dateFormat YYYY-MM-DD\n  todayMarker on\n  section Build\n  Parser :a1, 2024-05-14, 2d\n" +
        "  Renderer :after a1, 3d\n"

    /** 2024-05-16T23:00:00Z: already 17 May east of UTC+1. */
    private val late = 1715900400000L
    private val zones = listOf("UTC", "Europe/Berlin", "America/Los_Angeles", "Asia/Kolkata", "Pacific/Kiritimati", "Pacific/Chatham")

    private fun ready(result: RenderResult): MermaidDiagram = (result as RenderResult.Ready).diagram

    /** The x of the today line in a render of [gantt] for [target]. */
    private fun todayLine(target: MermaidLayoutTarget): Double {
        val d = ready(RenderPipeline.renderComplete(gantt, measurer, style, target = target))
        val stack = ArrayDeque(d.scene.ops)
        while (stack.isNotEmpty()) {
            when (val op = stack.removeFirst()) {
                is DrawOp.Group -> stack.addAll(op.ops)
                is DrawOp.Path -> if (op.stroke?.color == ColorRef.Token("todayLineColor")) return (op.commands[0] as PathCommand.MoveTo).x
                else -> {}
            }
        }
        throw AssertionError("no today line for $target")
    }

    @Test
    fun aZoneIdIsTheTimeZoneItNames() {
        for (id in zones) {
            val zone = TimeZone.getTimeZone(id)
            assertEquals(id, zone.id)
            assertEquals(id, phone.withClock(late, zone), MermaidOptions(now = late, timeZoneId = id).target(358.0, 11.0))
            // The TimeZone overload keeps the zone's id.
            assertEquals(id, MermaidOptions(now = late, timeZoneId = id), MermaidOptions().withNow(late, zone))
        }
    }

    @Test
    fun theGanttTodayLineThroughAZoneIdIsWhereTheTimeZoneDrewIt() {
        val lines = zones.map { id ->
            val line = todayLine(MermaidOptions(now = late, timeZoneId = id).target(358.0, 11.0))
            assertEquals(id, todayLine(phone.withClock(late, TimeZone.getTimeZone(id))), line, 0.0)
            line
        }
        // The zone moves the line: 23:00 in UTC is the next morning in Kiritimati (UTC+14).
        assertNotEquals(lines[zones.indexOf("UTC")], lines[zones.indexOf("Pacific/Kiritimati")], 0.0)
    }

    @Test
    fun anUnknownZoneIdIsUtc() {
        val utc = TimeZone.getTimeZone("UTC")
        for (id in listOf("Mars/Olympus_Mons", "", "not a zone")) {
            assertEquals(id, phone.withClock(late, utc), MermaidOptions(now = late, timeZoneId = id).target(358.0, 11.0))
        }
        assertEquals(todayLine(phone.withClock(late, utc)), todayLine(MermaidOptions(now = late, timeZoneId = "Mars/Olympus_Mons").target(358.0, 11.0)), 0.0)
    }

    @Test
    fun noZoneIdIsTheDevicesZoneWhenTheViewRenders() {
        val saved = TimeZone.getDefault()
        try {
            val options = MermaidOptions(now = late)
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))
            assertEquals(phone.withClock(late, TimeZone.getTimeZone("Asia/Kolkata")), options.target(358.0, 11.0))
            // Made before the zone changed, read after it: the device's zone at render time.
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            assertEquals(phone.withClock(late, TimeZone.getTimeZone("America/Los_Angeles")), options.target(358.0, 11.0))
        } finally {
            TimeZone.setDefault(saved)
        }
        // No clock, no zone read.
        assertEquals(phone, MermaidOptions(timeZoneId = "Asia/Kolkata").target(358.0, 11.0))
        assertNotNull(MermaidOptions(MermaidAdaptation.AS_AUTHORED, late).target(358.0, 11.0))
    }
}
