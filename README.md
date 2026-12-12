# Irminsul

**An Android-first personal AI system for memory, knowledge, projects, and intelligent workflows.**

Irminsul is being developed as a personal system that helps its owner capture information, build durable memory, connect knowledge, manage projects, and delegate work to AI agents and automations.

The project follows a **hybrid-first, gradual self-hosting** direction. Android is the primary interface. Cloud or self-hosted services can provide orchestration, integrations, scheduled work, and long-running tasks. Local capabilities should remain useful when the network or AI provider is unavailable.

## Product direction

The long-term system is organized around:

- **Assistant:** text and voice interaction, grounded answers, and tool use.
- **Memory:** durable personal facts, knowledge, decisions, and experiences with provenance and revision history.
- **Knowledge:** connected entities and relationships, with a distinction between verified facts and inferred links.
- **Projects:** goals, tasks, plans, documents, and progress.
- **Agents:** delegated research and work with scoped permissions and auditable activity.
- **Automations:** scheduled or condition-based workflows with clear controls and execution history.
- **Integrations:** model providers, files, repositories, and external services through replaceable adapters.

These are product goals. They are not claims that every capability is implemented.

## Vault-first knowledge direction

- Irminsul is intended to become a substantially improved replacement for Obsidian, not simply a chatbot with document import.
- A user-owned folder-based vault is a first-class knowledge source.
- Markdown and ordinary files remain portable and inspectable outside Irminsul; links, tags, aliases, frontmatter, attachments, and unknown metadata must be preserved.
- The app's encrypted structured records (memory, graph, projects, tasks, conversations) remain distinct data families that can link to vault files.
- Search indexes, extracted passages, graph projections, embeddings, summaries, and caches are derived data that can be rebuilt.

- The storage direction includes internal device storage, user-selected USB/portable SSD folders, cloud-backed Android document providers, and later NAS/self-hosted adapters.
- These are product targets, not claims of current integration.
- Primary vault, offline cache, synchronization, and backup are separate roles.
- Sync must preserve concurrent edits and deletions safely; it is not a substitute for versioned backup.
- See [docs/VAULT_STORAGE_ARCHITECTURE.md](docs/VAULT_STORAGE_ARCHITECTURE.md) for the detailed contract and staged delivery plan.

## Architecture principles

- Native Android application as the primary interface.
- Hybrid deployment first, with a gradual path to self-hosting.
- User-owned, exportable memory that is independent of any model provider.
- Replaceable AI providers and integration adapters.
- Provenance, timestamps, confidence, and revision history for durable records.
- Explicit distinction between verified facts, imported content, calculations, and AI inferences.
- Offline access to cached records and bounded offline capture where practical.
- Scoped permissions, audit logs, and explicit approval for consequential actions.
- Automatic backups with a tested restore process.
- No always-on server process on the Android phone.

## Current implementation

- The active main branch contains the new Irminsul shell and provider-neutral assistant foundation.
- The live SAF vault supports bounded Markdown browse/read/create/edit, read-only metadata parsing, bounded link resolution/backlinks, and attachment discovery.
- The bounded vault-aware lexical retrieval and consent-gated Assistant integration are merged in PRs #73 and #75. Assistant vault sharing has an independent per-turn consent control, bounded source reads, opaque source identifiers, and revision-aware provenance.
- The former account/progression implementation, bundled datasets, feature tests, and reference documents have been removed from the active source tree; its historical baseline is preserved on the archive branch.
- The durable-memory foundation includes typed records, provenance, revision history, AES-GCM-encrypted Room persistence with optimistic concurrency, capture/review UI, and bounded local search over the newest 100 records.
- Search decrypts records in memory and does not create a plaintext index.
- Portable backup and restore use a versioned authenticated archive, a user-controlled recovery key, Android document-provider file access, and atomic no-overwrite import.
- The assistant conversation surface routes text turns through replaceable provider adapters. Provider selection includes OpenAI, Gemini, DeepSeek, OpenRouter, Anthropic Claude, and a custom OpenAI-compatible endpoint. Authenticated model discovery is available where the provider exposes a catalogue; manual model IDs remain available as a fallback. Local-memory context is shared only when explicitly enabled for that turn.
- The same per-turn opt-in exposes bounded read-only `memory.search` over the 100 most recent encrypted local records; each call returns at most five matches, with no more than three calls per turn. The separate shared capability registry also provides approval-gated local operations for candidate memory capture, AI-inferred knowledge entities, project/task workflows, and Markdown note read/create/update.
- Matching content and provenance are shared with the selected provider only for that turn.
- Conversation titles and message bodies are encrypted with a dedicated Android Keystore AES-GCM key and saved in Room.
- A versioned database migration adds conversation tables without replacing existing memory records.
- Users can reopen or delete saved conversations; interrupted pending turns are recovered as failed rather than presented as completed.
- Conversation history is currently device-local and is not included in portable memory archives; tool activity summaries are encrypted and saved with each completed turn; raw tool arguments and returned record payloads are not copied into conversation history.
- Restored activity remains local and is never forwarded as assistant dialogue to an AI provider.
- The tool runtime supports risk-based, per-action approval bound to the exact call and arguments, with state and provider authorization rechecked after approval.
- Denial or dismissal fails closed.
- Shared local write tools require exact-call approval and revalidate authorization at execution. AI-created memory remains CANDIDATE with AI_INFERENCE provenance; proposed graph entities retain AI_INFERENCE provenance. The registry does not grant deletion, publishing, messaging, payment, or unrestricted external actions.
- The knowledge graph supports encrypted entity and relationship storage with a native browsing/search surface. The Home vault graph is a derived, deterministic 3D spatial view of uniquely resolved Markdown links; it is not canonical storage.
- The Home graph can restore an encrypted, disposable listing/relationship snapshot before refreshing the selected SAF provider. Separately, users can explicitly save selected Markdown notes as encrypted, read-only offline copies (2 MiB per note, 20 MiB per vault), bound to the selected tree and opaque document ID. These copies are not canonical edit sources or backups.
- Projects and tasks have encrypted local persistence and a native workspace for task creation, editing, due dates, priorities, subtasks, and progress.
- The Agents destination supports encrypted agent profiles and persisted run history.
- Users can define a role and operating instructions, then manually run a focused task through the shared provider-neutral conversation and tool-calling service.
- Each run separately opts in to local-memory and knowledge-graph retrieval. Assistant chat and internal Agents use the same capability registry and provider-neutral tool dispatcher. Local writes require exact-call confirmation; candidate and inferred records retain their provenance and review state.
- Interrupted runs are marked failed when the workspace reopens; agents do not become always-running Android services.
- A self-hostable FastAPI service provides interval schedules and event-trigger definitions, durable run queueing, worker leases, bounded retries, cancellation, and digest-bound approval hand-offs.
- Event ingestion is authenticated, idempotent, payload-bounded, and creates encrypted durable runs from exact trigger matches.
- Its separate worker executes one bounded, read-only OpenAI-compatible provider turn per run; it has no tools, app-memory context, or external integration access.
- The Android Agents workspace connects to the service with Android Keystore-encrypted device tokens, transient pairing secrets, HTTPS-only requests, and explicit provider-data consent for both schedules and event triggers.
- Users can manage remote event triggers and create separately scoped, one-time event-source credentials.
- Each source credential can submit only its explicitly allowed event types, is independently revocable, and is automatically revoked when its parent device is disconnected.
- External publishers must submit bounded events to the backend API; no vendor-specific integrations or automatic project/task event publishing are included.
- Multi-step autonomous execution and external integrations remain future work.

The current application ID and signing configuration are retained during the initial transition to avoid unnecessary installation and signing changes. Any later identity or data migration must have an explicit compatibility plan.

## Technology baseline

| Area | Current or candidate direction |
|---|---|
| Android | Kotlin, Jetpack Compose, MVVM, StateFlow |
| Native computation | Rust is a proposed Native Core for profiled, portable compute-heavy logic; no production Rust crate is adopted yet |
| Local persistence | Room-backed AES-GCM encrypted memory, knowledge, project/task, and agent/run records |
| Local search | Bounded decrypted scan of the newest 100 records; no plaintext index |
| Vault | Android SAF folder vault: bounded Markdown browse/read/create/edit, read-only metadata parsing, bounded links/backlinks, attachment discovery, consent-gated lexical retrieval, encrypted startup index cache, and explicitly saved encrypted offline note copies. Full-vault persistent indexing, semantic retrieval, conflict-aware sync, independent vault backup, and full Obsidian compatibility remain future work |
| External storage | User-selected SAF document trees can be used when the provider exposes them; USB, cloud-provider, and NAS behavior still requires device/provider-specific verification |
| Secure credentials | Android Keystore |
| Background Android work | WorkManager for bounded jobs and synchronization |
| Backend | Python 3.12, FastAPI, SQLite single-instance control plane; PostgreSQL remains a future multi-instance candidate |
| Server storage | PostgreSQL candidate; local SQLite for development or self-hosted deployment |
| AI | OpenRouter or another replaceable provider adapter initially; local models later |
| Integrations | MCP and explicit service adapters |
| Knowledge graph | Structured entity/relationship storage first; visualization approach to be evaluated |

Candidate technologies are not locked decisions. Validate current compatibility, security, licensing, maintenance, and operating cost before adoption. Rust adoption is gated on Kotlin-vs-Rust parity tests, end-to-end benchmarks, Android ABI packaging, and maintenance/security review; Kotlin remains the Android application baseline.

## Build and run

Requirements:
- Android Studio.
- JDK 17.
- Android SDK versions configured by the project.
- Android device or emulator running the configured minimum API level.

Build a Debug APK from the repository root:

~~~bash
./gradlew assembleDebug
~~~

APK output:

~~~text
app/build/outputs/apk/debug/app-debug.apk
~~~

## Project documentation

| Document | Purpose |
|---|---|
| [AGENTS.md](AGENTS.md) | Engineering discipline, security, testing, and workflow |
| [docs/SPECS.md](docs/SPECS.md) | Product vision, architecture, and decisions |
| [docs/ENGINEERING_REFERENCE_GUIDE.md](docs/ENGINEERING_REFERENCE_GUIDE.md) | Unified engineering principles, platform references, architecture, testing, and technology adoption standards |\n| [docs/PERFORMANCE_REFERENCE_GUIDE.md](docs/PERFORMANCE_REFERENCE_GUIDE.md) | Android profiling tools, benchmark methods, workload catalogue, and performance regression controls |\n| [docs/PERFORMANCE_ENGINEERING_ROADMAP.md](docs/PERFORMANCE_ENGINEERING_ROADMAP.md) | Staged performance audit, Kotlin-first optimization, and measured Rust evaluation |\n| [docs/AI_ENGINEERING_ROADMAP.md](docs/AI_ENGINEERING_ROADMAP.md) | AI evaluation, observability, orchestration, and staged engineering roadmap |
| [docs/VAULT_STORAGE_ARCHITECTURE.md](docs/VAULT_STORAGE_ARCHITECTURE.md) | Vault-first knowledge model, external storage roles, safety, and delivery sequence |
| [docs/PROGRESS_MILESTONES.md](docs/PROGRESS_MILESTONES.md) | Active milestones and verified outcomes |
| [RELEASE_PROCESS.md](RELEASE_PROCESS.md) | Android versioning, signing, and release procedure |
| [backend/README.md](backend/README.md) | Self-hosted automation service setup, security, and worker contract |
| [archive/genshin-legacy/README.md](archive/genshin-legacy/README.md) | Historical Irminsul Codex Genshin-era identity, features, and development record |

## Development discipline

Read AGENTS.md before changing the repository. Use root-cause analysis, focused changes, regression tests, CI-based verification, and concise evidence-based reports. Keep the progress record limited to meaningful outcomes.

## License

Irminsul remains licensed under GPL-3.0-or-later. See LICENSE.
