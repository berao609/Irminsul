# UI Implementation Batches

**Repository:** `berao609/Irminsul-codex`  
**Canonical branch:** `main`  
**Current completed batch:** Batch 9 - Character and Weapon Fidelity  
**Next approved batch:** Batch 10 - HoYoLAB Battle Chronicle and Enhancement Calculator Fidelity  
**Roadmap status:** Batches 8-9 are merged to `main`; combined PR #18 CI #1308 passed and the user confirmed the device test all clear. Batch 10 is approved for implementation but has not started.

This document is the active sequence for the UI Revamp. Completed batch numbers remain historical. The canonical development target is `main`; feature work must be reconciled back into `main` after review and verification.

## Completed

- **Batches 1-7:** Completed. See the corresponding UI Revamp entries in `docs/PROGRESS_MILESTONES.md`. Batch 7 (World Exploration) was merged in PR #15, merge commit `c699d3c3636eda2cb50fbfbb73d7d00a7af70360`, and user-tested.
- **Batch 8 - Multi-Channel Data Fetching:** Implemented and merged in PR #16. Portable account export, app-private Daily Note/profile cache, and existing Coil asset loading retain separate ownership. Battle Chronicle remains in the portable account export contract; no duplicate private cache or redundant umbrella coordinator was introduced.
- **Batch 9 - Character and Weapon Fidelity:** Implemented and merged through consolidated PR #18. The integration preserved Batch 8 Room schema v3/private-data flows and added calculator/roster fidelity, material metadata and ID-to-icon mappings, rarity ordering/backgrounds, compact selection grids, icon filters, wheel pickers, and nested calculator navigation. PR #18 merged to `main` at `3767c0cec575d6b9fb9fd66c2b579a0a0edcd2d4`. PR-head CI #1308 passed; the user confirmed the #1308 device test all clear. Main-branch follow-up CI #1309 passed on the merge commit. Later documentation-only token extraction audit is recorded at `3a28d714dd9f5d44431832c52663526ca67e71cf`.

## Upcoming

### Batch 10 - HoYoLAB Battle Chronicle and Enhancement Calculator Fidelity

**Objective:** Reconstruct the native Android Battle Chronicle and Enhancement Calculator experiences as very-close HoYoLAB copies, using the validated HTML captures, aggregate CSS, and extracted HoYoLAB token analysis as the design evidence. This is a presentation/fidelity batch, not a second implementation of the already merged account retrieval, character/weapon catalogues, or calculator data pipeline.

**Status:** Approved and planned. No Batch 10 screen implementation is claimed yet. The current starting point is `main` after `3a28d714dd9f5d44431832c52663526ca67e71cf`.

#### Authoritative reference set

- Token analysis: `docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md`.
- Extraction validation and limitations: `docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md`.
- Calculator HTML: `docs/calc-home.html`, `docs/calc-char-select.html`, `docs/calc-char-matts.html`, `docs/calc-weap-select.html`, `docs/weap-calc-matts.html`.
- Battle Chronicle HTML: `docs/battle-chro.html`, `docs/char-roster.html`, `docs/char-view.html`, `docs/explo.html`, `docs/abyss.html`, `docs/theater.html`, `docs/stygian.html`.
- Calculator aggregate stylesheet: `docs/calc-all.css`.
- Battle Chronicle aggregate stylesheet: `docs/batt-chronicle-all.css`.
- Shared stylesheet: `docs/m_55ae43ba.css`.
- Project-wide design authority: `docs/Irminsul Codex UI Design Instructions.md`.
- Native interaction/surface constraints: `docs/Irminsul Codex UI Design Instructions.md`.
- Existing Chronicle composition analysis: `docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md`.
- Existing calculator retest feedback and user acceptance constraints: `docs/BATCH9_ENHANCEMENT_CALCULATOR_RETEST_FEEDBACK.md`.

The deleted files `hoyolab-calc-all.css`, `char-roster.css`, `explo.css`, and `game-modes.css` are intentionally not part of the source set. Do not recreate them or rename the aggregate replacements.

#### Track A - Battle Chronicle native copy

Reconstruct and refine the seven captured Chronicle experiences while preserving the already implemented data and navigation behavior:

1. Account Chronicle overview: `battle-chro.html`.
2. Character roster: `char-roster.html`.
3. Character detail: `char-view.html`.
4. World Exploration: `explo.html`.
5. Spiral Abyss: `abyss.html`.
6. Imaginarium Theater: `theater.html`.
7. Stygian Onslaught: `stygian.html`.

Requirements:
- Preserve each screen's recognizable Battle Chronicle composition, hierarchy, grouping, contextual artwork, character prominence, progress/record presentation, and mode identity.
- Apply the HoYoLAB global blue/slate design language to shared app chrome and common controls. Keep reference-backed Battle Chronicle/game-mode colors contextual to their content; do not let them replace the global app palette.
- Match the captured information density, typography hierarchy, spacing rhythm, radii, tonal surfaces, selection/expansion behavior, and responsive relationships where evidence supports them.
- Preserve source-backed values and existing missing/null/unavailable/stale/failed distinctions. Do not fabricate fields, records, assets, or progress.
- Keep Real-Time Notes on Home only. Do not add a duplicate Chronicle data pipeline or cache.

#### Track B - Enhancement Calculator native copy

Reconstruct the five captured calculator states:

1. Calculator home: `calc-home.html`.
2. Character selection: `calc-char-select.html`.
3. Character material requirements: `calc-char-matts.html`.
4. Weapon selection: `calc-weap-select.html`.
5. Weapon material requirements: `weap-calc-matts.html`.

Requirements:
- Reproduce the HoYoLAB calculator's compact visual hierarchy, selection catalogue, ownership tabs, icon-only element/weapon-type filters, target-level setup, concealed wheel pickers, material summary, rarity presentation, and primary action hierarchy.
- Retain the merged Batch 9 functionality: character/weapon catalogue, newest-first release ordering, icon mappings, rarity ordering/backgrounds, owned quantities, material details, nested full-screen navigation, and existing calculation completeness safeguards.
- Keep character and weapon selection flows visually consistent while preserving their distinct metadata and filters.
- Material requirements remain a compact continuous list with correct icons/names and aligned Required, Owned, and Needed quantities. Unknown inventory must remain distinct from confirmed zero.
- Do not reintroduce rejected controls: selection-page search bars, character rarity filters, redundant sorting controls, keyboard-triggering numeric inputs, sliders, visible EXP-already-earned fields, or current-ascension-rank fields. Use the approved concealed wheel picker pattern.
- Do not promote candidate upgrade-cost data to production-trusted totals. Preserve explicit incomplete/candidate-data handling.

#### Token and source-evidence rules

- Use `docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md` for extracted semantic roles and raw `--gpx` coefficients. The approved Android adaptation remains 1 `--gpx` = 1.dp for layout and 1.sp for typography; this is intentionally not literal CSS-pixel parity. Preserve raw coefficients in token mapping.
- The current source set contains 12 HTML captures and three valid CSS files. The aggregate files have no `[object Promise]` placeholders and passed structural checks.
- Aggregate-to-HTML class-token coverage is 89.6% for the five calculator captures (285/318 classes) and 95.4% for the seven Chronicle captures (783/821 classes). These are coverage indicators, not proof of full selector activation or runtime computed-style parity.
- Thirty-three original hashed CSS chunks are not retained as individual files. Their absence as separate files does **not** prove their rules are absent from the aggregate stylesheets. Do not claim exact source completeness without direct source-to-aggregate comparison.
- No browser `getComputedStyle()` snapshots exist. Distinguish directly observed CSS/HTML declarations from inferred or unresolved runtime behavior.
- Before finalizing screen-specific details, perform targeted checks for unmatched classes/selectors, route-specific rules, responsive/media behavior, referenced variables/fallbacks, and cascade-sensitive declarations. Mark unresolved styles as unverified; do not guess.
- Never embed HoYoLAB pages, CSS, scripts, or remote web components in production. Implement the visual and interaction intent in native Kotlin/Jetpack Compose using the existing architecture.

#### Implementation order

1. Inspect the current `main` source and tests for the affected Chronicle and calculator screens; map existing composables, state owners, navigation, and theme consumers to the reference pages.
2. Build/verify the shared HoYoLAB semantic token and component layer needed by these screens. Reuse existing tokens where semantically correct; do not blindly alias unrelated roles or add decorative abstractions.
3. Implement Track A screen-by-screen against the corresponding HTML/CSS evidence.
4. Implement Track B calculator flow against all five calculator captures, preserving all Batch 9 behavior and acceptance feedback.
5. Compare representative before/after screenshots in Light and Dark themes; verify narrow-screen density, scrolling, selection, expansion, pickers, long material lists, and empty/stale/error states.
6. Run focused unit/UI tests and the full configured CI workflow. Publish a fresh Debug APK and request user physical-device acceptance. Merge into canonical `main` only after review, successful CI, and user acceptance.

#### Scope boundaries and acceptance

- UI/presentation fidelity only unless a narrowly required state/presentation adapter is justified by inspection. No speculative endpoint, new backend, Room schema change, duplicate account cache, new asset pipeline, or unrelated architecture refactor.
- Preserve the native UI rules in `docs/Irminsul Codex UI Design Instructions.md`: borderless tonal surfaces, no card-in-card nesting, flat dense lists, prefer touch-first controls where appropriate, concealed wheel pickers, and accessible expansion affordances; exceptions are context-sensitive.
- Preserve current platform/toolchain, signing, persistence, data-export, and account-retrieval behavior.
- Acceptance requires: reference-backed screen structure and tokens; no data/functionality regression; tests and CI passing; Debug APK artifact verified; and explicit user device confirmation. CI and device acceptance are separate gates.

## Numbering and change control

- Batches 1-7 remain completed historical work.
- Batch 8 is Multi-Channel Data Fetching; merged in PR #16.
- Batch 9 is Character and Weapon Fidelity; merged through PR #18 and user-tested on the combined #1308 APK.
- Batch 10 is HoYoLAB Battle Chronicle and Enhancement Calculator Fidelity; approved, not yet implemented.
- Update this document when Batch 10 starts, changes scope, passes CI, or receives device acceptance. Record implementation evidence in a new milestone in `docs/PROGRESS_MILESTONES.md`.
