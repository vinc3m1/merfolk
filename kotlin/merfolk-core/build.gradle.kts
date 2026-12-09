import java.math.BigDecimal
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Pure Kotlin/JVM: no android.* imports and no runtime dependencies beyond the Kotlin stdlib.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.dokka)
    id("merfolk.publishing")
    // The scene.json reader for the renderer golden-image tests (src/testFixtures; docs/testing.md).
    `java-test-fixtures`
    alias(libs.plugins.kover)
    alias(libs.plugins.pitest)
}

description = "merfolk's pure Kotlin/JVM core: Mermaid parser, layout and scene, no dependencies beyond the Kotlin stdlib."

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
    // Published next to the jar. The javadoc jar holds Dokka's HTML (below), as the AARs' jars do.
    withSourcesJar()
    withJavadocJar()
}

// API docs: `./gradlew :merfolk-core:dokkaGeneratePublicationHtml` writes them to build/dokka/html.
dokka {
    moduleName.set("merfolk-core")
    dokkaSourceSets.configureEach {
        sourceLink {
            localDirectory.set(file("src/main/kotlin"))
            remoteUrl("https://github.com/vinc3m1/merfolk/tree/main/kotlin/merfolk-core/src/main/kotlin")
        }
    }
}

// The test fixtures (the scene.json reader) are for merfolk's own tests: never published.
(components["java"] as AdhocComponentWithVariants).apply {
    withVariantsFromConfiguration(configurations["testFixturesApiElements"]) { skip() }
    withVariantsFromConfiguration(configurations["testFixturesRuntimeElements"]) { skip() }
}

tasks.named<Jar>("javadocJar") {
    from(tasks.named("dokkaGeneratePublicationHtml"))
}

kotlin {
    explicitApi()
    // Apps on Kotlin 2.3 or newer can use the published modules (gradle/libs.versions.toml, kotlin-floor).
    coreLibrariesVersion = libs.versions.kotlin.floor.get()
    // The public API listing in api/, checked by `check`; `./gradlew updateKotlinAbi` rewrites it.
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation {
        binariesSource.set(org.jetbrains.kotlin.gradle.dsl.abi.BinariesSource.MAIN_COMPILATION)
    }
    compilerOptions {
        languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)
        apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)
        jvmTarget.set(JvmTarget.JVM_11)
        // The core's own code and tests use its preview and internal tiers freely.
        optIn.add("com.makeramen.merfolk.core.MerfolkPreview")
        optIn.add("com.makeramen.merfolk.core.MerfolkInternal")
    }
}

dependencies {
    testImplementation(libs.kotlin.test)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// JUnit 6 runs on Java 17 or newer: the tests, never published, compile for 17 (so their classpaths ask
// for JUnit's Java 17 variants); the library itself stays on Java 11.
tasks.named<JavaCompile>("compileTestJava") {
    sourceCompatibility = JavaVersion.VERSION_17.toString()
    targetCompatibility = JavaVersion.VERSION_17.toString()
}
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileTestKotlin") {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

// Code coverage (docs/testing.md): the library's own code only, not the bench and fuzz tools. The
// fixture rewrite is a test task too; it needs no coverage.
kover {
    currentProject {
        sources { excludedSourceSets.addAll("bench", "fuzz") }
        instrumentation { disabledForTestTasks.add("regenFixtures") }
    }
}

// The shared conformance corpus at the repo root (see conformance/README.md).
val conformanceDir: File = rootDir.resolve("../conformance").normalize()

// MERFOLK_FAMILIES=pie,gantt (or -Pmerfolk.families=pie,gantt) scopes the corpus, the scene digests and the
// differential's inputs to those families (and the corpus's shared fixtures); `all` or unset is every family,
// `none` the shared fixtures only. CI sets it on pull requests (tools/ci/affected.rb). A system property, so it
// is an input of the test task and of its cache key.
val families: String = providers.gradleProperty("merfolk.families").orNull
    ?: providers.environmentVariable("MERFOLK_FAMILIES").getOrElse("")

tasks.test {
    useJUnitPlatform()
    inputs.dir(conformanceDir).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("conformance")
    // The invariant tests' source count and seed offset (docs/testing.md): a run with others is not up to date.
    inputs.property("invariantCount", providers.environmentVariable("MERFOLK_INVARIANT_COUNT").orElse(""))
    inputs.property("invariantOffset", providers.environmentVariable("MERFOLK_INVARIANT_OFFSET").orElse(""))
    // MERFOLK_STREAM_SWEEP=all streams every conformance source in StreamingShortcutSweepTest, not every 32nd.
    inputs.property("streamSweep", providers.environmentVariable("MERFOLK_STREAM_SWEEP").orElse(""))
    systemProperty("merfolk.conformanceDir", conformanceDir.absolutePath)
    systemProperty("merfolk.families", families)
    // -Pconformance.only=pie-,mermaid-pie/ runs only the fixtures whose names start with these prefixes.
    providers.gradleProperty("conformance.only").orNull?.let { systemProperty("merfolk.conformanceOnly", it) }
    testLogging {
        showStandardStreams = true
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// Rewrites the corpus's expected files from this implementation. Review the diff like code.
tasks.register<Test>("regenFixtures") {
    description = "Rewrites the conformance corpus's expected files from the Kotlin implementation."
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform()
    filter {
        includeTestsMatching("com.makeramen.merfolk.core.conformance.ConformanceTest")
        includeTestsMatching("com.makeramen.merfolk.core.conformance.CorpusDigestTest")
    }
    systemProperty("merfolk.conformanceDir", conformanceDir.absolutePath)
    systemProperty("merfolk.regenFixtures", "true")
    systemProperty("merfolk.families", families)
    outputs.upToDateWhen { false }
    outputs.cacheIf { false }
    testLogging { showStandardStreams = true }
}

// Mutation testing (docs/testing.md): PIT plants small bugs in one family's classes and runs the tests
// that cover each one; a mutant no test fails on is a gap in the net. Slow, so on demand and monthly
// (.github/workflows/mutation.yml), never in `check`:
//
//   ./gradlew :merfolk-core:pitest -Ppit.family=pie        (any key of pitFamilies; reports in build/reports/pitest/)
//
// Each family's mutants run its unit tests and only its own conformance fixtures
// (merfolk.conformanceOnly), not the whole corpus, so a run takes minutes rather than hours.
val pitFamilies: Map<String, Pair<List<String>, String>> = mapOf(
    // family to (class name prefixes in com.makeramen.merfolk.core, fixture name prefixes)
    "architecture" to (listOf("Architecture") to "architecture-,mermaid-architecture/"),
    "block" to (listOf("Block") to "block-,mermaid-block/"),
    "c4" to (listOf("C4") to "c4-,mermaid-c4/"),
    "class" to (listOf("Class") to "class-diagram/,mermaid-class/"),
    "er" to (listOf("Er", "SceneEr") to "er-,mermaid-er/"),
    "eventmodeling" to (listOf("EventModeling") to "eventmodeling-,mermaid-eventmodeling/"),
    "flowchart" to (listOf("Flow", "LayoutFlowchart", "NodeShapes", "ShapeData", "EdgeData") to "flowchart-,mermaid-flowchart/"),
    "gantt" to (listOf("Gantt") to "gantt-,mermaid-gantt/"),
    "info" to (listOf("Info") to "info-,mermaid-info/"),
    "gitgraph" to (listOf("GitGraph") to "gitgraph-,mermaid-gitgraph/"),
    "ishikawa" to (listOf("Ishikawa") to "ishikawa-,mermaid-ishikawa/"),
    "journey" to (listOf("Journey") to "journey-,mermaid-journey/"),
    "kanban" to (listOf("Kanban") to "kanban-,mermaid-kanban/"),
    "mindmap" to (listOf("Mindmap") to "mindmap-,mermaid-mindmap/"),
    "packet" to (listOf("Packet") to "packet-,mermaid-packet/"),
    "pie" to (listOf("Pie") to "pie-,mermaid-pie/"),
    "quadrant" to (listOf("Quadrant") to "quadrant-,mermaid-quadrant/"),
    "radar" to (listOf("Radar") to "radar-,mermaid-radar/"),
    "requirement" to (listOf("Requirement") to "requirement-,mermaid-requirement/"),
    "sankey" to (listOf("Sankey") to "sankey-,mermaid-sankey/"),
    "sequence" to (listOf("Sequence") to "sequence-,mermaid-sequence/"),
    "state" to (listOf("State") to "state-,mermaid-state/"),
    "timeline" to (listOf("Timeline") to "timeline-,mermaid-timeline/"),
    "treemap" to (listOf("Treemap") to "treemap-,mermaid-treemap/"),
    "xychart" to (listOf("XyChart") to "xychart-,mermaid-xychart/"),
)

pitest {
    pitestVersion.set(libs.versions.pitest.engine.get())
    junit5PluginVersion.set(libs.versions.pitest.junit5.get())
    val family = providers.gradleProperty("pit.family").getOrElse("pie")
    val (classPrefixes, fixtures) = pitFamilies[family]
        ?: throw GradleException("unknown pit.family '$family'; use one of ${pitFamilies.keys}")
    targetClasses.set(classPrefixes.map { "com.makeramen.merfolk.core.$it*" })
    // StatementKind and StatementSpan are every family's, not the state diagram's.
    excludedClasses.set(listOf("com.makeramen.merfolk.core.Statement*"))
    // Every unit test may cover the family; ConformanceTest runs only the family's own fixtures
    // (merfolk.conformanceOnly below), and the two report tests that read whole corpora are left out.
    targetTests.set(listOf("com.makeramen.merfolk.core.*"))
    excludedTestClasses.set(
        listOf(
            "com.makeramen.merfolk.core.conformance.MermaidOracleTest",
            "com.makeramen.merfolk.core.conformance.PhoneFitReportTest",
            "com.makeramen.merfolk.core.layout.pele.PeleDiff",
        ),
    )
    jvmArgs.set(
        listOf(
            "-Xss512k",
            "-Dmerfolk.conformanceDir=${conformanceDir.absolutePath}",
            // PIT splits its JVM arguments at commas.
            "-Dmerfolk.conformanceOnly=${fixtures.replace(',', ';')}",
            // The scene digests (CorpusDigestTest) of the family's own corpus only, as a scoped CI run checks them.
            "-Dmerfolk.families=$family",
        ),
    )
    // Kotlin's null checks and the like are not behaviour worth a mutant.
    avoidCallsTo.set(listOf("kotlin.jvm.internal", "kotlin.ResultKt"))
    mutators.set(listOf("DEFAULTS"))
    threads.set(Runtime.getRuntime().availableProcessors().coerceAtMost(8))
    timeoutConstInMillis.set(4_000)
    timeoutFactor.set(BigDecimal("2.0"))
    outputFormats.set(listOf("HTML", "XML"))
    timestampedReports.set(false)
    exportLineCoverage.set(true)
    reportDir.set(layout.buildDirectory.dir("reports/pitest/$family"))
}

// The Pele port's differential runner (tools/layout-bakeoff/README.md): reads the bake-off's graph
// JSON and writes the same result JSON as the harness's Pele runner. Test code, never published.
tasks.register<JavaExec>("peleDiff") {
    description = "Lays out bake-off graphs with the Pele port: -Ppele.args=\"<outDir> <reps> <input.json or dir>...\"."
    group = "verification"
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.makeramen.merfolk.core.layout.pele.PeleDiff")
    jvmArgs("-Xss512k")
    args(providers.gradleProperty("pele.args").getOrElse("").split(' ').filter { it.isNotEmpty() })
}

// The scene viewer's back end (tools/fixture-diff, docs/testing.md): one Mermaid source through the
// core as the conformance runner draws a fixture, written as scene.json (and layout.json). Test code.
tasks.register<JavaExec>("sceneDump") {
    description = "Writes a source's scene as the conformance corpus would: -Pscene.source=FILE -Pscene.out=FILE " +
        "[-Pscene.width=N] [-Pscene.policy=adaptive|asAuthored|transcript] [-Pscene.now=MILLIS]."
    group = "verification"
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.makeramen.merfolk.core.conformance.SceneDump")
    jvmArgs("-Xss512k")
    // One property per argument, so paths with spaces pass through. Relative paths are from the repo root.
    val prop = { name: String -> providers.gradleProperty("scene.$name").getOrElse("") }
    val path = { name: String -> prop(name).let { if (it.isEmpty()) it else rootDir.resolve("..").resolve(it).normalize().absolutePath } }
    args(path("source"), path("out"), prop("width"), prop("policy"), prop("now"))
}

// The core's benchmark (docs/research/2026-11-22-performance.md). A source set of its own, never
// published; `check` compiles it so it does not rot.
val bench: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
configurations[bench.implementationConfigurationName].extendsFrom(configurations.implementation.get())
// The performance gate's coverage entries run the Markdown lexer alone (MarkedInline, internal).
kotlin.target.compilations.getByName("bench").associateWith(kotlin.target.compilations.getByName("main"))
tasks.named("check") { dependsOn(tasks.named(bench.classesTaskName)) }

tasks.register<JavaExec>("bench") {
    description = "Times the core on the Mermaid oracle corpora: -Pbench.args=\"time <out.tsv> [rounds] [warmups]\", \"cold\" or \"memory [count] [files...]\"."
    group = "verification"
    classpath = bench.runtimeClasspath
    mainClass.set("com.makeramen.merfolk.core.bench.Bench")
    jvmArgs("-Xss512k", "-Xmx2g")
    systemProperty("merfolk.conformanceDir", conformanceDir.absolutePath)
    args(providers.gradleProperty("bench.args").getOrElse("time").split(' ').filter { it.isNotEmpty() })
}

// The performance gate (docs/testing.md): work units and calibrated wall time against tools/perf/.
// CI runs it on every push; -Pperf.update rewrites the baselines instead.
tasks.register<JavaExec>("perfGate") {
    description = "Checks work units, budget coverage and wall time against tools/perf/; -Pperf.update rewrites the baselines."
    group = "verification"
    classpath = bench.runtimeClasspath
    mainClass.set("com.makeramen.merfolk.core.bench.Bench")
    jvmArgs("-Xss512k", "-Xmx2g")
    systemProperty("merfolk.conformanceDir", conformanceDir.absolutePath)
    val baselineDir = rootDir.resolve("../tools/perf").normalize()
    args(listOf("gate", baselineDir.absolutePath) + if (providers.gradleProperty("perf.update").isPresent) listOf("update") else emptyList())
}

// Fuzzing (tools/fuzz/README.md). A source set of its own, so Jazzer is never on the main or test
// classpath and never in the published artifact.
val fuzz: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
configurations[fuzz.implementationConfigurationName].extendsFrom(configurations.implementation.get())
// The fuzz code sees the core's internal declarations, as the tests do: the differential's generator
// takes its families from the core's family registry (Families.ALL).
kotlin.target.compilations.getByName("fuzz").associateWith(kotlin.target.compilations.getByName("main"))

dependencies {
    "fuzzImplementation"(libs.jazzer.api)
    "fuzzRuntimeOnly"(libs.jazzer)
}

val fuzzDir: Provider<Directory> = layout.buildDirectory.dir("fuzz")

// Every conformance source.mmd, flattened into one directory: the fuzzers' seed corpus.
val fuzzSeeds = tasks.register<Sync>("fuzzSeeds") {
    description = "Copies the conformance corpus's source.mmd files into the fuzz seed directory."
    from(conformanceDir.resolve("fixtures")) { include("**/source.mmd") }
    into(fuzzDir.map { it.dir("seeds") })
    includeEmptyDirs = false
    eachFile { relativePath = RelativePath(true, relativePath.segments.dropLast(1).joinToString("__") + ".mmd") }
}

val fuzzTargets = mapOf(
    "raw" to "com.makeramen.merfolk.core.fuzz.RawSourceFuzzer",
    "structured" to "com.makeramen.merfolk.core.fuzz.StructuredSourceFuzzer",
)

// One Jazzer run of one target for a number of seconds. The corpus it grows is kept in
// build/fuzz/corpus/<target>; findings go to build/fuzz/findings/<target>. With [input], runs just
// that one input instead (Jazzer's replay mode).
fun JavaExec.jazzer(target: String, seconds: Int, input: String? = null) {
    val targetClass = fuzzTargets[target] ?: throw GradleException("unknown fuzz target '$target'; use one of ${fuzzTargets.keys}")
    group = "verification"
    dependsOn(fuzzSeeds)
    classpath = fuzz.runtimeClasspath
    mainClass.set("com.code_intelligence.jazzer.Jazzer")
    val dir = fuzzDir.get().asFile
    val corpus = dir.resolve("corpus/$target")
    val findings = dir.resolve("findings/$target")
    doFirst {
        corpus.mkdirs()
        findings.mkdirs()
    }
    // 512 KB: the stack of an iOS secondary thread, so deep recursion on input shows up here too.
    jvmArgs("-Xss512k", "-Xmx2g", "-XX:+EnableDynamicAgentLoading")
    args(
        "--target_class=$targetClass",
        "--instrumentation_includes=com.makeramen.merfolk.core.**",
        "--keep_going=100",
        "--reproducer_path=${findings.absolutePath}",
        "-timeout=20",
        "-rss_limit_mb=4096",
        "-max_len=65536",
        "-print_final_stats=1",
        "-artifact_prefix=${findings.absolutePath}/",
    )
    if (input != null) {
        args(file(input).absolutePath)
    } else {
        args(
            "-max_total_time=$seconds",
            "-dict=${rootDir.resolve("../tools/fuzz/flowchart.dict").normalize()}",
            corpus.absolutePath,
            dir.resolve("seeds").absolutePath,
        )
    }
}

tasks.register<JavaExec>("fuzz") {
    description = "Fuzzes the core with Jazzer: -Pfuzz.target=raw|structured (default raw), -Pfuzz.seconds=N (default 1800); " +
        "-Pfuzz.input=FILE replays one input, -Pfuzz.sourceOut=FILE also writes a structured input's source."
    val target = providers.gradleProperty("fuzz.target").getOrElse("raw")
    val seconds = providers.gradleProperty("fuzz.seconds").getOrElse("1800").toInt()
    jazzer(target, seconds, providers.gradleProperty("fuzz.input").orNull)
    providers.gradleProperty("fuzz.sourceOut").orNull?.let { systemProperty("merfolk.fuzz.sourceOut", file(it).absolutePath) }
}

// Runs sources through the fuzz checks without Jazzer, and times them.
tasks.register<JavaExec>("fuzzRepro") {
    description = "Runs Mermaid sources through the fuzz checks without instrumentation: -Pfuzz.input=FILE[,FILE...]."
    group = "verification"
    classpath = fuzz.runtimeClasspath
    mainClass.set("com.makeramen.merfolk.core.fuzz.Repro")
    jvmArgs("-Xss512k")
    args(providers.gradleProperty("fuzz.input").getOrElse("").split(',').filter { it.isNotEmpty() }.map { file(it).absolutePath })
}

// About 30 seconds in all: both targets for 15 seconds each. Meant for CI.
val fuzzShortTasks = fuzzTargets.keys.map { target ->
    tasks.register<JavaExec>("fuzzShort${target.replaceFirstChar { it.uppercase() }}") {
        description = "Fuzzes the $target target for 15 seconds."
        jazzer(target, 15)
    }
}
tasks.register("fuzzShort") {
    description = "Fuzzes both targets for 15 seconds each."
    group = "verification"
    dependsOn(fuzzShortTasks)
}

// The cross-language differential (tools/xfuzz/README.md). xfuzzGenerate writes generated inputs into
// -Pxfuzz.dir=DIR (DIR/inputs); xfuzzDump runs every input there through every stage and writes each
// stage's digest to DIR/kotlin.tsv, for tools/xfuzz/xfuzz.py to compare with the Swift dump's. Test code,
// never published. -Pxfuzz.families=a,b (or MERFOLK_FAMILIES) keeps the generated inputs to those families.
val xfuzzDir: String = providers.gradleProperty("xfuzz.dir").getOrElse(layout.buildDirectory.dir("xfuzz").get().asFile.absolutePath)
val xfuzzFamilies: String = providers.gradleProperty("xfuzz.families").orNull ?: families
val xfuzzGenerate = tasks.register<JavaExec>("xfuzzGenerate") {
    description = "Generates differential inputs: -Pxfuzz.dir=DIR -Pxfuzz.seed=N -Pxfuzz.count=N [-Pxfuzz.families=a,b]."
    group = "verification"
    classpath = fuzz.runtimeClasspath
    mainClass.set("com.makeramen.merfolk.core.fuzz.XfuzzGenerate")
    jvmArgs("-Xss512k", "-Xmx2g")
    args(
        file(xfuzzDir).resolve("inputs").absolutePath,
        providers.gradleProperty("xfuzz.seed").getOrElse("1"),
        providers.gradleProperty("xfuzz.count").getOrElse("200"),
        conformanceDir.absolutePath,
        xfuzzFamilies,
    )
}
tasks.register<JavaExec>("xfuzzDump") {
    description = "Runs the differential inputs in -Pxfuzz.dir=DIR through the Kotlin core: digests to DIR/kotlin.tsv, " +
        "or with -Pxfuzz.full=true every stage's JSON to DIR/kotlin/."
    group = "verification"
    mustRunAfter(xfuzzGenerate)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.makeramen.merfolk.core.conformance.DifferentialDump")
    jvmArgs("-Xss512k", "-Xmx4g")
    args(file(xfuzzDir).absolutePath)
    if (providers.gradleProperty("xfuzz.full").orNull == "true") args("--full")
}
