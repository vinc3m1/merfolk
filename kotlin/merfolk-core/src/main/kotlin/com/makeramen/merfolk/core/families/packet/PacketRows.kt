package com.makeramen.merfolk.core

// The packet diagram's row packing: internal. Port changes line by line to PacketRows.swift.
//
// Mermaid 12.2.0's populate (diagrams/packet/parser.ts, getNextFittingBlock; MIT, Copyright (c) 2014
// - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md): each field, in order, cut into pieces at each
// row's end and packed into rows of `bitsPerRow` bits, a piece across a row's end counting one bit
// less than its width, as Mermaid counts it, until a row holds more than `bitsPerRow + 1` pieces or
// there are `maxRows` rows. The one packing the parser makes the model's rows with and the scene
// repacks narrower rows with, so the two cannot drift apart.

/** Packs fields into rows of [bitsPerRow] bits, at most [maxRows] rows: [add] each field in order, then [finish]. */
internal class PacketRows(private val bitsPerRow: Double, private val maxRows: Double) {
    private val rows = ArrayList<List<PacketBlock>>()
    private var word = ArrayList<PacketBlock>()
    private var row = 1.0

    /**
     * Packs field [field] (its bits [start] to [end], [bits] of them, and its [label]) piece by piece.
     * [piece] runs before each piece is made; when it returns false, so does this, with the packing
     * unfinished.
     */
    fun add(start: Double, end: Double, bits: Double, label: String, field: Int, piece: () -> Boolean): Boolean {
        var pStart = start
        var pBits = bits
        while (word.size.toDouble() <= bitsPerRow + 1.0 && rows.size.toDouble() < maxRows) {
            if (!piece()) return false
            if (end + 1.0 <= row * bitsPerRow) {
                word.add(PacketBlock(pStart, end, pBits, label, field))
                if (end + 1.0 == row * bitsPerRow) {
                    rows.add(word)
                    word = ArrayList()
                    row += 1.0
                }
                break
            }
            val rowEnd = row * bitsPerRow - 1.0
            val rowStart = row * bitsPerRow
            word.add(PacketBlock(pStart, rowEnd, rowEnd - pStart, label, field))
            if (rowEnd + 1.0 == row * bitsPerRow) {
                rows.add(word)
                word = ArrayList()
                row += 1.0
            }
            pStart = rowStart
            pBits = end - rowStart
        }
        return true
    }

    /** The rows, the last one as far as it is filled. */
    fun finish(): List<List<PacketBlock>> {
        if (word.isNotEmpty()) {
            rows.add(word)
            word = ArrayList()
        }
        return rows
    }
}
