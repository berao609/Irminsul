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

Assistant requests one retrieval response for the exact set of sources enabled by the user's independent per-turn consent controls. The response is partitioned into the matching context sections after ranking. Each evidence item retains source provenance, evidence state, temporal fields, method, and source payload. Context records both global and source-local rank. Optional read-only memory and knowledge tools remain separately consent-gated and are only available when their legacy tool path is selected.

## Cross-source graph evidence

Knowledge entities can retain stable references to records in memory, the knowledge graph, projects/tasks, conversations, imported documents, and the Markdown vault. References and revisions are stored inside the encrypted entity payload; no source content is copied into the graph. Existing version-1 encrypted entities remain readable and default to no source references. New entity payloads use version 2.

When knowledge-graph retrieval is enabled, the graph adapter receives the complete set of source families already authorized for that turn. It emits source-reference evidence only for those enabled families. Other adapters still receive only their own source family. References remain graph evidence; they do not independently authorize or fetch target content. The target source must still pass its own retrieval and consent checks.

Reference traversal is bounded to eight references per entity and 40 reference candidates per query. It follows only direct matches and the existing one-hop trusted relationship expansion. Inferred, disputed, and superseded evidence remains excluded unless the user explicitly enables unverified evidence.

## Current limitations

The benchmark and ranking contract do not measure semantic embeddings or a persistent vector index. Cross-source graph evidence currently exposes stable source locators and revisions; it does not dereference those links into additional target-source content. The reference ranker remains test-only. The integration does not measure real-world relevance, multilingual behavior, or physical-device performance.

## Next evaluation expansion

1. Add bounded target-record dereferencing for graph references, with source-level consent, exact ID lookup, revision validation, and deletion behavior.
2. Add adapter-level and end-to-end tests using the same labels where practical.
3. Add a privacy-safe, user-reviewed evaluation set before comparing semantic models.
4. Compare lexical-only and hybrid ranking with per-query metrics and resource measurements.
5. Add persistent indexing only after source revision, invalidation, authorization, and deletion tests pass.
