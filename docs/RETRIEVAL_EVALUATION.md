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

## Current limitations

The first benchmark measures only the shared lexical matcher. The structured controls use a small test-only reference ranker. Neither executes Room repositories, the vault provider, the shared retrieval coordinator, or Assistant prompt compilation. They do not measure real-world relevance, semantic quality, multilingual behavior, or physical-device performance.

## Next evaluation expansion

1. Add multi-source ranking cases and adapter-level tests using the same labels where practical.
2. Add a privacy-safe, user-reviewed evaluation set before comparing semantic models.
3. Compare lexical-only and hybrid ranking with per-query metrics and resource measurements.
4. Add persistent indexing only after source revision, invalidation, authorization, and deletion tests pass.
