# Irminsul Codex

## Technical Architecture and Product Specification

**Document role:** Long-term product direction, architecture decisions, and feature contracts  
**Repository:** berao609/Irminsul-codex  
**Platform:** Native Android  
**Language and UI:** Kotlin, Jetpack Compose, Material 3  
**Architecture:** Layered, local-first, deterministic-first, BYOAI  
**Last reviewed:** 2026-11-29

---

## 1. Purpose, authority, and scope

This document defines the product direction, architecture, domain contracts, and acceptance expectations for Irminsul Codex.

Irminsul Codex is an Android-based Genshin Impact account intelligence and progression system. It should turn retrieved account data into reliable analysis, understandable insights, and practical progression decisions.

Use this document for:
- Product goals and feature priority.
- Architecture boundaries and data ownership.
- Account and game-knowledge domain contracts.
- HoYoLAB and AI integration direction.
- Security and privacy requirements.
- Testing, build, and implementation expectations.

### 1.1 Decision status

Every design statement belongs to one of these categories:

- **Agreed:** The project owner explicitly selected or accepted the direction.
- **Proposed:** A candidate design. Validate it against the current implementation before adopting it.
- **Open:** A decision intentionally deferred.
- **Implemented:** Source code exists. This label does not imply CI or device verification.
- **Verified:** The applicable test, CI, or device evidence is recorded in PROGRESS_MILESTONES.md.

Do not treat a proposed class, package, database table, library, or roadmap item as an implemented requirement.

AGENTS.md is the repository-wide engineering contract. Follow it for current coding, security, testing, CI, documentation, and Git rules. This specification describes product and architecture intent; it does not replace AGENTS.md.

PROGRESS_MILESTONES.md is the canonical implementation and verification history. Use it for current milestone status and evidence.

### 1.2 Out of scope without a separate decision

This specification does not authorize:
- A mandatory Irminsul Codex cloud backend.
- Replacing the native Android application with a web app, Flutter, or React Native.
- Automatic account-data uploads to third parties.
- Treating AI-generated values as authoritative game calculations.
- Implementing every planned capability before stabilizing the current application.
- Repository changes merely because a design appears in this document.

---

## 2. Product vision and priorities

Irminsul Codex is an **AI-integrated Genshin Impact account intelligence and progression analyzer**.

Account retrieval and synchronization supply the data. They are not the main user-facing purpose. JSON export is an optional interoperability utility, not the primary workflow.

The application should help answer:
- What should I invest in next?
- Which owned characters deserve resources for my current goals?
- What account gaps matter?
- What should I farm first?
- Which resources limit my planned upgrades?
- How should I allocate Resin and other resources?
- Which characters, weapons, or teams add value to this account?
- What is the next practical progression step?
- How has the account changed?
- Why is a recommendation being made?

### 2.1 Core capabilities

The long-term product direction includes:

1. **Account analytics:** progression, development, account condition, and history.
2. **Investment intelligence:** character, weapon, talent, and artifact evaluation.
3. **Account-gap intelligence:** missing capabilities, weak coverage, and development gaps.
4. **Farming intelligence:** material requirements and useful farming priorities.
5. **Pull intelligence:** evaluate potential acquisitions against account needs and user constraints.
6. **Resource optimization:** allocate Resin, Mora, materials, and other resources.
7. **Next-step intelligence:** recommend practical actions based on goals and available resources.
8. **Proactive intelligence:** surface useful observations without requiring a question each time.
9. **Historical analytics:** compare snapshots and account development.
10. **AI assistant:** natural-language questions grounded in local account data and deterministic results.
11. **Account Command Center:** interactive dashboard and relationship exploration.
12. **External game knowledge:** source-attributed builds, roles, teams, rankings, patch context, and observed usage.

These are product goals. They are not claims that every capability is implemented.

### 2.2 Product priority

The intended priority is:

1. Account intelligence experience: overview, data quality, character/build assessment, account gaps, and useful next actions.
2. Deterministic intelligence: authoritative calculations, validation, resource requirements, and explainable rules.
3. Integrated AI assistant: natural-language explanations and comparisons grounded in account data and deterministic results.
4. Account Command Center: discoverable dashboard and relationship exploration.
5. Optional data interchange: versioned JSON export and future import/backup workflows.

Users should be able to synchronize an account and use in-app analysis without exporting and re-importing their own data.

AI is an interface to account intelligence, not a replacement for deterministic calculations. Core account viewing and deterministic analysis must remain useful when AI is unavailable or unconfigured. External AI use requires explicit configuration and consent.

### 2.3 External game knowledge

External game knowledge complements, but does not replace, analysis of the user's account.

Potential information includes:
- Character roles, capabilities, and mode-specific relevance.
- Builds, weapons, artifact sets, stats, talent priorities, teams, and rotations.
- Character-specific weapon comparisons with refinement and team assumptions.
- Theorycrafting, editorial evaluations, calculated comparisons, and observed player usage.
- Patch-aware pull context and account-relative acquisition value.
- Guidance for prioritizing characters the user already owns.

Initial source candidates include KeqingMains (KQM), Prydwen, and structured game-reference datasets. Candidate status is not permission to ingest or redistribute content.

Every external claim should retain its source, canonical URL, retrieval/update date, game version or patch, role or mode, and relevant assumptions where available. Preserve whether a claim is theorycrafting, editorial analysis, a calculation, or observed usage. Popularity is not proof of optimal performance. A general tier placement is not an account-value score.

Recommendations must compare external guidance with the actual roster, owned weapons, development, team needs, and user goals. Missing, stale, conflicting, or unavailable evidence remains visible.

---

## 3. Agreed architecture and domain contracts

### 3.1 Native Android

Use Kotlin and Jetpack Compose with Material 3.

Do not migrate to Flutter, React Native, or a web-based architecture without a separate evidence-based decision.

### 3.2 Local-first data

The device is the primary location for account data, user plans, and historical records.

The app should remain useful when synchronization is unavailable. Previously retrieved data remains accessible under the storage and retention rules.

Local-first does not mean fully offline:
- HoYoLAB synchronization requires network access.
- External AI providers require network access.
- Optional external services may require network access.

No mandatory project-operated backend is part of the current baseline.

### 3.3 Bring Your Own AI

Users provide credentials for supported AI providers.

Provider-specific request and response details must remain behind adapters. The application should not require a proprietary Irminsul Codex AI backend for core AI functionality.

Provider availability, models, capabilities, costs, and APIs change. Verify current provider documentation before implementation.

### 3.4 Layered architecture

Separate:
- **Presentation:** Compose UI, navigation, ViewModels, and screen state.
- **Domain:** normalized models, repository contracts, use cases, calculations, validation, and recommendations.
- **Data:** Room, local data sources, HoYoLAB response mapping, persistence, and import/export.
- **Integration:** HoYoLAB transport, AI provider adapters, and security services.

Presentation must not own account calculations or low-level network operations. Provider-specific details must not leak into domain models.

The application composition root wires concrete implementations. Keep dependencies explicit and testable.

### 3.5 Deterministic intelligence first

Numerical calculations and authoritative game-rule logic belong in deterministic application code.

AI may explain results, compare trade-offs, help interpret goals, and answer questions using supplied context. It must not silently replace deterministic calculations with invented values.

### 3.6 Avoid premature complexity

Start with one Gradle application module. Use package boundaries before considering module extraction.

Introduce additional modules or dependency-injection frameworks only when actual project size, build performance, dependency boundaries, or maintenance needs justify them.

### 3.7 Account-first investment intelligence

Investment recommendations must be account-relative. Do not create a blanket warning list of every unbuilt or underinvested character.

- Keep account diagnostics separate from investment recommendations.
- Evaluate candidates against the actual roster, owned weapons, development, team options, role coverage, goals, and known resource constraints.
- Consider team synergy, incremental account value, redundancy, mode relevance, build requirements, and investment cost only when supported by evidence.
- Produce a selective and explainable shortlist.
- A character can be underbuilt without being a current priority.
- “Low priority for now” means another investment offers greater value under the current goals. It does not mean the character is bad.
- Explain the account-specific benefit, relevant teams, requirements, evidence, uncertainty, and why the candidate ranks ahead of alternatives.
- Recalculate when relevant account state or trusted knowledge changes. Do not change priorities merely to create activity.

The ranking inputs and eligibility rules must be deterministic, versioned, and testable. Do not invent numerical aggregate scores or fixed weights before the required evidence and validation data exist.

### 3.8 Hybrid external game-knowledge lifecycle

The agreed direction is a hybrid lifecycle: discover permitted updates, stage candidate information, verify it, curate it, then publish trusted records.

1. **Discover:** detect source updates through permitted access methods.
2. **Stage:** retain candidate metadata separately from trusted knowledge.
3. **Verify:** check access rights, attribution, source quality, freshness, game context, and conflicts.
4. **Publish:** promote only reviewed records into a versioned trusted knowledge set.
5. **Recalculate:** reassess affected recommendations when trusted knowledge or account state changes.

Automatic discovery does not mean automatic trust or unrestricted scraping. Source terms, licenses, rate limits, technical stability, and redistribution rights must be checked before integration.

No source is approved merely because it is public or has a permissive software license. The source registry must grant the specific action required. Until an approved source exists, use manual curation and canonical links.

The hybrid lifecycle does not authorize a mandatory cloud backend. Any hosted collector or publishing service requires a separate architecture, privacy, and operating-cost decision.

### 3.9 AI responsibility in game-knowledge curation

AI may help discover candidate claims, classify them, extract structured candidates, compare evidence, and draft explanations when source terms permit that processing.

AI extraction is not verification. A human-review or separately validated publishing gate is required before an AI-processed claim becomes trusted input.

Retain original evidence and provenance. Represent disagreement, stale information, and unsupported conclusions explicitly. Never send HoYoLAB cookies or platform credentials to AI.

### 3.10 External source validation register

The following decisions reflect the source review recorded in Milestone 044 on 2026-11-25. Recheck current terms, licenses, APIs, and permissions before any integration.

| Source | Intended use | Current decision |
|---|---|---|
| KeqingMains guides and Theorycrafting Library | Theorycrafting, builds, teams, rotations, mechanics | Link-only. The reviewed public TCL repository did not expose a content license. Do not ingest, copy, mirror, or redistribute guide content without permission or an applicable license. |
| Prydwen | Editorial evaluations, tier lists, guides, databases | Link-only. The reviewed Terms of Service prohibit scraping, crawling, and bulk extraction. Reconsider only with written permission or a supported API/license. |
| genshin-db | Structured characters, weapons, artifacts, talents, and game metadata | Technical candidate only. Its package declares MIT, but that does not establish rights to all upstream game-derived data, text, or assets. |
| genshin.dev API | Structured game-reference data | Not selected. Review OSL-3.0 obligations and upstream data/asset rights before reconsidering. |
| HoYoverse content and assets | Canonical game facts and visual assets | No general redistribution permission was established. Do not scrape or bundle official assets without a documented permission basis. |
| HoYoLAB community posts | Usage reports, creator guides, source links | Canonical links and manual curation only. Public visibility is not permission to scrape or redistribute. |
| Original usage publishers such as YSHelper or HxG | Usage statistics and methodology | Preferred sources to evaluate, but only through a supported API, published license, or explicit publisher permission. |
| YouTube | Creator guides, demonstrations, official links | Candidate discovery through permitted API metadata and official links/embeds. Do not assume transcripts or captions may be harvested or republished. |
| X, TikTok, Facebook | Creator announcements and public discussion | No general-purpose scraping. Use only supported, permissioned APIs or manual canonical references within current platform rules. |

The original research references are retained in the project history and prior specification. This register is a technical planning record, not legal advice.

**Source decision:** No third-party community guide, ranking, or game-asset dataset was approved for automated content ingestion or redistribution by the M44 review. A future adapter must document the permitted access method, license or written permission, attribution, retention/deletion obligations, rate limits, and allowed actions.

### 3.11 Deterministic investment-ranking input boundary

The normalized account model can provide observed facts such as:
- Character identity, level, rarity, element, friendship, and constellation count.
- Weapon, artifact, stat, talent, and constellation data when returned.
- Collection integrity, build validation, stat reconciliation, section coverage, and freshness.
- Explicit available, stale, missing, unavailable, and failed states.

Those facts do not by themselves establish combat role, team synergy, patch relevance, investment cost, affordability, or pull value.

The ranking design must not infer these missing dimensions from level, rarity, tier labels, or unstructured text.

Evaluate these factors only when evidence is available:
1. Incremental account value and role/capability coverage.
2. Compatibility with owned characters and validated team/rotation evidence.
3. Mode- and patch-specific relevance.
4. Redundancy against owned alternatives and existing investment.
5. Investment cost and resource constraints.
6. Evidence quality, provenance, freshness, and disagreement.

Keep theorycrafting, editorial evaluation, calculated comparison, and observed usage as separate evidence classes. Missing evidence leaves a factor unknown; it is not a negative character rating.

### 3.12 Versioned game-knowledge record contract

A trusted record is a small, typed, attributable claim. It is not a copied guide, social post, video transcript, or third-party database.

A record must retain:
- Schema version and stable record ID.
- Subject type and stable subject ID.
- Controlled claim type.
- Minimal structured claim.
- Evidence class: theorycrafting, editorial evaluation, calculated comparison, observed usage, game reference, or creator demonstration.
- Source-registry IDs and canonical URLs.
- Game version/patch, phase, mode, difficulty, encounter, and observation period where known.
- Separate publication, observation, and retrieval timestamps.
- Validity window and review/expiry boundary.
- Review state: candidate, verified, rejected, superseded, or expired-review-required.
- Review timestamp and notes.
- Confidence state: supported, limited, conflicted, or unknown, with a reason. Do not invent a probability.

A source-registry record must identify the publisher/platform, source category, canonical location, access method, current terms/license/permission state, attribution, allowed fields/actions, retention/deletion constraints, rate limits, and last terms-review date.

A changed claim or evidence context creates a new version or superseding record. Preserve prior versions so recommendation changes can be explained. AI extraction alone cannot make a record trusted.

### 3.13 Usage observations and social-source policy

Usage is a separate evidence class, not a character-strength score.

Where available, retain:
- Game mode and exact cycle/version.
- Difficulty, encounter, and eligible stage.
- Sample size and sample definition.
- Numerator, denominator, and exact denominator population.
- Ownership/holding-rate context.
- Collection period, publication date, and retrieval date.
- Region/server filters.
- Publisher and methodology.
- Preliminary, updating, finalized, or qualified state.

Do not compare percentages unless populations, denominators, modes, difficulty, and observation windows are compatible. High usage does not prove theoretical superiority. Selection effects can materially change results. Missing methodology means limited or unknown evidence.

Store only the minimum metadata needed to revisit a source. Do not mirror full posts, images, videos, comments, transcripts, or personal profile histories by default. Respect deletion, access revocation, rate limits, attribution, and platform-required embeds. Do not bypass private, follower-only, login-gated, or other access controls.

### 3.14 Deterministic investment-shortlist contract

The first investment output is a selective account-relative shortlist, not a universal tier list.

Each result should include:
- Rule-set version and evaluation time.
- Character identity and account-snapshot reference.
- Priority band: High priority, Worth investing, Situational, Low priority for now, or Already sufficient.
- Stable reason codes.
- Account-specific benefit and the role/capability gap or team improvement addressed.
- Owned-character synergy evidence.
- Mode/patch context and its support state.
- Redundancy/alternative comparison.
- Investment requirements and cost only when supported by trusted game-reference data.
- Actual user resource inventory when affordability is discussed.
- Supporting knowledge-record IDs and canonical evidence links.
- Unknown or conflicting factors.
- Explanation of why the candidate ranks ahead of alternatives.

The first ruleset must be deterministic, versioned, and testable. Usage rate and editorial tier labels cannot independently promote a character to High priority.

Do not invent aggregate scores or fixed factor weights before the required inputs and validation dataset exist. If critical evidence is unknown, expose that uncertainty and allow the result to remain Situational or unranked. Account diagnostics remain separate from investment recommendations.

If evidence cannot justify a recommendation, return no recommendation rather than filling the shortlist.

### 3.15 M47 account-input mapping and evidence boundary

M47 established the boundary between observed account facts and conclusions that require curated knowledge.

**Facts derivable from the account snapshot**
- Which character IDs are present in the retrieved roster, including known names, rarity, and element.
- Observed character level, constellation, talent, weapon, and artifact investment when populated.
- Equipped weapon and artifact availability states.
- Existing build-validation, stat-reconciliation, classification, and equipment-integrity findings.
- Section status, freshness, retrieval time, and collection completeness.
- Presence/state of retained Abyss and Theater payloads.

These are observations, not quality scores. Empty artifact slots can be a valid player choice. Raw mode payloads are not proof of team synergy or performance.

**Inputs requiring curated knowledge or additional account data**
- Roles, capabilities, and team interactions.
- Mode/patch relevance and encounter-specific claims.
- Redundancy against functionally comparable owned characters.
- Build suitability and target investment.
- Versioned upgrade costs and actual material inventory.
- Already-sufficient criteria for a stated goal.
- Banner, pity, guarantee, and pull preferences.

**Mapping rules**
1. Emit only facts directly supported by the snapshot.
2. Preserve source state and retrieval time.
3. Keep missing, unavailable, failed, malformed, and unknown values explicit.
4. Keep data/build diagnostics separate from investment priority.
5. Require trusted, permitted, in-date knowledge for roles, synergy, patch relevance, and build suitability.
6. Do not infer synergy from element combinations, weapon types, or unvalidated raw mode payloads.
7. Treat usage as contextual evidence with its population and methodology.
8. Require comparable role/capability evidence before declaring redundancy.
9. Do not infer affordability from Resin or incomplete inventory.
10. The first shortlist covers owned characters. Pull analysis requires a separate input contract.

### 3.16 M49 character role/capability knowledge and owned-roster join

M49 defines the typed bridge between reviewed character knowledge and characters observed in an account roster. It does not generate investment recommendations.

A capability claim contains a schema version, unique claim ID, positive character ID, source knowledge-record ID, assertion polarity (AFFIRMS or REFUTES), typed roles/capabilities, and optional conditions.

The initial role vocabulary includes on-field damage dealer, off-field damage dealer, support, enabler, driver, healer, shielder, buffer, debuffer, battery, and crowd control.

The capability vocabulary includes on/off-field damage, elemental application, reaction triggering/enabling, healing, shielding, buffs, resistance reduction, energy generation, crowd control/grouping, interruption resistance, mitigation, and elemental infusion.

A claim is eligible only when:
- Its schema and identifiers are valid.
- Its source record exists exactly once and matches the character and ROLE_CAPABILITY subject.
- The source record is VERIFIED and SUPPORTED, passes source-registry and structural validation, permits manual claim curation, and is within its validity window.
- Observed-usage evidence is not used to establish a role or capability.
- Every requested context dimension exactly matches a populated source context field. Missing context is not a wildcard.

Keep AFFIRMS and REFUTES assertions separate. Conflicting trusted assertions produce CONFLICTED. A refutation without an affirmative assertion is CONTRADICTED. No assertion is UNKNOWN, not proof of absence.

The owned-roster join:
- Emits profiles only for IDs present in an AVAILABLE or STALE roster.
- Preserves roster state and partiality.
- Does not infer non-ownership from absence in an incomplete roster.
- Marks duplicate/ambiguous character IDs as ownership-ambiguous and excludes them from positive/negative aggregation.
- Retains supporting and contradicting record IDs and rejected-claim issues.
- Does not infer investment value, synergy, redundancy, cost, affordability, or pull value.

M49 is a domain contract and deterministic join. It adds no source collector, copied guide content, automatic ingestion, AI ranking, persistence, or UI.

### 3.17 M50 deterministic owned-roster role and capability coverage

M50 aggregates M49 validated character evidence across the observed owned roster. It is not a team-effectiveness score or investment recommendation.

Each role/capability uses one of these states:
- **COVERED:** at least one unambiguous owned character has affirmative evidence.
- **COVERED_WITH_CONFLICTS:** affirmative evidence and conflicting evidence both exist.
- **CONFLICTED:** conflicting evidence exists without unambiguous affirmative-only evidence.
- **NOT_ESTABLISHED:** no affirmative evidence was found in the joined roster. This is not proof that the account lacks the role.
- **INCOMPLETE:** roster is stale/partial and no affirmative evidence establishes coverage.
- **UNKNOWN:** roster is missing, unavailable, or failed.

A positive result remains COVERED even when the roster is stale or partial, but the qualification remains visible. Ownership-ambiguous duplicates are excluded and make coverage partial.

Only M49 accepted, context-applicable, verified evidence contributes. Conflicts and record IDs remain visible. Absence of claims is not proof of absence or of complete knowledge coverage.

M50 does not infer team synergy, rotations, combat performance, role gaps, investment value, redundancy, material cost, affordability, or pull value. It adds no score, weights, AI ranking, collector, persistence, or UI.

### 3.18 M51 versioned upgrade-cost knowledge and source-permission contract

M51 defines provenance-bound cost records. It does not approve an external cost dataset or implement the calculator UI.

A cost record binds:
- Stable record ID and positive revision.
- Subject type and stable character/weapon ID.
- Track: character level, character ascension, talent level, weapon level, or weapon ascension.
- Explicit source and destination levels, with destination greater than source.
- Talent slot only for talent tracks.
- Exact game version.
- Non-empty material item IDs and positive integer quantities.
- Source references, retrieval time, optional validity window, review state, and optional superseded record.

One record represents one subject/track/range segment. A later calculator may aggregate only complete, compatible, non-overlapping segments.

**Trusted-use gates**
1. Valid schema, identifiers, revision, subject/track, and level range.
2. Talent slot present only for talent records.
3. Non-empty game version and material list; IDs are nonblank and quantities positive. Duplicate item IDs within one record are rejected.
4. At least one absolute HTTPS source reference whose host matches the source registry.
5. Every source is approved and explicitly permits MATERIAL_COST_CURATION. Link-only or discovery permission is not permission to curate or redistribute cost facts.
6. Record is VERIFIED and has review timestamp and notes.
7. Timestamp ordering and supersession are valid.

A record applies only to an exact game-version match and a valid evaluation time. No wildcard patch or silent latest-version fallback is allowed. Missing, malformed, stale, unapproved, or unverified cost data is unavailable, never zero.

**M51 source decision**
- HoYoverse Help Center/HoYoWiki: reference-only pending permission/API verification.
- genshin-db: technical candidate only. Its package MIT license does not establish rights to all upstream data or game assets.
- HoyoWhatpeon and community calculators: comparison references only until their own provenance, license, and reuse permissions are reviewed.
- No source was approved for automated bulk ingestion or bundled cost-data redistribution by M51.

### 3.19 M52 deterministic upgrade-cost aggregation and manual inventory

M52 calculates requirements from trusted M51 records for one subject, track, range, and exact game version.

The calculator:
- Matches the full request identity and exact game version.
- Revalidates source permission, review state, references, and validity.
- Requires contiguous, non-overlapping segments from the requested start to target.
- Aggregates quantities by stable material ID using checked integer addition.
- Retains the cost-record IDs used.
- Returns incomplete status for missing segments and rejects overlap, invalid data, and overflow.
- Never fills missing segments with zero or falls back to another game version.

The current account retrieval model does not provide complete material inventory. Manual inventory therefore distinguishes:
- Explicit quantity zero: user entered zero.
- Missing entry: inventory was not entered.
- Invalid input: owned/remaining values are withheld while the verified required-cost total remains available.

Valid remaining quantity is max(required - owned, 0). Manual quantities are labeled and timestamped as user input, not account-retrieved or verified.

M52 adds domain calculation and tests only. It does not add a bundled trusted dataset, automatic collector, planner UI, persistent inventory, artifact costs, farming schedules, Resin estimates, or AI-generated quantities.

### 3.20 M53 manual Materials Planner UI

M53 provides a manual planning workflow while no redistribution-approved production cost catalogue is connected.

- The player can select a retrieved character, an equipped weapon observed on a retrieved character, or a custom target.
- Current/target levels are editable. Retrieved levels are prefilled when available; unavailable values remain blank.
- The player manually enters material names, required quantities, and owned quantities.
- Remaining quantity is calculated only when required and owned values are valid non-negative integers.
- Blank owned quantity means unknown. Explicit zero means zero.
- Rows and level ranges are stored locally per target. They are not synchronized with HoYoLAB or a remote service.
- Manual requirements are labeled unverified.
- The M52 trusted-cost engine remains a future auto-population path, gated by approved, in-date, version-matched records.

M53 does not add inventory synchronization, automatic costs, farming schedules, domain yields, Resin estimates, or AI-generated quantities.

### 3.21 M54 navigation, Materials placement, and AI entry point

The agreed primary navigation has three destinations: Home, Visuals, and Account. Account is available in the bottom navigation and through the top app-bar Account shortcut.

Account contains appearance preferences, HoYoLAB account management, and optional JSON export. It is not a separate Info destination.

The AI assistant is the prominent centered bottom-navigation action and opens a modal bottom-sheet chat surface. The shell must not imply that provider configuration, message sending, or AI responses are active until implemented.

The Manual Materials Planner is a section within Visuals, not a bottom-navigation destination. Its target-specific local persistence and manual/unverified quantity labels remain intact.

Use consistent vector icons for Home, Visuals, AI, and Account. Do not use text glyphs or emoji as navigation icons.

### 3.22 M55 four-character lineup sandbox

M55 introduces a local team-building sandbox using only characters observed in the latest available account roster.

- Select up to four distinct owned character IDs.
- Selection order is lineup slot order.
- Selecting a selected character removes it.
- A fifth character cannot be added until a slot is free.
- If a refreshed roster no longer contains a selected ID, the current lineup view ignores it.
- Selection is temporary UI state. No saved teams, persistence, or sharing are included in the foundation.

Display account-provided names and portraits where available. Identify stale and partial rosters. Do not claim the visible roster is complete when its source is partial.

The sandbox does not calculate team synergy, reaction quality, damage, rotations, encounter suitability, best-team ranking, meta strength, or investment value. Those require trusted, permitted, current team and interaction knowledge.

### 3.23 M56 local account-analysis restoration

The latest successfully persisted account snapshot is the startup source for the signed-in UID.

- On startup, load the newest matching Room snapshot and reconstruct the deterministic account-intelligence overview locally.
- Do not call the HoYoLAB account-export endpoint or require the cookie for restoration.
- Preserve the snapshot's original export time, freshness, and coverage metadata.
- Rerun the intelligence engine locally. No network or AI call is required.
- Daily Note refresh remains independent.
- A user-initiated Analyze/Refresh retrieves and persists a new snapshot.
- A failed refresh must not erase the last-known-good snapshot or overview.
- If no saved snapshot exists, show the normal empty state.
- UID switching must not display the previous account's snapshot.
- Credentials are not stored in Room or exposed through the snapshot-store interface.
- Store raw account JSON in bounded 32 KiB chunks keyed by snapshot ID. Reassemble in index order. Migrate version-1 rows using SQLite substr() so the full legacy JSON is not materialized through Android CursorWindow.

---

## 4. Current implementation snapshot

**Reference date:** 2026-11-29  
**Authority:** Verified milestone records and the current engineering branch. This is a concise implementation snapshot, not a substitute for source inspection or CI/device evidence.

### 4.1 Implemented foundations

The repository contains:
- Native Kotlin/Jetpack Compose Android application.
- HoYoLAB login and account retrieval for the selected account sections.
- Daily Note retrieval and presentation.
- Versioned selected-section JSON export.
- Unified account domain models and mapping.
- Character/equipment validation, stat classification and reconciliation, section coverage, and freshness assessment.
- Deterministic account-intelligence composition and application integration.
- Room snapshot persistence, chunked raw JSON storage, and startup restoration.
- App-private Daily Note/profile cache channels.
- AES-GCM credential encryption using Android Keystore.
- Character Showcase, Chronicle sections, World Exploration, and four-character lineup sandbox.
- Materials planning with manual inventory and candidate progression calculators.
- Native Home, Visuals, and Account navigation with a centered AI entry point.

See PROGRESS_MILESTONES.md for implementation commits, CI results, and device acceptance.

### 4.2 Important limits

- The app's account export contains selected supported sections. It is not a complete raw HoYoLAB API archive or complete account inventory.
- External game-knowledge collectors and trusted community-guide ingestion are not implemented.
- No source was approved by M51 for automated bulk cost ingestion or bundled production cost redistribution.
- The repository contains candidate Genshin-DB-derived progression data. Candidate data remains distinct from trusted M51 cost records. Candidate calculations must remain labeled and must not be represented as verified production costs.
- The candidate dataset recorded in M75 contains 126 English character records; 122 have matching talent-cost payloads. Traveler variants have known missing talent records. Character and weapon EXP/cost coverage is not complete.
- The AI entry point is a presentation shell. A functioning BYOAI provider workflow is not claimed as implemented.
- The full Account Command Center graph experience is a product direction, not a completed feature.
- UI Revamp Batches 1-7 are recorded as completed. Batch 8 is merged, but its physical-device acceptance is not recorded. Batch 9 is merged and device-accepted. Batch 10 is approved and planned, but implementation has not started.
- The Agent Reliability initiative in Milestone 116 completed Phases 1 and 2 and merged through PR #19 at c0c2bc5a4ae00e76aaca691de4668c485d897f1b. Phase 3 has initial Compose coverage but remains incomplete and paused. UI Revamp Batch 10 is the next active product workstream after documentation reconciliation. See docs/AGENT_RELIABILITY_ENFORCEMENT_PLAN.md for the verified remaining scope.

### 4.3 Historical starting baseline

The early implementation snapshot recorded in the original version of this document was inspected on 2026-11-24. Its package layout, configuration versions, and risk list are historical. Do not use them as current repository facts.

The initial app was concentrated in MainActivity and HoYoLabClient, used ordinary preferences for credentials, and had missing-versus-zero and export-filtering risks. Later milestones introduced the layered account model, repository boundaries, Room, secure credential storage, and presentation extraction. Always inspect current source before making implementation decisions.

---

## 5. Runtime architecture and layer responsibilities

The default responsibility flow is:

Compose UI → ViewModel → domain use case/rule → repository contract → local or external data source → validation/mapping → ViewModel state → Compose UI.

This is a responsibility model, not a requirement that every request use a separately named class.

### 5.1 Presentation

Presentation owns:
- Compose screens and reusable components.
- Navigation and user interaction.
- ViewModels and observable screen state.
- Loading, empty, partial, stale, success, and error presentation.

Presentation renders domain state and emits user actions. It does not own authoritative calculations, direct Room access, credential operations, raw API parsing, SAF writes, or low-level HTTP calls.

Follow AGENTS.md and the UI Design Instructions for detailed Compose, lifecycle, accessibility, theme, and input rules.

### 5.2 Domain

Domain owns:
- Normalized account and game models.
- Repository contracts and use cases.
- Deterministic calculations and validation.
- Account analytics, investment rules, gaps, farming, resources, and recommendations.
- Data availability, freshness, and explainability rules.

Keep domain independent of Compose, Android UI, Room implementation classes, OkHttp, WebView, and provider SDKs.

### 5.3 Data

Data owns:
- Repository implementations.
- Room entities, DAOs, and migrations.
- Local and remote data sources.
- API response parsing and mapping.
- Snapshot persistence and cache coordination.
- Versioned import/export.

Validate external and persisted representations before exposing normalized domain models.

### 5.4 External integrations

Integration owns:
- HoYoLAB request and response details.
- AI provider adapters.
- Credential protection services.
- Provider-specific errors and capabilities.

Provider SDK types must not leak into domain models or presentation state.

### 5.5 Dependency rules

- Presentation depends on domain abstractions.
- Domain does not depend on presentation, data implementations, Android UI, or provider SDKs.
- Data implements domain repository contracts.
- External integrations implement application-facing contracts.
- The application composition root wires concrete implementations.
- Keep dependencies explicit and replaceable in tests.

---

## 6. Proposed package organization

The following is a guide inside the existing app module. It does not require creating every directory immediately.

- **app:** application initialization and dependency composition.
- **presentation:** Compose UI, ViewModels, navigation, and screen state.
- **domain/model:** core application models.
- **domain/repository:** repository contracts.
- **domain/account:** account use cases and rules.
- **domain/analytics:** account analytics.
- **domain/investment:** investment logic.
- **domain/farming:** material requirements and farming plans.
- **domain/recommendations:** prioritization and recommendation models.
- **domain/calculation:** reusable deterministic calculations.
- **data/local:** Room database, entities, and DAOs.
- **data/remote/hoyolab:** HoYoLAB transport and response handling.
- **data/repository:** repository implementations.
- **data/mapper:** mapping between API, database, and domain models.
- **data/export:** versioned import/export.
- **integration/ai:** provider contracts, orchestration, and context construction.
- **integration/security:** credential protection and cryptographic services.
- **core:** small shared primitives.

Avoid empty abstractions and generic utility packages without a concrete need. Follow the actual repository structure when implementing.

---

## 7. Unified account data model

All major features must use one coherent account representation. The dashboard, analytics, farming, investment, graph explorer, and AI context builder must not independently parse HoYoLAB responses or maintain competing copies of account state.

### 7.1 Design goals

The model should:
- Represent account identity and supported sections consistently.
- Preserve source and retrieval time.
- Distinguish missing data from actual zero.
- Represent partial and failed retrievals.
- Support historical snapshots.
- Support different freshness per section.
- Remain independent of raw HoYoLAB response formats.
- Support local persistence and versioned JSON export.
- Expand when validated feature requirements need more data.

### 7.2 Conceptual account model

A conceptual account may contain identity, latest snapshot, snapshot history, profile, exploration, characters, weapons, artifacts, resources, Daily Note, endgame records, and section statuses.

This is illustrative. Design exact Kotlin types against observed source payloads and real feature requirements.

### 7.3 Data availability

Keep these states distinct:
- **Available:** a value was retrieved successfully.
- **Missing:** the source did not provide the field.
- **Unavailable:** the source does not expose or support the information.
- **Failed:** retrieval or parsing failed.
- **Stale:** a previously retrieved value exists but is older than its accepted freshness threshold.
- **Partial:** some fields in a section were retrieved while others were not.

Do not use sentinel values to disguise missing information. A real zero or false value must remain distinguishable from absent, null, malformed, or failed data.

### 7.4 Section status and provenance

Each independently retrieved section should retain its status, retrieval timestamp, source, error/warning details, and last successful retrieval time where applicable.

A failed section must not erase valid data from unrelated sections.

Where useful, preserve source ID, retrieval timestamp, parser/schema version, snapshot ID, warnings, and whether data was synchronized, imported, or manually entered.

---

## 8. Local data storage

### 8.1 Storage direction

The device is the primary data store.

| Technology | Intended use |
|---|---|
| Room | Structured account data, snapshots, plans, and sync history |
| DataStore or ordinary preferences | Non-sensitive preferences and UI settings |
| Android Keystore | Protection of cryptographic key material |
| Encrypted credential store | HoYoLAB cookies and AI provider keys |
| JSON | Portable import/export format |

The exact encryption implementation and database schema must be validated against the current source and threat model.

### 8.2 Room

Room is the structured local database. Candidate entities include account identity, account snapshots, section status, character/equipment records, resources, plans, and sync history.

Create only the tables required by real workflows. Preserve user data through explicit migrations. Do not enable destructive migration fallbacks without approval.

### 8.3 Historical snapshots

The system should:
- Save snapshots after successful synchronization.
- Preserve timestamps and source metadata.
- Compare current and prior states where supported.
- Avoid treating failed or partial retrieval as a complete snapshot.
- Avoid creating redundant snapshots for ordinary UI refreshes.

### 8.4 Raw payload preservation

Raw payloads can support parser improvements, debugging, future mapping, and auditing. They require a deliberate retention policy.

- Store only data that is useful and permitted to retain.
- Associate payloads with source, retrieval time, and schema/version.
- Bound storage growth and prune safely.
- Exclude authentication cookies and API keys from exports.
- Do not send all raw payloads to AI by default.

Normalized domain records remain the application-facing source of truth.

### 8.5 Preferences and credentials

Use ordinary preferences for non-sensitive settings such as selected account, theme, layout, and feature options.

Do not store API keys or authentication cookies as plaintext preferences. Follow AGENTS.md for credential encryption, replacement, removal, error handling, and account isolation.

### 8.6 Import and export

JSON is a portable interchange format, not the primary app workflow.

Exports should:
- Include format version and export timestamp.
- Include the account identity required to interpret the data.
- Preserve section availability and retrieval metadata where useful.
- Avoid broad filtering that silently discards useful fields.
- Exclude credentials, cookies, API keys, and authentication tokens.
- State whether content is normalized, raw, or both.
- Avoid claiming complete raw API or account coverage unless that scope is verified.

Imports should validate format versions and required fields, handle unknown optional fields safely, avoid overwriting data without explicit user action, report partial failures, and preserve source timestamps when appropriate.

Encrypted backup is an open decision, not a prerequisite for ordinary JSON export.

---

## 9. HoYoLAB integration

### 9.1 Boundary

Isolate HoYoLAB access behind a dedicated adapter and repository boundary. The rest of the application must not know request-signature details, required headers, or raw JSON structure.

### 9.2 Responsibilities

The integration handles:
- User-supplied authentication/session data.
- UID and server handling.
- Request construction, headers, and signatures.
- Network execution.
- Response validation and API error interpretation.
- Raw response capture where permitted.
- Mapping into application models.

### 9.3 API instability

HoYoLAB endpoints and signature behavior are unofficial and may change.

Centralize endpoint definitions and signing logic. Validate response shapes. Handle missing and changed fields safely. Preserve useful error context without exposing credentials.

### 9.4 Synchronization and cache behavior

Synchronization is section-aware.

- A Daily Note failure must not erase valid character data.
- Each section retains its own status and retrieval timestamp.
- Render a valid local snapshot promptly when available.
- Refresh remote data independently.
- Replace cached sections only with validated results.
- Preserve last-known-good data when refresh fails.
- Do not label stale data as current.
- Do not start duplicate full account downloads because a screen recomposes or is revisited.
- Give synchronization a clear owner and trigger.

### 9.5 Request and response states

Distinguish network failure, authentication failure, rate limiting, server errors, unexpected response formats, missing data, unsupported endpoints, and successful responses with partial content.

Do not convert failures into empty objects or default numeric values.

### 9.6 Credential lifecycle

Credentials require secure storage, explicit replacement/removal, log and crash-report protection, export exclusion, AI-context exclusion, and clear behavior for expired or invalid sessions. WebView cleanup does not replace secure storage of credentials captured by the app.

---

## 10. Deterministic intelligence engine

The intelligence engine turns normalized account data into actionable findings. It must not depend on AI to calculate authoritative values.

### 10.1 Engine responsibilities

| Engine | Responsibility |
|---|---|
| Account analytics | Summarize progression and development |
| Investment engine | Evaluate character and equipment investment |
| Account-gap engine | Identify supported capability and development gaps |
| Farming engine | Calculate material requirements and priorities |
| Pull analysis | Evaluate potential acquisitions against account needs |
| Resource optimization | Allocate Resin and other resources against goals |
| Recommendation engine | Rank practical next actions |
| Data-quality rules | Identify missing, stale, inconsistent, or incomplete data |

Share models and calculations. Do not independently reimplement the same rules in each engine.

### 10.2 Deterministic calculations

Potential calculations include Mora, character EXP, weapon enhancement, talent materials, material shortfalls, Resin estimates, remaining requirements, and goal completion estimates.

Calculations must be traceable and unit-tested. Expose assumptions. Keep candidate source data separate from verified production cost records.

### 10.3 Recommendation model

A recommendation is a structured result, not only an AI-generated sentence. It should retain identity, category, priority, reasons, requirements, missing information, supporting calculations, assumptions, confidence state, related entities, and generation time.

Refine exact fields when a real workflow is implemented.

### 10.4 Explainability

The app should explain:
- What is recommended.
- Why it is recommended.
- Which account data supports it.
- Which resources are required.
- Which assumptions were used.
- What information is missing.
- What could change the recommendation.

Do not show an unexplained priority score.

### 10.5 Goals and constraints

Recommendations should eventually support goals such as building a character, preparing a team, improving a mode, saving for a future character, avoiding certain farming activities, or prioritizing a short-term target.

Maximum theoretical account efficiency is not always the user's goal.

### 10.6 Data limitations

If required data is missing or stale:
- Identify it.
- Reduce confidence where appropriate.
- Avoid unsupported numerical results.
- Explain what additional data would improve the result.

Do not turn missing game data or incomplete inventory into zero-cost upgrades.

---

## 11. BYOAI architecture

### 11.1 Objective

Allow users to configure their own AI provider and ask questions about their account.

Providers have different APIs, capabilities, limits, and behavior. Keep the architecture provider-independent without pretending that all providers are equivalent.

### 11.2 Components

Potential components:
- Provider contract.
- Provider adapters.
- Request orchestrator.
- Minimal account-context builder.
- Optional local conversation repository.
- Credential service.

These are design roles, not mandatory class names.

### 11.3 Provider capabilities

Represent capabilities explicitly, such as text generation, streaming, structured output, tool calling, image input, and context-window information.

Do not force unsupported capabilities onto a provider.

### 11.4 Provider candidates

Open candidates include OpenAI, Google Gemini, and Anthropic. Select the initial provider baseline based on current API documentation, model availability, capability needs, cost, and user accessibility.

Verify current documentation before implementation.

### 11.5 Responsibility boundaries

AI may explain deterministic analysis, summarize account state, answer natural-language questions, compare trade-offs, interpret user goals, and suggest follow-up questions.

AI must not:
- Invent account values.
- Claim missing data is available.
- Replace deterministic calculations with unsupported arithmetic.
- Treat its own assumptions as verified facts.
- Receive HoYoLAB cookies or provider keys in prompt context.
- Silently change account data or user plans.

### 11.6 Context construction and privacy

Send only task-relevant normalized account facts, deterministic results, and permitted trusted knowledge.

For example:
- Farming needs target upgrades, material requirements, inventory, and relevant Resin data.
- Investment needs character development, equipment, goals, and deterministic evaluation.
- Pull analysis needs roster gaps, priorities, and explicitly supplied banner information.

Do not send the entire database or all raw API payloads by default. Include provenance, freshness, assumptions, and unknown states where relevant.

### 11.7 Grounded responses

The assistant should distinguish retrieved facts, calculations, estimates, and interpretations. It should disclose missing/stale data and uncertainty. It must not claim a recommendation is guaranteed optimal.

### 11.8 Key handling and backend boundary

Treat API keys as secrets. Use Android Keystore-protected encryption. Do not log keys, include them in prompts or exports, or send them to any service other than the selected provider.

The default design sends requests from the device to the selected provider. A proxy or cloud service requires a separate architecture and privacy decision.

---

## 12. Account Command Center

The long-term Account Command Center combines the dashboard, relationship explorer, and context-aware AI.

### 12.1 Dashboard

Prioritize actionable information:
- Account condition and data freshness.
- Important resources.
- Character development.
- Current priorities.
- Farming requirements.
- Recent changes.
- Recommended next actions.

Avoid decorative statistics without a clear user benefit.

### 12.2 Relationship explorer

Potential nodes include characters, weapons, artifacts, teams, materials, goals, domains, and recommendations.

Potential relationships include uses weapon, equips artifact, belongs to team, requires material, goal requires resources, recommendation relates to character, and farming activity supplies material.

Every relationship must be grounded in account or game data. Do not create decorative or arbitrary graph connections.

### 12.3 Context-aware AI

A selected character, material, team, or recommendation can become focused context for an AI question. Use a controlled context builder. Do not send unrelated account data by default.

### 12.4 Shared source of truth

Dashboard, graph, and AI use the same account model and deterministic results. Do not create separate authoritative stores for each feature.

### 12.5 Graph implementation

A custom Compose graph or a dedicated library remains open. Evaluate interaction, layout, performance, accessibility, maintenance, licensing, and Compose integration before selecting one.

---

## 13. Security and privacy

Security is foundational because the app handles account credentials and user-provided AI keys.

Treat HoYoLAB cookies, AI API keys, authentication tokens, and private user plans as sensitive.

Minimum requirements:
- Encrypt credentials using Android Keystore-protected key material.
- Do not store credentials as plaintext in ordinary preferences.
- Do not log secrets or authenticated request headers.
- Exclude credentials from JSON exports.
- Exclude credentials from AI context.
- Provide credential replacement and removal.
- Handle invalid or expired credentials explicitly.
- Review backup behavior.
- Collect and transmit only data required by the feature.

Local-first storage does not automatically secure local data. Assess raw payload sensitivity, backup inclusion, exported-file protection, database encryption needs, logs, and crash reports.

Before sending account context to an AI provider, use the provider selected by the user, send minimum relevant context, explain the external transfer, and never send HoYoLAB cookies or API keys as prompt context.

---

## 14. Error handling and application state

Represent loading, success, partial success, empty, stale, and failure states clearly.

Operations should distinguish successful data, partial data, recoverable failure, authentication failure, network failure, invalid source data, and unsupported operations.

Do not use empty collections or zero values as universal error signals.

A failure in one account section must not erase unrelated successful sections. Tell the user which sections updated and which did not.

User-facing errors should be understandable and actionable. Avoid raw secrets, signed URLs, and sensitive request headers.

---

## 15. Testing strategy

A successful APK build is not proof that synchronization, calculations, storage, or AI behavior is correct.

### 15.1 Domain tests

Test calculations and rules without Android or network access. Include material requirements, Mora, Resin estimates, investment eligibility, account gaps, recommendation ordering, missing/stale data, and confidence/assumption handling.

### 15.2 Parsing tests

Use sanitized fixtures for expected structures, missing fields, nulls, wrong types, empty and partial responses, unknown fields, and API errors.

A missing numeric field must not become a real zero.

### 15.3 Repository and persistence tests

Test local/remote coordination, snapshot persistence, partial synchronization, failure preservation, freshness, import/export, and account isolation.

Test Room DAO behavior, relationships, migrations, retention, pruning, and deletion.

### 15.4 AI adapter tests

Test request/response mapping, provider errors, unsupported capabilities, streaming cancellation, structured-output validation, context minimization, and secret exclusion. Do not require real API keys in ordinary CI tests.

### 15.5 UI and integration tests

Test important user journeys: navigation, loading/empty/error states, account selection, synchronization feedback, dashboard rendering, AI configuration when implemented, cache restoration, export, credential replacement/removal, and provider context construction.

Use MockWebServer or equivalent controlled test servers for HTTP behavior. Do not use a user's real credentials in automated tests.

### 15.6 CI and device verification

The repository CI currently includes Android Lint, JVM unit tests, conditional Room instrumentation tests, Debug APK assembly, Room schema verification, APK signature verification, and artifact uploads. The workflow determines whether Room instrumentation is required for a given change. A skipped test is not a passed test.

Use the Gradle Wrapper. Keep the Debug and Release toolchains synchronized.

Physical-device verification is a separate gate for runtime changes. A passing build or CI workflow does not prove physical-device behavior.

---

## 16. Build and development infrastructure

- The Gradle Wrapper is present in the repository. Keep wrapper files and workflow configuration synchronized.
- Keep dependencies explicit and avoid large libraries without a clear need.
- Check Kotlin/AGP compatibility, maintenance, licensing, APK/build impact, and existing alternatives before adding dependencies.
- Android Lint is part of the CI gate.
- Preserve the separate Debug and Release signing certificates.
- Use the versioning and release rules in AGENTS.md and RELEASE_PROCESS.md.
- Do not publish a release unless explicitly requested and all release gates are verified.

---

## 17. Implementation roadmap

The roadmap describes dependencies and direction. It does not override the current milestone record or authorize implementation.

### Phase 0 — Stabilize the application

Focus on reliability, security, and reproducible builds:
- Missing-versus-zero parsing.
- Consistent API errors and partial success.
- Credential security.
- Export integrity.
- Reproducible builds and foundational tests.

**Recorded state:** Core reliability work exists. See Milestones 001–006 and 059–060. Do not assume every historical follow-up is closed.

### Phase 1 — Establish the account model and layered architecture

Focus on normalized account data, repository boundaries, typed mapping, validation, and explainable diagnostics.

**Recorded state:** Core domain and repository foundations exist. See Milestones 007–032 and 041–050.

### Phase 2 — Local account storage

Focus on Room snapshots, section provenance, freshness, cache restoration, and safe migrations.

**Recorded state:** Room persistence, chunked snapshot storage, private cache channels, and local restoration exist. See Milestones 020, 056–057, 059, and 112–113.

### Phase 3 — Deterministic account intelligence

Focus on useful account analytics, investment, gaps, farming, resource optimization, and explainable recommendations.

**Recorded state:** Account diagnostics and an initial deterministic account-analysis pipeline exist. Full account-relative investment intelligence still requires trusted game knowledge, complete cost records, and user resource inventory. See Milestones 021–032 and 043–053.

### Phase 4 — BYOAI

Focus on provider contracts, credential protection, context construction, orchestration, and grounded conversation.

**Recorded state:** An AI entry-point shell exists. A functioning provider workflow is not claimed as implemented.

### Phase 5 — Account Command Center

Focus on integrated dashboard, historical views, relationship exploration, context-aware AI, and proactive recommendations.

**Recorded state:** Home and Visuals surfaces exist. The full relationship graph and complete proactive command-center experience remain future work.

### UI Revamp

UI Revamp is a separate presentation roadmap:
- Batches 1–7 are recorded as completed; Batch 8 is merged with device acceptance unrecorded; Batch 9 is merged and device-accepted.
- Batch 10 is approved and planned in Milestone 114. It targets Battle Chronicle and Enhancement Calculator fidelity.
- Batch 10 must preserve Batch 8 data ownership, Batch 9 catalogue behavior, current calculation safeguards, and existing navigation.

### Agent Reliability and Enforcement

The plan is in docs/AGENT_RELIABILITY_ENFORCEMENT_PLAN.md and is recorded in Milestone 116. Implementation is paused. Do not resume it without explicit user authorization.

---

## 18. Acceptance criteria by capability

| Capability | Acceptance criteria |
|---|---|
| Account synchronization | Retrieves supported data, reports section status, and preserves prior valid data on partial failure |
| Local account storage | Persists normalized data and reloads it after app restart |
| Data quality | Distinguishes zero, missing, unavailable, failed, stale, and partial data |
| Historical analytics | Compares valid snapshots and identifies time periods |
| Investment intelligence | Produces explainable account-relative evaluations from trusted evidence |
| Farming intelligence | Calculates requirements and shortages using verified, version-matched data |
| Resource optimization | Explains constraints and assumptions |
| Recommendations | Includes reasons, requirements, supporting data, and uncertainty |
| BYOAI | Uses the selected provider and sends only relevant context |
| Credential security | Protects credentials and excludes them from logs, prompts, and exports |
| Dashboard | Presents useful account state and actionable priorities |
| Graph explorer | Shows meaningful, data-backed relationships |
| Context-aware assistant | Uses selected account context and relevant supporting data |
| Import/export | Validates versioned data and excludes secrets |
| Build quality | Uses reproducible builds and automated tests appropriate to implemented features |

Acceptance criteria apply when a capability is implemented. A roadmap entry is not proof of completion.

---

## 19. Open architectural decisions

These decisions remain deferred unless a later approved decision resolves them.

### 19.1 Multiple accounts

Confirm the desired account-switching workflow, separate credentials, snapshots, goals, data isolation, and import/export behavior. Avoid a model that prevents future account separation.

### 19.2 Historical retention

Choose retention periods for snapshots and raw payloads based on storage size, trend value, sync frequency, and user control. Raw payloads may need shorter retention than normalized snapshots.

### 19.3 Encrypted account backup

Define the threat model, encryption, recovery, and key-loss behavior before implementation. This is separate from ordinary JSON export and credential encryption.

### 19.4 Initial AI provider baseline

Select providers and models based on current API stability, structured output, tool calling, streaming, availability, cost, accessibility, and maintenance. Do not assume provider feature parity.

### 19.5 Graph implementation

Evaluate custom Compose implementation versus a graph library using interaction quality, layout, performance, accessibility, maintenance, and licensing.

### 19.6 Optional cloud synchronization

Not part of the current baseline. Any future cloud sync requires decisions about authentication, conflict resolution, encryption, privacy, hosting, and operating cost.

### 19.7 Database encryption

Assess the threat model and implementation cost. Credential encryption is required independently.

### 19.8 Trusted external game-data sources

No M51 source was approved for automated bulk ingestion or bundled production cost redistribution. Revisit only with documented rights, access method, attribution, retention/deletion obligations, technical stability, and explicit source-registry permission.

---

## 20. Engineering principles

These principles summarize product-level boundaries. AGENTS.md is the detailed and current engineering contract.

1. One normalized account model is shared by major features.
2. Deterministic calculations are authoritative.
3. AI explains and interprets; it does not invent account facts.
4. Missing data is never silently converted to zero.
5. Partial success is preserved.
6. External services remain behind adapters.
7. Secrets stay out of logs, prompts, and ordinary exports.
8. AI context is minimized and consent-based.
9. Local-first is the default.
10. Calculations and data transformations are tested.
11. Implement incrementally and preserve working behavior.
12. Plans and candidate data are not represented as verified implementation.

For exact security, concurrency, UI, testing, CI, licensing, and Git requirements, follow AGENTS.md.

---

## 21. Current limitations and verification notes

This document describes product direction and architecture. It does not claim that all planned components are implemented.

As of the 2026-11-29 milestone record:
- Account retrieval, selected-section export, normalized models, deterministic diagnostics, Room persistence, secure credential storage, and multiple presentation features exist.
- The export is not a complete raw API archive or complete account inventory.
- Candidate progression data is not equivalent to trusted production cost data.
- Automated community-source collection and trusted game-knowledge publishing are not implemented.
- Full account-relative investment ranking still depends on missing trusted knowledge and resource inputs.
- BYOAI provider integration is not complete.
- The full Account Command Center graph is not complete.
- UI Batch 10 is planned, not implemented.
- Agent Reliability implementation is paused.

Recheck current source, tests, branch, CI, and device evidence before implementation decisions. Use PROGRESS_MILESTONES.md for detailed status.

---

## 22. Implementation workflow and change reporting

Follow AGENTS.md for repository inspection, scope, risk classification, implementation, testing, and Git authorization.

For each task:
1. Identify the relevant architecture and acceptance criteria.
2. Inspect the current source and directly affected tests/configuration.
3. Confirm existing behavior and dependencies.
4. Define the smallest coherent scope.
5. Preserve existing data and architecture boundaries.
6. Add regression tests for corrected behavior.
7. Run relevant tests and CI.
8. Perform physical-device verification when runtime behavior changes.
9. Report exact changes and unverified work.

Reports must distinguish:
- Designed.
- Edited.
- Built.
- Automated tests passed.
- CI passed.
- Device-verified.
- Committed.
- Pushed.

A successful build does not prove runtime correctness. CI does not prove physical-device behavior. A local edit is not a commit or push.

---

## 23. Document maintenance

Update this specification when an explicit product or architecture decision changes, when a contract requires correction, or when the current implementation baseline materially changes.

Do not copy the full milestone history into this document. Do not duplicate repository-wide engineering rules. Keep:
- Product and architecture decisions here.
- Current engineering rules in AGENTS.md.
- Implementation and verification history in PROGRESS_MILESTONES.md.
- Detailed initiative plans in their dedicated documents.
- UI reference evidence and visual constraints in the UI reference and design-instruction documents.

Preserve the distinction between agreed direction, proposed design, candidate data, implemented functionality, and verified behavior.
