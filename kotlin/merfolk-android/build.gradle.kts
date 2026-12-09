// StaticLayout measurer, android.graphics.Canvas renderer and MermaidView.
plugins {
    alias(libs.plugins.android.library)
    id("merfolk.publishing")
    alias(libs.plugins.kover)
    id("merfolk.android-abi")
    id("merfolk.goldens")
}

description = "merfolk for Android Views: MermaidView, a StaticLayout text measurer and an android.graphics.Canvas renderer."

android {
    namespace = "com.makeramen.merfolk.android"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Apps need compileSdk 35 (as androidx.core and Compose do), not this module's 37.1.
        aarMetadata { minCompileSdk = 35 }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    // The published AAR: the release variant, with sources and javadoc jars (merfolk.publishing).
    publishing {
        singleVariant("release") {
            withSourcesJar()
            withJavadocJar()
        }
    }
}

kotlin {
    explicitApi()
    // Apps on Kotlin 2.3 or newer can use the published modules (gradle/libs.versions.toml, kotlin-floor).
    coreLibrariesVersion = libs.versions.kotlin.floor.get()
    // The public API listing in api/, checked by `check`; `./gradlew updateKotlinAbi` rewrites it.
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation {
        binariesSource.set(org.jetbrains.kotlin.gradle.dsl.abi.BinariesSource.MAIN_COMPILATION)
        referenceDumpDir.set(layout.projectDirectory.dir("api"))
    }
    compilerOptions {
        languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)
        apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)
        // The view layer is the core's intended user of its preview and internal tiers.
        optIn.add("com.makeramen.merfolk.core.MerfolkPreview")
        optIn.add("com.makeramen.merfolk.core.MerfolkInternal")
    }
}

dependencies {
    api(project(":merfolk-core"))
    implementation(libs.androidx.core)
    implementation(libs.androidx.customview)
    implementation(libs.kotlinx.coroutines.android)
    // Installs the Baseline Profile outside Play (gradle/libs.versions.toml); never on an app's compile classpath.
    runtimeOnly(libs.androidx.profileinstaller)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    // The golden-image tests (src/test/.../golden; docs/testing.md, "Golden images").
    testImplementation(testFixtures(project(":merfolk-core")))
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.androidx.test.core)
    // RowHeightTest: MermaidView rows in a RecyclerView (a test dependency only; the library has none on it).
    testImplementation(libs.androidx.recyclerview)

    androidTestImplementation(libs.junit4)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}

// RenderPipelineTest's headroom: the largest legitimate render in the performance gate's work units.
val workUnits: File = rootDir.resolve("../tools/perf/work-units.tsv").normalize()
// RenderPipelineTest's agreement of validate with the views, over every conformance fixture's source.
val fixtures: File = rootDir.resolve("../conformance/fixtures").normalize()
tasks.withType<Test>().configureEach {
    systemProperty("merfolk.workUnits", workUnits.absolutePath)
    inputs.file(workUnits).withPathSensitivity(PathSensitivity.NONE).withPropertyName("workUnits")
    systemProperty("merfolk.fixtures", fixtures.absolutePath)
    inputs.files(fileTree(fixtures) { include("*/*/source.mmd") }).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("fixtureSources")
    // GestureSequenceTest's count and first seed (docs/testing.md): a run with others is not up to date.
    inputs.property("gestureSequences", providers.environmentVariable("MERFOLK_GESTURE_SEQUENCES").orElse(""))
    inputs.property("gestureSeed", providers.environmentVariable("MERFOLK_GESTURE_SEED").orElse(""))
}

// The renderer golden images alone (docs/testing.md, "Golden images"): committed scenes from
// conformance/render/ drawn by SceneRenderer, without the parser or layout. CI runs this for a change
// to the renderer; `check` runs it too. The debug unit tests run everything else, the view goldens
// included. Add -Pmerfolk.recordGoldens to rewrite the goldens that changed.
val rendererGoldenTest = "com.makeramen.merfolk.android.golden.RendererGoldenTest"
val rendererGoldens = tasks.register<Test>("rendererGoldens") {
    description = "Draws conformance/render/ with SceneRenderer and compares with src/test/goldens/renderer/."
    group = "verification"
    val unit = provider { tasks.getByName<Test>("testDebugUnitTest") }
    testClassesDirs = files(unit.map { it.testClassesDirs })
    classpath = files(unit.map { it.classpath })
    filter.includeTestsMatching(rendererGoldenTest)
}
// The merfolk pictures of docs/differences-from-mermaid.md (tools/differences/README.md): each source in
// tools/differences/cases/ rendered and drawn by the real core and renderer, written as
// <case>-merfolk.png to -Pmerfolk.differencesOut (build/differences by default). Not part of `check`;
// -Pmerfolk.differencesOnly=a,b draws only those cases.
val differenceImagesClass = "com.makeramen.merfolk.android.differences.DifferenceImages"
val differenceCases: File = rootDir.resolve("../tools/differences/cases").normalize()
tasks.register<Test>("differenceImages") {
    description = "Draws tools/differences/cases/ with the real core and renderer, for docs/differences-from-mermaid.md."
    group = "documentation"
    val unit = provider { tasks.getByName<Test>("testDebugUnitTest") }
    testClassesDirs = files(unit.map { it.testClassesDirs })
    classpath = files(unit.map { it.classpath })
    filter.includeTestsMatching(differenceImagesClass)
    val out = providers.gradleProperty("merfolk.differencesOut")
        .map { file(it).absolutePath }.getOrElse(layout.buildDirectory.dir("differences").get().asFile.absolutePath)
    systemProperty("merfolk.differencesCases", differenceCases.absolutePath)
    systemProperty("merfolk.differencesOut", out)
    systemProperty("merfolk.differencesOnly", providers.gradleProperty("merfolk.differencesOnly").getOrElse(""))
    testLogging { showStandardStreams = true }
    outputs.upToDateWhen { false }
    outputs.cacheIf { false }
}
tasks.withType<Test>().matching { it.name == "testDebugUnitTest" }.configureEach {
    filter.excludeTestsMatching(rendererGoldenTest)
    filter.excludeTestsMatching(differenceImagesClass)
}
tasks.named("check") { dependsOn(rendererGoldens) }
