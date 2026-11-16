package com.makeramen.merfolk.core.fuzz

import com.code_intelligence.jazzer.api.FuzzedDataProvider

// Fuzz target: the input bytes steer FlowchartGenerator, which builds a source from flowchart tokens,
// so mutations change ids, shapes, links, labels and separators rather than raw bytes.
// Run with ./gradlew :merfolk-core:fuzz -Pfuzz.target=structured (tools/fuzz/README.md).

internal object StructuredSourceFuzzer {
    /** When set (when replaying one finding), the generated source is written here before the checks run. */
    private val sourceOut: String? = System.getProperty("merfolk.fuzz.sourceOut")

    @JvmStatic
    fun fuzzerTestOneInput(data: FuzzedDataProvider) {
        val choices = object : Choices {
            override fun int(n: Int): Int = if (n <= 1) 0 else data.consumeInt(0, n - 1)
        }
        val source = FlowchartGenerator.generate(choices)
        if (sourceOut != null) java.io.File(sourceOut).writeText(source, Charsets.UTF_8)
        PipelineCheck.check(source)
    }
}
