# Irminsul Codex Progress Milestones

**Purpose:** Record meaningful development outcomes and their verification. This is the only current progress authority.

**Document ownership**
- `AGENTS.md`: repository rules and engineering workflow.
- `docs/SPECS.md`: product direction, architecture, and domain contracts.
- `docs/Irminsul Codex UI Design Instructions.md`: UI design and batch acceptance.
- GitHub: source diffs, commits, PRs, CI logs, and artifacts.
- Dedicated plans and audits: detailed evidence for their own initiatives. They do not override this progress record.

A plan is not implementation. A source change is not a passing test. CI is not physical-device acceptance.

## Current state

| Area | Verified state |
|---|---|
| Main | `07dba47873a16dc8310ede466c4d4df111a2bde6` (Build Debug APK #1626 passed; CodeQL status on this exact head not established at the time of this record). |
| Agent Reliability PR #19 | Merged. Build #1609 and CodeQL #138 passed on the reconciled PR head. |
| Agent Reliability Phase 2 | Completed and merged. |
| Agent Reliability Phase 3 | Incomplete. Character Showcase roster selection/detail Compose coverage is the next target. See Milestone 121 and the unchanged initiative plan. |
| UI modernization | Whole-app HoYoLAB Experience Modernization approved; documentation alignment is in progress and implementation has not started. |
| Former Batch 10 branch | Superseded as an implementation baseline. Use `main` after this documentation commit for the new initiative. |
| Physical-device acceptance | Record only when the user confirms the specific test. CI/emulator results are separate. |

## Status and evidence rules

Use the smallest status that accurately describes the result:

- **Planned:** approved scope; implementation not started.
- **In progress:** work or acceptance remains open.
- **Implemented:** source is committed; verification is incomplete.
- **CI-verified:** applicable automated checks passed.
- **Device-verified:** the user confirmed the relevant physical-device test.
- **Completed:** all defined acceptance gates are satisfied.
- **Paused / Blocked / Superseded:** state the reason and what may resume it.

For active work, record the relevant commit, PR, CI run, test groups, artifact, device result, and remaining action. Keep historical records compact. Preserve important failures and corrections when they explain a root cause or regression. Do not list every failed intermediate run when a concise failure sequence is enough.

## Consolidated development history

The ranges in the first column preserve the original milestone identifiers. Each row is one consolidated milestone record. Small steps that contributed to one outcome are grouped; independently meaningful features and decisions remain separate.

| Source milestone(s) | Outcome | Verification and important qualification |
|---|---|---|
| **001 — Daily Note data reliability** | Added strict parsing and preserved missing, null, malformed, zero, and false as distinct states. | CI #56 passed; commit `d692a8c3f69cb445ed770abfdaa7402a66cccdd3`. User reported the app worked. Device testing did not cover every parser edge case. |
| **002 — HoYoLAB HTTP response handling** | Unified GET/POST response handling; exposed HTTP, empty-body, malformed-JSON, and API failures. | CI #59 passed; commit `a9687fa0054730d8275faf38722c366d7ea7564f`. |
| **003 — Partial account export resilience** | Isolated section and character-detail batch failures; added overall and per-section status. | CI #63 passed; commit `ab45853b9660494e3a399d6121a87311632f6009`. |
| **004 — Export fidelity and versioning** | Preserved supplied nested fields, nulls, arrays, URLs, and stat metadata; introduced export format v1. | CI #73 passed; commit `19c229aa964cf4a6384696066a8172fc88c0771a`. Physical inspection confirmed a valid selected-section export, not a complete raw API archive. |
| **005 — Debug build versioning** | Added unique CI Debug version overrides while keeping official Release versioning independent. | Commits `6349a79daa009952cdbd46271d100125a6b11d2d`, `9c1f5a172ba656ed87f6ab0da36703e33d77c88`. User confirmed in-place Debug update. Debug and Release signing keys differ. |
| **006 — Export retrieval reliability and provenance** | Added response/container validation, required-section rules, cancellation propagation, per-section provenance, and raw character source preservation. | CI #94 passed on `ddf230bbd6d1a686237c25479c962dfa98e69e2a`. Device export inspected; historical freshness across exports was not established. |
| **007–014 — Unified account model and typed character data** | Added account/snapshot/section models, profile and endgame mapping, raw account-card/character sources, typed character/equipment models, equipment integrity, build validation, stat reconciliation, and FightProp classification. | CI #99 (`83cdb9ae3c457890a31533f9e8f92b95a98b6ca7`), #104 (`c7866f9f5556074b9a85c9a1420f7ba0aa0c6cc6`), and #109 (`d05af627821d3e4e0e69456bf8d787cd6fcf8a2b`) passed. Validation commits: M011 `d7529dd889ecb99dc209801a7c421ef52e5bcbf9`; M012 `d999eeb4591cff36344051b67c67dd329882102b`; stat-rounding correction `5c1017b6439633b32a6ce66e99491dfe333077d2`; classification correction `0fe078c645dc689203245e245b86edf6cede7dd8`. Unknown source fields remain explicit; no UI or Room integration was implied. |
| **015–017 — Snapshot completeness and freshness** | Added payload/metadata consistency, FRESH/STALE/UNKNOWN/INVALID_TIMESTAMP assessment, and last-successful-payload provenance. | CI #128, #131, documentation #132, and #134–135 passed. Implementation commit `e5b4be8c9007cc5e8ee6aeb26ae6110dcee283be`. |
| **018–020 — Repository, ViewModel, and Room foundation** | Added account repository boundaries, AccountViewModel export state, exact raw JSON document save, and transactional Room snapshot persistence with schema/migration coverage. | CI #138 and #140 passed; Room unit/instrumentation, Debug CI, and physical-device verification were confirmed on 2026-11-25. |
| **021–024 — Character assessment foundation** | Added availability-aware build findings, account summaries, explainable stat findings, and unified assessment with completeness evidence. | CI #155 passed on `495488f7f4438615205a02a090c4d9da2083c79b`; #165–175 passed after constructor/test corrections. Domain foundation only. |
| **025–030 — Recommendations and account confidence** | Added evidence-backed recommendations, goal-aware ordering, roster/equipment gap analysis, unified overview, and data-confidence reporting. | CI #181–209 passed. Intermediate failures #207–208 were corrected. Missing data is not treated as a confirmed defect. |
| **031–033 — Intelligence pipeline and stat tolerance** | Connected deterministic assessment/recommendations into an application pipeline and adjusted stat mismatch tolerance for source rounding. | CI #216 passed on `885481a1d5a0938cfe7778fa02f5973b9cfd310e`; #219–221 and #233–234 passed. |
| **034–036 — Primary navigation and appearance** | Added Home/Visuals/AI/Info navigation, consolidated analysis into Visuals, and introduced edge-to-edge Light/Dark appearance. | CI #236–245 passed after correction. Device verification was not recorded for every screen at that stage. |
| **037–040 — Analysis UX and Character Showcase foundation** | Removed duplicate Analyze action, exposed full recommendations, added player-friendly cards, and introduced roster/profile/weapon views. | CI #249 and #264/#266 passed; user confirmed device tests for #037, #039, and #040. M038's original record did not establish full CI/device verification. |
| **041–042 — Analysis semantics and artifact state** | Removed misleading analysis modes that only reordered the same findings; treated unequipped artifacts as a valid state. | CI and physical-device checks passed; user confirmed both changes. |
| **043–050 — Account-relative investment and game-knowledge contracts** | Defined account-first investment requirements, source validation, versioned knowledge and shortlist contracts, account-input evidence boundaries, character capability claims, and roster coverage states. | Documentation and domain CI passed. No automated external ingestion, combat synergy score, investment ranking, or AI workflow was authorized by these milestones. KQM/Prydwen remain link-only under the reviewed permissions. |
| **051–052 — Upgrade-cost governance and deterministic aggregation** | Defined versioned source-attributed cost records, trusted-use gates, exact contiguous-segment aggregation, checked arithmetic, and explicit inventory semantics. | CI and documentation checks passed. No source was approved for automated bulk ingestion or bundled production cost redistribution. |
| **053–056 — Planner, navigation, lineup, and local restoration** | Added manual Materials Planner UI, streamlined Home/Visuals/Account navigation with AI entry shell, four-character lineup sandbox, and startup restoration of UID-matched Room analysis. | CI #376 (Debug artifact produced), #384, and #402 passed; user confirmed device tests for navigation and lineup. M056 startup restoration was CI-verified and user-confirmed. Planner quantities were manual/unverified; lineup is not a combat simulator. |
| **057–060 — Persistence, calculator, credentials, and export integrity** | Added chunked snapshot persistence/migration, candidate progression calculator foundation, AES-GCM credential protection with Room migration tests, and truthful JSON save-result handling. | M057 schema CI #432 failed; correction commit `50c5f981b14e9940599a80f5f981c7aee188762a` was recorded, but final verification was not established there. M058 #435/#436 failed compilation from duplicate calculator types; #468 failed a fixture expectation; correction `f404f723772f42081ec8c947d146e3dfb7ce2aa4` and parser checks #469/#470 passed. Candidate data only. M059 CI #521/#522 and user device checks passed. M060 #526–530 included intermediate failures; final CI #530 passed and user confirmed save-result UX. |
| **061 — CPU-bound account processing** | Moved export mapping, analysis, and Room JSON chunk work to an injected CPU dispatcher. | CI #541/#542 passed. Device verification was pending. |
| **062–063 — Chronicle renderer correction** | Replaced generic recursive payload rendering with allowlisted account/mode summaries and named region cards. | Initial renderer approach was rejected by the user; #550 failed compilation. Corrective source work was recorded, but fresh CI/device verification was not established in the original entry. No performance gain is claimed. |
| **064 — Release unit-test gate** | Added JVM tests before Release signing and publication. | Release workflow checks passed. Tagged release publication was not run. |
| **065 — Lazy Character Showcase roster** | Replaced eager roster rendering with LazyVerticalGrid, stable keys, bounded viewport, and memoized filtering/sorting. | CI #557 and user device test passed. No benchmark was recorded. Later direction removed rarity and user-controlled sorting; newest-first release order remains. |
| **066–069 — Presentation extraction: Chronicle, Lineup, Character, Planner** | Extracted major feature presentation from the root screen while retaining state ownership and feature behavior. | Character extraction CI #581 and device checklist passed. Lineup device checklist passed on 2026-11-27. M066/M069 individual CI/device closeouts were not consistently recorded; no behavior change was intended. |
| **070–074 — Candidate progression calculators** | Added candidate character/weapon ascension and EXP cost calculations, including level-cap and cross-ascension handling. | Candidate data only. #601/#602 exposed character EXP rounding errors; corrected implementation passed #603 (310 tests). #605 and #612/#613 were recorded as running. #615–617 were also running; #692 later passed a regression suite after fixture correction, not every earlier integration check. |
| **075–078 — Offline candidate catalogue and calculator integration** | Bundled 126 English Genshin-DB 7.2 character records (122 with talent payloads); integrated automatic character material preview and moved calculator to Tools. | CI #691 failed a fixture expectation; correction `18b293ad4de5ab26dadae8121bf5c45d61abe65d`; #692 passed 375 unit tests and Debug build/schema/signature/artifact checks. M077 docs #713 and build #714 passed. User confirmed M078 calculator relocation. Data remains candidate; Traveler talent records are incomplete. |
| **079–084 — Home/dashboard/navigation presentation extraction** | Extracted dashboard metrics, bottom navigation, Visual Dashboard, Home Daily Note, and export presentation; removed the Home coverage panel. | M079 user reported CI #727 and device checklist passed (artifact details not independently recorded). M080 CI #738 and device test passed. M081 CI #745 passed; device check pending. M082 #752 and M083–084 #756/#767 passed with user-confirmed device checks. No performance claims. |
| **085–088 — Sign-in, Lineup, Account Settings, AI sheet extraction** | Simplified first-run sign-in, moved Lineup into Tools, and extracted Account Settings and AI sheet presentation. | M085 CI #774 and M086 #778 passed; user confirmed device checks. Separate closeout evidence for M087–088 was not recorded. AI sheet is a shell, not provider integration. |
| **089–091 — Home, Tools, and Visuals destination extraction** | Extracted destination compositions and corrected Home/Tools integration issues. | #799 exposed an Instant/String mismatch; #800 passed after correction. #801 exposed a missing import; #805 passed after correction. Individual device verification remained unrecorded. |
| **092–097 — Shared feedback and destination/theme extraction** | Extracted shared screen feedback, Home and Account compositions, header, theme colors/system bars, and app theme. | CI #811–812, #815–816, #819–823, and #845 passed. User confirmed device checks for shared feedback, Home, Account, and theme changes; no separate header CI result was recorded. |
| **098–099 — Root screen and agent context retrieval** | Extracted CodexScreen from MainActivity and replaced blanket context loading with task-specific retrieval. | CI #852 passed for root-screen extraction; device check pending. M099 static review was recorded; CI/read-back verification remained pending. No product behavior changed in M099. |
| **100–102 — UI Revamp design system and Home** | Established Archival Gold Light/Dark palettes and rebuilt Home; added profile identity and Parametric Transformer presentation. | M100–101 were later grouped as completed in M115, but individual run/device evidence was not identified. M102 commit `c062890bbc857ae789a29871fa96a4eba8d243b7`; CI #875 passed; device check pending in its original record. |
| **103–104 — Visuals and reference-fidelity correction** | Rebuilt Visuals and corrected reference-alignment gaps. | #877 failed on a missing dp import; #878 passed on `e74f2c1ff7360444415ef097dd4b3f50264e6888` (Debug artifact 15198589056). PR #6 corrected grouping assertion failure #880. Device acceptance was partial, not complete. |
| **105 — Expanded Battle Chronicle coverage** | Added source-backed Stygian summary and Chronicle coverage using existing payloads; avoided duplicate network calls. | PRs #7/#8 and CI #883/#884 passed. User confirmed initial Abyss, Theater, and Stygian visibility; detailed field completeness was not fully device-verified. |
| **106–107 — Visuals navigation and Android platform modernization** | Added nested Visuals routes and system Back behavior; introduced Lucide icons; aligned AGP 9.3.1, Gradle 9.7.0, Kotlin 2.4.21, KSP 2.3.12, compileSdk 37.1, targetSdk 36, minSdk 26, JVM 11. | PR #13 and CI #929 passed; user confirmed device testing. Earlier #915 failed Room instrumentation (AbstractMethodError), #918/#920 used obsolete SDK/emulator package IDs, and #926 failed JVM target alignment; all were corrected before integration. Feature-branch commit `bec6f3b95326251d04bc90b7e093f0c3439f729e`. |
| **108–109 — Chronicle detail presentation** | Added source-backed Abyss floor/chamber, lineup, Theater round, and performance details; made endgame cards consistently expanded. Stygian remains summary-only where source fields are limited. | PR #14; CI #943 and #968 passed. User confirmed device testing, including Abyss cycle selection. |
| **110 — World Exploration hierarchy** | Added source-backed region hierarchy, emblems/fallbacks, and corrections for Natlan, Nod-Krai, Enkanomiya, and Fontaine. | PR #15; CI #1020 passed; user confirmed device testing. No synthetic asset URLs or invented artwork. |
| **111–113 — Multi-channel data ownership and Batch 8** | Separated portable account export, private Daily Note/profile data, and visual asset loading. Added private Room cache, migration v2→v3, stale-value retention, and explicit JSON export flow. | PR #16 head `cfcef7066525568f473e20cbc3aac287fa097005`; CI #1043–1045 passed initial slices and #1050 passed lint, unit tests, Room instrumentation, APK/schema/signature/artifact checks. Schema v3 committed at `app/schemas/com.irminsul.codex.data.local.IrminsulDatabase/3.json`; artifact `irminsul-codex-debug-v1.0.0-dev.1050-vc1052` (ID 15252538431). Device acceptance was not recorded. |
| **114 — Former UI Revamp Batch 10 proposal** | Proposed Battle Chronicle and Calculator fidelity scope, now superseded by the approved whole-app HoYoLAB Experience Modernization. | No implementation was started under the former batch. Preserve historical reference audit commit `3a28d714dd9f5d44431832c52663526ca67e71cf` and its evidence limits: token coverage is not proof of runtime CSS activation. |
| **115–117 — Development-record consolidation and writing standard** | Established the milestone record as progress authority, reconciled Batch 8/9 history, and adopted hybrid ASD-STE100 writing and information-economy principles. | Documentation-only milestones. Batch 9 PR #18 and CI #1308 passed; main CI #1309 passed; user confirmed device testing. Merge commit `3767c0cec575d6b9fb9fd66c2b579a0a0edcd2d4`. M115 reconciled Batches 8–9; M117 recorded the writing/documentation rules. These are grouped to avoid separate milestone numbers for documentation maintenance. |
| **118–120 — Agent Reliability Phase 2 architecture and enforcement** | Moved Daily Note/profile orchestration, UID/settings and SAF document writing, calculator catalogue/calculation/inventory, weapon passive lookup, and theme settings behind appropriate ViewModel/data boundaries. Added executable ArchitectureBoundaryTest. | M118 commit `9afee6b989467065cf7b7fb021bc8e0250078260`; push/PR CI #1431 passed. M119 head `7c94564be043e30af1b5c64e61e92da92f5be44a`; CI #1487/#1488 passed Lint, unit tests, Room instrumentation (PR), APK/schema/signature/artifact checks. CodeQL #22 failed because autobuild invoked `:app:validateSigningRelease` without Release signing; later reconciled PR #19 CodeQL #138 passed. M120 head `05b473b54f5aabfb619d807e322f170d69eef947`; Build #1527 and CodeQL #56 passed. PR #19 merged at `c0c2bc5a4ae00e76aaca691de4668c485d897f1b`; reconciled Build #1609 and CodeQL #138 passed. No physical-device test is claimed. Phase 2 is complete. |
| **121 — Phase 3 Compose instrumentation foundation** | Added Compose tests for bottom navigation, sign-in states, Home account overview, and Daily Note states. Tests use controlled state/callbacks and no live credentials/network. | Initial test-slice commit `8c2d17deed3fa563e5d58477b14a4610df324cfa`. Build #1539 (run `46354556705`) passed Lint, unit tests, Room/Compose instrumentation, APK/schema/signature/artifact checks; CodeQL #68 (run `46354556747`) passed. After PR #19 merge, Build #1609 and CodeQL #138 passed on the reconciled head. Emulator CI is not physical-device acceptance. Next target: Character Showcase roster selection and detail states. |

## Active work

### HoYoLAB Experience Modernization

**Status:** Whole-app redesign approved. Phase 1 design specification and exit gate closed on 2026-12-01 after owner approvals; no application source implementation has started.

**Objective:** Modernize the complete app: shell/navigation, Home, Visuals/Battle Chronicle, Enhancement Calculator and other tools, Account, and Settings. Implement in six phases under one design authority.

**Implementation baseline:** Re-anchor to current `main` before each task. The former `ui/batch-10-hoyolab-chronicle-calculator` branch is superseded and must not be used as the implementation baseline.

**Approved appearance decisions:** One semantic theme system with Light/Dark palettes and Dawn/Day/Sunset/Night time atmospheres. Modes: System (default, follows Android and does not time-switch), Light, Dark, and optional Time-adaptive. Owner-approved mapping (2026-12-01): Dawn 05:00–07:00 = Light; Day 07:00–17:00 = Light; Sunset 17:00–19:00 = Dark; Night 19:00–05:00 = Dark. Refresh on launch/resume, schedule the next local boundary while active, and respond to clock/date/time-zone changes. At exact boundaries, the new interval is active. Dawn/Day share the Light palette; Sunset/Night share the Dark palette. No separate atmosphere tint values are approved. Preserve semantic game identity colors. Exact semantic palette values are consolidated in UI Design Instructions §5.1; token/component baselines and provenance/destination inventories are in §16.

**Phases and status:**
1. **Reference and Design-System Reconstruction** — **Complete; exit gate closed 2026-12-01.** Consolidated palette, typography roles (owner-approved), spacing, radii, surfaces, component guidance, theme modes/mapping, provenance map, destination/behavior inventory, and implementation baseline in UI Design Instructions §16 and supporting evidence/spec docs.
2. **Application Shell and Navigation** — on-demand, context-aware assistant architecture owner-approved 2026-12-01 and recorded in UI Design Instructions §9.2/§16 and SPECS §10. The assistant is hidden by default; current working state is supplied through feature-owned context adapters and a provider-independent compiler, with structured internal context and a guarded app-action boundary. It must support account screens, interactive tools (calculator/lineup/map), and future integrations as implemented; no screenshots, rendered-UI scraping, whole-account raw JSON, duplicate state store, or exposed context transcript. Four-destination navigation, exact invocation affordance, Settings placement, and detailed nested-stack rules remain unconfirmed. No source implementation has started.
3. **Core Experience: Home, Account, and Visuals** — pending. Reconstruct source-backed Home, Account, and Battle Chronicle surfaces; keep Real-Time Notes on Home.
4. **Enhancement Calculator and Other Tools** — pending. Reconstruct selection, target setup, and material results; retain deterministic calculations and honest catalogue coverage.
5. **Settings and Theme Behavior** — pending. Implement approved appearance modes, lifecycle behavior, and preference persistence; remove obsolete/duplicate theme rules.
6. **Integration, Optimization, and Acceptance** — pending. Verify functional, visual, accessibility, security, performance, CI, emulator, and user-confirmed physical-device acceptance separately.

See `docs/Irminsul Codex UI Design Instructions.md` §16 for the full scope, specifications, phase exit gates, and implementation rules; see `docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md` for reference evidence and limitations; see `docs/SPECS.md` §3.24 for the approved product contract.

**Protected requirements:** Preserve security, privacy, credential protection, account isolation, data integrity, deterministic calculations, and honest data states. Label design properties as Observed, Inferred, or New design. Do not fabricate account/game data, assets, or material costs. Candidate cost data remains clearly identified. Keep Real-Time Notes on Home only. Existing roster preferences (no rarity filter, no user-controlled sorting, newest-first release order) remain unless deliberately revised.

**Next action:** Resolve the remaining Phase 2 shell decisions (primary destinations, exact in-app AI invocation affordance, Settings placement, and nested navigation behavior). Then re-fetch current `main`, inspect the current shell and state ownership, and implement the approved Phase 2 work. Do not repeat Phase 1 or resume paused Agent Reliability Phase 3.

### Agent Reliability Phase 3

**Status:** Paused; do not resume automatically.

The next test target is Character Showcase roster selection and detail states. Preserve the existing initiative plan for detailed scope and prior failure evidence. Phase 1 and Phase 2 are complete; do not repeat them.
## Maintenance

- Add a milestone only for an independently meaningful product, architecture, or verification outcome.
- Group small sequential steps, corrections, and tightly related tests under one milestone when they serve the same outcome.
- Do not create milestones for every PR, CI attempt, documentation edit, or mechanical extraction.
- Preserve original milestone identifiers as source ranges when consolidating history. Do not silently discard failures, decisions, or verification qualifications.
- Keep the numbered milestone records at **90 or fewer**. If the history grows, consolidate related work rather than adding low-value entries.
- Keep active work near the top. Move completed work into compact historical records.
- Update this file with each meaningful implementation milestone/status change. Documentation-only maintenance does not require a new milestone.

