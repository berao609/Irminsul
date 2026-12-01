# Agent Reliability and Enforcement Plan

**Project:** Irminsul Codex  
**Repository:** berao609/Irminsul-codex  
**Initiative:** Agent Reliability and Enforcement  
**Status:** Phase 1 and Phase 2 complete; Phase 3 incomplete and paused.  
**Plan approval:** 2026-11-29  
**Current integration:** PR [#19](https://github.com/berao609/Irminsul-codex/pull/19), merged into main at c0c2bc5a4ae00e76aaca691de4668c485d897f1b.

## 1. Purpose and constraints

Close the gap between the repository's engineering contract and executable enforcement.

Preserve:
- The single-module Kotlin/Jetpack Compose architecture.
- Local-first data ownership and existing product behavior.
- Lightweight ViewModel and repository composition.
- Existing signing certificates and release behavior.

Do not add DI frameworks, Gradle modules, permanent allowlists, unrelated refactors, branch protection, or repository rulesets. Repository-setting changes require separate user approval.

This initiative is separate from UI Revamp Batch 10 and the AUD-001–011 remediation queue.

## 2. Verified implementation status

### Phase 1 — CI and reproducible builds

**Complete and merged.**

- Added the official Gradle 9.7.0 Wrapper and distribution checksum.
- Corrected Room instrumentation selection for push and PR events, including fail-safe behavior when comparison evidence is missing.
- Added Android Lint and immutable Action SHAs.
- Disabled unnecessary checkout credential persistence and scoped signing secrets.
- Unified Debug and Release Gradle execution on the checked-in Wrapper.

Historical correction: CI #1349 failed because the initial Wrapper distribution URL was incorrectly escaped. The correction passed in #1350. Detailed evidence remains in the milestone history and Git commits.

### Phase 2 — Architecture refactors and executable guards

**Complete and merged.**

- Hardened credential storage and introduced the domain credential port.
- Moved account-session isolation, Daily Note/profile orchestration, UID settings, and SAF document writing behind the existing ViewModel/repository/store boundaries.
- Moved Enhancement Calculator catalogue loading, calculation orchestration, and inventory persistence out of presentation.
- Moved weapon passive retrieval behind a repository and ViewModel.
- Moved theme preference persistence behind ThemeSettingsViewModel and ThemeSettingsStore.
- Added ArchitectureBoundaryTest for domain, data, and presentation dependency rules.
- Removed adjacent legacy calculator Composables only after verifying that they had no active call sites.

**Integration evidence:**
- PR [#19](https://github.com/berao609/Irminsul-codex/pull/19) merged into main.
- PR head after history reconciliation: a603f0e1e8da612436c6808583a6ce6d13ee990b.
- Merge commit: c0c2bc5a4ae00e76aaca691de4668c485d897f1b.
- Build Debug APK #1609 and CodeQL Advanced #138 passed on the reconciled PR head.
- Earlier failures remain historical evidence. In particular, CodeQL #22 failed during automatic Java/Kotlin build configuration; later CodeQL #138 passed.
- No physical-device acceptance is claimed.

See PROGRESS_MILESTONES.md, Milestones 116 and 118–121, for implementation slices and CI evidence. Do not repeat completed Phase 1 or Phase 2 work.

## 3. Phase 3 — Feature-level verification

**Status:** Partially implemented; paused. UI Revamp Batch 10 is the next active product workstream after documentation reconciliation.

The purpose is to distinguish unit, repository, instrumentation, Compose UI, manual runtime, and physical-device evidence. A passing lower-layer test does not establish screen-level behavior.

| Feature journey | Existing automated coverage | Remaining screen-level verification |
|---|---|---|
| Initial sign-in | InitialSignInSectionTest; credential-store and account tests | WebView failure feedback and account-session UI transitions |
| Home/account overview | HomeAccountOverviewSectionTest; HomeDailyNoteSectionTest; parser, ViewModel, and mapper tests | Remaining Home destination integration and profile/cache transitions |
| Sync, cache restore, account switch, sign-out | AccountViewModel regression tests; Room snapshot/private-data instrumentation | Compose-visible transitions and stale-result isolation |
| Character showcase/details | Release-order, formatter, roster-rule, build-analysis, and validation tests | Roster selection, detail rendering, and missing/stale states |
| Weapon showcase/passives | Roster rules, ViewModel, and repository tests | Passive loading/success/failure and weapon detail rendering |
| Enhancement Calculator | Catalogue and calculator ViewModel tests; deterministic calculation tests | Compose selection, target-level/talent transitions, and displayed totals |
| Battle Chronicle/game modes | Collector, presentation mapper, and presentation rule tests | Compose rendering for overview, Abyss, Theater, and Stygian |
| JSON export | Export assembler/preserver, document writer, and AccountViewModel tests | Compose preview and SAF cancellation/failure/success |
| Fixed Light appearance | Existing theme and presentation tests; fixed-Light product decision | Compose visual assertions and reference comparison |

### Existing Compose instrumentation tests

- CodexBottomNavigationBarTest: destination selection and AI callback.
- InitialSignInSectionTest: ready/loading states, credential/authentication errors, and clear-credentials callback.
- HomeAccountOverviewSectionTest: disconnected guidance, saved snapshot summary, and analysis callback.
- HomeDailyNoteSectionTest: loading, unavailable/retry, available/refresh, and stale cached data while refreshing.

The tests use controlled state and callbacks. They do not require real HoYoLAB credentials, private account data, or live network calls. The Android 17 emulator instrumentation path is part of Build CI.

### Resume order when this initiative is explicitly made active

1. Re-fetch the latest branch, main head, PR history, and CI results.
2. Re-read AGENTS.md, the relevant product/UI requirements, and the exact source and tests.
3. Inspect the current Character Showcase entry points and test coverage.
4. Add deterministic Compose tests for roster selection and detail states. Change production code only when evidence establishes a production defect.
5. Continue with weapon passive states, calculator transitions, Chronicle/game modes, export, and fixed-Light rendering.
6. Verify each slice through applicable CI. Keep emulator and physical-device evidence separate.

Do not repeat navigation, sign-in component, Home overview, or Daily Note tests already listed above.

## 4. Phase 4 — Correction-to-enforcement feedback

The rule is already part of AGENTS.md. When an implementation mistake or policy violation recurs, evaluate prevention in this order:

1. Architecture boundary.
2. Static analysis.
3. Automated regression test.
4. Runtime verification.
5. Written instruction alone only when stronger deterministic prevention is impractical.

Do not create a separate correction-management system.

## 5. Current disposition

Phase 1 and Phase 2 are complete and merged. Phase 3 has initial Compose coverage but remains incomplete and paused. UI Revamp Batch 10 is the next active product workstream after documentation reconciliation.

Do not resume this initiative, change its priority, or change repository settings without the required user authorization. When resumed, start at the Character Showcase verification target. Retrieve current source and CI evidence first; do not rely on this plan as proof that old test coverage or CI status is still current.
