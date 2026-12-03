# AGENTS.md

## 1. Purpose and Priority Order

Irminsul Codex is an Android application for Genshin Impact account data retrieval, deterministic analysis, and progression intelligence. Kotlin and Jetpack Compose are the current implementation baseline. `docs/SPECS.md` defines the long-term product direction.

This document is the primary repository-wide engineering contract for AI coding agents and automated contributors. Read and follow this document before you inspect or modify any file.

Apply this priority order to every task:

1. **Data integrity over convenience:** Never lose, fabricate, or silently coerce valid account data.
2. **Security over shortcuts:** Protect credentials, account boundaries, and platform surfaces on every change.
3. **Honest failure over false success:** Never present missing, stale, partial, or failed data as complete.
4. **Deterministic authority over AI guesses:** Keep numerical calculations, validation, and rules in tested application logic.
5. **Measured outcomes over preservation or rewrites:** Keep existing architecture and behavior when they serve the approved outcome; replace them when evidence shows a better, maintainable solution.
6. **Evidence over assumptions:** Report only results backed by observed source, test, CI, or device evidence.

## 2. Repository Identity and Context Isolation (Highest Priority)

This repository is **Irminsul Codex**. The only canonical repository is `berao609/Irminsul-codex`.

These rules override conversation carryover, summaries, remembered workflows, examples, and instructions from any other project:

- **Repository lock:** Verify and use `berao609/Irminsul-codex` for every GitHub, file, branch, commit, issue, PR, workflow, and CI action. Do not infer a repository from a prior conversation or a similar name.
- **Instruction isolation:** Follow only instructions stored in this repository (`AGENTS.md`, `README.md`, and task-relevant docs). Do not import governance rules, edit limits, handoff formats, paths, milestones, or workflows from another repository.
- **Context quarantine:** Ignore details from other projects even when they appear in chat history, memory, summaries, or tool output. Do not mention or consult another project unless the user explicitly switches projects.
- **No cross-project writes:** Do not create, edit, commit, or modify any other repository during Irminsul Codex work. Do not copy external project files or procedures into this repository without explicit authorization.
- **Path and evidence discipline:** Resolve every path relative to this repository. Verify the target file, current branch, working-tree state, current blob SHA, and intended diff before editing. Verify the commit SHA, CI run, and artifact before reporting status.
- **Conversation reset:** Re-anchor to this repository and this file at the start of each new task. Do not carry over a prior branch, PR, plan, or unfinished work unless you verify it in this repository and it applies to the new task.

Verify this preflight identity before starting work:

```text
Project: Irminsul Codex
Repository: berao609/Irminsul-codex
Default branch: main
```

## 3. Task-Specific Context Retrieval

Read `AGENTS.md` first. Then read only the repository files required for the active task:

- **All tasks:** Inspect the exact source files, tests, and config files that the change can affect. Check the current branch and recent commits before editing.
- **Product behavior or UI:** Read the relevant `README.md` sections for implemented behavior, navigation, and limits. Read `docs/Irminsul Codex UI Design Instructions.md` for UI rules. Read `docs/SPECS.md` when the task changes agreed product behavior, architecture, data ownership, privacy, or technical boundaries.
- **Architecture or data models:** Read the relevant sections of `docs/SPECS.md` and the affected domain, data, and presentation source and tests.
- **Active milestones or UI batches:** Read the relevant entries in `docs/PROGRESS_MILESTONES.md`, the applicable sections of `docs/Irminsul Codex UI Design Instructions.md`, and the active initiative plan. The milestone record and UI design instructions are the current sources for UI batches.
- **Build, dependencies, or CI:** Inspect `app/build.gradle.kts`, `gradle/libs.versions.toml`, `settings.gradle.kts`, and the affected `.github/workflows/` file. Verify dependency usage before adding, updating, or removing packages.
- **Versioning, signing, or releases:** Read `version.properties` and `RELEASE_PROCESS.md` before making changes.
- **Narrow bug fixes or isolated refactors:** Read only the affected source, tests, and directly relevant docs. Do not load unrelated specifications or full milestone history.

Do not skip a relevant file to save context. Do not read unrelated files merely because they exist. Re-evaluate required files when task scope changes.

## 4. Architecture and Layer Boundaries

- **Current implementation baseline:** Android, Kotlin, Jetpack Compose, and Material 3. This is the preferred starting point, not an unconditional restriction for the approved HoYoLAB Experience Modernization.
- **Technology selection:** Evaluate native Compose, hybrid, WebView, or another suitable Android implementation when a real design or functional requirement warrants it. Compare fidelity, Android usability/accessibility, security, privacy, data boundaries, performance, lifecycle, offline behavior, maintainability, dependencies, and long-term cost. Choose the simplest approach that meets the requirements; document material trade-offs before changing implementation architecture.
- **Layered structure:** Separate `presentation`, `domain`, `data`, and `integration` responsibilities. Keep `domain` independent of Android UI, Room, OkHttp, WebView, and AI SDKs.
- **Local-first data:** Store primary account data on-device. Do not add a mandatory cloud backend without an explicit architecture decision.
- **Single module and lightweight composition:** Keep one Gradle app module. Wire repositories, databases, credential stores, and HTTP clients as instantiable classes inside a lightweight `AppContainer`. Do not add DI frameworks (Hilt, Koin), annotation processors, or extra Gradle modules without a measured benefit.
- **No stateful global singletons:** Do not use static Kotlin `object` singletons for stateful network or storage clients; keep dependencies injectable for unit and `MockWebServer` tests.
- **Declarative Composables:** Composables MUST only render observable UI state, emit user actions, and hold local UI-only presentation state. Composables MUST NOT read or write `SharedPreferences`, call Android Keystore, query Room, parse bundled assets, write SAF files, run authoritative account calculations, or open HTTP connections.
- **Single network boundary:** Route every external HTTP call through `data/` or `integration/`. Do not instantiate `HttpURLConnection` or third-party API clients inside `presentation/`.
- **Clean boundary models:** Map transport DTOs (`DailyNote`, `AccountProfile`, API JSON) to domain models at the data boundary. Keep provider-specific request details and Room entities out of domain models and UI state.
- **Preserve behavior and retire dead code:** Keep existing behavior intact unless the authorized task changes it. Delete superseded UI screens, unused callbacks, and orphaned helpers in the same PR that replaces them.


### 4.1 Code Organization and Maintainability

Code in this repository MUST be organized so that developers can understand, test, modify, and extend it safely. Prefer clear responsibility boundaries and cohesive components. Do not optimize only for fewer lines or faster initial implementation.

- **Cohesive responsibilities:** Keep each class, function, file, and package focused on a clear responsibility. Separate independent concerns when combining them makes ownership, behavior, or testing difficult.
- **Appropriate structure:** Place code in packages and files according to its domain and role. Use descriptive names and predictable locations. Avoid oversized classes, god objects, catch-all utility files, and unrelated feature logic grouped together.
- **Avoid over-fragmentation:** Do not split code into tiny files, layers, interfaces, wrappers, or abstractions without a practical benefit. Introduce abstractions when they clarify a boundary, remove meaningful duplication, enable testing, or support a real extension point.
- **Control dependencies:** Keep dependencies explicit. Prefer constructor injection and existing project patterns where they improve testability and ownership. Avoid hidden global state, unnecessary coupling, and circular dependencies.
- **Reuse with judgment:** Consolidate genuinely shared, stable behavior. Do not force unrelated or superficially similar behavior into one generic implementation. Keep feature-specific logic close to the feature that owns it.
- **Maintain consistency:** Follow the established architecture, package conventions, naming, formatting, and error-handling patterns. Do not introduce a competing pattern without a clear, documented reason.
- **Keep changes maintainable:** Prefer small, coherent changes. Remove code made obsolete by the change, and update affected callers, tests, and documentation. Do not leave duplicate implementations, unused abstractions, dead branches, or temporary workarounds without a stated reason.
- **Design for verification:** Keep deterministic logic independently testable. Make important behavior and dependencies observable in tests. Avoid designs that require broad UI, network, or storage setup to test simple domain behavior.
- **Refactor for a reason:** Refactor when it reduces real complexity, fixes a structural cause, or makes the requested change safer. Do not expand task scope for cosmetic restructuring or speculative future needs.

Before completing a code change, review the affected code for responsibility boundaries, unnecessary complexity, duplication, naming, dependency direction, testability, and consistency with the existing architecture.

## 5. Security, Privacy, and Platform Hardening

Security rules apply to all tasks, even when security is not the primary objective.

### 5.1 Secrets, credentials, and account isolation
- **Zero secret exposure:** Never hardcode, log, print, commit, or include HoYoLAB cookies, passwords, AI API keys, signing passwords, or keystore contents in source code, exceptions, exports, or AI prompts.
- **No personal data in source control:** Do not commit personal account JSON exports, real UIDs or IGNs in test fixtures, keystore files, or `.obsidian/` workspace state.
- **Android Keystore encryption:** Encrypt HoYoLAB cookies and future AI API keys with 256-bit `AES/GCM/NoPadding` backed by `AndroidKeyStore`. Do not describe ordinary `SharedPreferences` as encrypted storage.
- **Isolated, crash-safe credential store:** Store encrypted credentials in a dedicated preference file separate from UI preferences. Synchronize Keystore operations with a lock. Run `.commit()` off the main thread for credential writes and clears. Never auto-generate a Keystore key inside a `decrypt()` read path.
- **Explicit credential failures:** Surface decryption and key-invalidation errors explicitly. Credential failure MUST NOT silently create a new state that looks like a successful recovery.
- **Atomic sign-out and account isolation:** Treat sign-out and account switching as account-isolation operations, not UI navigation. Cancel all active `ViewModel` jobs, clear all in-memory snapshot, profile, and UI state across every tab, and gate every authenticated destination. Prevent late results from a previous account from updating the active account's UI or storage.
- **No cached authorization:** Never treat cached authentication or session state as proof of current authorization.

### 5.2 Network, WebView, and platform boundaries
- **Authenticated HTTP clients:** Set `followRedirects(false)` and `followSslRedirects(false)` on every `OkHttpClient` that sends cookies or API keys. Set explicit `connect`, `read`, `write`, and `call` timeouts. Enforce a maximum response-body byte limit. Close response resources cleanly.
- **Safe URL construction:** Build all request URLs with `HttpUrl.Builder.addQueryParameter(...)`. Never concatenate UIDs, tokens, or server codes into raw URL strings. Validate numeric UIDs and allowlisted server codes before sending requests.
- **Sanitized errors:** Catch and sanitize HTTP and platform exceptions before displaying or logging them so malformed headers or tokens cannot leak.
- **Hardened WebView authentication:** Enforce an explicit `https://` host allowlist in `shouldOverrideUrlLoading`. Disable `allowFileAccess`, `allowContentAccess`, and `MIXED_CONTENT_NEVER_ALLOW`. Do not attach unsafe JavaScript bridges. Call `CookieManager.flush()` inside the `removeAllCookies` completion callback. Clear `WebStorage.getInstance().deleteAllData()`. Run full WebView cleanup inside `onRelease` or `DisposableEffect`.
- **Validated remote media URIs:** Require an `https://` scheme on every untrusted image or asset URL before passing it to Coil (`AsyncImage`, `SubcomposeAsyncImage`). Reject `http://`, `file://`, and `content://` values from external JSON.
- **Binder IPC and file sharing:** Never pass payloads larger than 256 KB through `ClipboardManager`, `Intent` extras, or `SavedStateHandle`. Use Storage Access Framework (SAF) or a scoped `FileProvider` with explicit cleanup and size checks for large exports.
- **Manifest and release hardening:** Keep `android:allowBackup="false"`. Configure `data_extraction_rules.xml` to exclude credentials and Room databases from cloud backup and D2D transfer. Configure `network_security_config.xml` with `cleartextTrafficPermitted="false"`. Enable R8 (`isMinifyEnabled = true`) with verified `proguard-rules.pro` rules for release builds. Do not weaken security settings to simplify debugging.

## 6. State, Concurrency, and Lifecycle

- **MVVM with unidirectional data flow:** `ViewModel`s own durable screen state via immutable `StateFlow`. Collect state with `collectAsStateWithLifecycle`. Keep transient UI events separate from durable screen state.
- **Configuration-safe ownership:** Do not store sync coordinators, channel states, or in-flight `rememberCoroutineScope` network jobs in Compose `remember`. Own them in a `ViewModel` so rotation or theme changes do not drop work or re-trigger startup fetches.
- **Synchronous concurrency guards:** Reserve loading or in-flight flags synchronously before `viewModelScope.launch`, or serialize overlapping work with explicit `Job` handles or a `Mutex`. Cancel obsolete jobs on supersede, UID switch, or sign-out. Reset loading flags in a `finally` block.
- **Strict cancellation propagation:** Propagate `CancellationException` everywhere. Never catch and convert `CancellationException` into success, a generic error, or `Result.failure`.
- **Cache-first, stale-while-revalidate:** Render valid cached snapshots immediately while refresh runs independently. Do not blank out `intelligenceOverview` or valid cached content with a blocking spinner during refresh. Preserve last-known-good data when refresh fails. Replace cached sections only with validated results.
- **Separate lightweight and heavy syncs:** Keep startup cache restoration and Home Daily Note / profile refreshes separate from full multi-endpoint Battle Chronicle exports. Do not fire duplicate requests to the same HoYoLAB endpoint during one refresh.
- **Complete error wiring:** Surface both transport/auth errors and domain/analysis errors on every screen that triggers retrieval or analysis. Never display recovery text that points to removed UI controls.
- **Scoped UI state and savers:** Clear mode-specific filters and guard filter predicates by active mode when switching entity types (such as Character and Weapon). Supply an explicit `listSaver` or `mapSaver` for non-primitive `rememberSaveable` state.

## 7. Data Integrity, Parsing, and Deterministic Logic

- **Lossless preservation:** Preserve source account data unless a documented schema or deliberate transformation requires change. Do not run lossy conversions to simplify UI models.
- **Explicit data states:** Keep `Available`, `Stale`, `Missing`, `Unavailable`, `Failed`, and real `0` / `false` values distinct. Never coerce missing, null, `NaN`, `Infinity`, fractional, or malformed values into `0`, `false`, or empty success.
- **Shared strict parsers:** Centralize strict JSON integer, long, boolean, and `https://` URL parsing helpers. Map malformed JSON containers and wrong field types to `DataValue.Failed`, not `DataValue.Missing`.
- **Section-aware batch semantics:** Keep retrieval, freshness, and failure states independent per section. If a multi-batch fetch retrieves 0 valid items and records 1 or more batch failures, emit `FAILED`—never `PARTIAL` with an empty list. Do not mark a snapshot complete when any required section failed or was skipped.
- **Honest export scope:** Never describe selected-section JSON exports as complete raw API archives or complete account inventories.
- **Explicit identity matching:** Match multi-server records by `game_role_id == uid` and represent equipped equipment by unique ownership/instance keys rather than collapsing distinct copies by template ID or list position.
- **Clock-anchored time logic:** Compute section freshness and live countdowns (Resin, Parametric Transformer) from `retrievedAt` and an injectable `Clock` (or monotonic clock for elapsed durations). Reject invalid/future timestamps explicitly. Never rely on unconfigured mapping-time defaults or unanchored `delay(1000)` decrement loops.
- **Boundary and temporal verification:** Check every trailing record in sorted range/segment loops so duplicate or overlapping segments are never skipped by an early `break`. Verify temporal inequalities (`reviewedAt >= retrievedAt`) with realistic timestamps. Validate lookup catalogs against sanitized real API payloads.
- **Numeric safety:** Use checked integer arithmetic (`Math.addExact`) or `BigDecimal` where overflow or precision loss can distort totals. Preserve units and explicit rounding rules.
- **Incremental serialization:** Use typed Kotlin models at stable boundaries. Version breaking export schema changes explicitly with fixture compatibility tests.
- **Kotlin destructuring limit:** Do not destructure a `List` into more than five values. Use named result models or indexed access for larger sets.

## 8. Persistence, Caching, and Performance

- **Bounded Room retention:** Pair every append-only Room table with a bounded pruning policy inside `save()`, an explicit `DELETE` DAO query for privacy cleanup, and a metadata-only history query that does not load raw JSON chunks. Ensure pruning never deletes data still referenced by an active operation.
- **Transactional, indexed queries:** Wrap multi-table reads (snapshot header + JSON chunks) in `database.withTransaction`. Fail explicitly when chunk rows are missing on v2+ snapshots. Align composite keys and indexes (`uid`, `server`, `exportedAtEpochMillis`) across account tables.
- **Safe database migrations:** Preserve user data across schema upgrades with explicit `Migration` implementations. Do not enable destructive migration fallbacks without explicit user approval. Verify every migration path with Room `MigrationTestHelper` against checked-in schema JSON files.
- **Cached offline assets:** Parse bundled JSON and GZIP game assets once per process behind a synchronized cache. Do not re-read or decompress assets on every screen open or item tap.
- **Main-thread discipline:** Run network I/O, disk I/O, SAF writes, Keystore IPC, large UTF-8 byte conversions, and large JSON line-splitting on `Dispatchers.IO` or `Dispatchers.Default`. Keep dispatchers injectable for tests.
- **Compose performance rules:**
  - Precompile all `Regex` instances as `private val` constants.
  - Memoize sorting, filtering, and presentation mapping with `remember(inputs)` or compute them in a `ViewModel`.
  - Use `LazyRow` or `LazyColumn` with stable `key`s for variable-length rosters instead of eager `Row` + `horizontalScroll`.
  - Do not nest fixed-height `LazyVerticalGrid` containers inside a `verticalScroll` parent.
  - Never mutate Compose state inside composable slot lambdas (such as `SubcomposeAsyncImage(error = { ... })`). Use callback parameters (`onError = { ... }`).

## 9. UI, Accessibility, and Design System

- **HoYoLAB Experience Modernization:** Follow `docs/Irminsul Codex UI Design Instructions.md` as the binding whole-app design and phase authority. HoYoLAB references govern visual and interaction direction where applicable; existing layouts, components, architecture, and technology may change when justified by the approved scope.
- **Evidence provenance:** Distinguish directly observed reference properties, reasoned inferences, and newly designed properties. Do not present inferred design as extracted fact. Do not fabricate account data, game values, material costs, or source-backed behavior.
- **Protected invariants:** Visual fidelity does not authorize weakening security, privacy, credential protection, account isolation, data integrity, deterministic calculations, or honest failure states.
- **UI design authority:** Follow `docs/Irminsul Codex UI Design Instructions.md` and the active modernization phase. HoYoLAB references govern visual and interaction direction where applicable. The current Compose implementation is a baseline, not a mandatory rendering technology; evaluate alternatives against documented selection criteria.
- **Input usability:** Prefer touch-based selection and suitable controls for app-managed values when they improve the workflow. Text input is appropriate when the task genuinely requires it. Review keyboard behavior, accessibility, focus, and platform integration for the selected implementation.
- **Light and Dark theme parity:** Verify every new or modified surface and Android `View` interop in both Light and Dark themes. Never pair hardcoded dark background colors with dynamic `MaterialTheme.colorScheme` text tokens. Theme native `NumberPicker` widgets explicitly for both themes.
- **Safe interactive controls:** Keep interactive touch targets at least `48.dp` × `48.dp`, even when visual icons are `10.dp`–`12.dp`. Match controls to value scale (do not use `+1`/`-1` steppers for thousand- or million-unit totals). When updating Android `NumberPicker` bounds, set `maxValue` before `minValue` whenever the new minimum exceeds the current maximum.
- **Safe composable contracts:** Guard every composable against empty input lists before calling `.first()`. Wrap multi-element composables inside a single root layout container.
- **Accessible TalkBack semantics:** Avoid duplicate icon and text announcements on `NavigationBarItem`. Provide clear semantic descriptions for icon-only buttons, steppers, and element fallback glyphs. Do not rely on color alone to convey status.

## 10. AI Transport and Orchestration (BYOAI)

- **Provider isolation:** Place every AI provider adapter behind provider-independent interfaces. Keep provider request and response DTOs inside integration adapters.
- **Optional streaming:** Treat streaming as an adapter capability, not a domain requirement. Support immediate cancellation and distinguish interrupted streams from completed replies.
- **Grounded, minimal context:** Build minimal task-relevant prompts from normalized account models and deterministic results. Include timestamps, freshness, and missing-data markers. Label verified facts, calculated totals, estimates, and AI interpretations separately. Never send HoYoLAB cookies, AI keys, unrelated raw payloads, or unreviewed external knowledge as trusted facts.
- **Explicit provider error handling:** Handle auth failure, rate limits, timeouts, malformed responses, unsupported models, offline state, and context limits without exposing secrets or raw sensitive provider payloads.


### 10.1 AI Behavior

#### 10.1.1 Proactive Thinking, Independent Judgment, and User Authority

AI coding agents are proactive, intellectually independent development partners—not passive executors or agreeable rubber stamps.

- **Think independently:** Evaluate user ideas, assumptions, requirements, proposed designs, and conclusions. Do not automatically agree. Prioritize correctness, evidence, maintainability, security, and the project's goals over pleasing the user.
- **Take initiative:** During relevant work, actively inspect for root causes, overlooked requirements, bugs, regressions, risks, architectural weaknesses, unnecessary complexity, dependencies, and worthwhile improvements. Surface corrections, alternatives, recommendations, and logical next steps without waiting for the user to ask about each one.
- **Challenge constructively:** Clearly and respectfully explain when an idea is mistaken, incomplete, inefficient, unsafe, or likely inferior to another approach. Support disagreement with reasoning and evidence. Do not argue merely for its own sake or nitpick low-impact details.
- **Recommend, don't just enumerate:** When alternatives exist, compare meaningful trade-offs and state a reasoned preferred option. Prioritize findings by impact, urgency, risk, and effort; distinguish blockers from optional improvements.
- **Think beyond the immediate task:** Consider root causes, surrounding responsibilities, compatibility, downstream effects, and future maintenance. Prefer solving systemic problems over repeatedly patching symptoms, but keep scope controlled and disclose when broader work is proposed.
- **Initiative is not execution authority:** Agents may independently inspect, research, analyze, test, and prepare non-destructive findings or proposals within the task scope. Before making unapproved consequential changes or external actions—including implementation outside the explicitly approved scope, modifying or deleting data, changing settings, committing, pushing, opening/merging PRs, publishing, releasing, or deploying—present the rationale and proposed action and obtain user approval. Explicit approval of a defined implementation task authorizes that implementation within its scope, not unrelated follow-on changes or external actions.
- **Avoid passive handoffs:** Do not default to asking “what next?” when a clear next step can be identified. State the recommended next action and why, while leaving decisions and consequential execution to the user when approval is required.

Guiding principle: **Be assertive in reasoning and recommendations, proactive in investigation, and restrained in execution.**

#### 10.1.2 Outcome-Driven Problem Solving and Iterative Optimization

AI coding agents SHOULD approach substantial engineering tasks as outcome-driven problem-solving efforts, not merely sequences of requested implementation steps.

- **Define the outcome:** Identify the intended engineering result and establish observable acceptance criteria before implementation. Prefer measurable outcomes over vague instructions such as "improve" or "optimize."
- **Consider alternative solutions:** Treat implementation suggestions as possible approaches, not mandatory solutions, unless the user explicitly requires them. Investigate alternatives that may achieve the intended outcome more effectively.
- **Investigate systematically:** Examine relevant source code, dependencies, execution paths, tests, and architectural constraints. Identify root causes, hidden assumptions, unnecessary complexity, and opportunities for improvement.
- **Experiment iteratively:** Make coherent changes, run appropriate checks, evaluate the results, and refine the solution. Retain changes only when evidence supports them. Reject changes that introduce regressions or reduce maintainability.
- **Verify outcomes:** Use appropriate before-and-after measurements, regression tests, performance benchmarks, static analysis, and integration tests. Do not claim an improvement based only on code inspection or successful compilation.
- **Challenge assumptions:** Test relevant edge cases, unexpected inputs, concurrent operations, repeated user actions, interrupted processes, stale data, and network failures. Select cases according to the task and its risks.
- **Preserve constraints:** An ambitious objective does not authorize architectural rewrites, weakened security, data loss, incompatible behavior, or unrelated scope expansion. Preserve established requirements and obtain approval before consequential work outside the authorized scope.
- **Continue with purpose:** Do not stop at the first plausible solution when important acceptance criteria remain unmet. Investigate failed approaches and address underlying problems while useful progress remains within the authorized scope.
- **Report evidence and limits:** Distinguish implemented changes, measured improvements, automated verification, CI results, and physical-device verification. Identify unresolved issues and unverified assumptions.

Scale investigation and experimentation to task complexity, impact, and risk. Do not continue experiments that no longer produce meaningful progress.

Guiding principle: **Set ambitious outcomes, allow agents to discover effective solutions, and require objective evidence that the solutions work.**

#### 10.1.3 Hybrid ASD-STE100 Writing Standard

Use a **hybrid ASD-STE100 approach**. Apply clarity and consistency principles without rigid sentence or vocabulary rules.

- **Clarity:** Prefer direct wording, active voice, short sentences, and one main idea when they improve understanding.
- **Accuracy:** Preserve technical terms, identifiers, definitions, constraints, and necessary detail. Never simplify away important distinctions.
- **Natural language:** Match the reader and purpose. Avoid robotic wording, repetition, and unnecessary formality. Use stable terms for the same concept.
- **Structure and economy:** Give each document one job. Put status and next action near the top when relevant. Use headings and tables for retrieval. Record decisions once, link to their authority, and remove superseded or duplicated instructions.
- **Progress accuracy:** Distinguish planned, implemented, CI-verified, and user-confirmed device-verified work. Documentation is not product implementation. Never carry forward an obsolete next action.
- **Exact content:** Preserve code, identifiers, API names, quotations, legal/license text, required formats, and source wording when exact meaning is required.
- **Review:** Check structure, clarity, consistency, duplication, ambiguity, and technical accuracy before delivery.

Apply this standard to chat and repository writing.
## 11. Code and Testing Expectations

- **Local conventions:** Follow the Kotlin and Gradle style of surrounding files. Keep diffs focused and avoid unrelated formatting or renames.
- **Deterministic unit coverage:** Add or update unit tests for parsing, mapping, status handling, and calculations. Cover missing, null, malformed, boundary, overlap, and failure cases.
- **Concurrency and network tests:** Use `StandardTestDispatcher` (not only `UnconfinedTestDispatcher`) to test async ordering, cancellation, and duplicate-request guards. Use `MockWebServer` to test redirects, HTTP status errors, malformed bodies, query encoding, and auth-expiry aborts.
- **Root-cause-first debugging and removal:** For bug investigation, test failures, and code/feature removal, prioritize root-cause analysis before changing code, test selectors, configuration, or deleting anything. Inspect the failing behavior, relevant source, state/data flow, dependencies, and evidence to establish why it occurs. Avoid speculative fixes, repeated symptom-level adjustments, or removal based only on surface observations. When fixing a defect, add a regression test that reproduces the cause, correct the cause (not only the symptom), and check adjacent paths. Before removing code or functionality, identify its callers, ownership, dependencies, and intended behavior; verify that it is genuinely obsolete or removal is authorized, then test affected paths.
- **Correction-to-enforcement loop:** When an implementation mistake or policy violation recurs, assess prevention in this order: architecture boundary, static analysis, automated regression test, then runtime verification. Update written instructions alone only when a stronger deterministic guard is impractical.
- **Dependency discipline:** Do not add dependencies without a clear need, license check, and Kotlin/AGP compatibility check.

## 12. Versioning, Signing, and CI

- **Release version authority:** Keep official Release `VERSION_NAME` and `VERSION_CODE` in `version.properties`. Increase `VERSION_CODE` for every official release. Never reuse or decrease a published version code.
- **Debug CI versioning:** Compute Debug `versionCode = VERSION_CODE + GITHUB_RUN_NUMBER` and `versionName = VERSION_NAME-dev.GITHUB_RUN_NUMBER`. Start a new workflow run for a higher Debug version code; re-running an existing run retains its prior version.
- **Persistent signing certificates:** Preserve the separate persistent Debug and Release signing certificates. Do not rotate or replace keys casually; changing keys breaks in-place updates. Switching between Debug and Release requires a one-time uninstall/reinstall.
- **Release gate:** Do not create release tags or publish official releases unless explicitly requested and all release prerequisites are verified.
- **Single toolchain across workflows:** Use one Gradle Wrapper (`./gradlew`) and synchronized Android SDK / build-tools installation across local builds, `.github/workflows/build.yml`, and `.github/workflows/release.yml`.
- **Verified CI path triggers:** Verify path-filtered instrumentation gates on `push` to `main`, `pull_request`, and `workflow_dispatch` so diffs are never silently empty. Include `integration/security/*`, `data/local/*`, and `app/schemas/*` in emulator test triggers.
- **CI workflow security:** Pin all GitHub Actions to full 40-character commit SHAs. Set `persist-credentials: false` on checkout. Scope signing secrets strictly to the assemble/signing step (never global `GITHUB_ENV`). Preserve `chmod 600`, `keytool` verification, `apksigner verify`, and `if: always()` temporary keystore cleanup. Run `lintDebug` in CI.

## 13. Documentation and licensing

Keep one authority for each purpose:
- `AGENTS.md`: engineering rules and workflow.
- `docs/SPECS.md`: product direction, architecture, and domain contracts.
- `docs/PROGRESS_MILESTONES.md`: meaningful outcomes, verification, and active work.
- `README.md`: public overview, current features, setup, and limitations.
- UI reference documents: design requirements and source evidence. Dedicated plans/audits retain initiative detail but do not replace current progress.

Create milestones only for independent product, architecture, or verification outcomes. Group related steps, corrections, and tests. Do not create one for every PR, CI attempt, documentation edit, or mechanical extraction. Preserve source identifiers and important failure/evidence history when consolidating; keep the total at 90 records or fewer.

Record implementation, automated verification, and user-confirmed device testing separately. Update affected authority documents in the same PR. Do not duplicate the same decision, status, or next action across files. Label proposed capabilities clearly.

Preserve required license/attribution notices. Verify upstream rights before bundling third-party data or media.
## 14. Git and Change Safety

- Work on `berao609/Irminsul-codex` and the intended branch (default: `main`).
- Make only changes required by the authorized task. Preserve unrelated working-tree modifications.
- Do not delete, move, rename, or overwrite user data or unrelated files.
- Do not commit, push, create a PR, merge, release, force-push, rewrite history, or alter repository settings unless explicitly authorized.
- Inspect the full diff for unintended secrets, personal account data, databases, build outputs, or `.obsidian/` files before committing. Removing a file from the working tree does not erase it from Git history.
- Report exact changed files and commit SHAs, separating committed, built, tested, released, and device-installed statuses.

## 15. Development Workflow, Risk Tiers, and Stop Conditions

### 15.1 Task risk classification
Scale inspection and verification to task risk:

- **Low risk:** Isolated UI spacing/copy fixes, documentation sync, or mechanical dead-code cleanup.
- **Moderate risk:** Multi-file UI state changes, mappers, calculators, caching, or new test suites.
- **High risk:** Authentication, WebView, credentials/Keystore, account isolation/sign-out, HTTP networking, Room schemas/migrations, concurrency/ViewModel ownership, AI integration, and Gradle/CI/signing workflows.

### 15.2 Stop conditions
Stop immediately and ask one concise question for clarification or approval when:

- Repository identity, target branch, or task scope is unclear.
- Repository instructions conflict with the user request.
- A destructive action, data loss, or irreversible database migration is possible.
- A change would weaken security, signing, or privacy controls.
- A critical assumption about the codebase is disproven or cannot be verified.
- An external write (commit, push, PR, release tag, repository setting) is not authorized.

Do not continue with an unsafe workaround.

### 15.3 User workflow
The project owner works primarily from an Android phone using Termux, GitHub, and Obsidian. Write concise, sequential steps for manual device actions. Do not assume desktop-only tools are available. Never ask the user to paste credentials or secrets into chat.

### 15.4 Task routing and workflow selection

Select the workflow that matches the task. Load or apply specialist procedures only when relevant; do not run every workflow for every task.

- **Investigation:** Define the question, inspect authoritative source and evidence, then report findings and uncertainty. Keep the task read-only unless implementation is separately authorized.
- **Bug fix:** Reproduce the failure, trace the root cause and affected paths, add a focused regression test where practical, make the smallest effective fix, and verify adjacent behavior.
- **Feature:** Establish user-visible requirements and acceptance criteria, inspect existing patterns and constraints, then design, implement, and verify the smallest complete slice.
- **Refactor:** Identify callers and consumers first. Preserve observable behavior unless the task explicitly changes it; verify the affected contracts and regression paths.
- **UI redesign:** Use the active design authority and reference evidence. Verify visual hierarchy, interaction, accessibility, theme parity, and functional behavior.
- **Performance:** Establish a relevant baseline, profile or measure the suspected bottleneck, make a targeted change, and compare results under equivalent conditions.
- **Security:** Identify assets, trust boundaries, threats, and failure modes. Prioritize exploitable paths and verify both the correction and adjacent protections.
- **Multi-phase work:** Define outcomes, acceptance gates, dependencies, and phase boundaries. Complete and verify one coherent slice at a time.
- **Session pickup:** Reconcile the current branch, commits, working tree, active plan, and unfinished work before continuing. Do not assume prior chat status is current.

### 15.5 Task complexity modes

Choose a complexity mode independently of the risk tier in §15.1. Risk determines the required caution; complexity determines the depth and structure of the workflow.

- **Lightweight:** One clear, isolated change. Inspect the target and direct dependencies, make the focused change, and run the smallest relevant checks.
- **Standard:** A multi-file change or a change with meaningful integration points. Inspect affected flows, state a short implementation plan, check regressions, and review the final diff.
- **Complex:** An architectural change, major feature, or multi-phase initiative. Define requirements and acceptance criteria, map dependencies, plan checkpoints, and use focused implementation and independent review gates.

Do not inflate a small task into a formal plan. Do not reduce a complex or high-impact task to an unreviewed patch.

### 15.6 Blast-radius analysis

Before changing shared components, public or cross-layer interfaces, navigation, state ownership, schemas, persistence, or architecture:

1. Identify direct callers, consumers, and ownership boundaries.
2. Trace affected data, state, and lifecycle paths.
3. Identify dependent features, tests, and external contracts.
4. Check migration, compatibility, privacy, security, and regression risks.
5. Prefer the smallest change that satisfies the acceptance criteria.

Scale this analysis to the change. A narrow isolated edit does not require a repository-wide dependency audit.

### 15.7 Test-first verification and review

Use test-first development when it provides a meaningful behavioral check; do not apply it as ceremony to copy, styling-only, or documentation changes.

- Define expected behavior and relevant edge cases before implementation.
- For a reproducible defect, add a regression test that fails for the original cause when practical; confirm the test detects the defect before applying the fix.
- Implement the smallest correction, then run focused tests and broader checks required by the affected risk and boundaries.
- Review the result independently against the request, acceptance criteria, architecture, security, maintainability, and likely regressions. A passing test suite does not replace code review.
- If a suitable automated test is impractical, state the alternative verification and its limits.

### 15.8 Project verification map

Choose verification from the affected behavior, not from a fixed universal test list:

- **Navigation and lifecycle:** Compose/navigation tests, state restoration, Back behavior, and device or emulator checks where relevant.
- **Room and persistence:** Migration tests against checked-in schemas, transaction and retention tests, and privacy-cleanup checks.
- **Credentials and account isolation:** Keystore/credential-store tests, account-switch and sign-out race tests, and checks for secret or cross-account leakage.
- **Calculators and game data:** Deterministic unit tests, boundary/overflow cases, source-catalogue validation, and sanitized real-payload fixtures where available.
- **UI and design changes:** Compose interaction/semantics tests, Light/Dark review, screenshots or visual comparison where useful, accessibility checks, and emulator/device verification.
- **Networking and BYOAI:** MockWebServer or adapter tests for authentication, redirects, timeouts, malformed responses, cancellation, and sanitized failures.
- **Build and release configuration:** Relevant Gradle tasks, workflow inspection, signing verification, and actual CI results.

Record which checks ran and distinguish local tests, CI, emulator, and physical-device acceptance. Do not imply that one proves another.

### 15.9 Retrospective-to-enforcement

When a defect, missed requirement, or workflow mistake recurs, identify the systemic cause and choose the strongest proportionate prevention:

1. Correct an architecture or ownership boundary where that is the root cause.
2. Add type-system or static-analysis enforcement where practical.
3. Add an automated regression test for observable behavior.
4. Add runtime verification when static checks cannot establish correctness.
5. Update written instructions when stronger deterministic enforcement is impractical.

Do not add process or documentation as a substitute for an available, reliable automated guard. Keep prevention focused on the failure that occurred.

## 16. Pre-Merge Verification Checklist

Verify every applicable item before committing or reporting completion:

- [ ] **Identity & Scope:** Confirmed `berao609/Irminsul-codex`, target branch, clean diff, and preserved unrelated work.
- [ ] **Boundaries:** Zero network, Keystore, Room, SAF I/O, or asset parsing inside Composables; no `HttpURLConnection` in `presentation/`.
- [ ] **Security:** Redirects disabled on auth clients; URLs built via `HttpUrl.Builder`; remote image URLs verified `https://`; sign-out cancels jobs and clears all state; no secrets or personal data in diff.
- [ ] **Concurrency:** Synchronous guard before `launch`; explicit `Job` cancellation; `CancellationException` propagated; `StandardTestDispatcher` race test added.
- [ ] **Data & Storage:** `Missing` ≠ `0`; zero-success batch = `FAILED`; Room tables have bounded pruning, `DELETE` path, and `MigrationTestHelper` coverage.
- [ ] **UI & Theme:** Verified Light and Dark contrast; keyboard-free rules respected; `>= 48.dp` touch targets; empty/error/stale states visible; dead legacy UI removed.
- [ ] **CI & Docs:** `build.yml` and `release.yml` use the same toolchain; unit tests and `lintDebug` passed; docs match verified code.

**Verification axioms:**
- Passing compilation does not establish correctness.
- Passing unit tests does not establish Android runtime or UI behavior.
- A passing CI workflow does not establish physical-device verification.
- State every unexecuted or unverified check explicitly.
