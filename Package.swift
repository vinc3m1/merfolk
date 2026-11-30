// swift-tools-version: 6.0
// The manifest lives at the repo root so the package can be added by URL; sources live in swift/.
import PackageDescription

let package = Package(
    name: "Merfolk",
    platforms: [
        .iOS(.v16),
        // MerfolkCore also runs on macOS so the conformance corpus runs with plain `swift test`.
        // MerfolkUIKit and MerfolkSwiftUI compile to empty modules there (guarded by canImport(UIKit)).
        .macOS(.v13),
    ],
    products: [
        .library(name: "MerfolkCore", targets: ["MerfolkCore"]),
        .library(name: "MerfolkUIKit", targets: ["MerfolkUIKit"]),
        .library(name: "MerfolkSwiftUI", targets: ["MerfolkSwiftUI"]),
    ],
    targets: [
        .target(
            name: "MerfolkCore",
            path: "swift/Sources/MerfolkCore"
        ),
        .target(
            name: "MerfolkUIKit",
            dependencies: ["MerfolkCore"],
            path: "swift/Sources/MerfolkUIKit"
        ),
        .target(
            name: "MerfolkSwiftUI",
            dependencies: ["MerfolkCore", "MerfolkUIKit"],
            path: "swift/Sources/MerfolkSwiftUI"
        ),
        // Test support for the renderer golden-image tests (docs/testing.md, "Golden images"): the
        // scene.json reader and the image comparison. Not a product: never built for apps.
        .target(
            name: "MerfolkGoldenSupport",
            dependencies: ["MerfolkCore"],
            path: "swift/TestSupport/MerfolkGoldenSupport"
        ),
        .testTarget(
            name: "MerfolkCoreTests",
            dependencies: ["MerfolkCore", "MerfolkGoldenSupport"],
            path: "swift/Tests/MerfolkCoreTests"
        ),
        // Runs on the iOS Simulator (xcodebuild test, in CI too); empty on macOS.
        .testTarget(
            name: "MerfolkUIKitTests",
            dependencies: ["MerfolkUIKit", "MerfolkSwiftUI"],
            path: "swift/Tests/MerfolkUIKitTests"
        ),
        // Golden images (docs/testing.md, "Golden images"), on the iOS Simulator only, like
        // MerfolkUIKitTests: RendererGoldenTests draws the committed scenes in conformance/render/ with
        // SceneRenderer (`-only-testing:MerfolkGoldenTests/RendererGoldenTests` runs just these);
        // ViewGoldenTests draws conformance/render/views/ sources through the real views.
        .testTarget(
            name: "MerfolkGoldenTests",
            dependencies: ["MerfolkUIKit", "MerfolkSwiftUI", "MerfolkGoldenSupport"],
            path: "swift/Tests/MerfolkGoldenTests"
        ),
        // The fuzzer (tools/fuzz/README.md). Not a product: never built for apps that use the package.
        .executableTarget(
            name: "MerfolkFuzz",
            dependencies: ["MerfolkCore", "MerfolkFuzzCoverage"],
            path: "swift/Fuzz/MerfolkFuzz"
        ),
        .target(
            name: "MerfolkFuzzCoverage",
            path: "swift/Fuzz/MerfolkFuzzCoverage"
        ),
        // The Pele port's differential runner (tools/layout-bakeoff/README.md). Not a product either.
        .executableTarget(
            name: "MerfolkPeleDiff",
            dependencies: ["MerfolkCore"],
            path: "swift/PeleDiff"
        ),
        // The core's benchmark (docs/research/2026-11-22-performance.md). Not a product either.
        .executableTarget(
            name: "MerfolkBench",
            dependencies: ["MerfolkCore"],
            path: "swift/Bench"
        ),
        // The `merfolk check` command line (docs/design/2026-11-29-validation.md), for macOS and Linux:
        // `swift run MerfolkCLI check [--json] [--strict] [file ...]`. Not a product either, so what apps
        // get from the package does not change. MerfolkCheck is the part the tests run without a process.
        .target(
            name: "MerfolkCheck",
            dependencies: ["MerfolkCore"],
            path: "swift/CLI/MerfolkCheck"
        ),
        .executableTarget(
            name: "MerfolkCLI",
            dependencies: ["MerfolkCheck"],
            path: "swift/CLI/MerfolkCLI"
        ),
        // The shared command-line cases in conformance/cli/, which the Kotlin command line runs too.
        .testTarget(
            name: "MerfolkCLITests",
            dependencies: ["MerfolkCheck"],
            path: "swift/Tests/MerfolkCLITests"
        ),
    ],
    swiftLanguageModes: [.v6]
)
