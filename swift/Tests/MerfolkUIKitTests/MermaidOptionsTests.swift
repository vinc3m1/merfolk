// MermaidOptions' clock on iOS: milliseconds and a zone id that reads as the TimeZone it names, when the
// view renders, so the Gantt today line is where the Date and TimeZone path drew it; an id the system
// does not know is UTC. Mirrors merfolk-android's MermaidOptionsTest.kt.
#if canImport(UIKit)
import Foundation
import Testing
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit

struct MermaidOptionsTests {
    let measurer = TestTextMeasurer()
    let style = MermaidStyle()
    let phone = MermaidLayoutTarget.of(width: 358.0, adaptation: .adaptive, minimumTextSize: 11.0)
    let gantt = "gantt\n  dateFormat YYYY-MM-DD\n  todayMarker on\n  section Build\n  Parser :a1, 2024-05-14, 2d\n"
        + "  Renderer :after a1, 3d\n"
    /// 2024-05-16T23:00:00Z: already 17 May east of UTC+1.
    let late = 1_715_900_400_000
    let zones = ["UTC", "Europe/Berlin", "America/Los_Angeles", "Asia/Kolkata", "Pacific/Kiritimati", "Pacific/Chatham"]

    private struct Failure: Error {}

    private func zone(_ id: String) throws -> TimeZone { try #require(TimeZone(identifier: id)) }

    /// The x of the today line in a render of `gantt` for `target`.
    private func todayLine(_ target: MermaidLayoutTarget) throws -> Double {
        guard case .ready(let d) = RenderPipeline.renderComplete(gantt, measurer, style, cache: SceneCache(capacity: 4), target: target) else {
            throw Failure()
        }
        var stack = d.scene.ops
        while let op = stack.popLast() {
            switch op {
            case .group(let g): stack.append(contentsOf: g.ops)
            case .path(let p):
                if p.stroke?.color == .token("todayLineColor"), case .moveTo(let x, _)? = p.commands.first { return x }
            default: break
            }
        }
        throw Failure()
    }

    @Test func aZoneIdIsTheTimeZoneItNames() throws {
        for id in zones {
            let tz = try zone(id)
            let date = Date(timeIntervalSince1970: Double(late) / 1000)
            #expect(MermaidOptions(now: late, timeZoneID: id).target(width: 358, minimumTextSize: 11) == phone.withClock(date, timeZone: tz), "\(id)")
            // The Date and TimeZone initialiser keeps the milliseconds and the zone's identifier (UTC's is
            // GMT on iOS), which reads back as the same zone.
            #expect(MermaidOptions(now: date, timeZone: tz) == MermaidOptions(now: late, timeZoneID: tz.identifier), "\(id)")
            #expect(MermaidOptions(now: date, timeZone: tz).zone == tz, "\(id)")
        }
        // Whole milliseconds, rounded down, as Android's are.
        #expect(MermaidOptions(now: Date(timeIntervalSince1970: 1_715_862_896.789)).now == 1_715_862_896_789)
        #expect(MermaidOptions(now: Date(timeIntervalSince1970: -0.0005)).now == -1)
        // A date Android's milliseconds cannot hold is no clock.
        #expect(MermaidOptions(now: Date(timeIntervalSince1970: .nan)).now == nil)
        #expect(MermaidOptions(now: Date(timeIntervalSince1970: 1e300)).now == nil)
        #expect(MermaidOptions(now: Date()).timeZoneID == nil)
    }

    @Test func theGanttTodayLineThroughAZoneIdIsWhereTheTimeZoneDrewIt() throws {
        var lines: [String: Double] = [:]  // parity: test-only lookup, never iterated
        for id in zones {
            let line = try todayLine(MermaidOptions(now: late, timeZoneID: id).target(width: 358, minimumTextSize: 11))
            let date = Date(timeIntervalSince1970: Double(late) / 1000)
            #expect(try todayLine(phone.withClock(date, timeZone: zone(id))) == line, "\(id)")
            lines[id] = line
        }
        // The zone moves the line: 23:00 in UTC is the next morning in Kiritimati (UTC+14).
        #expect(lines["UTC"] != lines["Pacific/Kiritimati"])
    }

    @Test func anUnknownZoneIdIsUtc() throws {
        let utc = try zone("UTC")
        for id in ["Mars/Olympus_Mons", "", "not a zone"] {
            #expect(MermaidOptions(now: late, timeZoneID: id).target(width: 358, minimumTextSize: 11) == phone.withClock(milliseconds: late, timeZone: utc), "\(id)")
        }
        #expect(
            try todayLine(MermaidOptions(now: late, timeZoneID: "Mars/Olympus_Mons").target(width: 358, minimumTextSize: 11))
                == todayLine(phone.withClock(milliseconds: late, timeZone: utc))
        )
    }

    @Test func noZoneIdIsTheDevicesZone() {
        #expect(MermaidOptions(now: late).target(width: 358, minimumTextSize: 11) == phone.withClock(milliseconds: late, timeZone: .current))
        #expect(MermaidOptions(now: late).zone == .current)
        // No clock, no zone read.
        #expect(MermaidOptions(timeZoneID: "Asia/Kolkata").target(width: 358, minimumTextSize: 11) == phone)
    }
}
#endif
