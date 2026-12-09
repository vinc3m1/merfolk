// The Ishikawa (fishbone) diagram's layout and scene: internal. Port changes line by line to
// IshikawaScene.kt. Arithmetic, floor and sqrt only (tools/check-float-ops.sh).
//
// The geometry is Mermaid 12.2.0's ishikawa renderer (diagrams/ishikawa/ishikawaRenderer.ts; MIT
// License, Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md), with merfolk's
// measured text where Mermaid reads the SVG's boxes (getBBox), and a layout font size L of 16/14 of
// the theme's font size (Mermaid lays out with its configuration's 16 and draws at the redux themes' 14):
// - The effect is the head at the right: a flat side 0 wide at x 0 and a quadratic bulge to 2.4 w,
//   w = max(60, text width + 6), h = max(40, text height × 2 + 40), its text centred 3 right of the
//   middle of w and wrapped at max(6, floor(110 / (0.6 L))) characters (11). The spine runs left
//   from it at y = max(250, the upper side's bone length).
// - Causes alternate above (first, third, …) and below the spine, in pairs from the head leftwards:
//   each pair starts where the leftmost text of the pair before it starts (20 left of the head for the
//   first). A cause's bone runs up or down and left at 82° from the spine, as long as its side's share
//   of 500 by descendants (at least 75 and at least 2 L per descendant of its largest cause),
//   a fifth of that for a cause with none; its text, not wrapped, in a box 20 wider on each side and 2
//   taller, centred 11 beyond the bone's end. merfolk's one change: a box of the first pair that would
//   cover the head (a short bone, a tall head) is moved out along its bone until it clears the head by 4.
// - A cause's descendants are spread evenly along its bone's height: even depths (2, 4, …) in preorder,
//   odd depths in postorder, the side above walked in reverse. An even-depth node is a horizontal bone
//   from its parent's bone at its height, 30 long (60 + 5 per child with children), its text ending at
//   the bone's left end; an odd-depth node a bone at 82° from the k-th of its parent's evenly spaced
//   points to its height, its text ending there, sitting on it above the spine and hanging from it below.
//   Texts are wrapped at 15 characters.
// - Each bone has an arrowhead at the end that meets its parent (Mermaid's marker, 6 × 3 its stroke
//   width); bones are 2 wide for causes, 1 for the rest, the spine 2.
// - The canvas is everything drawn with `ishikawa.diagramPadding` (20) round it.
// Colours are the redux themes' as Mermaid's ishikawa styles apply them: lines and arrowheads in
// `lineColor`, the head and the causes' boxes filled with `mainBkg` and outlined in `lineColor`, text in
// `textColor` at the theme's font size, the head's at weight 600 and the others at 400, as Mermaid's
// redux styles draw them.
//
// Adaptive, for a bounded width the fishbone does not fit at readable size: the same tree as an outline
// running down (Adaptations.flipDirection), when that is narrower: the head at the top left, the spine
// down from it, each cause in its box to the right of the spine on a bone of its own, its descendants
// under it, each level set in under its parent on a bone from its parent's connector, texts wrapped to
// the width left. After a turn it stays or turns back by FlipPolicy's rule.

enum IshikawaScene {
    private static let spineBaseLength = 250.0
    private static let spineStart = 20.0
    private static let boneStub = 30.0
    private static let boneBase = 60.0
    private static let bonePerChild = 5.0

    /// The cosine and sine of 82°, as JavaScript computes them for the renderer (82π/180 radians).
    private static let cosA = 0.1391731009600657
    private static let sinA = 0.9902680687415703
    private static let causeLabelOffset = 11.0

    /// How far a first-pair cause's box keeps from the head (merfolk's).
    private static let headClearance = 4.0
    private static let boxPadX = 20.0
    private static let boxPadY = 2.0
    private static let wrapChars = 15
    private static let branchWidth = 2.0
    private static let subWidth = 1.0

    // The outline: where things sit from the spine and from each other.
    private static let headGap = 20.0
    private static let causeStub = 36.0
    private static let causeGap = 16.0
    private static let rowGap = 6.0
    private static let connectorIn = 16.0
    private static let subStub = 14.0
    private static let minWrap = 96.0
    private static let maxWrap = 280.0

    /// The head's text is 600, the redux themes' weight for it; the other texts 400.
    private static let headWeight = 600
    private static let labelWeight = 400

    /// Mermaid lays the fishbone out with its configuration's font size, 16, and draws the text at the
    /// theme's, 14 in the redux themes: merfolk keeps that ratio to its own font size.
    private static let layoutFontRatio = 16.0 / 14.0

    static let textColor = "textColor"

    /// `theme`'s palette for `dark` with `textColor` added, resolved with `source` overrides.
    private static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ control: Control) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.forScene(dark, source, control)
        var entries: [PaletteEntry] = []
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        entries.append(PaletteEntry(textColor, resolved.color(textColor) ?? Rgba(0, 0, 0, 0xff)))
        return Palette(entries)
    }

    // MARK: Texts

    /// The renderer's wrapText: `text` as it is when it is at most `maxChars` UTF-16 units long, else its
    /// words (split at white space) on lines of at most `maxChars` where they fit, a longer word alone.
    static func wrapText(_ text: String, _ maxChars: Int) -> String {
        let t = Array(text.utf16)
        if t.count <= maxChars { return text }
        var lines: [[UInt16]] = []
        var i = 0
        let n = t.count
        while i < n {
            if CharClasses.isJsSpace(t[i]) {
                i += 1
                continue
            }
            var e = i
            while e < n && !CharClasses.isJsSpace(t[e]) { e += 1 }
            let wordLength = e - i
            if !lines.isEmpty && lines[lines.count - 1].count + 1 + wordLength <= maxChars {
                lines[lines.count - 1].append(ch(" "))
                lines[lines.count - 1].append(contentsOf: t[i..<e])
            } else {
                lines.append(Array(t[i..<e]))
            }
            i = e
        }
        var out: [UInt16] = []
        for k in 0..<lines.count {
            if k > 0 { out.append(ch("\n")) }
            out.append(contentsOf: lines[k])
        }
        return utf16String(out)
    }

    /// The renderer's splitLines, then each line as SVG text shows it: `text` split at `\n` and at
    /// `<br>`, `<br/>` and `<br />` (lower case, white space before the `/`), each line's white space
    /// collapsed; joined with `\n`.
    static func displayLines(_ text: String) -> String {
        let t = Array(text.utf16)
        var out = ""
        let n = t.count
        var lineStart = 0
        var i = 0
        var first = true
        while true {
            if i < n {
                var breakEnd = -1
                if t[i] == ch("\n") {
                    breakEnd = i + 1
                } else if t[i] == ch("<") && i + 2 < n && t[i + 1] == ch("b") && t[i + 2] == ch("r") {
                    var j = i + 3
                    while j < n && CharClasses.isJsSpace(t[j]) { j += 1 }
                    if j < n && t[j] == ch("/") { j += 1 }
                    if j < n && t[j] == ch(">") { breakEnd = j + 1 }
                }
                if breakEnd < 0 {
                    i += 1
                    continue
                }
                if !first { out += "\n" }
                first = false
                out += LabelText.displayText(utf16String(Array(t[lineStart..<i])))
                lineStart = breakEnd
                i = breakEnd
                continue
            }
            if !first { out += "\n" }
            out += LabelText.displayText(utf16String(Array(t[lineStart..<n])))
            return out
        }
    }

    /// How many characters the head's text wraps at for font size `fontSize` (11 for neo-lite's 14).
    private static func headChars(_ fontSize: Double) -> Int {
        let c = (110.0 / (fontSize * layoutFontRatio * 0.6)).rounded(.down)
        if !(c > 6.0) { return 6 }
        return kotlinInt(c >= 1_000_000.0 ? 1_000_000.0 : c)
    }

    /// The text drawn for node `k` at tree depth `depth`: wrapped by characters as Mermaid does, or not in the outline.
    private static func drawnText(_ model: IshikawaModel, _ k: Int, _ depth: Int, _ fontSize: Double, _ outline: Bool) -> String {
        let label = model.nodes[k].label
        if k == 0 { return displayLines(wrapText(label, headChars(fontSize))) }
        if depth == 1 || outline { return displayLines(label) }
        return displayLines(wrapText(label, wrapChars))
    }

    // MARK: The tree

    /// Each node's children in source order, and its depth (the effect 0, its causes 1).
    private struct Tree {
        let children: [[Int]]
        let depth: [Int]
    }

    private static func tree(_ model: IshikawaModel) -> Tree {
        let n = model.nodes.count
        var lists = [[Int]](repeating: [], count: n)
        var depth = [Int](repeating: 0, count: n)
        if n > 1 {
            for k in 1..<n {
                let p = model.nodes[k].parent ?? 0
                depth[k] = depth[p] + 1
                lists[p].append(k)
            }
        }
        return Tree(children: lists, depth: depth)
    }

    // MARK: Layout

    /// A text's size and the offsets its placement needs: measured, or guessed for the size estimate.
    private struct Block {
        let width: Double
        let height: Double
        let firstBaseline: Double
        let firstTop: Double
        let pitch: Double
        let lines: Int
    }

    private static func block(_ m: TextMeasurement, _ fontSize: Double) -> Block {
        let lines = m.lines.count
        if lines == 0 {
            return Block(width: m.width, height: m.height, firstBaseline: fontSize * 0.925, firstTop: fontSize * 0.125, pitch: fontSize * 1.25, lines: 1)
        }
        let first = m.lines[0]
        let pitch = lines > 1 ? m.lines[1].baseline - first.baseline : fontSize * 1.25
        return Block(width: m.width, height: m.height, firstBaseline: first.baseline, firstTop: first.baseline - first.ascent, pitch: pitch, lines: lines)
    }

    /// A guessed text: 0.6 em a character, wrapped at `wrap` (none when infinite), 1.25 em a line.
    private static func guess(_ text: String, _ fontSize: Double, _ wrap: Double) -> Block {
        let t = Array(text.utf16)
        var lines = 0
        var widest = 0.0
        var start = 0
        while start <= t.count {
            var e = start
            while e < t.count && t[e] != ch("\n") { e += 1 }
            let w = Double(e - start) * fontSize * 0.6
            if wrap != Double.infinity && w > wrap {
                let rows = (w / wrap).rounded(.down)
                // parity: rows is at most the label's length, 2,000.
                lines += rows * wrap < w ? Int(rows) + 1 : Int(rows)
                if wrap > widest { widest = wrap }
            } else {
                lines += 1
                if w > widest { widest = w }
            }
            start = e + 1
        }
        if lines < 1 { lines = 1 }
        return Block(
            width: widest, height: Double(lines) * fontSize * 1.25, firstBaseline: fontSize * 0.925, firstTop: fontSize * 0.125, pitch: fontSize * 1.25,
            lines: lines
        )
    }

    /// Where everything is, in diagram points: per node its text's top left, its bone (from the end that
    /// meets its parent; none for the effect) and its bone's width, a cause's box, a connector down to its
    /// last child (the outline); the head and the spine.
    private final class Laid {
        var textLeft: [Double]
        var textTop: [Double]
        var boneX0: [Double]
        var boneY0: [Double]
        var boneX1: [Double]
        var boneY1: [Double]
        var boneWidth: [Double]
        var hasBox: [Bool]
        var connectorTop: [Double]
        var connectorBottom: [Double]
        var connectorX: [Double]
        var hasConnector: [Bool]

        /// Nodes in draw order.
        var order: [Int] = []
        var headX = 0.0
        var headY = 0.0
        var headW = 0.0
        var headH = 0.0
        var spineX0 = 0.0
        var spineY0 = 0.0
        var spineX1 = 0.0
        var spineY1 = 0.0
        var hasSpine = false
        var outline = false
        var width = 0.0
        var height = 0.0

        // The bounds of what is drawn, before the canvas is placed round it.
        var minX = Double.infinity
        var minY = Double.infinity
        var maxX = -Double.infinity
        var maxY = -Double.infinity

        init(_ n: Int) {
            textLeft = [Double](repeating: 0.0, count: n)
            textTop = [Double](repeating: 0.0, count: n)
            boneX0 = [Double](repeating: 0.0, count: n)
            boneY0 = [Double](repeating: 0.0, count: n)
            boneX1 = [Double](repeating: 0.0, count: n)
            boneY1 = [Double](repeating: 0.0, count: n)
            boneWidth = [Double](repeating: 0.0, count: n)
            hasBox = [Bool](repeating: false, count: n)
            connectorTop = [Double](repeating: 0.0, count: n)
            connectorBottom = [Double](repeating: 0.0, count: n)
            connectorX = [Double](repeating: 0.0, count: n)
            hasConnector = [Bool](repeating: false, count: n)
        }

        func add(_ x0: Double, _ y0: Double, _ x1: Double, _ y1: Double) {
            if x0 < minX { minX = x0 }
            if y0 < minY { minY = y0 }
            if x1 > maxX { maxX = x1 }
            if y1 > maxY { maxY = y1 }
        }
    }

    /// A bone's arrowhead: the tip at (`x0`, `y0`), pointing away from (`x1`, `y1`); nil for a bone of no length.
    private static func arrow(_ x0: Double, _ y0: Double, _ x1: Double, _ y1: Double, _ width: Double) -> [Double]? {
        let dx = x1 - x0
        let dy = y1 - y0
        let len = (dx * dx + dy * dy).squareRoot()
        if !(len > 0.0) { return nil }
        let ux = dx / len
        let uy = dy / len
        let l = width * 6.0
        let h = width * 3.0
        let bx = x0 + ux * l
        let by = y0 + uy * l
        return [x0, y0, bx - uy * h, by + ux * h, bx + uy * h, by - ux * h]
    }

    /// Adds what node `k` draws to `laid`'s bounds: its text, its box, its bone and arrowhead, its connector.
    private static func bound(_ laid: Laid, _ k: Int, _ b: Block) {
        let l = laid.textLeft[k]
        let t = laid.textTop[k]
        if laid.hasBox[k] {
            laid.add(l - boxPadX - 1.0, t - boxPadY - 1.0, l + b.width + boxPadX + 1.0, t + b.height + boxPadY + 1.0)
        } else {
            laid.add(l, t, l + b.width, t + b.height)
        }
        if k > 0 {
            let w = laid.boneWidth[k] / 2.0
            let x0 = laid.boneX0[k]
            let y0 = laid.boneY0[k]
            let x1 = laid.boneX1[k]
            let y1 = laid.boneY1[k]
            laid.add(min(x0, x1) - w, min(y0, y1) - w, max(x0, x1) + w, max(y0, y1) + w)
            if let a = arrow(x0, y0, x1, y1, laid.boneWidth[k]) {
                var i = 0
                while i < 6 {
                    laid.add(a[i], a[i + 1], a[i], a[i + 1])
                    i += 2
                }
            }
        }
        if laid.hasConnector[k] { laid.add(laid.connectorX[k] - 0.5, laid.connectorTop[k], laid.connectorX[k] + 0.5, laid.connectorBottom[k]) }
    }

    /// The head, its text and the spine in `laid`'s bounds; then everything moved so the bounds start at `padding`.
    private static func place(_ laid: Laid, _ blocks: [Block], _ padding: Double) {
        laid.add(laid.headX - 1.0, laid.headY - laid.headH / 2.0 - 1.0, laid.headX + laid.headW * 1.2 + 1.0, laid.headY + laid.headH / 2.0 + 1.0)
        let b0 = blocks[0]
        laid.add(laid.textLeft[0], laid.textTop[0], laid.textLeft[0] + b0.width, laid.textTop[0] + b0.height)
        if laid.hasSpine {
            laid.add(
                min(laid.spineX0, laid.spineX1) - 1.0, min(laid.spineY0, laid.spineY1) - 1.0, max(laid.spineX0, laid.spineX1) + 1.0,
                max(laid.spineY0, laid.spineY1) + 1.0
            )
        }
        if blocks.count > 1 {
            for k in 1..<blocks.count { bound(laid, k, blocks[k]) }
        }
        let dx = padding - laid.minX
        let dy = padding - laid.minY
        for k in 0..<blocks.count {
            laid.textLeft[k] += dx
            laid.textTop[k] += dy
            laid.boneX0[k] += dx
            laid.boneY0[k] += dy
            laid.boneX1[k] += dx
            laid.boneY1[k] += dy
            laid.connectorX[k] += dx
            laid.connectorTop[k] += dy
            laid.connectorBottom[k] += dy
        }
        laid.headX += dx
        laid.headY += dy
        laid.spineX0 += dx
        laid.spineY0 += dy
        laid.spineX1 += dx
        laid.spineY1 += dy
        laid.width = laid.maxX - laid.minX + padding * 2.0
        laid.height = laid.maxY - laid.minY + padding * 2.0
    }

    /// The head with its text `b0`, its flat side at x 0 and its middle at `y`.
    private static func head(_ laid: Laid, _ b0: Block, _ y: Double) {
        let w = max(60.0, b0.width + 6.0)
        let h = max(40.0, b0.height * 2.0 + 40.0)
        laid.headX = 0.0
        laid.headY = y
        laid.headW = w
        laid.headH = h
        laid.textLeft[0] = (w - b0.width) / 2.0 + 3.0
        laid.textTop[0] = y - b0.height / 2.0
    }

    /// One bone of a cause's subtree as the renderer keeps it: its ends and how many children it has drawn.
    private final class Bone {
        let x0: Double
        let y0: Double
        let x1: Double
        let y1: Double
        let childCount: Int
        var drawn = 0

        init(_ x0: Double, _ y0: Double, _ x1: Double, _ y1: Double, _ childCount: Int) {
            self.x0 = x0
            self.y0 = y0
            self.x1 = x1
            self.y1 = y1
            self.childCount = childCount
        }
    }

    /// Mermaid's fishbone: see the file's header.
    private static func fishbone(_ model: IshikawaModel, _ tree: Tree, _ blocks: [Block], _ fontSize: Double) -> Laid {
        let n = model.nodes.count
        let laid = Laid(n)
        let causes = tree.children[0]
        var order = [Int](repeating: 0, count: n - 1)
        var drawn = 0
        if causes.isEmpty {
            head(laid, blocks[0], spineBaseLength)
            laid.order = order
            place(laid, blocks, model.diagramPadding)
            return laid
        }
        // Descendants of each node, from the last node back (a child comes after its parent).
        var descendants = [Int](repeating: 0, count: n)
        var k = n - 1
        while k >= 1 {
            let p = model.nodes[k].parent ?? 0
            descendants[p] += 1 + descendants[k]
            k -= 1
        }
        var upperTotal = 0
        var upperMax = 0
        var lowerTotal = 0
        var lowerMax = 0
        for i in 0..<causes.count {
            let d = descendants[causes[i]]
            if i % 2 == 0 {
                upperTotal += d
                if d > upperMax { upperMax = d }
            } else {
                lowerTotal += d
                if d > lowerMax { lowerMax = d }
            }
        }
        var upperLen = spineBaseLength
        var lowerLen = spineBaseLength
        let total = upperTotal + lowerTotal
        if total > 0 {
            let pool = spineBaseLength * 2.0
            let minLen = spineBaseLength * 0.3
            upperLen = max(minLen, pool * (Double(upperTotal) / Double(total)))
            lowerLen = max(minLen, pool * (Double(lowerTotal) / Double(total)))
        }
        let minSpacing = fontSize * layoutFontRatio * 2.0
        upperLen = max(upperLen, Double(upperMax) * minSpacing)
        lowerLen = max(lowerLen, Double(lowerMax) * minSpacing)
        let spineY = max(upperLen, spineBaseLength)
        head(laid, blocks[0], spineY)
        var spineX = -spineStart
        let pairs = (causes.count + 1) / 2
        for p in 0..<pairs {
            var left = Double.infinity
            for side in 0..<2 {
                let i = p * 2 + side
                if i >= causes.count { continue }
                let dir = side == 0 ? -1.0 : 1.0
                let len = side == 0 ? upperLen : lowerLen
                let l = branch(tree, blocks, laid, causes[i], spineX, spineY, dir, len, p == 0, &order, drawn)
                drawn += 1 + descendants[causes[i]]
                if l < left { left = l }
            }
            spineX = left
        }
        laid.hasSpine = true
        laid.spineX0 = spineX
        laid.spineY0 = spineY
        laid.spineX1 = 0.0
        laid.spineY1 = spineY
        laid.order = order
        place(laid, blocks, model.diagramPadding)
        return laid
    }

    /// The renderer's drawBranch for cause `c` from (`startX`, `startY`) on the side `dir` (-1 above, 1
    /// below) with its side's bone `length`; its nodes go into `order` from `at`. Returns the left of the
    /// leftmost text it placed.
    private static func branch(
        _ tree: Tree, _ blocks: [Block], _ laid: Laid, _ c: Int, _ startX: Double, _ startY: Double, _ dir: Double, _ length: Double,
        _ firstPair: Bool, _ order: inout [Int], _ at: Int
    ) -> Double {
        let children = tree.children[c]
        var lineLen = length * (!children.isEmpty ? 1.0 : 0.2)
        let bc = blocks[c]
        if firstPair {
            // merfolk's: a box of the first pair that would cover the head is moved along its bone until it
            // clears the head by 4 (Mermaid draws a short cause's box over the head).
            let boxRight = startX - cosA * lineLen + bc.width / 2.0 + boxPadX
            let clear = (laid.headH / 2.0 + bc.height / 2.0 + boxPadY + headClearance - causeLabelOffset) / sinA
            if boxRight > laid.headX && lineLen < clear { lineLen = clear }
        }
        let dx = -cosA * lineLen
        let dy = sinA * lineLen * dir
        let endX = startX + dx
        let endY = startY + dy
        var next = at
        order[next] = c
        next += 1
        laid.boneX0[c] = startX
        laid.boneY0[c] = startY
        laid.boneX1[c] = endX
        laid.boneY1[c] = endY
        laid.boneWidth[c] = branchWidth
        laid.hasBox[c] = true
        laid.textLeft[c] = endX - bc.width / 2.0
        laid.textTop[c] = endY + causeLabelOffset * dir - bc.height / 2.0
        var left = laid.textLeft[c]
        if children.isEmpty { return left }

        // flattenTree: even depths in preorder, odd depths in postorder; above the spine in reverse.
        var entries: [Int] = []
        var parentEntry: [Int] = []
        var yOrder: [Int] = []
        // Frames: the children being walked, the next one, the entry that owns them (-1 for the cause).
        var frameItems: [[Int]] = []
        var framePos: [Int] = []
        var frameOwner: [Int] = []
        frameItems.append(ordered(children, dir))
        framePos.append(0)
        frameOwner.append(-1)
        while !frameItems.isEmpty {
            let f = frameItems.count - 1
            let pos = framePos[f]
            if pos == frameItems[f].count {
                let owner = frameOwner[f]
                frameItems.removeLast()
                framePos.removeLast()
                frameOwner.removeLast()
                if owner >= 0 && tree.depth[entries[owner]] % 2 == 1 { yOrder.append(owner) }
                continue
            }
            framePos[f] = pos + 1
            let k = frameItems[f][pos]
            let idx = entries.count
            entries.append(k)
            parentEntry.append(frameOwner[f])
            let even = tree.depth[k] % 2 == 0
            if even { yOrder.append(idx) }
            let gc = tree.children[k]
            if !gc.isEmpty {
                frameItems.append(ordered(gc, dir))
                framePos.append(0)
                frameOwner.append(idx)
            } else if !even {
                yOrder.append(idx)
            }
        }
        let count = entries.count
        var ys = [Double](repeating: 0.0, count: count)
        for slot in 0..<yOrder.count { ys[yOrder[slot]] = startY + dy * (Double(slot + 1) / Double(count + 1)) }

        var bones = [Bone?](repeating: nil, count: count)
        let root = Bone(startX, startY, endX, endY, children.count)
        let diagonalX = -cosA
        let diagonalY = sinA * dir
        for i in 0..<count {
            let k = entries[i]
            order[next] = k
            next += 1
            let y = ys[i]
            let pe = parentEntry[i]
            let par = pe < 0 ? root : (bones[pe] ?? root)
            let cc = tree.children[k].count
            let b = blocks[k]
            let bx0: Double
            let by0: Double
            let bx1: Double
            if tree.depth[k] % 2 == 0 {
                // A horizontal bone: from the parent's diagonal at this height, leftwards.
                let dyP = par.y1 - par.y0
                bx0 = lerp(par.x0, par.x1, dyP != 0.0 ? (y - par.y0) / dyP : 0.5)
                by0 = y
                bx1 = bx0 - (cc > 0 ? boneBase + Double(cc) * bonePerChild : boneStub)
                laid.textLeft[k] = bx1 - b.width
                laid.textTop[k] = y - b.height / 2.0
            } else {
                // A diagonal bone: from the next of the parent's evenly spaced points, to this height.
                let kk = par.drawn
                par.drawn += 1
                bx0 = lerp(par.x0, par.x1, Double(par.childCount - kk) / Double(par.childCount + 1))
                by0 = par.y0
                bx1 = bx0 + diagonalX * ((y - by0) / diagonalY)
                laid.textLeft[k] = bx1 - b.width
                let middle = y - Double(b.lines - 1) * b.pitch / 2.0
                laid.textTop[k] = dir < 0.0 ? middle - b.firstBaseline : middle - b.firstTop
            }
            laid.boneX0[k] = bx0
            laid.boneY0[k] = by0
            laid.boneX1[k] = bx1
            laid.boneY1[k] = y
            laid.boneWidth[k] = subWidth
            if cc > 0 { bones[i] = Bone(bx0, by0, bx1, y, cc) }
            if laid.textLeft[k] < left { left = laid.textLeft[k] }
        }
        return left
    }

    /// `items` as flattenTree walks them: reversed above the spine.
    private static func ordered(_ items: [Int], _ dir: Double) -> [Int] {
        if dir > 0.0 { return items }
        return Array(items.reversed())
    }

    private static func lerp(_ a: Double, _ b: Double, _ t: Double) -> Double { a + (b - a) * t }

    /// The outline running down: see the file's header.
    private static func outline(_ model: IshikawaModel, _ tree: Tree, _ blocks: [Block]) -> Laid {
        let n = model.nodes.count
        let laid = Laid(n)
        laid.outline = true
        let b0 = blocks[0]
        head(laid, b0, 0.0)
        let headBottom = laid.headH / 2.0
        var y = headBottom + headGap
        var order = [Int](repeating: 0, count: n - 1)
        var next = 0
        var anchor = [Double](repeating: 0.0, count: n)
        var bottom = [Double](repeating: 0.0, count: n)
        var lastCause = 0.0
        var stack: [Int] = []
        for c in tree.children[0] {
            order[next] = c
            next += 1
            let bc = blocks[c]
            laid.hasBox[c] = true
            laid.textLeft[c] = causeStub + boxPadX
            laid.textTop[c] = y + boxPadY
            let cy = y + (bc.height + boxPadY * 2.0) / 2.0
            laid.boneX0[c] = 0.0
            laid.boneY0[c] = cy
            laid.boneX1[c] = causeStub
            laid.boneY1[c] = cy
            laid.boneWidth[c] = branchWidth
            lastCause = cy
            anchor[c] = causeStub + connectorIn
            y += bc.height + boxPadY * 2.0
            bottom[c] = y
            // The cause's descendants in preorder, each under its parent's connector.
            stack.removeAll()
            let cc = tree.children[c]
            for child in cc.reversed() { stack.append(child) }
            while let k = stack.popLast() {
                order[next] = k
                next += 1
                let p = model.nodes[k].parent ?? 0
                let b = blocks[k]
                y += rowGap
                let left = anchor[p] + subStub
                laid.textLeft[k] = left
                laid.textTop[k] = y
                let ky = y + b.height / 2.0
                laid.boneX0[k] = anchor[p]
                laid.boneY0[k] = ky
                laid.boneX1[k] = left - 4.0
                laid.boneY1[k] = ky
                laid.boneWidth[k] = subWidth
                laid.hasConnector[p] = true
                laid.connectorX[p] = anchor[p]
                laid.connectorTop[p] = bottom[p]
                laid.connectorBottom[p] = ky
                anchor[k] = left + connectorIn / 2.0
                y += b.height
                bottom[k] = y
                for child in tree.children[k].reversed() { stack.append(child) }
            }
            y += causeGap
        }
        laid.hasSpine = true
        laid.spineX0 = 0.0
        laid.spineY0 = 0.0
        laid.spineX1 = 0.0
        laid.spineY1 = lastCause
        laid.order = order
        place(laid, blocks, model.diagramPadding)
        return laid
    }

    /// How wide the outline wraps the text of a node at `depth` for the width `room`.
    private static func outlineWrap(_ depth: Int, _ room: Double) -> Double {
        let left = depth <= 1 ? causeStub + boxPadX * 2.0 : causeStub + connectorIn + subStub + Double(depth - 2) * (subStub + connectorIn / 2.0)
        let w = room - left
        if !(w > minWrap) { return minWrap }
        return w > maxWrap ? maxWrap : w
    }

    // MARK: Scene

    private static func requests(_ model: IshikawaModel, _ tree: Tree, _ fontSize: Double, _ outline: Bool, _ room: Double) -> [TextRequest] {
        var out: [TextRequest] = []
        for k in 0..<model.nodes.count {
            let d = tree.depth[k]
            let wrap = outline && k > 0 ? outlineWrap(d, room) : Double.infinity
            out.append(TextRequest(drawnText(model, k, d, fontSize, outline), size: fontSize, maxWidth: wrap, weight: k == 0 ? headWeight : labelWeight))
        }
        return out
    }

    static func scene(
        _ model: IshikawaModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?
    ) -> SceneResult {
        let n = model.nodes.count
        let size = theme.metrics.fontSize
        if n == 0 { return SceneResult(empty(model, theme, control, viewport, policy), []) }
        let budget = viewport.budget(size)
        let adaptive = policy == .adaptive && budget != Double.infinity
        let room = budget - model.diagramPadding * 2.0
        let tree = tree(model)
        var fallback = false

        func measure(_ outline: Bool) -> ([TextRequest], [TextMeasurement])? {
            let reqs = requests(model, tree, size, outline, room)
            if !control.charge(reqs.count) { return nil }
            var measured = Planner.measureOnce(measurer, reqs)
            if !control.charge(0) { return nil }
            if measured == nil {
                fallback = true
                measured = TestTextMeasurer().measure(reqs)
            }
            return (reqs, measured ?? [])
        }

        guard var m = measure(false) else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        var laid = fishbone(model, tree, m.1.map { block($0, size) }, size)
        var layouts = 1
        var rounds = 1
        var adaptations: [String] = []
        var decision = AdaptationDecision.none
        let flip = FlipPolicy.of(canFlip: adaptive && IshikawaFamily.canFlip(model), budget: budget, streaming: viewport.streaming, prior: prior)
        if flip.tries(laid.width) {
            guard let m2 = measure(true) else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
            rounds += 1
            let turned = outline(model, tree, m2.1.map { block($0, size) })
            layouts += 1
            if flip.narrower(turned.width, laid.width) {
                laid = turned
                m = m2
                adaptations.append(Adaptations.flipDirection)
                decision = AdaptationDecision.flippedDecision
            }
        }
        if !control.charge(n) { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        let floor = viewport.widthClass.floor
        let fitTextSize = !viewport.widthClass.isBounded || !(laid.width > floor) ? size : size * (floor / laid.width)
        let report = AdaptationReport(
            adaptations, fallback, policy, policy == .adaptive ? viewport.widthClass : WidthClass.unbounded,
            laid.outline ? .tb : nil, nil, 0, !viewport.widthClass.isBounded || laid.width <= budget, fitTextSize,
            rounds, layouts, decision
        )
        return SceneResult(build(model, tree, laid, m.0, m.1, theme, report, control), [])
    }

    private static func line(_ x0: Double, _ y0: Double, _ x1: Double, _ y1: Double, _ width: Double) -> DrawOp {
        .path(DrawOp.Path([.moveTo(x: x0, y: y0), .lineTo(x: x1, y: y1)], nil, Stroke(.token(Tokens.lineColor), width, [])))
    }

    private static func arrowOp(_ a: [Double]) -> DrawOp {
        .path(
            DrawOp.Path(
                [.moveTo(x: a[0], y: a[1]), .lineTo(x: a[2], y: a[3]), .lineTo(x: a[4], y: a[5]), .close],
                .token(Tokens.lineColor), nil
            )
        )
    }

    private static func build(
        _ model: IshikawaModel, _ tree: Tree, _ laid: Laid, _ requests: [TextRequest], _ measured: [TextMeasurement], _ theme: Theme,
        _ report: AdaptationReport, _ control: Control
    ) -> Scene? {
        let n = model.nodes.count
        let text: ColorRef = .token(textColor)
        let outlineStroke = Stroke(.token(Tokens.lineColor), branchWidth, [])
        let fill: ColorRef = .token(Tokens.mainBkg)
        var ops: [DrawOp] = []
        var elements = [SceneElement?](repeating: nil, count: n)

        // The effect: the spine, the head and its text.
        let effect = model.nodes[0]
        var headOps: [DrawOp] = []
        if laid.hasSpine { headOps.append(line(laid.spineX0, laid.spineY0, laid.spineX1, laid.spineY1, branchWidth)) }
        let hx = laid.headX
        let hy = laid.headY
        let w = laid.headW
        let h = laid.headH
        // `M 0 -h/2 L 0 h/2 Q 2.4w 0 0 -h/2 Z`, the quadratic as a cubic.
        headOps.append(
            .path(
                DrawOp.Path(
                    [
                        .moveTo(x: hx, y: hy - h / 2.0),
                        .lineTo(x: hx, y: hy + h / 2.0),
                        .cubicTo(x1: hx + w * 1.6, y1: hy + h / 6.0, x2: hx + w * 1.6, y2: hy - h / 6.0, x: hx, y: hy - h / 2.0),
                        .close,
                    ],
                    fill, outlineStroke
                )
            )
        )
        let m0 = measured[0]
        headOps.append(.text(SceneText.placed(requests[0], m0, left: laid.textLeft[0], top: laid.textTop[0], width: m0.width, align: .center, color: text)))
        ops.append(.group(DrawOp.Group(effect.elementId, headOps)))
        let headBox = Box(hx, hy - h / 2.0, w * 1.2, h)
        let causes = tree.children[0].count
        let spokenEffect = "Effect: " + LabelText.oneLine(LabelText.displayText(effect.label)) + ", " + String(causes) + (causes == 1 ? " cause" : " causes")
        elements[0] = SceneElement(
            effect.elementId, .node, headBox, .roundedRect(HitShape.RoundedRect(headBox, 0.0)), textBox(laid, 0, m0), spokenEffect, 0, nil, effect.range
        )

        for k in laid.order {
            if !control.charge(1) { return nil }
            let node = model.nodes[k]
            let mk = measured[k]
            var group: [DrawOp] = []
            group.append(line(laid.boneX0[k], laid.boneY0[k], laid.boneX1[k], laid.boneY1[k], laid.boneWidth[k]))
            if let a = arrow(laid.boneX0[k], laid.boneY0[k], laid.boneX1[k], laid.boneY1[k], laid.boneWidth[k]) { group.append(arrowOp(a)) }
            if laid.hasConnector[k] { group.append(line(laid.connectorX[k], laid.connectorTop[k], laid.connectorX[k], laid.connectorBottom[k], subWidth)) }
            let tb = textBox(laid, k, mk)
            let bounds: Box
            if laid.hasBox[k] {
                bounds = Box(tb.x - boxPadX, tb.y - boxPadY, tb.width + boxPadX * 2.0, tb.height + boxPadY * 2.0)
                group.append(.rect(DrawOp.Rect(bounds.x, bounds.y, bounds.width, bounds.height, 0.0, fill, outlineStroke)))
            } else {
                bounds = tb
            }
            // Mermaid's anchors: a cause's text in the middle of its box, a sub-cause's ending at its bone.
            let align: TextAlign = laid.outline ? .left : laid.hasBox[k] ? .center : .right
            group.append(.text(SceneText.placed(requests[k], mk, left: laid.textLeft[k], top: laid.textTop[k], width: mk.width, align: align, color: text)))
            ops.append(.group(DrawOp.Group(node.elementId, group)))
            let parent = model.nodes[node.parent ?? 0]
            let spoken = "Cause of " + LabelText.oneLine(LabelText.displayText(parent.label)) + ": " + LabelText.oneLine(LabelText.displayText(node.label))
            elements[k] = SceneElement(node.elementId, .node, bounds, .roundedRect(HitShape.RoundedRect(bounds, 0.0)), tb, spoken, k, nil, node.range)
        }

        var list: [SceneElement] = []
        for e in elements { if let e { list.append(e) } }
        var source: [ThemeOverride] = []
        for v in theme.sources.variables(model.themeVariables) { source.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let light = palette(theme, false, source, control)
        let dark = palette(theme, true, source, control)
        return Scene(laid.width, laid.height, light, dark, ops, list, report, accessibilityTitle: model.title, accessibilityDescription: nil, sourceTheme: source)
    }

    /// A diagram with no effect yet: nothing drawn, the padding alone (Mermaid draws nothing).
    private static func empty(_ model: IshikawaModel, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy) -> Scene {
        var source: [ThemeOverride] = []
        for v in theme.sources.variables(model.themeVariables) { source.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let side = model.diagramPadding * 2.0
        let report = AdaptationReport(
            [], false, policy, policy == .adaptive ? viewport.widthClass : WidthClass.unbounded,
            nil, nil, 0, true, theme.metrics.fontSize, 0, 0, AdaptationDecision.none
        )
        return Scene(
            side, side, palette(theme, false, source, control), palette(theme, true, source, control), [], [], report, accessibilityTitle: model.title,
            accessibilityDescription: nil, sourceTheme: source
        )
    }

    private static func textBox(_ laid: Laid, _ k: Int, _ m: TextMeasurement) -> Box { Box(laid.textLeft[k], laid.textTop[k], m.width, m.height) }

    /// `EstimatedSize.of` for `model`: the fishbone on texts guessed from their length (0.6 em a
    /// character, 1.25 em a line), turned into the outline under the adaptive policy when that is
    /// narrower and the fishbone does not fit.
    static func estimate(_ model: IshikawaModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        if model.nodes.isEmpty { return EstimatedSize.zero }
        let size = Theme.neoLite.metrics.fontSize
        let budget = viewport.budget(size)
        let tree = tree(model)
        let room = budget - model.diagramPadding * 2.0
        let across = fishbone(model, tree, guesses(model, tree, size, false, room), size)
        var w = across.width
        var h = across.height
        if policy == .adaptive && budget != Double.infinity && w > budget && model.nodes.count > 1 {
            let turned = outline(model, tree, guesses(model, tree, size, true, room))
            if turned.width < w {
                w = turned.width
                h = turned.height
            }
        }
        return EstimatedSize(width: w, height: h)
    }

    private static func guesses(_ model: IshikawaModel, _ tree: Tree, _ fontSize: Double, _ outline: Bool, _ room: Double) -> [Block] {
        var out: [Block] = []
        for k in 0..<model.nodes.count {
            let d = tree.depth[k]
            let wrap = outline && k > 0 ? outlineWrap(d, room) : Double.infinity
            out.append(guess(LabelLength.cut(drawnText(model, k, d, fontSize, outline)), fontSize, wrap))
        }
        return out
    }
}
