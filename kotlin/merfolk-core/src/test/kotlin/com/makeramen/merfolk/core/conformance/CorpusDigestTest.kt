package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.LayoutPolicy
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.Planner
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.SceneBuilder
import com.makeramen.merfolk.core.TestTextMeasurer
import com.makeramen.merfolk.core.Theme
import com.makeramen.merfolk.core.Viewport
import com.makeramen.merfolk.core.WidthClass
import java.io.File
import java.util.stream.Collectors
import kotlin.test.Test
import kotlin.test.fail

/**
 * The scene digests of the harvested Mermaid corpora (conformance/README.md, "Scene digests"): for
 * every fixture of each `mermaid-<family>/`, the SHA-256 (first 16 hex digits) of the canonical
 * `scene.json` of its lenient model at a phone's width class (`w320`, which holds 358 points) and
 * unbounded, adaptive, with the test measurer, checked against `mermaid-<family>/scene-digests.json`.
 * Those fixtures otherwise check only the parse, so this is where their geometry is pinned in both
 * languages. With `-Dmerfolk.regenFixtures=true` (the regenerator) it rewrites the files instead.
 * `MERFOLK_FAMILIES=a,b` (or `-Dmerfolk.families`) checks only those families.
 *
 * Port changes line by line to swift/Tests/MerfolkCoreTests/DigestConformanceTests.swift.
 */
class CorpusDigestTest {
    @Test
    fun digests() {
        val conformanceDir = File(System.getProperty("merfolk.conformanceDir") ?: fail("merfolk.conformanceDir is not set; run the tests through Gradle"))
        val regen = System.getProperty("merfolk.regenFixtures") == "true"
        val families = CorpusDigest.selected(System.getProperty("merfolk.families") ?: System.getenv("MERFOLK_FAMILIES"))
        val results = families.parallelStream().map { family -> CorpusDigest.check(conformanceDir, family, regen) }.collect(Collectors.toList())
        var fixtures = 0
        val failures = ArrayList<String>()
        for (r in results) {
            fixtures += r.fixtures
            failures.addAll(r.problems)
        }
        println("scene digests (${Fixtures.LANGUAGE}): ${families.size} corpora, $fixtures fixtures, ${failures.size} problems" + if (regen) "; rewritten" else "")
        if (failures.isNotEmpty()) {
            val shown = failures.take(40)
            fail(
                "${failures.size} scene digest problem(s):\n" + shown.joinToString("\n") +
                    (if (failures.size > shown.size) "\n… and ${failures.size - shown.size} more" else "") +
                    "\nA scene changed. If it should have, run a regenerator (conformance/README.md) and review; to see both " +
                    "languages' scenes of one fixture: python3 tools/xfuzz/xfuzz.py replay conformance/fixtures/<name>",
            )
        }
    }
}

internal object CorpusDigest {
    /** The file in each `mermaid-<family>/` directory. */
    const val FILE = "scene-digests.json"

    /** The viewports, by the key they have in the file. */
    private val VIEWPORTS = listOf(
        "unbounded" to Viewport.UNBOUNDED,
        WidthClass.of(358.0).name to Viewport(WidthClass.of(358.0)),
    )

    /** The harvested corpora, or those of [families] (`flowchart,pie`), each `mermaid-<family>`. */
    fun selected(families: String?): List<String> {
        val wanted = families.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (wanted.isEmpty()) return MermaidOracle.FAMILIES
        val dirs = wanted.map { "mermaid-$it" }
        for (d in dirs) {
            if (d !in MermaidOracle.FAMILIES) fail("unknown family in MERFOLK_FAMILIES: ${d.removePrefix("mermaid-")}")
        }
        return dirs
    }

    class Result(val fixtures: Int, val problems: List<String>)

    /** Checks (or with [regen] rewrites) one corpus's digests. */
    fun check(conformanceDir: File, family: String, regen: Boolean): Result {
        val names = Fixtures.discover(conformanceDir).filter { it.startsWith("$family/") }
        val actual = LinkedHashMap<String, JsonValue>()
        for (name in names) {
            val digests = LinkedHashMap<String, JsonValue>()
            for ((key, value) in digests(conformanceDir, name)) digests[key] = if (value == null) JsonNull else JsonString(value)
            actual[name.removePrefix("$family/")] = JsonObject(digests)
        }
        val file = File(File(File(conformanceDir, "fixtures"), family), FILE)
        val written = Json.write(JsonObject(actual))
        if (regen) {
            file.writeText(written, Charsets.UTF_8)
            return Result(names.size, emptyList())
        }
        if (!file.isFile) return Result(names.size, listOf("$family/$FILE is missing; run a regenerator"))
        val expected = Json.parse(file.readText(Charsets.UTF_8)) as? JsonObject
            ?: return Result(names.size, listOf("$family/$FILE is not an object"))
        val problems = ArrayList<String>()
        for ((name, value) in actual) {
            val want = expected.members[name]
            if (want == null) {
                problems.add("$family/$name: no digest in $family/$FILE; run a regenerator")
                continue
            }
            val got = value as JsonObject
            for (key in (got.members.keys + (want as? JsonObject)?.members?.keys.orEmpty()).toSortedSet()) {
                val a = got.members[key]
                val e = (want as? JsonObject)?.members?.get(key)
                if (a != e) problems.add("$family/$name: $key scene digest ${text(a)}, expected ${text(e)}")
            }
        }
        for (name in expected.members.keys.sorted()) {
            if (name !in actual) problems.add("$family/$name: in $family/$FILE but not a fixture; run a regenerator")
        }
        if (problems.isEmpty() && written != file.readText(Charsets.UTF_8)) problems.add("$family/$FILE is not in canonical form; run a regenerator")
        return Result(names.size, problems)
    }

    private fun text(v: JsonValue?): String = when (v) {
        null -> "missing"
        JsonNull -> "none"
        is JsonString -> v.value
        else -> Json.write(v).trim()
    }

    /** For each viewport, the digest of the fixture's scene there, or null when there is none. */
    fun digests(conformanceDir: File, name: String): List<Pair<String, String?>> {
        val fixture = Fixtures.load(conformanceDir, name)
        val model = Fixtures.parseSource(fixture).lenient.model
        return VIEWPORTS.map { (key, viewport) ->
            val scene: Scene? = when (model) {
                null -> null
                is FlowchartModel -> Planner(Theme.NEO_LITE).run(model, TestTextMeasurer(), viewport = viewport, policy = LayoutPolicy.ADAPTIVE)
                    .planned?.let { SceneBuilder.build(it, Theme.NEO_LITE) }
                else -> Merfolk(fixture.limits).scene(model, TestTextMeasurer(), viewport = viewport, policy = LayoutPolicy.ADAPTIVE, now = fixture.now).scene
            }
            key to scene?.let {
                try {
                    DifferentialDump.digest(Json.write(SceneJson.scene(it)))
                } catch (e: JsonException) {
                    "unwritable"
                }
            }
        }
    }
}
