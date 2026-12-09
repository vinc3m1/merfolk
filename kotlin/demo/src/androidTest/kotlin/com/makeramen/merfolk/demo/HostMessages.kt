package com.makeramen.merfolk.demo

import android.util.Log
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidOptions
import org.junit.Assert.fail
import java.util.UUID

/**
 * A chat-like list of thirty messages, each with a diagram, for the tests that host one view kind in
 * the other's list (MermaidView in a LazyColumn, Mermaid() in a RecyclerView): small diagrams, wide
 * flowcharts that pan sideways at the readable fit, diagrams taller than the screen, broken ones and
 * one that streams in. Each diagram has a node labelled `Msg <n>`, so a row showing another
 * message's diagram is seen from its elements alone. Sources are new to the caches on every run.
 */
data class HostMessage(val id: String, val kind: Kind, val text: String, val done: Boolean = true) {
    enum class Kind { SMALL, WIDE, TALL, BROKEN, STREAM }

    val number: Int get() = id.removePrefix("m").toInt()
}

object HostMessages {
    /** As authored, so a wide flowchart stays wide and pans (the adaptive default would turn it to run down). */
    val OPTIONS = MermaidOptions(MermaidAdaptation.AS_AUTHORED)

    private val plan: List<Pair<HostMessage.Kind, Int>> = run {
        val s = HostMessage.Kind.SMALL
        val w = HostMessage.Kind.WIDE
        val t = HostMessage.Kind.TALL
        val b = HostMessage.Kind.BROKEN
        val st = HostMessage.Kind.STREAM
        listOf(
            s to 2, w to 0, s to 4, t to 14, st to 0, s to 3, b to 0, t to 12, s to 2, w to 0,
            s to 5, t to 16, s to 3, b to 0, s to 2, t to 10, w to 0, s to 4, s to 2, t to 14,
            s to 3, s to 6, w to 0, t to 12, s to 2, b to 0, s to 4, t to 15, s to 3, s to 2,
        )
    }

    fun create(salt: String = UUID.randomUUID().toString()): List<HostMessage> = plan.mapIndexed { i, (kind, size) ->
        val n = i + 1
        HostMessage("m$n", kind, source(n, kind, size, salt))
    }

    private fun source(n: Int, kind: HostMessage.Kind, size: Int, salt: String): String = when (kind) {
        HostMessage.Kind.SMALL -> chain("flowchart TD", n, size, "Step", salt)
        HostMessage.Kind.TALL -> chain("flowchart TD", n, size, "Tall step", salt)
        HostMessage.Kind.WIDE ->
            "flowchart LR\n%% $salt\n  M[Msg $n] --> W1[Write the code] --> W2[Open a pull request] --> W3{Review passes?}\n" +
                "  W3 -->|yes| W4[Merge to main] --> W5([Build the release]) --> W6[Ship to the store] --> W7[Tell the users] --> W8((Done))\n"
        HostMessage.Kind.BROKEN -> "venn-beta\n  set A\n%% $salt Msg $n\n"
        HostMessage.Kind.STREAM -> streamSteps(n, salt).last()
    }

    /** A top-down chain of [nodes] boxes, the first labelled `Msg n`. */
    fun chain(header: String, n: Int, nodes: Int, word: String, salt: String): String {
        val sb = StringBuilder(header).append("\n%% ").append(salt).append('\n')
        sb.append("  M[Msg $n]\n")
        var prev = "M"
        for (i in 1 until nodes) {
            sb.append("  $prev --> S$i[$word $i]\n")
            prev = "S$i"
        }
        return sb.toString()
    }

    /** The text of a streamed flowchart after each of four chunks: 2, 3, 5 and 7 nodes, each chunk whole statements. */
    fun streamSteps(n: Int, salt: String): List<String> {
        val chunks = listOf(
            "flowchart TD\n%% $salt stream\n  M[Msg $n] --> B[Second step]\n",
            "  B --> C[Third step]\n",
            "  C --> D[Fourth step]\n  D --> E[Fifth step]\n",
            "  E --> F[Sixth step]\n  F --> G[Seventh step]\n",
        )
        return chunks.indices.map { k -> chunks.take(k + 1).joinToString("") }
    }

    private val MARKER = Regex("""^Msg (\d+)""")

    /** The message numbers a diagram's elements are labelled with (one, its own, for a diagram of these sources). */
    fun markers(diagram: MermaidDiagram?): Set<Int> =
        diagram?.elements?.mapNotNull { MARKER.find(it.label)?.groupValues?.get(1)?.toInt() }?.toSet() ?: emptySet()

    /** The message number in an element's accessibility label (`Msg 7, Rectangle, node`), or null. */
    fun markerOf(description: String): Int? = MARKER.find(description)?.groupValues?.get(1)?.toInt()
}

/**
 * A test's checks, each logged with its numbers (logcat tag `HostListTest`), pass or fail; the test
 * fails at the end with every failed check, so one run gives all the numbers.
 */
class HostChecks(private val name: String) {
    private val failures = ArrayList<String>()

    fun check(what: String, ok: Boolean, detail: String) {
        val line = "${if (ok) "PASS" else "FAIL"} $what: $detail"
        Log.i(TAG, "$name $line")
        if (!ok) failures += line
    }

    fun note(what: String) {
        Log.i(TAG, "$name NOTE $what")
    }

    fun assertAll() {
        if (failures.isNotEmpty()) fail("$name:\n" + failures.joinToString("\n"))
    }

    companion object {
        const val TAG = "HostListTest"
    }
}
