## Exact-head CI correction — durable rename receipt validation — 2027-01-01

- Build Debug APK and CodeQL Java/Kotlin both failed during Kotlin compilation on head `6ab402b21e73118a52d7fe5870871a811b61567f`. The compiler reported an unresolved `VaultContentRevision` reference and malformed literal escaped newline sequences in the rename-receipt validation.
- Added the canonical domain import and rewrote the validation expression as ordinary Kotlin source. The rule still requires the replacement revision to equal the hash of the exact target filename.
- Added an Android instrumentation regression rejecting a rename receipt whose replacement revision does not match its target filename.
- Commits: `cc45d5e05068320e83c4d35b811e916a79fa209b`, `f22a6f2d62bd52a60af986025d285f4848236cc4`, `9d14621344c117feefbca8ea384a05824b848489`.
- Verification on the corrected head is pending. The previous Android lint, unit-test, and instrumentation steps completed, but the workflow aggregate failed because compilation prevented successful APK packaging/signature/upload. No corrected-head pass is claimed.
- This compile correction does not complete durable mutation recovery or physical SAF/cloud provider qualification.

---

### Vault rename post-dispatch verification — 2026-12-31

- The rename path now verifies the provider-returned filename exactly matches the requested safe filename and re-reads content at the returned document identity before reporting success.
- This closes a gap where a provider could return a normalized/altered name or mutate note bytes during rename while the repository still returned a successful VaultFile.
- Added an instrumentation regression that mutates content on the post-rename read and asserts the repository reports an uncertain changed-content outcome, preserves the provider-returned document, and does not claim success.
- Commits: `e9ee685d836d903a6baf9ea4762fa27313aa654a`, `67ccbb35e156bebf3f6cdf64c777efff6a464bd0`.
- Exact-head CI and emulator verification are pending. No local Gradle or physical-device result is claimed.
- This does not implement durable rename/delete receipts; that remains an open high-priority recovery requirement.

### Vault destructive-mutation preflight hardening — 2026-12-31

- Rename, move, and delete now revalidate persisted write permission immediately before provider mutation. Move checks again after resolving the source parent to keep the final authorization check close to dispatch.
- Delete now reads and validates the exact expected content revision twice, with the second read immediately before deletion. A provider-side edit between reads blocks deletion and preserves the external bytes.
- Added Android provider regressions for external edit immediately before delete, permission revocation at the delete boundary, and permission revocation immediately before rename. The tests assert that the provider mutation is not invoked.
- This narrows the revision/permission race window but cannot make SAF operations atomic: a provider can still change state after the final read/check and before it processes the mutation. The current Android provider contract does not expose a portable compare-and-swap delete/rename/move primitive.
- Exact-head Android lint, unit, instrumentation, backend, Rust, and CodeQL checks are running or queued on the latest code head. No local Gradle or physical-provider acceptance is claimed.

---
## Android exact-head failure corrections — 2026-12-30

- The Android workflow on 50114b65 passed lint and APK build/signature/upload, but failed one unit test and two instrumentation tests. The aggregate gate correctly reported both test phases as failures.
- The unit failure exposed a cancellation-path bug: cancellation thrown by fallback recovery occurs inside an existing catch block, so the sibling cancellation handler cannot observe it. The finally block then launched a refresh that classified the just-cancelled queued run as an orphan and changed it to INTERRUPTED. Both cancellation handlers now mark cancellation before rethrowing, and cancelled runs skip the immediate orphan-recovery refresh. The existing regression requires the run to remain QUEUED, with no UI error and saving state cleared.
- The Room ownership regression had an invalid fixture timestamp (updatedAtEpochMillis earlier than createdAtEpochMillis). Corrected the fixture to satisfy the domain invariant; production validation remains unchanged.
- The vault move regression reused the shared provider document identity and left its intentionally retained recovery record behind. That contaminated the later verified-update test. The move fixture now uses a unique document ID and clears its test journal in finally, after asserting that the ambiguous journal was retained during the operation.
- Corrections are committed on PR #132. Exact-head CI on the final code/documentation head is required before these fixes are considered verified. No local Gradle or physical-device result is claimed.

---
## Owner-fenced execution-path audit — 2026-12-30

- Auditing the production Room journal exposed an unowned checkpoint-insert path: legacy `createStep` validated that a run was RUNNING but did not reject an existing run-ownership lease. Unlike the owner-bound insert, the legacy path could therefore append a checkpoint after ownership had been claimed.
- Replaced unowned checkpoint insertion with a conditional SQL insert that requires a RUNNING run and atomically rejects any existing ownership row. Added the same ownership-row predicate to legacy run and checkpoint update statements, closing the claim-vs-write race that repository preflight checks alone cannot prevent.
- Agent deletion now uses a conditional SQL delete that refuses to cascade an agent's run/checkpoint history while any run holds an unexpired execution-owner lease or has queued/running work or unresolved checkpoints (including unknown external effects and recovery-pending local effects). Completed history remains explicitly deletable.
- Closed an idempotency bypass in the default mutation-before-image journal methods: repeating an identical before-image now still routes through the owner-aware repository update, so an unowned caller or stale lease cannot receive a false success. Added Room instrumentation coverage for this boundary alongside unowned insert/update rejection, active-run deletion, and preservation of an interrupted run's unresolved external-effect checkpoint after terminal lease release.
- This is one corrected path, not completion of the full production execution-path audit. Remaining call sites and provider-specific execution paths still require review.
- Verification is pending on the exact PR head.

---

## Recovery receipt provider-identity revalidation — 2026-12-30

- Found a fail-open reuse path: a previously persisted confirmed receipt was reusable when its provider-configuration fingerprint or credential-generation reference belonged to an older provider identity. The live provider verifier was also checked before lease acquisition but not again on the persisted-receipt reuse path before checkpoint confirmation.
- Recovery now rejects persisted observations whose non-null provider fingerprint or credential generation conflicts with the original checkpoint. Receipt reuse requires exact equality for both fields; legacy observations missing either binding remain readable but cannot authorize confirmation and require fresh observation.
- The live provider configuration and credential generation are revalidated immediately before accepting any receipt, including a previously persisted one.
- Added regressions for stale provider/credential-bound receipts and provider identity changing between initial validation and reuse. The uncertain checkpoint remains OUTCOME_UNKNOWN and no adapter observation or terminal confirmation occurs.
- Verification is pending on the new exact PR head. Physical local SAF/cloud DocumentsProvider qualification remains outstanding.

---

## Exact-head Android regression fixes — 2026-12-28

- On head `db35ec321e07d8d905b5cb560e037c3849e4167b`, Android lint passed, but unit-test compilation failed because `AssistantConversationServiceImplTest.createService` invoked suspend persistence operations from a non-suspending fixture callback. The helper and callback are now suspend-aware; test behavior and production contracts are unchanged.
- Android instrumentation also exposed a fixture owner token shorter than the repository's documented 32-character minimum. The test now supplies a valid-length token; production lease validation remains strict.
- The workflow's aggregation step correctly failed because both Android unit and instrumentation validation failed. APK compilation, signature verification, and artifact upload succeeded but do not override those failures.
- New commits: `fb02b14823b6166904ab3c07d6d13ba3140576fb` (coroutine-aware test fixture), `4df43c80c144b1df761e1b46ecb05d427b061725` (valid lease fixture). Exact-head verification is required before treating these corrections as accepted.

---

## Saved Assistant citation-location presentation — 2026-12-27

- The saved-answer resolver already retained bounded save-time page and selector metadata, but the citation list did not display those coordinates.
- The citation list now renders available save-time page and extractor selector coordinates beside the source status. Missing coordinates remain omitted rather than guessed.
- The label explicitly says **Saved source location**: these coordinates describe the snapshot captured when the answer was saved, not a claim about the provider's exact generation-time view or the current document layout.
- Extended the Compose instrumentation test to assert the page/selector display for a source that changed after save. Existing status and navigation behavior remain unchanged.
- No schema, repository, encryption, retrieval, or provider changes. Physical-device acceptance remains outstanding.

---

## SQL-enforced reconciliation evidence binding — 2026-12-23

- Added Room migration 15→16 with SQL-visible adapter-version and request-fingerprint metadata on each append-only observation. Existing rows migrate with null metadata and remain readable, but cannot authorize a new confirmed checkpoint transition.
- The checkpoint terminalization SQL now requires the latest observation to match the run/step/call/idempotency identity, adapter ID, exact adapter version, request fingerprint, and confirmed outcome. This closes the read-then-update gap that application-only validation would leave open.
- AES-GCM decryption cross-checks the SQL-visible metadata against the encrypted payload. Metadata tampering is rejected, and the instrumentation test verifies that changing adapter version blocks terminalization until the exact value is restored.

---

## Exact adapter-version pinning — 2026-12-23

- Added an immutable adapter-version field to the encrypted execution checkpoint. The orchestrator captures the handler's explicit version before dispatch; legacy checkpoints without a version are not eligible for external reconciliation.
- The SAF Markdown create/update handlers now declare an explicit reconciler version. Guarded capability wrappers preserve both adapter ID and version instead of hiding them.
- The reconciliation identity passed to adapters now includes the exact adapter version. The coordinator rejects version drift before reconciliation and stores the version in encrypted evidence. Room requires the receipt version to match the original checkpoint.
- Generic adapters that do not declare a version remain unsupported for reconciliation. This is fail-closed, not an implicit default version.
- Resource identity normalization and physical/live provider qualification remain open.

---

## External-effect request fingerprint binding — 2026-12-23

- Reconciliation observations now carry the SHA-256 fingerprint of the exact canonical argument JSON from the original checkpoint. Raw tool arguments are not copied into the receipt.
- The fingerprint is included in the AES-GCM authenticated payload. Recovery validates it against the original checkpoint before reusing prior confirmed evidence, and Room rejects a new observation whose fingerprint does not match the original call.
- Legacy observations without a request fingerprint remain decryptable for migration continuity but are not eligible for reuse as confirmed evidence; they require a fresh adapter observation.
- Adapter-version and independently normalized resource-identity binding remain open and are not claimed by this change.

---

## Recovery-time capability authorization — implementation continuation (2026-12-23)

- Preserved the original durable handler's retry-safety and effect-adapter identity when wrapping core capability handlers. The wrapper now also preserves the optional reconciliation interface; previously the wrapper hid it from the dispatcher, so the built-in SAF adapter could be unavailable to the recovery coordinator even when its underlying handler supported reconciliation.
- Recovery-time reconciliation now enters the same active-grant admission gate as normal execution. Revocation or missing permission prevents the adapter inspection from running; the result remains unknown and is recorded rather than being treated as a provider failure.
- MCP reconciliation wrappers re-check the current server list and enabled state as well as the exact capability grant before invoking an adapter-provided reconciler. Generic MCP tools still do not receive a replay/reconciliation implementation by default.
- This closes the stale-registry/reconciliation-wrapper gap for the current built-in and MCP wrapper paths. Credential rotation, exact MCP endpoint/configuration fingerprint binding, adapter version identity, and comprehensive revocation race tests remain open.

---

## Append-only external-effect reconciliation observations — 2026-12-23

- Added Room migration 14→15 to convert the one-row-per-idempotency-key receipt table into append-only observations. Existing ciphertext is copied unchanged; the former idempotency key is retained as the first observation ID so existing encrypted payloads remain readable.
- Each new observation has a unique observation ID. OUTCOME_UNKNOWN and UNSUPPORTED results are now persisted as encrypted observations instead of being discarded. Later reconciliation attempts can add fresh evidence without overwriting prior observations.
- Recovery reuses only confirmed success/failure or conflict observations. Unknown and unsupported observations allow a fresh read-only reconciliation attempt. SQL checkpoint confirmation now requires the latest observation for the exact call to match the terminal outcome; an older success cannot authorize a terminal transition after a newer contradictory observation.
- Added coordinator regression coverage for unknown→confirmed-success convergence and migration coverage for multiple observations sharing one idempotency key plus step-cascade cleanup.
- Still open: explicit adapter-version and resource-identity binding, dynamic capability-grant and credential revalidation across all adapters, a durable cross-system event timeline, physical process-kill tests, and live SAF/cloud/MCP provider qualification. This batch does not claim those gates complete.
- Verification: source and regression tests are committed to PR #132. Exact-head CI must pass before this batch is considered verified; no local Gradle execution is claimed.

---

# Irminsul Progress Milestones

## Active implementation — durable run ownership, leases and crash-safe recovery

**Status: Implementation committed; exact-head CI is pending.** The core ownership, owner-bound journal, run-finalization, recovery-takeover and vault receipt-reconciliation paths are implemented on PR #132. This is not yet a completed operational recovery guarantee: physical Android process-kill and broader provider acceptance remain open.

**Implemented in this batch:**
- Added Room migration 12→13 for durable per-run ownership and 13→14 for encrypted, call-identity-bound external-effect receipts.
- Persisted only SHA-256 owner-token digests. Added atomic claim/takeover, monotonically increasing fencing generations, bounded renewable leases, heartbeat timestamps, conditional release, current-owner checks, and expired-run discovery.
- Bound checkpoint creation, checkpoint CAS updates, mutation before-images, reconciliation receipt insertion, and run terminalization to the current owner and fencing generation in SQL. Run finalization and owner release commit in one Room transaction. Legacy unowned recovery is disabled; unowned journal/run mutations are rejected once a run has entered fenced ownership.
- Integrated ordinary Assistant chat and Agent workspace execution with the same durable run lifecycle. The orchestrator reports its acquired lease to the lifecycle owner; the service keeps it alive through terminal-state commit and finalizes under that exact lease.
- Recovery scans running, failed, interrupted and lease-expired runs for abandoned active checkpoints. Recovery renews its lease between checkpoint classifications and distinguishes safe local idempotent work from ambiguous external effects.
- Recovery and terminal-run reclaim now scan checkpoints with bounded sequence-cursor pages instead of silently stopping at the first 500. Reclaim recognizes late local-idempotent pre-dispatch checkpoints and in-flight external effects; instrumentation regressions cover both beyond the first page.
- Explicit local recovery now validates checkpoint identity with an exact Room query instead of checking only the first 500 sibling steps. The query detects collisions across the checkpoint ID, tool-call ID, sequence and idempotency key; an instrumentation regression covers a valid target beyond the first page.
- Removed further 500-row correctness assumptions from orchestration and lifecycle decisions: next sequence and provider tool-call identity use indexed lookups; chat/agent recovery and terminal-result classification scan complete checkpoint state. Status decisions decrypt and authenticate every scanned checkpoint rather than trusting mutable SQL status columns. SQL tool-call identity is cross-checked against encrypted payloads. Non-Room journal defaults fail closed when their bounded page may be truncated; instrumentation covers late-page identity, sequence, terminal-status and SQL-identity tampering.
- Legacy unowned checkpoint updates now also require the parent run to remain RUNNING, closing a stale-writer window after terminalization; an instrumentation regression verifies the checkpoint remains unchanged.
- Added distinct run/step semantics for interruption, rejection, cancellation, lease expiry, recovery pending, outcome unknown, and independently confirmed external success/failure.
- Added a typed adapter reconciliation contract. Each external call records its original adapter identity. Confirmed receipts are encrypted and bound to run, step, call, idempotency key, adapter, outcome and observation time. The database refuses to advance an uncertain checkpoint to a confirmed state unless the matching receipt is already durable.
- Integrated the Android SAF vault adapter with read-only receipt reconciliation for Markdown create/update. A verified receipt or exact source/replacement revision can establish an outcome; ambiguous CREATING, partial create, conflicting content, unavailable permissions, and unsupported providers remain unknown. Reconciliation never replays the write.
- Added coverage for competing workers, lease expiry/takeover, repository recreation, stale-owner checkpoint and run writes, clock rollback, migration/cascade, encrypted receipt storage, metadata tampering, receipt-gated checkpoint finalization, repeated unknown observations, verified/lost/partial SAF create/update receipts, and injected Room failures across claim, heartbeat, checkpoint insertion/update, receipt insertion and run finalization.

**Remaining acceptance gates — do not mark complete:**
- Run and fix exact-head Android build/unit/instrumentation, Backend Service, Rust Backend, and CodeQL checks.
- Verify physical Android process termination at pre-dispatch, post-effect/pre-receipt, and post-receipt/pre-checkpoint boundaries. File-backed repository recreation is not physical process-kill evidence.
- Exercise at least one physical local SAF provider and one cloud-backed DocumentsProvider; current provider tests use controlled instrumentation fixtures.
- Implement and qualify receipt reconciliation for any additional external provider/MCP adapter that claims the capability. Unsupported adapters must remain blocked; no generic MCP replay is allowed.
- Complete adversarial approval revocation/current-authorization tests across every recovery entry point and verify all real adapters use the exact call identity.
- Audit remaining production execution paths and ensure no path can bypass owner-bound checkpoint or run writes.

**Merge freeze:** PR #132 remains Draft, open and unmerged. CI/emulator tests do not substitute for physical-device acceptance.

---
---

**Purpose:** Track meaningful progress and verification for the current Irminsul product. The active record was reset to zero as part of the product transition.

## Milestone 0 — Product reset and legacy retirement

**Status:** CI-verified; physical-device verification pending.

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
- Removed legacy UI references, audit documents, HTML/CSS captures, and the private account export.
- Removed legacy Android screens, account/network/domain features, progression calculators, bundled datasets, old Room schema snapshots, and their tests.
- Retained the Android build/signing/CI foundation, AI provider configuration, Android Keystore credential storage, provider transports, generic context compiler, tool runtime, and agent orchestrator. Replaced the legacy reference palettes and dense UI tokens with a neutral Irminsul Material 3 theme.
- Replaced product-specific assistant context categories with profile, memory, knowledge, projects, tasks, decisions, external sources, and deterministic results.
- Primary navigation is Home, Assistant, Library (Memory and Knowledge sections), Projects, and Agents. Settings stays secondary; the persistent top app bar is removed.
- Added a one-time on-device cleanup for the old database, account preferences, legacy service credentials, and its Keystore alias. Assistant provider settings and credentials are explicitly preserved.
- Kept the current Android application ID and signing configuration to preserve installation continuity.

**Current evidence:**
- Main is at 65592cde.
- Build run 1987 passed unit tests, Android instrumentation, lint, Debug APK build, and signature verification for the current source implementation.
- Build run 1989 passed unit tests, lint, Debug APK build, and signature verification on the current main commit.
- CodeQL run 519 passed on 65592cde.
- No physical-device verification is claimed.

**Exit criteria:**
- [x] Active product documentation describes Irminsul's new purpose.
- [x] Legacy reference documents and the private account export are removed from the active product tree.
- [x] Legacy source, tests, and bundled assets are removed from the active source tree.
- [x] Reusable Android, AI provider, security, build, and CI foundations are retained.
- [x] One-time cleanup for old on-device account data is implemented with a test.
- [x] New foundation passes CI, including unit tests, Android instrumentation, lint, and Debug APK/signature checks.
- [ ] New build is installed and checked on the physical Android device.

## Milestone 1 — Durable memory foundation

**Status:** CI-verified; encrypted persistence, capture/review, local search, encrypted portable archive, user-facing export/restore, and atomic no-overwrite restoration are merged. Physical-device verification remains outstanding.

**Implemented:**
- Typed memory categories, lifecycle status, provenance source types, timestamp/confidence validation, schema versioning, supersession metadata, and mandatory chronological revision history.
- Room stores AES-GCM-encrypted record and revision payloads.
- Android Keystore protects the app-scoped encryption key.
- The repository supports insert-only creation, retrieval, bounded recent listing, and append-only revision updates.
- App-scoped repository wiring and capture/review UI are merged.
- Revision writes use an expected-revision check inside a transaction to reject stale updates.
- User-provided, imported, external, deterministic, and AI-inferred origins remain distinct.

**Verification:**
- Encrypted persistence passed required CI checks in PR #24.
- App wiring and capture/review passed Build Debug APK and CodeQL in PR #25.
- Local search passed Build Debug APK #2022 and CodeQL #552 on PR #26 head `28578ebac71ac9ca1f847e018790aaa118bc1ed7`.
- The build job ran Android Lint, unit tests, Android instrumentation tests on Android 17 API 37.2, Debug APK packaging, and signature verification.
- The CodeQL Java/Kotlin analysis and actions analysis passed.
- No physical-device verification is claimed.

**Latest:**
- PR #27 added the versioned AES-256-GCM archive using PBKDF2-HMAC-SHA256 and a user-controlled recovery key, plus complete record export and transactional no-overwrite bulk import.
- PR #28 added an encoder-side revision-count guard so the app cannot create archives that its decoder would reject.
- PR #30 added the Android document-provider export/import workflow, bounded 32 MiB file reads, transient recovery-key entry, and UI/service tests.
- Build Debug APK #2042 and CodeQL #572 passed on PR #30 head `253c158a4da2edd2aefce51411d0a6fe40abd418`.
- The build ran Android Lint, unit tests, Android instrumentation tests on Android 17 API 37.2, Debug APK packaging, and signature verification.
- CodeQL Java/Kotlin and Actions analysis passed.
- PR #30 was squash-merged as `13e577d020bb76b1783aac81f47ff47dffe64b54`.
- No physical-device verification is claimed.

## Milestone 2 — Assistant foundation

**Status:** In progress; text conversation, provider routing, opt-in local-memory context and read-only search, and encrypted local conversation persistence are implemented and merged/CI-verified as separate slices. Physical-device verification and scoped write-action permissions remain outstanding.

**PR #31:**
- Connects the existing provider registry, OpenAI-compatible and Anthropic transports, secure credential repository, consent checks, and context compiler to a native Assistant screen.
- Each turn can include up to five matching local memory records only when the user explicitly enables the per-turn option.
- Memory context carries category, status, source type, source ID, capture/effective timestamps, confidence, and revision count.
- Missing or failed local search is represented as a distinct context state; no records are fabricated.
- Unregistered provider action proposals are rejected and never executed.
- Android Lint, unit tests, Android 17 API 37.2 instrumentation, Debug APK packaging/signature verification, and both CodeQL analyses passed on PR #31 head `b5523dfad208d6181a5f1917794181ba6d187842`.
- PR #31 was squash-merged as `b387188a213f424b677c8819709e14b56a06c277`.

**PR #32 — encrypted conversation history:**
- Adds a dedicated Android Keystore AES-GCM key for conversation titles and message bodies
- Room conversation/message tables
- a non-destructive version 1-to-2 migration
- transactional ordered appends and atomic user/assistant turn completion
- complete conversation listing
- reopen/delete controls
- and recovery of interrupted pending turns as failed.
- Unit and instrumentation tests cover successful/failed turns, ciphertext-at-rest, ordered restoration, deletion isolation, file-backed reopen, and preservation of existing encrypted memory rows during migration.
- Build Debug APK #2066 and CodeQL Java/Kotlin plus Actions analyses passed on PR #32 head `38d5aec64482714469d9e23ccda0ed129b4ac80f`.
- PR #32 was squash-merged as `19465b2b9cfd2f2523511abc060738ee926d0540`.
- Main post-merge Build Debug APK run `47755798807` and CodeQL run `47755798748` also passed.

**PR #33 — opt-in read-only local-memory search:**
- Connects the provider-neutral dispatcher and orchestrator to chat.
- The per-turn memory opt-in exposes only `memory.search` over the 100 most recent encrypted records, with up to five matches per call and a three-call limit.
- The dispatcher validates tool arguments; no write, destructive, or external action is registered.
- Build Debug APK run `47757250345` and CodeQL run `47757250215` passed on head `e1c0a7990d14443b75247fe82d0ff97d0e2a1897`.
- PR #33 was squash-merged as `0b6627918d2d8f4d9f39d7c0a0761c513d8f4e67`.
- Post-merge Build Debug APK run `47764975626` and CodeQL run `47764975636` were still running at the start of PR #34.

**PR #35 — encrypted tool activity history:**
- Merged as `a1629c687b3168b5680b92d309b807f6159db266`.
- Tool-call and tool-result summaries are encrypted with conversation history and committed atomically with the user turn and assistant response.
- Raw arguments and returned memory-record payloads are not copied into history.
- Restored activity remains local-only and is excluded from provider context.
- PR-head and post-merge Build Debug APK and CodeQL checks passed.

**PR #36 — scoped assistant action confirmation:**
- Merged as `bb5e762ca9ef3c44b0662919446c0b488dada747`.
- The assistant can pause for a native per-action approval dialog.
- Approval is bound to the exact tool call and arguments; state and provider authorization are revalidated after the wait.
- Denial, dismissal, and cancellation fail closed.
- No persistent, destructive, or external action tool is registered; memory search remains read-only.
- PR-head Build Debug APK (including unit and instrumentation tests) and both CodeQL analyses passed.
- Post-merge Build Debug APK and CodeQL checks passed.

**PR #37 — five-destination navigation and header removal:**
- Merged as `3ef1783923ccf045eaf6cb3c87609dc2b79d7bdf`.
- Home, Assistant, Library, Projects, and Agents are the five primary destinations; Memory and Knowledge are Library sections; Settings remains secondary.
- Destination state is preserved.
- The persistent top app bar is removed, with the Irminsul title shown only on Home.
- PR-head Android build, lint, unit and instrumentation tests, and both CodeQL analyses passed.
- Post-merge verification is running.
- PR #34 was closed as superseded.

**PR #38 — reference-driven UI standard:** Merged as `c2587430a498eee628eace983b738d3c0554a6d4`. `docs/UI_UX_REFERENCE_GUIDE.md` now requires Material/Android platform guidance, Google Compose reference implementations, and UI/UX Pro Max to inform substantial UI work. PR-head Build Debug APK and CodeQL passed.

**Current UI audit — PR #39:**
- Audited the existing Compose shell, Home, Assistant, Library/Memory, provider settings, design tokens, navigation, and system insets against the reference guide.
- Implemented a compact 64dp bottom destination row with navigation inset handling, a task-led Home screen, aligned/constrained chat bubbles, shorter per-turn memory disclosure, accessible full-row consent toggles, lazy keyed memory records, and secondary/collapsed backup controls.
- Removed unused duplicate typography roles and recorded contrast checks plus remaining device acceptance in `docs/UI_UX_REFERENCE_GUIDE.md`.
- CI pending.

**Acceptance still outstanding:** PR #37 post-merge verification; PR #39 CI and rendered-screen/device verification; physical-device provider, memory-search, conversation lifecycle, confirmation-dialog, navigation, keyboard, and large-font checks.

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

## Milestone 3 — Knowledge layer

**Status:** In progress; the first domain-contract slice is open in PR #40. No persistence, extraction, or graph UI is claimed yet.

**PR #40 — provenance-aware graph contracts:**
- Adds stable-ID entities and typed, directed relationships.
- Assertions preserve source type, source ID, capture time, and optional confidence.
- User-confirmed assertions remain distinct from AI inferences.
- Relationships separate recorded time from real-world validity time and support active, disputed, superseded, and archived states.
- Domain validation rejects invalid identities, confidence values, self-links, invalid chronology, and inverted validity intervals.
- Focused unit tests cover these invariants.
- Build, lint, instrumentation, and CodeQL checks are pending.
- Physical-device acceptance is not applicable to this domain-only slice.

**Next slices:**
- relational Room persistence with non-destructive migration and transactional relationship integrity; repository tests for entity/relationship lifecycle and temporal queries; then a focused Knowledge section UI for browsing/searching entities and their relationships.
- Do not add a graph database or visual graph before interaction and query needs justify it.

### Knowledge layer — encrypted persistence foundation

**Status:** In progress in PR #41. Room entities and indexed directed-edge queries enforce both relationship endpoints with cascading foreign keys. Multi-record graph insertion is transactional. Database migration 2→3 is additive and preserves existing memory and assistant-conversation rows.

**Encryption and repository:**
- Added an Android Keystore AES-GCM cipher with separate payload domains for entities and relationships.
- Names, descriptions, types, relationship semantics, and provenance are encrypted.
- Opaque IDs, edge endpoints, and indexed timestamps remain as relational metadata.
- Ciphertext is authenticated against package, payload type, record ID, and both relationship endpoints; decrypted timestamps are checked against indexed metadata.
- The Room repository provides entity and relationship create/update/read/delete operations, adjacency queries, and bounded recent queries.

**Verification coverage:**
- Instrumentation tests cover foreign-key enforcement, cascade deletion, transaction rollback, directed adjacency, migration preservation, encrypted round trips, plaintext absence, ciphertext tampering, record-ID swapping, and timestamp tampering.
- CI is required to validate the implementation; physical-device acceptance is not claimed.

## Milestone 4 — Project and task workspace

**Status:** CI-verified; physical-device acceptance remains outstanding.

**Delivered across PRs #45–#50:**
- Project and task domain contracts;
- encrypted Room persistence using Android Keystore AES-GCM;
- non-destructive database migration 3→4;
- relational integrity for project/task ownership and parent-child tasks;
- native project/task management;
- state coordination and concurrency protection;
- task editing, priority, due dates, and subtasks;
- and explicit confirmation before deleting a task whose removal cascades to its subtasks.
- Project and task payloads remain encrypted at rest.
- Migration, cipher integrity, repository, ViewModel, and UI behavior have automated coverage.
- PR #50 merged as `1ddafd8a81a2cf83b19c801287c22439e823a42c`; required Android build and CodeQL checks passed.
- No physical-device acceptance is claimed.

## Milestone 5 — Agent workspace foundation

**Status:** CI-verified; physical-device acceptance remains outstanding.

**Batch scope:**
- Replace the Agents placeholder with a native workspace for creating, editing, disabling, and deleting agent profiles; manually launching focused, read-only provider tasks; and reviewing encrypted run history.
- Agent profile instructions, task prompts, and results are stored in Room as AES-GCM ciphertext protected by Android Keystore.
- Database migration 4→5 adds agent profile/run tables without rewriting existing data.
- Run status and timestamps are authenticated as associated metadata.
- Foreign-key deletion cascades run history with its profile.
- Runs do not attach local memory or enable app tools.
- Interrupted queued/running records are marked failed on the next workspace load rather than presented as successful.

**Explicit boundary:**
- This is a manually invoked, single-turn agent capability.
- It does not claim autonomous delegation, durable background execution, scheduled or condition-based automation, external integrations, or backend orchestration.
- Those remain in the hybrid backend phase.
- Automated tests cover profile lifecycle, successful and failed runs, disabled-agent enforcement, interruption recovery, ciphertext-at-rest, metadata tampering, deletion cascades, and migration preservation.
- PR #51 merged to main as `e2591989865e97a807512ca89e040c9391dfd083` after the required Android build and CodeQL checks passed.
- Physical-device verification remains outstanding.

## Milestone 6 — Hybrid automation control plane

**Status:** Complete. PR #52 merged to `main` as `76a34a3391f70cd4c011bf88b03670f7ac4a916e` after backend tests, container/Compose validation, Android build, and Java/Kotlin, Python, and Actions CodeQL checks passed. Physical-device deployment acceptance remains outstanding.

**Batch scope:**
- Add a self-hostable FastAPI service under `backend/`, Python 3.12 packaging, Dockerfile/Compose deployment, and a dedicated backend test workflow.
- Support pairing-secret device enrollment and hashed, revocable device bearer tokens.
- Provide interval automation CRUD, manual run queueing, and durable scheduled run creation.
- Authenticate workers with expiring leases and heartbeats.
- Apply bounded exponential retry and support run cancellation.
- Bind approval hand-offs to the SHA-256 digest of the exact proposed action payload.

**Security:**
- Schedule prompts, run prompts, results, errors, and approval summaries use AES-256-GCM authenticated encryption with record/purpose associated data.
- The service stores only hashes of device and worker lease tokens.
- A separately managed 32-byte encryption key is mandatory; it must be backed up separately from the database.
- Compose binds to loopback by default; public deployment requires TLS termination.

**Explicit boundary:**
- This is the durable scheduling and queue control plane, not an autonomous agent runtime.
- The included worker calls one configured OpenAI-compatible provider but cannot execute tools, arbitrary code, or integrations.
- Approved-action jobs are withheld from this read-only worker; future tool-capable workers must opt in and verify the approved digest.
- Android pairing and automation controls, event-based triggers, PostgreSQL/multi-instance support, and hosting selection remain future work.
- SQLite is supported only for a single service instance.
- Backend unit/integration tests and CI verification passed.
- No hosted deployment or physical-device acceptance is claimed.


## Milestone 7 — Android automation pairing and workspace

**Status:** Complete. PR #54 merged to `main` as `0ac78a7fa24bfee77fa344dc2fd16d9b3af96bd8`. The current-head Android build and CodeQL Java/Kotlin, Python, and Actions analyses passed. A duplicate build run was cancelled; the successful build is the acceptance evidence. Physical-device pairing with a deployed service remains outstanding.

**Batch scope:**
- Connect the native Agents workspace to the hybrid automation service.
- Add device enrollment, secure bearer-token storage with Android Keystore AES-GCM, HTTPS-only remote transport, schedule creation and editing from local agent instructions, pause/resume/delete/manual-run controls, remote run history, cancellation, and digest-bound approval decisions.

**Security and boundaries:**
- The pairing secret is used only for enrollment and is not persisted.
- The returned device token is encrypted at rest and can be revoked remotely.
- Remote cleartext HTTP is rejected by the Android client, including localhost; HTTP is allowed only inside MockWebServer tests.
- Schedule creation requires explicit consent because the encrypted prompt is forwarded to the configured provider on each run.
- Server-confirmed invalid tokens are cleared locally, while network failures preserve credentials for retry.
- Schedule prompts include a snapshot of the selected local agent's role and instructions; later edits to the local profile do not silently change an existing server schedule.
- The remote worker remains read-only and has no tools, local memory, or external integration access.

**Acceptance:**
- Unit tests cover pairing, authenticated requests, schedule serialization, URL restrictions, approval digest handling, and ViewModel orchestration.
- Android instrumentation verifies device-token encryption and key removal.
- Required Android build, unit tests, instrumentation, and CodeQL passed on the merged head.
- Physical-device pairing with a deployed service remains a separate acceptance step.


## Milestone 8 — Event-driven automation foundation

**Status:** Complete. PR #55 merged to `main` as `61b9dfea604e3602958353485da2c818b7b06d1b`. Backend tests, source compilation, container image build, Compose validation, Android Debug build, and CodeQL Python/Java-Kotlin/Actions analyses passed. Physical-device and deployed event-source acceptance remain outstanding.

**Batch scope:**
- Add authenticated event-trigger CRUD and event ingestion to the existing FastAPI control plane.
- Triggers match exact event types and optional exact typed scalar fields.
- A matching event creates a durable run using a snapshot of the trigger prompt plus bounded event context.
- Event receipt hashes provide idempotency so retries do not create duplicate runs.
- Trigger deletion cancels queued, retry-waiting, and approval-waiting runs while preserving history.

**Security and data integrity:**
- Event payloads are limited to 8 KiB, 32 flat scalar fields, and bounded key/value lengths.
- Event IDs are stored only as SHA-256 hashes.
- Trigger prompts and match criteria use AES-256-GCM with record-specific associated data.
- Event context is labelled as untrusted data in the generated prompt.
- A non-destructive SQLite schema extension adds event-trigger ownership to run history and preserves existing runs.
- Event receipt retention/cleanup is not yet implemented and must be addressed before long-lived high-volume deployment.

**Acceptance:**
- Verify event type and exact typed-field matching, non-matching events, duplicate event delivery, trigger enable/update/delete lifecycle, queued-run cancellation with retained history, payload validation, ciphertext-at-rest, migration from the previous runs schema, backend test suite, container validation, and Python CodeQL.
- The included worker remains read-only and single-turn; event triggers do not add tool execution, app-memory access, or external integration permissions.
- Android trigger management and event-source integrations are not part of this backend foundation batch.


## Milestone 9 — Android event-trigger workspace

**Status:** Implementation in progress on `feature/android-event-trigger-workspace`; Android build and CodeQL pending.

**Batch scope:**
- Extend the native Agents workspace to list, create, edit, pause/resume, and delete remote event triggers.
- The Android service repository uses the authenticated event-trigger API and parses exact scalar match fields.
- The ViewModel validates event type and match-field JSON, snapshots the selected agent instructions into the trigger prompt, and requires explicit consent before creating a trigger.
- The UI explains that event payloads are forwarded to the configured provider and that no event source is automatically connected yet.

**Security and behavior:**
- Device credentials continue to use the existing Keystore-backed store and HTTPS-only transport.
- Trigger prompts are bounded by the backend's 8,000-character limit.
- Event payloads are untrusted context and must not be interpreted as instructions.
- Deleting a trigger confirms the action and informs the user that queued runs will be cancelled while history remains.
- No Android background event polling or automatic project/task data sharing is introduced.

**Acceptance:**
- Repository tests cover authenticated trigger create/list/update/delete serialization and parsing.
- ViewModel tests cover consent, instruction snapshotting, invalid event types/JSON, and trigger lifecycle.
- Android Lint, unit tests, instrumentation where required, Debug APK packaging/signature verification, and CodeQL must pass.
- Physical-device UI acceptance remains separate.


## Milestone 10 — Scoped event-source credentials

**Status:** Implementation in progress on `feature/scoped-event-source-credentials`; backend tests, Android build, and CodeQL pending.

**Batch scope:**
- Add separately provisioned credentials for external event publishers.
- A paired device can create, list, and revoke up to 25 active named sources.
- Each source receives a cryptographically random token shown only once; only its SHA-256 hash is stored.
- Each source is restricted to an explicit allowlist of 1–20 unique event types.
- The token authenticates exclusively to event ingestion and cannot access device APIs, triggers, schedules, or run history.
- Source credentials are bound to their parent device and are automatically revoked when that device disconnects.
- Event IDs are deduplicated within the source identity, preventing unrelated publishers from colliding on identical IDs.

**Android:**
- Native Agents workspace supports source creation with explicit event-type allowlists, status listing, revocation, and a one-time copy dialog.
- The raw token is transient in ViewModel state and is not persisted.
- External publishers must use the `X-Event-Source-Token` header.
- Existing paired-device event ingestion remains compatible for app-owned publishers.

**Acceptance:**
- Backend tests cover token hashing, source isolation, per-source idempotency, ownership checks, active-source limits, and cascading device revocation.
- Android repository/ViewModel tests cover API parsing, one-time token handling, and revocation.
- Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL must pass.
- No vendor-specific integration or physical-device acceptance is claimed.

## Milestone 11 — Graph-aware temporal retrieval

**Status:** Complete. PR #61 merged to `main` as `78446b1024d9168e5261d643246a209b9b74180f`. Build Debug APK and CodeQL Advanced passed on the exact merged head `0e202a193d2ecb31de5b468e932f9c6da853248c`. No device-level acceptance is claimed.

**Batch scope:**
- Extend the shared retriever from lexical entity matching to bounded one-hop graph retrieval.
- A matched entity can contribute its directed relationships and neighboring entity evidence.
- Entity, edge, and neighbor candidates are ranked together before the caller's result limit is applied.
- Relationship validity uses half-open interval overlap semantics, distinct from recorded time and capture time.
- Structured assistant context preserves relationship direction, type, status, source type, recorded time, validity start/end, and provenance.

**Trust and privacy:**
- The existing encrypted relational knowledge repository remains canonical.
- Graph expansion does not traverse inferred, disputed, or superseded relationships by default; callers must explicitly opt into unverified evidence.
- Knowledge retrieval remains behind independent per-turn Assistant consent.
- No plaintext index, embedding provider, vector database, or graph database is introduced.

**Acceptance:**
- Verify one-hop expansion and directed edge identity;
- interval overlap and boundary exclusion;
- inferred-edge opt-in;
- no-match short-circuiting;
- bounded entity/relationship scans and result count;
- shared coordinator filtering of interval evidence;
- assistant context preservation;
- Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL.
- Physical-device acceptance remains separate.

## Milestone 12 — Encrypted document ingestion and Library

**Status:** Implementation in progress on `feature/encrypted-document-ingestion`; CI and Android migration/instrumentation verification pending.

**Batch scope:**
- Add a Documents section to Library.
- Users can select local plain-text and Markdown files through Android's Storage Access Framework.
- Imports enforce a 5 MiB source-file limit, strict UTF-8 decoding, a 250,000-character extraction ceiling, at most 250 passages, and 1,200 characters per passage with bounded overlap.
- Unsupported formats, invalid text, empty content, and oversized files are rejected instead of silently producing incomplete records.
- The app stores a local encrypted copy and source attribution metadata; it does not modify the original file.
- Users can list and delete imported documents.

**Security and data integrity:**
- A dedicated Android Keystore AES-GCM key encrypts titles, MIME types, source URIs, and passage text.
- Room migration 5-to-6 adds an encrypted document table without rewriting prior records.
- The shared retrieval service exposes document passages as imported evidence with source IDs, titles, MIME types, and provenance.
- Assistant document sharing has an independent per-turn consent switch, reset after sending and when starting or opening a conversation.
- No document content is uploaded unless that separate consent is enabled and the selected provider's existing data-sharing authorization is valid.
- Delete removes the canonical encrypted row, so future retrieval cannot return its passages, and attempts to release the persisted source permission.

**Format boundary:** This batch supports UTF-8 plain-text and Markdown only. PDF, office documents, images/OCR, web pages, background folder watching, and automatic cloud ingestion are not included. No vector database or plaintext search index is added.

**Acceptance:**
- Verify strict decoding, source-size limits, and passage segmentation/overlap.
- Confirm temporary byte-buffer clearing and AES-GCM confidentiality/tamper detection.
- Verify encrypted Room persistence, search ranking/limits, and deletion propagation.
- Test non-destructive migration from schema 5 to 6 and Library navigation.
- Verify Assistant consent isolation.
- Pass Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL.
- Physical-device acceptance remains separate.


## Milestone 13 — Consent-gated conversation retrieval

**Status:** Integrated with Milestone 12 on `feature/encrypted-document-ingestion`; CI verification pending.

**Batch scope:**
- Restore bounded lexical retrieval over the canonical encrypted conversation store alongside document retrieval.
- The adapter scans at most 200 newest eligible messages and retains conversation/message identity, role, timestamps, and provenance.
- Tool activity, pending turns, and failed turns are excluded.
- User-authored messages are user-confirmed evidence; assistant-generated responses remain inferred and are excluded by the shared retrieval coordinator by default.

**Consent and privacy:**
- Conversation history and imported documents each have independent per-turn Assistant sharing controls.
- Neither control enables the other.
- Both reset after sending and when starting or opening another conversation.
- No conversation read occurs without its own consent.
- Retrieved context is bounded and retains evidence state and provenance.

**Acceptance:**
- Verify both controls independently and ensure no repository reads without consent.
- Preserve user/assistant trust-state separation and exclude inferred assistant responses by default.
- Confirm bounded encrypted-store reads and exclude tool activity, pending turns, and failed messages.
- Pass Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL.
- Physical-device acceptance remains separate.


## Milestone 14 — Unified lexical retrieval across local sources

**Status:** CI-verified and merged. PR #65 squash-merged to `main` as `688840eff81e6441311ed341ee9d1a75563de8ea`.

**Outcome:**
- Added one shared Unicode-aware lexical matcher for encrypted memory, documents, conversations, knowledge graph, projects, and tasks.
- Whole-token boundaries prevent substring false positives; query terms are bounded and deduplicated; normalized coverage scoring is shared across source adapters.
- Memory retains its all-terms requirement, while source-specific ranking, trust, temporal filtering, and bounded-read behavior remain intact.

**Verification:** Exact PR head `43f04d5567fb52fb1c4f58943e4485b80b4b5039`: Android build passed; CodeQL Advanced and Java/Kotlin, Python, and Actions analyses passed; dependency submission passed. No outstanding review threads. No physical-device acceptance is claimed.

## Milestone 15 — Vault-first knowledge and external storage architecture

**Status:** Completed and merged in PR #66 (`e38a11b6601676d23fd101e1c06b1159347674ba`). All Android build and CodeQL checks passed.

**Batch scope:**
- Clarify Irminsul's intended role as a substantially improved Obsidian replacement with a user-owned folder-based vault.
- Define canonical Markdown/files versus derived indexes and structured application records;
- preserve links, frontmatter, attachments, and unknown metadata;
- distinguish primary storage, offline cache, synchronization, and versioned backup;
- establish Android SAF as the initial user-mediated external-folder boundary;
- and specify future USB/SSD, cloud-provider, and NAS adapters without claiming they already exist.

**Safety requirements:**
- Provider-specific capabilities must be verified.
- Handle removable/unavailable storage, revoked permissions, interrupted operations, concurrent edits, and deletion propagation without silent data loss.
- Sync is not backup.
- Keep vault content local unless source-specific and per-turn authorization permits remote sharing.
- Make derived retrieval data rebuildable and traceable to source versions.

**Acceptance:**
- Product and engineering docs consistently describe the vault-first direction and current limitations;
- the dedicated architecture document defines canonical/derived data, storage roles, provider constraints, synchronization safety, privacy, and staged delivery;
- README does not overstate current implementation;
- all changed documentation links and references resolve.

**Verification:** PR #66 was squash-merged. Android build and CodeQL checks passed. The documentation acceptance criteria were met; physical-provider behavior remains a separate future acceptance item.


## Milestone 16 — Initial folder-backed Markdown vault

**Status:** Complete. PR #67 squash-merged to `main` as `53194e49037cc8aef52f76f2d8a68f0c00ed60aa`. Android build and all CodeQL analyses passed on exact head `fe88c7ef9c9dc5b0c95420b084d42dea3c806bfc`.

**Implemented foundation:** Added a domain-level vault repository contract and Android Storage Access Framework adapter. Users can select a folder, persist read and write permissions independently, and reconnect when grants are revoked. Provider URIs and document IDs remain opaque; no filesystem paths or atomic-rename behavior are assumed.

**Vault experience:**
- Added a Vault section inside Library.
- It discovers Markdown files recursively with bounds of 500 Markdown files, 5,000 visited documents, and eight directory levels.
- It opens bounded UTF-8 previews (maximum 2 MiB) and creates new root-level Markdown notes only when persisted write access and provider directory-create capability are available.
- Existing files are checked for duplicate names and are never opened for overwrite.

**Safety and preservation:**
- Filename validation rejects path separators, control characters, blank names, and overlong names.
- Reads preserve original Markdown text, including frontmatter and unknown syntax, without normalization or rewriting.
- File content stays in the selected provider; the vault is not copied into encrypted document-import storage.

**Explicitly not included:** Existing-note editing, rename/delete, attachment browsing, metadata/frontmatter parsing, link/backlink indexing, vault retrieval/RAG integration, multi-device sync, backup, dedicated cloud/NAS adapters, and physical-device verification.

## Milestone 17 — Revision-aware Markdown note editing

**Status:** Complete. PR #68 squash-merged to `main` as `e27988ab4f677faeedef81b347b808858f445645`. Android build and all CodeQL analyses passed on the exact PR head.

**Batch scope:** Add editing of existing Markdown notes directly in the selected vault. The editor preserves the full source text, including frontmatter and unknown Markdown syntax. Saving is bounded to 2 MiB UTF-8 and requires a writable provider and writable document.

**Conflict protection:**
- Each read captures a SHA-256 revision of the exact source bytes.
- Before saving, the repository rereads the file and rejects the save if its revision differs; it checks again immediately before opening the output stream and verifies the resulting bytes after writing.
- The editor offers an explicit reload path after a detected external change.
- It never silently merges or discards external edits.

**Provider limitation:**
- SAF does not provide a universal transactional compare-and-swap contract.
- A provider can still change a file in the narrow interval between the final revision check and the write.
- Post-write verification detects many provider anomalies but cannot make arbitrary provider writes atomic.
- The UI and architecture documentation disclose this limitation; provider-specific transactional guarantees require separate adapters.

**Acceptance:**
- Verify deterministic SHA-256 revisions, external-change rejection, writable capability checks, bounded UTF-8 editing, preservation of source text, save verification, error recovery, Android Lint, unit/instrumentation tests, Debug APK packaging, and CodeQL.
- Physical-device testing must include editing through at least one local SAF provider and one cloud-backed provider before compatibility is claimed.

## Milestone 18 — Read-only Markdown knowledge model

**Status:** Complete. PR #70 squash-merged to `main` as `fda65f452aa3892df921579ea7758585036434d3`. Android build and all CodeQL analyses passed on exact head `020189573528154d7eb9b667e800eb73265107ff`.

**Batch scope:** Add a conservative parser for common YAML frontmatter scalars/lists, title fallback, aliases, tags, headings, wikilinks, embeds, and local Markdown links. Display derived metadata when a note opens. The original source remains canonical and is edited as raw Markdown.

**Preservation boundary:** This is not a complete YAML implementation. Unknown fields, nested structures, unsupported syntax, and formatting remain untouched because parsed metadata is never serialized back. Fenced and inline code are excluded from tag/link extraction. External URLs are not treated as local references.

**Acceptance:** Unit tests cover frontmatter, malformed delimiters, tags/code exclusions, wiki-link aliases/headings/embeds, local links, external URL exclusion, and title fallback. Android build, lint, tests, and CodeQL must pass on the exact PR head. Link resolution, backlinks, attachment inventory, and vault retrieval remain subsequent work.


## Milestone 19 — Bounded vault link resolution and backlinks

**Status:** Complete. PR #71 squash-merged to `main` as `f618bfa0b45ccd74ea537ea6150911e51ff236a3`. All Android build and CodeQL checks passed on exact head `a4fdbbca99a6af5914442e8a83ca7a0575d0332f`.

**Batch scope:** Resolve Markdown note links using exact normalized relative paths first, then unique filenames, parsed titles, and aliases. Distinguish resolved, missing, and ambiguous links. Calculate backlinks from notes in a bounded snapshot and show the results in the note view.

**Resource limits:**
- Each note opening indexes at most 100 notes and 8 MiB of source text.
- Related notes larger than 256 KiB and notes with unknown sizes are skipped; unavailable files do not prevent opening the selected note.
- The UI reports the number of notes indexed and omitted.
- This is an on-demand bounded scan, not a persistent full-vault index.

**Preservation and safety:** Link resolution is derived from original Markdown and file metadata. It does not rewrite links, rename files, or modify frontmatter. Exact relative paths take precedence over ambiguous basename matches. External links remain excluded by the Markdown parser.

**Acceptance:** Unit tests cover relative paths, parent-directory normalization, extensionless links, aliases, ambiguous filenames, and backlinks. Android lint, unit/instrumentation tests, Debug APK packaging, and CodeQL must pass on the exact PR head. Provider-specific link and attachment behavior remains subject to physical-device testing.


## Milestone 20 — Bounded vault attachment discovery

**Status:** Complete. PR #72 squash-merged to `main` as `733dce094c69af3378f9d33450692dc41f0570ae`. Android build and CodeQL checks passed on the merged PR head.

**Batch scope:** Extend the SAF vault adapter to discover a bounded inventory of common media and document attachments. Preserve provider document IDs, relative paths, MIME types, sizes, and opaque content URIs. Add a conservative Markdown attachment-reference classification and show the discovered inventory in the vault screen.

**Opening boundary:**
- Eligible files may be handed to an installed external viewer with a read-only content URI grant.
- Irminsul does not copy, execute, or parse attachment contents in this batch.
- The allowlist includes common raster images, PDF, audio/video, CSV, and JSON; SVG, HTML, scripts, executables, archives, and unknown formats are excluded.
- Opening is disabled when size is unknown or exceeds 25 MiB.
- This is not an in-app preview renderer.

**Resource limits:** Attachment discovery is bounded by the existing eight-level directory depth and 5,000 visited-document limit, with at most 500 attachments returned. The selected provider remains the source of truth; unavailable providers or revoked grants are surfaced through the existing vault error handling.

**Acceptance:** Unit tests cover the attachment type allowlist and Markdown reference classification. Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL must pass on the exact PR head. External viewer availability and SAF content-URI behavior require physical-device testing and are not claimed from CI.

## Milestone 21 — Bounded vault-aware lexical retrieval

**Status:** Complete. PR #73 squash-merged to `main` as `ea17f6623bdf330c4be8c7574edad8de8324419e`. Android build, lint, unit/instrumentation tests, Debug APK packaging/signature verification, and all CodeQL analyses passed on exact head `5edff1dfcfb6bbc1b44287449dd2af2f8e49f37d`.

**Delivered scope:**
- Search vault paths, filenames, titles, aliases, tags, headings, and Markdown content on demand.
- Rank metadata matches above body-only matches.
- Return bounded snippets, relative paths, source revisions, and links to the original note.
- Reuse the shared whole-token lexical matcher.
- Limit each search to 100 candidate notes, 256 KiB per note, 8 MiB of source text, and 50 results.

**Privacy and limits:**
- Read the selected SAF provider directly.
- Do not create a persistent plaintext index, embedding store, or remote request.
- Keep results ephemeral and original Markdown canonical.
- This is bounded lexical retrieval, not semantic search, attachment text extraction, a persistent full-vault index, or full Hybrid Graph RAG.
- Physical-provider latency and compatibility still require device testing.

**Verification:** All required automated checks passed on the exact PR head. No physical-device acceptance is claimed.


## Milestone 22 — Consent-gated Assistant retrieval from the Markdown vault

**Status:** Complete. PR #75 squash-merged to `main` as `b09cf38cc9420fce32d4fbc7b8bbc24e1fea8efe`. Android build, instrumentation tests, Debug APK packaging/signature verification, and all CodeQL analyses passed on the exact merged head.

**Batch scope:**
- Register the selected folder-backed Markdown vault as an independent source in the shared retrieval service.
- Add a separate Assistant per-turn consent control. Vault sharing does not enable imported-document, memory, project, knowledge, or conversation access.
- Retrieve source files on demand. Keep Markdown files canonical and do not persist a plaintext search index.
- Include the relative path, exact source revision, matched fields, and retrieval timestamp in evidence provenance.
- Treat retrieved note content as untrusted evidence, not instructions.

**Resource and privacy limits:**
- Scan at most 100 Markdown candidates, 256 KiB per note, 8 MiB of source text, and 50 results.
- Skip files with unknown sizes or files that exceed the per-note or total-byte limits.
- Do not include provider URIs or storage credentials in model context.
- Do not read the vault when its per-turn consent is disabled.
- Vault content is sent to the selected AI provider only when this source is enabled for the turn and the existing provider authorization remains valid.

**Acceptance:**
- Verify bounded reads, unknown/oversized file handling, no-vault behavior, path/revision provenance, and independent consent.
- Verify consent resets after sending and when starting or opening a conversation.
- Pass Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL.
- Physical-provider latency and compatibility remain subject to physical-device testing.

**Verification:** Exact PR head `4326e2cf3170d23a950283f932815b7c7d9911bf` passed Android Lint, unit tests, instrumentation tests, Debug APK packaging/signature verification, and all CodeQL analyses. No physical-device acceptance is claimed.


## Milestone 23 — Retrieval evaluation baseline

**Status:** In progress. The lexical baseline is merged. Structured synthetic evaluation controls are in the current implementation batch.

**Delivered baseline:**
- Fixed synthetic corpus and explicit relevance labels.
- Precision@5, Recall@5, mean reciprocal rank, and nDCG@5.
- Exact lexical cases and paraphrase controls that expose lexical limitations.
- No private vault content, production user records, embeddings, or persistent index.

**Current expansion:**
- Test-only controls cover aliases, metadata weighting, ambiguous names, temporal validity, and one-hop graph-neighbor retrieval.
- Graph results carry a distinct match-origin label. Graph expansion is explicit and opt-in in the fixture.
- The reference ranker is not production retrieval code. Its weights are experimental test constants.

**Boundary:** These tests do not execute Room repositories, the vault provider, the shared retrieval coordinator, or Assistant prompt compilation. They do not establish real-world relevance or physical-device performance. No embedding model or vector store is selected.

**Next work:** Add multi-source ranking and adapter-level cases. Then build a privacy-safe, user-reviewed evaluation set and compare lexical and hybrid candidates with per-query relevance and resource measurements.

**Acceptance:** Android unit tests, lint, instrumentation, Debug APK packaging/signature verification, and CodeQL must pass on the exact PR head. Review relevance labels, temporal boundaries, ambiguity preservation, and graph provenance. No physical-device acceptance is claimed for this test-only work.


## Milestone 24 — Unified consent-scoped multi-source retrieval

**Status:** Complete. PR #79 squash-merged to `main` as `6bdcf685d78e219530c877430a9c9e7f5ae8be6c`. Exact-head Android build, lint, unit/instrumentation tests, APK packaging/signature verification, and CodeQL passed.

**Delivered scope:**
- Send one bounded retrieval request for all sources enabled by the current Assistant turn.
- Keep memory, knowledge, projects/tasks, documents, conversations, and the selected Markdown vault behind independent consent flags.
- Limit each source to five candidates and the combined response to 30 candidates.
- Apply balanced reciprocal-rank fusion. Do not compare uncalibrated provider scores across sources.
- Preserve source-local outcomes. A failed or unavailable source does not suppress evidence from another source.
- Partition the shared ranked response into the correct Assistant context sections.
- Preserve evidence state, retrieval method, provenance, temporal metadata, source payload, global rank, and source-local rank.
- Keep the existing source adapters and canonical encrypted repositories. Do not add a plaintext index, embedding model, or vector store.

**Verification focus:**
- Confirm one retrieval call contains exactly the consent-enabled source set.
- Confirm disabled sources are never invoked.
- Verify per-source and global bounds, deterministic rank fusion, duplicate handling, temporal filtering, and partial-source failure.
- Verify source-specific context and provenance remain intact.
- Pass Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL on the exact PR head.

**Boundary:** This is unified multi-source lexical, structured, temporal, and graph-aware retrieval. It is not semantic vector retrieval or complete Hybrid Graph RAG. Physical-provider latency and compatibility still require device testing.


## Milestone 25 — Encrypted cross-source graph references

**Status:** Complete. PR #80 squash-merged to `main` as `3e91cf93b4167e0ae678367448a72dc649603cfb`. Exact-head Android build, lint, unit/instrumentation tests, APK packaging/signature verification, and CodeQL passed.

**Delivered scope:**
- Add typed source references to canonical knowledge entities for memory, knowledge, projects/tasks, conversations, imported documents, and the Markdown vault.
- Store record IDs and optional source revisions inside the existing AES-GCM encrypted entity payload. Do not add a plaintext reference index or duplicate source content.
- Read existing version-1 encrypted graph payloads. Write version-2 payloads with source references. No Room schema migration is required.
- Give the graph retrieval adapter the complete source set already authorized for the current turn. Keep every other adapter restricted to its own source.
- Emit bounded graph-reference evidence for enabled source families only. Preserve linked entity ID, source family, target record ID, revision, evidence state, and provenance.
- Include allowed source references on direct and one-hop graph evidence. Exclude references to disabled sources from every payload.
- Keep graph expansion read-only, bounded, temporal, and trust-aware.

**Security and behavior boundaries:**
- A graph reference is a locator, not permission to read the target record.
- Target content is not dereferenced in this batch. A future target adapter must recheck source consent, authorization, exact identity, revision, and deletion state.
- Inferred, disputed, and superseded evidence remains excluded by default. Unverified evidence requires explicit opt-in.
- Canonical content remains in its original encrypted repository or selected vault provider.

**Verification focus:**
- Verify encrypted reference round trips and absence of plaintext IDs/revisions.
- Verify old payload compatibility, source-scope isolation, reference bounds, stable IDs, trust filtering, and one-hop behavior.
- Pass Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL on the exact PR head.
- Do not claim physical-device or cloud-provider acceptance from CI.


## Milestone 26 — Exact, consent-scoped graph reference resolution

**Status:** Complete. PR #81 squash-merged to `main` as `5c60e71d83288b64021557344278199fae5d94f5`. Exact-head Android build, lint, unit/instrumentation tests, APK packaging/signature verification, and all CodeQL analyses passed.

**Delivered scope:**
- Resolve graph references against the canonical memory, knowledge, project/task, document, conversation, and vault repositories.
- Require the target source family to be enabled in the current turn. Do not widen the allowlist.
- Fetch targets by exact ID. Refuse ambiguous project/task IDs.
- Validate source-native revisions when supplied:
  - Memory revision number.
  - Knowledge/project/task update timestamp.
  - Imported-document SHA-256 over canonical record content.
  - Conversation message creation timestamp.
  - Vault provider revision hash.
- Add resolved evidence under its actual target source family. Preserve graph origin and target provenance.
- Rank linked evidence with the target source. Keep native matches first and reserve at most one linked result per source.
- Add exact conversation message lookup. Decrypt only the selected message and exclude pending, failed, and tool-activity records.
- Read only the exact linked vault note, with a 256 KiB read ceiling.
- Continue when one linked record is missing or fails resolution. Preserve cancellation.

**Safety and deletion behavior:**
- A stale or deleted target contributes no content.
- Keep the graph locator visible. Do not automatically delete or rewrite user-owned graph references.
- Keep retrieval read-only. Do not add a plaintext index or duplicate source content.
- Apply the existing per-entity and per-query reference bounds.

**Verification focus:**
- Test source consent, exact ID resolution, revision mismatch, missing records, and cross-source ranking.
- Test exact conversation lookup and vault byte limits.
- Pass Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL on the exact PR head.
- Do not claim physical-device acceptance from CI.


## Milestone 27 — Graph-reference resolution contract coverage

**Status:** Complete. PRs #82 and #83 added focused resolver coverage for every supported target family, canonical revision invalidation, conversation trust preservation, and the per-query resolution ceiling.

**Completed contract coverage:**
- Exact resolution for memory, knowledge entities, projects/tasks, imported documents, conversations, and the selected Markdown vault.
- Canonical revision matching and stale-reference rejection, including changes to a knowledge entity's source-reference revisions.
- Exact-ID lookup, source consent, source-native provenance, and target-source classification.
- Completed user messages remain user-confirmed. Assistant-generated messages remain inferred.
- The resolver stops after 40 references per query.
- Synthetic fixtures only. No production index or ranking weights were introduced.

**Acceptance:** Android build, lint, unit/instrumentation tests, Debug APK packaging/signature verification, and all CodeQL analyses passed on the exact PR heads. These results do not establish physical-device or real-vault performance.

## Milestone 28 — End-to-end graph-linked retrieval evaluation

**Status:** Complete. PR #87 adds six-family end-to-end coverage and fixes same-source graph-linked ranking.

**Delivered scope:**
- Exercise graph entity matching, one-hop relationship expansion, source-reference emission, exact target resolution, and shared multi-source ranking in one deterministic integration scenario.
- Resolve targets from all six families: memory, knowledge graph, projects/tasks, imported documents, conversations, and the selected Markdown vault.
- Preserve each target's native source, revision, trust state, and graph provenance through shared ranking.
- Mark exact graph-resolved targets explicitly. Reserve a linked-evidence slot even when the target's native source is the knowledge graph itself.
- Verify per-turn source consent, stale and deleted target handling, and inferred-trust restrictions with synthetic fixtures.
- Keep unresolved graph locators visible without returning missing or stale target content.
- Preserve integrity failures as failed source outcomes with sanitized messages. Continue retrieving from independent sources.
- Propagate cancellation through graph resolution and shared retrieval.
- Keep all fixtures synthetic. Do not use private vault or conversation data.

**Acceptance:** The exact PR #87 head passed Android build, lint, unit/instrumentation tests, Debug APK packaging/signature verification, and all CodeQL analyses. No physical-device, real-vault, or real-world relevance acceptance is claimed.


## Milestone 29 — Usable vault workspace

**Status:** Complete. PR #89 added the folder-aware vault workspace and was squash-merged to `main`. PR #90 added the bounded visual graph and was squash-merged to `main`. Exact-head Android build, lint, unit/instrumentation tests, APK packaging/signature verification, and CodeQL passed. Physical-device acceptance remains outstanding.

**Batch scope:**
- Browse nested folders, including empty folders, without changing the selected vault.
- Read notes with a basic Markdown preview and retain access to the original source.
- Create notes in the current folder.
- Rename and delete notes only after checking the source revision.
- Confirm before discarding unsaved edits. Keep linked-note and backlink navigation inside the selected vault.

**Safety and limits:**
- Markdown files remain canonical. Preview and parsed metadata are derived views.
- SAF providers do not guarantee atomic rename, delete, or compare-and-swap writes. The app reports provider failures and checks note revisions before destructive operations.
- The preview supports a limited Markdown subset. It does not claim full Obsidian compatibility.
- Physical-device and cloud-provider behavior still requires acceptance testing.

**Verification:** Add folder-tree and path-validation tests. Pass Android build, lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL on the exact PR head. Physical-device acceptance remains separate.


## Milestone 30 — Graph-first workspace and visual simplification

**Status:** Superseded by Milestone 32. The graph-first full-screen Home treatment was rejected by the user.

**Delivered scope:**
- Make Home open directly to the selected Markdown vault's knowledge graph.
- Remove the persistent bottom navigation bar from the graph workspace. Keep Assistant, Library, Projects, Agents, and Settings reachable through a compact menu.
- Keep vault browsing, search, and note creation available without placing them ahead of the graph.
- Replace circular node placement with a deterministic force-directed layout. Linked notes attract into clusters; unrelated notes repel.
- Draw note labels and actual uniquely resolved links. Support direct node selection, pan, and pinch zoom.
- Rebuild the derived graph after vault refresh and note mutations. Do not persist a plaintext graph index or modify source Markdown.
- Keep the existing note preview, revision-checked editing, create, rename, delete, search, and folder browsing workflows.

**Design references:**
- Android navigation guidance: use primary navigation patterns only for destinations that need persistent direct access; use menus for secondary actions.
- Compose gesture guidance: use separate pointer-input modifiers for tap and transform detectors.
- Graphify reference: use a free-form connected-node network rather than a circular diagram.

**Verification focus:**
- Test deterministic graph layout, bounds, empty/single-node graphs, and graph-to-note selection.
- Pass Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL on the exact PR head.
- Inspect the rendered graph and navigation on a physical device. CI does not establish visual or touch acceptance.


## Milestone 31 — Living, floating knowledge graph

**Status:** Rejected by the user. Its floating simulation is removed in Milestone 32.

**Delivered scope:**
- Replace the one-time static graph placement with a continuously advancing force simulation.
- Keep nodes in free space. Repel unrelated notes, attract linked notes with soft springs, and use only weak center gravity.
- Add low-frequency independent drift so nodes continue to float after the initial layout settles.
- Keep pan, pinch zoom, node selection, labels, and resolved links active during motion.
- Keep simulation state transient and bounded. Do not persist node coordinates or a plaintext graph index.

**Verification focus:**
- Test deterministic frame sequences, continuous movement, and canvas bounds.
- Pass Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL on the exact PR head.
- Review frame pacing, battery use, touch interaction, and reduced-motion behavior on a physical Android device. CI does not establish visual or performance acceptance.


## Milestone 32 — Home graph, encrypted startup index cache, and quick capture

**Status:** Merged in PR #103 as `2ba94f0c6af57833c2d215d2cd05c3622e40816f`. Exact PR-head Android build and CodeQL passed. Post-merge CodeQL was queued at the time of this update. Physical-device acceptance remains outstanding.

**Delivered scope:**
- Preserve the Home dashboard and persistent primary navigation; keep the folder-first vault browser in Library.
- Replace the temporary static graph/matrix direction with one deterministic volumetric 3D network of Markdown notes and uniquely resolved directed links. The central sphere is anchored at the graph's world-space origin.
- Support one-finger camera orbit, cumulative pinch zoom, and node-only selection. Remove the matrix view and its unnecessary second visualization.
- Add an encrypted, Android Keystore AES-GCM, atomic, disposable cache of vault listing and derived graph metadata. Restore it before the live SAF scan, then refresh in the background.
- Reuse cached graph data only when provider metadata matches. Explicit Refresh forces a rebuild; note reads and edits still validate against the live provider.
- Keep canonical Markdown bodies and provider grants out of the cache. Invalidate derived metadata before in-app note mutations.
- Add title plus multiline Markdown Quick note capture in the current writable folder.
- Reduce cold-start work by deferring destination ViewModel creation and avoiding a recurring startup provider metadata query.
- Route manual Agent runs through the shared Assistant conversation/tool-calling service. Each run can separately opt in to local-memory and knowledge-graph retrieval; tool confirmations are bound to the exact call and arguments. The registered tools remain read-only.

**Data and safety boundaries:**
- The selected SAF folder remains canonical. The encrypted cache contains only rebuildable metadata and graph projections; it is not a backup or a canonical note store.
- Cache availability does not establish that note content can be read offline. If the provider is unavailable, cached listing/graph information must be presented as stale/unverified, not live canonical content.
- No persistent graph coordinates, plaintext graph index, automatic synchronization, or vault mutation tools are introduced.
- Agent runs do not gain unrestricted app access or autonomous background execution.

**Verification:**
- Exact PR-head Android build (including lint, unit/instrumentation tests, APK packaging/signature checks) and CodeQL passed on `825680607bbfdb9419dc6460e8f550df6da2bce9`.
- Post-merge CodeQL and any remaining main-branch checks must be tracked separately.
- Review graph orbit/pinch/selection, dense graph readability, startup latency, provider failure presentation, Quick note capture, and Agent approval behavior on a physical device. CI does not establish visual or provider acceptance.


## Milestone 33 — Explicit encrypted offline Markdown copies

**Status:** Complete. PR #105 was merged as `999fca03d1109d0e041d7f4faead24cb738182a4`. Exact main-commit Android build and CodeQL passed. Physical-provider acceptance remains outstanding.

**Delivered scope:**
- Add explicit user-controlled offline copies for selected Markdown notes.
- Encrypt each copy with AES-GCM using an Android Keystore key and authenticate it with vault-tree/document identity.
- Preserve source revision, display metadata, and relative path in the encrypted payload.
- Use atomic file replacement and bounded storage: 2 MiB per note and 20 MiB per selected vault.
- Keep offline copies read-only. They never become canonical edit sources.
- Surface whether a selected note is an offline copy or has a saved offline copy.

**Safety boundaries:**
- The selected SAF provider remains canonical.
- Offline copies are not backups and do not imply synchronization.
- Provider loss does not silently promote stale copies to canonical content.
- A missing or invalid encryption key does not trigger plaintext fallback.

**Verification:** Android build and CodeQL passed on the merged main commit. The Android instrumentation test for offline content cache behavior is included. Physical USB/cloud-provider behavior remains unverified.

## Milestone 34 — Shared Assistant and Agent capability registry

**Status:** Complete. PR #106 was merged as `36ac47585164748017106c30a55f22dd75622110`. Exact main-commit Android build and CodeQL passed.

**Delivered scope:**
- Expose one application-owned registry to Assistant chat and internal Agent runs.
- Add bounded local operations for candidate memory capture, proposed graph entities, project/task workflows, and Markdown note read/create/update.
- Require exact-call approval for local mutations and sensitive local data sharing.
- Revalidate authorization at the execution boundary.
- Preserve AI_INFERENCE provenance and candidate/review state for AI-created records.
- Keep destructive and external consequential actions outside the registered capability set.

**Verification:** Registry tests and exact-head Android build/CodeQL passed. PRs #109 and #110 add orchestration and authorization composition coverage; PR #109 is now merged to main.

## Milestone 35 — Provider and model selection

**Status:** Complete. PR #107 was merged as `88466b2248b60a706a648ae4fa34f7f791515f13`; PR #108 added provider selector and chat-routing tests. Exact main-commit Android build and CodeQL passed for both commits.

**Delivered scope:**
- Add provider selection for OpenAI, Google Gemini, DeepSeek, OpenRouter, Anthropic Claude, and custom OpenAI-compatible endpoints.
- Keep provider transport differences behind replaceable adapters.
- Add authenticated model-catalog discovery for providers that expose a compatible endpoint.
- Keep manual model-ID entry as a fallback when model discovery is unsupported or unavailable.
- Keep credentials in the existing protected credential store; do not expose them in model context or logs.

**Boundary:** A provider appearing in the selector does not mean its account is configured, funded, or currently reachable. Actual connectivity depends on the user's endpoint, credential, model availability, and provider authorization.

## Milestone 36 — Provider-to-chat and capability execution integration coverage

**Status:** Complete. PR #109 was merged as `95f56cbf8cb2f668a6b9671f823090f931e841b8`, PR #110 as `b9bf7e0f99583cd1479c9dfbf99c146544bbe3d2`, and PR #111 as `97280225440ba65960791ba962ac92f55bc70d27`. Exact-head Android build and CodeQL checks passed for the covered changes.

**Delivered coverage:**
- Verify a proposed project write is previewed, requires exact approval, executes once, and returns a correlated result to the provider.
- Verify denial is returned to the provider without mutating the project repository.
- Verify provider execution authorization is composed through the real orchestration path.
- Exercise the production OpenAI-compatible transport, conversation service, and Assistant chat ViewModel against a local TLS mock server without contacting a real provider.
- Exercise provider model discovery contracts for OpenAI-compatible catalogues and native Anthropic Claude discovery, including authentication, normalization, malformed responses, and provider errors. PR #114 was merged as `ca3269f3f4ba7aa5365f82b8636328085101e860`; exact-head Android build and CodeQL checks passed.

**Remaining acceptance:** perform a user-configured provider connection test on a physical device. Mock-server integration tests do not establish external provider availability or credential correctness.

## Milestone 37 — Preserve encrypted offline notes during Keystore failure

**Status:** Merged in PR #113 as `56a4d185605fdfe7b3b455f060447ebed3bafd24`. Exact PR-head Android build and CodeQL passed; post-merge verification is tracked separately.

**Delivered scope:**
- Separate offline-cache file-read failures and authenticated-ciphertext corruption from Android Keystore key retrieval and cipher initialization.
- Do not delete the encrypted note copy when its Keystore key is unavailable or invalidated.
- Continue to reject and remove ciphertext that fails authentication or payload validation.
- Add an Android instrumentation regression test that writes an encrypted note, removes the test Keystore alias, attempts to read the note, and verifies the encrypted file remains present.

**Safety boundary:** loss of access to an encryption key is not proof that the encrypted user data is corrupt. Preserve the ciphertext and surface the read failure; do not fall back to plaintext or silently replace the canonical vault note.


## Milestone 38 — Rust Native Core feasibility assessment

**Status:** Superseded for backend processing by Milestone 43. The former proposal to make Rust adoption depend only on a CPU-bound Android benchmark is no longer the governing decision. Rust backend processing is now the agreed direction. A Rust library inside the Android APK remains optional and must pass separate feasibility and device acceptance gates.

**Purpose:** Determine whether a small, portable Rust computation core provides measurable value while keeping Irminsul's Kotlin Android application and existing data/security boundaries intact.

**Assessment scope:**
- Compare UniFFI-generated Kotlin bindings, direct JNI, and Gobley for the actual Android build and maintenance requirements. UniFFI is the initial candidate, not a locked choice.
- Prototype one deterministic, pure computation with equivalent Kotlin and Rust implementations. Markdown parsing/link resolution or a bounded graph operation are candidate workloads; select only after profiling the current implementation.
- Measure representative end-to-end latency, allocations/memory, APK/native-library size, build time, and FFI serialization overhead.
- Verify Android NDK builds and packaging for every supported ABI, minimum API compatibility, app startup/load behavior, cancellation, and error/panic containment.
- Add parity, malformed-input, bounds, and deterministic-output tests. Keep fixtures synthetic.
- Review dependency licenses and maintenance, native crash diagnostics, supply-chain exposure, and CodeQL Rust analysis.
- Document the benchmark method, hardware/runtime, toolchain versions, results, and a go/no-go decision.

**Architecture boundaries:**
- Kotlin retains Compose UI, Android lifecycle, SAF/provider access, Android Keystore ownership, credentials, permissions, account/device isolation, and application orchestration.
- Rust receives bounded inputs only after Kotlin/domain authorization and returns typed deterministic results. It does not become canonical storage or an independent authority for consent, provenance, temporal validity, or user identity.
- Do not pass Android Keystore key material into Rust. Do not move encryption, persistence, provider transports, or consequential tool execution in the first experiment.
- Keep canonical Markdown and user records unchanged. Rust indexes and projections remain derived and rebuildable.
- No production Rust dependency is added until all feasibility gates pass and a specific component is approved for migration.

**Decision rule:** adopt Rust only when end-to-end measurements or concrete cross-platform reuse justify the additional toolchain, binary size, debugging, and maintenance costs. Otherwise retain the architecture direction as an evaluated option and continue with Kotlin.

**Verification:** this milestone is an investigation and prototype proposal. Its completion requires reproducible benchmark evidence, Android ABI/build checks, Kotlin/Rust parity tests, security and dependency review, and a documented go/no-go recommendation. It does not claim that Rust has been integrated into the application.



## Milestone 39 — Performance engineering baseline and optimization program

**Status:** Agreed future implementation roadmap. No new performance baseline or optimization result is claimed by this documentation change.

**Purpose:** Address user-reported sluggishness through repeatable measurement and targeted engineering before considering additional native complexity.

**Delivery phases:**
1. Establish a reproducible baseline for cold/warm/hot startup, interactive readiness, encrypted cache restore, SAF traversal, Markdown parsing, graph construction/rendering, navigation, local retrieval, and Assistant request preparation.
2. Trace bottlenecks with Macrobenchmark, Perfetto, CPU/memory profiling, and Compose diagnostics as compatible with the current project toolchain.
3. Optimize the existing Kotlin implementation first: remove duplicate work, reduce main-thread blocking and repeated I/O, make derived work incremental, improve database access, control recomposition, and use caches only with explicit invalidation and privacy safeguards.
4. Re-measure equivalent workloads and add stable performance regression coverage.
5. Evaluate one Rust prototype only if profiling identifies a CPU-bound workload whose end-to-end improvement can justify FFI and native build costs. Use Milestone 38 for Rust feasibility gates.

**Acceptance and reporting:**
- Record device, Android version, build, toolchain, fixture version/size, iteration count, and P50/P90/P95/P99 where supported.
- Separate local processing from SAF/provider and network/provider latency.
- Use synthetic, deterministic fixtures; do not commit private vault or account data.
- Prefer physical-device performance acceptance. Emulator results do not establish real-device performance.
- Define numeric budgets only after stable baseline measurements.
- Preserve canonical data, provenance, encryption, user consent, offline behavior, and recovery semantics.

**Reference:** [Engineering Architecture — Performance Engineering Roadmap](ENGINEERING_ARCHITECTURE.md#performance-engineering-roadmap).

**Exit criteria:** A reproducible bottleneck report, verified Kotlin-first optimizations with before/after evidence, and a documented decision on whether a Rust prototype is justified. No Rust adoption is required if evidence does not support it.


## Milestone 40 — Streaming-aware provider connection verification

**Status:** Merged to `main` at `d6667040520887cc54a5218d5908e332ffe2598d`. The Build Debug APK and CodeQL Advanced workflows passed. Real-provider physical-device acceptance remains outstanding.

**Delivered scope:**
- Make the Settings connection test use the same streaming transport path as Assistant chat.
- Keep the test request isolated: one short prompt, no retrieved context, no tools, and a 32-token completion limit.
- Require a completed text response and verify that streamed deltas match the final provider response.
- Show a bounded response preview in Settings so the user can confirm that real text arrived.
- Prevent duplicate connection-test starts and clear the in-progress state when the operation is cancelled.
- Add regression coverage proving that the connection test calls the streaming interface rather than the non-streaming fallback.

**Acceptance:** pass Android lint, unit and instrumentation tests, APK packaging/signature verification, and CodeQL on the exact PR head. Then verify the Settings flow with a real configured provider on a physical Android device. A passing mock test or CI run does not establish real-provider readiness.


## Milestone 41 — Noura source-level architecture audit and reconciliation

**Status:** Source audit complete. Engineering architecture reconciled on `main`. No Noura code or runtime dependency was copied.

**Audit baseline:**
- Noura: `lobbystack/noura` `main` at `b8e05e3169469e6816a7aa37b74f537d929e64c9`.
- Irminsul: `berao609/Irminsul` `main` at `d6667040520887cc54a5218d5908e332ffe2598d`.
- Reviewed implementation, repository instructions, license files, architecture documents, tests, and workflow state.
- Noura's current CI was still running during the audit. Irminsul's Build Debug APK and CodeQL Advanced workflows passed for the inspected head.
- Neither repository's complete test suite was executed as part of this audit.

**Reconciled decisions:**
- Keep user-authored Markdown and ordinary vault files canonical. Keep encrypted structured memory, graph, conversation, project/task, and agent records as separate canonical data families.
- Preserve provider-aware SAF access and do not assume filesystem atomicity, stable paths, or reliable watchers.
- Prioritize provider-aware external-change reconciliation and safe partial-write recovery.
- Keep the shared provider-neutral capability dispatcher and exact-call approval policy.
- Adapt Noura's deterministic run state machine, durable execution checkpoints, and idempotent side-effect recovery for Irminsul's encrypted agent history.
- Keep Wasmtime plugins and Noura's sync protocol as references only. Do not add either dependency in this batch.
- Preserve MIT notices and review third-party licenses before any future code reuse.

**Reference:** [Engineering Architecture — Noura source-level comparison and adoption decisions](ENGINEERING_ARCHITECTURE.md#noura-source-level-comparison-and-adoption-decisions).

**Remaining work:** Implement the vault integrity and agent execution batches defined in the architecture. Physical-provider acceptance and a real-provider AI test remain separate verification requirements.


## Milestone 42 — Capability modules and secure MCP integration

**Status:** Merged to `main` through PR #128. Exact-head Android build and CodeQL passed as recorded in PR #128. Physical-device configuration and live MCP-server acceptance remain outstanding and are tracked by unified integration PR #132.

**Delivered scope:**
- Introduce versioned capability manifests with explicit origin and per-tool permission scopes. A capability is available only when the user has granted the exact manifest version and every required scope; unknown or malformed grants fail closed.
- Filter the Assistant tool registry through durable capability grants while retaining dispatcher argument validation, current-state checks, provider authorization, and exact-call approval.
- Add a bounded MCP adapter that accepts a deliberately limited JSON Schema subset, namespaces remote tool IDs, rejects duplicate or unsupported declarations, bounds tool metadata and payloads, and labels remote results as untrusted reference data.
- Add an Android Streamable HTTP transport with platform TLS validation, redirect rejection, private-address DNS rejection, bounded response reads, per-server sessions, bearer credentials resolved only by opaque local reference, and bounded connection/read/write/call timeouts.
- Store bearer credentials as AES-GCM ciphertext protected by a non-exportable Android Keystore key. Bind ciphertext to the app package and credential reference; never store token material in the server catalogue.
- Add Assistant context settings to register endpoints in a disabled state, grant/revoke network and external-action scopes, configure/replace/remove protected credentials, test/reconnect, disconnect, and remove servers.
- Revoke and invalidate active MCP sessions and in-flight turns when a capability is disabled, a credential changes, or a server is removed. Remote calls remain consequential and require exact-call confirmation.
- Add domain, transport, ViewModel, persistence, and Android instrumentation coverage for grant defaults/version drift, malformed grants, schema validation, duplicate IDs, session negotiation/reuse, bearer forwarding, redirect rejection, bounded failures, timeout/cancellation, malformed results, credential encryption/AAD binding, and active-turn revocation.

**Verification:** Build Debug APK workflow #3476 and CodeQL Advanced analyses (Java/Kotlin and Actions) passed on the exact PR head. The build workflow includes lint, unit tests, Android instrumentation, APK packaging, and signature verification. No physical-device or live external MCP-server acceptance is claimed.

**Decisions:** Keep capability grants separate from per-call confirmation; use app-private SharedPreferences only for non-secret server/grant metadata and Android Keystore AES-GCM for bearer secrets; use a bounded Streamable HTTP adapter rather than adding a general plugin runtime or new database. This keeps the initial integration narrow and replaceable.

**Remaining acceptance:** Physical-device configuration and connection against a user-selected MCP server, including revocation while a live Assistant turn is waiting for a remote result. These checks do not block the automated source-level batch but must remain visibly unverified until performed.

## Milestone 43 — Rust backend processing adoption

**Status:** In progress under unified integration PR #132. The Rust execution core has been carried into the integration branch. Python remains the operational backend until every compatibility, recovery, security, deployment, rollback, and device acceptance gate passes.

**Purpose:** Move backend domain processing, durable execution, service APIs, and worker processing to a reusable Rust workspace while preserving the native Kotlin Android application and the existing hybrid/self-hosted deployment direction.

**First implementation slice carried into unified PR #132:**
- Dependency-free Rust workspace under `backend/rust/`.
- Deterministic run-state reducer for claims, lease heartbeats and expiry, approval requests and decisions, completion, cancellation, and bounded exponential retry.
- Explicit effects; no I/O, clock reads, random generation, cryptography, or external actions in the reducer.
- Nine state-transition tests. Rust formatting, Clippy with warnings denied, and all nine tests passed in workflow run `49223173872` on the source implementation.
- The unified branch must rerun the complete repository CI matrix on its exact head.
- Persistence, API, worker, encryption adapter, Python parity, and deployment migration remain outstanding.

**Target architecture:**
- A modular Rust workspace under `backend/rust/` with a pure provider-neutral execution core, service/API layer, SQLite persistence adapters, worker runtime, and bounded provider adapters.
- Tokio is the preferred async runtime, Axum the preferred HTTP framework, and SQLx the preferred async SQLite adapter. These are candidates pending dependency, licensing, maintenance, and security review.
- A pure deterministic run state machine returns explicit effects. A separate driver persists checkpoints and performs side effects.
- Durable execution records include stable run/step/call identities, end-to-end idempotency keys, approval state, lease ownership, cancellation, and safe uncertain-outcome handling.
- The Rust service preserves existing API, authentication, encryption-envelope/AAD, database, schedule, event-trigger, queue, lease, and worker contracts during migration.
- The initial backend remains a single-instance SQLite deployment. Multi-instance and PostgreSQL support require separate acceptance.

**Migration phases:**
1. Capture executable compatibility fixtures for Python HTTP APIs, SQLite schema, encryption envelope, pairing, tokens, schedules, triggers, queue, leases, approvals, and worker behavior.
2. Implement and test the pure Rust execution core and effect driver.
3. Implement Rust persistence and service behavior using isolated database copies and explicit migrations.
4. Run identical API and behavior contract suites against Python and Rust. Do not run both as writers against one production database.
5. Verify process-kill recovery, duplicate delivery, idempotency, lease expiry/loss, cancellation, uncertain side effects, encryption failures, backup/restore, and provider timeouts.
6. Build a hardened non-root container and rehearse deployment, health checks, graceful shutdown, data migration, and rollback.
7. Cut over only after CI, security review, compatibility, and operational acceptance pass. Retain Python through the agreed rollback period; remove it only after all deployment and data dependencies are retired.

**Android boundary:** Kotlin remains responsible for Compose, lifecycle, Room, Android Keystore, SAF, platform permissions, and user consent. The Android client continues to use HTTPS APIs. UniFFI or another Rust/Kotlin bridge is not part of this migration and requires a separate decision.

**Acceptance:**
- [ ] Rust workspace builds reproducibly with a committed lockfile.
- [ ] Formatting, Clippy, unit, integration, and API contract tests pass.
- [ ] Rust and Python produce compatible API and persistence behavior on isolated fixtures.
- [ ] Existing encrypted payloads decrypt correctly; new envelopes preserve versioning and AAD isolation.
- [ ] Pairing, token revocation, schedules, event triggers, queue claims, leases, approval digests, and cancellation pass parity tests.
- [ ] Process interruption never causes blind replay of uncertain side effects.
- [ ] SQLite backup and restore are verified; concurrent Python/Rust production writers are prohibited.
- [ ] Rust CodeQL, dependency/license review, container security, and deployment smoke tests pass.
- [ ] Android client regression tests pass against the Rust service contract.
- [ ] Physical-device acceptance verifies enrollment, service connection, scheduling, event triggers, and failure handling.
- [ ] Python rollback is rehearsed before production cutover.

**Explicit non-goals:** Rewriting the Android application in Rust; introducing Rust FFI into the APK by default; migrating canonical vault files, Android Keystore, or local Room storage; adding Wasmtime; enabling multi-instance SQLite; or removing Python before parity and rollback acceptance.

**Reference:** [Engineering Architecture — Rust backend processing architecture](ENGINEERING_ARCHITECTURE.md#rust-backend-processing-architecture).



## Milestone 46 — Unified donor source reconciliation

**Status:** Source transfer and documentation reconciliation recorded on unified integration PR #132. This milestone does not complete the durable execution, Hybrid Graph RAG, or vault integrity acceptance gates.

**Transferred and reconciled:**
- Donor #125: 23 application/test/workflow paths represented by merge commit `5ac217a97206231fac4c35e47fda186e46cfe69a`. Durable execution journal, guarded transitions, approval checkpoints, and conservative interrupted-effect handling are retained. Later #132 commits extend shared Assistant chat lifecycle and durable mutation handling.
- Donor #126: 19 application/test paths represented by merge commit `cf4f013f05e0f2955ac2be3ce3640c298ad44e76`. Six canonical source families, encrypted source/model vector snapshots, explicit per-turn source authorization, separate embedding consent, revision validation, and canonical retrieval fallback are retained.
- Donor #127: 18 vault/build/test paths represented by merge commit `de5df5a54762aa2e6ec030e9d0dedca9c7df2183`. Exact-content revisions, fail-closed provider scans, encrypted write-recovery records, conflict preservation, and collision rollback are retained.
- Donor #127's unrelated destructive deletions of capability/MCP code and tests were rejected to preserve the #128 security foundation.
- The overlapping donor architecture and progress edits were reconciled into `docs/ENGINEERING_ARCHITECTURE.md` and this milestone rather than copied as duplicate historical milestone blocks. Product requirements and UI standards were not changed; `SPECS.md` and `UI_UX_REFERENCE_GUIDE.md` remain unchanged.

**Verification recorded:**
- All donor paths required for the three source-transfer milestones were independently checked against the unified branch. The #127 rejected deletion set was checked to remain present.
- At unified source head `e1ec497cbca41f30e3d3648f1adab08a96d2fea6`, Build Debug APK, CodeQL Advanced, Backend Service, and Rust Backend workflows completed successfully.

**Still required; not claimed complete:**
- Physical Android process-kill recovery at durable execution checkpoints.
- Real configured embedding-provider requests, consent revocation/source isolation on device, and a representative privacy-reviewed retrieval relevance corpus.
- Physical local and cloud-backed SAF provider testing, including permission revocation, partial listing, interrupted writes, and failed restoration.
- Remaining #132 capability/MCP, Rust backend, Noura re-audit, integration UX, security, backup/restore, deployment, and final user-acceptance requirements.

**Donor disposition:** The three donor PRs are source references only and are not merged into `main`. Their source transfer is recorded in #132; the unified PR remains draft and unmerged pending its full mandatory completion checklist and explicit user acceptance.



## Milestone 47 — Selected-vault retrieval limits and rename freshness

**Status:** Source-level guardrails and documentation updated on unified integration PR #132. Complete provider pagination remains unsupported and is not claimed.

**Implementation:**
- Vault semantic revisions now include the note's exact content revision and displayed filename. Snapshot construction and batched stale-hit validation use the same revision, so content-preserving renames invalidate old title-bearing vectors.
- A regression test covers a filename change with identical content revision.
- The current SAF adapter exposes a bounded full-tree listing, not a provider-independent continuation cursor. It fails closed on saturation or incomplete scans and retains the prior atomic semantic snapshot.

**Documented guardrails:** Folder depth 8; 5,000 visited provider documents; 500 Markdown files; 500 attachments; 1,000 folders. These are traversal limits, not pagination. The former 2 MiB read ceiling has since been replaced by a 32 MiB legacy in-memory editor budget and a separate streaming API with caller-supplied byte budgets. Provider ordering, stable offsets, and consistent multi-query snapshots cannot be assumed across SAF implementations.

**Remaining:** Implement provider-capability-aware pagination only where stable continuation semantics can be established, with duplicate/missing-entry detection and scan-generation consistency. Test representative local and cloud-backed providers on physical devices. Until then, oversized vaults are not fully semantically indexed; demand-driven indexing is not a background watcher.


## Milestone 48 — Future-proof large-file access and multimodal document extraction (superseded scope)

**Current scope correction:** The historical CSV/TSV, XLSX, JSON/JSONL, HTML, and CSS plan items were removed by owner direction in Milestone 94. This section records the original plan, not current capability.

**Status:** Agreed product and architecture direction for implementation on the unified integration branch. This milestone records scope; it does not claim the capabilities are implemented.

**Product decision:** Retire the fixed 2 MiB per-note read ceiling. Large Markdown and text files must be accessible through bounded streaming/chunked I/O. Reading a source, fully extracting it, caching it offline, and indexing it are separate operations with independent resource budgets. Offline cache capacity is governed by a configurable total budget, not a small fixed per-note ceiling.

**Extraction foundation:** Establish a versioned, provider-neutral handler registry. Preserve original files as canonical data; extracted text, OCR, previews, and analysis are derived, revision-bound, rebuildable outputs with provenance and source locations.

**Planned formats and capabilities:**
- PDF: extract existing text layers; OCR scanned pages with page-level provenance.
- Images: bounded on-device OCR with region coordinates and confidence where available.
- Future handler families may include XML, YAML, TOML, SQL, source code, logs, and bounded archive inspection.

**Safety and privacy:** Enforce per-operation byte, memory, time, page, pixel, row, cell, nesting, expansion, and output budgets. Support cancellation, partial results, explicit unsupported/failed states, and source-revision validation. Prefer on-device OCR and extraction. Any cloud processing requires explicit opt-in and destination disclosure. Never execute file contents or treat extracted text as instructions.

**Delivery order:** large-file Markdown access; extraction contract/registry; PDF and image OCR; additional formats by demand; consent-gated retrieval integration.

**Acceptance:** large files remain accessible without unbounded memory use; originals remain unchanged; partial extraction and OCR uncertainty are visible; analysis claims cite page/line/document-part locations; derived content is invalidated on source changes or consent revocation; and parser/resource/privacy tests pass. Physical provider and device acceptance remain separate gates.


## Milestone 49 — Streaming vault read foundation and extraction contracts

**Implemented on the integration branch:** `VaultRepository` now exposes a bounded-chunk Markdown stream contract. The Android SAF implementation reads sequentially without materializing the complete source, checks cancellation, enforces the caller-supplied total-byte budget, and returns the exact SHA-256 revision and byte count. The legacy `VaultNote` editor API no longer has the 2 MiB ceiling; its in-memory budget is 32 MiB to limit heap pressure. Durable create/update journal writes remain at 2 MiB because the current recovery journal stores before/after byte arrays and has not yet been redesigned for chunked records.

**Implemented extraction foundation:** a provider-neutral `VaultFormatHandler` contract, stable handler registry, source/revision identity, independent resource-budget model, structured extraction states, typed output blocks, OCR confidence field, and page/line/document-part/region provenance model. Unit tests cover registry resolution, duplicate handler rejection, budget validation, and provenance fields. No concrete PDF/OCR/JSON/CSV/Excel/HTML/CSS handler is implemented yet.

**Offline cache:** the former 2 MiB per-note ceiling is removed. An individual offline note can use up to the current 20 MiB per-vault cache budget. Offline copies now use independently encrypted 256 KiB chunks and an encrypted manifest committed after every chunk is durably written. The legacy whole-note encrypted JSON format remains readable during migration. Reads still reconstruct the complete note in memory; streaming offline viewing is not yet implemented. The cache remains opt-in and read-only.

**Not yet accepted:** the streaming API is not yet wired into the Vault UI's large-note viewer or extraction/index pipeline; the legacy editor still materializes up to 32 MiB. Large-file streaming writes and chunked recovery journals remain open. Physical SAF provider tests and exact-head CI are required.


## Milestone 50 — Streaming vault graph reads and built-in text/structured extraction

**Current status:** Markdown/plain-text and retained structured-source handling remain. CSV/TSV and JSON document handlers described in this historical milestone were removed in Milestone 94.

**Implemented on the integration branch:** The Vault graph snapshot now reads Markdown through the repository's bounded streaming API, computes a second streamed revision check, and only materializes eligible note content within the existing 256 KiB per-note / 8 MiB aggregate graph budget. The ordinary note viewer remains on the legacy in-memory API pending a streaming reader design.

Built-in Markdown and plain-text handlers use bounded input streams, output-character and record budgets, elapsed-time checks, and coroutine cancellation checks. Output blocks retain line provenance. Handlers never execute source content or fetch remote resources.

**Tests added:** registry selection, Markdown line provenance, bounded-line handling, and input-budget enforcement.

**Not yet implemented:** PDF/text-layer extraction, OCR, .xlsx, static HTML/CSS, streaming large-note viewer and streaming semantic indexing, and physical provider acceptance. The latest commit's CI must be checked before claiming build or test verification.


## Milestone 51 — Vault cache visibility and scoped cleanup

**Implemented on the integration branch:** The Vault screen reports encrypted derived-metadata storage and explicitly saved offline-copy storage for the selected vault. Users can clear derived metadata and rebuild it from the canonical provider, or clear saved offline copies independently. Cache usage includes AtomicFile sidecars where present. Clearing offline copies also releases an open offline note from viewer state.

**Safety boundaries:** Cleanup is scoped to the selected vault's app-private cache directory. It does not delete, rename, or rewrite canonical SAF documents. Clearing derived metadata does not remove offline copies; clearing offline copies does not remove derived metadata. Offline copies remain read-only and opt-in.

**Tests added:** Android instrumentation coverage checks derived-cache usage before/after clear and offline-copy usage/count before/after clearing the scoped cache.

**Still open after Milestone 51:** Derived-metadata budgets, last-refresh reporting, semantic-vector-index usage/clear controls, and physical-device/provider acceptance. The offline-copy budget and LRU policy are delivered in Milestone 52.


## Milestone 52 — Configurable per-vault offline cache budget

**Implemented on the integration branch:** Offline Markdown copies now use a configurable per-vault storage budget, with a 20 MiB default and a supported range of 1–64 MiB. The Vault screen exposes the budget setting and current usage. Reducing a budget evicts least-recently-used copies within that selected vault only; successful reads refresh last-access time. Cache eviction fails closed if a file cannot be removed. The selected SAF folder remains canonical and is never changed by cache management.

**Tests added:** Android instrumentation coverage verifies that lowering a vault's budget retains the recently accessed copy, evicts the older copy, and reports the remaining item count. Exact-head CI and physical-device acceptance are still required.

**Still open:** Physical-device/provider acceptance. Derived-metadata budgets and snapshot freshness are delivered in Milestone 54. Semantic-index usage and confirmed clearing are delivered in Milestone 53.


## Milestone 53 — Semantic-index visibility and maintenance

**Implemented on the integration branch:** Embedding settings report the encrypted semantic-index byte usage, active snapshot count, and staged snapshot count. Users can explicitly clear all encrypted derived vector generations after a confirmation step. The operation does not modify canonical memories, documents, projects, tasks, conversations, or vault files. Existing consent revocation and provider/model identity changes continue to clear the derived index through the settings store.

**Tests added:** Android instrumentation coverage verifies usage reporting for active and staged generations and confirms that clearing removes the encrypted index artifacts.

**Still open:** Per-source usage breakdown, configurable semantic-index storage budgets, chunked offline cache entries, and physical-device/provider acceptance. Derived-metadata budgets and last-refresh reporting are delivered in Milestone 54. Exact-head CI remains required.


## Milestone 54 — Derived metadata budget and freshness controls

**Implemented on the integration branch:** Derived vault metadata now has its own per-vault configurable 1–64 MiB budget (16 MiB default), independent from saved offline copies. Oversized snapshots are skipped without restricting canonical source reads. Reducing a budget below the stored snapshot size clears that disposable snapshot. The Vault screen reports the last successfully written snapshot time and refreshes cache metrics after graph indexing.

**Tests added:** Android instrumentation coverage verifies per-vault budget isolation, oversized-snapshot rejection, exact cache round trips, and snapshot timestamp reporting.

**Still open:** Cache retention policies beyond the current offline-copy LRU and physical-device/provider acceptance. Exact-head CI is required.


## Milestone 55 — Chunked encrypted offline-cache generations

**Implemented on the integration branch:** New offline copies are split into independently authenticated 256 KiB AES-GCM chunks. Each chunk's associated data binds it to the selected vault, document, generation, and chunk index. An encrypted manifest records source identity, revision, plaintext length, generation, and chunk count. The manifest is atomically committed only after all new chunks are durably written; only then are prior generations removed. Failed writes clean up only their uncommitted chunks. Removal, clear, usage accounting, and least-recently-used eviction operate on the complete manifest/chunk group. The reader retains compatibility with legacy version-1 whole-note encrypted JSON entries.

**Tests added:** Android instrumentation coverage exercises multibyte UTF-8 round trips across chunks, chunk sizing, generation replacement, removal/clear cleanup, budget usage, and existing per-vault LRU behavior.

**Limitations and acceptance:** The streaming cache API is implemented in Milestone 56. The ordinary Vault UI still uses the whole-note reader, and legacy v1 entries require whole-note decoding. Legacy-entry migration and injected mid-write failure cases have instrumentation coverage; exact-head test execution and physical-device/SAF provider acceptance remain verification items.


## Milestone 56 — Revision-verified streaming of encrypted offline notes

**Implemented on the integration branch:** The VaultRepository contract now exposes streamOfflineMarkdown with a caller-supplied byte budget. Android overrides it with a cache-native implementation. For v2 entries, the cache decrypts one 256 KiB AES-GCM chunk at a time, verifies each chunk's authenticated associated data, checks manifest length and chunk count, incrementally hashes the plaintext, and verifies the final source revision before returning success. The callback receives bounded byte arrays; the implementation does not assemble a whole-note plaintext buffer. The legacy v1 reader remains compatible but must decode its original whole-note JSON payload before streaming it in bounded callbacks. The API returns null for a missing offline copy and rejects budget overruns.

**Tests added:** Instrumentation coverage verifies exact multibyte UTF-8 byte round-trip, bounded callback sizes, byte count and revision results, and rejection of an undersized budget before any v2 chunk is delivered.

**Still open:** The Vault screen has not yet adopted this API. Its reader and editor still materialize a whole String; user-facing lazy/streamed preview, incremental Markdown parsing, and a safe large-note viewing/editing experience remain separate work. Exact-head CI execution and physical-device/SAF provider acceptance remain required.


## Milestone 57 — Lazy streaming reader for large Markdown notes

**Implemented on the integration branch:** Notes whose provider-reported size exceeds the 32 MiB whole-note reader budget now open through the repository streaming API. UTF-8 decoding carries incomplete multibyte sequences across provider chunks, rejects malformed input, and emits line batches into bounded pages. The Vault UI renders those pages in a LazyColumn. The large-note path is read-only; it does not create a full VaultNote.content string or enable the existing whole-note editor. Stream reads enforce a 128 MiB operation budget, verify the final byte count and source revision, and expose errors/retry rather than presenting partial output as verified. If the provider fails before delivering any bytes, an explicitly saved encrypted offline copy may be streamed instead and is labelled stale/read-only.

**Still open:** Notes with unknown or inaccurate provider size metadata may still enter the bounded whole-note path first; incremental Markdown parsing across constructs such as fenced code blocks is not yet implemented (the streamed view renders a safe basic subset); streamed content is not yet part of backlink indexing; large-note editing is intentionally disabled. Exact-head CI, UTF-8 boundary tests, cancellation/error tests, and physical-device/SAF provider acceptance remain required.


## Milestone 58 — Bounded static HTML and CSS extraction (retired)

**Current status:** Historical implementation only. HTML/CSS extraction handlers and tests were removed in Milestone 94.

**Implemented on the integration branch:** The versioned extraction registry now includes deterministic, read-only HTML and CSS handlers. HTML extraction emits visible text with line provenance while excluding comments, script/style/noscript bodies, and tag attributes; a small safe entity set is decoded. CSS extraction emits inert source lines while removing block comments. Both handlers stream UTF-8 input through explicit byte, output-character, record, and elapsed-time budgets, check coroutine cancellation, and return a resource-limited state rather than silently treating truncated output as complete. Attachment MIME classification now recognizes HTML, CSS, TSV, XLSX, and legacy XLS while keeping active markup and workbook files out of the passive attachment preview path.

**Tests added:** HTML script/style/comment exclusion, entity decoding, line provenance, CSS comment removal, source preservation, byte-budget behavior, registry discovery, and attachment classification.

**Still open:** These are conservative first-pass text extractors, not complete standards parsers. HTML structure/link/table extraction and CSS selector/declaration parsing remain future work. PDF text-layer parsing, image/scanned-PDF OCR, CSV multiline-record support, and XLSX workbook parsing are not implemented. Legacy XLS remains unsupported. Exact-head CI and parser adversarial tests are pending.


## Milestone 59 — Bounded on-device OCR for images and scanned PDFs

**Implemented on the integration branch:** The Android extraction registry now includes local OCR handlers for PDF files and common raster images (PNG, JPEG, WebP, BMP). The adapter stages source bytes only within the caller's input budget in the app-private cache, renders PDF pages through Android PdfRenderer, downsamples images/pages to the configured pixel ceiling, and runs ML Kit text recognition on-device. OCR output is emitted as provenance-bearing blocks with page number and bounding-region coordinates. Page count, input bytes, output characters, record count, elapsed time, and coroutine cancellation are bounded. Temporary files are deleted after processing and stale staging files older than 24 hours are cleaned on adapter initialization. The original attachment remains unchanged.

**Dependency decision:** Uses the unbundled Google Play services Text Recognition v2 artifact (19.0.2) to avoid adding bundled model size to every APK. The model must be available through Google Play services and may need an initial download; OCR therefore reports model/service failures rather than claiming first-run offline availability.

**Tests added:** Android instrumentation verifies PDF/image handler registration and coexistence with built-in JSON extraction. JVM tests cover image/PDF MIME classification.

**Limitations:** This first OCR increment runs OCR on PDF pages; it does not yet extract embedded PDF text layers or selectively OCR only scanned pages. The Latin recognizer is configured; other scripts require their corresponding model dependencies. OCR confidence is not supplied by this adapter, and text ordering/table reconstruction remain uncertain. Exact-head CI and real-device tests with scanned PDFs, rotated/low-resolution images, unavailable Play services, corrupt/encrypted PDFs, and cancellation remain open.


## Milestone 60 — Visual-analysis profiles and provenance-safe OCR

**Implemented on the integration branch:** The extraction contract now defines explicit profiles for general documents, mathematical equations, engineering drawings, handwritten notes, and visually rich screenshots. Extracted blocks can preserve semantic role, reading order, recognition method, alternate representations (including future LaTeX), and region coordinate-space dimensions. The Android ML Kit adapter no longer reads a confidence property that the installed ML Kit TextBlock API does not expose; confidence remains null when the engine does not supply it. OCR regions now record the rendered bitmap coordinate space and its dimensions.

**Honest capability boundary:** The current ML Kit Latin recognizer remains ordinary print-text OCR. Selecting a specialized profile does not magically add math, handwriting, diagram, chart, or visual layout understanding; the adapter now returns a profile-specific warning explaining what it did not interpret. Equations require a math-aware recognizer that can produce LaTeX with region-level uncertainty. Engineering drawings require geometry and annotation association, not OCR alone. Handwritten notes require handwriting-capable language/script models. Rich screenshots require layout, table/chart, and visual-region understanding alongside text. These specialist engines are not yet implemented.

**Verification:** The previous Milestone 59 exact-head Build Debug APK and Java/Kotlin CodeQL jobs failed because the adapter referenced a nonexistent ML Kit TextBlock confidence property; this batch removes that invalid API use. The Rust Backend and Backend Service jobs passed. New exact-head Android/CodeQL verification is required. No device accuracy or specialist recognition is claimed.


## Milestone 61 — Hybrid visual-analysis architecture decision

**Agreed architecture and implementation direction:** Irminsul will use local deterministic extraction plus consented, provider-delegated multimodal reasoning. Android/Kotlin remains responsible for SAF, lifecycle, Keystore, bounded file access, rendering/decoding, ordinary OCR, deterministic format parsers, provenance, cancellation, and cache policy. Integrated AI providers handle specialist interpretation such as mathematical notation/LaTeX, handwriting, engineering drawing relationships, rich screenshot layout, charts/tables, and multi-page visual synthesis when capability negotiation confirms support.

**Privacy contract:** Local extraction never grants remote-upload permission. A remote visual-analysis request must be explicitly authorized for the exact source identity and revision, selected pages/regions, provider/model destination, and task. The app must disclose what will be sent and revalidate authorization immediately before dispatch. Original files remain canonical; model output is an uncertain, provenance-linked, rebuildable interpretation.

**Provider-neutral direction:** Capability reporting must distinguish generic image/PDF input from specialist math, handwriting/script, spatial/diagram, and layout/table/chart abilities. Requests should include selected original page images or regions when spatial information matters, not OCR text alone. Results retain model identity/version, uncertainty, semantic role, alternate representation, and page/region provenance. A local vision model remains an optional future adapter.

**Caching and implementation ownership:** Deterministic results are keyed by source revision, handler/version, profile, and configuration. Model interpretations additionally include selected regions, task, provider/model/version, and request configuration. Kotlin owns Android storage and lifecycle; Rust remains benchmark-gated for portable CPU-heavy work only.

**Not yet implemented:** This milestone records the accepted architecture only. Provider capability negotiation, consent UI/authorization, original-image transport, delegated visual-analysis execution, and specialist evaluation fixtures remain implementation work. No math, handwriting, engineering-drawing, or layout-understanding capability is claimed from the current Latin print-text OCR adapter.


## Milestone 62 — Provider-neutral visual-analysis contracts

**Implemented on the integration branch:** Added domain contracts for provider capability declarations, selected page/region targets, consent-bound visual-analysis requests, attributed results, and a consent-verification boundary. Generic image input is deliberately distinct from specialist math/LaTeX, handwriting, engineering drawing/spatial, and screenshot layout/table/chart capabilities. Requests require consent to match the exact source document and revision, provider/model, task, and selected targets. Region bounds validate completeness and page consistency. Results retain provider/model identity and source-linked extraction blocks.

**Tests added:** Capability separation, specialist capability negotiation, exact consent binding, stale-revision/region mismatch rejection, and invalid region geometry.

**Limitations:** These are domain contracts only. No provider currently advertises specialist capabilities through them, no consent store/UI issues these authorizations yet, and no page-image transport or visual-analysis executor is wired. The verifier must be connected to a durable/current authorization source before remote dispatch is enabled. No specialist visual capability is claimed.


## Milestone 63 — Bounded local visual-page preparation

**Implemented on the integration branch:** Added `AndroidVaultVisualPagePreparer` to stage a selected PDF/image in app-private temporary storage, hash the complete source, verify the expected source revision, and prepare only explicitly selected one-based PDF pages or raster-image page 1. It enforces independent source-byte, page-count, pixel-count, maximum-dimension, and encoded-output budgets. Optional region crops require complete in-bounds coordinates whose coordinate space and dimensions match the rendered source. Results carry page, region, MIME type, dimensions, and source-revision provenance. Temporary source files are deleted in all completion paths; the adapter performs no network request.

**Tests added:** Valid and invalid preparation-budget constraints.

**Not yet implemented:** The preparer is not wired to a consent UI/store or provider transport. Callers must not dispatch its output until the exact source revision, selected pages/regions, task, and provider/model are authorized and authorization is revalidated immediately before the network side effect. No provider currently receives these image payloads through this feature.


## Milestone 64 — One-shot visual-analysis authorization grants

**Implemented on the integration branch:** Added an in-memory consent store for visual-analysis grants. It accepts only grants issued within a configurable short lifetime (default five minutes, hard maximum ten minutes), binds verification to the exact consent object and current source document/revision, rejects future-dated and duplicate grant IDs, supports revocation before dispatch, and atomically consumes a grant on successful verification. Grants are intentionally not persisted; process recreation requires fresh user confirmation and cannot revive an old remote-upload authorization.

**Tests added:** One-use consumption, exact source-revision binding, expiry and purge, future timestamp rejection, duplicate ID rejection, revocation, and process-recreation invalidation.

**Limitations:** This is the authorization mechanism, not the confirmation UI. The UI must disclose source, selected pages/regions, task, provider/model destination, and the exact content leaving the device before calling `authorize`. No provider transport is enabled by this change. A caller must build the complete request from the same consent and invoke the verifier immediately before the remote side effect. Exact-head CI is pending.


## Milestone 65 — Consent-enforced visual-analysis dispatch boundary

**Implemented:** Added a provider-neutral visual-analysis transport contract and a domain executor. The executor validates source revision, selected page set, per-page and aggregate payload budgets before checking authorization. It then revalidates and consumes the one-shot consent immediately before invoking the provider adapter. A rejected or invalid grant cannot invoke the adapter. Provider adapters receive only the selected ephemeral page payloads and the exact consent-bound request.

**Tests added:** Successful verification precedes provider invocation; invalid consent blocks the provider side effect; mismatched page revision/selection is rejected before consent; payload budgets are enforced before consent.

**Limitations:** No concrete image-capable provider adapter or Vault confirmation UI is wired yet. This boundary intentionally makes it impossible to dispatch through this executor without a consent verifier, but callers must still use this executor exclusively and must not call provider adapters directly. Capability negotiation and provider/model-specific image support remain required before enabling UI dispatch.


### Milestone 66 — Fail-closed vault recovery journal loading

**Implemented on the integration branch:** The encrypted write-recovery journal now validates its private directory at construction and checks write access before committing recovery records. A missing committed record remains a normal empty state. If an AtomicFile base or backup exists but cannot be read, the repository raises a recovery error instead of treating the journal as absent. The same distinction applies to encrypted operation receipts. AtomicFile backup recovery remains enabled.

**Regression coverage:** Android instrumentation corrupts a committed encrypted write-ahead record and verifies that authenticated decryption failure is surfaced. Existing round-trip, repository-recreation, clear, and operation-receipt tests remain in place.

**Safety boundary:** This change does not attempt automatic restoration when journal data is unreadable. It preserves the source and reports the unresolved recovery state. Physical SAF provider acceptance and exact-head CI remain required.

## Milestone 67 — Bounded XLSX workbook extraction (retired)

**Current status:** Historical implementation only. The XLSX document-analysis handler and its tests were removed in Milestone 94.

**Status:** Implemented on the integration branch. Automated verification is pending.

**Delivered scope:**
- Add a versioned XLSX handler to the existing provider-neutral extraction registry.
- Read workbook sheet names, worksheet relationships, shared strings, inline strings, cell values, formulas, and cached formula values.
- Preserve worksheet and cell-reference provenance on every emitted cell block.
- Treat formulas as source text. Never evaluate formulas, macros, external links, or embedded objects.
- Reject unsafe ZIP paths, duplicate entries, external worksheet relationships, malformed XML, and XML external entities.
- Bound compressed input, expanded package bytes, relevant entry bytes, ZIP entry count, worksheet count, XML nesting, output characters, records, and elapsed time.
- Check coroutine cancellation during ZIP reads and XML callbacks.
- Add fixtures for shared/inline strings, formulas, provenance, external relationships, XML entity attacks, unsafe paths, and output/record budgets.

**Limitations:**
- Styles, dimensions, comments, merged-cell semantics, hidden-sheet metadata, workbook calculation state, and formula dependency graphs are not extracted.
- Formula results are only reported when the workbook contains a cached value. Irminsul does not calculate them.
- The handler drains the remaining compressed source after the ZIP local entries. This lets the SAF adapter hash the complete original file, including bytes after the central-directory marker.
- Legacy XLS remains unsupported.
- Parser unit tests and CI are pending. No physical SAF-provider acceptance is claimed.

## Milestone 68 — User-facing local attachment analysis

**Status:** Implemented on the integration branch. Automated verification is pending.

**Delivered scope:**
- Expose the provider-neutral attachment extractor through an app-scoped Android implementation.
- Add a Vault ViewModel boundary for one-at-a-time, cancellable extraction.
- Require the live vault provider to be available and verify the selected attachment still matches the current listing before starting.
- Apply a 32 MiB input limit, 250,000 output-character limit, 10,000-record limit, 20-second time budget, 20-page limit, and 12-million-pixel ceiling.
- Add a local-only Analyze action for formats supported by the registered handlers.
- Show extraction state, byte count, source revision verification, warnings, and page/sheet/cell/row/line/selector provenance.
- Keep output transient in ViewModel state. Do not write it to the vault, cache it, add it to retrieval, or send it to an AI provider.
- Use request-generation fencing so a cancelled older extraction cannot clear or overwrite a newer operation's state.
- Preserve the original attachment and its provider URI. Cancellation and provider failures do not modify source data.

**Verification and limits:**
- Android registry instrumentation now checks XLSX handler discovery.
- XLSX parser unit tests cover values, formulas, provenance, external relationships, XML entities, unsafe paths, and resource limits.
- Exact-head Android build, unit tests, instrumentation, Rust/backend checks, and CodeQL are pending.
- No local Gradle execution or physical SAF-provider acceptance is claimed.

## Milestone 69 — Multiline-aware CSV and TSV extraction (retired)

**Current status:** Historical implementation only. CSV/TSV document extraction and its tests were removed in Milestone 94.

**Status:** Implemented on the integration branch. Automated verification is pending.

**Delivered scope:**
- Replace the line-oriented parser with a streaming record parser.
- Support quoted delimiters, escaped quotes, quoted fields that span physical lines, CR/LF/CRLF boundaries, and UTF-8 byte budgets.
- Preserve logical row numbers and physical start/end line provenance.
- Reject quotes inside unquoted fields and unexpected content after a closing quote as partial output.
- Do not emit an unterminated final record.
- Enforce independent input-byte, record-character, output-character, record-count, elapsed-time, and cancellation limits.
- Keep previously completed rows when a later row is malformed or reaches a budget.
- Bump the CSV/TSV handler version to 2 so derived extraction can distinguish the changed parser behavior.

**Regression coverage:** Existing quoted-delimiter and escaped-quote fixtures remain. New tests cover multiline fields, line-range provenance, unterminated quotes, and oversized records.

**Limitations:** Encoding detection, duplicate-header diagnostics, column profiling, and schema inference remain open. Exact-head CI is pending; no local Gradle or physical-provider verification is claimed.

## Milestone 70 — Bounded static HTML DOM extraction (retired)

**Current status:** Historical implementation only. HTML/CSS extraction and the jsoup dependency were removed in Milestone 94.

**Status:** Implemented on the integration branch. Automated verification is pending.

**Delivered scope:**
- Replace ad hoc tag stripping with jsoup 1.24.1, a maintained, self-contained MIT-licensed HTML parser.
- Parse HTML statically from the bounded SAF stream; do not use jsoup network APIs.
- Extract document title, selected metadata, visible body text, headings, raw link references, table rows, and image alternative text.
- Preserve structural DOM selectors as provenance.
- Remove scripts, styles, templates, forms, frames, embedded objects, SVG/canvas, and active controls from the in-memory parse tree before extraction.
- Never resolve or fetch links, stylesheets, images, imports, or other remote resources.
- Apply a 4 MiB HTML-specific input cap plus the existing per-operation byte, output, record, time, and cancellation budgets.
- Surface parser recovery warnings and preserve partial/resource-limited states.
- Add tests for visible text, active-content exclusion, title/metadata/headings/links/tables/image alt text, inert remote references, and input limits.

**Dependency decision:** jsoup 1.24.1 was selected over a handwritten HTML parser because it is actively maintained, self-contained, Android-compatible, and MIT-licensed. The app's minimum Android API is 26, which natively provides the NIO APIs relevant to jsoup; avoid adding a separate desugaring runtime.

**Remaining:** CSS grammar parsing, byte-accurate source offsets, and deeper semantic/visual interpretation remain open. Exact-head CI is pending; no local Gradle or physical-device result is claimed.


### Milestone 71 implementation update — bounded static markup parser hardening (retired)

The HTML parser's jsoup recovery diagnostics now use the parser's Kotlin property accessor, correcting the compile-time API mismatch identified by the first exact-head Android lint/CodeQL build. CSS comment removal now tracks quoted strings, escaped characters, and comments across physical lines, so comment-like text inside quoted content and URL values is preserved as inert source. Unterminated comments or strings produce an explicit PARTIAL extraction state instead of silently claiming completeness. Regression tests cover quoted comment markers, escaped quotes, multiline comments, and incomplete input. CSS remains static source extraction: no selectors, declarations, imports, or URLs are evaluated or fetched. CI is relaunched on the updated head; no local Gradle or device result is claimed.


### Milestone 72 implementation update — OCR deadline truthfulness

The Android OCR adapter now rechecks its elapsed-time budget after ML Kit recognition returns, not only before rendering/recognition. A page or image whose recognition finishes after the configured deadline is marked RESOURCE_LIMITED with an explicit partial-result warning rather than silently returning COMPLETE. Previously recognized blocks remain available with the non-complete state; the result is not presented as a fully processed source. Both PDF-page and raster-image paths apply the post-recognition check. The current OCR engine remains Latin print-text recognition; equations, handwriting, diagram semantics, and screenshot layout remain explicitly unsupported specialist tasks. CI is running asynchronously on the updated integration head; no local Gradle, emulator, or physical-device result is claimed.


### Milestone 71 implementation update — bounded static markup parser hardening

The HTML parser's jsoup recovery diagnostics now use the parser's Kotlin property accessor, correcting the compile-time API mismatch identified by the first exact-head Android lint/CodeQL build. CSS comment removal now tracks quoted strings, escaped characters, and comments across physical lines, so comment-like text inside quoted content and URL values is preserved as inert source. Unterminated comments or strings produce an explicit PARTIAL extraction state instead of silently claiming completeness. Regression tests cover quoted comment markers, multiline comments, and incomplete input. CSS remains static source extraction: no selectors, declarations, imports, or URLs are evaluated or fetched.



### Milestone 73 implementation update — cancellation-safe ML Kit resource lifetime

ML Kit's task API does not expose a cancellation handle for an in-flight recognition request. The OCR adapter now awaits that task inside a non-cancellable cleanup boundary, then immediately rechecks the caller's coroutine cancellation before accepting recognition output. This prevents cancellation from recycling a bitmap or closing the recognizer while native recognition may still be reading it. The deliberate trade-off is that cancellation is observed after the active ML Kit task completes rather than aborting that native task. No result is emitted after cancellation. A native-task cancellation API is not available in the selected ML Kit surface. Automated verification remains pending.


## Milestone 74 — Exact model-bound visual capability negotiation

**Status:** Domain contract and executor gate implemented on the integration branch. Provider discovery and concrete image transports remain open.

**Delivered scope:**
- Add an exact provider/model capability declaration with evidence text, verification timestamp, and expiry.
- Require exact provider and model identity; do not infer vision from provider family, model-name substrings, or generic chat support.
- Check the selected task profile and enforce declared page count, multi-page support, image byte, pixel, and output-character limits.
- Resolve capability evidence before consuming the one-shot visual-analysis consent grant. Missing, expired, mismatched, insufficient, or failed resolution blocks dispatch and leaves consent unconsumed.
- Propagate coroutine cancellation and fail closed on resolver errors.
- Add tests for exact identity, validity windows, generic-image versus specialist support, request budgets, multi-page limits, missing declarations, and executor side-effect ordering.

**Limitations:** No provider/model declarations are enabled yet; there is no metadata discovery or user-reviewed declaration UI. No concrete image transport adapter or Vault confirmation UI is wired. This is a fail-closed gate, not a claim that any configured model supports visual analysis. Provider-specific multimodal transport and evaluation remain the next implementation work.
## Milestone 75 — Visual-analysis result integrity and provenance enforcement

**Status:** Implemented on the unified integration branch. Exact-head Android, backend, Rust, and CodeQL verification is pending.

**Delivered scope:**
- Extend the provider-neutral visual transport result with an explicit `COMPLETE`, `PARTIAL`, or `RESOURCE_LIMITED` state. Failed/cancelled/unsupported states cannot be returned as successful transport results.
- Enforce the request's output-character budget at the domain execution boundary, including primary block text and alternate representations. This prevents a provider adapter from bypassing limits declared during capability negotiation.
- Require every returned visual block to retain a page number within the exact selected target set. Missing or out-of-scope page provenance is rejected rather than attached to the source document as if verified.
- Preserve provider-reported partial/resource-limited states instead of converting every successful HTTP response into `COMPLETE`.
- Convert an empty provider response that claims `COMPLETE` into an explicit `PARTIAL` result with a warning. Empty output is not evidence that the requested visual content was successfully analyzed.
- Add regression tests for output-budget overflow, page-provenance mismatch, partial-state propagation, and empty-result truthfulness.

**Security and integrity boundary:** The executor remains the only remote dispatch path. Exact provider/model capability evidence and one-shot source/revision/task/target-bound consent are still checked before transport invocation. This batch does not add a concrete provider image transport, enable any model capability declaration, or claim real-provider support.

**Verification:** No local Gradle execution was possible in this run because the execution environment could not resolve GitHub for a checkout. GitHub Actions has been triggered for the updated exact PR head; results are pending. No emulator or physical-device acceptance is claimed.

**Decision:** Enforce bounds and provenance centrally in the domain executor rather than relying on each provider adapter to behave correctly. This adds one shared validation point and keeps replaceable transports subject to the same integrity contract.


## Milestone 76 — Persistent Agent Library preferences

**Status:** Implemented on the unified integration branch. Exact-head CI and Android instrumentation verification are pending.

**Delivered scope:**
- Added a dedicated Room table for user-owned specialist enablement preferences. The row stores only stable specialist ID, enabled state, and update timestamp; provider credentials and registry metadata are not stored here.
- Added database migration 8→9 without rewriting existing memory, conversation, graph, project, agent, or document records.
- Added a domain repository contract and Room implementation with single-entry reads, observable preference snapshots, explicit enable/disable writes, and override removal.
- Kept preference records separate from manifest versions. No row means the current manifest default applies; an explicit user choice remains independent of later catalogue metadata refreshes.
- Reject writes with timestamps older than the currently stored preference, preventing delayed stale UI updates from replacing a newer choice.
- Reject preference changes and override removal for required baseline entries. The Orchestrator remains infrastructure and the General Agent remains the enabled-by-default baseline.
- Wired the repository as an application-scoped dependency.
- Added Android integration tests for preference round-trip, observable state, clearing to current manifest defaults, per-specialist isolation, and baseline immutability.

**Security and integrity boundary:** Preferences control eligibility only. They do not grant source access, provider credentials, data consent, network access, or permission to execute consequential actions. The dispatch boundary must still re-read current preferences and authorization before invoking a specialist.

**Still open:** Runtime registry integration, current-state dispatch enforcement, migration testing from a populated v8 database, UI, and actual specialist routing. No catalogue or dispatch behavior is claimed as complete.

**Verification:** GitHub Actions has been triggered for the exact updated PR head; results are pending. No local Gradle execution or physical-device acceptance is claimed.

**Decision:** Store the small user-owned toggle state in Room, separate from registry definitions. This makes the choice durable and observable while allowing manifest defaults to evolve without silently overriding explicit user choices.


## Agreed architecture safeguards — implementation pending

The following safeguards were accepted before expanding the multi-model specialist ecosystem. They are requirements, not claims of implementation:

- Versioned capability manifests for every agent, with exact provider/model evidence, supported modalities/formats, typed I/O, limits, permissions, and availability.
- A shared typed task/evidence protocol with parent-child identity, bounded scope, source revisions, cancellation, structured results, provenance, uncertainty, and validation.
- User-visible, privacy-filtered execution timelines that explain specialist/model participation, status, evidence, retries, partial failures, and cancellation.
- Strict separation of agent identity from replaceable provider/model assignments; fallback must satisfy equivalent capability, consent, scope, and budget constraints.
- Explicit lifecycle classes for canonical user data, application configuration, operational traces/temporary artifacts, and derived data, each with retention, deletion, backup/restore, encryption, and synchronization rules.
- Mandatory offline baseline: Orchestrator and General Agent continue ordinary Assistant operation when optional specialists, external providers, or network connectivity are unavailable.

**Implementation order:** complete the active multimodal file-analysis workstream and its verification first; then complete registry/runtime dispatch enforcement and Agent Library experience; then add specialist provider adapters and bounded collaboration. These are coherent implementation batches, not permission to mark a workstream complete based on documentation alone.


## Milestone 77 — Selectable PDF text extraction with scanned-page OCR fallback

**Status:** Implemented on the unified integration branch. Exact-head CI and device verification are pending.

**Delivered scope:**
- Added PDFBox-Android 2.0.27.1 as a local-only PDF text parser, using its security-hardened Android fork and Apache-2.0 license. Its older transitive Bouncy Castle 1.73 modules are overridden with patched 1.87 artifacts.
- Stage PDF input only within the existing byte budget. PDFBox scratch files use the app-private cache directory and a bounded temporary-storage allowance.
- Extract selectable text one page at a time and preserve page provenance, reading order, semantic role, and the `pdfbox-text-layer` recognition method.
- For mixed PDFs, skip OCR on pages with selectable text and retain the existing ML Kit OCR path for pages with no extracted text. Image-only/scanned PDFs continue through OCR.
- Apply page, output-character, elapsed-time, and temporary-storage limits. Password-protected PDFs return the typed `PASSWORD_PROTECTED` state. Original files remain untouched.
- Bump the PDF handler version to 2 so downstream derived extraction can distinguish the new behavior.
- Add Android instrumentation fixtures for selectable text, page provenance, OCR bypass for text pages, page limits, and output-character limits.

**Known limitations:**
- PDF text extraction is page-level, not word/line bounding-box extraction. Visual layout, tables, handwriting, equations, diagrams, and reading-order reconstruction beyond PDFBox's position sorting remain specialist visual-analysis work.
- The PDFBox parser cannot be force-interrupted mid-page; the elapsed-time budget is checked between pages and immediately after each page returns.
- Password entry, PDF/A validation, signatures, annotations, form semantics, and embedded-file extraction are not implemented.
- Exact-head Android build/instrumentation, dependency security review, and physical SAF-provider verification remain pending. No local Gradle or physical-device result is claimed.


## Milestone 78 — Explicit Gemini visual-analysis path (historical)

**Status:** Superseded by Milestone 83's provider-neutral OpenRouter gateway correction. The details below record the original implementation and are not the current routing architecture.

**Status:** Implemented on the unified integration branch. Exact-head CI, Android instrumentation, dependency review, and physical-device acceptance remain pending.

**Delivered scope:**
- Added a bounded OpenAI-compatible visual transport using the configured Gemini provider, protected API credential, and base64 data-URI image payload.
- Added exact-pair capability evidence for `gemini` / `gemini-4-hydrogen`, verified against Google's current image-understanding documentation. Evidence expires after 30 days. The only enabled profile is general document understanding, with one page, 4 MiB image, 12 MP, and 4,000-character limits.
- Added local-only preparation and SHA-256 source-revision binding. The initial confirmation preparation sends no data. After confirmation, the source is staged and hashed again before the one-shot grant is issued.
- Added a separate five-minute visual consent grant bound to source ID/revision, page, task, provider, model, and exact HTTPS endpoint. The domain executor consumes it immediately before dispatch. General Assistant consent does not authorize visual upload.
- Wired the coordinator into the Vault screen. The initial UI supports page 1 only and discloses source, page, destination, task, and rendered-image size before the user confirms.
- Provider transport uses one page per request, disables redirects, checks current provider/model and credentials, applies request/response size caps, and records page provenance.
- Added unit tests for exact capability matching/expiry and transport payload, provider/model mismatch, redirect rejection, and result provenance.

**Explicit limitations:**
- Only Gemini 4 Hydrogen is declared. Other Gemini models and all other providers fail closed until their exact image capabilities are verified.
- Only general document description is enabled. Math/LaTeX, handwriting, engineering drawings, spatial/diagram analysis, chart/table interpretation, and multi-page context remain unsupported.
- UI page selection, multi-page context, capability evaluation against real representative documents, and provider-specific retry/backoff remain open.
- The first provider call currently uses the existing Android-side encrypted provider settings/credential store and dispatches directly to Google's official Gemini endpoint. This is a transitional integration, not backend-orchestrated execution. Moving visual dispatch behind the backend requires a bounded multimodal job API and a secure per-user provider-credential delegation design; never upload device credentials as a shortcut.
- Remote provider behavior cannot be fully validated without a configured Gemini credential. No live provider request or physical-device acceptance is claimed.
- Exact-head CI and Android instrumentation results are pending. No local Gradle/device execution is claimed.

**Decision:** Ship one narrow, verifiable visual path rather than infer broad multimodal capabilities from a provider label or generic image input.


## Milestone 79 — Additional structured-text attachment formats

**Status:** Implemented on the unified integration branch. Exact-head CI and Android/device acceptance remain pending.

- Added bounded line-preserving extraction for XML, YAML/YML, TOML, SQL, INI/CFG/CONF, Java properties, and LOG files.
- Added JSONL/NDJSON parsing one record per line with line-number provenance and bounded malformed-record diagnostics.
- Kept all source inert: no SQL execution, YAML alias expansion, XML DTD/external entity resolution, config directive evaluation, or remote resource fetching.
- Reused the shared input-byte, output-character, record-count, nesting, and elapsed-time budgets. No new parser dependency was introduced.
- Tests cover registry routing, source-line provenance, inert XML/SQL handling, JSONL records, and malformed-record partial results.

**Boundary:** these initial handlers preserve text and source locations; they do not claim full XML/YAML/TOML/SQL grammar validation, schema validation, SQL dialect analysis, or configuration evaluation.


## Milestone 80 — Bounded DOCX/PPTX text extraction

**Status:** Implemented on the unified integration branch. Exact-head CI, Android/device acceptance, and representative real-document evaluation remain pending.

- Added DOCX and PPTX handlers to the built-in registry.
- Extracted DOCX document paragraphs, table-cell paragraphs, footnotes/endnotes, and headers/footers with XML-part/paragraph selectors.
- Extracted PPTX slide paragraphs in numeric slide-file order with slide-part/paragraph selectors.
- Added archive controls: compressed input bytes, ZIP entry count, per-selected-entry bytes, aggregate selected XML bytes, total expanded bytes, XML depth, output characters, record count, and elapsed time.
- Kept archive processing in memory; no disk extraction, macro execution, relationship fetching, DTD processing, or external entity resolution.
- Tests cover DOCX/PPTX extraction, slide ordering, DTD rejection, unsafe archive paths, and resource limits.

**Boundary:** embedded images/charts, speaker notes, layout/geometry, relationship-defined slide order, legacy DOC/PPT/XLS, macro-enabled DOCM/PPTM, encrypted Office packages, and full formula/semantic interpretation remain unsupported.

### Source-code and archive inspection batch — Milestone 81

- Added inert, line-preserving extraction for common source-code files. It does not compile, execute, resolve imports, or fetch dependencies.
- Added metadata-only ZIP inspection. Entries are never written to disk or exposed as extracted file content.
- ZIP inspection rejects unsafe paths and duplicate names. It enforces compressed-input, entry-count, per-entry expansion, total expansion, output, record, time, and cancellation budgets.
- Added regression tests for source-line provenance, metadata-only output, path traversal, and expanded-byte limits.
- The visual-analysis ViewModel now depends on a domain service contract rather than the Android integration coordinator. Preparation metadata is a domain value.
- Corrected JSONL tests to assert the parser's JSON Pointer and typed-value provenance instead of assuming raw scalar output.
- Exact-head Android, CodeQL, backend, and Rust CI remain pending. No local Gradle or physical-device verification is claimed.
- Archive support is limited to ZIP metadata inspection. It does not extract, preview, recursively inspect, or execute archived content. ZIP results remain PARTIAL because the streaming reader does not verify central-directory completeness.


## Milestone 82 — Authenticated ephemeral visual-provider dispatch contract

**Status:** Initial backend dispatch endpoint implemented; corrected in Milestone 83 to use the shared OpenRouter gateway. Exact-head tests and security review pending.

- Added authenticated `POST /v1/visual-analysis` for one locally rendered page.
- Initial Gemini-only fixed endpoint/model restriction was superseded by Milestone 83's OpenRouter gateway contract. The client supplies an allowlisted model ID, never an endpoint URL or tool definition.
- Required recent consent assertion, disclosure version, source document/revision, page, task, and provider identity.
- Enforced image-byte, pixel, task, response-byte, output-character, and consent-age limits.
- Provider credential and image remain request-scoped in process memory; neither is written to SQLite, durable queues, or application logs.
- Provider response is streamed with a strict byte cap and returned with source/page/model provenance.
- Added backend tests for device authentication, missing/expired consent, fixed endpoint dispatch, provenance, pixel limits, and non-persistence.

**Important boundary:** this is a synchronous single-page dispatch contract, not a durable asynchronous visual-job queue. The current Android consent UI does not yet disclose backend credential delegation, so the client must not call this endpoint until that disclosure and secure delegation flow are implemented. Consent is authenticated as a paired-device assertion, not cryptographic proof of UI state against a compromised client. Live-provider and physical-device acceptance remain outstanding.


### Provider-neutral visual gateway correction — Milestone 83

- Replaced the Gemini-only backend provider/model constants with the OpenRouter chat-completions gateway and explicit model selection.
- Uses the single `openrouter` credential namespace for multiple approved model families; the current curated visual allowlist includes `google/gemini-4-hydrogen` and `anthropic/claude-opus-4.8`.
- Kept model identity explicit and returned gateway/model provenance; generic image input is not treated as proof of specialist competence for handwriting, math, charts, tables, or engineering drawings.
- Preserved the authenticated backend transport, one-shot consent, source revision/page/task/model binding, bounded request/response, cancellation, HTTPS enforcement, and response validation.
- Updated Android and backend tests for OpenRouter model routing.
- **Historical boundary (superseded by Milestone 84):** At this milestone, the selected OpenRouter key was still forwarded request-scoped from Android to the backend. Milestone 84 replaced this with encrypted device-scoped backend credential storage and removed the key from visual-analysis request bodies. Multi-model orchestration and Agent Library runtime remain open. Exact-head CI, live provider round trip, model capability revalidation, visual quality evaluation, and physical-device acceptance remain pending. Visual context remains one page per request.


## Milestone 84 — Encrypted device-scoped provider credential delegation

**Status:** Initial implementation committed on the unified integration branch. Exact-head backend/Android CI, security review, live-provider verification, and physical-device acceptance remain pending.

- Added authenticated OpenRouter credential provisioning, status, replacement, and revocation endpoints.
- Stored credentials as AES-GCM ciphertext using the existing backend encryption key and device/provider-bound associated data. The database stores a SHA-256 fingerprint only for detecting local credential rotation; the fingerprint is never used as a credential.
- Scoped every credential lookup to the authenticated device. Device revocation deletes that device's provider credentials.
- Android checks the backend's non-secret fingerprint and provisions only when missing or changed. Visual-analysis payloads no longer contain provider credentials.
- Added backend coverage for encryption-at-rest, device isolation, missing credentials, explicit revocation, device revocation, and provider dispatch using the stored credential. Updated Android transport tests for separate provisioning, matching-fingerprint reuse, and visual requests.
- Enabled backend, Android build, CodeQL, and Rust CI push triggers for integration branches so this workstream is verified before merge.
- Backend test suite passed: 42 tests. Backend source compilation also passed; container build/Compose validation and exact-head Android/CodeQL runs remain pending.

**Security boundary:** The credential is transmitted once during provisioning over the configured HTTPS backend connection and then encrypted at rest. The backend process must be protected, IRMINSUL_ENCRYPTION_KEY must be managed as a production secret, request bodies must not be logged by proxies/APM, and credential rotation/revocation must be available to the user. This is not hardware-backed KMS/HSM storage or end-to-end encryption; operators with access to the running service and encryption key can decrypt credentials.

## Milestone 85 — Keyed provider-credential fingerprints

**Status:** Implemented on the unified integration branch; exact-head backend CI and security scan pending.

- Replaced the unkeyed SHA-256 digest of provisioned OpenRouter credentials with a domain-separated HMAC-SHA-256 fingerprint keyed by the high-entropy provider credential.
- Kept fingerprints useful only for detecting whether the device's locally held credential differs from the backend copy. The raw credential remains AES-GCM encrypted at rest and scoped by device/provider.
- Added a regression test for the keyed fingerprint, separation from the previous unkeyed digest, and stable status reads.
- Existing rows created with the previous unkeyed fingerprint intentionally appear changed once; the Android client will re-provision its already-held credential over the authenticated HTTPS provisioning endpoint. No schema migration or plaintext credential recovery is required.
- Updated backend deployment/visual-dispatch documentation to reflect the current OpenRouter delegation contract and remaining synchronous single-page limitation.

**Verification boundary:** Source and tests are committed in this batch. No local Python test execution is claimed; exact-head Backend Service, CodeQL, Android, and Rust workflows must be checked separately. No live-provider or physical-device acceptance is claimed.


## Milestone 86 — User-selected bounded multi-page visual analysis

**Status:** Implementation committed on the unified integration branch; exact-head CI and live/device acceptance pending.

- Added a PDF page selector accepting one to three unique, ascending page numbers.
- The confirmation now discloses the complete selected page set and aggregate rendered-image size. The source is re-staged and its revision plus each rendered payload size are revalidated before consent is issued.
- Extended the Android domain, executor, and backend transport contracts to carry multiple page payloads while preserving page-specific result provenance.
- Extended the OpenRouter backend request to include multiple image content parts. Multi-page responses must be page-keyed JSON; out-of-scope, duplicate, malformed, or over-budget results are rejected. Missing page results are marked PARTIAL.
- Enforced three pages, 4 MiB per image, 8 MiB aggregate image bytes, 12 million pixels per page, and 4,000 combined output characters.
- Integrated local PDF text-layer extraction with PDFBox before raster OCR. Selectable text is emitted with page provenance; pages without selectable text fall back to the existing on-device ML Kit OCR path. PDFBox scratch storage, page count, output characters, elapsed time, and cancellation are bounded. Instrumentation tests cover selectable-text extraction, page provenance, OCR avoidance for text pages, page limits, and output limits.
- Added backend regression tests for multi-page dispatch, duplicate/unsorted page selection, and out-of-scope model page results; added Android transport coverage for multi-page provenance.

**Boundary:** OpenRouter documents multi-image messages, but provider-specific image-count limits and actual model quality still require live round-trip evaluation. The backend remains synchronous; durable asynchronous multimodal jobs, legacy Office formats, large-file streaming, representative quality evaluation, live provider evaluation, and physical-device acceptance remain open. No live provider or device test is claimed.


## Milestone 87 — Bounded embedded-image OCR for DOCX/PPTX

**Status:** Implementation and regression coverage committed on the unified integration branch. Exact-head Android Lint, unit tests, Debug APK packaging/signature, and CodeQL passed at commit 3e9e357; instrumentation tests were skipped by CI, and physical-device acceptance remains pending.

- Routed Android DOCX/PPTX extraction through a platform adapter that preserves existing OpenXML paragraph extraction and additionally inspects embedded media parts.
- OCRs only image parts under the expected `word/media/` and `ppt/media/` package paths. It does not follow relationships, resolve external targets, execute macros, or extract archive paths to disk.
- Retains image-part path as provenance selector on OCR blocks. This is package-part provenance, not a claim that each image has been mapped to a rendered page or slide position.
- Applies package input, ZIP entry, aggregate expanded-byte, selected-media byte, per-image byte, image-count, output-character, record, and elapsed-time budgets. Caps embedded-image processing at 12 images and 4 MiB per image.
- Keeps text extraction results when an embedded image cannot be decoded or OCR-processed and reports a partial result/warning rather than silently dropping the failure.
- Added Android instrumentation coverage verifying DOCX paragraph text and PPTX slide text remain available while embedded image parts are routed through the bounded OCR path.

**Boundary:** ML Kit OCR quality and first-use model availability still require device testing. Relationship-based image-to-slide/paragraph mapping, charts and vector drawing interpretation, legacy binary Office formats, embedded Office image visual reasoning, representative quality evaluation, and physical-device acceptance remain open. No live provider or device test is claimed.


## Milestone 88 — Deterministic multimodal extraction evaluation suite

**Status:** Cross-format JVM evaluation fixtures committed; exact-head test execution pending.

- Added a deterministic evaluation corpus spanning Markdown, CSV, JSONL, YAML, SQL, HTML, XLSX, DOCX, and PPTX.
- Asserts source identity/revision, handler identity/version, extraction state, bounded input accounting, and format-specific provenance (line, selector, sheet/cell, package part, and slide order).
- Includes malformed and unsafe Office package fixtures plus a resource-limit case that must report RESOURCE_LIMITED rather than silently claim completion.
- Confirms spreadsheet formulas remain inert source evidence and are not evaluated; HTML active content is not executed or fetched.
- Keeps deterministic parser contract tests separate from Android ML Kit OCR quality and remote visual-model quality evaluation.

**Boundary:** This suite does not establish OCR recognition accuracy, handwriting/math/diagram understanding, provider-specific live behavior, or physical-device acceptance. Existing Android OCR instrumentation coverage remains a separate dispatch/failure-path check; CI may skip instrumentation when no emulator is available.

## Milestone 89 — Durable asynchronous visual-analysis jobs

**Status:** Backend queue/API and regression tests committed on the unified integration branch. Exact-head CI and Android client integration remain pending.

- Added authenticated per-device visual-analysis job submission (POST /v1/visual-analysis/jobs), status/result polling (GET /v1/visual-analysis/jobs/{job_id}), and cancellation (DELETE).
- Persisted the complete request and completed result as AES-GCM ciphertext using job-specific associated data. Rendered images, task text, and model output are not stored as plaintext in SQLite.
- Enforced a maximum of three active jobs per device. Jobs are processed by the backend application scheduler; the existing synchronous endpoint remains available for compatibility during client migration.
- Revalidated consent age when the job is accepted. The worker honors that enqueue-time authorization rather than expiring a legitimately queued job while it waits.
- Re-read the device-scoped provider credential at execution time. Revoked or missing credentials fail closed. Deleting the credential or revoking the device cancels queued jobs and requests cooperative cancellation for in-flight jobs.
- Cancellation of a queued job is immediate. Cancellation of a running job becomes CANCEL_REQUESTED; the provider request may already be in flight, so the worker discards the result after completion rather than claiming the remote request was undone.
- On process restart, RUNNING/CANCEL_REQUESTED jobs transition to OUTCOME_UNKNOWN. They are not automatically replayed because the provider may already have accepted the request and a retry could incur duplicate cost.
- Added backend tests for encrypted persistence, successful polling, device isolation, queued cancellation, and conservative restart recovery.

**Boundary:** Android now submits jobs, polls status/results, and requests cancellation when its coroutine is cancelled. Detailed user-visible progress/recovery presentation, backend multi-worker lease ownership, retention/cleanup policy, exact-head CI, live-provider evaluation, and physical-device acceptance remain open. The synchronous endpoint remains only as a compatibility path.

## Milestone 90 — Android durable visual-job lifecycle

**Status:** Implementation committed to PR #132. Exact-head Android CI and recovery verification are pending.

- Added Room schema version 10 and migration 9→10 for visual-job metadata.
- Persisted the backend job ID, source revision, selected pages, consent identity, provider/model, and server status. AES-GCM encrypts source names, paths, task text, and consent metadata in Room. The journal does not store image bytes, provider credentials, or device bearer tokens.
- Reported PENDING, RUNNING, CANCEL_REQUESTED, SUCCEEDED, FAILED, CANCELLED, and OUTCOME_UNKNOWN transitions from the backend transport.
- Added Vault UI history for recent jobs and an explicit OUTCOME_UNKNOWN explanation. The UI warns users to review the original source before they submit a new request.
- Added read-only recovery. After process recreation, the app polls saved job IDs with authenticated GET requests. It does not re-submit images, re-provision provider credentials, or consume consent again.
- Added tests for encrypted Room persistence, the version 9→10 migration, state transitions, and GET-only recovery.

**Boundary:** Result content remains transient in memory after recovery. Backend job retention, process-kill verification on a physical Android device, live-provider quality, exact-head CI, and security review remain open. A successful build does not complete physical-device acceptance.



## Milestone 91 — Visual-job worker capacity and retention

**Status:** Implemented and exact-head CI passed at commit 90ce39a. Multi-process worker coordination and physical-device acceptance remain open.

- Added configurable per-process worker concurrency. Jobs wait for capacity before the worker claims them as RUNNING.
- Added a database-transaction-protected global active-job admission limit across devices, in addition to the per-device cap.
- Added retention cleanup for expired terminal jobs only. RUNNING and unfinished jobs are preserved.
- Added tests for global admission and terminal-only retention.

## Milestone 92 — Caller-enforced XLSX archive budgets (retired)

**Current status:** XLSX-specific handler and tests were removed in Milestone 94. Shared archive budgets remain for retained Office processing.

**Status:** Implemented. Exact-head CI passed before the next extraction batch.

- Enforced caller-supplied ZIP entry count, per-entry expanded bytes, selected workbook bytes, and total expanded bytes.
- Applied per-entry limits to ignored package parts as well as retained workbook parts.
- Bumped the XLSX handler version and added regression tests for each configurable limit.

## Milestone 93 — Cross-format line budgets

**Status:** Implementation committed to PR #132. Exact-head CI is pending.

- Added the shared maxLineCharacters extraction limit for retained line-oriented handlers.
- Markdown, plain text, and retained structured source handlers use bounded line readers. These readers stop before building an oversized line and check cancellation/time during long scans.
- Bumped affected handler versions so derived extraction output can be invalidated when parser semantics change.
- Added adversarial tests for oversized Markdown and structured-source lines.

**Boundary:** This improves intermediate allocation and cancellation bounds. It does not yet add encrypted chunk caching, end-to-end streaming extraction persistence, OCR quality guarantees, or physical-device acceptance.


## Scope decision — focused knowledge-vault content processing (2026-12-18)

**Owner direction:** Implement only the first-priority content capabilities needed for a practical, domain-neutral AI-powered second brain and knowledge vault.

**Active capability scope:**
1. Markdown and LaTeX rendering.
2. PDF text and equation extraction with page-level provenance.
3. Image OCR and mathematical recognition, including a separately evaluated path for handwritten mathematical notation.
4. DOCX text and supported equation extraction with bounded archive/XML processing.
5. Practical recognition and explanation of common charts and diagrams in knowledge materials, gated by exact provider/model capability evidence and representative evaluation.

**Removed by owner direction (2026-12-18):** Dedicated CSV/TSV, XLSX, JSON/JSONL, HTML, and CSS document-analysis/extraction handlers, their registrations, format-specific tests, and the jsoup dependency. Generic JSON serialization and HTML/CSS UI rendering remain where other app functions require them. Historical milestone entries record past implementation and are not current capabilities.

**Other out-of-scope work:** broad website/document analytics, general-purpose data analytics, PPTX expansion, CAD/blueprint reconstruction, and unrelated format-processing work.

**Execution requirements:** Keep the product language and architecture domain-neutral. Preserve original files as canonical sources. Bind derived results to exact source revisions and page/region provenance. Keep local extraction separate from provider upload; require explicit per-operation authorization and revalidate it before dispatch. Evaluate ordinary OCR, printed math, handwritten math, charts, and diagrams separately. Enforce resource budgets, cancellation, uncertainty reporting, stale-result invalidation, and adversarial input tests. Generic vision support is not evidence of specialist quality. DOCX does not imply PPTX support.

**Boundary:** This scope does not authorize broader study automation, autonomous tutoring, multi-agent expansion, or general-purpose analytics. Complete and verify these first-priority capabilities before expanding the content-processing workstream.


## Milestone 94 — Remove retired document-analysis formats

**Status:** Implementation and exact-head CI verified on `19b9fcd732c7903208c7eb38ab94f855f5a2d267`.

- Removed CSV/TSV delimited-record extraction and its parser tests.
- Removed XLSX workbook extraction, its handler, and workbook-specific tests.
- Removed JSON/JSONL document parsing and JSON-only token/path budgets. Kept generic JSON serialization and API/persistence contracts.
- Removed HTML/CSS document extraction, markup parser tests, and the jsoup runtime dependency and third-party notice. Kept unrelated HTML/CSS rendering and styling.
- Removed retired format registrations and spreadsheet-only provenance fields from extraction contracts and UI.
- Preserved Markdown/plain text, retained inert structured source handlers, archive inspection, DOCX/PPTX Office processing, PDF text extraction, and image/scanned-PDF OCR.
- Retained XML parser dependencies required by DOCX/PPTX, PDF/OCR dependencies, and generic JSON dependencies still used elsewhere.

**Acceptance:** Verify the exact PR head with Android build, lint, unit tests, instrumentation compilation/tests, dependency resolution, and CodeQL. Confirm the removed formats do not resolve in either platform registry. Confirm internal JSON, app HTML/CSS, DOCX, PDF, and OCR behavior still compiles and passes its tests.


## Milestones 95–99 — Combined multimodal implementation batch

**Status:** In progress. The five capabilities are being implemented and verified as one batch. Do not mark these milestones complete yet.

**Implemented on the integration branch:**
- Added a read-only Markdown preview for imported Markdown documents with Markwon core and native RaTeX math spans. The preview removes retrieval-passage overlap and does not rewrite the canonical source. It renders inline `$...# Irminsul Progress Milestones

**Purpose:** Track meaningful progress and verification for the current Irminsul product. The active record was reset to zero as part of the product transition.

## Milestone 0 — Product reset and legacy retirement

**Status:** CI-verified; physical-device verification pending.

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
- Removed legacy UI references, audit documents, HTML/CSS captures, and the private account export.
- Removed legacy Android screens, account/network/domain features, progression calculators, bundled datasets, old Room schema snapshots, and their tests.
- Retained the Android build/signing/CI foundation, AI provider configuration, Android Keystore credential storage, provider transports, generic context compiler, tool runtime, and agent orchestrator. Replaced the legacy reference palettes and dense UI tokens with a neutral Irminsul Material 3 theme.
- Replaced product-specific assistant context categories with profile, memory, knowledge, projects, tasks, decisions, external sources, and deterministic results.
- Primary navigation is Home, Assistant, Library (Memory and Knowledge sections), Projects, and Agents. Settings stays secondary; the persistent top app bar is removed.
- Added a one-time on-device cleanup for the old database, account preferences, legacy service credentials, and its Keystore alias. Assistant provider settings and credentials are explicitly preserved.
- Kept the current Android application ID and signing configuration to preserve installation continuity.

**Current evidence:**
- Main is at 65592cde.
- Build run 1987 passed unit tests, Android instrumentation, lint, Debug APK build, and signature verification for the current source implementation.
- Build run 1989 passed unit tests, lint, Debug APK build, and signature verification on the current main commit.
- CodeQL run 519 passed on 65592cde.
- No physical-device verification is claimed.

**Exit criteria:**
- [x] Active product documentation describes Irminsul's new purpose.
- [x] Legacy reference documents and the private account export are removed from the active product tree.
- [x] Legacy source, tests, and bundled assets are removed from the active source tree.
- [x] Reusable Android, AI provider, security, build, and CI foundations are retained.
- [x] One-time cleanup for old on-device account data is implemented with a test.
- [x] New foundation passes CI, including unit tests, Android instrumentation, lint, and Debug APK/signature checks.
- [ ] New build is installed and checked on the physical Android device.

## Milestone 1 — Durable memory foundation

**Status:** CI-verified; encrypted persistence, capture/review, local search, encrypted portable archive, user-facing export/restore, and atomic no-overwrite restoration are merged. Physical-device verification remains outstanding.

**Implemented:**
- Typed memory categories, lifecycle status, provenance source types, timestamp/confidence validation, schema versioning, supersession metadata, and mandatory chronological revision history.
- Room stores AES-GCM-encrypted record and revision payloads.
- Android Keystore protects the app-scoped encryption key.
- The repository supports insert-only creation, retrieval, bounded recent listing, and append-only revision updates.
- App-scoped repository wiring and capture/review UI are merged.
- Revision writes use an expected-revision check inside a transaction to reject stale updates.
- User-provided, imported, external, deterministic, and AI-inferred origins remain distinct.

**Verification:**
- Encrypted persistence passed required CI checks in PR #24.
- App wiring and capture/review passed Build Debug APK and CodeQL in PR #25.
- Local search passed Build Debug APK #2022 and CodeQL #552 on PR #26 head `28578ebac71ac9ca1f847e018790aaa118bc1ed7`.
- The build job ran Android Lint, unit tests, Android instrumentation tests on Android 17 API 37.2, Debug APK packaging, and signature verification.
- The CodeQL Java/Kotlin analysis and actions analysis passed.
- No physical-device verification is claimed.

**Latest:**
- PR #27 added the versioned AES-256-GCM archive using PBKDF2-HMAC-SHA256 and a user-controlled recovery key, plus complete record export and transactional no-overwrite bulk import.
- PR #28 added an encoder-side revision-count guard so the app cannot create archives that its decoder would reject.
- PR #30 added the Android document-provider export/import workflow, bounded 32 MiB file reads, transient recovery-key entry, and UI/service tests.
- Build Debug APK #2042 and CodeQL #572 passed on PR #30 head `253c158a4da2edd2aefce51411d0a6fe40abd418`.
- The build ran Android Lint, unit tests, Android instrumentation tests on Android 17 API 37.2, Debug APK packaging, and signature verification.
- CodeQL Java/Kotlin and Actions analysis passed.
- PR #30 was squash-merged as `13e577d020bb76b1783aac81f47ff47dffe64b54`.
- No physical-device verification is claimed.

## Milestone 2 — Assistant foundation

**Status:** In progress; text conversation, provider routing, opt-in local-memory context and read-only search, and encrypted local conversation persistence are implemented and merged/CI-verified as separate slices. Physical-device verification and scoped write-action permissions remain outstanding.

**PR #31:**
- Connects the existing provider registry, OpenAI-compatible and Anthropic transports, secure credential repository, consent checks, and context compiler to a native Assistant screen.
- Each turn can include up to five matching local memory records only when the user explicitly enables the per-turn option.
- Memory context carries category, status, source type, source ID, capture/effective timestamps, confidence, and revision count.
- Missing or failed local search is represented as a distinct context state; no records are fabricated.
- Unregistered provider action proposals are rejected and never executed.
- Android Lint, unit tests, Android 17 API 37.2 instrumentation, Debug APK packaging/signature verification, and both CodeQL analyses passed on PR #31 head `b5523dfad208d6181a5f1917794181ba6d187842`.
- PR #31 was squash-merged as `b387188a213f424b677c8819709e14b56a06c277`.

**PR #32 — encrypted conversation history:**
- Adds a dedicated Android Keystore AES-GCM key for conversation titles and message bodies
- Room conversation/message tables
- a non-destructive version 1-to-2 migration
- transactional ordered appends and atomic user/assistant turn completion
- complete conversation listing
- reopen/delete controls
- and recovery of interrupted pending turns as failed.
- Unit and instrumentation tests cover successful/failed turns, ciphertext-at-rest, ordered restoration, deletion isolation, file-backed reopen, and preservation of existing encrypted memory rows during migration.
- Build Debug APK #2066 and CodeQL Java/Kotlin plus Actions analyses passed on PR #32 head `38d5aec64482714469d9e23ccda0ed129b4ac80f`.
- PR #32 was squash-merged as `19465b2b9cfd2f2523511abc060738ee926d0540`.
- Main post-merge Build Debug APK run `47755798807` and CodeQL run `47755798748` also passed.

**PR #33 — opt-in read-only local-memory search:**
- Connects the provider-neutral dispatcher and orchestrator to chat.
- The per-turn memory opt-in exposes only `memory.search` over the 100 most recent encrypted records, with up to five matches per call and a three-call limit.
- The dispatcher validates tool arguments; no write, destructive, or external action is registered.
- Build Debug APK run `47757250345` and CodeQL run `47757250215` passed on head `e1c0a7990d14443b75247fe82d0ff97d0e2a1897`.
- PR #33 was squash-merged as `0b6627918d2d8f4d9f39d7c0a0761c513d8f4e67`.
- Post-merge Build Debug APK run `47764975626` and CodeQL run `47764975636` were still running at the start of PR #34.

**PR #35 — encrypted tool activity history:**
- Merged as `a1629c687b3168b5680b92d309b807f6159db266`.
- Tool-call and tool-result summaries are encrypted with conversation history and committed atomically with the user turn and assistant response.
- Raw arguments and returned memory-record payloads are not copied into history.
- Restored activity remains local-only and is excluded from provider context.
- PR-head and post-merge Build Debug APK and CodeQL checks passed.

**PR #36 — scoped assistant action confirmation:**
- Merged as `bb5e762ca9ef3c44b0662919446c0b488dada747`.
- The assistant can pause for a native per-action approval dialog.
- Approval is bound to the exact tool call and arguments; state and provider authorization are revalidated after the wait.
- Denial, dismissal, and cancellation fail closed.
- No persistent, destructive, or external action tool is registered; memory search remains read-only.
- PR-head Build Debug APK (including unit and instrumentation tests) and both CodeQL analyses passed.
- Post-merge Build Debug APK and CodeQL checks passed.

**PR #37 — five-destination navigation and header removal:**
- Merged as `3ef1783923ccf045eaf6cb3c87609dc2b79d7bdf`.
- Home, Assistant, Library, Projects, and Agents are the five primary destinations; Memory and Knowledge are Library sections; Settings remains secondary.
- Destination state is preserved.
- The persistent top app bar is removed, with the Irminsul title shown only on Home.
- PR-head Android build, lint, unit and instrumentation tests, and both CodeQL analyses passed.
- Post-merge verification is running.
- PR #34 was closed as superseded.

**PR #38 — reference-driven UI standard:** Merged as `c2587430a498eee628eace983b738d3c0554a6d4`. `docs/UI_UX_REFERENCE_GUIDE.md` now requires Material/Android platform guidance, Google Compose reference implementations, and UI/UX Pro Max to inform substantial UI work. PR-head Build Debug APK and CodeQL passed.

**Current UI audit — PR #39:**
- Audited the existing Compose shell, Home, Assistant, Library/Memory, provider settings, design tokens, navigation, and system insets against the reference guide.
- Implemented a compact 64dp bottom destination row with navigation inset handling, a task-led Home screen, aligned/constrained chat bubbles, shorter per-turn memory disclosure, accessible full-row consent toggles, lazy keyed memory records, and secondary/collapsed backup controls.
- Removed unused duplicate typography roles and recorded contrast checks plus remaining device acceptance in `docs/UI_UX_REFERENCE_GUIDE.md`.
- CI pending.

**Acceptance still outstanding:** PR #37 post-merge verification; PR #39 CI and rendered-screen/device verification; physical-device provider, memory-search, conversation lifecycle, confirmation-dialog, navigation, keyboard, and large-font checks.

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

## Milestone 3 — Knowledge layer

**Status:** In progress; the first domain-contract slice is open in PR #40. No persistence, extraction, or graph UI is claimed yet.

**PR #40 — provenance-aware graph contracts:**
- Adds stable-ID entities and typed, directed relationships.
- Assertions preserve source type, source ID, capture time, and optional confidence.
- User-confirmed assertions remain distinct from AI inferences.
- Relationships separate recorded time from real-world validity time and support active, disputed, superseded, and archived states.
- Domain validation rejects invalid identities, confidence values, self-links, invalid chronology, and inverted validity intervals.
- Focused unit tests cover these invariants.
- Build, lint, instrumentation, and CodeQL checks are pending.
- Physical-device acceptance is not applicable to this domain-only slice.

**Next slices:**
- relational Room persistence with non-destructive migration and transactional relationship integrity; repository tests for entity/relationship lifecycle and temporal queries; then a focused Knowledge section UI for browsing/searching entities and their relationships.
- Do not add a graph database or visual graph before interaction and query needs justify it.

### Knowledge layer — encrypted persistence foundation

**Status:** In progress in PR #41. Room entities and indexed directed-edge queries enforce both relationship endpoints with cascading foreign keys. Multi-record graph insertion is transactional. Database migration 2→3 is additive and preserves existing memory and assistant-conversation rows.

**Encryption and repository:**
- Added an Android Keystore AES-GCM cipher with separate payload domains for entities and relationships.
- Names, descriptions, types, relationship semantics, and provenance are encrypted.
- Opaque IDs, edge endpoints, and indexed timestamps remain as relational metadata.
- Ciphertext is authenticated against package, payload type, record ID, and both relationship endpoints; decrypted timestamps are checked against indexed metadata.
- The Room repository provides entity and relationship create/update/read/delete operations, adjacency queries, and bounded recent queries.

**Verification coverage:**
- Instrumentation tests cover foreign-key enforcement, cascade deletion, transaction rollback, directed adjacency, migration preservation, encrypted round trips, plaintext absence, ciphertext tampering, record-ID swapping, and timestamp tampering.
- CI is required to validate the implementation; physical-device acceptance is not claimed.

## Milestone 4 — Project and task workspace

**Status:** CI-verified; physical-device acceptance remains outstanding.

**Delivered across PRs #45–#50:**
- Project and task domain contracts;
- encrypted Room persistence using Android Keystore AES-GCM;
- non-destructive database migration 3→4;
- relational integrity for project/task ownership and parent-child tasks;
- native project/task management;
- state coordination and concurrency protection;
- task editing, priority, due dates, and subtasks;
- and explicit confirmation before deleting a task whose removal cascades to its subtasks.
- Project and task payloads remain encrypted at rest.
- Migration, cipher integrity, repository, ViewModel, and UI behavior have automated coverage.
- PR #50 merged as `1ddafd8a81a2cf83b19c801287c22439e823a42c`; required Android build and CodeQL checks passed.
- No physical-device acceptance is claimed.

## Milestone 5 — Agent workspace foundation

**Status:** CI-verified; physical-device acceptance remains outstanding.

**Batch scope:**
- Replace the Agents placeholder with a native workspace for creating, editing, disabling, and deleting agent profiles; manually launching focused, read-only provider tasks; and reviewing encrypted run history.
- Agent profile instructions, task prompts, and results are stored in Room as AES-GCM ciphertext protected by Android Keystore.
- Database migration 4→5 adds agent profile/run tables without rewriting existing data.
- Run status and timestamps are authenticated as associated metadata.
- Foreign-key deletion cascades run history with its profile.
- Runs do not attach local memory or enable app tools.
- Interrupted queued/running records are marked failed on the next workspace load rather than presented as successful.

**Explicit boundary:**
- This is a manually invoked, single-turn agent capability.
- It does not claim autonomous delegation, durable background execution, scheduled or condition-based automation, external integrations, or backend orchestration.
- Those remain in the hybrid backend phase.
- Automated tests cover profile lifecycle, successful and failed runs, disabled-agent enforcement, interruption recovery, ciphertext-at-rest, metadata tampering, deletion cascades, and migration preservation.
- PR #51 merged to main as `e2591989865e97a807512ca89e040c9391dfd083` after the required Android build and CodeQL checks passed.
- Physical-device verification remains outstanding.

## Milestone 6 — Hybrid automation control plane

**Status:** Complete. PR #52 merged to `main` as `76a34a3391f70cd4c011bf88b03670f7ac4a916e` after backend tests, container/Compose validation, Android build, and Java/Kotlin, Python, and Actions CodeQL checks passed. Physical-device deployment acceptance remains outstanding.

**Batch scope:**
- Add a self-hostable FastAPI service under `backend/`, Python 3.12 packaging, Dockerfile/Compose deployment, and a dedicated backend test workflow.
- Support pairing-secret device enrollment and hashed, revocable device bearer tokens.
- Provide interval automation CRUD, manual run queueing, and durable scheduled run creation.
- Authenticate workers with expiring leases and heartbeats.
- Apply bounded exponential retry and support run cancellation.
- Bind approval hand-offs to the SHA-256 digest of the exact proposed action payload.

**Security:**
- Schedule prompts, run prompts, results, errors, and approval summaries use AES-256-GCM authenticated encryption with record/purpose associated data.
- The service stores only hashes of device and worker lease tokens.
- A separately managed 32-byte encryption key is mandatory; it must be backed up separately from the database.
- Compose binds to loopback by default; public deployment requires TLS termination.

**Explicit boundary:**
- This is the durable scheduling and queue control plane, not an autonomous agent runtime.
- The included worker calls one configured OpenAI-compatible provider but cannot execute tools, arbitrary code, or integrations.
- Approved-action jobs are withheld from this read-only worker; future tool-capable workers must opt in and verify the approved digest.
- Android pairing and automation controls, event-based triggers, PostgreSQL/multi-instance support, and hosting selection remain future work.
- SQLite is supported only for a single service instance.
- Backend unit/integration tests and CI verification passed.
- No hosted deployment or physical-device acceptance is claimed.


## Milestone 7 — Android automation pairing and workspace

**Status:** Complete. PR #54 merged to `main` as `0ac78a7fa24bfee77fa344dc2fd16d9b3af96bd8`. The current-head Android build and CodeQL Java/Kotlin, Python, and Actions analyses passed. A duplicate build run was cancelled; the successful build is the acceptance evidence. Physical-device pairing with a deployed service remains outstanding.

**Batch scope:**
- Connect the native Agents workspace to the hybrid automation service.
- Add device enrollment, secure bearer-token storage with Android Keystore AES-GCM, HTTPS-only remote transport, schedule creation and editing from local agent instructions, pause/resume/delete/manual-run controls, remote run history, cancellation, and digest-bound approval decisions.

**Security and boundaries:**
- The pairing secret is used only for enrollment and is not persisted.
- The returned device token is encrypted at rest and can be revoked remotely.
- Remote cleartext HTTP is rejected by the Android client, including localhost; HTTP is allowed only inside MockWebServer tests.
- Schedule creation requires explicit consent because the encrypted prompt is forwarded to the configured provider on each run.
- Server-confirmed invalid tokens are cleared locally, while network failures preserve credentials for retry.
- Schedule prompts include a snapshot of the selected local agent's role and instructions; later edits to the local profile do not silently change an existing server schedule.
- The remote worker remains read-only and has no tools, local memory, or external integration access.

**Acceptance:**
- Unit tests cover pairing, authenticated requests, schedule serialization, URL restrictions, approval digest handling, and ViewModel orchestration.
- Android instrumentation verifies device-token encryption and key removal.
- Required Android build, unit tests, instrumentation, and CodeQL passed on the merged head.
- Physical-device pairing with a deployed service remains a separate acceptance step.


## Milestone 8 — Event-driven automation foundation

**Status:** Complete. PR #55 merged to `main` as `61b9dfea604e3602958353485da2c818b7b06d1b`. Backend tests, source compilation, container image build, Compose validation, Android Debug build, and CodeQL Python/Java-Kotlin/Actions analyses passed. Physical-device and deployed event-source acceptance remain outstanding.

**Batch scope:**
- Add authenticated event-trigger CRUD and event ingestion to the existing FastAPI control plane.
- Triggers match exact event types and optional exact typed scalar fields.
- A matching event creates a durable run using a snapshot of the trigger prompt plus bounded event context.
- Event receipt hashes provide idempotency so retries do not create duplicate runs.
- Trigger deletion cancels queued, retry-waiting, and approval-waiting runs while preserving history.

**Security and data integrity:**
- Event payloads are limited to 8 KiB, 32 flat scalar fields, and bounded key/value lengths.
- Event IDs are stored only as SHA-256 hashes.
- Trigger prompts and match criteria use AES-256-GCM with record-specific associated data.
- Event context is labelled as untrusted data in the generated prompt.
- A non-destructive SQLite schema extension adds event-trigger ownership to run history and preserves existing runs.
- Event receipt retention/cleanup is not yet implemented and must be addressed before long-lived high-volume deployment.

**Acceptance:**
- Verify event type and exact typed-field matching, non-matching events, duplicate event delivery, trigger enable/update/delete lifecycle, queued-run cancellation with retained history, payload validation, ciphertext-at-rest, migration from the previous runs schema, backend test suite, container validation, and Python CodeQL.
- The included worker remains read-only and single-turn; event triggers do not add tool execution, app-memory access, or external integration permissions.
- Android trigger management and event-source integrations are not part of this backend foundation batch.


## Milestone 9 — Android event-trigger workspace

**Status:** Implementation in progress on `feature/android-event-trigger-workspace`; Android build and CodeQL pending.

**Batch scope:**
- Extend the native Agents workspace to list, create, edit, pause/resume, and delete remote event triggers.
- The Android service repository uses the authenticated event-trigger API and parses exact scalar match fields.
- The ViewModel validates event type and match-field JSON, snapshots the selected agent instructions into the trigger prompt, and requires explicit consent before creating a trigger.
- The UI explains that event payloads are forwarded to the configured provider and that no event source is automatically connected yet.

**Security and behavior:**
- Device credentials continue to use the existing Keystore-backed store and HTTPS-only transport.
- Trigger prompts are bounded by the backend's 8,000-character limit.
- Event payloads are untrusted context and must not be interpreted as instructions.
- Deleting a trigger confirms the action and informs the user that queued runs will be cancelled while history remains.
- No Android background event polling or automatic project/task data sharing is introduced.

**Acceptance:**
- Repository tests cover authenticated trigger create/list/update/delete serialization and parsing.
- ViewModel tests cover consent, instruction snapshotting, invalid event types/JSON, and trigger lifecycle.
- Android Lint, unit tests, instrumentation where required, Debug APK packaging/signature verification, and CodeQL must pass.
- Physical-device UI acceptance remains separate.


## Milestone 10 — Scoped event-source credentials

**Status:** Implementation in progress on `feature/scoped-event-source-credentials`; backend tests, Android build, and CodeQL pending.

**Batch scope:**
- Add separately provisioned credentials for external event publishers.
- A paired device can create, list, and revoke up to 25 active named sources.
- Each source receives a cryptographically random token shown only once; only its SHA-256 hash is stored.
- Each source is restricted to an explicit allowlist of 1–20 unique event types.
- The token authenticates exclusively to event ingestion and cannot access device APIs, triggers, schedules, or run history.
- Source credentials are bound to their parent device and are automatically revoked when that device disconnects.
- Event IDs are deduplicated within the source identity, preventing unrelated publishers from colliding on identical IDs.

**Android:**
- Native Agents workspace supports source creation with explicit event-type allowlists, status listing, revocation, and a one-time copy dialog.
- The raw token is transient in ViewModel state and is not persisted.
- External publishers must use the `X-Event-Source-Token` header.
- Existing paired-device event ingestion remains compatible for app-owned publishers.

**Acceptance:**
- Backend tests cover token hashing, source isolation, per-source idempotency, ownership checks, active-source limits, and cascading device revocation.
- Android repository/ViewModel tests cover API parsing, one-time token handling, and revocation.
- Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL must pass.
- No vendor-specific integration or physical-device acceptance is claimed.

## Milestone 11 — Graph-aware temporal retrieval

**Status:** Complete. PR #61 merged to `main` as `78446b1024d9168e5261d643246a209b9b74180f`. Build Debug APK and CodeQL Advanced passed on the exact merged head `0e202a193d2ecb31de5b468e932f9c6da853248c`. No device-level acceptance is claimed.

**Batch scope:**
- Extend the shared retriever from lexical entity matching to bounded one-hop graph retrieval.
- A matched entity can contribute its directed relationships and neighboring entity evidence.
- Entity, edge, and neighbor candidates are ranked together before the caller's result limit is applied.
- Relationship validity uses half-open interval overlap semantics, distinct from recorded time and capture time.
- Structured assistant context preserves relationship direction, type, status, source type, recorded time, validity start/end, and provenance.

**Trust and privacy:**
- The existing encrypted relational knowledge repository remains canonical.
- Graph expansion does not traverse inferred, disputed, or superseded relationships by default; callers must explicitly opt into unverified evidence.
- Knowledge retrieval remains behind independent per-turn Assistant consent.
- No plaintext index, embedding provider, vector database, or graph database is introduced.

**Acceptance:**
- Verify one-hop expansion and directed edge identity;
- interval overlap and boundary exclusion;
- inferred-edge opt-in;
- no-match short-circuiting;
- bounded entity/relationship scans and result count;
- shared coordinator filtering of interval evidence;
- assistant context preservation;
- Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL.
- Physical-device acceptance remains separate.

## Milestone 12 — Encrypted document ingestion and Library

**Status:** Implementation in progress on `feature/encrypted-document-ingestion`; CI and Android migration/instrumentation verification pending.

**Batch scope:**
- Add a Documents section to Library.
- Users can select local plain-text and Markdown files through Android's Storage Access Framework.
- Imports enforce a 5 MiB source-file limit, strict UTF-8 decoding, a 250,000-character extraction ceiling, at most 250 passages, and 1,200 characters per passage with bounded overlap.
- Unsupported formats, invalid text, empty content, and oversized files are rejected instead of silently producing incomplete records.
- The app stores a local encrypted copy and source attribution metadata; it does not modify the original file.
- Users can list and delete imported documents.

**Security and data integrity:**
- A dedicated Android Keystore AES-GCM key encrypts titles, MIME types, source URIs, and passage text.
- Room migration 5-to-6 adds an encrypted document table without rewriting prior records.
- The shared retrieval service exposes document passages as imported evidence with source IDs, titles, MIME types, and provenance.
- Assistant document sharing has an independent per-turn consent switch, reset after sending and when starting or opening a conversation.
- No document content is uploaded unless that separate consent is enabled and the selected provider's existing data-sharing authorization is valid.
- Delete removes the canonical encrypted row, so future retrieval cannot return its passages, and attempts to release the persisted source permission.

**Format boundary:** This batch supports UTF-8 plain-text and Markdown only. PDF, office documents, images/OCR, web pages, background folder watching, and automatic cloud ingestion are not included. No vector database or plaintext search index is added.

**Acceptance:**
- Verify strict decoding, source-size limits, and passage segmentation/overlap.
- Confirm temporary byte-buffer clearing and AES-GCM confidentiality/tamper detection.
- Verify encrypted Room persistence, search ranking/limits, and deletion propagation.
- Test non-destructive migration from schema 5 to 6 and Library navigation.
- Verify Assistant consent isolation.
- Pass Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL.
- Physical-device acceptance remains separate.


## Milestone 13 — Consent-gated conversation retrieval

**Status:** Integrated with Milestone 12 on `feature/encrypted-document-ingestion`; CI verification pending.

**Batch scope:**
- Restore bounded lexical retrieval over the canonical encrypted conversation store alongside document retrieval.
- The adapter scans at most 200 newest eligible messages and retains conversation/message identity, role, timestamps, and provenance.
- Tool activity, pending turns, and failed turns are excluded.
- User-authored messages are user-confirmed evidence; assistant-generated responses remain inferred and are excluded by the shared retrieval coordinator by default.

**Consent and privacy:**
- Conversation history and imported documents each have independent per-turn Assistant sharing controls.
- Neither control enables the other.
- Both reset after sending and when starting or opening another conversation.
- No conversation read occurs without its own consent.
- Retrieved context is bounded and retains evidence state and provenance.

**Acceptance:**
- Verify both controls independently and ensure no repository reads without consent.
- Preserve user/assistant trust-state separation and exclude inferred assistant responses by default.
- Confirm bounded encrypted-store reads and exclude tool activity, pending turns, and failed messages.
- Pass Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL.
- Physical-device acceptance remains separate.


## Milestone 14 — Unified lexical retrieval across local sources

**Status:** CI-verified and merged. PR #65 squash-merged to `main` as `688840eff81e6441311ed341ee9d1a75563de8ea`.

**Outcome:**
- Added one shared Unicode-aware lexical matcher for encrypted memory, documents, conversations, knowledge graph, projects, and tasks.
- Whole-token boundaries prevent substring false positives; query terms are bounded and deduplicated; normalized coverage scoring is shared across source adapters.
- Memory retains its all-terms requirement, while source-specific ranking, trust, temporal filtering, and bounded-read behavior remain intact.

**Verification:** Exact PR head `43f04d5567fb52fb1c4f58943e4485b80b4b5039`: Android build passed; CodeQL Advanced and Java/Kotlin, Python, and Actions analyses passed; dependency submission passed. No outstanding review threads. No physical-device acceptance is claimed.

## Milestone 15 — Vault-first knowledge and external storage architecture

**Status:** Completed and merged in PR #66 (`e38a11b6601676d23fd101e1c06b1159347674ba`). All Android build and CodeQL checks passed.

**Batch scope:**
- Clarify Irminsul's intended role as a substantially improved Obsidian replacement with a user-owned folder-based vault.
- Define canonical Markdown/files versus derived indexes and structured application records;
- preserve links, frontmatter, attachments, and unknown metadata;
- distinguish primary storage, offline cache, synchronization, and versioned backup;
- establish Android SAF as the initial user-mediated external-folder boundary;
- and specify future USB/SSD, cloud-provider, and NAS adapters without claiming they already exist.

**Safety requirements:**
- Provider-specific capabilities must be verified.
- Handle removable/unavailable storage, revoked permissions, interrupted operations, concurrent edits, and deletion propagation without silent data loss.
- Sync is not backup.
- Keep vault content local unless source-specific and per-turn authorization permits remote sharing.
- Make derived retrieval data rebuildable and traceable to source versions.

**Acceptance:**
- Product and engineering docs consistently describe the vault-first direction and current limitations;
- the dedicated architecture document defines canonical/derived data, storage roles, provider constraints, synchronization safety, privacy, and staged delivery;
- README does not overstate current implementation;
- all changed documentation links and references resolve.

**Verification:** PR #66 was squash-merged. Android build and CodeQL checks passed. The documentation acceptance criteria were met; physical-provider behavior remains a separate future acceptance item.


## Milestone 16 — Initial folder-backed Markdown vault

**Status:** Complete. PR #67 squash-merged to `main` as `53194e49037cc8aef52f76f2d8a68f0c00ed60aa`. Android build and all CodeQL analyses passed on exact head `fe88c7ef9c9dc5b0c95420b084d42dea3c806bfc`.

**Implemented foundation:** Added a domain-level vault repository contract and Android Storage Access Framework adapter. Users can select a folder, persist read and write permissions independently, and reconnect when grants are revoked. Provider URIs and document IDs remain opaque; no filesystem paths or atomic-rename behavior are assumed.

**Vault experience:**
- Added a Vault section inside Library.
- It discovers Markdown files recursively with bounds of 500 Markdown files, 5,000 visited documents, and eight directory levels.
- It opens bounded UTF-8 previews (maximum 2 MiB) and creates new root-level Markdown notes only when persisted write access and provider directory-create capability are available.
- Existing files are checked for duplicate names and are never opened for overwrite.

**Safety and preservation:**
- Filename validation rejects path separators, control characters, blank names, and overlong names.
- Reads preserve original Markdown text, including frontmatter and unknown syntax, without normalization or rewriting.
- File content stays in the selected provider; the vault is not copied into encrypted document-import storage.

**Explicitly not included:** Existing-note editing, rename/delete, attachment browsing, metadata/frontmatter parsing, link/backlink indexing, vault retrieval/RAG integration, multi-device sync, backup, dedicated cloud/NAS adapters, and physical-device verification.

## Milestone 17 — Revision-aware Markdown note editing

**Status:** Complete. PR #68 squash-merged to `main` as `e27988ab4f677faeedef81b347b808858f445645`. Android build and all CodeQL analyses passed on the exact PR head.

**Batch scope:** Add editing of existing Markdown notes directly in the selected vault. The editor preserves the full source text, including frontmatter and unknown Markdown syntax. Saving is bounded to 2 MiB UTF-8 and requires a writable provider and writable document.

**Conflict protection:**
- Each read captures a SHA-256 revision of the exact source bytes.
- Before saving, the repository rereads the file and rejects the save if its revision differs; it checks again immediately before opening the output stream and verifies the resulting bytes after writing.
- The editor offers an explicit reload path after a detected external change.
- It never silently merges or discards external edits.

**Provider limitation:**
- SAF does not provide a universal transactional compare-and-swap contract.
- A provider can still change a file in the narrow interval between the final revision check and the write.
- Post-write verification detects many provider anomalies but cannot make arbitrary provider writes atomic.
- The UI and architecture documentation disclose this limitation; provider-specific transactional guarantees require separate adapters.

**Acceptance:**
- Verify deterministic SHA-256 revisions, external-change rejection, writable capability checks, bounded UTF-8 editing, preservation of source text, save verification, error recovery, Android Lint, unit/instrumentation tests, Debug APK packaging, and CodeQL.
- Physical-device testing must include editing through at least one local SAF provider and one cloud-backed provider before compatibility is claimed.

## Milestone 18 — Read-only Markdown knowledge model

**Status:** Complete. PR #70 squash-merged to `main` as `fda65f452aa3892df921579ea7758585036434d3`. Android build and all CodeQL analyses passed on exact head `020189573528154d7eb9b667e800eb73265107ff`.

**Batch scope:** Add a conservative parser for common YAML frontmatter scalars/lists, title fallback, aliases, tags, headings, wikilinks, embeds, and local Markdown links. Display derived metadata when a note opens. The original source remains canonical and is edited as raw Markdown.

**Preservation boundary:** This is not a complete YAML implementation. Unknown fields, nested structures, unsupported syntax, and formatting remain untouched because parsed metadata is never serialized back. Fenced and inline code are excluded from tag/link extraction. External URLs are not treated as local references.

**Acceptance:** Unit tests cover frontmatter, malformed delimiters, tags/code exclusions, wiki-link aliases/headings/embeds, local links, external URL exclusion, and title fallback. Android build, lint, tests, and CodeQL must pass on the exact PR head. Link resolution, backlinks, attachment inventory, and vault retrieval remain subsequent work.


## Milestone 19 — Bounded vault link resolution and backlinks

**Status:** Complete. PR #71 squash-merged to `main` as `f618bfa0b45ccd74ea537ea6150911e51ff236a3`. All Android build and CodeQL checks passed on exact head `a4fdbbca99a6af5914442e8a83ca7a0575d0332f`.

**Batch scope:** Resolve Markdown note links using exact normalized relative paths first, then unique filenames, parsed titles, and aliases. Distinguish resolved, missing, and ambiguous links. Calculate backlinks from notes in a bounded snapshot and show the results in the note view.

**Resource limits:**
- Each note opening indexes at most 100 notes and 8 MiB of source text.
- Related notes larger than 256 KiB and notes with unknown sizes are skipped; unavailable files do not prevent opening the selected note.
- The UI reports the number of notes indexed and omitted.
- This is an on-demand bounded scan, not a persistent full-vault index.

**Preservation and safety:** Link resolution is derived from original Markdown and file metadata. It does not rewrite links, rename files, or modify frontmatter. Exact relative paths take precedence over ambiguous basename matches. External links remain excluded by the Markdown parser.

**Acceptance:** Unit tests cover relative paths, parent-directory normalization, extensionless links, aliases, ambiguous filenames, and backlinks. Android lint, unit/instrumentation tests, Debug APK packaging, and CodeQL must pass on the exact PR head. Provider-specific link and attachment behavior remains subject to physical-device testing.


## Milestone 20 — Bounded vault attachment discovery

**Status:** Complete. PR #72 squash-merged to `main` as `733dce094c69af3378f9d33450692dc41f0570ae`. Android build and CodeQL checks passed on the merged PR head.

**Batch scope:** Extend the SAF vault adapter to discover a bounded inventory of common media and document attachments. Preserve provider document IDs, relative paths, MIME types, sizes, and opaque content URIs. Add a conservative Markdown attachment-reference classification and show the discovered inventory in the vault screen.

**Opening boundary:**
- Eligible files may be handed to an installed external viewer with a read-only content URI grant.
- Irminsul does not copy, execute, or parse attachment contents in this batch.
- The allowlist includes common raster images, PDF, audio/video, CSV, and JSON; SVG, HTML, scripts, executables, archives, and unknown formats are excluded.
- Opening is disabled when size is unknown or exceeds 25 MiB.
- This is not an in-app preview renderer.

**Resource limits:** Attachment discovery is bounded by the existing eight-level directory depth and 5,000 visited-document limit, with at most 500 attachments returned. The selected provider remains the source of truth; unavailable providers or revoked grants are surfaced through the existing vault error handling.

**Acceptance:** Unit tests cover the attachment type allowlist and Markdown reference classification. Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL must pass on the exact PR head. External viewer availability and SAF content-URI behavior require physical-device testing and are not claimed from CI.

## Milestone 21 — Bounded vault-aware lexical retrieval

**Status:** Complete. PR #73 squash-merged to `main` as `ea17f6623bdf330c4be8c7574edad8de8324419e`. Android build, lint, unit/instrumentation tests, Debug APK packaging/signature verification, and all CodeQL analyses passed on exact head `5edff1dfcfb6bbc1b44287449dd2af2f8e49f37d`.

**Delivered scope:**
- Search vault paths, filenames, titles, aliases, tags, headings, and Markdown content on demand.
- Rank metadata matches above body-only matches.
- Return bounded snippets, relative paths, source revisions, and links to the original note.
- Reuse the shared whole-token lexical matcher.
- Limit each search to 100 candidate notes, 256 KiB per note, 8 MiB of source text, and 50 results.

**Privacy and limits:**
- Read the selected SAF provider directly.
- Do not create a persistent plaintext index, embedding store, or remote request.
- Keep results ephemeral and original Markdown canonical.
- This is bounded lexical retrieval, not semantic search, attachment text extraction, a persistent full-vault index, or full Hybrid Graph RAG.
- Physical-provider latency and compatibility still require device testing.

**Verification:** All required automated checks passed on the exact PR head. No physical-device acceptance is claimed.


## Milestone 22 — Consent-gated Assistant retrieval from the Markdown vault

**Status:** Complete. PR #75 squash-merged to `main` as `b09cf38cc9420fce32d4fbc7b8bbc24e1fea8efe`. Android build, instrumentation tests, Debug APK packaging/signature verification, and all CodeQL analyses passed on the exact merged head.

**Batch scope:**
- Register the selected folder-backed Markdown vault as an independent source in the shared retrieval service.
- Add a separate Assistant per-turn consent control. Vault sharing does not enable imported-document, memory, project, knowledge, or conversation access.
- Retrieve source files on demand. Keep Markdown files canonical and do not persist a plaintext search index.
- Include the relative path, exact source revision, matched fields, and retrieval timestamp in evidence provenance.
- Treat retrieved note content as untrusted evidence, not instructions.

**Resource and privacy limits:**
- Scan at most 100 Markdown candidates, 256 KiB per note, 8 MiB of source text, and 50 results.
- Skip files with unknown sizes or files that exceed the per-note or total-byte limits.
- Do not include provider URIs or storage credentials in model context.
- Do not read the vault when its per-turn consent is disabled.
- Vault content is sent to the selected AI provider only when this source is enabled for the turn and the existing provider authorization remains valid.

**Acceptance:**
- Verify bounded reads, unknown/oversized file handling, no-vault behavior, path/revision provenance, and independent consent.
- Verify consent resets after sending and when starting or opening a conversation.
- Pass Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL.
- Physical-provider latency and compatibility remain subject to physical-device testing.

**Verification:** Exact PR head `4326e2cf3170d23a950283f932815b7c7d9911bf` passed Android Lint, unit tests, instrumentation tests, Debug APK packaging/signature verification, and all CodeQL analyses. No physical-device acceptance is claimed.


## Milestone 23 — Retrieval evaluation baseline

**Status:** In progress. The lexical baseline is merged. Structured synthetic evaluation controls are in the current implementation batch.

**Delivered baseline:**
- Fixed synthetic corpus and explicit relevance labels.
- Precision@5, Recall@5, mean reciprocal rank, and nDCG@5.
- Exact lexical cases and paraphrase controls that expose lexical limitations.
- No private vault content, production user records, embeddings, or persistent index.

**Current expansion:**
- Test-only controls cover aliases, metadata weighting, ambiguous names, temporal validity, and one-hop graph-neighbor retrieval.
- Graph results carry a distinct match-origin label. Graph expansion is explicit and opt-in in the fixture.
- The reference ranker is not production retrieval code. Its weights are experimental test constants.

**Boundary:** These tests do not execute Room repositories, the vault provider, the shared retrieval coordinator, or Assistant prompt compilation. They do not establish real-world relevance or physical-device performance. No embedding model or vector store is selected.

**Next work:** Add multi-source ranking and adapter-level cases. Then build a privacy-safe, user-reviewed evaluation set and compare lexical and hybrid candidates with per-query relevance and resource measurements.

**Acceptance:** Android unit tests, lint, instrumentation, Debug APK packaging/signature verification, and CodeQL must pass on the exact PR head. Review relevance labels, temporal boundaries, ambiguity preservation, and graph provenance. No physical-device acceptance is claimed for this test-only work.


## Milestone 24 — Unified consent-scoped multi-source retrieval

**Status:** Complete. PR #79 squash-merged to `main` as `6bdcf685d78e219530c877430a9c9e7f5ae8be6c`. Exact-head Android build, lint, unit/instrumentation tests, APK packaging/signature verification, and CodeQL passed.

**Delivered scope:**
- Send one bounded retrieval request for all sources enabled by the current Assistant turn.
- Keep memory, knowledge, projects/tasks, documents, conversations, and the selected Markdown vault behind independent consent flags.
- Limit each source to five candidates and the combined response to 30 candidates.
- Apply balanced reciprocal-rank fusion. Do not compare uncalibrated provider scores across sources.
- Preserve source-local outcomes. A failed or unavailable source does not suppress evidence from another source.
- Partition the shared ranked response into the correct Assistant context sections.
- Preserve evidence state, retrieval method, provenance, temporal metadata, source payload, global rank, and source-local rank.
- Keep the existing source adapters and canonical encrypted repositories. Do not add a plaintext index, embedding model, or vector store.

**Verification focus:**
- Confirm one retrieval call contains exactly the consent-enabled source set.
- Confirm disabled sources are never invoked.
- Verify per-source and global bounds, deterministic rank fusion, duplicate handling, temporal filtering, and partial-source failure.
- Verify source-specific context and provenance remain intact.
- Pass Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL on the exact PR head.

**Boundary:** This is unified multi-source lexical, structured, temporal, and graph-aware retrieval. It is not semantic vector retrieval or complete Hybrid Graph RAG. Physical-provider latency and compatibility still require device testing.


## Milestone 25 — Encrypted cross-source graph references

**Status:** Complete. PR #80 squash-merged to `main` as `3e91cf93b4167e0ae678367448a72dc649603cfb`. Exact-head Android build, lint, unit/instrumentation tests, APK packaging/signature verification, and CodeQL passed.

**Delivered scope:**
- Add typed source references to canonical knowledge entities for memory, knowledge, projects/tasks, conversations, imported documents, and the Markdown vault.
- Store record IDs and optional source revisions inside the existing AES-GCM encrypted entity payload. Do not add a plaintext reference index or duplicate source content.
- Read existing version-1 encrypted graph payloads. Write version-2 payloads with source references. No Room schema migration is required.
- Give the graph retrieval adapter the complete source set already authorized for the current turn. Keep every other adapter restricted to its own source.
- Emit bounded graph-reference evidence for enabled source families only. Preserve linked entity ID, source family, target record ID, revision, evidence state, and provenance.
- Include allowed source references on direct and one-hop graph evidence. Exclude references to disabled sources from every payload.
- Keep graph expansion read-only, bounded, temporal, and trust-aware.

**Security and behavior boundaries:**
- A graph reference is a locator, not permission to read the target record.
- Target content is not dereferenced in this batch. A future target adapter must recheck source consent, authorization, exact identity, revision, and deletion state.
- Inferred, disputed, and superseded evidence remains excluded by default. Unverified evidence requires explicit opt-in.
- Canonical content remains in its original encrypted repository or selected vault provider.

**Verification focus:**
- Verify encrypted reference round trips and absence of plaintext IDs/revisions.
- Verify old payload compatibility, source-scope isolation, reference bounds, stable IDs, trust filtering, and one-hop behavior.
- Pass Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL on the exact PR head.
- Do not claim physical-device or cloud-provider acceptance from CI.


## Milestone 26 — Exact, consent-scoped graph reference resolution

**Status:** Complete. PR #81 squash-merged to `main` as `5c60e71d83288b64021557344278199fae5d94f5`. Exact-head Android build, lint, unit/instrumentation tests, APK packaging/signature verification, and all CodeQL analyses passed.

**Delivered scope:**
- Resolve graph references against the canonical memory, knowledge, project/task, document, conversation, and vault repositories.
- Require the target source family to be enabled in the current turn. Do not widen the allowlist.
- Fetch targets by exact ID. Refuse ambiguous project/task IDs.
- Validate source-native revisions when supplied:
  - Memory revision number.
  - Knowledge/project/task update timestamp.
  - Imported-document SHA-256 over canonical record content.
  - Conversation message creation timestamp.
  - Vault provider revision hash.
- Add resolved evidence under its actual target source family. Preserve graph origin and target provenance.
- Rank linked evidence with the target source. Keep native matches first and reserve at most one linked result per source.
- Add exact conversation message lookup. Decrypt only the selected message and exclude pending, failed, and tool-activity records.
- Read only the exact linked vault note, with a 256 KiB read ceiling.
- Continue when one linked record is missing or fails resolution. Preserve cancellation.

**Safety and deletion behavior:**
- A stale or deleted target contributes no content.
- Keep the graph locator visible. Do not automatically delete or rewrite user-owned graph references.
- Keep retrieval read-only. Do not add a plaintext index or duplicate source content.
- Apply the existing per-entity and per-query reference bounds.

**Verification focus:**
- Test source consent, exact ID resolution, revision mismatch, missing records, and cross-source ranking.
- Test exact conversation lookup and vault byte limits.
- Pass Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL on the exact PR head.
- Do not claim physical-device acceptance from CI.


## Milestone 27 — Graph-reference resolution contract coverage

**Status:** Complete. PRs #82 and #83 added focused resolver coverage for every supported target family, canonical revision invalidation, conversation trust preservation, and the per-query resolution ceiling.

**Completed contract coverage:**
- Exact resolution for memory, knowledge entities, projects/tasks, imported documents, conversations, and the selected Markdown vault.
- Canonical revision matching and stale-reference rejection, including changes to a knowledge entity's source-reference revisions.
- Exact-ID lookup, source consent, source-native provenance, and target-source classification.
- Completed user messages remain user-confirmed. Assistant-generated messages remain inferred.
- The resolver stops after 40 references per query.
- Synthetic fixtures only. No production index or ranking weights were introduced.

**Acceptance:** Android build, lint, unit/instrumentation tests, Debug APK packaging/signature verification, and all CodeQL analyses passed on the exact PR heads. These results do not establish physical-device or real-vault performance.

## Milestone 28 — End-to-end graph-linked retrieval evaluation

**Status:** Complete. PR #87 adds six-family end-to-end coverage and fixes same-source graph-linked ranking.

**Delivered scope:**
- Exercise graph entity matching, one-hop relationship expansion, source-reference emission, exact target resolution, and shared multi-source ranking in one deterministic integration scenario.
- Resolve targets from all six families: memory, knowledge graph, projects/tasks, imported documents, conversations, and the selected Markdown vault.
- Preserve each target's native source, revision, trust state, and graph provenance through shared ranking.
- Mark exact graph-resolved targets explicitly. Reserve a linked-evidence slot even when the target's native source is the knowledge graph itself.
- Verify per-turn source consent, stale and deleted target handling, and inferred-trust restrictions with synthetic fixtures.
- Keep unresolved graph locators visible without returning missing or stale target content.
- Preserve integrity failures as failed source outcomes with sanitized messages. Continue retrieving from independent sources.
- Propagate cancellation through graph resolution and shared retrieval.
- Keep all fixtures synthetic. Do not use private vault or conversation data.

**Acceptance:** The exact PR #87 head passed Android build, lint, unit/instrumentation tests, Debug APK packaging/signature verification, and all CodeQL analyses. No physical-device, real-vault, or real-world relevance acceptance is claimed.


## Milestone 29 — Usable vault workspace

**Status:** Complete. PR #89 added the folder-aware vault workspace and was squash-merged to `main`. PR #90 added the bounded visual graph and was squash-merged to `main`. Exact-head Android build, lint, unit/instrumentation tests, APK packaging/signature verification, and CodeQL passed. Physical-device acceptance remains outstanding.

**Batch scope:**
- Browse nested folders, including empty folders, without changing the selected vault.
- Read notes with a basic Markdown preview and retain access to the original source.
- Create notes in the current folder.
- Rename and delete notes only after checking the source revision.
- Confirm before discarding unsaved edits. Keep linked-note and backlink navigation inside the selected vault.

**Safety and limits:**
- Markdown files remain canonical. Preview and parsed metadata are derived views.
- SAF providers do not guarantee atomic rename, delete, or compare-and-swap writes. The app reports provider failures and checks note revisions before destructive operations.
- The preview supports a limited Markdown subset. It does not claim full Obsidian compatibility.
- Physical-device and cloud-provider behavior still requires acceptance testing.

**Verification:** Add folder-tree and path-validation tests. Pass Android build, lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL on the exact PR head. Physical-device acceptance remains separate.


## Milestone 30 — Graph-first workspace and visual simplification

**Status:** Superseded by Milestone 32. The graph-first full-screen Home treatment was rejected by the user.

**Delivered scope:**
- Make Home open directly to the selected Markdown vault's knowledge graph.
- Remove the persistent bottom navigation bar from the graph workspace. Keep Assistant, Library, Projects, Agents, and Settings reachable through a compact menu.
- Keep vault browsing, search, and note creation available without placing them ahead of the graph.
- Replace circular node placement with a deterministic force-directed layout. Linked notes attract into clusters; unrelated notes repel.
- Draw note labels and actual uniquely resolved links. Support direct node selection, pan, and pinch zoom.
- Rebuild the derived graph after vault refresh and note mutations. Do not persist a plaintext graph index or modify source Markdown.
- Keep the existing note preview, revision-checked editing, create, rename, delete, search, and folder browsing workflows.

**Design references:**
- Android navigation guidance: use primary navigation patterns only for destinations that need persistent direct access; use menus for secondary actions.
- Compose gesture guidance: use separate pointer-input modifiers for tap and transform detectors.
- Graphify reference: use a free-form connected-node network rather than a circular diagram.

**Verification focus:**
- Test deterministic graph layout, bounds, empty/single-node graphs, and graph-to-note selection.
- Pass Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL on the exact PR head.
- Inspect the rendered graph and navigation on a physical device. CI does not establish visual or touch acceptance.


## Milestone 31 — Living, floating knowledge graph

**Status:** Rejected by the user. Its floating simulation is removed in Milestone 32.

**Delivered scope:**
- Replace the one-time static graph placement with a continuously advancing force simulation.
- Keep nodes in free space. Repel unrelated notes, attract linked notes with soft springs, and use only weak center gravity.
- Add low-frequency independent drift so nodes continue to float after the initial layout settles.
- Keep pan, pinch zoom, node selection, labels, and resolved links active during motion.
- Keep simulation state transient and bounded. Do not persist node coordinates or a plaintext graph index.

**Verification focus:**
- Test deterministic frame sequences, continuous movement, and canvas bounds.
- Pass Android Lint, unit/instrumentation tests, Debug APK packaging/signature verification, and CodeQL on the exact PR head.
- Review frame pacing, battery use, touch interaction, and reduced-motion behavior on a physical Android device. CI does not establish visual or performance acceptance.


## Milestone 32 — Home graph, encrypted startup index cache, and quick capture

**Status:** Merged in PR #103 as `2ba94f0c6af57833c2d215d2cd05c3622e40816f`. Exact PR-head Android build and CodeQL passed. Post-merge CodeQL was queued at the time of this update. Physical-device acceptance remains outstanding.

**Delivered scope:**
- Preserve the Home dashboard and persistent primary navigation; keep the folder-first vault browser in Library.
- Replace the temporary static graph/matrix direction with one deterministic volumetric 3D network of Markdown notes and uniquely resolved directed links. The central sphere is anchored at the graph's world-space origin.
- Support one-finger camera orbit, cumulative pinch zoom, and node-only selection. Remove the matrix view and its unnecessary second visualization.
- Add an encrypted, Android Keystore AES-GCM, atomic, disposable cache of vault listing and derived graph metadata. Restore it before the live SAF scan, then refresh in the background.
- Reuse cached graph data only when provider metadata matches. Explicit Refresh forces a rebuild; note reads and edits still validate against the live provider.
- Keep canonical Markdown bodies and provider grants out of the cache. Invalidate derived metadata before in-app note mutations.
- Add title plus multiline Markdown Quick note capture in the current writable folder.
- Reduce cold-start work by deferring destination ViewModel creation and avoiding a recurring startup provider metadata query.
- Route manual Agent runs through the shared Assistant conversation/tool-calling service. Each run can separately opt in to local-memory and knowledge-graph retrieval; tool confirmations are bound to the exact call and arguments. The registered tools remain read-only.

**Data and safety boundaries:**
- The selected SAF folder remains canonical. The encrypted cache contains only rebuildable metadata and graph projections; it is not a backup or a canonical note store.
- Cache availability does not establish that note content can be read offline. If the provider is unavailable, cached listing/graph information must be presented as stale/unverified, not live canonical content.
- No persistent graph coordinates, plaintext graph index, automatic synchronization, or vault mutation tools are introduced.
- Agent runs do not gain unrestricted app access or autonomous background execution.

**Verification:**
- Exact PR-head Android build (including lint, unit/instrumentation tests, APK packaging/signature checks) and CodeQL passed on `825680607bbfdb9419dc6460e8f550df6da2bce9`.
- Post-merge CodeQL and any remaining main-branch checks must be tracked separately.
- Review graph orbit/pinch/selection, dense graph readability, startup latency, provider failure presentation, Quick note capture, and Agent approval behavior on a physical device. CI does not establish visual or provider acceptance.


## Milestone 33 — Explicit encrypted offline Markdown copies

**Status:** Complete. PR #105 was merged as `999fca03d1109d0e041d7f4faead24cb738182a4`. Exact main-commit Android build and CodeQL passed. Physical-provider acceptance remains outstanding.

**Delivered scope:**
- Add explicit user-controlled offline copies for selected Markdown notes.
- Encrypt each copy with AES-GCM using an Android Keystore key and authenticate it with vault-tree/document identity.
- Preserve source revision, display metadata, and relative path in the encrypted payload.
- Use atomic file replacement and bounded storage: 2 MiB per note and 20 MiB per selected vault.
- Keep offline copies read-only. They never become canonical edit sources.
- Surface whether a selected note is an offline copy or has a saved offline copy.

**Safety boundaries:**
- The selected SAF provider remains canonical.
- Offline copies are not backups and do not imply synchronization.
- Provider loss does not silently promote stale copies to canonical content.
- A missing or invalid encryption key does not trigger plaintext fallback.

**Verification:** Android build and CodeQL passed on the merged main commit. The Android instrumentation test for offline content cache behavior is included. Physical USB/cloud-provider behavior remains unverified.

## Milestone 34 — Shared Assistant and Agent capability registry

**Status:** Complete. PR #106 was merged as `36ac47585164748017106c30a55f22dd75622110`. Exact main-commit Android build and CodeQL passed.

**Delivered scope:**
- Expose one application-owned registry to Assistant chat and internal Agent runs.
- Add bounded local operations for candidate memory capture, proposed graph entities, project/task workflows, and Markdown note read/create/update.
- Require exact-call approval for local mutations and sensitive local data sharing.
- Revalidate authorization at the execution boundary.
- Preserve AI_INFERENCE provenance and candidate/review state for AI-created records.
- Keep destructive and external consequential actions outside the registered capability set.

**Verification:** Registry tests and exact-head Android build/CodeQL passed. PRs #109 and #110 add orchestration and authorization composition coverage; PR #109 is now merged to main.

## Milestone 35 — Provider and model selection

**Status:** Complete. PR #107 was merged as `88466b2248b60a706a648ae4fa34f7f791515f13`; PR #108 added provider selector and chat-routing tests. Exact main-commit Android build and CodeQL passed for both commits.

**Delivered scope:**
- Add provider selection for OpenAI, Google Gemini, DeepSeek, OpenRouter, Anthropic Claude, and custom OpenAI-compatible endpoints.
- Keep provider transport differences behind replaceable adapters.
- Add authenticated model-catalog discovery for providers that expose a compatible endpoint.
- Keep manual model-ID entry as a fallback when model discovery is unsupported or unavailable.
- Keep credentials in the existing protected credential store; do not expose them in model context or logs.

**Boundary:** A provider appearing in the selector does not mean its account is configured, funded, or currently reachable. Actual connectivity depends on the user's endpoint, credential, model availability, and provider authorization.

## Milestone 36 — Provider-to-chat and capability execution integration coverage

**Status:** Complete. PR #109 was merged as `95f56cbf8cb2f668a6b9671f823090f931e841b8`, PR #110 as `b9bf7e0f99583cd1479c9dfbf99c146544bbe3d2`, and PR #111 as `97280225440ba65960791ba962ac92f55bc70d27`. Exact-head Android build and CodeQL checks passed for the covered changes.

**Delivered coverage:**
- Verify a proposed project write is previewed, requires exact approval, executes once, and returns a correlated result to the provider.
- Verify denial is returned to the provider without mutating the project repository.
- Verify provider execution authorization is composed through the real orchestration path.
- Exercise the production OpenAI-compatible transport, conversation service, and Assistant chat ViewModel against a local TLS mock server without contacting a real provider.
- Exercise provider model discovery contracts for OpenAI-compatible catalogues and native Anthropic Claude discovery, including authentication, normalization, malformed responses, and provider errors. PR #114 was merged as `ca3269f3f4ba7aa5365f82b8636328085101e860`; exact-head Android build and CodeQL checks passed.

**Remaining acceptance:** perform a user-configured provider connection test on a physical device. Mock-server integration tests do not establish external provider availability or credential correctness.

## Milestone 37 — Preserve encrypted offline notes during Keystore failure

**Status:** Merged in PR #113 as `56a4d185605fdfe7b3b455f060447ebed3bafd24`. Exact PR-head Android build and CodeQL passed; post-merge verification is tracked separately.

**Delivered scope:**
- Separate offline-cache file-read failures and authenticated-ciphertext corruption from Android Keystore key retrieval and cipher initialization.
- Do not delete the encrypted note copy when its Keystore key is unavailable or invalidated.
- Continue to reject and remove ciphertext that fails authentication or payload validation.
- Add an Android instrumentation regression test that writes an encrypted note, removes the test Keystore alias, attempts to read the note, and verifies the encrypted file remains present.

**Safety boundary:** loss of access to an encryption key is not proof that the encrypted user data is corrupt. Preserve the ciphertext and surface the read failure; do not fall back to plaintext or silently replace the canonical vault note.


## Milestone 38 — Rust Native Core feasibility assessment

**Status:** Superseded for backend processing by Milestone 43. The former proposal to make Rust adoption depend only on a CPU-bound Android benchmark is no longer the governing decision. Rust backend processing is now the agreed direction. A Rust library inside the Android APK remains optional and must pass separate feasibility and device acceptance gates.

**Purpose:** Determine whether a small, portable Rust computation core provides measurable value while keeping Irminsul's Kotlin Android application and existing data/security boundaries intact.

**Assessment scope:**
- Compare UniFFI-generated Kotlin bindings, direct JNI, and Gobley for the actual Android build and maintenance requirements. UniFFI is the initial candidate, not a locked choice.
- Prototype one deterministic, pure computation with equivalent Kotlin and Rust implementations. Markdown parsing/link resolution or a bounded graph operation are candidate workloads; select only after profiling the current implementation.
- Measure representative end-to-end latency, allocations/memory, APK/native-library size, build time, and FFI serialization overhead.
- Verify Android NDK builds and packaging for every supported ABI, minimum API compatibility, app startup/load behavior, cancellation, and error/panic containment.
- Add parity, malformed-input, bounds, and deterministic-output tests. Keep fixtures synthetic.
- Review dependency licenses and maintenance, native crash diagnostics, supply-chain exposure, and CodeQL Rust analysis.
- Document the benchmark method, hardware/runtime, toolchain versions, results, and a go/no-go decision.

**Architecture boundaries:**
- Kotlin retains Compose UI, Android lifecycle, SAF/provider access, Android Keystore ownership, credentials, permissions, account/device isolation, and application orchestration.
- Rust receives bounded inputs only after Kotlin/domain authorization and returns typed deterministic results. It does not become canonical storage or an independent authority for consent, provenance, temporal validity, or user identity.
- Do not pass Android Keystore key material into Rust. Do not move encryption, persistence, provider transports, or consequential tool execution in the first experiment.
- Keep canonical Markdown and user records unchanged. Rust indexes and projections remain derived and rebuildable.
- No production Rust dependency is added until all feasibility gates pass and a specific component is approved for migration.

**Decision rule:** adopt Rust only when end-to-end measurements or concrete cross-platform reuse justify the additional toolchain, binary size, debugging, and maintenance costs. Otherwise retain the architecture direction as an evaluated option and continue with Kotlin.

**Verification:** this milestone is an investigation and prototype proposal. Its completion requires reproducible benchmark evidence, Android ABI/build checks, Kotlin/Rust parity tests, security and dependency review, and a documented go/no-go recommendation. It does not claim that Rust has been integrated into the application.



## Milestone 39 — Performance engineering baseline and optimization program

**Status:** Agreed future implementation roadmap. No new performance baseline or optimization result is claimed by this documentation change.

**Purpose:** Address user-reported sluggishness through repeatable measurement and targeted engineering before considering additional native complexity.

**Delivery phases:**
1. Establish a reproducible baseline for cold/warm/hot startup, interactive readiness, encrypted cache restore, SAF traversal, Markdown parsing, graph construction/rendering, navigation, local retrieval, and Assistant request preparation.
2. Trace bottlenecks with Macrobenchmark, Perfetto, CPU/memory profiling, and Compose diagnostics as compatible with the current project toolchain.
3. Optimize the existing Kotlin implementation first: remove duplicate work, reduce main-thread blocking and repeated I/O, make derived work incremental, improve database access, control recomposition, and use caches only with explicit invalidation and privacy safeguards.
4. Re-measure equivalent workloads and add stable performance regression coverage.
5. Evaluate one Rust prototype only if profiling identifies a CPU-bound workload whose end-to-end improvement can justify FFI and native build costs. Use Milestone 38 for Rust feasibility gates.

**Acceptance and reporting:**
- Record device, Android version, build, toolchain, fixture version/size, iteration count, and P50/P90/P95/P99 where supported.
- Separate local processing from SAF/provider and network/provider latency.
- Use synthetic, deterministic fixtures; do not commit private vault or account data.
- Prefer physical-device performance acceptance. Emulator results do not establish real-device performance.
- Define numeric budgets only after stable baseline measurements.
- Preserve canonical data, provenance, encryption, user consent, offline behavior, and recovery semantics.

**Reference:** [Engineering Architecture — Performance Engineering Roadmap](ENGINEERING_ARCHITECTURE.md#performance-engineering-roadmap).

**Exit criteria:** A reproducible bottleneck report, verified Kotlin-first optimizations with before/after evidence, and a documented decision on whether a Rust prototype is justified. No Rust adoption is required if evidence does not support it.


## Milestone 40 — Streaming-aware provider connection verification

**Status:** Merged to `main` at `d6667040520887cc54a5218d5908e332ffe2598d`. The Build Debug APK and CodeQL Advanced workflows passed. Real-provider physical-device acceptance remains outstanding.

**Delivered scope:**
- Make the Settings connection test use the same streaming transport path as Assistant chat.
- Keep the test request isolated: one short prompt, no retrieved context, no tools, and a 32-token completion limit.
- Require a completed text response and verify that streamed deltas match the final provider response.
- Show a bounded response preview in Settings so the user can confirm that real text arrived.
- Prevent duplicate connection-test starts and clear the in-progress state when the operation is cancelled.
- Add regression coverage proving that the connection test calls the streaming interface rather than the non-streaming fallback.

**Acceptance:** pass Android lint, unit and instrumentation tests, APK packaging/signature verification, and CodeQL on the exact PR head. Then verify the Settings flow with a real configured provider on a physical Android device. A passing mock test or CI run does not establish real-provider readiness.


## Milestone 41 — Noura source-level architecture audit and reconciliation

**Status:** Source audit complete. Engineering architecture reconciled on `main`. No Noura code or runtime dependency was copied.

**Audit baseline:**
- Noura: `lobbystack/noura` `main` at `b8e05e3169469e6816a7aa37b74f537d929e64c9`.
- Irminsul: `berao609/Irminsul` `main` at `d6667040520887cc54a5218d5908e332ffe2598d`.
- Reviewed implementation, repository instructions, license files, architecture documents, tests, and workflow state.
- Noura's current CI was still running during the audit. Irminsul's Build Debug APK and CodeQL Advanced workflows passed for the inspected head.
- Neither repository's complete test suite was executed as part of this audit.

**Reconciled decisions:**
- Keep user-authored Markdown and ordinary vault files canonical. Keep encrypted structured memory, graph, conversation, project/task, and agent records as separate canonical data families.
- Preserve provider-aware SAF access and do not assume filesystem atomicity, stable paths, or reliable watchers.
- Prioritize provider-aware external-change reconciliation and safe partial-write recovery.
- Keep the shared provider-neutral capability dispatcher and exact-call approval policy.
- Adapt Noura's deterministic run state machine, durable execution checkpoints, and idempotent side-effect recovery for Irminsul's encrypted agent history.
- Keep Wasmtime plugins and Noura's sync protocol as references only. Do not add either dependency in this batch.
- Preserve MIT notices and review third-party licenses before any future code reuse.

**Reference:** [Engineering Architecture — Noura source-level comparison and adoption decisions](ENGINEERING_ARCHITECTURE.md#noura-source-level-comparison-and-adoption-decisions).

**Remaining work:** Implement the vault integrity and agent execution batches defined in the architecture. Physical-provider acceptance and a real-provider AI test remain separate verification requirements.


## Milestone 42 — Capability modules and secure MCP integration

**Status:** Merged to `main` through PR #128. Exact-head Android build and CodeQL passed as recorded in PR #128. Physical-device configuration and live MCP-server acceptance remain outstanding and are tracked by unified integration PR #132.

**Delivered scope:**
- Introduce versioned capability manifests with explicit origin and per-tool permission scopes. A capability is available only when the user has granted the exact manifest version and every required scope; unknown or malformed grants fail closed.
- Filter the Assistant tool registry through durable capability grants while retaining dispatcher argument validation, current-state checks, provider authorization, and exact-call approval.
- Add a bounded MCP adapter that accepts a deliberately limited JSON Schema subset, namespaces remote tool IDs, rejects duplicate or unsupported declarations, bounds tool metadata and payloads, and labels remote results as untrusted reference data.
- Add an Android Streamable HTTP transport with platform TLS validation, redirect rejection, private-address DNS rejection, bounded response reads, per-server sessions, bearer credentials resolved only by opaque local reference, and bounded connection/read/write/call timeouts.
- Store bearer credentials as AES-GCM ciphertext protected by a non-exportable Android Keystore key. Bind ciphertext to the app package and credential reference; never store token material in the server catalogue.
- Add Assistant context settings to register endpoints in a disabled state, grant/revoke network and external-action scopes, configure/replace/remove protected credentials, test/reconnect, disconnect, and remove servers.
- Revoke and invalidate active MCP sessions and in-flight turns when a capability is disabled, a credential changes, or a server is removed. Remote calls remain consequential and require exact-call confirmation.
- Add domain, transport, ViewModel, persistence, and Android instrumentation coverage for grant defaults/version drift, malformed grants, schema validation, duplicate IDs, session negotiation/reuse, bearer forwarding, redirect rejection, bounded failures, timeout/cancellation, malformed results, credential encryption/AAD binding, and active-turn revocation.

**Verification:** Build Debug APK workflow #3476 and CodeQL Advanced analyses (Java/Kotlin and Actions) passed on the exact PR head. The build workflow includes lint, unit tests, Android instrumentation, APK packaging, and signature verification. No physical-device or live external MCP-server acceptance is claimed.

**Decisions:** Keep capability grants separate from per-call confirmation; use app-private SharedPreferences only for non-secret server/grant metadata and Android Keystore AES-GCM for bearer secrets; use a bounded Streamable HTTP adapter rather than adding a general plugin runtime or new database. This keeps the initial integration narrow and replaceable.

**Remaining acceptance:** Physical-device configuration and connection against a user-selected MCP server, including revocation while a live Assistant turn is waiting for a remote result. These checks do not block the automated source-level batch but must remain visibly unverified until performed.

## Milestone 43 — Rust backend processing adoption

**Status:** In progress under unified integration PR #132. The Rust execution core has been carried into the integration branch. Python remains the operational backend until every compatibility, recovery, security, deployment, rollback, and device acceptance gate passes.

**Purpose:** Move backend domain processing, durable execution, service APIs, and worker processing to a reusable Rust workspace while preserving the native Kotlin Android application and the existing hybrid/self-hosted deployment direction.

**First implementation slice carried into unified PR #132:**
- Dependency-free Rust workspace under `backend/rust/`.
- Deterministic run-state reducer for claims, lease heartbeats and expiry, approval requests and decisions, completion, cancellation, and bounded exponential retry.
- Explicit effects; no I/O, clock reads, random generation, cryptography, or external actions in the reducer.
- Nine state-transition tests. Rust formatting, Clippy with warnings denied, and all nine tests passed in workflow run `49223173872` on the source implementation.
- The unified branch must rerun the complete repository CI matrix on its exact head.
- Persistence, API, worker, encryption adapter, Python parity, and deployment migration remain outstanding.

**Target architecture:**
- A modular Rust workspace under `backend/rust/` with a pure provider-neutral execution core, service/API layer, SQLite persistence adapters, worker runtime, and bounded provider adapters.
- Tokio is the preferred async runtime, Axum the preferred HTTP framework, and SQLx the preferred async SQLite adapter. These are candidates pending dependency, licensing, maintenance, and security review.
- A pure deterministic run state machine returns explicit effects. A separate driver persists checkpoints and performs side effects.
- Durable execution records include stable run/step/call identities, end-to-end idempotency keys, approval state, lease ownership, cancellation, and safe uncertain-outcome handling.
- The Rust service preserves existing API, authentication, encryption-envelope/AAD, database, schedule, event-trigger, queue, lease, and worker contracts during migration.
- The initial backend remains a single-instance SQLite deployment. Multi-instance and PostgreSQL support require separate acceptance.

**Migration phases:**
1. Capture executable compatibility fixtures for Python HTTP APIs, SQLite schema, encryption envelope, pairing, tokens, schedules, triggers, queue, leases, approvals, and worker behavior.
2. Implement and test the pure Rust execution core and effect driver.
3. Implement Rust persistence and service behavior using isolated database copies and explicit migrations.
4. Run identical API and behavior contract suites against Python and Rust. Do not run both as writers against one production database.
5. Verify process-kill recovery, duplicate delivery, idempotency, lease expiry/loss, cancellation, uncertain side effects, encryption failures, backup/restore, and provider timeouts.
6. Build a hardened non-root container and rehearse deployment, health checks, graceful shutdown, data migration, and rollback.
7. Cut over only after CI, security review, compatibility, and operational acceptance pass. Retain Python through the agreed rollback period; remove it only after all deployment and data dependencies are retired.

**Android boundary:** Kotlin remains responsible for Compose, lifecycle, Room, Android Keystore, SAF, platform permissions, and user consent. The Android client continues to use HTTPS APIs. UniFFI or another Rust/Kotlin bridge is not part of this migration and requires a separate decision.

**Acceptance:**
- [ ] Rust workspace builds reproducibly with a committed lockfile.
- [ ] Formatting, Clippy, unit, integration, and API contract tests pass.
- [ ] Rust and Python produce compatible API and persistence behavior on isolated fixtures.
- [ ] Existing encrypted payloads decrypt correctly; new envelopes preserve versioning and AAD isolation.
- [ ] Pairing, token revocation, schedules, event triggers, queue claims, leases, approval digests, and cancellation pass parity tests.
- [ ] Process interruption never causes blind replay of uncertain side effects.
- [ ] SQLite backup and restore are verified; concurrent Python/Rust production writers are prohibited.
- [ ] Rust CodeQL, dependency/license review, container security, and deployment smoke tests pass.
- [ ] Android client regression tests pass against the Rust service contract.
- [ ] Physical-device acceptance verifies enrollment, service connection, scheduling, event triggers, and failure handling.
- [ ] Python rollback is rehearsed before production cutover.

**Explicit non-goals:** Rewriting the Android application in Rust; introducing Rust FFI into the APK by default; migrating canonical vault files, Android Keystore, or local Room storage; adding Wasmtime; enabling multi-instance SQLite; or removing Python before parity and rollback acceptance.

**Reference:** [Engineering Architecture — Rust backend processing architecture](ENGINEERING_ARCHITECTURE.md#rust-backend-processing-architecture).



## Milestone 46 — Unified donor source reconciliation

**Status:** Source transfer and documentation reconciliation recorded on unified integration PR #132. This milestone does not complete the durable execution, Hybrid Graph RAG, or vault integrity acceptance gates.

**Transferred and reconciled:**
- Donor #125: 23 application/test/workflow paths represented by merge commit `5ac217a97206231fac4c35e47fda186e46cfe69a`. Durable execution journal, guarded transitions, approval checkpoints, and conservative interrupted-effect handling are retained. Later #132 commits extend shared Assistant chat lifecycle and durable mutation handling.
- Donor #126: 19 application/test paths represented by merge commit `cf4f013f05e0f2955ac2be3ce3640c298ad44e76`. Six canonical source families, encrypted source/model vector snapshots, explicit per-turn source authorization, separate embedding consent, revision validation, and canonical retrieval fallback are retained.
- Donor #127: 18 vault/build/test paths represented by merge commit `de5df5a54762aa2e6ec030e9d0dedca9c7df2183`. Exact-content revisions, fail-closed provider scans, encrypted write-recovery records, conflict preservation, and collision rollback are retained.
- Donor #127's unrelated destructive deletions of capability/MCP code and tests were rejected to preserve the #128 security foundation.
- The overlapping donor architecture and progress edits were reconciled into `docs/ENGINEERING_ARCHITECTURE.md` and this milestone rather than copied as duplicate historical milestone blocks. Product requirements and UI standards were not changed; `SPECS.md` and `UI_UX_REFERENCE_GUIDE.md` remain unchanged.

**Verification recorded:**
- All donor paths required for the three source-transfer milestones were independently checked against the unified branch. The #127 rejected deletion set was checked to remain present.
- At unified source head `e1ec497cbca41f30e3d3648f1adab08a96d2fea6`, Build Debug APK, CodeQL Advanced, Backend Service, and Rust Backend workflows completed successfully.

**Still required; not claimed complete:**
- Physical Android process-kill recovery at durable execution checkpoints.
- Real configured embedding-provider requests, consent revocation/source isolation on device, and a representative privacy-reviewed retrieval relevance corpus.
- Physical local and cloud-backed SAF provider testing, including permission revocation, partial listing, interrupted writes, and failed restoration.
- Remaining #132 capability/MCP, Rust backend, Noura re-audit, integration UX, security, backup/restore, deployment, and final user-acceptance requirements.

**Donor disposition:** The three donor PRs are source references only and are not merged into `main`. Their source transfer is recorded in #132; the unified PR remains draft and unmerged pending its full mandatory completion checklist and explicit user acceptance.



## Milestone 47 — Selected-vault retrieval limits and rename freshness

**Status:** Source-level guardrails and documentation updated on unified integration PR #132. Complete provider pagination remains unsupported and is not claimed.

**Implementation:**
- Vault semantic revisions now include the note's exact content revision and displayed filename. Snapshot construction and batched stale-hit validation use the same revision, so content-preserving renames invalidate old title-bearing vectors.
- A regression test covers a filename change with identical content revision.
- The current SAF adapter exposes a bounded full-tree listing, not a provider-independent continuation cursor. It fails closed on saturation or incomplete scans and retains the prior atomic semantic snapshot.

**Documented guardrails:** Folder depth 8; 5,000 visited provider documents; 500 Markdown files; 500 attachments; 1,000 folders. These are traversal limits, not pagination. The former 2 MiB read ceiling has since been replaced by a 32 MiB legacy in-memory editor budget and a separate streaming API with caller-supplied byte budgets. Provider ordering, stable offsets, and consistent multi-query snapshots cannot be assumed across SAF implementations.

**Remaining:** Implement provider-capability-aware pagination only where stable continuation semantics can be established, with duplicate/missing-entry detection and scan-generation consistency. Test representative local and cloud-backed providers on physical devices. Until then, oversized vaults are not fully semantically indexed; demand-driven indexing is not a background watcher.


## Milestone 48 — Future-proof large-file access and multimodal document extraction (superseded scope)

**Current scope correction:** The historical CSV/TSV, XLSX, JSON/JSONL, HTML, and CSS plan items were removed by owner direction in Milestone 94. This section records the original plan, not current capability.

**Status:** Agreed product and architecture direction for implementation on the unified integration branch. This milestone records scope; it does not claim the capabilities are implemented.

**Product decision:** Retire the fixed 2 MiB per-note read ceiling. Large Markdown and text files must be accessible through bounded streaming/chunked I/O. Reading a source, fully extracting it, caching it offline, and indexing it are separate operations with independent resource budgets. Offline cache capacity is governed by a configurable total budget, not a small fixed per-note ceiling.

**Extraction foundation:** Establish a versioned, provider-neutral handler registry. Preserve original files as canonical data; extracted text, OCR, previews, and analysis are derived, revision-bound, rebuildable outputs with provenance and source locations.

**Planned formats and capabilities:**
- PDF: extract existing text layers; OCR scanned pages with page-level provenance.
- Images: bounded on-device OCR with region coordinates and confidence where available.
- Future handler families may include XML, YAML, TOML, SQL, source code, logs, and bounded archive inspection.

**Safety and privacy:** Enforce per-operation byte, memory, time, page, pixel, row, cell, nesting, expansion, and output budgets. Support cancellation, partial results, explicit unsupported/failed states, and source-revision validation. Prefer on-device OCR and extraction. Any cloud processing requires explicit opt-in and destination disclosure. Never execute file contents or treat extracted text as instructions.

**Delivery order:** large-file Markdown access; extraction contract/registry; PDF and image OCR; additional formats by demand; consent-gated retrieval integration.

**Acceptance:** large files remain accessible without unbounded memory use; originals remain unchanged; partial extraction and OCR uncertainty are visible; analysis claims cite page/line/document-part locations; derived content is invalidated on source changes or consent revocation; and parser/resource/privacy tests pass. Physical provider and device acceptance remain separate gates.


## Milestone 49 — Streaming vault read foundation and extraction contracts

**Implemented on the integration branch:** `VaultRepository` now exposes a bounded-chunk Markdown stream contract. The Android SAF implementation reads sequentially without materializing the complete source, checks cancellation, enforces the caller-supplied total-byte budget, and returns the exact SHA-256 revision and byte count. The legacy `VaultNote` editor API no longer has the 2 MiB ceiling; its in-memory budget is 32 MiB to limit heap pressure. Durable create/update journal writes remain at 2 MiB because the current recovery journal stores before/after byte arrays and has not yet been redesigned for chunked records.

**Implemented extraction foundation:** a provider-neutral `VaultFormatHandler` contract, stable handler registry, source/revision identity, independent resource-budget model, structured extraction states, typed output blocks, OCR confidence field, and page/line/document-part/region provenance model. Unit tests cover registry resolution, duplicate handler rejection, budget validation, and provenance fields. No concrete PDF/OCR/JSON/CSV/Excel/HTML/CSS handler is implemented yet.

**Offline cache:** the former 2 MiB per-note ceiling is removed. An individual offline note can use up to the current 20 MiB per-vault cache budget. Offline copies now use independently encrypted 256 KiB chunks and an encrypted manifest committed after every chunk is durably written. The legacy whole-note encrypted JSON format remains readable during migration. Reads still reconstruct the complete note in memory; streaming offline viewing is not yet implemented. The cache remains opt-in and read-only.

**Not yet accepted:** the streaming API is not yet wired into the Vault UI's large-note viewer or extraction/index pipeline; the legacy editor still materializes up to 32 MiB. Large-file streaming writes and chunked recovery journals remain open. Physical SAF provider tests and exact-head CI are required.


## Milestone 50 — Streaming vault graph reads and built-in text/structured extraction

**Current status:** Markdown/plain-text and retained structured-source handling remain. CSV/TSV and JSON document handlers described in this historical milestone were removed in Milestone 94.

**Implemented on the integration branch:** The Vault graph snapshot now reads Markdown through the repository's bounded streaming API, computes a second streamed revision check, and only materializes eligible note content within the existing 256 KiB per-note / 8 MiB aggregate graph budget. The ordinary note viewer remains on the legacy in-memory API pending a streaming reader design.

Built-in Markdown and plain-text handlers use bounded input streams, output-character and record budgets, elapsed-time checks, and coroutine cancellation checks. Output blocks retain line provenance. Handlers never execute source content or fetch remote resources.

**Tests added:** registry selection, Markdown line provenance, bounded-line handling, and input-budget enforcement.

**Not yet implemented:** PDF/text-layer extraction, OCR, .xlsx, static HTML/CSS, streaming large-note viewer and streaming semantic indexing, and physical provider acceptance. The latest commit's CI must be checked before claiming build or test verification.


## Milestone 51 — Vault cache visibility and scoped cleanup

**Implemented on the integration branch:** The Vault screen reports encrypted derived-metadata storage and explicitly saved offline-copy storage for the selected vault. Users can clear derived metadata and rebuild it from the canonical provider, or clear saved offline copies independently. Cache usage includes AtomicFile sidecars where present. Clearing offline copies also releases an open offline note from viewer state.

**Safety boundaries:** Cleanup is scoped to the selected vault's app-private cache directory. It does not delete, rename, or rewrite canonical SAF documents. Clearing derived metadata does not remove offline copies; clearing offline copies does not remove derived metadata. Offline copies remain read-only and opt-in.

**Tests added:** Android instrumentation coverage checks derived-cache usage before/after clear and offline-copy usage/count before/after clearing the scoped cache.

**Still open after Milestone 51:** Derived-metadata budgets, last-refresh reporting, semantic-vector-index usage/clear controls, and physical-device/provider acceptance. The offline-copy budget and LRU policy are delivered in Milestone 52.


## Milestone 52 — Configurable per-vault offline cache budget

**Implemented on the integration branch:** Offline Markdown copies now use a configurable per-vault storage budget, with a 20 MiB default and a supported range of 1–64 MiB. The Vault screen exposes the budget setting and current usage. Reducing a budget evicts least-recently-used copies within that selected vault only; successful reads refresh last-access time. Cache eviction fails closed if a file cannot be removed. The selected SAF folder remains canonical and is never changed by cache management.

**Tests added:** Android instrumentation coverage verifies that lowering a vault's budget retains the recently accessed copy, evicts the older copy, and reports the remaining item count. Exact-head CI and physical-device acceptance are still required.

**Still open:** Physical-device/provider acceptance. Derived-metadata budgets and snapshot freshness are delivered in Milestone 54. Semantic-index usage and confirmed clearing are delivered in Milestone 53.


## Milestone 53 — Semantic-index visibility and maintenance

**Implemented on the integration branch:** Embedding settings report the encrypted semantic-index byte usage, active snapshot count, and staged snapshot count. Users can explicitly clear all encrypted derived vector generations after a confirmation step. The operation does not modify canonical memories, documents, projects, tasks, conversations, or vault files. Existing consent revocation and provider/model identity changes continue to clear the derived index through the settings store.

**Tests added:** Android instrumentation coverage verifies usage reporting for active and staged generations and confirms that clearing removes the encrypted index artifacts.

**Still open:** Per-source usage breakdown, configurable semantic-index storage budgets, chunked offline cache entries, and physical-device/provider acceptance. Derived-metadata budgets and last-refresh reporting are delivered in Milestone 54. Exact-head CI remains required.


## Milestone 54 — Derived metadata budget and freshness controls

**Implemented on the integration branch:** Derived vault metadata now has its own per-vault configurable 1–64 MiB budget (16 MiB default), independent from saved offline copies. Oversized snapshots are skipped without restricting canonical source reads. Reducing a budget below the stored snapshot size clears that disposable snapshot. The Vault screen reports the last successfully written snapshot time and refreshes cache metrics after graph indexing.

**Tests added:** Android instrumentation coverage verifies per-vault budget isolation, oversized-snapshot rejection, exact cache round trips, and snapshot timestamp reporting.

**Still open:** Cache retention policies beyond the current offline-copy LRU and physical-device/provider acceptance. Exact-head CI is required.


## Milestone 55 — Chunked encrypted offline-cache generations

**Implemented on the integration branch:** New offline copies are split into independently authenticated 256 KiB AES-GCM chunks. Each chunk's associated data binds it to the selected vault, document, generation, and chunk index. An encrypted manifest records source identity, revision, plaintext length, generation, and chunk count. The manifest is atomically committed only after all new chunks are durably written; only then are prior generations removed. Failed writes clean up only their uncommitted chunks. Removal, clear, usage accounting, and least-recently-used eviction operate on the complete manifest/chunk group. The reader retains compatibility with legacy version-1 whole-note encrypted JSON entries.

**Tests added:** Android instrumentation coverage exercises multibyte UTF-8 round trips across chunks, chunk sizing, generation replacement, removal/clear cleanup, budget usage, and existing per-vault LRU behavior.

**Limitations and acceptance:** The streaming cache API is implemented in Milestone 56. The ordinary Vault UI still uses the whole-note reader, and legacy v1 entries require whole-note decoding. Legacy-entry migration and injected mid-write failure cases have instrumentation coverage; exact-head test execution and physical-device/SAF provider acceptance remain verification items.


## Milestone 56 — Revision-verified streaming of encrypted offline notes

**Implemented on the integration branch:** The VaultRepository contract now exposes streamOfflineMarkdown with a caller-supplied byte budget. Android overrides it with a cache-native implementation. For v2 entries, the cache decrypts one 256 KiB AES-GCM chunk at a time, verifies each chunk's authenticated associated data, checks manifest length and chunk count, incrementally hashes the plaintext, and verifies the final source revision before returning success. The callback receives bounded byte arrays; the implementation does not assemble a whole-note plaintext buffer. The legacy v1 reader remains compatible but must decode its original whole-note JSON payload before streaming it in bounded callbacks. The API returns null for a missing offline copy and rejects budget overruns.

**Tests added:** Instrumentation coverage verifies exact multibyte UTF-8 byte round-trip, bounded callback sizes, byte count and revision results, and rejection of an undersized budget before any v2 chunk is delivered.

**Still open:** The Vault screen has not yet adopted this API. Its reader and editor still materialize a whole String; user-facing lazy/streamed preview, incremental Markdown parsing, and a safe large-note viewing/editing experience remain separate work. Exact-head CI execution and physical-device/SAF provider acceptance remain required.


## Milestone 57 — Lazy streaming reader for large Markdown notes

**Implemented on the integration branch:** Notes whose provider-reported size exceeds the 32 MiB whole-note reader budget now open through the repository streaming API. UTF-8 decoding carries incomplete multibyte sequences across provider chunks, rejects malformed input, and emits line batches into bounded pages. The Vault UI renders those pages in a LazyColumn. The large-note path is read-only; it does not create a full VaultNote.content string or enable the existing whole-note editor. Stream reads enforce a 128 MiB operation budget, verify the final byte count and source revision, and expose errors/retry rather than presenting partial output as verified. If the provider fails before delivering any bytes, an explicitly saved encrypted offline copy may be streamed instead and is labelled stale/read-only.

**Still open:** Notes with unknown or inaccurate provider size metadata may still enter the bounded whole-note path first; incremental Markdown parsing across constructs such as fenced code blocks is not yet implemented (the streamed view renders a safe basic subset); streamed content is not yet part of backlink indexing; large-note editing is intentionally disabled. Exact-head CI, UTF-8 boundary tests, cancellation/error tests, and physical-device/SAF provider acceptance remain required.


## Milestone 58 — Bounded static HTML and CSS extraction (retired)

**Current status:** Historical implementation only. HTML/CSS extraction handlers and tests were removed in Milestone 94.

**Implemented on the integration branch:** The versioned extraction registry now includes deterministic, read-only HTML and CSS handlers. HTML extraction emits visible text with line provenance while excluding comments, script/style/noscript bodies, and tag attributes; a small safe entity set is decoded. CSS extraction emits inert source lines while removing block comments. Both handlers stream UTF-8 input through explicit byte, output-character, record, and elapsed-time budgets, check coroutine cancellation, and return a resource-limited state rather than silently treating truncated output as complete. Attachment MIME classification now recognizes HTML, CSS, TSV, XLSX, and legacy XLS while keeping active markup and workbook files out of the passive attachment preview path.

**Tests added:** HTML script/style/comment exclusion, entity decoding, line provenance, CSS comment removal, source preservation, byte-budget behavior, registry discovery, and attachment classification.

**Still open:** These are conservative first-pass text extractors, not complete standards parsers. HTML structure/link/table extraction and CSS selector/declaration parsing remain future work. PDF text-layer parsing, image/scanned-PDF OCR, CSV multiline-record support, and XLSX workbook parsing are not implemented. Legacy XLS remains unsupported. Exact-head CI and parser adversarial tests are pending.


## Milestone 59 — Bounded on-device OCR for images and scanned PDFs

**Implemented on the integration branch:** The Android extraction registry now includes local OCR handlers for PDF files and common raster images (PNG, JPEG, WebP, BMP). The adapter stages source bytes only within the caller's input budget in the app-private cache, renders PDF pages through Android PdfRenderer, downsamples images/pages to the configured pixel ceiling, and runs ML Kit text recognition on-device. OCR output is emitted as provenance-bearing blocks with page number and bounding-region coordinates. Page count, input bytes, output characters, record count, elapsed time, and coroutine cancellation are bounded. Temporary files are deleted after processing and stale staging files older than 24 hours are cleaned on adapter initialization. The original attachment remains unchanged.

**Dependency decision:** Uses the unbundled Google Play services Text Recognition v2 artifact (19.0.2) to avoid adding bundled model size to every APK. The model must be available through Google Play services and may need an initial download; OCR therefore reports model/service failures rather than claiming first-run offline availability.

**Tests added:** Android instrumentation verifies PDF/image handler registration and coexistence with built-in JSON extraction. JVM tests cover image/PDF MIME classification.

**Limitations:** This first OCR increment runs OCR on PDF pages; it does not yet extract embedded PDF text layers or selectively OCR only scanned pages. The Latin recognizer is configured; other scripts require their corresponding model dependencies. OCR confidence is not supplied by this adapter, and text ordering/table reconstruction remain uncertain. Exact-head CI and real-device tests with scanned PDFs, rotated/low-resolution images, unavailable Play services, corrupt/encrypted PDFs, and cancellation remain open.


## Milestone 60 — Visual-analysis profiles and provenance-safe OCR

**Implemented on the integration branch:** The extraction contract now defines explicit profiles for general documents, mathematical equations, engineering drawings, handwritten notes, and visually rich screenshots. Extracted blocks can preserve semantic role, reading order, recognition method, alternate representations (including future LaTeX), and region coordinate-space dimensions. The Android ML Kit adapter no longer reads a confidence property that the installed ML Kit TextBlock API does not expose; confidence remains null when the engine does not supply it. OCR regions now record the rendered bitmap coordinate space and its dimensions.

**Honest capability boundary:** The current ML Kit Latin recognizer remains ordinary print-text OCR. Selecting a specialized profile does not magically add math, handwriting, diagram, chart, or visual layout understanding; the adapter now returns a profile-specific warning explaining what it did not interpret. Equations require a math-aware recognizer that can produce LaTeX with region-level uncertainty. Engineering drawings require geometry and annotation association, not OCR alone. Handwritten notes require handwriting-capable language/script models. Rich screenshots require layout, table/chart, and visual-region understanding alongside text. These specialist engines are not yet implemented.

**Verification:** The previous Milestone 59 exact-head Build Debug APK and Java/Kotlin CodeQL jobs failed because the adapter referenced a nonexistent ML Kit TextBlock confidence property; this batch removes that invalid API use. The Rust Backend and Backend Service jobs passed. New exact-head Android/CodeQL verification is required. No device accuracy or specialist recognition is claimed.


## Milestone 61 — Hybrid visual-analysis architecture decision

**Agreed architecture and implementation direction:** Irminsul will use local deterministic extraction plus consented, provider-delegated multimodal reasoning. Android/Kotlin remains responsible for SAF, lifecycle, Keystore, bounded file access, rendering/decoding, ordinary OCR, deterministic format parsers, provenance, cancellation, and cache policy. Integrated AI providers handle specialist interpretation such as mathematical notation/LaTeX, handwriting, engineering drawing relationships, rich screenshot layout, charts/tables, and multi-page visual synthesis when capability negotiation confirms support.

**Privacy contract:** Local extraction never grants remote-upload permission. A remote visual-analysis request must be explicitly authorized for the exact source identity and revision, selected pages/regions, provider/model destination, and task. The app must disclose what will be sent and revalidate authorization immediately before dispatch. Original files remain canonical; model output is an uncertain, provenance-linked, rebuildable interpretation.

**Provider-neutral direction:** Capability reporting must distinguish generic image/PDF input from specialist math, handwriting/script, spatial/diagram, and layout/table/chart abilities. Requests should include selected original page images or regions when spatial information matters, not OCR text alone. Results retain model identity/version, uncertainty, semantic role, alternate representation, and page/region provenance. A local vision model remains an optional future adapter.

**Caching and implementation ownership:** Deterministic results are keyed by source revision, handler/version, profile, and configuration. Model interpretations additionally include selected regions, task, provider/model/version, and request configuration. Kotlin owns Android storage and lifecycle; Rust remains benchmark-gated for portable CPU-heavy work only.

**Not yet implemented:** This milestone records the accepted architecture only. Provider capability negotiation, consent UI/authorization, original-image transport, delegated visual-analysis execution, and specialist evaluation fixtures remain implementation work. No math, handwriting, engineering-drawing, or layout-understanding capability is claimed from the current Latin print-text OCR adapter.


## Milestone 62 — Provider-neutral visual-analysis contracts

**Implemented on the integration branch:** Added domain contracts for provider capability declarations, selected page/region targets, consent-bound visual-analysis requests, attributed results, and a consent-verification boundary. Generic image input is deliberately distinct from specialist math/LaTeX, handwriting, engineering drawing/spatial, and screenshot layout/table/chart capabilities. Requests require consent to match the exact source document and revision, provider/model, task, and selected targets. Region bounds validate completeness and page consistency. Results retain provider/model identity and source-linked extraction blocks.

**Tests added:** Capability separation, specialist capability negotiation, exact consent binding, stale-revision/region mismatch rejection, and invalid region geometry.

**Limitations:** These are domain contracts only. No provider currently advertises specialist capabilities through them, no consent store/UI issues these authorizations yet, and no page-image transport or visual-analysis executor is wired. The verifier must be connected to a durable/current authorization source before remote dispatch is enabled. No specialist visual capability is claimed.


## Milestone 63 — Bounded local visual-page preparation

**Implemented on the integration branch:** Added `AndroidVaultVisualPagePreparer` to stage a selected PDF/image in app-private temporary storage, hash the complete source, verify the expected source revision, and prepare only explicitly selected one-based PDF pages or raster-image page 1. It enforces independent source-byte, page-count, pixel-count, maximum-dimension, and encoded-output budgets. Optional region crops require complete in-bounds coordinates whose coordinate space and dimensions match the rendered source. Results carry page, region, MIME type, dimensions, and source-revision provenance. Temporary source files are deleted in all completion paths; the adapter performs no network request.

**Tests added:** Valid and invalid preparation-budget constraints.

**Not yet implemented:** The preparer is not wired to a consent UI/store or provider transport. Callers must not dispatch its output until the exact source revision, selected pages/regions, task, and provider/model are authorized and authorization is revalidated immediately before the network side effect. No provider currently receives these image payloads through this feature.


## Milestone 64 — One-shot visual-analysis authorization grants

**Implemented on the integration branch:** Added an in-memory consent store for visual-analysis grants. It accepts only grants issued within a configurable short lifetime (default five minutes, hard maximum ten minutes), binds verification to the exact consent object and current source document/revision, rejects future-dated and duplicate grant IDs, supports revocation before dispatch, and atomically consumes a grant on successful verification. Grants are intentionally not persisted; process recreation requires fresh user confirmation and cannot revive an old remote-upload authorization.

**Tests added:** One-use consumption, exact source-revision binding, expiry and purge, future timestamp rejection, duplicate ID rejection, revocation, and process-recreation invalidation.

**Limitations:** This is the authorization mechanism, not the confirmation UI. The UI must disclose source, selected pages/regions, task, provider/model destination, and the exact content leaving the device before calling `authorize`. No provider transport is enabled by this change. A caller must build the complete request from the same consent and invoke the verifier immediately before the remote side effect. Exact-head CI is pending.


## Milestone 65 — Consent-enforced visual-analysis dispatch boundary

**Implemented:** Added a provider-neutral visual-analysis transport contract and a domain executor. The executor validates source revision, selected page set, per-page and aggregate payload budgets before checking authorization. It then revalidates and consumes the one-shot consent immediately before invoking the provider adapter. A rejected or invalid grant cannot invoke the adapter. Provider adapters receive only the selected ephemeral page payloads and the exact consent-bound request.

**Tests added:** Successful verification precedes provider invocation; invalid consent blocks the provider side effect; mismatched page revision/selection is rejected before consent; payload budgets are enforced before consent.

**Limitations:** No concrete image-capable provider adapter or Vault confirmation UI is wired yet. This boundary intentionally makes it impossible to dispatch through this executor without a consent verifier, but callers must still use this executor exclusively and must not call provider adapters directly. Capability negotiation and provider/model-specific image support remain required before enabling UI dispatch.


### Milestone 66 — Fail-closed vault recovery journal loading

**Implemented on the integration branch:** The encrypted write-recovery journal now validates its private directory at construction and checks write access before committing recovery records. A missing committed record remains a normal empty state. If an AtomicFile base or backup exists but cannot be read, the repository raises a recovery error instead of treating the journal as absent. The same distinction applies to encrypted operation receipts. AtomicFile backup recovery remains enabled.

**Regression coverage:** Android instrumentation corrupts a committed encrypted write-ahead record and verifies that authenticated decryption failure is surfaced. Existing round-trip, repository-recreation, clear, and operation-receipt tests remain in place.

**Safety boundary:** This change does not attempt automatic restoration when journal data is unreadable. It preserves the source and reports the unresolved recovery state. Physical SAF provider acceptance and exact-head CI remain required.

## Milestone 67 — Bounded XLSX workbook extraction (retired)

**Current status:** Historical implementation only. The XLSX document-analysis handler and its tests were removed in Milestone 94.

**Status:** Implemented on the integration branch. Automated verification is pending.

**Delivered scope:**
- Add a versioned XLSX handler to the existing provider-neutral extraction registry.
- Read workbook sheet names, worksheet relationships, shared strings, inline strings, cell values, formulas, and cached formula values.
- Preserve worksheet and cell-reference provenance on every emitted cell block.
- Treat formulas as source text. Never evaluate formulas, macros, external links, or embedded objects.
- Reject unsafe ZIP paths, duplicate entries, external worksheet relationships, malformed XML, and XML external entities.
- Bound compressed input, expanded package bytes, relevant entry bytes, ZIP entry count, worksheet count, XML nesting, output characters, records, and elapsed time.
- Check coroutine cancellation during ZIP reads and XML callbacks.
- Add fixtures for shared/inline strings, formulas, provenance, external relationships, XML entity attacks, unsafe paths, and output/record budgets.

**Limitations:**
- Styles, dimensions, comments, merged-cell semantics, hidden-sheet metadata, workbook calculation state, and formula dependency graphs are not extracted.
- Formula results are only reported when the workbook contains a cached value. Irminsul does not calculate them.
- The handler drains the remaining compressed source after the ZIP local entries. This lets the SAF adapter hash the complete original file, including bytes after the central-directory marker.
- Legacy XLS remains unsupported.
- Parser unit tests and CI are pending. No physical SAF-provider acceptance is claimed.

## Milestone 68 — User-facing local attachment analysis

**Status:** Implemented on the integration branch. Automated verification is pending.

**Delivered scope:**
- Expose the provider-neutral attachment extractor through an app-scoped Android implementation.
- Add a Vault ViewModel boundary for one-at-a-time, cancellable extraction.
- Require the live vault provider to be available and verify the selected attachment still matches the current listing before starting.
- Apply a 32 MiB input limit, 250,000 output-character limit, 10,000-record limit, 20-second time budget, 20-page limit, and 12-million-pixel ceiling.
- Add a local-only Analyze action for formats supported by the registered handlers.
- Show extraction state, byte count, source revision verification, warnings, and page/sheet/cell/row/line/selector provenance.
- Keep output transient in ViewModel state. Do not write it to the vault, cache it, add it to retrieval, or send it to an AI provider.
- Use request-generation fencing so a cancelled older extraction cannot clear or overwrite a newer operation's state.
- Preserve the original attachment and its provider URI. Cancellation and provider failures do not modify source data.

**Verification and limits:**
- Android registry instrumentation now checks XLSX handler discovery.
- XLSX parser unit tests cover values, formulas, provenance, external relationships, XML entities, unsafe paths, and resource limits.
- Exact-head Android build, unit tests, instrumentation, Rust/backend checks, and CodeQL are pending.
- No local Gradle execution or physical SAF-provider acceptance is claimed.

## Milestone 69 — Multiline-aware CSV and TSV extraction (retired)

**Current status:** Historical implementation only. CSV/TSV document extraction and its tests were removed in Milestone 94.

**Status:** Implemented on the integration branch. Automated verification is pending.

**Delivered scope:**
- Replace the line-oriented parser with a streaming record parser.
- Support quoted delimiters, escaped quotes, quoted fields that span physical lines, CR/LF/CRLF boundaries, and UTF-8 byte budgets.
- Preserve logical row numbers and physical start/end line provenance.
- Reject quotes inside unquoted fields and unexpected content after a closing quote as partial output.
- Do not emit an unterminated final record.
- Enforce independent input-byte, record-character, output-character, record-count, elapsed-time, and cancellation limits.
- Keep previously completed rows when a later row is malformed or reaches a budget.
- Bump the CSV/TSV handler version to 2 so derived extraction can distinguish the changed parser behavior.

**Regression coverage:** Existing quoted-delimiter and escaped-quote fixtures remain. New tests cover multiline fields, line-range provenance, unterminated quotes, and oversized records.

**Limitations:** Encoding detection, duplicate-header diagnostics, column profiling, and schema inference remain open. Exact-head CI is pending; no local Gradle or physical-provider verification is claimed.

## Milestone 70 — Bounded static HTML DOM extraction (retired)

**Current status:** Historical implementation only. HTML/CSS extraction and the jsoup dependency were removed in Milestone 94.

**Status:** Implemented on the integration branch. Automated verification is pending.

**Delivered scope:**
- Replace ad hoc tag stripping with jsoup 1.24.1, a maintained, self-contained MIT-licensed HTML parser.
- Parse HTML statically from the bounded SAF stream; do not use jsoup network APIs.
- Extract document title, selected metadata, visible body text, headings, raw link references, table rows, and image alternative text.
- Preserve structural DOM selectors as provenance.
- Remove scripts, styles, templates, forms, frames, embedded objects, SVG/canvas, and active controls from the in-memory parse tree before extraction.
- Never resolve or fetch links, stylesheets, images, imports, or other remote resources.
- Apply a 4 MiB HTML-specific input cap plus the existing per-operation byte, output, record, time, and cancellation budgets.
- Surface parser recovery warnings and preserve partial/resource-limited states.
- Add tests for visible text, active-content exclusion, title/metadata/headings/links/tables/image alt text, inert remote references, and input limits.

**Dependency decision:** jsoup 1.24.1 was selected over a handwritten HTML parser because it is actively maintained, self-contained, Android-compatible, and MIT-licensed. The app's minimum Android API is 26, which natively provides the NIO APIs relevant to jsoup; avoid adding a separate desugaring runtime.

**Remaining:** CSS grammar parsing, byte-accurate source offsets, and deeper semantic/visual interpretation remain open. Exact-head CI is pending; no local Gradle or physical-device result is claimed.


### Milestone 71 implementation update — bounded static markup parser hardening (retired)

The HTML parser's jsoup recovery diagnostics now use the parser's Kotlin property accessor, correcting the compile-time API mismatch identified by the first exact-head Android lint/CodeQL build. CSS comment removal now tracks quoted strings, escaped characters, and comments across physical lines, so comment-like text inside quoted content and URL values is preserved as inert source. Unterminated comments or strings produce an explicit PARTIAL extraction state instead of silently claiming completeness. Regression tests cover quoted comment markers, escaped quotes, multiline comments, and incomplete input. CSS remains static source extraction: no selectors, declarations, imports, or URLs are evaluated or fetched. CI is relaunched on the updated head; no local Gradle or device result is claimed.


### Milestone 72 implementation update — OCR deadline truthfulness

The Android OCR adapter now rechecks its elapsed-time budget after ML Kit recognition returns, not only before rendering/recognition. A page or image whose recognition finishes after the configured deadline is marked RESOURCE_LIMITED with an explicit partial-result warning rather than silently returning COMPLETE. Previously recognized blocks remain available with the non-complete state; the result is not presented as a fully processed source. Both PDF-page and raster-image paths apply the post-recognition check. The current OCR engine remains Latin print-text recognition; equations, handwriting, diagram semantics, and screenshot layout remain explicitly unsupported specialist tasks. CI is running asynchronously on the updated integration head; no local Gradle, emulator, or physical-device result is claimed.


### Milestone 71 implementation update — bounded static markup parser hardening

The HTML parser's jsoup recovery diagnostics now use the parser's Kotlin property accessor, correcting the compile-time API mismatch identified by the first exact-head Android lint/CodeQL build. CSS comment removal now tracks quoted strings, escaped characters, and comments across physical lines, so comment-like text inside quoted content and URL values is preserved as inert source. Unterminated comments or strings produce an explicit PARTIAL extraction state instead of silently claiming completeness. Regression tests cover quoted comment markers, multiline comments, and incomplete input. CSS remains static source extraction: no selectors, declarations, imports, or URLs are evaluated or fetched.



### Milestone 73 implementation update — cancellation-safe ML Kit resource lifetime

ML Kit's task API does not expose a cancellation handle for an in-flight recognition request. The OCR adapter now awaits that task inside a non-cancellable cleanup boundary, then immediately rechecks the caller's coroutine cancellation before accepting recognition output. This prevents cancellation from recycling a bitmap or closing the recognizer while native recognition may still be reading it. The deliberate trade-off is that cancellation is observed after the active ML Kit task completes rather than aborting that native task. No result is emitted after cancellation. A native-task cancellation API is not available in the selected ML Kit surface. Automated verification remains pending.


## Milestone 74 — Exact model-bound visual capability negotiation

**Status:** Domain contract and executor gate implemented on the integration branch. Provider discovery and concrete image transports remain open.

**Delivered scope:**
- Add an exact provider/model capability declaration with evidence text, verification timestamp, and expiry.
- Require exact provider and model identity; do not infer vision from provider family, model-name substrings, or generic chat support.
- Check the selected task profile and enforce declared page count, multi-page support, image byte, pixel, and output-character limits.
- Resolve capability evidence before consuming the one-shot visual-analysis consent grant. Missing, expired, mismatched, insufficient, or failed resolution blocks dispatch and leaves consent unconsumed.
- Propagate coroutine cancellation and fail closed on resolver errors.
- Add tests for exact identity, validity windows, generic-image versus specialist support, request budgets, multi-page limits, missing declarations, and executor side-effect ordering.

**Limitations:** No provider/model declarations are enabled yet; there is no metadata discovery or user-reviewed declaration UI. No concrete image transport adapter or Vault confirmation UI is wired. This is a fail-closed gate, not a claim that any configured model supports visual analysis. Provider-specific multimodal transport and evaluation remain the next implementation work.
## Milestone 75 — Visual-analysis result integrity and provenance enforcement

**Status:** Implemented on the unified integration branch. Exact-head Android, backend, Rust, and CodeQL verification is pending.

**Delivered scope:**
- Extend the provider-neutral visual transport result with an explicit `COMPLETE`, `PARTIAL`, or `RESOURCE_LIMITED` state. Failed/cancelled/unsupported states cannot be returned as successful transport results.
- Enforce the request's output-character budget at the domain execution boundary, including primary block text and alternate representations. This prevents a provider adapter from bypassing limits declared during capability negotiation.
- Require every returned visual block to retain a page number within the exact selected target set. Missing or out-of-scope page provenance is rejected rather than attached to the source document as if verified.
- Preserve provider-reported partial/resource-limited states instead of converting every successful HTTP response into `COMPLETE`.
- Convert an empty provider response that claims `COMPLETE` into an explicit `PARTIAL` result with a warning. Empty output is not evidence that the requested visual content was successfully analyzed.
- Add regression tests for output-budget overflow, page-provenance mismatch, partial-state propagation, and empty-result truthfulness.

**Security and integrity boundary:** The executor remains the only remote dispatch path. Exact provider/model capability evidence and one-shot source/revision/task/target-bound consent are still checked before transport invocation. This batch does not add a concrete provider image transport, enable any model capability declaration, or claim real-provider support.

**Verification:** No local Gradle execution was possible in this run because the execution environment could not resolve GitHub for a checkout. GitHub Actions has been triggered for the updated exact PR head; results are pending. No emulator or physical-device acceptance is claimed.

**Decision:** Enforce bounds and provenance centrally in the domain executor rather than relying on each provider adapter to behave correctly. This adds one shared validation point and keeps replaceable transports subject to the same integrity contract.


## Milestone 76 — Persistent Agent Library preferences

**Status:** Implemented on the unified integration branch. Exact-head CI and Android instrumentation verification are pending.

**Delivered scope:**
- Added a dedicated Room table for user-owned specialist enablement preferences. The row stores only stable specialist ID, enabled state, and update timestamp; provider credentials and registry metadata are not stored here.
- Added database migration 8→9 without rewriting existing memory, conversation, graph, project, agent, or document records.
- Added a domain repository contract and Room implementation with single-entry reads, observable preference snapshots, explicit enable/disable writes, and override removal.
- Kept preference records separate from manifest versions. No row means the current manifest default applies; an explicit user choice remains independent of later catalogue metadata refreshes.
- Reject writes with timestamps older than the currently stored preference, preventing delayed stale UI updates from replacing a newer choice.
- Reject preference changes and override removal for required baseline entries. The Orchestrator remains infrastructure and the General Agent remains the enabled-by-default baseline.
- Wired the repository as an application-scoped dependency.
- Added Android integration tests for preference round-trip, observable state, clearing to current manifest defaults, per-specialist isolation, and baseline immutability.

**Security and integrity boundary:** Preferences control eligibility only. They do not grant source access, provider credentials, data consent, network access, or permission to execute consequential actions. The dispatch boundary must still re-read current preferences and authorization before invoking a specialist.

**Still open:** Runtime registry integration, current-state dispatch enforcement, migration testing from a populated v8 database, UI, and actual specialist routing. No catalogue or dispatch behavior is claimed as complete.

**Verification:** GitHub Actions has been triggered for the exact updated PR head; results are pending. No local Gradle execution or physical-device acceptance is claimed.

**Decision:** Store the small user-owned toggle state in Room, separate from registry definitions. This makes the choice durable and observable while allowing manifest defaults to evolve without silently overriding explicit user choices.


## Agreed architecture safeguards — implementation pending

The following safeguards were accepted before expanding the multi-model specialist ecosystem. They are requirements, not claims of implementation:

- Versioned capability manifests for every agent, with exact provider/model evidence, supported modalities/formats, typed I/O, limits, permissions, and availability.
- A shared typed task/evidence protocol with parent-child identity, bounded scope, source revisions, cancellation, structured results, provenance, uncertainty, and validation.
- User-visible, privacy-filtered execution timelines that explain specialist/model participation, status, evidence, retries, partial failures, and cancellation.
- Strict separation of agent identity from replaceable provider/model assignments; fallback must satisfy equivalent capability, consent, scope, and budget constraints.
- Explicit lifecycle classes for canonical user data, application configuration, operational traces/temporary artifacts, and derived data, each with retention, deletion, backup/restore, encryption, and synchronization rules.
- Mandatory offline baseline: Orchestrator and General Agent continue ordinary Assistant operation when optional specialists, external providers, or network connectivity are unavailable.

**Implementation order:** complete the active multimodal file-analysis workstream and its verification first; then complete registry/runtime dispatch enforcement and Agent Library experience; then add specialist provider adapters and bounded collaboration. These are coherent implementation batches, not permission to mark a workstream complete based on documentation alone.


## Milestone 77 — Selectable PDF text extraction with scanned-page OCR fallback

**Status:** Implemented on the unified integration branch. Exact-head CI and device verification are pending.

**Delivered scope:**
- Added PDFBox-Android 2.0.27.1 as a local-only PDF text parser, using its security-hardened Android fork and Apache-2.0 license. Its older transitive Bouncy Castle 1.73 modules are overridden with patched 1.87 artifacts.
- Stage PDF input only within the existing byte budget. PDFBox scratch files use the app-private cache directory and a bounded temporary-storage allowance.
- Extract selectable text one page at a time and preserve page provenance, reading order, semantic role, and the `pdfbox-text-layer` recognition method.
- For mixed PDFs, skip OCR on pages with selectable text and retain the existing ML Kit OCR path for pages with no extracted text. Image-only/scanned PDFs continue through OCR.
- Apply page, output-character, elapsed-time, and temporary-storage limits. Password-protected PDFs return the typed `PASSWORD_PROTECTED` state. Original files remain untouched.
- Bump the PDF handler version to 2 so downstream derived extraction can distinguish the new behavior.
- Add Android instrumentation fixtures for selectable text, page provenance, OCR bypass for text pages, page limits, and output-character limits.

**Known limitations:**
- PDF text extraction is page-level, not word/line bounding-box extraction. Visual layout, tables, handwriting, equations, diagrams, and reading-order reconstruction beyond PDFBox's position sorting remain specialist visual-analysis work.
- The PDFBox parser cannot be force-interrupted mid-page; the elapsed-time budget is checked between pages and immediately after each page returns.
- Password entry, PDF/A validation, signatures, annotations, form semantics, and embedded-file extraction are not implemented.
- Exact-head Android build/instrumentation, dependency security review, and physical SAF-provider verification remain pending. No local Gradle or physical-device result is claimed.


## Milestone 78 — Explicit Gemini visual-analysis path (historical)

**Status:** Superseded by Milestone 83's provider-neutral OpenRouter gateway correction. The details below record the original implementation and are not the current routing architecture.

**Status:** Implemented on the unified integration branch. Exact-head CI, Android instrumentation, dependency review, and physical-device acceptance remain pending.

**Delivered scope:**
- Added a bounded OpenAI-compatible visual transport using the configured Gemini provider, protected API credential, and base64 data-URI image payload.
- Added exact-pair capability evidence for `gemini` / `gemini-4-hydrogen`, verified against Google's current image-understanding documentation. Evidence expires after 30 days. The only enabled profile is general document understanding, with one page, 4 MiB image, 12 MP, and 4,000-character limits.
- Added local-only preparation and SHA-256 source-revision binding. The initial confirmation preparation sends no data. After confirmation, the source is staged and hashed again before the one-shot grant is issued.
- Added a separate five-minute visual consent grant bound to source ID/revision, page, task, provider, model, and exact HTTPS endpoint. The domain executor consumes it immediately before dispatch. General Assistant consent does not authorize visual upload.
- Wired the coordinator into the Vault screen. The initial UI supports page 1 only and discloses source, page, destination, task, and rendered-image size before the user confirms.
- Provider transport uses one page per request, disables redirects, checks current provider/model and credentials, applies request/response size caps, and records page provenance.
- Added unit tests for exact capability matching/expiry and transport payload, provider/model mismatch, redirect rejection, and result provenance.

**Explicit limitations:**
- Only Gemini 4 Hydrogen is declared. Other Gemini models and all other providers fail closed until their exact image capabilities are verified.
- Only general document description is enabled. Math/LaTeX, handwriting, engineering drawings, spatial/diagram analysis, chart/table interpretation, and multi-page context remain unsupported.
- UI page selection, multi-page context, capability evaluation against real representative documents, and provider-specific retry/backoff remain open.
- The first provider call currently uses the existing Android-side encrypted provider settings/credential store and dispatches directly to Google's official Gemini endpoint. This is a transitional integration, not backend-orchestrated execution. Moving visual dispatch behind the backend requires a bounded multimodal job API and a secure per-user provider-credential delegation design; never upload device credentials as a shortcut.
- Remote provider behavior cannot be fully validated without a configured Gemini credential. No live provider request or physical-device acceptance is claimed.
- Exact-head CI and Android instrumentation results are pending. No local Gradle/device execution is claimed.

**Decision:** Ship one narrow, verifiable visual path rather than infer broad multimodal capabilities from a provider label or generic image input.


## Milestone 79 — Additional structured-text attachment formats

**Status:** Implemented on the unified integration branch. Exact-head CI and Android/device acceptance remain pending.

- Added bounded line-preserving extraction for XML, YAML/YML, TOML, SQL, INI/CFG/CONF, Java properties, and LOG files.
- Added JSONL/NDJSON parsing one record per line with line-number provenance and bounded malformed-record diagnostics.
- Kept all source inert: no SQL execution, YAML alias expansion, XML DTD/external entity resolution, config directive evaluation, or remote resource fetching.
- Reused the shared input-byte, output-character, record-count, nesting, and elapsed-time budgets. No new parser dependency was introduced.
- Tests cover registry routing, source-line provenance, inert XML/SQL handling, JSONL records, and malformed-record partial results.

**Boundary:** these initial handlers preserve text and source locations; they do not claim full XML/YAML/TOML/SQL grammar validation, schema validation, SQL dialect analysis, or configuration evaluation.


## Milestone 80 — Bounded DOCX/PPTX text extraction

**Status:** Implemented on the unified integration branch. Exact-head CI, Android/device acceptance, and representative real-document evaluation remain pending.

- Added DOCX and PPTX handlers to the built-in registry.
- Extracted DOCX document paragraphs, table-cell paragraphs, footnotes/endnotes, and headers/footers with XML-part/paragraph selectors.
- Extracted PPTX slide paragraphs in numeric slide-file order with slide-part/paragraph selectors.
- Added archive controls: compressed input bytes, ZIP entry count, per-selected-entry bytes, aggregate selected XML bytes, total expanded bytes, XML depth, output characters, record count, and elapsed time.
- Kept archive processing in memory; no disk extraction, macro execution, relationship fetching, DTD processing, or external entity resolution.
- Tests cover DOCX/PPTX extraction, slide ordering, DTD rejection, unsafe archive paths, and resource limits.

**Boundary:** embedded images/charts, speaker notes, layout/geometry, relationship-defined slide order, legacy DOC/PPT/XLS, macro-enabled DOCM/PPTM, encrypted Office packages, and full formula/semantic interpretation remain unsupported.

### Source-code and archive inspection batch — Milestone 81

- Added inert, line-preserving extraction for common source-code files. It does not compile, execute, resolve imports, or fetch dependencies.
- Added metadata-only ZIP inspection. Entries are never written to disk or exposed as extracted file content.
- ZIP inspection rejects unsafe paths and duplicate names. It enforces compressed-input, entry-count, per-entry expansion, total expansion, output, record, time, and cancellation budgets.
- Added regression tests for source-line provenance, metadata-only output, path traversal, and expanded-byte limits.
- The visual-analysis ViewModel now depends on a domain service contract rather than the Android integration coordinator. Preparation metadata is a domain value.
- Corrected JSONL tests to assert the parser's JSON Pointer and typed-value provenance instead of assuming raw scalar output.
- Exact-head Android, CodeQL, backend, and Rust CI remain pending. No local Gradle or physical-device verification is claimed.
- Archive support is limited to ZIP metadata inspection. It does not extract, preview, recursively inspect, or execute archived content. ZIP results remain PARTIAL because the streaming reader does not verify central-directory completeness.


## Milestone 82 — Authenticated ephemeral visual-provider dispatch contract

**Status:** Initial backend dispatch endpoint implemented; corrected in Milestone 83 to use the shared OpenRouter gateway. Exact-head tests and security review pending.

- Added authenticated `POST /v1/visual-analysis` for one locally rendered page.
- Initial Gemini-only fixed endpoint/model restriction was superseded by Milestone 83's OpenRouter gateway contract. The client supplies an allowlisted model ID, never an endpoint URL or tool definition.
- Required recent consent assertion, disclosure version, source document/revision, page, task, and provider identity.
- Enforced image-byte, pixel, task, response-byte, output-character, and consent-age limits.
- Provider credential and image remain request-scoped in process memory; neither is written to SQLite, durable queues, or application logs.
- Provider response is streamed with a strict byte cap and returned with source/page/model provenance.
- Added backend tests for device authentication, missing/expired consent, fixed endpoint dispatch, provenance, pixel limits, and non-persistence.

**Important boundary:** this is a synchronous single-page dispatch contract, not a durable asynchronous visual-job queue. The current Android consent UI does not yet disclose backend credential delegation, so the client must not call this endpoint until that disclosure and secure delegation flow are implemented. Consent is authenticated as a paired-device assertion, not cryptographic proof of UI state against a compromised client. Live-provider and physical-device acceptance remain outstanding.


### Provider-neutral visual gateway correction — Milestone 83

- Replaced the Gemini-only backend provider/model constants with the OpenRouter chat-completions gateway and explicit model selection.
- Uses the single `openrouter` credential namespace for multiple approved model families; the current curated visual allowlist includes `google/gemini-4-hydrogen` and `anthropic/claude-opus-4.8`.
- Kept model identity explicit and returned gateway/model provenance; generic image input is not treated as proof of specialist competence for handwriting, math, charts, tables, or engineering drawings.
- Preserved the authenticated backend transport, one-shot consent, source revision/page/task/model binding, bounded request/response, cancellation, HTTPS enforcement, and response validation.
- Updated Android and backend tests for OpenRouter model routing.
- **Historical boundary (superseded by Milestone 84):** At this milestone, the selected OpenRouter key was still forwarded request-scoped from Android to the backend. Milestone 84 replaced this with encrypted device-scoped backend credential storage and removed the key from visual-analysis request bodies. Multi-model orchestration and Agent Library runtime remain open. Exact-head CI, live provider round trip, model capability revalidation, visual quality evaluation, and physical-device acceptance remain pending. Visual context remains one page per request.


## Milestone 84 — Encrypted device-scoped provider credential delegation

**Status:** Initial implementation committed on the unified integration branch. Exact-head backend/Android CI, security review, live-provider verification, and physical-device acceptance remain pending.

- Added authenticated OpenRouter credential provisioning, status, replacement, and revocation endpoints.
- Stored credentials as AES-GCM ciphertext using the existing backend encryption key and device/provider-bound associated data. The database stores a SHA-256 fingerprint only for detecting local credential rotation; the fingerprint is never used as a credential.
- Scoped every credential lookup to the authenticated device. Device revocation deletes that device's provider credentials.
- Android checks the backend's non-secret fingerprint and provisions only when missing or changed. Visual-analysis payloads no longer contain provider credentials.
- Added backend coverage for encryption-at-rest, device isolation, missing credentials, explicit revocation, device revocation, and provider dispatch using the stored credential. Updated Android transport tests for separate provisioning, matching-fingerprint reuse, and visual requests.
- Enabled backend, Android build, CodeQL, and Rust CI push triggers for integration branches so this workstream is verified before merge.
- Backend test suite passed: 42 tests. Backend source compilation also passed; container build/Compose validation and exact-head Android/CodeQL runs remain pending.

**Security boundary:** The credential is transmitted once during provisioning over the configured HTTPS backend connection and then encrypted at rest. The backend process must be protected, IRMINSUL_ENCRYPTION_KEY must be managed as a production secret, request bodies must not be logged by proxies/APM, and credential rotation/revocation must be available to the user. This is not hardware-backed KMS/HSM storage or end-to-end encryption; operators with access to the running service and encryption key can decrypt credentials.

## Milestone 85 — Keyed provider-credential fingerprints

**Status:** Implemented on the unified integration branch; exact-head backend CI and security scan pending.

- Replaced the unkeyed SHA-256 digest of provisioned OpenRouter credentials with a domain-separated HMAC-SHA-256 fingerprint keyed by the high-entropy provider credential.
- Kept fingerprints useful only for detecting whether the device's locally held credential differs from the backend copy. The raw credential remains AES-GCM encrypted at rest and scoped by device/provider.
- Added a regression test for the keyed fingerprint, separation from the previous unkeyed digest, and stable status reads.
- Existing rows created with the previous unkeyed fingerprint intentionally appear changed once; the Android client will re-provision its already-held credential over the authenticated HTTPS provisioning endpoint. No schema migration or plaintext credential recovery is required.
- Updated backend deployment/visual-dispatch documentation to reflect the current OpenRouter delegation contract and remaining synchronous single-page limitation.

**Verification boundary:** Source and tests are committed in this batch. No local Python test execution is claimed; exact-head Backend Service, CodeQL, Android, and Rust workflows must be checked separately. No live-provider or physical-device acceptance is claimed.


## Milestone 86 — User-selected bounded multi-page visual analysis

**Status:** Implementation committed on the unified integration branch; exact-head CI and live/device acceptance pending.

- Added a PDF page selector accepting one to three unique, ascending page numbers.
- The confirmation now discloses the complete selected page set and aggregate rendered-image size. The source is re-staged and its revision plus each rendered payload size are revalidated before consent is issued.
- Extended the Android domain, executor, and backend transport contracts to carry multiple page payloads while preserving page-specific result provenance.
- Extended the OpenRouter backend request to include multiple image content parts. Multi-page responses must be page-keyed JSON; out-of-scope, duplicate, malformed, or over-budget results are rejected. Missing page results are marked PARTIAL.
- Enforced three pages, 4 MiB per image, 8 MiB aggregate image bytes, 12 million pixels per page, and 4,000 combined output characters.
- Integrated local PDF text-layer extraction with PDFBox before raster OCR. Selectable text is emitted with page provenance; pages without selectable text fall back to the existing on-device ML Kit OCR path. PDFBox scratch storage, page count, output characters, elapsed time, and cancellation are bounded. Instrumentation tests cover selectable-text extraction, page provenance, OCR avoidance for text pages, page limits, and output limits.
- Added backend regression tests for multi-page dispatch, duplicate/unsorted page selection, and out-of-scope model page results; added Android transport coverage for multi-page provenance.

**Boundary:** OpenRouter documents multi-image messages, but provider-specific image-count limits and actual model quality still require live round-trip evaluation. The backend remains synchronous; durable asynchronous multimodal jobs, legacy Office formats, large-file streaming, representative quality evaluation, live provider evaluation, and physical-device acceptance remain open. No live provider or device test is claimed.


## Milestone 87 — Bounded embedded-image OCR for DOCX/PPTX

**Status:** Implementation and regression coverage committed on the unified integration branch. Exact-head Android Lint, unit tests, Debug APK packaging/signature, and CodeQL passed at commit 3e9e357; instrumentation tests were skipped by CI, and physical-device acceptance remains pending.

- Routed Android DOCX/PPTX extraction through a platform adapter that preserves existing OpenXML paragraph extraction and additionally inspects embedded media parts.
- OCRs only image parts under the expected `word/media/` and `ppt/media/` package paths. It does not follow relationships, resolve external targets, execute macros, or extract archive paths to disk.
- Retains image-part path as provenance selector on OCR blocks. This is package-part provenance, not a claim that each image has been mapped to a rendered page or slide position.
- Applies package input, ZIP entry, aggregate expanded-byte, selected-media byte, per-image byte, image-count, output-character, record, and elapsed-time budgets. Caps embedded-image processing at 12 images and 4 MiB per image.
- Keeps text extraction results when an embedded image cannot be decoded or OCR-processed and reports a partial result/warning rather than silently dropping the failure.
- Added Android instrumentation coverage verifying DOCX paragraph text and PPTX slide text remain available while embedded image parts are routed through the bounded OCR path.

**Boundary:** ML Kit OCR quality and first-use model availability still require device testing. Relationship-based image-to-slide/paragraph mapping, charts and vector drawing interpretation, legacy binary Office formats, embedded Office image visual reasoning, representative quality evaluation, and physical-device acceptance remain open. No live provider or device test is claimed.


## Milestone 88 — Deterministic multimodal extraction evaluation suite

**Status:** Cross-format JVM evaluation fixtures committed; exact-head test execution pending.

- Added a deterministic evaluation corpus spanning Markdown, CSV, JSONL, YAML, SQL, HTML, XLSX, DOCX, and PPTX.
- Asserts source identity/revision, handler identity/version, extraction state, bounded input accounting, and format-specific provenance (line, selector, sheet/cell, package part, and slide order).
- Includes malformed and unsafe Office package fixtures plus a resource-limit case that must report RESOURCE_LIMITED rather than silently claim completion.
- Confirms spreadsheet formulas remain inert source evidence and are not evaluated; HTML active content is not executed or fetched.
- Keeps deterministic parser contract tests separate from Android ML Kit OCR quality and remote visual-model quality evaluation.

**Boundary:** This suite does not establish OCR recognition accuracy, handwriting/math/diagram understanding, provider-specific live behavior, or physical-device acceptance. Existing Android OCR instrumentation coverage remains a separate dispatch/failure-path check; CI may skip instrumentation when no emulator is available.

## Milestone 89 — Durable asynchronous visual-analysis jobs

**Status:** Backend queue/API and regression tests committed on the unified integration branch. Exact-head CI and Android client integration remain pending.

- Added authenticated per-device visual-analysis job submission (POST /v1/visual-analysis/jobs), status/result polling (GET /v1/visual-analysis/jobs/{job_id}), and cancellation (DELETE).
- Persisted the complete request and completed result as AES-GCM ciphertext using job-specific associated data. Rendered images, task text, and model output are not stored as plaintext in SQLite.
- Enforced a maximum of three active jobs per device. Jobs are processed by the backend application scheduler; the existing synchronous endpoint remains available for compatibility during client migration.
- Revalidated consent age when the job is accepted. The worker honors that enqueue-time authorization rather than expiring a legitimately queued job while it waits.
- Re-read the device-scoped provider credential at execution time. Revoked or missing credentials fail closed. Deleting the credential or revoking the device cancels queued jobs and requests cooperative cancellation for in-flight jobs.
- Cancellation of a queued job is immediate. Cancellation of a running job becomes CANCEL_REQUESTED; the provider request may already be in flight, so the worker discards the result after completion rather than claiming the remote request was undone.
- On process restart, RUNNING/CANCEL_REQUESTED jobs transition to OUTCOME_UNKNOWN. They are not automatically replayed because the provider may already have accepted the request and a retry could incur duplicate cost.
- Added backend tests for encrypted persistence, successful polling, device isolation, queued cancellation, and conservative restart recovery.

**Boundary:** Android now submits jobs, polls status/results, and requests cancellation when its coroutine is cancelled. Detailed user-visible progress/recovery presentation, backend multi-worker lease ownership, retention/cleanup policy, exact-head CI, live-provider evaluation, and physical-device acceptance remain open. The synchronous endpoint remains only as a compatibility path.

## Milestone 90 — Android durable visual-job lifecycle

**Status:** Implementation committed to PR #132. Exact-head Android CI and recovery verification are pending.

- Added Room schema version 10 and migration 9→10 for visual-job metadata.
- Persisted the backend job ID, source revision, selected pages, consent identity, provider/model, and server status. AES-GCM encrypts source names, paths, task text, and consent metadata in Room. The journal does not store image bytes, provider credentials, or device bearer tokens.
- Reported PENDING, RUNNING, CANCEL_REQUESTED, SUCCEEDED, FAILED, CANCELLED, and OUTCOME_UNKNOWN transitions from the backend transport.
- Added Vault UI history for recent jobs and an explicit OUTCOME_UNKNOWN explanation. The UI warns users to review the original source before they submit a new request.
- Added read-only recovery. After process recreation, the app polls saved job IDs with authenticated GET requests. It does not re-submit images, re-provision provider credentials, or consume consent again.
- Added tests for encrypted Room persistence, the version 9→10 migration, state transitions, and GET-only recovery.

**Boundary:** Result content remains transient in memory after recovery. Backend job retention, process-kill verification on a physical Android device, live-provider quality, exact-head CI, and security review remain open. A successful build does not complete physical-device acceptance.



## Milestone 91 — Visual-job worker capacity and retention

**Status:** Implemented and exact-head CI passed at commit 90ce39a. Multi-process worker coordination and physical-device acceptance remain open.

- Added configurable per-process worker concurrency. Jobs wait for capacity before the worker claims them as RUNNING.
- Added a database-transaction-protected global active-job admission limit across devices, in addition to the per-device cap.
- Added retention cleanup for expired terminal jobs only. RUNNING and unfinished jobs are preserved.
- Added tests for global admission and terminal-only retention.

## Milestone 92 — Caller-enforced XLSX archive budgets (retired)

**Current status:** XLSX-specific handler and tests were removed in Milestone 94. Shared archive budgets remain for retained Office processing.

**Status:** Implemented. Exact-head CI passed before the next extraction batch.

- Enforced caller-supplied ZIP entry count, per-entry expanded bytes, selected workbook bytes, and total expanded bytes.
- Applied per-entry limits to ignored package parts as well as retained workbook parts.
- Bumped the XLSX handler version and added regression tests for each configurable limit.

## Milestone 93 — Cross-format line budgets

**Status:** Implementation committed to PR #132. Exact-head CI is pending.

- Added the shared maxLineCharacters extraction limit for retained line-oriented handlers.
- Markdown, plain text, and retained structured source handlers use bounded line readers. These readers stop before building an oversized line and check cancellation/time during long scans.
- Bumped affected handler versions so derived extraction output can be invalidated when parser semantics change.
- Added adversarial tests for oversized Markdown and structured-source lines.

**Boundary:** This improves intermediate allocation and cancellation bounds. It does not yet add encrypted chunk caching, end-to-end streaming extraction persistence, OCR quality guarantees, or physical-device acceptance.


## Scope decision — focused knowledge-vault content processing (2026-12-18)

**Owner direction:** Implement only the first-priority content capabilities needed for a practical, domain-neutral AI-powered second brain and knowledge vault.

**Active capability scope:**
1. Markdown and LaTeX rendering.
2. PDF text and equation extraction with page-level provenance.
3. Image OCR and mathematical recognition, including a separately evaluated path for handwritten mathematical notation.
4. DOCX text and supported equation extraction with bounded archive/XML processing.
5. Practical recognition and explanation of common charts and diagrams in knowledge materials, gated by exact provider/model capability evidence and representative evaluation.

**Removed by owner direction (2026-12-18):** Dedicated CSV/TSV, XLSX, JSON/JSONL, HTML, and CSS document-analysis/extraction handlers, their registrations, format-specific tests, and the jsoup dependency. Generic JSON serialization and HTML/CSS UI rendering remain where other app functions require them. Historical milestone entries record past implementation and are not current capabilities.

**Other out-of-scope work:** broad website/document analytics, general-purpose data analytics, PPTX expansion, CAD/blueprint reconstruction, and unrelated format-processing work.

**Execution requirements:** Keep the product language and architecture domain-neutral. Preserve original files as canonical sources. Bind derived results to exact source revisions and page/region provenance. Keep local extraction separate from provider upload; require explicit per-operation authorization and revalidate it before dispatch. Evaluate ordinary OCR, printed math, handwritten math, charts, and diagrams separately. Enforce resource budgets, cancellation, uncertainty reporting, stale-result invalidation, and adversarial input tests. Generic vision support is not evidence of specialist quality. DOCX does not imply PPTX support.

**Boundary:** This scope does not authorize broader study automation, autonomous tutoring, multi-agent expansion, or general-purpose analytics. Complete and verify these first-priority capabilities before expanding the content-processing workstream.


## Milestone 94 — Remove retired document-analysis formats

**Status:** Implementation committed to PR #132. Exact-head CI verification is pending.

- Removed CSV/TSV delimited-record extraction and its parser tests.
- Removed XLSX workbook extraction, its handler, and workbook-specific tests.
- Removed JSON/JSONL document parsing and JSON-only token/path budgets. Kept generic JSON serialization and API/persistence contracts.
- Removed HTML/CSS document extraction, markup parser tests, and the jsoup runtime dependency and third-party notice. Kept unrelated HTML/CSS rendering and styling.
- Removed retired format registrations and spreadsheet-only provenance fields from extraction contracts and UI.
- Preserved Markdown/plain text, retained inert structured source handlers, archive inspection, DOCX/PPTX Office processing, PDF text extraction, and image/scanned-PDF OCR.
- Retained XML parser dependencies required by DOCX/PPTX, PDF/OCR dependencies, and generic JSON dependencies still used elsewhere.

**Acceptance:** Verify the exact PR head with Android build, lint, unit tests, instrumentation compilation/tests, dependency resolution, and CodeQL. Confirm the removed formats do not resolve in either platform registry. Confirm internal JSON, app HTML/CSS, DOCX, PDF, and OCR behavior still compiles and passes its tests.


## Milestones 95–99 — Combined multimodal implementation batch

**Status: in progress. Do not mark these milestones complete.**

- **Markdown and LaTeX:** Added a read-only imported-Markdown preview using Markwon core 4.6.2 and native RaTeX 0.1.16 spans. It renders inline and display math delimiters, reconstructs retrieval passages without overlap, and never rewrites canonical source text. Rendering is asynchronous and bounded to 64 formulas / 2,048 characters per formula; parse or native-load failures preserve the original source.
- **LaTeX dependency review:** Rejected Markwon's ext-latex integration because it brings ru.noties:jlatexmath-android:0.2.0, which declares GPL-2.0-only. This project is GPL-3.0. Selected RaTeX Android instead: MIT-licensed native Canvas renderer, with bundled KaTeX fonts under SIL OFL 1.1. Full notices and license text are in THIRD_PARTY_NOTICES.md. CI must measure native ABI packaging and APK impact.
- **DOCX equations:** Extended the bounded OOXML parser to convert a reviewed subset of OMML structures to LaTeX: linear runs, fractions, superscripts, subscripts, combined sub/superscripts, square/nth roots, delimiters, n-ary operators, accents, and overlines. The result retains package-part equation selectors and stores the LaTeX representation explicitly. Unsupported structures retain readable source-order tokens, carry a warning, and do not claim a LaTeX representation. Handler versions were incremented to invalidate stale derived output.
- **DOCX limits:** The converter runs inside the existing bounded ZIP/XML parser. It does not resolve relationships, execute macros, load external resources, or expand archive paths. It is not a complete OMML implementation; uncommon or complex constructs remain explicit fallbacks.
- **PDF selectable text:** PDFBox now segments text-layer lines into ordinary text and conservative equation candidates. Candidate blocks preserve page, extracted line range, and reading order. The heuristic uses visible mathematical operators and notation patterns only. It does not generate LaTeX or claim mathematical recognition; each candidate carries an explicit review warning. Ordinary prose remains available in separate text blocks.
- **Scanned PDF and image boundary:** Empty PDF text pages still use bounded local ML Kit Latin OCR. This is not equation or handwriting recognition. A scanned page with partial selectable text may still require specialist visual analysis; current specialist models are not enabled without evaluation.
- **Typed visual profiles:** Android now sends a typed visual task profile to the backend. The backend has distinct prompt contracts for printed math, handwritten math, handwriting, charts, diagrams, engineering drawings, and rich screenshots. Every specialist profile is currently server-disabled because no exact model has passed its separate representative evaluation corpus. General image input cannot bypass this gate.
- **Evaluation:** Added deterministic DOCX OMML fixtures and PDF selectable-text segmentation tests, including prose false-positive guards, equation candidates, grouped lines, and source line provenance. These tests validate parsing and candidate routing only. They do not establish visual-model quality.
- **CI evidence:** The PR-triggered Android Debug APK, Backend Service, Rust Backend, and CodeQL runs passed for the prior exact head. Duplicate push-triggered Android and CodeQL runs failed during Maven Central HTTP 429 dependency resolution, not on a reported source compile or static-analysis finding. The latest commits require fresh exact-head checks.

**Remaining:** Add representative specialist corpora and scoring for printed math, handwritten math, handwriting, charts, and diagrams; enable only exact models that meet agreed quality thresholds; verify RaTeX native ABI/APK impact and physical-device rendering; validate PDF candidate precision/recall on a labeled corpus; then run full exact-head CI and physical-device acceptance. Keep milestones 95–99 unchecked until all acceptance criteria pass.


- **Specialist evaluation harness:** Added deterministic scoring for exact-model specialist evaluations. Printed/handwritten text profiles use Unicode-normalized character error rate; charts, diagrams, engineering drawings, and rich screenshots use fact-level precision/recall F1 against human-labelled references. Evidence records bind exact provider/model/profile, dataset fingerprint/version, evaluator version, sample count, score, thresholds, and expiry.
- **Evaluation boundary:** Synthetic unit tests validate evaluator mechanics only. They are not representative image corpora and do not qualify any model. Specialist backend allowlists remain empty. Human-labelled corpus creation, annotation review, hard-case coverage, and independent model runs remain required before enabling a specialist profile.


### PDF equation extraction continuation — page-local source selectors (2026-12-19)

- Bumped the Android PDF extraction handler version to 4 so prior derived blocks are invalidated when the provenance contract changes.

- Extract selectable PDF text into separate ordinary-text and equation-candidate blocks. Candidate text is retained as extracted content, not merely a boolean classification.
- Preserve the PDF page number, original extracted line range, reading order, and zero-based UTF-16 start/end offsets into that page's PDFBox text output. Blank lines remain segment boundaries.
- Mark page-count, elapsed-time, record, and output-character truncation as resource-limited results. Do not report a truncated page set as complete.
- Keep scanned-page OCR separate. The local ML Kit Latin recognizer is not a mathematical recognizer; no printed-math or handwriting capability is claimed.
- Expand tests for exact page offsets, adjacent equation grouping, blank-line boundaries, and ordinary-prose false positives.

**Boundary:** Equation candidates are heuristic extraction from selectable text. They are not verified mathematical expressions, normalized LaTeX, or recognition of scanned/handwritten equations. Visual and specialist recognition remains gated on independent evaluation.


### Mathematical transcription evaluation refinement — 2026-12-19

- Printed and handwritten mathematics now use both Unicode-normalized character similarity and LaTeX-aware notation-token similarity. The lower score is used so changed commands, symbols, digits, operators, braces, or superscript/subscript notation cannot be hidden by a stronger character-level score.
- Whitespace/layout differences do not count as notation changes. This measures transcription agreement only; it does not prove mathematical equivalence or correctness.
- Empty model output counts as a failed sample. Blank reference annotations are rejected so incomplete labels cannot create misleading scores.
- Added regression fixtures for changed symbols, missing superscripts, changed fraction/radical commands, whitespace-only differences, and empty outputs.
- No representative corpus has been independently annotated or scored. No provider/model/profile pair is qualified or enabled; specialist routing remains fail-closed.

**Verification:** Exact-head backend, Android, Rust, and CodeQL workflows are running for this implementation batch. No live provider or physical-device acceptance is claimed.


### DOCX/PPTX parser hardening continuation — 2026-12-19

- Require canonical WordprocessingML namespaces for DOCX paragraphs/text and DrawingML namespaces for PPTX slide paragraphs/text. Foreign extension elements with matching local tag names are not treated as document content.
- Increment the built-in OOXML handler version to 4 and Android embedded-image OOXML handler version to 5 so derived output is not reused across the parser-semantic change.
- Add deterministic tests for stable DOCX body/footnote/endnote/header/footer ordering and package-part provenance; malformed later parts preserve earlier blocks but return PARTIAL.
- Add adversarial tests for archive-entry count, selected-XML bytes, XML nesting depth, output-record limits, UTF-16 DOCTYPE declarations, and ignored external relationships.
- These tests cover parser contracts and fail-closed resource behavior. They do not establish complete Office compatibility or OCR quality.

**Verification:** Implementation and tests are committed to PR #132. Exact-head Android build, unit tests, instrumentation tests, backend, Rust, and CodeQL checks have not yet completed for the final batch head. Do not mark DOCX acceptance complete until exact-head CI passes and the remaining physical-device requirements are reviewed.


### Chart/diagram corpus validation foundation — 2026-12-19

- Add a fact-annotation record contract for separate chart and diagram profiles.
- Require each case to bind to an image SHA-256 digest and at least two distinct annotator IDs.
- Compute the image digest from the exact non-empty image bytes; include it in the stable corpus fingerprint.
- Use unanimous annotation facts as the reference set. Require a distinct adjudicator and explicit final facts when annotators disagree.
- Add a stable corpus fingerprint over image digests, profile, annotation identities, labels, and adjudication metadata.
- Prevent fact-profile evaluation evidence from being qualified using unannotated EvaluationCase values. The evaluation pipeline requires image-bound cases produced under the annotation contract.
- Add tests for consensus, adjudication, duplicate annotator IDs, missing predictions, invalid image digests, blank facts, stable fingerprints, and fail-closed evidence validation.

**Boundary:** This validates corpus structure and provenance metadata. It cannot prove annotator independence or create representative image data. Actual chart and diagram collection, independent annotation, adjudication, and exact-model evaluation remain open. The evaluator version is now visual-evaluator-v3; no specialist model is qualified or enabled by this work.


**Verification evidence (2026-12-19):** The exact PR head passed Build Debug APK, Backend Service, Rust Backend, and CodeQL Advanced. The Android workflow ran lint, unit tests, connected instrumentation tests, RaTeX native packaging verification, APK build, and signature verification. The final Android test-only commit triggered instrumentation execution. Focused source/dependency inspection found no retired parser registrations in either platform registry, no retired parser dependencies in Gradle catalogs/build files, and no jsoup notice. The README's obsolete capability list was corrected. This is CI and source inspection evidence; physical-device, real-provider, and cloud/local SAF acceptance remain separate.

### PDF equation-candidate heuristic regression update — 2026-12-20

- Reduced false positives where inline notation appears inside natural-language PDF lines. A conservative prose guard now keeps these lines in ordinary text blocks rather than relabeling an entire sentence as an equation candidate.
- Expanded supported mathematical glyphs for common intersection and dot-product notation.
- Added 40 labeled selectable-page-text regression fixtures (20 candidate lines and 20 prose/identifier lines) with explicit precision and recall assertions, plus direct inline-math-in-prose regressions.
- The fixture set is synthetic extracted-line test data. It is not a representative or independently labeled PDF corpus, and its perfect fixture score is not PDF extraction acceptance evidence. Real PDF corpus evaluation, candidate precision/recall review, scanned/handwritten recognition, and provider/device acceptance remain open.


### Run-scoped local mutation before-images — 2026-12-20

- Extended encrypted execution-step payloads with an immutable, bounded mutation before-image. It is stored inside the existing AES-GCM authenticated payload; no plaintext schema column or database migration is introduced.
- Added a journal operation that accepts a before-image only while its step is EXECUTING, is idempotent for the exact same image, and rejects conflicting or late replacement.
- The shared tool identity now exposes a journal callback. The project task status tool records its prior status, completion timestamp, and revision before applying the idempotent status mutation. The orchestrator reloads the checkpoint before terminal persistence so it cannot overwrite the recorded before-image with a stale in-memory copy.
- Added transition, orchestrator-ordering, and Android Room encryption/round-trip tests. CI verification is pending for the resulting head.
- This is the first supported local mutation before-image, not a complete undo system. User-visible mutation history, guarded undo, broader resource coverage, and physical process-kill recovery remain open.


### Run-scoped local mutation before-images — exact-head verification (2026-12-21)

- The first Android run after adding the ordering and journal-write-failure regression tests exposed a test-fixture compile error: the new `ProjectTask` fixture omitted its required `title` argument.
- Added the missing fixture title in commit `e98069a1a4a20e592dab0b658caf1cbb41b0c729`. No production behavior or test assertion was weakened.
- All four required PR workflows passed on exact head `e98069a1a4a20e592dab0b658caf1cbb41b0c729`: Build Debug APK, Backend Service, Rust Backend, and CodeQL Advanced.
- The Android workflow passed lint, unit tests, Android 17 API 37.2 instrumentation, APK packaging, signature verification, and artifact upload.
- This verifies the regression tests and CI path on this commit only. It does not establish physical-device process-kill recovery, complete undo, or before-image coverage for other mutation families.


### Durable vault note creation — adapter receipt lifecycle (2026-12-21)

- Added a typed `VaultCreateResult` and `VaultRepository.createMarkdownIdempotently` contract. The default implementation is explicitly `Unsupported`; callers cannot silently fall back to ordinary creation.
- Converted `vault.note.create` to `AssistantDurableAsyncToolHandler`. The ordinary execution entry point returns `DurableExecutionUnsupported`; the durable path passes the stable execution idempotency key to the repository and preserves exact-call confirmation and current vault permission checks.
- Added an encrypted receipt state machine using the existing Android Keystore/AES-GCM/AtomicFile receipt store:
  - `PREPARED`: exact tree, parent/name identity, and content digest are durably bound before provider creation.
  - `CREATING`: persisted immediately before calling SAF `createDocument`. If the provider may have committed but the response/document ID is lost, the adapter returns `OutcomeUnknown`; retries do not create another document.
  - `CREATED`: the opaque provider document ID is persisted before content is written. A retry can resume only when the exact original empty content is still present; conflicting bytes are preserved.
  - `VERIFIED`: exact content digest and provider document identity are confirmed. Duplicate delivery returns the same document receipt.
- Same-key/different-request or existing-name collisions return a conflict. The durable path does not delete uncertain provider content or use ordinary creation as a fallback.
- Added Android instrumentation coverage for duplicate delivery, same-key/different-content conflict, lost provider response after create, interrupted content write and safe recovery, and existing-name collision. Added handler-level coverage proving the stable identity reaches the durable adapter and ordinary creation is not called. Extended encrypted receipt lifecycle coverage.
- **Important limitation:** if the provider commits creation but Irminsul loses the provider document ID before it can persist `CREATED`, the outcome remains unknown even if a matching name later appears. This is deliberate: SAF listing/name/content equality is not proof of document identity. The user must inspect that state; the adapter will not create a duplicate.
- **Exact-head verification (2026-12-21):** Commit `7abd09d65c325025be44ff5811e3d13bcfdbf291` passed all four required PR workflows: Build Debug APK, Backend Service, Rust Backend, and CodeQL Advanced. The Android job passed lint, unit tests, Android 17 API 37.2 instrumentation tests, APK packaging, signature verification, and artifact upload. The first Android run exposed a journal read-validation omission for terminal `CONFLICT` receipts; the allowlist was corrected without weakening tests, and the full exact-head Android suite then passed. The uploaded Debug APK artifact is `irminsul-debug-v1.0.0-dev.4663-vc4665` (artifact ID `17409721466`, SHA-256 `7d849944f5448a5ea95823a08b67c002e33f175ef79ed0e8c661b38657c93db9`). This is CI/emulator evidence only. No local Gradle execution, physical SAF acceptance, cloud-backed provider acceptance, or physical process-kill acceptance is claimed.


## Milestone 95 — Full-snapshot CAS for encrypted execution checkpoints

**Date:** 2026-12-21  
**Status:** Implemented; exact-head CI pending.

**Objective:** Prevent stale concurrent writers from replacing a newer encrypted checkpoint when both writers observe the same indexed status.

**Changes:**
- Extended `AgentDao.updateExecutionStepIfStatus` to compare the complete previously read `encryptedPayload` in addition to step identity, run identity, idempotency key, and status.
- Updated `RoomAgentRepository.updateStep` to pass the exact encrypted snapshot it decrypted and validated.
- Strengthened the Android Room regression test to race two different mutation before-images from the same `EXECUTING` snapshot. The first update must win; the stale second update must affect zero rows.
- Kept the encrypted payload as the compare token. No plaintext field, schema change, or migration was added.

**Verification:**
- Source and test changes were committed to the existing PR #132 branch.
- Android instrumentation and the required CI workflows are pending on the latest exact head. No local Gradle or device test is claimed.

**Verification (2026-12-22):**
- Exact PR head `b371e9f0b84648655925199c29c9ee931978392b` passed all four required workflows:
  - Build Debug APK — [50896610291](https://github.com/berao609/Irminsul/actions/runs/50896610291)
  - Backend Service — [50896610352](https://github.com/berao609/Irminsul/actions/runs/50896610352)
  - Rust Backend — [50896610206](https://github.com/berao609/Irminsul/actions/runs/50896610206)
  - CodeQL Advanced — [50896610326](https://github.com/berao609/Irminsul/actions/runs/50896610326)
- These results verify the committed full-snapshot checkpoint compare-and-set implementation and its Android regression coverage on this exact head. No local Gradle or physical-device test is claimed.

**Remaining:**
- Apply equivalent full-snapshot concurrency protection to other durable records only where their transition and mutation contracts require it. Agent-run transitions currently permit only status changes and terminal states are immutable; status compare-and-set remains sufficient for that contract.
- Complete mutation history, guarded undo, broader effect reconciliation, and physical process-kill acceptance.


## Guarded project-task status undo — 2026-12-22

- Added the first guarded undo operation for the supported local mutation, `project.task.update_status`, through the existing shared durable capability registry.
- The undo handler validates the original run, step, call, tool name, terminal success, result identity, idempotency key, complete encrypted before-image, original arguments, resource identity, and recorded post-mutation revision before requesting restoration.
- Restoration compares the complete decrypted task snapshot and exact encrypted payload/revision. Room commits the undo receipt and compare-and-swap restoration in one transaction; a failed CAS rolls back the receipt. Intervening edits, missing receipts, malformed history, and mismatched identities fail without changing the task.
- Undo has a separate stable idempotency key and an encrypted request fingerprint. Exact duplicate delivery returns the existing receipt; reuse of the key for different content is rejected. The undo itself records its own before-image before applying the restore.
- Added handler-level tests for complete identity-bound history, missing/mismatched history, duplicate delivery, and intervening edits. Added Room instrumentation tests for exact-state restoration, idempotency, missing original receipt, intervening edits, and receipt rollback on failed encrypted-snapshot CAS.
- Database migration 10→11 adds the undo receipt table without destructive migration or plaintext task snapshots.
- **Exact-head CI:** PR head `6723c70318089a776646b97f3f5740efe3bfc6c6` passed all four required workflows on 2026-12-22:
  - Build Debug APK — [51023542270](https://github.com/berao609/Irminsul/actions/runs/51023542270)
  - Backend Service — [51023542260](https://github.com/berao609/Irminsul/actions/runs/51023542260)
  - Rust Backend — [51023542305](https://github.com/berao609/Irminsul/actions/runs/51023542305)
  - CodeQL Advanced — [51023542216](https://github.com/berao609/Irminsul/actions/runs/51023542216)
- This is GitHub Actions Android/emulator, backend, Rust, and static-analysis evidence only. No local Gradle execution, physical-device process-kill recovery, physical SAF/cloud-provider acceptance, or live MCP/provider acceptance is claimed.
- **Scope boundary:** guarded undo currently covers project-task status updates only. It does not claim to undo project/task creation, task edits/deletion, vault/provider effects, or other external side effects. Those require their own before-image, receipt, conflict, and recovery contracts.

## Math-recognition evaluation foundation — 2026-12-23

- Added a deterministic labelled-corpus evaluator for printed mathematical equations and handwritten mathematics. It reports exact-transcription rate, Unicode-code-point character error rate, abstentions, and separate metrics per recognition profile. Added profile-specific acceptance thresholds for minimum sample count, exact-match rate, character error rate, and abstention rate; printed qualification cannot qualify handwritten mathematics. Metrics are also isolated by an explicit recognizer identity (provider/model/version) so predictions from different candidates cannot be pooled to inflate a score.
- Normalization removes whitespace only; operators, grouping, scripts, combining marks, and symbol order remain part of the score. Missing predictions count as abstentions and incur a full reference-length edit penalty rather than disappearing from the denominator.
- Added unit coverage for printed/handwritten profile separation, exact and imperfect LaTeX transcription, explicit abstention, Unicode combining marks, operator substitutions, empty corpora, duplicate case IDs, and rejection of non-math profiles.
- Strengthened visual-analysis execution coverage: a model with generic image input plus printed-math/LaTeX capability, but without explicit handwriting and handwritten-mathematics capability, is rejected before consent consumption and before provider dispatch.
- **Capability status remains fail-closed:** the built-in OpenRouter model declarations still advertise general image input only. No model is promoted to mathematical or handwritten-mathematics support by this batch. No real provider accuracy, corpus precision/recall, or model qualification is claimed.
- **Verification:** implementation and regression tests are committed to PR #132. Exact-head Build Debug APK, Backend Service, Rust Backend, and CodeQL results are pending; no local Gradle or physical-device run is claimed.
- **Next:** assemble a versioned, human-verified printed/handwritten equation corpus with source-level provenance and difficulty labels; run it against candidate specialist models, publish per-profile metrics and error examples, then add only exact provider/model/profile declarations that pass the agreed acceptance threshold. Keep all unqualified models blocked.

## Held-out math corpus and persistent specialist qualification — 2026-12-23

- Kept `backend/irminsul_backend/visual_evaluation.py` as the single canonical evaluator. The Android client does not independently score, promote, or mint specialist evidence; the earlier duplicate Kotlin scoring/registration path was removed.
- Added a trusted backend registration function and offline CLI that accept the annotated `MathAnnotationRecord` corpus and exact model predictions, verify each JPEG/PNG/WebP source file against its recorded SHA-256 inside a caller-supplied images root, rebuild evaluation cases through the canonical annotation builder, fingerprint the source corpus, and run the existing v4 scoring contract. The CLI defaults to a non-mutating dry run; `--register` is required to persist passing evidence. Its integration tests cover dry-run non-mutation, image-root traversal and hash-mismatch rejection, encrypted registration, and exact-corpus revocation. A complete failed registered run revokes prior approval for that exact model/profile.
- Added encrypted SQLite persistence for exact provider/model/profile/dataset/version/fingerprint/evaluator evidence. AES-GCM additional authenticated data binds routing identity and evidence digest. Indexed metadata is cross-checked against the decrypted payload before use.
- Added an authenticated capability endpoint that returns current exact-model specialist evidence. The backend revalidates that evidence before synchronous dispatch, durable-job enqueue, and again immediately before the worker's provider call. Revoked, expired, corrupted, stale-evaluator, mismatched, or absent evidence fails closed.
- Added explicit local operator revocation CLI for one corpus release or every evidence record for an exact provider/model/profile pair. A complete, independently adjudicated rerun that fails its score gate also revokes prior approval for that exact model/profile; incomplete corpora do not. Database initialization adds the qualification table and lookup index without destructive changes.
- The Android transport now implements capability resolution by fetching the authenticated backend evidence. It verifies evaluator version, exact provider/model/profile, exact returned model identity, dataset/evidence/config digests, category coverage, profile thresholds, and expiry before enabling a specialist profile. The encrypted Room record is only an audit/cache copy; it is never used as the authority when the backend is unavailable.
- The server's existing v4 math corpus contract remains authoritative: at least 100 samples, profile score gate (printed 0.97 / handwritten 0.94), independently annotated and adjudicated image-bound labels, unique source images, and at least five examples in each of the 17 math content categories. Printed and handwritten mathematics remain separate.
- Added backend tests for full-corpus registration, exact model/profile publication, actual specialist dispatch, no-evidence denial, revocation, expiry, encrypted evidence tampering, and failed/undersized corpus rejection. Added Android tests for backend capability resolution, profile isolation, stale evidence rejection, encrypted local cache round-trip, metadata tampering, and database migration.
- **No model is qualified by this batch.** No real reviewed corpus has been imported and no candidate model has passed a live evaluation. Automated tests use synthetic fixtures to exercise the contract. The CLI verifies source image files and digests, but cannot independently establish dataset provenance, licensing, reviewer independence, or exclude synthetic data; those remain mandatory operator review responsibilities.
- **Verification:** code and tests are committed to PR #132. Exact-head CI is pending; no local Gradle, backend, or physical-device run is claimed.
- **Next:** import a lawful, independently annotated held-out corpus; run each exact OpenRouter model ID separately through the canonical v4 evaluator; review error examples; register only the model/profile pairs that pass. Keep the specialist allowlist empty until that evidence exists.

## PDF selectable-text adversarial acceptance — 2026-12-23

- Extended Android instrumentation coverage for password-protected PDFs, malformed/truncated PDF input, bounded page limits, fully consumed shared output-character budgets, and whitespace-only pages that must remain unclaimed for the existing OCR fallback.
- Password-protected documents must return the explicit `PASSWORD_PROTECTED` state with no extracted blocks or page claims. Malformed files propagate an I/O failure rather than being reported as complete. Page-limited and exhausted-output runs return `RESOURCE_LIMITED` without claiming text from unopened pages.
- Existing coverage continues to verify exact page and UTF-16 selector provenance, multi-page extraction, page/record/byte/time/output budgets, partial results, and cancellation propagation.
- The selectable-text equation segmenter remains a conservative candidate detector only. It does not claim verified math recognition or LaTeX transcription; every equation candidate carries an explicit source-verification warning.
- **Verification:** new Android instrumentation tests are committed to PR #132. Exact-head Build Debug APK and instrumentation CI are pending; no local Gradle or physical-device result is claimed.

## Plain-text encoding and malformed-input acceptance — 2026-12-23

- Extended the bounded Markdown/plain-text handler to detect and strip UTF-8 BOMs and decode BOM-marked UTF-16LE/UTF-16BE. BOM-less files remain UTF-8 by default; UTF-32 is explicitly unsupported.
- Switched to strict decoder error handling. Malformed byte sequences are never silently replaced with U+FFFD: a document with no valid text returns `FAILED`, while valid preceding lines return an explicit `PARTIAL` result with a warning.
- Preserved byte, line, output, record, and elapsed-time budgets. Bumped the text handler version so prior extraction cache entries are not reused under the changed decoding contract.
- Added tests for UTF-8 BOM removal, UTF-16LE/BE decoding, malformed UTF-8 fail-closed behavior, partial results after valid lines, UTF-32 rejection, and existing resource limits.
- **Verification:** source and tests are committed to PR #132. Exact-head Android CI is pending; no local Gradle or device result is claimed.

## Unified durable execution pipeline — implementation continuation (2026-12-23)

- Reconciled the ordinary Assistant path with the existing agent execution path. Ordinary chat already creates a system-owned AgentRun, passes its run ID into AssistantAgentOrchestrator, and uses the same AgentExecutionJournal, dispatcher, typed tool-result correlation, approval checks, and encrypted step checkpoints as autonomous agent execution. This work continues that shared path rather than introducing a parallel runner.
- Closed a fail-open configuration path: core capability mutations and MCP tools are now exposed only when the current turn has both a persisted run ID and an execution journal. If durable persistence is unavailable, these side-effecting capabilities are omitted from the provider tool registry instead of silently executing without checkpoints.
- Added an explicit AssistantReadOnlyToolHandler marker for the in-memory memory.search and knowledge.search adapters. They remain available in a journaled turn without pretending to have a replay-safe effect adapter; their persisted retry-safety remains NEVER, so interrupted reads are not replay candidates.
- Updated the Assistant service integration-test fixture to provide a fake durable run repository and journal. Added a regression test proving that core side-effecting capabilities are not offered when durable persistence is unavailable.
- Existing safeguards remain in force: step identity and idempotency key are persisted before dispatch; Room enforces unique run sequence, call identity, and idempotency key; full encrypted-payload CAS protects checkpoint updates; adapter exceptions after dispatch are represented as OUTCOME_UNKNOWN; recovery requires a current compatible local-idempotent handler, fresh authorization, and renewed exact-call approval; unknown external outcomes are not replayed.
- Verification: source and tests are committed to PR #132. Exact-head Build Debug APK, Backend Service, Rust Backend, and CodeQL are pending on the latest code-bearing head. No local Gradle, physical-device process-kill, or live MCP/provider test is claimed.
- Still open in this workstream: durable cross-worker run-owner leases/tokens and heartbeats; atomic owner-bound step sequencing across simultaneous orchestrators; end-to-end external-effect reconciliation receipts for every MCP/provider adapter; process-death and concurrent-worker acceptance on device; broader mutation journal coverage. These are not marked complete by the current code changes.

- Follow-up hardening: concurrent startup recovery now treats a failed checkpoint CAS as converged only when a fresh read proves another worker changed that exact checkpoint. It never overwrites the winner's state; an unchanged checkpoint or unreadable storage still fails the recovery pass. Added Android instrumentation coverage with two repository instances recovering the same interrupted local-idempotent step.
- Run-level outcome integrity: an Assistant provider response no longer marks its chat run COMPLETED when the execution journal contains OUTCOME_UNKNOWN, RECOVERY_PENDING, or any nonterminal checkpoint. Journal read failure also fails closed. Added an integration test proving the unknown step remains unchanged and the parent chat run is FAILED.

- Local ownership race hardening: the Assistant chat run ID is now registered in the process-local active set before the first suspending repository write. This prevents a concurrent chat start in the same process from classifying a just-created run as orphaned between the durable QUEUED/RUNNING writes. The process-local guard is not a substitute for the still-open cross-process owner lease/token and heartbeat contract.


## External-effect reconciliation outcome contract — implementation continuation (2026-12-23)

- Extended the shared durable reconciliation outcome vocabulary to distinguish confirmed success, confirmed failure, conflict, unresolved outcome, and unsupported recovery. A resource conflict is not represented as a provider failure or a successful mutation.
- Added an explicit adapter conflict result carrying the observed resource revision and a bounded reason. The recovery coordinator persists that observation as an encrypted, identity-bound receipt under the current fenced lease, then returns a conflict result without transitioning the original checkpoint to a confirmed terminal state and without replaying the mutation.
- Added regression coverage proving a conflict receipt is durable, retains its resource revision, leaves the original step OUTCOME_UNKNOWN, and does not execute the mutation.
- The Room receipt schema already stores outcomes as text, so this vocabulary extension does not require a schema migration. Existing success/failure terminal checkpoint guards remain restricted to matching confirmed receipt outcomes.
- This does not qualify physical process death, provider-specific revision semantics, append-only observation history, or live MCP reconciliation. Those remain open acceptance requirements.


## Android migration-fixture correction — 2026-12-24

- Exact-head Build Debug APK run [51559198154](https://github.com/berao609/Irminsul/actions/runs/51559198154) passed lint and unit tests but failed Android instrumentation in `KnowledgeGraphMigrationTest.migrationFromVersionTwoPreservesExistingEncryptedData`.
- Root cause: the version-2 fixture registered migrations only through 15→16 while the current Room schema is version 18. The production migration path itself is present and the repository database factory registers 16→17 and 17→18.
- Updated the legacy fixture to register those two existing production migrations. No schema, production migration, data, or test assertion was weakened.
- Fix commit: `c419e47870018f7b4136e1a5d4670c226038c96b`. Exact-head CI has been requested by the branch push; no result is claimed until GitHub reports runs for this SHA.
- The failure correction does not change Priority 1 Library-to-Assistant scope or the PR merge freeze.


## DOCX citation-location clarity — implementation slice (2026-12-28)

- Added strict parsing for the extractor's canonical DOCX package selectors. The Library now labels main-document paragraphs, table/row/cell coordinates, equations, footnotes, endnotes, headers, and footers in readable form.
- The exact package selector remains visible as structured location metadata. The UI states that Android document providers do not offer a reliable paragraph-level deep link; users can open the original DOCX and inspect the displayed coordinates.
- Malformed, non-canonical, zero-indexed, and unsupported selectors are not interpreted as valid locations. Unrecognized selectors remain available as raw provenance text.
- Added unit tests for paragraph, table-cell, equation, package-part, and malformed-selector cases.
- Commit: `c0796dd2b2f3f63a1834f3ff39ceaf8ed6a20fe5`. Exact-head Build Debug APK, Backend Service, Rust Backend, and CodeQL are pending. This is source-location clarity, not original-viewer deep-link acceptance.
- Still open: actual DOCX viewer integration or provider-specific deep linking, saved-answer reopening through the full UI, process-restart acceptance, and physical Android/SAF qualification.

- Follow-up regression: the encrypted Room Library journey now reopens a DOCX citation after database/repository recreation, checks the exact passage identity, and compares its saved source revision, page, and package selector. This remains test evidence for the persistence boundary, not physical SAF acceptance.
- Test commit: `a62b55c42e33569242d3228c35df3f718be9ad1e`. Exact-head CI remains pending.


## Library source-preview process restoration — implementation slice (2026-12-28)

- The open imported-document ID and highlighted passage ordinal now use saveable Compose state. The screen restores stable identities, then reloads the authoritative encrypted Library record; it does not serialize document content into saved UI state.
- Added a Compose state-restoration instrumentation test for a selected document/passage pair and the empty initial state.
- Commit: `7f9216a115a9770c6457060598fe433bd1e87c3b`. Exact-head Android and CodeQL verification is pending.
- This covers saved-instance-state restoration in the Compose test harness. It does not prove an actual OS process-kill/relaunch on physical hardware. Full physical process recreation, SAF/provider continuity, and original DOCX viewer deep-linking remain open.


## Android instrumentation compile correction and saved-answer reopen journey — 2026-12-28

- Exact-head Build Debug APK on `4032ffaa74baf40b6ffd06e2d075971f3f030e3f` passed Android Lint and unit tests but failed before instrumentation execution because `VaultNoteEditingJourneyTest` used `assertTrue` without importing it. Kotlin also reported a cascading generic type-inference error at the test function boundary.
- Added the missing JUnit assertion import. No assertion, test condition, production behavior, or workflow gate was removed or weakened.
- Follow-up Library workflow coverage now opens a persisted Assistant-generated Markdown answer through the production `VaultViewModel.openNote` path, resolves the exact imported document and passage, and checks the save-time/current revision match plus page and selector provenance.
- Commits: `1ce4473b84dc1d93293900e3d032cd8061f83075` (compile correction) and `0fa9f7978db9d14e59ecd58ade2ee077af7401a6` (saved-answer reopen regression).
- Exact-head Android, CodeQL, Backend Service, and Rust Backend verification for the latest code is pending. The earlier failing instrumentation run is not counted as a pass. Physical process-kill, SAF/provider, and live model/provider acceptance remain outstanding.


## Vault open-note restoration across saved-instance-state recreation — 2026-12-28

- Added saveable vault-note identity (provider document ID, exact relative path, and vault tree URI); note bodies and revisions are never copied into UI saved state.
- On restoration, the Vault screen waits for the selected vault listing to settle, requires an exact identity match, then reopens through `VaultViewModel.openNote` so the provider revision and content are re-read. Existing encrypted offline-copy fallback remains guarded by the ViewModel.
- Closing a note or switching vaults clears the saved identity. A healthy provider listing that no longer contains the exact file clears the stale identity rather than rebinding it to a renamed/replacement file. Provider-unavailable state does not silently discard the identity.
- Added Compose saved-instance-state restoration regressions for same-vault exact reopen identity, different-vault isolation, missing/renamed provider files, and explicit close.
- This is saved-instance-state restoration coverage, not proof of OS process-kill/relaunch acceptance on a physical Android device. The physical acceptance checkbox remains open.


## Recovery-time core capability revocation regression — 2026-12-28

- Added an integration regression that seeds an interrupted, owner-fenced `project.create` checkpoint, starts explicit recovery, revokes the core capability while fresh approval is being collected, and then returns an approval for the exact original call.
- The recovery dispatch must re-check the current grant at the effect boundary; the project must remain absent and the checkpoint must become FAILED rather than execute under the stale grant snapshot.
- Updated the test journal's lease fake to permit takeover only for the same terminal run states accepted by the production recovery coordinator (`FAILED`, `INTERRUPTED`, `LEASE_EXPIRED`), while retaining fencing and expiry checks.
- Existing coordinator coverage still exercises provider authorization revocation at the final dispatch boundary. This new test covers the production service's guarded core-capability wrapper on the recovery path.
- Commit sequence: `ca9b5a5`, `bfe67b7`, `f251a32`. Exact-head Android unit and instrumentation verification is pending; no test pass is claimed.


## Provider identity revalidation at external-effect recovery boundaries — 2026-12-28

- Found a recovery-time authorization gap: provider configuration/credential generation was checked on entry to `reconcileUnknownEffect`, but could change while the run lease was being acquired or while the adapter observation was in flight.
- Added fail-closed revalidation immediately before adapter observation and again before accepting/persisting its result. If the provider identity changes during the read-only observation, no reconciliation receipt is written and the original checkpoint remains `OUTCOME_UNKNOWN`.
- Provider identity lookup exceptions now become a blocked recovery result; coroutine cancellation still propagates. No adapter observation is attempted when the identity cannot be verified.
- Added regressions for revocation before adapter dispatch, identity change during observation, and credential-store lookup failure.
- Implementation commit: `d77a1674e9dd525c10f740f9e82c326fe034fbda`; regression tests: `4f057d41009e48a7e57ec832ff0dfbd9eeba3e14`. Exact-head CI pending.


## Owner-fenced recovery of orphan queued Assistant runs — 2026-12-28

- The owner-bound write audit found one unowned production mutation: startup recovery directly changed an orphan `QUEUED` chat run to `INTERRUPTED` through `AgentRepository.updateRun`.
- Changed queued-run recovery to claim the persisted fencing lease and finalize through `updateRunOwned`. If another process still owns the queued run, this process leaves it untouched.
- Extended the Room DAO/repository lease admission and renewal predicates to include `QUEUED` runs; terminal finalization accepts only `QUEUED` or `RUNNING` current states and still atomically releases terminal ownership. Step creation and external-effect receipt writes remain restricted to their existing active/recovery states.
- Added service-level coverage that an orphan queued run is interrupted through the owner-bound repository, plus a real Room instrumentation test proving queued lease claim, fenced terminalization, and lease release.
- Commits: `4109ded`, `b071167`, `84c6757`, `7f7e2b5`, `296cadf`, `4026641`, `815d01c`, `8166cff`. Exact-head Android and CodeQL verification pending.


- Follow-up audit found the same queued-run unowned update in `AgentViewModel.refresh`. The workspace now also claims the persisted owner lease before interrupting a queued run and leaves it untouched when owner-fenced recovery is unavailable. Added a ViewModel regression and extended its fake journal to model queued lease takeover.
- Additional commits: `b113f46`, `9edcaa5`, `305cf1e`. This closes the two identified queued-run startup paths; the broader owner-bound write audit remains in progress.


- Removed the remaining `AgentViewModel.runAgent` terminal-state fallback to unowned `AgentRepository.updateRun`. If a repository cannot provide owner-fenced finalization, the terminal update now fails closed rather than bypassing ownership. Commit: `aa94d1faae42b4bfc4a57d355b1acddfb83d30ba`.


## Reconciliation authorization revocation race — 2026-12-28

- Closed a late-revocation gap in `AssistantRecoveredExecutionCoordinator.reconcileUnknownEffect`: after the adapter returns an observation and provider/credential identity is revalidated, current authorization is checked again before the observation can be persisted or accepted.
- A grant revoked while the adapter is waiting now leaves the checkpoint `OUTCOME_UNKNOWN`, writes no reconciliation receipt, and never replays the external mutation.
- Added a regression that revokes authorization specifically at the post-observation boundary and asserts no receipt or terminal confirmation is committed.
- This is domain-level race coverage; it does not replace physical-device or real-provider qualification.
- Commits: `d3cb0551954d4d7875efa9c06e04c13880d85933`, `567b36667b0ec1fef9fb694e2f795c613072d7c9`.


- Tightened the second boundary as well: authorization is checked again immediately before an observation receipt (new or previously persisted) can advance an `OUTCOME_UNKNOWN` checkpoint. If authorization is revoked after receipt persistence, the receipt remains durable but the checkpoint stays unknown; after authorization is restored, the same receipt can be accepted without repeating the adapter observation.
- Added a second adversarial regression for revocation between receipt persistence and checkpoint confirmation, including authorized receipt reuse with no second adapter call.
- Follow-up commits: `a9f45d83d3ae863311fdbe146195ce82711b0428`, `4e1c3b336ba9f9e6e8005cc57e1aa510d97079c9`, `e42c9be783636f1ae58ade71c576d5e244549cce`.


## Closed-loop verification for canonical task mutations — 2026-12-28

- `project.task.update_status` now reads the canonical task after the idempotent repository mutation and compares the complete `ProjectTask` value with the expected postcondition. A failed read or mismatch returns `OUTCOME_UNKNOWN`; it never claims success from the write acknowledgement alone.
- `project.task.undo_status` now performs the same exact canonical-state verification after both a new undo and an already-applied receipt. A missing/mismatched postcondition remains uncertain rather than falsely reporting restoration.
- Added regressions for task-update postcondition mismatch, post-write read failure, and stale canonical state after an undo commit. Existing successful CAS/undo paths remain asserted.
- These are repository-level closed-loop regressions; they do not replace physical-provider qualification.
- Commits: `9ae5763116860b0d148feaace5b0593cd9fd7e95`, `7da50713d3031778723bf4cdca6c77ecdc805a55`, `d093d1c02b5073d817c9640530b452f32dd55705`, `efcfa8d72537b863b025d339d7a0e55deaed3076`.


- Extended closed-loop verification to stable-ID local creates (candidate memory, proposed graph entity, project, and project task). The shared idempotency helper now always reads back the canonical record after a normal write or an ambiguous write exception, compares its operation identity, and distinguishes verified success, identity conflict, and `OUTCOME_UNKNOWN`. A missing/unreadable post-write record can no longer be reported as success.
- Added a regression where task creation commits but the canonical readback is missing; the tool reports `OUTCOME_UNKNOWN` while retaining the original idempotency identity.
- Commits: `292f4eb2e06badf51547c1fa06fa1e3c73979f2c`, `dedc00136e451cb50f985927d66a79f98546c193`.

- Added the complementary ambiguous-write regression: when a task-create repository call throws after the canonical row was committed, the stable-ID readback proves the exact operation and safely returns the original success without creating a duplicate. Commit: `9c6916c744a6b3c2ef198917a5cb1b913c078fef`.


## MCP server configuration revocation at the effect boundary — 2026-12-28

- Found that MCP tool registrations were guarded by live capability grants but did not revalidate the exact server configuration after discovery. A server disabled, removed, or replaced during a turn could therefore remain callable through a stale registration.
- Added `AssistantMcpServerRepository.withActiveConfiguration` and an Android SharedPreferences implementation that serializes admission with save/delete. Exact endpoint, credential reference, enabled state, display name, and server ID must still match; a change blocks new admission.
- MCP execution (durable and non-durable) and reconciliation now hold exact server-configuration admission together with the capability grant across the effect. A removal/replacement waits for an already-admitted call to finish; after the change completes, no further calls are admitted.
- Added Assistant integration coverage for disabling a server after tool discovery but before dispatch, plus Android repository tests for disabled/replaced/removed configurations and concurrent removal waiting for an admitted call.
- Commits: `2d9019a8b2b02b3729e6f9daa045b8dee4fbeb32`, `f3298dd5b657b8a73cf3e17a51d89a6a9ad12823`, `07436eb6a6329df30615c4874892e3cbde256eb2`, `cd3c7c1d59845c6ff06b2cfd4c5aed7763f77545`, `e927c8e3362cb2b69fb904f9394093049fb5ae35`, `6aa9bd5a670e5240fc0c714da00d5c9a1b9cfb40`.

- Added a ViewModel regression for same-reference MCP bearer-token replacement: it cancels the active Assistant turn, disconnects the prior transport session, stores the replacement in the protected credential-store seam, and preserves only the opaque reference in server configuration. Commit: `def3afd635beb61f9c93d166a00088cefc93fbc2`.


## Owner-fenced ordinary Assistant run lifecycle — 2026-12-28

- Removed the unowned `QUEUED → RUNNING` transition in ordinary Assistant chat. A run is created only as `QUEUED`, then this process claims a fencing lease and commits `RUNNING` through `updateRunOwned` before provider dispatch.
- Passed that exact preclaimed lease into `AssistantAgentOrchestrator`; it verifies the lease is still current rather than attempting a second claim. The same lease is handed back to lifecycle finalization.
- Removed the unowned terminal-write fallback. Run finalization now requires a current persisted lease; cancellation/error recovery reuses a still-current lease or claims a new one before recovering steps and terminalizing.
- If the ownership contract is unavailable, ordinary chat remains tool-free rather than creating an unowned durable run.
- Added an integration assertion that the RUNNING transition is owner-fenced before the first provider request and the terminal transition is also owner-fenced. Updated the fake ownership repository to retain nonterminal leases.
- Commits: `8b665ec97fd87c5dcdd42befac67855d3ed33f54`, `ca99a4a7b0317cb7c2c9e054fd9219b586a94bc5`, `69fe6002e476972568c8ebe4e32f361031aa4c88`, `4027ce40ffc1378feef04420ae5a4c4bc02e4b6c`, `52ef8fa972d8b2296e99055cd84fd6b0225058d7`, `3089de3551ae1f92206595a7ea4d000e47a7db31`, `46f27a555f195c6da487580ee12a5cb7ec1c4abc`.

- The production Room adapter initially rejected this newly fenced start transition because `updateRunOwned` only accepted terminal targets despite the DAO already exposing an owner-fenced nonterminal CAS. Fixed the repository to permit only `QUEUED → RUNNING` through `updateRunIfStatusOwned` (retaining the lease), while terminal transitions still use the atomic finalize-and-release transaction. Added a Room instrumentation regression that proves the lease remains current after start, unowned writes are rejected, and terminal commit releases ownership. Commits: `7b8b913b57b76ec4f4b951e570de5e9644be7308`, `f67b4a28f7b9955bdd0ab5c9f793195ec5da0bb9`.


- Continued the ownership audit into the separate user-configurable Agent path and found the same unowned `QUEUED → RUNNING` transition in `AgentViewModel.runAgent`. Removed it; `AssistantAgentOrchestrator` now claims/validates the lease and owner-fences the queued start before provider dispatch. The AgentViewModel fallback also performs its own queued-to-running transition under a lease before a terminal write when used with a non-journaling test/service implementation.
- Extended Room ownership semantics only for the required `QUEUED → RUNNING` transition; other nonterminal transitions remain rejected. Added orchestrator coverage proving queued runs are running under an active lease before the provider loop, and AgentViewModel coverage for the fenced fallback lifecycle.
- Commits: `860755b4126f1cea18b42852f00dc508206b362f`, `ef4d23c67e7feb3e5fe6d284ede4cfac11a1e408`, `310afc1f4ef631c55261062a3ff6adb94c663c67`, `d61c3e444ea9604ec2d94e03fdeaae140e691a83`, `16e8329ce300738a542d0579ec5600b925778d32`, `4ca09538bf5cb8af782e997fb0216a5e77935794`.


## Exact adapter identity and restart-safe MCP receipt reconciliation — 2026-12-28

- Local-idempotent recovery now requires the same persisted adapter ID, adapter version, canonical argument hash, and resource identity. A changed handler version or target/resource identity blocks replay before approval is requested. All six built-in local mutation handlers now publish explicit stable adapter IDs and version `2`.
- Extended the execution identity passed to handlers with the canonical argument hash and original provider configuration/credential-generation references, so adapters never need to reconstruct those from untrusted response content.
- Wired an explicit `AssistantMcpDurableToolInvoker` through MCP tool registration when a concrete transport implements it. The adapter contract now requires a stable adapter ID/version, stable resource identity that includes endpoint and credential generation, server-enforced idempotency or queryable receipt guarantees, and read-only receipt lookup by durable identity (no raw arguments).
- `McpRemoteToolHandler` now exposes process-restart reconciliation only for `SERVER_QUERYABLE_RECEIPT`. Completed receipts become bounded confirmed success; authoritative not-applied receipts become confirmed failure; in-progress/unknown/malformed receipts remain `OUTCOME_UNKNOWN`. `SERVER_ENFORCED_IDEMPOTENCY_KEY` uses the exact same persisted key only for interrupted execution recovery. No generic MCP replay was added.
- Before querying a receipt, the dispatcher re-decodes canonical arguments and recomputes the current adapter resource hash. Endpoint/credential-generation/resource changes therefore reject stale receipt lookup. The adapter receives argument/resource hashes and provider identity, not raw arguments.
- Added tests for process-restart receipt lookup without replay, stale receipt rejection after credential/resource rotation, immediate timeout reconciliation, unknown receipts, and local adapter-version mismatch blocking recovery.
- Qualification boundary: the app's current OkHttp MCP transport does not implement `AssistantMcpDurableToolInvoker`; it remains non-durable and side-effecting calls stay blocked. These tests qualify the contract with deterministic fakes, not a real external MCP server. A real server-specific adapter and end-to-end qualification remain open.
- Commits: `795e2cf421f9ecc416040c5db5f069a5d4d54daf`, `4de72dc9ad3ef4f0407ae316ae566a133b1e9d7f`, `a494578b25d9388eae49d3d9e551da1715d35e5d`, `e1335ee3ba7ba25072689d29514b5bec3ae2c2a6`, `d3042868faa4b3b0824c71058745b82664bce9c2`, `9ed2cde28818e5e49cd15ce077ed220ea13dad1e`, `fc7c894108c5215919a54f676343fcaed17ad315`, `9f0443f1555e485c04d8bd326b8a28aacf82fd54`, `c5d37af0f1e0d77d65b23626e0453b6967ab7ab5`, `6a991e84afcd3205bc76754cbf1339098dc5b17d`, `a71a58363379236e84b59e18147aa0d511fadb8e`, `5bb74469534bbd6581a44382e7fb0b85fa8f6347`, `eb56f3777b5c26a9e5e40c9bad9593f856eca31d`, `d93a74f3f502b62c1bab552d70ffbf293fcb7ac4`, `5a87e7ed47c5b2d9ecd7ed3063ceb08e29a6aa8a`, `1ed026a0864414439d92e941f5dcb756a7652b24`, `2db3f0d44ea1471a1e491c8f362591873ce2b271`, `2e7877fb86dc7c2c9723dc7241f30f7a164115b1`, `e9f4436c19e6eecfcaa22a7972e804d23a1ce45c`, `6bde44085b08545afce6872d8fcbfd70f74d0fdd`, `0135f3224c76224167bd19d566808fde3a3de57a`.

- Tightened the MCP contract further: every durable guarantee (including server-enforced idempotency) must provide a stable resource identity that binds endpoint, target, and credential generation. The handler verifies both argument and resource hashes before the first call; replay compatibility re-computes that resource hash before allowing a same-key retry. Added a regression proving resource/credential rotation blocks idempotent replay as well as receipt lookup. Commits: `838d3cbce64429a61e0386fab9cebf88dc778aa7`, `e3d500bdf0b8c8badeb8f57ca4f6173978817dd6`, `52ccc2e0ead7f177f0948097b3aa6fac7c8647fd`, `4323426125c56151de3e74783e71cdb2dfff5bc6`.

- Added a real `VaultScreen` Compose instrumentation journey for a saved Assistant answer: open the note from the Library list, recreate the ViewModel while restoring Compose saved state, and verify the UI reopens the exact provider document and re-reads its content rather than restoring a stale body snapshot. This is saved-instance-state/ViewModel recreation coverage, not physical OS process-kill evidence. Commit: `deae60a06325b5b80c2975b760f1c1a349e551d0`, assertion cleanup `43aaee5ede673f43f14775dde3e22b87fb38d836`.


## Android CI timeout guardrails — 2026-12-29

- Added a generous 240-minute job-level timeout to the Debug APK workflow so emulator startup or other hung steps cannot occupy a runner indefinitely.
- Added a dedicated 180-minute timeout around the complete `connectedDebugAndroidTest` Gradle invocation, with a five-minute TERM-to-KILL grace period. This allows unusually slow TCG/software-emulated runs while preserving every instrumentation test and assertion.
- The one-hour job-level reserve allows the workflow to finish diagnostics and proceed through APK build, signature verification, and artifact upload after a slow test run. A timeout remains a visible failed validation through the existing result aggregator; it is not treated as success or skipped.
- Existing in-flight runs retain their original workflow definition; these limits apply to subsequent runs.
- Commit: `61b8fc41b1e396e6f33151db22cf8722eacd6493`.


## Recovery authorization and vault mutation receipt integrity — 2026-12-30

- Recovery now has explicit regression coverage for capability revocation while fresh approval is pending and at the final pre-dispatch boundary. Both cases must cancel the checkpoint and prevent the adapter from running.
- The encrypted vault mutation journal now binds each idempotency key to one tree, document identity, expected/replacement revisions, and resource identity. Receipt states advance only through supported monotonic transitions; verified and conflict outcomes cannot be rewritten.
- The create flow permits the documented `PENDING` to provider document-ID transition only when a `CREATING` receipt advances to `CREATED` or `CONFLICT`. Other document identity changes fail closed.
- Receipt metadata has explicit bounds for idempotency keys, provider identities, and encrypted payload size. Oversized records fail before writing.
- Added Android instrumentation regressions for receipt rollback, resource/document rebinding, create-conflict transitions, and oversized metadata. Added recovery tests for capability revocation during approval and at the final pre-dispatch boundary.
- Provider fallback and rollback paths now propagate coroutine cancellation. Folder cleanup after cancellation runs in a non-cancellable section; note-create cleanup remains best effort before the original cancellation is rethrown.
- SAF create calls also propagate cancellation instead of converting it to a provider failure. Regression tests cover cancellation from both metadata lookup and document creation.
- Added a regression proving cancellation during best-effort vault metadata lookup is propagated.
- The create receipt state machine now requires a real provider document ID before it can record `CREATED`, `VERIFIED`, or `CONFLICT`; only the documented `PENDING` → `CREATED/CONFLICT` transition can bind the returned provider ID.
- Implementation commits: `02f9bafe7c01d3972348a1f21ed3db3b4eda90d6`, `95b71ad77bf0da18164dee71a8dd929f1e86e339`, `9c7b5640749f836cd4ee80899db8768c3270bc4d`, `d3c415c156c766b1f774604aedfa3fc6cd4018dd`, `48c90fde03ac0ed5bd494df042ce6ef31851f667`, `6158c2bf337c72a9d488da624edb8d02d4e2cc2a`, `27c66a07c8b2086409107b1ae87339b06ff6d621`, `2541c36d1af9b4f2eb839980b599631e1f0a47e6`, `78b059fbc84577edbdf94fa10763946b5ecb8df2`, `3d71c71da84d618452819b7106c53b83de6a8952`, `e8106e932210f5cebc358ddbb704b6031a71b171`, `1092ab46ee084b0ba4926e5d3babef398fbfdf29`, `e0a4e8c0d3ec627353b9dcdc697948e240a79e50`, `cce593a3469e79e2cd26590d2ed001d46a14b4b1`, `9dc85bea486a6c0b7ea42cf9af2f1b3844cf3332`, `a980b659cc39320064d6abfdba90906091cd0692`.
- Verification: latest exact-head CI is pending/running. No local Gradle, emulator, or physical-device result is claimed.
- Remaining: execute the Android regression suite, then continue physical process-kill and real local/cloud-backed Storage Access Framework provider acceptance.

## Agent recovery cancellation propagation — 2026-12-30

- The Agent ViewModel's fallback finalization path caught all exceptions from owner-fenced recovery. This also swallowed coroutine cancellation and could continue as if recovery had failed normally.
- The fallback now rethrows cancellation and only suppresses ordinary recovery errors. It does not terminalize the run when recovery is cancelled.
- Added a regression that forces conversation finalization to fail, cancels the owner-fenced recovery step, and verifies that the run remains nonterminal and no ordinary error is reported.
- Verification baseline: exact parent head `f6150e5a11f9dcc215a0d65aaf31924b98b1c512` passed Android, Backend Service, Rust Backend, and CodeQL. Its Android job completed the ordinary instrumentation suite and the explicit process-kill setup/verification phases on the CI emulator. This is not physical-device acceptance.
- Verification for the new code head is pending. No local Gradle or physical-device result is claimed.

- Follow-up audit found two more cancellation-loss paths in the same ViewModel: recovered-step lookup ran outside its cleanup boundary, and optional history refresh used `runCatching`. Both now propagate cancellation. Recovered-step lookup is inside the `try/finally` so cancellation also clears the saving indicator. Added a regression for cancellation during the initial step lookup.
- Follow-up implementation commits: `00ec5e7`, `c78a2dd`. Exact-head CI for the resulting code and documentation commits is pending.

## Vault move recovery guard — 2026-12-30

- The Markdown move path did not inspect the encrypted write-ahead journal before changing provider location. A note with ambiguous interrupted content could therefore be moved while its recovery record remained bound to the old document identity.
- Moves now run the same exact-byte recovery check used by rename and delete before provider metadata checks or mutation. Ambiguous content remains untouched and blocks the move.
- Added an Android provider regression with an ambiguous partial revision. It verifies that the move call is never dispatched and the encrypted recovery record remains present.
- Verification for this new head is pending. No local Gradle or physical-provider result is claimed.

## Terminal ownership cleanup fencing — 2026-12-30

- The public terminal-run cleanup path reused a DAO update that cleared the owner token without checking who currently held the lease. A stale cleanup could therefore revoke a successor worker's live recovery lease after takeover.
- Separated owner-authorized terminal finalization (still atomic with run status update) from cleanup-only metadata normalization. The cleanup query now requires the ownership row to already be unowned and cannot clear a live or expired-but-not-yet-replaced token.
- Added an Android Room regression: terminalize a run with an unresolved external checkpoint, claim it with a successor worker, invoke stale terminal cleanup, and verify the successor lease remains current.
- Verification for this head is pending; no local Android instrumentation result is claimed.

## Vault provider mutation postcondition verification — 2026-12-31

- Markdown deletion now verifies both direct document metadata and the parent-folder listing after a positive delete acknowledgement. A provider that invalidates the old document URI but leaves the entry in its parent cannot cause offline-copy removal or a false success.
- Markdown moves now verify that the returned document appears in the requested destination and no longer appears in the source folder.
- Rename collision rollback now verifies both the original filename and exact content revision. A provider that changes content during rollback cannot be reported as fully restored.
- Added Android provider regressions for successful and false-positive delete acknowledgements, successful and false-positive move acknowledgements, plus content mutation during rename rollback. The test provider models the Storage Access Framework delete-call contract.
- These readbacks do not make provider operations atomic or resolve ambiguous timeouts. Unavailable providers, incomplete listings, and lost responses remain unresolved; durable rename/delete receipts and physical local/cloud provider qualification remain open.
- Verification: source, fixtures, and regression diffs reviewed. Android instrumentation and exact-head CI have not yet completed.

## Recovery dispatch capability revalidation — 2026-12-31

- Recovery and ordinary agent dispatch recheck current authorization after the dispatcher's final asynchronous target-state validation, immediately before the effect adapter. Recovery also rechecks capability and handler compatibility at that boundary.
- The final authorization call can suspend while grants or provider state change. A capability revoked during that interval previously passed the earlier check and could reach the effect driver.
- Added regressions for capability revocation during final authorization, capability revocation during final target-state validation, and authorization revocation during final target-state validation. Added an ordinary-agent dispatch regression for authorization revocation at the same boundary. Each proves the effect handler is not invoked.
- Verification: source and regression reviewed. Exact-head unit, Android, and CodeQL checks are pending; no pass is claimed for this change.

## Durable execution lease renewal propagation — 2026-12-31

- Root cause: agent, recovery-resume, and external-reconciliation heartbeats renewed the persisted Room lease but discarded the returned lease value. Subsequent owner-fenced checkpoint, before-image, receipt, and terminal writes could continue using the old heartbeat timestamp; the conversation lifecycle owner could also retain that stale lease for terminal finalization.
- The agent orchestrator and recovery coordinator now serialize heartbeat renewal with owner-bound writes, retain the newest fencing lease, and join heartbeat shutdown before releasing. Before-image recording, reconciliation receipts, checkpoint transitions, and terminal updates all use the current lease. Chat finalization propagates its own lease renewals back to the caller, so fallback recovery never relies on a stale pre-renewal lease.
- Added strict heartbeat-fenced regressions across the agent orchestrator, chat service, recovery resume, and external reconciliation. Provider/adapter waits spanning the 20-second interval verify subsequent checkpoint, before-image, receipt, and terminal writes use the refreshed lease; stale pre-renewal leases are rejected.
- Verification: implementation and regression reviewed. Exact-head Android unit/instrumentation and CodeQL checks are pending; no pass is claimed.

### Nullable lease release compilation correction — 2026-12-31

- Exact-head Android and CodeQL builds on 7d0217888b62946cfd2aa8d9180960647712858a exposed two remaining nullable-lease argument mismatches in AssistantConversationServiceImpl.
- The release variable inherited the nullable type of the acquired lease, even inside the non-null branch. The earlier closure rewrite did not establish a non-null type for the mutable local.
- Declare the lease being renewed and released as AgentRunLease inside each successful acquisition branch. Apply the same explicit type to startup recovery, which uses the same ownership lifecycle.
- Commit: 7a93695dddd220df2467aff0ff3e70340df4e21f.
- Verification: diff review confirms three type-only declarations; no ownership, renewal, or release behavior changed. Exact-head Android and CodeQL verification on this commit is pending. No compile pass is claimed.

### Recovery interruption during final authorization — 2026-12-31

- Added a regression that cancels recovery during the final authorization call after fresh approval but before effect dispatch.
- The test requires cancellation to propagate, prevents the effect handler from running, leaves the checkpoint EXECUTING for owner-fenced startup recovery, and verifies that cancellation releases the recovery lease.
- Commits: fec09c837753b0cbbcdea43565c77d5fedada05f, 51e30ce1514b2b92997d4a3969c3dd5e608e0b1f, 08f00a428463e18e5ee6eef9420da95eefc77400.
- Verification: regression source reviewed. Exact-head Android unit/instrumentation and CodeQL checks are pending; no pass is claimed.

## Exact-head CI verification — 2026-12-31

- Canonical PR #132 head at verification: `3e1f515a98355e85e43bd7db618035a0e3963563`; base `main` at `8351a318d4be91f55baa63495d529f2d2cbd8dd5`. PR remains open and Draft.
- PR-event Build Debug APK: PASS — [run 52905378169](https://github.com/berao609/Irminsul/actions/runs/52905378169).
- PR-event Backend Service: PASS — [run 52905378229](https://github.com/berao609/Irminsul/actions/runs/52905378229).
- PR-event Rust Backend: PASS — [run 52905378237](https://github.com/berao609/Irminsul/actions/runs/52905378237).
- PR-event CodeQL Advanced: PASS — [run 52905378167](https://github.com/berao609/Irminsul/actions/runs/52905378167).
- Push-event Build Debug APK: PASS — [run 52905370888](https://github.com/berao609/Irminsul/actions/runs/52905370888).
- Push-event CodeQL Advanced: PASS — [run 52905370948](https://github.com/berao609/Irminsul/actions/runs/52905370948).
- These results supersede pending verification notes for earlier heads only where they refer to the same code ancestry; the exact-head evidence above applies to `3e1f515a98355e85e43bd7db618035a0e3963563` only. Android CI/emulator coverage is not physical-device, live SAF-provider, or real MCP acceptance.
- No local Gradle execution or physical-device test was performed in this run. The process-kill acceptance executed in the Android CI environment as defined by the workflow; do not generalize that result to physical hardware.


## Durable rename and delete receipt foundation — 2027-01-01

- Extended the encrypted provider-operation receipt with an operation type, source document identity, parent document identity, target name, returned document identity, expected content revision, and provider resource-identity hash. Existing create/update receipt decoding remains backward-compatible; legacy create receipts are identified by their durable key or pending document identity.
- Added explicit destructive-operation receipt transitions: `PREPARED → DISPATCHING → ACKNOWLEDGED → VERIFIED`, with pre-dispatch `FAILED`, provider-state `CONFLICT`, and unresolved `OUTCOME_UNKNOWN` states. Operation identity and returned document identity cannot be rebound during transition.
- Added provider-neutral repository contracts for idempotent rename and delete. Android SAF implementation persists the receipt before dispatch and does not replay a rename/delete once dispatch may have occurred.
- Rename reconciliation requires the persisted provider acknowledgement, returned document identity, exact target name, exact original content revision, and destination-parent membership. When a provider changes document ID, the original ID must no longer appear in the parent.
- Delete reconciliation never treats a missing document alone as proof. It requires a durable positive provider acknowledgement plus both direct-document and parent-folder absence readbacks. A crash after the provider mutation but before acknowledgement persistence remains `OUTCOME_UNKNOWN` and is never automatically retried.
- Added instrumentation regressions for receipt persistence/state transitions, successful idempotent rename/delete retry, lost provider responses after actual rename/delete, and a false-positive delete acknowledgement. Lost-response tests assert exactly one provider dispatch and preserve the unknown result.
- This is a conservative receipt/reconciliation foundation, not a claim that SAF operations are atomic or that every provider listing is complete. Physical local SAF and cloud-backed provider qualification remains open. Destructive rename/delete are not exposed as Assistant tools; the product specification continues to prohibit agent deletion of user data.
- Source and test commits: `8e53b36ce402dfd7ddb5af8c911e782ff1286666`, `d98bbf91a6ed1f9745a4ff8f14bafc85674802e7`, `e45496990a8a427bdd41469c1a3192ef7e7e0aa8`, `7ada71c982a05cd128b8a89aed3357d38fa375bb`, `0c9cd8f34188709b74ac565e39ac8bafe965ec58`, `e1be41504bc4a25bba33bd69828f1052d61e3c9b`, `a3e107020ac927ea0f0d0afba18ba89b9d9108cc`, `ee88e1873c230a1a2835856063ad2cb27f709bf8`, `9c54999cdb7cf1b74160814ffdaa7b2dfb194ca3`, `e528e2f5d9e87ef22a496a3fe804a0851bf8e857`, `16c9939e788d627794f0fc5e33ea6ecb8e8d7e31`.
- Verification: exact-head Android instrumentation, unit tests, lint, APK packaging/signature, backend, Rust, and CodeQL are pending. No local Gradle or physical-device result is claimed.


### Durable mutation integration and crash-boundary hardening — 2027-01-01

- Routed the ordinary Vault rename/delete repository methods through the durable idempotent APIs. The UI path now derives a stable operation key from the selected tree, provider document ID, expected source revision, and requested target; the provider resource hash is revalidated against the active tree before dispatch. A vault-selection race therefore fails closed.
- Preserved the existing no-op rename behavior and exact source-revision checks. Rename and delete now repeat the source revision read immediately before dispatch and verify source-parent membership before deletion.
- Preserved rename collision rollback. If a competing target name appears during the provider operation, Irminsul attempts rollback only for that collision and verifies the original name, exact content revision, and parent listing before recording a confirmed pre-checkpoint failure. Other post-dispatch mismatches remain conflicts; no speculative rollback is attempted.
- Derived index invalidation now happens before the destructive dispatch boundary. Offline copies are retained until the provider result is verified; ambiguous outcomes do not clear the user's only saved offline copy.
- Added regressions for acknowledged rename/delete recovery after an independent readback failure. The tests verify receipt reuse and exactly one provider dispatch. Added explicit checks for persisted `OUTCOME_UNKNOWN`, original-name identity, provider result-document identity fencing, false-positive delete acknowledgements, and source revision revalidation.
- Remaining limitation: a crash after provider mutation but before the positive acknowledgement is durably recorded remains `OUTCOME_UNKNOWN`. A delete is only confirmed after a durable positive provider acknowledgement and successful direct-document plus parent-list readbacks. This is intentionally not treated as universal proof of complete SAF listings; live local/cloud provider qualification remains open.
- Additional implementation/test commits: `0a5ff5fff5320c323145194c7413a4dcdcd5fa02`, `7789c27a50ccf94c0753d7d0edfb82476434eaf7`, `4c23b0ee823e14f3cf70019974fb6f5027f3351a`, `c4c8f0f69738f70f51f53dd465fbb12c40b9a8ee`, `a52da1f5781e62fdd278713f686a3b18b3bb224a`, `0c10ac4005983e2de944bc672e076b1205687f78`, `429b657af591c13280a985d0e14d16d2744720fa`, `844bd9bc1bb8d128327c83d6bbfaa64aa7c8ccee`, `3e141bb863410752716378c1bb574ecb69ead011`, `4d740bcb01db269bb7d0c17ec37a147ff73613c6`, `ce5cd46d56d2dde7dd4a67343aa4e440ab179dcf`, `f44c4d37d38d4444f0d658cfd97c866c34264908`, `813804b753852072371befaa702339f221eb4442`, `dbd9dc3bc22c1cff00dbb89105abee9fd10d72d1`, `ce80187c3119df44ae585035f307f72f4c757073`.
- Verification: source and test diffs reviewed. Exact-head CI is not yet visible for the latest source head; no Android compile, instrumentation, CodeQL, or physical-device pass is claimed.


### Destructive receipt state-machine enforcement — 2027-01-01

- Bound the original filename and provider-returned document ID into the authenticated rename receipt. A provider result ID can be recorded once and cannot be rebound.
- Tightened receipt validation: rename receipts must bind source/target names, parent identity, and the target-name digest; delete receipts must bind the delete-operation digest and cannot carry rename-only metadata. A rename cannot transition directly from `DISPATCHING` to `VERIFIED`; the persisted positive provider acknowledgement is mandatory.
- Standard rename/delete entry points derive stable operation keys and provider resource hashes. The resource hash is checked against the currently selected tree and document ID, so a vault-selection race fails closed. Existing same-name rename remains a read-only no-op.
- Preserved the previous rename collision rollback guarantee and made it receipt-aware. The rollback must re-read and verify the original name, exact source revision, and parent listing. The regression still requires two provider rename calls (rename then rollback), the original content, and preservation of the competing external file.
- Added a second exact source-revision read immediately before rename/delete dispatch. Delete also verifies source membership in its parent folder. Derived index caches are invalidated before dispatch; offline content is removed only after verified completion.
- A delete receipt in `PREPARED` is a confirmed not-dispatched outcome; `DISPATCHING` or `OUTCOME_UNKNOWN` remains unknown; `ACKNOWLEDGED` requires independent readback before `VERIFIED`.
- Latest source/test commits: `0a5ff5fff5320c323145194c7413a4dcdcd5fa02`, `7789c27a50ccf94c0753d7d0edfb82476434eaf7`, `4c23b0ee823e14f3cf70019974fb6f5027f3351a`, `c4c8f0f69738f70f51f53dd465fbb12c40b9a8ee`, `a52da1f5781e62fdd278713f686a3b18b3bb224a`, `0c10ac4005983e2de944bc672e076b1205687f78`, `429b657af591c13280a985d0e14d16d2744720fa`, `844bd9bc1bb8d128327c83d6bbfaa64aa7c8ccee`, `3e141bb863410752716378c1bb574ecb69ead011`, `4d740bcb01db269bb7d0c17ec37a147ff73613c6`, `ce5cd46d56d2dde7dd4a67343aa4e440ab179dcf`, `f44c4d37d38d4444f0d658cfd97c866c34264908`, `813804b753852072371befaa702339f221eb4442`, `dbd9dc3bc22c1cff00dbb89105abee9fd10d72d1`, `ce80187c3119df44ae585035f307f72f4c757073`, `9e162f82f0356e21c823b50684d8c7828c73c943`, `6508bf1dd752a63ca411b70a8784775a2a6f5da6`, `b65adf84ea750c8370cbea1f80263d034ff2587b`, `d8d5e6193fed1627a71659d7c4f0169c39d54041`, `b597d61172f32bc76bfc4bd303b6bc4f9a62de58`.
- Latest source head at this update: `b597d61172f32bc76bfc4bd303b6bc4f9a62de58`. Exact-head CI results are not yet visible. No compile, instrumentation, CodeQL, or physical-device pass is claimed.


### Recovery lease timestamp fencing — 2027-01-01

- Fixed recovery cleanup paths in `AgentViewModel` and ordinary Assistant chat to release the exact latest lease returned by checkpoint recovery/heartbeat renewal, not an earlier timestamp captured before recovery.
- Recovery finalization timestamps are now clamped to the latest lease heartbeat before owner-fenced terminal writes. Release timestamps are independently clamped to that same lease's heartbeat.
- Root cause: a recovery path could renew its fencing lease while processing checkpoints, then finalize or release using an older wall-clock value. The Room repository correctly rejects a timestamp earlier than the lease heartbeat; the caller could therefore fail cleanup and leave the lease until expiry.
- Added a ViewModel regression that advances the lease heartbeat during recovery and verifies terminal finalization, cleanup, and no UI error. Tightened AgentViewModel and Assistant service test fakes to reject release timestamps earlier than the lease heartbeat.
- Commits: `dbc4d0539b65812ec5a11fa8fcf8e5dbb18facee`, `09d8c5b5a8cdbf2ffea55c70b0c44fbcefefda56`, `a258163f49560eedd30a7a862607ebf42e880bc6`, `c995380bc7de3e308febbdc1ad26b0bde99fce06`, `fb26db5bef41e04246ae13f8a13c4e5dcf39262c`, `385d2928884e07e7c6bc9b4b41b3f8cdce7d4956`, `6f7b82db476e3db0c37c459093a898ca681639ea`.
- The broader audit of every production owner-bound write and all recovery/terminal paths remains open. Exact-head CI for the combined durable-mutation and lease changes is pending; no verification result is claimed here.


### Cancelled-run external-effect reconciliation — 2027-01-01

- Root cause: user cancellation terminalized an Assistant run as `CANCELLED` while leaving any post-dispatch `OUTCOME_UNKNOWN` checkpoint intact. The recovery coordinator rejected cancelled runs, the ownership repository refused to claim them, and Room SQL rejected reconciliation receipt/checkpoint writes for them. The external effect therefore became permanently unreconcilable despite its encrypted identity-bound receipt.
- Added `CANCELLED` to the terminal run states eligible for a fenced lease only when a `RECOVERY_PENDING` or `OUTCOME_UNKNOWN` checkpoint exists. The atomic claim SQL, receipt insertion SQL, and owner-fenced checkpoint update SQL now accept the same state.
- Both local-idempotent recovery and external-effect reconciliation accept a cancelled run, while retaining current capability, provider-configuration, credential-generation, approval, resource-identity, and fencing checks. No effect is replayed merely because the run was cancelled.
- Added Room instrumentation coverage that takes a cancelled run with an unknown external effect through ownership claim, encrypted reconciliation receipt persistence, and confirmed checkpoint update. Added coordinator coverage proving a cancelled run can reconcile a confirmed external effect.
- Commits: `c1ce2bbe672fcb5e7eb22f86c728042b6ab9ab41`, `3e50c12dec37f9be9ec155f65852c3b5e886d835`, `3c5ae1859ddf91052c9a59cd6336220549f2bd5e`, `29ef28d0848376d5e6bfbc957b21e1bfbe32c754`, `2edcd79a46f2c1af0721db7fd44d854d05503150`, `888060ed249ae52f0d2ab139be484558a0b7b72a`, `e1b5b7964e6d9ea5b5fbac6dd03133f25c4573c5`.
- Verification: exact-head Android, Backend Service, Rust Backend, and CodeQL workflows are pending/in progress. No pass is claimed. Physical-device acceptance remains outstanding.


### Vault crash-boundary and error-contract qualification — 2027-01-01

- Added repository-recreation tests for a persisted `PREPARED` receipt (safe to resume) and a persisted `DISPATCHING` receipt (must remain unknown and must not dispatch). Both rename and delete are covered.
- Lost-response tests now recreate the repository before retrying. A crash after mutation but before persisted acknowledgement remains `OUTCOME_UNKNOWN`; a crash after persisted acknowledgement but before readback is reconciled through `reconcileMutation` and verified without a second provider call.
- Separated source conflicts from provider postcondition conflicts in the Vault mutation result contract. Pre-dispatch source revision changes remain `VaultConflictException`; provider acknowledgement/postcondition failures remain `VaultStorageException`. This preserves the existing caller contract while retaining explicit unknown outcomes.
- Rename receipt reconciliation reports a verified compensating rollback as a confirmed failure, not as a failure that occurred before dispatch. The receipt records the returned provider document identity and immutable source/target names.
- Added cancelled-run recovery coverage to the Room integration path: cancelled runs with unknown external effects can claim a fenced lease, persist an encrypted identity-bound reconciliation receipt, and update the checkpoint under the owner fence.
- Additional commits: `7fe9b770e7bda2304ca9651b0b971d67e4f16698`, `68d83552d581411111f159efe846848f087c1121`, `e6069a7f5bd92e0f336571984c2cdc046bdcb8ac`, `f26a8f20795222bc3774a0231f1aa64fb56ff1b5`, `f571e0976aa82666c84bee1ee58e94dbf6d30f73`, `4aca7a1ea7c313063569fb27ce85b630b2298a6c`.
- Verification is still pending on the latest exact PR head. No local Gradle, physical-device, or real-provider acceptance is claimed.


### Reconciliation evidence completeness — 2027-01-01

- Enriched destructive-operation reconciliation evidence with operation type, parent document ID, original and target names, provider-returned document ID, resource identity hash, and current content revision. Evidence can now explain exactly which external resource and postcondition were reconciled.
- Added assertions that recovered rename/delete results retain their operation and parent/target identity in the evidence payload.
- The crash-boundary tests now cover: PREPARED receipt resumed after repository recreation; DISPATCHING receipt preserved as unknown with zero provider calls; provider mutation followed by lost response; and ACKNOWLEDGED receipt verified by `reconcileMutation` after repository recreation without replay.
- Latest test commit: `9cee9c5115ac4db7e7bcbbdc5c39dbfd458091c3`.
- Exact-head CI is queued/pending for the latest PR head. No compile, instrumentation, CodeQL, or physical-provider pass is claimed.


### Vault selection and mutation serialization — 2027-01-01

- Root cause: destructive mutations held the process-wide Vault mutation mutex, but `selectVault` and `clearVault` did not. A disconnect or vault switch could therefore commit while an earlier mutation was still operating against the old tree.
- Both selection and disconnection now acquire the same mutex as provider mutations. The selected tree cannot change until the active mutation has either verified its provider postcondition or returned an explicit uncertain outcome.
- Added an Android concurrency regression that blocks the provider rename call, starts disconnection concurrently, verifies the selected tree remains active while the mutation owns the lock, then releases the provider and verifies disconnection completes afterward.
- Commits: `2dbcd7b95c19bcc8e61bef1fed9f2361a8d78dd2`, `da710513d8b11b5b5fa53c49f5925a310ddfaa03`.
- Exact-head CI is pending. Physical SAF and cloud-provider acceptance remain open.


### Cancelled-run lease continuity and final regression updates — 2027-01-01

- Extended the cancelled-run recovery state through the complete ownership lifecycle: claim, heartbeat renewal, encrypted reconciliation receipt insertion, and owner-fenced checkpoint update. The Room renewal SQL now accepts `CANCELLED` only while the run remains under its exact lease/fencing generation.
- Updated the Room integration regression to renew the cancelled run's lease before persisting and applying the reconciliation receipt. Updated coordinator test time evidence to remain monotonic.
- Commits: `292cf7e734fcf7ca89032aa260b3d24d9340a732`, `b5042e99047b6c13812ac5c711ed16a477b2f5d4`, `ee9100beea7ea7b011c71ba49fbbfe2f367a302b`.
- Latest PR head: `ee9100beea7ea7b011c71ba49fbbfe2f367a302b`. Exact-head workflows are pending; no pass is claimed.



## Exact-head CI verification — 2027-01-02

- Canonical main: `8351a318d4be91f55baa63495d529f2d2cbd8dd5`.
- PR #132 branch: `integration/unified-ai-workspace-backend`.
- Exact verified PR head: `5553c8aa59fda3056430016bb2b85c73d06a965c`.
- Build Debug APK: PASS — [run 53148997859](https://github.com/berao609/Irminsul/actions/runs/53148997859). Android lint, unit tests, Android 17 API 37.2 emulator instrumentation, Debug APK packaging, signature verification, and artifact upload passed.
- Backend Service: PASS — [run 53148997837](https://github.com/berao609/Irminsul/actions/runs/53148997837). Backend tests and container image build passed.
- Rust Backend: PASS — [run 53148997888](https://github.com/berao609/Irminsul/actions/runs/53148997888). Rust tests passed.
- CodeQL Advanced: PASS — [run 53148997852](https://github.com/berao609/Irminsul/actions/runs/53148997852). Python, Java/Kotlin, and GitHub Actions analyses passed.
- This supersedes the pending exact-head statements above for the code at `5553c8aa59fda3056430016bb2b85c73d06a965c`. Earlier SHAs retain their own historical results.
- Evidence boundary: the process-kill harness and instrumentation ran in the GitHub-hosted Android emulator. This does not qualify a physical handset, physical local SAF provider, cloud-backed DocumentsProvider, or live MCP transport.
- The durable rename/delete receipt implementation remains subject to physical local/cloud provider qualification. Unknown post-dispatch outcomes remain non-replayable; no atomicity guarantee is claimed for SAF providers.
- Next acceptance priority: qualify provider-specific receipt/readback behavior on physical local and cloud-backed SAF providers, while continuing independent source-level recovery and authorization audits. Do not expose destructive rename/delete as Assistant tools.


## Exact-head CI verification — 2027-01-02 evening

- Canonical repository: `berao609/Irminsul`; main/base SHA: `8351a318d4be91f55baa63495d529f2d2cbd8dd5`.
- PR #132 exact head before this documentation record: `4b134fb21451d418198302fbcbca9a54f849dac4` (open, Draft, unmerged).
- Build Debug APK: PASS — [PR run 53221020492](https://github.com/berao609/Irminsul/actions/runs/53221020492); push run [53221016890](https://github.com/berao609/Irminsul/actions/runs/53221016890) also passed.
- Backend Service: PASS — [PR run 53221020644](https://github.com/berao609/Irminsul/actions/runs/53221020644).
- Rust Backend: PASS — [PR run 53221020514](https://github.com/berao609/Irminsul/actions/runs/53221020514).
- CodeQL Advanced: PASS — [PR run 53221020615](https://github.com/berao609/Irminsul/actions/runs/53221020615); push run [53221016899](https://github.com/berao609/Irminsul/actions/runs/53221016899) also passed.
- These results apply to the exact SHA above only. Android CI includes emulator instrumentation and process-kill harness checks; it is not physical-handset or physical SAF/cloud-provider acceptance.
- Remaining acceptance includes physical local/cloud SAF qualification, full production execution-path audit, real MCP adapter qualification, and owner acceptance. Ambiguous post-dispatch provider effects remain non-replayable. PR remains Draft and unmerged.
