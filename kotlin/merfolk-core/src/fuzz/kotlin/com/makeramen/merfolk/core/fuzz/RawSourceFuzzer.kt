package com.makeramen.merfolk.core.fuzz

// Fuzz target: the input bytes, read as UTF-8, are the whole Mermaid source. Seeded from the
// conformance corpus's source.mmd files, so mutations start from real flowcharts.
// Run with ./gradlew :merfolk-core:fuzz (tools/fuzz/README.md).

internal object RawSourceFuzzer {
    @JvmStatic
    fun fuzzerTestOneInput(data: ByteArray) {
        PipelineCheck.check(String(data, Charsets.UTF_8))
    }
}
