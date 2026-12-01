# Irminsul Codex Progress Milestones

This document is the canonical development history for Irminsul Codex. It records meaningful scope, implementation, verification, decisions, and unfinished work.

It does not replace:
- **AGENTS.md:** current repository-wide engineering and safety rules.
- **SPECS.md:** product direction, architecture, and domain contracts.
- **Dedicated plan/reference documents:** detailed initiative plans and source evidence.
- **Git history and GitHub Actions:** full source diffs, commits, workflow logs, and artifacts.

A plan is not an implementation. A source edit is not a passing test. A passing CI run is not physical-device acceptance.

## 1. Status and evidence rules

### 1.1 Status vocabulary

Use one primary status for each milestone:

- **Planned:** approved or recorded scope; implementation has not started.
- **In progress:** implementation or required acceptance remains open.
- **Implemented:** source changes are committed, but applicable verification is incomplete or not recorded.
- **CI-verified:** applicable automated checks passed. This does not imply device verification.
- **Device-verified:** the user confirmed the relevant runtime behavior. This does not imply CI passed.
- **Completed:** the milestone's defined acceptance gates are satisfied.
- **Paused:** work must not continue until the user explicitly resumes it.
- **Blocked:** a verified dependency or decision prevents progress.
- **Superseded:** a later implementation or decision replaced this milestone's approach. Preserve its history and failure evidence.

Statuses do not imply one another. Record CI and device evidence separately.

### 1.2 Verification fields

When relevant, record:
- **Commit:** exact implementation or final combined commit.
- **CI:** run number, result, and link. Distinguish final successful runs from failed intermediate commits.
- **Tests:** important test groups and whether they passed, failed, were skipped, or were not run.
- **Artifact:** name, ID, and checksum when needed for later installation or integrity checks.
- **Device:** user-confirmed result, pending, not required, or not recorded.
- **Remaining:** only unfinished work, limitations, and unresolved risks.

Do not describe skipped tests as passed. Do not claim physical-device testing without user confirmation. Do not claim performance gains without measured evidence.

### 1.3 Detail levels

- **Historical milestones:** compact records. Keep the objective/result, important implementation decision, commit/CI evidence, and unresolved qualification.
- **Active, paused, or decision-heavy milestones:** retain the detail needed to resume safely, including locked decisions, evidence, boundaries, and the next action.

Omit empty sections. Do not repeat file lists when a commit or dedicated plan is sufficient.

---

## 2. Historical milestones 001–040

| Milestone | Result and important scope | Status and verification | Remaining or qualification |
|---|---|---|---|
| **001 — Daily Note Data Reliability** | Added a dedicated parser; preserved missing/null/malformed values separately from real zero/false; updated unavailable-value UI and parser tests. | **CI-verified:** #56 passed. Commit: d692a8c3f69cb445ed770abfdaa7402a66cccdd3. User reported the app still worked on-device. | Device confirmation did not enumerate every missing/null/malformed case. Targeted edge-case checks were not individually recorded. |
| **002 — HoYoLAB HTTP Response Handling** | Unified GET/POST response parsing; made HTTP failures, empty bodies, malformed JSON, and API errors explicit. | **CI-verified:** #59 passed. Commit: a9687fa0054730d8275faf38722c366d7ea7564f. | Device verification was pending in the milestone record. |
| **003 — Partial Account Export Resilience** | Isolated section and character-detail batch failures; added overall and per-section export status; preserved unrelated successful sections. | **CI-verified:** #63 passed. Commit: ab45853b9660494e3a399d6121a87311632f6009. | Device export verification was pending in the milestone record. |
| **004 — Account Export Data Integrity and Field Preservation** | Replaced broad export filtering; preserved supplied nested fields, nulls, arrays, media URLs, and stat metadata; added export format version 1. | **CI-verified:** #73 passed. Commit: 19c229aa964cf4a6384696066a8172fc88c0771a. Physical export inspection confirmed a valid selected-section export. | The inspected export had no description or raw property_map keys. Whether the source returned them was unknown. The export is not a complete raw API archive or complete account inventory. |
| **005 — Automatic Debug Build Versioning** | Added per-workflow Debug version-code/name overrides while keeping official Release versioning independent. | Implementation and CI recorded; physical-device in-place Debug update was confirmed. Key commits: 6349a79daa009952cdbd46271d100125a6b11d2d and 9c1f5a172ba656ed87f6ab0da36703e33d77c88. | Release and Debug use different signing certificates; switching channels requires reinstall. |
| **006 — Account Export Retrieval Reliability and Provenance** | Added response/container validation, required-section rules, cancellation propagation, per-section provenance, and raw character source preservation. | **CI-verified:** run #94 passed on ddf230bbd6d1a686237c25479c962dfa98e69e2a. Device export was inspected. | Device inspection verified structure and timestamps, not historical freshness across exports. |
| **007 — Unified Account Domain Model Foundation** | Added account/snapshot/section types, typed Daily Note and character models, and a mapper from the versioned export. | **CI-verified:** #99 passed. Final tested commit: 83cdb9ae3c457890a31533f9e8f92b95a98b6ca7. | In-memory model foundation; device testing was not required. |
| **008 — Unified Account Model: Profile and Endgame Sections** | Added JSON-independent structured values and mapped profile/exploration, current/previous Abyss, and Theater while preserving explicit availability states. | **CI-verified:** #104 passed. Final tested commit: c7866f9f5556074b9a85c9a1420f7ba0aa0c6cc6. | Mapper-only increment; no UI or Room integration. |
| **009 — Account Card and Raw Character Sources** | Extended the snapshot with account-card, original roster, and raw character-detail batches, including nested equipment/property data. | **CI-verified:** #109 passed. Final tested commit: d05af627821d3e4e0e69456bf8d787cd6fcf8a2b. | In-memory mapping only. |
| **010 — Typed Character and Equipment Domain Models** | Added typed weapon, artifact, stat, constellation, skill, and character build models; mapped observed nested payloads without invented defaults. | **CI-verified:** implementation and tests passed after earlier compilation failures. | Mapper/domain increment; no UI or persistence. |
| **011 — Character-to-Equipment Relationship Integrity** | Distinguished missing equipment from valid empty collections; rejected malformed equipment shapes and invalid identifiers. | Implementation and unit-test CI passed for the recorded source commit d7529dd889ecb99dc209801a7c421ef52e5bcbf9. | No device behavior change. |
| **012 — Character Build Data Validation** | Added pure domain validation for character, weapon, artifact, stat, and progression fields. | Implementation and unit-test CI passed for d999eeb4591cff36344051b67c67dd329882102b. | Validation reports issues without mutating source values. |
| **013 — Deterministic Character Stat Reconciliation** | Added BigDecimal reconciliation for base/add/final character and weapon stats; retained source strings and rounding diagnostics. | **CI-verified:** the rounding-boundary test failure was corrected; implementation and tests passed. Correction commit: 5c1017b6439633b32a6ce66e99491dfe333077d2. | Arithmetic consistency is not proof that upstream source values are complete or correct. |
| **014 — Stat Property Semantics and Classification** | Added recognized FightProp identifiers, categories, flat/percentage semantics, element labels, and classified/unknown/conflict states. | **CI-verified:** tests passed after correcting an expectation. Correction commit: 0fe078c645dc689203245e245b86edf6cede7dd8. | In-memory classification; unknown identifiers remain explicit. |
| **015 — Account Snapshot Coverage and Consistency Assessment** | Added section payload states and deterministic detection of metadata/payload contradictions. | **CI-verified:** #128 passed. Verification record: 0ad5f357afe0b6f5a2d757748bf844fe3a7352d5. | Domain-only assessment. |
| **016 — Section Freshness and Temporal Assessment** | Added FRESH, STALE, UNKNOWN, and INVALID_TIMESTAMP outcomes with caller-supplied per-section thresholds. | **CI-verified:** #131 and documentation #132 passed. | No device testing required for the in-memory assessment. |
| **017 — Last Successful Retrieval Provenance** | Kept current retrieval time separate from last successful payload time and exposed the selected freshness timestamp source. | **CI-verified:** #134 and #135 passed. Implementation commit: e5b4be8c9007cc5e8ee6aeb26ae6110dcee283be. | No device testing required. |
| **018 — Initial Account Repository Boundary** | Added AccountRepository and HoYoLabAccountRepository; made export/mapping injectable and preserved failure/cancellation semantics. | **CI-verified:** #138 passed. | Repository foundation; no user-facing change. |
| **019 — Account Export ViewModel Integration** | Added AccountExport and AccountViewModel StateFlow; Save JSON writes the exact raw export through the document picker. Copy JSON was removed by product decision. | **CI-verified:** final integration passed after #140 exposed stale test references. Device Save JSON verification passed. | Copy JSON is intentionally not part of this milestone. |
| **020 — Room Account Snapshot Persistence Foundation** | Added Room account/snapshot entities, transactional persistence, schema export, and migration/instrumentation coverage. | Unit, Android instrumentation, Debug CI, and physical-device verification passed on 2026-11-25. | Later milestones extend schema and snapshot storage. |

| Milestone | Result and important scope | Status and verification | Remaining or qualification |
|---|---|---|---|
| **021 — Deterministic Character Build Assessment** | Added explicit availability-aware build findings from the existing validator. | **CI-verified:** #155 passed on 495488f7f4438615205a02a090c4d9da2083c79b. | Domain foundation only; no analysis screen. |
| **022 — Account-Level Character Build Priority Summary** | Added account summary models and stable grouping/severity ordering for character build findings. | **CI-verified:** implementation and unit tests passed as recorded. | Domain-only. |
| **023 — Explainable Character Stat Reconciliation Findings** | Converted only actual stat mismatches into findings; retained source/calculated values and rounding evidence. | **CI-verified:** #165 and #166 passed. | Domain-only. |
| **024 — Unified Character Assessment** | Combined build and stat findings with explicit completeness evidence and missing/unverified components. | **CI-verified:** #175 passed after constructor/test failures in #172–174. | Domain-only. |
| **025 — Evidence-Backed Account Development Recommendations** | Added deterministic recommendation models and rules based on supported account findings. | **CI-verified:** #181–183 passed. | Domain foundation only; not yet surfaced in UI at that milestone. |
| **026 — Goal-Aware Character Development Prioritization** | Added four goal profiles and deterministic ordering of the existing recommendation set. | **CI-verified:** #187–189 passed. | Does not create new findings or invent evidence. |
| **027 — Evidence-Based Account Roster and Equipment Gap Analysis** | Added roster-integrity and equipment-data review findings with explicit availability/confidence states. | **CI-verified:** #192–194 passed. | Missing equipment data is not treated as a confirmed build defect. |
| **028 — Unified Account Intelligence Overview Composition** | Composed character assessment, goal-aware recommendations, and account-gap reports without discarding source reports. | **CI-verified:** #195–199 passed. | Domain-only. |
| **029 — Account Data Confidence Summary** | Added section coverage/freshness counts while preserving unknown versus zero-count distinctions. | **CI-verified:** #202–204 passed. | Domain-only. |
| **030 — Integrate Account Data Confidence into Unified Overview** | Added data-confidence report and coverage/freshness counts to the unified overview. | **CI-verified:** #209 passed. #207–208 failed on incomplete intermediate commits. | No UI change. |
| **031 — Deterministic Account Intelligence Pipeline** | Added orchestration for build/stat assessment, recommendations, and goal-aware ordering. | **CI-verified:** #216 passed on 885481a1d5a0938cfe7778fa02f5973b9cfd310e. | Not yet connected to ViewModel/UI at this milestone. |
| **032 — Integrate Account Intelligence into the Application** | Connected AccountViewModel to the intelligence engine and exposed the overview in application state. | **CI-verified:** #219–221 passed. | Physical-device verification was pending in the milestone record. |
| **033 — Rounding-Aware Character Stat Reconciliation** | Adjusted mismatch tolerance to account for rounding of base, additive, and final values. | **CI-verified:** #233–234 passed after earlier test failures #231–232. | No device verification required for the domain calculation. |
| **034 — Multi-Page Navigation and Account Home** | Introduced Home, Intel, Visuals, AI Chat, and Info destinations; reorganized Home around account identity and Daily Note. | **CI-verified:** #236–239 passed. | Device verification was pending in the milestone record. |
| **035 — Consolidate Account Analysis into Visuals** | Removed Intel destination and moved account analysis, goals, recommendations, gaps, and coverage into Visuals. | **CI-verified:** #241–243 passed. | Device verification was pending in the milestone record. |
| **036 — Edge-to-Edge Layout and Appearance Preferences** | Added edge-to-edge layout and coordinated Light/Dark themes. | **CI-verified:** final implementation run #245 passed after initial failure #244. | Device verification was pending in the milestone record. |
| **037 — Remove Duplicate Analyze Account Action** | Removed duplicate empty-state action and retained one primary Analyze/Refresh action. | **CI-verified:** #249 passed; user confirmed physical-device behavior. | No further work recorded. |
| **038 — Full Recommendation Access and Evidence Details** | Added expand/collapse access to the full recommendation list while preserving goal-aware order. | **Implemented:** CI and device verification were pending in the milestone record. | No new filtering, sorting, farming, or recommendation rules. |
| **039 — Player-Friendly Character Recommendation Cards** | Added character cards, portrait/fallback presentation, and clearer data-review language. | **CI-verified and Device-verified:** #264 passed; user installed and tested Debug build #264. | No quantified performance claim. |
| **040 — Character Showcase Foundation** | Added browsable roster, character profile, and weapon summary/details. | **CI-verified and Device-verified:** #266 passed; user tested the physical device. | Later presentation extraction and UI Revamp work continued this feature. |

---

## 3. Historical milestones 041–060

| Milestone | Result and locked decision | Status and verification | Remaining or qualification |
|---|---|---|---|
| **041 — Analysis Objective Validation and Clarity** | Found that Balanced, Builds, Stat Integrity, and Data Confidence reordered the same findings instead of generating different findings. Corrected the explanation and removed ineffective modes after device feedback. | **Completed:** final CI passed; user confirmed physical-device test. | Objective selection must not imply a different finding set when only ordering changes. |
| **042 — Treat Unequipped Artifacts as a Valid State** | Corrected artifact assessment so an empty equipped-artifact state is not automatically a defect. | **Completed:** CI passed; user confirmed device test. | Empty equipment is a valid player choice. |
| **043 — Account-First Investment Intelligence Requirements** | Locked account-relative investment: diagnostics are not investment recommendations; evaluate actual roster, teams, roles, goals, and constraints. Selected hybrid discovery plus verification/curation lifecycle. | Requirements recorded; documentation CI passed. | No runtime implementation in this milestone. |
| **044 — External Knowledge Source Validation** | KQM and Prydwen are link-only under the reviewed permissions; genshin-db and genshin.dev require upstream data/license review. | **CI-verified:** SPECS #294 and milestone #295 passed. | No collector, dataset import, scoring engine, AI service, or new UI. |
| **045 — Versioned Game Knowledge and Investment Shortlist Contract** | Defined source-attributed versioned claims, usage methodology, and deterministic account-relative shortlist contract. | **CI-verified:** documentation CI passed. | No collector, platform SDK, AI service, or scoring engine. |
| **046 — Domain Contracts for Versioned Knowledge and Investment Shortlists** | Added typed knowledge/source registry and investment shortlist domain contracts with validation. | **CI-verified:** implementation and unit tests passed. | No UI, persistence, network collector, AI, or APK-facing behavior. |
| **047 — Account and Game-Knowledge Input Mapping** | Defined which facts are directly observable and which require trusted game knowledge or additional account data. | **CI-verified:** documentation CI passed. | Documentation-only; no runtime mapper. |
| **048 — Owned Character Investment Fact Mapper** | Added the first safe bridge from account snapshots to observed character investment facts. | **CI-verified:** implementation and milestone documentation checks passed. | Domain-only; no UI, persistence, collector, scoring, or shortlist integration. |
| **049 — Typed Character Capability Knowledge and Owned-Roster Join** | Added explicit AFFIRMS/REFUTES role/capability claims and joined only trusted, context-matching claims to observed roster entries. | **CI-verified:** final implementation and milestone documentation checks passed. | No team synergy, investment scoring, UI, or AI. Manual source-action permission remains mandatory. |
| **050 — Deterministic Owned-Roster Role and Capability Coverage** | Added COVERED, COVERED_WITH_CONFLICTS, CONFLICTED, NOT_ESTABLISHED, INCOMPLETE, and UNKNOWN states. | **CI-verified:** implementation and unit tests passed. | No team-effectiveness score, role-gap claim, investment ranking, or synergy inference. |
| **051 — Materials Data Source Validation and Upgrade-Cost Contract** | Defined versioned source-attributed cost records and trusted-use gates. M51 approved no source for automated bulk ingestion or bundled production cost redistribution. | **CI-verified:** implementation and documentation checks passed. | Candidate sources remain untrusted until specific rights and source-registry permissions are approved. |
| **052 — Deterministic Upgrade-Cost Aggregation and Manual Inventory** | Added exact-version contiguous-segment aggregation, checked arithmetic, and manual inventory semantics. Blank inventory differs from explicit zero. | **CI-verified:** implementation/tests and documentation checks passed. | No bundled trusted dataset, planner UI, persistent inventory, artifact costs, or farming schedule. |
| **053 — Manual Materials Planner UI** | Added manual character/weapon planning, level ranges, required materials, and owned quantities. Manual quantities are unverified. | **CI-verified:** final Debug build #376 was produced. User reported testing it, but did not explicitly state pass/fail. | Automatic trusted costs were not connected. |
| **054 — Streamlined Navigation and Integrated AI Entry Point** | Established Home, Visuals, and Account navigation with a centered AI bottom-sheet shell. Materials Planner remains inside Visuals. | **Completed:** final implementation CI #384 passed; user confirmed device verification. | AI shell does not mean a provider or chat workflow is active. |
| **055 — Four-Character Lineup Simulator Foundation** | Added a local four-character selection sandbox using observed owned roster entries. Selection is descriptive, not a combat simulator. | **Completed:** CI #402 and documentation #403 passed; user confirmed device testing. | No synergy, rotation, damage, team ranking, persistence, or sharing. |
| **056 — Restore Saved Account Analysis on Startup** | Restores the latest UID-matched Room snapshot and reruns deterministic analysis locally without account-export network access. | **Completed:** CI passed and user confirmed device verification. | Active JSON-save cancellation UX was retained as a follow-up. |
| **057 — CursorWindow-Safe Account Snapshot Persistence** | Changed raw JSON persistence to bounded chunks and added migration logic to avoid materializing large legacy JSON through CursorWindow. | **Implemented:** schema check failed in CI #432; correction commit 50c5f981b14e9940599a80f5f981c7aee188762a was recorded. | Final post-correction CI and device verification were not established in this milestone record. |
| **058 — Deterministic Materials Planner Foundation** | Reused the existing M51 governed cost registry after an initial duplicate calculator/type design failed. Added candidate parsing, catalogue metadata bridge, per-target levels, separate talent/weapon plans, and early planner/showcase/Home/Chronicle presentation work. | **CI-verified for parser correction:** #469 and #470 passed. Earlier #435/#436 failed compilation due duplicate calculator types; #468 failed a fixture expectation and was corrected in f404f723772f42081ec8c947d146e3dfb7ce2aa4. | No source approved for trusted production costs; catalogue has no trusted bundled entries. Device verification and saved-plan regression were pending. Later candidate calculator work is recorded in #070–077; later UI work is tracked in the UI Revamp milestones. |
| **059 — HoYoLAB Credential Protection and Room Migration Integrity** | Added AES-GCM credential encryption using Android Keystore, legacy-cookie migration, sign-out cleanup, and Room v1→v2 migration tests/schema. | **Completed:** CI #521 passed 8 instrumentation tests; #522 passed schema/build checks. User confirmed device persistence, sign-out, retained snapshots, and fresh login. | Device ciphertext was not directly inspected; encryption-at-rest behavior is covered by tests. |
| **060 — JSON Export Save-Result Integrity** | Added JsonDocumentWriter and prevented false save success when opening, writing, or closing the document fails. | **Completed:** final integrated CI #530 passed; #526/#527/#529 passed and #528 failed on an intermediate state. User confirmed the flow/result is understandable. | No cancel control exists after save begins. This is a deferred UX follow-up, not a failure of the false-success fix. |

---

## 4. Historical milestones 061–099

| Milestone | Result and important scope | Status and verification | Remaining or qualification |
|---|---|---|---|
| **061 — CPU-Bound Account Processing Dispatch** | Moved export mapping, account analysis, and Room JSON chunk work to an injected CPU dispatcher. | **CI-verified:** #541 and #542 passed. | Device verification pending. |
| **062 — Bounded Account Chronicle Rendering** | First attempt collapsed nested data and bounded arrays, but the user reported worse lag and continued exposure of technical identifiers/URLs. | **Superseded:** initial approach failed user acceptance; CI #550 failed at compilation. | Replaced by allowlisted section-specific rendering in #063. No performance gain is claimed. |
| **063 — Chronicle Renderer Replacement and Build Correction** | Replaced generic recursive payload rendering with allowlisted account/mode summaries and named region cards. Corrected duplicate Compose annotation. | **Implemented:** source correction recorded; CI #550 failed before tests/APK. | Fresh CI and physical-device verification remained pending in the source record. Unsupported payload variants remain hidden. |
| **064 — Release Unit-Test Gate** | Added JVM unit tests before Release keystore decoding, signing, and publication. | **CI-verified in audit reconciliation:** release workflow test gate passed its CI checks. | The tagged-release publication path was not run. No test tag or official release was created. |
| **065 — Lazy Character Roster Grid** | Replaced eager roster composition with LazyVerticalGrid, stable keys, bounded viewport, and memoized filtering/sorting. | **Device-verified and CI-verified:** #557 passed; user confirmed responsive behavior. | No frame-time, memory, or composition benchmark exists. Later user direction removed rarity and sorting controls and retained release ordering. |
| **066 — Extract Account Chronicle Presentation** | Moved Chronicle sections into a dedicated presentation file without changing behavior. | **Implemented:** CI and device verification pending in the milestone record. | Structural extraction only. |
| **067 — Extract Lineup Simulator Presentation** | Moved lineup UI to its own presentation file while retaining selection ownership and rules. | **Device-verified:** user confirmed checklist on 2026-11-27. | CI was pending in the milestone record. |
| **068 — Character Showcase Presentation Extraction** | Extracted roster, filters, character details, equipment inspection, and helpers. | **Completed:** CI #581 passed; user installed build #581 and confirmed device checklist. | No measured performance claim. |
| **069 — Extract Materials Planner Presentation** | Began extracting Materials Planner presentation from MainActivity. | **Implemented:** CI #584/#585 and device verification were pending in the milestone record. | No later individual closeout is recorded here. |
| **070 — Genshin DB Progression Candidate Import Foundation** | Added source-attributed candidate mapping for character ascension, talents, and weapon ascension. Missing stages remain explicit. | **CI-verified:** #594, #595, #596, and #599 passed. | Candidate data only; no source permission or trusted production costs. Character/weapon EXP coverage was missing at this stage. |
| **071 — Character EXP Progression Candidate Calculator** | Added a candidate 1–90 character EXP curve and ascension-phase book/Mora calculation with explicit candidate provenance. | **CI-verified:** #601/#602 exposed rounding errors; corrected implementation passed #603 (310 tests). | Candidate data only; not a trusted production cost source. |
| **072 — 4-Star and 5-Star Weapon EXP Candidate Calculator** | Added separate candidate weapon EXP curves, ascension-cap handling, ore/Mora calculations, and phase-specific rounding. | **Verification not established:** #605 was running when recorded. | Candidate data only; final CI result is not recorded here. |
| **073 — Weapon Ascension Candidate Cost Calculator** | Added candidate weapon ascension aggregation with explicit incomplete/invalid/overlap/overflow states. | **Verification not established:** #612/#613 were running when recorded. | Candidate data does not bypass M51 source permission or review. |
| **074 — Cross-Ascension Weapon Upgrade Planning** | Separated current and planned weapon level caps and added cross-ascension regression coverage. | **Partial CI evidence:** #615–617 were running; #692 later passed the regression suite after a fixture correction. | #692 is not evidence that every M74 integration check passed. |
| **075 — Offline Character Progression Candidate Dataset** | Bundled 126 English Genshin-DB 7.2 character records; 122 had talent-cost payloads. Added immutable source/schema/version checks and candidate repository. | **CI-verified:** #691 failed a fixture expectation; corrected fixture commit 18b293ad4de5ab26dadae8121bf5c45d61abe65d; #692 passed 375 unit tests and Debug build/schema/signature/artifact checks. | Candidate data only. Four Traveler variants have missing talent data. No trusted production cost source was approved. |
| **076 — Character Level and Ascension Planner Integration** | Added character EXP/ascension candidate preview using account level/ascension and manual inventory inputs. | **Implementation recorded; CI/device evidence not recorded.** | Costs remain candidate and incomplete data withholds totals. |
| **077 — Automatic Character Materials Preview and Planner Separation** | Combined character EXP/ascension and separate Normal Attack/Skill/Burst talent tracks; separated character and weapon planners and preserved manual rows. | **CI-verified:** docs #713 and build #714 passed. | Device test pending. Candidate data only; missing stages withhold totals. |
| **078 — Tools Navigation and Materials Calculator Relocation** | Relocated Materials Calculator into Tools and retained existing planning behavior. | **Device-verified:** user confirmed physical-device test. | CI verification was not confirmed in the milestone record. |
| **079 — Dashboard Metric Presentation Extraction** | Extracted dashboard metric presentation. | **User-confirmed CI/device:** user reported CI #727 success and passed device checklist. | Run ID, artifact ID, and checksum were not independently recorded. No performance claim. |
| **080 — Bottom Navigation Presentation Extraction** | Extracted bottom navigation presentation. | **Completed:** CI #738 passed; user confirmed navigation order, tab selection, central AI action, and Account access. | No performance claim. |
| **081 — Visual Dashboard Presentation Extraction** | Extracted Visual Dashboard presentation. | **CI-verified:** #745 passed. | Device checklist was pending in the milestone record. |
| **082 — Home-Only Visual Dashboard and Coverage Panel Removal** | Limited dashboard to Home and removed the account coverage panel. | **Completed:** #752 passed; user confirmed device test. | None recorded. |
| **083 — Home Daily Note Presentation Extraction** | Extracted Daily Note presentation from MainActivity while retaining state/data ownership. | **Completed:** #756 passed; user later confirmed device test. | None recorded. |
| **084 — Account Data Export Presentation Extraction** | Extracted export presentation without changing export behavior. | **Completed:** #767 passed; user confirmed device test. | None recorded. |
| **085 — Centered First-Run Sign-In** | Simplified first-run sign-in; manual credential recovery remains under Account. | **Completed:** #774 passed; user confirmed device test. | None recorded. |
| **086 — Lineup Simulator Relocation to Tools** | Moved lineup simulator into Tools without changing selection rules. | **Completed:** #778 passed; user confirmed device test. | None recorded. |
| **087 — Account Settings and Credentials Presentation Extraction** | Extracted account settings and credential presentation. | **Implemented:** individual CI/device closeout not separately recorded. | Later Account destination integration is recorded in #094. |
| **088 — AI Assistant Sheet Presentation Extraction** | Extracted AI assistant sheet presentation. | **Implemented:** individual CI/device closeout not separately recorded. | Presentation shell does not establish provider integration. |
| **089 — Home Account Overview Presentation Extraction** | Extracted Home account overview. | **CI-verified:** #799 failed on an Instant/String mismatch; #800 passed after correction. | Device verification pending in the milestone record. |
| **090 — Tools Destination Presentation Extraction** | Extracted Tools destination. | **CI-verified:** #801 exposed a missing import; #805 passed. | Device verification pending. |
| **091 — Visuals Destination Presentation Extraction** | Extracted Visuals destination. | **Implemented:** individual CI/device closeout not separately recorded. | Later Home/Visuals integration checks are recorded in #092–093. |
| **092 — Shared Screen Feedback Presentation Extraction** | Extracted shared loading/error feedback. | **Completed:** #811/#812 passed; user confirmed all destination feedback checks. | None recorded. |
| **093 — Home Destination Composition Extraction** | Extracted Home destination composition. | **Completed:** #815/#816 passed; user confirmed Home, Daily Note, dashboard, and destination checks. | None recorded. |
| **094 — Account Destination Composition Extraction** | Extracted Account destination composition. | **Completed:** component #819 passed; integration #820–822 exposed stale duplicate references; corrected #823 passed and user confirmed device test. | None recorded. |
| **095 — Screen Header Presentation Extraction** | Extracted screen header presentation. | **Device-verified:** user confirmed physical-device test. | CI verification was not confirmed. |
| **096 — Theme and System-Bar Presentation Extraction** | Extracted Light/Dark color definitions and system-bar behavior without changing values. | **User-confirmed CI/device:** user reported both extraction steps passed. | Exact run and artifact IDs were not supplied. |
| **097 — App Theme Composition Extraction** | Extracted app-level theme composition. | **Completed:** CI #845 passed; user confirmed device verification. | None recorded. |
| **098 — Root Screen Composable Extraction** | Moved CodexScreen out of MainActivity while preserving state ownership. | **CI-verified:** #852 passed. | Physical-device verification pending. |
| **099 — Agent Context Retrieval Efficiency** | Replaced blanket context loading with task-specific retrieval while keeping relevant source/test inspection mandatory. | **Implemented:** static review recorded; CI/read-back verification remained pending. | No device behavior changed. |

---

## 5. UI Revamp and current development milestones 100–117

### Milestone 100 — UI Revamp Batch 1: Design-System Foundation

**Date:** 2026-11-28  
**Status:** Completed as part of the Batch 1–7 integration recorded in Milestone 115.

**Objective:** Establish a shared visual foundation for the approved native HoYoLAB-inspired UI direction.

**Changes:**
- Replaced the former teal palette with Archival Gold for Dark (#D3BC8E) and Light (#8E6E35).
- Added coordinated Light/Dark surface, text, outline, and status roles.
- Kept individual screen redesigns in later batches.

**Verification:** The original branch entry recorded CI/device checks as pending. Milestone 115 later records Batches 1–7 as historical completed work. No specific Batch 1 run or device checklist is independently identified here.

**Boundary:** Design-system foundation only. Do not infer exact device acceptance from the later batch-level reconciliation.

### Milestone 101 — UI Revamp Batch 2: Home Destination

**Date:** 2026-11-28  
**Status:** Completed as part of the Batch 1–7 integration recorded in Milestone 115.

**Objective:** Rebuild the Home destination using the approved design system.

**Changes:** Home destination implementation was developed on ui-revamp/batch-2-home. The original milestone recorded CI/device verification as pending.

**Verification:** Milestone 115 later records Batches 1–7 as historical completed work. No specific Batch 2 CI run or device checklist is independently identified here.

### Milestone 102 — Home Profile Identity and Parametric Transformer

**Status:** Implemented and automated verification successful; physical-device verification was pending in the original record.

**Changes:**
- Added the requested Home profile identity and Parametric Transformer presentation.
- Main implementation commit: c062890bbc857ae789a29871fa96a4eba8d243b7.

**Verification:** GitHub Actions #875 succeeded.

**Remaining:** Device verification was pending in the original record. Do not claim item-by-item device acceptance from CI alone.

### Milestone 103 — UI Revamp Batch 3: Visuals Destination

**Status:** CI-verified; physical-device verification was pending in the original record.

**Objective:** Rebuild the Visuals destination under the approved design direction.

**Changes:** Visuals destination implementation and reference-alignment correction. A missing dp import caused CI #877 to fail; corrected implementation passed #878 on merge commit e74f2c1ff7360444415ef097dd4b3f50264e6888. Debug artifact ID: 15198589056.

**Remaining:** Physical-device verification was pending in the original record.

### Milestone 104 — UI Revamp Batch 3.1: Reference Fidelity Completion

**Status:** Merged and CI-verified; partially device-verified.

**Objective:** Correct Batch 3 reference-alignment gaps.

**Verification:**
- Initial grouping assertion failed in CI #880 and was corrected in PR #6.
- The user tested part of the batch and confirmed those portions were clear.
- Remaining Batch 3.1 checklist items were still open in the original record.

**Boundary:** Do not treat partial device testing as full Batch 3.1 acceptance.

### Milestone 105 — UI Revamp Batch 4: Expanded Battle Chronicle Coverage

**Status:** Implemented and merged in PRs #7 and #8; CI-verified; partially device-verified.

**Objective:** Add source-backed Stygian Onslaught summary data and expand Chronicle coverage.

**Changes:**
- Reused the existing Battle Chronicle stats payload; no duplicate network request was added.
- Added Stygian Onslaught summary mapping.
- Batch 4's later roadmap included the Visuals overview, nested destinations, Chronicle detail pages, World Exploration, and subsequent batches. Those later scopes are tracked in Milestones 106–110.

**Verification:**
- CI #883 and #884 passed for PRs #7 and #8.
- User confirmed Spiral Abyss, Imaginarium Theater, and Stygian Onslaught visibility and initial expanded state.
- Detailed content completeness and all navigation/data fields were not fully device-verified in that check.

### Milestone 106 — UI Revamp Batch 5: Visuals Navigation Foundation

**Status:** Completed; merged in PR #13.

**Objective:** Replace the long expanded Visuals composition with a compact overview and nested destinations; introduce the Lucide icon system.

**Changes:**
- Added tested Visuals navigation stack and nested routes for Character Roster/Details, World Exploration, Abyss periods, Theater, Stygian, and Account Analysis.
- Added Android system Back and visible detail-page back navigation.
- Preserved the four primary bottom-navigation destinations and centered AI action.
- No unsupported splash artwork was bundled.

**Verification:** PR #13 and CI #929 succeeded. User confirmed device testing. Earlier feature-branch commit: bec6f3b95326251d04bc90b7e093f0c3439f729e.

### Milestone 107 — UI Revamp Batch 5: Android 17 API 37.1 Modernization

**Status:** Completed as part of PR #13 integration.

**Objective:** Modernize the Android platform baseline without changing targetSdk behavior.

**Changes:**
- Aligned AGP 9.3.1, Gradle 9.7.0, Kotlin 2.4.21, and KSP 2.3.12.
- Raised compileSdk to API 37.1 while keeping targetSdk 36 and minSdk 26.
- Aligned Java/Kotlin JVM target to 11.
- Deferred Android 17 target-behavior opt-in pending behavior review.

**Verification history:**
- #915 failed in Room migration instrumentation due to AbstractMethodError.
- #918/#920 failed on obsolete SDK/emulator package IDs.
- #926 installed the corrected SDK but failed unit-test compilation due to JVM target mismatch.
- The corrected integrated Batch 5 passed CI #929 and user device testing.

### Milestone 108 — UI Revamp Batch 6: Chronicle Detail Data and Presentation

**Status:** Completed; CI-verified, merged in PR #14, and physical-device tested.

**Objective:** Replace summary-only Abyss and Theater pages with source-backed detail views. Keep Stygian Onslaught limited to validated summary data.

**Changes:**
- Added supported floor/chamber, lineup, round, and performance detail presentation.
- Preserved source data and its limits.
- Did not invent unsupported Stygian detail fields.

**Verification:** CI #943 and integrated CI #968 passed. User confirmed Batch 6 was tested successfully.

### Milestone 109 — UI Revamp Batch 6: Consistent Expanded Endgame Cards

**Status:** Completed; merged in PR #14 and physical-device tested.

**Changes:**
- Made Abyss, Theater, and Stygian cards consistently expanded.
- Preserved the Abyss cycle selector and record content.
- Removed collapse controls where the agreed presentation required persistent content.

**Verification:** CI #968 passed. User confirmed the cards remain expanded and the Abyss cycle selector works.

### Milestone 110 — UI Revamp Batch 7: World Exploration Hierarchy

**Status:** Completed; merged in PR #15, CI-verified, and physical-device tested.

**Objective:** Present World Exploration through a source-backed region hierarchy.

**Locked behavior and corrections:**
- Use source-backed regional emblems and fallbacks only.
- Group Ancient Sacred Mountain under Natlan while preserving its independent exploration value.
- Use official emblem candidates for Natlan and Nod-Krai when available.
- Use the Temple of Space offering icon as the final fallback where the region fields are empty.
- Preserve Enkanomiya and Fontaine hierarchy corrections.
- Do not synthesize asset URLs or invent regional artwork.

**Verification:** Final source CI #1020 passed. PR #15 was merged. User confirmed device testing.

### Milestone 111 — UI Revamp Roadmap: Multi-Channel Data Fetching Inserted as Batch 8

**Status:** Roadmap decision recorded; later implemented in Milestones 112–113.

**Decision:**
- Separate portable account JSON, private app-specific/HoYoLAB data, and visual assets.
- Give each channel independent retrieval, validation, freshness, failure, and cache behavior.
- Preserve partial success and cached data.
- Keep portable JSON export user-controlled.
- Future UI batches require explicit agreement.

### Milestone 112 — UI Revamp Batch 8: Multi-Channel Data Fetching

**Status:** Implemented; later completed and merged in PR #16.

**Changes:**
- Added independent private Daily Note/profile retrieval and state.
- Added app-private Room storage for those channels, with migration 2→3.
- Kept cookies in HoYoLabCredentialStore, not the private-data table.
- Restored cached private data before refresh and retained stale values when one channel failed.
- Added portable JSON preview and copy while keeping file save explicit.
- Preserved the existing Coil asset-loading path as a separate channel.

**Implementation commits:**
- 862ba41fb857e11034c8786f970f7a388123b738
- 6ba8ae988fcc516fa53f9cfde4636c71575da05f
- 3b103e441747e336127ea815e987028ea6511dc4
- 0240162a6b2386ed1dd4296f667deb12164d9a23
- 0f8724831724a032ab6ecb5366adf3690b52e21c

**Verification:** #1043–1045 passed. #1046 was pending in the initial record. Final CI evidence is recorded in Milestone 113.

### Milestone 113 — Batch 8 Implementation Review and CI Build Ready

**Status:** Implementation CI-verified and merged in PR #16. Physical-device acceptance was not confirmed in the milestone record.

**Locked architecture:**
- Portable account retrieval/snapshot/export, private Daily Note/profile retrieval, and Coil asset loading have distinct owners.
- No additional umbrella coordinator is required.
- Battle Chronicle remains in portable account export; do not duplicate it in private cache without a concrete consumer.

**Verification:**
- PR #16 head: cfcef7066525568f473e20cbc3aac287fa097005.
- CI #1050 passed unit tests, Android Room instrumentation, Debug APK assembly, schema verification, signature verification, and artifact upload.
- Room schema v3 is committed at app/schemas/com.irminsul.codex.data.local.IrminsulDatabase/3.json.
- The committed schema snapshot was reconstructed from the CI artifact and validated. Do not claim the exact committed bytes were copied directly from the artifact.
- The APK artifact was irminsul-codex-debug-v1.0.0-dev.1050-vc1052, ID 15252538431.

**Device:** No physical-device result was claimed in the milestone record.

### Milestone 114 — UI Revamp Batch 10: HoYoLAB Battle Chronicle and Enhancement Calculator Fidelity

**Date:** 2026-11-29  
**Status:** Approved and planned; implementation has not started.

**Objective:** Implement close native Compose reconstructions of the Battle Chronicle and Enhancement Calculator using verified HTML captures, aggregate CSS, and semantic token analysis.

**Reference baseline:**
- Extraction audit commit: 3a28d714dd9f5d44431832c52663526ca67e71cf.
- Five calculator captures: calc-home.html, calc-char-select.html, calc-char-matts.html, calc-weap-select.html, weap-calc-matts.html.
- Seven Chronicle captures: battle-chro.html, char-roster.html, char-view.html, explo.html, abyss.html, theater.html, stygian.html.
- Valid aggregate stylesheets: calc-all.css, batt-chronicle-all.css, and shared m_55ae43ba.css.
- Calculator class-token coverage: 285/318 (89.6%). Chronicle: 783/821 (95.4%). These are coverage measures, not proof of runtime selector activation.
- Thirty-three original hashed CSS chunks are absent individually. Their absence does not prove their rules are missing from the aggregate stylesheets.
- The captures resolve 1 gpx to 1.048 CSS px. The approved native adaptation remains 1 gpx = 1.dp for layout and 1.sp for typography.
- No browser computed-style snapshots exist. Unverified selector/cascade behavior must remain labeled.

**Approved tracks:**

A. **Battle Chronicle:** account overview, character roster/detail, World Exploration, Abyss, Theater, and Stygian Onslaught.

B. **Enhancement Calculator:** calculator home, character/weapon selection, and character/weapon material details.

**Locked constraints:**
- Native Kotlin/Jetpack Compose. No runtime HoYoLAB WebView, CSS, JavaScript, remote component dependency, or copied source code.
- Keep Battle Chronicle and Calculator as distinct compositions under one shared HoYoLAB visual language.
- Preserve Batch 8 data ownership and Batch 9 catalogue, filter, release-order, rarity, icon, navigation, and calculation safeguards.
- Preserve icon-only filters, newest-first catalogue order, compact Required/Owned/Needed rows, concealed wheel pickers, and full-screen nested navigation.
- Do not invent missing data, styles, responsive behavior, assets, or computed values.
- No unrelated data retrieval, persistence, Room schema, backend, asset-pipeline, or architecture changes.

**Acceptance:**
- Inspect current source and tests before each screen change.
- Compare representative screens in Light/Dark themes and narrow layouts.
- Test scrolling, selection, expansion, pickers, long lists, and missing/stale/error states.
- Run focused tests and full CI.
- Record APK evidence separately.
- Physical-device acceptance is required.

**Next action:** Map current Chronicle and Calculator composables, state ownership, navigation, and reference correspondence. Begin the Battle Chronicle presentation track without changing data ownership or retrieval.

### Milestone 115 — Development Records Reconciled into Progress Milestones

**Date:** 2026-11-29  
**Status:** Consolidation recorded; historical reference correction included in this rewrite.

**Record authority:**
- PROGRESS_MILESTONES.md is the canonical development and verification history.
- Detailed audit findings remain in the full-scope engineering audit and dedicated plan documents.
- Batch 10 scope is recorded in Milestone 114.
- Do not reopen completed Batches 8–9 without a new regression or explicit decision.

**Codebase optimization audit reconciliation:**
- Cleared: credential protection and Room migration integrity; export save-result integrity; CPU-bound processing; Chronicle rendering follow-up; lazy roster; completed presentation extractions; lifecycle-aware collection.
- Release unit-test gate passed CI checks, but the tagged-release publication path was not exercised.
- Outstanding verification at reconciliation: root-screen extraction device check; independent Batch 7 device evidence; AUD-010 agent-context retrieval CI/read-back verification.
- No measured performance gain is claimed without profiling.
- Safe cancellation UX for an active JSON save remains a follow-up. It does not reopen the false-success correction.
- Do not resume audit implementation automatically.

**Batch 9 retest decisions preserved:**
- Icon-based selection grids.
- No search or keyboard-triggering numeric inputs.
- Concealed wheel pickers.
- Compact material rows with aligned Required/Owned/Needed quantities.
- Unknown inventory remains distinct from zero.
- Dedicated full-screen calculator navigation.
- Newest-first catalogues, correct item icon/rarity metadata, and visible Cryo fallback.
- PR #18 and CI #1308 passed; user confirmed device testing all clear. Merge commit: 3767c0cec575d6b9fb9fd66c2b579a0a0edcd2d4. Main CI #1309 passed.
- Do not reintroduce rejected controls without a new regression and approval.

**Roadmap reconciliation:**
- Batches 1–7 are historical completed work; Batch 7 was merged through PR #15 and device-tested.
- Batch 8 was merged in PR #16. Portable account data, private Daily Note/profile data, and visual assets retain separate owners.
- Batch 9 was merged in PR #18 and device-accepted.
- Batch 10 is the next approved UI task; see Milestone 114.

**Historical reference correction:**
The original Milestone 115 stated that current-state information was preserved in Milestones 117–118. That reference was incorrect for the branch state inspected on 2026-11-29: no Milestone 117 or 118 entries existed. The docs directory still contains the full-scope engineering audit and the HoYoLAB UI reference evidence. The separate roadmap/retest documents named in the reconciliation are not present in the current docs directory listing. Do not claim those files were deleted by this milestone without checking Git history.

**Next action at the time:** Begin Batch 10 with a current-main source map. Keep audit follow-ups inactive unless explicitly authorized.

### Milestone 116 — Agent Reliability and Enforcement Initiative

**Date:** 2026-11-29  
**Status:** In progress

**Objective:** Close the verified gap between written engineering rules and executable enforcement while preserving the existing single-module Kotlin/Compose architecture.

**Authorization and scope:**
- The implementation plan was approved on 2026-11-29. The user later explicitly authorized implementation to resume.
- This initiative remains separate from UI Revamp Batch 10 and the completed AUD-001–011 remediation queue.
- No branch-protection, ruleset, or other repository-setting change is authorized.
- Detailed scope and execution order: [docs/AGENT_RELIABILITY_ENFORCEMENT_PLAN.md](AGENT_RELIABILITY_ENFORCEMENT_PLAN.md).

**Branch and PR:**
- Base: `main` at `611611cc159370228980783057e8511f477e8eb9`.
- Branch: `engineering/agent-reliability`.
- PR [#19](https://github.com/berao609/Irminsul-codex/pull/19) remains open and unmerged.
- Latest CI-verified implementation head: `7c94564be043e30af1b5c64e61e92da92f5be44a`.

**Completed implementation slices:**
- Phase 1 CI/build foundation: official Gradle 9.7.0 Wrapper, immutable Action SHAs, Lint gate, corrected Room test selection, scoped signing secrets, and checkout credential isolation. Initial correction: #1349 failed on Wrapper URL escaping; #1350 passed.
- Credential hardening and domain port: commits `981f07be247bad3bb9378af985248640cb08cc2a` and `a320726277117b5a1604e7718e34a5d1117c6598`.
- Account-session isolation: commits `9ca90c3c21e9bfc82e7617aeef6effa4e17d1e85`, `f681d6e819259c639e1b20806e0ca7b18b41b0b8`, and `cb09ded6889ec6ee35bfb93f27a31c0b01b7cf67`. UID switches and sign-out cancel obsolete jobs; late results are generation-guarded.
- Daily Note/profile orchestration migration: recorded in Milestone 118.
- Remaining CodexScreen responsibilities: recorded in Milestone 119. UID discovery and UID persistence now use repository/ViewModel/data boundaries; SAF stream access is in ContentResolverAccountDocumentStore; the screen only selects and passes the destination URI.
- Active Enhancement Calculator inventory persistence now uses MaterialInventoryStore; bundled-catalogue loading remains open.

**Latest verification:**
- **Push CI #1487:** [run 46333373059](https://github.com/berao609/Irminsul-codex/actions/runs/46333373059) passed on 7c94564be043e30af1b5c64e61e92da92f5be44a.
- **PR CI #1488:** [run 46333379791](https://github.com/berao609/Irminsul-codex/actions/runs/46333379791) passed on the same SHA.
- Both passed Android Lint, JVM unit tests, Debug APK build, Room schema verification, signature verification, and artifact uploads. PR CI also passed Android 17 Room instrumentation; push CI correctly skipped it by path filter.
- Push Debug APK artifact: irminsul-codex-debug-v1.0.0-dev.1487-vc1489, ID 15339460735.
- PR Debug APK artifact: irminsul-codex-debug-v1.0.0-dev.1488-vc1490, ID 15339850135.
- PR Room schema artifact: irminsul-room-schema-v3-run-1488, ID 15339850122.
- CodeQL Advanced #22: [run 46333379853](https://github.com/berao609/Irminsul-codex/actions/runs/46333379853) failed configuration because GitHub's automatic Java/Kotlin build invoked :app:validateSigningRelease without Release signing configuration. This is separate from the repository Build Debug APK workflow; the build/test workflow passed.
- CI evidence only. No physical-device test or user installation is claimed.

**Remaining Phase 2 work:**
- Move Enhancement Calculator bundled-catalogue loading and remaining active orchestration behind existing data/ViewModel boundaries. Inventory preference persistence is now behind MaterialInventoryStore.
- Move Weapon Passive Lookup network access out of presentation.
- Verify adjacent candidate call sites and remove only proven dead code.
- Add and prove executable architecture-boundary guards after production violations are removed.

**Next action:** Map the active Enhancement Calculator catalogue-loading and state flow, then move catalogue loading behind the existing data/ViewModel boundary with focused tests. Do not repeat the completed CodexScreen, credential, session-isolation, or private-data work.
### Milestone 117 — Progress Milestones and SPECS Documentation Optimization

**Date:** 2026-11-29  
**Status:** Documentation-only change.

**Objective:** Rewrite PROGRESS_MILESTONES.md and SPECS.md to improve scanability, consistency, retrieval, and evidence accuracy without changing product direction or application behavior.

**Scope:**
- Apply the approved hybrid ASD-STE100 writing style.
- Use compact historical records and detailed active/paused records.
- Standardize milestone status and separate implementation, CI, test, artifact, and device evidence.
- Remove repeated explanations and stale next actions while preserving decisions, failures, limitations, approvals, and exact evidence.
- Correct the Milestone 115 reference to nonexistent Milestones 117–118.
- Reorganize SPECS subsections M49–M56 into correct order and keep them inside the architecture-contract section.
- Distinguish agreed direction, proposed design, historical baseline, candidate data, implemented capability, and verified behavior.
- Keep AGENTS.md as the current engineering contract and avoid duplicating its detailed rules.

**Files:** docs/PROGRESS_MILESTONES.md; docs/SPECS.md.

**Verification baseline before this rewrite:**
- Branch: engineering/agent-reliability.
- Baseline commit: 6c7d02a77a518b963cf702bf56b9b60dc8f994a2.
- Original PROGRESS_MILESTONES.md blob: 4befc57f1cc22d16d39eaa9a4be6273732ed9fb7.
- Original SPECS.md blob: 3a704ce6c7b26356e670f9b3803797790559980c.
- CI #1352 passed Android Lint, JVM unit tests, Debug APK build, Room schema verification, APK signature verification, and artifact uploads. Room instrumentation tests were skipped.
- This milestone changes documentation only. Do not claim a physical-device test.

**Boundary:** No Kotlin source, build workflow, Gradle configuration, Room schema, product behavior, external source permission, or Agent Reliability implementation was changed.

---

### Milestone 118 — Daily Note/Profile Orchestration Migration

**Date:** 2026-11-30  
**Status:** CI-verified

**Objective:** Move Daily Note and HoYoLAB profile cache restoration, refresh coordination, channel state, and cancellation ownership out of `CodexScreen` and into `AccountViewModel`.

**Changes:**
- Injected `HoYoLabPrivateDataCoordinator` through the existing lightweight ViewModel factory/composition.
- `AccountViewModel` now owns independent Daily Note/profile states, cache restoration, concurrent refresh, cancellation, and session-generation guards.
- `CodexScreen` now observes channel state and emits refresh actions; it no longer constructs the Room coordinator or owns the channel states.
- Added provider-independent domain models for Daily Note, profile, and cached channel data. The coordinator maps API responses at the data boundary; Room and Home presentation use domain models.
- Preserve last-known-good channel values on refresh failure. Reject mismatched profile UIDs before persistence and reject mismatched cached profile identities before display.
- Added ViewModel regression coverage for independent partial results, stale cache retention, and late results after account switching. Updated Room instrumentation fixtures to use domain models.

**Verification:**
- Commit: `9afee6b989467065cf7b7fb021bc8e0250078260`.
- Push CI #1431: [run 46329492845](https://github.com/berao609/Irminsul-codex/actions/runs/46329492845) passed.
- PR CI #1431: [run 46329498064](https://github.com/berao609/Irminsul-codex/actions/runs/46329498064) passed.
- Android Lint, JVM unit tests, Android 17 Room instrumentation, Debug APK packaging, schema verification, signature verification, and artifact uploads passed.
- Device: not tested. CI does not establish physical-device acceptance.

**Remaining:**
- No changes to SAF export orchestration in this milestone.
- Other `CodexScreen` responsibilities and the remaining Phase 2 architecture violations remain open under Milestone 116.
- PR #19 remains open and unmerged.

---


### Milestone 119 — Remove Remaining CodexScreen Infrastructure Responsibilities

**Date:** 2026-11-30  
**Status:** CI-verified

**Objective:** Remove account UID persistence, HoYoLAB UID discovery, direct client/server helpers, material inventory preference access, and SAF stream writing from CodexScreen.

**Changes:**
- Added AccountSettingsStore and SharedPreferencesAccountSettingsStore; AccountViewModel now loads, saves, and clears the selected Genshin UID.
- Added AccountRepository.detectGenshinUid; HoYoLabAccountRepository delegates to the existing HoYoLAB identity lookup. The screen no longer calls HoYoLabClient.
- Moved UID-to-server mapping into the pure GenshinServer domain helper.
- Added AccountDocumentStore and ContentResolverAccountDocumentStore. AccountViewModel delegates document writes on its IO dispatcher; CodexScreen only handles the SAF picker and passes the selected URI.
- Added MaterialInventoryStore and SharedPreferencesMaterialInventoryStore; active Enhancement Calculator inventory reads/writes no longer receive SharedPreferences from CodexScreen.
- Added ViewModel regression coverage for UID persistence and document-store delegation. Existing JsonDocumentWriterTest continues to cover UTF-8 bytes, null/open/write/close failures.

**Verification:**
- Final implementation head: 7c94564be043e30af1b5c64e61e92da92f5be44a.
- Push CI #1487: [run 46333373059](https://github.com/berao609/Irminsul-codex/actions/runs/46333373059) passed.
- PR CI #1488: [run 46333379791](https://github.com/berao609/Irminsul-codex/actions/runs/46333379791) passed on the same SHA.
- Android Lint and JVM unit tests passed in both runs. PR CI also passed Android 17 Room instrumentation. Both passed Debug APK packaging, schema verification, APK signature verification, and artifact uploads.
- CodeQL Advanced #22: [run 46333379853](https://github.com/berao609/Irminsul-codex/actions/runs/46333379853) failed because GitHub's automatic Java/Kotlin build attempted :app:validateSigningRelease without Release signing configuration. This is a separate CodeQL autobuild configuration failure, not a Build Debug APK or source-test failure.
- Device: not tested. CI does not establish physical-device acceptance.

**Remaining:**
- Enhancement Calculator bundled-catalogue loading and remaining state orchestration are still active Phase 2 work.
- Weapon Passive Lookup network access and architecture guards remain open.
- PR #19 remains open and unmerged.

---
## 6. Future milestone documentation standard

Apply this standard to every new meaningful milestone.

### 6.1 Required structure

Use the smallest structure that preserves the evidence:

    ## Milestone NNN — Title

    **Date:** YYYY-MM-DD
    **Status:** Planned / In progress / Implemented / CI-verified /
    Device-verified / Completed / Paused / Blocked / Superseded

    ### Objective
    One or two sentences.

    ### Changes
    - Important implementation and behavior changes.
    - Architectural decisions or locked constraints.
    - Link to a dedicated plan when detailed scope lives elsewhere.

    ### Verification
    - Commit: exact SHA.
    - CI: run number, result, and link.
    - Tests: relevant pass/fail/skipped state.
    - Device: user-confirmed result or explicit pending/not-required state.

    ### Remaining
    - Only unfinished work, limitations, or unresolved risks.

Omit empty sections. Do not add boilerplate sections that contain no useful information.

### 6.2 Status rules

- **Planned:** no implementation has started.
- **In progress:** implementation or required acceptance remains open.
- **Implemented:** source changes are committed; one or more applicable verification gates remain open or unrecorded.
- **CI-verified:** applicable automated CI checks passed. This does not imply device verification.
- **Device-verified:** the user confirmed the relevant runtime behavior. This does not imply CI passed.
- **Completed:** all acceptance gates defined for the milestone are satisfied.
- **Paused:** work is explicitly stopped pending user authorization.
- **Blocked:** a verified dependency or decision prevents progress.
- **Superseded:** a later approach replaced this milestone's implementation. Preserve the original failure and replacement reference.

Always record CI and device evidence separately. Never use a combined label that hides an unverified gate.

### 6.3 Evidence and scope rules

- Record exact implementation/final commit SHAs when relevant.
- Record CI run numbers/URLs and whether each run passed, failed, or was skipped.
- Preserve meaningful intermediate failures and explain the correction.
- Record artifact name/ID/checksum when later installation or integrity verification depends on it.
- State device verification only when the user confirms it.
- State when device verification is not required for a domain-only change.
- Link detailed plans, source references, and audits instead of copying them.
- Distinguish production-approved data from candidate or experimental data.
- Distinguish user decisions from assistant proposals.
- Preserve unresolved limitations until evidence closes them.

### 6.4 Consolidation rules

- Do not create separate milestones for minor corrections within the same scope unless the correction is independently meaningful.
- Do not merge milestones merely because they touch the same feature or use similar implementation patterns.
- Keep a corrective milestone when it records a materially different approach, a user-reported regression, or a separate acceptance decision.
- When consolidating duplicate records, preserve the original milestone IDs as references or explain the consolidation. Do not silently renumber history.
- Keep detailed implementation plans in dedicated documents. Milestones record progress and verification, not the entire plan.

### 6.5 Ownership

- Milestone history and status: PROGRESS_MILESTONES.md.
- Product and architecture decisions: SPECS.md.
- Repository engineering rules: AGENTS.md.
- Detailed initiative plans: dedicated plan documents.
- UI requirements and reference evidence: UI design/reference documents.
- Source diffs and full implementation history: Git.
- Workflow logs and artifacts: GitHub Actions.

Update the authoritative document when a decision or implementation changes. Do not create competing status authorities.

---

## 7. Resume instruction

Before continuing development:
1. Fetch the latest repository state and verify the branch and head commit.
2. Re-read AGENTS.md and the task-relevant sections of SPECS.md and this file.
3. Inspect the current source, tests, plans, and recent changes relevant to the task.
4. Verify the latest applicable CI runs and artifact evidence.
5. Identify the actual unfinished work.
6. Continue from the next unfinished action without repeating completed work.
7. Preserve architecture, user decisions, source permissions, and explicit pauses.
8. Report only progress supported by source, test, CI, or user-confirmed device evidence.

### Milestone 120 — Complete Phase 2 Architecture Refactors and Executable Guards

**Date:** 2026-11-30  
**Status:** CI-verified

**Objective:** Complete the approved Phase 2 architecture cleanup, remove the remaining confirmed presentation infrastructure responsibilities, and add executable source-level boundary enforcement.

**Changes:**
- Enhancement Calculator catalogue loading, calculation orchestration, and inventory access now use the existing ViewModel/data boundaries.
- Weapon passive network retrieval is behind `GenshinDbWeaponPassiveRepository` and `WeaponPassiveViewModel`; presentation observes state.
- Theme preference persistence is behind `ThemeSettingsViewModel` and `ThemeSettingsStore`.
- Removed obsolete, unreferenced manual calculator Composables after verifying they had no active call sites.
- Added `app/src/test/java/com/irminsul/codex/architecture/ArchitectureBoundaryTest.kt` to guard domain, data, and presentation dependency rules. A prohibited-dependency fixture confirms the matcher detects SharedPreferences and raw-network violations.
- Preserved the single-module Kotlin/Compose architecture and lightweight composition. No DI framework, permanent allowlist, or new module was introduced.

**Verification:**
- Final implementation head: `05b473b54f5aabfb619d807e322f170d69eef947`.
- Build Debug APK #1527: [run 46344056159](https://github.com/berao609/Irminsul-codex/actions/runs/46344056159) passed.
- CodeQL Advanced #56: [run 46344056156](https://github.com/berao609/Irminsul-codex/actions/runs/46344056156) passed, including Java/Kotlin analysis.
- Earlier Phase 2 implementation slices passed their corresponding Build Debug APK and CodeQL checks; PR #19 retains the complete commit and run history.
- No physical-device test or user installation is claimed.

**Remaining:**
- Phase 3 feature-to-verification mapping and deterministic Compose UI tests are in progress under `docs/AGENT_RELIABILITY_ENFORCEMENT_PLAN.md`.
- PR #19 remains open and unmerged.


### Milestone 121 — Phase 3 Navigation, Sign-In, and Home Compose Tests

**Date:** 2026-11-30  
**Status:** CI-verified

**Objective:** Establish deterministic Compose UI instrumentation coverage for primary navigation, initial sign-in, Home account overview, and Daily Note states.

**Changes:**
- Added `CodexBottomNavigationBarTest`, `InitialSignInSectionTest`, `HomeAccountOverviewSectionTest`, and `HomeDailyNoteSectionTest` under `app/src/androidTest/java/com/irminsul/codex/presentation/`.
- Covered navigation selection and AI callback; sign-in readiness/loading/credential errors; disconnected and saved account overview; Daily Note loading, unavailable/retry, available/refresh, stale cache, and disabled refresh while loading.
- Corrected the Daily Note loading-state assertion to expect the production label `Refreshing…` rather than `Refresh`. The production UI behavior was correct; the test expectation was wrong.
- Tests use controlled component state and callbacks. They do not use real HoYoLAB credentials, private account data, or live network calls.

**Verification:**
- Final commit: `8c2d17deed3fa563e5d58477b14a4610df324cfa`.
- Build Debug APK #1539: [run 46354556705](https://github.com/berao609/Irminsul-codex/actions/runs/46354556705) — passed Android Lint, JVM tests, Android 17 Room/Compose instrumentation, Debug APK packaging, Room schema verification, signature verification, and artifact upload.
- CodeQL Advanced #68: [run 46354556747](https://github.com/berao609/Irminsul-codex/actions/runs/46354556747) — passed Actions and Java/Kotlin analysis.
- PR [#19](https://github.com/berao609/Irminsul-codex/pull/19) remains open and unmerged.
- Physical-device verification: not reported; CI emulator coverage is not device acceptance.

**Remaining:**
- Continue Phase 3 with character showcase roster selection and detail states, followed by weapon passive states, calculator transitions, game modes, export, and theme rendering.
