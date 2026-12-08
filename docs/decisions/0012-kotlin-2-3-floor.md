# 0012 — Kotlin 2.3 floor for the published Kotlin modules

- **Status**: Accepted
- **Date**: 2026-12-08T00:30-08:00
- **Source**: the owner's decision of 2026-12-07 to drop the Kotlin 2.1 floor, when Dependabot proposed Kotlin 2.5.0 for the build.

## Context

`merfolk-core`, `merfolk-android` and `merfolk-compose` compiled at Kotlin language and API version 2.1 and depended on kotlin-stdlib 2.1.21 (`kotlin-floor` in `kotlin/gradle/libs.versions.toml`), so apps on Kotlin 2.1 or newer could use them. The build itself ran Kotlin 2.4.21, which warned that 2.1 is deprecated; the build silenced that with `-Xsuppress-version-warnings`.

Kotlin 2.5.0 no longer takes 2.1. Checked with the 2.5.0 command-line compiler on 2026-12-08, `-language-version` and `-api-version` set together:

| Version | Kotlin 2.5.0 says |
|---|---|
| 2.0, 2.1 | error: no longer supported; use version 2.2 or greater |
| 2.2 | warning: deprecated, support will be removed; update to 2.3 |
| 2.3, 2.4, 2.5 | nothing |

## Decision

1. **The floor is Kotlin 2.3**, the oldest version Kotlin 2.5 compiles without a deprecation warning. The published modules compile at language and API version 2.3 and depend on kotlin-stdlib 2.3.21, the last 2.3 release. `-Xsuppress-version-warnings` is gone.
2. **The Android Gradle plugin floor follows it, to 8.13.2** (was 8.6). R8 must read Kotlin 2.3 metadata, merfolk's and its standard library's, and it does from R8 8.13.19 ([Google's Kotlin and R8 version table](https://developer.android.com/studio/build/kotlin-d8-r8-versions)), which AGP 8.13.2 is the first to bring. The floor app showed it on 2026-12-08: with AGP 8.6.0, and with 8.13.0 (R8 8.13.6), R8 warns that it cannot parse the Kotlin metadata; with 8.13.2 it builds with no warning. AGP 8.13 needs Gradle 8.13.
3. **The floor app moves with them**: Gradle 8.13, AGP 8.13.2, Kotlin 2.3.0 (`tools/floor-app`, the "Floor app" CI job). `compileSdk` 35, `minSdk` 24, Compose 1.11.4 and androidx.core 1.16.0 are unchanged.

## Consequences

- **Apps need Kotlin 2.3 and AGP 8.13.2 or newer** (README, "Install"; CHANGELOG). An app on Kotlin 2.1 cannot use merfolk any more: a compiler reads metadata at most one version ahead of its own. Kotlin 2.2 is not supported: such an app's compiler would read metadata a version ahead of its own and get kotlin-stdlib 2.3.21, and nothing tests it. An app on AGP 8.6 to 8.13.1 gets R8 warnings about Kotlin metadata. Apps that were already on Kotlin 2.3 get the same warnings from their own code with that AGP.
- Apps on the new floors still need no R8 rules, and the runtime classpath of an app at the floor resolves kotlin-stdlib 2.3.21.
- **No API or behaviour change.** The golden images are unchanged. One line of an ABI dump changes: from language version 2.2, Kotlin compiles an interface's function bodies into the interface as JVM default methods (`-jvm-default=enable`), so `merfolk-android`'s sealed `AuthoredLayout` lists `shown` and `rendering` as default methods instead of abstract ones. Its `DefaultImpls` class stays, so code compiled against the old binary still links.
- kotlinx-coroutines stays at 1.10.2 (standard library 2.1). The floor no longer holds it there: a version on a standard library up to 2.3 can be taken on purpose later.
- The floor moves again when a later Kotlin compiler deprecates 2.3, by the same rule.

## Alternatives considered

- **Kotlin 2.2 with the warning suppressed.** That would keep apps on Kotlin 2.2 working, but Kotlin 2.5 already says 2.2 will go, so the floor would move again with the next compiler. R8 in AGP 8.6 cannot read 2.2 metadata either (kotlinx-coroutines 1.11 showed it), so the AGP floor would have risen anyway.
- **Stay on Kotlin 2.4.21 for the build.** That keeps 2.1 only until the next Kotlin. It holds back the build and the compiler fixes for a floor the owner chose to drop.
- **Keep AGP 8.6 and tell apps to pin a newer R8.** This breaks the promise that an app needs nothing beyond the dependency.

## History

- 2026-12-08T00:30-08:00 — Accepted (owner decision of 2026-12-07 recorded; the AGP floor found with the floor app).
