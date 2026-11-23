package com.makeramen.merfolk.core

// Which diagram a source is: Mermaid 12.2.0's detectType and its detectors, in their order. Internal.
// Port changes line by line to DiagramFamily.swift.
//
// The detector table is taken from mermaid-js/mermaid@12.2.0 (MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist): `diagram-api/diagram-orchestration.ts` (the order), `diagram-api/detectType.ts`, and
// each family's `*Detector.ts` (the patterns). See THIRD_PARTY_NOTICES.md.

/**
 * The diagram families merfolk parses, or will: each has a parser, a model, a scene builder, a size
 * guess and streaming rules of its own, reached through [Families]. [modelType] is the model's
 * `type` in `model.json`; [mermaidIds] are the Mermaid detector ids that mean this family.
 */
internal enum class DiagramFamily(val modelType: String, val mermaidIds: List<String>) {
    FLOWCHART("flowchart", listOf("flowchart-v2", "flowchart-elk")),
    SEQUENCE("sequence", listOf("sequence")),
    STATE("state", listOf("stateDiagram")),
    CLASS("class", listOf("classDiagram")),
    ER("er", listOf("er")),
    PIE("pie", listOf("pie")),
    GANTT("gantt", listOf("gantt")),
    MINDMAP("mindmap", listOf("mindmap")),
    TIMELINE("timeline", listOf("timeline")),
    GIT_GRAPH("gitGraph", listOf("gitGraph")),
    JOURNEY("journey", listOf("journey")),
    QUADRANT("quadrant", listOf("quadrantChart")),
    XY_CHART("xychart", listOf("xychart")),
    RADAR("radar", listOf("radar")),
    SANKEY("sankey", listOf("sankey")),
    BLOCK("block", listOf("block")),
    PACKET("packet", listOf("packet")),
    ARCHITECTURE("architecture", listOf("architecture")),
    KANBAN("kanban", listOf("kanban")),
    REQUIREMENT("requirement", listOf("requirement")),
    C4("c4", listOf("c4")),
    ;

    companion object {
        /** The family Mermaid's detector [id] means, or null for a diagram type merfolk has no family for. */
        fun forMermaidId(id: String): DiagramFamily? {
            for (f in values()) {
                if (id in f.mermaidIds) return f
            }
            return null
        }
    }
}

/**
 * What [DiagramDetector.detect] found: the Mermaid detector [mermaidId] that matched (Mermaid's
 * `diagramType` before the diagram is loaded, such as `sequence` or `stateDiagram`), its [family]
 * (null when merfolk has none for it), and [keywordStart] to [keywordEnd], the first word of the
 * diagram in [MermaidSource.text] (`stateDiagram-v2`, `classDiagram`, …), which a family parser reads
 * as its header.
 */
internal class DetectedDiagram(
    val mermaidId: String,
    val family: DiagramFamily?,
    val keywordStart: Int,
    val keywordEnd: Int,
) {
    /** What the diagram is called in messages, such as `sequence diagrams`. */
    val displayName: String
        get() = DiagramDetector.displayName(mermaidId)
}

/**
 * Mermaid 12.2.0's `detectType`, run on the text `mermaid.parse` gives it (Mermaid's `code.cleaned`:
 * [MermaidSource.detectionText]). It removes a frontmatter block at the start, every directive and
 * every `%%` comment once more (`stripAnyComments`), then tries each detector in Mermaid's order; the
 * first that matches names the diagram. No match is Mermaid's `UnknownDiagramError`.
 *
 * Most detectors test the first word (`/^\s*sequenceDiagram/`, a prefix: `sequenceDiagramX` is a
 * sequence diagram that its parser then rejects). Two quirks are kept on purpose: C4's pattern
 * `/^\s*C4Context|C4Container|C4Component|C4Dynamic|C4Deployment/` anchors only its first word, so
 * `C4Container` anywhere in the text (after comments are removed) makes a C4 diagram; and `error`
 * alone (any case, trimmed) is Mermaid's error diagram, which it accepts.
 */
internal object DiagramDetector {
    // Pattern kinds: a prefix after `^\s*`; the same, ASCII case-insensitive; then the special ones.
    private const val PREFIX = 0
    private const val PREFIX_IGNORE_CASE = 1
    private const val PREFIX_WORD_END = 2 // then `\b`
    private const val PREFIX_WORD_END_IGNORE_CASE = 3
    private const val PREFIX_SPACE_COLON_OR_END = 4 // then `(?:[\s:]|$)`
    private const val PREFIX_SPACE_OR_END = 5 // then `(?:\s|$)`
    private const val ERROR = 6
    private const val FRONTMATTER = 7
    private const val C4 = 8

    /** One detector: Mermaid's id, its pattern kind and the words it tests (any one of them). */
    private class Detector(val id: String, val kind: Int, val words: Array<String>)

    /** In Mermaid's order: `addDiagrams` registers `error` and `---`, then the large features, then the rest. */
    private val DETECTORS = arrayOf(
        Detector("error", ERROR, arrayOf("error")),
        Detector("---", FRONTMATTER, arrayOf("---")),
        Detector("flowchart-elk", PREFIX, arrayOf("flowchart-elk")),
        Detector("mindmap", PREFIX, arrayOf("mindmap")),
        Detector("architecture", PREFIX, arrayOf("architecture")),
        Detector("agentflow", PREFIX_WORD_END, arrayOf("agentflow-beta")),
        Detector("c4", C4, arrayOf("C4Context", "C4Container", "C4Component", "C4Dynamic", "C4Deployment")),
        Detector("kanban", PREFIX, arrayOf("kanban")),
        Detector("classDiagram", PREFIX, arrayOf("classDiagram")),
        Detector("er", PREFIX, arrayOf("erDiagram")),
        Detector("gantt", PREFIX, arrayOf("gantt")),
        Detector("info", PREFIX, arrayOf("info")),
        Detector("pie", PREFIX, arrayOf("pie")),
        Detector("requirement", PREFIX, arrayOf("requirement")),
        Detector("sequence", PREFIX, arrayOf("sequenceDiagram")),
        Detector("swimlane", PREFIX_WORD_END, arrayOf("swimlane-beta")),
        Detector("flowchart-v2", PREFIX, arrayOf("graph", "flowchart")),
        Detector("timeline", PREFIX, arrayOf("timeline")),
        Detector("gitGraph", PREFIX, arrayOf("gitGraph")),
        Detector("stateDiagram", PREFIX, arrayOf("stateDiagram")),
        Detector("journey", PREFIX, arrayOf("journey")),
        Detector("quadrantChart", PREFIX, arrayOf("quadrantChart")),
        Detector("sankey", PREFIX, arrayOf("sankey")),
        Detector("packet", PREFIX, arrayOf("packet")),
        Detector("xychart", PREFIX, arrayOf("xychart")),
        Detector("block", PREFIX, arrayOf("block")),
        Detector("eventmodeling", PREFIX, arrayOf("eventmodeling")),
        Detector("treeView", PREFIX, arrayOf("treeView-beta")),
        Detector("radar", PREFIX, arrayOf("radar-beta")),
        Detector("ishikawa", PREFIX_WORD_END_IGNORE_CASE, arrayOf("ishikawa")),
        Detector("treemap", PREFIX, arrayOf("treemap")),
        Detector("railroad", PREFIX_IGNORE_CASE, arrayOf("railroad-beta")),
        Detector("railroadEbnf", PREFIX_IGNORE_CASE, arrayOf("railroad-ebnf-beta")),
        Detector("railroadAbnf", PREFIX_IGNORE_CASE, arrayOf("railroad-abnf-beta")),
        Detector("railroadPeg", PREFIX_IGNORE_CASE, arrayOf("railroad-peg-beta")),
        Detector("venn", PREFIX, arrayOf("venn-beta")),
        Detector("wardley", PREFIX_IGNORE_CASE, arrayOf("wardley-beta")),
        Detector("cynefin", PREFIX_SPACE_COLON_OR_END, arrayOf("cynefin-beta")),
        Detector("usecase", PREFIX_SPACE_OR_END, arrayOf("usecase-beta")),
    )

    /** Every Mermaid detector id, in Mermaid's order. */
    val MERMAID_IDS: List<String> = DETECTORS.map { it.id }

    /**
     * The diagram [detectionText] is, or null when no detector matches (Mermaid's
     * `UnknownDiagramError`). [detectionText] is Mermaid's `code.cleaned`; offsets in the result are
     * into [text], the parser's [MermaidSource.text], which starts with the same first word.
     */
    fun detect(detectionText: String, text: CharSequence = detectionText): DetectedDiagram? {
        val t = stripped(detectionText)
        var p = 0
        while (p < t.length && CharClasses.isJsSpace(t[p])) p++
        for (d in DETECTORS) {
            if (!matches(d, t, p)) continue
            val family = DiagramFamily.forMermaidId(d.id)
            // The first word of the parser's text, for the family parser's header and for messages.
            var s = 0
            while (s < text.length && CharClasses.isJsSpace(text[s])) s++
            var e = s
            while (e < text.length && !CharClasses.isJsSpace(text[e])) e++
            return DetectedDiagram(d.id, family, s, e)
        }
        return null
    }

    /** What a diagram type is called in messages: `sequence diagrams`, `pie charts`, … */
    fun displayName(mermaidId: String): String = when (mermaidId) {
        "flowchart-v2", "flowchart-elk" -> "flowcharts"
        "sequence" -> "sequence diagrams"
        "stateDiagram" -> "state diagrams"
        "classDiagram" -> "class diagrams"
        "er" -> "entity relationship diagrams"
        "error" -> "error diagrams"
        "---" -> "diagrams that start with '---'"
        "c4" -> "C4 diagrams"
        "gantt" -> "Gantt charts"
        "info" -> "info diagrams"
        "pie" -> "pie charts"
        "requirement" -> "requirement diagrams"
        "gitGraph" -> "git graphs"
        "journey" -> "user journeys"
        "quadrantChart" -> "quadrant charts"
        "sankey" -> "Sankey diagrams"
        "packet" -> "packet diagrams"
        "xychart" -> "XY charts"
        "block" -> "block diagrams"
        "treeView" -> "tree views"
        "radar" -> "radar charts"
        "ishikawa" -> "Ishikawa diagrams"
        "treemap" -> "treemaps"
        "railroad", "railroadEbnf", "railroadAbnf", "railroadPeg" -> "railroad diagrams"
        "venn" -> "Venn diagrams"
        "wardley" -> "Wardley maps"
        "cynefin" -> "Cynefin diagrams"
        "usecase" -> "use case diagrams"
        "swimlane" -> "swimlane diagrams"
        "agentflow" -> "agent flow diagrams"
        "eventmodeling" -> "event modeling diagrams"
        "mindmap" -> "mindmaps"
        "architecture" -> "architecture diagrams"
        "kanban" -> "kanban boards"
        "timeline" -> "timelines"
        else -> "'$mermaidId' diagrams"
    }

    /**
     * detectType's own clean-up of [text]: a frontmatter block at the start goes (`matchFrontMatter`,
     * [MermaidSource.frontmatterEnd]), every directive goes (none is left in `code.cleaned`: it already
     * went through `removeDirectives`), and each `%%` up to the next `\n`, with the white space before
     * it, becomes `\n` (`stripAnyComments`; a `%%` with no `\n` after it stays).
     */
    fun stripped(text: String): String {
        val fm = MermaidSource.frontmatterEnd(text)
        val t = if (fm > 0) text.substring(fm) else text
        if (t.indexOf("%%") < 0) return t
        val out = StringBuilder(t.length)
        var consumed = 0
        var searchFrom = 0
        while (searchFrom < t.length) {
            val marker = t.indexOf("%%", searchFrom)
            if (marker < 0) break
            val lineEnd = t.indexOf('\n', marker)
            if (lineEnd < 0) break
            var start = marker
            while (start > consumed && CharClasses.isJsSpace(t[start - 1])) start--
            out.append(t, consumed, start).append('\n')
            consumed = lineEnd + 1
            searchFrom = consumed
        }
        out.append(t, consumed, t.length)
        return out.toString()
    }

    private fun matches(d: Detector, t: String, p: Int): Boolean = when (d.kind) {
        // `txt.toLowerCase().trim() === 'error'`: only ASCII letters lower-case to these.
        ERROR -> {
            var e = t.length
            while (e > p && CharClasses.isJsSpace(t[e - 1])) e--
            e - p == 5 && t.regionMatches(p, "error", 0, 5, ignoreCase = true) && asciiOnly(t, p, e)
        }
        // `txt.toLowerCase().trimStart().startsWith('---')`.
        FRONTMATTER -> t.startsWith("---", p)
        C4 -> t.startsWith(d.words[0], p) || containsAny(t, d.words, 1)
        else -> {
            var found = false
            for (w in d.words) {
                val ignoreCase = d.kind == PREFIX_IGNORE_CASE || d.kind == PREFIX_WORD_END_IGNORE_CASE
                if (!startsWithAscii(t, w, p, ignoreCase)) continue
                val after = p + w.length
                found = when (d.kind) {
                    PREFIX_WORD_END, PREFIX_WORD_END_IGNORE_CASE -> after >= t.length || !CharClasses.isWord(t[after])
                    PREFIX_SPACE_COLON_OR_END -> after >= t.length || CharClasses.isJsSpace(t[after]) || t[after] == ':'
                    PREFIX_SPACE_OR_END -> after >= t.length || CharClasses.isJsSpace(t[after])
                    else -> true
                }
                if (found) break
            }
            found
        }
    }

    /**
     * [word] at [at] in [t]. With [ignoreCase], as a JavaScript `i` pattern without `u` matches: ASCII
     * letters in either case (a non-ASCII letter whose upper case is ASCII, such as `ı`, does not count).
     */
    private fun startsWithAscii(t: String, word: String, at: Int, ignoreCase: Boolean): Boolean {
        if (at + word.length > t.length) return false
        for (i in word.indices) {
            val a = t[at + i]
            val b = word[i]
            if (a == b) continue
            if (!ignoreCase || a.code >= 128) return false
            if (a.lowercaseChar() != b.lowercaseChar()) return false
        }
        return true
    }

    private fun asciiOnly(t: String, start: Int, end: Int): Boolean {
        for (i in start until end) {
            if (t[i].code >= 128) return false
        }
        return true
    }

    /** Whether any of [words] from index [from] occurs anywhere in [t]. */
    private fun containsAny(t: String, words: Array<String>, from: Int): Boolean {
        for (i in from until words.size) {
            if (t.indexOf(words[i]) >= 0) return true
        }
        return false
    }
}
