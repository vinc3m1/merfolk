// The process-wide parse cache: a source seen before is not parsed again, a streamed reply keeps its
// prefixes out of it, and a memory warning empties it and the scene cache. Serialized: the memory
// warning empties the caches the other two read. Mirrors merfolk-android's RenderPipelineTest.kt and
// MermaidViewContentTest.kt.
#if canImport(UIKit)
import Foundation
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit

@Suite(.serialized)
struct ParseCacheTests {
    @Test func aSourceSeenBeforeIsNotParsedAgain() throws {
        let source = "flowchart TD\n  pc1 --> pc2\n  pc2 --> pc3\n%% \(UUID().uuidString)\n"
        // Streamed to its end, then the same text complete: the final update reuses the stream's own parse.
        let stream = MermaidStream()
        _ = stream.update(source, isComplete: false)
        #expect(!RenderPipeline.hasParse(source), "a streamed prefix stays with its stream")
        let runs = stream.parsesRun
        #expect(stream.update(source, isComplete: true) != nil)
        #expect(stream.parsesRun == runs)
        // Complete, it is shared: a second view with the same source has it.
        #expect(RenderPipeline.hasParse(source))
        let second = MermaidStream()
        #expect(second.update(source, isComplete: true) != nil)
        #expect(second.parsesRun == 1)  // answered by the shared cache
    }

    @Test func aStreamedReplyKeepsItsPrefixesOutOfTheSharedParseCache() throws {
        // A long streamed reply: 80 updates of about 2,000 code units each, far over the cache's 100,000
        // units, which used to push every list row's parse out of it.
        let reply = MermaidStream()
        var text = "flowchart TD\n%% \(UUID().uuidString)\n"
        for i in 0..<80 {
            text += "  sr\(i)[\"" + String(repeating: "a long label for statement number \(i) ", count: 2) + "\"] --> sr\(i + 1)\n"
            _ = reply.update(text, isComplete: false)
            #expect(!RenderPipeline.hasParse(text), "no streamed prefix in the shared cache")
        }
        // The reply's final text is the last streamed one: no second parse, and now shared.
        let runs = reply.parsesRun
        #expect(reply.update(text, isComplete: true) != nil)
        #expect(reply.parsesRun == runs)
        #expect(RenderPipeline.hasParse(text))
    }

    @Test func aSourceLongerThanTheParseCacheHoldsIsNeitherKeptNorLookedUp() throws {
        let cache = ParseCache(capacity: 4, maxUnits: 10)
        let parsed = Merfolk().parse("flowchart TD\n  A\n")
        cache[SourceKey(source: "0123456789")] = parsed
        #expect(cache.contains(SourceKey(source: "0123456789")))
        cache[SourceKey(source: "0123456789A")] = parsed
        #expect(!cache.contains(SourceKey(source: "0123456789A")))
        #expect(cache[SourceKey(source: "0123456789A")] == nil)
        // Counted in UTF-16 units: ten units in more than ten UTF-8 bytes still fit.
        #expect(ParseCache.fits(String(repeating: "é", count: 10), 10))
        #expect(!ParseCache.fits(String(repeating: "é", count: 11), 10))
        // A complete source past the core's limit fails with MF3001 and stays out of the shared cache.
        let huge = "flowchart TD\n" + String(repeating: "  A --> B\n", count: 12_000)
        let request = try #require(MermaidStream().update(huge, isComplete: true))
        #expect(request.core.diagnostics.map(\.code) == [.sourceTooLong])
        #expect(!RenderPipeline.hasParse(huge))
        #expect(RenderPipeline.cachedParse(huge) == nil)
    }

    @Test func clearCacheEmptiesTheParseCacheToo() throws {
        let source = "flowchart TD\n  cc1 --> cc2\n%% \(UUID().uuidString)\n"
        #expect(MermaidStream().update(source, isComplete: true) != nil)
        #expect(RenderPipeline.hasParse(source))
        MermaidConfiguration.clearCache()
        #expect(!RenderPipeline.hasParse(source))
    }

    @MainActor @Test func aMemoryWarningEmptiesBothCaches() throws {
        _ = MermaidUIView()  // the first view registers the observer
        #expect(RenderPipeline.observesMemoryWarnings)
        let source = "flowchart TD\n  mw1 --> mw2\n%% \(UUID().uuidString)\n"
        let request = try #require(MermaidStream().update(source, isComplete: true))
        let key = MermaidRendering.key(request.core, TestSupport.measurer, MermaidStyle())
        guard case .ready = RenderPipeline.render(request.core, key, TestSupport.measurer, MermaidStyle().theme(), Control()) else {
            Issue.record("not ready")
            return
        }
        #expect(RenderPipeline.hasParse(source))
        #expect(RenderPipeline.cache.entry(key) != nil)
        NotificationCenter.default.post(name: UIApplication.didReceiveMemoryWarningNotification, object: nil)
        #expect(!RenderPipeline.hasParse(source))
        #expect(RenderPipeline.cache.entry(key) == nil)
    }
}
#endif
