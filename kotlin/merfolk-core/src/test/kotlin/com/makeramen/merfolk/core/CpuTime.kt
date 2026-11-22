package com.makeramen.merfolk.core

import java.lang.management.ManagementFactory

// Same as swift/Tests/MerfolkCoreTests/CpuTime.swift.

/**
 * The CPU time the calling thread spends in [block], in milliseconds; when that is [limitMs] or
 * more, [block] runs once more and the smaller time counts. The worst-case input tests bound this
 * rather than the wall clock, so other tests running at the same time do not make them fail: Swift
 * Testing runs suites in parallel, and on a simulator the first input's run took four times its CPU
 * time alone while the conformance corpus ran beside it. Work that grows too fast is over the limit
 * both times.
 */
internal fun cpuMillis(limitMs: Long, block: () -> Unit): Long {
    val first = threadCpuMillis(block)
    if (first < limitMs) return first
    return minOf(first, threadCpuMillis(block))
}

private fun threadCpuMillis(block: () -> Unit): Long {
    val bean = ManagementFactory.getThreadMXBean()
    val start = bean.currentThreadCpuTime
    block()
    return (bean.currentThreadCpuTime - start) / 1_000_000
}
