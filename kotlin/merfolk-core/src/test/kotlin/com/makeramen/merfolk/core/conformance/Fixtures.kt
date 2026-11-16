package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.TestTextMeasurer
import com.makeramen.merfolk.core.TextMeasurement
import com.makeramen.merfolk.core.TextRequest
import java.io.File
import kotlin.math.abs

// Loads, runs and compares conformance fixtures, following conformance/README.md.
// Port changes line by line to swift/Tests/MerfolkCoreTests/Fixtures.swift.

internal object Fixtures {
    /** This implementation's name in `pendingIn`. */
    const val LANGUAGE = "kotlin"
    val LANGUAGES = listOf("kotlin", "swift")

    /** Geometry tolerance in thousandths: two steps of the three-decimal rounding. */
    const val GEOMETRY_TOLERANCE = 2L

    /** Tolerance per stage file, in thousandths. Stages not listed here are not supported yet. */
    private val STAGE_TOLERANCE = mapOf("measure" to GEOMETRY_TOLERANCE)

    class Fixture(val name: String, val dir: File, val stages: List<String>, val pendingIn: List<String>)

    enum class Outcome { PASSED, FAILED, PENDING, PENDING_BUT_PASSED }

    /** The pendingIn rule: a pending fixture must fail; one that passes fails the build. */
    fun outcome(passed: Boolean, pending: Boolean): Outcome = when {
        pending && passed -> Outcome.PENDING_BUT_PASSED
        pending -> Outcome.PENDING
        passed -> Outcome.PASSED
        else -> Outcome.FAILED
    }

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
        return Fixture(name, dir, stages, pendingIn)
    }

    private fun stringList(value: JsonValue?, key: String): List<String> {
        val array = value as? JsonArray ?: throw JsonException("$key must be an array of strings")
        return array.items.map { (it as? JsonString)?.value ?: throw JsonException("$key must be an array of strings") }
    }

    /** What one stage produced (null if it could not run), and the problems found; none means it matched. */
    class StageResult(val actual: JsonValue?, val problems: List<String>)

    /** Runs [stage] and compares it with `<stage>.json`. `maxDiff[0]` keeps the largest decimal difference seen. */
    fun runStage(fixture: Fixture, stage: String, maxDiff: LongArray): StageResult {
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

    private fun produce(fixture: Fixture, stage: String): JsonValue = when (stage) {
        "measure" -> measurementJson(TestTextMeasurer().measure(readRequest(File(fixture.dir, "request.json"))))
        else -> throw IllegalStateException("unsupported stage $stage")
    }

    private fun readRequest(file: File): TextRequest {
        val json = Json.parse(file.readText(Charsets.UTF_8)) as? JsonObject ?: throw JsonException("request.json is not an object")
        val text = (json.members["text"] as? JsonString)?.value ?: throw JsonException("request.json: text must be a string")
        val size = (json.members["size"] as? JsonNumber)?.token?.toDouble() ?: throw JsonException("request.json: size must be a number")
        val maxWidth = when (val value = json.members["maxWidth"]) {
            JsonNull -> Double.POSITIVE_INFINITY
            is JsonNumber -> value.token.toDouble()
            else -> throw JsonException("request.json: maxWidth must be a number or null")
        }
        return TextRequest(text, size, maxWidth)
    }

    fun measurementJson(m: TextMeasurement): JsonValue = JsonObject(
        mapOf(
            "width" to Json.decimal(m.width),
            "height" to Json.decimal(m.height),
            "overflowed" to JsonBool(m.overflowed),
            "lines" to JsonArray(
                m.lines.map { line ->
                    JsonObject(
                        mapOf(
                            "start" to Json.integer(line.start),
                            "end" to Json.integer(line.end),
                            "width" to Json.decimal(line.width),
                            "ascent" to Json.decimal(line.ascent),
                            "descent" to Json.decimal(line.descent),
                            "baseline" to Json.decimal(line.baseline),
                        ),
                    )
                },
            ),
        ),
    )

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
