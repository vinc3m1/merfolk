package com.makeramen.merfolk.core.invariants

import kotlin.random.Random

// Seeded random sources for the invariant tests, one generator per diagram family. Port changes
// line by line to swift/Tests/MerfolkCoreTests/Invariants/InvariantSources.swift: the Swift twin draws from
// KotlinRandom (Kotlin's Random ported), so both languages test the same sources, and
// InvariantSourcesTest pins every family's total length and hash in both.
//
// The generators write sources Mermaid accepts (no errors in the lenient parse), with each family's
// main features: shapes, labels long enough to wrap, nesting, every edge kind, the usual options.
// Only nextInt(n) is drawn, so the twins stay in step.

/**
 * A family's generator: its name, its seed and how many sources it writes ([count], pinned by
 * InvariantSourcesTest; the `MERFOLK_INVARIANT_COUNT` environment variable asks for more or fewer).
 */
internal class InvariantFamily(val name: String, val seed: Int, val count: Int, val generate: (Gen) -> String) {
    /** The sources, in order: the first [n], from the seed moved by [offset]. */
    fun sources(n: Int = InvariantSources.count ?: count, offset: Int = InvariantSources.offset): List<String> {
        val g = Gen(seed + offset)
        return List(n) { generate(g) }
    }

    override fun toString(): String = name
}

/** The random draws every generator makes, through one Kotlin Random. */
internal class Gen(seed: Int) {
    private val random = Random(seed)

    /** 0 until [n]. */
    fun int(n: Int): Int = random.nextInt(n)

    /** True one time in [n]. */
    fun chance(n: Int): Boolean = random.nextInt(n) == 0

    fun <T> pick(list: List<T>): T = list[random.nextInt(list.size)]

    fun word(): String = pick(WORDS)

    /** One to three words, or one time in ten a long label that wraps. */
    fun label(): String {
        val n = if (chance(10)) 6 + int(5) else 1 + int(3)
        val sb = StringBuilder()
        for (i in 0 until n) {
            if (i > 0) sb.append(' ')
            sb.append(word())
        }
        return sb.toString()
    }

    private companion object {
        val WORDS = listOf(
            "alpha", "beta", "gamma", "delta", "epsilon", "zeta", "eta", "theta", "iota", "kappa", "lambda", "mu",
            "Order", "Customer", "Payment", "Shipping", "Login", "Cache", "Queue", "Report", "x", "a long-word",
        )
    }
}

internal object InvariantSources {
    private val DIRS = listOf("TB", "BT", "LR", "RL")

    /** How many sources each family writes when the `MERFOLK_INVARIANT_COUNT` environment variable sets it (the nightly run). */
    val count: Int? = System.getenv("MERFOLK_INVARIANT_COUNT")?.toIntOrNull()?.takeIf { it > 0 }

    /**
     * What the `MERFOLK_INVARIANT_OFFSET` environment variable adds to every family's seed, 0 without it:
     * the scheduled runs set the run number, so each night tests sources no run tested before. A
     * failure prints the offset with the source.
     */
    val offset: Int = System.getenv("MERFOLK_INVARIANT_OFFSET")?.toIntOrNull() ?: 0

    val families: List<InvariantFamily> = listOf(
        InvariantFamily("flowchart", 20261201, 50, ::flowchart),
        InvariantFamily("sequence", 20261202, 50, ::sequence),
        InvariantFamily("state", 20261203, 50, ::state),
        InvariantFamily("class", 20261204, 50, ::classDiagram),
        InvariantFamily("er", 20261205, 50, ::er),
        InvariantFamily("pie", 20261206, 50, ::pie),
        InvariantFamily("gantt", 20261207, 50, ::gantt),
        InvariantFamily("mindmap", 20261208, 50, ::mindmap),
        InvariantFamily("timeline", 20261209, 50, ::timeline),
        InvariantFamily("gitGraph", 20261210, 50, ::gitGraph),
        InvariantFamily("journey", 20261211, 50, ::journey),
        InvariantFamily("quadrant", 20261212, 50, ::quadrant),
        InvariantFamily("xychart", 20261213, 50, ::xyChart),
        InvariantFamily("radar", 20261214, 50, ::radar),
        InvariantFamily("sankey", 20261215, 50, ::sankey),
        InvariantFamily("block", 20261216, 50, ::block),
        InvariantFamily("packet", 20261217, 50, ::packet),
        InvariantFamily("architecture", 20261218, 50, ::architecture),
        InvariantFamily("kanban", 20261219, 50, ::kanban),
        InvariantFamily("requirement", 20261220, 50, ::requirement),
        InvariantFamily("c4", 20261221, 50, ::c4),
        InvariantFamily("info", 20261223, 50, ::info),
        InvariantFamily("ishikawa", 20261223, 50, ::ishikawa),
        InvariantFamily("eventmodeling", 20261223, 50, ::eventModeling),
        InvariantFamily("treemap", 20261223, 50, ::treemap),
    )

    /**
     * Generators the phone-fit invariants (PhoneFitInvariantsTest.kt) run beside [families]: shapes and
     * grids that a family's own generator leaves out because as authored they draw as Mermaid does,
     * overlaps and all, and only a phone's adaptation must keep them apart.
     */
    val phoneFitFamilies: List<InvariantFamily> = listOf(
        InvariantFamily("block grids", 20261222, 50, ::blockGrid),
    )

    fun family(name: String): InvariantFamily = families.first { it.name == name }

    fun flowchart(g: Gen): String {
        val shapes = listOf("[", "]", "(", ")", "([", "])", "{", "}", "((", "))", "[[", "]]", "[(", ")]", "{{", "}}", ">", "]", "[/", "/]")
        val links = listOf("-->", "---", "-.->", "==>", "--o", "--x", "<-->", "--->")
        val sb = StringBuilder("flowchart ").append(g.pick(DIRS)).append('\n')
        val n = 1 + g.int(10)
        var open = 0
        var groups = 0
        for (i in 0 until n) {
            if (g.chance(4) && open < 2) {
                sb.append("  subgraph g").append(groups++).append(" [").append(g.label()).append("]\n")
                if (g.chance(3)) sb.append("  direction ").append(g.pick(DIRS)).append('\n')
                open++
            }
            sb.append("  n").append(i)
            if (!g.chance(4)) {
                val s = 2 * g.int(shapes.size / 2)
                sb.append(shapes[s]).append(g.label()).append(shapes[s + 1])
            }
            sb.append('\n')
            if (open > 0 && g.chance(3)) {
                sb.append("  end\n")
                open--
            }
        }
        while (open > 0) {
            sb.append("  end\n")
            open--
        }
        // Some edges break across lines (before the link, or after one with no label: Mermaid joins
        // the lines into one statement, which streaming sees as a boundary swallowed, and which first
        // mentions a node when an end is new); some end with `;` and run on; some sources use CRLF.
        var fresh = 0
        fun end(): String = if (g.chance(8)) "m" + fresh++ else flowEnd(g, n, groups)
        val edges = g.int(2 * n + 1)
        for (k in 0 until edges) {
            sb.append("  ").append(end())
            val split = g.int(8)
            sb.append(if (split == 0) "\n  " else " ").append(g.pick(links))
            val labelled = g.chance(3)
            if (labelled) sb.append('|').append(g.label()).append('|')
            sb.append(if (split == 1 && !labelled) "\n  " else " ").append(end())
            sb.append(if (g.chance(5)) "; " else "\n")
        }
        return crlf(g, sb.toString())
    }

    /** [source] with CRLF line ends, one time in four. */
    private fun crlf(g: Gen, source: String): String = if (g.chance(4)) source.replace("\n", "\r\n") else source

    private fun flowEnd(g: Gen, n: Int, groups: Int): String =
        if (groups > 0 && g.chance(6)) "g" + g.int(groups) else "n" + g.int(n)

    fun sequence(g: Gen): String {
        val arrows = listOf("->>", "-->>", "->", "-->", "-x", "--x", "-)", "--)")
        val sb = StringBuilder("sequenceDiagram\n")
        if (g.chance(3)) sb.append("  autonumber\n")
        if (g.chance(4)) sb.append("  title ").append(g.label()).append('\n')
        val np = 2 + g.int(4)
        val boxed = g.chance(4)
        if (boxed) sb.append("  box ").append(g.pick(listOf("Aqua", "LightBlue", "rgb(240, 240, 255)"))).append(' ').append(g.word()).append('\n')
        for (i in 0 until np) {
            sb.append("  ").append(g.pick(listOf("participant", "actor"))).append(" P").append(i)
            if (g.chance(3)) sb.append(" as ").append(g.label())
            sb.append('\n')
            if (boxed && i == 1) sb.append("  end\n")
        }
        val active = IntArray(np)
        val open = ArrayList<String>()
        val steps = 1 + g.int(14)
        for (k in 0 until steps) {
            val r = g.int(10)
            if (r == 0 && open.size < 2) {
                val kind = g.pick(listOf("loop", "alt", "opt", "par", "critical", "break", "rect"))
                if (kind == "rect") sb.append("  rect rgb(200, 220, 255)\n") else sb.append("  ").append(kind).append(' ').append(g.label()).append('\n')
                open.add(kind)
            } else if (r == 1 && open.isNotEmpty()) {
                val top = open[open.size - 1]
                if (top == "alt" && g.chance(2)) {
                    sb.append("  else ").append(g.label()).append('\n')
                } else if (top == "par" && g.chance(2)) {
                    sb.append("  and ").append(g.label()).append('\n')
                } else if (top == "critical" && g.chance(2)) {
                    sb.append("  option ").append(g.label()).append('\n')
                } else {
                    sb.append("  end\n")
                    open.removeAt(open.size - 1)
                }
            } else if (r == 2) {
                val a = g.int(np)
                val pos = g.pick(listOf("left of", "right of", "over"))
                if (pos == "over" && g.chance(2)) {
                    sb.append("  Note over P").append(a).append(",P").append(g.int(np)).append(": ").append(g.label()).append('\n')
                } else {
                    sb.append("  Note ").append(pos).append(" P").append(a).append(": ").append(g.label()).append('\n')
                }
            } else if (r == 3) {
                val a = g.int(np)
                if (active[a] > 0 && g.chance(2)) {
                    sb.append("  deactivate P").append(a).append('\n')
                    active[a]--
                } else {
                    sb.append("  activate P").append(a).append('\n')
                    active[a]++
                }
            } else {
                val a = g.int(np)
                val b = g.int(np)
                sb.append("  P").append(a).append(g.pick(arrows))
                if (g.chance(4)) {
                    sb.append('+')
                    active[b]++
                } else if (active[a] > 0 && g.chance(2)) {
                    sb.append('-')
                    active[a]--
                }
                sb.append('P').append(b).append(": ").append(g.label()).append('\n')
            }
        }
        while (open.isNotEmpty()) {
            sb.append("  end\n")
            open.removeAt(open.size - 1)
        }
        return sb.toString()
    }

    fun state(g: Gen): String {
        val sb = StringBuilder("stateDiagram-v2\n")
        if (g.chance(3)) sb.append("  direction ").append(g.pick(DIRS)).append('\n')
        val n = 2 + g.int(8)
        sb.append("  [*] --> S0\n")
        val composite = g.chance(3)
        if (composite) {
            sb.append("  state C0 {\n    [*] --> C0a\n    C0a --> C0b")
            if (g.chance(2)) sb.append(" : ").append(g.label())
            sb.append('\n')
            if (g.chance(3)) sb.append("    --\n    [*] --> C0c\n")
            sb.append("  }\n")
        }
        if (g.chance(3)) {
            val kind = g.pick(listOf("fork", "join"))
            sb.append("  state F0 <<").append(kind).append(">>\n")
            sb.append("  S").append(g.int(n)).append(" --> F0\n")
            sb.append("  F0 --> S").append(g.int(n)).append('\n')
            sb.append("  F0 --> S").append(g.int(n)).append('\n')
        }
        if (g.chance(3)) {
            sb.append("  state Q0 <<choice>>\n")
            sb.append("  S").append(g.int(n)).append(" --> Q0\n")
            sb.append("  Q0 --> S").append(g.int(n)).append(" : ").append(g.word()).append('\n')
            sb.append("  Q0 --> S").append(g.int(n)).append(" : ").append(g.word()).append('\n')
        }
        val edges = g.int(2 * n)
        for (k in 0 until edges) {
            sb.append("  S").append(g.int(n)).append(" --> S").append(g.int(n))
            if (g.chance(2)) sb.append(" : ").append(g.label())
            sb.append('\n')
        }
        if (composite && g.chance(2)) sb.append("  S").append(g.int(n)).append(" --> C0\n")
        if (g.chance(3)) sb.append("  S").append(g.int(n)).append(" --> [*]\n")
        if (g.chance(3)) sb.append("  S").append(g.int(n)).append(" : ").append(g.label()).append('\n')
        if (g.chance(4)) sb.append("  note ").append(g.pick(listOf("left of", "right of"))).append(" S").append(g.int(n)).append(" : ").append(g.label()).append('\n')
        // State diagrams join no lines into one statement and take `;` as part of a name (as Mermaid),
        // so only the line ends vary.
        return crlf(g, sb.toString())
    }

    fun classDiagram(g: Gen): String {
        val members = listOf("+int count", "-String name", "#List~int~ items", "+run()", "+get(int key) bool", "~helper()\$", "+area()*")
        val relations = listOf("<|--", "*--", "o--", "-->", "--", "..>", "..|>", "..")
        val sb = StringBuilder("classDiagram\n")
        if (g.chance(3)) sb.append("  direction ").append(g.pick(DIRS)).append('\n')
        val n = 2 + g.int(7)
        for (i in 0 until n) {
            if (g.chance(2)) {
                sb.append("  class C").append(i).append(" {\n")
                val m = 1 + g.int(3)
                for (k in 0 until m) sb.append("    ").append(g.pick(members)).append('\n')
                sb.append("  }\n")
            } else if (g.chance(3)) {
                sb.append("  class C").append(i).append('\n')
            }
        }
        if (g.chance(4)) sb.append("  <<interface>> C").append(g.int(n)).append('\n')
        if (g.chance(4)) sb.append("  namespace N0 {\n    class D0\n    class D1\n  }\n")
        val rels = 1 + g.int(n + 1)
        for (k in 0 until rels) {
            sb.append("  C").append(g.int(n)).append(' ')
            val card = g.chance(5)
            if (card) sb.append("\"1\" ")
            sb.append(g.pick(relations))
            if (card) sb.append(" \"*\"")
            sb.append(" C").append(g.int(n))
            if (g.chance(3)) sb.append(" : ").append(g.label())
            sb.append('\n')
        }
        if (g.chance(3)) sb.append("  C").append(g.int(n)).append(" : +").append(g.pick(listOf("open", "close", "size"))).append("()\n")
        if (g.chance(4)) sb.append("  note for C").append(g.int(n)).append(" \"").append(g.label()).append("\"\n")
        if (g.chance(6)) sb.append("  note \"").append(g.label()).append("\"\n")
        return sb.toString()
    }

    fun er(g: Gen): String {
        val left = listOf("||", "|o", "}|", "}o")
        val right = listOf("||", "o|", "|{", "o{")
        val keys = listOf("", "", "", " PK", " FK", " UK", " PK, FK")
        val sb = StringBuilder("erDiagram\n")
        if (g.chance(4)) sb.append("  direction ").append(g.pick(DIRS)).append('\n')
        val n = 2 + g.int(6)
        val rels = 1 + g.int(n + 1)
        for (k in 0 until rels) {
            sb.append("  E").append(g.int(n)).append(' ').append(g.pick(left)).append(g.pick(listOf("--", ".."))).append(g.pick(right))
            sb.append(" E").append(g.int(n)).append(" : ")
            if (g.chance(3)) sb.append('"').append(g.label()).append('"') else sb.append(g.pick(listOf("has", "places", "owns", "uses")))
            sb.append('\n')
        }
        for (i in 0 until n) {
            if (!g.chance(2)) continue
            sb.append("  E").append(i).append(" {\n")
            val m = 1 + g.int(4)
            for (k in 0 until m) {
                sb.append("    ").append(g.pick(listOf("string", "int", "float", "date"))).append(' ').append(g.pick(listOf("id", "name", "total", "createdAt", "code"))).append(k)
                sb.append(g.pick(keys))
                if (g.chance(4)) sb.append(" \"").append(g.label()).append('"')
                sb.append('\n')
            }
            sb.append("  }\n")
        }
        return sb.toString()
    }

    fun pie(g: Gen): String {
        val sb = StringBuilder("pie")
        if (g.chance(3)) sb.append(" showData")
        if (g.chance(2)) sb.append(" title ").append(g.label())
        sb.append('\n')
        val k = 1 + g.int(8)
        for (i in 0 until k) {
            sb.append("  \"").append(g.label()).append(' ').append(i).append("\" : ").append(1 + g.int(500))
            if (g.chance(3)) sb.append('.').append(g.int(100))
            sb.append('\n')
        }
        return sb.toString()
    }

    fun gantt(g: Gen): String {
        val tags = listOf("", "", "crit, ", "done, ", "active, ", "crit, done, ")
        val sb = StringBuilder("gantt\n  dateFormat YYYY-MM-DD\n")
        if (g.chance(3)) sb.append("  title ").append(g.label()).append('\n')
        if (g.chance(3)) sb.append("  axisFormat %m-%d\n")
        if (g.chance(4)) sb.append("  excludes weekends\n")
        val sections = 1 + g.int(3)
        var task = 0
        for (s in 0 until sections) {
            sb.append("  section ").append(g.label()).append('\n')
            val tasks = 1 + g.int(4)
            for (k in 0 until tasks) {
                val milestone = g.chance(8)
                sb.append("    ").append(g.label()).append(" :").append(g.pick(tags))
                if (milestone) sb.append("milestone, ")
                sb.append('t').append(task).append(", ")
                if (task > 0 && g.chance(2)) {
                    sb.append("after t").append(g.int(task))
                } else {
                    val day = 1 + g.int(28)
                    sb.append("2024-0").append(1 + g.int(3)).append('-').append(if (day < 10) "0" else "").append(day)
                }
                sb.append(", ").append(if (milestone) 0 else 1 + g.int(10)).append("d\n")
                task++
            }
        }
        return sb.toString()
    }

    fun mindmap(g: Gen): String {
        val shapes = listOf("[", "]", "(", ")", "((", "))", "))", "((", ")", "(", "{{", "}}")
        val sb = StringBuilder("mindmap\n  root((").append(g.label()).append("))\n")
        val n = 1 + g.int(12)
        var depth = 0
        for (i in 0 until n) {
            depth = 1 + g.int(minOf(depth + 1, 4))
            for (k in 0..depth) sb.append("  ")
            if (g.chance(3)) {
                sb.append(g.label())
            } else {
                val s = 2 * g.int(shapes.size / 2)
                sb.append('m').append(i).append(shapes[s]).append(g.label()).append(shapes[s + 1])
            }
            sb.append('\n')
        }
        return sb.toString()
    }

    fun timeline(g: Gen): String {
        val sb = StringBuilder("timeline\n")
        if (g.chance(2)) sb.append("  title ").append(g.label()).append('\n')
        val periods = 1 + g.int(6)
        for (i in 0 until periods) {
            if (g.chance(3)) sb.append("  section ").append(g.label()).append('\n')
            sb.append("    ").append(if (g.chance(2)) (2000 + g.int(25)).toString() else g.label())
            val events = g.int(3)
            for (k in 0 until events) sb.append(" : ").append(g.label())
            sb.append('\n')
            if (g.chance(4)) sb.append("         : ").append(g.label()).append('\n')
        }
        return sb.toString()
    }

    fun gitGraph(g: Gen): String {
        val sb = StringBuilder("gitGraph")
        if (g.chance(2)) sb.append(' ').append(g.pick(listOf("LR", "TB", "BT"))).append(':')
        sb.append('\n')
        val branches = arrayListOf("main")
        val heads = arrayListOf(-1)
        var current = 0
        var commits = 0
        fun commit() {
            sb.append("  commit")
            if (g.chance(2)) sb.append(" id: \"c").append(commits).append('"')
            if (g.chance(5)) sb.append(" tag: \"v").append(commits).append('"')
            if (g.chance(5)) sb.append(" type: ").append(g.pick(listOf("HIGHLIGHT", "REVERSE", "NORMAL")))
            sb.append('\n')
            heads[current] = commits++
        }
        commit()
        val steps = 2 + g.int(14)
        for (k in 0 until steps) {
            val r = g.int(5)
            if (r == 0 && branches.size < 5) {
                val name = "b" + branches.size
                sb.append("  branch ").append(name).append('\n')
                branches.add(name)
                heads.add(heads[current])
                current = branches.size - 1
            } else if (r == 1 && branches.size > 1) {
                var other = g.int(branches.size - 1)
                if (other >= current) other++
                sb.append("  checkout ").append(branches[other]).append('\n')
                current = other
            } else if (r == 2) {
                val candidates = ArrayList<Int>()
                for (b in branches.indices) if (b != current && heads[b] >= 0 && heads[b] != heads[current]) candidates.add(b)
                if (candidates.isEmpty()) {
                    commit()
                } else {
                    sb.append("  merge ").append(branches[g.pick(candidates)]).append('\n')
                    heads[current] = commits++
                }
            } else {
                commit()
            }
        }
        return sb.toString()
    }

    fun journey(g: Gen): String {
        val actors = listOf("Me", "Cat", "Dog", "Bob")
        val sb = StringBuilder("journey\n")
        if (g.chance(2)) sb.append("  title ").append(g.label()).append('\n')
        val sections = 1 + g.int(3)
        for (s in 0 until sections) {
            sb.append("  section ").append(g.label()).append('\n')
            val tasks = 1 + g.int(4)
            for (k in 0 until tasks) {
                sb.append("    ").append(g.label()).append(": ").append(1 + g.int(5)).append(": ")
                val first = g.int(actors.size)
                val count = 1 + g.int(3)
                for (a in 0 until count) {
                    if (a > 0) sb.append(", ")
                    sb.append(actors[(first + a) % actors.size])
                }
                sb.append('\n')
            }
        }
        return sb.toString()
    }

    fun quadrant(g: Gen): String {
        val sb = StringBuilder("quadrantChart\n")
        if (g.chance(2)) sb.append("  title ").append(g.label()).append('\n')
        sb.append("  x-axis ").append(g.word())
        if (!g.chance(4)) sb.append(" --> ").append(g.word())
        sb.append('\n')
        sb.append("  y-axis ").append(g.word())
        if (!g.chance(4)) sb.append(" --> ").append(g.word())
        sb.append('\n')
        for (q in 1..4) if (!g.chance(3)) sb.append("  quadrant-").append(q).append(' ').append(g.label()).append('\n')
        val points = g.int(9)
        for (i in 0 until points) {
            sb.append("  P").append(i).append(": [").append(unit(g)).append(", ").append(unit(g)).append("]\n")
        }
        return sb.toString()
    }

    /** A number from 0.00 to 0.99, two decimals. */
    private fun unit(g: Gen): String {
        val v = g.int(100)
        return "0." + (if (v < 10) "0" else "") + v
    }

    fun xyChart(g: Gen): String {
        val sb = StringBuilder("xychart-beta")
        if (g.chance(4)) sb.append(" horizontal")
        sb.append('\n')
        if (g.chance(2)) sb.append("  title \"").append(g.label()).append("\"\n")
        val n = 2 + g.int(8)
        sb.append("  x-axis [")
        for (i in 0 until n) {
            if (i > 0) sb.append(", ")
            sb.append('c').append(i)
        }
        sb.append("]\n")
        if (g.chance(2)) sb.append("  y-axis \"").append(g.word()).append("\" 0 --> 1000\n")
        val series = 1 + g.int(3)
        for (s in 0 until series) {
            sb.append("  ").append(g.pick(listOf("bar", "line")))
            if (g.chance(3)) sb.append(" \"").append(g.word()).append('"')
            sb.append(" [")
            for (i in 0 until n) {
                if (i > 0) sb.append(", ")
                sb.append(g.int(1000))
            }
            sb.append("]\n")
        }
        return sb.toString()
    }

    fun radar(g: Gen): String {
        val sb = StringBuilder("radar-beta\n")
        if (g.chance(2)) sb.append("  title ").append(g.label()).append('\n')
        val axes = 3 + g.int(5)
        sb.append("  axis ")
        for (i in 0 until axes) {
            if (i > 0) sb.append(", ")
            sb.append('a').append(i).append("[\"").append(g.word()).append("\"]")
        }
        sb.append('\n')
        val curves = 1 + g.int(3)
        for (k in 0 until curves) {
            sb.append("  curve c").append(k).append("[\"").append(g.word()).append("\"]{")
            for (i in 0 until axes) {
                if (i > 0) sb.append(", ")
                sb.append(g.int(100))
            }
            sb.append("}\n")
        }
        if (g.chance(2)) sb.append("  max 100\n")
        if (g.chance(3)) sb.append("  min 0\n")
        if (g.chance(3)) sb.append("  graticule ").append(g.pick(listOf("circle", "polygon"))).append('\n')
        return sb.toString()
    }

    fun sankey(g: Gen): String {
        val sb = StringBuilder(if (g.chance(2)) "sankey-beta\n" else "sankey\n")
        val n = 2 + g.int(7)
        var links = 0
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                if (!g.chance(3)) continue
                sb.append('N').append(i).append(",N").append(j).append(',').append(1 + g.int(50)).append('\n')
                links++
            }
        }
        if (links == 0) sb.append("N0,N1,5\n")
        return sb.toString()
    }

    fun block(g: Gen): String {
        val shapes = listOf("[\"", "\"]", "(\"", "\")", "((\"", "\"))", "{\"", "\"}", "{{\"", "\"}}", "([\"", "\"])")
        val sb = StringBuilder("block-beta\n")
        if (g.chance(2)) sb.append("  columns ").append(1 + g.int(4)).append('\n')
        val n = 1 + g.int(8)
        val ids = ArrayList<String>()
        for (i in 0 until n) {
            if (g.chance(7)) {
                sb.append("  space\n")
            } else if (g.chance(6)) {
                sb.append("  block:g").append(i).append('\n')
                if (g.chance(2)) sb.append("    columns 2\n")
                val inner = 1 + g.int(3)
                for (k in 0 until inner) {
                    val id = "g" + i + "x" + k
                    sb.append("    ").append(id).append("[\"").append(g.label()).append("\"]\n")
                    ids.add(id)
                }
                sb.append("  end\n")
            } else {
                val id = "b$i"
                sb.append("  ").append(id)
                if (!g.chance(4)) {
                    val s = 2 * g.int(shapes.size / 2)
                    sb.append(shapes[s]).append(g.label()).append(shapes[s + 1])
                }
                if (g.chance(4)) sb.append(':').append(1 + g.int(2))
                sb.append('\n')
                ids.add(id)
            }
        }
        if (ids.size > 1) {
            val edges = g.int(4)
            for (k in 0 until edges) {
                sb.append("  ").append(g.pick(ids))
                if (g.chance(3)) sb.append(" -- \"").append(g.word()).append("\" -->") else sb.append(' ').append(g.pick(listOf("-->", "---", "==>", "-.->")))
                sb.append(' ').append(g.pick(ids)).append('\n')
            }
        }
        return sb.toString()
    }

    /**
     * Block diagrams as grids to reflow for a phone: every shape, spans, spaces, groups in groups, block
     * arrows, several blocks on a line, and a class list written with a space (`class a, b foo`), which
     * puts a new block in the database for the id after the space, so a drawn block takes another's id.
     */
    fun blockGrid(g: Gen): String {
        val shapes = listOf(
            "[\"", "\"]", "(\"", "\")", "((\"", "\"))", "{\"", "\"}", "{{\"", "\"}}", "([\"", "\"])", "[[\"", "\"]]",
            "[(\"", "\")]", "(((\"", "\")))", "[/\"", "\"/]", "[\\\"", "\"\\]", "[/\"", "\"\\]", "[\\\"", "\"/]", ">\"", "\"]",
        )
        val sb = StringBuilder("block-beta\n")
        sb.append("  columns ").append(if (g.chance(5)) "auto" else (1 + g.int(6)).toString()).append('\n')
        val ids = ArrayList<String>()
        var next = 0
        fun items(indent: String, depth: Int, n: Int) {
            var onLine = false
            for (i in 0 until n) {
                val k = g.int(10)
                if (k == 0 && depth < 2) {
                    if (onLine) sb.append('\n')
                    onLine = false
                    sb.append(indent).append("block:g").append(next++)
                    if (g.chance(2)) sb.append(':').append(1 + g.int(4))
                    sb.append('\n')
                    if (g.chance(2)) sb.append(indent).append("  columns ").append(1 + g.int(4)).append('\n')
                    items("$indent  ", depth + 1, 1 + g.int(4))
                    sb.append(indent).append("end\n")
                    continue
                }
                sb.append(if (onLine) " " else indent)
                if (k == 1) {
                    sb.append("space")
                    if (g.chance(2)) sb.append(':').append(1 + g.int(3))
                } else {
                    val id = "b" + next++
                    ids.add(id)
                    sb.append(id)
                    if (k == 2) {
                        sb.append("<[\"").append(g.label()).append("\"]>(").append(g.pick(listOf("right", "left", "up", "down", "x", "y"))).append(')')
                    } else if (!g.chance(5)) {
                        val s = 2 * g.int(shapes.size / 2)
                        sb.append(shapes[s]).append(g.label()).append(shapes[s + 1])
                    }
                    if (g.chance(3)) sb.append(':').append(1 + g.int(6))
                }
                onLine = !g.chance(2)
                if (!onLine) sb.append('\n')
            }
            if (onLine) sb.append('\n')
        }
        items("  ", 0, 2 + g.int(9))
        if (ids.size > 1) {
            for (k in 0 until g.int(3)) sb.append("  ").append(g.pick(ids)).append(" --> ").append(g.pick(ids)).append('\n')
            if (g.chance(2)) {
                sb.append("  classDef foo fill:#f96\n")
                sb.append("  class ").append(g.pick(ids)).append(if (g.chance(2)) ", " else ",").append(g.pick(ids)).append(" foo\n")
            }
        }
        return sb.toString()
    }

    fun packet(g: Gen): String {
        val sb = StringBuilder(if (g.chance(2)) "packet-beta\n" else "packet\n")
        if (g.chance(3)) sb.append("  title ").append(g.label()).append('\n')
        val n = 1 + g.int(8)
        var bits = 0
        for (i in 0 until n) {
            val size = if (g.chance(3)) 1 + g.int(32) else 1 + g.int(16)
            sb.append("  ").append(bits)
            if (size > 1) sb.append('-').append(bits + size - 1)
            sb.append(": \"").append(g.label()).append("\"\n")
            bits += size
        }
        return sb.toString()
    }

    fun info(g: Gen): String {
        val sb = StringBuilder()
        if (g.chance(3)) sb.append('\n')
        sb.append("info")
        if (g.chance(2)) sb.append(if (g.chance(2)) " showInfo" else "\nshowInfo")
        sb.append('\n')
        if (g.chance(2)) sb.append("  title ").append(g.label()).append('\n')
        if (g.chance(3)) sb.append("  accTitle: ").append(g.label()).append('\n')
        if (g.chance(3)) sb.append("  accDescr: ").append(g.label()).append('\n')
        return sb.toString()
    }

    fun architecture(g: Gen): String {
        val icons = listOf("cloud", "server", "database", "disk", "internet")
        val sides = listOf("L", "R", "T", "B")
        val sb = StringBuilder("architecture-beta\n")
        val groups = g.int(3)
        for (k in 0 until groups) {
            sb.append("  group g").append(k).append('(').append(g.pick(icons)).append(")[").append(g.label()).append(']')
            if (k > 0 && g.chance(2)) sb.append(" in g").append(g.int(k))
            sb.append('\n')
        }
        val n = 1 + g.int(6)
        for (i in 0 until n) {
            sb.append("  service s").append(i).append('(').append(g.pick(icons)).append(")[").append(g.label()).append(']')
            if (groups > 0 && g.chance(2)) sb.append(" in g").append(g.int(groups))
            sb.append('\n')
        }
        if (n > 1) {
            val edges = g.int(n + 1)
            for (k in 0 until edges) {
                val a = g.int(n)
                var b = g.int(n - 1)
                if (b >= a) b++
                sb.append("  s").append(a).append(':').append(g.pick(sides)).append(' ').append(g.pick(listOf("--", "-->", "<--", "<-->")))
                sb.append(' ').append(g.pick(sides)).append(":s").append(b).append('\n')
            }
        }
        return sb.toString()
    }

    fun kanban(g: Gen): String {
        val sb = StringBuilder("kanban\n")
        val columns = 1 + g.int(4)
        var card = 0
        for (c in 0 until columns) {
            sb.append("  col").append(c).append('[').append(g.label()).append("]\n")
            val cards = g.int(5)
            for (k in 0 until cards) {
                sb.append("    k").append(card++).append('[').append(g.label()).append(']')
                if (g.chance(4)) {
                    sb.append("@{ priority: '").append(g.pick(listOf("High", "Low", "Very High", "Very Low"))).append("', assigned: '").append(g.word()).append("' }")
                }
                sb.append('\n')
            }
        }
        return sb.toString()
    }

    fun requirement(g: Gen): String {
        val kinds = listOf("requirement", "functionalRequirement", "performanceRequirement", "interfaceRequirement", "physicalRequirement", "designConstraint")
        val relations = listOf("contains", "copies", "derives", "satisfies", "verifies", "refines", "traces")
        val sb = StringBuilder("requirementDiagram\n")
        if (g.chance(3)) sb.append("  direction ").append(g.pick(DIRS)).append('\n')
        val names = ArrayList<String>()
        val reqs = 1 + g.int(3)
        for (i in 0 until reqs) {
            sb.append("  ").append(g.pick(kinds)).append(" r").append(i).append(" {\n")
            sb.append("    id: ").append(i + 1).append('\n')
            sb.append("    text: ").append(g.label()).append('\n')
            sb.append("    risk: ").append(g.pick(listOf("low", "medium", "high"))).append('\n')
            sb.append("    verifymethod: ").append(g.pick(listOf("analysis", "inspection", "test", "demonstration"))).append('\n')
            sb.append("  }\n")
            names.add("r$i")
        }
        val elements = g.int(3)
        for (i in 0 until elements) {
            sb.append("  element e").append(i).append(" {\n    type: ").append(g.word()).append('\n')
            if (g.chance(2)) sb.append("    docRef: ").append(g.word()).append('/').append(g.word()).append('\n')
            sb.append("  }\n")
            names.add("e$i")
        }
        val rels = g.int(4)
        for (k in 0 until rels) {
            sb.append("  ").append(g.pick(names)).append(" - ").append(g.pick(relations)).append(" -> ").append(g.pick(names)).append('\n')
        }
        return sb.toString()
    }

    fun ishikawa(g: Gen): String {
        val sb = StringBuilder(g.pick(listOf("ishikawa", "ishikawa-beta"))).append('\n')
        sb.append("  ").append(g.label()).append('\n')
        val causes = g.int(7)
        for (c in 0 until causes) {
            sb.append("  ").append(g.label()).append('\n')
            // Descendants: each one deeper than the one before it, or back up to any level above.
            var depth = 1
            val n = g.int(6)
            for (k in 0 until n) {
                depth = if (g.chance(2)) depth + 1 else 2 + g.int(depth)
                for (i in 0 until depth) sb.append("  ")
                sb.append(g.label()).append('\n')
            }
        }
        return sb.toString()
    }

    fun eventModeling(g: Gen): String {
        val types = listOf("ui", "pcr", "processor", "rmo", "readmodel", "cmd", "command", "evt", "event")
        val names = listOf("AddItem", "ItemAdded", "CartScreen", "Checkout", "OrderPlaced", "Inventory", "PaymentTaken", "AFrameWithAVeryLongNameThatWraps")
        val spaces = listOf("Cart", "Inventory", "Billing")
        val sb = StringBuilder("eventmodeling\n")
        val frames = 1 + g.int(9)
        val data = ArrayList<String>()
        for (i in 0 until frames) {
            sb.append("  ").append(if (i > 0 && g.chance(6)) "rf 0" else "tf 0").append(i + 1).append(' ').append(g.pick(types)).append(' ')
            if (g.chance(5)) sb.append(g.pick(spaces)).append('.')
            sb.append(g.pick(names))
            if (i > 0 && g.chance(3)) sb.append(" ->> 0").append(1 + g.int(i))
            when (g.int(5)) {
                0 -> sb.append(" { ").append(g.label()).append(" }")
                1 -> {
                    data.add("D$i")
                    sb.append(" [[D").append(i).append("]]")
                }
                else -> {}
            }
            sb.append('\n')
        }
        for (d in data) {
            sb.append("data ").append(d).append(" {\n")
            val lines = 1 + g.int(3)
            for (k in 0 until lines) sb.append("  ").append(g.word()).append(": ").append(g.label()).append('\n')
            sb.append("}\n")
        }
        return sb.toString()
    }

    fun c4(g: Gen): String {
        val kinds = listOf("Person", "Person_Ext", "System", "System_Ext", "SystemDb", "Container", "ContainerDb", "Component")
        val boundaries = listOf("Boundary", "System_Boundary", "Enterprise_Boundary", "Container_Boundary")
        val rels = listOf("Rel", "BiRel", "Rel_U", "Rel_D", "Rel_L", "Rel_R", "Rel_Back")
        val sb = StringBuilder(g.pick(listOf("C4Context", "C4Container", "C4Component"))).append('\n')
        if (g.chance(2)) sb.append("  title ").append(g.label()).append('\n')
        val n = 1 + g.int(6)
        var open = 0
        var b = 0
        for (i in 0 until n) {
            if (g.chance(4) && open < 2) {
                sb.append("  ").append(g.pick(boundaries)).append("(b").append(b++).append(", \"").append(g.label()).append("\") {\n")
                open++
            }
            sb.append("  ").append(g.pick(kinds)).append("(e").append(i).append(", \"").append(g.label()).append('"')
            if (g.chance(2)) sb.append(", \"").append(g.label()).append('"')
            sb.append(")\n")
            if (open > 0 && g.chance(3)) {
                sb.append("  }\n")
                open--
            }
        }
        while (open > 0) {
            sb.append("  }\n")
            open--
        }
        val links = g.int(n + 1)
        for (k in 0 until links) {
            sb.append("  ").append(g.pick(rels)).append("(e").append(g.int(n)).append(", e").append(g.int(n)).append(", \"").append(g.label()).append("\")\n")
        }
        return sb.toString()
    }

    fun treemap(g: Gen): String {
        val sb = StringBuilder(if (g.chance(2)) "treemap-beta\n" else "treemap\n")
        if (g.chance(3)) sb.append("title ").append(g.label()).append('\n')
        val classed = g.chance(3)
        if (classed) sb.append("classDef hot fill:#f96,color:#000\n")
        val n = 1 + g.int(14)
        // The level of the last section, which the next item may go inside.
        var open = -1
        for (i in 0 until n) {
            val level = g.int(open + 2)
            for (k in 0 until level) sb.append("  ")
            sb.append('"').append(g.label()).append('"')
            if (g.chance(3)) {
                open = level
            } else {
                open = level - 1
                sb.append(if (g.chance(4)) ", " else ": ").append(1 + g.int(500))
                if (g.chance(4)) sb.append('.').append(g.int(100))
            }
            if (classed && g.chance(4)) sb.append(":::hot")
            sb.append('\n')
        }
        return sb.toString()
    }
}
