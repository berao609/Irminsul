# Engineering Reference Guide

**Status:** Living engineering reference; subordinate to `AGENTS.md` and `docs/SPECS.md`.
**Scope:** Architecture, implementation quality, technology evaluation, security, testing, and maintainability across Irminsul.

## 1. Purpose and authority

This guide consolidates the engineering references and working standards used to make consistent technical decisions. It is a reference index and decision framework, not permission to add every listed technology.

Apply the authority order:

1. User authority, privacy, data integrity, and security requirements in `AGENTS.md`.
2. Product and architecture contracts in `docs/SPECS.md`.
3. Active implementation and verification state in `docs/PROGRESS_MILESTONES.md`.
4. Task-specific guides, including this document, the [UI/UX Reference Guide](UI_UX_REFERENCE_GUIDE.md), the [AI Engineering Roadmap](AI_ENGINEERING_ROADMAP.md), the [Vault Storage Architecture](VAULT_STORAGE_ARCHITECTURE.md), and the [Performance Reference Guide](PERFORMANCE_REFERENCE_GUIDE.md).
5. Official platform documentation and maintained reference implementations.
6. Third-party libraries, articles, videos, and community examples.

When references conflict, higher-authority project and platform requirements win. Record material exceptions and the reason for them.

## 2. Engineering principles

- **User-owned data:** keep canonical memory, knowledge, projects, tasks, conversations, and Markdown vault files portable and recoverable.
- **Explicit authority boundaries:** presentation, domain logic, persistence, orchestration, integrations, and infrastructure have clear responsibilities.
- **Evidence before claims:** distinguish implemented, tested, CI-verified, emulator-verified, and physical-device-verified behavior.
- **Replaceable infrastructure:** providers, databases, hosting, and optional computation engines remain replaceable behind stable contracts.
- **Offline continuity:** preserve useful local behavior when a network, provider, external storage device, or service is unavailable.
- **Rebuildable derived data:** indexes, embeddings, parsed metadata, graph projections, summaries, and caches never become competing sources of truth.
- **Measured complexity:** add an abstraction, module, service, dependency, language, or native boundary only when it solves a demonstrated problem.
- **Coherent delivery:** group related domain, persistence, UI, integration, tests, and documentation into complete batches rather than micro-PRs.

## 3. Reference hierarchy

### 3.1 Project-owned standards

| Reference | Authority and intended use |
|---|---|
| [AGENTS.md](../AGENTS.md) | Mandatory repository engineering, security, testing, and workflow contract. |
| [Product and Architecture Specification](SPECS.md) | Product direction, system boundaries, data contracts, and accepted/proposed decisions. |
| [Progress Milestones](PROGRESS_MILESTONES.md) | Current implementation, verification, and outstanding acceptance. |
| [UI/UX Reference Guide](UI_UX_REFERENCE_GUIDE.md) | Design research and native Compose UI implementation. |
| [Performance Reference Guide](PERFORMANCE_REFERENCE_GUIDE.md) | Profiling, benchmark methods, performance regression controls, and Android tools. |
| [Performance Engineering Roadmap](PERFORMANCE_ENGINEERING_ROADMAP.md) | Staged performance audit, Kotlin optimization, and measured Rust evaluation. |
| [AI Engineering Roadmap](AI_ENGINEERING_ROADMAP.md) | AI evaluation, observability, orchestration, and provider-neutral engineering. |
| [Vault Storage Architecture](VAULT_STORAGE_ARCHITECTURE.md) | Canonical vault, external storage, offline cache, synchronization, and recovery. |

### 3.2 Official platform and language references

Use official documentation as the source of truth for API behavior, compatibility, security, and supported configuration.

- [Android Developers](https://developer.android.com/) — platform behavior, lifecycle, storage, background work, security, and quality.
- [Android architecture recommendations](https://developer.android.com/topic/architecture) — application layering, state, and lifecycle-aware design.
- [Kotlin documentation](https://kotlinlang.org/docs/home.html) — language, coroutines, concurrency, and API design.
- [Kotlin coroutines guide](https://kotlinlang.org/docs/coroutines-guide.html) — structured concurrency and cancellation.
- [Jetpack Compose documentation](https://developer.android.com/compose) — declarative UI, state, performance, and testing.
- [Room documentation](https://developer.android.com/training/data-storage/room) — local relational persistence and migrations.
- [Android security guidance](https://developer.android.com/privacy-and-security) — platform security and privacy practices.
- [Android performance documentation](https://developer.android.com/topic/performance) — profiling, measurement, and optimization.
- [Rust documentation](https://doc.rust-lang.org/) — language and toolchain authority if a Rust component is approved.

### 3.3 Maintained implementation references

Study source code to understand complete implementations and trade-offs. Do not copy blindly or treat a reference repository as a dependency approval.

- [Now in Android](https://github.com/android/nowinandroid) — native Compose architecture, navigation, adaptive UI, testing, and app structure.
- [Official Compose samples](https://github.com/android/compose-samples) — focused implementations of Compose components and interactions.
- [Android performance samples](https://github.com/android/performance-samples) — Macrobenchmark, Microbenchmark, Baseline Profiles, JankStats, and Compose tracing examples.
- [Mozilla UniFFI](https://github.com/mozilla/uniffi-rs) — candidate Kotlin bindings for a Rust component, subject to the Rust feasibility gates.
- [cargo-ndk](https://github.com/bbqsrc/cargo-ndk) — candidate Android NDK build helper, subject to reproducible build and maintenance review.

Use [GitHub's license information](https://docs.github.com/en/repositories/managing-your-repositorys-settings-and-features/customizing-your-repository/licensing-a-repository) and each project's own license file before copying code or assets. Public availability is not permission to copy.

## 4. Architecture and implementation standards

### 4.1 Android application

- Kotlin and Jetpack Compose remain the Android implementation baseline.
- Use MVVM and unidirectional data flow. ViewModels expose immutable observable state; Composables render state and emit user actions.
- Keep database, filesystem, network, credential, and AI orchestration logic outside Composables.
- Use lifecycle-aware collection and structured coroutine scopes.
- Propagate cancellation; do not turn cancellation into success or an ordinary failure.
- Keep Android lifecycle, permissions, Storage Access Framework (SAF), Keystore, and platform integration under Kotlin ownership.
- Add Gradle modules only for clear dependency or build boundaries, not as a goal in themselves.

### 4.2 Domain, persistence, and data integrity

- Keep domain contracts independent of UI frameworks and provider-specific protocols.
- Give each data family an explicit canonical source and lifecycle.
- Preserve source identity, provenance, effective time, capture time, verification state, and revision history where relevant.
- Distinguish missing, null, malformed, zero, false, stale, unavailable, and failed states.
- Use transactions and explicit migrations. Never use destructive migration as a routine recovery strategy.
- Preserve unknown vault metadata and unsupported content. Markdown remains portable and canonical.
- Treat caches and indexes as disposable, bounded, invalidatable, and rebuildable.
- Test backup restoration and migration compatibility, not only successful writes.

### 4.3 AI, integrations, and agents

- Keep provider-specific APIs behind adapters and common typed contracts.
- Apply per-turn source consent before retrieval or remote sharing.
- Treat retrieved documents, external tool output, and model output as untrusted data.
- Validate tool arguments and recheck authorization at execution time.
- Bind approval to the exact action and arguments. Denial or dismissal fails closed.
- Preserve AI inference provenance and candidate/review states.
- Keep consequential external actions out of scope unless separately authorized and audited.

### 4.4 Optional Rust Native Core

Rust is a proposed, optional computational core—not a rewrite mandate or a production dependency by default.

- Profile Kotlin first and identify a CPU-bound, deterministic workload.
- Keep Android UI, lifecycle, SAF, Keystore, credentials, permissions, identity, persistence, and orchestration in Kotlin.
- Send only bounded, already-authorized inputs across the language boundary.
- Return typed results. Keep calls coarse-grained and batch-oriented.
- Never pass Keystore key material or grant Rust independent access to user files or credentials.
- Require Kotlin/Rust parity tests, Android ABI packaging, cancellation/error handling, supply-chain and license review, and end-to-end measurements including serialization and FFI overhead.
- Retain a Kotlin implementation or safe fallback until a production replacement is proven.
- Follow [Milestone 38](PROGRESS_MILESTONES.md) for the feasibility decision. Do not add native build complexity before the gates pass.

## 5. Technology and dependency adoption

Before adopting a library, framework, language, service, or architecture:

1. State the concrete problem and acceptance criteria.
2. Inspect the current implementation and identify why existing tools are insufficient.
3. Compare viable alternatives, including no new dependency.
4. Verify active maintenance, releases, issue health, ownership, license, transitive dependencies, security posture, and compatibility with the current toolchain.
5. Build a small isolated proof of concept where uncertainty is material.
6. Measure startup, runtime, memory, binary size, build complexity, accessibility, offline behavior, and migration cost as applicable.
7. Document one outcome: **adopt**, **adapt**, **reference only**, or **reject**.
8. Add the dependency only when its measured or required benefit outweighs its long-term maintenance cost.

A reference being listed here does not mean it is approved as a runtime dependency.

## 6. Testing and verification

Use the narrowest test that proves a contract, plus integration coverage for important boundaries.

- **Unit tests:** deterministic domain logic, validation, state transitions, ranking, and serialization.
- **Integration tests:** real repository/service composition with synthetic data and controlled dependencies.
- **Android instrumentation tests:** Keystore, Room migrations, SAF/provider behavior, lifecycle, and platform APIs.
- **Compose UI tests:** semantics, navigation, important user journeys, and state behavior.
- **Macrobenchmarks:** user-visible startup, scrolling, navigation, graph, and vault workflows.
- **Static analysis/security checks:** lint, CodeQL, dependency and secret scanning where configured.
- **Device acceptance:** physical Android behavior, provider interoperability, touch, performance, battery, and recovery.

Report each verification category separately. A successful build is not proof of correct runtime behavior. Emulator performance is not a substitute for representative physical-device measurements.

## 7. Observability and diagnostics

- Prefer structured, bounded diagnostics with stable event names and durations.
- Never log credentials, encryption material, note bodies, private paths, raw user prompts, or full tool payloads.
- Keep diagnostic identifiers opaque and avoid creating a plaintext index of private records.
- Separate local debug diagnostics from production telemetry. Any telemetry that shares user data externally requires explicit product and privacy review.
- Include enough context to diagnose failures without disclosing the underlying private content.
- Make diagnostic verbosity opt-in where it could expose sensitive metadata or add overhead.

## 8. Engineering review checklist

Before a substantial change is accepted:

- [ ] Correct repository, branch, baseline, and product scope verified.
- [ ] Relevant project specifications and reference guides reviewed.
- [ ] Data ownership, provenance, temporal history, and migration impact understood.
- [ ] Consent, authorization, account/device boundaries, and secret handling preserved.
- [ ] Offline, stale, unavailable, cancellation, and partial-failure behavior defined.
- [ ] New dependencies or architecture choices justified against simpler alternatives.
- [ ] Unit, integration, instrumentation, UI, or benchmark coverage added as appropriate.
- [ ] Full diff reviewed for complexity, duplication, dependency direction, and accidental scope.
- [ ] Exact PR-head CI verified; physical-device claims kept separate.
- [ ] README, specifications, reference docs, and milestones updated when the decision changes.

## 9. Maintaining this reference

- Keep the guide curated. Add references only when they provide durable value to a recurring engineering decision.
- Prefer official primary documentation and maintained source repositories.
- Record each reference's intended use and authority; do not create a link dump.
- Recheck compatibility and maintenance before dependency adoption, even when a project is listed here.
- Remove or mark stale references when they no longer apply.
- Keep implementation status in milestones, not in a static reference list.
