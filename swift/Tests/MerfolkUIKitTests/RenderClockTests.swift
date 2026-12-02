// The backstop's clock on the iOS Simulator (docs/design/2026-12-01-render-limits.md): the render
// thread's CPU time, clock_gettime_nsec_np(CLOCK_THREAD_CPUTIME_ID), a kernel call read at one check of
// a render's Control in 64. What a read costs here is logged, beside the wall clock's; the clock must
// move with work on the thread and not with sleep. Mirrors merfolk-android's RenderClockDeviceTest.
//
// Nothing here waits on the wall clock for the thread to get CPU time: Swift Testing runs the suite's other
// tests at once, and on CI's three-CPU runner a thread busy for 50 ms of wall time got 4 ms of CPU
// (run 46852564247), so the work is measured in the thread's own time, with TestSupport.patience as the
// only limit.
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
        let t0 = ThreadCPUTime.now()
        for _ in 0..<n { sink &+= ThreadCPUTime.now() }
        let cpuRead = Double(DispatchTime.now().uptimeNanoseconds - c0) / Double(n)
        // The thread's own time for the reads: what a read costs the render, however long the thread waited for a CPU.
        let cpuReadOwn = Double(ThreadCPUTime.now() - t0) / Double(n)
        let w0 = DispatchTime.now().uptimeNanoseconds
        for _ in 0..<n { sink &+= DispatchTime.now().uptimeNanoseconds }
        let wallRead = Double(DispatchTime.now().uptimeNanoseconds - w0) / Double(n)
        print(
            "merfolk-perf: thread CPU time (clock_gettime_nsec_np(CLOCK_THREAD_CPUTIME_ID)): \(Int(cpuRead)) ns a read "
                + "(\(Int(cpuReadOwn)) ns of the thread's own time); wall clock (DispatchTime): \(Int(wallRead)) ns a read; "
                + "the backstop reads it at one check in \(RenderLimits.cpuCheckInterval)"
        )
        // Busy until the thread's CPU time has moved 20 ms: it moves with work, and never by more than the
        // wall time it took (the thread's time, not the process's, which the other tests' threads move too).
        let start = ThreadCPUTime.now()
        let wallStart = DispatchTime.now().uptimeNanoseconds
        let giveUp = wallStart + UInt64(TestSupport.patience * 1_000_000_000)
        var busy: UInt64 = 0
        while busy < 20_000_000 && DispatchTime.now().uptimeNanoseconds < giveUp {
            for _ in 0..<1_000 { sink &+= 1 }
            busy = ThreadCPUTime.now() - start
        }
        let wall = DispatchTime.now().uptimeNanoseconds - wallStart
        // Asleep for 50 ms: it hardly moves.
        let before = ThreadCPUTime.now()
        Thread.sleep(forTimeInterval: 0.05)
        let slept = ThreadCPUTime.now() - before
        print("merfolk-perf: thread CPU time: \(busy) ns busy in \(wall) ns of wall time, \(slept) ns in 50 ms asleep")
        #expect(busy >= 20_000_000, "\(busy) ns of CPU time in \(wall) ns of work")
        #expect(busy <= wall + 1_000_000, "\(busy) ns of CPU time in \(wall) ns of wall time")
        #expect(slept < 25_000_000, "\(slept) ns of CPU time in 50 ms of sleep")
        // Far under a check's share of a render: a read in 64 checks costs nothing measurable.
        #expect(cpuReadOwn < 50_000, "\(cpuReadOwn) ns of the thread's time a read")
        #expect(sink != 1)
    }
}
#endif
