package com.makeramen.merfolk.cli

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Runs every case in conformance/cli/ (its README): the arguments in `args`, `stdin.mmd` as standard
 * input, the files named relative to conformance/cli/, and compares the output with `stdout.txt`,
 * `stderr.txt` and `exit`. The Swift command line runs the same cases, so the two print the same
 * bytes. With `-Pmerfolk.regenCli` (the system property `merfolk.regenCli`) it rewrites the expected
 * files instead. Port changes line by line to swift/Tests/MerfolkCLITests/CheckTests.swift.
 */
class CheckTest {
    @Test
    fun cases() {
        val dir = File(System.getProperty("merfolk.cliDir") ?: fail("merfolk.cliDir is not set; run the tests through Gradle"))
        val regen = System.getProperty("merfolk.regenCli") == "true"
        val cases = File(dir, "cases").listFiles()?.filter { File(it, "args").isFile }?.sortedBy { it.name }.orEmpty()
        assertTrue(cases.isNotEmpty(), "no cases in $dir/cases")
        val failures = ArrayList<String>()
        for (case in cases) {
            val args = File(case, "args").readText(Charsets.UTF_8).split('\n').filter { it.isNotEmpty() }
            val stdin = File(case, "stdin.mmd")
            val input = CheckInput(
                stdin = { if (stdin.isFile) stdin.readBytes() else ByteArray(0) },
                file = { path ->
                    val f = File(dir, path)
                    if (f.isFile) f.readBytes() else null
                },
            )
            val result = Check.run(args, input)
            val actual = listOf("stdout.txt" to result.stdout, "stderr.txt" to result.stderr, "exit" to "${result.exit}\n")
            for ((name, text) in actual) {
                val file = File(case, name)
                if (regen) {
                    file.writeText(text, Charsets.UTF_8)
                } else if (!file.isFile || file.readText(Charsets.UTF_8) != text) {
                    failures.add("${case.name}/$name differs:\n$text")
                }
            }
        }
        println("cli (kotlin): ${cases.size} cases, ${failures.size} failed" + if (regen) "; regenerated" else "")
        if (failures.isNotEmpty()) fail(failures.joinToString("\n"))
    }

    @Test
    fun usage() {
        val none = CheckInput({ ByteArray(0) }, { null })
        assertEquals(Check.USAGE_ERROR, Check.run(emptyList(), none).exit)
        assertEquals(0, Check.run(listOf("--help"), none).exit)
        assertEquals(Check.USAGE_ERROR, Check.run(listOf("lint"), none).exit)
        // An empty standard input is a source like any other: it fails.
        assertEquals(Check.FAILS, Check.run(listOf("check"), none).exit)
    }
}
