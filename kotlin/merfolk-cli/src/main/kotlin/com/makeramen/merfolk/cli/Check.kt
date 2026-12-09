package com.makeramen.merfolk.cli

import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.Verdict
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

// `merfolk check`: Merfolk.validate from a shell, for a server gate, a CI step or an MCP tool
// (docs/design/2026-11-29-validation.md, "The command line"). Both command lines print the same bytes
// for the same input, which conformance/cli/ checks. Port changes line by line to swift/CLI/Check.swift.

/** What `merfolk check` reads, so the tests can run it without a process. */
class CheckInput(
    /** Standard input, read to its end. */
    val stdin: () -> ByteArray,
    /** The bytes of the file at a path as given, or null when it cannot be read. */
    val file: (String) -> ByteArray?,
)

/** What one run printed, and its exit status. */
class CheckOutput(val exit: Int, val stdout: String, val stderr: String)

object Check {
    /** Every input draws. */
    const val DRAWS = 0

    /** Some input draws with warnings. */
    const val DRAWS_WITH_WARNINGS = 1

    /** Some input fails (or, with `--strict`, Mermaid rejects it or merfolk cannot tell). */
    const val FAILS = 2

    /** A usage error (sysexits' `EX_USAGE`). */
    const val USAGE_ERROR = 64

    /** An input that cannot be read or is not UTF-8 text (sysexits' `EX_NOINPUT`): no verdict on a diagram. */
    const val NO_INPUT = 66

    val USAGE: String =
        "usage: merfolk check [--json] [--strict] [file ...]\n" +
            "\n" +
            "Checks Mermaid diagrams the way merfolk draws them on a phone. Reads each file, or\n" +
            "standard input when there is none or the file is '-', as UTF-8 text.\n" +
            "\n" +
            "  --json     one line of JSON per input: the file, the verdict and the diagnostics\n" +
            "             in the Language Server Protocol's shape\n" +
            "  --strict   also fail a source Mermaid " + Merfolk.MERMAID_VERSION + " rejects, or one merfolk cannot\n" +
            "             check against it\n" +
            "  --help     this text\n" +
            "\n" +
            "Exit status, the worst over the inputs: 0 every input draws; 1 some input draws\n" +
            "with warnings; 2 some input fails (with --strict, also when Mermaid rejects it or\n" +
            "merfolk cannot tell); 64 a usage error; 66 an input that cannot be read or is not\n" +
            "UTF-8 text.\n"

    /** Runs `merfolk` with [args] (the first is the command, `check`). */
    fun run(args: List<String>, input: CheckInput): CheckOutput {
        if (args.isEmpty()) return usageError("no command given")
        val command = args[0]
        if (command == "--help" || command == "-h" || command == "help") return CheckOutput(0, USAGE, "")
        if (command != "check") return usageError("unknown command '$command'")
        var json = false
        var strict = false
        var options = true
        val files = ArrayList<String>()
        for (i in 1 until args.size) {
            val a = args[i]
            when {
                options && a == "--" -> options = false
                options && (a == "--help" || a == "-h") -> return CheckOutput(0, USAGE, "")
                options && a == "--json" -> json = true
                options && a == "--strict" -> strict = true
                options && a.length > 1 && a[0] == '-' -> return usageError("unknown option '$a'")
                else -> files.add(a)
            }
        }
        if (files.isEmpty()) files.add("-")
        val out = StringBuilder()
        val err = StringBuilder()
        val merfolk = Merfolk()
        var exit = DRAWS
        var first = true
        for (f in files) {
            val name = if (f == "-") "<stdin>" else f
            val bytes = if (f == "-") input.stdin() else input.file(f)
            val text = if (bytes == null) null else utf8(bytes)
            if (text == null) {
                err.append("merfolk: ").append(name).append(if (bytes == null) ": cannot be read\n" else ": is not UTF-8 text\n")
                if (NO_INPUT > exit) exit = NO_INPUT
                continue
            }
            val v = merfolk.validate(text)
            var status = when (v.verdict) {
                Verdict.DRAWS -> DRAWS
                Verdict.DRAWS_WITH_WARNINGS -> DRAWS_WITH_WARNINGS
                Verdict.FAILS -> FAILS
            }
            if (strict && !v.mermaidAccepts) status = FAILS
            if (status > exit) exit = status
            if (json) {
                // The validation's JSON with the file as its first key.
                val body = v.toJson()
                out.append("{\"file\":")
                quote(name, out)
                out.append(',').append(body, 1, body.length).append('\n')
            } else {
                if (!first) out.append('\n')
                out.append(name).append(": ").append(v.toPromptText())
            }
            first = false
        }
        return CheckOutput(exit, out.toString(), err.toString())
    }

    private fun usageError(problem: String): CheckOutput = CheckOutput(USAGE_ERROR, "", "merfolk: $problem\n\n$USAGE")

    /** [bytes] as UTF-8 text (a byte order mark kept as U+FEFF), or null when they are not UTF-8. */
    private fun utf8(bytes: ByteArray): String? {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            null
        }
    }

    private const val HEX = "0123456789abcdef"

    /** [s] as a JSON string, with the core's rules (ValidationForms.quote). */
    private fun quote(s: String, out: StringBuilder) {
        out.append('"')
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\b' -> out.append("\\b")
                c == '\u000C' -> out.append("\\f")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c.code < 0x20 || c == ' ' || c == ' ' -> {
                    out.append("\\u")
                    val n = c.code
                    out.append(HEX[(n shr 12) and 15]).append(HEX[(n shr 8) and 15]).append(HEX[(n shr 4) and 15]).append(HEX[n and 15])
                }
                Character.isHighSurrogate(c) && i + 1 < s.length && Character.isLowSurrogate(s[i + 1]) -> {
                    out.append(c).append(s[i + 1])
                    i++
                }
                Character.isSurrogate(c) -> out.append('�')
                else -> out.append(c)
            }
            i++
        }
        out.append('"')
    }
}
