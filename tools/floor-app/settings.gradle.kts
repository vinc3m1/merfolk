// The floor app (docs/testing.md, "Floor app"): an app at the oldest toolchain merfolk supports, built
// with R8 against the published modules. A Gradle build of its own, on Gradle 8.10.2, Android Gradle
// plugin 8.6.0 and Kotlin 2.1.0 (README.md, "Install"); never part of the build in kotlin/.
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

// merfolk comes from the staging repository that `./gradlew publishAllPublicationsToStagingRepository`
// writes in kotlin/ (tools/floor-app/check.sh runs it), or from another Maven repository given as
// -PmerfolkRepo=<path>, such as ~/.m2/repository after publishToMavenLocal.
val merfolkRepo: String = providers.gradleProperty("merfolkRepo").orNull
    ?: settingsDir.resolve("../../kotlin/build/staging-deploy").canonicalPath

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven {
            name = "merfolk"
            url = uri(merfolkRepo)
            content { includeGroup("com.makeramen") }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "merfolk-floor-app"
include(":app")
