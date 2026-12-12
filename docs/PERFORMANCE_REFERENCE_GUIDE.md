# Performance Reference Guide

**Status:** Living performance engineering standard.
**Scope:** User-perceived responsiveness, Android profiling, reproducible benchmarks, and regression prevention.

## 1. Purpose

Irminsul must remain responsive as the vault, graph, memory, projects, and AI workflows grow. Performance work is evidence-led:

**Measure → identify the bottleneck → optimize → benchmark again → consider Rust only if justified.**

Do not assume that Rust, caching, coroutines, or a new library will make the app faster. First identify whether the delay is caused by CPU work, storage/provider I/O, main-thread blocking, Compose recomposition, memory pressure, network latency, or another boundary.

This guide supplements [AGENTS.md](../AGENTS.md) and the [Engineering Reference Guide](ENGINEERING_REFERENCE_GUIDE.md).

## 2. Performance principles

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

## 3. Official measurement and profiling references

### Android measurement

- [Overview of measuring app performance](https://developer.android.com/topic/performance/measuring-performance) — startup, jank, transitions, power, and measurement strategy.
- [Jetpack Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview) — end-to-end startup and user journey measurements, including Compose UI.
- [Jetpack Microbenchmark](https://developer.android.com/topic/performance/benchmarking/microbenchmark-overview) — isolated code-level measurements after a hot path is identified.
- [Benchmark in CI](https://developer.android.com/topic/performance/benchmarking/benchmarking-in-ci) — repeatable benchmark execution and result collection.
- [Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/overview) — profile-guided compilation for common startup and interaction paths after they are measured.
- [Perfetto](https://perfetto.dev/docs/) — system-wide traces for CPU scheduling, threads, I/O, and cross-process activity.
- [Android Studio profiling](https://developer.android.com/studio/profile) — CPU, memory, allocation, and system trace inspection.
- [Android performance samples](https://github.com/android/performance-samples) — Macrobenchmark, Microbenchmark, JankStats, and Compose recomposition tracing examples.
- [Android app quality and performance score](https://developer.android.com/topic/performance/app-score) — broader performance practice, field monitoring, automated benchmarks, and system traces.

### What each tool is for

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

## 4. Irminsul benchmark workload catalogue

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

### Required data sizes

Choose fixture sizes after inspecting current product limits and realistic use. At minimum, cover:

- Empty and small workspaces.
- A representative everyday workspace.
- A large stress fixture that exceeds expected normal use.

Record exact fixture generator/version, counts, graph density, Markdown size distribution, and attachment metadata. Keep data deterministic across runs.

## 5. Benchmark method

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

## 6. First performance investigation priorities

The first audit should focus on the user's reported sluggishness and the known architecture:

1. **Startup critical path:** app process initialization, dependency construction, database open, Keystore access, encrypted cache restore, and initial screen readiness.
2. **Vault pipeline:** SAF provider queries, directory traversal, Markdown reads, parsing, link resolution, graph construction, and cache writes.
3. **Graph experience:** first render, large graph behavior, touch responsiveness, animation/frame pacing, and repeated recomputation.
4. **Compose/UI:** expensive composition, unstable parameters, broad state collection, main-thread work, large lists, and navigation transitions.
5. **Persistence and retrieval:** Room query plans, decrypt loops, bounded scans, sorting/ranking, and repeated repository calls.
6. **Assistant and integrations:** local preparation time versus provider/network latency; timeouts and response streaming must remain visible as separate stages.
7. **Memory and battery:** allocation churn, retained graph objects, repeated parsing, background work, and continuous animation.

The audit must produce an evidence-based bottleneck map. Do not infer a cause from the visible delay alone.

## 7. Optimization order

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

## 8. Rust performance gate

Rust is not a general-purpose speed switch. It cannot automatically fix slow SAF providers, network latency, main-thread blocking, excessive UI recomposition, repeated database queries, or poor cache invalidation.

A Rust prototype is justified only when:

- Profiling identifies a stable CPU-bound hot path.
- The workload can be isolated behind a typed, coarse-grained interface.
- Kotlin and Rust implementations can be compared with identical deterministic inputs.
- End-to-end gains remain after serialization, JNI/UniFFI, copying, scheduling, and packaging overhead.
- Memory use, startup, APK/native-library size, build time, crash diagnostics, maintenance, licensing, and supply-chain costs are acceptable.
- The Kotlin fallback and all existing data/security boundaries remain intact.

Follow the separate [Rust Native Core feasibility milestone](PROGRESS_MILESTONES.md) and [Engineering Reference Guide](ENGINEERING_REFERENCE_GUIDE.md). Never move canonical storage, Android Keystore ownership, user authorization, or provider orchestration into the first Rust experiment.

## 9. Performance regression controls

- Keep a small, stable Macrobenchmark suite for cold/warm startup and the highest-value user journeys.
- Add workload-specific benchmarks when a known hotspot is changed.
- Store machine-readable benchmark results and traces as CI artifacts when practical.
- Compare only equivalent environments. Use physical-device benchmark infrastructure for release-quality performance claims.
- Treat statistically meaningful regressions as review blockers; investigate noisy or infrastructure-specific changes rather than blindly failing builds.
- Add Baseline Profiles only after representative journeys and measured gains are established.
- Review APK size, native library size, memory, CPU, and battery alongside latency.
- Keep benchmark fixtures synthetic and free of private user content.

## 10. Performance review checklist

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
