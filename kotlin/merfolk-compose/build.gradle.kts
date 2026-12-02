// The Mermaid() composable, drawing through merfolk-android's measurer and renderer.
plugins {
    alias(libs.plugins.android.library)
    id("merfolk.publishing")
    alias(libs.plugins.kover)
    id("merfolk.android-abi")
    alias(libs.plugins.kotlin.compose)
    id("merfolk.goldens")
}

description = "merfolk for Jetpack Compose: the Mermaid() composable."

// merfolk-android's immutable classes, stable to this module's composables (the file says why).
composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
}

android {
    namespace = "com.makeramen.merfolk.compose"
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
    // The golden-image test runs Compose on Robolectric, which needs the test manifest's activity.
    testOptions { unitTests.isIncludeAndroidResources = true }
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
    // Apps on Kotlin 2.1 or newer can use the published modules (gradle/libs.versions.toml, kotlin-floor).
    coreLibrariesVersion = libs.versions.kotlin.floor.get()
    // The public API listing in api/, checked by `check`; `./gradlew updateKotlinAbi` rewrites it.
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation {
        binariesSource.set(org.jetbrains.kotlin.gradle.dsl.abi.BinariesSource.MAIN_COMPILATION)
        referenceDumpDir.set(layout.projectDirectory.dir("api"))
        // Compose compiler output, named by hash: not API.
        filters { exclude { byNames.add("com.makeramen.merfolk.compose.ComposableSingletons**") } }
    }
    compilerOptions {
        languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_1)
        apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_1)
        // Kotlin warns that 2.1 is deprecated; it is the floor on purpose (kotlin-floor).
        freeCompilerArgs.add("-Xsuppress-version-warnings")
        // Mermaid() draws with merfolk-android's measurer, renderer, streaming session and render loop
        // (MermaidRenderLoop, shared with MermaidView; internal tier) and offers the hoisted state (preview tier).
        optIn.add("com.makeramen.merfolk.core.MerfolkPreview")
        optIn.add("com.makeramen.merfolk.core.MerfolkInternal")
    }
}

// GestureSequenceTest's count and first seed (docs/testing.md): a run with others is not up to date.
tasks.withType<Test>().configureEach {
    inputs.property("gestureSequences", providers.environmentVariable("MERFOLK_GESTURE_SEQUENCES").orElse(""))
    inputs.property("gestureSeed", providers.environmentVariable("MERFOLK_GESTURE_SEED").orElse(""))
}

dependencies {
    api(project(":merfolk-android"))
    // Modifier and Dp are in Mermaid()'s signature, so Compose UI is part of the API.
    api(platform(libs.compose.bom))
    api(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.androidx.core)
    implementation(libs.kotlinx.coroutines.android)

    // The golden-image test (src/test/.../golden; docs/testing.md, "Golden images").
    testImplementation(testFixtures(project(":merfolk-core")))
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
    debugImplementation(libs.compose.ui.test.manifest)
}
