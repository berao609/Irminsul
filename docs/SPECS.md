# Irminsul Codex

## Technical Architecture and Product Specification

**Document role:** Long-term product direction, architecture decisions, and feature contracts  
**Repository:** berao609/Irminsul-codex  
**Platform:** Android  
**Current implementation:** Kotlin, Jetpack Compose, Material 3  
**Architecture:** Layered, local-first, deterministic-first, BYOAI; implementation approach subject to evidence-based modernization  
**Last reviewed:** 2026-12-01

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
- A platform or implementation-architecture migration without an explicit, evidence-based decision and review of security, privacy, data ownership, accessibility, performance, maintainability, and operating cost.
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

### 3.1 Android implementation and technology selection

The product remains an Android application. Kotlin, Jetpack Compose, and Material 3 are the current implementation baseline and preferred starting point.

The approved HoYoLAB Experience Modernization may select native Compose, hybrid, WebView, or another suitable Android implementation when a documented requirement and comparative evidence justify it. Evaluate reference fidelity, Android usability/accessibility, security, privacy, account/data boundaries, performance, lifecycle behavior, offline behavior, maintainability, dependencies, and complexity. Prefer the simplest approach that meets the product outcome. Do not change technology merely for novelty or visual convenience.

Any WebView surface must follow the WebView security and lifecycle requirements in `AGENTS.md`. Runtime access to HoYoLAB is not assumed or required.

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

The first transport adapter uses the OpenAI Chat Completions-compatible contract. It can target OpenAI and compatible endpoints, including Gemini's OpenAI compatibility endpoint, DeepSeek, and OpenRouter, subject to each selected model's supported capabilities. Provider identity, endpoint, model, credentials, and consent remain explicit configuration. Providers that require a distinct native protocol, including Anthropic Claude's Messages API, require a separate integration adapter; they must not be represented as fully supported by the compatibility adapter.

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

### 3.21 Historical M54 navigation, Materials placement, and AI entry point (superseded)

This section records the historical M54 baseline only. Its three-destination navigation and centered AI placement are superseded by the whole-app modernization contract in §3.24 and the Phase 2 shell specification in `docs/Irminsul Codex UI Design Instructions.md` §9. Do not treat the navigation or AI placement below as the current redesign target.

The historical primary navigation had three destinations: Home, Visuals, and Account. Account is available in the bottom navigation and through the top app-bar Account shortcut.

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

### 3.24 HoYoLAB Experience Modernization — approved design contract

The project owner approved the whole-app modernization direction and Phase 1 appearance model on 2026-12-01. The binding phase plan and detailed exit gates are in `docs/Irminsul Codex UI Design Instructions.md` §16.

**Approved design authority and scope**
- Redesign the complete experience: app shell/navigation, Home, Visuals/Battle Chronicle, Enhancement Calculator and other tools, Account, and Settings.
- HoYoLAB is the global visual/interaction authority; Battle Chronicle and Calculator captures govern their applicable screen compositions and workflows; Android governs platform usability and integration.
- Label important properties Observed, Inferred, or New design. Existing capture limitations remain binding.
- Security, privacy, credential protection, account isolation, data integrity, deterministic calculations, and honest data states are non-negotiable.
- Existing architecture and navigation may change when a clear user or technical benefit justifies it. Do not preserve or replace them by default.

**Approved implementation direction**
- Kotlin/Jetpack Compose remains the preferred starting point.
- No current evidence justifies hybrid/WebView rendering or a runtime dependency on HoYoLAB.
- Reconsider implementation technology only for a concrete requirement and documented comparison of fidelity, Android UX/accessibility, security/privacy, data boundaries, performance, lifecycle, offline behavior, maintainability, dependencies, and complexity.

**Approved appearance model**
- One semantic theme system contains Light and Dark palettes and four time-adaptive atmospheres: Dawn, Day, Sunset, and Night. They are variants of one token system, not independent design systems.
- Appearance modes: System (default, follows Android appearance), Light (manual override), Dark (manual override), and Time-adaptive (optional local-time mode).
- Approved local-time mapping (2026-12-01): Dawn 05:00–07:00 uses Light; Day 07:00–17:00 uses Light; Sunset 17:00–19:00 uses Dark; Night 19:00–05:00 uses Dark.
- Appearance modes: System (default, follows Android appearance and does not time-switch); Light (manual Light); Dark (manual Dark); Time-adaptive (uses the approved atmosphere/time mapping).
- Re-evaluate on app launch and resume; schedule the next local boundary while active; respond to device clock, date, and time-zone changes. At an exact boundary, the new interval is active.
- Dawn/Day share the existing Light palette; Sunset/Night share the existing Dark palette. No separate atmosphere tint values are approved. Do not invent them.
- The semantic Light/Dark values are recorded in UI Design Instructions §5.1. Typography, spacing, radii, and component baselines are consolidated in §16. The typography role mapping was approved by the project owner on 2026-12-01. The approved mapping and resolver rules are in §5.6.
- Preserve Genshin rarity, element, region, and game-mode identity colors across themes.
- Phase 1 exit gate closed on 2026-12-01 after owner approval of the consolidated design specification, atmosphere mapping, and typography role mapping. Phase 2 may proceed. Do not treat this as approval for implementation beyond the active phase.

**Phase 2 navigation and AI direction**
- The verified current source has Home, Visuals, Tools, and Account destinations plus a centered AI action. Settings is not a standalone destination.
- The owner approved a screen-aware, non-interruptive AI invocation model on 2026-12-01:
  - Ordinary screens expose a compact app-bar AI action when it fits without displacing important screen actions.
  - When the app bar is unsuitable, a feature-owned contextual entry point may be used in a non-obstructive location.
  - Full-screen viewers and interactive experiences hide AI by default. A secondary entry is allowed only when it does not cover content, controls, gestures, or the primary task.
  - Do not use a persistent floating button, overlay, or reserved navigation slot to force AI visibility.
  - Opening and closing the assistant must preserve and restore the user's working state, including selections, inputs, scroll/viewport, and in-progress tool configuration where supported.
  - All entry points invoke the same assistant and shared context compiler.
- The assistant must be screen-aware through explicit structured app context, not UI scraping or screenshot capture.
- The owner approved four evenly distributed primary destinations: Home, Visuals, Tools, and Account, with no reserved or placeholder navigation slot.
- Settings remains within Account; Account is a primary destination. Settings placement was owner-approved separately and is recorded in the UI Design Instructions.
- Each primary destination has an independent navigation stack. Switching tabs preserves each tab's destination and working state; returning restores its prior valid state.
- Ordinary nested destinations retain bottom navigation. System Back and app-bar Back perform the same logical pop, and the app must not exit while an in-app destination remains on the stack.
- Elaborate expanded Visuals views are true full-screen destinations: bottom navigation is hidden completely. Returning restores the previous Visuals destination and working state, including selections, filters, and viewport position where supported. Other full-screen/system/modal exceptions must be justified and restore the prior navigation state.
- AI may use relevant account facts and deterministic results beyond the currently visible screen, while preserving stale/partial/missing states and excluding all authentication secrets. External provider use requires configuration and consent.
- The current AI entry and chat shell do not imply that provider setup, message sending, context transport, or AI responses are active.
- Real-Time Notes remain Home-only. Existing roster decisions remain: no rarity filter, no user-controlled sorting, newest-first release order.

Phase 1's detailed token/component specification and design exit gate were completed and owner-approved on 2026-12-01. Phase 2 shell and initial AI context foundation are implemented on `main`. Shell test commit `6e21714` passed Build #1672 (run `46624897510`), including 49/49 Android 17 emulator instrumentation tests with zero skipped or failed; CodeQL #202 (run `46624897699`) passed. Context model/compiler commits `61c8dd2` and `ca4dc90` passed Build #1673/#1674 and CodeQL #203/#204; context test commit `f66c5df` passed CodeQL #205 but Build #1675 exposed one test-fixture mismatch, corrected in `d3ec11f`. Build #1676 (run `46628230443`) passed lint, all 467 unit tests, APK build, Room schema verification, signature, and both artifacts. CodeQL #206 (run `46628230387`) passed. Build #1677 and CodeQL #207 are documentation-head checks and were in progress when this status was recorded. No physical-device testing is claimed.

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

**Reference date:** 2026-12-01  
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
- The AI entry point remains a presentation shell. Account settings supports the first OpenAI-compatible provider configuration (HTTPS endpoint and model), stores API keys with Android Keystore, and records explicit versioned consent bound to provider identity, endpoint, and model. The agent orchestrator requires a persisted authorization check before any provider request or tool execution. Provider HTTP transport, JSON serialization, and the live message/response workflow are not implemented yet.
- The full Account Command Center graph experience is a product direction, not a completed feature.
- Earlier UI Revamp Batches 1–9 are recorded as completed/merged, with device-acceptance qualifications retained in the milestone history. The approved whole-app HoYoLAB Experience Modernization supersedes the former Batch 10/11 split; documentation is being aligned and implementation has not started.
- The Agent Reliability initiative completed Phases 1 and 2 and merged through PR #19 at c0c2bc5a4ae00e76aaca691de4668c485d897f1b. Phase 3 has initial Compose coverage but remains incomplete and paused. Do not resume it automatically. See docs/AGENT_RELIABILITY_ENFORCEMENT_PLAN.md for the verified remaining scope.

### 4.3 Historical starting baseline

The early implementation snapshot recorded in the original version of this document was inspected on 2026-11-24. Its package layout, configuration versions, and risk list are historical. Do not use them as current repository facts.

The initial app was concentrated in MainActivity and HoYoLabClient, used ordinary preferences for credentials, and had missing-versus-zero and export-filtering risks. Later milestones introduced the layered account model, repository boundaries, Room, secure credential storage, and presentation extraction. Always inspect current source before making implementation decisions.

---

## 5. Architecture overview

The application uses a single native Android module with Kotlin, Jetpack Compose, and Material 3. Keep the existing layered boundaries:

- **Presentation:** Compose screens, navigation, ViewModels, and observable UI state.
- **Domain:** provider-independent account models, validation, calculations, and recommendations.
- **Data:** Room persistence, local sources, mapping, and import/export.
- **Integration:** HoYoLAB transport, AI provider adapters, and platform security services.

The composition root wires concrete implementations. Keep dependencies explicit and testable. The detailed engineering constraints and prohibited dependencies are defined in `AGENTS.md`; do not duplicate them here.

## 6. Account data model

The normalized account model is the shared source of truth for account viewing, deterministic analysis, export mapping, and future AI context.

- Preserve raw source payloads where required for lossless export and future remapping.
- Map provider payloads into provider-independent domain types at the data boundary.
- Keep section-level availability, freshness, retrieval time, and failure state.
- Distinguish real zero/false values from missing, unavailable, stale, malformed, and failed data.
- Preserve identity across UID/server boundaries. Do not merge distinct equipment instances by template ID.

The detailed model and section contracts remain in the original domain definitions and source implementation. Do not create a second authoritative model for individual screens.

## 7. Local storage and account history

Room stores normalized account records and bounded raw snapshot chunks. Snapshot reads that span related rows must be consistent. Retention, migration, and account deletion must preserve user data and account isolation.

- Restore the latest valid snapshot for the active UID before requesting a full refresh.
- Keep private Daily Note/profile cache channels separate from portable account export.
- Preserve last-known-good values when a refresh fails.
- Keep credentials outside account snapshot tables and JSON exports.
- Historical retention, encrypted backup, and cloud synchronization remain separate decisions.

## 8. HoYoLAB integration

HoYoLAB access is an external integration, not a domain dependency. Keep endpoint details, authentication, request signing, response parsing, and provider-specific errors behind the integration/data boundary.

Portable account retrieval, private Daily Note/profile retrieval, and visual asset loading have separate owners. Do not add a second coordinator or duplicate requests without a demonstrated consumer and ownership need.

HoYoLAB endpoints and payloads may change. Validate response shape and preserve partial success. Never convert malformed or missing data into successful empty values.

## 9. Deterministic account intelligence

Deterministic application logic is authoritative for calculations, validation, and supported recommendations.

Current foundations include character/build assessment, stat reconciliation, account data confidence, roster/equipment gaps, and a balanced recommendation order. The system must explain the account evidence, assumptions, and unknowns behind a result.

Candidate progression data remains separate from trusted production cost records. M51 did not approve a source for automated bulk cost ingestion or bundled production cost redistribution. Do not promote candidate costs to trusted status without a new source-rights and validation decision.

Full account-relative investment, farming, pull, and resource optimization require validated evidence, complete relevant account inputs, and explicit user goals. Do not invent scores or fill missing evidence with defaults.

## 10. BYOAI and Context-Aware Assistant

The intended AI experience lets users configure a provider and invoke an assistant from the active app workflow. The assistant must understand the user's current working state, not only stored account data. It is an on-demand assistant, hidden by default, invoked through the owner-approved screen-aware app-bar or feature-owned contextual affordance.

### 10.1 Context architecture

- Keep provider APIs and transport behind provider adapters. The context model/compiler must remain independent of the selected AI provider.
- Use feature-owned context adapters/providers to expose relevant current state through a shared, typed, versionable contract. Examples include character details, enhancement calculator, lineup simulator, interactive map, and external integrations such as Paimon.moe or Akasha when implemented.
- The context compiler combines the active feature context with only the additional account facts and deterministic domain results required by the request. It must not create a duplicate account/tool-state store or require every feature to build a separate AI integration.
- Prefer structured JSON as the internal context representation. Context is request input, not a visible chat message or chatbox transcript.
- Current working state includes relevant user-edited selections, targets, filters, simulator configurations, map state, and calculated results, not just persisted account records.
- The typed context contract and provider-independent compiler are implemented in `app/src/main/java/com/irminsul/codex/domain/assistant/AssistantContext.kt` and `AssistantContextCompiler.kt`. Schema v1 uses typed context sections, explicit data-quality states, source/provenance timestamps, and assumptions. The compiler requires one active-feature contribution, includes only requested supporting sections, marks absent requested providers as unavailable, preserves stale/partial states, rejects duplicate contributions, and rejects known credential-related field names.
- Character Details and Enhancement Calculator now have feature-owned providers. Character Details captures the selected normalized character build and source data quality. The calculator captures current subject/item, levels, ascension rank, talent targets, filters, catalogue availability, deterministic material requirements, and saved inventory lookup state. Calculator material totals come only from the existing deterministic plan result; the provider does not calculate or infer costs. Unknown inventory quantities remain null and are distinguished from completed lookups. Both providers are compiled on assistant invocation; no screenshot or continuous screen capture is used.
- Generate or refresh context on assistant invocation or when a request requires newer relevant state. Do not continuously capture screenshots, scrape rendered UI, or transmit the entire account by default.
- Preserve source/provenance, freshness, assumptions, and data-quality states (available, stale, partial, missing, unavailable, or failed). Never coerce missing values to zero or present stale/partial data as complete/current.
- Numerical calculations, validation, and authoritative game/account rules remain in deterministic application/domain logic. AI may interpret their outputs but must not replace them with guesses.
- Never send HoYoLAB cookies, provider keys, session headers, passwords, or unrelated raw account payloads as prompt context.

### 10.2 Assistant actions

- The assistant may invoke supported application capabilities through an explicit action boundary. Actions must call existing application/domain functions rather than mutate arbitrary internal state.
- Validate action inputs and current state in the application layer. Require user confirmation before consequential, destructive, or persistent changes; clearly communicate the proposed change.
- Preserve user control, account isolation, and data integrity. Report rejected, failed, or partially completed actions honestly; do not claim success without application confirmation.
- Read-only context access and permission to perform an action are separate capabilities.

### 10.3 Provider and implementation status

- External provider use requires user configuration and consent.
- The AI entry point remains a UI shell. The typed context contract/compiler and Character Details, Enhancement Calculator, and Lineup Simulator context providers are implemented. Account settings now supports OpenAI-compatible endpoint/model configuration, Keystore-protected API-key storage, and explicit versioned consent tied to the saved provider configuration. The agent orchestrator blocks before transport or tool execution unless configuration, credential availability, and consent are valid. Provider HTTP transport, JSON serialization, and the live message/response workflow remain unimplemented. Do not imply active AI responses or action capabilities.
- Do not imply a functioning provider workflow or action capability from the existence of the UI shell alone.

Open provider candidates include OpenAI, Google Gemini, and Anthropic. Verify current API capabilities, pricing, and terms before selecting a baseline.

## 11. Account Command Center

The long-term Account Command Center combines an actionable dashboard, account relationship exploration, and context-aware AI. It should prioritize account condition, data freshness, development priorities, resources, and explainable next actions.

Graph nodes and relationships must come from account or trusted game data. Dashboard, graph, and AI must use the same normalized account model and deterministic results. The graph implementation remains open; evaluate accessibility, interaction, performance, licensing, and maintenance before selecting an approach.

## 12. Security, privacy, and verification

`AGENTS.md` is the authoritative source for detailed security, credential handling, network hardening, testing, CI, and release rules. This specification records product-specific privacy boundaries:

- Account data remains local-first. No mandatory project-operated backend is approved.
- HoYoLAB credentials and future AI provider keys are secrets. Keep them out of logs, exports, source control, and AI prompts.
- External AI context requires user configuration and consent. Send only the minimum relevant account facts.
- JSON export contains selected supported sections; it is not a complete raw API archive.
- Missing, stale, partial, unavailable, and failed states must remain visible to users.
- Build, unit, instrumentation, CI, and physical-device verification are separate evidence. A skipped check is not a pass.

Use `docs/PROGRESS_MILESTONES.md` for the current verified implementation state. Do not copy CI run histories into this specification.

## 13. Implementation direction

This section records dependencies, not a separate task list. Current work and next actions are owned by `docs/PROGRESS_MILESTONES.md`.

| Area | Current state |
|---|---|
| Account model and deterministic diagnostics | Core foundations implemented. |
| Local storage and restoration | Room snapshots, chunked raw data, private cache channels, and startup restoration implemented. |
| Account-relative investment | Contract and initial evidence foundations exist; complete ranking requires trusted game knowledge and validated inputs. |
| Progression costs | Candidate character/weapon data exists; no trusted source is approved for production cost ingestion. |
| BYOAI | Entry-point shell only; provider workflow not implemented. |
| Account Command Center | Home and Visuals surfaces exist; full relationship explorer and proactive experience remain planned. |
| UI modernization | Whole-app HoYoLAB Experience Modernization approved; Phase 1 complete and Phase 2 shell implementation underway. Latest source commit `9c6fa7a13667e39ded0cc2d2d4ccfbce11b40539`; CI pending. See `docs/PROGRESS_MILESTONES.md` and UI Design Instructions. |
| Agent Reliability | Phase 1 and Phase 2 completed and merged in PR #19. Phase 3 is paused and incomplete; see Milestone 121 and the unchanged initiative plan. |

Do not resume paused initiatives or implement proposed capabilities without user authorization.


## 14. Acceptance criteria by capability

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

## 15. Open architectural decisions

These decisions remain deferred unless a later approved decision resolves them.

### 15.1 Multiple accounts

Confirm the desired account-switching workflow, separate credentials, snapshots, goals, data isolation, and import/export behavior. Avoid a model that prevents future account separation.

### 15.2 Historical retention

Choose retention periods for snapshots and raw payloads based on storage size, trend value, sync frequency, and user control. Raw payloads may need shorter retention than normalized snapshots.

### 15.3 Encrypted account backup

Define the threat model, encryption, recovery, and key-loss behavior before implementation. This is separate from ordinary JSON export and credential encryption.

### 15.4 Initial AI provider baseline

Select providers and models based on current API stability, structured output, tool calling, streaming, availability, cost, accessibility, and maintenance. Do not assume provider feature parity.

### 15.5 Graph implementation

Evaluate custom Compose implementation versus a graph library using interaction quality, layout, performance, accessibility, maintenance, and licensing.

### 15.6 Optional cloud synchronization

Not part of the current baseline. Any future cloud sync requires decisions about authentication, conflict resolution, encryption, privacy, hosting, and operating cost.

### 15.7 Database encryption

Assess the threat model and implementation cost. Credential encryption is required independently.

### 15.8 Trusted external game-data sources

No M51 source was approved for automated bulk ingestion or bundled production cost redistribution. Revisit only with documented rights, access method, attribution, retention/deletion obligations, technical stability, and explicit source-registry permission.

---

