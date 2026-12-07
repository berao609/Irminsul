# Irminsul Codex — Genshin Impact Legacy Archive

**Archive status:** Historical snapshot; not the active Irminsul product.
**Preserved baseline:** [`archive/genshin-codex-final-baseline-2026-12-04`](https://github.com/berao609/Irminsul/tree/archive/genshin-codex-final-baseline-2026-12-04)
**Exact baseline commit:** [`8fc54f4f28b8d3174224315e06cf421bb103a417`](https://github.com/berao609/Irminsul/commit/8fc54f4f28b8d3174224315e06cf421bb103a417)

## Why this archive exists

Before Irminsul became an Android-first personal AI system, it was **Irminsul Codex**: an unofficial Android companion for Genshin Impact account analysis and progression planning. This archive preserves that product identity, its implemented application, its design references, and its development record so the project owner can revisit that era.

This is a historical record, not a roadmap. Nothing here reactivates Genshin Impact features, dependencies, datasets, UI requirements, or product assumptions in the current application.

## What is preserved

The Git baseline above is the complete source snapshot. Browse it at the exact commit to inspect the original application, tests, build configuration, reference captures, and documentation. The archive branch is retained as a convenient named reference; the commit SHA is the authoritative immutable identifier.

- [Product identity and purpose](PRODUCT_IDENTITY.md)
- [Feature and architecture snapshot](FEATURES_AND_ARCHITECTURE.md)
- [Development history and verification record](DEVELOPMENT_HISTORY.md)
- [Original README](https://github.com/berao609/Irminsul/blob/8fc54f4f28b8d3174224315e06cf421bb103a417/README.md)
- [Original product specification](https://github.com/berao609/Irminsul/blob/8fc54f4f28b8d3174224315e06cf421bb103a417/docs/SPECS.md)
- [Original progress milestones](https://github.com/berao609/Irminsul/blob/8fc54f4f28b8d3174224315e06cf421bb103a417/docs/PROGRESS_MILESTONES.md)
- [Original UI design instructions](https://github.com/berao609/Irminsul/blob/8fc54f4f28b8d3174224315e06cf421bb103a417/docs/Irminsul%20Codex%20UI%20Design%20Instructions.md)
- [Original HoYoLAB reference evidence](https://github.com/berao609/Irminsul/blob/8fc54f4f28b8d3174224315e06cf421bb103a417/docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md)

## Preservation and safety rules

1. Treat the baseline as read-only history. Do not develop the current Irminsul product from this snapshot.
2. Do not merge the legacy branch back into `main` or copy its product code into the active application.
3. The historical tree contains a legacy account-data export. It is deliberately not copied into this archive directory or linked directly here. Treat the original snapshot as sensitive personal data; do not redistribute it or use it as a fixture.
4. The old product's dependencies, game datasets, third-party reference material, and trademarks remain subject to their original licenses and terms. Preservation does not grant new redistribution rights.
5. If a historical implementation detail is needed for research, cite the exact baseline commit and distinguish it from current Irminsul behavior.

The current product authority remains the root `AGENTS.md`, `README.md`, `docs/SPECS.md`, and `docs/PROGRESS_MILESTONES.md`.
