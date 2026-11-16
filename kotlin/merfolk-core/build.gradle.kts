import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Pure Kotlin/JVM: no android.* imports and no runtime dependencies beyond the Kotlin stdlib.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    explicitApi()
    compilerOptions {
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

// The shared conformance corpus at the repo root (see conformance/README.md).
val conformanceDir: File = rootDir.resolve("../conformance").normalize()

tasks.test {
    useJUnitPlatform()
    inputs.dir(conformanceDir).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("conformance")
    systemProperty("merfolk.conformanceDir", conformanceDir.absolutePath)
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
    filter { includeTestsMatching("com.makeramen.merfolk.core.conformance.ConformanceTest") }
    systemProperty("merfolk.conformanceDir", conformanceDir.absolutePath)
    systemProperty("merfolk.regenFixtures", "true")
    outputs.upToDateWhen { false }
    outputs.cacheIf { false }
    testLogging { showStandardStreams = true }
}
