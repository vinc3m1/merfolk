package com.makeramen.merfolk.core.conformance

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Runs every fixture in the shared corpus (`../conformance`, passed in by Gradle) and honours `pendingIn`.
 * With `-Dmerfolk.regenFixtures=true` (`./gradlew :merfolk-core:regenFixtures`) it rewrites the expected
 * files of every fixture not pending in Kotlin instead of comparing them.
 *
 * Port changes line by line to swift/Tests/MerfolkCoreTests/ConformanceTests.swift.
 */
class ConformanceTest {
    @Test
    fun corpus() {
        val conformanceDir = File(System.getProperty("merfolk.conformanceDir") ?: fail("merfolk.conformanceDir is not set; run the tests through Gradle"))
        val regen = System.getProperty("merfolk.regenFixtures") == "true"
        val names = Fixtures.discover(conformanceDir)
        assertTrue(names.isNotEmpty(), "no fixtures found under $conformanceDir/fixtures")

        val maxDiff = LongArray(1)
        val failures = ArrayList<String>()
        var passed = 0
        var pendingCount = 0
        var regenerated = 0
        for (name in names) {
            val fixture = try {
                Fixtures.load(conformanceDir, name)
            } catch (e: Exception) {
                failures.add("$name: fixture.json: ${e.message}")
                continue
            }
            val pending = Fixtures.LANGUAGE in fixture.pendingIn
            val problems = ArrayList<String>()
            for (stage in fixture.stages) {
                val result = Fixtures.runStage(fixture, stage, maxDiff)
                val actual = result.actual
                if (regen && !pending && actual != null) {
                    File(fixture.dir, "$stage.json").writeText(Json.write(actual), Charsets.UTF_8)
                    regenerated++
                    continue
                }
                for (problem in result.problems) problems.add("$stage: $problem")
            }
            problems.addAll(Fixtures.oracleProblems(fixture))
            when (Fixtures.outcome(problems.isEmpty(), pending)) {
                Fixtures.Outcome.PASSED -> passed++
                Fixtures.Outcome.PENDING -> pendingCount++
                Fixtures.Outcome.FAILED -> failures.add("$name:\n    " + problems.joinToString("\n    "))
                Fixtures.Outcome.PENDING_BUT_PASSED ->
                    failures.add("$name: passes in ${Fixtures.LANGUAGE} but is marked pendingIn ${Fixtures.LANGUAGE}; remove the marker")
            }
        }

        println(
            "conformance (${Fixtures.LANGUAGE}): ${names.size} fixtures, $passed passed, $pendingCount pending, " +
                "${failures.size} failed; largest decimal difference ${Json.formatDecimal(maxDiff[0].toDouble() / 1000.0)}" +
                if (regen) "; regenerated $regenerated files" else "",
        )
        if (failures.isNotEmpty()) fail("${failures.size} conformance fixture(s) failed:\n" + failures.joinToString("\n"))
    }
}
