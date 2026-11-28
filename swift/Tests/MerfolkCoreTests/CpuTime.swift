#if canImport(Darwin)
import Darwin
#elseif canImport(Glibc)
import Glibc
#endif

// Same as kotlin/merfolk-core/src/test/.../CpuTime.kt.

/// The CPU time the calling thread spends in `block`, in milliseconds; while that is `limitMs` or
/// more, `block` runs again, up to three runs, and the smallest time counts. The worst-case input
/// tests bound this rather than the wall clock, so other tests running at the same time do not make
/// them fail: Swift Testing runs suites in parallel, and on a simulator the first input's run took four
/// times its CPU time alone while the conformance corpus ran beside it. Even CPU time grows under load
/// (a busy machine puts a thread on its slower cores): beside the whole Swift suite on an M5 Pro, a
/// run took two to four times its time alone, hence the retries. Work that grows too fast is over the
/// limit every time.
func cpuMillis(_ limitMs: Int, _ block: () -> Void) -> Int {
    var best = threadCpuMillis(block)
    var runs = 1
    while best >= limitMs && runs < 3 {
        best = min(best, threadCpuMillis(block))
        runs += 1
    }
    return best
}

private func threadCpuMillis(_ block: () -> Void) -> Int {
    let start = threadCpuNanoseconds()
    block()
    return Int((threadCpuNanoseconds() - start) / 1_000_000)
}

private func threadCpuNanoseconds() -> UInt64 {
    var ts = timespec()
    clock_gettime(CLOCK_THREAD_CPUTIME_ID, &ts)
    return UInt64(ts.tv_sec) * 1_000_000_000 + UInt64(ts.tv_nsec)
}
