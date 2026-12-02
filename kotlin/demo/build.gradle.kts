// Sample Android app: sample flowcharts drawn by MermaidView and by the Mermaid() composable.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// -Pmerfolk.baselineProfile (tools/baseline-profile/baseline-profile.sh): the release build is signed
// with the debug key, so it installs, and is the instrumented tests' target. A debuggable app runs none
// of the code compiled from a profile, and ART records a profile a build can use only from an app that
// is neither debuggable nor minified, which the release build is.
val baselineProfileBuild = providers.gradleProperty("merfolk.baselineProfile").isPresent

android {
    if (baselineProfileBuild) {
        testBuildType = "release"
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("debug")
    }
    namespace = "com.makeramen.merfolk.demo"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        applicationId = "com.makeramen.merfolk.demo"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(project(":merfolk-compose"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.recyclerview)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.junit4)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.kotlinx.coroutines.android)
    debugImplementation(libs.compose.ui.test.manifest)
    // The Compose tests' empty activity, in the release build the profile is recorded from.
    if (baselineProfileBuild) releaseImplementation(libs.compose.ui.test.manifest)
}
