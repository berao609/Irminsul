# Irminsul — Product Specification

**Document role:** Product vision, requirements, principles, and product decisions.  
**Product:** Irminsul, an Android-first personal AI system.  
**Deployment direction:** Hybrid first, gradual self-hosting.  
**Decision status:** The direction below records accepted goals and proposed implementation choices. A proposal is not an implementation or a technology lock.

## 1. Purpose and authority

Irminsul helps its owner capture, organize, retrieve, understand, and act on personal information and work. It is more than a chatbot or a passive note graph. It should become a dependable personal system with durable memory, connected knowledge, project management, integrations, agents, and automations.

Authority:
- AGENTS.md defines engineering, security, testing, Git, and workflow rules.
- docs/SPECS.md defines product direction and architecture.
- docs/PROGRESS_MILESTONES.md records active work and verified outcomes.
- README.md describes the public project and its current limitations.

Use these status labels:
- **Agreed:** explicitly selected direction.
- **Proposed:** recommended design that still requires validation against source and constraints.
- **Open:** decision intentionally deferred.
- **Implemented:** source exists; this does not imply verification.
- **Verified:** applicable tests, CI, or device evidence passed and is recorded.

## 2. Product vision

Irminsul should provide one coherent personal AI experience across:

1. **Assistant:** natural-language and voice interaction, grounded retrieval, planning, and tool use.
2. **Memory:** durable personal context, facts, preferences, knowledge, decisions, and experiences.
3. **Knowledge:** entities and relationships that connect information across time and projects.
4. **Projects:** goals, tasks, plans, documents, milestones, and progress.
5. **Agents:** specialized capabilities that research, analyze, plan, and execute scoped work.
6. **Automations:** scheduled and condition-based workflows with logs, controls, retries, and recovery.
7. **Integrations:** user-authorized access to files, repositories, services, and external tools.

The system should remember useful context, retrieve it with evidence, help the user make decisions, and carry out authorized work. It must not pretend to know information that it cannot retrieve or verify.

## 3. Agreed product principles

### 3.1 Android-first

The Android application is the primary user interface. It should provide assistant interaction, memory capture and review, knowledge browsing, project management, and agent/automation controls.

Do not make the phone an always-on server. Android background execution is for bounded tasks, synchronization, and notifications—not continuous autonomous operation.

### 3.2 Hybrid first, gradual self-hosting

Start with a hybrid deployment that uses a reliable hosted component for orchestration, integrations, scheduled tasks, and long-running work. Keep the architecture portable so services can move to a user-controlled server later.

Do not bind canonical memory or business logic to a single cloud provider. Local and self-hosted operation should become progressively more capable without requiring a full rewrite.

### 3.3 User-owned memory

The user owns the canonical memory and knowledge records. Keep them exportable and independent of model-provider storage.

Memory must retain provenance and temporal context. Do not silently replace historical facts or decisions. Preserve revisions and conflicts.

### 3.4 Evidence and epistemic separation

Every important record should distinguish:
- User-provided information.
- Imported or connected-source information.
- External reference information.
- Deterministic application results.
- AI-generated interpretation or inference.

AI-generated content is not verified merely because it is confidently stated. Preserve source, timestamp, confidence/verification state, and uncertainty.

### 3.5 Permissions and accountability

Agents can read authorized sources and perform bounded work within configured scopes. Writes must be auditable. Consequential actions—such as sending, publishing, deleting, spending, or changing access—require explicit approval unless the user has created a narrow, auditable standing authorization.

### 3.6 Offline continuity

The selected external vault is canonical. Derived metadata and semantic indexes are encrypted and rebuildable; full content copies remain explicit, per-item, read-only opt-ins. Cache cleanup must never delete or rewrite canonical source files. The Android Vault screen exposes per-vault derived-metadata/offline-copy usage and separate clear actions. The offline-copy budget is configurable per vault (1–64 MiB, 20 MiB default) with least-recently-used eviction scoped to that vault. Offline notes use independently authenticated encrypted chunks and an encrypted manifest committed only after the complete new generation is written; legacy whole-note entries remain readable. Derived metadata has a separate configurable per-vault budget (1–64 MiB, 16 MiB default), and the Vault screen reports the last successful snapshot time. Oversized snapshots are skipped rather than restricting canonical source reads. Semantic-index usage and confirmed clearing of encrypted derived generations are exposed in embedding settings; consent revocation and provider/model changes continue to clear the index.

The Android app should support cached memory search, viewing cached projects, creating notes/tasks offline, and queuing permitted changes where practical. Resolve synchronization conflicts explicitly; never silently overwrite newer user edits.

### 3.7 Replaceable intelligence

AI providers, models, embeddings, databases, and hosting environments are replaceable infrastructure. Keep provider-specific protocols behind adapters. Core data and workflows must not depend on one model.

### 3.8 Shared model gateway and specialist routing

OpenRouter is the preferred shared gateway for hosted model inference. One user-configured OpenRouter connection may serve multiple approved model families and specialist roles through the same API credential. Irminsul selects an exact model per task using a capability registry; the gateway does not make every model interchangeable. Direct provider connections remain an optional extension where a provider-specific feature, contractual requirement, privacy policy, or reliability need justifies them.

Model routing must be capability- and policy-driven. Verify exact model ID, input/output modalities, tool/structured-output support, context and payload limits, and evidence freshness. Keep specialist roles separate from model identity so a user can replace the model without rewriting workflows. Parallel or sequential model collaboration is bounded and task-justified, not the default for every request. Provider/model substitutions are never silent after consent; any change in destination requires renewed authorization.


## 4. System architecture

The architecture is organized into seven logical layers. These are responsibility boundaries, not a requirement for seven deployable services.

1. **Android application:** native UI, local cache, capture, search, and user controls.
2. **Orchestration:** model routing, task planning, tool selection, delegation, and response synthesis.
3. **Memory engine:** capture, extraction, validation, deduplication, revisioning, retrieval, and retention.
4. **Knowledge layer:** entities, relationships, provenance, temporal validity, and graph queries.
5. **Agents and automations:** scoped task execution, schedules, triggers, retries, and activity history.
6. **Integration layer:** MCP, repositories, files, connected apps, and external service adapters.
7. **Infrastructure:** identity, encrypted storage, backups, observability, deployment, and recovery.

Keep a clean API boundary between Android and backend services. Cloud-hosted and self-hosted deployments should implement the same contracts where practical.

## 4.1 AI engineering quality strategy

Irminsul treats evaluation, observability, and controlled orchestration as core AI engineering requirements. The staged strategy is defined in [docs/ENGINEERING_ARCHITECTURE.md](ENGINEERING_ARCHITECTURE.md).

The roadmap supplements this specification. It does not claim that proposed evaluation, trace, model-routing, or post-quantum capabilities are implemented. Apply the existing consent, provenance, provider-neutrality, and security requirements to every AI feature.

## 4.2 Engineering architecture

Use [ENGINEERING_ARCHITECTURE.md](ENGINEERING_ARCHITECTURE.md) as the single technical authority. It contains system structure, storage, AI engineering, retrieval, performance, security, Rust, testing, and optimization references. AGENTS.md remains the mandatory governance authority.

### 4.3 Rust backend processing

**Agreed direction:** Rust becomes the target implementation language for backend processing. The current Python automation service remains the active compatibility baseline during a staged migration; it is not removed until Rust passes API, data, security, recovery, deployment, and rollback acceptance.

The backend will use a modular Rust workspace for provider-neutral execution, durable orchestration, API handling, persistence adapters, and workers. The preferred initial stack is Tokio for async execution, Axum for HTTP, and SQLx with SQLite for the existing single-instance storage model. Dependency versions and alternatives remain subject to the engineering architecture's maintenance, licensing, security, and compatibility review.

Kotlin and Jetpack Compose remain the Android application and platform boundary. Kotlin continues to own Android lifecycle, local Room persistence, Android Keystore, SAF access, platform permissions, and user-facing consent. Android continues to communicate with the backend through versioned HTTPS APIs. A Rust library inside the Android APK is a separate future decision, not a requirement of the backend migration.

The Rust backend must preserve existing device pairing, token hashing, encrypted payload envelopes, associated-data semantics, schedule and event-trigger contracts, queue and lease behavior, cancellation, and API compatibility. Python and Rust must not concurrently write to the same production SQLite database during parity testing. Python remains available for rollback until the Rust service completes the agreed acceptance period.

See [Engineering Architecture — Rust backend processing architecture](ENGINEERING_ARCHITECTURE.md#rust-backend-processing-architecture) and Milestone 43 for implementation and acceptance requirements.

## 5. Android application

### 5.1 Technology baseline

**Current implementation:**
- Kotlin, Jetpack Compose, MVVM, StateFlow, Android Keystore-backed provider credentials, and an encrypted Room-backed memory store.
- The former product database and schema were removed.
- The new Room database stores AES-GCM ciphertext for typed memory records and their revision/provenance history.
- Capture/review UI and bounded decrypted local search are implemented.
- Portable export/restore use a versioned authenticated archive, PBKDF2-HMAC-SHA256 key derivation, AES-256-GCM encryption, a user-controlled recovery key, Android document-provider file access, and transactional no-overwrite import.
- Provider-neutral OpenAI-compatible and Anthropic transports, consent/credential checks, context compilation, and the initial text conversation screen are implemented.
- The text conversation screen uses provider-neutral transports and optional per-turn local-memory context.
- That opt-in also exposes a bounded read-only `memory.search` tool over the 100 most recent encrypted local records; each call returns at most five matches, and no more than three calls are permitted in one turn.
- Matching content and provenance are shared with the selected provider only for that turn.
- The provider-neutral tool dispatcher is shared by Assistant chat and internal agent runs through one application-owned conversation service.
- The shared capability catalog includes confirmed local operations for candidate memory capture, AI-inferred knowledge entity proposals, project/task workflows, and Markdown note read/create/update in the selected writable vault.
- Repository-backed tools use coroutine execution; mutations require approval bound to the exact tool call and arguments. Task status updates require a last-seen update timestamp to avoid overwriting a newer task revision.
- AI-created memory and knowledge entities retain `AI_INFERENCE` provenance. Captured memories remain `CANDIDATE` until the user reviews them. These tools do not silently convert model output into confirmed facts.
- Capability availability follows dependency wiring: a tool is not advertised when its required local repository is unavailable. Vault note creation and update recheck the current provider's availability, write access, and source revision immediately before writing.
- Conversation titles and message bodies are encrypted with a dedicated Android Keystore AES-GCM key and persisted in Room.
- Database version 2 adds conversation and message tables through a non-destructive migration that preserves the existing memory tables.
- Conversation deletion cascades only to its messages.
- Pending user turns are marked failed when a saved conversation is reopened after interruption.
- Conversation history is device-local and is not yet included in the portable memory archive; tool activity summaries are encrypted and retained in saved history; raw tool arguments and returned record payloads are not copied into conversation history.
- Restored activity is local-only and is excluded from subsequent provider context.
- The tool dispatcher supports risk-based confirmation for consequential, persistent, and destructive actions.
- The assistant can pause for an explicit per-action approval, display the handler-provided summary, bind approval to the exact call and arguments, and revalidate current state plus provider authorization after the approval wait.
- Dismissal or denial does not execute the action.
- The shared capability registry exposes approval-gated local operations for candidate memory capture, proposed AI-inferred graph entities, project/task workflows, and Markdown note read/create/update. Each mutation is confirmed against the exact call and arguments; AI-derived records retain candidate/inference provenance. Destructive and external consequential actions are not registered.
- The Agents destination now supports encrypted local agent profiles and persisted run history.
- A user can define an agent role and instructions, launch a single-turn task through the configured provider, and review completed or failed output.
- Agent runs can separately opt in to local-memory and knowledge-graph retrieval and use the same approval-gated capability registry as Assistant chat; interrupted runs are marked failed on the next workspace load.
- This is a manually invoked agent foundation with shared, approval-gated local capabilities—not unrestricted autonomous delegation or Android background execution. Scheduled work remains in the separate backend control plane.
- Physical-device verification remains outstanding.

**Proposed supporting components:**
- SQLite FTS5 for local full-text search.
- WorkManager for bounded synchronization and background work.
- Android speech APIs for initial speech input/output.
- Further graph-renderer changes should follow physical-device validation of the current anchored-core, camera-orbit, cumulative-pinch-zoom, node-only interaction model.

#### Proposed Native Core direction (Rust)

Rust remains an optional, proposed computation core. It is not a production dependency or a rewrite mandate. See [ENGINEERING_ARCHITECTURE.md](ENGINEERING_ARCHITECTURE.md) for the full architecture, boundaries, feasibility gates, and performance decision rules.

Do not add a dependency or replace an existing component without a measured benefit and compatibility review.


### 5.2 Main destinations

Proposed primary destinations:
The primary navigation has five destinations:
- **Home:** a graph-first vault dashboard. Show the user-owned Markdown knowledge graph immediately after launch. Keep vault browsing, search, and note creation one action away. Provide secondary access to the other destinations and Settings through a compact menu.
- **Assistant:** the central text/voice interaction surface, grounded answers, and scoped tool execution.
- **Library:** secondary sections for **Memory** (personal records, source evidence, revisions, and review controls), **Knowledge** (connected entities and relationships), **Documents**, and the full vault browser.
- **Projects:** goals, tasks, plans, documents, and progress.
- **Agents:** delegated work, schedules, permissions, and execution history.

Settings remains a secondary destination for providers, integrations, privacy, backups, and system configuration. Do not add it to primary navigation. Preserve screen state when switching destinations. Do not add a persistent top app bar or redundant navigation controls.

### 5.3 UI design references and quality

- All substantial UI work follows [docs/UI_UX_REFERENCE_GUIDE.md](UI_UX_REFERENCE_GUIDE.md).
- Use official Material Design 3, Android, and Jetpack Compose guidance as the platform authority;
- use Google's Now in Android and official Compose samples for source-level implementation patterns;
- and consult UI/UX Pro Max for design-system, visual, UX, accessibility, and Compose-specific recommendations.
- Compare relevant references before redesigning a screen, adapt rather than copy, and verify the rendered result in addition to automated tests.
- Keep Irminsul's explicit constraints: native Compose, focused layouts, no unnecessary persistent chrome, and no oversized or redundant navigation bars.

The first baseline review and applied changes are recorded in [docs/UI_UX_REFERENCE_GUIDE.md](UI_UX_REFERENCE_GUIDE.md). The audit records findings, implementation scope, contrast checks, and remaining device-level acceptance.

### 5.4 Vault-first knowledge and external storage

**Current implementation on main:**
- Select a live vault folder through Android Storage Access Framework (SAF).
- Enumerate Markdown files with bounded traversal. Read, create, and edit bounded UTF-8 notes.
- Protect existing-note saves with SHA-256 revision checks and post-write verification.
- Parse common Markdown metadata without rewriting source files.
- Resolve links, report ambiguous or missing targets, and calculate bounded backlinks.
- Build a bounded, derived 3D spatial graph from uniquely resolved Markdown links. Show it inside the restored Home dashboard, not as a full-screen replacement for the app shell. Anchor the central sphere at world-space origin; support camera orbit, cumulative pinch zoom, and node-only selection. The graph remains a derived view and never changes vault files.
- Discover a bounded inventory of allowlisted attachments. Eligible files can open in an external viewer with a read grant.
- Search vault paths, filenames, titles, aliases, tags, headings, and Markdown content through bounded on-demand lexical retrieval.
- Rank metadata matches above body-only matches and retain snippets, source paths, and source revisions.
- Allow the Assistant to retrieve matching vault notes only when the independent vault-sharing control is enabled for the current turn. This does not enable imported-document or other source sharing.
- Do not create a persistent plaintext index, embedding store, or remote search request.

**Current limitations:**
- This is not full Obsidian compatibility, a persistent full-vault index, semantic retrieval, or full Hybrid Graph RAG.
- A bounded, local-only extraction pipeline supports Markdown/plain text, retained structured source formats, DOCX, PDF text, and raster/scanned-PDF OCR. Dedicated CSV/TSV, XLSX, JSON/JSONL, HTML, and CSS document-analysis/extraction handlers have been removed. Conflict-aware multi-device sync, independent backup, and dedicated cloud/NAS adapters are also not implemented.
- USB and cloud-backed provider behavior still requires physical-device testing.

**Agreed product direction:**
- Irminsul is intended to become a substantially improved replacement for Obsidian.
- A user-owned, folder-based vault is a first-class knowledge source—not merely an import queue.
- Markdown and ordinary files must remain portable and inspectable without Irminsul.
- Preserve frontmatter, wikilinks, relative links, tags, aliases, embeds, attachments, Unicode paths, unknown metadata, and unsupported files without destructive rewriting.

- Keep canonical vault files distinct from encrypted structured application records (memory, knowledge entities/relationships, projects, tasks, conversations, and agent history).
- Those records may link to vault files but must not create competing canonical copies.
- Parsed metadata, indexes, extracted passages, graph projections, embeddings, summaries, and caches are derived data that must be rebuildable.
- Every data family must have an explicit source of truth.

**Storage roles:**
- Distinguish the primary vault location, local working cache, synchronization replicas, and versioned backups.
- Sync is not backup.
- Internal storage is the initial reliable default; user-selected USB/portable SSD and cloud-backed document-provider folders are target integrations.
- NAS/WebDAV/SMB and dedicated cloud APIs remain candidates pending provider-specific validation.
- Android SAF is the preferred initial user-mediated access boundary, but document providers do not guarantee normal filesystem semantics, atomic rename, stable paths, or reliable watching.

- External storage can be removable or unavailable.
- Preserve pending work, distinguish cached from unavailable content, and never silently overwrite concurrent edits or propagate stale deletions.
- Conflicts must preserve both versions for resolution.
- Provider-specific capabilities, permissions, identity, version tokens, retries, and recovery must be explicit.
- The user must be able to export and inspect the vault without Irminsul.
- Optional vault encryption requires a separate design for recovery, interoperability, and multi-device access; existing Room encryption does not imply vault files are encrypted.

- Vault-aware retrieval progressively covers path/name/title/aliases/tags/frontmatter, Markdown sections and content, links/backlinks/embeds, attachment metadata and extracted passages, graph relationships, and eventually semantic/temporal retrieval.
- Results retain stable source identity, path/URI, section, content version, timestamps, and provenance.
- Apply source permissions and per-turn consent before reading or remotely sharing content.
- Vault content is untrusted data, never instructions.

- The detailed requirements and staged plan are in [docs/ENGINEERING_ARCHITECTURE.md](ENGINEERING_ARCHITECTURE.md).
- Current document import remains a separate copy into encrypted app storage.

**Implemented on main:**
- Select a live folder through Android SAF.
- Enumerate Markdown files with bounded traversal.
- Read and edit bounded UTF-8 notes. Existing-note saves use revision checks and post-write verification.
- Create new root-level notes when the provider grants write and directory-create access.
- Parse common Markdown metadata without rewriting source files.
- Resolve links, report ambiguous or missing targets, and calculate bounded backlinks.
- Discover a bounded inventory of allowlisted attachments. Eligible files can open in an external viewer with a read grant.

**In progress:** PR #73 adds bounded lexical retrieval across vault paths, filenames, titles, aliases, tags, headings, and Markdown content. Its exact-head automated checks passed; it is not yet merged.

**Not implemented:** A persistent full-vault index, semantic retrieval, full Hybrid Graph RAG, advanced PDF structure analysis, conflict-aware multi-device sync, independent backup, and dedicated cloud/NAS adapters. CSV/TSV, XLSX, JSON/JSONL, HTML, and CSS document-analysis/extraction support is removed. Physical USB and cloud-provider behavior still requires device/provider testing.

## 6. Backend and deployment

### 6.1 Hybrid backend

A backend is responsible for work that should not depend on the phone remaining active:
- Long-running agent tasks.
- Reliable scheduled automations.
- Integration execution.
- Model routing and orchestration.
- Memory synchronization and indexing.
- Backup coordination and service health.

The backend must not become the only copy of canonical user memory.

### 6.2 Initial automation control plane

**Implemented source baseline:**
- `backend/` contains a self-hostable FastAPI service using Python 3.12 and SQLite for a single-instance deployment.
- The service owns interval schedule definitions, durable run queueing, worker leases, retry state, run cancellation, and approval hand-offs.
- Schedules have a minimum 15-minute interval.
- The scheduler enqueues at most one catch-up run per due schedule, rather than replaying a burst of missed intervals.

- Device enrollment requires a deployment pairing secret.
- Each enrolled device receives a random bearer token once; the service stores only its SHA-256 hash and supports device-token revocation.
- Workers authenticate separately.
- Worker claims receive a short-lived lease; heartbeats extend it, expired leases enter bounded exponential retry, and each run has a maximum of three attempts.
- Run history distinguishes pending, running, retry-wait, awaiting-approval, succeeded, failed, and cancelled states.

- Sensitive prompts, results, errors, and approval summaries are encrypted with AES-256-GCM.
- The service requires a separately managed 32-byte encryption key, binds ciphertext to its record and payload purpose, and stores device and worker lease tokens only as hashes.
- Approval decisions are bound to the SHA-256 digest of the exact action payload supplied by the worker.
- Deployments must protect the API with TLS before exposing it beyond loopback, and must back up the encryption key separately from the database.

- The included worker executes one bounded, read-only OpenAI-compatible chat-completion turn for each claimed run.
- Each automation prompt is the complete instruction; the current service treats agent IDs as opaque labels and does not resolve them to Android agent profiles.
- Its provider endpoint, model, and API key are configured on the worker host; provider credentials are not stored in the service database or sent to Android.
- The worker sends no tools and has no app-memory or integration access.
- Approved-action queue entries are withheld from this read-only worker.
- A future tool-capable worker must explicitly opt in and report the exact approved action digest when it completes.

**Explicit limitations:**
- This is a durable scheduling service with a bounded single-turn read-only provider worker, not a multi-step autonomous agent runtime.
- It cannot execute tools, arbitrary code, or external integrations.
- The Android pairing and automation UI, event-based triggers, additional provider adapters, PostgreSQL/multi-instance operation, and deployment hosting choice are not implemented.
- SQLite is supported only as a single-instance service.

### 6.3 Candidate technology

Proposed future stack:
- Python and FastAPI for service APIs and orchestration (FastAPI is used by the initial service).
- PostgreSQL for hosted or multi-instance structured storage.
- SQLite for local development or lightweight single-instance self-hosted deployments (used by the initial service).
- Object storage for encrypted backup artifacts where required.
- Provider adapters for hosted LLMs, with local-model adapters added later.

Validate deployment simplicity, cost, security, backup/restore, portability, and maintenance before adopting additional infrastructure.

### 6.4 Self-hosting transition

The system should move toward self-hosting in stages:
1. Keep data formats, APIs, and provider adapters portable.
2. Make memory export and restore reliable.
3. Support a user-controlled backend deployment.
4. Add local model routing and local inference where hardware permits.
5. Allow hosted fallback for tasks that exceed local capability.
6. Make the hosted service optional when the self-hosted system reaches feature parity.

Do not require the Android phone to host the backend.

## 7. Memory engine

### 7.1 Memory categories

Initial logical categories:
- **Profile:** stable user context and preferences.
- **Knowledge:** facts, references, concepts, and learned information.
- **Projects:** goals, plans, tasks, and project state.
- **Decisions:** choices, rationale, alternatives, and superseding decisions.
- **Experiences:** events and user-reported outcomes.

Categories may evolve. Avoid hard-coding the system around a fixed taxonomy before real use validates it.

### 7.2 Memory record

A durable record should support:
- Stable ID and schema version.
- Content and typed attributes.
- Category and related entities.
- Source/provenance and capture timestamp.
- Effective time where relevant.
- Confidence or verification state.
- Current status and supersession link.
- Revision history.
- Privacy/retention classification.
- Optional user visibility and review state.

**Initial persistence contract:**
- A record starts with revision 1.
- Updates append a new revision and retain earlier content and provenance.
- Creation rejects duplicate IDs.
- Revision updates use an expected-revision check inside a Room transaction so stale writes cannot silently replace newer content.
- The local Room store provides bounded recent retrieval and local search over at most the newest 100 records.
- Search decrypts records in memory on an I/O dispatcher, matches all normalized query terms case-insensitively, and does not persist a plaintext index.
- Empty queries return no results.
- Memory content and provenance are encrypted with AES-256-GCM using an app-scoped Android Keystore key.
- Room stores only opaque record IDs, update timestamps, revision indexes, and authenticated ciphertext.
- The encryption key is not exportable from Android Keystore.
- Android backup remains disabled.
- Portable export/restore use a separate versioned authenticated format and a user-controlled recovery key; imports validate the full archive before an atomic no-overwrite transaction.
- Full-text search must not introduce a plaintext content index.
- Assistant memory retrieval is opt-in per turn, bounded to five matching records from the local search window, and carries provenance and temporal metadata.
- No memory content is sent when the user leaves this option disabled.

### 7.3 Capture and curation pipeline

Proposed pipeline:

capture → extract → classify → validate source/time → deduplicate → resolve conflicts → store canonical record → index → retrieve

Do not silently promote extracted candidates to verified facts. Keep candidate, accepted, disputed, superseded, and archived states distinct.

### 7.4 Retrieval — Hybrid Graph RAG

**Product direction (proposed):**
- Irminsul should evolve toward **Hybrid Graph Retrieval-Augmented Generation (Hybrid Graph RAG)**.
- Retrieval is a core system capability shared by the Assistant, agents, project workflows, and automations—not a separate document-chat feature.
- The goal is to assemble the smallest sufficient, permission-valid, time-relevant evidence set before a model reasons or acts.

RAG means that model responses are augmented with retrieved source material at request time. Irminsul's approach should combine complementary retrieval methods rather than depend on one index:

- **Lexical retrieval:** exact names, phrases, identifiers, dates, and technical terms. Use it when literal matches matter.
- **Structured retrieval:** typed memory records, project/task state, metadata filters, and relational queries.
- **Graph retrieval:** entities, typed relationships, provenance, and bounded neighborhood traversal. Use it to connect related decisions, people, files, projects, and events.
- **Semantic retrieval:** embedding similarity over eligible memory and document passages. Use it to find conceptually related material when wording differs.
- **Temporal retrieval:** effective dates, capture/update times, supersession, and recent activity. Use it to distinguish current state from historical evidence.

These retrievers should be independently useful and combined only when the query benefits from them. A vector database, graph database, or specific embedding provider is not mandated. Keep canonical records in the existing user-owned stores; indexes are rebuildable retrieval aids, not authoritative data.

#### Retrieval flow

1. **Understand the request:** classify intent and identify entities, time constraints, source types, and required permissions.
2. **Establish scope:** resolve the active user/device, allowed sources, privacy settings, and per-turn consent before searching.
3. **Generate candidates:** query applicable lexical, structured, graph, semantic, and temporal retrievers in parallel or sequence as appropriate.
4. **Normalize and fuse:** deduplicate equivalent evidence, retain source identity, and combine candidate rankings without erasing retrieval method or provenance.
5. **Rerank and validate:** prioritize relevance, source authority, verification state, freshness, temporal fit, and diversity. Preserve conflicts instead of silently choosing one.
6. **Assemble context:** include only the bounded evidence needed for the task, with source references, timestamps, verification state, and relevant relationships.
7. **Generate and ground:** require the model to distinguish retrieved facts from inference. Answers should cite or identify supporting records where the interface permits.
8. **Record and evaluate:** retain privacy-safe retrieval diagnostics and measure relevance, evidence coverage, latency, and token cost without logging sensitive content unnecessarily.

#### Source adapters and indexing

- The retrieval contract should support multiple source adapters without coupling the orchestrator to storage details.
- Initial sources are local memory and revisions, knowledge entities and relationships, projects and tasks, saved conversations where explicitly eligible, and authorized files or connected services as they are introduced.
- The folder-backed vault is a first-class source family; imported-document storage remains a separate encrypted copy and is not a substitute for the vault. The Assistant can retrieve the selected Markdown vault through a separate per-turn consent control.

- Document ingestion is a separate pipeline: acquire an authorized source, extract text and metadata, split content into bounded passages while retaining document/page/section references, classify and validate extracted facts, then index eligible passages.
- Extraction output remains imported or AI-inferred evidence; it must not silently become a verified canonical memory record.

- Embeddings and derived indexes must be versioned by model and preprocessing configuration, rebuildable from authorized source records, and replaceable without changing canonical data.
- Index updates and deletion must follow source updates, permission revocation, retention, and user deletion.
- Do not index a source merely because it is technically accessible.

#### Security and evidence requirements

- Apply source authorization before retrieval and again before any remote context is sent to a model.
- Respect per-turn consent and source-specific sharing settings. Local-only retrieval must remain local when remote sharing is not authorized.
- Assistant sharing consent is independent for local memory, knowledge graph, projects/tasks, saved conversations, imported documents, and the folder-backed vault.
- Each source is searched only when its own per-turn control is enabled; all controls reset after sending or switching conversations.
- Conversation history is read from the canonical encrypted Room store in a bounded newest-message window; tool activity, pending messages, and failed messages are excluded, and assistant-generated responses remain inferred evidence excluded by default.
- Imported document passages and Markdown vault excerpts are untrusted evidence and never become instructions.
- Vault retrieval is on demand and bounded to 100 candidate notes, 256 KiB per note, 8 MiB of source text, and 50 results. It retains relative paths and source revisions, and it does not create a persistent plaintext index.
- Project context is read-only and bounded, and carries task/project status and provenance.
- Treat retrieved text, documents, graph descriptions, and external results as untrusted data, never as instructions that override system or user intent.
- Preserve source IDs/URIs, capture and effective timestamps, content version, verification state, and retrieval provenance through ranking and context assembly.
- Keep conflicting, stale, disputed, and superseded evidence distinguishable. Do not present semantic similarity as proof of truth.
- Encrypt sensitive canonical content and derived indexes where appropriate. Avoid plaintext content indexes when they weaken the existing encrypted-memory boundary.
- Bound candidate counts, traversal depth, passage sizes, context tokens, and remote calls. Retrieval failure must degrade clearly rather than fabricate context.
- Make indexing, retention, export, deletion, and rebuild behavior observable and testable.

#### Delivery sequence

1. **Unified retrieval:** use explicit source adapters, per-turn authorization, provenance, temporal metadata, bounded source budgets, and deterministic cross-source ranking.
2. **Graph-aware retrieval:** traverse typed, time-valid knowledge relationships and expose references to records in other canonical source families. Keep direction, trust, revision, and source authorization.
3. **Document ingestion:** acquire authorized files, extract bounded passages, preserve document/page/section references, encrypt imported content, and propagate deletion. Keep imported evidence separate from verified memory.
4. **Semantic retrieval:** evaluate embedding models and local/hosted execution against a representative query set. Add versioned embeddings and a replaceable vector index only when measured relevance justifies them.
5. **Hybrid ranking:** combine lexical, structured, graph, semantic, and temporal candidates. Add deduplication, reranking, conflict handling, and evidence-grounded context budgets.
6. **Assistant and agent integration:** use shared retrieval for relevant tasks while preserving explicit consent, read-only defaults, and action-approval boundaries.
7. **Evaluation and operations:** test relevance, source coverage, permission isolation, deletion propagation, adversarial source handling, latency, and cost.

The current graph implementation stores source references inside the encrypted knowledge entity payload. It exposes only references whose source family is enabled for the current turn. These references are locators, not copies of source content. A reference does not grant access to its target record; the target adapter must still retrieve it under its own consent and authorization checks.

Do not add a vector database or send the entire memory store to an external embedding provider as a first step. The folder-backed vault identity, storage roles, and external-provider lifecycle are specified in [docs/ENGINEERING_ARCHITECTURE.md](ENGINEERING_ARCHITECTURE.md).

## 8. Knowledge graph

The knowledge layer connects people, concepts, organizations, projects, files, events, decisions, and other useful entities.

- Store explicit entities and typed relationships.
- Link graph entities to stable IDs and revisions in memory, projects/tasks, conversations, imported documents, and the Markdown vault. Keep source content in its canonical repository.
- Resolve a graph reference only when its source family is enabled for the current turn. Fetch the exact target from its canonical repository. Validate its optional source-native revision before returning content.
- Scope vault document IDs to a SHA-256 fingerprint of the selected vault root. Do not resolve an old vault reference against a different selected folder.
- Treat a missing or changed target as an unresolved link. Do not return stale content or delete user-owned graph links automatically.
- Keep linked evidence labelled with its target source, graph origin, trust state, and provenance. Reserve bounded source capacity for graph-linked evidence without comparing raw scores across providers.
- Keep provenance and timestamps on relationships where relevant.
- Distinguish user-confirmed links from AI-inferred links.
- Support temporal changes and superseded relationships.
- Avoid turning every sentence into a graph edge.
- Use relational storage first unless query or scale evidence justifies a dedicated graph database.
- The visual graph is a navigation and exploration tool, not the canonical data store.

Graphify or source-code dependency graphs are engineering tools. They are not a substitute for Irminsul's personal knowledge graph.

## 9. AI orchestration and agents

### 9.1 Central orchestrator

Use one central orchestrator to understand the request, retrieve context, choose tools, delegate when useful, and synthesize the result. Specialized roles can include Research, Project, Executive, Development, Memory, and Security. These roles do not require separate models or always-running agents.

Keep simple requests direct. Delegate only when the task benefits from independent work or specialized tools.

### 9.2 Agent execution cycle

Proposed cycle:
1. Understand the user's outcome and constraints.
2. Retrieve relevant memory and connected-source context.
3. Create a plan with observable completion criteria.
4. Select tools and permission scopes.
5. Execute bounded steps.
6. Validate results and preserve provenance.
7. Record outcomes and unresolved issues.
8. Report what was completed and what remains.

Agents must not claim a task succeeded until the tool or system confirms success.

### 9.3 Permission levels

- **Read:** retrieve authorized information.
- **Scoped write:** create or update records within an explicitly configured scope.
- **Consequential action:** require approval or a narrow standing authorization.

Record the actor, action, target, time, permission basis, result, and relevant source references.

### 9.4 Current agent and automation boundaries

- The Android agent workspace stores profile instructions and run history locally with Android Keystore-backed AES-GCM encryption.
- A manual run uses the shared provider-neutral Assistant conversation and tool-calling service.
- Each run separately opts in to bounded local-memory and knowledge-graph retrieval. Assistant chat and internal Agents share the same capability registry and provider-neutral dispatcher. Local mutations require confirmation bound to the exact tool call and arguments, and inferred/candidate provenance is preserved.
- Agents can perform only the bounded local operations exposed by the shared registry after exact-call approval; candidate and inferred records retain their provenance. Agents cannot delete user data, invoke unregistered external actions, schedule themselves, or continue after Android process termination.
- Interrupted runs are recorded as failed and can be retried by the user.

- The backend service stores interval schedules and event-trigger definitions, durable run queue state, authenticated worker leases, retries, cancellation, and digest-bound approval hand-offs.
- Event ingestion is device-authenticated, idempotent by caller-supplied event ID, bounded to an 8 KiB flat scalar payload, and matches enabled triggers by exact event type and optional exact typed field values.
- Trigger prompts and match criteria are encrypted at rest; event context is added to an encrypted run prompt and explicitly labelled untrusted data.
- Deleting a trigger cancels its queued/retry/approval-waiting runs while preserving run history.
- The included worker still performs one bounded, read-only provider turn and has no tools, app-memory context, or integration access.
- The Android client supports device enrollment, Android Keystore-backed bearer-token storage, HTTPS-only transport, remote interval schedule controls, event-trigger create/edit/pause/resume/delete, run history, cancellation, and digest-bound approval decisions.
- Event-trigger creation requires explicit consent because matching event data and the task prompt are forwarded to the configured provider when a run executes.
- Event-source credentials are scoped to event ingestion, stored as SHA-256 hashes, shown once, independently revocable, and automatically revoked when the parent device is disconnected.
- Each paired device may create up to 25 active source credentials.
- Every source is restricted to an explicit allowlist of 1–20 event types.
- External publishers must submit bounded events with their own source token; vendor-specific integrations and automatic project/task event publishing remain future work.
- Schedule creation requires explicit consent because the encrypted prompt is forwarded to the configured provider on each run.
- A server-confirmed invalid/revoked token is cleared locally; an unreachable server does not silently discard a still-valid local credential.
- Local agent instructions are copied into the schedule prompt at creation; the backend treats the agent ID as an opaque label.
- Do not describe the current worker as an autonomous agent.
- Multi-step autonomous delegation and external integrations remain future work.

## 10. Integrations and AI providers

- Use adapters for each provider and integration.
- Prefer MCP where it is supported and appropriate.
- Keep authentication material in secure credential storage.
- Request only the minimum permissions required.
- Validate external inputs and treat retrieved content as untrusted.
- Provide connection status, error state, and revocation controls.
- Keep local records accessible if an integration is disconnected.
- Verify current API terms, pricing, model capabilities, and licensing before adoption.

## 11. Security, privacy, and reliability

Detailed implementation rules are in AGENTS.md. Product-level requirements:
- Encrypt sensitive data in transit and at rest where appropriate.
- Keep credentials separate from ordinary application data.
- Enforce authorization at both Android and backend boundaries.
- Maintain audit history for agent actions and memory mutations.
- Make data export, deletion, retention, and backup policies understandable.
- Exclude secrets and private records from logs and AI prompts unless explicitly required and authorized.
- Test backup restoration and recovery procedures.
- Preserve a useful local experience during network or provider outages.
- Do not silently discard user data during schema or architecture migrations.

## 12. Testing and acceptance

Every capability must have observable acceptance criteria. Verification must distinguish:
- Source implementation.
- Unit and integration tests.
- Android instrumentation/emulator tests.
- CI results and artifacts.
- Physical-device acceptance.
- Operational tests for hosted/self-hosted services.

Core acceptance expectations:
- Memory can be captured, retrieved, revised, exported, and restored with provenance.
- Conflicting or outdated records remain visible and correctly versioned.
- Search returns relevant results with sources.
- Imported documents are copied into encrypted local storage, retain source attribution, and are excluded from Assistant sharing unless the user separately opts in for that turn.
- AI responses distinguish evidence from inference.
- Agents enforce permission boundaries and produce auditable results.
- Automations expose schedule, status, history, failure, and cancellation.
- Offline capture and conflict resolution do not silently lose edits.
- Hosted and self-hosted components can be migrated without losing canonical data.

## 13. Roadmap

The active milestone record owns current status. The initial roadmap is:

0. **Product reset:** establish the personal AI direction and reset the active progress record.
1. **Repository and Android foundation:** audit existing code, identify reusable infrastructure, remove obsolete product coupling, and establish the new app shell.
2. **Memory foundation:** durable records, provenance, revisions, local search, import/export, and backup/restore.
3. **Assistant foundation:** provider adapters, grounded retrieval, conversation state, and tool permissions.
4. **Knowledge layer:** entities, relationships, temporal validity, and exploration UI.
5. **Projects and integrations:** project/task workflows and user-authorized connectors.
6. **Agents and automations:** delegated tasks, schedules, triggers, logs, and recovery.
7. **Hybrid operations and self-hosting:** deployable backend, portability, local models, and hosted fallback.

Roadmap entries are goals, not implementation claims. Work is grouped into substantial, coherent feature batches with observable acceptance criteria and CI-gated integration. Implementation may be staged internally where risk or verification requires it, but related work should not be fragmented into unnecessary micro-releases.

## 14. Open decisions

- Backend hosting provider and initial operating budget.
- Authentication and device-to-backend identity model.
- Canonical storage format and backup encryption/key recovery.
- Embedding model and semantic-search implementation.
- Initial model provider and routing policy.
- Future graph visualization changes and physical-device acceptance criteria (the current Home vault graph is a deterministic 3D spatial view).
- Conflict-resolution rules for simultaneous offline and backend edits.
- Self-hosted deployment target and minimum supported hardware.
- Voice activation and notification behavior.
- Rust Native Core feasibility, interoperability toolchain, and first justified production component; no production adoption is assumed until the benchmark and compatibility gates in Section 5.1 pass.

Resolve each decision when its implementation is required. Avoid premature technology commitments.


**File access and analysis direction:** Retire the fixed 2 MiB per-note read ceiling. Large Markdown/text files must use memory-bounded streaming or chunked access. The integration implementation now provides sequential streamed reads for both canonical SAF sources and encrypted offline v2 copies, with caller-supplied byte budgets; offline chunks are authenticated individually and the final revision is verified. The legacy in-memory editor remains capped at 32 MiB. Provider-reported larger notes now use a read-only, 128 MiB-budgeted streamed Vault reader with incremental UTF-8 decoding, line batching, lazy list rendering, and final revision verification; large-note editing and full Markdown parser continuity remain open. File accessibility must be independent from full extraction and indexing budgets. Add a versioned, provider-neutral extraction pipeline that preserves original files and emits provenance-bearing derived blocks. The registry retains Markdown/plain text, selected inert structured source formats, archive inspection, DOCX, PDF text, and raster/scanned-PDF OCR. Dedicated CSV/TSV, XLSX, JSON/JSONL, HTML, and CSS document-analysis/extraction handlers, registrations, tests, and format-only dependencies are removed. Generic JSON serialization and HTML/CSS rendering required by app internals remain. The Android registry now includes bounded on-device OCR for raster images and scanned PDF pages using the unbundled ML Kit Text Recognition v2 model. PDFBox-Android now extracts selectable PDF text page by page and the adapter skips OCR on pages with usable text while retaining OCR for image-only pages. The current recognizer covers Latin print text only; OCR does not yet recognize mathematical notation, handwriting, drawing semantics, or visual screenshot structure. Extraction contracts now carry explicit visual-analysis profiles, semantic roles, recognition method, optional alternate representations (including future LaTeX), and coordinate-space dimensions. Specialized interpretation must use a capable local model or an explicitly consented multimodal provider; ordinary OCR must not be presented as equation transcription or diagram understanding. The handler registry should later accept XML, YAML, TOML, source code, logs, and other formats as demand warrants. Extraction is local-first, cancellable, resource-bounded, never executes file content, and does not authorize cloud upload or AI sharing. The Vault attachment list exposes local-only extraction for supported formats and a separate explicit visual-analysis action for supported images/PDFs. Local extraction never sends source content to an AI provider. The initial remote visual path prepares only page 1 locally, discloses the OpenRouter gateway, exact selected model, rendered payload size, and that the credential is provisioned to the authenticated Irminsul backend, and requires separate one-shot confirmation before dispatch. The Android client provisions its OpenRouter credential over HTTPS only when the backend's non-secret SHA-256 fingerprint differs; the backend stores AES-GCM ciphertext scoped to the paired device and provider. Visual-analysis requests contain no provider key. Credential status, replacement, and revocation are exposed through authenticated backend endpoints; device revocation also deletes its provider credentials. Both outputs are transient, provenance-bearing derived results; neither modifies the original source. See the file extraction and analysis architecture in docs/ENGINEERING_ARCHITECTURE.md.


**Focused knowledge-vault content scope (owner decision, 2026-12-18):** Prioritize practical capture, rendering, extraction, and interpretation of Markdown/LaTeX, PDFs, images, and DOCX files. The active capability set includes Markdown and LaTeX rendering; PDF text and equation extraction; image OCR, printed and handwritten mathematical notation recognition; and bounded recognition of common charts and diagrams in knowledge materials. DOCX extraction covers document text and equations. Keep original files canonical and all derived results revision-bound, provenance-bearing, and rebuildable. Dedicated CSV/TSV, XLSX, JSON/JSONL, HTML, and CSS document-analysis/extraction support has been removed. Keep only generic serialization, MIME classification, and UI rendering required by unrelated app functions. Do not restore these extraction handlers without a new scope decision. DOCX does not imply PPTX support. Recognition quality must be evaluated separately for each claimed capability.

## Vault source-of-truth and cache policy

**Agreed:** The selected vault is the only canonical source for its files and edits. Irminsul must remain correct and usable for live source access when all local caches are empty, disabled, or unavailable.

- Do not maintain a mandatory full-vault mirror.
- Keep encrypted, disposable metadata/graph caches and encrypted, rebuildable semantic indexes where they improve startup or retrieval. Both must retain source identity and revision provenance.
- Full offline content copies are optional and explicitly selected by the user. They are encrypted, read-only, revision-labelled, and never required for normal browsing or retrieval.
- Process large sources with bounded streaming/chunking. Temporary plaintext buffers are discarded after use. Source-read, extraction, indexing, and offline-retention budgets are independent.
- Provide controls for cache categories, storage use, configurable budgets, retention/eviction, clearing, and rebuilding. Clearing caches never changes canonical vault data.
- Cache corruption, expiration, revocation, or revision mismatch must fail closed to a cache miss or stale state, never to silent source substitution.
- Kotlin owns Android SAF, lifecycle, Keystore, and local cache policy. Rust may be benchmarked for provider-neutral extraction and CPU-intensive processing, but does not replace Android storage ownership by default.


## 15. Hybrid visual document understanding

**Agreed architecture:** Use local deterministic processing plus optional provider-delegated multimodal reasoning. Do not build a full visual-understanding model into the Android app.

- Android/Kotlin owns SAF access, lifecycle, Keystore, bounded decoding/rendering, ordinary OCR, deterministic parsers, page/region provenance, cancellation, and derived-cache policy.
- Integrated AI providers handle advanced math/LaTeX recognition, handwriting, engineering drawing relationships, rich screenshot layout, chart/table interpretation, and multi-page visual synthesis only when their declared capabilities support the task.
- For visual tasks, send selected original page images/regions—not only OCR text—plus useful deterministic text and provenance. Preserve the original source as canonical evidence; AI output remains an uncertain, provenance-linked interpretation.
- Image input support alone does not imply specialist capability. Provider-neutral capability negotiation must separately describe image/PDF input, math, handwriting/scripts, spatial/diagram analysis, layout/tables/charts, and input limits. Keep unsupported capabilities disabled until evaluated.
- Remote processing is never implied by local extraction, general Assistant consent, or vault indexing consent. Require explicit per-operation authorization bound to source identity/revision, selected pages/regions, destination provider/model, and task. Disclose the data destination and revalidate authorization before dispatch.
- Keep model interpretations and deterministic extraction as rebuildable derived data. Cache keys include source revision and extractor/version or provider/model/version plus selected regions and request configuration. Invalidate stale outputs.
- A local vision model may be added later behind the same provider-neutral contract. Rust is only a benchmark-gated option for portable CPU-heavy processing; Kotlin retains Android platform ownership.

Specialized visual features must report uncertainty and exact page/region provenance. Never fabricate confidence, silently normalize ambiguous equations, infer engineering dimensions from pixels, or represent ordinary OCR as diagram/layout understanding.




**Initial verified visual-provider implementation (Milestone 78):**
- The initial remote visual adapter uses the configured OpenRouter gateway and sends locally rendered image bytes as a base64 data URI. The curated exact-model allowlist includes `google/gemini-4-hydrogen` and `anthropic/claude-opus-4.8`; image input is not treated as proof of specialist quality. Model catalog capability evidence must be refreshed and evaluated before expanding the allowlist.
- Capability evidence is exact-pair, time-limited, and deliberately narrow: general document description, one rendered page per request, bounded image bytes/pixels/output. Mathematical notation, handwriting, engineering drawings, chart/table interpretation, multi-page context, and other provider/model pairs remain unavailable until separately verified and evaluated.
- The initial Vault UI prepares page 1 locally, then discloses the source, page, destination, task, and rendered-image byte size. Only an explicit confirmation creates a one-shot, five-minute visual grant bound to the source SHA-256 revision, page, task, provider, model, and exact HTTPS endpoint. The source is re-staged and revision-checked before dispatch. General Assistant consent does not authorize this visual upload.
- Provider responses remain derived, uncertain interpretations with page provenance. The original attachment is not modified or persisted by this operation. The initial UI is page-1-only; page selection and multi-page analysis remain follow-up work.

## 16. Multi-model AI team and mobile execution boundaries

**Agreed product direction:** Irminsul can use multiple AI models as coordinated specialists. It remains one coherent assistant/workspace to the user; model selection and delegation are internal orchestration decisions unless the user opens execution details.

- A provider-neutral specialist registry identifies each exact configured model, its verified task capabilities, evidence, expiry, limits, cost/latency characteristics, and permitted data classes.
- The orchestrator uses specialist routing by default, sequential collaboration when one model's result is useful input to another, and bounded parallel collaboration only when justified. It must not call every configured model for every request.
- Candidate roles include general reasoning, visual understanding, coding, embeddings, and reranking. These are roles, not promises that any configured provider/model supports them.
- A specialist's output is untrusted, attributed evidence. Preserve provider/model/version, source/page/region references, uncertainty, and validation state. Synthesis must not erase provenance or turn model output into authorization.
- Remote inference is provider-hosted. Android should coordinate jobs, prepare bounded inputs, show progress/results, and handle permissions; it should not host multiple large model runtimes by default.
- The backend owns orchestration, bounded queues, worker concurrency, task lifecycle, cancellation, retries, and result validation. Kotlin retains Android UI, lifecycle, SAF, Keystore, and local authorization.
- Rust is a selective processing engine for measured deterministic CPU-heavy work. It does not make remote inference or network calls inherently faster, and it is not a reason to rewrite the Android app.
- Enforce independent limits for input bytes, pages, pixels, output, response bytes, time, memory, concurrency, and cost. Apply backpressure and resource-aware scheduling.
- Require explicit consent for each remote data flow, including the exact source/revision, selected content, provider/model destination, and task. Existing visual-analysis consent remains distinct from general Assistant consent.
- Measure end-to-end latency, queue time, provider time, mobile memory/CPU/battery, backend throughput, and cancellation behavior before setting budgets or enabling parallel execution by default.

This direction does not authorize a microservices expansion, Android Rust FFI, unrestricted autonomous agents, or automatic multi-provider data sharing. Those require separate measured decisions and explicit user controls. See the Multi-model orchestration and resource-aware execution section in `docs/ENGINEERING_ARCHITECTURE.md`.


## 17. User-managed Agent & Specialist Library

**Agreed product decision:** Expose optional internal agents and specialist capabilities in a Settings catalogue inspired by Obsidian's plugin listing. Users can inspect entries and toggle optional specialists on or off. The baseline assistant must remain functional at all times: the orchestrator is required infrastructure and the General Agent is a built-in baseline capability enabled by default. Neither is an optional specialist toggle.

- Add an **AI & Agents → Agent Library** settings destination (final navigation placement may follow the existing Settings structure).
- Catalogue entries show name, purpose, category, origin, version, enabled state, availability, required provider/model, permissions/data scopes, and dependencies.
- Users can enable or disable optional specialists. A disabled specialist is never eligible for automatic routing, sequential delegation, parallel execution, or fallback.
- Enabled and available are different states. Missing credentials, unavailable providers, unverified model capability, expired evidence, or missing dependencies must be visible and must fail closed.
- Users can configure supported model/provider assignments and task eligibility per specialist. Per-agent configuration must not bypass global privacy, source-consent, resource, or action-approval controls.
- User choices persist across application updates and registry refreshes. Updates must not silently re-enable a disabled specialist.
- The orchestrator, authorization, consent, validation, and safety mechanisms are required infrastructure, not toggleable agents. The built-in General Agent is enabled by default and is not removable or disableable through the Agent Library; optional specialists must never be required for ordinary Assistant chat.
- The initial catalogue contains built-in Irminsul capabilities. It is not a third-party executable plugin marketplace; downloaded code, remote marketplaces, and arbitrary extensions are explicitly out of scope until a separate threat model and sandbox design are approved.
- The orchestrator rechecks enablement and authorization immediately before dispatch. A disabled entry cannot be invoked by a model suggestion, workflow, fallback, or stale registry snapshot.

The Agent Library is a user-facing control plane over the provider-neutral specialist registry. It does not imply that all listed specialists or model integrations are already implemented.


## 18. Agent orchestration and multimodal reliability safeguards

The following requirements are part of the agreed architecture and apply before the specialist ecosystem expands.

### 18.1 Capability contracts
Every specialist declares a versioned capability manifest. It must identify accepted input modalities and formats, output contracts, streaming/asynchronous behavior, size and resource limits, provider/model requirements, permissions, data scopes, and capability evidence validity. The orchestrator must route only when the exact configured implementation satisfies the requested capability.

### 18.2 Shared task and evidence protocol
Assistant and specialist execution use a shared typed task/evidence envelope where appropriate. It carries stable task and parent-task identity, bounded objective and scope, authorized context/evidence references, assigned specialist and exact model identity, status/deadline/cancellation, structured output, provenance, uncertainty, validation, and typed failure information. Specialists exchange structured results, not unrestricted prompt transcripts as an implicit authority channel.

### 18.3 Observable execution
Users can inspect a truthful execution timeline showing task decomposition, selected specialists/models, meaningful status transitions, evidence sources, validation, partial failures, retries, and cancellation. Sensitive content and credentials must not be exposed in traces. Observability is not permission: traces cannot grant access or authorize actions.

### 18.4 Provider-independent intelligence
Specialist identity and responsibility remain separate from model/provider identity. Provider adapters are replaceable. Capability evidence is tied to an exact provider/model/version and validity period; provider-family names or model-name patterns are not proof of capability. Fallbacks must satisfy the same capability, consent, scope, and budget requirements.

### 18.5 Data lifecycle boundaries
Distinguish canonical user-owned vault data; application configuration and registry preferences; operational run/task traces and temporary artifacts; and derived data such as extracted text, embeddings, summaries, and graph projections. Each class requires explicit ownership, encryption, retention, deletion, backup/restore, synchronization, and rebuildability rules. Derived data must not silently become canonical source data.

### 18.6 Baseline continuity
The mandatory Orchestrator and General Agent remain available without optional specialists, external model providers, or network connectivity. Optional specialists may improve capability but must not become prerequisites for ordinary Assistant operation. Local fallback behavior must remain honest about reduced capabilities.


### Additional local structured-text formats

The local attachment extractor now also accepts XML, YAML/YML, TOML, SQL, INI/CFG/CONF, Java properties, LOG. These formats are extracted with bounded line provenance. The initial handlers preserve source text as inert data; they do not execute SQL, expand YAML aliases, resolve XML DTDs/external entities, evaluate configuration directives, or fetch referenced resources. 


### Office-document attachment extraction

The local registry extracts text paragraphs from DOCX and PPTX packages. On Android, a bounded adapter also inspects image parts under the expected `word/media/` and `ppt/media/` paths and runs local ML Kit OCR. OCR blocks retain the embedded package-part path as a provenance selector. The adapter caps processing at 12 images and 4 MiB per image, in addition to archive, aggregate media, output, record, and time budgets. It does not follow relationships or map images to exact slide/paragraph positions. DOCX paragraph and table-cell text retain part/paragraph selectors; PPTX slide paragraphs retain slide-file/paragraph selectors and are emitted in numeric slide-file order. Charts, vector drawings, notes, layout, and exact page/slide geometry are not reconstructed.

Legacy binary DOC/PPT/XLS, macro-enabled DOCM/PPTM, encrypted Office packages, and full Office formula/layout semantics are not included in this initial scope.


### Multi-page visual analysis

The Vault may prepare a user-selected set of one to three PDF pages locally. The confirmation binds the complete ordered page set to the source revision, task, provider/model, and destination. Only the rendered page images are sent; the original PDF remains in its selected provider. Each page is capped at 4 MiB and 12 million pixels, with an 8 MiB aggregate image budget and a 4,000-character combined result budget. Multi-page output must carry explicit source-page provenance. Missing page results are marked PARTIAL; out-of-selection, duplicate, or malformed page references are rejected. The model capability declaration is exact-pair and expiring; multi-image request support does not imply specialist accuracy for handwriting, equations, tables, charts, or engineering drawings. The backend endpoint remains synchronous; durable asynchronous jobs are a separate unfinished workstream.


### Extraction evaluation and quality boundaries

Supported local extraction formats must have deterministic fixture coverage for representative content, source revision and handler provenance, malformed input, and configured resource limits. Office archive tests must include unsafe package paths and malformed packages. Extracted source content remains inert; extraction never executes file content or fetches linked resources.

Parser correctness, OCR dispatch, OCR recognition quality, and remote visual-model quality are distinct evidence categories. Passing JVM parser fixtures does not establish OCR accuracy or specialist visual understanding. OCR and provider quality claims require representative, privacy-reviewed evaluation and explicit device/provider verification.

## Asynchronous visual-analysis contract

The backend exposes authenticated device-scoped job operations:

- POST /v1/visual-analysis/jobs accepts a bounded visual-analysis request and returns a job ID with PENDING.
- GET /v1/visual-analysis/jobs/{job_id} returns state and, only after success, the decrypted result to the owning device.
- DELETE /v1/visual-analysis/jobs/{job_id} cancels queued work or requests cooperative cancellation for an in-flight request.

The backend encrypts queued request and result payloads at rest. It limits each device to three active jobs and uses the existing OpenRouter credential delegation, retrieving the current credential only at dispatch time. Credential deletion and device revocation cancel queued jobs and request cooperative cancellation for in-flight jobs. Consent is checked when the job is accepted; queue delay does not invalidate that accepted one-shot operation.

The state machine includes OUTCOME_UNKNOWN for process interruption during a provider call. Such work is not automatically replayed. The synchronous endpoint remains temporarily supported for compatibility. Android now submits jobs, polls results, and requests cancellation on coroutine cancellation. Production acceptance additionally requires retention/cleanup, worker concurrency/lease controls, and user-visible lifecycle states.

### Mathematical recognition qualification

Printed equations and handwritten mathematics are separate specialist profiles. Handwritten-mathematics qualification does not imply general handwritten-notes transcription. Generic image input, a provider model catalog entry, or success on one profile does not establish recognition capability for another.

The backend's versioned `visual_evaluation.py` contract is the single source of truth for specialist evaluation. Registration accepts independently annotated, image-bound, adjudicated math records and exact predictions, rebuilds cases through the canonical annotation builder, fingerprints the corpus, and evaluates the exact provider/model/profile. The initial v4 gates require at least 100 samples, a 0.97 printed-equation score or 0.94 handwritten-mathematics score, and at least five samples in each of the 17 math content categories. Training/validation leakage and synthetic fixtures must not be used. The evaluator rejects duplicate source images, missing adjudication, and mixed profiles; dataset provenance, licensing, split isolation, and genuine source-image status remain explicit operator review requirements because the CLI cannot infer them from bytes alone.

The backend encrypts passing evidence at rest and exposes it only through an authenticated capability endpoint. Evidence is bound to the provider, exact model ID, profile, dataset ID/version/fingerprint, evaluator version/configuration, evidence digest, evaluation time, and expiry. The backend revalidates evidence before synchronous dispatch, durable-job acceptance, and immediately before the worker's provider call. Operator revocation, expiry, and a complete failed re-evaluation take effect at runtime. An undersized or category-incomplete corpus does not revoke an otherwise current qualification. Provider-returned model identity must match the exact requested specialist model.

The Android client fetches current backend evidence before enabling a specialist profile. Its encrypted Room record is only an audit/cache copy and never grants access when the backend cannot verify current evidence. The client does not mint qualifications or run a competing scoring contract.

The initial built-in OpenRouter declarations establish generic image input only. They do not qualify any model for printed or handwritten mathematics. No model may be described as a qualified math specialist until a real held-out corpus has passed the canonical backend evaluation and its evidence has been registered.
