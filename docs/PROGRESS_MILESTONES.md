# Irminsul Progress Milestones

**Purpose:** Track meaningful progress and verification for the current Irminsul product. The active record was reset to zero as part of the product transition.

## Milestone 0 — Product reset and legacy retirement

**Status:** In progress; automated verification pending.

**Outcome:** Replace the previous account/progression product with an Android-first personal AI system.

**Agreed direction:**
- Product name remains **Irminsul**.
- Android is the primary interface.
- Deployment starts hybrid and moves toward self-hosting gradually.
- Memory and knowledge remain user-owned, exportable, and independent of model providers.
- AI providers and external integrations remain replaceable.
- The phone is not an always-on backend host.
- Preserve coding discipline, security, root-cause analysis, CI-first verification, and evidence-based reporting.

**Preservation:** The previous product baseline is preserved on branch archive/genshin-codex-final-baseline-2026-12-04. Git history is not rewritten.

**Completed source changes:**
- Replaced README, engineering contract, product specification, and progress record.
- Removed the former game UI references, audit documents, HTML/CSS captures, and private private account export.
- Removed game-specific Android screens, account/network/domain features, progression calculators, bundled game assets, legacy Room schema snapshots, and their tests.
- Retained the Android build/signing/CI foundation, AI provider configuration, Android Keystore credential storage, provider transports, generic context compiler, tool runtime, and agent orchestrator. Replaced the old game/reference palettes and dense UI tokens with a neutral Irminsul Material 3 theme.
- Replaced game-specific assistant context categories with profile, memory, knowledge, projects, tasks, decisions, external sources, and deterministic results.
- Added a new Irminsul navigation shell for Home, Assistant, Memory, Knowledge, Projects, and Agents.
- Added a one-time on-device cleanup for the old game database, account preferences, legacy credential preferences, and its Keystore alias. Assistant provider settings and credentials are explicitly preserved.
- Kept the current Android application ID and signing configuration to preserve installation continuity.

**Current evidence:** The active branch contains the new shell and generic assistant foundation. The cleanup has an Android instrumentation test. The latest source commit is awaiting CI. No physical-device verification is claimed.

**Exit criteria:**
- [x] Active product documentation describes Irminsul's new purpose.
- [x] Game-specific reference documents and private private account exports are removed from the active product tree.
- [x] Game-specific source, tests, and bundled assets are removed from the active source tree.
- [x] Reusable Android, AI provider, security, build, and CI foundations are retained.
- [x] One-time cleanup for old on-device account data is implemented with a test.
- [ ] New foundation passes CI, including unit tests, Android instrumentation, lint, and Debug APK/signature checks.
- [ ] New build is installed and checked on the physical Android device.

## Next milestone

**Milestone 1 — Irminsul Android foundation.**

Complete CI and physical-device verification. Then establish the new app architecture and implement the first durable memory slice: typed records, provenance, revisions, local persistence, search, export, and restore.

## Verification rules

Use the smallest accurate status:
- **Planned:** scope is defined; work has not started.
- **In progress:** implementation or acceptance remains open.
- **Implemented:** source is committed; verification is incomplete.
- **CI-verified:** applicable automated checks passed.
- **Device-verified:** the user confirmed the relevant physical-device test.
- **Completed:** all defined acceptance gates are satisfied.
- **Paused / Blocked:** state the reason and the condition to resume.

A plan is not implementation. A source change is not a passing test. CI/emulator results are not physical-device acceptance. Record commit SHAs, CI runs, tests, artifacts, device results, and remaining actions only when verified.

## Maintenance

- Add a milestone only for an independently meaningful product, architecture, or verification outcome.
- Group related implementation, corrections, and tests.
- Do not create one for every commit, PR, CI attempt, or documentation edit.
- Keep active work near the top and historical records concise.
- Do not restore the former product milestone history to this active progress record. It remains available in the archived Git baseline.
