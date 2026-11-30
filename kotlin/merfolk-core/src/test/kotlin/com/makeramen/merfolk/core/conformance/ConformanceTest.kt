package com.makeramen.merfolk.core.conformance

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Runs every fixture in the shared corpus (`../conformance`, passed in by Gradle) and honours `pendingIn`.
 * With `-Dmerfolk.regenFixtures=true` (`./gradlew :merfolk-core:regenFixtures`) it rewrites the expected
 * files of every fixture not pending in Kotlin instead of comparing them. `MERFOLK_FAMILIES=pie,gantt` (Gradle
 * passes it in as `merfolk.families`) runs only those families' fixtures and the shared ones (Fixtures.select).
 * With `-Dmerfolk.conformanceOnly=pie-,mermaid-pie/` (`-Pconformance.only=...` on the Gradle command line) it
 * runs only the fixtures whose names start with one of the prefixes, separated by commas or semicolons:
 * one family's fixtures for mutation testing (docs/testing.md), or a quicker loop while working on one.
 * The two filters combine; the pendingIn rule holds for every fixture that runs.
 *
 * Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/ConformanceTests.swift.
 */
class ConformanceTest {
    @Test
    fun corpus() {
        val conformanceDir = File(System.getProperty("merfolk.conformanceDir") ?: fail("merfolk.conformanceDir is not set; run the tests through Gradle"))
        val regen = System.getProperty("merfolk.regenFixtures") == "true"
        val families = Fixtures.selectedFamilies(System.getProperty("merfolk.families"))
        val only = System.getProperty("merfolk.conformanceOnly")?.split(',', ';')?.filter { it.isNotEmpty() }.orEmpty()
        val names = Fixtures.select(Fixtures.discover(conformanceDir), families).filter { name -> only.isEmpty() || only.any { name.startsWith(it) } }
        assertTrue(names.isNotEmpty(), "no fixtures found under $conformanceDir/fixtures" + if (only.isEmpty()) "" else " starting with $only")

        val maxDiff = LongArray(1)
        val failures = ArrayList<String>()
        var passed = 0
        var pendingCount = 0
        var regenerated = 0
        val oracleCategories = LinkedHashMap<String, ArrayList<String>>()
        for (family in MermaidOracle.FAMILIES) oracleCategories[family] = ArrayList()
        val oracleReport = StringBuilder()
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
                if (regen && !pending && stage == ValidateStage.STAGE) {
                    regenerated += ValidateStage.write(fixture)
                    continue
                }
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
            var marked = pending
            var stale: String? = null
            // The oracle tables and the managed markers are the harvested corpora's (mermaid-<family>/); a
            // mermaidDb fixture elsewhere just has to agree (its stage problems are above).
            val oracleFamily = MermaidOracle.familyOf(name)
            if (MermaidOracle.STAGE in fixture.stages && oracleFamily != null) {
                val check = try {
                    MermaidOracle.evaluate(fixture)
                } catch (e: Exception) {
                    MermaidOracle.Check("bug-internal-error", emptyList(), e.toString())
                }
                val category = check.category
                oracleCategories[oracleFamily]?.add(category)
                oracleReport.append(name).append('\t').append(category).append('\t').append(check.detail.replace('\n', ' ')).append('\n')
                // Regenerating keeps this family's pendingIn markers in step with what fails.
                if (regen) {
                    if (MermaidOracle.updateMarkers(fixture, problems.isNotEmpty(), category)) regenerated++
                    marked = problems.isNotEmpty()
                } else if (problems.isNotEmpty()) {
                    // A pending fixture's recorded reason must still be its category.
                    stale = MermaidOracle.staleReason(fixture, category)
                }
            }
            if (stale != null) {
                failures.add("$name: $stale")
                continue
            }
            when (Fixtures.outcome(problems.isEmpty(), marked)) {
                Fixtures.Outcome.PASSED -> passed++
                Fixtures.Outcome.PENDING -> pendingCount++
                Fixtures.Outcome.FAILED -> failures.add("$name:\n    " + problems.joinToString("\n    "))
                Fixtures.Outcome.PENDING_BUT_PASSED ->
                    failures.add("$name: passes in ${Fixtures.LANGUAGE} but is marked pendingIn ${Fixtures.LANGUAGE}; remove the marker")
            }
        }

        println(
            "conformance (${Fixtures.LANGUAGE}${Fixtures.scopeLabel(families)}): " +
                "${names.size} fixtures, $passed passed, $pendingCount pending, " +
                "${failures.size} failed; largest decimal difference ${Json.formatDecimal(maxDiff[0].toDouble() / 1000.0)}" +
                if (regen) "; regenerated $regenerated files" else "",
        )
        for ((family, categories) in oracleCategories) {
            if (categories.isNotEmpty()) println(MermaidOracle.summary(categories, family))
        }
        // MERFOLK_ORACLE_REPORT=<file>: one line per mermaidDb fixture, `name<TAB>category<TAB>detail`.
        System.getenv("MERFOLK_ORACLE_REPORT")?.let { File(it).writeText(oracleReport.toString(), Charsets.UTF_8) }
        if (failures.isNotEmpty()) fail("${failures.size} conformance fixture(s) failed:\n" + failures.joinToString("\n"))
    }
}
