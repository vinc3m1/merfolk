// StaticLayout measurer, android.graphics.Canvas renderer and MermaidView.
plugins {
    alias(libs.plugins.android.library)
    id("merfolk.publishing")
    id("merfolk.android-abi")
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
        // Apps need compileSdk 37 (androidx.core and Compose need it too), not this module's 37.1.
        aarMetadata { minCompileSdk = 37 }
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
    // The public API listing in api/, checked by `check`; `./gradlew updateKotlinAbi` rewrites it.
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation {
        binariesSource.set(org.jetbrains.kotlin.gradle.dsl.abi.BinariesSource.MAIN_COMPILATION)
        referenceDumpDir.set(layout.projectDirectory.dir("api"))
    }
    compilerOptions {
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

    testImplementation(libs.junit4)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.junit4)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
