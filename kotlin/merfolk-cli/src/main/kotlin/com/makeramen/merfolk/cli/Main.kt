package com.makeramen.merfolk.cli

import java.io.File
import kotlin.system.exitProcess

// The `merfolk` command line's entry point: `java -jar merfolk-cli.jar check [--json] [--strict] [file ...]`.
// Port changes line by line to swift/CLI/main.swift.

fun main(args: Array<String>) {
    val input = CheckInput(
        stdin = { System.`in`.readBytes() },
        file = { path ->
            try {
                File(path).readBytes()
            } catch (e: Exception) {
                null
            }
        },
    )
    val result = Check.run(args.toList(), input)
    System.out.write(result.stdout.toByteArray(Charsets.UTF_8))
    System.out.flush()
    System.err.write(result.stderr.toByteArray(Charsets.UTF_8))
    System.err.flush()
    exitProcess(result.exit)
}
