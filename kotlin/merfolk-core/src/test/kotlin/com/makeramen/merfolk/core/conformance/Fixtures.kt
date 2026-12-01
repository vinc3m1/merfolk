package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.AdaptationDecision
import com.makeramen.merfolk.core.AdaptationReport
import com.makeramen.merfolk.core.ChargedMeasurer
import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.Diagnostic
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.EdgeHead
import com.makeramen.merfolk.core.LayoutPolicy
import com.makeramen.merfolk.core.Viewport
import com.makeramen.merfolk.core.WidthClass
import com.makeramen.merfolk.core.EdgeStroke
import com.makeramen.merfolk.core.FlowConfig
import com.makeramen.merfolk.core.FlowEdge
import com.makeramen.merfolk.core.FlowNode
import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.FontRole
import com.makeramen.merfolk.core.Limits
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.NodeAsset
import com.makeramen.merfolk.core.ParseMode
import com.makeramen.merfolk.core.ParseResult
import com.makeramen.merfolk.core.PlannedLayout
import com.makeramen.merfolk.core.Planner
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.SceneBuilder
import com.makeramen.merfolk.core.Severity
import com.makeramen.merfolk.core.SourceRange
import com.makeramen.merfolk.core.StatementKind
import com.makeramen.merfolk.core.StreamRequest
import com.makeramen.merfolk.core.StreamStep
import com.makeramen.merfolk.core.StreamingSession
import com.makeramen.merfolk.core.TestTextMeasurer
import com.makeramen.merfolk.core.TextMeasurement
import com.makeramen.merfolk.core.TextMeasurer
import com.makeramen.merfolk.core.TextDirection
import com.makeramen.merfolk.core.TextRequest
import com.makeramen.merfolk.core.TextSpan
import com.makeramen.merfolk.core.TextStyle
import com.makeramen.merfolk.core.Theme
import com.makeramen.merfolk.core.ThemeOverride
import com.makeramen.merfolk.core.ThemeResolver
import java.io.File
import kotlin.math.abs

// Loads, runs and compares conformance fixtures, following conformance/README.md.
// Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Fixtures.swift.

internal object Fixtures {
    /** This implementation's name in `pendingIn`. */
    const val LANGUAGE = "kotlin"
    val LANGUAGES = listOf("kotlin", "swift")

    /**
     * Geometry tolerance in thousandths: none. Both languages compute every coordinate with the same
     * correctly rounded operations (tools/check-float-ops.sh), so they agree to the bit and so do their
     * three-decimal files; any difference is drift, not noise (conformance/README.md, comparison rules).
     */
    const val GEOMETRY_TOLERANCE = 0L

    /** Tolerance per stage file, in thousandths. Stages not listed here are not supported yet. */
    private val STAGE_TOLERANCE = mapOf(
        "measure" to GEOMETRY_TOLERANCE,
        "diagnostics" to 0L,
        "model" to 0L,
        "layout" to GEOMETRY_TOLERANCE,
        "scene" to GEOMETRY_TOLERANCE,
        "sceneDiagnostics" to 0L,
        "stream" to 0L,
        "estimate" to GEOMETRY_TOLERANCE,
        "theme" to 0L,
        "adapt" to GEOMETRY_TOLERANCE,
        MarkdownStage.STAGE to 0L,
        StyledStage.STAGE to GEOMETRY_TOLERANCE,
    )

    /**
     * [mermaid] is Mermaid 12.2.0's verdict on `source.mmd` ("accept" or "reject"); [mermaidException]
     * explains why strict mode disagrees with it on purpose. [pendingReason] is, per language in
     * [pendingIn], why a pending `mermaidDb` fixture fails there (one of [MermaidOracle.CATEGORIES]).
     * [now] is the host's clock (milliseconds of local wall-clock time) given to every scene, or null
     * for none. [workBudget] is the work budget of every scene (a [Control] of its own each), or null
     * for none.
     */
    class Fixture(
        val name: String,
        val dir: File,
        val stages: List<String>,
        val pendingIn: List<String>,
        val mermaid: String?,
        val mermaidException: String?,
        val limits: Limits,
        val pendingReason: Map<String, String>,
        val now: Double? = null,
        val workBudget: Long? = null,
    ) {
        /** A [Control] for one scene: [workBudget]'s, or none. */
        fun control(): Control = Control(workBudget ?: Control.UNLIMITED)

        /**
         * The test measurer, with the text it measures charged to [control] as `Merfolk.scene` charges
         * it, so that a planner run here charges what the same scene would.
         */
        fun measurer(control: Control): TextMeasurer = ChargedMeasurer(TestTextMeasurer(), control)
    }

    enum class Outcome { PASSED, FAILED, PENDING, PENDING_BUT_PASSED }

    /** The pendingIn rule: a pending fixture must fail; one that passes fails the build. */
    fun outcome(passed: Boolean, pending: Boolean): Outcome = when {
        pending && passed -> Outcome.PENDING_BUT_PASSED
        pending -> Outcome.PENDING
        passed -> Outcome.PASSED
        else -> Outcome.FAILED
    }

    /** The diagram families, named as their harvested corpora are (`mermaid-<family>`). */
    val DIAGRAM_FAMILIES: List<String> = MermaidOracle.FAMILIES.map { it.removePrefix("mermaid-") }

    /**
     * The diagram family fixture [name] belongs to, from its top folder: `mermaid-<family>`, `class-diagram`,
     * or `<family>-<anything>`. Null for the shared folders (`test-measurer`, `theme`, `diagram-family`, `host-style`,
     * `fuzz-regressions`, `validate`, `markdown`) and any other folder not named for a family: those run in every scoped run. The
     * same rule is in tools/ci/affected.rb.
     */
    fun familyOf(name: String): String? {
        val top = name.substringBefore('/')
        val family = when {
            top.startsWith("mermaid-") -> top.removePrefix("mermaid-")
            top == "class-diagram" -> "class"
            else -> top.substringBefore('-')
        }
        return family.takeIf { it in DIAGRAM_FAMILIES }
    }

    /**
     * The families a run is scoped to, from `MERFOLK_FAMILIES` (comma-separated, such as `pie,gantt`; CI sets
     * it on pull requests from tools/ci/affected.rb). Null, for every family, when it is unset, empty or
     * `all`; empty for `none` (the shared fixtures only). A name that is not a family throws, so a typo
     * cannot skip the corpus.
     */
    fun selectedFamilies(value: String?): Set<String>? {
        val names = value.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (names.isEmpty() || names == listOf("all")) return null
        if (names == listOf("none")) return emptySet()
        val unknown = names.filter { it !in DIAGRAM_FAMILIES }
        require(unknown.isEmpty()) {
            "MERFOLK_FAMILIES: not a diagram family: ${unknown.joinToString()}; use some of ${DIAGRAM_FAMILIES.joinToString(",")}"
        }
        return names.toSortedSet()
    }

    /** How the summary line names a scoped run: empty for every family. */
    fun scopeLabel(families: Set<String>?): String = when {
        families == null -> ""
        families.isEmpty() -> "; the shared fixtures only"
        else -> "; families ${families.joinToString(",")} and the shared fixtures"
    }

    /** The fixtures of [names] that a run scoped to [families] runs: theirs and every shared one (all when null). */
    fun select(names: List<String>, families: Set<String>?): List<String> =
        if (families == null) names else names.filter { familyOf(it).let { f -> f == null || f in families } }

    /** Every directory under `fixtures/` that holds a `fixture.json`, sorted by relative path. */
    fun discover(conformanceDir: File): List<String> {
        val root = File(conformanceDir, "fixtures")
        return root.walkTopDown()
            .filter { it.isFile && it.name == "fixture.json" }
            .map { it.parentFile.relativeTo(root).invariantSeparatorsPath }
            .filter { it.isNotEmpty() }
            .toList()
            .sorted()
    }

    fun load(conformanceDir: File, name: String): Fixture {
        val dir = File(File(conformanceDir, "fixtures"), name)
        val meta = Json.parse(File(dir, "fixture.json").readText(Charsets.UTF_8)) as? JsonObject
            ?: throw JsonException("fixture.json is not an object")
        val stages = stringList(meta.members["stages"], "stages")
        if (stages.isEmpty()) throw JsonException("stages is empty")
        val pendingIn = if (meta.members.containsKey("pendingIn")) stringList(meta.members["pendingIn"], "pendingIn") else emptyList()
        for (language in pendingIn) {
            if (language !in LANGUAGES) throw JsonException("unknown language in pendingIn: $language")
        }
        val mermaid = optionalString(meta, "mermaid")
        if (mermaid != null && mermaid != "accept" && mermaid != "reject") throw JsonException("mermaid must be \"accept\" or \"reject\"")
        if (mermaid == null && "diagnostics" in stages) throw JsonException("fixtures with a diagnostics stage need \"mermaid\"")
        val mermaidException = optionalString(meta, "mermaidException")
        if (mermaid == null && MermaidOracle.STAGE in stages) throw JsonException("fixtures with a ${MermaidOracle.STAGE} stage need \"mermaid\"")
        if (mermaid == null && ValidateStage.STAGE in stages) throw JsonException("fixtures with a ${ValidateStage.STAGE} stage need \"mermaid\"")
        val pendingReason = readPendingReason(meta.members["pendingReason"], pendingIn)
        if (MermaidOracle.STAGE in stages) {
            for (language in pendingIn) {
                if (language !in pendingReason) throw JsonException("pendingIn $language without pendingReason.$language")
            }
        }
        return Fixture(
            name, dir, stages, pendingIn, mermaid, mermaidException, readLimits(meta.members["limits"]), pendingReason, readNow(meta.members["now"]),
            readWorkBudget(meta.members["workBudget"]),
        )
    }

    /** `"workBudget": 10000`: the work budget of every scene, a positive integer number of units. */
    private fun readWorkBudget(value: JsonValue?): Long? {
        if (value == null) return null
        val units = (value as? JsonNumber)?.token?.toLongOrNull()
        if (units == null || units <= 0) throw JsonException("workBudget must be a positive integer")
        return units
    }

    /** `"now": 1715862896789`: the clock for the scenes, an integer number of milliseconds. */
    private fun readNow(value: JsonValue?): Double? {
        if (value == null) return null
        val ms = (value as? JsonNumber)?.token?.toLongOrNull() ?: throw JsonException("now must be an integer number of milliseconds")
        return ms.toDouble()
    }

    private fun optionalString(meta: JsonObject, key: String): String? {
        val value = meta.members[key] ?: return null
        return (value as? JsonString)?.value ?: throw JsonException("$key must be a string")
    }

    /** `"pendingReason": {"kotlin": "unsupported-edge"}`: a category for some of the languages in [pendingIn]. */
    private fun readPendingReason(value: JsonValue?, pendingIn: List<String>): Map<String, String> {
        if (value == null) return emptyMap()
        val obj = value as? JsonObject ?: throw JsonException("pendingReason must be an object")
        for (key in obj.members.keys) {
            if (key !in LANGUAGES) throw JsonException("unknown language in pendingReason: $key")
        }
        val reasons = LinkedHashMap<String, String>()
        for (language in LANGUAGES) {
            val v = obj.members[language] ?: continue
            val reason = (v as? JsonString)?.value ?: throw JsonException("pendingReason.$language must be a string")
            if (reason !in MermaidOracle.CATEGORIES) throw JsonException("unknown pendingReason.$language: $reason")
            if (language !in pendingIn) throw JsonException("pendingReason.$language without pendingIn $language")
            reasons[language] = reason
        }
        return reasons
    }

    private val LIMIT_KEYS = listOf("maxSourceLength", "maxNodes", "maxEdges", "maxSubgraphDepth", "maxSubgraphs", "maxMessages", "maxMembers")

    /**
     * `"limits": {"maxSourceLength": 20, "maxNodes": 3, "maxEdges": 3, "maxSubgraphDepth": 2, "maxSubgraphs": 2,
     * "maxMessages": 4, "maxMembers": 5}`, each optional.
     */
    private fun readLimits(value: JsonValue?): Limits {
        val defaults = Limits()
        if (value == null) return defaults
        val obj = value as? JsonObject ?: throw JsonException("limits must be an object")
        for (key in obj.members.keys) {
            if (key !in LIMIT_KEYS) throw JsonException("unknown key in limits: $key")
        }
        fun int(key: String, default: Int): Int {
            val v = obj.members[key] ?: return default
            return (v as? JsonNumber)?.token?.toIntOrNull() ?: throw JsonException("limits.$key must be an integer")
        }
        return Limits(
            int("maxSourceLength", defaults.maxSourceLength), int("maxNodes", defaults.maxNodes), int("maxEdges", defaults.maxEdges),
            int("maxSubgraphDepth", defaults.maxSubgraphDepth), int("maxSubgraphs", defaults.maxSubgraphs),
            int("maxMessages", defaults.maxMessages), int("maxMembers", defaults.maxMembers),
        )
    }

    /** Parses `source.mmd` in both modes. */
    class Parsed(val strict: ParseResult, val lenient: ParseResult)

    fun parseSource(fixture: Fixture): Parsed {
        val source = File(fixture.dir, "source.mmd").readText(Charsets.UTF_8)
        val merfolk = Merfolk(fixture.limits)
        return Parsed(merfolk.parse(source, ParseMode.STRICT), merfolk.parse(source, ParseMode.LENIENT))
    }

    /** Strict mode must accept exactly when Mermaid does, unless the fixture says why not. */
    fun oracleProblems(fixture: Fixture): List<String> {
        val mermaid = fixture.mermaid ?: return emptyList()
        val accepts = try {
            !parseSource(fixture).strict.hasErrors
        } catch (e: Exception) {
            return listOf("oracle: parsing threw: $e")
        }
        val agrees = accepts == (mermaid == "accept")
        val ours = if (accepts) "accepts" else "rejects"
        return when {
            agrees && fixture.mermaidException != null -> listOf("oracle: strict mode $ours, as Mermaid does; remove mermaidException")
            !agrees && fixture.mermaidException == null -> listOf("oracle: strict mode $ours but Mermaid's verdict is \"$mermaid\"; fix it or add mermaidException")
            else -> emptyList()
        }
    }

    private fun stringList(value: JsonValue?, key: String): List<String> {
        val array = value as? JsonArray ?: throw JsonException("$key must be an array of strings")
        return array.items.map { (it as? JsonString)?.value ?: throw JsonException("$key must be an array of strings") }
    }

    /** What one stage produced (null if it could not run), and the problems found; none means it matched. */
    class StageResult(val actual: JsonValue?, val problems: List<String>)

    /** Runs [stage] and compares it with `<stage>.json`. `maxDiff[0]` keeps the largest decimal difference seen. */
    fun runStage(fixture: Fixture, stage: String, maxDiff: LongArray): StageResult {
        // Compared with Mermaid's recorded database, not with an expected file of its own: never regenerated.
        if (stage == MermaidOracle.STAGE) {
            return try {
                StageResult(null, MermaidOracle.evaluate(fixture).problems)
            } catch (e: Exception) {
                StageResult(null, listOf("stage '$stage' threw: $e"))
            }
        }
        // Compared as exact text, not as JSON values: ValidateStage.
        if (stage == ValidateStage.STAGE) {
            return try {
                StageResult(null, ValidateStage.check(fixture))
            } catch (e: Exception) {
                StageResult(null, listOf("stage '$stage' threw: $e"))
            }
        }
        val tolerance = STAGE_TOLERANCE[stage] ?: return StageResult(null, listOf("stage '$stage' is not supported in $LANGUAGE yet"))
        val actual = try {
            produce(fixture, stage)
        } catch (e: Exception) {
            return StageResult(null, listOf("stage '$stage' threw: $e"))
        }
        val expectedFile = File(fixture.dir, "$stage.json")
        if (!expectedFile.isFile) return StageResult(actual, listOf("missing $stage.json"))
        val expected = try {
            Json.parse(expectedFile.readText(Charsets.UTF_8))
        } catch (e: JsonException) {
            return StageResult(actual, listOf("$stage.json: ${e.message}"))
        }
        // Compare what the canonical writer produces, so both sides are in three-decimal form.
        val written = Json.parse(Json.write(actual))
        val problems = ArrayList<String>()
        compare(expected, written, stage, tolerance, problems, maxDiff)
        return StageResult(actual, problems)
    }

    fun produce(fixture: Fixture, stage: String): JsonValue = when (stage) {
        "measure" -> measurementJson(TestTextMeasurer().measure(readRequest(File(fixture.dir, "request.json"))))
        "diagnostics" -> {
            val parsed = parseSource(fixture)
            JsonObject(mapOf("strict" to diagnosticsJson(parsed.strict.diagnostics), "lenient" to diagnosticsJson(parsed.lenient.diagnostics)))
        }
        "model" -> {
            val parsed = parseSource(fixture)
            // Strict mode gives no model after an error, and otherwise the same model as lenient mode.
            val strictModel = parsed.strict.model
            if (parsed.strict.hasErrors && strictModel != null) throw IllegalStateException("strict mode has errors but a model")
            if (!parsed.strict.hasErrors && strictModel != parsed.lenient.model) throw IllegalStateException("strict and lenient models differ")
            parseJson(parsed.lenient)
        }
        "layout" -> SceneJson.layout(plan(fixture))
        "scene" -> sceneJson(fixture)
        "sceneDiagnostics" -> sceneDiagnosticsJson(fixture)
        "stream" -> streamJson(fixture)
        "estimate" -> estimateJson(fixture)
        "theme" -> themeJson(fixture)
        MarkdownStage.STAGE -> MarkdownStage.json(fixture)
        StyledStage.STAGE -> StyledStage.json(fixture)
        "adapt" -> adaptJson(fixture)
        else -> throw IllegalStateException("unsupported stage $stage")
    }

    /**
     * `scene.json`: a flowchart planned with `styles.json` and built with [SceneBuilder] (as before
     * families); any other family's lenient model through `Merfolk(limits).scene` with the test measurer.
     */
    private fun sceneJson(fixture: Fixture): JsonValue {
        val model = parseSource(fixture).lenient.model ?: throw IllegalStateException("source.mmd has no model")
        if (model is FlowchartModel) return SceneJson.scene(uniqueIds(SceneBuilder.build(plan(fixture), Theme.NEO_LITE)))
        val result = Merfolk(fixture.limits).scene(model, TestTextMeasurer(), control = fixture.control(), now = fixture.now)
        val scene = result.scene ?: throw IllegalStateException("no scene: ${result.diagnostics}")
        return SceneJson.scene(uniqueIds(scene))
    }

    /** [scene], after checking that no two of its elements share an id (taps, accessibility and streaming key on it). */
    private fun uniqueIds(scene: Scene): Scene {
        val seen = HashSet<String>()
        for (e in scene.elements) {
            if (!seen.add(e.id)) throw IllegalStateException("two scene elements have the id ${e.id}")
        }
        return scene
    }

    /**
     * `sceneDiagnostics.json`: `Merfolk(limits).scene` of the lenient model with the test measurer, for
     * a diagram that parses but cannot be drawn: whether there is a scene, and the diagnostics.
     */
    private fun sceneDiagnosticsJson(fixture: Fixture): JsonValue {
        val model = parseSource(fixture).lenient.model ?: throw IllegalStateException("source.mmd has no model")
        val result = Merfolk(fixture.limits).scene(model, TestTextMeasurer(), control = fixture.control(), now = fixture.now)
        return JsonObject(mapOf("scene" to JsonBool(result.scene != null), "diagnostics" to diagnosticsJson(result.diagnostics)))
    }

    /** The widths `estimate.json` is checked at: unbounded (`null`), and a phone's 320 points. */
    private val ESTIMATE_WIDTHS = listOf<Int?>(null, 320)

    /** `estimate.json`: `Merfolk(limits).estimatedSize(source, width)` at each of [ESTIMATE_WIDTHS]. */
    private fun estimateJson(fixture: Fixture): JsonValue {
        val source = File(fixture.dir, "source.mmd").readText(Charsets.UTF_8)
        val merfolk = Merfolk(fixture.limits)
        return JsonArray(
            ESTIMATE_WIDTHS.map { w ->
                val size = merfolk.estimatedSize(source, w?.toDouble() ?: Double.POSITIVE_INFINITY)
                JsonObject(
                    mapOf(
                        "width" to (if (w == null) JsonNull else Json.integer(w)),
                        "estimated" to JsonObject(mapOf("width" to Json.decimal(size.width), "height" to Json.decimal(size.height))),
                    ),
                )
            },
        )
    }

    /**
     * `theme.json`: `ThemeResolver.resolve` of `overrides.json` (`{"scheme": "light"|"dark", "host":
     * {name: colour}, "source": {name: colour}}`, the objects optional), each object's names in
     * UTF-16 order: every resolved token as `#rrggbbaa`, and the diagnostics.
     */
    private fun themeJson(fixture: Fixture): JsonValue {
        val json = Json.parse(File(fixture.dir, "overrides.json").readText(Charsets.UTF_8)) as? JsonObject
            ?: throw JsonException("overrides.json is not an object")
        for (key in json.members.keys) {
            if (key != "scheme" && key != "host" && key != "source") throw JsonException("overrides.json: unknown key $key")
        }
        val dark = when ((json.members["scheme"] as? JsonString)?.value) {
            "light" -> false
            "dark" -> true
            else -> throw JsonException("overrides.json: scheme must be \"light\" or \"dark\"")
        }
        val resolved = ThemeResolver.resolve(dark, themeOverrides(json, "host"), themeOverrides(json, "source"))
        val tokens = LinkedHashMap<String, JsonValue>()
        for (entry in resolved.entries) {
            if (tokens.containsKey(entry.name)) throw IllegalStateException("token ${entry.name} resolved twice")
            tokens[entry.name] = JsonString(entry.color.hex())
        }
        return JsonObject(mapOf("tokens" to JsonObject(tokens), "diagnostics" to diagnosticsJson(resolved.diagnostics)))
    }

    private fun themeOverrides(json: JsonObject, key: String): List<ThemeOverride> {
        val value = json.members[key] ?: return emptyList()
        val obj = value as? JsonObject ?: throw JsonException("overrides.json: $key must be an object")
        return obj.members.keys.sorted().map { name ->
            val colour = (obj.members[name] as? JsonString)?.value ?: throw JsonException("overrides.json: $key.$name must be a string")
            ThemeOverride(name, colour)
        }
    }

    /** One `update(source, isFinal)` call of a stream fixture. */
    class StreamInput(val source: String, val isFinal: Boolean)

    /**
     * `steps.json`: `{"everyPrefix": true}` (every prefix of `source.mmd` that does not split a
     * surrogate pair, shortest first, not final; then the whole source, final), or `{"steps": [...]}`
     * with each step one of `{"end": n}` (the first n UTF-16 units of `source.mmd`), `{"text": "..."}`
     * or `{}` (all of `source.mmd`), plus `"isFinal"` (default false).
     */
    fun readSteps(fixture: Fixture): List<StreamInput> {
        val source = File(fixture.dir, "source.mmd").readText(Charsets.UTF_8)
        val json = Json.parse(File(fixture.dir, "steps.json").readText(Charsets.UTF_8)) as? JsonObject
            ?: throw JsonException("steps.json is not an object")
        for (key in json.members.keys) {
            if (key != "everyPrefix" && key != "steps") throw JsonException("steps.json: unknown key $key")
        }
        if (json.members["everyPrefix"] == JsonBool(true)) {
            if (json.members.containsKey("steps")) throw JsonException("steps.json: everyPrefix and steps together")
            val out = ArrayList<StreamInput>()
            for (end in 0..source.length) {
                if (end > 0 && end < source.length && Character.isHighSurrogate(source[end - 1])) continue
                out.add(StreamInput(source.substring(0, end), false))
            }
            out.add(StreamInput(source, true))
            return out
        }
        val steps = json.members["steps"] as? JsonArray ?: throw JsonException("steps.json: steps must be an array")
        return steps.items.map { item ->
            val step = item as? JsonObject ?: throw JsonException("steps.json: each step must be an object")
            for (key in step.members.keys) {
                if (key != "end" && key != "text" && key != "isFinal") throw JsonException("steps.json: unknown step key $key")
            }
            val end = step.members["end"]
            val text = step.members["text"]
            val isFinal = when (val f = step.members["isFinal"]) {
                null -> false
                is JsonBool -> f.value
                else -> throw JsonException("steps.json: isFinal must be a boolean")
            }
            val value = when {
                end != null && text != null -> throw JsonException("steps.json: end and text together")
                end != null -> {
                    val n = (end as? JsonNumber)?.token?.toIntOrNull() ?: throw JsonException("steps.json: end must be an integer")
                    if (n < 0 || n > source.length) throw JsonException("steps.json: end $n is outside source.mmd")
                    if (n > 0 && n < source.length && Character.isHighSurrogate(source[n - 1])) throw JsonException("steps.json: end $n splits a surrogate pair")
                    source.substring(0, n)
                }
                text != null -> (text as? JsonString)?.value ?: throw JsonException("steps.json: text must be a string")
                else -> source
            }
            StreamInput(value, isFinal)
        }
    }

    /** `stream.json`: one entry per step of `steps.json`, from one `StreamingSession(Merfolk(limits))`. */
    private fun streamJson(fixture: Fixture): JsonValue {
        val session = StreamingSession(Merfolk(fixture.limits))
        // Ids only grow: each render keeps every id the one before it had (a node may become the
        // cluster of a subgraph with its id, `flowchart-subgraph/stream-node-becomes-a-cluster`).
        var before = emptyList<String>()
        return JsonArray(
            readSteps(fixture).map { input ->
                when (val step = session.update(input.source, input.isFinal)) {
                    StreamStep.Unchanged -> JsonObject(mapOf("step" to JsonString("unchanged")))
                    is StreamStep.Render -> {
                        val model = step.request.model
                        val ids = if (model == null) emptyList() else FamilyConformance.of(model).elementIds(model)
                        val now = HashSet(ids)
                        for (id in before) {
                            val cluster = if (id.startsWith("node:")) "cluster:" + id.substring(5) else null
                            if (!now.contains(id) && (cluster == null || !now.contains(cluster))) throw IllegalStateException("the render of cut ${step.request.source.length} drops the id $id")
                        }
                        before = ids
                        streamRequestJson(step.request)
                    }
                }
            },
        )
    }

    private fun streamRequestJson(r: StreamRequest): JsonValue {
        val model = r.model
        val ids = ArrayList<JsonValue>()
        if (model != null) {
            for (id in FamilyConformance.of(model).elementIds(model)) ids.add(JsonString(id))
        }
        val direction = model?.direction
        return JsonObject(
            mapOf(
                "step" to JsonString("render"),
                "isFinal" to JsonBool(r.isComplete),
                "cut" to Json.integer(r.source.length),
                "statements" to Json.integer(r.parse.statements.size),
                "direction" to (if (direction == null) JsonNull else JsonString(direction.name)),
                "directionHeld" to JsonBool(r.directionHeld),
                "ids" to JsonArray(ids),
                "diagnostics" to shortDiagnosticsJson(r.diagnostics),
                "heldBack" to shortDiagnosticsJson(r.heldBack),
            ),
        )
    }

    /** Diagnostics as code and UTF-16 offsets only (`diagnostics.json` pins the rest). */
    private fun shortDiagnosticsJson(list: List<Diagnostic>): JsonValue = JsonArray(
        list.map { d ->
            JsonObject(mapOf("code" to JsonString(d.code.code), "start" to Json.integer(d.range.start), "end" to Json.integer(d.range.end)))
        },
    )

    /** The lenient model of `source.mmd`, measured with the test measurer and laid out in neo-lite. */
    fun plan(fixture: Fixture): PlannedLayout {
        val parsed = parseSource(fixture).lenient.model as? FlowchartModel
            ?: throw IllegalStateException("source.mmd has no flowchart model")
        val model = withStyles(parsed, fixture)
        val control = fixture.control()
        val outcome = Planner(Theme.NEO_LITE).run(model, fixture.measurer(control), control)
        return outcome.planned ?: throw IllegalStateException("layout failed: ${outcome.error}")
    }

    /**
     * [model] with the label spans of `styles.json`, if the fixture has one, in place of the parser's:
     * spans Markdown cannot write (monospace, or styles on right-to-left text) for the measurer and scene.
     */
    private fun withStyles(model: FlowchartModel, fixture: Fixture): FlowchartModel {
        val styles = readStyles(fixture) ?: return model
        val nodeSpans = styles.first
        val edgeSpans = styles.second
        val nodes = model.nodes.mapIndexed { i, n ->
            if (i >= nodeSpans.size) {
                n
            } else {
                FlowNode(
                    n.id, n.elementId, n.label, n.shape, n.range, n.parent, n.classes, n.styles, n.labelMarkdown, nodeSpans[i], n.click,
                    n.tooltip, n.asset,
                )
            }
        }
        val edges = model.edges.mapIndexed { i, e ->
            if (i >= edgeSpans.size) {
                e
            } else {
                FlowEdge(
                    e.elementId, e.from, e.to, e.stroke, e.head, e.length, e.label, e.range, e.mermaidId, e.startHead, e.userId,
                    e.animate, e.animation, e.classes, e.styles, e.interpolate, e.labelMarkdown, edgeSpans[i],
                )
            }
        }
        return FlowchartModel(
            model.direction, nodes, edges, model.clusters, model.classDefs, model.defaultEdgeStyles, model.defaultInterpolate,
            model.accTitle, model.accDescr, model.title, model.config,
        )
    }

    /** One case of `viewports.json`: what the view passes the planner. */
    class ViewportCase(val viewport: Viewport, val policy: LayoutPolicy, val prior: AdaptationDecision?)

    private val VIEWPORT_KEYS = setOf("width", "minTextSize", "streaming", "policy", "prior")

    /**
     * `viewports.json`: a non-empty array of `{"width": points or null, "minTextSize": 11,
     * "streaming": false, "policy": "adaptive" | "asAuthored", "prior": null | {"flipped": bool}}`,
     * only `width` required. A width is turned into its width class, as views do.
     */
    fun readViewports(fixture: Fixture): List<ViewportCase> {
        val json = Json.parse(File(fixture.dir, "viewports.json").readText(Charsets.UTF_8)) as? JsonArray
            ?: throw JsonException("viewports.json is not an array")
        if (json.items.isEmpty()) throw JsonException("viewports.json is empty")
        return json.items.map { item ->
            val obj = item as? JsonObject ?: throw JsonException("viewports.json: each case must be an object")
            for (key in obj.members.keys) {
                if (key !in VIEWPORT_KEYS) throw JsonException("viewports.json: unknown key $key")
            }
            val width = when (val w = obj.members["width"]) {
                JsonNull -> WidthClass.UNBOUNDED
                is JsonNumber -> WidthClass.of(w.token.toDouble())
                else -> throw JsonException("viewports.json: width must be a number or null")
            }
            val minTextSize = when (val m = obj.members["minTextSize"]) {
                null -> Viewport.DEFAULT_MIN_TEXT_SIZE
                is JsonNumber -> m.token.toDouble()
                else -> throw JsonException("viewports.json: minTextSize must be a number")
            }
            val streaming = when (val s = obj.members["streaming"]) {
                null -> false
                is JsonBool -> s.value
                else -> throw JsonException("viewports.json: streaming must be a boolean")
            }
            val policy = when (obj.members["policy"]) {
                null, JsonString("adaptive") -> LayoutPolicy.ADAPTIVE
                JsonString("asAuthored") -> LayoutPolicy.AS_AUTHORED
                JsonString("transcript") -> LayoutPolicy.TRANSCRIPT
                else -> throw JsonException("viewports.json: policy must be \"adaptive\" or \"asAuthored\"")
            }
            val prior = when (val p = obj.members["prior"]) {
                null, JsonNull -> null
                is JsonObject -> {
                    for (key in p.members.keys) {
                        if (key != "flipped") throw JsonException("viewports.json: unknown prior key $key")
                    }
                    val flipped = p.members["flipped"] as? JsonBool ?: throw JsonException("viewports.json: prior.flipped must be a boolean")
                    AdaptationDecision(flipped.value)
                }
                else -> throw JsonException("viewports.json: prior must be null or an object")
            }
            ViewportCase(Viewport(width, minTextSize, streaming), policy, prior)
        }
    }

    /**
     * `adapt.json`: for each case of `viewports.json`, in order, the planner's run on the lenient
     * model with the test measurer: the case as planned (its width class first), the adaptation
     * report, the layout (as in `layout.json`) and the scene's reading order. Another family's
     * model goes through `Merfolk(limits).scene` with the case, and its whole scene (as in
     * `scene.json`) stands in for the layout.
     */
    private fun adaptJson(fixture: Fixture): JsonValue {
        val lenient = parseSource(fixture).lenient.model ?: throw IllegalStateException("source.mmd has no model")
        if (lenient !is FlowchartModel) return familyAdaptJson(fixture, lenient)
        val model = withStyles(lenient, fixture)
        return JsonArray(
            readViewports(fixture).map { case ->
                val control = fixture.control()
                val outcome = Planner(Theme.NEO_LITE).run(model, fixture.measurer(control), control, viewport = case.viewport, policy = case.policy, prior = case.prior)
                val planned = outcome.planned ?: throw IllegalStateException("layout failed: ${outcome.error}")
                val scene = SceneBuilder.build(planned, Theme.NEO_LITE)
                JsonObject(
                    mapOf(
                        "widthClass" to JsonString(case.viewport.widthClass.name),
                        "minTextSize" to Json.decimal(case.viewport.minTextSize),
                        "streaming" to JsonBool(case.viewport.streaming),
                        "policy" to JsonString(policyName(case.policy)),
                        "prior" to decisionJson(case.prior),
                        "report" to reportJson(planned.report),
                        "layout" to SceneJson.layout(planned),
                        "reading" to JsonArray(scene.accessibilityOrder().map { JsonString(it.id) }),
                    ),
                )
            },
        )
    }

    /**
     * [adaptJson] for a model of another family: for each case, `Merfolk(limits).scene` with the
     * case's viewport, policy and prior and the test measurer: the case, the report, the whole scene
     * (as in `scene.json`, its sticky header too) and the reading order.
     */
    private fun familyAdaptJson(fixture: Fixture, model: DiagramModel): JsonValue = JsonArray(
        readViewports(fixture).map { case ->
            val result = Merfolk(fixture.limits).scene(
                model, TestTextMeasurer(), control = fixture.control(), viewport = case.viewport, policy = case.policy, prior = case.prior, now = fixture.now,
            )
            val scene = result.scene ?: throw IllegalStateException("no scene: ${result.diagnostics}")
            JsonObject(
                mapOf(
                    "widthClass" to JsonString(case.viewport.widthClass.name),
                    "minTextSize" to Json.decimal(case.viewport.minTextSize),
                    "streaming" to JsonBool(case.viewport.streaming),
                    "policy" to JsonString(policyName(case.policy)),
                    "prior" to decisionJson(case.prior),
                    "report" to reportJson(scene.report),
                    "scene" to SceneJson.scene(scene),
                    "reading" to JsonArray(scene.accessibilityOrder().map { JsonString(it.id) }),
                ),
            )
        },
    )

    private fun policyName(policy: LayoutPolicy): String = when (policy) {
        LayoutPolicy.ADAPTIVE -> "adaptive"
        LayoutPolicy.AS_AUTHORED -> "asAuthored"
        LayoutPolicy.TRANSCRIPT -> "transcript"
    }

    private fun decisionJson(d: AdaptationDecision?): JsonValue =
        if (d == null) JsonNull else JsonObject(mapOf("flipped" to JsonBool(d.flipped)))

    /** An [AdaptationReport], every field. */
    fun reportJson(r: AdaptationReport): JsonValue {
        val wrapWidth = r.wrapWidth
        val direction = r.direction
        return JsonObject(
            mapOf(
                "adaptations" to JsonArray(r.adaptations.map { JsonString(it) }),
                "measurerFallback" to JsonBool(r.measurerFallback),
                "direction" to (if (direction == null) JsonNull else JsonString(direction.name)),
                "wrapWidth" to (if (wrapWidth == null) JsonNull else Json.decimal(wrapWidth)),
                "wrappedLabels" to Json.integer(r.wrappedLabels),
                "fits" to JsonBool(r.fits),
                "fitTextSize" to Json.decimal(r.fitTextSize),
                "measureRounds" to Json.integer(r.measureRounds),
                "layouts" to Json.integer(r.layouts),
                "decision" to decisionJson(r.decision),
            ),
        )
    }

    /** `styles.json`, if the fixture has one: `{"nodes": [[span, ...], ...], "edges": [...]}`, by model index. */
    private fun readStyles(fixture: Fixture): Pair<List<List<TextSpan>>, List<List<TextSpan>>>? {
        val file = File(fixture.dir, "styles.json")
        if (!file.isFile) return null
        val json = Json.parse(file.readText(Charsets.UTF_8)) as? JsonObject ?: throw JsonException("styles.json is not an object")
        for (key in json.members.keys) {
            if (key != "nodes" && key != "edges") throw JsonException("styles.json: unknown key $key")
        }
        fun lists(key: String): List<List<TextSpan>> {
            val value = json.members[key] ?: return emptyList()
            val array = value as? JsonArray ?: throw JsonException("styles.json: $key must be an array")
            return array.items.map { readSpans(it, "styles.json $key") }
        }
        return Pair(lists("nodes"), lists("edges"))
    }

    /** A node's `asset`: the keys shape data set, in a fixed order; sizes as decimals. */
    fun assetJson(a: NodeAsset): JsonValue {
        val m = LinkedHashMap<String, JsonValue>()
        a.icon?.let { m["icon"] = JsonString(it) }
        a.image?.let { m["image"] = JsonString(it) }
        a.form?.let { m["form"] = JsonString(it) }
        a.pos?.let { m["pos"] = JsonString(it) }
        a.constraint?.let { m["constraint"] = JsonString(it) }
        a.width?.let { m["width"] = Json.decimalOrNull(it) }
        a.height?.let { m["height"] = Json.decimalOrNull(it) }
        return JsonObject(m)
    }

    fun rangeJson(r: SourceRange): JsonValue = JsonObject(
        mapOf(
            "start" to Json.integer(r.start),
            "end" to Json.integer(r.end),
            "startLine" to Json.integer(r.startLine),
            "startColumn" to Json.integer(r.startColumn),
            "endLine" to Json.integer(r.endLine),
            "endColumn" to Json.integer(r.endColumn),
        ),
    )

    fun diagnosticsJson(list: List<Diagnostic>): JsonValue = JsonArray(
        list.map { d ->
            val severity = when (d.severity) {
                Severity.ERROR -> "error"
                Severity.WARNING -> "warning"
                Severity.INFO -> "info"
            }
            JsonObject(
                mapOf(
                    "code" to JsonString(d.code.code),
                    "severity" to JsonString(severity),
                    "message" to JsonString(d.message),
                    "range" to rangeJson(d.range),
                ),
            )
        },
    )

    private fun headName(head: EdgeHead): String = when (head) {
        EdgeHead.ARROW -> "arrow"
        EdgeHead.NONE -> "none"
        EdgeHead.CROSS -> "cross"
        EdgeHead.CIRCLE -> "circle"
    }

    /**
     * `model.json`: the lenient model (or null) and the statements. A model with clusters also has
     * `clusters`, and a `parent` on every node; one without is written as before clusters existed.
     */
    fun parseJson(result: ParseResult): JsonValue {
        val model = result.model
        val modelJson: JsonValue = if (model == null) JsonNull else FamilyConformance.of(model).modelJson(model)
        val statements = JsonArray(
            result.statements.map { s ->
                val kind = when (s.kind) {
                    StatementKind.HEADER -> "header"
                    StatementKind.GRAPH -> "graph"
                    StatementKind.SUBGRAPH -> "subgraph"
                    StatementKind.END -> "end"
                    StatementKind.DIRECTION -> "direction"
                    StatementKind.STYLE -> "style"
                    StatementKind.CLICK -> "click"
                    StatementKind.ACCESSIBILITY -> "accessibility"
                    StatementKind.SKIPPED -> "skipped"
                    StatementKind.DECLARATION -> "declaration"
                    StatementKind.MESSAGE -> "message"
                    StatementKind.NOTE -> "note"
                    StatementKind.DIVIDER -> "divider"
                    StatementKind.ACTIVATION -> "activation"
                    StatementKind.TITLE -> "title"
                    StatementKind.SETTING -> "setting"
                }
                JsonObject(mapOf("kind" to JsonString(kind), "complete" to JsonBool(s.complete), "range" to rangeJson(s.range)))
            },
        )
        return JsonObject(mapOf("model" to modelJson, "statements" to statements))
    }

    /** The flowchart's `model` object in `model.json` (see conformance/README.md). */
    fun flowchartModelJson(model: FlowchartModel): JsonValue {
        val hasClusters = model.clusters.isNotEmpty()
        val members = LinkedHashMap<String, JsonValue>()
        members["type"] = JsonString("flowchart")
        members["direction"] = JsonString(model.direction.name)
        members["nodes"] = JsonArray(
            model.nodes.map { node ->
                val n = LinkedHashMap<String, JsonValue>()
                n["id"] = JsonString(node.id)
                n["elementId"] = JsonString(node.elementId)
                n["label"] = JsonString(node.label)
                n["shape"] = JsonString(node.shape.modelName)
                n["range"] = rangeJson(node.range)
                if (hasClusters) n["parent"] = node.parent?.let { JsonString(it) } ?: JsonNull
                styleJson(n, node.classes, node.styles, node.labelMarkdown, node.labelSpans, "label")
                val click = node.click
                if (click != null) {
                    val m = LinkedHashMap<String, JsonValue>()
                    click.link?.let { m["link"] = JsonString(it) }
                    click.target?.let { m["target"] = JsonString(it) }
                    click.callback?.let {
                        m["callback"] = JsonString(it)
                        m["callbackArgs"] = JsonArray(click.callbackArgs.map { a -> JsonString(a) })
                    }
                    n["click"] = JsonObject(m)
                }
                node.tooltip?.let { n["tooltip"] = JsonString(it) }
                val asset = node.asset
                if (asset != null) n["asset"] = assetJson(asset)
                JsonObject(n)
            },
        )
        members["edges"] = JsonArray(
            model.edges.map { edge ->
                val stroke = when (edge.stroke) {
                    EdgeStroke.SOLID -> "solid"
                    EdgeStroke.DOTTED -> "dotted"
                    EdgeStroke.THICK -> "thick"
                    EdgeStroke.INVISIBLE -> "invisible"
                }
                val label = edge.label
                val e = LinkedHashMap<String, JsonValue>()
                e["elementId"] = JsonString(edge.elementId)
                e["from"] = JsonString(edge.from)
                e["to"] = JsonString(edge.to)
                e["stroke"] = JsonString(stroke)
                e["head"] = JsonString(headName(edge.head))
                e["length"] = Json.integer(edge.length)
                e["label"] = if (label == null) JsonNull else JsonString(label)
                e["range"] = rangeJson(edge.range)
                e["mermaidId"] = JsonString(edge.mermaidId)
                // Written only when set, so edges without them read as before they existed.
                if (edge.startHead != EdgeHead.NONE) e["startHead"] = JsonString(headName(edge.startHead))
                edge.userId?.let { e["userId"] = JsonString(it) }
                if (edge.animate) e["animate"] = JsonBool(true)
                edge.animation?.let { e["animation"] = JsonString(it) }
                styleJson(e, edge.classes, edge.styles, edge.labelMarkdown, edge.labelSpans, "label")
                edge.interpolate?.let { e["interpolate"] = JsonString(it) }
                JsonObject(e)
            },
        )
        if (hasClusters) {
            members["clusters"] = JsonArray(
                model.clusters.map { c ->
                    val m = LinkedHashMap<String, JsonValue>()
                    m["id"] = JsonString(c.id)
                    m["elementId"] = JsonString(c.elementId)
                    m["title"] = JsonString(c.title)
                    m["parent"] = c.parent?.let { JsonString(it) } ?: JsonNull
                    m["direction"] = c.direction?.let { JsonString(it.name) } ?: JsonNull
                    m["children"] = JsonArray(c.children.map { JsonString(it) })
                    m["range"] = rangeJson(c.range)
                    styleJson(m, c.classes, c.styles, c.titleMarkdown, c.titleSpans, "title")
                    JsonObject(m)
                },
            )
        }
        if (model.classDefs.isNotEmpty()) {
            members["classDefs"] = JsonArray(
                model.classDefs.map { d ->
                    JsonObject(
                        mapOf(
                            "id" to JsonString(d.id),
                            "styles" to JsonArray(d.styles.map { JsonString(it) }),
                            "textStyles" to JsonArray(d.textStyles.map { JsonString(it) }),
                        ),
                    )
                },
            )
        }
        if (model.defaultEdgeStyles.isNotEmpty()) members["defaultEdgeStyles"] = JsonArray(model.defaultEdgeStyles.map { JsonString(it) })
        model.defaultInterpolate?.let { members["defaultInterpolate"] = JsonString(it) }
        model.accTitle?.let { members["accTitle"] = JsonString(it) }
        model.accDescr?.let { members["accDescr"] = JsonString(it) }
        model.title?.let { members["title"] = JsonString(it) }
        if (model.config != FlowConfig.DEFAULT) members["config"] = configJson(model.config)
        return JsonObject(members)
    }

    /**
     * The style keys of a node, edge or cluster, each only when set, so a model without styles is written
     * as before they existed: `classes`, `styles`, and the Markdown source and spans of its [label] (`label`
     * or `title`) as `labelMarkdown` and `labelSpans` (or `titleMarkdown`, `titleSpans`).
     */
    private fun styleJson(
        out: MutableMap<String, JsonValue>,
        classes: List<String>,
        styles: List<String>,
        markdown: String?,
        spans: List<TextSpan>,
        label: String,
    ) {
        if (classes.isNotEmpty()) out["classes"] = JsonArray(classes.map { JsonString(it) })
        if (styles.isNotEmpty()) out["styles"] = JsonArray(styles.map { JsonString(it) })
        if (markdown != null) out[label + "Markdown"] = JsonString(markdown)
        if (spans.isNotEmpty()) out[label + "Spans"] = JsonArray(spans.map { SceneJson.span(it) })
    }

    /** The model's `config`, each key only when it is not the default. */
    private fun configJson(config: FlowConfig): JsonValue {
        val m = LinkedHashMap<String, JsonValue>()
        if (config.themeVariables.isNotEmpty()) {
            m["themeVariables"] = JsonArray(
                config.themeVariables.map { v ->
                    JsonObject(mapOf("name" to JsonString(v.name), "value" to JsonString(v.value), "range" to rangeJson(v.range)))
                },
            )
        }
        config.curve?.let { m["curve"] = JsonString(it) }
        config.nodeSpacing?.let { m["nodeSpacing"] = Json.decimalOrNull(it) }
        config.rankSpacing?.let { m["rankSpacing"] = Json.decimalOrNull(it) }
        config.wrappingWidth?.let { m["wrappingWidth"] = Json.decimalOrNull(it) }
        if (!config.markdownAutoWrap) m["markdownAutoWrap"] = JsonBool(false)
        if (config.inheritDir) m["inheritDir"] = JsonBool(true)
        return JsonObject(m)
    }

    private fun readRequest(file: File): TextRequest {
        val json = Json.parse(file.readText(Charsets.UTF_8)) as? JsonObject ?: throw JsonException("request.json is not an object")
        for (key in json.members.keys) {
            if (key !in REQUEST_KEYS) throw JsonException("request.json: unknown key $key")
        }
        val text = (json.members["text"] as? JsonString)?.value ?: throw JsonException("request.json: text must be a string")
        val size = (json.members["size"] as? JsonNumber)?.token?.toDouble() ?: throw JsonException("request.json: size must be a number")
        val maxWidth = when (val value = json.members["maxWidth"]) {
            JsonNull -> Double.POSITIVE_INFINITY
            is JsonNumber -> value.token.toDouble()
            else -> throw JsonException("request.json: maxWidth must be a number or null")
        }
        val weight = optionalInt(json, "weight", 400, "request.json")
        val spans = readSpans(json.members["spans"], "request.json")
        val direction = when (val value = json.members["direction"]) {
            null, JsonString("auto") -> TextDirection.AUTO
            JsonString("ltr") -> TextDirection.LTR
            JsonString("rtl") -> TextDirection.RTL
            else -> throw JsonException("request.json: direction must be \"auto\", \"ltr\" or \"rtl\"")
        }
        val breaks = when (val value = json.members["breaks"]) {
            null -> false
            is JsonBool -> value.value
            else -> throw JsonException("request.json: breaks must be a boolean")
        }
        val breakWords = when (val value = json.members["breakWords"]) {
            null -> false
            is JsonBool -> value.value
            else -> throw JsonException("request.json: breakWords must be a boolean")
        }
        return TextRequest(text, size, maxWidth, weight, spans, direction, breaks, breakWords)
    }

    private val REQUEST_KEYS = setOf("text", "size", "maxWidth", "weight", "spans", "direction", "breaks", "breakWords")
    private val SPAN_KEYS = setOf("start", "end", "weight", "italic", "role")

    /** A list of spans, each `{"start", "end", "weight", "italic", "role"}`; the last three default to 400, false and "body". */
    fun readSpans(value: JsonValue?, where: String): List<TextSpan> {
        if (value == null) return emptyList()
        val array = value as? JsonArray ?: throw JsonException("$where: spans must be an array")
        return array.items.map { item ->
            val obj = item as? JsonObject ?: throw JsonException("$where: a span must be an object")
            for (key in obj.members.keys) {
                if (key !in SPAN_KEYS) throw JsonException("$where: unknown span key $key")
            }
            val start = (obj.members["start"] as? JsonNumber)?.token?.toIntOrNull() ?: throw JsonException("$where: span start must be an integer")
            val end = (obj.members["end"] as? JsonNumber)?.token?.toIntOrNull() ?: throw JsonException("$where: span end must be an integer")
            val weight = optionalInt(obj, "weight", 400, where)
            val italic = when (val v = obj.members["italic"]) {
                null -> false
                is JsonBool -> v.value
                else -> throw JsonException("$where: span italic must be a boolean")
            }
            val role = when (obj.members["role"]) {
                null, JsonString("body") -> FontRole.BODY
                JsonString("monospace") -> FontRole.MONOSPACE
                else -> throw JsonException("$where: span role must be \"body\" or \"monospace\"")
            }
            TextSpan(start, end, TextStyle(weight, italic, role))
        }
    }

    private fun optionalInt(obj: JsonObject, key: String, default: Int, where: String): Int {
        val v = obj.members[key] ?: return default
        return (v as? JsonNumber)?.token?.toIntOrNull() ?: throw JsonException("$where: $key must be an integer")
    }

    /**
     * A measurement. A line's `rtl` is written only when true, and `breaks` only when the request
     * asked for them, so files from before these existed stay as they were.
     */
    fun measurementJson(m: TextMeasurement): JsonValue {
        val members = LinkedHashMap<String, JsonValue>()
        members["width"] = Json.decimal(m.width)
        members["height"] = Json.decimal(m.height)
        members["overflowed"] = JsonBool(m.overflowed)
        members["lines"] = JsonArray(
            m.lines.map { line ->
                val l = LinkedHashMap<String, JsonValue>()
                l["start"] = Json.integer(line.start)
                l["end"] = Json.integer(line.end)
                l["width"] = Json.decimal(line.width)
                l["ascent"] = Json.decimal(line.ascent)
                l["descent"] = Json.decimal(line.descent)
                l["baseline"] = Json.decimal(line.baseline)
                if (line.rtl) l["rtl"] = JsonBool(true)
                if (line.hyphen) l["hyphen"] = JsonBool(true)
                JsonObject(l)
            },
        )
        val breaks = m.breaks
        if (breaks != null) {
            members["breaks"] = JsonArray(
                breaks.map { b ->
                    JsonObject(
                        mapOf(
                            "offset" to Json.integer(b.offset),
                            "widthBefore" to Json.decimal(b.widthBefore),
                            "trailingSpace" to Json.decimal(b.trailingSpace),
                            "forced" to JsonBool(b.forced),
                        ),
                    )
                },
            )
        }
        return JsonObject(members)
    }

    /**
     * Compares [expected] with [actual]. Integers (no `.` or exponent) must match exactly; decimals must
     * be in three-decimal form and within [tolerance] thousandths. Everything else is exact.
     */
    fun compare(expected: JsonValue, actual: JsonValue, path: String, tolerance: Long, problems: MutableList<String>, maxDiff: LongArray) {
        when (expected) {
            is JsonObject -> {
                if (actual !is JsonObject) return problems.addMismatch(path, expected, actual)
                for (key in expected.members.keys.sorted()) {
                    val actualValue = actual.members[key]
                    if (actualValue == null) problems.add("$path.$key: missing") else compare(expected.members.getValue(key), actualValue, "$path.$key", tolerance, problems, maxDiff)
                }
                for (key in actual.members.keys.sorted()) {
                    if (!expected.members.containsKey(key)) problems.add("$path.$key: unexpected")
                }
            }
            is JsonArray -> {
                if (actual !is JsonArray) return problems.addMismatch(path, expected, actual)
                if (expected.items.size != actual.items.size) {
                    problems.add("$path: expected ${expected.items.size} items, got ${actual.items.size}")
                    return
                }
                for (i in expected.items.indices) compare(expected.items[i], actual.items[i], "$path[$i]", tolerance, problems, maxDiff)
            }
            is JsonNumber -> {
                if (actual !is JsonNumber) return problems.addMismatch(path, expected, actual)
                val e = expected.token
                val a = actual.token
                if (isInteger(e) || isInteger(a)) {
                    if (e != a) problems.add("$path: expected $e, got $a")
                    return
                }
                val em = thousandths(e)
                val am = thousandths(a)
                if (em == null || am == null) {
                    problems.add("$path: decimals must have one to three decimal places, got expected $e, actual $a")
                    return
                }
                val diff = abs(em - am)
                if (diff > maxDiff[0]) maxDiff[0] = diff
                if (diff > tolerance) problems.add("$path: expected $e, got $a")
            }
            else -> if (expected != actual) problems.addMismatch(path, expected, actual)
        }
    }

    private fun MutableList<String>.addMismatch(path: String, expected: JsonValue, actual: JsonValue) {
        add("$path: expected ${Json.write(expected).removeSuffix("\n")}, got ${Json.write(actual).removeSuffix("\n")}")
    }

    private fun isInteger(token: String): Boolean = token.none { it == '.' || it == 'e' || it == 'E' }

    /** `-12.5` → -12500. Null unless the token is `-?digits.digits` with one to three decimals. */
    fun thousandths(token: String): Long? {
        var i = 0
        val negative = token.startsWith("-")
        if (negative) i++
        val dot = token.indexOf('.')
        if (dot < 0) return null
        val whole = token.substring(i, dot)
        val fraction = token.substring(dot + 1)
        if (whole.isEmpty() || whole.length > 15 || fraction.isEmpty() || fraction.length > 3) return null
        if (!whole.all { it in '0'..'9' } || !fraction.all { it in '0'..'9' }) return null
        val value = whole.toLong() * 1000L + fraction.padEnd(3, '0').toLong()
        return if (negative) -value else value
    }
}
