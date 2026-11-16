// StaticLayout measurer, android.graphics.Canvas renderer and MermaidView (later steps).
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.makeramen.merfolk.android"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        minSdk = 24
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    api(project(":merfolk-core"))
    implementation(libs.androidx.core)
    implementation(libs.androidx.customview)
}
