# Retrieval Evaluation Baseline

## Purpose

This document defines a repeatable, privacy-safe evaluation set for local retrieval. It uses synthetic documents, explicit relevance labels, and fixed test policies. It does not claim that synthetic results predict user-vault quality.

## Lexical baseline

The first fixture measures the shared `RetrievalTextMatcher` against eight synthetic queries:
- Six direct lexical cases.
- Two paraphrase controls that the lexical matcher is expected to miss.

The baseline records Precision@5, Recall@5, mean reciprocal rank (MRR), and nDCG@5. Its expected aggregate values are regression fixtures for this fixed corpus. They are not product quality targets.

## Structured evaluation controls

A separate test-only reference ranker now covers:
- **Aliases:** retrieve a canonical record through an alternate name.
- **Metadata weighting:** use structured fields to distinguish records with the same title.
- **Ambiguous names:** preserve multiple plausible records when the query does not disambiguate them.
- **Temporal validity:** exclude evidence outside its effective date range.
- **Graph neighbors:** retrieve one-hop related evidence and label its origin separately from direct matches.
- **Explicit graph scope:** graph expansion remains disabled unless the test case enables it.

These controls use synthetic records and fixed dates. The reference ranker is an evaluation fixture, not production retrieval code. Its weights are experimental test constants, not approved product ranking weights.

## Metrics and review rules

The lexical baseline reports Precision@5, Recall@5, MRR, and nDCG@5. Structured controls assert per-case behavior so aggregate scores cannot hide a failure in alias resolution, ambiguity handling, temporal filtering, or graph provenance.

- Keep corpus documents synthetic. Never commit private vault content or personal records.
- Keep relevance labels explicit and reviewable.
- Include exact-match, metadata, paraphrase, ambiguous, temporal, alias, and multi-source cases as the set grows.
- Report per-query failures. Aggregate metrics must not hide a failed query.
- Compare candidate rankers against the same corpus, queries, labels, and cutoff.
- Do not select an embedding model or vector store from this synthetic set alone.
- Measure indexing cost, storage growth, latency, memory use, rebuild time, invalidation, and deletion behavior before adding a persistent semantic index.
- Preserve source authorization, per-turn consent, source revision, provenance, and deletion propagation in every semantic candidate.

## Multi-source ranking contract

The shared retrieval service now applies an explicit per-source candidate budget before global ranking. The global result budget remains separate. The current Assistant request allows up to five candidates per enabled source and up to 30 candidates across six local sources.

The service combines each provider's source-local ordering with balanced reciprocal-rank fusion. It does not compare raw scores across providers because those scores are not calibrated to a shared scale. Candidates at the same source-local rank are ordered by stable source and evidence identifiers. Duplicate evidence IDs are returned once. Source outcomes remain separate, so an unavailable or failed source does not hide successful results from other selected sources.

Assistant requests one retrieval response for the exact set of sources enabled by the user's independent per-turn consent controls. The response is partitioned into the matching context sections after ranking. Each evidence item retains source provenance, evidence state, temporal fields, method, and source payload. Exact graph-resolved targets carry an explicit graph-linked marker. The ranker keeps them in the linked-evidence budget even when their native source is the knowledge graph. Context records both global and source-local rank. Optional read-only memory and knowledge tools remain separately consent-gated and are only available when their legacy tool path is selected.

## Cross-source graph evidence

Knowledge entities can retain stable references to records in memory, the knowledge graph, projects/tasks, conversations, imported documents, and the Markdown vault. References and revisions are stored inside the encrypted entity payload; no source content is copied into the graph. Existing version-1 encrypted entities remain readable and default to no source references. New entity payloads use version 2.

When knowledge-graph retrieval is enabled, the graph adapter receives the complete set of source families already authorized for that turn. It emits locator evidence only for enabled families. Its resolver fetches exact targets from the canonical memory, knowledge, project/task, document, conversation, or vault repository. Other adapters still receive only their own source family. A graph reference never widens the turn's allowlist.

Resolution validates the source-native revision when the reference includes one:
- Memory: latest integer revision number.
- Knowledge entity: SHA-256 over canonical entity fields and source references sorted by source family and record ID; each reference contributes its source, record ID, revision, and source-scope fingerprint. A change to a linked source revision therefore invalidates the entity reference.
- Project or task: SHA-256 over canonical record fields. Ambiguous project/task IDs are not resolved.
- Imported document: SHA-256 over canonical record metadata and ordered passage content.
- Conversation message: SHA-256 over its ID, role, text, creation time, and state. The repository performs an exact message-ID lookup and excludes pending, failed, and tool-activity messages.
- Vault note: the provider's SHA-256 revision of the exact source bytes, plus a SHA-256 fingerprint of the selected root URI. The root URI itself is never included in model context. Old vault references without a matching root fingerprint remain unresolved.

A missing or changed target contributes no target content. The graph locator remains as evidence so the unresolved link is visible; retrieval does not delete user-owned links. Vault resolution reads only the exact matched note and applies the 256 KiB note limit. Opaque vault document IDs are hashed before they enter Assistant evidence. Conversation resolution decrypts only the exact message. The graph resolver processes at most 40 references per query and eight references per entity. Contract tests verify the per-query ceiling and reject a knowledge-entity reference when one of its canonical source-reference revisions changes. Native source matches retain priority, with one bounded slot reserved for linked evidence when available. A target cannot inherit stronger trust than its graph path: entity provenance and relationship status both constrain the result. Inferred, disputed, superseded, historical, and imported link states are preserved even when the target record is accepted. Inferred, disputed, and superseded evidence remains excluded unless the user explicitly enables unverified evidence.

## End-to-end graph-linked evaluation

The deterministic integration test composes graph matching, one-hop relationship expansion, reference emission, exact resolution, and shared ranking. It resolves synthetic targets from all six source families. It verifies native source classification, revision checks, trust restrictions, and graph provenance after ranking. It also verifies that graph permission alone does not authorize target-source reads, missing or stale targets contribute no target content, integrity failures remain visible as sanitized source failures, independent sources continue, and cancellation propagates.

A graph-resolved knowledge entity has the same native source family as the graph provider. The evidence contract therefore marks exact graph-resolved targets explicitly. The shared ranker uses that marker to reserve linked evidence separately from direct graph matches. This prevents the per-source budget from dropping a valid graph-linked knowledge target.

These fixtures are synthetic and deterministic. They do not establish real-world relevance, multilingual performance, real-vault behavior, or physical-device performance.

## Current limitations

The benchmark and ranking contract do not measure semantic embeddings or a persistent vector index. Graph-linked exact lookups are production retrieval, but they do not provide multi-hop traversal, automatic link repair, or semantic vector search. The reference ranker remains test-only. The integration does not measure real-world relevance, multilingual behavior, or physical-device performance.

## Next evaluation expansion

1. Add a privacy-safe, user-reviewed evaluation set before comparing semantic models.
2. Compare lexical-only and hybrid ranking with per-query metrics and resource measurements.
3. Add persistent indexing only after source revision, invalidation, authorization, and deletion tests pass.
