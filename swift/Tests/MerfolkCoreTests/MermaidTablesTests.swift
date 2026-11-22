import Foundation
import Testing
@testable import MerfolkCore

// The generated tables match the data files both languages share (conformance/tables/, written by
// tools/oracle/tables.mjs). Same cases, in the same order, as
// kotlin/merfolk-core/src/test/kotlin/com/makeramen/merfolk/core/MermaidTablesTest.kt.
struct MermaidTablesTests {
    private func table(_ name: String) throws -> [String] {
        let dir = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent() // MerfolkCoreTests
            .deletingLastPathComponent() // Tests
            .deletingLastPathComponent() // swift
            .deletingLastPathComponent() // repo root
            .appendingPathComponent("conformance").appendingPathComponent("tables")
        let text = try String(contentsOf: dir.appendingPathComponent(name), encoding: .utf8)
        return text.split(separator: "\n").map(String.init).filter { !$0.isEmpty && !$0.hasPrefix("#") }
    }

    @Test func configKeysMatchTheDataFile() throws {
        #expect(try table("mermaid-config-keys.txt") == MermaidTables.configKeys())
        #expect(MermaidTables.isConfigKey("themeVariables"))
        #expect(MermaidTables.isConfigKey("curve"))
        #expect(!MermaidTables.isConfigKey("config"))
        #expect(!MermaidTables.isConfigKey("borderColorArray"))
    }

    @Test func punctuationMatchesTheDataFile() throws {
        var ranges: [Int] = []
        for line in try table("unicode-punctuation.txt") {
            let parts = line.components(separatedBy: "..")
            try #require(parts.count == 2)
            ranges.append(Int(parts[0], radix: 16) ?? -1)
            ranges.append(Int(parts[1], radix: 16) ?? -1)
        }
        #expect(ranges == MermaidTables.punctuationRanges())
        for k in 0..<(ranges.count / 2) {
            let first = ranges[2 * k]
            let last = ranges[2 * k + 1]
            #expect(MermaidTables.isPunctuationOrSymbol(first))
            #expect(MermaidTables.isPunctuationOrSymbol(last))
            #expect(!MermaidTables.isPunctuationOrSymbol(first - 1))
            #expect(!MermaidTables.isPunctuationOrSymbol(last + 1))
        }
        #expect(MermaidTables.isPunctuationOrSymbol(0x1F389)) // 🎉
        #expect(MermaidTables.isPunctuationOrSymbol(0x2192)) // →
        #expect(MermaidTables.isPunctuationOrSymbol(0x20AC)) // €
        #expect(!MermaidTables.isPunctuationOrSymbol(Int(Character("a").asciiValue ?? 0)))
    }

    @Test func lettersAndNumbersMatchTheDataFile() throws {
        var ranges: [Int] = []
        for line in try table("unicode-letter-number.txt") {
            let parts = line.components(separatedBy: "..")
            try #require(parts.count == 2)
            ranges.append(Int(parts[0], radix: 16) ?? -1)
            ranges.append(Int(parts[1], radix: 16) ?? -1)
        }
        #expect(ranges == MermaidTables.letterNumberRanges())
        #expect(MermaidTables.isLetterOrNumber(Int(Character("a").asciiValue ?? 0)))
        #expect(MermaidTables.isLetterOrNumber(Int(Character("7").asciiValue ?? 0)))
        #expect(MermaidTables.isLetterOrNumber(0x4E2D)) // 中
        #expect(!MermaidTables.isLetterOrNumber(Int(Character("_").asciiValue ?? 0)))
        #expect(!MermaidTables.isLetterOrNumber(0xD83C)) // a surrogate
    }
}
