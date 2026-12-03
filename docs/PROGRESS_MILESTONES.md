# Irminsul Progress Milestones

**Purpose:** Record meaningful implementation progress and verified outcomes for the current Irminsul product.

## Milestone 0 — Project baseline

**Status:** In progress.

**Goal:** Establish a reliable Android-first personal AI system with user-owned memory, connected knowledge, project workflows, and authorized AI assistance.

**Current baseline:**
- Native Android application using Kotlin, Jetpack Compose, MVVM, and StateFlow.
- Main destinations: Home, Assistant, Memory, Knowledge, Projects, and Agents.
- Provider-neutral assistant configuration and transport foundation.
- Encrypted provider credential storage backed by Android Keystore.
- Initial tool execution and authorization boundaries.
- Existing Gradle, signing, CI, and CodeQL foundation retained.

**Not yet implemented:** Durable memory records, provenance and revision history, local search, export/restore, knowledge relationships, connected conversation workflow, project/task persistence, agent execution, and automations.

**Exit criteria:**
- [ ] Current Android foundation passes required CI checks.
- [ ] Debug APK builds and signing/package checks pass.
- [ ] App installs and starts on the physical Android device.
- [ ] Initial architecture and persistence boundaries are documented and tested.

## Next milestone

**Milestone 1 — Durable memory foundation.**

Implement a small complete memory slice: typed records, provenance, revisions, local persistence, retrieval, and export/restore. Define observable acceptance criteria before implementation.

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
- Preserve the engineering discipline and workflow defined in AGENTS.md.
