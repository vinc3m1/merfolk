package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.ParseMode
import com.makeramen.merfolk.core.Severity
import java.io.File
import kotlin.test.Test

// A differential check of the class parser against Mermaid 12.2.0, run by hand: off unless
// MERFOLK_CLASS_DIFF names a JSON-lines file of {source, verdict, db} records (Mermaid's verdict and
// the class family's compact database projection, as tools/oracle records them). Writes each
// disagreement to MERFOLK_CLASS_DIFF_OUT (or prints the count only).

class ClassDiffTest {
    @Test
    fun againstMermaid() {
        val path = System.getenv("MERFOLK_CLASS_DIFF") ?: return
        val out = System.getenv("MERFOLK_CLASS_DIFF_OUT")
        val report = StringBuilder()
        var total = 0
        var verdicts = 0
        var models = 0
        var html = 0
        for (line in File(path).readLines(Charsets.UTF_8)) {
            if (line.isBlank()) continue
            val rec = Json.parse(line) as JsonObject
            val source = (rec.members["source"] as JsonString).value
            val mermaid = (rec.members["verdict"] as JsonString).value == "accept"
            total++
            val strict = Merfolk().parse(source, ParseMode.STRICT)
            // Lenient mode must never throw, whatever the source.
            Merfolk().parse(source, ParseMode.LENIENT)
            val accepts = strict.diagnostics.none { it.severity == Severity.ERROR }
            if (accepts != mermaid) {
                verdicts++
                val first = strict.diagnostics.firstOrNull { it.severity == Severity.ERROR }
                report.append("VERDICT mermaid=${if (mermaid) "accept" else "reject"} merfolk=${first?.code?.code ?: "accept"} ${first?.message ?: ""}\n")
                report.append(Json.write(JsonString(source))).append("\n")
                val err = rec.members["error"]
                if (err is JsonString) report.append("  mermaid: ").append(err.value).append("\n")
                continue
            }
            val model = strict.model ?: continue
            val db = rec.members["db"] as? JsonObject ?: continue
            val c = MermaidOracle.Comparison()
            FamilyConformance.of(model).compareDb(db, model, c)
            if (c.problems.isNotEmpty()) {
                if (c.htmlOnly) {
                    html++
                } else {
                    models++
                    report.append("MODEL ").append(c.problems.first()).append("\n")
                    report.append(Json.write(JsonString(source))).append("\n")
                }
            }
        }
        val summary = "class diff: $total sources, $verdicts verdicts differ, $models models differ, $html html-only\n"
        print(summary)
        if (out != null) File(out).writeText(summary + report.toString(), Charsets.UTF_8)
    }
}
