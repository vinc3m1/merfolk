// Golden-image tests in an Android module's JVM unit tests (docs/testing.md, "Golden images"):
// Robolectric's native graphics draw, Roborazzi compares with the images in src/test/goldens/.
//
// The tests read their inputs and the mode from system properties set here:
//   merfolk.renderDir        conformance/render/, the renderer's committed scenes
//   merfolk.goldenDir        src/test/goldens/ of the module
//   merfolk.goldenOutputDir  build/outputs/goldens/<task>/: <name>_compare.png and <name>_actual.png on a difference
//   merfolk.recordGoldens    true with -Pmerfolk.recordGoldens: rewrite the goldens that changed
//
// The modules have debug unit tests only (the Android Gradle plugin's default), so each golden is drawn once.

val goldenDir: File = layout.projectDirectory.dir("src/test/goldens").asFile
val renderDir: File = rootDir.resolve("../conformance/render").normalize()
val goldenOutputDir: File = layout.buildDirectory.dir("outputs/goldens").get().asFile
val recordGoldens: Boolean = providers.gradleProperty("merfolk.recordGoldens").map { it != "false" }.getOrElse(false)

tasks.withType<Test>().configureEach {
    systemProperty("merfolk.renderDir", renderDir.absolutePath)
    systemProperty("merfolk.goldenDir", goldenDir.absolutePath)
    // One folder per test task, so `check` running two of them keeps both tasks' differences.
    val out = goldenOutputDir.resolve(name)
    systemProperty("merfolk.goldenOutputDir", out.absolutePath)
    systemProperty("merfolk.recordGoldens", recordGoldens.toString())
    // Roborazzi's own mode switches (no Roborazzi Gradle plugin): verify, or compare and record the
    // images that changed beyond the tolerance, so a re-record leaves unchanged goldens as they were.
    systemProperty("roborazzi.test.verify", (!recordGoldens).toString())
    systemProperty("roborazzi.test.compare", recordGoldens.toString())
    systemProperty("roborazzi.test.record", recordGoldens.toString())
    systemProperty("roborazzi.compare.output.dir", out.absolutePath)
    systemProperty("roborazzi.result.dir", out.resolve("results").absolutePath)
    inputs.files(fileTree(renderDir)).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("renderCases")
    inputs.files(fileTree(goldenDir)).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("goldens")
    // Robolectric's native graphics load a JNI library.
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    doFirst { out.deleteRecursively() }
    if (recordGoldens) {
        // Recording writes into src/test/goldens/: never up to date, never from the cache.
        outputs.upToDateWhen { false }
        outputs.cacheIf { false }
    }
}
