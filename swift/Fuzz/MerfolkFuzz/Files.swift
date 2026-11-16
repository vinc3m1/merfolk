import Foundation

// File helpers for the fuzzer: seeds, the dictionary, the corpus and findings.

enum Files {
    /// The repo root, found from this file's path (swift/Fuzz/MerfolkFuzz/Files.swift).
    static let repoRoot: String = {
        var url = URL(fileURLWithPath: #filePath)
        for _ in 0..<4 { url.deleteLastPathComponent() }
        return url.path
    }()

    static func read(_ path: String) -> [UInt8]? {
        guard let data = FileManager.default.contents(atPath: path) else { return nil }
        return [UInt8](data)
    }

    static func write(_ bytes: [UInt8], to path: String) {
        FileManager.default.createFile(atPath: path, contents: Data(bytes))
    }

    static func makeDirectory(_ path: String) {
        try? FileManager.default.createDirectory(atPath: path, withIntermediateDirectories: true)
    }

    /// Every regular file directly in `directory`, sorted by name.
    static func readAll(in directory: String) -> [[UInt8]] {
        guard let names = try? FileManager.default.contentsOfDirectory(atPath: directory) else { return [] }
        return names.sorted().compactMap { read("\(directory)/\($0)") }
    }

    /// Every conformance fixture's source.mmd, in fixture-name order: the seed corpus.
    static func seeds() -> [[UInt8]] {
        let dir = ProcessInfo.processInfo.environment["MERFOLK_CONFORMANCE_DIR"] ?? "\(repoRoot)/conformance"
        let fixtures = "\(dir)/fixtures"
        guard let enumerator = FileManager.default.enumerator(atPath: fixtures) else { return [] }
        var paths: [String] = []
        while let path = enumerator.nextObject() as? String {
            if path.hasSuffix("/source.mmd") || path == "source.mmd" { paths.append(path) }
        }
        return paths.sorted().compactMap { read("\(fixtures)/\($0)") }
    }

    /// A libFuzzer dictionary: one `"token"` per line, optionally `name=` first; `\\`, `\"` and `\xNN`
    /// escapes; `#` starts a comment line.
    static func dictionary(_ path: String) -> [[UInt8]] {
        guard let bytes = read(path) else { return [] }
        var tokens: [[UInt8]] = []
        for line in String(decoding: bytes, as: UTF8.self).split(separator: "\n") {
            let trimmed = line.trimmingCharacters(in: .whitespaces)
            if trimmed.hasPrefix("#") { continue }
            guard let open = trimmed.firstIndex(of: "\""), let close = trimmed.lastIndex(of: "\""), open < close else { continue }
            let body = Array(trimmed[trimmed.index(after: open)..<close].utf8)
            var token: [UInt8] = []
            var i = 0
            while i < body.count {
                if body[i] == 0x5c, i + 1 < body.count {
                    if body[i + 1] == 0x78, i + 3 < body.count, let v = UInt8(String(decoding: body[(i + 2)...(i + 3)], as: UTF8.self), radix: 16) {
                        token.append(v)
                        i += 4
                    } else {
                        token.append(body[i + 1])
                        i += 2
                    }
                } else {
                    token.append(body[i])
                    i += 1
                }
            }
            if !token.isEmpty { tokens.append(token) }
        }
        return tokens
    }
}
