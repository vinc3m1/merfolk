package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.scenejson.SceneJsonException
import com.makeramen.merfolk.core.scenejson.SceneJsonReader
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

// The scene.json reader the golden-image tests draw from (src/testFixtures; docs/testing.md, "Golden
// images") is the writer's exact inverse: every scene.json in the corpus and in the renderer's own set
// (conformance/render/) reads into a Scene that writes back to the same bytes. Same cases as
// swift/Tests/MerfolkCoreTests/Conformance/SceneJsonReaderTests.swift.
class SceneJsonReaderTest {
    private val conformanceDir = File(System.getProperty("merfolk.conformanceDir") ?: error("merfolk.conformanceDir is not set"))

    @Test
    fun everySceneJsonReadsBackToTheSameBytes() {
        val files = sceneFiles()
        assertTrue(files.size > 100, "expected the corpus's scene.json files, found ${files.size}")
        val failures = ArrayList<String>()
        for (file in files) {
            val text = file.readText()
            val written = try {
                Json.write(SceneJson.scene(SceneJsonReader.read(text)))
            } catch (e: SceneJsonException) {
                failures.add("${file.relativeTo(conformanceDir)}: ${e.message}")
                continue
            }
            if (written != text) failures.add("${file.relativeTo(conformanceDir)}: ${firstDifference(text, written)}")
        }
        println("scene.json reader (kotlin): ${files.size} files, ${failures.size} failed")
        assertTrue(failures.isEmpty(), failures.take(20).joinToString("\n"))
    }

    @Test
    fun malformedScenesSayWhere() {
        val e = assertFailsWith<SceneJsonException> {
            SceneJsonReader.read(
                """{"width": 1.000, "height": 1.000, "palettes": {"light": {}, "dark": {}}, "elements": [],""" +
                    """ "report": {"adaptations": [], "measurerFallback": false}, "ops": [{"op": "blob"}]}""",
            )
        }
        assertEquals(".ops[0].op: unknown op \"blob\"", e.message)
        assertFailsWith<SceneJsonException> { SceneJsonReader.read("{\"width\": 1.000") }
    }

    private fun sceneFiles(): List<File> =
        listOf(File(conformanceDir, "fixtures"), File(conformanceDir, "render"))
            .filter { it.isDirectory }
            .flatMap { root -> root.walkTopDown().filter { it.isFile && it.name == "scene.json" }.toList() }
            .sortedBy { it.path }

    private fun firstDifference(expected: String, actual: String): String {
        var i = 0
        while (i < expected.length && i < actual.length && expected[i] == actual[i]) i++
        val line = expected.substring(0, i).count { it == '\n' } + 1
        return "first difference on line $line: expected \"${expected.lineAt(i)}\", wrote \"${actual.lineAt(i)}\""
    }

    private fun String.lineAt(i: Int): String {
        val start = lastIndexOf('\n', (i - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
        val end = indexOf('\n', i).let { if (it < 0) length else it }
        return substring(start.coerceAtMost(end), end).trim()
    }
}
