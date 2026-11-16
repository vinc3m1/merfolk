package com.makeramen.merfolk.core.fuzz

import com.code_intelligence.jazzer.api.FuzzedDataProvider

// Fuzz target: the input bytes steer FlowchartGenerator, which builds a source from flowchart tokens,
// so mutations change ids, shapes, links, labels and separators rather than raw bytes.
// Run with ./gradlew :merfolk-core:fuzz -Pfuzz.target=structured (tools/fuzz/README.md).

internal object StructuredSourceFuzzer {
    @JvmStatic
    fun fuzzerTestOneInput(data: FuzzedDataProvider) {
        val choices = object : Choices {
            override fun int(n: Int): Int = if (n <= 1) 0 else data.consumeInt(0, n - 1)
        }
        PipelineCheck.check(FlowchartGenerator.generate(choices))
    }
}
