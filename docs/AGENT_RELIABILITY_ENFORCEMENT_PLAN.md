# Agent Reliability and Enforcement Plan

**Project:** Irminsul Codex  
**Repository:** `berao609/Irminsul-codex`  
**Initiative:** Agent Reliability and Enforcement  
**Status:** Phase 2 CI-verified; Phase 3 implementation in progress  
**Plan approval:** 2026-11-29  
**Baseline:** `main` at `611611cc159370228980783057e8511f477e8eb9`

## 1. Purpose and scope

Close the verified gap between the repository's written engineering contract and the controls that actually prevent violations.

This is a separate engineering initiative. It does not replace, reorder, or reopen UI Revamp Batch 10 or the completed AUD-001–011 remediation queue. Preserve the existing single-module Kotlin/Jetpack Compose architecture, local-first data ownership, signing certificates, current product behavior, and lightweight dependency composition.

**Authorization boundary:** The user approved the plan and later explicitly authorized implementation to resume. Continue only within the approved phases and constraints below. Branch protection, repository rulesets, and other repository-setting changes still require separate approval.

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

## 6. Execution record

The user explicitly authorized implementation to resume after the original pause. The current work is tracked in PR #19; it remains unmerged while the approved Phase 2 scope continues.

### Branch and PR

- Base: `main` at `611611cc159370228980783057e8511f477e8eb9`.
- Branch: `engineering/agent-reliability`.
- PR: [#19](https://github.com/berao609/Irminsul-codex/pull/19), open and unmerged.
- Latest CI-verified implementation head: `7c94564be043e30af1b5c64e61e92da92f5be44a`.

### Phase 1 — CI and reproducible build foundation

- Added official Gradle 9.7.0 Wrapper with distribution checksum.
- Corrected Room instrumentation change detection for push and PR events; missing comparison evidence runs instrumentation fail-safe.
- Added Android Lint, immutable Action SHAs, checkout credential isolation, and scoped signing secrets.
- Debug and Release now use the same Wrapper/toolchain.
- Initial CI #1349 failed because the first Wrapper distribution URL was incorrectly escaped. Correction commit: `ae62f0bd777bfab65311a51918001482d6864e9c`.
- CI #1350 passed Lint, JVM tests, Room instrumentation, Debug build, schema verification, signature verification, and artifact upload.

### Phase 2 — Completed implementation slices

- Credential storage hardening: `981f07be247bad3bb9378af985248640cb08cc2a`.
- Domain credential port and ViewModel injection: `a320726277117b5a1604e7718e34a5d1117c6598`.
- Account-session isolation: `9ca90c3c21e9bfc82e7617aeef6effa4e17d1e85`, `f681d6e819259c639e1b20806e0ca7b18b41b0b8`, and `cb09ded6889ec6ee35bfb93f27a31c0b01b7cf67`.
- Daily Note/profile orchestration migration and provider-independent domain/cache models: [Milestone 118](PROGRESS_MILESTONES.md). `AccountViewModel` owns private channel state, cache restoration, refresh coordination, cancellation, and session guards. `CodexScreen` observes state and emits actions.
- Remaining `CodexScreen` responsibilities: [Milestone 119](PROGRESS_MILESTONES.md). UID discovery uses `AccountRepository`; UID preferences use `AccountSettingsStore`; SAF document writes use `AccountDocumentStore` and `ContentResolverAccountDocumentStore`. The screen only handles URI selection. Active Enhancement Calculator inventory persistence uses `MaterialInventoryStore`.

### Latest verification and artifacts

- Push CI #1487: [run 46333373059](https://github.com/berao609/Irminsul-codex/actions/runs/46333373059) passed on 7c94564be043e30af1b5c64e61e92da92f5be44a.
- PR CI #1488: [run 46333379791](https://github.com/berao609/Irminsul-codex/actions/runs/46333379791) passed on the same head SHA.
- Both passed Android Lint, JVM unit tests, Debug APK build, Room schema verification, APK signature verification, and artifact uploads. PR CI also passed Android 17 Room instrumentation; push CI skipped instrumentation by path filter.
- Push Debug APK artifact: irminsul-codex-debug-v1.0.0-dev.1487-vc1489, ID 15339460735.
- PR Debug APK artifact: irminsul-codex-debug-v1.0.0-dev.1488-vc1490, ID 15339850135.
- PR Room schema artifact: irminsul-room-schema-v3-run-1488, ID 15339850122.
- CodeQL Advanced #22: [run 46333379853](https://github.com/berao609/Irminsul-codex/actions/runs/46333379853) failed configuration because GitHub's automatic Java/Kotlin build attempted :app:validateSigningRelease without Release signing configuration. This is separate from the repository Build Debug APK workflow; build/test CI passed.
- No physical-device test or user installation is claimed.
### Phase 2 — Final architecture cleanup and enforcement

- Enhancement Calculator catalogue loading is owned by `EnhancementCatalogueViewModel`; calculation orchestration and inventory access are owned by `EnhancementCalculatorViewModel` and the existing store/repository boundary.
- Weapon passive retrieval is owned by `GenshinDbWeaponPassiveRepository` and `WeaponPassiveViewModel`; presentation consumes observable state.
- Theme preference access is owned by `ThemeSettingsViewModel` and `ThemeSettingsStore`.
- Verified the adjacent legacy calculator Composables had no active call sites; removed the obsolete implementations rather than retaining duplicate calculator paths.
- Added `ArchitectureBoundaryTest` for domain, data, and presentation dependency rules. Its prohibited-dependency fixture test verifies that representative SharedPreferences and raw-network violations are detected.
- Preserved the single-module architecture and lightweight ViewModel factories. No DI framework, permanent allowlist, or new module was added.

**Final verification on implementation head `05b473b54f5aabfb619d807e322f170d69eef947`:**
- Build Debug APK #1527: [run 46344056159](https://github.com/berao609/Irminsul-codex/actions/runs/46344056159) — passed.
- CodeQL Advanced #56: [run 46344056156](https://github.com/berao609/Irminsul-codex/actions/runs/46344056156) — passed, including Actions and Java/Kotlin analysis.
- Earlier Phase 2 slices were verified by their respective Build Debug APK and CodeQL runs; see the commits and run history on PR #19.
- No physical-device verification is claimed.

### Phase 3 — Feature-level runtime verification

**Status:** In progress. The initial feature-to-verification map is maintained here to avoid creating a duplicate tracker.

| Feature journey | Current automated coverage | Missing / next verification |
|---|---|---|
| First-run sign-in and authentication failure | Credential-store instrumentation; account repository and AccountViewModel tests | Compose entry/sign-in states, WebView failure feedback, and account-session UI transitions |
| Home and account overview | Daily Note/profile parser, AccountViewModel, and presentation mapping tests; Compose tests for disconnected/snapshot account overview and Daily Note loading, unavailable, available, stale, and refreshing states | Remaining Home destination integration and profile/cache transition coverage at the screen boundary |
| Sync, cache restore, account switching, sign-out | AccountViewModel regression tests; Room snapshot/private-data instrumentation | Compose-visible loading/error transitions and stale-result isolation at the screen boundary |
| Character showcase and details | Release-order, formatter, roster-rule, character-build analysis and validation tests | Compose roster selection, detail rendering, and missing/stale data states |
| Weapon showcase and passives | Weapon roster rules, WeaponPassiveViewModel, and repository tests | Compose passive loading/success/failure states and weapon detail rendering |
| Enhancement Calculator | Catalogue and calculator ViewModel tests; deterministic candidate/calculator tests | Compose selection, target-level/talent transitions, loading/error states, and displayed material totals |
| Battle Chronicles and game modes | Collector, presentation mapper, and presentation rule tests | Compose navigation and rendering for overview, Abyss, Theater, and Stygian states |
| JSON export, preview, copy, save | Export assembler/preserver, JsonDocumentWriter, and AccountViewModel tests | Compose preview and SAF cancellation/failure/success journeys |
| Light/Dark/System theme | ThemeSettingsViewModel tests | Compose visual-state assertions for all three modes |

**Current Compose UI test coverage (Android instrumentation):**
- `CodexBottomNavigationBarTest`: primary destinations, selected-tab updates, and AI assistant callback.
- `InitialSignInSectionTest`: ready/loading states, credential/authentication errors, and clear-credentials callback.
- `HomeAccountOverviewSectionTest`: disconnected guidance, saved snapshot summary, and analysis callback.
- `HomeDailyNoteSectionTest`: initial loading, unavailable/retry, available/refresh, and stale cached data while refreshing.
- Compose UI test dependencies and the Android instrumentation CI execution path are in place. Build CI now executes the Compose tests with the existing Android 17 emulator instrumentation job.

The remaining feature rows below are not yet Compose-verified. Do not infer screen-level coverage from ViewModel or repository tests.

**Phase 3 execution rules:**
- Start with deterministic Compose tests around navigation and destination rendering, then empty/loading/error states, calculator transitions, character/weapon details, and theme rendering.
- Use fake repositories and controlled ViewModel state. Never use real HoYoLAB credentials or personal account data.
- Before adding UI-test dependencies, inspect the current CI emulator/instrumentation workflow and add only the minimum Compose test artifacts required.
- Keep manual runtime and user-confirmed physical-device evidence separate from CI.

### Remaining approved work
1. Complete the feature-to-verification map against the current entry points, tests, and failure states.
2. Add a reliable CI execution route for deterministic Compose UI tests.
3. Continue Compose UI journeys incrementally. Navigation and initial Home/sign-in component coverage are complete; next target the character showcase roster selection and detail states, then weapon passive states, calculator transitions, game modes, export, and theme rendering.
4. Apply the Phase 4 correction-to-enforcement rule in the existing engineering contract when a concrete recurring mistake is identified.

No Hilt/Koin, additional Gradle modules, broad unrelated refactors, branch-protection changes, or ruleset changes are authorized.

## 7. Next action

Phase 2 is CI-verified. Continue Phase 3 immediately; do not repeat completed architecture work.

1. Re-fetch the latest branch head, PR #19, and CI results before editing.
2. Re-read AGENTS.md, the task-relevant SPECS.md/UI design rules, this plan, and the exact navigation/test/CI files.
3. Finish validating the feature-to-verification map against source entry points and existing test coverage.
4. Inspect the Android instrumentation workflow and add the smallest reliable Compose UI test execution path.
5. Add the first deterministic Compose navigation/destination test with no live account or network dependency.
6. Expand incrementally to loading/error states, calculator transitions, character/weapon details, and themes.
7. Run the required push and PR checks; fix exact failures and verify the latest SHA.
8. Preserve the single-module architecture and keep CI, emulator, artifact, and physical-device evidence separate.
9. Keep PR #19 open and unmerged until the approved scope is complete; do not change branch protection or rulesets.
