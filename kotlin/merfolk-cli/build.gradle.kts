import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The `merfolk check` command line (docs/design/2026-11-29-validation.md): a self-contained jar with the
// core and the Kotlin standard library inside. Not published to Maven.
//
//   ./gradlew :merfolk-cli:cliJar                      builds build/libs/merfolk-cli.jar
//   java -jar merfolk-cli/build/libs/merfolk-cli.jar check [--json] [--strict] [file ...]
plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

description = "merfolk's command line: merfolk check, Merfolk.validate from a shell."

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

application {
    applicationName = "merfolk"
    mainClass.set("com.makeramen.merfolk.cli.MainKt")
}

dependencies {
    implementation(project(":merfolk-core"))
    testImplementation(libs.kotlin.test)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// JUnit 6 runs on Java 17 or newer: the tests, never published, compile for 17 (so their classpaths ask
// for JUnit's Java 17 variants); the command line itself stays on Java 11, as the core does.
tasks.named<JavaCompile>("compileTestJava") {
    sourceCompatibility = JavaVersion.VERSION_17.toString()
    targetCompatibility = JavaVersion.VERSION_17.toString()
}
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileTestKotlin") {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

// The shared cases both command lines run (conformance/cli/README.md).
val cliDir: File = rootDir.resolve("../conformance/cli").normalize()
val repoDir: File = rootDir.resolve("..").normalize()

tasks.test {
    useJUnitPlatform()
    inputs.dir(cliDir).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("cliCases")
    systemProperty("merfolk.cliDir", cliDir.absolutePath)
    // -Pmerfolk.regenCli rewrites the cases' expected output from this command line.
    if (providers.gradleProperty("merfolk.regenCli").isPresent) {
        systemProperty("merfolk.regenCli", "true")
        outputs.upToDateWhen { false }
    }
    testLogging {
        showStandardStreams = true
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// One jar to run with `java -jar`: this module, the core and the Kotlin standard library, with merfolk's
// licences and third-party notices in META-INF/ (the standard library's own licence files come with it).
val cliJar = tasks.register<Jar>("cliJar") {
    description = "Builds the self-contained merfolk command-line jar."
    group = "build"
    archiveFileName.set("merfolk-cli.jar")
    manifest {
        attributes(
            "Main-Class" to "com.makeramen.merfolk.cli.MainKt",
            "Implementation-Title" to "merfolk",
            "Implementation-Version" to project.version.toString(),
        )
    }
    from(sourceSets.main.get().output)
    val runtime = configurations.runtimeClasspath
    dependsOn(runtime)
    from({ runtime.get().filter { it.name.endsWith(".jar") }.map { zipTree(it) } }) {
        // Each jar's own manifest and signatures belong to that jar, not to this one.
        exclude("META-INF/MANIFEST.MF", "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/versions/9/module-info.class", "module-info.class")
    }
    from(repoDir) {
        include("LICENSE-MIT", "LICENSE-APACHE", "THIRD_PARTY_NOTICES.md")
        into("META-INF/merfolk")
    }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

tasks.named("assemble") { dependsOn(cliJar) }
