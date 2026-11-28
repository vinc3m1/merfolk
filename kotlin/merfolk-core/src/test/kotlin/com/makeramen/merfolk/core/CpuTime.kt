package com.makeramen.merfolk.core

import java.lang.management.ManagementFactory

// Same as swift/Tests/MerfolkCoreTests/CpuTime.swift.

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
