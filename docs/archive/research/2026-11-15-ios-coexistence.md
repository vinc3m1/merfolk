# Two Rust libraries in one iOS app: coexistence, size, debugging

> **Archived 2026-11-27.** Written when merfolk was to be one Rust core with native views, a plan replaced on 2026-11-16 by two native implementations, Kotlin and Swift ([decision 0009](../../decisions/0009-two-native-implementations.md)). Kept for its reasoning; the plan of record is the [native architecture](../../design/2026-11-16-native-architecture.md). Its links to other documents may point at text that has since changed.

Date: 2026-11-15T23:40-08:00. Spikes S1 (partial) and S4 (partial) from [platform strategy §10](../design/2026-11-01-platform-strategy.md).
Every claim is tagged **[measured]** (we ran it) or **[inference]** (our reading, not tested).

## Verdict (plain English)

1. **Two Rust static libraries do clash, but only under some host settings.** With Xcode's default dead-code stripping, the app links with one linker warning and both libraries run. With stripping off, or with `-all_load`, the link fails on duplicate `rust_eh_personality` and other symbols. **[measured]**
2. **Two fixes work in every setting we tried:** ship a dynamic framework, or "prelink" the static library so it exports only its own C functions (about 10 lines of build script). **[measured]**
3. **Size is small.** The test core adds about 262 KiB to an iOS arm64 app as a static library, 311 KiB as a dynamic framework, and is a 302 KiB `.so` on Android arm64. That is about half of the S1 thresholds (600 KB). **[measured]**
4. **Kotlin Multiplatform** frameworks also coexisted (static and dynamic, link and run). We stopped there because the owner ruled KMP out, so we have no Kotlin size number for an app. **[measured]**
5. **Debugging from Xcode is only half answered.** Shipping a dSYM in the XCFramework works, adds 0 bytes to the app, and Xcode picks it up. **[measured]** The lldb tests (breakpoints in Rust source, stepping from Swift into Rust, symbolicated crashes) did not finish. See §5.

## 1. What we built

- **The "core"** (`lib.rs`, ~200 lines, std only, no crates). It parses a small edge-list text format into a struct (using a `HashMap`). It lays out a 50-node graph by rank and ordering (float math, sorting). It returns a byte buffer through a C function. It also has a self-test that panics and catches the panic with `catch_unwind`. **[measured]**
- **Two "vendors"**, `alpha` and `beta`. Each is its own cargo project, built separately, with its own C header, module map and XCFramework. The C functions are `alpha_*` and `beta_*`. **[measured]**
- **Release profile** as in design §7: `opt-level="z"`, `lto="fat"`, `codegen-units=1`, `panic="unwind"`, `strip=true`. **[measured]**
- **A SwiftUI test app**, generated with XcodeGen, with one app target per variant. It calls each library, prints a hash of the returned bytes, and runs the panic self-test. Both libraries return the same 644 bytes (hash `e46a774f`). The Kotlin version returns the same bytes too. **[measured]**

## 2. Results

"Delta" is the size added over an empty SwiftUI app (main binary 74,304 B). The build is an iOS arm64 device build, Release, stripped (`STRIP_STYLE=all`). For a dynamic framework, the delta includes the embedded framework binary. "zip" is the `.app` compressed with `zip -9`, as a rough stand-in for download size. An App Store thinning report needs signing, which we did not have. **[measured]**

| Variant | Links? | Runs both + catches panics? | iOS delta (bytes) | zip delta |
|---|---|---|---|---|
| Rust A only, static | yes | yes | +268,496 | +149,707 |
| Rust A+B, static, Xcode defaults (Release or Debug) | **yes, with warning** `duplicate symbol '_rust_eh_personality'` | yes | +498,560 (B adds 230,064) | +246,834 |
| Rust A+B, static, `DEAD_CODE_STRIPPING=NO` | **no**: 2 duplicate symbols (`_rust_eh_personality`, `std::panicking::EMPTY_PANIC`) | – | – | – |
| Rust A+B, static, `OTHER_LDFLAGS=-all_load` | **no**: 420 duplicate symbols (compiler_builtins, `__aarch64_*` atomics helpers, `rust_eh_personality`) | – | – | – |
| Rust A+B, static, `OTHER_LDFLAGS=-ObjC` | yes, with warning | yes | – | – |
| Rust A+B, static, **mixed rustc** (A 1.99.1, B 1.90.0), defaults | yes, with warning | yes | – | – |
| same, mixed rustc, `DEAD_CODE_STRIPPING=NO` | **no**: 1 duplicate (`_rust_eh_personality`) | – | – | – |
| Rust A+B, **prelinked static** (fix), defaults / no dead-strip / `-all_load` | **yes, no warning, in all three** | yes | A +334,824; A+B +680,536 | A+B +327,377 |
| Rust A only, dynamic framework | yes | yes | +318,360 | +152,735 |
| Rust A+B, dynamic frameworks | **yes, no warning** | yes | +634,536 | +303,034 |
| Rust A+B, dynamic, mixed rustc | yes (after the 1.90 strip workaround below) | yes | – | – |
| KMP A+B, static, defaults / no dead-strip / `-all_load` / `-ObjC` | yes, no warning | yes | not measured (scope cut) | – |
| KMP A+B, dynamic | yes | yes | not measured (scope cut) | – |

**Android arm64** (`aarch64-linux-android`, NDK 29, API 24): `libalpha.so` is 309,360 B stripped and 170,184 B gzipped. It exports only the 4 `alpha_*` functions and needs only `libc.so` and `libdl.so`. **[measured]**

**`panic = "abort"` barely helps size.** The iOS dylib drops by 176 B and the Android `.so` by 3,640 B. The static library still exports `rust_eh_personality`, so it clashes the same way. **[measured]** This is likely because the prebuilt std is compiled with unwinding either way. **[inference]**

## 3. Findings in detail

### 3.1 Why the static clash happens, and when

- A Rust static library (`.a`) built with fat LTO holds one big object with your code and std, plus ~370 small compiler_builtins objects. **[measured]**
- The big object exports your C functions, but also `_rust_eh_personality` and `std::panicking::EMPTY_PANIC`. **[measured]** (`rust_eh_personality` is the function the unwinder calls during a panic.)
- The linker must load both vendors' big objects, because the app calls functions in each. Both define `_rust_eh_personality`, so the symbols clash. **[measured]**
- **With `-dead_strip`** (the Xcode default, on in both Debug and Release in our project), Xcode 27.2's linker (`ld-27106.1`) reports a **warning**, keeps one copy and links. **[measured]** Xcode folds this warning into its build log without the usual `ld: warning:` header line, so it is easy to miss. **[measured]**
- **Without `-dead_strip`**, it is a hard error. **[measured]**
- **With `-all_load`**, every compiler_builtins object is also forced in from both libraries, which gives 420 duplicates. **[measured]** Some host apps use `-all_load` for old ObjC category issues. `-ObjC` (more common, for example Firebase) does not trigger the clash, because Rust objects have no ObjC content. **[measured]**
- **When rustc versions differ**, the mangled std names differ, so only `rust_eh_personality` clashes. **[measured]** With dead-strip, one vendor's personality routine then serves the other vendor's panics. Both still caught their panics in our test (1.99.1 + 1.90.0). **[measured]** This works because the format the routine reads is a stable platform format. That is probably fine but not guaranteed. **[inference]**
- **Bottom line on rust-lang/rust#100774:** confirmed on Rust 1.99.1 and Xcode 27.2. It is a hard error only when dead-stripping is off or with `-all_load`. **[measured]**

### 3.2 Fixes, ranked by effort

| Fix | Works? | Effort | Cost |
|---|---|---|---|
| **Dynamic framework** | yes, in every setting **[measured]** | Low. Build the `cdylib`, set the install name, write an `Info.plist`, then `xcodebuild -create-xcframework -framework` (~30 lines) **[measured]** | ~50 KB larger than static per library (+318 KB vs +268 KB) **[measured]**. Adds one more framework to load at app launch **[inference]**. |
| **Prelink static** (`ld -r -all_load lib.a -exported_symbols_list exports.txt`, then `ar`) | yes, in every setting, no warnings **[measured]** | Low. ~10 lines per slice in the vendor's build script **[measured]** | ~66 KB larger than plain static per library (+335 KB vs +268 KB) **[measured]**. This is probably because `-all_load` pulls in all compiler_builtins and the app linker then strips less. A smarter member list could get some back **[inference]**. |
| **Do nothing (plain static)** | only with dead-strip on and no `-all_load` **[measured]** | none | One linker warning in every host build. A host-side setting change can break the link **[measured]**. |
| `-C link-arg=...` | does not apply: rustc runs no linker for a staticlib **[inference]** | – | – |
| Hidden visibility from rustc | no stable flag found (`-Z default-visibility` is nightly-only) **[inference, not tried]** | – | – |

**Recommendation for merfolk:** ship a prelinked static XCFramework as the default and a dynamic one as an option. Add a CI check that `nm -gU` on the shipped `.a` lists only `merfolk_*` symbols. **[inference]**

### 3.3 Packaging gotchas we hit

- **Module map placement in a static XCFramework.** Two vendors cannot both put `module.modulemap` at the top of `Headers/`, because Xcode copies all static XCFramework headers into one `include/` folder. **[inference, from Xcode's copy behaviour, not run]** We put each in `Headers/<vendor>/`. Swift then could not find the module until the app set `SWIFT_INCLUDE_PATHS = $(BUILT_PRODUCTS_DIR)/include/alpha`. **[measured]** Shipping a static `.framework` inside the XCFramework (as KMP does) keeps the module map inside the framework and avoids this. **[inference, not tried for Rust]**
- **A Rust 1.90.0 dylib built with `strip = true` was rejected by Xcode 27.2's linker** (`ld: mis-aligned LINKEDIT string pool`). Building unstripped and running Xcode's `strip -x` fixed it. A 1.99.1 dylib with `strip = true` links fine. **[measured]** Lesson: strip with Xcode's own `strip` in the packaging script. **[inference]**
- **Install name.** We set it at link time with `RUSTFLAGS="-C link-arg=-Wl,-install_name,@rpath/AlphaCore.framework/AlphaCore"` instead of running `install_name_tool` afterwards. **[measured]**

### 3.4 Kotlin Multiplatform (kept for the record; KMP is ruled out)

- Two KMP frameworks (Kotlin 2.4.21, each with its own Kotlin/Native runtime) linked and ran together, static and dynamic. The static pair also linked under no-dead-strip, `-all_load` and `-ObjC`. **[measured]**
- Why it does not clash: 142 of the 201 global symbol names overlap, but they are all *weak* (C++ template code from the runtime, and ObjC protocol labels). The linker silently keeps one copy. **[measured]** If the two vendors used different Kotlin versions, the merged runtime code could mismatch. **[inference, not tested]**
- File sizes: dynamic framework binary 1,416,392 B; static archive 2,907,280 B (an archive includes unused code, so it is not an app delta). **[measured]** We did not build a device app for Kotlin, so there is no fair app-delta comparison. **[not done, scope cut]**

## 4. Calling from Swift

- **Rust over a raw C ABI** shows up in Swift as C functions: `alpha_render(&bytes, bytes.count) -> alpha_buffer`, with raw pointers and a manual `alpha_buffer_free`. It works, but a Swift engineer would want a thin Swift wrapper. UniFFI generates one. **[measured]**
- **KMP** comes through an Objective-C header. Top-level functions become class methods named after the Kotlin file (`CoreKt.render(src:)`, `BytesKt.renderData(src:)`). A Kotlin `ByteArray` becomes `KotlinByteArray`, read one element at a time, so we added an `NSData` helper. Every type carries the framework prefix, and two KMP frameworks each have their own, incompatible `KotlinBase`. **[measured]**

## 5. Debugging Rust from Xcode

**Status: only partly done.** The packaging half is measured. The lldb half (breakpoints, stepping, backtraces) is not. Our first scripted lldb session against the simulator hung while attaching, and the command shell then became unavailable for the rest of the run. Treat everything below that is not tagged **[measured]** as unverified.

What we measured:

- **A release build with debug info costs nothing in shipped size.** We built with `CARGO_PROFILE_RELEASE_DEBUG=full`, `STRIP=none`, `SPLIT_DEBUGINFO=packed`. Cargo then produces `libalpha.dylib.dSYM` next to the dylib. After `strip -x`, the shipped dylib is 315,984 B, against 315,904 B for the normal stripped build. The dSYM's UUID matches the dylib's. **[measured]**
- **Shipping the dSYM inside the XCFramework works.** `xcodebuild -create-xcframework -framework AlphaCore.framework -debug-symbols /abs/path/AlphaCore.framework.dSYM` puts it in `<slice>/dSYMs/`. Xcode then copies `AlphaCore.framework.dSYM` into the app's build products folder, next to `AlphaCore.framework`. **[measured]**
- **The static library carries its DWARF inside the `.a`.** The archive grows from 5.94 MB to 6.45 MB. Its line table names `src/lib.rs` under the remapped prefix `/vendor/alpha` (set with `--remap-path-prefix`, as a vendor's CI would). Xcode generated an app dSYM for that variant (`DEBUG_INFORMATION_FORMAT=dwarf-with-dsym`). **[measured]** We did not check that this app dSYM contains the Rust line tables. **[not verified]**

What we expected to measure but did not (all **[inference]**):

- **Without a dSYM**, a crash or backtrace would name only the exported C functions (`alpha_render`, and so on). Inner Rust frames would show as `AlphaCore + offset`, because `strip = true` removes local symbols. A breakpoint by function name on `alpha_render` would work. A breakpoint by `lib.rs:line` would not.
- **With a dSYM, or a DWARF-carrying `.a`**, lldb should resolve `lib.rs:line` breakpoints and symbolicate Rust frames, with names in Rust's mangling demangled by lldb. To see the source, the Swift engineer needs the vendor's source on disk plus `settings set target.source-map /vendor/alpha <local path>`, because the build paths are remapped. Stepping from Swift into Rust should work at line level. Variable display is weaker: Apple's lldb has no Rust language plugin, so it shows Rust structs, enums and `Vec` through C-like fallbacks. Optimised (`opt-level="z"`, fat LTO) code will also show many "optimized out" variables and jumpy stepping.
- **Rust std frames** have line tables only if the prebuilt std was shipped with them, and no source unless the `rust-src` component is installed.

To finish this, run `app/dbg.sh` in the scratch folder for the four `Dbg*` targets (dynamic with and without dSYM, static with and without DWARF). Then crash one with `SIMCTL_CHILD_CRASH=alpha` and symbolicate the `.ips` report with `atos`.

## 6. Toolchain

- macOS 27.2 (Darwin 27.2.0), Xcode 27.2 (27B52), linker `ld-27106.1`, iOS 27.2 SDK; iOS 27.0 simulator (iPhone 17).
- Rust 1.99.1 (cargo 1.99.1). Rust 1.90.0 for the mixed-version test. Targets: `aarch64-apple-ios`, `aarch64-apple-ios-sim`, `aarch64-linux-android`.
- Android NDK 29.0.14206865 (`aarch64-linux-android24-clang`).
- Kotlin 2.4.21 (Kotlin Multiplatform Gradle plugin), Gradle 9.8.2, JDK Temurin 25.0.5.
- XcodeGen 2.46.0 (Homebrew).
- Deployment target iOS 16.0.

## 7. How to reproduce

Work folder: `coexist/` (scratch; not in this repo). Scripts are short, so the key steps are given here.

1. `rustup target add aarch64-apple-ios aarch64-apple-ios-sim aarch64-linux-android`
2. Make two crates from one template, `PREFIX` → `alpha` / `beta`, with `crate-type = ["staticlib","cdylib"]` and the profile above. Build each:
   `RUSTFLAGS="-C link-arg=-Wl,-install_name,@rpath/AlphaCore.framework/AlphaCore" IPHONEOS_DEPLOYMENT_TARGET=16.0 cargo build --release --target aarch64-apple-ios` (and `-sim`).
3. Static XCFramework: `xcodebuild -create-xcframework -library libalpha.a -headers h/ ...` (one pair per slice), with `h/alpha/{alpha.h,module.modulemap}`.
4. Dynamic XCFramework: copy the dylib to `AlphaCore.framework/AlphaCore`, add `Headers/`, `Modules/module.modulemap` (`framework module AlphaCore`) and an `Info.plist` (`CFBundlePackageType FMWK`, `MinimumOSVersion 16.0`). Then run `xcodebuild -create-xcframework -framework ... -framework ...`.
5. Prelink fix, per slice:
   ```sh
   echo '_alpha_*' > exports.txt
   ld -r -arch arm64 -platform_version ios 16.0 27.2 -all_load libalpha.a \
      -exported_symbols_list exports.txt -o alpha.o
   ar rcs libalpha.a alpha.o      # nm -gU now shows only _alpha_*
   ```
   For the simulator slice, use `-platform_version ios-simulator`.
6. App: XcodeGen project, one target per variant, `SWIFT_ACTIVE_COMPILATION_CONDITIONS` to choose imports. Build with
   `xcodebuild -target <T> -configuration Release -sdk iphoneos -arch arm64 DEPLOYMENT_POSTPROCESSING=YES STRIP_INSTALLED_PRODUCT=YES STRIP_STYLE=all CODE_SIGNING_ALLOWED=NO build`.
   For the strict cases, add `DEAD_CODE_STRIPPING=NO` or `OTHER_LDFLAGS=-all_load`.
7. Run: build with `-sdk iphonesimulator`, then `xcrun simctl install`, then `SIMCTL_CHILD_AUTOEXIT=1 xcrun simctl launch --console-pty <udid> <bundle id>`. Read the `COEXIST` lines.
8. Reproduce the plain clash without Xcode: `clang -target arm64-apple-ios16.0 -isysroot $(xcrun --sdk iphoneos --show-sdk-path) main.c libalpha.a libbeta.a` gives the error. Adding `-Wl,-dead_strip` turns it into a warning.
9. Android: `CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=$NDK/toolchains/llvm/prebuilt/darwin-x86_64/bin/aarch64-linux-android24-clang cargo build --release --target aarch64-linux-android`.

## 8. Caveats

- The core is a toy. It uses no UniFFI, no FlatBuffers and no crates, so the size numbers are mostly the fixed cost of std, panics and formatting plus a little logic. A real merfolk `lite` will be bigger. **[inference]** UniFFI scaffolding is not included and would add some code. **[inference]**
- Sizes are uncompressed Mach-O and ELF sizes, plus `zip -9`. They are not App Store thinning or download sizes. **[measured method]**
- "Runs" means the simulator. Device builds were used only for size, because no signing was available. **[measured]**
- Both vendors used the same profile and nearly the same code. Real vendors might use different allocators or `panic` settings. We tested one rustc-version mix (1.90.0 + 1.99.1) only. **[measured scope]**
- With plain static linking, the linker picks one vendor's `rust_eh_personality` for both. That worked here but is not a promise across all future rustc versions. **[inference]**
- The KMP numbers are partial, since the owner cut scope mid-run.
