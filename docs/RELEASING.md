# Releasing

How to cut a release later. Nothing has been released yet.

- **Date**: 2026-11-21T19:10-08:00 (first version: publishing set up, no release)
- **Revised**: 2026-11-21T20:08-08:00 (Dokka for merfolk-core's javadoc jar; Kotlin 2.1 floor)
- **Revised**: 2026-11-21T20:53-08:00 (Android floor: compileSdk 35 and AGP 8.6, androidx.core 1.16 and Compose 1.11)
- **Revised**: 2026-11-22T13:30-08:00 (an AGP 8.6 app built against merfolk; kotlinx-coroutines back to 1.10.2 for the Kotlin floor)
- **Revised**: 2026-11-27T16:32-08:00 (stage-aware CI: the publishing dry run is in the Android modules job; protecting main once public; an API 24 device run before a release)

One version number covers both languages: the Maven version of the Kotlin modules and the git tag that SwiftPM reads are the same.

## What gets published

| Where | What | How |
|---|---|---|
| Maven Central | `com.makeramen:merfolk-core` (jar), `merfolk-android` and `merfolk-compose` (AARs), each with sources and javadoc jars, a POM and Gradle module metadata, signed | `kotlin/build-logic/src/main/kotlin/merfolk.publishing.gradle.kts` |
| SwiftPM | products `MerfolkCore`, `MerfolkUIKit`, `MerfolkSwiftUI` | a git tag on this repository; `Package.swift` is at the root |

The version is set once, in `kotlin/gradle.properties` (`version=`). Every javadoc jar holds Dokka HTML: `merfolk-core`'s from the Dokka Gradle plugin (`./gradlew :merfolk-core:dokkaGeneratePublicationHtml` writes the same pages to `kotlin/merfolk-core/build/dokka/html` to read locally), the AARs' from the Android Gradle plugin.

The published modules compile at Kotlin language and API version 2.1 and depend on that standard library (`kotlin-floor` in `kotlin/gradle/libs.versions.toml`), so apps on Kotlin 2.1 or newer can use them; the build itself uses the newest Kotlin. Raise the floor only on purpose, and note it in the CHANGELOG.

The Android floor works the same way. The AARs declare `minCompileSdk` 35, and they depend on androidx.core 1.16.0 (core-ktx) and the Compose BOM 2026.06.01 (Compose 1.11.4): the newest that apps on `compileSdk` 35 and Android Gradle plugin 8.6 can use. Every AAR on the published modules' runtime classpath asks for `compileSdk` 35 at most and AGP 8.6 at most (read from their AAR metadata on 2026-11-21; androidx.core 1.17 asks for 36, Compose 1.12 for 37 and AGP 9.1). kotlinx-coroutines stays at 1.10.2, the newest that depends on a 2.1 standard library: 1.11.0 pulls in kotlin-stdlib 2.2.20, which lifted every app above the Kotlin floor and made R8 in AGP 8.6 warn that it cannot read the Kotlin metadata. The build itself compiles against the newest SDK (37.1).

**Checked with a floor app** on 2026-11-22 ([performance and compatibility note](research/2026-11-22-performance.md)): a throwaway app on Gradle 8.10.2, AGP 8.6.0, Kotlin 2.1.0, `compileSdk` 35, `minSdk` 24 and the Compose BOM 2024.12.01, against `publishToMavenLocal` output, builds debug and R8-minified release (no rules of its own) and draws every family with `Mermaid()` and `MermaidView` on API 36 and API 24 emulators. Its runtime classpath resolves kotlin-stdlib 2.1.21. Rerun it before a release that changes a dependency.

## One-time setup

1. A [Maven Central Portal](https://central.sonatype.com) account, with the `com.makeramen` namespace verified (a DNS TXT record on makeramen.com), and a user token for uploads.
2. A GPG signing key, its public half sent to a key server (`gpg --keyserver keyserver.ubuntu.com --send-keys <id>`).
3. Keep the key and the token out of the repository: in `~/.gradle/gradle.properties` or CI secrets. The build signs only when it sees one of these Gradle properties:
   - `signingInMemoryKey` (the ASCII-armoured secret key, for example `gpg --armor --export-secret-keys <id>`), with `signingInMemoryKeyId` and `signingInMemoryKeyPassword` as needed. In CI, pass them as `ORG_GRADLE_PROJECT_signingInMemoryKey` and so on.
   - or Gradle's own `signing.keyId`, `signing.password` and `signing.secretKeyRingFile`.

## Cutting a release

1. **Prepare** on a branch: set `version=X.Y.Z` (no `-SNAPSHOT`) in `kotlin/gradle.properties`; rename the CHANGELOG's Unreleased section to `X.Y.Z (date)`; update the versions in README.md's install snippets (Gradle coordinates, SwiftPM `from: "X.Y.Z"`).
2. **Check**: `cd kotlin && ./gradlew check`, `swift test`, `tools/swift-api-dump.sh --check`, `bash tools/check-float-ops.sh`, and the iOS Simulator build; a full CI run on the release branch (the `full-ci` label); and the instrumented tests on an API 24 emulator, the minSdk CI does not cover (docs/testing.md, "Android instrumented tests"). For a minor or major release, read the diff of `kotlin/*/api/` and `swift/api/` since the last tag: it is the API change list.
3. **Merge** to main, then tag that commit and push the tag: `git tag -a X.Y.Z -m "merfolk X.Y.Z" && git push origin X.Y.Z`. Use the bare version (`0.1.0`, not `v0.1.0`) so SwiftPM's version rules read it. **The tag is the SwiftPM release**; nothing else is needed for Swift. (Optionally, add the repository to the Swift Package Index once.)
4. **Maven Central**, from the tagged commit, with the signing key set:

   ```sh
   cd kotlin
   rm -rf build/staging-deploy
   ./gradlew publishAllPublicationsToStagingRepository   # signed files and checksums in build/staging-deploy
   (cd build/staging-deploy && zip -r ../central-bundle.zip . -x '*maven-metadata*')
   ```

   Upload `build/central-bundle.zip` on the Portal ("Publish Component"), or with the [Portal API](https://central.sonatype.org/publish/publish-portal-api/):

   ```sh
   curl --fail -H "Authorization: Bearer $(printf '%s:%s' "$TOKEN_USER" "$TOKEN_PASS" | base64)" \
     -F bundle=@build/central-bundle.zip \
     "https://central.sonatype.com/api/v1/publisher/upload?publishingType=USER_MANAGED"
   ```

   The Portal validates the bundle (POMs, signatures, checksums, sources and javadoc jars). Check the deployment there, then press Publish. It reaches Maven Central within about 30 minutes, and cannot be withdrawn.
5. **After**: create a GitHub release from the tag with the CHANGELOG section; set `version` to the next `-SNAPSHOT` and add an empty Unreleased section to the CHANGELOG.

## Checking the publishing setup without releasing

- `cd kotlin && ./gradlew publishToMavenLocal` puts `0.1.0-SNAPSHOT` (unsigned) in `~/.m2`, for a test app that adds `mavenLocal()`.
- CI runs `publishAllPublicationsToStagingRepository`, unsigned, in the Android modules job (every push to main, and pull requests that touch the Android modules, the Kotlin ABI dump or the build), so a break in the POMs or artifacts shows before a release.

## Protecting main once the repository is public

The list of CI checks to make required, and why the stage map's own check matters most, is in [docs/testing.md](testing.md), "Protecting main once the repository is public". Nothing in the repository's settings is changed yet.
