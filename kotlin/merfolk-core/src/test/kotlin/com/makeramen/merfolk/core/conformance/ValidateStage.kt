package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.Merfolk
import java.io.File

// The `validate` stage (conformance/README.md): `Merfolk(limits).validate(source.mmd)` as its exact JSON
// form, `validate.json` (`toJson()` and a line break), and its exact text form, `validate.txt`
// (`toPromptText()`), compared character for character, so both languages write the same bytes. Port
// changes line by line to swift/Tests/MerfolkCoreTests/Conformance/ValidateStage.swift.

internal object ValidateStage {
    const val STAGE = "validate"

    /** Each expected file of the stage, with what `validate` gives for the fixture's source. */
    fun outputs(fixture: Fixtures.Fixture): List<Pair<String, String>> {
        val source = File(fixture.dir, "source.mmd").readText(Charsets.UTF_8)
        val v = Merfolk(fixture.limits).validate(source)
        return listOf("validate.json" to v.toJson() + "\n", "validate.txt" to v.toPromptText())
    }

    /** What differs from the expected files. */
    fun check(fixture: Fixtures.Fixture): List<String> {
        val problems = ArrayList<String>()
        for ((name, actual) in outputs(fixture)) {
            val file = File(fixture.dir, name)
            if (!file.isFile) {
                problems.add("missing $name")
                continue
            }
            val expected = file.readText(Charsets.UTF_8)
            if (expected != actual) problems.add("$name differs: ${firstDifference(expected, actual)}")
        }
        return problems
    }

    /** Rewrites the expected files; how many were written. */
    fun write(fixture: Fixtures.Fixture): Int {
        var written = 0
        for ((name, actual) in outputs(fixture)) {
            File(fixture.dir, name).writeText(actual, Charsets.UTF_8)
            written++
        }
        return written
    }

    /** The first line that differs, expected then actual. */
    private fun firstDifference(expected: String, actual: String): String {
        val a = expected.split('\n')
        val b = actual.split('\n')
        var i = 0
        while (i < a.size && i < b.size && a[i] == b[i]) i++
        return "line ${i + 1}: expected ${a.getOrNull(i) ?: "(end)"}, got ${b.getOrNull(i) ?: "(end)"}"
    }
}
