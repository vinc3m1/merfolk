// Maven publishing for merfolk-core, merfolk-android and merfolk-compose (docs/RELEASING.md).
//
// A module applies this plugin and sets `description`; an Android library also turns on its
// `release` component with sources and javadoc jars, and the JVM core its sources and javadoc jars.
// Group and version come from gradle.properties.
//
// Publications are signed only when a signing key is given as a Gradle property, never from the
// repo: `signingInMemoryKey` (ASCII-armoured secret key) with optional `signingInMemoryKeyId` and
// `signingInMemoryKeyPassword` (for example as ORG_GRADLE_PROJECT_signingInMemoryKey in CI), or
// Gradle's own `signing.keyId`, `signing.password` and `signing.secretKeyRingFile`.
plugins {
    `maven-publish`
    signing
}

publishing {
    repositories {
        // A local Maven repository laid out as a Maven Central Portal bundle (docs/RELEASING.md).
        maven {
            name = "staging"
            url = uri(rootProject.layout.buildDirectory.dir("staging-deploy"))
        }
    }
    publications.withType<MavenPublication>().configureEach {
        artifactId = project.name
        pom {
            name.set(project.name)
            description.set(provider { project.description ?: project.name })
            url.set("https://github.com/vinc3m1/merfolk")
            inceptionYear.set("2026")
            licenses {
                license {
                    name.set("MIT License")
                    url.set("https://opensource.org/licenses/MIT")
                    distribution.set("repo")
                }
                license {
                    name.set("Apache License, Version 2.0")
                    url.set("https://www.apache.org/licenses/LICENSE-2.0")
                    distribution.set("repo")
                }
            }
            developers {
                developer {
                    id.set("vinc3m1")
                    name.set("Vince Mi")
                    url.set("https://github.com/vinc3m1")
                }
            }
            scm {
                url.set("https://github.com/vinc3m1/merfolk")
                connection.set("scm:git:https://github.com/vinc3m1/merfolk.git")
                developerConnection.set("scm:git:ssh://git@github.com/vinc3m1/merfolk.git")
            }
        }
    }
}

// One publication per module, from its software component once that exists: `java` for the JVM
// core, `release` for the Android libraries.
components.matching { it.name == "java" || it.name == "release" }.all {
    val component = this
    publishing.publications.create<MavenPublication>("maven") { from(component) }
}

val inMemoryKey = providers.gradleProperty("signingInMemoryKey")
if (inMemoryKey.isPresent || providers.gradleProperty("signing.keyId").isPresent) {
    signing {
        if (inMemoryKey.isPresent) {
            useInMemoryPgpKeys(
                providers.gradleProperty("signingInMemoryKeyId").orNull,
                inMemoryKey.get(),
                providers.gradleProperty("signingInMemoryKeyPassword").orNull ?: "",
            )
        }
        sign(publishing.publications)
    }
}
