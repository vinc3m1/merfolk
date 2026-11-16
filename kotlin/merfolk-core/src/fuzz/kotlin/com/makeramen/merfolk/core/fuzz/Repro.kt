package com.makeramen.merfolk.core.fuzz

import java.io.File
import kotlin.system.exitProcess

// Runs Mermaid sources through the fuzz checks without Jazzer's instrumentation, and times them:
// ./gradlew :merfolk-core:fuzzRepro -Pfuzz.input=FILE (a source.mmd, or a raw-target finding).
// For a structured-target finding, get its source first with
// ./gradlew :merfolk-core:fuzz -Pfuzz.target=structured -Pfuzz.input=FINDING -Pfuzz.sourceOut=FILE.

internal object Repro {
    @JvmStatic
    fun main(args: Array<String>) {
        if (args.isEmpty()) {
            System.err.println("usage: Repro FILE...")
            exitProcess(2)
        }
        var failed = false
        for (path in args) {
            val source = File(path).readText(Charsets.UTF_8)
            println("$path (${source.length} UTF-16 units): ${PipelineCheck.escape(source.take(300))}${if (source.length > 300) "..." else ""}")
            for (round in 1..3) {
                val start = System.nanoTime()
                try {
                    PipelineCheck.check(source)
                    println("  round $round: ok in ${(System.nanoTime() - start) / 1_000_000} ms")
                } catch (e: FuzzFinding) {
                    println("  round $round: FINDING after ${(System.nanoTime() - start) / 1_000_000} ms\n${e.message}")
                    failed = true
                }
            }
        }
        exitProcess(if (failed) 1 else 0)
    }
}
