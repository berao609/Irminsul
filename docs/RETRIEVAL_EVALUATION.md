# Retrieval Evaluation Baseline

## Purpose

This document defines a repeatable evaluation baseline for local retrieval. It provides a fixed corpus, query set, relevance labels, and ranking metrics. It does not claim that synthetic results predict user-vault quality.

## Current baseline

The test suite evaluates the shared lexical text matcher against a small synthetic corpus. The fixture covers six direct lexical queries and two paraphrased queries.

The paraphrased cases are deliberate negative controls:
- "transport procurement" targets a note that uses "automobile acquisition".
- "schedule adjustment" targets a note that uses "move appointment".

The lexical matcher is expected to miss these cases. The benchmark records this limitation. It does not change production retrieval behavior.

## Metrics

The baseline calculates these metrics at a fixed cutoff of five results:

- **Precision@5:** relevant results divided by five.
- **Recall@5:** retrieved relevant results divided by all relevant results for the query.
- **Mean reciprocal rank (MRR):** average reciprocal rank of the first relevant result.
- **Normalized discounted cumulative gain (nDCG@5):** ranking quality with logarithmic rank discount.

The synthetic baseline currently expects:
- Precision@5: 0.15
- Recall@5: 0.75
- MRR: 0.75
- nDCG@5: 0.75

These values are regression fixtures for the current eight-query set. They are not product quality targets.

## Evaluation rules

- Keep corpus documents synthetic. Never commit private vault content or personal records.
- Keep relevance labels explicit and reviewable.
- Include exact-match, metadata-like, paraphrased, ambiguous, temporal, and multi-source cases as the benchmark grows.
- Report per-query failures. Aggregate metrics must not hide a failed query.
- Compare candidate rankers against the same corpus, queries, labels, and cutoff.
- Do not select an embedding model or vector store from this synthetic benchmark alone.
- Measure indexing cost, storage growth, latency, memory use, rebuild time, invalidation, and deletion behavior before adding a persistent semantic index.
- A semantic candidate must preserve source authorization, per-turn consent, source revision, provenance, and deletion propagation.

## Current limitations

This first benchmark measures only `RetrievalTextMatcher`. It does not execute Room repositories, the vault provider, the shared retrieval coordinator, or Assistant prompt compilation. It does not measure real-world relevance, semantic quality, multilingual behavior, or physical-device performance.

## Next evaluation expansion

1. Add synthetic cases for temporal validity, ambiguous names, aliases, metadata weighting, and graph-neighbor relevance.
2. Add adapter-level tests for each source using the same labelled cases where practical.
3. Build a privacy-safe, user-reviewed evaluation set before comparing semantic models.
4. Compare lexical-only and hybrid ranking with per-query metrics and resource measurements.
5. Add persistent indexing only after source revision, invalidation, authorization, and deletion tests pass.
