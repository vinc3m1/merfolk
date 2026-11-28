# Design review: is the merfolk design sound?

> **Archived 2026-11-27.** Written when merfolk was to be one Rust core with native views, a plan replaced on 2026-11-16 by two native implementations, Kotlin and Swift ([decision 0009](../../decisions/0009-two-native-implementations.md)). Kept for its reasoning; the plan of record is the [native architecture](../../design/2026-11-16-native-architecture.md). Its links to other documents may point at text that has since changed.

- **Status**: Review. Advisory only: it changes no design doc or ADR until the owner agrees.
- **Date**: 2026-11-10T22:45-08:00
- **Scope**: the four design docs of 2026-11-01 and ADRs 0003–0007.
- **Method**: three independent reads. The coordinator read all four design docs in full. Two reviewers read the same material without seeing the coordinator's conclusions, one through a platform and native-boundary lens, one through a pipeline, formats and layout lens. Quotes that carry a finding were checked against the source files.
- **Not done**: nothing was built or run. Every size, speed and effort number below is still an estimate from the research notes.

Short names used below:

| Tag | Document |
|---|---|
| ARCH | [architecture](2026-11-01-architecture.md) |
| PS | [platform strategy](2026-11-01-platform-strategy.md) |
| LS | [layout strategy](../../design/2026-11-01-layout-strategy.md) |
| THEME | [theming and look](../../design/2026-11-01-theming-and-look.md) |
| MTL | [research: mobile-tuned layout](../../research/2026-11-01-mobile-tuned-layout.md) |
| PELE | [research: Pele deep dive](../../research/2026-11-01-pele-deep-dive.md) |

Decision records referred to below. An ADR (architecture decision record) is a short file in [`docs/decisions/`](../../decisions/) that states one decision and why. ADRs 0001 (keep decision records) and 0002 (dual MIT and Apache licence) are Accepted. The five below are Proposed: the owner has not approved any of them.

| ADR | Plain name | What it proposes |
|---|---|---|
| [0003](../../decisions/0003-core-language-and-platform-strategy.md) | Platform decision | Write the core (parser, layout, theming) once in Rust and the views natively in Swift and Kotlin. Alternatives: a Kotlin Multiplatform core, a Swift core, or two separate native cores. |
| [0004](../../decisions/0004-layered-architecture-and-public-formats.md) | Pipeline and formats | Split the work into stages (text, parsed model, layout, draw list, view) with a documented format between each. The app measures text for the core. |
| [0005](../../decisions/0005-layout-engine-strategy-and-elk-licensing.md) | Layout engine, first version | A port of dagre (Mermaid's older layout algorithm) by default, with ELK (Mermaid 12's newer one) as an optional add-on. Reopened later the same day; ELK shelved. |
| [0006](../../decisions/0006-mermaid-compatibility-target-and-conformance.md) | Compatibility | Target Mermaid 12.2.0 and test against recordings of real Mermaid output. |
| [0007](../../decisions/0007-default-layout-engine-and-adaptive-policy.md) | Layout decision, second version | Build our own layout engine, started from a Rust port of Pele (Obsidian's open-source Mermaid layout engine), plus an adaptive mode that reshapes a diagram to fit a phone's width. |

Other terms:

- **Spike** (S1 to S5): a small throwaway experiment that measures one risk, such as binary size. ADR 0003 lists five. None has run.
- **Bake-off**: a side-by-side test of candidate layout engines on diagrams with nested boxes. It has not run, because it needs the owner's permission to run third-party code.
- **Scene**: the finished draw list the core hands to a view.
- **Job**: one render in progress inside the core.
- **M0, M1**: the first two milestones in ARCH §13.

## 1. Verdict

**The shape is sound. The detail is not ready to build from.**

- **Keep the skeleton.** A shared core turns Mermaid text into an immutable scene, thin native views draw it, and the platform measures and draws all text. Section 2 says why this holds.
- **Fix five structural defects before any code** (section 3). The worst one: the adaptive layout, which is the product's main differentiator, cannot be built the way LS §6 draws it.
- **Treat Rust versus Kotlin Multiplatform as closer than the docs say** (3.5). Rust is ahead on reasoning, not on measurement, and the spikes as written cannot change the answer.
- **Cut scope** (section 4). The plan stabilises seven formats, two layout engines, four layout policies and a full effects system before one diagram has been drawn.
- **Reconcile the docs** (section 5). After the layout reversal at 19:00–19:25 on 2026-11-01, three documents still describe the dagre and ELK plan.

No ADR from 0003 to 0007 should move from Proposed to Accepted as written. ADR 0003 (Rust core, native views) needs a small amendment. ADR 0007 (default engine and adaptive policy) needs to be split and reworked.

## 2. What is right

1. **Text stays on the platform.** CoreText and Android's text stack measure and draw every label, so Dynamic Type, font fallback, emoji and right-to-left text behave as they do in the rest of the host app. The core only does arithmetic on the sizes it is given. This is the hardest part of mobile diagram rendering, and the design puts it in the only place that can get it right.
2. **One implementation of the expensive parts.** Mermaid has more than 25 grammars, and layout is where most bugs live. Writing them once means one conformance corpus and one place to fix a bug.
3. **The scene is the right seam.** A flat list of draw operations maps directly onto CoreGraphics, Android `Canvas`, SwiftUI `Canvas` and Compose `DrawScope`. It keeps each view layer small, and an immutable scene is safe to hand between threads.
4. **No callbacks across the native boundary.** Text measurement is a request the core returns and a response the host provides, not a function the core calls. That removes thread attachment, global references and re-entrancy, which are the usual sources of JNI crashes.
5. **Incremental adoption falls out of the layers.** A host can stop at the parser, at layout, or take the whole view.

## 3. Defects to fix before code

Ranked by how much they would cost to discover late.

### 3.1 The adaptive layout cannot live behind `LayoutEngine`

LS §6 and ADR 0007 say the adaptive policy is a wrapper, `AdaptiveLayout<E: LayoutEngine>`, and that "the `LayoutEngine` trait is unchanged". Four things break that.

- **Measurement.** `layout()` is synchronous and receives a graph whose label sizes are already measured (ARCH §8.1). Wrapping labels to a narrower width, the first rung of the adaptive ladder (LS §4.2), needs new sizes. The wrapper has no way to ask for them. PELE §2.4 states the condition under which this works (per-word widths, or another measurement round); the measure protocol in ARCH §7 offers neither.
- **Cache key.** `fingerprint(&self)` takes no arguments and is called before layout. LS §6 wants the fingerprint to include "a width bucket derived from the adaptation *outcome*". A cache key cannot depend on the result it is used to look up.
- **Non-graph families.** Sequence and gantt compute geometry in family code and never call `LayoutEngine` (ARCH §3.3). They still need the viewport, the policy and an adaptation report.
- **Options that are not values.** `ViewportHint.previous: Option<LayoutHandle>` puts a stateful handle inside a struct that feeds a cache key and crosses the native boundary. `AdaptationReport.reason: &'static str` cannot be stored in a scene.

**Fix.** Move the ladder into the job, above the measurement boundary (figure 5). The job plans an adaptation, asks for any measurements it needs, and calls a plain layout engine zero or more times. All families share one `Viewport` and `Policy` input and one `AdaptationReport` output. `LayoutEngine` stays a simple trait and stays crate-private until a second engine exists.

### 3.2 The native boundary is vague exactly where it is dangerous

- **Scene ownership.** PS §6 leaves zero-copy as "(uncertain)". A `DirectByteBuffer` over Rust-owned memory is a use-after-free the moment a handle closes while a view still draws. This is the class of bug the owner wants to avoid.
- **Entry-point count.** ADR 0003 promises "about 3–5 synchronous entry points". Counting what the docs actually require gives ten or more: `start`, `step`, `provide`, `cancel`, `close`, `parse`, palette resolution at draw time (ARCH §5), and `hit_test`, `visible_elements`, `accessibility_tree`, `estimated_size` (ARCH §3.5).
- **Hit-testing.** `hit_test` uses an R-tree in Rust memory, but the scene crosses as bytes. Either every displayed diagram keeps a live core handle, with a lifecycle nobody has specified, or the players hit-test themselves. The baked tolerance of 22 (ARCH §5) also ignores zoom.
- **Job threading and lifetime.** The whole contract is a five-row table (PS §5.2). PS puts every call on `Dispatchers.Default`, but Compose's `TextMeasurer` should be treated as UI-thread-confined, so a job hops threads between `step` and `provide`. Nothing says whether `cancel` may race a running `step` (it must, for coroutine and Swift Task cancellation), or what close-during-step, double close, or `step` after `Done` do. With UniFFI the generated objects absorb some of this. With raw `jlong` handles, close-during-step is a use-after-free and double close is a double free.
- **Panic containment is overstated.** The lints ban `unwrap`, `expect` and `panic!`, but not indexing, integer overflow, panics in dependencies, allocation failure or stack overflow. ARCH §3.1 specifies a recursive-descent parser while ARCH §12 says "no recursion on attacker-controlled depth". The depth cap of 64 bounds the parser, not graph recursion in layout over 2,000 nodes on a worker thread with a small stack.
- **Semantic model and JSON on mobile.** ARCH §3 says the model crosses as "JSON + JSON Schema; UniFFI records", and THEME §4 says both bindings accept theme JSON. ARCH §10 says there is no `serde_json` in the mobile path. Mermaid's own `%%{init}%%` directives are JSON too, so some JSON reader ships regardless.

**Fix.**

- **The host owns the scene.** The core writes it into a buffer the host allocates, or the binding copies it once. Scenes are tens of kilobytes; one copy is cheaper than one lifetime bug. Zero-copy can come back later as an internal optimisation behind a class that scopes access.
- **After `Done`, nothing in the core is alive for that diagram.** Hit-testing, culling and the accessibility tree run in the player over the scene's element table, with tolerance passed in view points at query time.
- **All colour goes through an indexed palette**, and the scene carries the palettes it needs (light, dark, high contrast). A scheme switch is then a repaint with no native call.
- **Write the boundary as a C header** (section 6) with a state-transition table. Every illegal call returns a typed error, never undefined behaviour. Handles are indices into a table with generation counters, so a stale or double-closed handle is detected. All calls on a job are serialised except `cancel`, which only sets an atomic flag.
- **A panicked job is dead, and the core holds no global mutable state.** Add `indexing_slicing` and overflow checks to the denied lints, require an explicit depth counter in every recursive function, and fuzz deep inputs on a 512 KB stack.
- **Use deterministic work budgets in the core**, not a wall-clock deadline. A time limit makes output depend on device speed, which breaks caching and golden tests. The host enforces time through `cancel`.
- **Mobile bindings expose the scene, the element table and diagnostics.** The semantic model as JSON is a feature for Rust, the command line, WebAssembly and tools.

### 3.3 The measure protocol is too thin for what later docs need

Every host implements `merfolk.measure`, so it is the hardest contract to change. Today it carries `text`, one `style`, `maxWidth` and `wrap` (ARCH §5). Missing:

- **Styled spans.** Markdown labels with bold and italic runs cannot be expressed.
- **Per-line results.** ARCH §7 says renderers never re-wrap, so results must carry line ranges, widths, ascent and descent.
- **Break-opportunity widths.** With these the core can re-wrap a label to a candidate width by arithmetic, and the adaptive ladder needs no extra rounds.
- **Base direction** for right-to-left text, and a truncation flag.
- **A bound on rounds.** Recommend three.
- **An all-or-nothing fallback rule.** ARCH §7 lets the built-in fallback metrics mix with platform results in one job, which bakes two metric systems into one layout.
- **A definition of the measurer fingerprint**: font set, OS version, text-size setting, locale.

### 3.4 The default layout engine has no definition of done

- **The gate is unrun.** ADR 0007 is "gated on the compound-graph bake-off", which has not run. LS §10 note 3 rates the Pele port and the clean-room fallback "equally likely".
- **There is no oracle.** LS §10 note 4: "M1 loses its only objective layout oracle". Frozen self-goldens detect change, not quality.
- **The estimate leaves out named work.** LS §7 lists the phase refactor as "unestimated", yet the M1 direction flip "by transposing the same ranks and orders" needs it.
- **The research recommended the safer order.** MTL §7.4: "ship P0 over dugong at M1 … Build `merfolk-layered` as the `adaptive` default engine from M2/M3". ADR 0007 reverses that without arguing against it.

**Fix.** Split ADR 0007 into two decisions: the adaptive policy, which is engine-independent once 3.1 is fixed, and the default engine. Run the bake-off before accepting the engine half, and include real flowcharts with subgraphs, not only synthetic graphs. Ship M1 with one engine. Define done as thresholds on measurable quality over the fixture corpus: crossings, bends, area, aspect ratio and effective text size at 358 pt, with recorded Mermaid output as a reference.

### 3.5 The platform decision's gate cannot change the decision

ADR 0003 chooses a Rust core, option (c), over a Kotlin Multiplatform core with native views, option (b). The choice is defensible, but the evidence is thinner than the documents suggest.

- **The docs concede most of the ground.** PS §3.2: "Android is where KMP is strictly better". PS §6: typical diagrams lay out in single-digit milliseconds on either stack. PS §11a: "(c)'s reach advantage now weighs less". What remains is iOS: size, Swift ergonomics and coexistence with other frameworks.
- **The remaining argument is unmeasured on both sides.** Kotlin/Native size is "2–5 MB (est.)" from old threads. Rust's coexistence on iOS is asserted: PS §8 claims a host with another Rust library "pays ~100–300 KB of duplicated std (est.), with no shared-state problem", yet two Rust static libraries in one link are a known source of duplicate-symbol errors, and static versus dynamic packaging is "undecided".
- **No spike outcome flips the choice.** The only route to (b) is S2 failing *and* S4 passing (PS §10). S4 is still "(optional)" in the spike table and in ADR 0003's Consequences, although both History sections promote it. "S1 or S3 failing on its own does not flip to (b)."
- **The size spike measures a hello-core.** S1 passes at 600 KB with "trivial layout". It leaves out the real layout engine (LS estimates 350–450 KB), the theme tables for 11 themes, a JSON reader, the FlatBuffers runtimes on each side and the binding code.
- **One spike criterion is nearly always true.** S2 passes if Rust is 1.5× faster "or ART shows GC activity during a scroll-while-layout test".
- **The fallback is named two ways.** PS §3.5 and the ADR call (f), two native cores, the primary fallback. PS §3.1 ranks "(c) > (b) > (d) > (a)" and the ADR calls (b) "the strongest alternative".
- **One cost is never counted.** The owner's depth is in Kotlin and JNI. A Rust core means the largest body of code is in the language the owner knows least.

**Fix.** Make the comparison symmetric and falsifiable.

- Run S4 (two Kotlin Multiplatform frameworks in one iOS app) as mandatory, with the same size bar as Rust.
- Add its mirror: merfolk beside a second Rust framework in one iOS app, static and dynamic. Record link result, runtime result and size.
- Define the size budget as what a host observes: install delta per ABI including every native library, binding code and runtime, and the thinned iOS slice including the Swift wrapper.
- Give every spike an outcome that changes something, and name one fallback.

This review still recommends (c), for the reasons in section 8. It should be recorded as a recommendation pending those two measurements, not as a settled result.

### 3.6 Smaller defects

| # | Defect | Fix |
|---|---|---|
| a | **Theme tiers disagree.** Dash is paint in ADR 0004 and ARCH §6, geometry in THEME §3.1. Precedence is three levels in ARCH §6, seven tiers in THEME §2.3. | One normative table in ARCH: each token, its tier, what it invalidates, which cache key holds it. |
| b | **Three cache-key definitions** (ARCH §3.5, PS §6, LS §6), none with look, geometry tokens, policy or limits. | One key per pipeline stage (figure 4). |
| c | **Streaming has three answers.** ARCH §3.2 renders partial models; ARCH §8.4 holds the last good render until the fence closes; LS §4.6 re-lays-out at statement boundaries. Holding until the fence closes shows nothing for a new diagram. | Pick one for M1. Recommended: progressive, re-rendering at statement boundaries, with a session handle `update(source, is_final)`. |
| d | **The view API has no design doc.** ARCH §2 calls the view layer "the wedge"; the only sketches are in research notes. | Write it before M1: signatures, sizing in lists, async and cancellation, error and placeholder states, tap callbacks. |
| e | **Invariants contradict adaptations.** LS §8 requires every model element in the scene; `CollapseClusters` and `Lod` remove elements. Determinism conflicts with hysteresis, which depends on history the cache key lacks. | Every element is present or covered by a named, reversible record. Layout is a pure function; the view owns hysteresis and passes its prior decision as an explicit input. Never cache a budget-truncated result. |
| f | **"Parity" means three things**: no adaptations, the dagre port, and ELK. No build will look like mermaid.live for the seven families that default to ELK upstream. | Rename the policy `Unadapted`. State the contract plainly: language conformance for all families, geometry conformance only for arithmetic families, merfolk geometry held to quality metrics for graph families. |
| g | **Distribution details are absent**: privacy manifest, XCFramework signing, minimum iOS version and minSdk, simulator and visionOS slices, Swift 6 `Sendable` annotations, a version check between binary and wrapper. Two dependencies choosing different `lite` and `full` flavours would clash at link time. | Ship one flavour at 1.0 unless measured size forces two. Write a packaging checklist before the first release, not before the first code. |
| h | **Crash symbols.** PS §5.4 says the app's dSYM covers Rust frames; PS §7 strips debug info. | Publish dSYMs and native symbols with each release. Panic messages carry a build id and module-relative offsets. |
| i | **`forbid(unsafe_code)` and FlatBuffers.** ARCH §10 forbids `unsafe` in `merfolk-scene`, which holds FlatBuffers generated code, and that code uses `unsafe`. | Decide the scene encoding from the walking skeleton's numbers, then state the exception or use a safe hand-written writer. |

## 4. Scope to cut or defer

The most likely way this project fails is breadth before a vertical slice. Seven documents exist and no code does.

| Cut or defer | Why it can wait |
|---|---|
| Versioning, `upgrade()` migrations and generated types for the layout graph and the scene | First-party players ship in the same package as the core. There is no outside consumer to protect. |
| The 1.0 tag on semantic models at M2 | Cross-family structure is unknown until a second family exists. |
| The dagre port (dugong), its Mermaid wrapper and the layout-coordinate oracle | One engine at M1. Add a compatibility engine when a host asks. |
| `Mobile` and `Linear` policies, `FoldChains`, `CollapseClusters`, `Orthogonal`, a public `PhasedLayered` | No adaptation has been implemented yet. Design the enum from working code. |
| Gradients, blur, inner shadow, `RendererCaps`, degradation ladders, the `native` and `handDrawn` looks, locks, harmonise | THEME's own finding: the Mermaid 12 default look "uses no gradient and no blur". Solid paints and a hard offset shadow cover it. Reserve the union slots; implement `Solid`. |
| The golden-image matrix (renderers × 4 quality rungs × 3 schemes × 3 looks × about 60 fixtures) | About 2,160 images per renderer. Start with one renderer per platform × 2 schemes × 60 fixtures. |
| `lite` and `full` prebuilt flavours | A packaging problem for after there is something to package. |
| ELK-JSON as the engine's data model | ELK is deferred. Use a typed internal graph and keep ELK-JSON as an import and export adapter. |
| UniFFI and JNA | See section 8.4. |

**Replace the spike list with a walking skeleton.** M0 becomes: a flowchart subset, parsed in Rust, laid out by the simplest possible layered pass, emitted as a scene, measured and drawn by real Swift and Kotlin views. That one slice produces a first size number (spike S1), the boundary cost (S3) and the first honest version of the measure protocol, the scene and the cache key. S2 and S5 leave the critical path. The two iOS coexistence spikes from 3.5 run alongside it, because they decide the core language and need almost no merfolk code.

## 5. Contradictions between documents

| Side A | Side B |
|---|---|
| ADR 0007: no mode matches Mermaid 12's default ELK geometry | ADR 0006: "The default dagre engine is compared against 12.2.0 with `layout: dagre`. The ELK module is compared against the 12.2.0 default." |
| ADR 0005 History 19:00: the ELK module is "deferred, possibly indefinitely" | ADR 0005 Decision still specifies `merfolk-layout-elk`; ARCH §10 and the §13 M5 row still contain it |
| ADR 0005 Decision: `layout: elk` "falls back to dagre with a warning diagnostic" | ADR 0005 History: "gets the default engine plus an info diagnostic" |
| ADR 0007: M1's exit criteria must change | ARCH §13 M1 still reads "layout (dagre)" |
| ARCH §8.3: phone-tuned engines are a separate, opt-in choice | ADR 0007: the adaptive policy is the default |
| ARCH §3.5: paints are "theme tokens, not colours"; the scene has no gradient or shadow | THEME §5.1: `ColorRef = Token(id) \| Literal(rgba)`, plus gradient paints and effects |
| ARCH §14.3: the neo look needs gradients and drop shadows | THEME: the v12 default uses neither |
| ADR 0004: renderers are about 1–2k lines each | THEME: renderers probe capabilities, run two degradation ladders and keep shadow caches |
| PELE §8 step 5: "Put the responsive layer in the facade" | LS §6: the responsive layer is an engine wrapper |
| Performance: 100-node layout under 5 ms (ARCH) | 4–6 layouts under 10 ms at 50 nodes (LS §4.2); 250 ms deadline (ARCH §12) |
| ADR 0003: iOS and Android get "identical layout behaviour" | Only true for identical text metrics, and the two platforms measure differently |
| LS: crate named `merfolk-layered` | ARCH §10: crates follow `merfolk-layout-*` |
| ADR 0003 Consequences and the PS §10 table: S4 is "optional" | ADR 0003 History and PS §11a: "S4 is promoted to recommended" |
| ADR 0003 and ARCH §3.5: the scene is zero-copy, "a DirectByteBuffer on Android" | PS §6: whether that is possible is "(uncertain) … unverified" |
| PS §3.5 and ADR 0003: (f) is the primary fallback if S1 or S3 fail | PS §10: "S1 or S3 failing on its own does not flip"; PS §3.1 ranks (b) second |
| ARCH §10: no `serde_json` in the mobile path | ARCH §3 and THEME §4: both bindings accept theme JSON |
| ARCH §3.1: a recursive-descent parser | ARCH §12 and PS §5.3: no recursion on attacker-controlled depth |
| ARCH §10: the Rust facade holds the scene cache | ARCH §11: `MermaidEngine` on each platform holds an LRU with a synchronous peek |
| PS §5.2: every call runs on `Dispatchers.Default` | Research on text: treat Compose `TextMeasurer` as UI-thread-confined |
| Flowchart-only size: 600 KB (PS §10 S1) | 1.2 MB (ARCH §13 M1); 1 MB (core-language research) |

PS §7 also still budgets for "dagre; ELK optional", and the PS §12 History is out of time order.

**Proposed rule:** a decision document never contains text that its own History contradicts. When a decision is reversed, the body is rewritten and the old text moves to History.

## 6. Critical API surfaces

"Critical" here means expensive to change once someone else depends on it. The right question for each surface is who is on the other side.

| # | Surface | Who is on the other side | State today | Tier at 1.0 |
|---|---|---|---|---|
| 1 | **Host view API**: `MermaidView`, the `Mermaid()` composable, `MermaidStyle`, tap callbacks, sizing, loading and error states | Every app that adopts merfolk | No design doc | Stable |
| 2 | **Measure protocol** `merfolk.measure` and the measurer fingerprint | Every host and every custom measurer | Too thin (3.3) | Stable |
| 3 | **Source dialect and compatibility promise**: Mermaid 12.2.0 baseline, strict and lenient modes, `config.merfolk.*` keys | Everyone who writes a diagram | Partly specified; "parity" is ambiguous (3.5 f) | Stable |
| 4 | **Diagnostics**: codes, severities, source spans, position encoding | Hosts that show errors; editors | Shape only; no code registry; UTF-8 versus UTF-16 offsets undecided | Stable |
| 5 | **Theme token names and the style cascade** | Hosts that brand diagrams | Inconsistent across docs (3.5 a) | Stable (names); the cascade can grow |
| 6 | **Element identity**: ids such as `node:A` and `edge:A->B#0` | Accessibility focus, tap handlers, animation, streaming | Specified; `#0` shifts when an edge is inserted earlier | Stable |
| 7 | **C ABI and job lifecycle**: start, step, provide, cancel, close, plus the session handle; buffer ownership; error codes; threading rules | merfolk's own Swift, Kotlin, KMP and Dart bindings | Under-specified (3.2) | Internal, version-locked to the bindings |
| 8 | **Scene format**: ops, side tables, element table, palettes | merfolk's own players | ARCH and THEME describe different scenes; encoding chosen before the benchmark | Internal until a third-party renderer exists |
| 9 | **Cache-key composition** | Nobody directly, but a wrong key shows a stale diagram | Three definitions (3.5 b) | Internal, with one normative table |
| 10 | **Semantic model per family** | Linters, editors, parser-only adopters | Shape and one example | Preview |
| 11 | **`LayoutEngine`, `LayoutOptions`, `Adaptation`** | Nobody until a second engine exists | Sketched, and wrong (3.1) | Internal |

Two points follow from the table.

- **The surfaces with outside dependants are 1 to 6, and two of them have no design.** The view API and the session handle for streaming are where the next design effort should go.
- **The scene matters most technically but does not need to be public.** It has several implementations (Swift, Kotlin, later TypeScript and Dart), so it needs a written spec and shared test fixtures. Because every player ships with its core, it does not need a migration story.

The real boundary, written as the C header the bindings would wrap:

```c
// Lifecycle. One job renders one source once. A job is used from one thread at a time.
mf_job*   mf_job_start(const uint8_t* request, size_t len);     // source + style + viewport + policy
mf_status mf_job_step(mf_job*, mf_buf* out);                     // -> NEEDS_MEASURE(requests) | DONE(scene) | ERROR(diagnostics)
mf_status mf_job_provide(mf_job*, const uint8_t* results, size_t len);
void      mf_job_cancel(mf_job*);                                // the only call allowed from another thread
void      mf_job_close(mf_job*);

// Stateless helpers.
mf_status mf_parse(const uint8_t* source, size_t len, mf_buf* out);   // diagnostics, optional model
mf_status mf_estimate_size(const uint8_t* request, size_t len, mf_size* out);
uint32_t  mf_abi_version(void);
```

`mf_buf` is host-allocated memory that the core fills; if it is too small the call reports the size needed. No function returns a pointer into Rust-owned memory, and no function calls back into the host. A `mf_job*` is an index into a handle table with a generation counter, so a stale handle yields an error code. PS §8 (Dart "over the same C ABI") and ARCH §11 (Kotlin/Native cinterop) already assume this header exists; no document defines it.

## 7. Recommended design in pictures

The recommended design is the current one with the fixes from section 3. Nothing here replaces ADR 0003's choice of a Rust core with native views.

### Figure 1. Who owns what

```mermaid
flowchart TB
  subgraph HOST["Host app: Swift or Kotlin"]
    APP["App code"]
    VIEW["merfolk view"]
    ENG["Engine: worker, scene cache, session"]
    MEAS["Platform text measurer"]
    PLAYER["Scene player"]
  end
  subgraph CORE["Rust core: one library per platform"]
    JOB["Job state machine"]
    PARSE["Parsers"]
    PLAN["Adaptive planner"]
    LAY["Layout engine"]
    FAM["Family geometry: sequence, gantt, pie"]
    BUILD["Scene builder"]
  end
  APP -->|"source, style"| VIEW
  VIEW -->|"render request with viewport"| ENG
  ENG -->|"C ABI: start, step, provide"| JOB
  JOB -->|"source"| PARSE
  PARSE -->|"semantic model"| PLAN
  PLAN -->|"graph families"| LAY
  PLAN -->|"other families"| FAM
  LAY -->|"positions"| BUILD
  FAM -->|"positions"| BUILD
  BUILD -->|"scene bytes"| JOB
  JOB -.->|"measure requests, then scene, as bytes"| ENG
  ENG -->|"text batch"| MEAS
  MEAS -->|"line metrics"| ENG
  ENG -->|"immutable scene"| PLAYER
  PLAYER -->|"draws into"| VIEW
```

Only bytes cross between the two boxes, and only in response to a host call. The host owns everything it holds, so no core memory is alive while a view draws.

### Figure 2. One render, end to end

```mermaid
sequenceDiagram
  participant V as View on main thread
  participant E as Engine on worker
  participant C as Rust core
  participant T as Platform text
  V->>E: render source at width 358
  E->>C: job_start
  E->>C: job_step
  C-->>E: needs measurement, 14 labels
  E->>T: measure batch
  T-->>E: line metrics and break widths
  E->>C: job_provide
  E->>C: job_step
  C-->>E: done, scene bytes
  E->>C: job_close
  E-->>V: scene, owned by host
  V->>V: play draw ops
  Note over V,E: Dark mode switch picks another palette in the scene and repaints
  Note over V,E: Tap is hit-tested by the player against the element table
```

The core is called four or five times per render and never afterwards. Theme switches and taps involve no native call.

### Figure 3. Job lifecycle

```mermaid
stateDiagram-v2
  [*] --> Ready: job_start
  Ready --> NeedsMeasure: step returns requests
  NeedsMeasure --> Ready: provide results
  Ready --> Done: step returns scene
  Ready --> Failed: step returns diagnostics
  Ready --> Cancelled: cancel
  NeedsMeasure --> Cancelled: cancel
  Done --> [*]: close
  Failed --> [*]: close
  Cancelled --> [*]: close
```

The job is the only stateful object at the boundary. The `Ready` to `NeedsMeasure` loop runs at most three times.

### Figure 4. What each kind of change costs

```mermaid
flowchart TB
  C1["Source text changes"] -->|"re-enter at"| P["1. Parse"]
  C2["Width class, font scale, metric tokens, policy"] -->|"re-enter at"| L["2. Measure and lay out"]
  C3["Geometry tokens: stroke width, corner radius, look"] -->|"re-enter at"| B["3. Build scene"]
  C4["Colour scheme, paint tokens, contrast setting"] -->|"re-enter at"| R["4. Paint"]
  P -->|"semantic model"| L
  L -->|"positioned layout"| B
  B -->|"scene"| R
```

Each stage caches its output under a key made of its own inputs plus the key of the stage above. A change re-enters at one stage and everything above it is reused. This table of inputs per stage is the single cache-key definition the docs lack.

### Figure 5. Where the adaptive ladder sits

```mermaid
flowchart TB
  subgraph NOW["As designed in LS section 6"]
    J1["Job: measures once"] -->|"graph with fixed label sizes"| A1["AdaptiveLayout wrapper"]
    A1 -->|"retries with new options"| E1["Layout engine"]
    A1 -.->|"needs new label sizes, cannot ask"| M1["Text measurer"]
  end
  subgraph FIX["Recommended"]
    J2["Job planner: owns the ladder"] -->|"asks for break widths, at most 3 rounds"| M2["Text measurer"]
    J2 -->|"layout attempts"| E2["Layout engine"]
    J2 -->|"same viewport and policy"| F2["Family geometry"]
    J2 -->|"adaptation report"| S2["Scene"]
  end
```

Moving the ladder up one level gives it access to measurement, lets sequence and gantt use the same policy, and leaves the layout engine a plain function.

### Figure 6. The three ways to share a core

```mermaid
flowchart TB
  subgraph OC["Option c, recommended: one Rust core"]
    C1["Swift views"] -->|"C ABI"| C3["Rust core"]
    C2["Kotlin views"] -->|"JNI, about 8 functions"| C3
  end
  subgraph OB["Option b: one Kotlin Multiplatform core"]
    B1["Swift views"] -->|"ObjC framework plus Kotlin Native runtime"| B3["Kotlin core"]
    B2["Kotlin views"] -->|"plain Kotlin call"| B3
  end
  subgraph OF["Option f: two native cores"]
    F1["Swift views"] --> F3["Swift core"]
    F2["Kotlin views"] --> F4["Kotlin core"]
    F3 -.->|"every fix ported by hand"| F4
  end
```

Each option moves the cost to a different place: (c) pays with a native library on Android, (b) pays with a second runtime on iOS, (f) pays with every parser and layout written twice.

## 8. Why this design

"Ideal" is a strong word for a design with no code behind it. The claim here is narrower: under the stated constraints, this is the best available trade, and section 9 names the measurements that would overturn it.

The constraints are: native iOS and native Android apps first; small binary; mobile performance; adoptable in layers; web, Flutter and React Native later; an owner who knows JNI well and distrusts it for good reason.

### 8.1 The core is shared because the work is in the core

Mermaid has more than 25 diagram grammars, and upstream changed defaults three times in two months. Two hand-written cores (option f) would double the largest cost in the project and drift apart, and users would see different layouts for the same source on two phones. One core means one conformance run against about 2,150 fixtures.

### 8.2 Rust, because of what each alternative costs on the other platform

| Option | iOS cost | Android cost | Reach beyond mobile |
|---|---|---|---|
| (c) Rust core | Small static library | One `.so` per ABI, 16 KB alignment, symbols | WebAssembly, Dart FFI, C |
| (b) Kotlin Multiplatform core | Kotlin/Native runtime and an ObjC-shaped API in Swift apps | None: plain Kotlin | Weak |
| (e) Swift core | None | About 18–64 MB of Swift runtime and Foundation | Weak |
| (a) Compose Multiplatform UI | About 9–25 MB and non-native text | Small | Medium |
| (f) Two native cores | None | None | None |

Rust is the only option whose cost on both primary platforms is a small native library and whose reach covers every later target. Its real cost is the Android native boundary, which section 8.4 shrinks to something auditable.

Option (b) is the close second, and it wins outright on Android. It loses only if Kotlin/Native is heavy or awkward inside Swift apps, and that is exactly what has not been measured (3.5). If the two coexistence spikes come back level, the owner's own fluency in Kotlin is a fair tie-breaker towards (b).

### 8.3 The scene, because it makes views cheap and correct

A view layer that only replays draw operations is small enough to write natively for each platform. That is what makes native text, native accessibility and native scrolling affordable. An immutable scene also gives clean threading: build on a worker, draw on the main thread, share nothing mutable.

A typed node tree would restyle and animate more easily, but each shape would then be implemented once per platform and would drift. The middle path is recommended: keep the op stream, group ops by element with a per-element transform, and let players compile each element once into a platform object (`CGPath`, `RenderNode`). That buys selection highlight and per-element animation later without typed shapes.

### 8.4 A boundary small enough to write by hand

The design already makes the boundary bytes, handles and status codes. For that shape a binding generator earns little.

- **UniFFI on Android today means JNA**: about 176 KB per ABI, reflection that R8 can break, and a planned migration off it (PS §5.6).
- **Eight C functions need about eight JNI natives.** The owner can audit every one. Each takes and returns primitive arrays or direct buffers the JVM owns. None stores a `jobject`, calls into the JVM or attaches a thread.
- **A C ABI is the common denominator.** Swift imports it directly. Kotlin/Native cinterop, Dart FFI and WebAssembly bindings all wrap the same header.

This is a recommendation, not a finding. Spike S3 should confirm it, and it is the owner's call as the person with the JNI experience.

### 8.5 Fewer promises

Every public versioned format is a promise that outlives the code. Stabilising six surfaces that outsiders touch (section 6, rows 1–6) and keeping the rest internal lets the scene, the layout graph and the engine trait change freely while the first three diagram families teach us what they should be.

## 9. What would change the recommendation

| Measurement | Result that flips it | New direction |
|---|---|---|
| Rust core size, measured as host install delta with the real layout engine | Over 2.5 MB arm64 for the full set with no path down | (b) if its iOS numbers are better, otherwise fewer families |
| Rust coexistence on iOS | merfolk cannot link beside another Rust library without symbol clashes | Dynamic framework; if that fails, reopen (b) |
| Kotlin Multiplatform coexistence on iOS (spike S4) | Two frameworks link and run cleanly, and the core adds no more than Rust does | (b) becomes the better choice for this owner |
| Host survey | Early adopters are mostly Kotlin Multiplatform apps | (b) Kotlin core with native views |
| Boundary cost on a mid-range Android phone | Copying the scene shows up in frame time | Revisit zero-copy with an explicit ownership protocol |
| Compound-graph bake-off | The Pele-derived engine fails on real nested flowcharts | Clean-room layered engine, or dagre port first |

## 10. Decisions asked of the owner

1. **Move the adaptive ladder into the job** (3.1) and rewrite LS §6 and ADR 0007 to match?
2. **C ABI with hand-written JNI instead of UniFFI** (8.4), or keep UniFFI for a first version?
3. **Adopt the stability tiers** in section 6, and drop migrations and generated types for internal formats?
4. **Replace the spike list with the walking skeleton** as M0 (section 4)?
5. **Run both iOS coexistence spikes as mandatory** (3.5) before ADR 0003 is accepted?
6. **Approve one clean-up pass** over ARCH, PS and ADRs 0003–0007 to remove the contradictions in section 5?
7. **Bake-off approval** is still pending from the earlier session: it needs permission to run third-party layout code.

## 11. Limits of this review

- Nothing was compiled, benchmarked or rendered. The review reasons from the documents and their cited research.
- The two research notes on Mermaid internals and the neo look were not re-read; claims the design docs cite from them were taken as cited.
- A few external facts were checked by web search, some against secondary sources only:
  - Mermaid 12 defaults to ELK for seven families.
  - Pele exists and is width-responsive.
  - FlatBuffers' Kotlin generator targets the JVM only, which matters for a Kotlin/Native player, and its Rust output uses `unsafe` ([flatbuffers #6627](https://github.com/google/flatbuffers/issues/6627)).
  - UniFFI documents zero-copy for byte arguments passed into Rust, not for Rust-owned bytes returned ([UniFFI bytes](https://mozilla.github.io/uniffi-rs/latest/types/bytes.html)).
  - Duplicate `rust_eh_personality` symbols when linking two Rust static libraries are a known problem class ([rust #100774](https://github.com/rust-lang/rust/issues/100774)); not confirmed for Apple's linker on current Rust.
  - `java.lang.ref.Cleaner` arrived in Android API 33, so older devices need another clean-up path.
- The Mermaid diagrams in this document were written by hand and not rendered locally.

## History

- 2026-11-10T22:45-08:00 — Written after the owner asked for a soundness review, the critical API surfaces and system diagrams.
- 2026-11-15T16:45-08:00 — Added a plain-language table of the decision records and a short glossary, after the owner pointed out that labels such as "ADR 0007" were used without explanation.
