# Security

## Reporting a vulnerability

Please report it privately, through GitHub's private vulnerability reporting: the repository's **Security** tab, **Report a vulnerability**. If that button is not there, write to the maintainer, Vince Mi ([@vinc3m1](https://github.com/vinc3m1) on GitHub), by the contact details on that profile, and say it is a security report. Do not open a public issue, pull request or discussion for it.

Include what you can: the merfolk version or commit, the platform (Android or iOS, OS version, view), and the diagram source or steps that show the problem. A report is acknowledged within a week; a fix goes into a patch release of the latest minor version, with credit in the CHANGELOG unless you ask otherwise.

## Supported versions

Before 1.0, the latest minor release (0.x) gets security fixes. After 1.0, the latest minor release of each supported major version does.

## Untrusted input

merfolk is meant to draw diagram text that nobody checked: a model's reply, a user's message, a document from the web. What it does and does not do with that text:

- **No code runs.** merfolk is plain Kotlin and Swift: no WebView, no JavaScript engine, no native code, no reflection on input. Mermaid's HTML labels are drawn as text, never as HTML.
- **No network or files.** merfolk never fetches anything. Icons are Mermaid's built-in architecture icons, drawn from code; any other icon or image name is drawn as a labelled placeholder.
- **Links and callbacks are data.** A `click` statement's link, target, tooltip and callback name are sanitised as Mermaid sanitises them, then handed to your app in the tap event. merfolk never opens a link or calls a callback. If your app does, allow only the schemes it means to (`https`, `http`, `mailto`) and never turn a callback name into a call without an allow-list: see the README, "Opening a tapped link safely".
- **Bounded size.** A source longer than `Limits.maxSourceLength` (50,000 UTF-16 units) is not parsed (`MF3001`), and there are limits on nodes, edges, nesting, messages and members (`MF3002` to `MF3010`; conformance/diagnostics.md). Parsing, layout and scene building can be given a work budget and cancelled through `Control`.
- **Denial of service is the remaining risk.** Some inputs under the size limit still take seconds to lay out, and the views have no default deadline yet: both are being fixed before 1.0. Until then, an app that shows untrusted diagrams in a list should cap the source length it passes (a few thousand characters covers real diagrams) and use the core's `Control` budget when it calls the core directly. Reports of inputs that take more than a second, or that crash either implementation, are welcome as security reports.

merfolk's fuzzers (Jazzer for Kotlin, a mutation fuzzer of its own for Swift) and a Kotlin-against-Swift differential run every night on generated and hostile input; docs/testing.md describes them.
