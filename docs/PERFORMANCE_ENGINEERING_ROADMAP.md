# Performance Engineering Roadmap

**Status:** Agreed future implementation direction; profiling and benchmark baselines are not yet claimed.
**Owner:** Irminsul engineering.
**Guiding rule:** Measure → identify bottleneck → optimize → benchmark → consider Rust only if justified.

## 1. Goal

Make Irminsul feel responsive during startup, vault access, graph interaction, search, navigation, and everyday workspace use as the amount of user data grows.

Performance is a product quality requirement. It must not be achieved by weakening privacy, data integrity, provenance, offline continuity, source consent, or recoverability.

This roadmap is linked to the [Performance Reference Guide](PERFORMANCE_REFERENCE_GUIDE.md) and [Engineering Reference Guide](ENGINEERING_REFERENCE_GUIDE.md).

## 2. Phase A — Establish the baseline and locate bottlenecks

**Priority:** First implementation phase.

### Scope

- Inspect the current startup path and identify synchronous or repeated work.
- Separate cold, warm, and hot startup.
- Measure time to initial display and define a reliable interactive-ready marker.
- Trace encrypted metadata-cache restore, database initialization, Keystore operations, and destination initialization.
- Measure SAF traversal, Markdown parsing, link resolution, graph creation, and cache writes independently.
- Measure Home graph first render, gestures, frame timing, and large-fixture behavior.
- Measure navigation, Room access/decryption, local retrieval, and Assistant request preparation.
- Separate local processing time from external provider and network latency.
- Inspect CPU, allocations, heap, garbage collection, main-thread scheduling, I/O waits, and Compose recomposition.

### Deliverables

- Reproducible synthetic benchmark fixtures for small, representative, and large workspaces.
- A baseline report with device/OS/build/toolchain details and P50/P90/P95/P99 where sample volume supports them.
- Perfetto traces and profiler evidence for the slowest journeys.
- A bottleneck map ranked by user impact, frequency, and implementation risk.
- Initial performance budgets only after stable baseline evidence exists.

### Exit criteria

- The largest user-visible delays have a measured cause or are explicitly classified as unresolved.
- Startup and vault/graph workflows can be benchmarked repeatedly.
- No performance figure is invented or inferred from emulator timing.

## 3. Phase B — Optimize the existing Kotlin implementation

**Priority:** Immediately after Phase A; do not wait for Rust.

### Candidate work, selected only when supported by evidence

- Remove duplicate startup work and defer nonessential initialization.
- Keep database, filesystem, provider, parsing, and graph work off the main thread.
- Avoid repeating SAF metadata queries and full-vault scans when reliable change metadata supports safe reuse.
- Make indexing and graph derivation incremental where correctness allows.
- Improve Room query shapes, batching, bounded decryption, and ranking.
- Reuse parsed/derived results with explicit version keys, invalidation, encryption, and size limits.
- Reduce Compose recomposition, unstable state propagation, expensive drawing, and unnecessary per-frame work.
- Review memory retention, allocation churn, background scheduling, and battery impact.
- Evaluate Baseline Profiles for common measured journeys.

### Exit criteria

- Every accepted optimization has before/after evidence on equivalent workloads.
- Canonical vault files and structured records remain unchanged unless the feature explicitly requires a safe migration.
- Stale caches are never presented as fresh canonical content.
- Offline behavior, source consent, cancellation, and provider-failure handling remain correct.

## 4. Phase C — Evaluate a selective Rust Native Core

Rust is a potential implementation tool for measured compute-heavy domain operations, not a wholesale application rewrite.

### Candidate workloads

- Markdown parsing, normalization, and link resolution.
- Deterministic graph traversal, ranking, and bounded retrieval primitives.
- Large-batch hashing, indexing transformations, or archive validation.

Select one workload only after profiling. Do not prototype every candidate at once.

### Prototype requirements

- Preserve a deterministic Kotlin implementation as the baseline.
- Build an equivalent isolated Rust implementation with parity tests.
- Evaluate UniFFI-generated Kotlin bindings and Android NDK packaging; compare alternatives only when evidence requires it.
- Measure CPU time, allocations/memory, serialization and FFI overhead, APK/native library size, startup/load cost, build time, and end-to-end user-journey impact.
- Verify supported Android ABIs, minimum API compatibility, cancellation, error and panic containment, and reproducible builds.
- Review maintenance, licensing, supply-chain exposure, native crash diagnostics, and CodeQL coverage.

### Non-negotiable boundaries

- Kotlin retains UI, Android lifecycle, SAF, Keystore, credentials, permissions, identity, persistence, and application orchestration.
- Rust receives bounded inputs only after Kotlin/domain authorization.
- Rust cannot independently read user files, credentials, or expand source consent.
- Do not pass Keystore key material to Rust.
- Keep canonical data and Markdown unchanged; Rust output is derived and rebuildable.

### Go/no-go rule

Adopt Rust only if the end-to-end benefit or concrete cross-platform reuse clearly outweighs native build, debugging, binary-size, interoperability, and maintenance costs. Otherwise keep the Kotlin implementation and record the no-go result. A Rust microbenchmark win alone is insufficient.

## 5. Phase D — Continuous performance quality

- Keep a small stable Macrobenchmark suite for startup and key user journeys.
- Add targeted benchmarks for critical data pipelines and graph rendering.
- Preserve benchmark outputs and traces as CI artifacts where practical.
- Establish regression thresholds from stable physical-device baselines.
- Track tail latency, memory, frame pacing, CPU, battery, and package size—not only average runtime.
- Re-run representative physical-device acceptance after major storage, graph, UI, or native-core changes.
- Keep synthetic fixtures deterministic and private user content out of CI.

## 6. Priority order

1. Baseline and bottleneck audit.
2. Kotlin-first fixes for measured causes.
3. Re-measure and establish regression controls.
4. Rust feasibility prototype for one justified workload.
5. Selective production adoption only after every gate passes.

## 7. Decision record

- Rust is part of the proposed long-term architecture direction, as documented in [Milestone 38](PROGRESS_MILESTONES.md).
- The current performance roadmap does not assert that Rust is required or that it will solve the current sluggishness.
- No numeric performance baseline or improvement is recorded until the relevant benchmark has actually been run.
- The roadmap is a future implementation commitment and planning reference; it does not imply that profiling, Macrobenchmark infrastructure, Baseline Profiles, JankStats, or Rust integration already exist.
