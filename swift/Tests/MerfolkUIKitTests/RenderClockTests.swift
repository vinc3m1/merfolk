// The backstop's clock on the iOS Simulator (docs/design/2026-12-01-render-limits.md): the render
// thread's CPU time, clock_gettime_nsec_np(CLOCK_THREAD_CPUTIME_ID), a kernel call read at one check of
// a render's Control in 64. What a read costs here is logged, beside the wall clock's, not gated; the
// clock must move with work on the thread and not with sleep. Mirrors merfolk-android's
// RenderClockDeviceTest.
#if canImport(UIKit)
import Foundation
import Testing
@_spi(Preview) @testable import MerfolkUIKit

struct RenderClockTests {
    @Test func theRenderThreadsCpuTimeMovesWithWorkAndWhatAReadCostsIsLogged() {
        var sink: UInt64 = 0
        for _ in 0..<20_000 { sink &+= ThreadCPUTime.now() &+ DispatchTime.now().uptimeNanoseconds }
        let n = 200_000
        let c0 = DispatchTime.now().uptimeNanoseconds
        for _ in 0..<n { sink &+= ThreadCPUTime.now() }
        let cpuRead = Double(DispatchTime.now().uptimeNanoseconds - c0) / Double(n)
        let w0 = DispatchTime.now().uptimeNanoseconds
        for _ in 0..<n { sink &+= DispatchTime.now().uptimeNanoseconds }
        let wallRead = Double(DispatchTime.now().uptimeNanoseconds - w0) / Double(n)
        print(
            "merfolk-perf: thread CPU time (clock_gettime_nsec_np(CLOCK_THREAD_CPUTIME_ID)): \(Int(cpuRead)) ns a read; "
                + "wall clock (DispatchTime): \(Int(wallRead)) ns a read; the backstop reads it at one check in \(RenderLimits.cpuCheckInterval)"
        )
        // Busy for 50 ms of wall time: the thread's CPU time moves by much of it.
        let start = ThreadCPUTime.now()
        let until = DispatchTime.now().uptimeNanoseconds + 50_000_000
        while DispatchTime.now().uptimeNanoseconds < until { sink &+= 1 }
        let busy = ThreadCPUTime.now() - start
        // Asleep for 50 ms: it hardly moves.
        let before = ThreadCPUTime.now()
        Thread.sleep(forTimeInterval: 0.05)
        let slept = ThreadCPUTime.now() - before
        print("merfolk-perf: thread CPU time: \(busy) ns in 50 ms busy, \(slept) ns in 50 ms asleep")
        #expect(busy > 10_000_000, "\(busy) ns of CPU time in 50 ms of work")
        #expect(slept < 25_000_000, "\(slept) ns of CPU time in 50 ms of sleep")
        // Far under a check's share of a render: a read in 64 checks costs nothing measurable.
        #expect(cpuRead < 50_000, "\(cpuRead) ns a read")
        #expect(sink != 1)
    }
}
#endif
