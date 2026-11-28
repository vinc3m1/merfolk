package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.DiagnosticCodeBlock
import com.makeramen.merfolk.core.DiagramDetector
import com.makeramen.merfolk.core.DiagramFamily
import com.makeramen.merfolk.core.DiagramType
import com.makeramen.merfolk.core.Families
import com.makeramen.merfolk.core.invariants.InvariantSources
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

// The family registry (Families.ALL) and every list that must name the same families: the test hooks,
// and the files outside the cores that list them, each failing with what to change. Same cases, in
// the same order, as swift/Tests/MerfolkCoreTests/Conformance/FamilyRegistryTests.swift. conformance/README.md
// ("Adding a diagram family") is the checklist these enforce.
class FamilyRegistryTest {
    private val registry: List<DiagramFamily<*>> = Families.ALL
    private val corpusNames: List<String> = registry.map { it.corpusName }

    /** Names, ids, blocks and config keys are each a family's own, and say what the rules are. */
    @Test
    fun registryIsWellFormed() {
        val types = HashSet<String>()
        val corpora = HashSet<String>()
        val ids = HashSet<String>()
        val configKeys = HashSet<String>()
        for (f in registry) {
            val name = f.diagramType.name
            assertTrue(types.add(name), "two families have the diagram type '$name'")
            assertTrue(corpora.add(f.corpusName), "two families have the corpus name '${f.corpusName}'")
            assertEquals(name.lowercase(), f.corpusName, "a family's corpus name is its diagram type in lower case")
            assertTrue(f.displayName.isNotEmpty(), "$name has no display name")
            assertEquals(f.displayName, DiagramType(name).displayName, "DiagramType.displayName for $name")
            assertTrue(Families.of(f.diagramType) === f, "Families.of(DiagramType) for $name")
            assertTrue(f.mermaidIds.isNotEmpty(), "$name has no Mermaid detector id")
            for (id in f.mermaidIds) {
                assertTrue(ids.add(id), "the Mermaid detector id '$id' is in two families")
                assertTrue(id in DiagramDetector.MERMAID_IDS, "'$id' ($name) is not one of DiagramDetector's ids")
                assertTrue(Families.forMermaidId(id) === f, "Families.forMermaidId('$id')")
            }
            assertTrue(configKeys.add(f.configSection().key), "two families read the config key '${f.configSection().key}'")
            assertTrue(f.supported, "$name is not supported yet")
        }
        // The diagnostic code blocks: the flowchart's codes are the shared ones; every other family has
        // a block of its own, after the shared MFx001 to MFx099, overlapping no other.
        val blocks = ArrayList<Pair<String, DiagnosticCodeBlock>>()
        for (f in registry) {
            val block = f.codeBlock
            if (f === registry[0]) {
                assertEquals(null, block, "the flowchart's codes are the shared ones: it has no block")
                assertTrue(f.codes.isEmpty(), "the flowchart has no codes of its own")
                continue
            }
            if (block == null) fail("${f.corpusName} has no diagnostic code block; take the next free one, ${nextFreeBlock()}")
            assertTrue(block.first >= 100 && block.size > 0 && block.first + block.size <= 1000, "${f.corpusName}'s block $block is not within MFx100 to MFx999")
            for ((other, b) in blocks) {
                assertTrue(!block.overlaps(b), "${f.corpusName}'s block $block overlaps $other's, $b; take the next free one, ${nextFreeBlock()}")
            }
            blocks.add(f.corpusName to block)
            for (code in f.codes) assertTrue(code in block, "${code.code} is outside ${f.corpusName}'s block, $block")
        }
    }

    /** The conformance runner's hooks, one per family, in registry order. */
    @Test
    fun hooksFollowTheRegistry() {
        val hooks = FamilyConformance.ALL.map { it.family.corpusName }
        assertEquals(corpusNames, hooks, "FamilyConformance.ALL must list one family's hooks for each of Families.ALL, in its order")
        assertEquals(corpusNames.map { "mermaid-$it" }, MermaidOracle.FAMILIES, "MermaidOracle.FAMILIES")
    }

    /** The invariant tests' generators, one per family, in registry order. */
    @Test
    fun invariantSourcesFollowTheRegistry() {
        val names = InvariantSources.families.map { it.name }
        assertEquals(registry.map { it.diagramType.name }, names, "InvariantSources.families must list one generator for each of Families.ALL, by diagram type, in its order")
    }

    /** tools/oracle/families.mjs records each family of the registry, with its detector ids. */
    @Test
    fun oracleFamiliesMatchTheRegistry() {
        val text = repoFile("tools/oracle/families.mjs")?.readText(Charsets.UTF_8) ?: return
        val start = text.indexOf("export const FAMILIES = {")
        assertTrue(start >= 0, "tools/oracle/families.mjs has no `export const FAMILIES = {`")
        val end = text.indexOf("\n};", start)
        val body = text.substring(start, end)
        val oracle = LinkedHashMap<String, List<String>>()
        var family: String? = null
        for (line in body.split('\n')) {
            val key = Regex("^  (\\w+): \\{$").find(line)
            if (key != null) family = key.groupValues[1]
            val ids = Regex("^    detectorIds: \\[(.*)],$").find(line)
            if (ids != null && family != null) {
                oracle[family] = Regex("'([^']*)'").findAll(ids.groupValues[1]).map { it.groupValues[1] }.toList()
            }
        }
        assertEquals(
            corpusNames.sorted(), oracle.keys.sorted(),
            "tools/oracle/families.mjs's FAMILIES must have one entry for each family of Families.ALL, keyed by its corpus name",
        )
        for (f in registry) {
            assertEquals(f.mermaidIds, oracle[f.corpusName], "tools/oracle/families.mjs: ${f.corpusName}'s detectorIds must be its mermaidIds")
        }
    }

    /** conformance/diagnostics.md's table of families reserves exactly the registry's code blocks. */
    @Test
    fun diagnosticsTableMatchesTheRegistry() {
        val text = repoFile("conformance/diagnostics.md")?.readText(Charsets.UTF_8) ?: return
        val start = text.indexOf("\n## Diagram families\n")
        assertTrue(start >= 0, "conformance/diagnostics.md has no '## Diagram families' section")
        val section = text.substring(start, text.indexOf("\n### ", start))
        val row = Regex("^\\| ([^|]+) \\| `MF1(\\d{3})` to `MF1(\\d{3})` \\| `MF2(\\d{3})` to `MF2(\\d{3})` \\| `MF3(\\d{3})` to `MF3(\\d{3})` \\| `MF4(\\d{3})` to `MF4(\\d{3})` \\|$")
        val table = ArrayList<String>()
        for (line in section.split('\n')) {
            val m = row.find(line) ?: continue
            val g = m.groupValues
            val label = g[1].trim()
            for (k in 1..3) {
                assertTrue(g[2 + 2 * k] == g[2] && g[3 + 2 * k] == g[3], "conformance/diagnostics.md: the '$label' row's four ranges must be the same block")
            }
            if (label == "shared (above)") continue
            val first = g[2].toInt()
            table.add(DiagnosticCodeBlock(first, g[3].toInt() - first + 1).toString())
        }
        for (f in registry) {
            val block = f.codeBlock ?: continue
            assertTrue(block.toString() in table, "${f.corpusName}'s block $block (DiagramFamily.codeBlock) has no row in conformance/diagnostics.md's table of families")
        }
        val reserved = registry.mapNotNull { it.codeBlock }.sortedBy { it.first }.map { it.toString() }
        assertEquals(
            reserved, table.sorted(),
            "conformance/diagnostics.md's table of families must have one row for each family's block (DiagramFamily.codeBlock), and no other",
        )
    }

    /** tools/ci/stages.yml's families are the registry's, in its order. */
    @Test
    fun stageMapFamiliesMatchTheRegistry() {
        val text = repoFile("tools/ci/stages.yml")?.readText(Charsets.UTF_8) ?: return
        val start = text.indexOf("\nfamilies:\n")
        assertTrue(start >= 0, "tools/ci/stages.yml has no `families:` map")
        val names = ArrayList<String>()
        for (line in text.substring(start + "\nfamilies:\n".length).split('\n')) {
            val m = Regex("^  (\\w+): \\[").find(line) ?: break
            names.add(m.groupValues[1])
        }
        assertEquals(corpusNames, names, "tools/ci/stages.yml's `families:` must name each family of Families.ALL by its corpus name, in its order")
    }

    /** The mutation runs' families (pitFamilies) and the coverage table's are the registry's. */
    @Test
    fun mutationAndCoverageFamiliesMatchTheRegistry() {
        val gradle = repoFile("kotlin/merfolk-core/build.gradle.kts")?.readText(Charsets.UTF_8) ?: return
        val pitStart = gradle.indexOf("\nval pitFamilies")
        assertTrue(pitStart >= 0, "kotlin/merfolk-core/build.gradle.kts has no `val pitFamilies`")
        val pit = gradle.substring(pitStart, gradle.indexOf("\n)\n", pitStart)).split('\n')
            .mapNotNull { Regex("^    \"(\\w+)\" to \\(").find(it)?.groupValues?.get(1) }
        assertEquals(
            corpusNames.sorted(), pit.sorted(),
            "kotlin/merfolk-core/build.gradle.kts's pitFamilies must have one entry for each family of Families.ALL, keyed by its corpus name",
        )
        val table = repoFile("tools/coverage/coverage-table.py")?.readText(Charsets.UTF_8) ?: return
        val start = table.indexOf("\nFAMILIES = [\n")
        assertTrue(start >= 0, "tools/coverage/coverage-table.py has no `FAMILIES = [`")
        val coverage = table.substring(start, table.indexOf("\n]\n", start)).split('\n')
            .mapNotNull { Regex("^    \\(\"(\\w+)\", \\[").find(it)?.groupValues?.get(1) }
        assertEquals(
            corpusNames.sorted(), coverage.sorted(),
            "tools/coverage/coverage-table.py's FAMILIES must have one entry for each family of Families.ALL, named by its corpus name",
        )
    }

    /** The block after the last one taken, of twenty codes. */
    private fun nextFreeBlock(): DiagnosticCodeBlock {
        var end = 100
        for (f in registry) {
            val b = f.codeBlock ?: continue
            if (b.first + b.size > end) end = b.first + b.size
        }
        return DiagnosticCodeBlock(end, 20)
    }

    /** [path] from the repository root, or null when the conformance directory is not set (as in a scoped run). */
    private fun repoFile(path: String): File? {
        val dir = System.getProperty("merfolk.conformanceDir") ?: return null
        return File(File(dir).parentFile, path)
    }
}
