# Engineering Architecture

**Status:** Central engineering authority for Irminsul.
**Scope:** System structure, architecture, storage, AI engineering, retrieval, performance, security, Rust, testing, and optimization.

## Purpose and authority

Use this file as the single engineering reference for technical design and implementation direction. It combines architecture standards, technical references, and future engineering plans.

- `AGENTS.md` remains the mandatory governance and workflow authority.
- `docs/SPECS.md` defines product requirements and product decisions.
- `docs/PROGRESS_MILESTONES.md` records implementation status and verification evidence.
- `docs/UI_UX_REFERENCE_GUIDE.md` defines all UI and UX references, plans, and preferences.
- A proposed design is not an implemented feature. A passing build is not proof of runtime or device behavior.

## Contents

- [Engineering standards](#engineering-standards)
- [Rust Native Core direction](#rust-native-core-direction)
- [Performance reference](#performance-reference)
- [Performance engineering roadmap](#performance-engineering-roadmap)
- [AI engineering architecture and roadmap](#ai-engineering-architecture-and-roadmap)
- [Retrieval evaluation](#retrieval-evaluation)
- [Vault and external storage architecture](#vault-and-external-storage-architecture)

## Engineering standards

### 1. Purpose and authority

This guide consolidates the engineering references and working standards used to make consistent technical decisions. It is a reference index and decision framework, not permission to add every listed technology.

Apply the authority order:

1. User authority, privacy, data integrity, and security requirements in `AGENTS.md`.
2. Product and architecture contracts in `docs/SPECS.md`.
3. Active implementation and verification state in `docs/PROGRESS_MILESTONES.md`.
4. Task-specific guides, including this document, the [UI/UX Reference Guide](UI_UX_REFERENCE_GUIDE.md), the [AI Engineering Roadmap](ENGINEERING_ARCHITECTURE.md), the [Vault Storage Architecture](ENGINEERING_ARCHITECTURE.md), and the [Performance reference](ENGINEERING_ARCHITECTURE.md).
5. Official platform documentation and maintained reference implementations.
6. Third-party libraries, articles, videos, and community examples.

When references conflict, higher-authority project and platform requirements win. Record material exceptions and the reason for them.

### 2. Engineering principles

- **User-owned data:** keep canonical memory, knowledge, projects, tasks, conversations, and Markdown vault files portable and recoverable.
- **Explicit authority boundaries:** presentation, domain logic, persistence, orchestration, integrations, and infrastructure have clear responsibilities.
- **Evidence before claims:** distinguish implemented, tested, CI-verified, emulator-verified, and physical-device-verified behavior.
- **Replaceable infrastructure:** providers, databases, hosting, and optional computation engines remain replaceable behind stable contracts.
- **Offline continuity:** preserve useful local behavior when a network, provider, external storage device, or service is unavailable.
- **Rebuildable derived data:** indexes, embeddings, parsed metadata, graph projections, summaries, and caches never become competing sources of truth.
- **Measured complexity:** add an abstraction, module, service, dependency, language, or native boundary only when it solves a demonstrated problem.
- **Coherent delivery:** group related domain, persistence, UI, integration, tests, and documentation into complete batches rather than micro-PRs.

### 3. Reference hierarchy

#### 3.1 Project-owned standards

| Reference | Authority and intended use |
|---|---|
| [AGENTS.md](../AGENTS.md) | Mandatory repository engineering, security, testing, and workflow contract. |
| [Product and Architecture Specification](SPECS.md) | Product direction, system boundaries, data contracts, and accepted/proposed decisions. |
| [Progress Milestones](PROGRESS_MILESTONES.md) | Current implementation, verification, and outstanding acceptance. |
| [UI/UX Reference Guide](UI_UX_REFERENCE_GUIDE.md) | Design research and native Compose UI implementation. |
| [Performance reference](ENGINEERING_ARCHITECTURE.md) | Profiling, benchmark methods, performance regression controls, and Android tools. |
| [Performance engineering roadmap](ENGINEERING_ARCHITECTURE.md) | Staged performance audit, Kotlin optimization, and measured Rust evaluation. |
| [AI Engineering Roadmap](ENGINEERING_ARCHITECTURE.md) | AI evaluation, observability, orchestration, and provider-neutral engineering. |
| [Vault Storage Architecture](ENGINEERING_ARCHITECTURE.md) | Canonical vault, external storage, offline cache, synchronization, and recovery. |

#### 3.2 Official platform and language references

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

#### 3.3 Maintained implementation references

Study source code to understand complete implementations and trade-offs. Do not copy blindly or treat a reference repository as a dependency approval.

- [Now in Android](https://github.com/android/nowinandroid) — native Compose architecture, navigation, adaptive UI, testing, and app structure.
- [Official Compose samples](https://github.com/android/compose-samples) — focused implementations of Compose components and interactions.
- [Android performance samples](https://github.com/android/performance-samples) — Macrobenchmark, Microbenchmark, Baseline Profiles, JankStats, and Compose tracing examples.
- [Mozilla UniFFI](https://github.com/mozilla/uniffi-rs) — candidate Kotlin bindings for a Rust component, subject to the Rust feasibility gates.
- [cargo-ndk](https://github.com/bbqsrc/cargo-ndk) — candidate Android NDK build helper, subject to reproducible build and maintenance review.

Use [GitHub's license information](https://docs.github.com/en/repositories/managing-your-repositorys-settings-and-features/customizing-your-repository/licensing-a-repository) and each project's own license file before copying code or assets. Public availability is not permission to copy.

### 4. Architecture and implementation standards

#### 4.1 Android application

- Kotlin and Jetpack Compose remain the Android implementation baseline.
- Use MVVM and unidirectional data flow. ViewModels expose immutable observable state; Composables render state and emit user actions.
- Keep database, filesystem, network, credential, and AI orchestration logic outside Composables.
- Use lifecycle-aware collection and structured coroutine scopes.
- Propagate cancellation; do not turn cancellation into success or an ordinary failure.
- Keep Android lifecycle, permissions, Storage Access Framework (SAF), Keystore, and platform integration under Kotlin ownership.
- Add Gradle modules only for clear dependency or build boundaries, not as a goal in themselves.

#### 4.2 Domain, persistence, and data integrity

- Keep domain contracts independent of UI frameworks and provider-specific protocols.
- Give each data family an explicit canonical source and lifecycle.
- Preserve source identity, provenance, effective time, capture time, verification state, and revision history where relevant.
- Distinguish missing, null, malformed, zero, false, stale, unavailable, and failed states.
- Use transactions and explicit migrations. Never use destructive migration as a routine recovery strategy.
- Preserve unknown vault metadata and unsupported content. Markdown remains portable and canonical.
- Treat caches and indexes as disposable, bounded, invalidatable, and rebuildable.
- Test backup restoration and migration compatibility, not only successful writes.

#### 4.3 AI, integrations, and agents

- Keep provider-specific APIs behind adapters and common typed contracts.
- Apply per-turn source consent before retrieval or remote sharing.
- Treat retrieved documents, external tool output, and model output as untrusted data.
- Validate tool arguments and recheck authorization at execution time.
- Bind approval to the exact action and arguments. Denial or dismissal fails closed.
- Preserve AI inference provenance and candidate/review states.
- Keep consequential external actions out of scope unless separately authorized and audited.


### 5. Technology and dependency adoption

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

### 6. Testing and verification

Use the narrowest test that proves a contract, plus integration coverage for important boundaries.

- **Unit tests:** deterministic domain logic, validation, state transitions, ranking, and serialization.
- **Integration tests:** real repository/service composition with synthetic data and controlled dependencies.
- **Android instrumentation tests:** Keystore, Room migrations, SAF/provider behavior, lifecycle, and platform APIs.
- **Compose UI tests:** semantics, navigation, important user journeys, and state behavior.
- **Macrobenchmarks:** user-visible startup, scrolling, navigation, graph, and vault workflows.
- **Static analysis/security checks:** lint, CodeQL, dependency and secret scanning where configured.
- **Device acceptance:** physical Android behavior, provider interoperability, touch, performance, battery, and recovery.

Report each verification category separately. A successful build is not proof of correct runtime behavior. Emulator performance is not a substitute for representative physical-device measurements.

### 7. Observability and diagnostics

- Prefer structured, bounded diagnostics with stable event names and durations.
- Never log credentials, encryption material, note bodies, private paths, raw user prompts, or full tool payloads.
- Keep diagnostic identifiers opaque and avoid creating a plaintext index of private records.
- Separate local debug diagnostics from production telemetry. Any telemetry that shares user data externally requires explicit product and privacy review.
- Include enough context to diagnose failures without disclosing the underlying private content.
- Make diagnostic verbosity opt-in where it could expose sensitive metadata or add overhead.

### 8. Engineering review checklist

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

### 9. Maintaining this reference

- Keep the guide curated. Add references only when they provide durable value to a recurring engineering decision.
- Prefer official primary documentation and maintained source repositories.
- Record each reference's intended use and authority; do not create a link dump.
- Recheck compatibility and maintenance before dependency adoption, even when a project is listed here.
- Remove or mark stale references when they no longer apply.
- Keep implementation status in milestones, not in a static reference list.

## Rust backend processing architecture

### 1. Adopted direction

**Decision: Rust is the target implementation language for Irminsul backend processing.** The existing Android application remains Kotlin and Jetpack Compose. The current Python automation service remains operational during migration; it is a compatibility baseline and rollback path, not the long-term backend implementation.

This decision is about backend ownership and reliability, not a blanket claim that Rust makes every workload faster. Rust will own the server-side execution engine, durable orchestration, worker processing, and backend service once each migrated capability passes contract and recovery tests.

The target is one Rust workspace with reusable domain crates and deployable service/worker binaries. Keep the domain core independent of HTTP, database, provider, and platform details. A single service process may host several logical modules; do not split them into microservices without a measured operational need.

### 2. Target responsibility boundaries

| Area | Owner | Contract |
|---|---|---|
| Android UI and lifecycle | Kotlin / Compose | Native presentation, navigation, lifecycle, accessibility, bounded background work |
| Android platform security | Kotlin / Android Keystore | Device credentials, local key access, SAF permissions, user authorization |
| Android local persistence | Kotlin / Room | Encrypted local memory and conversation records; explicit migrations |
| Backend domain and execution | Rust | Deterministic state transitions, durable run orchestration, queue policy, worker lifecycle, retry and recovery |
| Backend API | Rust service | Versioned HTTPS API, device authentication, validation, rate/size limits |
| Backend persistence | Rust adapters | SQLite single-instance baseline, explicit migrations, transaction boundaries |
| Provider integrations | Rust adapters | Bounded outbound requests, provider-neutral contracts, secret isolation |
| Canonical user vault | User-owned files | Markdown and ordinary files remain portable and user-controlled |

Kotlin remains the authority for Android identity, consent, platform permissions, SAF document handles, and Android Keystore. Rust backend services enforce server-side device identity, authorization, and service policy. Neither side may infer permission from a cached credential alone.

### 3. Rust workspace and service shape

Create a Rust workspace under `backend/rust/`. Initial crate boundaries should be practical rather than excessively fragmented:

- **domain / execution core:** provider-neutral run state machine, events, effects, tool-call lifecycle, idempotency identifiers, budgets, and typed failure states. The transition function must be pure and deterministic.
- **service / API:** versioned HTTP routes, pairing and device authentication, input validation, and service composition. Axum is the preferred HTTP candidate.
- **persistence:** SQLite repositories, transactions, schema migrations, queue claims, leases, and durable checkpoints. SQLx is the preferred async SQLite candidate; retain single-instance SQLite semantics until a separate database migration is tested.
- **worker:** Tokio-driven scheduling and bounded task execution. Worker effects must be recorded before and after side effects. A worker must stop when its lease is lost or cancellation is observed.
- **provider adapters:** bounded HTTPS clients with redirect rejection, response-size limits, explicit timeouts, and sanitized failures.
- **cryptography:** versioned authenticated-encryption envelopes for backend-owned payloads. Preserve the existing Python AES-256-GCM envelope and associated-data semantics during compatibility migration. Keys remain deployment-managed and outside the database and repository.

Axum, Tokio, SQLx, and the selected cryptographic crates are preferred candidates, not permission to add unreviewed dependencies. Pin and review versions, licenses, transitive dependencies, maintenance, and security advisories before adoption.

The first Rust backend must remain a modular monolith. Do not add Wasmtime, arbitrary executable plugins, or a separate microservice for every domain.

### 4. Execution model

Use the Noura-inspired separation between a pure state machine and an effect driver, adapted to Irminsul's permissions and data model.

The state machine consumes a current state and an event, then returns a new state and explicit effects. It performs no network, database, clock, filesystem, or credential operations.

The driver executes effects and persists the checkpoint before advancing. It must distinguish:

- not started;
- awaiting user approval;
- approved and ready;
- executing;
- completed;
- rejected or cancelled;
- failed before a side effect;
- outcome unknown after an interrupted or ambiguous side effect.

Every side-effecting call receives a stable run/step/call identity and idempotency key. The key must reach the actual execution adapter. A database uniqueness constraint alone is not end-to-end idempotency. External systems that do not support idempotency must use conservative outcome reconciliation and must never be replayed automatically when the result is uncertain.

Keep exact-call approval bound to the canonical call ID and arguments. Revalidate user/device authorization, capability grant, target revision, and approval immediately before execution. Store only the minimum encrypted data needed for recovery and audit.

Chat and agents should converge on this shared execution contract. The existing Android provider-neutral orchestrator can remain the UI-facing client while backend execution moves to Rust. Do not create a second independent agent policy engine.

### 5. Python-to-Rust migration and compatibility

The existing Python service currently owns device pairing, automation schedules, event triggers, durable queue state, worker leases, cancellation, and the read-only provider worker. It must not be removed or replaced in one unverified cutover.

Migration sequence:

1. Freeze and document the current HTTP, authentication, encryption-envelope, SQLite schema, queue, lease, and worker contracts as executable compatibility fixtures.
2. Implement the pure Rust execution/domain core and deterministic tests.
3. Implement Rust persistence and service behavior against isolated copies of the existing SQLite schema. Verify migration and rollback behavior.
4. Implement the Rust HTTP API and worker with endpoint and payload parity. Run the same contract suite against Python and Rust.
5. Test process termination at every durable boundary, duplicate delivery, lease expiry, cancellation, key loss, corrupted ciphertext, database contention, and provider timeout.
6. Deploy Rust in a controlled environment using a restorable database copy. Verify backups and restore before any production cutover.
7. Switch service traffic only after parity, security review, operational checks, and rollback rehearsal pass.
8. Retain the Python implementation until the Rust service has completed the agreed acceptance period. Remove Python only after no deployment, data migration, or rollback path depends on it.

Never allow Python and Rust to concurrently mutate the same production SQLite database during a shadow comparison. Use isolated database copies or a single active writer.

Preserve existing API paths and client behavior unless a versioned migration is explicitly designed. Preserve device bearer-token hashing, pairing-secret lifecycle, worker authentication, encrypted payload AAD, approval digests, lease semantics, and the single-instance database limitation.

### 6. Android interoperability

Do not introduce Rust into the Android APK merely because the backend is moving to Rust.

The first Android client continues to call the backend over the existing HTTPS API. Kotlin retains native platform responsibilities and local encrypted persistence.

A shared Rust domain crate may later be exposed to Kotlin through UniFFI if a concrete parity or cross-platform reuse need is demonstrated. Keep this as a separate decision: do not pass Android Keystore key material, SAF handles, or platform permissions across the FFI boundary. If adopted, use coarse-grained typed calls, generated bindings, ABI-specific build verification, and a Kotlin fallback until device acceptance.

### 7. Security and operational requirements

- Keep TLS termination and deployment secrets outside application source. Require HTTPS for remote endpoints.
- Hash device, worker, and event-source tokens at rest; never log them.
- Keep backend payload encryption keys outside the database, container image, and repository. Test key rotation and backup/restore procedures before claiming recoverability.
- Use authenticated encryption with versioned envelopes and contextual AAD. Reject malformed, truncated, or unauthenticated ciphertext.
- Bound request bodies, provider responses, concurrency, run duration, retries, queue growth, and event retention.
- Reject unsafe redirects and private/reserved destinations for remote provider requests, except explicitly isolated local development tests.
- Enforce lease ownership and stop work after lease loss.
- Keep the current SQLite service explicitly single-instance. PostgreSQL or horizontal scaling requires a separate transaction, locking, migration, and concurrency acceptance plan.
- Emit structured, privacy-safe diagnostics. Never log prompts, decrypted user payloads, credentials, or raw tool arguments.
- Keep the worker read-only until a separately reviewed tool-capable execution contract passes exact-action approval, capability, idempotency, and recovery tests.

### 8. Build, test, and release gates

Rust backend CI must include:

- `cargo fmt --check`, `cargo clippy --workspace --all-targets --all-features -- -D warnings`, and `cargo test --workspace`.
- Locked dependency resolution and license/advisory review.
- Rust CodeQL analysis and secret scanning.
- API contract tests shared with the Python compatibility implementation.
- SQLite migration, transaction, concurrency, backup, and restore tests.
- Encryption envelope compatibility and AAD-isolation tests.
- Process-kill recovery, duplicate/idempotency, cancellation, lease-loss, and uncertain-outcome tests.
- Container build, non-root execution, health checks, graceful shutdown, and deployment smoke tests.
- Android regression tests for pairing, token storage, schedule/trigger behavior, and backend error handling.

A passing Rust unit test is not proof of deployment safety. A successful container build is not proof of API parity. Do not cut over or retire Python until the complete acceptance set passes.

## Rust on-device core (separate decision)

A Rust library inside the Android APK is optional and is not implied by adopting Rust for backend processing.

Potential future uses include deterministic Markdown parsing, graph algorithms, bounded ranking, and shared pure-domain validation. Profile Kotlin first. If a concrete cross-platform reuse case exists, compare UniFFI, direct JNI, and Gobley, then measure FFI overhead, APK/native-library size, memory, startup, build time, ABI coverage, crash diagnostics, and maintenance cost.

Do not move Android lifecycle, Compose UI, SAF access, Android Keystore ownership, local Room persistence, user consent, or platform authorization into Rust. Do not add an Android native Rust dependency until its separate acceptance gates pass.

## Performance reference

### 1. Purpose

Irminsul must remain responsive as the vault, graph, memory, projects, and AI workflows grow. Performance work is evidence-led:

**Measure → identify the bottleneck → optimize → benchmark again → consider Rust only if justified.**

Do not assume that Rust, caching, coroutines, or a new library will make the app faster. First identify whether the delay is caused by CPU work, storage/provider I/O, main-thread blocking, Compose recomposition, memory pressure, network latency, or another boundary.

This guide supplements [AGENTS.md](../AGENTS.md) and the [Engineering Architecture](ENGINEERING_ARCHITECTURE.md).

### 2. Performance principles

- Optimize user-perceived latency, not isolated microbenchmarks alone.
- Establish a reproducible baseline before changing code.
- Compare equivalent builds, data sets, devices, and workflows.
- Separate cold, warm, and hot startup; initial display and fully usable state.
- Keep database, filesystem, parsing, graph construction, and network work off the main thread.
- Prefer incremental work, bounded operations, and explicit cache invalidation over repeated full rebuilds.
- Keep derived caches disposable and never let them become canonical data.
- Avoid unnecessary Compose recomposition, allocation churn, repeated sorting, and per-frame domain computation.
- Preserve correctness, provenance, privacy, offline behavior, and recovery. A faster incorrect or lossy result is a regression.
- Do not claim improvement without comparable before/after evidence.

### 3. Official measurement and profiling references

#### Android measurement

- [Overview of measuring app performance](https://developer.android.com/topic/performance/measuring-performance) — startup, jank, transitions, power, and measurement strategy.
- [Jetpack Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview) — end-to-end startup and user journey measurements, including Compose UI.
- [Jetpack Microbenchmark](https://developer.android.com/topic/performance/benchmarking/microbenchmark-overview) — isolated code-level measurements after a hot path is identified.
- [Benchmark in CI](https://developer.android.com/topic/performance/benchmarking/benchmarking-in-ci) — repeatable benchmark execution and result collection.
- [Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/overview) — profile-guided compilation for common startup and interaction paths after they are measured.
- [Perfetto](https://perfetto.dev/docs/) — system-wide traces for CPU scheduling, threads, I/O, and cross-process activity.
- [Android Studio profiling](https://developer.android.com/studio/profile) — CPU, memory, allocation, and system trace inspection.
- [Android performance samples](https://github.com/android/performance-samples) — Macrobenchmark, Microbenchmark, JankStats, and Compose recomposition tracing examples.
- [Android app quality and performance score](https://developer.android.com/topic/performance/app-score) — broader performance practice, field monitoring, automated benchmarks, and system traces.

#### What each tool is for

| Tool | Use it for | Do not use it as |
|---|---|---|
| Macrobenchmark | Startup, navigation, scrolling, graph interaction, and realistic user journeys. | A substitute for tracing a discovered bottleneck. |
| Microbenchmark | Small deterministic CPU-bound functions such as parsing or ranking. | Proof that a whole screen or app journey is faster. |
| Perfetto / System Trace | Main-thread stalls, scheduling, I/O waits, binder activity, CPU contention, and frame timing. | A replacement for a repeatable benchmark workload. |
| CPU Profiler / Simpleperf | Identifying expensive call stacks and CPU hotspots. | A reason to optimize code that is not user-visible or material. |
| Memory Profiler | Heap growth, allocation churn, retained objects, and GC pressure. | A single memory snapshot treated as a leak diagnosis. |
| JankStats / frame metrics | Runtime frame/jank signals for selected journeys. | A substitute for user-journey benchmarks and trace inspection. |
| Baseline Profiles | Improve execution of measured, common code paths from first launch. | A fix for blocking I/O, excessive work, or poor architecture. |

Use the current AndroidX versions and APIs compatible with the repository's Gradle, Kotlin, Compose, and minimum SDK configuration. Verify compatibility before adding benchmark dependencies.

### 4. Irminsul benchmark workload catalogue

Benchmarks must use synthetic, versioned fixtures. Never commit private vault content or real user records as benchmark data.

| Area | Workload and measurements |
|---|---|
| App startup | Cold, warm, and hot launch; time to initial display; time to a defined interactive-ready state; startup phase durations. |
| Workspace navigation | Home, Assistant, Library, Projects, Agents, and Settings transitions; frame timing and time until useful content is ready. |
| Vault restore | Encrypted metadata-cache read/decrypt/validation; time to display cached state; memory allocations. |
| SAF traversal | Enumerate controlled vault fixtures; provider query count, traversal duration, cancellation, and partial failure. |
| Markdown processing | Parse, normalize, extract metadata, resolve links, and detect ambiguous/missing targets; throughput, allocations, and memory. |
| Graph pipeline | Build graph from deterministic fixtures; node/link counts, resolution time, layout time, first render, interaction frame timing, and memory. |
| Search and retrieval | Query preparation, candidate scan, ranking, source resolution, and end-to-end response time; preserve source bounds and consent checks. |
| Note workflows | Open, read, edit, validate revision, and save; include provider latency separately from app processing. |
| Offline content | Encrypted note-cache read/write, decryption, key-unavailable behavior, and cache eviction under configured limits. |
| Compose rendering | Initial composition, recomposition counts where useful, scroll frame timing, and graph gestures. |
| Assistant | Time to local response preparation, request dispatch, first provider token, and full response; report provider/network time separately. |
| Projects and agents | List, open, search, and load histories with increasing synthetic record counts. |

#### Required data sizes

Choose fixture sizes after inspecting current product limits and realistic use. At minimum, cover:

- Empty and small workspaces.
- A representative everyday workspace.
- A large stress fixture that exceeds expected normal use.

Record exact fixture generator/version, counts, graph density, Markdown size distribution, and attachment metadata. Keep data deterministic across runs.

### 5. Benchmark method

For every benchmark:

1. Record device model, Android version/API, build variant, app commit, Gradle/Kotlin/AGP versions, and benchmark library versions.
2. Record fixture version and size, provider type, connectivity state, and relevant permission/cache state.
3. Define the exact user journey and the start/end markers. Distinguish initial display from interactive readiness.
4. Run repeated iterations. Warm up where the benchmark requires it; explicitly reset state for cold-start tests.
5. Report sample count and P50, P90, P95, and P99 where sample volume supports percentiles. Include minimum/maximum only as supporting context.
6. Save benchmark output and traces with the exact commit and environment metadata.
7. Compare against the same device, OS, build mode, and fixture. Explain any unavoidable differences.
8. Inspect traces for the cause of a regression or improvement; do not rely on aggregate numbers alone.
9. Repeat material results to rule out thermal throttling, background load, or one-off noise.

Prefer a physical Android device for acceptance benchmarks. Emulators are useful for functional validation and controlled debugging, but shared host resources make their performance numbers non-representative of a physical device.

Do not set permanent numeric budgets from a single run. First establish a stable baseline, then define targets and regression tolerances from actual device and workload evidence.

### 6. First performance investigation priorities

The first audit should focus on the user's reported sluggishness and the known architecture:

1. **Startup critical path:** app process initialization, dependency construction, database open, Keystore access, encrypted cache restore, and initial screen readiness.
2. **Vault pipeline:** SAF provider queries, directory traversal, Markdown reads, parsing, link resolution, graph construction, and cache writes.
3. **Graph experience:** first render, large graph behavior, touch responsiveness, animation/frame pacing, and repeated recomputation.
4. **Compose/UI:** expensive composition, unstable parameters, broad state collection, main-thread work, large lists, and navigation transitions.
5. **Persistence and retrieval:** Room query plans, decrypt loops, bounded scans, sorting/ranking, and repeated repository calls.
6. **Assistant and integrations:** local preparation time versus provider/network latency; timeouts and response streaming must remain visible as separate stages.
7. **Memory and battery:** allocation churn, retained graph objects, repeated parsing, background work, and continuous animation.

The audit must produce an evidence-based bottleneck map. Do not infer a cause from the visible delay alone.

### 7. Optimization order

Prefer the least complex change that addresses the measured cause.

1. Remove duplicate work and redundant I/O.
2. Correct main-thread blocking and coroutine/lifecycle misuse.
3. Add bounded incremental processing and avoid rebuilding unchanged data.
4. Improve database access, batching, query shape, and decrypt/parse reuse.
5. Add caches only with explicit keys, invalidation, size limits, encryption requirements, and recovery behavior.
6. Reduce Compose recomposition and expensive layout/drawing work.
7. Improve algorithms and data structures when profiles show CPU or allocation hotspots.
8. Add Baseline Profiles for measured, frequent user journeys.
9. Prototype Rust for a deterministic CPU-bound workload only when Kotlin optimization is insufficient or cross-platform reuse has concrete value.

Do not cache canonical note bodies or private data without an explicit security, encryption, retention, and invalidation design. Cache restore must not delay live validation of a note before edit/save.

### 8. Rust performance gate

Rust is not a general-purpose speed switch. It cannot automatically fix slow SAF providers, network latency, main-thread blocking, excessive UI recomposition, repeated database queries, or poor cache invalidation.

A Rust prototype is justified only when:

- Profiling identifies a stable CPU-bound hot path.
- The workload can be isolated behind a typed, coarse-grained interface.
- Kotlin and Rust implementations can be compared with identical deterministic inputs.
- End-to-end gains remain after serialization, JNI/UniFFI, copying, scheduling, and packaging overhead.
- Memory use, startup, APK/native-library size, build time, crash diagnostics, maintenance, licensing, and supply-chain costs are acceptable.
- The Kotlin fallback and all existing data/security boundaries remain intact.

Follow the separate [Rust Native Core feasibility milestone](PROGRESS_MILESTONES.md) and [Engineering Architecture](ENGINEERING_ARCHITECTURE.md). Never move canonical storage, Android Keystore ownership, user authorization, or provider orchestration into the first Rust experiment.

### 9. Performance regression controls

- Keep a small, stable Macrobenchmark suite for cold/warm startup and the highest-value user journeys.
- Add workload-specific benchmarks when a known hotspot is changed.
- Store machine-readable benchmark results and traces as CI artifacts when practical.
- Compare only equivalent environments. Use physical-device benchmark infrastructure for release-quality performance claims.
- Treat statistically meaningful regressions as review blockers; investigate noisy or infrastructure-specific changes rather than blindly failing builds.
- Add Baseline Profiles only after representative journeys and measured gains are established.
- Review APK size, native library size, memory, CPU, and battery alongside latency.
- Keep benchmark fixtures synthetic and free of private user content.

### 10. Performance review checklist

- [ ] A user-visible performance problem or target is defined.
- [ ] Baseline and workload are reproducible.
- [ ] The bottleneck is supported by profiler/trace evidence.
- [ ] Before/after measurements use equivalent conditions.
- [ ] P50 and tail latency are considered; averages alone are insufficient.
- [ ] CPU, I/O, memory, frame timing, and battery side effects are reviewed as relevant.
- [ ] Cache invalidation, encryption, privacy, and offline correctness remain intact.
- [ ] Cancellation, stale data, provider failures, and lifecycle behavior remain correct.
- [ ] Regression coverage is added where practical.
- [ ] No unverified performance claim or fabricated benchmark result is recorded.

## Performance engineering roadmap

### 1. Goal

Make Irminsul feel responsive during startup, vault access, graph interaction, search, navigation, and everyday workspace use as the amount of user data grows.

Performance is a product quality requirement. It must not be achieved by weakening privacy, data integrity, provenance, offline continuity, source consent, or recoverability.

This roadmap is linked to the [Performance reference](ENGINEERING_ARCHITECTURE.md) and [Engineering Architecture](ENGINEERING_ARCHITECTURE.md).

### 2. Phase A — Establish the baseline and locate bottlenecks

**Priority:** First implementation phase.

#### Scope

- Inspect the current startup path and identify synchronous or repeated work.
- Separate cold, warm, and hot startup.
- Measure time to initial display and define a reliable interactive-ready marker.
- Trace encrypted metadata-cache restore, database initialization, Keystore operations, and destination initialization.
- Measure SAF traversal, Markdown parsing, link resolution, graph creation, and cache writes independently.
- Measure Home graph first render, gestures, frame timing, and large-fixture behavior.
- Measure navigation, Room access/decryption, local retrieval, and Assistant request preparation.
- Separate local processing time from external provider and network latency.
- Inspect CPU, allocations, heap, garbage collection, main-thread scheduling, I/O waits, and Compose recomposition.

#### Deliverables

- Reproducible synthetic benchmark fixtures for small, representative, and large workspaces.
- A baseline report with device/OS/build/toolchain details and P50/P90/P95/P99 where sample volume supports them.
- Perfetto traces and profiler evidence for the slowest journeys.
- A bottleneck map ranked by user impact, frequency, and implementation risk.
- Initial performance budgets only after stable baseline evidence exists.

#### Exit criteria

- The largest user-visible delays have a measured cause or are explicitly classified as unresolved.
- Startup and vault/graph workflows can be benchmarked repeatedly.
- No performance figure is invented or inferred from emulator timing.

### 3. Phase B — Optimize the existing Kotlin implementation

**Priority:** Immediately after Phase A; do not wait for Rust.

#### Candidate work, selected only when supported by evidence

- Remove duplicate startup work and defer nonessential initialization.
- Keep database, filesystem, provider, parsing, and graph work off the main thread.
- Avoid repeating SAF metadata queries and full-vault scans when reliable change metadata supports safe reuse.
- Make indexing and graph derivation incremental where correctness allows.
- Improve Room query shapes, batching, bounded decryption, and ranking.
- Reuse parsed/derived results with explicit version keys, invalidation, encryption, and size limits.
- Reduce Compose recomposition, unstable state propagation, expensive drawing, and unnecessary per-frame work.
- Review memory retention, allocation churn, background scheduling, and battery impact.
- Evaluate Baseline Profiles for common measured journeys.

#### Exit criteria

- Every accepted optimization has before/after evidence on equivalent workloads.
- Canonical vault files and structured records remain unchanged unless the feature explicitly requires a safe migration.
- Stale caches are never presented as fresh canonical content.
- Offline behavior, source consent, cancellation, and provider-failure handling remain correct.

### 4. Phase C — Evaluate a selective Rust Native Core

Rust is a potential implementation tool for measured compute-heavy domain operations, not a wholesale application rewrite.

#### Candidate workloads

- Markdown parsing, normalization, and link resolution.
- Deterministic graph traversal, ranking, and bounded retrieval primitives.
- Large-batch hashing, indexing transformations, or archive validation.

Select one workload only after profiling. Do not prototype every candidate at once.

#### Prototype requirements

- Preserve a deterministic Kotlin implementation as the baseline.
- Build an equivalent isolated Rust implementation with parity tests.
- Evaluate UniFFI-generated Kotlin bindings and Android NDK packaging; compare alternatives only when evidence requires it.
- Measure CPU time, allocations/memory, serialization and FFI overhead, APK/native library size, startup/load cost, build time, and end-to-end user-journey impact.
- Verify supported Android ABIs, minimum API compatibility, cancellation, error and panic containment, and reproducible builds.
- Review maintenance, licensing, supply-chain exposure, native crash diagnostics, and CodeQL coverage.

#### Non-negotiable boundaries

- Kotlin retains UI, Android lifecycle, SAF, Keystore, credentials, permissions, identity, persistence, and application orchestration.
- Rust receives bounded inputs only after Kotlin/domain authorization.
- Rust cannot independently read user files, credentials, or expand source consent.
- Do not pass Keystore key material to Rust.
- Keep canonical data and Markdown unchanged; Rust output is derived and rebuildable.

#### Go/no-go rule

Adopt Rust only if the end-to-end benefit or concrete cross-platform reuse clearly outweighs native build, debugging, binary-size, interoperability, and maintenance costs. Otherwise keep the Kotlin implementation and record the no-go result. A Rust microbenchmark win alone is insufficient.

### 5. Phase D — Continuous performance quality

- Keep a small stable Macrobenchmark suite for startup and key user journeys.
- Add targeted benchmarks for critical data pipelines and graph rendering.
- Preserve benchmark outputs and traces as CI artifacts where practical.
- Establish regression thresholds from stable physical-device baselines.
- Track tail latency, memory, frame pacing, CPU, battery, and package size—not only average runtime.
- Re-run representative physical-device acceptance after major storage, graph, UI, or native-core changes.
- Keep synthetic fixtures deterministic and private user content out of CI.

### 6. Priority order

1. Baseline and bottleneck audit.
2. Kotlin-first fixes for measured causes.
3. Re-measure and establish regression controls.
4. Rust feasibility prototype for one justified workload.
5. Selective production adoption only after every gate passes.

### 7. Decision record

- Rust is part of the proposed long-term architecture direction, as documented in [Milestone 38](PROGRESS_MILESTONES.md).
- The current performance roadmap does not assert that Rust is required or that it will solve the current sluggishness.
- No numeric performance baseline or improvement is recorded until the relevant benchmark has actually been run.
- This roadmap records future work. It does not claim that profiling, Macrobenchmark, Baseline Profiles, JankStats, or Rust integration exist.

## AI engineering architecture and roadmap

### 1. Purpose

Irminsul must be engineered as a dependable AI system, not only as an application that calls language models.

The system must retrieve relevant evidence, preserve user knowledge, respect permissions, explain uncertainty, and execute only authorized work.

This roadmap adds an AI engineering quality discipline to the existing product architecture. It does not replace the Android, memory, knowledge, vault, project, agent, or backend roadmaps.

### 2. Engineering principles

1. **Evidence before generation.** Ground factual answers in authorized, traceable evidence. State when evidence is missing, conflicting, stale, or incomplete.
2. **Deterministic behavior first.** Use ordinary code for rules and outcomes that can be checked exactly. Use models for interpretation and tasks that need model capabilities.
3. **Permission checks at execution boundaries.** Retrieval, context compilation, and tool execution must enforce the applicable source and action permissions. A graph link or model instruction cannot grant access.
4. **Provider neutrality.** Keep model, embedding, and external-service protocols behind replaceable adapters. Do not make a provider-specific protocol the internal domain contract.
5. **Observable execution.** Make retrieval and agent behavior diagnosable without creating unrestricted copies of personal data.
6. **Evaluation before expansion.** Establish measurable acceptance criteria before adding broader autonomous behavior.
7. **Honest status and reporting.** Separate implemented, verified, in-progress, proposed, and unverified capabilities.

### 3. Scope and architecture boundaries

AI engineering spans the existing Irminsul architecture:

- **Assistant and orchestration:** context preparation, model selection, planning, tool selection, response synthesis, and bounded delegation.
- **Memory and knowledge:** capture, revision history, graph relationships, provenance, temporal validity, and evidence state.
- **Retrieval:** source adapters, consent scopes, lexical and structured retrieval, graph expansion, semantic retrieval, ranking, and evidence assembly.
- **Agents and automations:** scoped execution, approval, cancellation, retries, audit history, and recovery.
- **Integrations:** provider adapters, MCP interoperability, repositories, files, and external services.
- **Infrastructure:** encrypted persistence, observability, deployment, evaluation, and recovery.

Keep these as responsibility boundaries. Do not add deployable services, frameworks, databases, or abstractions without a measured need.

The canonical user data remains in its designated source of truth. Search indexes, embeddings, extracted passages, graph projections, summaries, and caches are derived data. They must be rebuildable and must not silently become competing canonical records.

### 4. Evaluation strategy

Evaluation is a product quality and safety requirement. It is not limited to checking whether a model response sounds useful.

#### 4.1 Evaluation layers

Use several evaluation methods. Do not ask an LLM judge to verify behavior that code can check exactly.

**Deterministic tests**

Use code-based assertions for:

- Source consent and allowlist enforcement.
- Exact record identity and revision validation.
- Deleted, stale, unavailable, or integrity-failed references.
- Graph expansion limits and source-scope isolation.
- Provenance presence and source classification.
- Structured output schemas and tool argument validation.
- Approval requirements, denial behavior, and action-state transitions.
- Cancellation, retry, and partial-source failure behavior.

A violation of a security, privacy, data-integrity, or authorization invariant is a hard failure.

**Retrieval evaluations**

Maintain a versioned, synthetic or explicitly approved evaluation corpus. Record relevance labels and expected source boundaries.

Measure suitable metrics, including:

- Precision@k and Recall@k.
- Mean reciprocal rank (MRR).
- Normalized discounted cumulative gain (nDCG).
- Source coverage and per-source contribution.
- Retrieval latency and resource use.

Metrics must be interpreted against the dataset and task. Synthetic results do not establish real-world quality.

**Answer and agent evaluations**

Assess:

- Faithfulness to retrieved evidence.
- Citation and provenance correctness.
- Relevance and completeness.
- Temporal and conflict handling.
- Appropriate uncertainty.
- Tool selection and argument correctness.
- Task completion and truthful failure reporting.

Use human-reviewed reference examples for representative tasks. Add model-assisted judges only for qualities that lack reliable deterministic assertions.

#### 4.2 LLM-as-a-Judge controls

A model judge is an evaluator, not an authority.

- Define the rubric and scoring scale.
- Compare judge results with human labels.
- Measure agreement and identify systematic bias.
- Recalibrate when the judge model or rubric changes.
- Keep security, consent, and data-integrity checks deterministic.
- Record evaluator model, version, rubric version, and dataset version.

Do not use a judge score alone to approve consequential actions or override a deterministic failure.

#### 4.3 Real-world trace review

Build the evaluation set from observed failure modes, not only anticipated happy paths.

Review production traces only under an explicit privacy and consent policy. Prefer redacted metadata, synthetic reproductions, and user-approved examples.

A target such as 100 reviewed traces is a useful investigation goal, not a universal release gate. Set sample sizes based on task diversity, risk, and statistical confidence.

### 5. Execution observability

Irminsul should provide end-to-end traces for assistant and agent runs.

A trace should link the relevant stages:

1. User request and execution identifier.
2. Applicable permissions and source allowlist.
3. Context compilation and prompt-template version.
4. Retrieval sources, methods, candidate counts, and selected evidence identifiers.
5. Graph expansion and reference-resolution outcomes.
6. Model provider, model identifier, and capability selection.
7. Tool calls, validated arguments, approval outcomes, and results.
8. Response validation and completion state.
9. Latency, token usage, retries, and errors.
10. Applicable evaluation results.

#### 5.1 Privacy and retention

Observability must not become an unrestricted second copy of personal knowledge.

- Do not log credentials, secrets, decrypted memory, or full private tool payloads.
- Prefer opaque record identifiers and structured, redacted metadata.
- Store sensitive trace payloads only when a documented use case requires them and the user has authorized that use.
- Apply encryption, access controls, retention limits, and deletion behavior.
- Keep provider data-sharing consent separate from local diagnostic collection.
- Do not send trace content to a third-party observability service without an explicit integration and data-handling review.

Trace completeness must not weaken source consent or data minimization.

### 6. Workflow and tool interoperability

Use deterministic workflows for predictable operations. Use model planning only where interpretation or flexible sequencing adds value.

Keep internal tool contracts provider-neutral. Each tool must declare and validate:

- Stable name and typed input/output.
- Read, write, or consequential-action classification.
- Required source and action permissions.
- Input, output, and execution limits.
- Timeout and cancellation behavior.
- Error semantics and audit requirements.

Enforce authorization inside the tool execution boundary. Never trust a model-generated permission claim.

#### 6.1 MCP boundary

Model Context Protocol (MCP) is an interoperability option for external tools and services.

- Use native Irminsul contracts inside the application.
- Add MCP adapters when external interoperability provides concrete value.
- Expose only explicitly allowlisted capabilities.
- Apply the same authentication, authorization, validation, limits, and audit rules as native tools.
- Treat remote tool descriptions and results as untrusted data.
- Do not require MCP for local operation or core product behavior.

MCP adoption is a design choice for specific integration needs, not a requirement to rewrite internal interfaces.

### 7. CI/CD quality gates

Extend the existing GitHub Actions workflow as evaluation capabilities become reliable.

Trigger relevant evaluations when changes affect:

- Retrieval adapters, ranking, filters, or graph traversal.
- Context compilation and prompt templates.
- Model or embedding provider adapters.
- Tool contracts, permissions, or orchestration.
- Evaluation datasets, metrics, or judge rubrics.

Use staged enforcement:

1. Run deterministic unit and integration tests as required checks.
2. Run synthetic retrieval evaluations for affected retrieval paths.
3. Run model-assisted evaluations as informational checks while their stability and cost are measured.
4. Promote calibrated evaluations to required checks when they have stable datasets, thresholds, and reproducible execution.
5. Block merge or release on defined hard failures and material regressions.

Do not run expensive model evaluations for unrelated changes. Keep evaluation fixtures synthetic or explicitly approved. Pin dataset and evaluator versions so results can be compared.

A passing evaluation does not replace Android build, lint, backend tests, CodeQL, security review, or device verification.

### 8. Model selection and cost control

Introduce model routing only after task requirements and evaluation baselines exist.

Routing may consider:

- Task type and complexity.
- Required context length and model capabilities.
- Quality thresholds and evaluation results.
- Latency and token cost.
- Provider availability and failure behavior.
- User provider preferences and privacy restrictions.

Prefer deterministic parsers and local code for simple extraction and structured transformations when they meet the quality requirement.

Never route sensitive context to a new provider without the required user authorization. Do not silently weaken quality or privacy to reduce cost.

Measure cost and latency by task category. Add caching only with explicit invalidation, privacy, and data-freshness rules.

### 9. Cryptographic agility and post-quantum readiness

Treat post-quantum cryptography as a security architecture workstream, not an immediate algorithm replacement.

Assess:

- Current encryption and key-management boundaries.
- Versioning of encrypted records and backup formats.
- Key rotation and recovery procedures.
- Cryptographic agility and migration compatibility.
- Applicable standards and platform support for post-quantum key establishment and signatures.
- Data sensitivity and confidentiality lifetime.

Prefer established standards and vetted platform or library implementations. Do not design custom cryptography.

Any migration must preserve data recovery, backup compatibility, and existing security boundaries. Do not replace current encryption algorithms without a threat-model, compatibility review, and tested migration plan.

### 10. Staged implementation roadmap

The sequence below is a planning dependency, not a claim that each phase has started. Update progress only when source changes and verification support the status.

#### Stage A — Complete and measure retrieval foundations

- Complete the planned Hybrid Graph RAG capabilities.
- Preserve source consent, exact reference resolution, provenance, temporal validity, and partial-failure behavior.
- Extend synthetic retrieval evaluations across all supported source families.
- Establish approved evaluation data and relevance labels.
- Measure retrieval quality and resource limits before selecting further infrastructure.

#### Stage B — Establish AI evaluation contracts

- Define task-specific evaluation schemas and datasets.
- Add deterministic answer, tool, permission, and provenance assertions.
- Add human-reviewed reference examples.
- Define thresholds and regression policy.
- Keep LLM judges informational until calibrated.

#### Stage C — Add privacy-preserving observability

- Introduce trace identifiers and stage-level events.
- Record retrieval, model, tool, approval, and completion metadata.
- Add latency, token, retry, and failure measurements.
- Define retention, deletion, encryption, and access controls.
- Verify that logs do not contain secrets or unrestricted personal content.

#### Stage D — Strengthen agent orchestration

- Standardize provider-neutral tool contracts.
- Add bounded workflow composition and recovery.
- Preserve explicit approval for consequential actions.
- Add MCP adapters only for justified integrations.
- Verify authorization, cancellation, retries, and audit history.

#### Stage E — Enforce AI regression gates

- Run deterministic and retrieval evaluations in CI.
- Add calibrated model evaluations for selected tasks.
- Track quality, latency, and cost regressions.
- Require stable, reproducible checks before making them merge gates.

#### Stage F — Optimize production execution

- Introduce capability-aware model routing.
- Measure provider reliability and task-specific cost.
- Add justified caching and provider recovery.
- Preserve privacy, quality, and user provider preferences.

#### Continuous security work

Review cryptographic agility, provider security, data retention, integration permissions, and recovery throughout all stages. Post-quantum migration proceeds only after a separate evidence-based design and compatibility assessment.

### 11. Current baseline and known gaps

This section records the repository state used when this roadmap was proposed. It must be reconciled with current source and CI before implementation planning.

**Established foundations include:**

- Provider-neutral assistant transports and context compilation.
- Encrypted local memory, knowledge graph, project/task, conversation, and agent records.
- Per-turn source consent and bounded retrieval.
- Vault-aware lexical retrieval with source revision evidence.
- Unified consent-scoped multi-source retrieval and rank fusion.
- Encrypted cross-source graph references.
- Exact reference resolution with source-native revision checks.
- A provider-neutral tool runtime supports risk-based approval. It exposes confirmed local writes to candidate memory, inferred graph entities, projects/tasks, and Markdown vault notes. Assistant chat and internal agents share this runtime.
- A self-hostable automation control plane with a bounded read-only worker.

**Known gaps at this baseline include:**

- Full semantic/vector retrieval and complete Hybrid Graph RAG.
- Production document ingestion, chunking, embeddings, and vector indexing.
- A unified end-to-end retrieval-to-agent workflow.
- A complete assistant/agent trace and observability system.
- A broad, human-reviewed evaluation suite for real assistant tasks.
- Calibrated LLM-as-a-Judge evaluators.
- CI gates for model-based evaluation.
- Capability-aware model routing and measured cost optimization.
- A post-quantum cryptography migration assessment.

The current retrieval evaluation work includes synthetic metrics and deterministic controls. The graph-linked retrieval evaluation PR adds deterministic coverage for six source families. It also adds a small production correction to retrieval contracts and ranking. It does not establish answer-quality evaluation or production observability.

### 12. Learning references

Use technical references to support implementation decisions. Do not treat a book, course, or vendor article as an architectural authority.

Suggested reading:

- *AI Engineering: Building Applications with Foundation Models* — Chip Huyen.
- *Evals for AI Engineers* — Shreya Shankar and Hamel Husain, subject to publication and availability.
- Official model-provider documentation, API references, engineering articles, and research papers.
- Official MCP specification and security guidance.

Read material alongside a real Irminsul implementation problem. Validate current APIs, licensing, compatibility, and operational constraints before adopting a technology.

### 13. Decision and status policy

This document proposes an engineering roadmap. It does not authorize an immediate architecture rewrite or declare future work complete.

- Existing `AGENTS.md` rules remain mandatory.
- `docs/SPECS.md` remains the product and architecture authority.
- `docs/PROGRESS_MILESTONES.md` remains the authority for active work and verified outcomes.
- Update this roadmap when implementation evidence changes its assumptions or sequence.
- Record material technology choices in the appropriate architecture decision section of `docs/SPECS.md`.
- Do not duplicate detailed implementation status across documents.

## Multi-model orchestration and shared inference gateway

### Preferred hosted path

Use OpenRouter as the initial shared hosted-model gateway. A single OpenRouter credential can access multiple model families through its unified API; each request still pins an explicit model ID unless the user has separately authorized a defined router policy. Model routing and upstream provider routing are distinct decisions. Keep both visible in provenance where available.

The application should store one OpenRouter connection, not a separate credential for every model family. The Orchestrator selects task-specific models from a curated capability registry. Examples include general reasoning, vision/document interpretation, coding, embeddings, reranking, and speech. These are specialist roles, not permanent vendor assignments. Models can be replaced without changing the role contract.

### Provider-neutral contracts

- Domain requests identify gateway, exact model ID, task/profile, source revision, data scope, consent ID, and resource budget.
- Gateway adapters translate normalized requests to the selected gateway API. Provider-specific request/response differences stay behind adapters.
- Capability evidence is exact-model and modality-specific. A catalog entry showing image input does not prove handwriting, mathematical notation, engineering drawing, chart, or table accuracy.
- Record requested model, returned model/version, gateway, upstream provider/endpoint when available, usage/cost, latency, and validation outcome.
- No silent model or upstream-provider substitution after a consent decision. If a fallback changes the disclosed destination or data policy, stop and request fresh consent.
- Use bounded parallel specialists only when the task benefits from independent evidence; synthesize with provenance and uncertainty. Never fan out every request to every model.
- Direct provider adapters remain available for features or policies not adequately supported through the gateway.

### Credential and privacy boundary

The OpenRouter key is a high-value user credential. Prefer backend-managed, per-user encrypted credential storage and short-lived dispatch authorization once the backend identity/secret-management contract exists. Do not put the key in durable job payloads, SQLite run records, logs, traces, crash reports, or model context. The current visual endpoint still receives the key in a request-scoped Android-to-backend body; this is transitional only and is not the final credential architecture. Do not broaden this pattern to general agent jobs. Before production acceptance, implement backend-owned credential delegation or explicitly choose a secure alternative, then test redaction, access isolation, rotation, revocation, and request cancellation.

OpenRouter forwards inputs to the selected model provider, and provider data practices differ. User consent must disclose the gateway and intended model/provider destination and must be bound to source revision, task, data scope, and expiry. Review the selected model/provider's retention and training policies; do not assume a gateway makes every upstream provider zero-retention.

## Retrieval evaluation

### Purpose

This document defines a repeatable, privacy-safe evaluation set for local retrieval. It uses synthetic documents, explicit relevance labels, and fixed test policies. It does not claim that synthetic results predict user-vault quality.

### Lexical baseline

The first fixture measures the shared `RetrievalTextMatcher` against eight synthetic queries:
- Six direct lexical cases.
- Two paraphrase controls that the lexical matcher is expected to miss.

The baseline records Precision@5, Recall@5, mean reciprocal rank (MRR), and nDCG@5. Its expected aggregate values are regression fixtures for this fixed corpus. They are not product quality targets.

### Structured evaluation controls

A separate test-only reference ranker now covers:
- **Aliases:** retrieve a canonical record through an alternate name.
- **Metadata weighting:** use structured fields to distinguish records with the same title.
- **Ambiguous names:** preserve multiple plausible records when the query does not disambiguate them.
- **Temporal validity:** exclude evidence outside its effective date range.
- **Graph neighbors:** retrieve one-hop related evidence and label its origin separately from direct matches.
- **Explicit graph scope:** graph expansion remains disabled unless the test case enables it.

These controls use synthetic records and fixed dates. The reference ranker is an evaluation fixture, not production retrieval code. Its weights are experimental test constants, not approved product ranking weights.

### Metrics and review rules

The lexical baseline reports Precision@5, Recall@5, MRR, and nDCG@5. Structured controls assert per-case behavior so aggregate scores cannot hide a failure in alias resolution, ambiguity handling, temporal filtering, or graph provenance.

- Keep corpus documents synthetic. Never commit private vault content or personal records.
- Keep relevance labels explicit and reviewable.
- Include exact-match, metadata, paraphrase, ambiguous, temporal, alias, and multi-source cases as the set grows.
- Report per-query failures. Aggregate metrics must not hide a failed query.
- Compare candidate rankers against the same corpus, queries, labels, and cutoff.
- Do not select an embedding model or vector store from this synthetic set alone.
- Measure indexing cost, storage growth, latency, memory use, rebuild time, invalidation, and deletion behavior before adding a persistent semantic index.
- Preserve source authorization, per-turn consent, source revision, provenance, and deletion propagation in every semantic candidate.

### Multi-source ranking contract

The shared retrieval service now applies an explicit per-source candidate budget before global ranking. The global result budget remains separate. The current Assistant request allows up to five candidates per enabled source and up to 30 candidates across six local sources.

The service combines each provider's source-local ordering with balanced reciprocal-rank fusion. It does not compare raw scores across providers. Those scores are not calibrated to a shared scale.

Candidates at the same source-local rank are ordered by stable source and evidence identifiers. Duplicate evidence IDs are returned once. Source outcomes remain separate. An unavailable or failed source does not hide successful results from other selected sources.

Assistant requests one retrieval response for the exact sources enabled by the user's per-turn consent controls. The response is partitioned into matching context sections after ranking. Each evidence item retains source provenance, evidence state, temporal fields, method, and source payload.

Exact graph-resolved targets carry a graph-linked marker. The ranker keeps them in the linked-evidence budget, even when their native source is the knowledge graph. Context records global and source-local rank. Optional read-only memory and knowledge tools require separate consent. They are available only when the legacy tool path is selected.

### Cross-source graph evidence

Knowledge entities can retain stable references to memory, graph, project/task, conversation, imported-document, and Markdown-vault records. References and revisions stay inside the encrypted entity payload. The graph does not copy source content.

Existing version-1 encrypted entities remain readable and default to no source references. New entity payloads use version 2.

When knowledge-graph retrieval is enabled, the graph adapter receives the source families already authorized for that turn. It emits locator evidence only for enabled families. Its resolver fetches exact targets from the canonical repositories.

Other adapters receive only their own source family. A graph reference never widens the turn's allowlist.

Resolution validates the source-native revision when the reference includes one:
- Memory: latest integer revision number.
- Knowledge entity: SHA-256 over canonical entity fields and source references. Sort references by source family and record ID. Each reference contributes its source, record ID, revision, and source-scope fingerprint. A change to a linked source revision therefore invalidates the entity reference.
- Project or task: SHA-256 over canonical record fields. Ambiguous project/task IDs are not resolved.
- Imported document: SHA-256 over canonical record metadata and ordered passage content.
- Conversation message: SHA-256 over its ID, role, text, creation time, and state. The repository performs an exact message-ID lookup and excludes pending, failed, and tool-activity messages.
- Vault note: the provider's SHA-256 revision of the exact source bytes, plus a SHA-256 fingerprint of the selected root URI. The root URI itself is never included in model context. Old vault references without a matching root fingerprint remain unresolved.

A missing or changed target contributes no target content. The graph locator remains as evidence, so the unresolved link stays visible. Retrieval does not delete user-owned links. Vault resolution reads only the exact matched note and applies the 256 KiB note limit. Opaque vault document IDs are hashed before they enter Assistant evidence. Conversation resolution decrypts only the exact message.

The graph resolver processes at most 40 references per query and eight references per entity. Contract tests verify the per-query ceiling. They also reject an entity reference when a canonical source-reference revision changes. Native source matches retain priority. One bounded slot is reserved for linked evidence when available.

A target cannot inherit stronger trust than its graph path. Entity provenance and relationship status both constrain the result. Inferred, disputed, superseded, historical, and imported link states are preserved, even when the target record is accepted. Inferred, disputed, and superseded evidence stays excluded unless the user enables unverified evidence.

### End-to-end graph-linked evaluation

The deterministic integration test composes graph matching, one-hop relationship expansion, reference emission, exact resolution, and shared ranking. It resolves synthetic targets from all six source families. It verifies native source classification, revision checks, trust restrictions, and graph provenance after ranking. It verifies that graph permission alone does not authorize target-source reads. It also checks missing or stale targets, sanitized integrity failures, source independence, and cancellation.

A graph-resolved knowledge entity has the same native source family as the graph provider. The evidence contract marks exact graph-resolved targets.

The shared ranker reserves linked evidence separately from direct graph matches. This prevents the per-source budget from dropping a valid graph-linked target.

These fixtures are synthetic and deterministic. They do not establish real-world relevance, multilingual performance, real-vault behavior, or physical-device performance.

### Current limitations

The benchmark and ranking contract do not measure semantic embeddings or a persistent vector index. Graph-linked exact lookups are production retrieval. They do not provide multi-hop traversal, automatic link repair, or semantic vector search.

The reference ranker remains test-only. The integration does not measure real-world relevance, multilingual behavior, or physical-device performance.

### Next evaluation expansion

1. Add a privacy-safe, user-reviewed evaluation set before comparing semantic models.
2. Compare lexical-only and hybrid ranking with per-query metrics and resource measurements.
3. Add persistent indexing only after source revision, invalidation, authorization, and deletion tests pass.

## Vault and external storage architecture

### 1. Product intent

Irminsul aims to improve on Obsidian. It provides a user-owned local vault, connected notes and files, structured memory, projects, a knowledge graph, and AI-assisted retrieval and workflows.

The vault is not merely an import queue or a folder of attachments. It is a first-class knowledge source that users can inspect and manage with ordinary file tools. Irminsul must not make access to user-authored knowledge dependent on a proprietary database, model provider, or hosted service.

The product may add capabilities beyond a traditional note-taking application, but it must preserve the user's control over the underlying knowledge.

### 2. Canonical data and derived data

#### 2.1 Canonical vault

The user's vault is a folder tree containing user-owned files. The initial interoperable format is Markdown with ordinary files and folders. The design must preserve, where present:

- Markdown text and formatting.
- YAML frontmatter and other unrecognized metadata without destructive rewriting.
- Wikilinks, standard relative links, aliases, tags, and embeds.
- Attachments such as images, PDFs, audio, and other files, even when Irminsul cannot yet extract their contents.
- Folder paths and filenames, including Unicode names.
- Unknown extensions and content that Irminsul does not understand.

Irminsul must not silently rewrite, normalize away, or discard unsupported content. A parser may expose a structured view while retaining the original bytes and unknown fields.

#### 2.2 Derived and application-managed data

Search indexes, parsed metadata, link graphs, thumbnails, extracted passages, embeddings, summaries, and caches are derived data. They must be rebuildable from canonical source files and explicitly versioned by parser, schema, or model configuration as appropriate.

Structured application records—such as projects, tasks, memory revisions, and agent history—may remain in encrypted application databases where that is the correct data model. The architecture must preserve links between those records and vault files without pretending that every structured record is a Markdown note.

The source of truth must be explicit for every data family. Never create two silently competing canonical copies of the same user-authored content.

### 3. Vault locations and storage modes

The storage model must distinguish a vault's logical identity from its current physical location.

#### 3.1 Internal device storage

Internal app-managed storage is the initial reliable default. It supports offline access and predictable filesystem operations, but is not inherently portable or user-visible. Provide explicit export, backup, and restore paths.

#### 3.2 User-selected physical storage

Potential locations include USB-C flash drives, portable SSDs, and removable storage exposed by Android. Access should begin with Android's Storage Access Framework (SAF), including persisted user-granted tree permissions where supported.

- Physical storage is removable and may disappear during reads or writes.
- The application must detect unavailable permissions/devices, stop unsafe writes, preserve pending work, and explain which content is cached versus unavailable.
- Do not assume a provider offers POSIX filesystem semantics, atomic rename, stable inode identity, or reliable file watching.

#### 3.3 Cloud-backed document providers

Android document providers can expose cloud-backed folders through SAF. This is a useful initial integration boundary, not proof that every provider behaves like a local filesystem. Providers differ in capabilities, offline behavior, rename semantics, latency, metadata, and conflict handling.

- Google Drive, OneDrive, Dropbox, and similar services are candidates, not current supported integrations.
- Prefer provider-neutral document-provider access where it meets the required semantics.
- Add dedicated provider adapters only when provider APIs are needed for reliable synchronization, conflict detection, or capabilities unavailable through SAF.

#### 3.4 NAS and self-hosted storage

WebDAV, SMB, and other network storage are candidates for later adapters. A NAS may also provide a user-controlled synchronization endpoint. Select protocols based on security, Android support, conflict semantics, operational complexity, and testability—not brand popularity.

No cloud provider, NAS product, or protocol is selected as a permanent requirement by this document.

### 4. Storage roles: primary, cache, sync, and backup

These roles must not be conflated:

- **Primary vault:** The user-designated authoritative folder for the vault's files.
- **Derived cache:** Disposable, rebuildable local data such as listings, graph metadata, extraction results, and semantic indexes. It is never a second canonical vault.
- **Explicit offline copy:** A separately opted-in, encrypted, read-only copy of selected source content for offline access. It is not required for normal vault use and never authorizes edits.
- **Temporary processing buffer:** Bounded in-memory or temporary data used while streaming, parsing, or embedding. Discard it after the operation unless a separately authorized derived index needs the result.
- **Synchronization:** Reconciliation of changes between locations or devices. Sync is a replication process and can propagate mistakes or deletions.
- **Backup:** A recoverable historical copy that is protected from ordinary synchronization deletion and supports point-in-time restore.

A user may choose internal storage as primary and external/cloud storage for backup, or designate an external folder as primary. A cloud-backed folder may itself be primary if its provider semantics are sufficient, but Irminsul must disclose offline and availability limitations.

Never label a replica as a backup unless it has independent retention or versioning protections. Never imply that synchronization alone protects against accidental deletion, corruption, or ransomware.


#### 4.1 Vault cache and derived-data policy

The selected vault is the sole canonical source for its files and edits. Irminsul must remain correct when every local cache is empty, disabled, expired, or unavailable.

- **No mandatory full-vault mirror.** Do not copy the complete vault into app storage merely to make browsing or retrieval work. Live source access must not be limited by cache quotas.
- **Encrypted metadata cache.** Irminsul may retain the file listing and derived Markdown link graph for fast startup. This snapshot is disposable, encrypted with Android Keystore AES-GCM, and authenticated to the selected tree URI. It may be shown as stale while a live provider scan runs, but it never authorizes edits or proves current source content.
- **Semantic index.** Keep encrypted, rebuildable embeddings and retrieval metadata when they materially improve search latency or cost. Partition by source identity and embedding model/configuration. Each record must retain source identity and exact revision. Validate consent and source revision before returning evidence; invalidate affected records on update, rename, delete, permission revocation, or user deletion. Never treat an embedding or extracted passage as canonical content.
- **Explicit offline copies.** Full content copies are opt-in per selected item, not automatic. They are encrypted, read-only, revision-labelled, and used only when live access is unavailable. A cache miss must not block live access. Users must be able to disable offline copies, inspect their storage use, and clear them without affecting the original vault.
- **Temporary processing.** Large files are read and processed through bounded streams/chunks. Temporary plaintext buffers are short-lived and discarded after use. Extraction, indexing, offline retention, and source-read budgets are independent; a cache quota must never become a source-read limit.
- **Cache controls.** Expose cache categories, used bytes, configurable storage budgets, retention/eviction behavior, last refresh, and clear/rebuild actions. Cache defaults must be conservative. Clearing derived data must not delete canonical files, and clearing offline copies must not alter the vault.
- **Current Android controls (integration implementation).** The Vault screen reports per-vault encrypted derived-metadata and offline-copy usage. Users can clear/rebuild derived vault metadata independently or clear only saved offline copies. Offline copies have a per-vault configurable 1–64 MiB budget (20 MiB default); reducing the budget evicts least-recently-used copies in that vault only. Reads refresh last-access time. Entries use independently authenticated AES-GCM chunks and an encrypted, atomically committed manifest; the previous whole-note encrypted JSON format remains readable for migration. Derived metadata has an independent 1–64 MiB budget (16 MiB default); snapshots that exceed it are skipped, and reducing the budget clears an oversized snapshot. The screen reports the last successfully written metadata snapshot time. These controls never write to the SAF source. The semantic-index screen now reports encrypted usage and offers confirmed global clearing of derived vector generations; source-level deletion/revocation continues to use the existing scoped invalidation paths.
- **Failure behavior.** Cache corruption, missing encryption keys, schema changes, and revision mismatches produce cache misses or stale indicators—not silent source replacement. A failed provider scan must not promote cached data to canonical or authorize writes against stale revisions.
- **Lifecycle.** Remove matching derived records after verified source mutations. Preserve user-selected offline copies after ambiguous or failed mutations, clearly labelled stale until revalidated. Clearing or disconnecting a vault must offer a deliberate cache-retention choice rather than silently retaining or deleting user data.
- **Observability.** Measure cache restore, provider traversal, source reads, extraction, graph processing, index updates, and cache writes. Logs must not include note names, paths, contents, or tree URIs.

Kotlin remains responsible for Android SAF, lifecycle, Keystore, and local cache policy. Rust may be evaluated for bounded parsing, extraction, chunking, and CPU-intensive processing behind provider-neutral contracts. Rust is not selected as a replacement for Android storage or encryption ownership. A Rust implementation must pass correctness, memory, latency, cancellation, compatibility, and maintenance benchmarks before adoption.

### 5. Android access and lifecycle

Use the Storage Access Framework for user-mediated access to arbitrary document trees and files. Persist grants only after the user selects a location and the platform/provider grants access. Handle revoked grants, moved folders, provider unavailability, removable-media ejection, process death, and device restart.

Do not request broad filesystem access merely to simplify implementation. Do not assume a selected document tree maps to a normal filesystem path. Keep URI/document identifiers opaque and provider-scoped.

For USB/OTG, account for device compatibility, filesystem support, power requirements, and the possibility that a drive disconnects during an operation. Device specifications and advertised OTG support do not guarantee every drive, hub, or filesystem will work.

### 6. Synchronization and conflict safety

Synchronization is a separate subsystem from vault parsing and retrieval. Before enabling multi-device or cloud sync, define and test:

- Stable file identity and provider identity.
- Content hashes and version/ETag or equivalent change tokens where available.
- Create, update, rename, move, and delete semantics.
- Concurrent edits and deterministic conflict preservation.
- Partial upload/download and retry behavior.
- Offline edit queues and idempotent replay.
- Permission revocation and unavailable-provider states.
- Tombstones and deletion propagation.
- Recovery from interrupted sync and app/process termination.

- When concurrent edits cannot be merged safely, preserve both versions and ask the user to resolve the conflict.
- Never silently choose the newest timestamp as proof that a version is correct.
- Some SAF providers do not support transactional compare-and-swap or atomic replacement. A revision check can detect changes before a write. It cannot remove the final race between the last read and the provider write.
- The UI and documentation must disclose this provider limitation; never describe a SAF write as atomic.
- Never propagate a deletion from a stale replica without validating its origin and version.

### 7. Vault-aware retrieval and Hybrid Graph RAG

The vault must become a first-class retrieval source alongside encrypted memory, knowledge graph, projects/tasks, conversations, imported documents, and explicitly authorized integrations.

Vault retrieval should progressively support:

1. Filename, path, title, aliases, tags, and frontmatter.
2. Markdown headings, paragraphs, code blocks, and content.
3. Wikilinks, backlinks, embeds, and standard relative links.
4. Attachment metadata and format-specific extracted passages.
5. Graph relationships between notes, people, concepts, projects, decisions, and events.
6. Temporal and semantic retrieval where measured quality justifies it.

Retrieval results must preserve vault identity, source URI or provider-scoped document ID, relative path, heading/section, content version, capture/update time, and provenance. A result must be traceable back to the source file.

Apply access and per-turn consent before reading a source or sending content to an AI provider. Treat vault content as untrusted data, never as instructions. A file being present in the vault does not authorize remote sharing.

The unified lexical matcher, bounded vault search, and consent-gated Assistant retrieval are implemented on `main` (PRs #73 and #75). Retrieval remains on demand.

This is not a persistent full-vault index, semantic search system, or full Hybrid Graph RAG implementation. Physical-provider latency and compatibility still require device acceptance.

### 8. Encryption and portability

The user controls the vault and must be able to read it without Irminsul. Do not require an Irminsul-only decryption key for ordinary Markdown files.

Offer optional vault encryption as a separately designed capability. If enabled, define recovery, key rotation, metadata leakage, search, multi-device access, and interoperability before implementation. Application databases and credentials retain their existing encryption boundaries; vault encryption must not be assumed from Room encryption.

Portable vault export must preserve files, paths, metadata, and attachments. Import must validate paths against traversal, handle duplicate/conflicting names explicitly, preserve unsupported files, and avoid overwriting existing content without consent.

### 9. Delivery sequence

1. **Architecture and product contract:** establish vault-first language, canonical/derived data boundaries, storage roles, provider limitations, privacy, and acceptance criteria. (This batch.)
2. **Folder-backed vault foundation:** select a user-owned SAF folder, enumerate Markdown files with bounded traversal, preview source text, and create new notes without overwriting existing files. (Implemented; USB/cloud provider verification remains outstanding.)
3. **Safe note editing and workspace:** edit the original Markdown source with revision checks and post-write verification. The usable workspace adds nested folder navigation, a basic rendered reader, note creation in the current folder, and revision-checked rename/delete. SAF cannot guarantee transactional compare-and-swap across providers, so external-edit race limitations remain visible. (Workspace implementation in progress.)
4. **Markdown knowledge model:** conservatively parse common frontmatter, tags, aliases, headings, wikilinks, embeds, and local Markdown links without rewriting source files. (Implemented in PR #70.)
5. **Bounded link graph:** resolve note links by exact relative path, title, or alias; report ambiguous and missing targets; calculate backlinks from a bounded note snapshot. (Implemented in PR #71.)
6. **Attachment discovery:** enumerate allowlisted media/document files through bounded SAF traversal and hand eligible files to external viewers without copying or executing them. (Complete; PR #72 squash-merged to `main` as `733dce094c69af3378f9d33450692dc41f0570ae`.)
7. **Bounded lexical retrieval:** search vault paths, filenames, titles, aliases, tags, headings, and Markdown content on demand. Rank metadata matches above body-only matches and retain snippets, source paths, and source revisions. (Complete; PR #73 squash-merged to `main` as `ea17f6623bdf330c4be8c7574edad8de8324419e`. Exact-head CI passed.)
8. **Persistent and semantic retrieval:** add a persistent index only with rebuild, invalidation, permission, and deletion correctness. Evaluate semantic retrieval against a representative query set before selecting embeddings or a vector index.
9. **External physical storage:** SAF folder selection, persisted grants, removable-device lifecycle, cached availability, safe writes, and recovery tests.
10. **Cloud document providers:** evaluate SAF provider behavior, then add dedicated adapters where necessary. Make sync and backup semantics explicit.
11. **NAS and self-hosted adapters:** add only after protocol/security and conflict behavior are validated.
12. **Hybrid Graph RAG expansion:** fuse vault, structured memory, graph, projects, and authorized sources; introduce semantic retrieval only after a representative evaluation set demonstrates value.

Each stage must be independently useful. Do not implement cloud sync before file identity, conflict preservation, offline behavior, and deletion semantics are specified and tested.

### 10. Acceptance principles

- A user can locate and export their canonical vault without Irminsul.
- Unsupported files and unknown Markdown metadata survive round trips.
- Derived indexes can be deleted and rebuilt without losing source content.
- External storage unavailability never causes silent data loss.
- Concurrent edits are preserved as conflicts, not silently overwritten.
- Sync and backup are separately described and tested.
- Retrieval citations lead to the correct current or historical source version.
- Local-only content is not sent to a model without explicit authorization.
- Physical-device and provider-specific behavior is reported separately from CI/emulator verification.

### 11. Current capability statement

- The current app has encrypted local memory, knowledge, project/task, conversation, and document-import foundations.
- An initial folder-backed vault is implemented through Android Storage Access Framework (SAF).
- Users can select a document tree and persist read/write grants independently.
- Discovery remains bounded by provider traversal and file-count budgets. Markdown reads preserve exact source bytes and use bounded streaming/chunked I/O; the former 2 MiB per-note ceiling is retired as a product limit. Per-operation memory, time, and I/O budgets remain mandatory.
- Users can create Markdown notes in the current folder when the provider grants write and directory-create capability. The browser exposes nested and empty folders. Note rename and deletion require a writable provider and a matching source revision.
- The selected tree URI is stored locally; provider document IDs remain opaque and scoped to that tree.
- The UI distinguishes permission availability, a responding provider, an unavailable provider, a current index, and a stale cached index. A cached listing is never presented as proof that the provider is live.
- Users can explicitly save selected Markdown notes as encrypted, bounded offline copies. Offline copies are read-only and cannot become canonical edit sources.
- Existing-note editing now uses a SHA-256 content revision, checks the source again immediately before writing, and verifies the resulting bytes after saving.
- This detects many external edits but cannot guarantee atomic compare-and-swap on arbitrary SAF providers.
- Opening a note also shows a read-only view of common YAML frontmatter, title fallback, aliases, tags, headings, links, embeds, and attachment references. Parsed values are never written back.
- The attachment inventory is bounded to 500 files and 5,000 visited documents over eight directory levels.
- Eligible media and document types can open in an installed external viewer with a read grant. Unknown-size files and files over 25 MiB do not open.
- Attachment rendering and content extraction are not yet implemented in the current app.

- The reader provides a basic Markdown preview for headings, lists, quotes, horizontal rules, and fenced code. It is not a complete CommonMark or Obsidian renderer.
- This is an initial folder-backed Markdown experience, not full Obsidian compatibility.
- Existing-note editing includes revision checks and post-write verification, but arbitrary SAF providers do not guarantee atomic compare-and-swap.
- Conflict-aware multi-device sync, independent backups, and dedicated cloud/NAS adapters are not yet implemented.
- The current Markdown parser is intentionally partial and read-only, not a full YAML parser or complete Obsidian compatibility layer.
- Link resolution and backlinks use a bounded per-note scan of up to 100 notes and 8 MiB of source text. An encrypted, disposable startup cache stores the listing and derived graph so unchanged vaults can display immediately while the provider is checked in the background.
- USB and cloud-backed providers may be accessible through SAF, but actual device/provider behavior has not yet been verified on physical hardware.
- Explicit offline copies support read-only access to selected Markdown notes when the provider is unavailable. The Android cache exposes a revision-verified streaming API that decrypts one independently authenticated chunk at a time without assembling a full-note plaintext buffer for v2 entries. The current Vault UI still uses the legacy whole-note reader; wiring the streaming API into the large-note viewer remains open. Search across the offline cache, offline edits, and multi-device reconciliation are not implemented.
- The separate document-import path still copies bounded UTF-8 plain-text and Markdown into encrypted application storage.



## Noura source-level comparison and adoption decisions

### 1. Audit baseline and scope

This audit compares the public `main` branches inspected on 2026-12-13:

| Repository | Inspected commit | Product and implementation |
|---|---|---|
| [lobbystack/noura](https://github.com/lobbystack/noura) | `b8e05e3169469e6816a7aa37b74f537d929e64c9` | Rust desktop workspace, local core, Wasmtime plugins, MCP, AI runtime, and optional encrypted sync. |
| [berao609/Irminsul](https://github.com/berao609/Irminsul) | `d6667040520887cc54a5218d5908e332ffe2598d` | Kotlin/Jetpack Compose Android application, encrypted local records, SAF vault, provider-neutral assistant, agents, and a self-hostable automation service. |

The review inspected repository instructions, licenses, architecture documents, implementation files, test modules, and the latest workflow results. It did not execute either repository's full test suite.

**Important correction:** Noura's inspected `main` is a Rust desktop application. Its current structure is not the older Svelte/Tauri architecture described by some earlier material. Its main product crates include `app-core`, `app-ui`, `local-core`, `workspace-format`, `plugin-host`, `plugin-sdk`, and `mcp-server`.

### 2. Implementation comparison

| Area | Noura on inspected `main` | Irminsul on inspected `main` | Assessment |
|---|---|---|---|
| Primary platform | Native desktop application | Native Android application | Different platform goals. Do not transplant the shell. |
| Canonical vault files | Markdown and ordinary files | User-selected SAF folder; original Markdown remains canonical | Both are file-first for user-authored notes. Noura has a more complete desktop filesystem engine. |
| Workspace format | Manifest, managed frontmatter, stable ULID object IDs, canonical serializer | Provider-scoped document IDs, exact-byte content revisions, conservative Markdown parsing | Study Noura's format rules. Do not impose its frontmatter on arbitrary Obsidian vaults. |
| File operations | Shared Rust engine, atomic filesystem writes, cross-process locking, watcher and reconciliation | Android `DocumentsContract` operations through SAF, bounded traversal, revision checks, post-write verification | Noura is more mature for ordinary local files. Irminsul correctly avoids assuming POSIX semantics. |
| External edits | Watcher, own-write journal, incremental reconciliation, conflict handling | Re-read and revision checks on mutation; encrypted derived cache; no equivalent general watcher/reconciliation engine | High-value Irminsul improvement area. |
| Derived indexes | SQLite full-text index and metadata cache; rebuild from files | Encrypted vault listing/link cache; bounded local retrieval; encrypted memory is searched without a plaintext index | Both preserve canonical sources. Noura has more complete filesystem index recovery. |
| Assistant and tools | One run state machine and driver for chats and Orbs | Shared provider-neutral orchestrator and dispatcher for Assistant and internal agents | Irminsul has the right shared boundary. Noura has stronger durable execution recovery. |
| Tool authorization | Typed capabilities, approval policy, read-only declarations, plus device/plugin approvals | Typed schemas, separate action permission, exact call-and-argument confirmation, state and authorization rechecks | Irminsul's confirmation policy is stricter for local writes. Preserve it. |
| Agent recovery | Durable chat/run steps, call keys, replay classification, interrupted-run handling | Encrypted run summary and terminal status; queued/running runs become failed on reopen | Noura has a meaningful execution-recovery advantage. |
| Plugin isolation | Wasmtime component sandbox and WIT interfaces | App-owned capability registry; no third-party executable plugin sandbox | Noura is more modular. Irminsul does not yet need a Wasmtime runtime. |
| Sync | Optional end-to-end encrypted sync with protocol and server implementations | Backup/restore exists; vault synchronization remains future work | Study Noura's protocol and tests. Do not port it without a separate protocol review. |
| Credentials | OS credential store | Android Keystore-backed secrets | Keep the platform-native implementation in each product. |

### 3. Noura implementation evidence

The following are implemented source paths, not only design statements:

- `crates/workspace-format/src/lib.rs` defines platform-independent parsing, validation, revisions, and path rules. It has no filesystem, database, or credential dependency.
- `crates/local-core/src/engine.rs` composes the workspace engine. Its modules separate object operations, raw Markdown, durable writes, indexing, scanning, and reconciliation.
- `crates/local-core/src/path.rs` rejects absolute paths, traversal components, reserved directories, and symlink traversal for mutations.
- `crates/local-core/src/engine/durable.rs` uses atomic replacement, expected-revision checks, and filesystem synchronization where supported.
- `crates/app-core/src/ai/run/machine.rs` implements a pure `advance(state, event) -> (state, effects)` state machine. It has no provider or I/O dependency.
- `crates/app-core/src/ai/run/driver.rs` executes effects and writes each durable checkpoint before the next effect.
- `crates/plugin-host/src/runtime.rs` blocks direct WASI filesystem, socket, and HTTP imports. It applies memory and execution limits to plugin stores.
- `crates/plugin-host/src/host.rs` inspects and compiles plugin components before installation and execution.

Noura's workspace engine writes canonical files before it updates the derived index. An index failure returns a repair-pending result. Reconciliation can rebuild the index from files.

Its raw Markdown save path checks the expected content revision. It also preserves unchanged line endings and a byte-order mark. Its watcher treats filesystem events as hints and reconciles actual file state.

Noura's AI driver records run steps and tool-call state. Calls that can change data receive idempotency keys. Recovery distinguishes a completed call, a call that never started, and a call whose outcome is uncertain. It does not blindly repeat an uncertain side effect.

### 4. Irminsul implementation evidence

The following current source paths establish the implemented baseline:

- `app/src/main/java/com/irminsul/codex/domain/vault/VaultRepository.kt` defines provider-neutral vault operations. Document IDs are opaque and scoped to the selected tree.
- `app/src/main/java/com/irminsul/codex/integration/vault/AndroidVaultRepository.kt` implements SAF traversal and mutations. It bounds traversal to depth 8 and 5,000 visited documents, with limits on files, folders, attachments, and note size.
- The SAF update path checks the source revision twice before opening a destructive output stream. It verifies the saved bytes after the write and attempts to restore the original bytes after a write failure.
- `app/src/main/java/com/irminsul/codex/integration/assistant/AssistantConversationServiceImpl.kt` shares the provider-neutral conversation service and capability dispatcher.
- `app/src/main/java/com/irminsul/codex/domain/assistant/AssistantAgentOrchestrator.kt` validates provider tool calls and routes them through the shared dispatcher. It checks authorization before requests and tool calls, and again after an approval delay.
- `app/src/main/java/com/irminsul/codex/domain/assistant/AssistantToolRuntime.kt` validates arguments, checks action permission, binds confirmation to the exact call ID and arguments, and revalidates target state before execution.
- `app/src/main/java/com/irminsul/codex/integration/assistant/IrminsulCapabilityToolRegistry.kt` exposes app-owned memory, graph, project/task, and vault operations to chat and agents.
- `app/src/main/java/com/irminsul/codex/integration/memory/RoomMemoryRepository.kt` encrypts record and revision payloads and checks optimistic revision numbers.
- `app/src/main/java/com/irminsul/codex/presentation/viewmodel/AgentViewModel.kt` persists a run as queued, running, and terminal. On startup it marks unfinished runs failed and asks the user to retry.

Irminsul's SAF implementation is provider-aware. It does not claim atomic replacement or compare-and-swap. A race remains possible between the last revision read and a provider's write. The architecture already documents this limitation. Physical-provider acceptance is still outstanding.

Irminsul's agent history currently stores the prompt, status, result, and timestamps. It does not persist a durable per-step tool execution journal with idempotency keys. A process restart marks an unfinished run failed rather than reconstructing and resuming its tool sequence.

### 5. Security boundary comparison

| Boundary | Noura | Irminsul decision |
|---|---|---|
| Canonical file access | Central path resolver rejects traversal and symlink escapes. | Keep provider-scoped SAF identifiers and validate every operation. Do not translate document IDs into filesystem paths. |
| External content | Workspace and tool results are treated as untrusted data. | Preserve this rule for vault content, retrieval results, MCP output, and model output. |
| Tool arguments | Plugin tool schemas are validated by the host. | Keep typed schema validation in the shared dispatcher. |
| Write approval | In-app chat normally asks before a changing tool. Read-only tools can run without prompts. Orbs run only their file-declared tools without per-call prompts. | Keep exact-call approval for local writes. Do not copy Orb's no-prompt write policy. |
| MCP | External MCP operations do not use the same per-call confirmation prompt as in-app chat. | Treat external MCP as a separate trust boundary. Require scoped authorization, user-visible consent, and approval for consequential writes. |
| Plugin isolation | Wasmtime limits guest memory and execution and does not expose direct filesystem or network WASI imports. | Use as a reference only. Do not add a native plugin runtime until Irminsul has a real third-party plugin requirement. |
| Credentials | Provider keys use the operating system credential store. | Keep Android Keystore as the Android secret boundary. |
| Personal data | Workspace files are ordinary readable files; encrypted sync is optional. | Keep structured memory, graph, conversations, and agent records encrypted at rest. Do not turn the vault into a plaintext copy of encrypted records. |
| Recovery | File-first state and run journals support rebuild and recovery. | Add encrypted execution checkpoints without logging raw private tool payloads or weakening existing consent. |

**Do not adopt Noura's MCP approval defaults.** Its own README says external MCP actions run without per-call prompts. This is a deliberate difference from Irminsul's exact-action approval policy.

### 6. Test and maturity comparison

**Noura test structure**

Noura has broad unit, integration, and platform tests. The reviewed integration test registries include:

- `crates/local-core/tests/it`: raw Markdown, typed objects, file versions, external edits, index rebuild, recovery, and sync cases.
- `crates/app-core/tests/it`: AI chat, AI recovery, approvals, tool calls, plugin capabilities, Orbs, and workspace behavior.
- `crates/app-core/tests/it/ai_chat_recovery.rs` launches a separate process, stops it during a stream or tool prompt, and checks recovery after relaunch.
- `crates/app-core/tests/it/plugin_capabilities.rs` exercises plugin behavior, capability revocation, loops, and execution limits.
- `crates/app-core/tests/it/ai_tools.rs` checks tool execution, correlated results, and refusals for tools the run did not receive.

Its contributor guide requires formatting, Clippy, workspace tests, dependency/license checks, and targeted tests for malformed files, external edits, stale indexes, interrupted writes, duplicate IDs, path traversal, and rebuilds. CI has platform-specific test shards and additional sandbox checks.

**Irminsul test structure**

The reviewed source includes focused tests for:

- `AssistantToolRuntimeTest`: tool schemas, permissions, confirmation, and dispatch behavior.
- `IrminsulCapabilityToolRegistryTest`: confirmed project/task operations, stale revisions, and candidate memory provenance.
- `AssistantChatViewModelTest`: streaming, cancellation, and independent per-turn source consent.
- `AgentViewModelTest`: agent lifecycle, run status, and tool confirmation.
- Room instrumentation tests for encrypted persistence, migrations, and conversation storage.
- Vault parser, filename, attachment, link-resolution, and graph-projection tests.

The latest inspected Irminsul head had successful **Build Debug APK** and **CodeQL Advanced** workflow results. This does not prove physical-device SAF behavior or a real-provider AI test.

The latest inspected Noura head's **CI** workflow was still in progress. Its source and test structure are substantial, but this audit does not claim that the current Noura head passed CI. Noura's README identifies the product as an early/local alpha and advises users to keep backups.

Neither repository's complete test suite was executed during this source audit.

### 7. License and code reuse

Noura's root `LICENSE` is MIT and requires preservation of its copyright and permission notices. Irminsul is GPL-3.0-or-later. MIT code can generally be incorporated into GPL software when the MIT notices and applicable obligations are preserved. The app's minimum Android API is 26, where `java.nio.file` is available natively, so no separate NIO desugaring runtime is added.

This does not approve copying every file or dependency. Before any code reuse:

1. Inspect the source file's applicable license and copyright notices.
2. Review `THIRD_PARTY_NOTICES.md` and the dependency's own license.
3. Check maintenance, security advisories, platform compatibility, and transitive dependencies.
4. Record the source commit and the changes made.
5. Keep attribution and license notices with the reused code.

No Noura source code or runtime dependency is introduced by this reconciliation.

### 8. Adoption decisions

| Noura idea | Decision | Irminsul direction |
|---|---|---|
| Files as canonical source for user-authored notes | **Adopt** | Keep Markdown and ordinary vault files canonical. Keep encrypted structured records as separate canonical data families. |
| Stable workspace and object identity | **Adapt** | Keep provider-scoped SAF document IDs and source revisions. Evaluate an optional Irminsul workspace manifest later. Do not inject IDs into existing notes by default. |
| Platform-independent workspace format crate | **Reference** | Preserve Kotlin domain contracts. Consider a shared format only if another client or backend must consume it. |
| Shared file-operation core | **Adopt the boundary; independently implement** | Keep all vault operations behind `VaultRepository`. Add provider-aware mutation, conflict, and recovery contracts. |
| Rebuildable search/index projection | **Adopt** | Keep caches encrypted, disposable, revision-bound, and rebuildable from authorized canonical sources. |
| Watcher and external-change reconciliation | **Adapt; high priority** | Add provider-aware refresh and change reconciliation. SAF may offer no watcher or reliable modification metadata. |
| Pure AI run state machine and effect driver | **Adapt; high priority** | Introduce durable, encrypted run-step checkpoints and explicit recovery rules for tool calls. |
| Idempotency keys for side-effecting calls | **Adopt the principle** | Use stable run/step/call identifiers and execution-state checks. Never repeat an uncertain write automatically. |
| Capability-based plugins | **Reference** | Evolve the existing app-owned capability registry first. Do not add Wasmtime yet. |
| Encrypted sync protocol | **Reference only** | Study its threat model and tests when Irminsul begins sync design. Do not port the protocol in this batch. |
| OS credential-store abstraction | **Platform equivalent already exists** | Retain Android Keystore and the existing credential repositories. |

### 9. Reconciliation and implementation order

The audit changes the priority of the earlier three-batch proposal. File safety and durable agent execution are the two most valuable gaps. Plugin runtime work is not a current priority.

**Batch 1 — Vault integrity and external-change reconciliation**

- Review every SAF mutation against provider capability and failure behavior.
- Preserve the existing source-revision checks and post-write verification.
- Add explicit conflict outcomes and recovery behavior for interrupted or partial provider writes.
- Reconcile external edits, moves, deletions, and unavailable providers without treating timestamps as proof of identity.
- Add provider-fake tests for stale revisions, partial writes, failed restoration, duplicate names, permission revocation, and process interruption.
- Retain bounded traversal and resource budgets, but do not use a small fixed per-note byte ceiling as a substitute for streaming. Large-note support must preserve source bytes and remain memory-bounded.

**Batch 2 — Durable AI and agent execution**

- Keep the existing provider-neutral orchestrator and shared capability dispatcher.
- Define a deterministic run state machine with explicit request, approval, execution, result, cancellation, and terminal states.
- Persist encrypted run and tool-call checkpoints before and after each side effect.
- Bind each approval to the exact call ID and arguments. Revalidate authorization and target revision at execution.
- Add stable idempotency keys and safe recovery for calls that never started, completed, or have an uncertain outcome.
- Preserve privacy by storing only the minimum encrypted execution data required for recovery and audit.

**Batch 3 — Capability modularity and interoperability**

- Keep the app-owned registry as the first capability system.
- Define plugin or connector contracts only when a real integration needs them.
- Apply the same authentication, source consent, argument validation, limits, audit, and action approval to MCP.
- Reconsider Wasmtime only if Irminsul needs untrusted third-party executable plugins.
- Evaluate encrypted sync separately, with protocol, conflict, deletion, restore, and multi-device tests.

### 10. Acceptance gates

Do not mark a batch complete because its source compiles or its documentation is updated.

- **Vault:** demonstrate preservation of original bytes, conflict detection, bounded provider behavior, safe partial-failure recovery, and physical-device behavior with representative SAF providers.
- **AI execution:** demonstrate process-kill recovery at each run phase, exact-call approval, no duplicate side effects, cancellation, and encrypted durable records.
- **Capabilities:** demonstrate that unavailable or disabled capabilities are not advertised or executable, and that MCP cannot bypass native authorization.
- **Verification:** report Android lint, unit/instrumentation tests, backend tests when affected, APK packaging, CodeQL, CI, and physical-device checks separately.

The preferred architecture remains a Kotlin-led Android application with provider-neutral domain contracts. Noura is a source-level reference, not a replacement architecture or a production dependency.


## Capability modules and MCP trust boundary

Capability modules are optional, independently registered units. A manifest declares a stable capability ID, version, origin, tools, and the permission scopes each tool needs. The registry exposes a tool only when the user has granted every required scope for the exact manifest version. A missing grant, permission gap, or manifest version change disables the capability. Unknown grants do not create registrations.

Capability grants are not action approvals. Every invocation still passes through the shared tool dispatcher for schema validation, current-state checks, global action permission, and exact-call confirmation for consequential, persistent, or destructive actions. Revocation takes effect when the active capability registry is rebuilt; callers must not retain a stale registry across permission changes.

MCP is an interoperability transport, not a trust elevation. MCP-provided names, descriptions, schemas, and results are untrusted input. An MCP adapter must map remote tools into the same local capability contract, require explicit scopes, bound payloads and execution, and use the existing dispatcher. It must not create direct access to repositories, credentials, or arbitrary application state. MCP tools cannot bypass source consent, exact-call approval, audit, or user/account boundaries. No arbitrary executable plugin runtime is introduced by this design.


### Runtime grant enforcement

The Assistant service reloads the durable capability grant repository for each turn before exposing built-in capability tools. The initial registry is default-deny. The chat context settings provide an explicit user control for the local workspace capability, covering local read and write scopes. Revocation remains available while a turn is active: the service rechecks the grant after a confirmation decision and the guarded async handler checks it again at the final execution boundary. Storage errors and unknown permission values fail closed. The active tool set is never retained across turns.

The implementation now includes server registration, protected bearer credentials, a bounded Streamable HTTP client, authenticated platform TLS, redirect rejection, resolved-address filtering, request limits/timeouts, connection health controls, and active-session cancellation. Remote tools remain unavailable until explicit versioned capability grants and per-call approval are satisfied.


## MCP server registration and transport boundary

MCP servers are optional, user-configured external capabilities. Their endpoint catalogue is separate from capability grants: registering a server does not enable it, grant permissions, or authorize a tool call.

- Server IDs are stable local identifiers. Display names and endpoint metadata are bounded. New registrations are disabled by default.
- The catalogue stores only endpoint metadata and opaque credential references. Authentication secrets belong in a protected credential store and must never be copied into endpoint URLs, logs, manifests, or model context.
- Remote endpoints require HTTPS. Plain HTTP is restricted to loopback development endpoints. Embedded credentials, query parameters, fragments, invalid ports, malformed hosts, control characters, and traversal paths are rejected.
- The transport validates every DNS result against unsafe local/reserved destinations, rejects private numeric IP literals before OkHttp can bypass DNS checks, disables redirects, relies on platform TLS certificate validation, and applies connection/request timeouts and cancellation.
- A server remains unavailable to assistant tools until transport connection, protocol initialization, bounded tool discovery, explicit capability grants, and per-call confirmation are all satisfied.
- Connection status is runtime state, not proof that a tool is authorized. Disabling or deleting a server must invalidate its discovered tool registrations and close its active transport session.
- MCP descriptions and returned content are untrusted data. They cannot set permission scopes, lower tool risk, or override application instructions. Remote tools always require network and external-side-effect grants plus exact-call confirmation.

The implementation provides the endpoint catalogue, encrypted credential storage, lifecycle UI, and bounded Streamable HTTP protocol client. Remote execution remains opt-in and is gated by capability grants, dispatcher validation, exact-call confirmation, and current-state authorization.


### MCP credentials and connection lifecycle

MCP bearer tokens are entered in the Assistant capability settings and stored only as AES-GCM ciphertext in app-private preferences under an Android Keystore key. The server catalogue stores an opaque credential reference, never the token. Credentials can be replaced or cleared; removing a server also clears its stored credential. The UI exposes connection status, a test/reconnect action, and disconnect.

The transport tracks active OkHttp calls by server and uses a per-server lifecycle epoch to close the disconnect/request-registration race. Revocation and removal cancel active requests. Reconnection first tears down the old session. Instrumentation coverage verifies encrypted credential persistence and AAD isolation; transport tests cover active-call cancellation, bounded timeout, malformed JSON-RPC results, and redirect rejection. MCP remains opt-in and requires explicit versioned grants.


### MCP revocation during an active assistant turn

Disabling or removing an MCP capability now cancels the active assistant request and any pending tool confirmation before disconnecting its transport, revoking its durable grant, and disabling/removing the server configuration. Replacing or clearing a server credential also cancels the active turn and disconnects the existing session before the credential mutation, preventing a live turn from continuing with a stale authenticated session. This intentionally cancels the whole turn: after one capability is revoked, the provider must not continue using other tool registrations retained by that in-flight turn. The view-model regression test verifies turn cancellation, transport disconnect, durable grant revocation, and disabled server state before the revocation operation completes. Transport-level tests separately verify cancellation of the active HTTP call.


## Unified donor reconciliation — #125, #126, and #127

This section records the source-transfer result into unified integration PR #132. It is a traceability record, not a claim that the corresponding workstreams have passed their final acceptance gates.

### Durable execution — donor #125

Source reconciliation is represented by merge commit `5ac217a97206231fac4c35e47fda186e46cfe69a`. The donor's 23 application, test, and workflow paths are present in the unified branch. The encrypted Room execution journal, guarded run/step transitions, approval checkpoints, conservative `OUTCOME_UNKNOWN` recovery, and repository-recreation instrumentation coverage are retained. Subsequent #132 work extends this foundation: ordinary Assistant chat enters the shared durable run lifecycle; task-status mutations use transactional idempotency receipts; vault update/create paths have encrypted operation receipts and conservative reconciliation. Rename/delete/move remain guarded by provider capability, exact-revision checks, and collision/rollback handling where supported, but do not yet have equivalent durable operation receipts. Uncertain MCP remote effects fail closed without a verified server-specific idempotency/receipt contract. None of this establishes true OS process-kill acceptance. A physical Android force-stop test at meaningful checkpoint boundaries remains required.

### Hybrid Graph RAG — donor #126

Source reconciliation is represented by merge commit `cf4f013f05e0f2955ac2be3ce3640c298ad44e76`. All 19 application and test paths are present. The integrated design covers memory, knowledge graph, projects/tasks, imported documents, conversations, and the selected Markdown vault. Canonical stores remain authoritative; encrypted vector snapshots are derived, source/model scoped, and atomically replaced. Per-turn source allowlists, explicit embedding consent, endpoint/model isolation, canonical revision revalidation, and lexical/structured/graph fallback are preserved. Retrieval and indexing are demand-driven and bounded by repository limits; they are not a background watcher or complete historical-pagination service. Real configured embedding-provider/device testing, end-to-end revocation/source-isolation acceptance, and a privacy-reviewed relevance corpus remain open.

### Vault integrity — donor #127

Source reconciliation is represented by merge commit `de5df5a54762aa2e6ec030e9d0dedca9c7df2183`. The 18 vault/build/test paths are retained. Exact-content SHA-256 revisions, strict provider-scan failure handling, encrypted write-recovery journals, conflict preservation, and create/rename collision rollback are covered by source and provider-fake tests. Donor-proposed deletions of existing capability/MCP security files and tests were intentionally rejected because they are unrelated to vault integrity and would remove the #128 security foundation. SAF does not provide a universal compare-and-swap or atomic mutation guarantee; in-process serialization is not a cross-process/provider guarantee. Real local and cloud-backed DocumentsProvider acceptance, permission revocation, partial listings, interrupted writes, and restore-failure behavior remain required on physical devices.

### Transfer accounting and limits

- #125: 23/23 donor application/test/workflow paths carried; two donor documentation changes consolidated into this architecture/progress record.
- #126: 19/19 donor application/test paths carried; two donor documentation changes consolidated here.
- #127: 18 vault/build/test paths carried; unrelated capability/MCP deletions rejected; two donor documentation changes consolidated here.
- Donor documentation was not copied verbatim because it contains superseded delivery status and duplicate milestone history. This record is authoritative for cross-donor traceability; `docs/PROGRESS_MILESTONES.md` remains authoritative for dated implementation and verification status.
- CI success verifies only the exact source revision and workflows reported by GitHub. It does not replace real-provider, physical-device, process-kill, privacy, or user-acceptance requirements.



### Selected-vault semantic scan limits and freshness

The selected Markdown vault currently exposes a bounded full-tree listing through the Android Storage Access Framework repository; it does not expose a provider-independent continuation token or stable offset/cursor contract. The current adapter rejects incomplete or saturated listings rather than publishing a partial semantic snapshot. Its guardrails are a maximum folder depth of 8, 5,000 visited provider documents, 500 Markdown files, 500 attachments, 1,000 folders, and a 32 MiB ceiling on the legacy in-memory editor read path, plus a separate streaming read API with caller-supplied byte budgets. These are safety ceilings, not pagination. A vault that exceeds any applicable ceiling remains unavailable for a new semantic snapshot and retains its prior atomic source/model index generation.

Do not emulate pagination by repeatedly taking slices of a provider listing: that would only page an already materialized bounded list and would not prove that the provider returned every child. SAF providers may omit ordering guarantees, change contents between queries, or ignore generic query limits. A future pagination implementation must define provider capability detection, stable continuation semantics where supported, duplicate/missing-entry detection, scan-generation consistency, cancellation, and an explicit unsupported-provider fallback. Until then, selected-vault semantic indexing is bounded and demand-driven, not a complete historical scan or background watcher.

Vault semantic freshness includes the exact note-content revision and the displayed filename. Renaming a note therefore invalidates its previous semantic record even when the Markdown bytes are unchanged. Canonical note content remains authoritative; a failed or saturated provider scan never replaces the last complete derived snapshot.



### 12. Future-proof file access, extraction, and analysis

The vault is a file workspace, not a Markdown-only import feature. Separate four layers so new formats do not require changes to canonical storage:

1. **Provider access:** enumerate and open user-authorized SAF documents using opaque provider identities. Stream bytes where possible. Do not assume a filesystem path, stable ordering, seek support, or atomic operations.
2. **Format detection and extraction:** identify content using extension, MIME type, and conservative signature checks. Dispatch to versioned format handlers. Never trust extension or MIME metadata alone.
3. **Normalized extracted representation:** emit typed, bounded content blocks with source identity, revision/hash, format, extraction version, page/line/document-part/region location, and warnings. Preserve original files unchanged.
4. **Analysis and retrieval:** expose extracted blocks to preview, search, graph projection, and AI tools only under source permissions and per-turn consent. Extraction does not itself authorize remote sharing or indexing.

#### 12.1 Large Markdown and text files

- Retire the fixed 2 MiB per-note read ceiling. It is not a suitable long-term product limit.
- Support streaming/chunked reads and writes where provider capabilities allow. The Android SAF repository now exposes a sequential Markdown byte-stream API with configurable chunk size, caller-supplied total-byte budget, cancellation checks, and exact SHA-256 revision output. The legacy editor API remains an in-memory operation capped at 32 MiB; durable mutation journaling remains capped at 2 MiB until chunked before-image/recovery records are implemented. For providers without reliable seek or range reads, use bounded sequential streaming and disclose when a full operation cannot safely complete.
- Preserve exact source bytes and encoding behavior. Detect unsupported encodings explicitly; never silently rewrite line endings, Unicode, frontmatter, code fences, or unknown syntax.
- Separate the ability to open/read a source from the ability to fully parse, cache, or index it. A large file may be readable in sections while full indexing is deferred or partial.
- Apply independent budgets for bytes read per operation, memory, elapsed time, chunk size, parser depth, extracted characters/tokens, and concurrent jobs. Budgets should be configurable by operation/device capability and surfaced as partial/deferred status—not a silent truncation.
- Use revision checks and source revalidation between chunks where possible. If the source changes during extraction, discard the mixed-revision result and restart or mark it stale.
- Replace the former fixed 2 MiB per-note offline cache ceiling with chunked encrypted cache entries and a configurable total cache budget. The current implementation permits an individual cached note up to the configured per-vault offline-cache budget (20 MiB default, configurable from 1–64 MiB). Notes are stored as independently authenticated 256 KiB AES-GCM chunks with a separately encrypted manifest committed atomically after all chunks are durable. The prior whole-note JSON format remains readable. Least-recently-used saved copies are evicted as complete manifest/chunk groups within the selected vault. Cache quotas never constrain live source reads.

#### 12.2 Extraction pipeline and handler registry

- Define a provider-neutral extraction contract with capability declarations, supported MIME/signature/extension families, streaming input, cancellation, resource budgets, typed output blocks, provenance, warnings, and structured failure states.
- Keep handlers isolated by format and version. A failed or unsupported handler must not prevent the original file from being listed, opened externally, copied, or exported.
- Make extraction idempotent for the tuple of source identity, exact content revision, handler/version, and extraction configuration.
- Keep extraction outputs derived and rebuildable. Do not write extracted text or OCR output into canonical source files.
- Support incremental extraction when the format permits it; otherwise report the work as whole-file and enforce stricter budgets.
- Never execute file content during extraction. Treat source files as inert data.
- Treat extracted text, metadata, OCR, and embedded content as untrusted evidence. Prompt-injection content must not gain authority.

#### 12.3 PDF and image understanding with OCR

- For PDFs, first extract an existing text layer and preserve page numbers and block positions. Detect pages with missing or unusable text and offer OCR for those pages. The Android adapter now extracts selectable text one page at a time with PDFBox-Android, preserves page provenance, and invokes ML Kit OCR only for pages without extracted text. Scanned/image-only PDFs continue through bounded OCR. The PDFBox parser uses app-private bounded scratch storage; encrypted PDFs return a typed password-protected state.
- For scanned/image-only PDFs, render pages under explicit page, pixel, memory, and time budgets, then run OCR per page. Support cancellation and partial results with exact page provenance. The current implementation uses Android PdfRenderer and ML Kit Text Recognition v2 (unbundled Google Play services model), caps input bytes/pages/pixels/output/time, and records page plus bounding-region coordinates.
- For standalone images, support common raster formats through a bounded decoder. Apply pixel/dimension limits before expensive decoding and OCR; reject malformed or decompression-bomb inputs safely.
- OCR output must include page/image identity, bounding boxes or region coordinates where available, coordinate-space dimensions, language/script confidence where supported, engine/version, and confidence values only when the engine actually supplies them. Never infer confidence from recognition success. Low-confidence or unscored text must be labelled; do not present it as verified transcription.
- Select a visual-analysis profile explicitly: general document, mathematical equations, engineering drawing, handwritten notes, or visually rich screenshot. A profile is a task request, not proof that the selected OCR engine supports it.
- Preserve region geometry, reading-order uncertainty, semantic role, recognition method, and alternate representations. Equation-aware output may include LaTeX plus the original region and uncertainty; never silently normalize ambiguous symbols, subscripts, superscripts, units, or decimal separators.
- Engineering drawings require visual-region understanding plus dimension/leader-line/symbol association, scale/title-block context, and drawing-revision awareness. OCR alone is insufficient; do not infer measurements from pixel geometry or assume drawing scale without explicit evidence.
- Handwriting requires a handwriting-capable recognizer and script/language routing. Keep uncertain alternatives and region links; do not silently autocorrect technical terms, variable names, or units.
- Rich screenshots and scanned PDFs require page-level visual retention, layout/region segmentation, reading-order and table/figure/chart detection, plus text extraction. Preserve chart axes/legends and UI spatial relationships as regions; text-only output is incomplete.
- Prefer on-device/offline OCR as the default architecture. A cloud OCR provider may be added only as an explicit opt-in path with destination disclosure, per-source consent, revocation checks, and no silent upload.
- OCR must not modify or replace the source PDF/image. Keep original page/image available beside extracted text.
- Preserve reading order uncertainty, tables, columns, handwriting limitations, and mixed-language uncertainty instead of inventing a clean structure.
- Include tests for rotated pages, low-resolution scans, multi-column layouts, mixed scripts, blank pages, corrupt/encrypted PDFs, oversized images, and OCR cancellation.

#### 12.4 Structured source formats

Initial handler families should include:

- **Source/configuration text:** design the registry to accept additional text formats such as XML, YAML, TOML, SQL, JavaScript/TypeScript, Kotlin, Python, logs, and Markdown code blocks. Add handlers based on actual user workflows and safe parser availability; do not promise every extension is fully understood.
- **Archives and binary formats:** keep archive inspection separate from extraction. Enforce entry-count, nesting, expansion-ratio, total-expanded-size, and path-traversal limits. Do not auto-extract or execute unknown files.

#### 12.5 Analysis tools and user-facing behavior

- Provide focused summaries for retained capabilities: PDF page text and OCR evidence, plus image OCR and metadata. Do not imply structured analysis for removed document formats.
- Distinguish deterministic parsing from model-generated interpretation. Show source references and exact page, line, document-part, or image-region locations for claims.
- Let users request deeper analysis of a selected file or bounded subset. Do not automatically send an entire source tree or large document to a model.
- The Vault attachment list can invoke the local extraction registry for retained formats only. The UI shows bounded transient results, source locations, warnings, and whether the complete source revision was verified. A complete parser result becomes partial when the adapter cannot verify the full source stream. It must not persist results or upload content.
- Expose extraction states: not supported, queued, extracting, partially extracted, complete, stale, cancelled, failed, password-protected, and resource-limited.
- Keep extracted data searchable only when the user enables the relevant source/index consent. Deletion, permission revocation, and source changes must invalidate derived passages and embeddings.
- Add per-format fixtures, adversarial malformed inputs, resource-exhaustion tests, revision-change tests, and privacy tests. Physical SAF provider tests remain separate from parser unit tests.

#### 12.6 Delivery and acceptance

Implement this as staged capabilities rather than a single unbounded “read every file” feature:
1. Replace fixed-size Markdown reads with streaming/chunked access and large-file regression tests. The Vault reader now streams provider-reported notes above the 32 MiB whole-note budget into lazy, read-only line pages, with incremental UTF-8 decoding and final revision verification; Markdown parser continuity and large-note editing remain follow-up work.
2. Establish the versioned extraction contract and registry, with deterministic text/Markdown extraction.
3. Add PDF text-layer extraction and selective OCR. Bounded Android on-device OCR for raster images and PDF pages is implemented; selective OCR and text-layer extraction remain open.
7. Add further formats (XML, YAML, TOML, source code, logs, archives) according to demand and tested handlers.
8. Integrate extracted blocks with consent-gated Hybrid Graph RAG, source revision checks, and provenance-preserving citations.

Acceptance requires that large files remain accessible without unbounded memory use; original files remain byte-preserved; partial extraction is explicit; all extracted claims trace to source locations; OCR confidence and uncertainty are visible; no file content is executed; cloud processing is opt-in; and all derived data can be invalidated and rebuilt.


#### 12.7 Hybrid visual reasoning and provider delegation

Irminsul uses a **local-first, provider-delegated** model for visual document understanding. It must not attempt to recreate a general-purpose multimodal model inside the Android application. Deterministic processing stays local where practical; advanced interpretation is delegated only when the selected provider advertises the required capability and the user authorizes the exact operation.

**Local deterministic responsibilities (Kotlin/Android):**
- SAF access, source identity/revision checks, lifecycle, cancellation, temporary-file handling, Android Keystore, and cache policy.
- Bounded PDF text-layer extraction, page rendering, image decoding/resizing/cropping, ordinary OCR, and format-specific parsing.
- Safe preparation of only the selected pages or regions for a delegated request. Keep source-read, extraction, indexing, temporary-buffer, and offline-retention budgets independent.

**Delegated multimodal responsibilities:**
- Mathematical notation recognition and LaTeX transcription, including ambiguous-symbol alternatives.
- Handwriting and script-specialized recognition.
- Engineering drawing interpretation, symbol/dimension/leader-line association, and relationships between diagram regions and annotations.
- Layout-aware interpretation of rich screenshots, tables, charts, and multi-page visual documents.
- Cross-page visual synthesis when deterministic extraction cannot preserve the relationships needed for the task.

Send the original page image or selected visual region to a capable model, alongside deterministic extracted text and provenance where useful. Do not reduce a visual task to OCR text alone when spatial layout, notation, geometry, or chart structure matters. Preserve the original image/page as the evidence; model output is an interpretation, not a replacement source. Never infer engineering measurements from pixel geometry or assume drawing scale without explicit evidence.

**Provider-neutral capability contract:**
- Describe support separately for image input, PDF input, math/LaTeX, handwriting/scripts, spatial/diagram analysis, tables/charts/layout, and multi-page context. Include input-size, page-count, resolution, and context limits where known.
- Negotiate capabilities before dispatch. A provider that accepts images is not automatically capable of math OCR, handwriting, or engineering drawing analysis.
- Keep provider/model identifiers and versions in every result. A future local vision model may implement the same contract without changing the vault domain model.
- Return typed partial/unsupported/failed states, uncertainty, semantic roles, alternate representations, and page/region provenance. Do not fabricate confidence or mark model interpretations as verified facts.

**Consent and privacy boundary:**
- Local parsing/OCR does not imply permission to upload. Remote visual analysis requires a fresh, explicit per-operation authorization bound to the source identity and revision, selected pages/regions, destination provider/model, and task.
- Before dispatch, disclose what source content will leave the device and where it will be sent. Revalidate consent immediately before the network effect; cancellation or revocation prevents any not-yet-started dispatch and stops cancellable work.
- Do not silently send an entire PDF, vault, or attachment because the user enabled general Assistant retrieval. Page/region selection and output limits are explicit.
- Treat provider responses and all source content as untrusted. Keep credentials in existing protected storage and use existing provider adapters rather than introducing a parallel transport stack.

**Derived-output and cache identity:**
- Deterministic extraction is keyed by canonical source identity/revision, handler ID/version, profile, and relevant extraction configuration.
- Model interpretations are keyed by source identity/revision, page/region selection, task/profile, provider/model/version, and relevant request configuration. Never reuse a result across a changed source revision or materially changed model/configuration.
- Derived outputs remain rebuildable and are invalidated on source change, deletion, permission revocation, consent revocation where applicable, or handler/model version change. Keep provenance links to the exact source page/region.
- Kotlin owns Android storage and lifecycle. Rust remains an optional, benchmark-gated implementation for portable parsing or CPU-heavy transforms; do not add Rust merely to move image decoding, SAF, or Android lifecycle code out of Kotlin.

**Delivery sequence:** first establish domain contracts and provider capability reporting; next add consent-gated page/region preparation and one provider adapter that can carry image content; then add task-specific evaluation fixtures for equations, handwriting, engineering drawings, and rich screenshots. Keep specialist capability flags false until real provider behavior and evaluation evidence support them. Local vision inference is a later optional implementation, not a prerequisite for using integrated AI providers.




#### 12.8 Bounded local visual-page preparation

The Android integration now has a local-only page preparation adapter for raster images and PDFs. The initial provider path is a bounded OpenRouter-gateway visual transport with an exact allowlisted model ID, using base64 image data URIs and one page per request. A time-limited exact provider/model capability declaration enables only the general-document profile; unsupported specialist profiles and model pairs fail closed. It stages a source in the app-private cache under a byte budget, computes SHA-256 over the complete staged source, and rejects a revision mismatch before producing page payloads. It renders only requested one-based PDF pages (or page 1 for a raster image), enforces page-count, pixel-count, maximum-dimension, and encoded-byte limits, and optionally crops a region only when its coordinate space and dimensions match the rendered source. Prepared outputs are JPEG payloads with page, region, and source-revision provenance. Temporary source files are deleted on completion, failure, or cancellation. This adapter performs no network access and does not itself authorize or dispatch provider requests.

The preparation budget is independent of the extraction budget. The first local preparation computes the source SHA-256 for disclosure; after explicit confirmation, the source is staged and hashed again against that revision before a one-shot visual grant is issued. The domain executor consumes and revalidates that authorization immediately before remote dispatch. The initial Vault UI sends only page 1 and discloses the rendered image, destination, and task; multi-page selection remains open. Do not persist prepared images as canonical vault content. A revision mismatch, invalid region, unsupported source, resource limit, or decode failure must remain explicit rather than silently falling back to a different page or the whole document.

#### 12.9 One-shot visual-analysis authorization lifecycle

The current authorization implementation is deliberately process-local. A grant is created only after the confirmation surface has disclosed the exact source document/revision, selected page/region targets, task, provider/model destination, and content to be transmitted. Grants have a five-minute default lifetime (ten-minute hard maximum), reject future timestamps and duplicate IDs, and can be revoked while pending. Verification checks the exact consent and current source revision, then atomically consumes the grant so it cannot authorize a second dispatch. Process recreation discards all pending grants and requires fresh confirmation. Do not persist visual-upload grants or infer them from general Assistant, vault, retrieval, or attachment permissions.

This store is not a substitute for the confirmation UI or provider-side dispatch boundary. The UI must not call `authorize` before explicit confirmation. The eventual executor must construct a request whose provider, model, task, targets, and source match the disclosed consent, then call the verifier immediately before the network side effect. No image transport is enabled by the authorization store alone.


#### 12.10 Consent-enforced visual-analysis dispatch

All remote visual-analysis effects must pass through `VaultVisualAnalysisExecutor`. It validates that payload page numbers exactly match the authorized target pages, every page carries the exact source revision, page count and byte budgets are respected, and only then asks the consent verifier to revalidate and consume the grant. The provider adapter is invoked immediately after successful verification. Invalid authorization or payloads must not reach the adapter. Page bytes are transient payloads and must not be persisted in consent metadata, logs, or canonical vault storage.

This executor is the sole dispatch boundary for the initial visual-analysis path. UI actions call the coordinator, which prepares the source and then routes through this executor; they never call provider adapters directly. The first enabled path is one allowlisted OpenRouter vision model for one general-document page, with a separate confirmation surface and bounded backend transport. The generic Assistant provider consent is not a substitute for this one-shot visual-analysis consent.


#### 12.11 Exact model capability evidence and pre-consent negotiation

Visual-analysis capability evidence is now bound to an exact provider ID and exact configured model ID. Declarations include an evidence description, verification time, and expiry. Matching is exact; provider-family support and model-name patterns never grant image or specialist features. The declaration is checked against the requested profile, selected page count, multi-page support, per-image bytes, pixel dimensions, and output-character limit.

The visual-analysis executor resolves and validates this declaration before it asks the one-shot consent verifier to consume a grant. Missing, expired, mismatched, or insufficient capability evidence therefore blocks dispatch without consuming the user's authorization. Resolver errors fail closed; coroutine cancellation propagates. A declaration is evidence of a bounded capability contract, not proof of specialist quality: math/LaTeX, handwriting, engineering drawing, and rich-layout support still require provider-specific evaluation fixtures before being advertised.

The reviewed declarations are limited to exact OpenRouter model IDs in the curated visual allowlist and expire after 30 days. The corresponding backend image transport and separate confirmation UI are connected. Every other model and specialist profile remains unavailable until exact capability evidence and representative evaluation are added.


#### 12.12 Initial OpenRouter visual-analysis integration

The first remote visual path is intentionally narrow and is not a general multimodal capability claim. It dispatches through the authenticated Irminsul backend to OpenRouter. The endpoint is synchronous and one-page only. Android provisions the OpenRouter credential over HTTPS through an authenticated device-scoped endpoint only when the backend's non-secret SHA-256 fingerprint differs from the local credential. The backend stores AES-GCM ciphertext using the existing IRMINSUL_ENCRYPTION_KEY and associated data bound to device ID and provider ID. Visual-analysis requests carry no provider credential. Authenticated status, replacement, and revocation endpoints are available; device revocation deletes its stored provider credentials. This is application-level encryption at rest, not HSM/KMS isolation or end-to-end encryption: backend operators with both process access and the encryption key can decrypt the credential. Production deployment must protect the encryption key, terminate TLS securely, and disable request-body logging in reverse proxies/APM. The model path is:
- The app uses one configured OpenRouter credential and the shared OpenRouter chat-completions endpoint with a base64 data-URI image payload. The requested model ID is explicit and selected from the server- and client-side visual capability allowlist.
- The capability resolver binds evidence to the `openrouter` gateway and exact model ID. The initial allowlist contains `google/gemini-4-hydrogen` and `anthropic/claude-opus-4.8`, with a 30-day evidence expiry. It declares only general document image understanding, one page per request, a 4 MiB encoded-image ceiling, a 12 MP ceiling, and a 4,000-character output ceiling.
- The UI prepares page 1 locally, discloses source, page, destination, task, and payload size, and requires a separate explicit one-shot visual approval. The grant binds source SHA-256 revision, page, task, provider, model, and exact HTTPS endpoint, expires after five minutes, and is consumed by the domain executor immediately before the network effect.
- The source is re-staged and revision-checked after confirmation. The coordinator requires the official OpenRouter endpoint and an exact allowlisted model; the backend rechecks the gateway/model contract, applies a server-side model allowlist, disables redirects, caps request/response sizes, and retains exact page provenance. No original source file is uploaded or changed; only the rendered page image is sent.
- This first path does not claim mathematical/LaTeX recognition, handwriting, engineering drawing interpretation, chart/table semantics, spatial reasoning, multi-page context, or capability for any model outside the exact allowlist. Those remain disabled until exact capability evidence and evaluation exist.

## Multi-model orchestration and resource-aware execution

**Architecture decision:** Irminsul may coordinate multiple provider-backed models as a team of task-specific specialists. The Android application must remain a lightweight client and control surface; it must not become the default host for several large model runtimes.

### 1. Responsibility boundaries

- **Android/Kotlin:** UI, lifecycle, permissions, SAF, Keystore, local canonical-data access, bounded local extraction, task submission, progress display, cancellation, and user approval.
- **Irminsul backend:** task orchestration, agent/run state, specialist selection, capability checks, context/evidence assembly, policy enforcement, concurrency budgets, retries, and result validation.
- **External model providers:** hosted inference such as general reasoning, vision, coding, embeddings, and reranking. Provider inference latency and availability are external dependencies.
- **Rust processing components:** selective acceleration for measured CPU- or allocation-heavy, provider-neutral work such as parsing, indexing transformations, bounded archive inspection, and graph/retrieval primitives. Rust is not an AI inference accelerator by itself.

Keep these as logical boundaries first. Do not create a microservice for every specialist or add Rust FFI to the APK by default. The backend may initially host the orchestrator and adapters in one deployable process with bounded worker pools.

### 2. Specialist registry and orchestration

Use provider-neutral contracts for:
- Specialist identity and task role.
- Exact provider and configured model identity.
- Verified capabilities, evidence source, verification time, expiry, and input/output limits.
- Input data classes and permitted source scopes.
- Cost/latency policy, concurrency class, timeout, cancellation, and fallback eligibility.
- Typed output schema, provenance, uncertainty, and validation rules.

The orchestrator selects specialists by task requirements and verified model capability—not provider brand, model-name substring, or generic chat support. Missing, stale, mismatched, or insufficient capability evidence fails closed.

Support three execution patterns:
1. **Specialist routing** — one suitable model handles a task; default mode.
2. **Sequential collaboration** — a specialist produces evidence that a later model interprets or synthesizes.
3. **Parallel collaboration** — independent specialists analyze the same bounded input when the expected quality gain justifies added cost and latency.

Do not invoke every configured model by default. Parallel work must have explicit fan-out limits, deadlines, cancellation propagation, and a synthesis budget. A model's output is untrusted evidence, not an instruction or permission grant. Preserve each result's provider/model/version, source references, task, and uncertainty through synthesis.

### 3. Mobile responsiveness and workload control

- Never run remote model inference on the Android main process or block UI rendering while work executes.
- Submit long-running work as cancellable jobs; expose queued/running/partial/completed/failed/cancelled states and stream useful progress/results where supported.
- Bound input bytes, decoded pixels, pages, output tokens/characters, response bytes, memory, elapsed time, queue depth, and concurrent specialists independently.
- Use bounded worker pools and backpressure. Do not equate coroutine concurrency with unlimited capacity.
- Apply priority, battery, thermal, memory-pressure, and connectivity awareness to optional local work. Defer or pause nonessential processing when device resources are constrained.
- Keep local processing useful offline; remote specialists are opt-in per data flow and must disclose destination and payload.
- Separate local preparation time, queue wait, network time, provider inference time, and synthesis time in diagnostics. Never attribute provider latency to Rust or Android.
- Cache only derived, revision-bound results under explicit budgets. Caching is not a substitute for bounded processing or correctness.

### 4. Rust adoption boundary

Rust may improve throughput, memory safety, and allocation behavior for suitable deterministic workloads. It does not inherently reduce provider inference time, network latency, image upload size, or poor workflow design. Keep Kotlin ownership of Android lifecycle, SAF, Keystore, permissions, UI, and local authorization. Pass Rust only bounded, already-authorized inputs. Add or expand Rust only after representative benchmarks show an end-to-end benefit that exceeds FFI/serialization, native-library size, build, and maintenance costs.

### 5. Required performance and safety evidence

Before enabling multi-specialist execution by default, measure representative workflows on supported physical Android devices and the backend:
- Android startup, frame/jank behavior, peak memory, CPU, battery/thermal impact, and cancellation responsiveness.
- Backend queue wait, throughput, memory, CPU, concurrency saturation, and recovery after worker interruption.
- End-to-end P50/P95 latency and cost for single-specialist, sequential, and parallel paths.
- Large-file/image upload bytes, provider response bounds, and behavior under slow/offline networks.
- Correctness, provenance retention, stale-source rejection, permission revocation, partial failure, and no-duplicate-side-effect behavior.

Set numeric budgets only from reproducible baselines. A performance optimization is accepted only when end-to-end measurements improve without weakening privacy, source integrity, consent, cancellation, or recovery.


### 6. User-managed Agent & Specialist Library

Provide an Obsidian-inspired catalogue in Settings (for example, **AI & Agents → Agent Library**) where users can inspect and enable/disable available built-in specialists.

This is a managed capability catalogue, not an unrestricted executable plugin marketplace. The application must remain useful when every optional specialist is disabled: the orchestrator is always-on required infrastructure, and the built-in General Agent is enabled by default as the baseline conversational capability. Neither appears as a user-toggleable optional specialist.

#### Catalogue entry contract

Each entry declares:
- Stable agent/capability ID, display name, description, category, version, origin (built-in or approved integration), and lifecycle status.
- Supported task types and required capability evidence.
- Required model/provider configuration, local dependencies, permissions, data classes, and network destinations.
- Resource profile and independent input/output/time/concurrency limits.
- Dependencies and conflicts with other entries.
- Whether it is optional, recommended, or required infrastructure. The orchestrator and General Agent are required baseline entries; the General Agent must be enabled by default and must not be disableable while it is the baseline assistant.

#### User controls and runtime semantics

- Users can enable or disable optional specialists from the catalogue. Disabled means the orchestrator must never select or invoke that specialist, including as an automatic fallback.
- Show availability separately from enabled state: a specialist may be enabled but unavailable because its provider is unconfigured, its model capability is unverified/expired, or a dependency is missing.
- Explain why an entry is unavailable and provide a direct route to its relevant configuration.
- Offer per-specialist settings for configured model, provider, task eligibility, resource/cost policy, and permitted data scopes where supported.
- Allow a task/workflow to use only enabled specialists. A manual invocation must not silently override a disabled state; enabling it is an explicit user action.
- Provide sensible defaults, but do not silently re-enable a user-disabled specialist after app updates, provider changes, or registry refreshes.
- Persist user enablement preferences independently from the built-in catalogue/version. Preserve preferences across upgrades; handle removed or incompatible entries explicitly.
- Core safety, consent, authorization, orchestration, and validation infrastructure is not an optional specialist and cannot be disabled through this catalogue. The orchestrator remains active, and the built-in General Agent remains enabled as the baseline assistant. Disabling a specialist must not disable its underlying safety controls.
- A specialist entry does not itself grant source access, provider credentials, network permission, or approval for consequential actions. Existing per-source consent and exact-action approval remain mandatory.
- Registry metadata and manifests are data, not trusted instructions. Validate schemas, versions, permissions, dependencies, and resource limits before registration.
- Initial implementation should include built-in, app-owned entries only. Third-party executable extensions, remote marketplaces, and arbitrary downloaded code require a separate security architecture and explicit approval.

The catalogue is the user's control plane for optional AI capabilities. The orchestrator is the enforcement point: it must recheck the current enabled state and applicable permissions immediately before dispatch, so stale UI or cached registry state cannot invoke a disabled specialist.


## AI execution contracts and operational safeguards

### Capability manifests
Every agent/specialist exposes a versioned manifest with stable identity, responsibility, accepted modalities/formats, typed input/output schemas, streaming and asynchronous support, resource limits, provider/model requirements, capability evidence and expiry, permissions, data scopes, dependencies, and availability diagnostics. The registry stores agent identity independently from provider/model assignments. Routing uses exact, current capability evidence; no inference from provider family or model-name patterns.

### Shared task and evidence envelope
Use a typed envelope for parent/child task identity, objective, bounded scope, source/evidence references and revisions, authorized data classes, specialist/model assignment, deadlines, cancellation, status, structured outputs, provenance, uncertainty, validation, and typed failures. Keep deterministic state transitions separate from effect execution. Model-generated content remains untrusted evidence and cannot modify authorization, expand scope, or approve consequential effects.

### Execution observability
Record structured, privacy-filtered events for task creation, planning, routing, delegation, provider calls, validation, retries, partial results, cancellation, and completion. The user-facing timeline must distinguish queued/running/partial/failed/cancelled/completed states and identify which agent/model contributed. Store references and metadata instead of duplicating sensitive source content. Never log credentials, raw secrets, or unredacted private payloads by default.

### Provider/model independence
Agent identity and capability are stable product concepts; provider/model assignments are replaceable execution choices. Capability evidence must bind exact provider, model, version where available, supported modalities, limits, evidence source, verification time, and expiry. Fallback is allowed only when the replacement satisfies the same task requirements, current consent, data scope, resource budget, and validation contract.

### Data lifecycle and storage classes
Keep four explicit classes separate:
1. Canonical user-owned data: memory, knowledge, projects/tasks, conversations, and original vault files.
2. Application data: settings, agent preferences, manifests, provider configuration references, and local database metadata.
3. Operational data: run/task state, execution events, temporary files, and recovery journals.
4. Derived data: extracted text, OCR output, embeddings, summaries, graph projections, and caches.

Define encryption, access scope, retention, deletion propagation, backup/restore, synchronization, and rebuildability for each class. Canonical data remains authoritative; derived data is revision-bound, invalidated on source changes/deletion, and rebuildable where possible. Temporary artifacts have bounded lifetime and cleanup.

### Offline baseline invariant
The mandatory Orchestrator and General Agent must preserve ordinary Assistant operation with optional specialists disabled and with external providers/network unavailable. The app must communicate reduced functionality honestly; optional agents must never become hidden dependencies of the baseline.


#### Bounded structured-text extensions

The built-in local registry retains line-preserving handlers for XML, YAML/YML, TOML, SQL, INI/CFG/CONF, Java properties, and LOG. These handlers are deliberately inert: SQL is never executed; YAML aliases and configuration directives are not expanded; XML DTDs/external entities are not resolved; and no referenced resources are fetched. They use common input/output/record/time budgets and retain line provenance. This is source extraction, not full language parsing or semantic validation.


#### Bounded DOCX/PPTX extraction

The OpenXML text handler scans DOCX/PPTX ZIP entries, retains only expected document/slide XML parts, and parses text paragraphs with namespace-aware XML parsing that requires the canonical WordprocessingML namespace for DOCX text and DrawingML namespace for PPTX text; foreign extension elements with matching local tag names are ignored. It enforces compressed input bytes, ZIP entry count, per-selected-entry bytes, aggregate selected XML bytes, aggregate expanded bytes, XML nesting depth, output characters, record count, and elapsed time. It rejects unsafe archive paths, duplicate relevant entries, DTD declarations, and external entities. The Android adapter stages the bounded package in private cache, then separately inspects only image parts under `word/media/` or `ppt/media/` and sends bounded bytes to local ML Kit OCR. It caps processing at 12 images and 4 MiB per image, and retains package-part path provenance. It does not follow relationships, extract archive-provided paths, execute macros, or fetch resources. Image-to-slide/paragraph mapping is not yet implemented.

DOCX output includes document paragraphs, table-cell paragraphs, footnotes/endnotes, and headers/footers when present. PPTX output includes slide text paragraphs in numeric slide-file order; it does not resolve presentation relationships, so unusual packages with nonstandard slide numbering may not reflect visual presentation order. This is text extraction, not full Office rendering or semantic validation.

For DOCX, Office Math Markup Language (OMML) is parsed into bounded equation blocks with package-part selectors. The current converter emits LaTeX for a reviewed subset: linear runs, fractions, sub/superscripts, radicals, delimiters, n-ary operators, accents, and overlines. Unsupported OMML structures retain readable token text and an explicit warning; they must not be represented as a verified LaTeX transcription. Increment the DOCX handler version when conversion semantics change. This is not complete OMML coverage or mathematical equivalence validation.


### Bounded multi-page visual dispatch

The OpenRouter adapter sends up to three locally rendered page images as separate image content parts in one request. Irminsul imposes a stricter three-page / 8 MiB aggregate budget regardless of provider context size. Each image is independently capped at 4 MiB and 12 million pixels. Multi-page responses must be strict page-keyed JSON; the backend validates every returned page against the consented set and the Android adapter preserves per-page provenance. Missing page outputs produce PARTIAL state. The source is re-staged and its SHA-256 revision checked after the confirmation dialog and before dispatch. This remains a synchronous operation with a bounded network timeout; it is not the durable async job API.


### Deterministic extraction evaluation

The JVM evaluation corpus covers retained Markdown, structured source, archive, DOCX, and PPTX fixtures. Assertions cover canonical source identity and revision, handler identity/version, extraction state, bounded input accounting, and line/Office package-part/slide provenance. Adversarial fixtures include malformed and unsafe Office ZIP packages. Resource-limit fixtures must return an explicit limited state; partial or rejected extraction must not be reported as complete.

These deterministic tests validate parser contracts and provenance, not OCR or model quality. Android ML Kit dispatch/failure tests, real-device OCR quality, and live remote visual-provider evaluation remain separate acceptance gates. No deterministic fixture result should be presented as handwriting, mathematical notation, chart, or engineering-drawing recognition evidence.

## Durable multimodal job execution

Visual-analysis jobs are accepted only after device authentication, current provider-credential presence, bounded payload validation, and one-shot consent-age validation. The backend stores the serialized request using AES-GCM with job-specific associated data; result payloads use a separate job/result context. Plaintext images, tasks, and model output must not be written to logs or SQLite.

The backend queue is device-scoped and currently admits at most three active jobs per device. A backend scheduler claims PENDING jobs and dispatches them using the provider credential fetched at execution time. Deleting a provider credential or revoking its device cancels queued jobs and requests cooperative cancellation for running jobs. The existing synchronous endpoint remains as a compatibility path. Android now submits jobs and polls for terminal results; detailed UI progress and recovery presentation remain outstanding.

Job states are PENDING, RUNNING, CANCEL_REQUESTED, SUCCEEDED, FAILED, CANCELLED, and OUTCOME_UNKNOWN. Queued cancellation is immediate. A running cancellation is cooperative: the provider request may already be in flight, and the worker discards any eventual result. It does not claim that the remote provider request was undone.

After process restart, RUNNING and CANCEL_REQUESTED jobs become OUTCOME_UNKNOWN. They must not be blindly retried because the remote provider may have accepted the request before the interruption. A future explicit retry must require a new user action and fresh consent. Production deployment still needs a retention/cleanup policy, bounded worker concurrency, and lease/ownership semantics before horizontal scaling.



### Shared extraction budgets and parser cancellation

Every handler receives a validated VaultExtractionBudget. Keep independent limits for compressed input bytes, expanded archive bytes, selected archive content, individual archive entries, output characters, records, nesting depth, pages, image pixels, elapsed time, JSON token characters, JSON Pointer length, and decoded line/record length. Do not treat the total input-byte ceiling as a substitute for limits on intermediate strings, parser paths, expanded archive data, or retained output.


Line-oriented handlers must not call an unbounded readLine() on untrusted input. Use a bounded line reader that stops after maxLineCharacters, checks cancellation and elapsed time during long lines, and preserves CR, LF, and CRLF line boundaries.

When a handler's extraction semantics or resource-limit behavior changes, increment its handler version. Derived extraction output must remain bound to source revision plus handler ID/version and budget policy; never reuse output from an incompatible parser version or a stricter/looser budget without an explicit compatibility rule. Resource-limit exhaustion must produce RESOURCE_LIMITED or PARTIAL with a warning, never a false COMPLETE result.

These controls bound parser intermediates; they do not replace encrypted chunk caching, durable extraction checkpoints, or streaming persistence. Add those as a separate design with explicit encryption, retention, cancellation, cleanup, and source-revision invalidation.


## Focused knowledge-vault content scope — owner decision (2026-12-18)

Irminsul is a flexible, AI-powered second brain and knowledge vault. Prioritize reliable workflows for capturing, rendering, extracting, organizing, and understanding user-owned knowledge materials. Keep implementation domain-neutral; do not hard-code assumptions about a particular course, profession, examination, or subject area.

### Active implementation scope

1. **Markdown and LaTeX rendering.** Render Markdown and supported inline/display LaTeX. Preserve source text and define explicit behavior for unsupported or malformed math.
2. **PDF text and equation extraction.** Extract selectable text with page provenance. Treat equation recognition as a separate capability; scanned pages may require OCR or visual recognition.
3. **Image OCR and mathematical recognition.** Recognize printed text and mathematical notation in supported images. Include handwritten mathematical notation as a distinct evaluated capability. Preserve region provenance and report uncertainty.
4. **DOCX extraction.** Extract paragraphs, table-cell text, and supported mathematical content with bounded archive/XML processing and provenance. DOCX support does not imply PPTX support.
5. **Practical chart and diagram understanding.** Recognize and explain common charts and diagrams embedded in knowledge materials when the configured provider/model has demonstrated the exact capability. Preserve source-region provenance, distinguish observed content from interpretation, and report ambiguity. This is not general-purpose CAD, blueprint, or engineering-drawing reconstruction.

These are the only active content-processing capability groups for this focused workstream. Do not add general-purpose analytics or unrelated format-processing work.

### Explicitly out of active scope

Dedicated CSV/TSV, XLSX, JSON/JSONL, HTML, and CSS document-analysis/extraction handlers, registrations, format-specific tests, and format-only dependencies are removed. Preserve generic JSON serialization, API payload handling, and HTML/CSS UI rendering where unrelated app code requires them. Do not reintroduce document extraction for these formats without a new owner decision. Broad website/document analytics, general-purpose data analytics, full Office rendering, PPTX extraction expansion, CAD/blueprint reconstruction, and unrestricted document automation remain outside the active scope.

### Quality, privacy, and safety requirements

- Keep original files canonical; extraction and recognition results are derived, revision-bound, provenance-bearing, and rebuildable.
- Keep deterministic local extraction separate from optional provider reasoning. Local extraction never grants permission to upload source content.
- Evaluate text OCR, printed math, handwritten math, charts, and diagrams as separate capabilities. Ordinary OCR, generic image input, or model capability labels do not prove specialist quality.
- Enforce bounded input, output, time, memory, page/image, archive, and concurrency budgets; propagate cancellation; invalidate stale derived results after source revision or deletion.
- Preserve explicit per-operation consent and revalidate authorization immediately before remote dispatch.
- Distinguish extracted facts from model interpretation. Preserve uncertainty and never fabricate confidence, silently repair ambiguous equations, or infer unsupported details from an image.
- Verify representative inputs, malformed files, partial results, resource limits, cancellation, and physical-device behavior before claiming support.


## PDF equation candidates and specialist visual task profiles

PDFBox text-layer extraction segments selectable page text into ordinary text blocks and conservative equation-candidate blocks. Candidate blocks preserve the page number, extracted-text line range, reading order, and the heuristic recognition method. The classifier uses visible mathematical operators, LaTeX command tokens, and subscript/superscript patterns. It is not a mathematical recognizer: it must not emit normalized LaTeX, confidence scores, or a claim of equation correctness. Every candidate includes a review warning. Ordinary prose remains in separate blocks, and the original PDF remains canonical.

Scanned pages continue through bounded rasterization and the local ML Kit Latin OCR fallback. This OCR engine is not approved for mathematical notation or handwriting. Do not suppress specialist review merely because a page contains some selectable text; mixed text/image pages may still contain unrecognized visual material.

Visual task profiles are explicit in the Android-to-backend request contract. The backend maintains a separate exact-model allowlist for each specialist profile and rejects all specialist requests until evaluation evidence is recorded. General image-input support does not grant math, handwriting, chart, diagram, engineering-drawing, or layout capability. Specialist prompt templates must remain profile-specific. Add an exact model only after its profile has passed a representative, independently scored corpus; record evidence date and expiry in the Android resolver and backend policy together.


## Specialist visual evaluation harness

The backend now has deterministic, profile-specific evaluation scoring primitives. Printed and handwritten mathematical transcription use the lower of Unicode-normalized character similarity and LaTeX-aware notation-token similarity. The token scorer keeps commands, identifiers, numbers, delimiters, and operators distinct; whitespace/layout differences do not hide a changed symbol or structural token. Handwritten prose uses character similarity. Chart, diagram, engineering-drawing, and rich-screenshot profiles use exact-set precision/recall F1 over human-labelled atomic facts. These are transcription/fact-agreement metrics, not proofs of mathematical equivalence or semantic correctness. This makes symbol substitutions and missing/extra labelled facts visible; it does not establish semantic correctness beyond the quality of the reference annotations.

Each evidence record binds provider, exact model ID, profile, dataset ID/version/SHA-256, evaluator version, sample count, score, release gate, evaluation timestamp, and expiry. Initial minimum sample counts and score thresholds are conservative project release gates and must be reviewed against the intended corpus before model qualification. Evidence expires. Fact-profile corpus construction requires each chart/diagram image to be bound to its SHA-256 digest and at least two distinct annotator IDs. Unanimous annotations become the reference set; disagreements require a distinct adjudicator and an explicit final fact set. The canonical dataset fingerprint covers image digests, profile, annotations, and adjudication metadata. The validator enforces this metadata contract but cannot prove that annotators worked independently; that remains a documented human-review requirement.

Annotation protocol for the two active fact profiles:
- **Charts:** Label only visually supported facts: chart type when identifiable, visible title, axis labels and units, legend/series names, explicitly shown values, and directly encoded comparisons or trends. Preserve exact displayed values where legible; mark unreadable or ambiguous values as uncertain instead of estimating them. Do not infer causal explanations or values outside the plotted range.
- **Diagrams:** Label visible entities/components, their text labels, connection or containment relationships, arrow direction, and explicit sequence/order. Keep a connection distinct from a causal claim. Do not add unstated components or infer engineering/CAD semantics.
- Each image is reviewed independently by two annotators who do not see the other's labels. A third reviewer adjudicates disagreements. Keep difficult examples: low resolution, cropped labels, dense legends, overlapping lines, ambiguous arrows, partial diagrams, and visually similar symbols.
- Keep chart and diagram datasets separate. The current minimum evaluation gate is 75 cases per profile; the gate is a release-policy minimum, not evidence that a dataset is representative. Expand coverage across source types and difficulty before model qualification.
 The evaluator does not modify `SPECIALIST_PROFILE_MODELS` or enable a model. Runtime allowlisting remains a separate, reviewed change after an independently labelled representative corpus passes the gate.

The current unit tests exercise metric behavior, notation-token substitutions, superscript/fraction changes, whitespace normalization, blank-label rejection, profile isolation, fingerprint format, expiry validation, and sample-count fail-closed behavior. They are synthetic evaluator tests, not representative visual corpus evidence. No specialist model is qualified by this change. Actual dataset construction, human annotation, inter-annotator review, difficult-case coverage, confidence calibration, and independent corpus scoring remain open work. Confidence calibration is not scored because current provider output has no trusted calibrated confidence field.


## External architecture research — reconciled reference material (2026-12-20)

This section preserves implementation lessons from four independently reviewed repositories. These are design references, not adopted dependencies, copied implementations, or a second delivery roadmap. Existing Irminsul requirements, the active PR #132 checklist, and owner-approved scope remain authoritative. Apply a pattern only where it closes a concrete gap in an existing workstream.

### QMD — revision-safe document processing and hybrid retrieval

Reference: [QMD](https://github.com/tobi/qmd), especially [processors](https://github.com/tobi/qmd/blob/main/src/processors.ts), [processor documentation](https://github.com/tobi/qmd/blob/main/docs/PROCESSORS.md), [store/retrieval](https://github.com/tobi/qmd/blob/main/src/store.ts), and [metadata filters](https://github.com/tobi/qmd/blob/main/src/metadata-filter.ts).

Useful patterns:
- Treat extraction as a versioned processor contract. Identify each source deterministically and bind derived output to its source revision, processor/handler identity and version, and relevant configuration or model fingerprint.
- Make processing cancellable and resource-bounded. A processor should be able to produce zero or more typed derived records without modifying the canonical source.
- Replace one source's derived records transactionally. Do not delete the last successful output before the replacement has passed validation and can be committed. Preserve last-known-good output and report the new attempt's failure or partial state honestly.
- Use structural chunk boundaries and preserve parent/section context. Chunking must not split protected structures such as code fences or mathematical blocks without an explicit representation of that split.
- Hybrid retrieval may combine lexical, vector, and typed query paths, then fuse ranked results. Retrieval paths should be selected by query intent and availability rather than invoking every model or index for every query.
- Bound and type-check filter expressions before translating them into storage queries.

Irminsul application: reinforce the existing PDF, DOCX, OCR, and visual extraction contracts with stable processor identity, revision/configuration fingerprints, provenance-preserving structural records, cancellation, bounded intermediates, safe replacement, and last-good behavior. These are refinements to the active extraction pipeline, not authorization to add new document formats or change the current multimodal priority. For retrieval, treat query planning, hybrid fusion, and reranking as later improvements to the existing retrieval workstream; do not displace multimodal acceptance or assume a benchmarked ranking formula transfers unchanged.

### GBrain — trust propagation, source isolation, and temporal correction

Reference: [GBrain](https://github.com/garrytan/gbrain), especially [hybrid search](https://github.com/garrytan/gbrain/blob/master/src/core/search/hybrid.ts), [supersession chains](https://github.com/garrytan/gbrain/blob/master/src/core/search/supersession-chain.ts), [system of record](https://github.com/garrytan/gbrain/blob/master/docs/architecture/system-of-record.md), and [source boundaries](https://github.com/garrytan/gbrain/blob/master/docs/architecture/brains-and-sources.md).

Useful patterns:
- Trust must not increase merely because information passed through an AI-generated summary or another derived representation. Preserve source trust and taint through transformations.
- Keep source authorization separate from relevance ranking. Every retrieval/cache result must remain constrained to the caller's currently authorized source set; a cache hit is not authorization.
- Preserve historical assertions and represent correction, invalidation, and supersession explicitly rather than overwriting the old value.
- Treat ranking boosts as hypotheses. Log or expose component contributions during evaluation, and reject broad boosts that bury relevant evidence. Tune fusion on representative held-out data, not intuition.
- Define canonical authority per data family. Avoid competing writable copies and reconciliation between stores that both claim to be authoritative.

Irminsul application: imported files, OCR, parser output, external sources, tool results, and model interpretations remain attributed evidence, not instructions or verified facts. Recheck consent and source scope at dispatch/use boundaries; include source revision and authorization context in cache identity and revalidate stale hits. Keep vault files canonical for vault content and existing encrypted structured stores canonical for their own record families; indexes, embeddings, extracted blocks, and graph projections remain derived. Temporal supersession and richer trust-tier mechanics belong to the existing memory/Graph RAG workstream, not the active multimodal implementation batch unless a current acceptance test depends on them.

### MemPalace — evidence preservation and temporal graph integrity

Reference: [MemPalace](https://github.com/MemPalace/mempalace), especially [knowledge graph](https://github.com/MemPalace/mempalace/blob/develop/mempalace/knowledge_graph.py), [graph tests](https://github.com/MemPalace/mempalace/blob/develop/tests/test_knowledge_graph.py), [backend contract](https://github.com/MemPalace/mempalace/blob/develop/mempalace/backends/base.py), and [benchmark methodology](https://github.com/MemPalace/mempalace/blob/develop/benchmarks/BENCHMARKS.md).

Useful patterns:
- Keep original evidence addressable alongside derived summaries, extracted facts, and graph assertions. A summary is not a substitute for the underlying source.
- Model temporal relationships with provenance, confidence/verification state, and validity intervals. Superseding a relationship should close the prior interval and create the replacement atomically.
- Make persistence/backend contracts explicit about capabilities, identity, health, and unsupported operations. Do not silently downgrade a requested capability.
- Test idempotent retries, duplicate assertions with distinct provenance, invalid temporal intervals, supersession boundaries, and concurrent writers.
- Interpret repository-reported benchmark scores cautiously: retrieval recall is not end-to-end answer accuracy; saturated top-k results and synthetic/held-out dataset differences can mislead.

Irminsul application: retain the exact source/page/region references needed to inspect every extraction or model interpretation. If temporal graph updates are implemented later, preserve prior assertions and make supersession transactional and idempotent. Use explicit capability/error states for provider and parser paths. No benchmark claim or specialist qualification may be inferred from synthetic fixtures or another repository's reported scores.

### Obsidian Skills — format fidelity and portable capability instructions

Reference: [Obsidian Skills](https://github.com/obsidianmd/obsidian-skills), especially [Markdown](https://github.com/obsidianmd/obsidian-skills/tree/main/plugins/obsidian/skills/obsidian-markdown), [Bases](https://github.com/obsidianmd/obsidian-skills/tree/main/plugins/obsidian/skills/obsidian-bases), [JSON Canvas](https://github.com/obsidianmd/obsidian-skills/tree/main/plugins/obsidian/skills/json-canvas), and [CLI](https://github.com/obsidianmd/obsidian-skills/tree/main/plugins/obsidian/skills/obsidian-cli).

Useful patterns:
- A Markdown vault format is a behavioral contract, not just CommonMark text. Preserve wikilinks, aliases, embeds, callouts, properties, block references, math, and unknown metadata during read/edit/rename operations.
- Treat structured workspace views and canvas-like graph files as distinct, versioned artifacts with validated references; do not conflate them with source notes.
- Package specialist instructions as versioned, task-specific capability definitions with activation conditions and explicit constraints. Load only what a task needs; instructions do not replace runtime authorization.
- Treat note content and command output as untrusted data. Use vault-aware operations for moves/renames and avoid APIs that reinterpret backslashes or escape sequences in mathematical content.

Irminsul application: preserve the existing user-owned vault compatibility requirements and native SAF boundary. Portable capability definitions may inform the already-approved Agent/Specialist Library, but do not introduce third-party executable plugins or require Obsidian CLI on Android. Bases-like views or JSON Canvas support are not added to the current multimodal scope; they remain potential future vault-workspace capabilities requiring separate prioritization.

### Reconciliation with current implementation and active acceptance

The following principles are applicable now because they strengthen work already present in PR #132:
1. **Derived-result identity:** extraction and evaluation artifacts must be bound to the exact source digest/revision, page or package-part selector, handler ID/version, relevant parser/configuration fingerprint, and applicable budget policy. Provider-derived results additionally bind exact provider/model/profile and consented source revision.
2. **Safe replacement and recovery:** never discard the last successful derived result merely because a new extraction attempt failed, was cancelled, or exceeded a budget. Commit validated replacements atomically at the source boundary; represent partial output explicitly and retain enough state to distinguish the latest attempt from the last complete result.
3. **Evidence and trust separation:** preserve source text/images and provenance independently from extracted candidates and model interpretations. Keep observations distinct from interpretations, uncertainty explicit, and imported/model/tool content inert. No extraction result automatically becomes canonical knowledge or authorization.
4. **Authorization-aware freshness:** revalidate source revision, deletion state, consent, provider/model declaration, and caller scope before dispatch and before accepting a result. Cache identity must include the inputs that affect correctness; stale or unauthorized hits must not be returned.
5. **Evaluation discipline:** keep parser regression tests, OCR recognition evaluation, mathematical transcription evaluation, chart/diagram fact evaluation, provider capability evidence, and physical-device acceptance as separate evidence. Synthetic fixtures validate mechanics only; specialist allowlists remain fail-closed until their own representative, independently reviewed corpus passes.
6. **Bounded, honest execution:** propagate cancellation through parsing and provider work; enforce independent input, expanded-content, output, page/image, time, and concurrency budgets; distinguish COMPLETE, PARTIAL, RESOURCE_LIMITED, FAILED, CANCELLED, and OUTCOME_UNKNOWN rather than collapsing them into success/failure.

These are cross-cutting quality rules for the existing PDF, image/OCR, DOCX, chart/diagram, vault-integrity, and retrieval implementations. They do not expand the active format list, authorize new providers, qualify any model, or change the agreed order of multimodal acceptance. The active PR #132 checklist is the implementation tracker; this section is the durable technical rationale and reference index.


## Additional repository research — six deep dives (2026-12-20)

This second research round examined six additional repositories at their implementation, documentation, and test boundaries. These findings extend the existing architectural reference; they do not create another roadmap, authorize wholesale adoption, or change the active PR #132 priorities. References are selected source paths, not claims that every file in each repository was audited.

### Matt Pocock — Skills: engineering workflows and module design

Reference: [mattpocock/skills](https://github.com/mattpocock/skills), including [TDD](https://github.com/mattpocock/skills/tree/main/skills/engineering/tdd), [diagnosing bugs](https://github.com/mattpocock/skills/tree/main/skills/engineering/diagnosing-bugs), [code review](https://github.com/mattpocock/skills/tree/main/skills/engineering/code-review), [codebase design](https://github.com/mattpocock/skills/tree/main/skills/engineering/codebase-design), and [implementation from a spec](https://github.com/mattpocock/skills/tree/main/skills/engineering/implement-spec).

Useful patterns:
- Treat specialist instructions as task-specific workflows with clear triggers, prerequisites, outputs, and shared domain vocabulary, rather than one giant prompt loaded for every task.
- Diagnose defects with a reproducible, red-capable feedback loop. Establish a minimal failing case before committing to a theory; use observable evidence to distinguish implementation failure from a false assumption or a faulty test.
- Test behavior through stable module interfaces. Prefer tests that survive internal refactors; avoid tests coupled to private implementation details or mocks of internal collaborators.
- Deepen modules by concentrating behavior behind a small, coherent interface. Classify dependencies before introducing ports and adapters. A proposed seam should have a real production and test adapter, not merely add indirection.
- Consider multiple interface designs before committing to a consequential abstraction, then compare depth, locality, and seam placement.

Irminsul application: apply reproducible regression-first diagnosis, public-contract testing, and dependency-aware boundaries to the existing Android/Rust/backend work. Use these ideas to improve the already-approved capability library's instruction packaging. Do not replace the owner's preference for large coherent implementation batches with one-ticket-at-a-time delivery or mandatory parallel subagents; preserve that delivery constraint while retaining testable boundaries inside each batch.

### Simon Willison — LLM: provider contracts, typed multimodal parts, and interaction logs

Reference: [simonw/llm](https://github.com/simonw/llm), especially [model abstractions](https://github.com/simonw/llm/blob/main/llm/models.py), [typed parts](https://github.com/simonw/llm/blob/main/llm/parts.py), [tool execution](https://github.com/simonw/llm/blob/main/llm/models.py), [plugin hooks](https://github.com/simonw/llm/blob/main/llm/hookspecs.py), and [conversation log storage](https://github.com/simonw/llm/blob/main/llm/logs.py).

Useful patterns:
- Model adapters declare concrete capabilities such as streaming, structured output, tool support, and accepted attachment types. Validate attachments before dispatch rather than inferring support from a provider brand or a generic vision flag.
- Represent text, reasoning, images, audio, tool calls, and tool results as typed message parts and typed stream events. Preserve provider-specific metadata needed to continue a conversation without flattening every response into plain text.
- Give tool calls stable call identities and match results to those identities. Keep pre-call and post-call hooks, bounded chain execution, pause/resume semantics, and explicit handling for missing tools.
- Preserve sync/async behavioral parity where both interfaces exist. Test the same contract across adapters rather than assuming two code paths behave identically.
- The log store uses content-addressed message chains, shares repeated fragments and attachments, commits a turn atomically, and can re-hash reconstructed messages to detect corrupted or missing referenced content.

Irminsul application: strengthen the existing provider-neutral contract with explicit per-model modality/attachment declarations, typed multimodal inputs and outputs, exact provider/model identity, and consistent failure/cancellation semantics. Keep every tool call behind Irminsul's current permission, approval, durable-run, and effect-reconciliation boundaries. LLM's generic tool executor and executable Python plugin ecosystem are not safe substitutes for those boundaries. Do not import its Python runtime or unencrypted SQLite log store into Android; reuse interface and integrity concepts only.

### Fabric — reusable prompt patterns and sequential workflows

Reference: [danielmiessler/Fabric](https://github.com/danielmiessler/fabric), especially [provider registry](https://github.com/danielmiessler/fabric/blob/main/internal/core/plugin_registry.go), [chat orchestration](https://github.com/danielmiessler/fabric/blob/main/internal/core/chatter.go), [workflow runner](https://github.com/danielmiessler/fabric/blob/main/internal/cli/workflow.go), [session storage](https://github.com/danielmiessler/fabric/blob/main/internal/plugins/db/fsdb/sessions.go), and [filesystem storage](https://github.com/danielmiessler/fabric/blob/main/internal/plugins/db/fsdb/storage.go).

Useful patterns:
- Separate provider-specific adapters from the common chat request/response contract.
- Package reusable task instructions as named system/user prompt assets, and compose them with explicit per-step variables and optional model/provider overrides.
- Validate a workflow definition before execution and identify each step in progress/error output.
- Keep stream content, usage, and provider errors as distinct event types.
- Validate storage names and paths, keep private session files private, and use atomic file replacement for filesystem-backed settings.

Important limitations:
- The inspected workflow runner is sequential; it passes each step's output into the next and does not itself provide a durable DAG, checkpoint/replay contract, or full recovery model.
- Its per-session mutex is process-local. The source explicitly acknowledges that separate Fabric processes can still lose updates to the same session.
- Its attachment helper can read complete files into memory. That is not an appropriate large-file strategy for Irminsul's SAF-backed vault.

Irminsul application: borrow task-specific instruction assets, provider adapters, typed stream states, and path/write safety concepts. Keep durable scheduling, checkpoints, idempotency, and recovery in the existing Irminsul orchestrator and encrypted persistence layer.

### LifeOS — memory mutation governance, indexed retrieval, and Replay

Reference: [danielmiessler/LifeOS](https://github.com/danielmiessler/LifeOS), including [MemoryTypes](https://github.com/danielmiessler/LifeOS/blob/main/LifeOS/install/LIFEOS/TOOLS/MemoryTypes.ts), [MutationTier](https://github.com/danielmiessler/LifeOS/blob/main/LifeOS/install/LIFEOS/TOOLS/MutationTier.ts), [MemoryWriter](https://github.com/danielmiessler/LifeOS/blob/main/LifeOS/install/LIFEOS/TOOLS/MemoryWriter.ts), [MemoryRetriever](https://github.com/danielmiessler/LifeOS/blob/main/LifeOS/install/LIFEOS/TOOLS/MemoryRetriever.ts), [Cortex](https://github.com/danielmiessler/LifeOS/blob/main/LifeOS/install/LIFEOS/TOOLS/Cortex.ts), and [Replay record engine](https://github.com/danielmiessler/LifeOS/blob/main/LifeOS/install/LIFEOS/REPLAY/lib/record.ts).

Useful patterns:
- A typed memory registry can declare storage destination, load timing, write mode, and provenance. Keep the data type separate from the permission tier governing mutations.
- A destination allowlist with explicit tiers can distinguish automatic writes, logged append-only writes, proposal-only writes, and forbidden destinations. Resolve canonical paths and symlinks before granting a path-based permission.
- A whole-state replacement can be deterministic and idempotent when it validates the complete replacement, writes to a temporary file, and atomically swaps it into place. Invalid or over-budget replacements should be rejected as a whole rather than partially applied.
- The MemoryRetriever demonstrates a local BM25-only path with a persisted metadata index and sharded term postings. It tracks writer generations and corpus fingerprints, coalesces rebuilds, publishes postings before metadata, and keeps the previous postings file available during replacement. It reads note bodies only for selected hits and can explicitly serve the last good index on a bounded stale path.
- Cortex is a separate bounded, read-only BM25 utility with temporal filtering and bounded graph expansion. It is not the same implementation as MemoryRetriever and neither is a complete vector-based Hybrid Graph RAG system.
- Replay demonstrates append-only records, hash-chain verification, externalized large payloads, consumer cursors, materialized views, and idempotent redaction. A redaction tombstone invalidates derived views so deleted content does not survive only in a projection or checkpoint.

Irminsul application: use typed record/write semantics and explicit mutation authority in the existing memory and durable-execution contracts. Apply generation/fingerprint freshness and safe last-good index publication to the existing retrieval workstream. Keep extraction candidates and proposals distinct from confirmed memory. Replay is a useful reference for recovery, integrity, and redaction invariants, not a mandate to introduce a second filesystem event store alongside encrypted Room. Preserve the existing per-data-family canonical authority and encryption model.

### gstack — agent workflow contracts, handoff continuity, and evidence discipline

Reference: [garrytan/gstack](https://github.com/garrytan/gstack), especially [engineering principles](https://github.com/garrytan/gstack/blob/main/ETHOS.md), [architecture](https://github.com/garrytan/gstack/blob/main/ARCHITECTURE.md), [skill routing/contracts](https://github.com/garrytan/gstack/blob/main/docs/skill-routing-and-contracts.md), [test portfolio](https://github.com/garrytan/gstack/blob/main/docs/TEST_PORTFOLIO.md), [context save](https://github.com/garrytan/gstack/blob/main/context-save/SKILL.md), [context restore](https://github.com/garrytan/gstack/blob/main/context-restore/SKILL.md), and [inventory](https://github.com/garrytan/gstack/blob/main/docs/inventory.md).

Useful patterns:
- Separate advisory instructions from machine-enforced completion contracts. A contract should define observable outputs and identify when it applies.
- Preserve a compact checkpoint of binding decisions, reversals, open promises, and workspace identity. Verify project identity and commit drift before resuming.
- Treat idempotency as a requirement for any action that may be retried after a timeout, process death, or resume.
- Keep one owner for each evidence claim. Deterministic fixtures, live model behavior, external integrations, and physical-device acceptance prove different things; do not reuse one capture as multiple independent trials.
- Do not self-certify. Re-run the claimed checks against the exact revision and distinguish mocks, emulators, live provider calls, and physical-device results.
- Diagnose whether a failed check came from the implementation, evaluator, assumption, or missing/truncated evidence before retrying or changing scope.
- Measure the context and attention cost of skills and instructions; remove additions that do not earn their cost.

Critical qualification: gstack's own inventory snapshot dated 2026-12-16 reports 1 part helping, 1 with no effect, 22 untested with a plan, 48 untested without a plan, and 4 safety parts. This is a repository-reported inventory, not an independent reproduction, but it is a useful warning against assuming that a large agent workflow collection is automatically effective.

Irminsul application: reinforce exact-head verification, regression evidence, concise handoffs, and separate acceptance evidence in the existing PR #132 process. Use declarative capability contracts and output checks only where they provide concrete value. Do not reproduce gstack's large hook/skill surface, token-heavy always-loaded prompts, or fail-open hook behavior as a security boundary; Irminsul authorization and sensitive mutations remain fail-closed.

### Datasette — resource permissions, request-scoped caching, and SQLite execution

Reference: [simonw/datasette](https://github.com/simonw/datasette), especially [permission evaluation](https://github.com/simonw/datasette/blob/main/datasette/permissions.py), [database execution and schema cache](https://github.com/simonw/datasette/blob/main/datasette/database.py), [plugin loading](https://github.com/simonw/datasette/blob/main/datasette/plugins.py), [default-deny tests](https://github.com/simonw/datasette/blob/main/tests/test_default_deny.py), and [permission decision tests](https://github.com/simonw/datasette/blob/main/tests/test_permission_decisions.py).

Useful patterns:
- Express authorization as an action against a typed resource, with explicit dependencies between actions. Batch related checks to avoid repeated database round trips.
- Scope cached permission decisions to the current request, actor, action, and resource. Skip-mode decisions are not cached. A permission decision can be marked used only when the caller actually relies on it, which makes authorization history more meaningful.
- Keep permission outcomes inspectable with the action, resource, actor, reason, and whether the grant was actually used.
- Invalidate schema caches when the underlying schema version changes, including changes made outside the current process. Coalesce identical in-flight schema lookups and avoid caching nonexistent resources.
- Bound database execution by time and result size, and separate concurrent read execution from serialized writes where the runtime requires it.

Important limitation: Datasette's plugin loader executes installed Python code in-process. Its plugin mechanism is extensibility, not a sandbox. Datasette is a server-side SQLite exploration application; its thread and connection model should not be copied wholesale into Android Room or the Rust service.

Irminsul application: use typed action/resource checks and source-scoped request/run cache rules in the existing capability, retrieval, and MCP boundaries. Use schema/generation invalidation and single-flight rebuild ideas in the existing Room/graph/retrieval work. Do not introduce executable third-party plugins or a parallel database service.

### Cross-repository reconciliation with existing Irminsul work

These findings reinforce existing implementation areas rather than create new workstreams:

1. **Provider and multimodal contracts:** Declare exact provider/model capabilities, accepted attachment types, task profiles, typed message/stream parts, and unsupported states. Keep the model declaration separate from prompt instructions. Preserve exact model identity and provenance. Irminsul's runtime remains authoritative for permission, consent, approval, cancellation, and effect execution.
2. **Capability library:** Keep task-specific instructions versioned and declarative, with activation conditions, dependencies, output expectations, tool allowlists, data scopes, and budgets. Instructions guide behavior; application/backend code enforces authority. Do not install arbitrary executable plugins as agent skills.
3. **Durable tool execution:** Carry stable run/step/call identities through the actual adapter. Preserve typed call/result identities, pause/resume state, checkpoints, and OUTCOME_UNKNOWN semantics. A missing tool, malformed result, or interrupted call must not be treated as successful or blindly replayed.
4. **Memory mutation governance:** Keep extraction candidates, proposals, and confirmed knowledge distinct. Use explicit mutation policies for each record family and destination. A derived result must never silently gain authority by being summarized, indexed, or passed through another agent.
5. **Retrieval/cache freshness:** Bind cache/index identity to corpus/source generation, source revision, index/handler version, embedding/provider identity where applicable, caller scope, and consent. Coalesce duplicate rebuilds, publish replacements only after validation, and retain the previous valid index when a rebuild fails.
6. **Evidence ownership:** Keep parser mechanics, labeled-corpus quality, exact-provider behavior, security/revocation, process-recovery, and physical-device acceptance as separate evidence classes. Preserve failed attempts and their causes. Do not count synthetic fixtures, mocks, or a single reused live capture as independent acceptance.
7. **Engineering feedback:** Reproduce defects before changing code, keep regression tests at stable behavior boundaries, verify exact-head results, and preserve concise decisions/reversals/open promises at handoff.

These principles apply within the existing PR #132 workstreams A (durable execution), B (Hybrid Graph RAG), D/F (capability security and agent definitions), and H (multimodal processing). They do not change the active multimodal order, add document formats, authorize new providers, or create a separate implementation plan. The existing PR checklist remains the sole implementation tracker.

## Specialist visual qualification authority

The backend owns specialist eligibility. The v4 evaluator and annotated-corpus builders in `backend/irminsul_backend/visual_evaluation.py` are the sole scoring authority. A trusted offline registration path rebuilds evaluation cases from adjudicated annotation records and exact model predictions; it never accepts a client-provided score or a client-created qualification object.

Passing evidence is stored in the backend SQLite database as AES-GCM ciphertext. Provider/model/profile/dataset identity, evaluator version, sample count, score gate, timestamps, and evidence digest are indexed for lookup and cross-checked against the decrypted payload. The authenticated capability endpoint is read-only. There is no device API for registering or promoting evidence.

Every specialist request is checked at three boundaries: enqueue, immediately before backend worker dispatch, and synchronous dispatch. A job that was queued while evidence was valid cannot dispatch after its evidence expires or is revoked. Specialist responses must attest the exact requested model ID.

Android capability resolution fetches the authenticated backend record and validates its identity, evaluator version, profile gate, category coverage, digests, and expiry. The encrypted Room repository is a local audit/cache copy only; it is not consulted as an authorization fallback. If the backend cannot return current evidence, specialist capability remains unavailable. Printed equations and handwritten mathematics are qualified independently. A handwritten-mathematics qualification does not set the generic handwriting capability and cannot enable handwritten-notes transcription.

The operator workflow is implemented by `backend/scripts/register_visual_model_qualification.py`. It reads a JSON annotation corpus (unique case IDs, relative image paths, image SHA-256, independent reviewer annotations, adjudication, and math content tags) plus an images root and a predictions map keyed by exact case ID. The CLI resolves every path inside that root, accepts only JPEG/PNG/WebP files within the size bound, and recomputes each image hash before scoring. It cannot prove source licensing, reviewer independence, dataset split isolation, or whether a file is synthetic; an operator must audit those provenance requirements before registration. The default is a non-mutating dry run. Persistence requires explicit `--register --database ...` plus `IRMINSUL_ENCRYPTION_KEY`; the CLI uses the additive qualification-schema bootstrap rather than application startup recovery, so it does not rewrite in-flight job states. A complete failed registered evaluation revokes older approval for the same exact model/profile; undersized or category-incomplete runs do not. There is no HTTP registration endpoint. The matching `backend/scripts/revoke_visual_model_qualification.py` command removes either one exact corpus release or every qualification for an exact provider/model/profile pair without invoking application startup recovery.

The current OpenRouter transport pins the exact provider-returned model ID as the model-version identity. This is an exact routing identifier, not a cryptographic immutable provider build revision; the system does not claim build-level pinning where the provider does not expose one.
