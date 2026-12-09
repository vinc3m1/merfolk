package com.makeramen.merfolk.core

import kotlin.math.floor
import kotlin.math.sqrt

// The Ishikawa (fishbone) diagram's layout and scene: internal. Port changes line by line to
// IshikawaScene.swift. Arithmetic, floor and sqrt only (tools/check-float-ops.sh).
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
// running down (Adaptations.FLIP_DIRECTION), when that is narrower: the head at the top left, the spine
// down from it, each cause in its box to the right of the spine on a bone of its own, its descendants
// under it, each level set in under its parent on a bone from its parent's connector, texts wrapped to
// the width left. After a turn it stays or turns back by FlipPolicy's rule.

internal object IshikawaScene {
    private const val SPINE_BASE_LENGTH = 250.0
    private const val SPINE_START = 20.0
    private const val BONE_STUB = 30.0
    private const val BONE_BASE = 60.0
    private const val BONE_PER_CHILD = 5.0

    /** The cosine and sine of 82°, as JavaScript computes them for the renderer (82π/180 radians). */
    private const val COS_A = 0.1391731009600657
    private const val SIN_A = 0.9902680687415703
    private const val CAUSE_LABEL_OFFSET = 11.0

    /** How far a first-pair cause's box keeps from the head (merfolk's). */
    private const val HEAD_CLEARANCE = 4.0
    private const val BOX_PAD_X = 20.0
    private const val BOX_PAD_Y = 2.0
    private const val WRAP_CHARS = 15
    private const val BRANCH_WIDTH = 2.0
    private const val SUB_WIDTH = 1.0

    // The outline: where things sit from the spine and from each other.
    private const val HEAD_GAP = 20.0
    private const val CAUSE_STUB = 36.0
    private const val CAUSE_GAP = 16.0
    private const val ROW_GAP = 6.0
    private const val CONNECTOR_IN = 16.0
    private const val SUB_STUB = 14.0
    private const val MIN_WRAP = 96.0
    private const val MAX_WRAP = 280.0

    /** The head's text is 600, the redux themes' weight for it; the other texts 400. */
    private const val HEAD_WEIGHT = 600
    private const val LABEL_WEIGHT = 400

    /**
     * Mermaid lays the fishbone out with its configuration's font size, 16, and draws the text at the
     * theme's, 14 in the redux themes: merfolk keeps that ratio to its own font size.
     */
    private const val LAYOUT_FONT_RATIO = 16.0 / 14.0

    const val TEXT_COLOR = "textColor"

    /** [theme]'s palette for [dark] with `textColor` added, resolved with [source] overrides. */
    private fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val entries = ArrayList<PaletteEntry>(base.entries.size + 1)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        entries.add(PaletteEntry(TEXT_COLOR, resolved.color(TEXT_COLOR) ?: Rgba(0, 0, 0, 0xff)))
        return Palette(entries)
    }

    // ---- Texts ----

    /**
     * The renderer's wrapText: [text] as it is when it is at most [maxChars] UTF-16 units long, else its
     * words (split at white space) on lines of at most [maxChars] where they fit, a longer word alone.
     */
    fun wrapText(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text
        val lines = ArrayList<StringBuilder>()
        var i = 0
        val n = text.length
        while (i < n) {
            if (CharClasses.isJsSpace(text[i])) {
                i++
                continue
            }
            var e = i
            while (e < n && !CharClasses.isJsSpace(text[e])) e++
            val wordLength = e - i
            val last = if (lines.isEmpty()) null else lines[lines.size - 1]
            if (last != null && last.length + 1 + wordLength <= maxChars) {
                last.append(' ').append(text, i, e)
            } else {
                lines.add(StringBuilder().append(text, i, e))
            }
            i = e
        }
        val out = StringBuilder(n)
        for (k in lines.indices) {
            if (k > 0) out.append('\n')
            out.append(lines[k])
        }
        return out.toString()
    }

    /**
     * The renderer's splitLines, then each line as SVG text shows it: [text] split at `\n` and at
     * `<br>`, `<br/>` and `<br />` (lower case, white space before the `/`), each line's white space
     * collapsed; joined with `\n`.
     */
    fun displayLines(text: String): String {
        val out = StringBuilder(text.length)
        val n = text.length
        var lineStart = 0
        var i = 0
        var first = true
        while (true) {
            if (i < n) {
                var breakEnd = -1
                if (text[i] == '\n') {
                    breakEnd = i + 1
                } else if (text[i] == '<' && i + 2 < n && text[i + 1] == 'b' && text[i + 2] == 'r') {
                    var j = i + 3
                    while (j < n && CharClasses.isJsSpace(text[j])) j++
                    if (j < n && text[j] == '/') j++
                    if (j < n && text[j] == '>') breakEnd = j + 1
                }
                if (breakEnd < 0) {
                    i++
                    continue
                }
                if (!first) out.append('\n')
                first = false
                out.append(LabelText.displayText(text.substring(lineStart, i)))
                lineStart = breakEnd
                i = breakEnd
                continue
            }
            if (!first) out.append('\n')
            out.append(LabelText.displayText(text.substring(lineStart, n)))
            return out.toString()
        }
    }

    /** How many characters the head's text wraps at for font size [fontSize] (11 for neo-lite's 14). */
    private fun headChars(fontSize: Double): Int {
        val c = floor(110.0 / (fontSize * LAYOUT_FONT_RATIO * 0.6))
        if (!(c > 6.0)) return 6
        return if (c >= 1000000.0) 1000000 else c.toInt()
    }

    /** The text drawn for node [k] at tree depth [depth]: wrapped by characters as Mermaid does, or not in the outline. */
    private fun drawnText(model: IshikawaModel, k: Int, depth: Int, fontSize: Double, outline: Boolean): String {
        val label = model.nodes[k].label
        return when {
            k == 0 -> displayLines(wrapText(label, headChars(fontSize)))
            depth == 1 || outline -> displayLines(label)
            else -> displayLines(wrapText(label, WRAP_CHARS))
        }
    }

    // ---- The tree ----

    /** Each node's children in source order, and its depth (the effect 0, its causes 1). */
    private class Tree(val children: List<IntArray>, val depth: IntArray)

    private fun tree(model: IshikawaModel): Tree {
        val n = model.nodes.size
        val counts = IntArray(n)
        val depth = IntArray(n)
        for (k in 1 until n) {
            val p = model.nodes[k].parent ?: 0
            counts[p]++
            depth[k] = depth[p] + 1
        }
        val lists = ArrayList<IntArray>(n)
        for (k in 0 until n) lists.add(IntArray(counts[k]))
        val fill = IntArray(n)
        for (k in 1 until n) {
            val p = model.nodes[k].parent ?: 0
            lists[p][fill[p]++] = k
        }
        return Tree(lists, depth)
    }

    // ---- Layout ----

    /** A text's size and the offsets its placement needs: measured, or guessed for the size estimate. */
    private class Block(val width: Double, val height: Double, val firstBaseline: Double, val firstTop: Double, val pitch: Double, val lines: Int)

    private fun block(m: TextMeasurement, fontSize: Double): Block {
        val lines = m.lines.size
        if (lines == 0) return Block(m.width, m.height, fontSize * 0.925, fontSize * 0.125, fontSize * 1.25, 1)
        val first = m.lines[0]
        val pitch = if (lines > 1) m.lines[1].baseline - first.baseline else fontSize * 1.25
        return Block(m.width, m.height, first.baseline, first.baseline - first.ascent, pitch, lines)
    }

    /** A guessed text: 0.6 em a character, wrapped at [wrap] (none when infinite), 1.25 em a line. */
    private fun guess(text: String, fontSize: Double, wrap: Double): Block {
        var lines = 0
        var widest = 0.0
        var start = 0
        while (start <= text.length) {
            var e = text.indexOf('\n', start)
            if (e < 0) e = text.length
            val w = (e - start) * fontSize * 0.6
            if (wrap != Double.POSITIVE_INFINITY && w > wrap) {
                val rows = floor(w / wrap)
                lines += if (rows * wrap < w) rows.toInt() + 1 else rows.toInt()
                if (wrap > widest) widest = wrap
            } else {
                lines++
                if (w > widest) widest = w
            }
            start = e + 1
        }
        if (lines < 1) lines = 1
        return Block(widest, lines * fontSize * 1.25, fontSize * 0.925, fontSize * 0.125, fontSize * 1.25, lines)
    }

    /**
     * Where everything is, in diagram points: per node its text's top left, its bone (from the end that
     * meets its parent; none for the effect) and its bone's width, a cause's box, a connector down to its
     * last child (the outline); the head and the spine.
     */
    private class Laid(n: Int) {
        val textLeft = DoubleArray(n)
        val textTop = DoubleArray(n)
        val boneX0 = DoubleArray(n)
        val boneY0 = DoubleArray(n)
        val boneX1 = DoubleArray(n)
        val boneY1 = DoubleArray(n)
        val boneWidth = DoubleArray(n)
        val hasBox = BooleanArray(n)
        val connectorTop = DoubleArray(n)
        val connectorBottom = DoubleArray(n)
        val connectorX = DoubleArray(n)
        val hasConnector = BooleanArray(n)

        /** Nodes in draw order. */
        var order = IntArray(0)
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
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY

        fun add(x0: Double, y0: Double, x1: Double, y1: Double) {
            if (x0 < minX) minX = x0
            if (y0 < minY) minY = y0
            if (x1 > maxX) maxX = x1
            if (y1 > maxY) maxY = y1
        }
    }

    /** A bone's arrowhead: the tip at ([x0], [y0]), pointing away from ([x1], [y1]); null for a bone of no length. */
    private fun arrow(x0: Double, y0: Double, x1: Double, y1: Double, width: Double): DoubleArray? {
        val dx = x1 - x0
        val dy = y1 - y0
        val len = sqrt(dx * dx + dy * dy)
        if (!(len > 0.0)) return null
        val ux = dx / len
        val uy = dy / len
        val l = width * 6.0
        val h = width * 3.0
        val bx = x0 + ux * l
        val by = y0 + uy * l
        return doubleArrayOf(x0, y0, bx - uy * h, by + ux * h, bx + uy * h, by - ux * h)
    }

    /** Adds what node [k] draws to [laid]'s bounds: its text, its box, its bone and arrowhead, its connector. */
    private fun bound(laid: Laid, k: Int, b: Block) {
        val l = laid.textLeft[k]
        val t = laid.textTop[k]
        if (laid.hasBox[k]) {
            laid.add(l - BOX_PAD_X - 1.0, t - BOX_PAD_Y - 1.0, l + b.width + BOX_PAD_X + 1.0, t + b.height + BOX_PAD_Y + 1.0)
        } else {
            laid.add(l, t, l + b.width, t + b.height)
        }
        if (k > 0) {
            val w = laid.boneWidth[k] / 2.0
            val x0 = laid.boneX0[k]
            val y0 = laid.boneY0[k]
            val x1 = laid.boneX1[k]
            val y1 = laid.boneY1[k]
            laid.add(minOf(x0, x1) - w, minOf(y0, y1) - w, maxOf(x0, x1) + w, maxOf(y0, y1) + w)
            val a = arrow(x0, y0, x1, y1, laid.boneWidth[k])
            if (a != null) {
                var i = 0
                while (i < 6) {
                    laid.add(a[i], a[i + 1], a[i], a[i + 1])
                    i += 2
                }
            }
        }
        if (laid.hasConnector[k]) laid.add(laid.connectorX[k] - 0.5, laid.connectorTop[k], laid.connectorX[k] + 0.5, laid.connectorBottom[k])
    }

    /** The head, its text and the spine in [laid]'s bounds; then everything moved so the bounds start at [padding]. */
    private fun place(laid: Laid, blocks: List<Block>, padding: Double) {
        laid.add(laid.headX - 1.0, laid.headY - laid.headH / 2.0 - 1.0, laid.headX + laid.headW * 1.2 + 1.0, laid.headY + laid.headH / 2.0 + 1.0)
        val b0 = blocks[0]
        laid.add(laid.textLeft[0], laid.textTop[0], laid.textLeft[0] + b0.width, laid.textTop[0] + b0.height)
        if (laid.hasSpine) {
            laid.add(minOf(laid.spineX0, laid.spineX1) - 1.0, minOf(laid.spineY0, laid.spineY1) - 1.0, maxOf(laid.spineX0, laid.spineX1) + 1.0, maxOf(laid.spineY0, laid.spineY1) + 1.0)
        }
        for (k in 1 until blocks.size) bound(laid, k, blocks[k])
        val dx = padding - laid.minX
        val dy = padding - laid.minY
        for (k in blocks.indices) {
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

    /** The head with its text [b0], its flat side at x 0 and its middle at [y]. */
    private fun head(laid: Laid, b0: Block, y: Double) {
        val w = maxOf(60.0, b0.width + 6.0)
        val h = maxOf(40.0, b0.height * 2.0 + 40.0)
        laid.headX = 0.0
        laid.headY = y
        laid.headW = w
        laid.headH = h
        laid.textLeft[0] = (w - b0.width) / 2.0 + 3.0
        laid.textTop[0] = y - b0.height / 2.0
    }

    /** One bone of a cause's subtree as the renderer keeps it: its ends and how many children it has drawn. */
    private class Bone(val x0: Double, val y0: Double, val x1: Double, val y1: Double, val childCount: Int) {
        var drawn = 0
    }

    /** Mermaid's fishbone: see the file's header. */
    private fun fishbone(model: IshikawaModel, tree: Tree, blocks: List<Block>, fontSize: Double): Laid {
        val n = model.nodes.size
        val laid = Laid(n)
        val causes = tree.children[0]
        val order = IntArray(n - 1)
        var drawn = 0
        if (causes.isEmpty()) {
            head(laid, blocks[0], SPINE_BASE_LENGTH)
            laid.order = order
            place(laid, blocks, model.diagramPadding)
            return laid
        }
        // Descendants of each node, from the last node back (a child comes after its parent).
        val descendants = IntArray(n)
        for (k in n - 1 downTo 1) {
            val p = model.nodes[k].parent ?: 0
            descendants[p] += 1 + descendants[k]
        }
        var upperTotal = 0
        var upperMax = 0
        var lowerTotal = 0
        var lowerMax = 0
        for (i in causes.indices) {
            val d = descendants[causes[i]]
            if (i % 2 == 0) {
                upperTotal += d
                if (d > upperMax) upperMax = d
            } else {
                lowerTotal += d
                if (d > lowerMax) lowerMax = d
            }
        }
        var upperLen = SPINE_BASE_LENGTH
        var lowerLen = SPINE_BASE_LENGTH
        val total = upperTotal + lowerTotal
        if (total > 0) {
            val pool = SPINE_BASE_LENGTH * 2.0
            val minLen = SPINE_BASE_LENGTH * 0.3
            upperLen = maxOf(minLen, pool * (upperTotal.toDouble() / total))
            lowerLen = maxOf(minLen, pool * (lowerTotal.toDouble() / total))
        }
        val minSpacing = fontSize * LAYOUT_FONT_RATIO * 2.0
        upperLen = maxOf(upperLen, upperMax * minSpacing)
        lowerLen = maxOf(lowerLen, lowerMax * minSpacing)
        val spineY = maxOf(upperLen, SPINE_BASE_LENGTH)
        head(laid, blocks[0], spineY)
        var spineX = -SPINE_START
        val pairs = (causes.size + 1) / 2
        for (p in 0 until pairs) {
            var left = Double.POSITIVE_INFINITY
            for (side in 0 until 2) {
                val i = p * 2 + side
                if (i >= causes.size) continue
                val dir = if (side == 0) -1.0 else 1.0
                val len = if (side == 0) upperLen else lowerLen
                val l = branch(tree, blocks, laid, causes[i], spineX, spineY, dir, len, p == 0, order, drawn)
                drawn += 1 + descendants[causes[i]]
                if (l < left) left = l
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

    /**
     * The renderer's drawBranch for cause [c] from ([startX], [startY]) on the side [dir] (-1 above, 1
     * below) with its side's bone [length]; its nodes go into [order] from [at]. Returns the left of the
     * leftmost text it placed.
     */
    private fun branch(
        tree: Tree,
        blocks: List<Block>,
        laid: Laid,
        c: Int,
        startX: Double,
        startY: Double,
        dir: Double,
        length: Double,
        firstPair: Boolean,
        order: IntArray,
        at: Int,
    ): Double {
        val children = tree.children[c]
        var lineLen = length * (if (children.isNotEmpty()) 1.0 else 0.2)
        val bc = blocks[c]
        if (firstPair) {
            // merfolk's: a box of the first pair that would cover the head is moved along its bone until it
            // clears the head by 4 (Mermaid draws a short cause's box over the head).
            val boxRight = startX - COS_A * lineLen + bc.width / 2.0 + BOX_PAD_X
            val clear = (laid.headH / 2.0 + bc.height / 2.0 + BOX_PAD_Y + HEAD_CLEARANCE - CAUSE_LABEL_OFFSET) / SIN_A
            if (boxRight > laid.headX && lineLen < clear) lineLen = clear
        }
        val dx = -COS_A * lineLen
        val dy = SIN_A * lineLen * dir
        val endX = startX + dx
        val endY = startY + dy
        var next = at
        order[next++] = c
        laid.boneX0[c] = startX
        laid.boneY0[c] = startY
        laid.boneX1[c] = endX
        laid.boneY1[c] = endY
        laid.boneWidth[c] = BRANCH_WIDTH
        laid.hasBox[c] = true
        laid.textLeft[c] = endX - bc.width / 2.0
        laid.textTop[c] = endY + CAUSE_LABEL_OFFSET * dir - bc.height / 2.0
        var left = laid.textLeft[c]
        if (children.isEmpty()) return left

        // flattenTree: even depths in preorder, odd depths in postorder; above the spine in reverse.
        val entries = ArrayList<Int>()
        val parentEntry = ArrayList<Int>()
        val yOrder = ArrayList<Int>()
        // Frames: the children being walked, the next one, the entry that owns them (-1 for the cause).
        val frameItems = ArrayList<IntArray>()
        val framePos = ArrayList<Int>()
        val frameOwner = ArrayList<Int>()
        frameItems.add(ordered(children, dir))
        framePos.add(0)
        frameOwner.add(-1)
        while (frameItems.isNotEmpty()) {
            val f = frameItems.size - 1
            val items = frameItems[f]
            val pos = framePos[f]
            if (pos == items.size) {
                val owner = frameOwner[f]
                frameItems.removeAt(f)
                framePos.removeAt(f)
                frameOwner.removeAt(f)
                if (owner >= 0 && tree.depth[entries[owner]] % 2 == 1) yOrder.add(owner)
                continue
            }
            framePos[f] = pos + 1
            val k = items[pos]
            val idx = entries.size
            entries.add(k)
            parentEntry.add(frameOwner[f])
            val even = tree.depth[k] % 2 == 0
            if (even) yOrder.add(idx)
            val gc = tree.children[k]
            if (gc.isNotEmpty()) {
                frameItems.add(ordered(gc, dir))
                framePos.add(0)
                frameOwner.add(idx)
            } else if (!even) {
                yOrder.add(idx)
            }
        }
        val count = entries.size
        val ys = DoubleArray(count)
        for (slot in yOrder.indices) ys[yOrder[slot]] = startY + dy * ((slot + 1).toDouble() / (count + 1))

        val bones = arrayOfNulls<Bone>(count)
        val root = Bone(startX, startY, endX, endY, children.size)
        val diagonalX = -COS_A
        val diagonalY = SIN_A * dir
        for (i in 0 until count) {
            val k = entries[i]
            order[next++] = k
            val y = ys[i]
            val pe = parentEntry[i]
            val par = if (pe < 0) root else bones[pe]!!
            val cc = tree.children[k].size
            val b = blocks[k]
            val bx0: Double
            val by0: Double
            val bx1: Double
            if (tree.depth[k] % 2 == 0) {
                // A horizontal bone: from the parent's diagonal at this height, leftwards.
                val dyP = par.y1 - par.y0
                bx0 = lerp(par.x0, par.x1, if (dyP != 0.0) (y - par.y0) / dyP else 0.5)
                by0 = y
                bx1 = bx0 - (if (cc > 0) BONE_BASE + cc * BONE_PER_CHILD else BONE_STUB)
                laid.textLeft[k] = bx1 - b.width
                laid.textTop[k] = y - b.height / 2.0
            } else {
                // A diagonal bone: from the next of the parent's evenly spaced points, to this height.
                val kk = par.drawn++
                bx0 = lerp(par.x0, par.x1, (par.childCount - kk).toDouble() / (par.childCount + 1))
                by0 = par.y0
                bx1 = bx0 + diagonalX * ((y - by0) / diagonalY)
                laid.textLeft[k] = bx1 - b.width
                val middle = y - (b.lines - 1) * b.pitch / 2.0
                laid.textTop[k] = if (dir < 0.0) middle - b.firstBaseline else middle - b.firstTop
            }
            laid.boneX0[k] = bx0
            laid.boneY0[k] = by0
            laid.boneX1[k] = bx1
            laid.boneY1[k] = y
            laid.boneWidth[k] = SUB_WIDTH
            if (cc > 0) bones[i] = Bone(bx0, by0, bx1, y, cc)
            if (laid.textLeft[k] < left) left = laid.textLeft[k]
        }
        return left
    }

    /** [items] as flattenTree walks them: reversed above the spine. */
    private fun ordered(items: IntArray, dir: Double): IntArray {
        if (dir > 0.0) return items
        val out = IntArray(items.size)
        for (i in items.indices) out[i] = items[items.size - 1 - i]
        return out
    }

    private fun lerp(a: Double, b: Double, t: Double): Double = a + (b - a) * t

    /** The outline running down: see the file's header. */
    private fun outline(model: IshikawaModel, tree: Tree, blocks: List<Block>): Laid {
        val n = model.nodes.size
        val laid = Laid(n)
        laid.outline = true
        val b0 = blocks[0]
        head(laid, b0, 0.0)
        val headBottom = laid.headH / 2.0
        var y = headBottom + HEAD_GAP
        val order = IntArray(n - 1)
        var next = 0
        val anchor = DoubleArray(n)
        val bottom = DoubleArray(n)
        var lastCause = 0.0
        val stack = ArrayList<Int>()
        for (c in tree.children[0]) {
            order[next++] = c
            val bc = blocks[c]
            laid.hasBox[c] = true
            laid.textLeft[c] = CAUSE_STUB + BOX_PAD_X
            laid.textTop[c] = y + BOX_PAD_Y
            val cy = y + (bc.height + BOX_PAD_Y * 2.0) / 2.0
            laid.boneX0[c] = 0.0
            laid.boneY0[c] = cy
            laid.boneX1[c] = CAUSE_STUB
            laid.boneY1[c] = cy
            laid.boneWidth[c] = BRANCH_WIDTH
            lastCause = cy
            anchor[c] = CAUSE_STUB + CONNECTOR_IN
            y += bc.height + BOX_PAD_Y * 2.0
            bottom[c] = y
            // The cause's descendants in preorder, each under its parent's connector.
            stack.clear()
            val cc = tree.children[c]
            for (i in cc.size - 1 downTo 0) stack.add(cc[i])
            while (stack.isNotEmpty()) {
                val k = stack.removeAt(stack.size - 1)
                order[next++] = k
                val p = model.nodes[k].parent ?: 0
                val b = blocks[k]
                y += ROW_GAP
                val left = anchor[p] + SUB_STUB
                laid.textLeft[k] = left
                laid.textTop[k] = y
                val ky = y + b.height / 2.0
                laid.boneX0[k] = anchor[p]
                laid.boneY0[k] = ky
                laid.boneX1[k] = left - 4.0
                laid.boneY1[k] = ky
                laid.boneWidth[k] = SUB_WIDTH
                laid.hasConnector[p] = true
                laid.connectorX[p] = anchor[p]
                laid.connectorTop[p] = bottom[p]
                laid.connectorBottom[p] = ky
                anchor[k] = left + CONNECTOR_IN / 2.0
                y += b.height
                bottom[k] = y
                val gc = tree.children[k]
                for (i in gc.size - 1 downTo 0) stack.add(gc[i])
            }
            y += CAUSE_GAP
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

    /** How wide the outline wraps the text of a node at [depth] for the width [room]. */
    private fun outlineWrap(depth: Int, room: Double): Double {
        val left = if (depth <= 1) CAUSE_STUB + BOX_PAD_X * 2.0 else CAUSE_STUB + CONNECTOR_IN + SUB_STUB + (depth - 2) * (SUB_STUB + CONNECTOR_IN / 2.0)
        val w = room - left
        if (!(w > MIN_WRAP)) return MIN_WRAP
        return if (w > MAX_WRAP) MAX_WRAP else w
    }

    // ---- Scene ----

    private fun requests(model: IshikawaModel, tree: Tree, fontSize: Double, outline: Boolean, room: Double): List<TextRequest> {
        val out = ArrayList<TextRequest>(model.nodes.size)
        for (k in model.nodes.indices) {
            val d = tree.depth[k]
            val wrap = if (outline && k > 0) outlineWrap(d, room) else Double.POSITIVE_INFINITY
            out.add(TextRequest(drawnText(model, k, d, fontSize, outline), fontSize, wrap, if (k == 0) HEAD_WEIGHT else LABEL_WEIGHT))
        }
        return out
    }

    fun scene(
        model: IshikawaModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult {
        val n = model.nodes.size
        val size = theme.metrics.fontSize
        if (n == 0) return SceneResult(empty(model, theme, control, viewport, policy), emptyList())
        val budget = viewport.budget(size)
        val adaptive = policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY
        val room = budget - model.diagramPadding * 2.0
        val tree = tree(model)
        var fallback = false

        fun measure(outline: Boolean): Pair<List<TextRequest>, List<TextMeasurement>>? {
            val requests = requests(model, tree, size, outline, room)
            if (!control.charge(requests.size.toLong())) return null
            var measured = Planner.measureOnce(measurer, requests)
            if (!control.charge(0)) return null
            if (measured == null) {
                fallback = true
                measured = TestTextMeasurer().measure(requests)
            }
            return Pair(requests, measured)
        }

        var m = measure(false) ?: return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        var laid = fishbone(model, tree, m.second.map { block(it, size) }, size)
        var layouts = 1
        var rounds = 1
        val adaptations = ArrayList<String>()
        var decision = AdaptationDecision.NONE
        val flip = FlipPolicy.of(adaptive && IshikawaFamily.canFlip(model), budget, viewport.streaming, prior)
        if (flip.tries(laid.width)) {
            val m2 = measure(true) ?: return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
            rounds++
            val turned = outline(model, tree, m2.second.map { block(it, size) })
            layouts++
            if (flip.narrower(turned.width, laid.width)) {
                laid = turned
                m = m2
                adaptations.add(Adaptations.FLIP_DIRECTION)
                decision = AdaptationDecision.FLIPPED
            }
        }
        if (!control.charge(n.toLong())) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        val floor = viewport.widthClass.floor
        val fitTextSize = if (!viewport.widthClass.isBounded || !(laid.width > floor)) size else size * (floor / laid.width)
        val report = AdaptationReport(
            adaptations, fallback, policy, if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED,
            if (laid.outline) FlowDirection.TB else null, null, 0, !viewport.widthClass.isBounded || laid.width <= budget, fitTextSize,
            rounds, layouts, decision,
        )
        return SceneResult(build(model, tree, laid, m.first, m.second, theme, report, control), emptyList())
    }

    private fun line(x0: Double, y0: Double, x1: Double, y1: Double, width: Double): DrawOp =
        DrawOp.Path(listOf(PathCommand.MoveTo(x0, y0), PathCommand.LineTo(x1, y1)), null, Stroke(ColorRef.Token(Tokens.LINE_COLOR), width, emptyList()))

    private fun arrowOp(a: DoubleArray): DrawOp =
        DrawOp.Path(
            listOf(PathCommand.MoveTo(a[0], a[1]), PathCommand.LineTo(a[2], a[3]), PathCommand.LineTo(a[4], a[5]), PathCommand.Close),
            ColorRef.Token(Tokens.LINE_COLOR), null,
        )

    private fun build(
        model: IshikawaModel,
        tree: Tree,
        laid: Laid,
        requests: List<TextRequest>,
        measured: List<TextMeasurement>,
        theme: Theme,
        report: AdaptationReport,
        control: Control,
    ): Scene? {
        val n = model.nodes.size
        val textColor = ColorRef.Token(TEXT_COLOR)
        val outlineStroke = Stroke(ColorRef.Token(Tokens.LINE_COLOR), BRANCH_WIDTH, emptyList())
        val fill = ColorRef.Token(Tokens.MAIN_BKG)
        val ops = ArrayList<DrawOp>(n)
        val elements = arrayOfNulls<SceneElement>(n)

        // The effect: the spine, the head and its text.
        val effect = model.nodes[0]
        val headOps = ArrayList<DrawOp>(3)
        if (laid.hasSpine) headOps.add(line(laid.spineX0, laid.spineY0, laid.spineX1, laid.spineY1, BRANCH_WIDTH))
        val hx = laid.headX
        val hy = laid.headY
        val w = laid.headW
        val h = laid.headH
        // `M 0 -h/2 L 0 h/2 Q 2.4w 0 0 -h/2 Z`, the quadratic as a cubic.
        headOps.add(
            DrawOp.Path(
                listOf(
                    PathCommand.MoveTo(hx, hy - h / 2.0),
                    PathCommand.LineTo(hx, hy + h / 2.0),
                    PathCommand.CubicTo(hx + w * 1.6, hy + h / 6.0, hx + w * 1.6, hy - h / 6.0, hx, hy - h / 2.0),
                    PathCommand.Close,
                ),
                fill, outlineStroke,
            ),
        )
        val m0 = measured[0]
        headOps.add(SceneText.placed(requests[0], m0, laid.textLeft[0], laid.textTop[0], m0.width, TextAlign.CENTER, textColor))
        ops.add(DrawOp.Group(effect.elementId, headOps))
        val headBox = Box(hx, hy - h / 2.0, w * 1.2, h)
        val causes = tree.children[0].size
        val spokenEffect = "Effect: " + LabelText.oneLine(LabelText.displayText(effect.label)) + ", " + causes + (if (causes == 1) " cause" else " causes")
        elements[0] = SceneElement(effect.elementId, ElementKind.NODE, headBox, HitShape.RoundedRect(headBox, 0.0), textBox(laid, 0, m0), spokenEffect, 0, null, effect.range)

        for (k in laid.order) {
            if (!control.charge(1)) return null
            val node = model.nodes[k]
            val mk = measured[k]
            val group = ArrayList<DrawOp>(5)
            group.add(line(laid.boneX0[k], laid.boneY0[k], laid.boneX1[k], laid.boneY1[k], laid.boneWidth[k]))
            arrow(laid.boneX0[k], laid.boneY0[k], laid.boneX1[k], laid.boneY1[k], laid.boneWidth[k])?.let { group.add(arrowOp(it)) }
            if (laid.hasConnector[k]) group.add(line(laid.connectorX[k], laid.connectorTop[k], laid.connectorX[k], laid.connectorBottom[k], SUB_WIDTH))
            val tb = textBox(laid, k, mk)
            val bounds: Box
            if (laid.hasBox[k]) {
                bounds = Box(tb.x - BOX_PAD_X, tb.y - BOX_PAD_Y, tb.width + BOX_PAD_X * 2.0, tb.height + BOX_PAD_Y * 2.0)
                group.add(DrawOp.Rect(bounds.x, bounds.y, bounds.width, bounds.height, 0.0, fill, outlineStroke))
            } else {
                bounds = tb
            }
            // Mermaid's anchors: a cause's text in the middle of its box, a sub-cause's ending at its bone.
            val align = if (laid.outline) TextAlign.LEFT else if (laid.hasBox[k]) TextAlign.CENTER else TextAlign.RIGHT
            group.add(SceneText.placed(requests[k], mk, laid.textLeft[k], laid.textTop[k], mk.width, align, textColor))
            ops.add(DrawOp.Group(node.elementId, group))
            val parent = model.nodes[node.parent ?: 0]
            val spoken = "Cause of " + LabelText.oneLine(LabelText.displayText(parent.label)) + ": " + LabelText.oneLine(LabelText.displayText(node.label))
            elements[k] = SceneElement(node.elementId, ElementKind.NODE, bounds, HitShape.RoundedRect(bounds, 0.0), tb, spoken, k, null, node.range)
        }

        val list = ArrayList<SceneElement>(n)
        for (e in elements) if (e != null) list.add(e)
        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) source.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, source, control)
        val dark = palette(theme, true, source, control)
        return Scene(laid.width, laid.height, light, dark, ops, list, report, model.title, null, source)
    }

    /** A diagram with no effect yet: nothing drawn, the padding alone (Mermaid draws nothing). */
    private fun empty(model: IshikawaModel, theme: Theme, control: Control, viewport: Viewport, policy: LayoutPolicy): Scene {
        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) source.add(ThemeOverride(v.name, v.value, v.range))
        val side = model.diagramPadding * 2.0
        val report = AdaptationReport(
            emptyList(), false, policy, if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED,
            null, null, 0, true, theme.metrics.fontSize, 0, 0, AdaptationDecision.NONE,
        )
        return Scene(side, side, palette(theme, false, source, control), palette(theme, true, source, control), emptyList(), emptyList(), report, model.title, null, source)
    }

    private fun textBox(laid: Laid, k: Int, m: TextMeasurement): Box = Box(laid.textLeft[k], laid.textTop[k], m.width, m.height)

    /**
     * [EstimatedSize.of] for [model]: the fishbone on texts guessed from their length (0.6 em a
     * character, 1.25 em a line), turned into the outline under the adaptive policy when that is
     * narrower and the fishbone does not fit.
     */
    fun estimate(model: IshikawaModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.nodes.isEmpty()) return EstimatedSize.ZERO
        val size = Theme.NEO_LITE.metrics.fontSize
        val budget = viewport.budget(size)
        val tree = tree(model)
        val room = budget - model.diagramPadding * 2.0
        val across = fishbone(model, tree, guesses(model, tree, size, false, room), size)
        var w = across.width
        var h = across.height
        if (policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY && w > budget && model.nodes.size > 1) {
            val turned = outline(model, tree, guesses(model, tree, size, true, room))
            if (turned.width < w) {
                w = turned.width
                h = turned.height
            }
        }
        return EstimatedSize(w, h)
    }

    private fun guesses(model: IshikawaModel, tree: Tree, fontSize: Double, outline: Boolean, room: Double): List<Block> {
        val out = ArrayList<Block>(model.nodes.size)
        for (k in model.nodes.indices) {
            val d = tree.depth[k]
            val wrap = if (outline && k > 0) outlineWrap(d, room) else Double.POSITIVE_INFINITY
            out.add(guess(LabelLength.cut(drawnText(model, k, d, fontSize, outline)), fontSize, wrap))
        }
        return out
    }
}
