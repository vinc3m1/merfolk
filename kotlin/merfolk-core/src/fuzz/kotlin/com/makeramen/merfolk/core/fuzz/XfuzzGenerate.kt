package com.makeramen.merfolk.core.fuzz

import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.ParseMode
import java.io.File
import java.util.Random

// The cross-language differential's input generator (tools/xfuzz/README.md). Writes `count` inputs for
// a seed, each a directory holding `source.mmd`, `steps.json`, `viewports.json` and `input.json`, which
// both languages' dumpers (DifferentialTest.kt, DifferentialTests.swift) run through every stage. The
// sources are generated once, here, so both languages see the same bytes: no generator to keep in step.
//
// Two kinds of source:
// - structured: FlowchartGenerator steered by a seeded random number generator instead of fuzzer bytes;
// - splice: a conformance source of one family, mutated a few times (lines deleted, repeated, swapped,
//   taken from another source of the family; numbers and words replaced; ids made to differ only by
//   Unicode normalisation, which Swift's String equality ignores and Kotlin's does not; cuts; crossovers).
//
// Usage: XfuzzGenerate <outDir> <seed> <count> <conformanceDir> [families, comma-separated, or "" or "all" for all]
internal object XfuzzGenerate {
    /** The families, by the name of their model type and of their corpus directory. */
    val FAMILIES = listOf(
        "architecture", "block", "c4", "class", "er", "flowchart", "gantt", "gitgraph", "journey", "kanban", "mindmap",
        "packet", "pie", "quadrant", "radar", "requirement", "sankey", "sequence", "state", "timeline", "xychart",
    )

    /** Sources longer than this are generated again: they are slow and add little. */
    private const val MAX_LENGTH = 24_000

    /** The clock some inputs give their scenes (a Gantt chart's today line). */
    private const val NOW = 1715862896789L

    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size >= 4) { "usage: XfuzzGenerate <outDir> <seed> <count> <conformanceDir> [families]" }
        val out = File(args[0])
        val seed = args[1].toLong()
        val count = args[2].toInt()
        val corpus = Corpus.load(File(args[3]))
        // As MERFOLK_FAMILIES names them (tools/ci/affected.rb): `all` (or nothing) is every family.
        val families = args.getOrNull(4).orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() && it != "all" }
        require(families != listOf("none")) { "families 'none': no family to generate" }
        for (f in families) require(f in FAMILIES) { "unknown family '$f'; use some of $FAMILIES" }
        val wanted = families.ifEmpty { FAMILIES }.toSet()
        out.mkdirs()
        val random = Random(seed)
        val byFamily = HashMap<String, Int>()
        for (i in 0 until count) {
            val input = generate(random, corpus, wanted)
            val dir = File(out, "%s-%06d".format(seed.toString(), i))
            dir.mkdirs()
            File(dir, "source.mmd").writeBytes(input.source.toByteArray(Charsets.UTF_8))
            File(dir, "steps.json").writeText(steps(random, input.source), Charsets.UTF_8)
            File(dir, "viewports.json").writeText(viewports(random), Charsets.UTF_8)
            val now = if (random.nextBoolean()) NOW.toString() else "null"
            File(dir, "input.json").writeText(
                "{\n  \"family\": ${quote(input.family)},\n  \"now\": $now,\n  \"origin\": ${quote(input.origin)},\n  \"seed\": $seed\n}\n",
                Charsets.UTF_8,
            )
            byFamily.merge(input.family, 1, Int::plus)
        }
        System.err.println("xfuzz generate: seed $seed, $count inputs: " + byFamily.toSortedMap().entries.joinToString(", ") { "${it.key} ${it.value}" })
    }

    class Input(val source: String, val family: String, val origin: String)

    /** One input of a family in [wanted]. */
    private fun generate(random: Random, corpus: Corpus, wanted: Set<String>): Input {
        while (true) {
            val input = if (random.nextInt(10) < 3) structured(random) else splice(random, corpus, wanted)
            if (input.source.length > MAX_LENGTH) continue
            if (input.family in wanted) return input
        }
    }

    /** FlowchartGenerator with seeded choices, a few hundred to a few thousand of them. */
    private fun structured(random: Random): Input {
        var budget = 50 + random.nextInt(if (random.nextInt(8) == 0) 4000 else 600)
        val choices = object : Choices {
            override fun int(n: Int): Int {
                if (budget-- <= 0 || n <= 1) return 0
                return random.nextInt(n)
            }
        }
        val source = withoutLoneSurrogates(FlowchartGenerator.generate(choices))
        return Input(source, familyOf(source) ?: "flowchart", "structured")
    }

    /** A corpus source of a family in [wanted], mutated 0 to 7 times. */
    private fun splice(random: Random, corpus: Corpus, wanted: Set<String>): Input {
        val families = corpus.families.filter { it in wanted }
        if (families.isEmpty()) return structured(random)
        val family = families[random.nextInt(families.size)]
        val pool = corpus.sources.getValue(family)
        val seed = pool[random.nextInt(pool.size)]
        var text = seed.text
        var steps = 0
        while (steps < 7 && (steps == 0 || random.nextInt(3) != 0)) {
            text = mutate(random, text, pool, corpus)
            steps++
        }
        if (random.nextInt(10) == 0) {
            steps = 0
            text = seed.text
        }
        val source = withoutLoneSurrogates(text)
        return Input(source, familyOf(source) ?: family, "splice:${seed.name}:$steps")
    }

    private val numbers = listOf("0", "-1", "1", "2", "10", "0.5", "-0.25", "1e9", "100000", "3.14159", "-0", "007", "2147483648", "1e400", "NaN", "99999999999999999999", "0.0001")
    private val words = listOf(
        "é", "é", "Å", "Å", "Å", "K", "K", "Ω", "Ω", "ﬁ", "fi", "中", "😀", "a b", "\"q\"", "", "x".repeat(60), "ü", "ü",
        "שלום", "‮x", "a‍b", "ǅ", "İ", "ß", "ﬀ", "Σσς",
    )
    private val inserts = listOf(" ", "\n", ":", ";", "\"", "-", ">", "[", "]", "(", ")", "{", "}", "%%", "\t", "#", "&", "|", "é", "́", "😀", ",", ".", "--", "-->", "\n  ", "\r\n")

    /** One random mutation of [text]. */
    private fun mutate(random: Random, text: String, pool: List<Corpus.Source>, corpus: Corpus): String {
        val lines = text.split('\n').toMutableList()
        when (random.nextInt(13)) {
            0 -> if (lines.size > 1) lines.removeAt(1 + random.nextInt(lines.size - 1))
            1 -> if (lines.size > 1) {
                val i = 1 + random.nextInt(lines.size - 1)
                lines.add(i, lines[i])
            }
            2 -> if (lines.size > 2) {
                val i = 1 + random.nextInt(lines.size - 1)
                val j = 1 + random.nextInt(lines.size - 1)
                val t = lines[i]
                lines[i] = lines[j]
                lines[j] = t
            }
            3 -> {
                // A line of another source of the family (one time in six, of any family).
                val from = if (random.nextInt(6) == 0) corpus.all[random.nextInt(corpus.all.size)] else pool[random.nextInt(pool.size)]
                val other = from.text.split('\n')
                if (other.size > 1) lines.add(1 + random.nextInt(lines.size), other[1 + random.nextInt(other.size - 1)])
            }
            4 -> return replaceToken(random, text, Regex("-?[0-9]+(\\.[0-9]+)?"), numbers)
            5 -> return replaceToken(random, text, Regex("[A-Za-z_][A-Za-z0-9_]*"), words)
            6 -> return normalisationPair(random, text)
            7 -> return cut(text, random.nextInt(text.length + 1))
            8 -> {
                val at = safeIndex(text, random.nextInt(text.length + 1))
                return text.substring(0, at) + inserts[random.nextInt(inserts.size)] + text.substring(at)
            }
            9 -> if (lines.size > 2) {
                // Two lines joined, or one split.
                val i = 1 + random.nextInt(lines.size - 2)
                if (random.nextBoolean()) {
                    lines[i] = lines[i] + " " + lines.removeAt(i + 1)
                } else {
                    val at = safeIndex(lines[i], random.nextInt(lines[i].length + 1))
                    val line = lines[i]
                    lines[i] = line.substring(0, at)
                    lines.add(i + 1, line.substring(at))
                }
            }
            10 -> {
                // Crossover: the start of this source and the end of another of the family.
                val other = pool[random.nextInt(pool.size)].text
                return cut(text, random.nextInt(text.length + 1)) + other.substring(safeIndex(other, random.nextInt(other.length + 1)))
            }
            11 -> if (lines.size > 1) {
                // A block of lines repeated, towards the limits and long diagrams.
                val i = 1 + random.nextInt(lines.size - 1)
                val n = 1 + random.nextInt(minOf(6, lines.size - i))
                val block = lines.subList(i, i + n).toList()
                val times = 1 + random.nextInt(if (random.nextInt(6) == 0) 60 else 4)
                for (k in 0 until times) lines.addAll(i + n, block.map { renumber(it, k) })
            }
            else -> {
                // Indentation changed (mindmaps, kanban boards and YAML care).
                if (lines.size > 1) {
                    val i = 1 + random.nextInt(lines.size - 1)
                    lines[i] = if (random.nextBoolean()) "  " + lines[i] else lines[i].trimStart()
                }
            }
        }
        return lines.joinToString("\n")
    }

    /** [line] with each word suffixed by [k], so repeated blocks declare new things. */
    private fun renumber(line: String, k: Int): String =
        if (k == 0) line else Regex("\\b([A-Za-z][A-Za-z0-9_]*)\\b").replace(line) { m -> if (m.value.length <= 2) m.value + k else m.value }

    /** [text] with one match of [pattern] replaced by one of [choices]. */
    private fun replaceToken(random: Random, text: String, pattern: Regex, choices: List<String>): String {
        val matches = pattern.findAll(text).toList()
        if (matches.isEmpty()) return text
        val m = matches[random.nextInt(matches.size)]
        return text.substring(0, m.range.first) + choices[random.nextInt(choices.size)] + text.substring(m.range.last + 1)
    }

    /**
     * A word that appears more than once, after the first line, written as two ids that differ only by
     * Unicode normalisation: `wé` (U+00E9) and `wé` (e, U+0301), or `wÅ` (U+00C5) and `wÅ` (U+212B),
     * or `wK` and `wK` (U+212A). Kotlin and Mermaid see two ids; Swift's String equality sees one.
     */
    private fun normalisationPair(random: Random, text: String): String {
        val firstLine = text.indexOf('\n').let { if (it < 0) text.length else it }
        val body = text.substring(firstLine)
        val counts = HashMap<String, Int>()
        for (m in Regex("\\b[A-Za-z][A-Za-z0-9_]*\\b").findAll(body)) counts.merge(m.value, 1, Int::plus)
        val repeated = counts.filter { it.value >= 2 && it.key.length <= 12 }.keys.sorted()
        if (repeated.isEmpty()) return text
        val word = repeated[random.nextInt(repeated.size)]
        val pair = listOf("é" to "é", "Å" to "Å", "K" to "K", "Ω" to "Ω", "ü" to "ü")[random.nextInt(5)]
        var k = 0
        val rewritten = Regex("\\b" + Regex.escape(word) + "\\b").replace(body) { m ->
            val suffix = if (k++ % 2 == 0) pair.first else pair.second
            m.value + suffix
        }
        return text.substring(0, firstLine) + rewritten
    }

    /** [i], moved back one unit when it would split a surrogate pair. */
    private fun safeIndex(s: String, i: Int): Int =
        if (i > 0 && i < s.length && Character.isHighSurrogate(s[i - 1]) && Character.isLowSurrogate(s[i])) i - 1 else i

    private fun cut(s: String, i: Int): String = s.substring(0, safeIndex(s, i))

    /** Fixtures cannot hold lone surrogates (Swift strings cannot), so each becomes U+FFFD. */
    fun withoutLoneSurrogates(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (Character.isHighSurrogate(c) && i + 1 < s.length && Character.isLowSurrogate(s[i + 1])) {
                sb.append(c).append(s[i + 1])
                i += 2
                continue
            }
            sb.append(if (Character.isSurrogate(c)) '�' else c)
            i++
        }
        return sb.toString()
    }

    /** The family of [source]'s lenient model, by its type's name, or null when it has none. */
    fun familyOf(source: String): String? = Merfolk().parse(source, ParseMode.LENIENT).model?.let { familyName(it) }

    fun familyName(model: DiagramModel): String = model::class.java.simpleName.removeSuffix("Model").lowercase()

    /** `steps.json`: every prefix of a short source; otherwise a few cuts, then the whole source as final. */
    private fun steps(random: Random, source: String): String {
        if (source.length <= 120 && random.nextInt(3) == 0) return "{\n  \"everyPrefix\": true\n}\n"
        val ends = sortedSetOf<Int>()
        repeat(2 + random.nextInt(6)) { ends.add(safeIndex(source, random.nextInt(source.length + 1))) }
        val sb = StringBuilder("{\n  \"steps\": [\n")
        for (e in ends) sb.append("    {\n      \"end\": ").append(e).append("\n    },\n")
        sb.append("    {\n      \"isFinal\": true\n    }\n  ]\n}\n")
        return sb.toString()
    }

    private val viewportCases = listOf(
        "{\"width\": 358}",
        "{\"width\": 358, \"streaming\": true, \"prior\": {\"flipped\": true}}",
        "{\"width\": 358, \"policy\": \"transcript\"}",
        "{\"width\": 200, \"minTextSize\": 9}",
        "{\"width\": 160, \"minTextSize\": 14}",
        "{\"width\": 1000}",
        "{\"width\": null, \"policy\": \"asAuthored\"}",
        "{\"width\": 600, \"prior\": {\"flipped\": false}}",
    )

    /** `viewports.json`: the phone case, and one or two others. */
    private fun viewports(random: Random): String {
        val cases = linkedSetOf(viewportCases[0])
        repeat(1 + random.nextInt(2)) { cases.add(viewportCases[1 + random.nextInt(viewportCases.size - 1)]) }
        return cases.joinToString(",\n  ", "[\n  ", "\n]\n")
    }

    fun quote(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) {
            when {
                c == '"' -> sb.append("\\\"")
                c == '\\' -> sb.append("\\\\")
                c == '\n' -> sb.append("\\n")
                c == '\r' -> sb.append("\\r")
                c == '\t' -> sb.append("\\t")
                c < ' ' -> sb.append("\\u%04x".format(c.code))
                else -> sb.append(c)
            }
        }
        return sb.append('"').toString()
    }

    /** Every conformance `source.mmd`, by the family of its lenient model (sources with none are left out). */
    class Corpus(val sources: Map<String, List<Source>>, val all: List<Source>) {
        class Source(val name: String, val text: String)

        val families: List<String> = sources.keys.sorted()

        companion object {
            fun load(conformanceDir: File): Corpus {
                val root = File(conformanceDir, "fixtures")
                val byFamily = HashMap<String, ArrayList<Source>>()
                val all = ArrayList<Source>()
                val files = root.walkTopDown().filter { it.isFile && it.name == "source.mmd" }.sortedBy { it.path }.toList()
                for (file in files) {
                    val text = file.readText(Charsets.UTF_8)
                    val family = familyOf(text) ?: continue
                    val source = Source(file.parentFile.relativeTo(root).invariantSeparatorsPath, text)
                    byFamily.getOrPut(family) { ArrayList() }.add(source)
                    all.add(source)
                }
                return Corpus(byFamily, all)
            }
        }
    }
}
