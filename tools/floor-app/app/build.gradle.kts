// A minimal app with both views, Mermaid() (Compose) and MermaidView (Views), at merfolk's floors:
// compileSdk 35, minSdk 24, Compose 1.11.4 (BOM 2026.06.01). The release build runs R8 with the
// default optimising rules and no rules of the app's own: merfolk promises apps need none
// (README.md, "Install"), and tools/floor-app/check.sh fails on any R8 warning or error.
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The version kotlin/ publishes (kotlin/gradle.properties), unless -PmerfolkVersion says otherwise.
val merfolkVersion: String = providers.gradleProperty("merfolkVersion").orNull
    ?: Properties().apply { rootDir.resolve("../../kotlin/gradle.properties").reader().use { load(it) } }
        .getProperty("version")

android {
    namespace = "com.makeramen.merfolk.floor"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.makeramen.merfolk.floor"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Signed with the debug key, so the release build installs on an emulator.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

// Kotlin 2.3 makes the old kotlinOptions DSL an error.
kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
}

dependencies {
    implementation("com.makeramen:merfolk-android:$merfolkVersion")
    implementation("com.makeramen:merfolk-compose:$merfolkVersion")
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.foundation:foundation")
    // The newest activity-compose for compileSdk 35 (1.11 asks for 36).
    implementation("androidx.activity:activity-compose:1.10.1")
}
