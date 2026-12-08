# Releasing

How to cut a release. Nothing has been released yet.

- **Date**: 2026-11-21T19:10-08:00 (first version: publishing set up, no release)
- **Revised**: 2026-11-21T20:08-08:00 (Dokka for merfolk-core's javadoc jar; Kotlin 2.1 floor)
- **Revised**: 2026-11-21T20:53-08:00 (Android floor: compileSdk 35 and AGP 8.6, androidx.core 1.16 and Compose 1.11)
- **Revised**: 2026-11-22T13:30-08:00 (an AGP 8.6 app built against merfolk; kotlinx-coroutines back to 1.10.2 for the Kotlin floor)
- **Revised**: 2026-11-27T16:32-08:00 (stage-aware CI: the publishing dry run is in the Android modules job; protecting main once public; an API 24 device run before a release)
- **Revised**: 2026-11-27T22:30-08:00 (the licences and notices in every archive; `tools/release/check-bundle.py`; the tag-triggered release workflow; the signed dry run; API docs)
- **Revised**: 2026-12-02T01:40-08:00 (`androidx.profileinstaller` 1.4.1, a runtime dependency of merfolk-android, among the Android floors)
- **Revised**: 2026-12-02T03:35-08:00 (the floor app is `tools/floor-app`, built with R8 in CI)
- **Revised**: 2026-12-08T00:30-08:00 (Kotlin 2.3 floor, from 2.1, for the Kotlin 2.5 compiler; AGP 8.13.2 floor, from 8.6, whose R8 reads Kotlin 2.3 metadata)

One version number covers both languages: the Maven version of the Kotlin modules and the git tag that SwiftPM reads are the same.

## What gets published

| Where | What | How |
|---|---|---|
| Maven Central | `com.makeramen:merfolk-core` (jar), `merfolk-android` and `merfolk-compose` (AARs), each with sources and javadoc jars, a POM and Gradle module metadata, signed | `kotlin/build-logic/src/main/kotlin/merfolk.publishing.gradle.kts`; uploaded by `.github/workflows/release.yml` |
| SwiftPM | products `MerfolkCore`, `MerfolkUIKit`, `MerfolkSwiftUI` | a git tag on this repository; `Package.swift` is at the root |
| GitHub | a release for the tag, its notes the CHANGELOG section | `.github/workflows/release.yml` |

The version is set once, in `kotlin/gradle.properties` (`version=`). Every javadoc jar holds Dokka HTML: `merfolk-core`'s from the Dokka Gradle plugin, the AARs' from the Android Gradle plugin (section "API documentation" below).

**Licences and notices in every archive.** Every published jar and AAR, the sources and javadoc jars included, carries `META-INF/merfolk/LICENSE-MIT`, `META-INF/merfolk/LICENSE-APACHE` and `META-INF/merfolk/THIRD_PARTY_NOTICES.md`, byte for byte the files at the repository root (the publishing plugin adds them). merfolk ports MIT, BSD and ISC licensed code (Mermaid, Pele, khroma, marked, js-yaml, dayjs, d3, d3-sankey, V8, js-sequence-diagrams), and those licences ask that their notices travel with every copy. They sit in a folder of merfolk's own so that the core jar's copies, which an app merges into its APK (about 13 KB compressed), never clash with another library's `META-INF/LICENSE-*`; the AARs carry them at the AAR's top level, which apps do not merge. Swift packages have no such place: the README's "Licences and acknowledgements" tells app developers what to show.

The published modules compile at Kotlin language and API version 2.3 and depend on that standard library (`kotlin-floor` in `kotlin/gradle/libs.versions.toml`, 2.3.21), so apps on Kotlin 2.3 or newer can use them; the build itself uses the newest Kotlin. The floor is the oldest language version the build's compiler takes without a deprecation warning: Kotlin 2.5 rejects 2.1 and warns on 2.2 (raised from 2.1 on 2026-12-07, [decision](decisions/0012-kotlin-2-3-floor.md)). Raise the floor only on purpose, and note it in the CHANGELOG.

The Android floor works the same way. The AARs declare `minCompileSdk` 35, and they depend on androidx.core 1.16.0 (core-ktx) and the Compose BOM 2026.06.01 (Compose 1.11.4): the newest that apps on `compileSdk` 35 can use. Apps need Android Gradle plugin 8.13.2 or newer: its R8 (8.13.19) is the first that reads the Kotlin 2.3 metadata of merfolk and its standard library ([Google's Kotlin and R8 version table](https://developer.android.com/studio/build/kotlin-d8-r8-versions)). With AGP 8.6.0, and with 8.13.0 (R8 8.13.6), R8 warns that it cannot parse that metadata (found with the floor app on 2026-12-08); 8.13.1 brings R8 8.13.17. merfolk-android also depends on `androidx.profileinstaller` 1.4.1 at runtime only, for its Baseline Profile (it asks for `compileSdk` 34, and its own dependencies are those androidx.core already brings, at the same versions; added 2026-12-02). Every AAR on the published modules' runtime classpath asks for `compileSdk` 35 at most and AGP 8.6 at most, below today's AGP floor (read from their AAR metadata on 2026-11-21; androidx.core 1.17 asks for 36, Compose 1.12 for 37 and AGP 9.1). kotlinx-coroutines, a runtime dependency, must not depend on a standard library newer than the Kotlin floor. It is at 1.10.2, the newest on a 2.1 standard library, from when the floor was 2.1 (1.11.0 pulls in kotlin-stdlib 2.2.20, which lifted every app above that floor and made R8 in AGP 8.6 warn that it cannot read the Kotlin metadata); with the 2.3 floor, raising it is a choice, not a floor. The build itself compiles against the newest SDK (37.1). Dependabot is told to leave these floors alone (`.github/dependabot.yml`).

**Checked with a floor app** on 2026-11-22 ([performance and compatibility note](research/2026-11-22-performance.md)): a throwaway app on Gradle 8.10.2, AGP 8.6.0, Kotlin 2.1.0, `compileSdk` 35, `minSdk` 24 and the Compose BOM 2024.12.01, against `publishToMavenLocal` output, builds debug and R8-minified release (no rules of its own) and draws every family with `Mermaid()` and `MermaidView` on API 36 and API 24 emulators. Its runtime classpath resolves kotlin-stdlib 2.1.21. Since 2026-12-02 that app is `tools/floor-app`, with `Mermaid()` and `MermaidView` ([docs/testing.md](testing.md), "The floor app"): CI builds it with R8 against the published modules on every change to the Android modules or the core and fails on any R8 warning, after it caught an API 36 class in merfolk-android that stopped every app's R8 at `compileSdk` 35. On 2026-12-08 the floor moved to Gradle 8.13, AGP 8.13.2 and Kotlin 2.3.0 (the Kotlin 2.3 floor above); that app builds there with R8 and no warning, and its runtime classpath resolves kotlin-stdlib 2.3.21. Before a release, also install its release build on API 24 and API 36 emulators and see it draw.

## One-time setup

Nothing here is done yet; the release workflow does nothing until it is.

1. A [Maven Central Portal](https://central.sonatype.com) account, with the `com.makeramen` namespace verified (a DNS TXT record on makeramen.com), and a user token for uploads (Account, Generate User Token: a username and a password).
2. A GPG signing key for releases, its public half sent to a key server (`gpg --keyserver keyserver.ubuntu.com --send-keys <id>`; the Portal checks signatures against the public key servers).
3. Repository secrets (Settings, Secrets and variables, Actions), read only by `.github/workflows/release.yml`:

   | Secret | What |
   |---|---|
   | `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_PASSWORD` | the Portal user token's two halves |
   | `SIGNING_KEY` | the ASCII-armoured secret key: `gpg --armor --export-secret-keys <id>` |
   | `SIGNING_KEY_ID` | optional: the key's last 8 hex digits, when the export holds more than one key |
   | `SIGNING_KEY_PASSWORD` | optional: its passphrase |

   Consider a GitHub environment with required reviewers for these secrets once more than one person can push tags.
4. For local signing, keep the key out of the repository: `~/.gradle/gradle.properties` or the environment. The build signs only when it sees one of these Gradle properties:
   - `signingInMemoryKey` (the ASCII-armoured secret key), with `signingInMemoryKeyId` and `signingInMemoryKeyPassword` as needed (as environment variables: `ORG_GRADLE_PROJECT_signingInMemoryKey` and so on);
   - or Gradle's own `signing.keyId`, `signing.password` and `signing.secretKeyRingFile`.

## Cutting a release

1. **Prepare** on a branch: set `version=X.Y.Z` (no `-SNAPSHOT`) in `kotlin/gradle.properties`; rename the CHANGELOG's `## Unreleased` heading to `## X.Y.Z (date)` and make sure it reads as release notes (the workflow posts it as the GitHub release's text); update the versions in README.md's install snippets (Gradle coordinates, SwiftPM `from: "X.Y.Z"`). For 0.1.0, also drop the README's build-from-source stopgaps: the "not yet released" status note, "use version `0.1.0-SNAPSHOT`" with `mavenLocal()` in the Android install sentence, and "use `branch: "main"`" in the iOS one.
2. **Check**: `cd kotlin && ./gradlew check`, `swift test`, `tools/swift-api-dump.sh --check`, `bash tools/check-float-ops.sh`, and the iOS Simulator build; a full CI run on the release branch (the `full-ci` label); the instrumented tests on an API 24 emulator, which CI does not cover (docs/testing.md, "Android instrumented tests"); and a dry run of the release workflow on the branch (below). For a minor or major release, read the diff of `kotlin/*/api/` and `swift/api/` since the last tag: it is the API change list, and every change in it should be in the CHANGELOG section.
3. **Merge** to main, then tag that commit and push the tag: `git tag -a X.Y.Z -m "merfolk X.Y.Z" && git push origin X.Y.Z`. Use the bare version (`0.1.0`, not `v0.1.0`) so SwiftPM's version rules read it. **The tag is the SwiftPM release**; nothing else is needed for Swift. (Optionally, add the repository to the Swift Package Index once.)
4. **The workflow** (`.github/workflows/release.yml`, on the tag) checks that the tag is on main, equals `version=` and has a CHANGELOG section; builds the publications signed; runs `tools/release/check-bundle.py --signed --version X.Y.Z` (every module's POM, module metadata, jar or AAR, sources and javadoc jars, checksums and signatures, verified with gpg, the POM fields the Portal requires, the licence files in every archive); zips the bundle; uploads it to the Portal as a `USER_MANAGED` deployment and waits until the Portal has validated it; creates the GitHub release with the CHANGELOG section as its notes (relative links made absolute at the tag); and keeps the bundle and the notes as the run's artifact.
5. **Publish on the Portal**: Deployments, the `merfolk-X.Y.Z` deployment, Publish. It reaches Maven Central within about 30 minutes and cannot be withdrawn. Until then the deployment can be dropped, and a broken release fixed with a new patch version (a tag that was pushed stays a SwiftPM release; do not move it).
6. **After**: set `version` to the next `-SNAPSHOT` and add an empty `## Unreleased` section to the CHANGELOG.

### Without the workflow

From the tagged commit, with the signing key set as above:

```sh
cd kotlin
rm -rf build/staging-deploy
./gradlew publishAllPublicationsToStagingRepository   # signed files and checksums in build/staging-deploy
python3 ../tools/release/check-bundle.py --signed --version X.Y.Z
(cd build/staging-deploy && zip -r ../central-bundle.zip . -x '*maven-metadata*')
```

Upload `build/central-bundle.zip` on the Portal ("Publish Component"), or with the [Portal API](https://central.sonatype.org/publish/publish-portal-api/):

```sh
curl --fail -H "Authorization: Bearer $(printf '%s:%s' "$TOKEN_USER" "$TOKEN_PASS" | base64)" \
  --form bundle=@build/central-bundle.zip \
  "https://central.sonatype.com/api/v1/publisher/upload?publishingType=USER_MANAGED"
```

Then create the GitHub release by hand: `gh release create X.Y.Z --verify-tag --title "merfolk X.Y.Z" --notes-file <(python3 tools/release/release-notes.py X.Y.Z)`.

## Dry runs

### In CI

Run the Release workflow by hand (Actions, "Release", "Run workflow", on any branch). It builds the publications as a release would (signed when `SIGNING_KEY` exists, unsigned otherwise), runs the same bundle check, prints the release notes of the version being prepared (or of the Unreleased section) in the run summary, and keeps `central-bundle.zip` and `notes.md` as the run's artifact. It never uploads to the Portal and never creates a release: only a pushed tag does. Download the artifact and read the bundle's file list before the real tag.

Every pull request that touches the Android modules or the build also runs the unsigned publishing dry run and the bundle check in the Android modules job of `ci.yml`.

### Locally, signed, with a throwaway key

This checks the signing set-up and the bundle without touching the real key. Run from the repository root; the key lives in a temporary keyring and expires in a day.

```sh
export GNUPGHOME=$(mktemp -d)   # gpg's socket path must be short: mktemp's default folder is fine on macOS and Linux
gpg --batch --pinentry-mode loopback --passphrase dryrun \
  --quick-generate-key 'merfolk dry run <dry-run@example.invalid>' rsa3072 sign 1d
KEY_ID=$(gpg --list-keys --with-colons | awk -F: '/^pub/ { print substr($5, 9); exit }')
export ORG_GRADLE_PROJECT_signingInMemoryKey="$(gpg --batch --pinentry-mode loopback --passphrase dryrun --armor --export-secret-keys "$KEY_ID")"
export ORG_GRADLE_PROJECT_signingInMemoryKeyId=$KEY_ID ORG_GRADLE_PROJECT_signingInMemoryKeyPassword=dryrun

(cd kotlin && rm -rf build/staging-deploy && ./gradlew publishAllPublicationsToStagingRepository)
python3 tools/release/check-bundle.py --signed        # verifies every .asc against the temporary keyring
(cd kotlin/build/staging-deploy && zip -qr ../central-bundle.zip . -x '*maven-metadata*')
unzip -l kotlin/build/central-bundle.zip
python3 tools/release/release-notes.py Unreleased      # the notes the GitHub release would get

unset ORG_GRADLE_PROJECT_signingInMemoryKey ORG_GRADLE_PROJECT_signingInMemoryKeyId ORG_GRADLE_PROJECT_signingInMemoryKeyPassword
rm -rf "$GNUPGHOME"; unset GNUPGHOME
```

`check-bundle` should end with `3 modules, 9 archives with the licences and notices, signed and verified: OK`. Do not upload this bundle: the Portal rejects keys that are not on a public key server, and the version is a snapshot. Done on 2026-11-27 with this procedure: 9 archives and 15 signatures (the POM, the module metadata and the three archives of each module), all verified; the bundle held 98 files.

## API documentation

For hosting later (GitHub Pages, say); nothing is hosted yet.

| | Command | Output |
|---|---|---|
| Kotlin, merfolk-core (Dokka) | `cd kotlin && ./gradlew :merfolk-core:dokkaGeneratePublicationHtml` | `kotlin/merfolk-core/build/dokka/html/` |
| Kotlin, merfolk-android and merfolk-compose | `cd kotlin && ./gradlew :merfolk-android:javaDocReleaseJar :merfolk-compose:javaDocReleaseJar` (the Android Gradle plugin runs Dokka, in Javadoc's layout) | `kotlin/<module>/build/intermediates/java_doc_dir/release/javaDocReleaseGeneration/` (and the javadoc jar) |
| Swift, all three modules (DocC) | `xcodebuild docbuild -scheme Merfolk-Package -destination 'generic/platform=iOS Simulator' -derivedDataPath .build/docc` | `.build/docc/Build/Products/Debug-iphonesimulator/MerfolkCore.doccarchive`, `MerfolkUIKit.doccarchive`, `MerfolkSwiftUI.doccarchive` (it also makes archives for the bench, fuzz and Pele-differential tools: leave those out) |
| Swift, a static site from an archive | `mkdir -p .build/docc-site && $(xcrun --find docc) process-archive transform-for-static-hosting <Module>.doccarchive --output-path .build/docc-site/<module> --hosting-base-path merfolk/<module>` (the output's parent folder must exist) | a folder for any static host |

The DocC commands need no package plugin (merfolk adds no dependency for its docs). Checked on 2026-11-27 with Xcode 27.2: the build passes, with warnings for a few symbol links in the doc comments that DocC cannot resolve. A Pages workflow would run these on a tag and publish `kotlin/merfolk-core/build/dokka/html` and the DocC sites side by side.

## Going public

Nothing in the repository's settings is changed yet. When the repository goes public:

1. **Turn on private vulnerability reporting** (Settings, Code security, Private vulnerability reporting). SECURITY.md and the issue chooser's "Report a security vulnerability" link (`.github/ISSUE_TEMPLATE/config.yml`, `/security/advisories/new`) send reporters there, and it is off by default; until it is on, the link leads nowhere and reporters fall back to the maintainer's profile contact.
2. **Protect main**: the list of CI checks to make required, and why the stage map's own check matters most, is in [docs/testing.md](testing.md), "Protecting main once the repository is public".
