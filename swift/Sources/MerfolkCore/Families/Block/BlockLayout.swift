// The block diagram's grid layout: internal. Port changes line by line to BlockLayout.kt.
// Arithmetic only (tools/check-float-ops.sh).
//
// Mermaid 12.2.0's diagrams/block/layout.ts (MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see
// THIRD_PARTY_NOTICES.md), operation for operation, with stacks in place of its recursion:
// setBlockSizes gives every child of a block the widest child's width per column and the tallest
// child's height, then sizes the block from its grid (`columns`, or one row), stretching its children
// to a wider size the parent gave it; it sizes each child twice (before and after its siblings are
// evened out), so a block nested d deep is sized 2^d times, and a block spanning columns grows a
// little each time, as in Mermaid. layoutBlocks then places each child left to right in its row,
// rows as tall as their tallest block, `padding` apart and around. Sizes start as calculateBlockSize
// measures them (BlockShapes.natural) and are kept on the database's block for each id, as Mermaid's
// getBlock keeps them; the hierarchy's blocks are laid out.
//
// merfolk's changes: `columns 0`, which Mermaid's calculateBlockPosition throws on, is laid out as
// `columns auto`; a width in columns of 0 (which makes Mermaid's widths infinite) counts as 1, and
// widths and column counts above 1,000 as 1,000; the sizing passes are counted against `Control` and
// stop at `maxPasses`. For a phone, a column cap lays every grid out at most that many columns wide,
// each row as tall as its own tallest block (merfolk's adaptation, not Mermaid's arithmetic: with one
// column, Mermaid's rule would make every block as tall as the tallest composite), a block the
// scene drew wider or taller than its cell at least that wide or tall, and a block spanning columns
// spread over them gaps and all, so it keeps its width when it is sized again.

/// Every block's centre and size after layout, by index into `BlockModel.nodes`; `sized` is false for a block with none.
struct BlockLaidOut {
    var x: [Double]
    var y: [Double]
    var width: [Double]
    var height: [Double]
    var sized: [Bool]
    /// The index of the database's block for each block's id (Mermaid's getBlock), or -1.
    let mapped: [Int]
}

enum BlockLayout {
    /// The widest span and the most columns merfolk lays out.
    static let maxColumns = 1000.0

    /// The most sizing passes merfolk runs before it calls the diagram too large to lay out.
    static let maxPasses = 250_000

    /// The blocks of the hierarchy under the root, in Mermaid's order (performOperations: a block, then what is under it).
    static func preorder(_ model: BlockModel) -> [Int] {
        var out: [Int] = []
        var stack: [Int] = []
        let root = model.root.children
        for c in root.reversed() { stack.append(c) }
        var seen = [Bool](repeating: false, count: model.nodes.count)
        while let i = stack.popLast() {
            if i < 0 || i >= seen.count || seen[i] { continue }
            seen[i] = true
            out.append(i)
            for c in model.nodes[i].children.reversed() { stack.append(c) }
        }
        return out
    }

    /// For each block, the index of the database's block with its id (Mermaid's getBlock), or -1.
    static func mapped(_ model: BlockModel) -> [Int] {
        var byId: [[UInt16]?: Int] = [:] // lookup only, never iterated
        for i in model.database where i >= 0 && i < model.nodes.count { byId[model.nodes[i].id.map { Array($0.utf16) }] = i }
        return model.nodes.map { byId[$0.id.map { Array($0.utf16) }] ?? -1 }
    }

    /// Lays out `model`: `naturalWidth` and `naturalHeight` are each hierarchy block's size from
    /// calculateBlockSize (by node index; kept on the database's block for its id), `leastWidth` and
    /// `leastHeight` the least width and height each block is laid out at (by node index, the block
    /// itself; nil for none: the scene's reflow grows a block drawn wider or taller than its cell, its
    /// grid's columns as wide as that takes across the columns it fills), `padding` the block padding, `cap` the most
    /// columns a grid may have (0 for as written). Nil when `control` stops it, or after `maxPasses`
    /// passes.
    static func layout(
        _ model: BlockModel, _ order: [Int], _ naturalWidth: [Double], _ naturalHeight: [Double], _ leastWidth: [Double]?,
        _ leastHeight: [Double]?, _ padding: Double, _ cap: Int, _ control: Control
    ) -> BlockLaidOut? {
        let n = model.nodes.count
        let mapped = mapped(model)
        var out = BlockLaidOut(
            x: [Double](repeating: 0.0, count: n), y: [Double](repeating: 0.0, count: n), width: [Double](repeating: 0.0, count: n),
            height: [Double](repeating: 0.0, count: n), sized: [Bool](repeating: false, count: n), mapped: mapped
        )
        // calculateBlockSize: each hierarchy block's size goes on the database's block for its id.
        for i in order where i >= 0 && i < n {
            let m = mapped[i]
            if m < 0 || m >= n { continue }
            out.sized[m] = true
            out.width[m] = i < naturalWidth.count ? naturalWidth[i] : 0.0
            out.height[m] = i < naturalHeight.count ? naturalHeight[i] : 0.0
            out.x[m] = 0.0
            out.y[m] = 0.0
        }
        var columns = [Double](repeating: -1.0, count: n)
        var span = [Double](repeating: 1.0, count: n)
        for i in 0..<n {
            let node = model.nodes[i]
            var c = node.columns ?? -1.0
            if c == 0.0 { c = -1.0 }
            if c > maxColumns { c = maxColumns }
            var s = node.widthInColumns ?? 1.0
            if s < 1.0 { s = 1.0 }
            if s > maxColumns { s = maxColumns }
            if cap > 0 {
                let limit = Double(cap)
                if c < 0.0 || c > limit { c = limit }
                if s > limit { s = limit }
            }
            columns[i] = c
            span[i] = s
        }
        if !setBlockSizes(model, &out, leastWidth, leastHeight, columns, span, padding, cap > 0, control) { return nil }
        layoutBlocks(model, &out, columns, span, padding, cap > 0)
        return out
    }

    /// One call of setBlockSizes on the stack.
    private final class Sizing {
        let block: Int
        let siblingWidth: Double
        let siblingHeight: Double
        var phase = 0
        var next = 0
        var maxWidth = 0.0
        var maxHeight = 0.0

        /// Reflowed: the rows' heights added up, and how many rows.
        var rowSum = 0.0
        var rowCount = 0

        /// Reflowed: the columns each child fills in its row.
        var fills: [Double] = []

        /// The block's children that are blocks, found on the first visit: the frame is visited again after
        /// each child, and finding them every time cost a grid of thousands of blocks their square.
        var children: [Int]?

        init(_ block: Int, _ siblingWidth: Double, _ siblingHeight: Double) {
            self.block = block
            self.siblingWidth = siblingWidth
            self.siblingHeight = siblingHeight
        }
    }

    private static func setBlockSizes(
        _ model: BlockModel, _ o: inout BlockLaidOut, _ leastWidth: [Double]?, _ leastHeight: [Double]?, _ columns: [Double],
        _ span: [Double], _ p: Double, _ compact: Bool, _ control: Control
    ) -> Bool {
        var stack: [Sizing] = [Sizing(0, 0.0, 0.0)]
        var passes = 0
        while let f = stack.last {
            let b = f.block
            if b < 0 || b >= model.nodes.count {
                stack.removeLast()
                continue
            }
            let children: [Int]
            if let known = f.children {
                children = known
            } else {
                children = model.nodes[b].children.filter { $0 >= 0 && $0 < model.nodes.count }
                f.children = children
            }
            switch f.phase {
            case 0:
                passes += 1
                if passes > maxPasses || !control.charge(1) { return false }
                // `if (!block?.size?.width)`: no size, or a width of 0 (or NaN).
                if !o.sized[b] || !(o.width[b] != 0.0 && o.width[b] == o.width[b]) {
                    // Reflowed, a block its parent sized keeps the height its row was counted with: an empty group
                    // in columns of no width, taking its siblings' height after its parent's rows were added up,
                    // would sit below its parent (merfolk's).
                    if !compact || !o.sized[b] { o.height[b] = f.siblingHeight }
                    o.sized[b] = true
                    o.width[b] = f.siblingWidth
                    o.x[b] = 0.0
                    o.y[b] = 0.0
                }
                // merfolk's reflow: a block drawn taller than its cell is laid out at least that tall.
                if let leastHeight, b < leastHeight.count, o.height[b] < leastHeight[b] { o.height[b] = leastHeight[b] }
                if children.isEmpty {
                    stack.removeLast()
                    continue
                }
                f.phase = 1
                f.next = 0
            case 1:
                if f.next < children.count {
                    stack.append(Sizing(children[f.next], 0.0, 0.0))
                    f.next += 1
                    continue
                }
                // Reflowed, the columns each child fills in its row: its span, cut at the end of the row.
                var fills = [Double](repeating: 0.0, count: children.count)
                if compact {
                    var colPos = 0.0
                    for (k, c) in children.enumerated() {
                        fills[k] = filled(span[c], columns[b], colPos)
                        colPos += fills[k]
                    }
                }
                // getMaxChildSize: spaces left out, each width over its span.
                var maxWidth = 0.0
                var maxHeight = 0.0
                for (k, c) in children.enumerated() {
                    if model.nodes[c].type == .space { continue }
                    let width = o.sized[c] ? o.width[c] : 0.0
                    let height = o.sized[c] ? o.height[c] : 0.0
                    var normalized = width / span[c]
                    if compact {
                        // Reflowed, a composite's width is its grid's, which cannot wrap: it is spread over the columns it
                        // fills, so a composite cut at the end of its row still holds its grid (merfolk's); a block over its
                        // span, as in Mermaid, its label wrapping where its row cuts the span short. Across the n columns it
                        // fills a block has the n − 1 gaps between them too, so its width less those is spread, as the block
                        // is sized below: sized again (Mermaid sizes each block twice), a block spanning columns keeps its
                        // width, where Mermaid's arithmetic grows it by the gaps after its parent's columns are set; and a
                        // span its row cuts short is not charged for gaps it does not reach.
                        let across = !model.nodes[c].children.isEmpty ? fills[k] : span[c]
                        normalized = (width - p * (fills[k] - 1.0)) / across
                        // merfolk's reflow: a block drawn wider than its cell is that wide across the columns it fills.
                        if let leastWidth, c < leastWidth.count {
                            let need = (leastWidth[c] - p * (fills[k] - 1.0)) / fills[k]
                            if need > normalized { normalized = need }
                        }
                    }
                    if normalized > maxWidth { maxWidth = normalized }
                    if height > maxHeight { maxHeight = height }
                }
                // Reflowed for a phone, each row as tall as its own tallest block (Mermaid: all as the tallest).
                var rowOfChild = [Double](repeating: 0.0, count: children.count)
                // parity: row numbers from rowOf: whole numbers from +0.0 up (columns 0 is laid out as auto), never -0.0 or NaN.
                var rowMax: [Double: Double] = [:] // lookup only, never iterated
                var rows: [Double] = []
                if compact {
                    var colPos = 0.0
                    for (k, c) in children.enumerated() {
                        let r = rowOf(columns[b], colPos)
                        rowOfChild[k] = r
                        if rowMax[r] == nil {
                            rowMax[r] = 0.0
                            rows.append(r)
                        }
                        let height = o.sized[c] ? o.height[c] : 0.0
                        if model.nodes[c].type != .space && height > (rowMax[r] ?? 0.0) { rowMax[r] = height }
                        colPos += fills[k]
                    }
                    // A row of spaces alone takes no room: spaces are not drawn.
                    var sum = 0.0
                    var count = 0
                    for r in rows {
                        let m = rowMax[r] ?? 0.0
                        if m > 0.0 {
                            sum += m
                            count += 1
                        }
                    }
                    f.rowSum = sum
                    f.rowCount = count
                }
                for (k, c) in children.enumerated() where o.sized[c] {
                    // Reflowed, a block is as wide as the columns it fills, so it stays in its grid (Mermaid: as its
                    // span, wider than the grid or its row where the span is cut).
                    let across = compact ? fills[k] : span[c]
                    o.width[c] = maxWidth * across + p * (across - 1.0)
                    o.height[c] = compact ? rowMax[rowOfChild[k]] ?? 0.0 : maxHeight
                    o.x[c] = 0.0
                    o.y[c] = 0.0
                }
                f.maxWidth = maxWidth
                f.maxHeight = maxHeight
                f.fills = fills
                f.phase = 2
                f.next = 0
            default:
                if f.next < children.count {
                    stack.append(Sizing(children[f.next], f.maxWidth, f.maxHeight))
                    f.next += 1
                    continue
                }
                let cols = columns[b]
                var numItems = 0.0
                for c in children { numItems += span[c] }
                var xSize = Double(children.count)
                if cols > 0.0 && cols < numItems { xSize = cols }
                if compact {
                    // Reflowed, the grid is as many columns wide as its blocks fill (Mermaid: as it has blocks,
                    // when they fit on one row, so a block spanning columns is wider than its grid).
                    var used = 0.0
                    for fill in f.fills { used += fill }
                    xSize = cols > 0.0 && cols < used ? cols : used
                }
                let ySize = ceilOf(numItems / xSize)
                var width = xSize * (f.maxWidth + p) + p
                var height = compact ? f.rowSum + Double(f.rowCount) * p + p : ySize * (f.maxHeight + p) + p
                if width < f.siblingWidth {
                    width = f.siblingWidth
                    if !compact { height = f.siblingHeight }
                    let childWidth = (f.siblingWidth - xSize * p - p) / xSize
                    let childHeight = (f.siblingHeight - ySize * p - p) / ySize
                    for (k, c) in children.enumerated() where o.sized[c] {
                        // Reflowed, each block as wide as the columns it fills.
                        o.width[c] = compact ? childWidth * f.fills[k] + p * (f.fills[k] - 1.0) : childWidth
                        if !compact { o.height[c] = childHeight }
                        o.x[c] = 0.0
                        o.y[c] = 0.0
                    }
                }
                let own = o.sized[b] && o.width[b] == o.width[b] ? o.width[b] : 0.0
                if width < own {
                    width = own
                    let num = compact ? xSize : cols > 0.0 ? min(Double(children.count), cols) : Double(children.count)
                    if num > 0.0 {
                        let childWidth = (width - num * p - p) / num
                        for (k, c) in children.enumerated() where o.sized[c] {
                            o.width[c] = compact ? childWidth * f.fills[k] + p * (f.fills[k] - 1.0) : childWidth
                        }
                    }
                }
                // merfolk's reflow: a group drawn taller than its grid (a label taller than what it holds) is laid out
                // at least that tall, as a block is, so its row grows to it once.
                if compact, let leastHeight, b < leastHeight.count, height < leastHeight[b] { height = leastHeight[b] }
                o.sized[b] = true
                o.width[b] = width
                o.height[b] = height
                o.x[b] = 0.0
                o.y[b] = 0.0
                stack.removeLast()
            }
        }
        return true
    }

    private static func ceilOf(_ v: Double) -> Double { -(-v).rounded(.down) }

    /// layoutBlocks: each block's children placed in its grid, the root's first, then each block's in turn.
    private static func layoutBlocks(
        _ model: BlockModel, _ o: inout BlockLaidOut, _ columns: [Double], _ span: [Double], _ p: Double, _ compact: Bool
    ) {
        var queue: [Int] = [0]
        var q = 0
        while q < queue.count {
            let b = queue[q]
            q += 1
            if b < 0 || b >= model.nodes.count { continue }
            let children = model.nodes[b].children.filter { $0 >= 0 && $0 < model.nodes.count }
            if children.isEmpty { continue }
            let cols = columns[b]
            // Each row as tall as its tallest block, the rows' tops `padding` apart.
            // parity: row numbers from rowOf: whole numbers from +0.0 up, never -0.0 or NaN.
            var rowHeight: [Double: Double] = [:] // lookup only, never iterated
            var rows: [Double] = []
            var colPos = 0.0
            for c in children {
                let py = rowOf(cols, colPos)
                let current = rowHeight[py]
                // A row is in the map only once a block taller than 0 is in it, as in Mermaid. Reflowed, a space
                // is not one: a row of spaces alone takes no room, as setBlockSizes sized the grid.
                if (!compact || model.nodes[c].type != .space) && o.height[c] > (current ?? 0.0) {
                    if current == nil { rows.append(py) }
                    rowHeight[py] = o.height[c]
                }
                colPos += filled(span[c], cols, colPos)
            }
            // parity: distinct row numbers (keys of rowHeight).
            rows.sort()
            // parity: row numbers from rowOf: whole numbers from +0.0 up, never -0.0 or NaN.
            var rowOffset: [Double: Double] = [:] // lookup only, never iterated
            var offset = 0.0
            for r in rows {
                rowOffset[r] = offset
                offset += (rowHeight[r] ?? 0.0) + p
            }
            var columnPos = 0.0
            var startingX = rowStart(o.x[b], o.width[b], p)
            var rowPos = 0.0
            for c in children {
                let py = rowOf(cols, columnPos)
                if py != rowPos {
                    rowPos = py
                    startingX = rowStart(o.x[b], o.width[b], p)
                }
                let halfWidth = o.width[c] / 2.0
                o.x[c] = startingX + p + halfWidth
                startingX = o.x[c] + halfWidth
                let rowYOffset = rowOffset[py] ?? 0.0
                let rh = rowHeight[py] ?? o.height[c]
                o.y[c] = o.y[b] - o.height[b] / 2.0 + rowYOffset + rh / 2.0 + p
                queue.append(c)
                columnPos += filled(span[c], cols, columnPos)
            }
        }
    }

    /// `block?.size?.x ? block.size.x + (-block.size.width / 2 || 0) : -padding`.
    private static func rowStart(_ x: Double, _ width: Double, _ p: Double) -> Double {
        if x == 0.0 || x != x { return -p }
        let half = -width / 2.0
        return x + (half == 0.0 || half != half ? 0.0 : half)
    }

    /// calculateBlockPosition's row: one row for auto columns, one block a row for 1, else the integer division.
    private static func rowOf(_ columns: Double, _ position: Double) -> Double {
        if columns < 0.0 { return 0.0 }
        if columns == 1.0 { return position }
        return (position / columns).rounded(.down)
    }

    /// The columns a block fills: its span, cut at the end of its row when there are columns.
    private static func filled(_ span: Double, _ columns: Double, _ position: Double) -> Double {
        if columns > 0.0 {
            let room = columns - position.truncatingRemainder(dividingBy: columns)
            if room < span { return room }
        }
        return span
    }
}
