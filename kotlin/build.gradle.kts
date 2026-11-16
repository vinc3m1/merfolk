// Plugins are declared here once, with versions from gradle/libs.versions.toml, and applied per module.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

allprojects {
    group = "com.makeramen"
    version = "0.1.0-SNAPSHOT"
}
