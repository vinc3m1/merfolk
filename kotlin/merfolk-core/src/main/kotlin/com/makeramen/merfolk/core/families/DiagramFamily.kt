package com.makeramen.merfolk.core

// What a diagram family is (DiagramFamily, the registry's descriptor; Families lists them) and which
// diagram a source is: Mermaid 12.2.0's detectType and its detectors, in their order. Internal.
// Port changes line by line to DiagramFamily.swift.
//
// The detector table is taken from mermaid-js/mermaid@12.2.0 (MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist): `diagram-api/diagram-orchestration.ts` (the order), `diagram-api/detectType.ts`, and
// each family's `*Detector.ts` (the patterns). See THIRD_PARTY_NOTICES.md.

/**
 * One diagram family as the rest of the core sees it: what it is called, which Mermaid detectors mean
 * it, its diagnostic codes, and its parser, scene, size guess and streaming rules. Each family is one
 * object (`FlowchartFamily`, `SequenceFamily`, … in `<Name>Family.kt`) and [Families.ALL] lists them
 * all, in registry order; everything that works per family ([Families], [DiagramType],
 * [ResolvedColors.scenePalette]) goes through that list, so a family adds its own files and one line
 * there (conformance/README.md, "Adding a diagram family"). [M] is the family's model.
 */
internal interface DiagramFamily<M : DiagramModel> {
    /** The model's type: its `type` in `model.json`, one of [DiagramType]'s constants. */
    val diagramType: DiagramType

    /**
     * The family's name in the conformance corpus (its folders `<name>-*` and `mermaid-<name>`), in
     * tools/oracle/families.mjs, in tools/ci/stages.yml and in `MERFOLK_FAMILIES`: [diagramType]'s
     * name in lower case.
     */
    val corpusName: String

    /** The Mermaid detector ids ([DiagramDetector]) that mean this family. */
    val mermaidIds: List<String>

    /** What [DiagramType.displayName] says for it, capitalised: `Pie chart`. */
    val displayName: String

    /** [ElementRole.of] for the family's generic `node:` ids: a pie chart's are slices. */
    val nodeRole: ElementRole get() = ElementRole.NODE

    /** [ElementRole.of] for the family's generic `edge:` ids: a state diagram's are transitions. */
    val edgeRole: ElementRole get() = ElementRole.EDGE

    /** [ElementRole.of] for the family's generic `cluster:` ids: a class diagram's are namespaces. */
    val clusterRole: ElementRole get() = ElementRole.SUBGRAPH

    /** The roles [DiagramSummary] counts for the family's diagrams, in order, with their English words. */
    val summaryNouns: List<SummaryNoun>

    /**
     * The family's block of diagnostic codes ([DiagnosticCodeBlock]), the same in each of `MF1xxx` to
     * `MF4xxx`, as conformance/diagnostics.md's table of families reserves it; null for the flowchart,
     * whose codes are the shared ones. A new family takes the next free block before it adds a code.
     */
    val codeBlock: DiagnosticCodeBlock?

    /** The family's own diagnostic codes, in registry order: they join [DiagnosticCode.ALL], each in [codeBlock]. */
    val codes: List<DiagnosticCode>

    /**
     * True once the family parses its diagrams. Until then the conformance runners count its oracle
     * fixtures as `unsupported-family`.
     */
    val supported: Boolean get() = true

    /**
     * Whether the family draws [LayoutPolicy.TRANSCRIPT] itself (sequence diagrams); every other family
     * is given [LayoutPolicy.ADAPTIVE] for it.
     */
    val hasTranscript: Boolean get() = false

    /** The family's settings: its object of the frontmatter `config:` and of directives. */
    fun configSection(): ConfigSection

    /** [model] if it is this family's, else null. */
    fun model(model: DiagramModel): M?

    /**
     * Parses [context]'s source, which Mermaid detects as one of [mermaidIds] ([ParseContext.detected]
     * has the header word). Strict mode accepts and rejects as Mermaid 12.2.0 does; lenient mode skips
     * bad statements with a warning.
     */
    fun parse(context: ParseContext): ParseResult

    /**
     * [Merfolk.scene] for [model]: measure, lay out and build the scene, or say why not. [prior] is the
     * streaming session's earlier adaptation, [now] the host's clock (Gantt charts' today line).
     */
    fun scene(
        model: M,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    fun estimate(model: M, viewport: Viewport, policy: LayoutPolicy): EstimatedSize

    /**
     * [model] drawn in [direction] instead of its own, for the streaming session's direction hold. Only
     * called for a model whose [DiagramModel.direction] is not null; a family with no direction keeps
     * this, the model as it is.
     */
    fun withDirection(model: M, direction: FlowDirection): M = model

    /**
     * Whether the scene may turn [model] to fit a narrow width ([FlipPolicy]), so it reads the prior
     * decision: none for most families.
     */
    fun canFlip(model: M): Boolean = false

    /**
     * Each of [model]'s drawn texts, for [Families.longLabels]: one [LongLabels.check] per element, over
     * its range, in model order, then one over no range for the diagram-level texts (titles, axes,
     * sections).
     */
    fun longLabels(model: M, labels: LongLabels)

    /**
     * What [model] has that merfolk reads and Mermaid draws but merfolk does not (icons and images), for
     * [Merfolk.validate]: one [NotDrawn] call per element, over its range, in model order. None for most
     * families.
     */
    fun notDrawn(model: M, out: NotDrawn) {}

    /**
     * The colours the family's scenes derive from others, for [ResolvedColors.scenePalette], so host
     * colours reach them: none for most families.
     */
    fun derivedColors(resolved: ResolvedColors, base: Palette, dark: Boolean): List<PaletteEntry> = emptyList()

    // What Families calls: the typed entry points above for a model of any family, null when [model]
    // is not this family's.

    fun sceneOf(
        model: DiagramModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult? {
        val m = model(model) ?: return null
        return scene(m, measurer, theme, control, viewport, ownPolicy(policy), prior, now)
    }

    fun estimateOf(model: DiagramModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize? {
        val m = model(model) ?: return null
        return estimate(m, viewport, ownPolicy(policy))
    }

    fun withDirectionOf(model: DiagramModel, direction: FlowDirection): DiagramModel? {
        val m = model(model) ?: return null
        return withDirection(m, direction)
    }

    fun canFlipOf(model: DiagramModel): Boolean? {
        val m = model(model) ?: return null
        return canFlip(m)
    }

    fun longLabelsOf(model: DiagramModel, labels: LongLabels): Boolean {
        val m = model(model) ?: return false
        longLabels(m, labels)
        return true
    }

    fun notDrawnOf(model: DiagramModel, out: NotDrawn): Boolean {
        val m = model(model) ?: return false
        notDrawn(m, out)
        return true
    }

    /** [policy] as the family draws it: [LayoutPolicy.TRANSCRIPT] is [LayoutPolicy.ADAPTIVE] unless [hasTranscript]. */
    fun ownPolicy(policy: LayoutPolicy): LayoutPolicy =
        if (policy == LayoutPolicy.TRANSCRIPT && !hasTranscript) LayoutPolicy.ADAPTIVE else policy
}

/**
 * A family's block of diagnostic codes: `MFx<first>` to `MFx<first + size - 1>` in each thousand
 * (`MF1xxx` syntax, `MF2xxx` differences from Mermaid, `MF3xxx` limits, `MF4xxx` styles). The first
 * four families have a hundred each (sequence `MFx100`), the others twenty (pie `MFx500`); the shared
 * codes are `MFx001` to `MFx099`.
 */
internal class DiagnosticCodeBlock(val first: Int, val size: Int) {
    /** Whether [code] is in this block, in any of the four thousands. */
    operator fun contains(code: DiagnosticCode): Boolean {
        val n = code.code.removePrefix("MF").toIntOrNull() ?: return false
        val inThousand = n % 1000
        return n in 1000..4999 && inThousand >= first && inThousand < first + size
    }

    /** Whether this block and [other] share a code. */
    fun overlaps(other: DiagnosticCodeBlock): Boolean = first < other.first + other.size && other.first < first + size

    /** `MFx500 to MFx519`, as conformance/diagnostics.md writes the block of each thousand. */
    override fun toString(): String = "MFx$first to MFx${first + size - 1}"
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
    val family: DiagramFamily<*>?,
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
            val family = Families.forMermaidId(d.id)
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
