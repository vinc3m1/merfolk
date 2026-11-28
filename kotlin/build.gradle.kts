// Plugins are declared here once, with versions from gradle/libs.versions.toml, and applied per module.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.dokka) apply false
    // Code coverage (docs/testing.md): `./gradlew koverXmlReport koverHtmlReport` merges the modules'
    // unit test coverage into build/reports/kover/.
    alias(libs.plugins.kover)
}

dependencies {
    kover(project(":merfolk-core"))
    kover(project(":merfolk-android"))
    kover(project(":merfolk-compose"))
}
