package com.makeramen.merfolk.android

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The backstop's clock on a device (docs/design/2026-12-01-render-limits.md): the render thread's CPU
 * time, `Debug.threadCpuTimeNanos`, a system call read at one check of a render's Control in 64. What
 * a read costs here is logged under `merfolk-perf`, beside the wall clock's; the clock must move with
 * work on the thread and not with sleep. Mirrors MerfolkUIKitTests' RenderClockTests.
 *
 * Nothing here waits on the wall clock for the thread to get CPU time: a CI emulator shares its cores
 * with the host's other work, and on an emulator of one core with four busy processes beside it, a
 * thread busy for 50 ms of wall time got 3 to 10 ms of CPU. So the work is measured in the thread's
 * own time, with [PATIENCE_NANOS] as the only limit.
 */
@RunWith(AndroidJUnit4::class)
class RenderClockDeviceTest {
    @Test
    fun theRenderThreadsCpuTimeMovesWithWorkAndWhatAReadCostsIsLogged() {
        var sink = 0L
        repeat(20_000) { sink += ThreadCpuTime.now() + System.nanoTime() }
        val n = 200_000
        val c0 = System.nanoTime()
        val t0 = ThreadCpuTime.now()
        repeat(n) { sink += ThreadCpuTime.now() }
        val cpuRead = (System.nanoTime() - c0).toDouble() / n
        // The thread's own time for the reads: what a read costs the render, however long the thread waited for a CPU.
        val cpuReadOwn = (ThreadCpuTime.now() - t0).toDouble() / n
        val w0 = System.nanoTime()
        repeat(n) { sink += System.nanoTime() }
        val wallRead = (System.nanoTime() - w0).toDouble() / n
        Log.i(
            "merfolk-perf",
            "thread CPU time (Debug.threadCpuTimeNanos): %.0f ns a read (%.0f ns of the thread's own time); wall clock (System.nanoTime): %.0f ns a read; the backstop reads it at one check in %d"
                .format(cpuRead, cpuReadOwn, wallRead, RenderLimits.CPU_CHECK_INTERVAL),
        )
        // Busy until the thread's CPU time has moved 20 ms: it moves with work, and never by more than
        // the wall time it took (the thread's time, not the process's, which its other threads move too).
        val start = ThreadCpuTime.now()
        val wallStart = System.nanoTime()
        val giveUp = wallStart + PATIENCE_NANOS
        var busy = 0L
        while (busy < 20_000_000L && System.nanoTime() < giveUp) {
            repeat(1_000) { sink += System.nanoTime() and 1L }
            busy = ThreadCpuTime.now() - start
        }
        val wall = System.nanoTime() - wallStart
        // Asleep for 50 ms: it hardly moves.
        val before = ThreadCpuTime.now()
        Thread.sleep(50)
        val slept = ThreadCpuTime.now() - before
        Log.i("merfolk-perf", "thread CPU time: $busy ns busy in $wall ns of wall time, $slept ns in 50 ms asleep")
        assertTrue("$busy ns of CPU time in $wall ns of work", busy >= 20_000_000L)
        assertTrue("$busy ns of CPU time in $wall ns of wall time", busy <= wall + 1_000_000L)
        assertTrue("$slept ns of CPU time in 50 ms of sleep", slept < 25_000_000L)
        // Far under a check's share of a render: a read in 64 checks costs nothing measurable.
        assertTrue("$cpuReadOwn ns of the thread's time a read", cpuReadOwn < 50_000.0)
        assertTrue(sink != 1L)
    }

    private companion object {
        /** How long the busy loop may take on the wall clock before the test gives up: a minute, as the iOS tests' patience. */
        const val PATIENCE_NANOS = 60_000_000_000L
    }
}
