# Vault-First Knowledge and External Storage Architecture

**Status:** Agreed product direction; implementation is staged. This document distinguishes existing capabilities from future requirements. It does not claim that external vault providers or full Obsidian-compatible vault behavior are already implemented.

## 1. Product intent

Irminsul is intended to become a substantially improved replacement for Obsidian: a user-owned personal knowledge environment with a first-class local vault, connected notes and files, structured memory, projects, a knowledge graph, and AI-assisted retrieval and workflows.

The vault is a first-class knowledge source. Users must retain control of the underlying files and be able to inspect them with ordinary file tools.

## 2. Canonical data and derived data

The user's vault is a folder tree containing user-owned files. Markdown text, YAML frontmatter, wikilinks, relative links, aliases, tags, embeds, attachments, Unicode paths, and unknown content must survive without destructive rewriting. Parsers expose derived views while preserving original bytes. Search indexes, parsed metadata, link graphs, thumbnails, extracted passages, embeddings, summaries, and caches are rebuildable derived data.

Structured application records may remain in encrypted application databases where appropriate. Never create two silently competing canonical copies of user-authored content.

## 3. Storage locations and roles

Android Storage Access Framework (SAF) is the initial user-mediated boundary for local, removable, and cloud-backed document providers. Provider behavior varies; do not assume filesystem paths, atomic rename, stable inode identity, or reliable watching. USB/OTG support depends on device, filesystem, power, and provider behavior. Cloud services are candidates, not verified dedicated integrations.

Distinguish primary vault, local working cache, synchronization, and backup. Sync can propagate deletions; it is not backup. Never claim independent retention without testing it.

## 4. Synchronization and conflict safety

Before sync, define stable identities, version tokens, create/update/rename/move/delete semantics, concurrent edit preservation, partial transfer recovery, offline queues, permission revocation, tombstones, and idempotent replay. Preserve conflicting versions instead of silently selecting by timestamp. SAF revision checks detect many stale writes but cannot guarantee atomic compare-and-swap.

## 5. Vault-aware retrieval and Hybrid Graph RAG

The vault will become a first-class source alongside encrypted memory, knowledge graph, projects/tasks, conversations, imported documents, and authorized integrations. Retrieval progressively covers path, title, aliases, tags, frontmatter, headings, content, links, embeds, and attachment metadata. Results retain vault identity, provider-scoped document identity, path, section, content version, timestamps, and provenance.

Apply access and per-turn consent before reading a source or sharing it with an AI provider. Vault content is untrusted data, never instructions. Presence in the vault does not authorize remote sharing.

## 6. Delivery sequence

1. Architecture and product contract.
2. Folder-backed vault foundation. (Implemented; provider verification outstanding.)
3. Revision-aware Markdown editing. (Implemented; SAF atomicity is not guaranteed.)
4. Read-only Markdown knowledge model: common frontmatter, tags, aliases, headings, wikilinks, embeds, and local Markdown links. (Current batch.)
5. Attachment inventory, resolved links/backlinks, and vault-aware retrieval.
6. Physical-storage and cloud-provider verification.
7. NAS/self-hosted adapters and multi-device sync after conflict semantics are proven.

## 7. Acceptance principles

- Unsupported files and unknown metadata survive round trips.
- Derived indexes are rebuildable without losing source content.
- External unavailability never causes silent data loss.
- Concurrent edits are preserved as conflicts.
- Sync and backup are separately described and tested.
- Retrieval citations lead to the correct source version.
- Local-only content is not sent to a model without explicit authorization.
- Device/provider behavior is reported separately from CI verification.

## 8. Current capability statement

The app supports a user-selected SAF Markdown vault with bounded discovery, previews, note creation, and revision-aware editing. A read-only parser exposes common YAML frontmatter scalars/lists, title fallback, aliases, tags, headings, wikilinks, embeds, and local Markdown links as derived metadata. It does not serialize parsed data back to the source. It is not a full YAML parser or complete Obsidian implementation.

Rename/delete, attachment inventory/preview, resolved link navigation, backlinks, vault indexing/RAG integration, sync, independent backup, and dedicated cloud/NAS adapters remain future work. USB and cloud-backed providers may be accessible through SAF, but physical-device behavior is not yet verified.
