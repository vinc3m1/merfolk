package com.makeramen.merfolk.core

import java.lang.management.ManagementFactory
import kotlin.math.ceil

// Same as swift/Tests/MerfolkCoreTests/CpuTime.swift, but for the bound's calibration: measured once
// here, where the test JVM runs one test at a time; Swift's cpuTime measures it again for a case over
// its bound, since Swift Testing runs suites in parallel and the load beside a case comes and goes.

/**
 * The CPU time the calling thread spends in [block], in milliseconds; while that is [limitMs] or
 * more, [block] runs again, up to three runs, and the smallest time counts. The worst-case input
 * tests bound this rather than the wall clock, so other tests running at the same time do not make
 * them fail: Swift Testing runs suites in parallel, and on a simulator the first input's run took four
 * times its CPU time alone while the conformance corpus ran beside it. Even CPU time grows under load
 * (a busy machine puts a thread on its slower cores): beside the whole Swift suite on an M5 Pro, a
 * run took two to four times its time alone, hence the retries. Work that grows too fast is over the
 * limit every time.
 */
internal fun cpuMillis(limitMs: Long, block: () -> Unit): Long {
    var best = threadCpuMillis(block)
    var runs = 1
    while (best >= limitMs && runs < 3) {
        best = minOf(best, threadCpuMillis(block))
        runs++
    }
    return best
}

private fun threadCpuMillis(block: () -> Unit): Long {
    val bean = ManagementFactory.getThreadMXBean()
    val start = bean.currentThreadCpuTime
    block()
    return (bean.currentThreadCpuTime - start) / 1_000_000
}

/**
 * [ms], a bound set on an M5 Pro, as the bound on this machine: [ms] times [machineFactor]. GitHub's
 * Linux runners take about three times as long as an M5 Pro on the worst-case inputs, and the nightly
 * coverage run's instrumentation (Kover) a little more again, which left bounds of about four times
 * the M5 Pro's time a few per cent from failing there. Work that grows too fast is still over the
 * bound: it is slower than the calibration by far more than a machine is.
 */
internal fun cpuBound(ms: Long): Long = ceil(ms * machineFactor).toLong()

/**
 * How much slower than an M5 Pro this test JVM runs the core: the calibration workload's CPU time
 * over [CALIBRATION_M5_PRO_US], never under 1. The workload is the core's own code (an ordinary
 * flowchart parsed in both modes and drawn as authored and fitted to a phone, as the worst-case
 * inputs are), so a slower machine and coverage instrumentation both show in it. Measured once per
 * JVM, after a warm-up, as the best of several runs.
 */
internal val machineFactor: Double by lazy {
    val bean = ManagementFactory.getThreadMXBean()
    repeat(40) { calibrationWork() }
    var best = Long.MAX_VALUE
    repeat(20) {
        val start = bean.currentThreadCpuTime
        calibrationWork()
        best = minOf(best, bean.currentThreadCpuTime - start)
    }
    val us = best / 1_000.0
    val factor = maxOf(1.0, us / CALIBRATION_M5_PRO_US)
    println("cpu time calibration: ${"%.0f".format(us)} us (an M5 Pro: ${"%.0f".format(CALIBRATION_M5_PRO_US)} us); bounds times ${"%.2f".format(factor)}")
    factor
}

/**
 * The calibration workload's best CPU time on an M5 Pro in this test JVM (with Kover's agent, which
 * Gradle attaches to every test task here), in microseconds: 3,700 to 3,950 on 2026-11-28.
 */
private const val CALIBRATION_M5_PRO_US = 3_700.0

private val calibrationSource: String =
    "graph TD\n" + (0 until 120).joinToString("") { "n$it[Step $it of the plan] -->|next| n${it + 1}(Then **step** ${it + 1})\n" } +
        "classDef c fill:#fff,stroke:#000\nclass n1,n2,n3 c\n"

private fun calibrationWork() {
    val merfolk = Merfolk()
    var model: DiagramModel? = null
    for (mode in listOf(ParseMode.STRICT, ParseMode.LENIENT)) model = merfolk.parse(calibrationSource, mode).model
    for (width in listOf(Double.POSITIVE_INFINITY, 358.0)) {
        val result = merfolk.scene(checkNotNull(model), TestTextMeasurer(), viewport = Viewport(WidthClass.of(width)), policy = LayoutPolicy.ADAPTIVE)
        checkNotNull(result.scene) { result.diagnostics.toString() }
    }
}
