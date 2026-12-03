# Irminsul Progress Milestones

**Purpose:** Track meaningful progress and verification for the current Irminsul product. This record has been reset to zero as part of the product transition.

## Milestone 0 — Product reset and direction

**Status:** In progress.

**Outcome:** Retire the former game-specific account/progression product direction. Irminsul is now an Android-first personal AI system with durable memory, connected knowledge, projects, agents, automations, and integrations.

**Agreed direction:**
- Product name remains **Irminsul**.
- Android is the primary interface.
- Deployment starts hybrid and moves toward self-hosting gradually.
- Memory and knowledge remain user-owned, exportable, and independent of model providers.
- AI providers and external integrations remain replaceable.
- The phone is not an always-on backend host.
- Preserve coding discipline, security, root-cause analysis, CI-first verification, and evidence-based reporting.

**Preservation:** The former product baseline is preserved on branch archive/genshin-codex-final-baseline-2026-12-04. Git history is not rewritten.

**Current evidence:** The repository identity is berao609/Irminsul; default branch is main. The previous product code and data have not yet been fully removed. The current application ID and signing configuration remain unchanged during this transition.

**Exit criteria:**
- [ ] Active product documentation describes Irminsul's new purpose.
- [ ] Game-specific reference documents and private game-data exports are removed from the active product tree.
- [ ] Source, tests, resources, dependencies, and workflows are audited for obsolete product coupling.
- [ ] Reusable Android, persistence, security, networking, testing, and CI foundations are identified.
- [ ] Game-specific implementation is retired in controlled, tested changes.
- [ ] New foundation builds and passes the applicable CI checks.

## Next milestone

**Milestone 1 — Repository and Android foundation.**

Audit the current implementation. Identify reusable infrastructure and obsolete product code. Establish the new app structure and shell without weakening existing persistence, security, signing, or CI safeguards.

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
