# Historical Product Identity — Irminsul Codex

## Name and purpose

**Product name:** Irminsul Codex  
**Positioning:** An Android companion for Genshin Impact account analysis and progression planning.

Irminsul Codex retrieved supported HoYoLAB account data, persisted account snapshots locally, and applied deterministic analysis to help a player understand account development, identify gaps, and plan progression. Account synchronization supplied the information; the intended value was the account intelligence built on top of it. JSON export was optional, and AI was intended to explain verified account information rather than replace deterministic calculations.

## Product principles at that time

- Account-first analysis rather than a generic game database browser.
- Local persistence and access to cached snapshots when refresh failed.
- Explicit distinction between fresh, stale, missing, unavailable, and failed data.
- Deterministic calculations and evidence-backed recommendations.
- AI as an explanatory assistant grounded in account context, not an authority for game calculations.
- Optional external AI configuration and consent.
- Native Android experience, with Kotlin and Jetpack Compose as the implementation baseline.
- HoYoLAB visual references as the dominant design direction during the final UI modernization.

## Intended player questions

The product aimed to help answer:
- What should I invest in next?
- Which owned characters and weapons need development?
- Which account gaps matter?
- What should I farm and prioritize?
- How should I allocate Resin and other resources?
- How has my account changed?
- Why is a recommendation being made?

These describe the historical product vision, not verified completion of every capability. See the original specification and milestone record at the preserved baseline commit for the exact status and qualifications.
