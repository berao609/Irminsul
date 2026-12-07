# Historical Feature and Architecture Snapshot

This document summarizes the application described by the preserved baseline README. The exact source and tests at commit `8fc54f4f28b8d3174224315e06cf421bb103a417` take precedence over this summary.

## Application features recorded in the baseline

- **HoYoLAB account access:** embedded sign-in, credential management, and account UID/server settings.
- **Home:** account identity, profile information, latest saved snapshot summary, Daily Note, Resin and Parametric Transformer status, and a Visual Dashboard.
- **Account data:** selected account sections, Battle Chronicle data, and local Room snapshot persistence with startup restoration.
- **Visuals:** character roster and detail views, equipment/stat information, account analysis, recommendations, account gaps, and data-quality summaries.
- **Battle Chronicle:** World Exploration, Spiral Abyss, Imaginarium Theater, and source-supported Stygian Onslaught summaries/details.
- **Tools:** character and weapon material planning, plus a four-character lineup selection sandbox.
- **Optional JSON export:** versioned selected-section account data saved through Android's document picker.
- **AI entry point:** chat-style bottom-sheet shell and configurable OpenAI-compatible provider settings with a Keystore-protected API key and explicit data-use consent. The baseline README explicitly described AI responses as inactive pending provider transport and chat workflow implementation.

The final recorded shell used Home, Visuals, Tools, and Account navigation. Full-screen tools and expanded Chronicle/roster views hid bottom navigation and the AI action. The HoYoLAB Experience Modernization was delivered in phases; consult the original UI design instructions and milestone history for exact scope and acceptance.

## Technology and structure

| Area | Historical implementation |
|---|---|
| Platform | Android |
| Language and UI | Kotlin, Jetpack Compose, Material 3 |
| Networking | OkHttp |
| Asynchronous work | Kotlin Coroutines |
| Local persistence | Room |
| Credential protection | AES-GCM with Android Keystore |
| Build and CI | Gradle Wrapper, GitHub Actions |

The original README recorded Android Gradle Plugin 9.3.1, Kotlin 2.4.21, Compose BOM 2026.11.01, KSP 2.3.12, Compile SDK 37.1, Target SDK 36, Minimum SDK 26, Gradle 9.7.0, and JDK 17. These are historical values, not current build requirements.

## Explicit limitations in the final recorded README

- Account coverage depended on the supported HoYoLAB fields and endpoints.
- External game-knowledge collection and trusted community-guide ingestion were not implemented.
- Candidate progression data was incomplete and not approved for production-trusted cost calculations.
- The AI sheet remained a UI shell; no external AI requests or responses were active.
- Full Account Command Center, relationship explorer, historical analytics, farming intelligence, and pull intelligence remained planned.
- Automated Compose UI coverage was incomplete, and CI/emulator results did not establish physical-device acceptance.

## Source and design material

The preserved Git baseline includes the original application source, tests, bundled reference material, and design captures. Browse the [complete baseline tree](https://github.com/berao609/Irminsul/tree/8fc54f4f28b8d3174224315e06cf421bb103a417) rather than copying individual legacy assets into the active product.
