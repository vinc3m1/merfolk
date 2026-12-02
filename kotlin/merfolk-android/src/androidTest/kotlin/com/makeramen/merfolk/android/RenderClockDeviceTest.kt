package com.makeramen.merfolk.android

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The backstop's clock on a device (docs/design/2026-12-01-render-limits.md): the render thread's CPU
 * time, `Debug.threadCpuTimeNanos`, a system call read at one check of a render's Control in 64. What
 * a read costs here is logged under `merfolk-perf`, beside the wall clock's, not gated; the clock must
 * move with work on the thread and not with sleep.
 */
@RunWith(AndroidJUnit4::class)
class RenderClockDeviceTest {
    @Test
    fun theRenderThreadsCpuTimeMovesWithWorkAndWhatAReadCostsIsLogged() {
        var sink = 0L
        repeat(20_000) { sink += ThreadCpuTime.now() + System.nanoTime() }
        val n = 200_000
        val c0 = System.nanoTime()
        repeat(n) { sink += ThreadCpuTime.now() }
        val cpuRead = (System.nanoTime() - c0).toDouble() / n
        val w0 = System.nanoTime()
        repeat(n) { sink += System.nanoTime() }
        val wallRead = (System.nanoTime() - w0).toDouble() / n
        Log.i(
            "merfolk-perf",
            "thread CPU time (Debug.threadCpuTimeNanos): %.0f ns a read; wall clock (System.nanoTime): %.0f ns a read; the backstop reads it at one check in %d"
                .format(cpuRead, wallRead, RenderLimits.CPU_CHECK_INTERVAL),
        )
        // Busy for 50 ms of wall time: the thread's CPU time moves by much of it.
        val start = ThreadCpuTime.now()
        val until = System.nanoTime() + 50_000_000L
        while (System.nanoTime() < until) sink += System.nanoTime() and 1L
        val busy = ThreadCpuTime.now() - start
        // Asleep for 50 ms: it hardly moves.
        val before = ThreadCpuTime.now()
        Thread.sleep(50)
        val slept = ThreadCpuTime.now() - before
        Log.i("merfolk-perf", "thread CPU time: $busy ns in 50 ms busy, $slept ns in 50 ms asleep")
        assertTrue("$busy ns of CPU time in 50 ms of work", busy > 10_000_000L)
        assertTrue("$slept ns of CPU time in 50 ms of sleep", slept < 25_000_000L)
        // Far under a check's share of a render: a read in 64 checks costs nothing measurable.
        assertTrue("$cpuRead ns a read", cpuRead < 50_000.0)
        assertTrue(sink != 1L)
    }
}
