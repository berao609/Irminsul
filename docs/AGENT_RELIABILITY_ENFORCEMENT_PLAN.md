# Agent Reliability and Enforcement Plan

**Project:** Irminsul Codex  
**Repository:** `berao609/Irminsul-codex`  
**Initiative:** Agent Reliability and Enforcement  
**Status:** Plan approved; implementation paused at the user's direction  
**Plan approval:** 2026-11-29  
**Baseline:** `main` at `611611cc159370228980783057e8511f477e8eb9`

## 1. Purpose and scope

Close the verified gap between the repository's written engineering contract and the controls that actually prevent violations.

This is a separate engineering initiative. It does not replace, reorder, or reopen UI Revamp Batch 10 or the completed AUD-001–011 remediation queue. Preserve the existing single-module Kotlin/Jetpack Compose architecture, local-first data ownership, signing certificates, current product behavior, and lightweight dependency composition.

**Authorization boundary:** The user approved this implementation plan, not its execution. Implementation was started prematurely. It is now paused. This document records the complete approved plan and the work already started. Do not resume implementation until the user explicitly authorizes resumption.

## 2. Audit basis and verified gaps

The read-only audit reviewed repository instructions, architecture/specification documents, milestone history, CI workflows, Gradle configuration, test inventory, and representative production code. It was a focused static enforcement audit, not a claim that every production Kotlin file was reviewed line by line. No local tests were run during that audit.

### 2.1 Strong existing foundations

- `AGENTS.md` already defines architecture boundaries, security requirements, data integrity, cancellation/concurrency expectations, testing, and CI expectations.
- `docs/SPECS.md` defines the local-first architecture and product direction.
- The repository has substantial deterministic domain/repository tests, Room migration/storage instrumentation tests, and credential-security instrumentation tests.
- CI already builds Debug APKs, runs JVM tests, verifies Room schema snapshots and APK signatures, and uploads artifacts.
- `docs/PROGRESS_MILESTONES.md` distinguishes implementation, CI, artifact, and device-verification states.

The initiative should strengthen these existing controls rather than introduce a second governance system or unnecessary framework.

### 2.2 Confirmed findings

**F1 — Production presentation code violates the written architecture contract (High).**

`AGENTS.md` requires Composables to render observable state, emit user actions, and own only local presentation state. It prohibits direct preferences, Keystore, Room, bundled-asset parsing, SAF writes, authoritative calculations, and HTTP connections from presentation.

Confirmed examples:

- `app/src/main/java/com/irminsul/codex/presentation/CodexScreen.kt`: directly coordinates preferences, credential storage, Room private-data storage, synchronization, HoYoLAB client work, and JSON export/SAF writing.
- `app/src/main/java/com/irminsul/codex/presentation/EnhancementCalculatorSection.kt`: directly loads bundled catalogues and reads/writes owned-material inventory through preferences; it also coordinates calculation work.
- `app/src/main/java/com/irminsul/codex/presentation/WeaponPassiveLookup.kt`: opens direct HTTP connections to the external Genshin DB API from presentation; it is used by the showcase path.

Additional candidates identified during review:

- `MainActivity.kt` contains theme preference access in the Compose content path.
- `CharacterEnhancementCalculatorSection.kt`, `WeaponEnhancementCalculatorSection.kt`, and `MaterialsPlannerSection.kt` also accept `SharedPreferences`; confirm whether they are active entry points, legacy code, or otherwise still reachable before deciding whether to refactor or remove them.
- Do not infer that these additional candidates are active production flows until their call sites and navigation are verified.

**F2 — Architecture rules lack executable enforcement (High).**

- No dedicated architecture-boundary test suite was identified.
- Existing tests are predominantly behavior-focused and do not reject forbidden infrastructure dependencies/imports in presentation or domain.
- Android Lint was explicitly required by repository instructions but was absent from the Debug CI gate at audit time.
- No Detekt/Ktlint configuration was identified in the inspected Gradle configuration.

**F3 — Room instrumentation change selection was unreliable (High).**

The original push logic compared a merge base involving `origin/main` with the pushed SHA. On direct pushes to main, the remote-tracking ref can already point at the pushed commit, producing an empty diff. The original path filter also omitted credential-security integration paths and Room schema paths. The correction must compare the actual push before/after SHAs and PR base/merge SHAs, and fail safe by running instrumentation if comparison evidence is missing.

**F4 — Build/release reproducibility and supply-chain controls were inconsistent (Medium-high).**

- The repository had no Gradle Wrapper.
- Debug and Release used different Gradle versions.
- Actions used mutable version tags instead of immutable full commit SHAs.
- Debug checkout retained credentials.
- Debug signing secrets were exported through `GITHUB_ENV` instead of being scoped to the required steps.
- CI lacked the required Android Lint gate.

**F5 — Main had no enforced merge gate (Medium-high).**

At audit time, `main` was unprotected and no rulesets or required checks were configured. This is a repository-setting decision, not an automatic code change.

**F6 — Feature-level runtime verification is not mapped consistently (Medium).**

The repository has meaningful manual verification practices and some instrumentation tests. The gap is a compact, reusable feature-to-verification map and incremental automated Compose UI journeys for important user flows.

**F7 — Recurring mistakes are not explicitly routed toward stronger prevention (Process improvement).**

Existing regression guidance is useful but does not explicitly require recurring mistakes to be evaluated for prevention at architecture, static-analysis, test, and runtime layers before adding more prose.

**F8 — Historical engineering audit status can be mistaken for current authority (Low).**

The older `docs/Irminsul Codex Full-Scope Engineering Audit.md` has a historical baseline and remediation roadmap. `docs/PROGRESS_MILESTONES.md` remains the canonical current progress record. Preserve useful history, but do not treat the old audit as the active plan without revalidation.

## 3. Prioritized implementation plan

### Phase 1 — CI reliability and reproducible builds

**Priority:** P1  
**Purpose:** Make repository-level verification repeatable and ensure the correct checks run for the correct changes.

Tasks:

1. **CI-01: Correct Room instrumentation change detection.**
   - For push events, compare `github.event.before` to the pushed `GITHUB_SHA`.
   - For pull requests, compare the event's base SHA to the PR merge SHA.
   - For manual runs, unknown event types, missing SHAs, or unavailable comparison objects, run Room instrumentation fail-safe.
2. **CI-02: Complete the Room instrumentation path filter.**
   - Include `app/src/androidTest/**`, `app/src/main/java/com/irminsul/codex/data/local/**`, `app/src/main/java/com/irminsul/codex/integration/security/**`, `app/schemas/**`, and the existing account mapper/model/store and build-configuration paths that affect Room behavior.
3. **CI-03: Add Android Lint.**
   - Run `./gradlew lintDebug` in the Debug CI gate and the Release verification gate.
4. **CI-04: Add the official Gradle Wrapper.**
   - Check in wrapper scripts, wrapper JAR, pinned Gradle distribution version, and official distribution SHA-256 checksum.
5. **CI-05: Unify Debug and Release Gradle execution.**
   - Both workflows must use the checked-in Wrapper and the same Gradle distribution.
6. **CI-06: Pin GitHub Actions.**
   - Use verified full 40-character commit SHAs for every third-party Action used by the affected workflows.
7. **CI-07: Scope signing secrets.**
   - Expose signing secrets only to the steps that need them. Do not export secret values through global `GITHUB_ENV`. Preserve existing signing keys/certificates and signature verification.
8. **CI-08: Disable checkout credential persistence.**
   - Set `persist-credentials: false` on checkout steps unless a verified workflow need requires otherwise.
9. **CI-09: Review Debug/Release parity.**
   - Ensure both workflows use the same Wrapper/toolchain and Lint/unit-test gate without changing release signing or publication behavior.

Acceptance criteria:

- Direct main pushes and PRs select Room instrumentation using the correct event-specific comparison.
- Missing comparison evidence runs instrumentation rather than silently skipping it.
- Credential-security and Room-schema changes trigger Room instrumentation.
- Android Lint and JVM unit tests run in CI.
- Debug and Release use the same checked-in Gradle Wrapper.
- Action references are immutable full SHAs.
- Signing secrets are not unnecessarily propagated; existing certificates remain unchanged.
- Debug build, schema check, signature verification, and artifact upload continue to work.

### Phase 2 — Correct architecture violations and enforce boundaries

**Priority:** P1  
**Purpose:** Make production code conform before introducing guards, so the guard does not institutionalize known violations.

Use the existing architecture:

- **Presentation:** observable UI state, user actions, and local-only presentation state.
- **ViewModel:** screen state, lifecycle-bound operations, cancellation, and orchestration.
- **Domain:** deterministic business rules and calculations; no Android, Room, network, or UI dependencies.
- **Data:** repositories, preferences/persistence, Room, bundled catalogue loading, mapping, and export coordination.
- **Integration:** external services, authenticated clients, credential/Keystore operations, and external API adapters.
- **Composition:** retain the lightweight instantiable `AppContainer`; do not add Hilt, Koin, extra Gradle modules, or another DI framework.

Refactoring sequence:

1. **Codex screen responsibilities.**
   - Remove credential reads/writes, Room access, preference access, sync coordination, direct client calls, and export/SAF writes from `CodexScreen.kt`.
   - Move ownership into existing or narrowly extended ViewModel/repository/data/integration boundaries.
   - Preserve account isolation, cancellation, cache behavior, export success/failure semantics, and current UI behavior.
2. **Enhancement calculator responsibilities.**
   - Remove direct preferences and inventory persistence from `EnhancementCalculatorSection.kt`.
   - Move bundled catalogue loading and owned-material persistence behind the existing data/repository/state boundary.
   - Keep deterministic calculation logic in domain and preserve calculator behavior.
3. **Weapon passive lookup.**
   - Remove direct `HttpURLConnection`/`URL` access from `WeaponPassiveLookup.kt`.
   - Route the external request through data/integration, or use a bundled lookup only after verifying bundled asset coverage and freshness.
   - Preserve loading, failure, fallback, and cancellation behavior.
4. **Inspect adjacent presentation candidates.**
   - Verify `MainActivity.kt` theme preference access.
   - Verify call sites and reachability for `CharacterEnhancementCalculatorSection.kt`, `WeaponEnhancementCalculatorSection.kt`, and `MaterialsPlannerSection.kt`.
   - Refactor active paths; remove genuinely dead code only when its replacement and call sites are proven. Do not refactor unreachable code merely because a filename exists.
5. **Add executable architecture guards only after cleanup.**
   - Domain must not depend on Android, Room, network, or presentation.
   - Presentation must not directly access Room, Keystore, SharedPreferences, or file persistence.
   - Presentation must not instantiate HTTP clients, use `HttpURLConnection`, or open raw URLs.
   - Composables must not parse bundled JSON/assets or perform authoritative persistence/calculation operations.
   - Keep transport/Room models out of domain and UI state.
   - Prefer a small Gradle verification task or source-level architecture tests. Avoid adding a large static-analysis framework without demonstrated need.
6. **Prove the guard works.**
   - Add a controlled prohibited-dependency fixture or equivalent test input.
   - Demonstrate the guard fails for the prohibited dependency and passes after it is removed.

Acceptance criteria:

- Confirmed production violations are removed without changing product behavior.
- Existing tests are updated and regression tests cover moved responsibilities.
- Architecture guards fail on prohibited boundaries and pass on the clean codebase.
- No permanent allowlist is added for the original violations.
- Existing single-module architecture and lightweight composition remain intact.

### Phase 3 — Feature-level runtime verification

**Priority:** P2  
**Purpose:** Make it clear which user journeys are covered by unit tests, instrumentation, UI tests, manual runtime checks, and physical-device acceptance.

1. Create a compact feature-to-verification map in existing documentation rather than a duplicate tracker.
2. Map at least:
   - First-run/sign-in and authentication failure.
   - Home and account overview.
   - Account synchronization, cache restoration, account switching, and sign-out.
   - Character showcase and character details.
   - Weapon showcase and weapon details/passives.
   - Enhancement Calculator selection and material calculation.
   - Battle Chronicles and individual game-mode screens.
   - JSON export/preview/copy/save.
   - Light/Dark theme behavior.
3. For each feature, identify:
   - User entry point.
   - Expected behavior and important failure states.
   - State/data dependencies.
   - Existing automated tests.
   - Missing automated coverage.
   - Manual runtime evidence and physical-device acceptance requirements, where relevant.
4. Add Compose UI tests incrementally, beginning with:
   - Main navigation and destination rendering.
   - Empty/loading/error states.
   - Calculator selection and state transitions.
   - Character and weapon details.
   - Light/Dark theme rendering.
5. Use fake repositories and controlled ViewModel state. Do not require real HoYoLAB credentials or personal account data in automated tests.
6. Retain screen-specific screenshot/reference comparison, narrow-layout checks, and device evidence for meaningful UI changes.

Acceptance criteria:

- Every major user-facing feature has an identified verification route.
- Automated UI tests are deterministic and do not depend on live accounts/services.
- Manual and physical-device checks remain separately recorded from CI.
- Do not claim device acceptance from emulator or CI success.

### Phase 4 — Agent correction-to-enforcement feedback loop

**Priority:** P2  
**Purpose:** Prevent recurring agent mistakes through deterministic controls instead of continually expanding written instructions.

For every recurring implementation mistake or policy violation, evaluate prevention in this order:

1. Architecture boundary.
2. Static analysis.
3. Automated regression test.
4. Runtime verification.
5. Written instruction alone only when stronger deterministic prevention is impractical.

Add the concise rule to the existing `AGENTS.md`; do not create a separate correction-management system.

Acceptance criteria:

- The rule is present in the repository engineering contract.
- Future recurring violations produce a concrete guard/test where practical.
- The process does not create duplicate governance files or unnecessary ceremony.

## 4. Repository decisions requiring separate approval

1. **Main branch protection:** After CI is reliable, consider requiring PRs and successful status checks before merging to `main`. This changes the user's development workflow and ability to push directly. Do not change branch protection or rulesets without explicit separate approval.
2. **Historical audit status:** Treat `docs/Irminsul Codex Full-Scope Engineering Audit.md` as historical for current status; keep `docs/PROGRESS_MILESTONES.md` canonical. Do not create another tracker or delete historical evidence without a separately justified documentation change.
3. **No scope collision:** UI Revamp Batch 10 remains its own approved UI task. Do not mix visual-fidelity work into this engineering initiative.

## 5. Recommended execution order and gates

1. Complete Phase 1 and verify its CI acceptance criteria.
2. Complete Phase 2 refactors in small slices, adding regression coverage with each ownership change.
3. Add and prove architecture guards after the existing violations are corrected.
4. Complete the Phase 3 feature-verification map and introduce Compose UI tests incrementally.
5. Keep the Phase 4 correction rule in the existing engineering instructions and apply it to future recurring issues.
6. Consider branch protection only after CI reliability is demonstrated and the user separately approves the workflow change.

Do not skip from written rules directly to a broad guard that fails on known existing violations. Do not weaken the architecture contract to accommodate the current implementation.

## 6. Work started before the pause

The user approved the plan but did not authorize implementation. The following changes were nevertheless made before the user corrected that interpretation. They are recorded here as an execution ledger, not as authorization to continue.

### Branch and commits

- Base branch: `main`, base commit `611611cc159370228980783057e8511f477e8eb9`.
- Work branch: `engineering/agent-reliability`.
- Current head at pause: `ae62f0bd777bfab65311a51918001482d6864e9c`.
- Branch is three commits ahead of `main`; no PR or merge exists.

| Commit | Change |
|---|---|
| `9fa54e343a53e71104d7e40d9f9bb619df19cdc4` | CI workflow/Wrapper foundation; correction-to-enforcement sentence added to `AGENTS.md`; milestone 116 added. |
| `acc64dd7575dd9aa1c833df6de01e576b4956d9d` | Enabled existing build workflow on `engineering/**` branches. |
| `ae62f0bd777bfab65311a51918001482d6864e9c` | Corrected Gradle Wrapper distribution URL escaping after the first CI attempt failed. |

### Actual changes already present on the branch

- Added official Gradle 9.7.0 Wrapper files: `gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`, and `gradle/wrapper/gradle-wrapper.properties`, including distribution SHA-256 verification.
- Updated `.github/workflows/build.yml`:
  - Room change detection now uses push before/after SHAs and PR base/merge SHAs.
  - Missing/unknown comparison evidence runs Room instrumentation fail-safe.
  - Room path matching includes credential-security integration and Room schema paths.
  - Added `lintDebug`.
  - Pinned Actions to full commit SHAs.
  - Disabled checkout credential persistence.
  - Scoped Debug signing values to the required steps rather than exporting the secret values through `GITHUB_ENV`.
  - Added `engineering/**` to the push branch filter so this work branch runs the existing CI workflow.
- Updated `.github/workflows/release.yml` to use the Wrapper, the same Gradle version, Lint/unit tests, pinned Action SHAs, and checkout credential disabling.
- Added the correction-to-enforcement rule to `AGENTS.md`.
- Added milestone 116 to `docs/PROGRESS_MILESTONES.md`.

These changes have not been independently reviewed as a final implementation slice. Their presence and CI success are recorded; this does not mean the remaining initiative is complete.

### CI evidence

- **Run #1349 — Failed:** [workflow run](https://github.com/berao609/Irminsul-codex/actions/runs/46267143463), head `acc64dd7575dd9aa1c833df6de01e576b4956d9d`. Failure occurred during Gradle Wrapper setup because the initial distribution URL was incorrectly escaped.
- **Run #1350 — Success:** [workflow run](https://github.com/berao609/Irminsul-codex/actions/runs/46267179085), head `ae62f0bd777bfab65311a51918001482d6864e9c`. Android Lint, JVM unit tests, Android 17 Room instrumentation, Debug APK assembly, Room schema verification, APK signature verification, and artifact uploads all passed.
- Debug APK artifact: `irminsul-codex-debug-v1.0.0-dev.1350-vc1352`; artifact ID `15312718005`; SHA-256 `0f5586a3c3f61da981687466191d565b6cb201b372e115d8b8e4f24bec3c92b2`.
- Room schema artifact: `irminsul-room-schema-v3-run-1350`; artifact ID `15312678473`; SHA-256 `3542a0f11e3b1567a256052df9f23be9879f0039caf97357b1868586d6af9a88`.
- The artifacts are CI outputs. No APK installation, physical-device test, or user acceptance is claimed.

### Not started

- No Kotlin production-source architecture refactoring.
- No executable architecture-boundary guard.
- No feature-to-verification map.
- No Compose UI smoke-test suite.
- No branch-protection or repository ruleset change.
- No PR, merge, or change to `main`.

## 7. Resume conditions and next action

**Current state: PAUSED.** Do not make further implementation, source, workflow, settings, branch-protection, PR, or merge changes until the user explicitly authorizes resumption.

When explicitly resumed:

1. Re-fetch the latest repository state, branch head, relevant project instructions, source files, and CI results.
2. Verify the three existing commits and the current status of the CI artifacts; do not repeat the already-passed CI foundation without a reason.
3. Continue with Phase 2, starting with a call-site/state-ownership map for `CodexScreen.kt`, then refactor its credential, Room, sync, network, and export responsibilities into existing boundaries.
4. Preserve existing architecture and behavior; add focused regression tests with each slice.
5. Report only verified progress and keep CI, emulator, artifact, and physical-device evidence distinct.

Plan approval is not a standing authorization to resume.