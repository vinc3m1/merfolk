// The packet diagram's row packing: internal. Port changes line by line to PacketRows.kt.
//
// Mermaid 12.2.0's populate (diagrams/packet/parser.ts, getNextFittingBlock; MIT, Copyright (c) 2014
// - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md): each field, in order, cut into pieces at each
// row's end and packed into rows of `bitsPerRow` bits, a piece across a row's end counting one bit
// less than its width, as Mermaid counts it, until a row holds more than `bitsPerRow + 1` pieces or
// there are `maxRows` rows. The one packing the parser makes the model's rows with and the scene
// repacks narrower rows with, so the two cannot drift apart.

/// Packs fields into rows of `bitsPerRow` bits, at most `maxRows` rows: `add` each field in order, then `finish`.
struct PacketRows {
    private let bitsPerRow: Double
    private let maxRows: Double
    private var rows: [[PacketBlock]] = []
    private var word: [PacketBlock] = []
    private var row = 1.0

    init(_ bitsPerRow: Double, _ maxRows: Double) {
        self.bitsPerRow = bitsPerRow
        self.maxRows = maxRows
    }

    /// Packs field `field` (its bits `start` to `end`, `bits` of them, and its `label`) piece by piece.
    /// `piece` runs before each piece is made; when it returns false, so does this, with the packing
    /// unfinished.
    mutating func add(_ start: Double, _ end: Double, _ bits: Double, _ label: String, _ field: Int, _ piece: () -> Bool) -> Bool {
        var pStart = start
        var pBits = bits
        while Double(word.count) <= bitsPerRow + 1.0 && Double(rows.count) < maxRows {
            if !piece() { return false }
            if end + 1.0 <= row * bitsPerRow {
                word.append(PacketBlock(pStart, end, pBits, label, field))
                if end + 1.0 == row * bitsPerRow {
                    rows.append(word)
                    word = []
                    row += 1.0
                }
                break
            }
            let rowEnd = row * bitsPerRow - 1.0
            let rowStart = row * bitsPerRow
            word.append(PacketBlock(pStart, rowEnd, rowEnd - pStart, label, field))
            if rowEnd + 1.0 == row * bitsPerRow {
                rows.append(word)
                word = []
                row += 1.0
            }
            pStart = rowStart
            pBits = end - rowStart
        }
        return true
    }

    /// The rows, the last one as far as it is filled.
    mutating func finish() -> [[PacketBlock]] {
        if !word.isEmpty {
            rows.append(word)
            word = []
        }
        return rows
    }
}
