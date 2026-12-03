# Irminsul Codex

**An Android companion for Genshin Impact account analysis and progression planning.**

Irminsul Codex retrieves supported HoYoLAB account data, stores account snapshots locally, and uses deterministic rules to explain account state. Its long-term goal is to help players decide what to develop, what to farm, and where their account has meaningful gaps.

Account synchronization supports the product. JSON export is optional. AI is intended to explain and explore verified account information, not replace deterministic calculations.

## Current application

### Available features

- **HoYoLAB account access:** embedded sign-in, credential management, and account UID/server settings.
- **Home:** account identity, profile information, latest saved snapshot summary, Daily Note, Resin and Parametric Transformer status, and a Visual Dashboard.
- **Account data:** selected account sections, Battle Chronicle data, and local Room snapshot persistence with startup restoration.
- **Visuals:** character roster and detail views, equipment/stat information, account analysis, recommendations, account gaps, and data-quality summaries.
- **Battle Chronicle:** World Exploration, Spiral Abyss, Imaginarium Theater, and source-supported Stygian Onslaught summaries/details.
- **Tools:** character and weapon material planning, plus a four-character lineup selection sandbox.
- **Optional JSON export:** versioned selected-section account data saved through Android's document picker.
- **AI entry point:** a chat-style bottom sheet shell. Account settings supports an OpenAI-compatible endpoint/model, a Keystore-protected API key, and explicit data-use consent. AI responses remain inactive until the provider transport and chat workflow are implemented.

The current implementation uses four equal Home, Visuals, Tools, and Account navigation items. The AI sheet is opened from contextual app-bar actions on ordinary screens. Enhancement Calculator, the expanded character roster, World Exploration, Spiral Abyss, Imaginarium Theater, Stygian Onslaught, and Character Details use full-screen layouts with only an upper-left Back action; the bottom navigation and AI action are hidden. The shell uses a saveable independent-stack navigation model. Phase 2 of the HoYoLAB Experience Modernization has completed its shared-shell reconstruction and automated accessibility/navigation checks. Appearance preferences and Light/Dark/time-adaptive behavior remain Phase 5 work.

### Important behavior

- Account analysis uses normalized local data and deterministic application logic.
- Cached snapshots remain available when refresh fails.
- Section availability, stale data, missing data, and failures must remain distinct.
- Character and weapon material previews use candidate game data. They are not approved production cost records.
- The lineup sandbox records character selection only. It does not calculate combat synergy, damage, rotations, or team rankings.
- Character Showcase sorts 5-star characters before 4-star characters, then by level descending, then newest-first release chronology. It has no rarity filter or user-controlled sorting controls.

## Planned capabilities

The product direction includes deeper account analytics, account-relative investment recommendations, trusted game-knowledge integration, farming and Resin optimization, pull evaluation, progression history, proactive next-step guidance, active BYOAI, and the full Account Command Center with relationship exploration.

These are goals, not claims of implementation. See [docs/SPECS.md](docs/SPECS.md) for product and architecture decisions and [docs/PROGRESS_MILESTONES.md](docs/PROGRESS_MILESTONES.md) for verified progress.

## Technology

| Area | Technology |
|---|---|
| Platform | Android |
| Current language and UI | Kotlin, Jetpack Compose, Material 3 (current baseline; subject to evidence-based review during whole-app modernization) |
| Networking | OkHttp |
| Asynchronous work | Kotlin Coroutines |
| Local persistence | Room |
| Credential protection | AES-GCM with Android Keystore |
| Build and CI | Gradle Wrapper, GitHub Actions |

### Current build versions

| Component | Version |
|---|---|
| Android Gradle Plugin | 9.3.1 |
| Kotlin | 2.4.21 |
| Compose BOM | 2026.11.01 |
| KSP | 2.3.12 |
| Compile SDK | 37.1 |
| Target SDK | 36 |
| Minimum SDK | 26 |
| Gradle Wrapper | 9.7.0 |
| JDK | 17 |

## Build and run

### Requirements

- Android Studio.
- Android SDK Platform 37.1.
- JDK 17.
- Android device or emulator running API 26 or later.

The repository includes the Gradle Wrapper. Do not install a separate Gradle distribution.

### Build a Debug APK

From the repository root:

```bash
./gradlew assembleDebug
```

APK output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

To run the app, open the repository in Android Studio, sync Gradle, connect a device or start an emulator, and run the `app` configuration.

## Versioning and releases

The official version is stored in root `version.properties`:

- `VERSION_NAME`: user-facing version.
- `VERSION_CODE`: increasing Android version code.

Debug CI builds receive unique development versions. Debug builds use a persistent Debug signing key. Official Release builds use a separate Release key and the exact values in `version.properties`. Switching between Debug and Release requires uninstalling the current app first.

See [RELEASE_PROCESS.md](RELEASE_PROCESS.md) for signing, secrets, versioning, and release requirements. Do not create release tags or publish releases without explicit authorization.

## Account data and privacy

The app stores account snapshots locally in Room. Raw account data and credentials are different data classes:

- HoYoLAB credentials are protected with Android Keystore-backed encryption.
- Credentials must not appear in logs, exports, source control, or AI prompts.
- AI provider API keys are encrypted with Android Keystore. Provider configuration and consent are stored separately from the credential.
- Account JSON export is optional and includes selected supported sections. It is not a complete raw HoYoLAB API archive.
- AI context, when implemented, must contain only the minimum relevant account facts and deterministic results. Sending account context to an external provider requires user configuration and consent.
- No mandatory Irminsul Codex cloud backend is part of the current architecture.

Review [AGENTS.md](AGENTS.md) for current security and engineering requirements.

## Project documentation

| Document | Purpose |
|---|---|
| [AGENTS.md](AGENTS.md) | Repository identity, engineering rules, security, testing, and workflow |
| [docs/SPECS.md](docs/SPECS.md) | Product direction, architecture, and domain contracts |
| [docs/PROGRESS_MILESTONES.md](docs/PROGRESS_MILESTONES.md) | Consolidated development history, verification, and active work |
| [docs/Irminsul Codex UI Design Instructions.md](docs/Irminsul%20Codex%20UI%20Design%20Instructions.md) | Whole-app HoYoLAB Experience Modernization design authority and phases |
| [docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md](docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md) | HoYoLAB reference captures and token evidence |
| [RELEASE_PROCESS.md](RELEASE_PROCESS.md) | Signing and release procedure |

## Current limitations

- Account data coverage depends on the fields and endpoints currently supported by HoYoLAB.
- External game-knowledge collection and trusted community-guide ingestion are not implemented.
- Candidate progression data is incomplete and is not approved for production-trusted cost calculations.
- The AI sheet remains a UI shell. Provider configuration and consent are available, but no external AI requests or responses are active yet.
- The full Account Command Center, relationship explorer, historical analytics, farming intelligence, and pull intelligence remain planned.
- Automated Compose UI coverage is incomplete. CI and emulator results do not establish physical-device acceptance.

## Contributing

Keep changes focused and maintainable. Treat Kotlin/Compose as the current baseline; follow the approved whole-app modernization decision when evidence justifies a different implementation approach. Read [AGENTS.md](AGENTS.md) before modifying the repository. Record meaningful implementation and verification outcomes in [docs/PROGRESS_MILESTONES.md](docs/PROGRESS_MILESTONES.md); do not create a milestone for every commit or CI attempt.

## Disclaimer

Irminsul Codex is an independent, unofficial fan-made application. It is not affiliated with or endorsed by HoYoverse. Genshin Impact and related game content are trademarks and property of their respective owners.

## License

See [LICENSE](LICENSE) for the repository license.
