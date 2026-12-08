# Vault-First Knowledge and External Storage Architecture

**Status:** Agreed product direction; implementation is staged. This document distinguishes existing capabilities from future requirements. It does not claim that external vault providers or full Obsidian-compatible vault behavior are already implemented.

## 1. Product intent

Irminsul is intended to become a substantially improved replacement for Obsidian: a user-owned personal knowledge environment with a first-class local vault, connected notes and files, structured memory, projects, a knowledge graph, and AI-assisted retrieval and workflows.

The vault is not merely an import queue or a folder of attachments. It is a first-class knowledge source that users can inspect and manage with ordinary file tools. Irminsul must not make access to user-authored knowledge dependent on a proprietary database, model provider, or hosted service.

The product may add capabilities beyond a traditional note-taking application, but it must preserve the user's control over the underlying knowledge.

## 2. Canonical data and derived data

### 2.1 Canonical vault

The user's vault is a folder tree containing user-owned files. The initial interoperable format is Markdown with ordinary files and folders. The design must preserve, where present:

- Markdown text and formatting.
- YAML frontmatter and other unrecognized metadata without destructive rewriting.
- Wikilinks, standard relative links, aliases, tags, and embeds.
- Attachments such as images, PDFs, audio, and other files, even when Irminsul cannot yet extract their contents.
- Folder paths and filenames, including Unicode names.
- Unknown extensions and content that Irminsul does not understand.

Irminsul must not silently rewrite, normalize away, or discard unsupported content. A parser may expose a structured view while retaining the original bytes and unknown fields.

### 2.2 Derived and application-managed data

Search indexes, parsed metadata, link graphs, thumbnails, extracted passages, embeddings, summaries, and caches are derived data. They must be rebuildable from canonical source files and explicitly versioned by parser, schema, or model configuration as appropriate.

Structured application records—such as projects, tasks, memory revisions, and agent history—may remain in encrypted application databases where that is the correct data model. The architecture must preserve links between those records and vault files without pretending that every structured record is a Markdown note.

The source of truth must be explicit for every data family. Never create two silently competing canonical copies of the same user-authored content.

## 3. Vault locations and storage modes

The storage model must distinguish a vault's logical identity from its current physical location.

### 3.1 Internal device storage

Internal app-managed storage is the initial reliable default. It supports offline access and predictable filesystem operations, but is not inherently portable or user-visible. Provide explicit export, backup, and restore paths.

### 3.2 User-selected physical storage

Potential locations include USB-C flash drives, portable SSDs, and removable storage exposed by Android. Access should begin with Android's Storage Access Framework (SAF), including persisted user-granted tree permissions where supported.

Physical storage is removable and may disappear during reads or writes. The application must detect unavailable permissions/devices, stop unsafe writes, preserve pending work, and explain which content is cached versus unavailable. Do not assume a provider offers POSIX filesystem semantics, atomic rename, stable inode identity, or reliable file watching.

### 3.3 Cloud-backed document providers

Android document providers can expose cloud-backed folders through SAF. This is a useful initial integration boundary, not proof that every provider behaves like a local filesystem. Providers differ in capabilities, offline behavior, rename semantics, latency, metadata, and conflict handling.

Google Drive, OneDrive, Dropbox, and similar services are candidates, not current supported integrations. Prefer provider-neutral document-provider access where it meets the required semantics. Add dedicated provider adapters only when provider APIs are needed for reliable synchronization, conflict detection, or capabilities unavailable through SAF.

### 3.4 NAS and self-hosted storage

WebDAV, SMB, and other network storage are candidates for later adapters. A NAS may also provide a user-controlled synchronization endpoint. Select protocols based on security, Android support, conflict semantics, operational complexity, and testability—not brand popularity.

No cloud provider, NAS product, or protocol is selected as a permanent requirement by this document.

## 4. Storage roles: primary, cache, sync, and backup

These roles must not be conflated:

- **Primary vault:** The user-designated authoritative folder for the vault's files.
- **Local working cache:** A managed local copy of selected content and metadata for offline reading, search, and explicitly supported offline edits. A cache is not automatically authoritative.
- **Synchronization:** Reconciliation of changes between locations or devices. Sync is a replication process and can propagate mistakes or deletions.
- **Backup:** A recoverable historical copy that is protected from ordinary synchronization deletion and supports point-in-time restore.

A user may choose internal storage as primary and external/cloud storage for backup, or designate an external folder as primary. A cloud-backed folder may itself be primary if its provider semantics are sufficient, but Irminsul must disclose offline and availability limitations.

Never label a replica as a backup unless it has independent retention or versioning protections. Never imply that synchronization alone protects against accidental deletion, corruption, or ransomware.

## 5. Android access and lifecycle

Use the Storage Access Framework for user-mediated access to arbitrary document trees and files. Persist grants only after the user selects a location and the platform/provider grants access. Handle revoked grants, moved folders, provider unavailability, removable-media ejection, process death, and device restart.

Do not request broad filesystem access merely to simplify implementation. Do not assume a selected document tree maps to a normal filesystem path. Keep URI/document identifiers opaque and provider-scoped.

For USB/OTG, account for device compatibility, filesystem support, power requirements, and the possibility that a drive disconnects during an operation. Device specifications and advertised OTG support do not guarantee every drive, hub, or filesystem will work.

## 6. Synchronization and conflict safety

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

When concurrent edits cannot be merged safely, preserve both versions and ask the user to resolve the conflict. Never silently choose the newest timestamp as proof that a version is correct. For SAF providers without a transactional compare-and-swap or atomic replacement contract, a revision check can detect changes that happened before the write but cannot eliminate the final race between the last read and the provider's write operation. The UI and documentation must disclose this provider limitation; never describe a SAF write as atomic. Never propagate a deletion from a stale replica without validating its origin and version.

## 7. Vault-aware retrieval and Hybrid Graph RAG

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

The current unified lexical matcher and local-source retrieval are groundwork. They do not yet constitute a complete vault index, semantic search system, or full Hybrid Graph RAG implementation.

## 8. Encryption and portability

The user controls the vault and must be able to read it without Irminsul. Do not require an Irminsul-only decryption key for ordinary Markdown files.

Offer optional vault encryption as a separately designed capability. If enabled, define recovery, key rotation, metadata leakage, search, multi-device access, and interoperability before implementation. Application databases and credentials retain their existing encryption boundaries; vault encryption must not be assumed from Room encryption.

Portable vault export must preserve files, paths, metadata, and attachments. Import must validate paths against traversal, handle duplicate/conflicting names explicitly, preserve unsupported files, and avoid overwriting existing content without consent.

## 9. Delivery sequence

1. **Architecture and product contract:** establish vault-first language, canonical/derived data boundaries, storage roles, provider limitations, privacy, and acceptance criteria. (This batch.)
2. **Folder-backed vault foundation:** select a user-owned SAF folder, enumerate Markdown files with bounded traversal, preview source text, and create new notes without overwriting existing files. (Implemented; USB/cloud provider verification remains outstanding.)
3. **Safe note editing:** edit an existing Markdown file with a content-hash revision check, explicit conflict/reload flow, bounded UTF-8 writes, and post-write verification. SAF cannot guarantee transactional compare-and-swap across providers, so external-edit race limitations must remain visible. (In implementation.)
4. **Markdown knowledge experience:** frontmatter, links/backlinks, tags, aliases, embeds, and attachment handling with round-trip preservation tests.
5. **Vault-aware retrieval:** index paths, metadata, headings, and content with bounded reads, provenance, rebuild/invalidation, and deletion correctness.
6. **External physical storage:** SAF folder selection, persisted grants, removable-device lifecycle, cached availability, safe writes, and recovery tests.
7. **Cloud document providers:** evaluate SAF provider behavior, then add dedicated adapters where necessary. Make sync and backup semantics explicit.
8. **NAS and self-hosted adapters:** add only after protocol/security and conflict behavior are validated.
9. **Hybrid Graph RAG expansion:** fuse vault, structured memory, graph, projects, and authorized sources; introduce semantic retrieval only after a representative evaluation set demonstrates value.

Each stage must be independently useful. Do not implement cloud sync before file identity, conflict preservation, offline behavior, and deletion semantics are specified and tested.

## 10. Acceptance principles

- A user can locate and export their canonical vault without Irminsul.
- Unsupported files and unknown Markdown metadata survive round trips.
- Derived indexes can be deleted and rebuilt without losing source content.
- External storage unavailability never causes silent data loss.
- Concurrent edits are preserved as conflicts, not silently overwritten.
- Sync and backup are separately described and tested.
- Retrieval citations lead to the correct current or historical source version.
- Local-only content is not sent to a model without explicit authorization.
- Physical-device and provider-specific behavior is reported separately from CI/emulator verification.

## 11. Current capability statement

The current app has encrypted local memory, knowledge, project/task, conversation, and document-import foundations. An initial folder-backed vault is implemented through Android Storage Access Framework (SAF). The user can select a document tree, persist read/write grants independently, discover Markdown files (bounded to 500 files, 5,000 visited documents, and eight directory levels), read UTF-8 notes up to 2 MiB without rewriting their content, and create new root-level Markdown notes when the provider grants write permission and directory-create capability. The selected tree URI is stored locally; provider document IDs remain opaque and scoped to that tree. Existing-note editing now uses a SHA-256 content revision, checks the source again immediately before writing, and verifies the resulting bytes after saving. This detects many external edits but cannot guarantee atomic compare-and-swap on arbitrary SAF providers.

This is an initial folder-backed Markdown experience, not full Obsidian compatibility. Existing-note editing includes revision checks and post-write verification, but arbitrary SAF providers do not guarantee atomic compare-and-swap. Rename/delete, provider-aware attachment browsing, full YAML/Markdown compatibility, persistent vault indexing/RAG integration, conflict-aware multi-device sync, independent backups, and dedicated cloud/NAS adapters are not yet implemented. A conservative read-only parser now extracts a bounded frontmatter subset, aliases, tags, wikilinks, Markdown links, embeds, and attachment references; unique alias/path resolution and backlink derivation are available as rebuildable domain primitives. The note preview displays extracted title, aliases, tags, linked-note targets, and attachment references. USB and cloud-backed providers may be accessible through SAF, but actual device/provider behavior has not yet been verified on physical hardware. The separate document-import path still copies bounded UTF-8 plain-text and Markdown into encrypted application storage.


## 12. Markdown metadata and link interpretation

Markdown interpretation is a derived, read-only view over the exact source text. The parser must never serialize parsed metadata back into a note as part of indexing or preview. Unknown frontmatter keys, comments, formatting, and unsupported YAML constructs remain in the original file and are preserved by the editor.

The first parser intentionally supports a conservative YAML frontmatter subset: scalar key/value pairs, simple quoted values, inline lists, and indented string lists. It retains the raw frontmatter block and exposes recognized title, aliases, and tags without claiming full YAML compatibility. Invalid or unterminated frontmatter is treated as ordinary Markdown instead of being rewritten or discarded.

The Markdown scanner recognizes Obsidian-style wikilinks and embeds, standard relative Markdown links and images, and common attachment extensions. Fenced code blocks are excluded from link/tag extraction. External URI-scheme links are not treated as vault files. Inline tags and frontmatter tags are normalized for lookup while their source spelling remains untouched.

Link resolution uses relative path, basename, title, and aliases. A unique match may be resolved to the provider-scoped document ID. Multiple matches are reported as ambiguous; the index must not choose a target based on traversal order or display name. Backlinks are derived from uniquely resolved links only. Attachment references remain distinct from note links and do not imply that the provider can preview or edit the referenced format.

These structures are ephemeral/rebuildable derived data. They must be bounded by the existing vault file and content limits, invalidated when source revisions change, and never persisted as plaintext search indexes without a separate privacy and lifecycle design. The parser and index are not yet a complete Obsidian-compatible Markdown engine.
