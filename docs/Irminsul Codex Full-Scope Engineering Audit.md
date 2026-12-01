# Irminsul Codex — Complete Full-Scope Engineering, Security, Reliability & Architecture Audit Report (Part 1 & Part 2)

* **Target Repository:** `berao609/Irminsul-codex`
* **Branch:** `main`
* **Commit SHA:** `7022bfc43b883aa08856e8779c918922e85e1f96`
* **Audit Mode:** Read-only, evidence-driven static source & infrastructure audit (Pass 1 + Pass 2 combined, 1:1 lossless archive)

> **Historical snapshot:** This report records the repository at baseline commit `7022bfc43b883aa08856e8779c918922e85e1f96`. Later milestones and merged pull requests supersede its implementation and remediation status. This report is not the active backlog. Use `docs/PROGRESS_MILESTONES.md` and the currently active plan for current work. Revalidate any historical finding against the current source before acting on it.

---

# PART 1 — Irminsul Codex — Full-Scope Engineering, Security, Reliability & Architecture Audit (Pass 1)

---

## A. Executive Assessment

**Overall Engineering Condition:** **Suitable for continued development with restrictions** — **not** ready for broader production release.

Irminsul Codex exhibits unusually disciplined domain modeling for an early-stage Android application: the core `DataValue` availability taxonomy, deterministic build/stat/upgrade calculators, chunked Room snapshot storage, and AES-GCM Android Keystore credential encryption demonstrate strong engineering intent. However, full-source inspection uncovered **confirmed release-blocking build failures, exploitable WebView and HTTP redirect security weaknesses, silent data-corruption bugs in the HoYoLAB export and knowledge-validation pipelines, unbounded SQLite storage growth, and a broken CI test-trigger rule that silently skips instrumentation tests on `main`**.

**Most Serious Findings & Risk Profile:**
* **Release Delivery Broken (`F-001`, CRITICAL):** `.github/workflows/release.yml` configures Gradle `8.14.8` and omits the Android `37.1` SDK platform installation required by `app/build.gradle.kts` (`compileSdk 37.1`), guaranteeing tagged official releases fail to build.
* **Silent Roster Wipe on Batch Failure (`F-002`, HIGH):** When `character/list` succeeds but every `character/detail` batch fails, `HoYoLabClient` emits `characters` as `partial` with an empty `[]` array, which `AccountExportMapper` maps to `DataValue.Available(emptyList())` rather than `DataValue.Failed`.
* **WebView Auth & Session Exposure (`F-003`, HIGH):** `HoYoLabLoginDialog` allows unrestricted WebView navigation (`shouldOverrideUrlLoading = false`), enables third-party cookies, leaves `allowContentAccess` (and `allowFileAccess` on API 26–29) enabled, never wipes `WebStorage` (`domStorageEnabled = true`), races `CookieManager.flush()` against asynchronous `removeAllCookies(null)`, and skips cleanup in `onRelease`.
* **HTTP Cookie Leakage on Redirect & Query Injection (`F-004`, HIGH):** `HoYoLabClient`'s `OkHttpClient` follows redirects by default while attaching raw `Cookie` headers manually (which OkHttp does not strip on cross-host redirects), and interpolates unvalidated/unencoded `uid`, `server`, and `ltuid` values directly into URL query strings.
* **CI Instrumentation Gate Silently Bypassed on `main` (`F-005`, HIGH):** `.github/workflows/build.yml` diffs `git merge-base origin/main $GITHUB_SHA` against `$GITHUB_SHA`. On `main` pushes, both resolve to the same commit, producing an empty diff and skipping all Room and security `androidTest` suites; changes to `HoYoLabCredentialStore.kt` are also omitted from the trigger paths.
* **Inverted Governance Validation & Broken Stat Classification (`F-006`, `F-007`, `F-008`, HIGH/MEDIUM):** Three knowledge validators reject any record reviewed *after* retrieval (`reviewedAt.isAfter(retrievedAt)`), `StatPropertyCatalog` misclassifies standard HoYoLAB English stat names (`Energy Recharge`, `Elemental Mastery`, elemental DMG bonuses) as `CONFLICT`, and `AccountExportMapper` permanently leaves section freshness `UNKNOWN`, causing a permanent false data-confidence warning on every analysis.
* **Unbounded Persistence Growth & Missing Data Deletion (`F-009`, HIGH):** Every refresh appends an immutable ~2 MB chunked JSON snapshot with no pruning, retention limit, or `DELETE` DAO queries, while `getHistory()` materializes and parses all snapshots in memory simultaneously.

**Audit Scope Qualification:** Complete verification of the repository could not be declared because 29 of 129 first-party Kotlin production files (in `presentation/` including `AccountViewModel.kt` and `CodexScreen.kt`), 17 unit test files, `gradle/libs.versions.toml`, `proguard-rules.pro`, `version.properties`, and runtime Gradle/CI execution were inaccessible in this inspection environment. Section B and the Completeness Gate document every excluded file and verification gap explicitly.

---

## B. Repository and Source Coverage

### Verified Repository Identity & Forensics
* **Repository:** `berao609/Irminsul-codex`
* **Default & Verified Branch:** `main`
* **Latest Commit SHA:** `7022bfc43b883aa08856e8779c918922e85e1f96` (`docs: record approved UI revamp batch 10`)
* **Working Tree Status:** Clean (`## main`)
* **Recent History Highlights:** PR #18 (`3767c0c`, Batch 9 consolidation onto `main`), `a87e628` (Room v2-to-v3 migration tests), `e3508fb` (Batch 8 private account data fetching), `3a28d71`–`7022bfc` (HoYoLAB token extraction audit & Batch 10 scope docs), plus interleaved `vault backup:` commits (`6317f2c`, `85df3cc`).
* **Total Archive Entries:** 326 entries (12,783,050 bytes uncompressed).

### Source Inventory & Audit Coverage Matrix

| Area / Classification | Total Files | Inspected (Full) | Inspected (Partial) | Excluded (Access Limitation) | Objective Coverage |
|---|---:|---:|---:|---:|---:|
| **Production:** App entry (`MainActivity.kt`) | 1 | 1 | 0 | 0 | 100.0% |
| **Production:** Security (`integration/security/`) | 1 | 1 | 0 | 0 | 100.0% |
| **Production:** Login UI (`ui/`) | 1 | 1 | 0 | 0 | 100.0% |
| **Production:** HoYoLAB API (`api/`) | 8 | 8 | 0 | 0 | 100.0% |
| **Production:** Data layer (`data/catalogue`, `export`, `local`, `mapper`, `repository`) | 32 | 32 | 0 | 0 | 100.0% |
| **Production:** Domain layer (`domain/analysis`, `model`, `repository`, `validation`) | 43 | 43 | 0 | 0 | 100.0% |
| **Production:** Presentation (`presentation/` & `viewmodel/`) | 43 | 13 | 1 | 29 | 30.2% full (32.6% incl. partial) |
| **Total Production Kotlin Source** | **129** | **99** | **1** | **29** | **76.7% full (77.5% incl. partial)** |
| **Test Source:** Instrumentation (`app/src/androidTest/`) | 4 | 4 | 0 | 0 | 100.0% |
| **Test Source:** JVM Unit (`app/src/test/`) | 67 | 50 | 1 | 16 | 74.6% full (76.1% incl. partial) |
| **Build & CI Infrastructure:** Workflows, Gradle, Manifest, Room Schemas | 14 | 8 | 0 | 6 | 57.1% |
| **Documentation:** Root docs & `docs/` (incl. HTML/CSS extracts & JSON dump) | 30 | 7 | 0 | 23 | 23.3% |
| **Bundled Assets:** `app/src/main/assets/genshin_db/` | 19 | 0 | 0 | 19 | 0.0% (metadata only) |
| **Workspace/Hidden:** `.obsidian/`, `.git/` | — | 0 | 0 | All | 0.0% (presence verified) |

### Explicitly Excluded Areas & Reasons
1. **Truncated Presentation & ViewModel Source (29 full files + lines 222–613 of `ChronicleSections.kt`):** `AccountViewModel.kt`, `CodexScreen.kt`, `EnhancementCalculatorSection.kt`, `MaterialsPlannerSection.kt`, `VisualsSection.kt`, `WeaponEnhancementCalculatorSection.kt`, `WeaponPassiveLookup.kt`, `WeaponShowcaseSection.kt`, `HomeDailyNoteSection.kt`, `HomeAccountOverviewSection.kt`, `HomeSection.kt`, `LineupSimulatorSection.kt`, `VisualDashboardSection.kt`, `DashboardMetrics.kt`, `ToolsSection.kt`, `InitialSignInSection.kt`, `ScreenFeedbackSections.kt`, `CodexAppTheme.kt`, `CodexBottomNavigationBar.kt`, `CodexDesignTokens.kt`, `CodexScreenHeader.kt`, `CodexSystemBars.kt`, `CodexThemeColors.kt`, `HoYoLabTokens.kt`, `GameDescriptionFormatter.kt`, `VisualsDestination.kt`, `EnhancementCatalogueReleaseOrder.kt`, `WeaponRosterRules.kt`, and `WheelNumberPicker.kt` were omitted by the source bundle truncation limit.
2. **Truncated Unit Tests (16 full files + tail of `UpgradeCostRecordValidatorTest.kt`):** All 10 files under `app/src/test/.../presentation/` (including `AccountViewModelTest.kt`) and all 6 files under `app/src/test/.../domain/validation/`.
3. **Unbundled Build/Config/Doc Files:** `gradle/libs.versions.toml`, root `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `version.properties`, `proguard-rules.pro`, `LICENSE`, `docs/PROGRESS_MILESTONES.md`, `docs/CODEBASE_OPTIMIZATION_AUDIT.md`, `docs/genshin_865157206.json`, `docs/Irminsul Codex UI Design Instructions.md`, `docs/HOYOLAB_SOURCE_EXTRACTION_AUDIT.md`, and bundled `app/src/main/assets/genshin_db/*` payloads.
4. **Dynamic Execution & Live GitHub CI API:** No shell/JVM/Android SDK runtime or GitHub Actions API access is available in this environment; unit tests, `assembleDebug`, static analyzers, and live workflow run numbers could not be executed or queried directly.

---

## C. Specialist Audit Results

### 1. Security & Privacy (OWASP MASVS)

#### `F-003` — [HIGH] Confirmed Security Vulnerability — Unhardened WebView Authentication Surface & Incomplete Session Cleanup
* **Location:** `app/src/main/java/com/irminsul/codex/ui/HoYoLabLoginDialog.kt` (`HoYoLabLoginDialog`, `wipeWebView`, `checkAndExtractCookies`, lines 31–74, 125–178).
* **Technical Evidence:**
  * `shouldOverrideUrlLoading` (lines 145–148) unconditionally returns `false` with no scheme (`https://`) or host allowlist.
  * `settings.allowContentAccess` (defaults to `true` on all Android APIs), `settings.allowFileAccess` (defaults to `true` on API 26–29; `minSdk = 26`), and `settings.mixedContentMode` are left unhardened while `javaScriptEnabled = true` and `domStorageEnabled = true` (lines 138–141).
  * `cm.setAcceptThirdPartyCookies(this, true)` (line 136) exposes third-party cookies across arbitrary navigations.
  * `wipeWebView` (lines 33–42) passes `null` as the callback to `cm.removeAllCookies(null)` and calls `cm.flush()` immediately, creating a race where `flush()` runs before async removal completes. It never calls `WebStorage.getInstance().deleteAllData()`, leaving DOM `localStorage`/`IndexedDB` session artifacts on disk.
  * `AndroidView.onRelease` (lines 176–178) calls `view.destroy()` without calling `wipeWebView(view)`, `stopLoading()`, or clearing `webViewRef`.
* **Root Cause:** WebView was configured for functional login convenience without applying OWASP MASVS-PLATFORM-2 / MASVS-AUTH hardening or lifecycle-safe async cleanup.
* **Reproduction / Verification:** Open `HoYoLabLoginDialog`, follow any outbound link or redirect (e.g., social login/help link) to observe unrestricted navigation; dismiss via system configuration change / parent state removal and inspect app `app_webview/Default/Local Storage` and `Cookies` SQLite databases.
* **Impact:** Untrusted navigation or malicious redirect inside the login WebView can access `content://` (or `file://` on Android 8–10), execute mixed content, or intercept authentication context; residual DOM storage and unrushed cookies persist after sign-in/dismissal.
* **Recommended Correction:** Enforce an HTTPS-only host allowlist in `shouldOverrideUrlLoading` (HoYoLAB/HoYoverse login domains + explicitly required OAuth hosts, blocking `file://`, `content://`, `http://`, `javascript:`); explicitly set `allowFileAccess = false`, `allowContentAccess = false`, `mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW`; call `cm.flush()` inside `removeAllCookies { cm.flush() }`; invoke `WebStorage.getInstance().deleteAllData()`; call `stopLoading()` + `wipeWebView(view)` + `webViewRef = null` inside `DisposableEffect`/`onRelease`; validate extracted `ltuid_v2`/`ltoken_v2` against control characters (`\r`, `\n`).
* **Required Regression Tests:** Unit test URL allowlist/scheme validator (blocking `http://`, `file://`, `content://`, unknown hosts); instrumentation test verifying cookie + `WebStorage` cleanup on dismiss and release.
* **Related Findings:** `F-010`, `F-011`.

#### `F-004` — [HIGH] Confirmed Security Vulnerability — Authenticated `Cookie` Forwarding on HTTP Redirects & Unencoded Query Parameter Interpolation
* **Location:** `app/src/main/java/com/irminsul/codex/api/HoYoLabClient.kt` (`client`, `baseRequestBuilder`, `fetchGenshinUid`, `fetchAccountProfile`, `fetchDailyNote`, `exportFullAccountJson`, lines 61–64, 100–110, 208, 245, 270, 293, 327) and `app/src/main/java/com/irminsul/codex/api/BattleChronicleCollector.kt` (`collect`, lines 92, 98, 104, 110).
* **Technical Evidence:**
  * `OkHttpClient.Builder()` does not disable `followRedirects(false)` or `followSslRedirects(false)`, while `baseRequestBuilder` attaches `Cookie` manually via `.addHeader("Cookie", cookie.trim())` (line 109). Unlike `Authorization`, OkHttp does not automatically strip manual `Cookie` headers across cross-origin redirects.
  * `uid`, `server`, and cookie-extracted `ltuid`/`hoyolabUid` are concatenated raw into URL templates (`"$RECORD_CARD_URL?uid=$ltuid"`, `"$API_BASE/dailyNote?server=$server&role_id=$cleanUid"`) with no `HttpUrl.Builder.addQueryParameter(...)` encoding or numeric format validation.
* **Root Cause:** Raw string URL construction and reliance on OkHttp defaults for authenticated requests.
* **Reproduction / Verification:** Test with `MockWebServer` returning `302 Found` pointing to a second mock host and assert the `Cookie` header is forwarded; pass `ltuid_v2=123&injected=1` in a cookie and inspect the outbound request query parameters.
* **Impact:** Any redirect (compromised endpoint, CDN misconfiguration, or proxy) leaks `ltuid_v2` and `ltoken_v2` to third-party hosts; malformed UID/cookie values enable query-parameter injection or throw `IllegalArgumentException` in OkHttp.
* **Recommended Correction:** Set `.followRedirects(false).followSslRedirects(false)` on the authenticated `OkHttpClient`; build all URLs with `HttpUrl.Builder().addQueryParameter(...)`; validate `uid` and `ltuid` match `^\d+$` and `server` is from an explicit allowlist (`os_asia`, `os_usa`, `os_euro`, `os_cht`).
* **Required Regression Tests:** `MockWebServer` tests verifying 3xx responses do not follow redirects or leak `Cookie` headers, and query-injection strings are rejected or safely encoded.
* **Related Findings:** `F-018`.

#### `F-010` — [MEDIUM] Confirmed Security Weakness — Credential Store Async Write / Keystore Deletion Race & Key Lifecycle Defects
* **Location:** `app/src/main/java/com/irminsul/codex/integration/security/HoYoLabCredentialStore.kt` (`getCookie`, `saveCookie`, `clearCookie`, `decrypt`, `getOrCreateKey`, lines 36–141).
* **Technical Evidence:**
  * `clearCookie()` (lines 72–84) calls asynchronous `preferences.edit()...apply()` and immediately deletes the Android Keystore key synchronously (`keyStore.deleteEntry(KEY_ALIAS)`). A process kill before `apply()` flushes leaves `cookie_encrypted` on disk without its decryption key (or leaves legacy plaintext `"cookie"`).
  * `saveCookie()` (line 64) uses `.apply()` during legacy plaintext migration (`getCookie()` line 50), risking incomplete plaintext removal on crash.
  * `getOrCreateKey()` (lines 122–141) is unsynchronized; concurrent first-run encryption calls can race and overwrite the newly generated key.
  * `decrypt()` (line 114) calls `getOrCreateKey()` instead of a read-only `getExistingKey()`, silently creating an orphan Keystore key whenever the original key is missing before failing with `AEADBadTagException`.
  * `KeyGenParameterSpec.Builder` (lines 131–139) does not explicitly call `.setKeySize(256)`.
  * `PREFERENCES_NAME = "irminsul_prefs"` (line 147) shares the same XML file as high-churn non-sensitive UI preferences (`theme_mode`, `character_plan_owned_*`).
* **Root Cause:** Mixing synchronous Keystore operations with asynchronous `SharedPreferences.apply()` in a shared preference file without locking.
* **Reproduction / Verification:** Call `decrypt()` after manually deleting `KEY_ALIAS` and assert a new key entry was unnecessarily created; inspect code paths for unsynchronized key creation and `apply()`.
* **Impact:** Crash-induced permanent credential-unlock errors, incomplete legacy plaintext erasure, and avoidable contention on the shared preferences XML file.
* **Recommended Correction:** Isolate encrypted credentials into a dedicated preference file (e.g., `irminsul_credentials_prefs`, keeping one-time migration from `irminsul_prefs`); synchronize key/credential operations on an internal lock; use `.commit()` (invoked off the main thread) for `saveCookie`/`clearCookie`; add `.setKeySize(256)`; split `getExistingKey()` from `getOrCreateKey()` so `decrypt()` fails fast without creating an orphan key.
* **Required Regression Tests:** Instrumentation tests verifying `decrypt()` does not create a key when `KEY_ALIAS` is absent, concurrent `saveCookie()` calls produce decryptable output, and `clearCookie()` commits removal before deleting the key.
* **Related Findings:** `F-003`, `F-011`.

#### `F-011` — [MEDIUM] Confirmed Security Weakness — Platform Hardening Gaps (Android 12+ D2D Transfer, Cleartext Policy, Unminified Release, Unvalidated Coil URIs)
* **Location:** `app/src/main/AndroidManifest.xml` (lines 6–19), `app/build.gradle.kts` (lines 59–60, 95–102), `app/src/main/java/com/irminsul/codex/presentation/ChroniclePresentationMapper.kt` (lines 502–503), `app/src/main/java/com/irminsul/codex/data/mapper/AccountExportMapper.kt` (lines 253, 263, 301, 338, 349).
* **Technical Evidence:**
  * `AndroidManifest.xml` sets `android:allowBackup="false"`, which does not block Device-to-Device (D2D) transfers on Android 12+ (`targetSdk = 36`); `android:dataExtractionRules` is absent.
  * No `android:networkSecurityConfig` is declared; on API 26–27 (`minSdk = 26`), cleartext HTTP is allowed by default.
  * `app/build.gradle.kts:96` sets `isMinifyEnabled = false` for `release` builds.
  * `ChroniclePresentationMapper.isHttpUrl()` explicitly accepts cleartext `http://` URLs; `AccountExportMapper` passes raw `icon`/`image` strings from untrusted JSON with zero URI-scheme validation into Compose Coil `SubcomposeAsyncImage(model = ...)` (where Coil supports `file://` and `content://` schemes).
* **Root Cause:** Missing manifest security descriptors, disabled R8 minification, and inconsistent URL validation across mappers (`AccountProfileParser` enforces `https://`, while `AccountExportMapper` and `ChroniclePresentationMapper` do not).
* **Reproduction / Verification:** Inspect `AndroidManifest.xml` and `app/build.gradle.kts`; inject `"icon": "file:///data/data/com.irminsul.codex/..."` or `"http://..."` into a fixture JSON and observe `AccountExportMapper` / `ChroniclePresentationMapper` retaining the URL verbatim.
* **Impact:** D2D transfers copy non-transferable encrypted credentials (breaking auth) and unencrypted Room snapshots; `http://` image requests expose metadata on API 26–27; untrusted JSON could reference local `file://`/`content://` URIs in Coil; unminified release APKs expose full class/method structure and inflate APK size.
* **Recommended Correction:** Add `res/xml/data_extraction_rules.xml` excluding credential preferences and Room DB from both cloud backup and D2D transfer; add `res/xml/network_security_config.xml` with `cleartextTrafficPermitted="false"`; enforce `https://` URL validation for all remote image URLs in `AccountExportMapper` and `ChroniclePresentationMapper`; enable R8 (`isMinifyEnabled = true`, `isShrinkResources = true`) with verified keep rules for Room/Compose/OkHttp.
* **Required Regression Tests:** Unit tests rejecting `http://`, `file://`, `content://`, and `javascript:` image URLs in `AccountExportMapper` and `ChroniclePresentationMapper`; release build + smoke test after enabling R8.
* **Related Findings:** `F-003`, `F-010`, `F-001`.

#### `F-020` — [MEDIUM] Confirmed Privacy & Governance Finding — Personal Account Export (`1.98 MB`), `.obsidian/` Vault State, and Unapproved Bundled Datasets Committed to `main`
* **Location:** `docs/genshin_865157206.json` (1,980,775 bytes), `.obsidian/`, `app/src/main/assets/genshin_db/*`, `app/src/main/java/com/irminsul/codex/data/catalogue/GenshinCharacterExperienceCurveCandidate.kt` (lines 7–19), `GenshinWeaponExperienceCurveCandidate.kt` (lines 7–18), `docs/SPECS.md` (lines 249, 1994–1998).
* **Technical Evidence:**
  * A real 1.98 MB personal Genshin Impact account export (`docs/genshin_865157206.json`) and `.obsidian/` workspace directory are committed in `main`, with `vault backup:` commits interleaved in Git history.
  * `docs/SPECS.md` Section 3.10 and Section 3.18 explicitly forbid bundling `genshin-db` datasets until upstream rights are cleared; however, 19 files under `app/src/main/assets/genshin_db/` are bundled into the APK, and two Kotlin source files carry CC BY-SA 3.0 ShareAlike wiki data inside an MIT-licensed repository while still marked `permissionState = PENDING_REVIEW`.
* **Root Cause:** Operational mixing of personal Obsidian vault sync, test fixtures, and app source control, plus shipping Batch 9 candidate datasets ahead of formal licensing/source-registry sign-off.
* **Impact:** Personal account metadata (UID, progression history) is exposed in repository history; CC BY-SA 3.0 ShareAlike compliance obligations apply to derivative works; repository bloat (~12.8 MB zip, ~6.5 MB in `docs/` CSS/HTML/JSON) slows clones and CI.
* **Recommended Correction:** Remove `docs/genshin_865157206.json` (replace with a minimal anonymized fixture in `app/src/test/resources/` if needed) and add `.obsidian/` to `.gitignore`; formally resolve the `genshin-db` / Fandom CC BY-SA 3.0 licensing decision in `docs/SPECS.md` and `LICENSE`/`NOTICE` (or separate attribution file) before any public release.
* **Required Regression Tests:** None (repository hygiene & legal/governance verification; inspect `docs/genshin_865157206.json` before deletion to confirm zero cookies/tokens were ever captured inside it).
* **Related Findings:** `F-021`.

---

### 2. Data Integrity & Account Retrieval Pipeline

#### `F-002` — [HIGH] Confirmed Defect — Total `character/detail` Batch Failure Masquerades as Valid Empty Roster (`DataValue.Available(emptyList())`)
* **Location:** `app/src/main/java/com/irminsul/codex/api/HoYoLabClient.kt` (`exportFullAccountJson`, lines 504–523), `app/src/main/java/com/irminsul/codex/api/AccountExportAssembler.kt` (lines 107–109), `app/src/main/java/com/irminsul/codex/data/mapper/AccountExportMapper.kt` (lines 50–61).
* **Technical Evidence:**
  * When `rosterResult.status == "success"` with non-empty `charIds`, if every `character/detail` batch fails (`detailedChars.length() == 0` and `detailFailures.isNotEmpty()`), line 511 executes `ExportSectionResult.partial(detailedChars, ...)` with an empty `JSONArray()`.
  * By contrast, `character_detail_source` (lines 469–487) checks `rawDetailBatches.length() > 0` first and emits `ExportSectionResult.failed(...)` when zero batches succeed.
  * In `AccountExportMapper.kt:53-61`, `characterMeta?.status` is `PARTIAL` (not `FAILED`) and `characterArray` is `[]` (not null), so `AccountSnapshot.characters` becomes `DataValue.Available(emptyList())`.
  * In `AccountExportAssembler.kt:107-109`, a `partial` section with `data = []` counts as `hasUsableSection = true`, preventing `overall_status = "failed"` even if every other section also failed.
* **Root Cause:** Missing `detailedChars.length() > 0` guard in the `sectionResults["characters"]` `when` expression.
* **Reproduction / Verification:** Mock `character/list` returning 8 IDs and `character/detail` returning HTTP 500 or `retcode = 1034`; verify `export_status.sections.characters.status == "partial"`, `characters == []`, and `AccountExportMapper.map(...).characters is DataValue.Available` with 0 items.
* **Impact:** Transient rate-limiting or mid-sync session expiry silently replaces a player's 67-character roster with a persisted snapshot reporting 0 owned characters, corrupting analysis and saved history.
* **Recommended Correction:** Add `detailedChars.length() == 0 && detailFailures.isNotEmpty() -> ExportSectionResult.failed(...)` before the `partial` branch in `HoYoLabClient.kt:504-523`; verify `AccountExportMapper` maps `PARTIAL` with empty array safely and does not lose `SectionStatus.PARTIAL`.
* **Required Regression Tests:** Unit test covering `character/list` success + 100% `character/detail` failure verifying `characters` status is `"failed"` and `AccountSnapshot.characters is DataValue.Failed`.
* **Related Findings:** `F-012`, `F-018`.

#### `F-012` — [MEDIUM] Confirmed Defect — Multi-Server Account Card Mismatch & Unpopulated `propertyMap` Ordering in `HoYoLabClient`
* **Location:** `app/src/main/java/com/irminsul/codex/api/HoYoLabClient.kt` (`fetchGenshinUid`, `exportFullAccountJson`, lines 213–222, 319, 384–392, 422–425, 456–460, 498–525).
* **Technical Evidence:**
  * Lines 386–392 iterate `cards` and break on the first `card?.optInt("game_id") == 2` without matching `card.optString("game_role_id") == cleanUid` (unlike `fetchAccountProfile` at lines 256–267 which checks `game_role_id`).
  * Line 319 omits the `account_id` cookie fallback that `fetchAccountProfile` supports (line 242).
  * Line 389 passes `propertyMap` to `AccountExportDataPreserver.preserve(card, propertyMap)` before `propertyMap` is ever populated (at line 456); inside the batch loop (lines 456–460), batch `i` characters are enriched before batch `i+1`'s `property_map` entries are extracted.
  * Lines 422–425 silently drop any roster character with missing/`0` `id` without flagging partial/integrity status.
* **Root Cause:** `exportFullAccountJson` evolved independently from `fetchAccountProfile` and mixes raw fetching with in-flight enrichment.
* **Impact:** Multi-server HoYoLAB accounts export the wrong server's `account_card` (wrong AR/nickname/region); stats present only in later batches miss `stat_name` enrichment; `account_id`-only cookies unnecessarily skip `account_card`.
* **Recommended Correction:** Match `game_role_id == cleanUid` for `account_card`; reuse a single `extractHoYoLabUid(cookie)` helper across all methods; collect all `property_map` entries across batches first before running `AccountExportDataPreserver.preserve(...)` over character details; record dropped/invalid roster IDs in section status.
* **Required Regression Tests:** `MockWebServer` test with two `game_id == 2` cards (e.g., `os_usa` and `os_asia`) verifying the card matching `cleanUid` is selected; test multi-batch `property_map` aggregation.
* **Related Findings:** `F-002`, `F-006`.

#### `F-013` — [MEDIUM] Confirmed Defect — `AccountExportMapper.intValue()` Silently Converts `NaN`/`Infinity` to `0` and Truncates Floats; Malformed `daily_note` Container Conflated with `Missing`
* **Location:** `app/src/main/java/com/irminsul/codex/data/mapper/AccountExportMapper.kt` (`map`, `intValue`, `longValue`, `booleanValue`, lines 43–48, 371–393).
* **Technical Evidence:**
  * Line 374: `(value as? Number)?.toLong()?.takeIf { it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() }?.toInt()` lacks the exact-integer check `value.toDouble() == it.toDouble()` used by `intOrNull` (line 398) and `DailyNoteParser.optionalInt` (`DailyNoteParser.kt:49`). On JVM/Kotlin, `Double.NaN.toLong()` evaluates to `0L` (which passes the `Int` range check and becomes `DataValue.Available(0)`), and `120.7` truncates to `120`.
  * Lines 43–48: If `"daily_note"` is present as a non-object type (e.g., `"daily_note": "broken"`), `root.optJSONObject("daily_note")` returns `null`, producing `DataValue.Missing` instead of `DataValue.Failed` (inconsistent with `characters` at line 57).
  * Lines 371–393: Present-but-malformed field types (e.g., `"current_resin": "abc"`) return `DataValue.Missing` instead of `DataValue.Failed`.
* **Root Cause:** Duplicated JSON primitive extraction helpers across `DailyNoteParser`, `AccountExportMapper`, and `RoomPrivateAccountDataStore` with inconsistent validation.
* **Reproduction / Verification:** Call `AccountExportMapper.map(...)` with `daily_note = JSONObject().put("current_resin", 120.9)` and observe `DataValue.Available(120)` instead of `Failed`/`Missing`.
* **Impact:** Violates the non-negotiable invariant that malformed or unavailable numbers never silently become valid integers or `0`.
* **Recommended Correction:** Align `intValue()` with exact-integer validation (rejecting non-finite and fractional numbers); return `DataValue.Failed` when `daily_note` or a present field has an invalid JSON type; extract shared strict JSON primitive readers.
* **Required Regression Tests:** Add `AccountExportMapperTest` cases for fractional numbers, `Double.NaN` (where representable), wrong-type `daily_note` containers, and wrong-type scalar fields.
* **Related Findings:** `F-008`.

#### `F-008` — [MEDIUM] Confirmed Cross-System Defect — Permanent `UNKNOWN` Freshness Status Triggers False Confidence Warning on Every Snapshot
* **Location:** `app/src/main/java/com/irminsul/codex/data/mapper/AccountExportMapper.kt` (line 111), `app/src/main/java/com/irminsul/codex/domain/validation/AccountSnapshotFreshnessAnalyzer.kt` (lines 17–53), `app/src/main/java/com/irminsul/codex/domain/model/AccountDataConfidenceSummary.kt` (lines 53–63), `app/src/main/java/com/irminsul/codex/presentation/AccountAnalysisSection.kt` (line 114).
* **Technical Evidence:**
  * `AccountExportMapper.kt:111` calls `AccountSnapshotFreshnessAnalyzer.assess(withCoverage)` using default arguments (`thresholds = emptyMap()`, `assessedAt = snapshot.metadata.exportedAt`).
  * `AccountSnapshotFreshnessAnalyzer.kt:50` assigns `SectionFreshnessStatus.UNKNOWN` to every section when `threshold == null`.
  * `AccountDataConfidenceSummary.kt:53-63` sets `hasFreshnessUncertainty = true` whenever `(unknownFreshnessCount ?: 0) > 0`, which forces `hasDataConfidenceConcerns = true`.
  * `AccountAnalysisSection.kt:114` renders `"Account data coverage or freshness has unresolved concerns."` whenever `overview.hasDataConfidenceConcerns` is `true`.
  * Additionally, evaluating freshness at `snapshot.metadata.exportedAt` instead of current wall-clock time means a 30-day-old restored snapshot would compute `ageSeconds` $\approx 0$ even if thresholds were provided.
* **Root Cause:** `AccountExportMapper` eagerly attaches a threshold-less freshness report at mapping time rather than evaluating freshness against defined per-section cadences at analysis/display time.
* **Reproduction / Verification:** Map any complete export via `AccountExportMapper.map(...)`, pass to `AccountIntelligenceEngine.analyze(...)`, and observe `freshAccountSectionCount == 0`, `unknownFreshnessSectionCount == 9`, and `hasDataConfidenceConcerns == true`.
* **Impact:** Users see a permanent false-positive confidence warning on every account analysis, training users to ignore real staleness/coverage warnings; restored snapshots cannot accurately detect staleness relative to `now`.
* **Recommended Correction:** Evaluate `AccountSnapshotFreshnessAnalyzer.assess(snapshot, thresholds, assessedAt = clock())` inside `AccountIntelligenceEngine` (or ViewModel refresh/restore) using explicit, documented per-section freshness thresholds (e.g., Daily Note shorter cadence, Spiral Abyss/Exploration longer cadence) and an injectable `Clock`.
* **Required Regression Tests:** Unit test verifying a freshly fetched complete snapshot yields `hasDataConfidenceConcerns == false`, while a snapshot restored past its section thresholds yields `STALE` and `hasStaleEvidence == true`.
* **Related Findings:** `F-006`.

---

### 3. Deterministic Calculations & Domain Logic

#### `F-006` — [HIGH] Confirmed Defect — `StatPropertyCatalog` Misclassifies Standard HoYoLAB Stat Names as `CONFLICT` or `UNKNOWN`
* **Location:** `app/src/main/java/com/irminsul/codex/domain/validation/StatPropertyCatalog.kt` (`byName`, `byType`, `aliases`, `classify`, lines 21–131).
* **Technical Evidence:**
  * `byName` indexes definitions exclusively by `FIGHT_PROP_*` internal IDs, and `aliases` (lines 95–106) maps only 10 short labels (`HP`, `HP%`, `ATK`, `ATK%`, `DEF`, `DEF%`, `CRIT RATE`, `CRIT DMG`, `ER`, `EM`).
  * Real HoYoLAB `property_map` names such as `"Energy Recharge"`, `"Elemental Mastery"`, `"Pyro DMG Bonus"`, `"Hydro DMG Bonus"`, `"Healing Bonus"`, `"Physical DMG Bonus"`, and `"Max HP"` are absent from `aliases`.
  * Line 121–123: `normalizedName != null && byPropertyType != null -> StatClassificationStatus.CONFLICT`. Thus, when `property_type = 23` arrives with `stat_name = "Energy Recharge"`, `bySourceName` is `null` while `byPropertyType` is `FIGHT_PROP_CHARGE_EFFICIENCY`, producing a false `CONFLICT`!
  * Furthermore, HoYoLAB `character/detail` uses `property_type` IDs `2000` (Max HP), `2001` (ATK), and `2002` (DEF) (visible in `AccountExportMapperTest.kt:229, 347` and `AccountExportDataPreserverTest.kt:47`), none of which exist in `byType` (lines 72–93), causing `"Max HP"` (`2000`) to classify as `UNKNOWN`.
* **Root Cause:** `StatPropertyCatalog` indexed only `canonicalId` instead of also indexing `displayName.uppercase()` and omitted HoYoLAB's `2000`–`2002` composite display-stat IDs.
* **Reproduction / Verification:** Call `StatPropertyCatalog.classify(1, "selectedProperties[0]", StatValueSnapshot(23, "Energy Recharge", null, null, "180%", null, null))` -> returns `StatClassificationStatus.CONFLICT`.
* **Impact:** `CharacterStatClassificationReport` reports pervasive false conflicts across almost every character on real HoYoLAB exports, corrupting downstream intelligence and AI context consumers.
* **Recommended Correction:** Index all `displayName.uppercase()` values (plus `"MAX HP"`, `"BASE HP"`, `"BASE ATK"`, `"BASE DEF"`) into the alias/name lookup table, and add explicit mappings for HoYoLAB's `2000`/`2001`/`2002` aggregate stat IDs (`Max HP`, `ATK`, `DEF`) with tests against real HoYoLAB `property_map` fixtures.
* **Required Regression Tests:** Parameterized unit tests covering every HoYoLAB `property_map` English display name and `2000`/`2001`/`2002` stat IDs.
* **Related Findings:** `F-012`.

#### `F-007` — [HIGH] Confirmed Defect — Inverted Review Timestamp Validation Rejects Valid Human-Reviewed Knowledge Records
* **Location:**
  * `app/src/main/java/com/irminsul/codex/domain/model/GameKnowledge.kt` (`GameKnowledgeRecordValidator.validate`, line 169).
  * `app/src/main/java/com/irminsul/codex/domain/model/UpgradeCostKnowledge.kt` (`UpgradeCostRecordValidator.validate`, line 167).
  * `app/src/main/java/com/irminsul/codex/data/catalogue/MaterialCatalogue.kt` (`validateEntry`, line 121).
* **Technical Evidence:** All three validators execute `reviewedAt != null && reviewedAt.isAfter(retrievedAt)` and reject the record as `INVALID_TIMESTAMP_ORDER` / `"Review timestamp is later than retrieval."`
* **Root Cause:** Reversed temporal inequality (`isAfter` written where `isBefore` was intended). Existing unit tests (`GameKnowledgeRecordValidatorTest.kt:43`, `InvestmentShortlistEvaluatorTest.kt:37`) masked the bug by passing `reviewedAt = now.minusSeconds(30)` with `retrievedAt = now`.
* **Reproduction / Verification:** Construct a record retrieved at `12:00:00Z` and human-reviewed at `12:05:00Z`; all three validators reject it.
* **Impact:** Blocks every legitimately curated knowledge record, upgrade-cost record, and material catalogue entry from entering trusted deterministic calculations unless its review timestamp is artificially falsified to precede retrieval.
* **Recommended Correction:** Invert all three checks to `reviewedAt.isBefore(retrievedAt)` (rejecting reviews claiming to occur *before* the source was retrieved), and update the corresponding unit tests to verify `reviewedAt >= retrievedAt` is valid and `reviewedAt < retrievedAt` is rejected.
* **Required Regression Tests:** Unit tests in `GameKnowledgeRecordValidatorTest`, `UpgradeCostRecordValidatorTest`, `MaterialCatalogueTest`, and `CharacterCapabilityKnowledgeTest` testing `reviewedAt > retrievedAt` (accepted) and `reviewedAt < retrievedAt` (rejected).
* **Related Findings:** `F-014`.

#### `F-014` — [MEDIUM] Confirmed Defect — `UpgradeCostCalculator` Early `break` Silently Ignores Duplicate or Overlapping Segments Ending at `toLevel`
* **Location:** `app/src/main/java/com/irminsul/codex/domain/analysis/UpgradeCostCalculator.kt` (`calculate`, lines 148, 164–184).
* **Technical Evidence:** `matching` is sorted by `(fromLevel, toLevel)` (line 148). When the loop reaches `cursor == request.toLevel`, line 183 immediately executes `break`. If `matching` contains two records `[1 -> 40]` (e.g., revision 1 and revision 2) or `[1 -> 40]` plus `[20 -> 40]`, the first record advances `cursor` to `40` and exits before checking the remaining records in `matching`.
* **Root Cause:** Premature loop exit assuming remaining sorted records cannot overlap the covered range.
* **Reproduction / Verification:** Pass two verified records `[1->40]` (rev 1, 100 Mora) and `[1->40]` (rev 2, 200 Mora) to `UpgradeCostCalculator.calculate` for `1..40`; returns `COMPLETE` with 100 Mora instead of `OVERLAPPING_COST_SEGMENTS`.
* **Impact:** Silently picks an arbitrary cost record when duplicate/conflicting revisions exist, violating `docs/SPECS.md:2076`.
* **Recommended Correction:** Remove the `if (cursor == request.toLevel) break` early exit (or explicitly verify that no remaining record in `matching` overlaps `[request.fromLevel, request.toLevel)` after reaching `toLevel`), returning `OVERLAPPING_COST_SEGMENTS` whenever any extra overlapping segment exists.
* **Required Regression Tests:** Add `UpgradeCostCalculatorTest` cases for `[1->40] + [1->40]` duplicate revisions and `[1->40] + [20->40]` trailing overlaps.
* **Related Findings:** `F-007`.

#### `F-015` — [MEDIUM] Confirmed Defect — `CharacterEnhancementCalculatorSection` Breaks Custom Level Ranges, Infers Missing Ascension Ranks, and Uses `+1` Steppers for Million-Unit Currencies
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/CharacterEnhancementCalculatorSection.kt` (lines 46–102, 155–200).
* **Technical Evidence:**
  * Lines 66–76: `val rank = character.ascensionLevel ?: current?.let { ... }` both fabricates an ascension rank when `character.ascensionLevel` is `null` (violating missing-is-not-default) and pins `rank` to `character.ascensionLevel` even when the user edits `currentLevel` above `levelCaps[rank]` (triggering `INVALID` and withholding all totals) or below `levelCaps[rank]` (silently skipping ascension materials).
  * Lines 180–191: Owned quantity adjustment only supports `Set 0`, `-1`, and `+1`, which is unusable for Mora (`1,673,400+`) or Hero's Wit (`415`).
  * Lines 51–61, 156–164: Performs direct `SharedPreferences` reads/writes (writing back on every initial composition via `LaunchedEffect`) and asset repository I/O directly inside a Composable.
  * Note: Verify whether `CharacterEnhancementCalculatorSection.kt` is still wired in `MaterialsPlannerSection.kt`/`EnhancementCalculatorSection.kt` or is dead legacy code (those callers were truncated out of Pass 1).
* **Also Noted (`F-023`, LOW / Probable Edge Cases in Calculators & Validation):**
  * `CharacterFullUpgradePlanCandidateCalculator.kt` does not enforce Genshin's ascension-phase gating on max talent level (allows planning Character Lv 1->20 with Talent Lv 1->10 without required ascensions).
  * `CharacterBuildValidator.kt:19` validates `character.rarity in 1..5`; **probable defect** for accounts owning Aloy if HoYoLAB returns Aloy's internal rarity `105` (would trigger a false P1 build error — verify against real HoYoLAB export containing Aloy).
  * `CharacterExperienceCalculator.kt:118` and `WeaponExperienceCalculator.kt:126` do not guard against `Long` overflow if an external caller passes a synthetic curve with near-`Long.MAX_VALUE` entries.

---

### 4. Database & Persistence Audit (Room)

#### `F-009` — [HIGH] Confirmed Architectural & Reliability Defect — Unbounded Snapshot Growth, OOM Risk in `getHistory()`, Missing Data-Deletion Paths, and Query/Identity Inconsistencies
* **Location:** `app/src/main/java/com/irminsul/codex/data/local/repository/RoomAccountSnapshotStore.kt` (lines 34–105), `app/src/main/java/com/irminsul/codex/data/local/dao/AccountSnapshotDao.kt` (lines 11–53), `app/src/main/java/com/irminsul/codex/data/local/entity/AccountSnapshotEntity.kt` (line 18), `app/src/main/java/com/irminsul/codex/data/local/entity/PrivateAccountDataEntity.kt` (line 8), `app/src/main/java/com/irminsul/codex/data/local/dao/PrivateAccountDataDao.kt` (lines 10–34).
* **Technical Evidence:**
  * Neither `AccountSnapshotDao` nor `PrivateAccountDataDao` defines any `DELETE` query. Every account refresh inserts an immutable ~2 MB snapshot (~62 chunk rows) with a fresh UUID, causing unbounded SQLite growth.
  * `RoomAccountSnapshotStore.getHistory(uid, server)` (lines 85–95) loads **every** snapshot's full chunked JSON string into a `List<Pair<..., String>>` in RAM and maps all of them into `AccountSnapshot` objects simultaneously, risking `OutOfMemoryError` once ~15–30 snapshots accumulate.
  * `getLatest(uid)` (lines 77–83) queries `WHERE uid = :uid ORDER BY exportedAtEpochMillis DESC, snapshotId DESC LIMIT 1`, which cannot use the composite index `(uid, server, exportedAtEpochMillis)` for index-ordered `LIMIT 1` retrieval and ignores `server` (unlike `getHistory(uid, server)`).
  * `getLatest()` and `getHistory()` read `account_snapshots` and `account_snapshot_json_chunks` outside `database.withTransaction`, allowing a future delete/prune to leave `getJsonChunks()` empty and fall back silently to `legacyRawJson = ""`.
  * `PrivateAccountDataEntity` keys only on `uid` with no `server` column and no foreign key to `accounts(uid, server)`.
* **Root Cause:** Persistence was built incrementally for single-snapshot startup restoration without implementing the retention/pruning policy required by `docs/SPECS.md` Section 8.4 or paginated metadata queries.
* **Impact:** Progressive device storage bloat, inevitable OOM crashes once history UI is wired to `getHistory()`, inability for users to erase local account data on sign-out/privacy request, and subtle cross-server collisions for same-UID accounts.
* **Recommended Correction:** Add explicit snapshot retention/pruning inside `RoomAccountSnapshotStore.save()` (e.g., keep latest $N$ raw snapshots or prune snapshots older than retention window, configurable); add metadata-only history listing DAO query (without loading chunks); add explicit `deleteAccountData(uid)` / `clearAll()` methods in both DAOs; wrap `getLatest` chunk reads in `withTransaction` and distinguish missing chunks from legacy pre-v2 snapshots; add a `(uid, exportedAtEpochMillis DESC)` index (or scope `getLatest` by `(uid, server)`).
* **Required Regression Tests:** Instrumentation tests verifying snapshot pruning preserves latest $N$ snapshots without deleting the active valid snapshot, `deleteAccountData` cascades cleanly to chunks and private data, and missing chunks fail explicitly rather than falling back to `""`.
* **Related Findings:** `F-010`, `F-017`.

---

### 5. Bugs, Crashes, Performance & Jetpack Compose Audit

#### `F-016` — [HIGH] Confirmed Crash & Layout Defects in `CharacterShowcaseSection`
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/CharacterShowcaseSection.kt` (`CharacterShowcaseSection`, `CharacterShowcaseDetail`, lines 41, 64–89, 166–175, 435–493).
* **Technical Evidence:**
  * **Crash risk (line 41):** `val selected = characters.firstOrNull { it.id == selectedCharacterId } ?: characters.first()` throws `NoSuchElementException` if `characters` is empty (public Composable with no empty guard).
  * **Broken layout container (lines 267–493):** `CharacterShowcaseDetail` closes its `Card` at line 435 and emits `HorizontalDivider`, `Text("Build inspection")`, `WeaponShowcaseRow`, `ArtifactShowcaseRow`, and `ShowcaseExpandableSection` as bare sibling root composables rather than inside a single root `Column`.
  * **Performance (lines 64–89):** Calls `sortCharactersByRelease(characters)` directly in composition on every recomposition (not wrapped in `remember(characters)`) inside an eager `Row(...horizontalScroll(...))`, composing all 67+ character portraits off-screen simultaneously instead of using `LazyRow`.
  * **Scroll conflict (lines 166–175):** Nests a fixed-max-height `LazyVerticalGrid` inside a vertically scrolling parent screen.
* **Recommended Correction:** Guard `if (characters.isEmpty())` with an explicit empty state; wrap `CharacterShowcaseDetail` in a single root `Column`; memoize `val sortedCharacters = remember(characters) { sortCharactersByRelease(characters) }` and replace the eager `Row` with `LazyRow(key = { it.id })`; render the roster grid using non-nested rows or top-level `LazyVerticalGrid` layout.
* **Required Regression Tests:** Compose UI test passing `emptyList()` to `CharacterShowcaseSection` verifying no crash; test rendering `CharacterShowcaseDetail` inside a `Box` verifying sections do not overlap.
* **Related Findings:** `F-017`, `F-019`.

#### `F-017` — [MEDIUM] Confirmed Performance & Main-Thread Bottlenecks Across Asset Loaders, Mappers & JSON Preview
* **Location:**
  * `app/src/main/java/com/irminsul/codex/data/catalogue/BundledCharacterProgressionCandidateRepository.kt` (lines 21–32).
  * `app/src/main/java/com/irminsul/codex/data/catalogue/BundledWeaponAscensionCandidateRepository.kt` (lines 22–28).
  * `app/src/main/java/com/irminsul/codex/data/catalogue/BundledEnhancementCatalogueRepository.kt` (lines 43–91, 118–127).
  * `app/src/main/java/com/irminsul/codex/presentation/ChronicleSections.kt` (lines 59–63, 140).
  * `app/src/main/java/com/irminsul/codex/presentation/ChroniclePresentationMapper.kt` (lines 511–512) & `ChroniclePresentationRules.kt` (lines 13, 15, 28).
  * `app/src/main/java/com/irminsul/codex/presentation/AccountDataJsonPreviewDialog.kt` (line 27).
  * `app/src/main/java/com/irminsul/codex/presentation/AccountAnalysisSection.kt` (line 81).
* **Technical Evidence:**
  * Every call to `BundledCharacterProgressionCandidateRepository.loadCandidates()` opens and parses all 15 JSON asset chunks (~430 KB) with zero caching. Every call to `BundledWeaponAscensionCandidateRepository.loadCandidates()` Base64-decodes, GZIP-decompresses, and parses the entire 511 KB weapon dataset with zero caching.
  * `ChroniclePresentationMapper.looksTechnical()` and `ChroniclePresentationRules` compile new `Regex(...)` objects on every single string evaluation; `ChronicleSections.kt` invokes `accountOverview()` and `explorationRegions()` unmemoized during composition.
  * `AccountDataJsonPreviewDialog.kt:27` splits a ~2 MB pretty-printed JSON document (`json.lineSequence().toList()`) synchronously on the main thread during composition.
  * `AccountAnalysisSection.kt:81` performs an $O(N)$ `characters.firstOrNull` lookup per recommendation card on every recomposition.
* **Recommended Correction:** Cache parsed bundled character/weapon/visual-metadata indices in memory (e.g., `Mutex`-guarded or lazy parsed lookup map by ID); precompile all `Regex` instances as `private val` constants; wrap Chronicle mapper calls and character lookup maps in `remember(...)` (or compute in ViewModel); move JSON preview line splitting to `Dispatchers.Default` via `produceState` with a loading indicator.
* **Required Regression Tests:** Unit test confirming repeated `loadCandidates()` calls hit cache without re-parsing assets; benchmark/profiling check on physical device for JSON preview open latency.
* **Related Findings:** `F-016`, `F-009`.

#### `F-018` — [MEDIUM] Confirmed Reliability & Concurrency Deficiencies in `HoYoLabClient` & `WeaponShowcaseRow`
* **Location:** `app/src/main/java/com/irminsul/codex/api/HoYoLabClient.kt` (lines 54–64, 114–131, 226, 284, 306, 323–354, 434–466, 538), `app/src/main/java/com/irminsul/codex/presentation/CharacterShowcaseSection.kt` (`WeaponShowcaseRow`, lines 547–567), `app/src/main/java/com/irminsul/codex/data/repository/HoYoLabPrivateDataCoordinator.kt` (lines 41–47).
* **Technical Evidence:**
  * `HoYoLabClient` is a static `object` with a private `OkHttpClient` lacking `writeTimeout`, `callTimeout`, and response-body byte limits (`response.body?.string()` reads unbounded payloads into heap).
  * `exportFullAccountJson` launches 7 parallel HoYoLAB requests simultaneously with no concurrency limiter, risking HoYoLAB rate-limit/captcha triggers (`retcode: 1034`).
  * The character-detail batch loop has no retry/backoff for transient errors and does not short-circuit on authentication expiry (`retcode = 10001` / `-100`), continuing to fire all remaining batches with invalid credentials.
  * `fetchGenshinUid`, `fetchAccountProfile`, `fetchDailyNote`, and `exportFullAccountJson`'s outer catch return raw `Result.failure(e)` instead of sanitized errors; an OkHttp `IllegalArgumentException` on malformed header characters can include sensitive cookie fragments in `e.message`.
  * `fetchGenshinUid` (line 213) calls `json.getJSONObject("data").getJSONArray("list")` without validation.
  * In `WeaponShowcaseRow` (line 562), `passiveLoaded = true` is set even when `WeaponPassiveLookup.fetch(...)` returns `null` (e.g., offline), permanently preventing retry when re-expanding after network recovery.
* **Recommended Correction:** Convert `HoYoLabClient` to an injectable class (with a default factory/singleton in the composition root) supporting `MockWebServer`; add `writeTimeout(15s)`, `callTimeout(30s)`, and a bounded body reader (e.g., 5–10 MB cap); bound concurrent requests (e.g., `Semaphore(3)`); detect auth-expired retcodes to abort remaining batches cleanly and surface an explicit re-authentication state; sanitize all caught exceptions before returning `Result.failure`; allow `WeaponShowcaseRow` to retry when `passive == null` and move passive lookup out of the Composable into a repository/ViewModel.
* **Required Regression Tests:** `MockWebServer` tests for oversized response rejection, auth-expiry short-circuiting, sanitized exception messages (verifying cookie string never appears in error messages), and `fetchGenshinUid` malformed responses.
* **Related Findings:** `F-004`, `F-002`.

---

### 6. UI, UX & Accessibility Audit

#### `F-019` — [MEDIUM] Confirmed Accessibility & Native UI Standard Violations
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/CharacterShowcaseSection.kt` (lines 109, 123, 515, 591, 738–746), `app/src/main/java/com/irminsul/codex/presentation/ChronicleSections.kt` (lines 43, 104, 177, 210), `app/src/main/java/com/irminsul/codex/presentation/CharacterRecommendationCard.kt` (lines 76–84), `app/src/main/java/com/irminsul/codex/presentation/AccountSettingsSection.kt` (lines 38, 40), `app/src/main/java/com/irminsul/codex/MainActivity.kt` (lines 19–73).
* **Technical Evidence:**
  * Six `IconButton` expand/collapse toggles explicitly force `.size(20.dp)` or `.size(22.dp)`, shrinking the touch target far below Android's $48\text{ dp} \times 48\text{ dp}$ accessibility minimum and violating `docs/NATIVE_UI_STANDARD.md` Rule 7 ("visually subdued but with an accessible description and usable touch target").
  * `ChronicleSections.kt:177, 210` use the deprecated `LinearProgressIndicator(float, ...)` overload instead of the Material 3 lambda overload `progress = { region.progress }`.
  * `CharacterRecommendationCard` and `CharacterShowcaseSection` render raw Unicode emojis (`🌪️`, `🔥`, `💧`, etc.) as avatar fallbacks without TalkBack semantics, causing screen readers to announce literal emoji names instead of element names.
  * `CharacterEnhancementCalculatorSection.kt:186, 190` `−` and `+` buttons lack material-specific `contentDescription` semantics.
  * `AccountSettingsSection.kt` / `AccountSection.kt` retain dead `onUidChange` and `onCookieChange` callbacks; `MainActivity.kt` retains 30+ unused imports.
* **Recommended Correction:** Keep visual chevron icons at `10.dp`–`12.dp` while preserving the default `48.dp` minimum interactive touch target on `IconButton` (or make the entire header row clickable with `Role.Button` + state description); migrate `LinearProgressIndicator` to lambda `progress = { ... }`; add `semantics { contentDescription = ... }` for element fallbacks and stepper controls; remove unused callbacks and imports.
* **Required Regression Tests:** Compose UI accessibility test verifying `48.dp` minimum touch targets and semantic descriptions on expand/collapse controls.
* **Related Findings:** `F-016`, `F-015`.

---

### 7. Build, CI/CD, Supply-Chain & Release Audit

#### `F-001` — [CRITICAL] Confirmed Build/Release Defect — `.github/workflows/release.yml` Cannot Build the Current Project
* **Location:** `.github/workflows/release.yml` (lines 31–35, 36–105) vs `.github/workflows/build.yml` (lines 28–47) and `app/build.gradle.kts` (lines 51–55).
* **Technical Evidence:**
  * `release.yml:34` installs `gradle-version: '8.14.8'`, whereas `build.yml:31` uses `gradle-version: '9.7.0'` required for `app/build.gradle.kts:51-55` (`compileSdk { version = release(37) { minorApiLevel = 1 } }`).
  * `release.yml` completely omits the `sdkmanager --install "platforms;android-37.1" "build-tools;37.0.0" "platform-tools"` step present in `build.yml:33-46`.
  * `release.yml` omits `set -euo pipefail` on shell steps (lines 38, 64, 93), omits `chmod 600 "$KEYSTORE_PATH"` (line 71), and omits `keytool -list` keystore validation before running Gradle.
* **Root Cause:** Toolchain upgrades (`compileSdk 37.1`, Gradle `9.7.0`) were applied to `app/build.gradle.kts` and `build.yml` without synchronizing `release.yml`.
* **Impact:** Any attempt to publish an official signed release by pushing a `v*` tag will fail immediately in CI.
* **Recommended Correction:** Synchronize `release.yml` with `build.yml`'s Gradle `9.7.0` (or better, add a repository Gradle Wrapper `gradlew` used by both workflows), add the Android `37.1` SDK installation step, add `set -euo pipefail`, `chmod 600 "$KEYSTORE_PATH"`, and `keytool -list` pre-verification while preserving the existing persistent Release signing secrets and tag checks.
* **Required Regression Tests:** Dry-run validation via a non-publishing workflow check or controlled pre-release verification after updating `release.yml` (do not create a release tag during audit).
* **Related Findings:** `F-005`, `F-022`.

#### `F-005` — [HIGH] Confirmed CI/CD Defect — Room & Security Instrumentation Tests Are Silently Skipped on Every `main` Push
* **Location:** `.github/workflows/build.yml` (lines 110–155).
* **Technical Evidence:**
  * Lines 133–135 run `merge_base="$(git merge-base origin/main "$GITHUB_SHA")"` and `changed_files="$(git diff --name-only "$merge_base" "$GITHUB_SHA")"`. When triggered by a `push` to `main` (where `BEFORE_SHA` is non-empty), `origin/main` already points to `$GITHUB_SHA`, so `merge_base == $GITHUB_SHA` and `changed_files` is ALWAYS empty — forcing `run_room_tests=false` even when `IrminsulDatabase.kt`, migrations, or `androidTest` files changed!
  * Lines 139–147 omit `app/src/main/java/com/irminsul/codex/integration/security/*` from the path filter, so changes to `HoYoLabCredentialStore.kt` never trigger `HoYoLabCredentialStoreTest.kt`.
  * Conversely, on `pull_request` events, `github.event.before` is empty, so line 125 always sets `run=true` regardless of changed files.
* **Root Cause:** Branch-delta diff logic assumed `$GITHUB_SHA` is always a feature branch diverged from `origin/main`, overlooking `push` directly to `main` and PR event payload differences.
* **Impact:** Broken Room migrations, DAO regressions, and credential-encryption bugs merged or pushed to `main` bypass emulator instrumentation testing silently.
* **Recommended Correction:** On `push` to `main`, diff `"$BEFORE_SHA" "$GITHUB_SHA"`; on `pull_request`, diff `"origin/${{ github.base_ref }}" "$GITHUB_SHA"` (after fetching `base_ref`); add `app/src/main/java/com/irminsul/codex/integration/security/*` and `app/schemas/*` to the trigger patterns.
* **Required Regression Tests:** Verify path-detection script against simulated `push` to `main`, `pull_request`, and `workflow_dispatch` inputs.
* **Related Findings:** `F-001`, `F-022`.

#### `F-022` — [MEDIUM] Confirmed CI/CD & Supply-Chain Weaknesses — Unpinned Actions, Broad Secret Exposure in `GITHUB_ENV`, Missing Gradle Wrapper & Static Checks
* **Location:** `.github/workflows/build.yml` (lines 18, 23, 29, 71–76, 217, 250, 279), `.github/workflows/release.yml` (lines 21, 26, 32, 107), repository root.
* **Technical Evidence:**
  * All GitHub Actions (`actions/checkout@v7`, `actions/setup-java@v6`, `gradle/actions/setup-gradle@v6`, `actions/upload-artifact@v7`, `reactivecircus/android-emulator-runner@v2`, `softprops/action-gh-release@v2`) use mutable major tags rather than immutable commit SHAs.
  * `build.yml:71-76` exports `DEBUG_KEYSTORE_PASSWORD`, `DEBUG_KEY_ALIAS`, and `DEBUG_KEY_PASSWORD` to `$GITHUB_ENV`, exposing them to every subsequent step including third-party actions (`android-emulator-runner@v2`).
  * `build.yml` lacks `persist-credentials: false` on `actions/checkout` and lacks a `concurrency` group.
  * No Gradle Wrapper (`gradlew`), no Gradle dependency verification (`verification-metadata.xml`), and no Android Lint / Detekt static analysis gate exist in CI.
* **Recommended Correction:** Pin all GitHub Actions to full 40-char commit SHAs (with version comments); pass debug signing env vars only to the `assembleDebug` step (matching `release.yml`'s narrower scoping); add `persist-credentials: false` and `concurrency` to `build.yml`; add and commit the Gradle Wrapper (`gradlew`, `gradle/wrapper/*`); add `gradle lintDebug` to CI.
* **Required Regression Tests:** Verify CI `build.yml` passes with scoped env vars, pinned SHAs, and `gradlew`.
* **Related Findings:** `F-001`, `F-005`.

---

### 8. Documentation & Governance Audit

#### `F-021` — [LOW] Confirmed Documentation Drift & Internal Contradictions
* **Location:** `README.md` (lines 9, 40, 54, 60, 113–121, 624, 636, 638, 674), `AGENTS.md` (line 67), `RELEASE_PROCESS.md` (line 141), `docs/SPECS.md` (lines 1901, 2014–2017, 2123, 2184).
* **Technical Evidence:**
  * `README.md` contradicts itself on bottom navigation (4 destinations on line 9 vs. 3 on line 54 and `SPECS.md:2123`), claims manual credential text entry is available (line 40, disabled in `AccountSettingsSection.kt:75`), claims Character Showcase has search/rarity/level/sort filters (line 60, absent in `CharacterShowcaseSection.kt`), lists obsolete toolchain versions (AGP 8.5.0, compileSdk 34, targetSdk 34, Gradle 8.14.8 vs. `compileSdk 37.1`, `targetSdk 36`, Gradle `9.7.0`), marks implemented features (gap analysis, snapshots, automated tests) as unimplemented (lines 624–638), and includes `?utm_source=chatgpt.com` in the repository link (line 674).
  * `AGENTS.md:67` and `RELEASE_PROCESS.md:141` still describe cookies as stored in unencrypted ordinary SharedPreferences, contradicting `HoYoLabCredentialStore.kt`.
  * `docs/SPECS.md` duplicates Section `## 23` (lines 1901 and 2184) and places `### 3.16 M49` after `**End of specification.**` (line 2017).
* **Recommended Correction:** Reconcile `README.md`, `AGENTS.md`, `RELEASE_PROCESS.md`, and `docs/SPECS.md` against verified `main` behavior in a dedicated documentation batch after remediating high-priority findings.

---

## D. Master Findings Register (Pass 1)

| ID | Severity | Domain | File / Component | Finding | Status |
|---|---|---|---|---|---|
| `F-001` | **CRITICAL** | Build/Release | `.github/workflows/release.yml` | Release workflow uses Gradle `8.14.8` and lacks Android `37.1` SDK install, `set -euo pipefail`, `chmod 600`, and `keytool` check; tagged releases cannot build | Confirmed Defect |
| `F-002` | **HIGH** | Data Integrity | `HoYoLabClient.kt`, `AccountExportMapper.kt` | 100% failure of `character/detail` batches emits `partial` with `[]`, mapped as `DataValue.Available(emptyList())` | Confirmed Defect |
| `F-003` | **HIGH** | Security | `HoYoLabLoginDialog.kt` | Unrestricted WebView navigation, unhardened file/content/mixed-content settings, third-party cookies, async cookie-wipe race, missing `WebStorage` wipe, no cleanup in `onRelease` | Confirmed Vulnerability |
| `F-004` | **HIGH** | Security | `HoYoLabClient.kt`, `BattleChronicleCollector.kt` | OkHttp follows redirects while forwarding manual `Cookie` headers; raw unencoded query interpolation of `uid`/`ltuid`/`server` | Confirmed Vulnerability |
| `F-005` | **HIGH** | Build/Release & Testing | `.github/workflows/build.yml` | `git merge-base origin/main $GITHUB_SHA` produces empty diff on `main` pushes, silently skipping Room/security instrumentation tests; `integration/security/*` omitted from triggers | Confirmed Defect |
| `F-006` | **HIGH** | Correctness / Data Integrity | `StatPropertyCatalog.kt` | Real HoYoLAB English `stat_name` values misclassified as `CONFLICT`; display-stat IDs `2000`–`2002` classified as `UNKNOWN` | Confirmed Defect |
| `F-007` | **HIGH** | Correctness | `GameKnowledge.kt`, `UpgradeCostKnowledge.kt`, `MaterialCatalogue.kt` | Inverted `reviewedAt.isAfter(retrievedAt)` check rejects all legitimately human-reviewed records | Confirmed Defect |
| `F-009` | **HIGH** | Reliability / Database | `RoomAccountSnapshotStore.kt`, `AccountSnapshotDao.kt`, `PrivateAccountDataEntity.kt` | Unbounded ~2 MB snapshot growth with no pruning/deletion, OOM risk in `getHistory()`, non-transactional chunk reads, suboptimal `getLatest` index, missing `server` key in `private_account_data` | Verified Architectural Weakness & Defect |
| `F-016` | **HIGH** | Correctness / Performance | `CharacterShowcaseSection.kt` | `characters.first()` throws `NoSuchElementException` on empty list; uncontained sibling roots in `CharacterShowcaseDetail`; unmemoized sort & eager `Row` of 67+ portraits; nested `LazyVerticalGrid` | Confirmed Defect |
| `F-008` | **MEDIUM** | Data Integrity / UX | `AccountExportMapper.kt`, `AccountSnapshotFreshnessAnalyzer.kt`, `AccountAnalysisSection.kt` | Empty freshness thresholds + `assessedAt = exportedAt` permanently mark all sections `UNKNOWN` and show a permanent false confidence warning | Confirmed Defect |
| `F-010` | **MEDIUM** | Security | `HoYoLabCredentialStore.kt` | Async `apply()` + sync Keystore delete race, unsynchronized `getOrCreateKey()`, `decrypt()` creates orphan key, missing `setKeySize(256)`, shared preference XML file | Confirmed Security Weakness |
| `F-011` | **MEDIUM** | Security | `AndroidManifest.xml`, `app/build.gradle.kts`, `AccountExportMapper.kt`, `ChroniclePresentationMapper.kt` | Missing `dataExtractionRules` (API 31+ D2D), missing `networkSecurityConfig`, `isMinifyEnabled = false` in release, `http://` & unvalidated image URI schemes passed to Coil | Confirmed Security Weakness |
| `F-012` | **MEDIUM** | Data Integrity | `HoYoLabClient.kt` | Multi-server `account_card` ignores `game_role_id == cleanUid`, omits `account_id` fallback, runs `preserve()` before `propertyMap` population, drops invalid roster IDs silently | Confirmed Defect |
| `F-013` | **MEDIUM** | Data Integrity | `AccountExportMapper.kt` | `intValue()` truncates floats and converts `NaN`/`Infinity` to `0`; wrong-type `daily_note` and malformed fields conflated with `Missing` | Confirmed Defect |
| `F-014` | **MEDIUM** | Correctness | `UpgradeCostCalculator.kt` | Early `break` at `cursor == request.toLevel` silently ignores duplicate/overlapping cost segments | Confirmed Defect |
| `F-015` | **MEDIUM** | Correctness / Architecture / UX | `CharacterEnhancementCalculatorSection.kt` | Stale `ascensionLevel` breaks custom `currentLevel` ranges, fabricates missing rank, `+1` stepper unusable for Mora, Composable-owned I/O & `SharedPreferences` | Confirmed Defect |
| `F-017` | **MEDIUM** | Performance | `Bundled*Repository.kt`, `ChronicleSections.kt`, `ChroniclePresentationMapper.kt`, `AccountDataJsonPreviewDialog.kt`, `AccountAnalysisSection.kt` | Zero caching on 15-file JSON & 511 KB gzip asset loads; per-string `Regex` compilation; unmemoized Compose mappers; main-thread 2 MB JSON line split | Confirmed Performance Defect |
| `F-018` | **MEDIUM** | Reliability / Concurrency | `HoYoLabClient.kt`, `CharacterShowcaseSection.kt`, `HoYoLabPrivateDataCoordinator.kt` | Unbounded response bodies, missing `writeTimeout`/`callTimeout`, unbounded 7-way burst, raw exception leakage, no auth-expiry short-circuit, non-retryable passive lookup failure | Confirmed Reliability Weakness |
| `F-019` | **MEDIUM** | UX / Accessibility | `CharacterShowcaseSection.kt`, `ChronicleSections.kt`, `CharacterRecommendationCard.kt`, `AccountSettingsSection.kt`, `MainActivity.kt` | `20dp`/`22dp` `IconButton` touch targets ($< 48\text{ dp}$ minimum), deprecated `LinearProgressIndicator`, unlabelled emoji fallbacks & steppers, dead callbacks & 30+ unused imports | Confirmed Defect |
| `F-020` | **MEDIUM** | Privacy / Governance | `docs/genshin_865157206.json`, `.obsidian/`, `assets/genshin_db/*`, `Genshin*ExperienceCurveCandidate.kt` | Personal 1.98 MB account export and `.obsidian/` committed to `main`; `genshin-db` & CC BY-SA 3.0 bundled contrary to `SPECS.md` | Confirmed Governance / Privacy Issue |
| `F-022` | **MEDIUM** | Build/Release & Security | `.github/workflows/build.yml`, `.github/workflows/release.yml` | Actions pinned to mutable tags, Debug signing secrets exported to global `GITHUB_ENV`, no Gradle Wrapper, no dependency locking, no Android Lint/Detekt gate | Confirmed Security / Build Weakness |
| `F-023` | **LOW** | Correctness / Edge Cases | `CharacterBuildValidator.kt`, `CharacterFullUpgradePlanCandidateCalculator.kt`, `CharacterExperienceCalculator.kt` | Probable Aloy `rarity == 105` false build error; missing talent-ascension cap cross-check; synthetic-curve `Long` overflow guard | Probable Issue / Minor Defect |
| `F-021` | **LOW** | Documentation | `README.md`, `AGENTS.md`, `RELEASE_PROCESS.md`, `docs/SPECS.md` | Stale toolchain/nav/feature/security descriptions, duplicate Section 23, out-of-order Section 3.16, tracking URL parameter | Confirmed Documentation Drift |

---

## E. Root-Cause Analysis (Pass 1)

Five systemic root causes explain the majority of defects across the repository:

1. **Duplicated, Divergent Validation & Parsing Primitives (`F-006`, `F-011`, `F-012`, `F-013`):** JSON primitive extraction, URL validation, and HoYoLAB UID cookie extraction are reimplemented independently across `HoYoLabClient`, `DailyNoteParser`, `AccountProfileParser`, `AccountExportMapper`, `RoomPrivateAccountDataStore`, and `ChroniclePresentationMapper`. Each copy omits safeguards present in another (e.g., `AccountProfileParser` enforces `https://` while `ChroniclePresentationMapper` allows `http://` and `AccountExportMapper` checks nothing; `fetchAccountProfile` validates `game_role_id` while `exportFullAccountJson` does not).
2. **Untested External-Integration & UI Boundaries (`F-002`, `F-003`, `F-004`, `F-006`, `F-016`, `F-018`):** Domain logic has extensive unit tests, but the static `HoYoLabClient` singleton, WebView login dialog, and Jetpack Compose screens have zero automated tests. Defects concentrated directly at these untested integration edges (redirect cookie forwarding, total detail-batch failure, empty-list crash, real HoYoLAB `property_map` names).
3. **Asymmetric Pipeline & Workflow Maintenance (`F-001`, `F-005`, `F-021`, `F-022`):** Rapid feature iteration updated `build.yml` and `app/build.gradle.kts` without updating `release.yml`, `README.md`, or `AGENTS.md`, and without introducing a single Gradle Wrapper or shared CI script.
4. **Incomplete Presentation/Data Layer Separation (`F-015`, `F-017`, `F-018`, `F-019`):** Although `AccountViewModel` and domain repositories exist, newer UI components (`CharacterEnhancementCalculatorSection`, `WeaponShowcaseRow`) fell back to launching `Dispatchers.IO` work, reading `SharedPreferences`, and running calculations directly inside Composables without caching or ViewModel ownership.
5. **Missing Lifecycle & Retention Design on Local Storage (`F-009`, `F-010`, `F-003`):** Persistence components (`RoomAccountSnapshotStore`, `HoYoLabCredentialStore`, WebView storage) implemented write/read happy paths cleanly but lacked bounded retention, deletion/pruning APIs, crash-safe commit ordering, and complete storage wiping.

---

## F. Security Assessment (Pass 1)

### Confirmed Vulnerabilities
* **`F-003` (HIGH):** WebView unrestricted navigation (`shouldOverrideUrlLoading = false`), unhardened file/content/mixed-content settings, third-party cookies enabled, un-wiped `WebStorage`, async cookie removal race, and missing cleanup on `onRelease` (`HoYoLabLoginDialog.kt`).
* **`F-004` (HIGH):** Authenticated `Cookie` header forwarded on HTTP redirects (`OkHttpClient` defaults) and unencoded URL query interpolation (`HoYoLabClient.kt`, `BattleChronicleCollector.kt`).

### Security Weaknesses
* **`F-010` (MEDIUM):** `HoYoLabCredentialStore` async `apply()` + sync Keystore delete race, unsynchronized key creation, orphan key creation during `decrypt()`, missing explicit `.setKeySize(256)`, and shared preference XML file.
* **`F-011` (MEDIUM):** Missing Android 12+ `dataExtractionRules` (D2D transfer exposure), missing `networkSecurityConfig` (cleartext allowed on API 26–27), release `isMinifyEnabled = false`, and unvalidated remote image URI schemes (`http://`, `file://`, `content://`) passed to Coil.
* **`F-022` (MEDIUM):** Unpinned third-party GitHub Actions, Debug signing passwords exported to job-wide `GITHUB_ENV` (accessible to third-party emulator/upload actions), missing `persist-credentials: false` in `build.yml`, and no dependency verification.
* **`F-018` (MEDIUM):** Raw `OkHttp` exception messages on non-export methods can leak malformed header snippets; unbounded response bodies enable memory exhaustion.

### Attack Surfaces & Data Exposure Risks
* **Embedded WebView Login:** Highest-risk active attack surface (remote untrusted web content executing JS with access to HoYoLAB login cookies).
* **Untrusted HoYoLAB JSON Payloads:** Parsed into Room, exported to JSON, and fed into Coil image loaders (`model = url`) without strict scheme/host validation.
* **Local Storage at Rest:** `irminsul_codex.db` (Room snapshots & private profile/Daily Note cache) and Coil disk cache are stored unencrypted in app-private storage with no user deletion action; `docs/genshin_865157206.json` is exposed in public/repo history.
* **BYOAI Boundary:** Verified that AI integration is currently a non-functional UI shell (`AiAssistantSheet.kt`); no AI provider SDK or network transport exists yet, so HoYoLAB cookies cannot currently be transmitted to an AI provider.

### Dependency & Supply-Chain Risks
* Exact library versions in `gradle/libs.versions.toml` and Maven repository ordering in `settings.gradle.kts` were **unverified** in Pass 1 (not included in Pass 1 attached bundles; verified in Pass 2 Section E).
* `app/build.gradle.kts` confirms minimal, reputable dependencies (`androidx.*`, `compose`, `lucide-android`, `coil-compose`, `okhttp`, `room`, `kotlinx-coroutines`, `junit`, `org.json`) with no bloated analytics/ad SDKs or unnecessary DI frameworks.
* Supply-chain risk is concentrated in unpinned GitHub Actions tags (`@v2`, `@v6`, `@v7`) and absence of Gradle dependency locking/verification.

### Security Controls That Passed Inspection
* **AES-GCM Keystore Encryption:** `HoYoLabCredentialStore` uses `AndroidKeyStore`, `AES/GCM/NoPadding`, 12-byte randomized IV, 128-bit auth tag, package-name AAD binding, and intentionally refuses to fall back to legacy plaintext on decryption failure.
* **Manifest Surface Minimization:** Only `INTERNET` permission is requested; only `MainActivity` is exported (standard `MAIN`/`LAUNCHER`); no exported services, broadcast receivers, content providers, deep links, or `FileProvider` exposures exist; `android:allowBackup="false"` is set.
* **Export Secret Isolation:** HoYoLAB cookies are never written to Room entities (`AccountSnapshotEntity`, `PrivateAccountDataEntity`) or included in `AccountExportAssembler` output.
* **Keystore Cleanup in CI:** Both `build.yml` and `release.yml` include `if: always()` temporary keystore deletion steps and `apksigner verify` gates.

### Unverified Security Assumptions (Pass 1)
* Exact versions/CVEs of dependencies in `gradle/libs.versions.toml` and repository configuration in `settings.gradle.kts` (subsequently inspected in Pass 2).
* `proguard-rules.pro` contents and `CodexScreen.kt` / `AccountViewModel.kt` credential/logging/clipboard handling (subsequently inspected in Pass 2).
* Contents of `docs/genshin_865157206.json` and `.obsidian/` for accidental secret/PII leakage.

---

## G. Architecture Assessment (Pass 1)

### Current Architectural Condition
The codebase has successfully established a clean, Android-independent **`domain/` layer** (`domain/model`, `domain/analysis`, `domain/validation`, `domain/repository`) with pure Kotlin deterministic engines and strong unit testability. However, the **application composition root, `data/`-to-`api/` separation, and `presentation/` boundaries are only partially complete**.

### Responsibility Violations & Dependency Problems
* **Presentation performing I/O, caching, and business logic:** `CharacterEnhancementCalculatorSection.kt` reads/writes `SharedPreferences`, calls `BundledCharacterProgressionCandidateRepository.loadCandidates(...)` on `Dispatchers.IO`, and runs candidate calculators directly in Compose; `WeaponShowcaseRow` calls `WeaponPassiveLookup.fetch(...)` from `LaunchedEffect`.
* **Missing Composition Root:** `MainActivity.kt` constructs `HoYoLabAccountRepository()` and `RoomAccountSnapshotStore(...)` directly inside `onCreate()` rather than delegating to an `AppContainer`.
* **API DTO Leakage:** `com.irminsul.codex.api.DailyNote` and `com.irminsul.codex.api.AccountProfile` (network-layer classes) are referenced directly by `data/local/repository/PrivateAccountDataStore.kt`, `RoomPrivateAccountDataStore.kt`, and `HoYoLabPrivateDataCoordinator.kt` instead of mapping to domain models.
* **Untestable Static Network Singleton:** `HoYoLabClient` is a Kotlin `object`, blocking dependency injection of `OkHttpClient` and base URLs for `MockWebServer` tests.
* **Transitional Credential Parameter in Domain Contract:** `AccountRepository.fetchAccountExport(uid, cookie, ...)` still passes raw `cookie: String` through the domain boundary.

### Data-Flow Problems
* Freshness is computed once at JSON-mapping time (`AccountExportMapper.kt:111`) with empty thresholds instead of dynamically against current time and per-section TTLs (`F-008`).
* `HoYoLabClient` conflates raw response capture with `propertyMap`-dependent enrichment (`F-012`).
* `AccountSnapshotStore` lacks retention/pruning and metadata-only history listing (`F-009`).

### Recommended Corrections
1. Introduce a lightweight manual `AppContainer` (owned by an `Application` subclass) wiring `OkHttpClient`, `HoYoLabClient` (as an instantiable class), `IrminsulDatabase`, `RoomAccountSnapshotStore`, `RoomPrivateAccountDataStore`, `HoYoLabCredentialStore`, and cached bundled-catalogue repositories.
2. Move calculator loading, preference persistence, and weapon passive lookup out of Composables into ViewModel / repository owners.
3. Unify strict JSON primitive parsing, `https://` URL validation, and HoYoLAB cookie-key extraction into small internal helpers in `data/`/`api/`.

### Architectural Changes to Avoid
* **Do NOT** introduce Hilt, Koin, or multi-module Gradle decomposition — manual composition in a single app module matches `AGENTS.md` and `docs/SPECS.md` Section 23.6 and avoids unnecessary build overhead.
* **Do NOT** replace `org.json` wholesale with a heavy serialization migration unless driven by a concrete schema need; incremental typed mappers with strict primitive helpers solve every confirmed bug without breaking export compatibility.
* **Do NOT** build a backend server or duplicate Chronicle cache; preserve the local-first single-snapshot architecture.

---

## H. Performance and Reliability Assessment (Pass 1)

*Note: No runtime profiler or device benchmarks were executed in this environment; findings below are verified by static source-code analysis.*

### Highest-Consequence Inefficiencies
1. **Repeated Uncached Asset Parsing (`F-017`):** Every character/weapon selection in the calculator re-reads and parses 15 JSON files (~430 KB) or Base64+GZIP-decodes 511 KB of weapon data on `Dispatchers.IO` and discards the result.
2. **Unbounded History Materialization (`F-009`):** `RoomAccountSnapshotStore.getHistory()` reads and parses every historical ~2 MB JSON snapshot into memory concurrently, guaranteeing OOM failure as snapshots accumulate.
3. **Main-Thread UI Composition Overhead (`F-016`, `F-017`):** Unmemoized sorting + eager `Row` of 67+ `SubcomposeAsyncImage` portraits in `CharacterShowcaseSection`; unmemoized `ChroniclePresentationMapper` tree-building + per-string `Regex` compilation during composition; synchronous main-thread `json.lineSequence().toList()` on ~2 MB exports in `AccountDataJsonPreviewDialog`.

### Highest-Consequence Reliability Risks
1. **Total Detail-Batch Failure Masquerading as Empty Roster (`F-002`):** Silently replaces valid roster data with `DataValue.Available(emptyList())`.
2. **Empty-List Crash in `CharacterShowcaseSection` (`F-016`):** `characters.first()` crashes with `NoSuchElementException`.
3. **Unbounded Concurrency & Uncapped HTTP Bodies (`F-018`):** 7-way concurrent HoYoLAB burst without semaphore/backoff risks anti-bot `1034` failures; missing `callTimeout`/`writeTimeout` and uncapped `response.body?.string()` risk hung coroutines or OOM.
4. **Credential Clear / Crash Race (`F-010`):** Async `apply()` followed by sync Keystore key deletion can corrupt saved auth state across unexpected process death.

---

## I. Testing Gap Assessment (Pass 1)

### Existing Test Strengths
* Strong JVM unit coverage on deterministic domain analyzers (`AccountIntelligenceEngine`, `UpgradeCostCalculator`, `CharacterExperienceCalculator`, `WeaponExperienceCalculator`, `OwnedCharacterInvestmentFactMapper`, `RoleCapabilityCoverageAssessor`) and API helpers (`DailyNoteParser`, `HoYoLabResponseParser`, `AccountExportAssembler`, `BattleChronicleCollector`).
* Solid `androidTest` coverage for Room chunking (`RoomAccountSnapshotStoreTest`), v1->v2->v3 migrations (`IrminsulDatabaseMigrationTest`), private channel isolation (`RoomPrivateAccountDataStoreTest`), and Keystore round-trip (`HoYoLabCredentialStoreTest`).

### Critical Untested Paths & Test Defects
1. **Zero `HoYoLabClient` Network Tests:** No `MockWebServer` tests for HTTP headers, redirect non-following, query encoding, multi-server card selection, `character/detail` total-batch failure, auth-expiry short-circuiting, or malformed `fetchGenshinUid` envelopes.
2. **Zero `HoYoLabLoginDialog` / WebView Security Tests:** No tests for URL allowlist enforcement or `CookieManager`/`WebStorage` cleanup.
3. **Zero Compose UI & Accessibility Tests:** No `createComposeRule` tests for empty/loading/error/stale states, `CharacterShowcaseSection` empty list, `CharacterShowcaseDetail` layout, or 48.dp touch targets.
4. **Bug-Reinforcing Knowledge Tests (`F-007`):** `GameKnowledgeRecordValidatorTest`, `InvestmentShortlistEvaluatorTest`, and `CharacterCapabilityKnowledgeTest` backdate `reviewedAt` before `retrievedAt`, masking the inverted timestamp bug.
5. **Missing Overlap & Real-Fixture Tests (`F-006`, `F-013`, `F-014`):** No `UpgradeCostCalculator` test for duplicate `[1->40]` segments; no `StatPropertyCatalog` test with real HoYoLAB `property_map` display names (`"Energy Recharge"`, `"Max HP"`, `2000`/`2001`/`2002`); no `AccountExportMapper` test for fractional/`NaN` Daily Note numbers.
6. **Manual SQL Fixtures in `IrminsulDatabaseMigrationTest`:** Does not use Room's `MigrationTestHelper` with the checked-in `schemas/{1,2,3}.json` files despite `app/build.gradle.kts:121` already packaging `schemas/` into `androidTest` assets.
7. **Unverified Test Suites (Pass 1):** 16 unit test files (`presentation/*`, `AccountViewModelTest.kt`, `domain/validation/*`) were not present in the Pass 1 attachment (subsequently inspected in Pass 2); actual test execution results remain unverified.

---

## J. Optimization Opportunities (Pass 1)

| Rank | Classification | Opportunity | Expected Impact | Implementation Risk |
|---|---|---|---|---|
| 1 | **Essential Correction** | Cache parsed bundled character, weapon, and visual metadata in memory (`Bundled*Repository`) | Eliminates ~430 KB JSON + 511 KB Base64/GZIP re-parsing on every tap | Low |
| 2 | **Essential Correction** | Add Room snapshot pruning/retention + metadata-only history query | Prevents unbounded storage growth and OOM in history loading | Medium (DAO/store tests required) |
| 3 | **High-Value Optimization** | Precompile `Regex` constants in `ChroniclePresentationMapper`/`Rules`, memoize Compose mappers & character maps, use `LazyRow` in `CharacterShowcaseSection` | Eliminates main-thread jank and GC churn during scrolling/recomposition | Low |
| 4 | **High-Value Optimization** | Move `AccountDataJsonPreviewDialog` line splitting to `Dispatchers.Default` (`produceState`) | Eliminates UI freeze when opening 2 MB JSON preview | Low |
| 5 | **High-Value Optimization** | Enable R8 (`isMinifyEnabled = true`, `isShrinkResources = true`) on release builds | Shrinks APK size and strips debug/internal symbol metadata | Medium (requires ProGuard verification on device) |
| 6 | **Recommended Architectural Improvement** | Introduce lightweight manual `AppContainer` + instantiable `HoYoLabClient` + shared strict JSON/URL helpers | Unlocks `MockWebServer` testing, eliminates duplicated parsers, enforces layer boundaries | Medium |
| 7 | **Optional Refinement** | Replace `SimpleDateFormat` in `HoYoLabClient.nowUtc()` with `Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()`, persist Daily Note & Profile concurrently as each completes | Cleaner code, faster partial cache persistence | Low |
| 8 | **Not Recommended** | Adding Hilt/Koin, migrating to multi-module Gradle, or rewriting `org.json` to `kotlinx.serialization` | Adds build/migration risk without solving demonstrated bottlenecks | High |

---

## K. Comprehensive Remediation Roadmap (Pass 1 — Superseded/Expanded by Part 2 Section G)

Batches are ordered by dependency and risk priority (release/CI safety and security/data-integrity first, followed by database reliability, performance/UI, and governance/documentation).

### Batch 1 — CI/CD Repair, Release Pipeline Parity & Supply-Chain Hardening
* **Objective:** Restore a working official Release build pipeline, fix the broken `main` instrumentation-test gate, and eliminate CI secret/supply-chain exposures.
* **Related Finding IDs:** `F-001`, `F-005`, `F-022`.
* **Exact Affected Components:** `.github/workflows/release.yml`, `.github/workflows/build.yml`, repository root (`gradlew`, `gradlew.bat`, `gradle/wrapper/*`).
* **Required Changes:**
  1. Add and commit the Gradle Wrapper (`9.7.0`) and invoke `./gradlew` in both workflows.
  2. Update `release.yml` to install Android SDK `platforms;android-37.1`, `build-tools;37.0.0`, `platform-tools`, enforce `set -euo pipefail`, `chmod 600 "$KEYSTORE_PATH"`, and `keytool -list` validation.
  3. Fix `build.yml` `room_tests` diff logic (`BEFORE_SHA..GITHUB_SHA` on `push`, `origin/${{ github.base_ref }}..GITHUB_SHA` on `pull_request`) and add `integration/security/*` and `app/schemas/*` to the trigger patterns.
  4. Pin all GitHub Actions to 40-char commit SHAs; scope Debug signing env vars strictly to `assembleDebug` (not global `GITHUB_ENV`); add `persist-credentials: false`, `concurrency`, and `lintDebug` to `build.yml`.
* **Dependencies:** None (must land first so all subsequent remediation batches are genuinely verified by CI!).
* **Regression Risks:** Misconfigured wrapper or SDK path could temporarily break CI; verify on a PR branch before merging.
* **Required Tests:** CI dry-run on PR touching `data/local/` and `integration/security/` confirming `connectedDebugAndroidTest` executes; verify `assembleDebug` signing check passes.
* **Acceptance Criteria:** `build.yml` triggers instrumentation tests on both PRs and `main` pushes modifying Room/security files; `release.yml` passes workflow validation and uses identical Gradle/SDK versions as `build.yml`; signing secrets never enter third-party action environments.
* **Verification Requirements:** Observe passing CI run numbers, artifact signature verification output, and `connectedDebugAndroidTest` logs.

### Batch 2 — Security Hardening (WebView, HTTP Client, Keystore & Platform Manifest)
* **Objective:** Close all confirmed security vulnerabilities and platform hardening gaps across authentication, networking, and credential storage.
* **Related Finding IDs:** `F-003`, `F-004`, `F-010`, `F-011`.
* **Exact Affected Components:** `HoYoLabLoginDialog.kt`, `HoYoLabClient.kt`, `BattleChronicleCollector.kt`, `HoYoLabCredentialStore.kt`, `AndroidManifest.xml`, `app/src/main/res/xml/data_extraction_rules.xml` (new), `app/src/main/res/xml/network_security_config.xml` (new), `app/build.gradle.kts`, `proguard-rules.pro`, `AccountExportMapper.kt`, `ChroniclePresentationMapper.kt`.
* **Required Changes:**
  1. Harden `HoYoLabLoginDialog`: HTTPS host allowlist in `shouldOverrideUrlLoading`, disable `allowFileAccess`/`allowContentAccess`/mixed content, call `cm.flush()` inside `removeAllCookies` callback, wipe `WebStorage`, clean up in `onRelease`, validate extracted cookie tokens.
  2. Harden `HoYoLabClient`: disable `followRedirects`/`followSslRedirects`, construct all URLs via `HttpUrl.Builder.addQueryParameter(...)`, validate numeric `uid`/`ltuid` and allowlisted `server`, add `writeTimeout`/`callTimeout` and max body size cap, sanitize all caught exceptions.
  3. Harden `HoYoLabCredentialStore`: isolate encrypted prefs file (with safe migration), add synchronization, use `.commit()` off-main-thread, set `.setKeySize(256)`, and separate `getExistingKey()` from `getOrCreateKey()`.
  4. Add `network_security_config.xml` (`cleartextTrafficPermitted="false"`) and `data_extraction_rules.xml` (exclude credentials and DB from cloud/D2D); enforce `https://` for all remote image URLs in mappers; enable R8 (`isMinifyEnabled = true`, `isShrinkResources = true`) with verified keep rules.
* **Dependencies:** Batch 1 (so `HoYoLabCredentialStoreTest` runs in CI).
* **Regression Risks:** Overly strict WebView host allowlist could break HoYoLAB captcha or Google/Apple OAuth sign-in; R8 minification can break reflection-based JSON/Room/Compose code if keep rules are incomplete.
* **Required Tests:** `MockWebServer` redirect/query-injection/error-sanitization tests; WebView URL allowlist unit tests; updated `HoYoLabCredentialStoreTest` (missing key, concurrency); mapper `http://`/`file://` rejection tests; R8 release-build verification.
* **Acceptance Criteria:** Zero cookie forwarding on redirects; zero cleartext/local-URI image loads; zero unguarded WebView navigation; credential store passes crash-safety & concurrency tests.
* **Verification Requirements:** CI unit + `androidTest` pass + **physical-device login test** (standard email/password, captcha, and third-party OAuth if used) on both Debug and R8 Release builds.

### Batch 3 — Data Integrity & Deterministic Logic Fixes
* **Objective:** Eliminate silent roster-wipe bugs, multi-server mismatches, broken stat classification, inverted review-timestamp checks, permanent false freshness warnings, and duplicate-segment calculation bypasses.
* **Related Finding IDs:** `F-002`, `F-006`, `F-007`, `F-008`, `F-012`, `F-013`, `F-014`, `F-018`, `F-023`.
* **Exact Affected Components:** `HoYoLabClient.kt`, `AccountExportMapper.kt`, `StatPropertyCatalog.kt`, `GameKnowledge.kt`, `UpgradeCostKnowledge.kt`, `MaterialCatalogue.kt`, `UpgradeCostCalculator.kt`, `AccountIntelligenceEngine.kt`, `AccountSnapshotFreshnessAnalyzer.kt`, `CharacterBuildValidator.kt`.
* **Required Changes:**
  1. Make `HoYoLabClient` instantiable; fix `characters` section to emit `failed` when `detailedChars.length() == 0 && detailFailures.isNotEmpty()`; match `game_role_id == cleanUid` for `account_card`; populate `propertyMap` across batches before enriching; bound initial concurrency with a semaphore (e.g., 3); short-circuit character detail batches on auth-expiry retcodes.
  2. Fix `AccountExportMapper.intValue()` exact-integer validation and return `DataValue.Failed` for malformed `daily_note` containers/scalars.
  3. Index `displayName.uppercase()` and HoYoLAB `2000`–`2002` stat IDs in `StatPropertyCatalog`.
  4. Invert `reviewedAt.isAfter(retrievedAt)` to `reviewedAt.isBefore(retrievedAt)` in all three knowledge validators.
  5. Remove early `break` in `UpgradeCostCalculator` so overlapping/duplicate segments are always detected.
  6. Evaluate section freshness dynamically with explicit per-section thresholds and an injectable `Clock` in `AccountIntelligenceEngine` rather than threshold-less mapping-time evaluation.
  7. Verify Aloy (`rarity == 105`) handling in `CharacterBuildValidator` against real export data.
* **Dependencies:** Batch 2 (shares `HoYoLabClient` refactor).
* **Regression Risks:** Existing tests in `GameKnowledgeRecordValidatorTest` / `InvestmentShortlistEvaluatorTest` / `CharacterCapabilityKnowledgeTest` will need timestamp fixtures corrected (`reviewedAt >= retrievedAt`).
* **Required Tests:** `MockWebServer` tests for total detail-batch failure, multi-server card selection, auth-expiry abort; `StatPropertyCatalog` real HoYoLAB `property_map` tests; `UpgradeCostCalculator` duplicate-revision test; `AccountExportMapper` `NaN`/float/wrong-type tests; freshness threshold & stale-restore tests.
* **Acceptance Criteria:** All 9 findings verified fixed with dedicated regression tests and zero false freshness/stat-conflict warnings on a real complete export.
* **Verification Requirements:** Full unit test suite pass + physical-device account refresh & analysis check.

### Batch 4 — Database Retention, Deletion & Concurrency Hardening
* **Objective:** Prevent unbounded SQLite growth and history OOMs, add user data-deletion capability, fix query indexing, and tighten transaction boundaries.
* **Related Finding IDs:** `F-009`.
* **Exact Affected Components:** `IrminsulDatabase.kt` (schema v4 if `private_account_data` PK/index changes), `AccountSnapshotEntity.kt`, `PrivateAccountDataEntity.kt`, `AccountSnapshotDao.kt`, `PrivateAccountDataDao.kt`, `RoomAccountSnapshotStore.kt`, `RoomPrivateAccountDataStore.kt`, `app/schemas/.../4.json`, `IrminsulDatabaseMigrationTest.kt`.
* **Required Changes:**
  1. Add explicit snapshot retention/pruning in `RoomAccountSnapshotStore.save()` (keeping latest $N$ snapshots per `(uid, server)`).
  2. Add metadata-only snapshot history query (excluding chunk loading) and explicit `deleteAccountData(uid)` / `clearAll()` methods to both DAOs.
  3. Wrap `getLatest()` chunk reads in `withTransaction` and distinguish missing chunk rows from legacy pre-v2 data.
  4. Add `(uid, exportedAtEpochMillis)` index (or scope `getLatest` by `(uid, server)`) and align `PrivateAccountDataEntity` identity/cleanup; upgrade `IrminsulDatabaseMigrationTest` to use `MigrationTestHelper` with exported JSON schemas.
* **Dependencies:** Batch 1 (CI migration tests active).
* **Regression Risks:** Room schema v3->v4 migration errors could crash existing installs on upgrade; must test v1->v4, v2->v4, and v3->v4 thoroughly.
* **Required Tests:** `MigrationTestHelper` tests for all migration paths; `RoomAccountSnapshotStoreTest` tests for pruning, deletion cascade, missing-chunk error handling, and $> 2\text{ MB}$ round-trips.
* **Acceptance Criteria:** Storage size stays bounded across repeated syncs; users can erase all local account data; all migration paths pass on Android emulator.
* **Verification Requirements:** `connectedDebugAndroidTest` passing in CI + physical-device upgrade install over existing v3 database.

### Batch 5 — Performance, Compose Correctness, Accessibility & Architecture Cleanup
* **Objective:** Eliminate Compose crashes, layout bugs, main-thread jank, uncached asset parsing, and accessibility touch-target violations; introduce a lightweight `AppContainer`.
* **Related Finding IDs:** `F-015`, `F-016`, `F-017`, `F-018` (`WeaponShowcaseRow`), `F-019`.
* **Exact Affected Components:** `AppContainer.kt` (new), `MainActivity.kt`, `BundledCharacterProgressionCandidateRepository.kt`, `BundledWeaponAscensionCandidateRepository.kt`, `BundledEnhancementCatalogueRepository.kt`, `CharacterShowcaseSection.kt`, `ChronicleSections.kt`, `ChroniclePresentationMapper.kt`, `ChroniclePresentationRules.kt`, `AccountDataJsonPreviewDialog.kt`, `AccountAnalysisSection.kt`, `CharacterRecommendationCard.kt`, `CharacterEnhancementCalculatorSection.kt` (fix or remove if superseded by `EnhancementCalculatorSection.kt`), `AccountSection.kt`, `AccountSettingsSection.kt`.
* **Required Changes:**
  1. Add in-memory caching for bundled character, weapon, and visual metadata loaders.
  2. Fix `CharacterShowcaseSection` empty-list crash, wrap `CharacterShowcaseDetail` in a root `Column`, memoize sorting and use `LazyRow`, and resolve nested `LazyVerticalGrid` scroll conflict.
  3. Precompile `Regex` constants in `ChroniclePresentationMapper`/`Rules`, memoize Compose mappers/lookups, and move `AccountDataJsonPreviewDialog` line splitting to `Dispatchers.Default`.
  4. Fix `CharacterEnhancementCalculatorSection` (or delete if dead code after inspecting `EnhancementCalculatorSection.kt`) to eliminate rank/level mismatch, Composable I/O, and `+1` Mora stepper.
  5. Restore `48.dp` accessible touch targets on all expand/collapse `IconButton`s, migrate `LinearProgressIndicator` to lambda `progress`, add TalkBack semantics to element fallbacks/steppers, remove dead callbacks and unused imports in `MainActivity.kt`.
* **Dependencies:** Batch 3 & Batch 4.
* **Regression Risks:** Visual spacing adjustments around `48.dp` touch targets; verify against `docs/NATIVE_UI_STANDARD.md` and Batch 10 design review.
* **Required Tests:** Compose UI tests for empty showcase, layout containment, touch targets; unit tests for cached asset loader behavior.
* **Acceptance Criteria:** Zero main-thread freezes when opening JSON preview or switching characters; TalkBack announces all controls clearly; all touch targets $\ge 48\text{ dp}$.
* **Verification Requirements:** CI unit tests + physical-device TalkBack and scroll/jank verification.

### Batch 6 — Repository Hygiene, Licensing Resolution & Documentation Reconciliation
* **Objective:** Remove committed personal account data and IDE state, resolve dataset licensing ambiguity, and align all repository documentation with verified implementation.
* **Related Finding IDs:** `F-020`, `F-021`.
* **Exact Affected Components:** `docs/genshin_865157206.json`, `.obsidian/`, `.gitignore`, `README.md`, `AGENTS.md`, `RELEASE_PROCESS.md`, `docs/SPECS.md`, `LICENSE`/`NOTICE`.
* **Required Changes:**
  1. Audit and remove `docs/genshin_865157206.json`; remove `.obsidian/` from tracking and add `.obsidian/` to `.gitignore`.
  2. Formally document and resolve the `genshin-db` and CC BY-SA 3.0 wiki EXP-curve licensing decision in `docs/SPECS.md` and attribution files.
  3. Reconcile `README.md`, `AGENTS.md`, `RELEASE_PROCESS.md`, and `docs/SPECS.md` (fix toolchain versions, navigation count, credential encryption statements, character showcase features, duplicate Section 23, out-of-order Section 3.16, and remove `?utm_source=chatgpt.com`).
* **Dependencies:** Batches 1–5 (so documentation reflects the remediated baseline accurately).
* **Regression Risks:** Low (ensure no tests reference `docs/genshin_865157206.json`).
* **Required Tests:** `gradle testDebugUnitTest` confirming no tests break after removing the personal export file.
* **Acceptance Criteria:** Zero personal account exports or `.obsidian/` files tracked in `main`; all docs match verified source behavior.

---

## L. Final Audit Verdict (Pass 1)

* **Overall Engineering Assessment:** **Suitable for continued development with restrictions — NOT production-ready.** The deterministic domain core and local-first architecture are genuinely well-founded, but release delivery is currently broken (`F-001`), CI silently skips instrumentation tests on `main` (`F-005`), WebView/HTTP authentication surfaces have confirmed exploitable weaknesses (`F-003`, `F-004`), and critical data-integrity/logic bugs exist in batch failure handling (`F-002`), stat classification (`F-006`), knowledge-review validation (`F-007`), freshness assessment (`F-008`), and unbounded Room growth (`F-009`).
* **Critical Unresolved Risks:** Broken `release.yml` (`F-001`), silent roster wipe on 100% character-detail failure (`F-002`), WebView navigation/session-cleanup exposure (`F-003`), OkHttp redirect cookie leakage & URL query injection (`F-004`), and bypassed `main` instrumentation CI gate (`F-005`).
* **Highest-Priority Remediation:** Execute **Batch 1** (fix `release.yml`, `build.yml` diff gate, and add `gradlew`) immediately, followed directly by **Batch 2** (WebView/OkHttp/Keystore/Manifest security hardening) and **Batch 3** (data integrity & domain logic fixes) **before** starting UI Revamp Batch 10 implementation.
* **Remaining Verification Requirements (Pass 2 Needed for 100% Static Coverage):**
  * Inspect the 29 excluded `presentation/` Kotlin files — highest priority: `AccountViewModel.kt`, `CodexScreen.kt`, `EnhancementCalculatorSection.kt`, `MaterialsPlannerSection.kt`, `WeaponEnhancementCalculatorSection.kt`, `WeaponPassiveLookup.kt`, `VisualsSection.kt`, and `HomeDailyNoteSection.kt`.
  * Inspect `gradle/libs.versions.toml`, `settings.gradle.kts`, `build.gradle.kts`, `version.properties`, `proguard-rules.pro`, and the 16 excluded unit test files (`AccountViewModelTest.kt`, `domain/validation/*Test.kt`, `presentation/*Test.kt`).
  * Inspect `docs/genshin_865157206.json` for PII/token hygiene and Aloy `rarity` representation before deleting it.
  * Execute `gradle testDebugUnitTest`, `gradle connectedDebugAndroidTest`, `gradle lintDebug`, and `gradle assembleDebug` / `assembleRelease` in an Android SDK 37.1 runtime.
* **Areas Requiring Physical-Device Testing:**
  * HoYoLAB WebView login flow (email/password, captcha, and third-party OAuth) after adding the URL host allowlist and `WebStorage`/cookie cleanup (`F-003`).
  * Real-device HoYoLAB multi-channel sync, multi-server account card matching, and real `property_map` stat classification (`F-002`, `F-006`, `F-012`).
  * In-place upgrade migration over an existing installed Room v3 database (`F-009`) and R8-minified Release APK smoke testing (`F-011`).
  * TalkBack accessibility traversal, 48.dp touch target ergonomics, and 2 MB JSON preview scroll/open latency (`F-017`, `F-019`).
* **Areas Requiring Additional External Validation:**
  * CVE/vulnerability scan of exact dependency versions in `gradle/libs.versions.toml`.
  * Legal/licensing review of bundling `genshin-db` assets and CC BY-SA 3.0 Fandom Wiki EXP tables inside an MIT-licensed Android distribution (`F-020`).

---

## Completeness Gate (Pass 1)

**Audit Status: PARTIALLY COMPLETE (Pass 1 of 2 — Access Limitations Explicitly Disclosed)**

* [x] Repository identity is confirmed (`berao609/Irminsul-codex`, `main`, `7022bfc43b883aa08856e8779c918922e85e1f96`).
* [x] Repository instructions were followed (`AGENTS.md`, `README.md`, `docs/SPECS.md`, `docs/NATIVE_UI_STANDARD.md`, `docs/UI_IMPLEMENTATION_BATCHES.md`, strict audit-only mode).
* [x] Full source inventory was created (all 326 zip entries / 129 production Kotlin files / 71 test files catalogued).
* [ ] All first-party production source areas were inspected — **Incomplete:** 99/129 (76.7%) inspected in full, 1/129 (`ChronicleSections.kt`) partial, 29/129 (`presentation/` remainder + `AccountViewModel.kt`) excluded due to attachment truncation.
* [x] Security audit was completed (for all inspected auth, WebView, API, Keystore, Manifest, and CI files; `CodexScreen.kt` and `AccountViewModel.kt` remain for Pass 2).
* [x] Data retrieval and integrity were inspected (100% of `api/`, `data/mapper/`, `data/repository/`).
* [x] Database and migration paths were inspected (100% of `data/local/`, schemas v1–v3, and `androidTest` migration tests).
* [x] Crash and edge-case analysis was completed (for all inspected production files).
* [x] Architecture was evaluated (with `AccountViewModel.kt` / `CodexScreen.kt` flagged for Pass 2 completion).
* [x] Performance was evaluated (static analysis completed; runtime profiling not available in this environment).
* [x] Concurrency and reliability were evaluated (`HoYoLabClient`, `BattleChronicleCollector`, `HoYoLabPrivateDataCoordinator`, `RoomAccountSnapshotStore`; `AccountViewModel` coroutine ownership remains for Pass 2).
* [ ] UI and accessibility were evaluated — **Partial:** 13 full + 1 partial UI files inspected; 29 `presentation/` files remain for Pass 2.
* [x] Deterministic calculations were evaluated (100% of `domain/analysis/`, `domain/validation/`, `data/catalogue/`).
* [ ] Tests and test gaps were evaluated — **Partial:** 54 full + 1 partial of 71 test files inspected; 16 unit test files excluded; live test execution unavailable in this environment.
* [ ] Build and release infrastructure were inspected — **Partial:** `app/build.gradle.kts`, `build.yml`, `release.yml`, `AndroidManifest.xml`, `RELEASE_PROCESS.md` inspected; `gradle/libs.versions.toml`, `settings.gradle.kts`, `build.gradle.kts`, `version.properties`, `proguard-rules.pro` excluded.
* [ ] Dependencies and supply-chain risks were evaluated — **Partial:** CI supply chain & Gradle dependency aliases audited; exact dependency versions (`libs.versions.toml`) and Maven repos (`settings.gradle.kts`) remain uninspected.
* [x] Documentation consistency was evaluated.
* [x] Cross-system interactions were reviewed.
* [x] Findings were consolidated and deduplicated (`F-001`–`F-023`).
* [x] Root causes were identified.
* [x] Remediation roadmap was produced (Batches 1–6 in dependency order).
* [ ] CI results were verified where accessible — **Not accessible:** no GitHub Actions API or runtime shell available in this environment.
* [x] Unverified areas were explicitly disclosed.

---

# PART 2 — Irminsul Codex — Pass 2 Completion & Consolidated Full-Scope Audit Report

Pass 2 completed full static inspection of **all remaining 29 first-party production Kotlin files, `ChronicleSections.kt` in full, all 17 remaining unit test files, and all core Gradle/release configuration files (`libs.versions.toml`, `settings.gradle.kts`, `build.gradle.kts`, `version.properties`, `proguard-rules.pro`)**.

---

## A. Updated Executive Assessment

**Updated Engineering Verdict:** **Suitable for continued development with restrictions — NOT production-ready.**

Pass 2 inspection of `AccountViewModel.kt`, `CodexScreen.kt`, `EnhancementCalculatorSection.kt`, `WeaponPassiveLookup.kt`, `VisualsSection.kt`, and `gradle/libs.versions.toml` raised the overall severity profile of the presentation, concurrency, privacy, and reliability layers. In addition to the 23 findings from Pass 1, Pass 2 uncovered **15 new confirmed findings (`F-024`–`F-038`), including 6 new HIGH-severity defects** and definitive confirmation of `F-001` (AGP `9.3.1` vs Gradle `8.14.8` in `release.yml`).

**Most Serious New Findings Uncovered in Pass 2:**
* **Post-Sign-Out Account Data Exposure & Multi-Account Race (`F-025`, HIGH):** `clearSavedCredentials()` never clears `AccountViewModel` state (`snapshot`, `intelligenceOverview`, `pendingExport`), and `isInitialSignIn` only gates `CodexTab.HOME` — tapping **Visuals** or **Tools** after signing out exposes the signed-out user's entire account snapshot, roster, and Endgame records.
* **Startup & Daily-Note Refresh Triggers Full Account Export Storm + Duplicate Requests (`F-026`, HIGH):** `CodexScreen`'s `LaunchedEffect(Unit)` and Home's `onRefreshDailyNote` both call `refreshData()`, which unconditionally triggers `accountViewModel.analyzeAccount(...)` alongside `privateDataCoordinator.refresh(...)`. Every app startup, screen rotation, and Home Daily Note refresh fires **two parallel sets of duplicate `dailyNote` + `getGameRecordCard` calls plus a full ~15-request account export and a ~2 MB Room snapshot write**, violating `docs/SPECS.md` M56 and accelerating `F-009` storage bloat.
* **Uncaught `TransactionTooLargeException` Crash on "Copy full JSON" (`F-028`, HIGH):** `clipboardManager.setText(AnnotatedString(exportedJson))` passes ~1.98 MB JSON exports directly across Android's 1 MB Binder IPC buffer, crashing the app.
* **Main-Thread Keystore Crypto & Synchronous 2 MB File Writes (`F-027`, HIGH):** `CodexScreen` executes Android Keystore AES-GCM decryption (and legacy migration) synchronously during initial composition and writes ~2 MB JSON files to SAF `OutputStream` synchronously on the main thread.
* **Invisible Retrieval Errors on Visuals Tab (`F-029`, HIGH):** `CodexScreen` passes only `accountExportState.intelligenceErrorMessage` to `VisualsSection`, dropping `accountExportState.errorMessage`. When "Analyze Account" or "Refresh Analysis" fails due to network or auth errors, Visuals stops loading with **zero error feedback**.
* **Undisclosed Third-Party HTTP Call From Presentation (`F-030`, HIGH):** `WeaponPassiveLookup.kt` issues raw `HttpURLConnection` requests directly from `presentation/` to `https://genshin-db-api.vercel.app/api/v5/weapons`, bypassing `OkHttpClient`, `data/`, and `domain/`, leaking equipped weapon names to an unapproved third-party Vercel host despite weapon data already being bundled offline.
* **Non-Atomic Coroutine Guards & Check-Then-Act Races in `AccountViewModel` (`F-024`, HIGH):** `isRestoringSnapshot` and `isExporting` are mutated *inside* `viewModelScope.launch` rather than synchronously before launch, enabling concurrent duplicate syncs and restore-vs-refresh races (masked in unit tests by `UnconfinedTestDispatcher`).
* **Hidden Cross-Mode Filter Lockout in Enhancement Calculator (`F-033`, HIGH):** Switching between Character and Weapon preserves hidden `selectedElementFilter` / `selectedRarityFilter` values; selecting an Element on Character and switching to Weapon permanently empties the Weapon catalogue with no visible control to clear it.

---

## B. Final Repository & Source Coverage Matrix (Pass 1 + Pass 2 Combined)

* **Verified Repository / Branch / Commit:** `berao609/Irminsul-codex` · `main` · `7022bfc43b883aa08856e8779c918922e85e1f96`.

| Area / Classification | Total Files | Inspected (Full) | Excluded | Objective Coverage |
|---|---:|---:|---:|---:|
| **Production:** App Entry, Security, Login UI (`MainActivity`, `integration/security/`, `ui/`) | 3 | 3 | 0 | **100.0%** |
| **Production:** HoYoLAB API (`api/`) | 8 | 8 | 0 | **100.0%** |
| **Production:** Data Layer (`data/catalogue`, `export`, `local`, `mapper`, `repository`) | 32 | 32 | 0 | **100.0%** |
| **Production:** Domain Layer (`domain/analysis`, `model`, `repository`, `validation`) | 43 | 43 | 0 | **100.0%** |
| **Production:** Presentation & ViewModel (`presentation/`, `presentation/viewmodel/`) | 43 | 43 | 0 | **100.0%** |
| **TOTAL FIRST-PARTY PRODUCTION KOTLIN SOURCE** | **129** | **129** | **0** | **100.0%** |
| **Test Source:** Instrumentation (`app/src/androidTest/`) | 4 | 4 | 0 | **100.0%** |
| **Test Source:** JVM Unit (`app/src/test/`) | 67 | 67 | 0 | **100.0%** |
| **TOTAL AUTOMATED TEST SOURCE** | **71** | **71** | **0** | **100.0%** |
| **Build, Manifest, Schemas & CI Infrastructure** | 14 | 13 | 1 (`gradle.properties`) | **92.9%** |
| **Documentation & Reference Extracts** (`README`, `AGENTS`, `RELEASE_PROCESS`, `docs/*`) | 30 | 7 | 23 (history/CSS/HTML/JSON) | 23.3% |
| **Bundled Assets** (`app/src/main/assets/genshin_db/*`) | 19 | 0 | 19 (metadata & parser tests verified) | 0.0% |

**Remaining Non-Static Verification Limitations:** `gradle.properties`, `LICENSE`, raw bundled asset JSON payloads, `docs/genshin_865157206.json`, historical `docs/PROGRESS_MILESTONES.md`, and live execution of Gradle tasks, Android emulator tests, Android Lint, and GitHub Actions API queries remain unexecuted in this static-inspection environment.

---

## C. Pass 2 Specialist Findings (`F-024`–`F-038`) & Upgraded Pass 1 Findings

### Confirmed Upgrades to Pass 1 Findings
* **`F-001` (CRITICAL — Confirmed Definitive):** `gradle/libs.versions.toml:3` pins `agp = "9.3.1"` and `kotlin = "2.4.21"`. `.github/workflows/release.yml:34` configures Gradle `8.14.8` (incompatible with AGP 9.x) and omits the Android `37.1` SDK install, guaranteeing immediate build failure on any release tag.
* **`F-011` (MEDIUM — Confirmed):** `proguard-rules.pro` contains only 3 comment lines with zero keep rules.
* **`F-017` (MEDIUM — Expanded):** `GameDescriptionFormatter.kt:11-16` compiles 6 `Regex` objects per invocation; `VisualsSection.kt:300, 366, 474, 480`, `ChronicleSections.kt:365-366, 487`, and `EnhancementCalculatorSection.kt:494` perform unmemoized sorting/mapping during composition; `EnhancementCalculatorSection.kt:169, 346-356` runs $O(N \times M)$ linear roster scans per tile; `CodexScreen.kt:407` unmounts `EnhancementCalculatorSection` on close so opening the calculator repeatedly re-parses all 15 character JSONs, 511 KB gzip weapons, and reads `enhancement_visual_metadata.json` 3 times per open.
* **`F-019` (MEDIUM -> Expanded to HIGH UX/Accessibility Impact):**
  * `ScreenFeedbackSections.kt:22`: `ScreenErrorBanner` hardcodes dark background `Color(0xFF2B1618)` with `MaterialTheme.colorScheme.error` text (`#BA1A1A` in Light theme) — ~1.8:1 contrast ratio, nearly unreadable in Light mode.
  * `WheelNumberPicker.kt:27` + `AndroidManifest.xml:10`: Activity uses dark `@android:style/Theme.Material.NoActionBar`; in Light theme, native `NumberPicker` renders light/white numerals on a light `ModalBottomSheet` surface.
  * `EnhancementCalculatorSection.kt:683, 690, 696`: Material owned-quantity `−`, `+`, and `Set 0` controls are `20.dp` tall (far below 48.dp minimum); `CalculatorIconFilter` (`42.dp`) has an unlabelled `"✦"` "All" button.
  * `ToolsSection.kt:74` (`24.dp` `IconButton`), `ChronicleSections.kt:277` (`20.dp` `IconButton`), `ChronicleSections.kt:256` (deprecated `LinearProgressIndicator`), `CodexBottomNavigationBar.kt:33,40,48,55` (duplicate TalkBack icon + label announcements), and `MainActivity.kt:87-88` (deprecated `statusBarColor`/`navigationBarColor` on API 35–37).
* **`F-020` (MEDIUM — Expanded):** `ChroniclePresentationMapperTest.kt:22` also embeds a real UID (`"865157206"`) and IGN (`"Leywin"`) in test source.
* **`F-021` (LOW — Expanded):** `gradle/libs.versions.toml` proves `README.md:113-121` toolchain versions are severely obsolete (`AGP 9.3.1`, `Kotlin 2.4.21`, `Coroutines 1.11.0`, `Room 2.8.5`, `Compose BOM 2026.11.01`, `compileSdk 37.1`, `targetSdk 36`, `Gradle 9.7.0` vs README's `AGP 8.5.0`, `Kotlin 2.0.0`, `compileSdk 34`); `README.md:46` claims Weekly Resin Discounts are displayed, but `HomeDailyNoteSection.kt` never renders `remainResinDiscountNum`; `CodexScreen.kt:316` instructs the user to "enter your UID manually" in Account even though manual text entry was removed.

---

### New Pass 2 Findings (`F-024`–`F-038`)

#### `F-024` — [HIGH] Confirmed Concurrency Defect — Non-Atomic State Guards, Missing Job Ownership, and State Flashing in `AccountViewModel`
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/viewmodel/AccountViewModel.kt` (`restoreLatestSnapshot`, `analyzeAccount`, `retrieveAccount`, `analyzeSnapshot`, lines 54–238).
* **Technical Evidence:**
  * Lines 56 vs. 62 and 144 vs. 147 check `_uiState.value.isRestoringSnapshot` / `isExporting` synchronously on the caller thread, then mutate those flags *inside* `viewModelScope.launch`. Two calls before the launched coroutine executes both pass the guard and spawn duplicate concurrent operations.
  * `analyzeAccount` (lines 132–136) calls `restoreLatestSnapshot(normalizedUid)` and immediately launches `uiState.first { !it.isRestoringSnapshot }; retrieveAccount(...)`. Because `isRestoringSnapshot` is not set synchronously, `first { !it.isRestoringSnapshot }` can resolve immediately on `false`, racing restore against network retrieval (masked in `AccountViewModelTest` by `UnconfinedTestDispatcher`).
  * No `Job` references are stored for `restoreJob`, `retrieveJob`, or `queuedAnalyzeJob`, so obsolete work cannot be cancelled on sign-out or UID switch; `isExporting` is not reset in a `finally` block if cancelled.
  * `analyzeSnapshot` (line 211) clears `intelligenceOverview = null` before recomputing, blanking out visible analysis cards during every refresh.
* **Root Cause:** Asynchronous flag updates inside `launch` without synchronous state reservation, job handles, or `Mutex`/actor serialization.
* **Recommended Correction:** Reserve `isRestoringSnapshot` / `isExporting` synchronously (or serialize via a single `Job` / `Mutex` per workflow); track and cancel `restoreJob`/`retrieveJob` on UID switch and `clearAccountState()`; reset `isExporting`/`progress` in `finally`; retain previous `intelligenceOverview` while `isAnalyzingIntelligence = true` until replacement succeeds.
* **Required Regression Tests:** `StandardTestDispatcher` tests in `AccountViewModelTest` verifying rapid double `analyzeAccount()` deduplicates to 1 network call, `analyzeAccount()` properly waits for `restoreLatestSnapshot()` on non-unconfined dispatchers, and `clearAccountState()` cancels in-flight jobs and prevents stale emission.
* **Related Findings:** `F-025`, `F-026`.

#### `F-025` — [HIGH] Confirmed Privacy, Security & Lifecycle Defect — Sign-Out Leaves Account Snapshot Accessible, and Configuration Changes Destroy UI-Owned Sync State
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/CodexScreen.kt` (`clearSavedCredentials`, `isInitialSignIn`, `privateDataCoordinator`, lines 82–115, 322–337, 351, 398–450) and `AccountViewModel.kt`.
* **Technical Evidence:**
  * `clearSavedCredentials()` (lines 322–337) clears `credentialStore`, `prefs["uid"]`, and local Compose state, but **never clears `AccountViewModel`** (which has no reset/sign-out API) and never clears `selectedLineupCharacterIds`, `selectedCharacterId`, `visualsBackStack`, or `showEnhancementCalculator`.
  * Line 351 defines `isInitialSignIn = selectedTab == CodexTab.HOME && (uid.isBlank() || cookie.isBlank())`. Bottom navigation remains visible even on `isInitialSignIn`, allowing navigation to **Visuals** and **Tools** where `accountExportState.snapshot` still renders the signed-out user's full account data.
  * `privateDataCoordinator`, `dailyNoteChannel`, `accountProfileChannel`, `exportedJson`, `selectedTab`, `showEnhancementCalculator`, and `isLoading` are held in plain `remember` inside `CodexScreen` rather than a `ViewModel`. Any configuration change (rotation, dark-mode toggle, foldable resize) destroys in-flight `scope.launch` refreshes, discards `dailyNote`/`accountProfile`/`exportedJson`, resets navigation to `HOME`, and re-triggers `LaunchedEffect(Unit) { refreshData() }`.
* **Root Cause:** Screen/session state and private-channel orchestration live in a Composable (`CodexScreen`) instead of a lifecycle-surviving ViewModel.
* **Recommended Correction:** Move `privateDataCoordinator`, `dailyNoteChannel`, `accountProfileChannel`, and session sign-out/UID-switch orchestration into `AccountViewModel` (or a dedicated `SessionViewModel`); add `AccountViewModel.clearSession()` that cancels active jobs and resets `AccountExportUiState()`; hide bottom navigation / gate all authenticated destinations cleanly when signed out (or clearly show signed-out empty states with cleared ViewModel state); preserve tab/dialog state via `rememberSaveable` or ViewModel.
* **Required Regression Tests:** Unit test for `AccountViewModel.clearSession()` verifying in-flight fetch cancellation and state wipe; Compose UI test verifying signing out clears Visuals/Tools snapshot data.
* **Related Findings:** `F-024`, `F-026`, `F-009`.

#### `F-026` — [HIGH] Confirmed Reliability & Architecture Defect — App Startup, Screen Rotation, and Daily Note Refresh Trigger Full Account Export & Duplicate HoYoLAB Calls
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/CodexScreen.kt` (`refreshData`, `LaunchedEffect(Unit)`, `onRefreshDailyNote`, lines 145–257, 339–349, 565).
* **Technical Evidence:**
  * Line 345–349: `LaunchedEffect(Unit)` calls `refreshData()` on every app launch and every configuration change.
  * Line 565: Home's "Refresh" button (`onRefreshDailyNote`) also calls `refreshData()`.
  * Line 165: `refreshData()` unconditionally calls `accountViewModel.analyzeAccount(...)` alongside `privateDataCoordinator.refresh(...)` (line 213).
  * `refreshData()` has **no concurrency guard** (`if (isLoading) return`), so repeated taps launch overlapping `privateDataCoordinator.refresh()` coroutines whose out-of-order responses can overwrite newer results with older data.
  * Concurrently executing `analyzeAccount()` and `privateDataCoordinator.refresh()` fires **duplicate simultaneous requests** to `dailyNote` and `getGameRecordCard` (9 parallel HoYoLAB calls on launch!) plus 9+ sequential `character/detail` batches and appends another ~2 MB snapshot to Room on every launch — directly contradicting `docs/SPECS.md` Section 3.23 (M56) and `README.md:50, 207`.
* **Root Cause:** Conflation of lightweight private-channel refresh (Daily Note + Profile) with heavy portable-account synchronization inside a single `refreshData()` function triggered by `LaunchedEffect(Unit)`.
* **Recommended Correction:** Separate `refreshPrivateChannels()` (Daily Note + Account Profile only, triggered on startup or Home refresh, deduplicated in ViewModel) from explicit `analyzeAccount()` / full Battle Chronicle refresh (triggered only by explicit user action or when no cached snapshot exists); persist the `uid` and cookie cleanly only when changed rather than re-encrypting the cookie on every refresh (`CodexScreen.kt:151`).
* **Required Regression Tests:** Unit/ViewModel test verifying app startup with an existing cached snapshot calls `restoreLatestSnapshot` + private channels ONLY (0 calls to `AccountRepository.fetchAccountExport`).
* **Related Findings:** `F-009`, `F-018`, `F-024`, `F-025`.

#### `F-027` — [HIGH] Confirmed Performance & Reliability Defect — Main-Thread Keystore Crypto, SharedPreferences I/O, and Synchronous 2 MB File Writing
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/CodexScreen.kt` (lines 76–78, 130–141, 151, 275, 291, 323).
* **Technical Evidence:**
  * Line 78 executes `credentialStore.getCookie()` (Android Keystore binder IPC + AES-GCM decryption + potential legacy plaintext migration write) synchronously on the main thread during initial composition.
  * Lines 131–133 execute `JsonDocumentWriter.write(content) { context.contentResolver.openOutputStream(uri) }` (converting ~2 MB string to UTF-8 bytes and streaming to SAF storage) synchronously on the main thread inside `ActivityResultContracts.CreateDocument` callback.
  * Line 275 runs `json.toByteArray(Charsets.UTF_8).size` (~2 MB allocation) on the main thread; lines 151, 291, 323 execute Keystore `saveCookie`/`clearCookie` on the main thread.
* **Root Cause:** Synchronous I/O and crypto calls placed directly inside Compose `remember`, click handlers, and `ActivityResult` callbacks instead of `Dispatchers.IO`.
* **Impact:** Startup frame drops / StrictMode violations, and high ANR risk when saving JSON to cloud or slow SAF document providers.
* **Recommended Correction:** Move `JsonDocumentWriter.write(...)` and UTF-8 byte sizing into `scope.launch(Dispatchers.IO)` (or ViewModel); load/save/clear credentials asynchronously on `Dispatchers.IO` inside a session/credential controller with an initial loading state.
* **Required Regression Tests:** Unit/instrumentation test verifying SAF export writing and credential operations run off the main thread.
* **Related Findings:** `F-010`, `F-017`.

#### `F-028` — [HIGH] Confirmed Crash & Privacy Defect — "Copy full JSON" Crashes With `TransactionTooLargeException` on Real Exports
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/CodexScreen.kt` (line 575).
* **Technical Evidence:** `clipboardManager.setText(AnnotatedString(exportedJson.orEmpty()))` sends the entire pretty-printed account JSON over Android's Binder IPC to `ClipboardService`. Real Battle Chronicles exports (e.g., `docs/genshin_865157206.json` = **1.98 MB**) exceed Android's 1 MB Binder transaction buffer, throwing an uncaught `TransactionTooLargeException` (or `RuntimeException` wrapper) and crashing the app.
* **Root Cause:** Treating a multi-megabyte JSON document as clipboard-sized text without size bounds or exception handling.
* **Impact:** Guaranteed crash when users tap "Copy full JSON" on mature Genshin accounts; on smaller accounts, leaves full account JSON persisted in Android's system clipboard history.
* **Recommended Correction:** Remove raw multi-megabyte clipboard copy in favor of SAF Save / Android Share Sheet (`FileProvider` temporary file with `FLAG_GRANT_READ_URI_PERMISSION`, cleaned up promptly), OR strictly guard clipboard copy to a safe threshold (e.g., `<= 256 KB`) wrapped in `runCatching` with a clear fallback prompting "Save JSON" when larger.
* **Required Regression Tests:** Unit test for copy size guard / failure handling; physical-device test with a 2 MB export verifying no crash.
* **Related Findings:** `F-017`, `F-027`.

#### `F-029` — [HIGH] Confirmed UX/Correctness Defect — Account Retrieval & Auth Errors Are Completely Hidden on the Visuals Tab
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/CodexScreen.kt` (line 442) and `app/src/main/java/com/irminsul/codex/presentation/viewmodel/AccountViewModel.kt` (lines 183–202).
* **Technical Evidence:** When `analyzeAccount()` fails during network retrieval or HoYoLAB auth expiry, `AccountViewModel` sets `errorMessage` and leaves `intelligenceErrorMessage = null` (lines 153, 188, 200). `CodexScreen.kt:442` passes only `errorMessage = accountExportState.intelligenceErrorMessage` to `VisualsSection`, and `CodexScreen.kt:519`'s `ScreenErrorBanner` is only rendered for non-Visuals tabs.
* **Root Cause:** `AccountExportUiState` split retrieval errors (`errorMessage`) and analysis errors (`intelligenceErrorMessage`), but `CodexScreen` wired only the latter to `VisualsSection`.
* **Impact:** Users tapping "Analyze Account" or "Refresh Analysis" on Visuals when offline or with expired HoYoLAB cookies see the spinner vanish with zero explanation.
* **Recommended Correction:** Pass `errorMessage = accountExportState.errorMessage ?: accountExportState.intelligenceErrorMessage` to `VisualsSection` (and surface distinct actionable prompts for auth-expiry vs. offline errors).
* **Required Regression Tests:** Compose UI test simulating `AccountExportUiState(errorMessage = "network unavailable")` on `VisualsDestination.OVERVIEW` and `ACCOUNT_ANALYSIS`, verifying error text is rendered.
* **Related Findings:** `F-018`, `F-024`.

#### `F-030` — [HIGH] Confirmed Architecture, Security & Privacy Defect — Unapproved Third-Party Live HTTP Lookup in `WeaponPassiveLookup`
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/WeaponPassiveLookup.kt` (lines 19–65) and `app/src/main/java/com/irminsul/codex/presentation/CharacterShowcaseSection.kt` (lines 552–567).
* **Technical Evidence:**
  * Makes live HTTP GET requests via raw `HttpURLConnection` directly from the `presentation` package to `https://genshin-db-api.vercel.app/api/v5/weapons?query=...`, bypassing `OkHttpClient`, `data/`, and `domain/`.
  * Undisclosed third-party network traffic leaking the user's equipped weapon names to an unapproved Vercel endpoint, violating `docs/SPECS.md` Section 3.10 & Section 5.1.
  * Does not check `connection.responseCode == 200`, allows default `HttpURLConnection` redirects, reads unbounded response bodies, and silently swallows all exceptions (including any `CancellationException` if ever called in a cancelling context).
  * Redundant with the `genshin-db` weapon archive (`app/src/main/assets/genshin_db/english_weapons_7_2.gzip.b64`) already bundled offline inside the APK.
* **Recommended Correction:** Replace the live Vercel HTTP call with a cached offline lookup from the already-bundled `english_weapons_7_2.gzip.b64` asset inside `data/catalogue/` (keeping source/candidate attribution transparent), and remove `WeaponPassiveLookup.kt` from `presentation/`.
* **Required Regression Tests:** Unit test verifying weapon passive extraction from bundled `english_weapons_7_2.gzip.b64` with zero network calls.
* **Related Findings:** `F-017`, `F-018`, `F-020`.

#### `F-033` — [HIGH] Confirmed Functional Defect — Cross-Subject Filter State Leaks Across Character/Weapon Calculator Modes, Hiding All Weapons
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/EnhancementCalculatorSection.kt` (lines 110–113, 163–171, 307–333).
* **Technical Evidence:**
  * Selecting Character -> choosing an Element filter (e.g., `selectedElementFilter = "Pyro"`) -> navigating Back -> selecting Weapon hides the Element filter UI (`if (subjectType == EnhancementSubjectType.CHARACTER)` at line 326), yet `choices` (line 166) continues filtering `entry.element == selectedElementFilter`. Since weapons have `element == null`, **zero weapons match**, trapping the user on `"No items match these filters."` with no visible button to clear the element filter!
  * Likewise, selecting a Weapon rarity filter (`selectedRarityFilter = 5`) and switching to Character hides the Rarity filter UI (line 321), silently excluding all 4-star characters with no way to clear it.
* **Recommended Correction:** Clear `selectedElementFilter = null`, `selectedWeaponTypeFilter = null`, `selectedRarityFilter = null` when switching `subjectType` (lines 307–314), AND scope filter predicates strictly to the active `subjectType` (`subjectType != CHARACTER || selectedElementFilter == null || ...`).
* **Required Regression Tests:** Unit test for extracted calculator catalogue filter function verifying element filters do not affect `WEAPON` entries and rarity filters do not affect `CHARACTER` entries (or that switching subject type resets filters).
* **Related Findings:** `F-031`, `F-032`.

#### `F-031` — [MEDIUM] Confirmed Jetpack Compose Defect — State Mutation Inside Composition Lambda in `CalculatorMaterialRow`
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/EnhancementCalculatorSection.kt` (lines 664–675).
* **Technical Evidence:** `SubcomposeAsyncImage` mutates `useAlternateIcon = true` inside its `error = @Composable { ... }` slot lambda during composition instead of using the `onError` callback.
* **Recommended Correction:** Use `onError = { if (!useAlternateIcon) useAlternateIcon = true }` (matching `ChronicleSections.kt:317`) and render the neutral fallback glyph inside `error = { ... }`.
* **Required Regression Tests:** Compose UI check / static Lint verification.
* **Related Findings:** `F-017`, `F-019`.

#### `F-032` — [MEDIUM] Confirmed Concurrency/UI State Defect — Uncancelled Calculator Computation Opens Stale Dialog After Navigation
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/EnhancementCalculatorSection.kt` (lines 218–296, 378).
* **Technical Evidence:** `calculate()` launches into `scope.launch` without storing a `Job` or checking whether `selected` / `page` changed upon completion. Tapping `"‹ Change"` (line 378) while `calculating == true` leaves the calculation running; when it completes, line 293 sets `result = calculated`, popping open the Materials Dialog for the abandoned character/weapon on top of `CHOOSE_ITEM`.
* **Recommended Correction:** Track `calculationJob: Job?`, cancel it when leaving `PLAN` or changing selection, and verify the result matches the currently selected item before updating `result` (better: move calculation orchestration into a ViewModel).
* **Required Regression Tests:** Unit/ViewModel test verifying changing selection cancels in-flight calculation and discards stale output.
* **Related Findings:** `F-017`, `F-033`.

#### `F-034` — [MEDIUM] Confirmed Maintainability / Dead-Code Defect — 1,070+ Lines of Orphaned Legacy Planner UI Violating `NATIVE_UI_STANDARD.md`
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/MaterialsPlannerSection.kt` (575 lines), `CharacterEnhancementCalculatorSection.kt` (212 lines), `WeaponEnhancementCalculatorSection.kt` (283 lines), `EnhancementCalculatorSection.kt:713-720` (`CalculatorQuantityControl`), `DashboardMetrics.kt:31-99` (`DailyNoteMetricRow`, `MetricTile`), `ChroniclePresentationRules.kt` (unused in production).
* **Technical Evidence:** Zero production call sites invoke `MaterialsPlannerSection`, `CharacterEnhancementCalculatorSection`, or `WeaponEnhancementCalculatorSection` (superseded by `EnhancementCalculatorSection`). These orphaned files render inline `WheelNumberPicker`s (violating `docs/NATIVE_UI_STANDARD.md` Rule 6), duplicate preference keys (`character_plan_owned_*` / `weapon_plan_owned_*` vs `enhancement_owned_material_*`), and inflate APK/maintenance surface.
* **Recommended Correction:** Confirm with the project owner whether saved manual custom material rows (`manual_material_plan_rows_*`) still need a migration/viewer path; if not, delete the three orphaned UI files and dead helper composables (`CalculatorQuantityControl`, `DailyNoteMetricRow`, `MetricTile`). (Note: Keep intentionally staged domain foundation models/analyzers for M46–M52 unless explicitly retired.)
* **Required Regression Tests:** `gradle testDebugUnitTest assembleDebug` verifying clean removal with no broken references.
* **Related Findings:** `F-015`, `F-021`.

#### `F-035` — [MEDIUM] Confirmed Correctness Defect — Wall-Clock Drift on Parametric Transformer & Stale Daily Note Timers
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/HomeDailyNoteSection.kt` (`HomeTransformerMetric`, lines 202–250).
* **Technical Evidence:** `HomeTransformerMetric` counts down using `delay(1_000L); remainingSeconds -= 1` without anchoring to `dailyNoteChannel.retrievedAt` and system wall-clock time (`Instant.now()`). When the app is backgrounded/Doze-throttled or displays a cached `DailyNote` restored from Room hours later, the countdown displays stale pre-sleep values instead of actual elapsed time (and `HomeDailyNoteSection` never displays `retrievedAt` so users cannot tell how old the displayed Resin/Transformer numbers are).
* **Recommended Correction:** Pass `retrievedAt: Instant?` into `HomeDailyNoteSection`, display a clear `"Updated <relative time>"` timestamp, and compute live countdowns from `deadline = retrievedAt + initialSeconds` minus `Instant.now()` on each tick (clamped at 0).
* **Required Regression Tests:** Unit test for deadline-based remaining-seconds calculation across background/stale intervals.
* **Related Findings:** `F-008`, `F-026`.

#### `F-036` — [LOW] Confirmed Reliability/Maintenance Weakness — Implicit Java `Serializable` Persistence in `rememberSaveable` for `visualsBackStack`
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/CodexScreen.kt` (line 88).
* **Technical Evidence:** `var visualsBackStack by rememberSaveable { mutableStateOf(listOf(VisualsDestination.OVERVIEW)) }` relies on `Collections$SingletonList` / `ArrayList` implementing Java `Serializable` without a `listSaver`. Any refactor returning a non-`Serializable` `List` (e.g., `subList` or immutable collection wrapper) will crash `onSaveInstanceState` with `IllegalArgumentException: cannot be saved using the current SaveableStateRegistry`.
* **Recommended Correction:** Use an explicit `listSaver<List<VisualsDestination>, String>(save = { it.map(Enum::name) }, restore = { it.mapNotNull { n -> runCatching { VisualsDestination.valueOf(n) }.getOrNull() }.ifEmpty { listOf(VisualsDestination.OVERVIEW) } })`.
* **Required Regression Tests:** Unit test for saver round-trip and unknown-enum resilience.
* **Related Findings:** `F-025`.

#### `F-037` — [MEDIUM] Confirmed Edge-Case Defect — `WheelNumberPicker` `update` Block Sets `minValue` Before `maxValue`
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/WheelNumberPicker.kt` (lines 36–43).
* **Technical Evidence:** `picker.minValue = safeMinimum; picker.maxValue = safeMaximum` fails to handle range shifts where `safeMinimum > picker.maxValue` (Android `NumberPicker` clamps/invalidates state when `minValue` exceeds current `maxValue`).
* **Recommended Correction:** If `safeMinimum > picker.maxValue`, assign `picker.maxValue = safeMaximum` first, then `picker.minValue = safeMinimum`; otherwise assign `minValue` first, then `maxValue`. Also theme `NumberPicker` text color explicitly for Light/Dark modes (`F-019`).
* **Required Regression Tests:** Instrumentation test updating `WheelNumberPicker` from `1..10` to `20..90` and back to `1..10`.
* **Related Findings:** `F-019`.

#### `F-038` — [LOW] Confirmed Data-Fidelity Defect — `WeaponRosterRules` Collapses Distinct Equipped Weapon Copies Into First Instance
* **Location:** `app/src/main/java/com/irminsul/codex/presentation/WeaponRosterRules.kt` (lines 13–31) and `WeaponShowcaseSection.kt` (lines 115, 153–163).
* **Technical Evidence:** `equipped.groupBy { it.first.id }` groups by HoYoLAB's weapon template ID (`weapon.id`, e.g., two separate Favonius Swords at Lv. 90 R5 on Bennett and Lv. 40 R1 on Jean) and displays only `first.first`'s level and refinement (`Lv. 90 · R5`) with `equippedBy = ["Bennett", "Jean"]`, misrepresenting Jean's weapon level/refinement.
* **Recommended Correction:** Either show each equipped weapon instance individually (keyed by `"${character.id}:${weapon.id}"`) or display per-character level/refinement when grouped.
* **Required Regression Tests:** Update `WeaponRosterRulesTest` to cover two characters equipping different level/refinement copies of the same weapon template ID.
* **Related Findings:** `F-012`.

---

## D. Consolidated Master Findings Register (`F-001`–`F-038`)

| ID | Severity | Domain | Primary File(s) / Component | Summary | Status |
|---|---|---|---|---|---|
| `F-001` | **CRITICAL** | Build/Release | `.github/workflows/release.yml`, `libs.versions.toml` | Release workflow uses Gradle `8.14.8` against AGP `9.3.1` and lacks Android `37.1` SDK install, `set -euo pipefail`, `chmod 600`, `keytool` check | Confirmed Defect |
| `F-002` | **HIGH** | Data Integrity | `HoYoLabClient.kt`, `AccountExportMapper.kt` | 100% `character/detail` batch failure emits `partial` + `[]`, mapped as valid `Available(emptyList())` | Confirmed Defect |
| `F-003` | **HIGH** | Security | `HoYoLabLoginDialog.kt` | Unrestricted WebView navigation, unhardened file/content/mixed-content, 3P cookies, cookie-wipe race, un-wiped `WebStorage`, missing `onRelease` wipe | Confirmed Vulnerability |
| `F-004` | **HIGH** | Security | `HoYoLabClient.kt`, `BattleChronicleCollector.kt` | OkHttp follows redirects while forwarding manual `Cookie` headers; raw unencoded query interpolation | Confirmed Vulnerability |
| `F-005` | **HIGH** | Build/Release & Testing | `.github/workflows/build.yml` | `merge-base origin/main $GITHUB_SHA` produces empty diff on `main` pushes, silently skipping all `androidTest` suites; `integration/security/*` omitted | Confirmed Defect |
| `F-006` | **HIGH** | Data Integrity | `StatPropertyCatalog.kt` | Real HoYoLAB English `stat_name` values misclassified as `CONFLICT`; IDs `2000`–`2002` classified as `UNKNOWN` | Confirmed Defect |
| `F-007` | **HIGH** | Correctness | `GameKnowledge.kt`, `UpgradeCostKnowledge.kt`, `MaterialCatalogue.kt` | Inverted `reviewedAt.isAfter(retrievedAt)` rejects all legitimately human-reviewed records | Confirmed Defect |
| `F-009` | **HIGH** | Reliability / DB | `RoomAccountSnapshotStore.kt`, `AccountSnapshotDao.kt`, `PrivateAccountDataEntity.kt` | Unbounded ~2 MB snapshot growth, no pruning/deletion, OOM in `getHistory()`, non-transactional chunk reads, suboptimal `getLatest` index, missing `server` key | Verified Architectural Weakness & Defect |
| `F-016` | **HIGH** | Correctness / Perf | `CharacterShowcaseSection.kt`, `VisualsSection.kt`, `WeaponShowcaseSection.kt`, `LineupSimulatorSection.kt` | `characters.first()` crash on empty list; uncontained root siblings in `CharacterShowcaseDetail`; unmemoized sorts & eager 67+ `Row`s; nested `LazyVerticalGrid`s | Confirmed Defect |
| `F-024` | **HIGH** | Concurrency | `AccountViewModel.kt` | Non-atomic `isRestoringSnapshot`/`isExporting` check-then-act races inside `launch`, missing `Job` cancellation, `intelligenceOverview` cleared during refresh | Confirmed Defect |
| `F-025` | **HIGH** | Security / Architecture | `CodexScreen.kt`, `AccountViewModel.kt` | Sign-out does not clear `AccountViewModel` state; Visuals/Tools still show signed-out user's data; config change drops `CodexScreen`-owned state & syncs | Confirmed Defect |
| `F-026` | **HIGH** | Reliability / Architecture | `CodexScreen.kt` | Startup, rotation & Daily Note refresh unconditionally launch full ~15-request account export + duplicate `dailyNote`/`getGameRecordCard` calls + unguarded `refreshData()` races | Confirmed Defect |
| `F-027` | **HIGH** | Performance / Reliability | `CodexScreen.kt` | Main-thread Android Keystore AES-GCM decryption/migration during composition and synchronous ~2 MB SAF file write on main thread | Confirmed Defect |
| `F-028` | **HIGH** | Reliability / Privacy | `CodexScreen.kt` | "Copy full JSON" sends ~2 MB string over Android's 1 MB Binder IPC buffer, crashing with `TransactionTooLargeException` | Confirmed Defect |
| `F-029` | **HIGH** | Correctness / UX | `CodexScreen.kt`, `VisualsSection.kt` | `VisualsSection` receives only `intelligenceErrorMessage`, silently swallowing all retrieval/auth `errorMessage`s | Confirmed Defect |
| `F-030` | **HIGH** | Security / Privacy / Architecture | `WeaponPassiveLookup.kt`, `CharacterShowcaseSection.kt` | Undisclosed live third-party HTTP call (`genshin-db-api.vercel.app`) from `presentation/` via raw `HttpURLConnection` despite bundled offline weapon asset | Confirmed Defect |
| `F-033` | **HIGH** | Correctness / UX | `EnhancementCalculatorSection.kt` | Hidden Element/Rarity filter state persists across Character/Weapon switch, emptying Weapon catalogue with no UI control to clear it | Confirmed Defect |
| `F-019` | **HIGH** | UX / Accessibility | `ScreenFeedbackSections.kt`, `WheelNumberPicker.kt`, `EnhancementCalculatorSection.kt`, `CharacterShowcaseSection.kt`, `ChronicleSections.kt`, `ToolsSection.kt`, `CodexBottomNavigationBar.kt`, `MainActivity.kt` | Light-theme unreadable `ScreenErrorBanner` (~1.8:1 contrast) & dark-themed `NumberPicker` text; `20dp`–`24dp` touch targets; deprecated APIs; unlabelled/duplicate TalkBack semantics | Confirmed Defect |
| `F-008` | **MEDIUM** | Data Integrity / UX | `AccountExportMapper.kt`, `AccountSnapshotFreshnessAnalyzer.kt`, `AccountAnalysisSection.kt` | Empty thresholds + `assessedAt = exportedAt` permanently mark all sections `UNKNOWN` and show a permanent false confidence warning | Confirmed Defect |
| `F-010` | **MEDIUM** | Security | `HoYoLabCredentialStore.kt` | Async `apply()` + sync Keystore delete race, unsynchronized key creation, orphan key on `decrypt()`, missing `setKeySize(256)`, shared prefs XML | Confirmed Security Weakness |
| `F-011` | **MEDIUM** | Security | `AndroidManifest.xml`, `app/build.gradle.kts`, `proguard-rules.pro`, `AccountExportMapper.kt`, `ChroniclePresentationMapper.kt` | Missing `dataExtractionRules` (API 31+ D2D), missing `networkSecurityConfig`, `isMinifyEnabled = false` + empty `proguard-rules.pro`, unvalidated Coil image URI schemes | Confirmed Security Weakness |
| `F-012` | **MEDIUM** | Data Integrity | `HoYoLabClient.kt` | Multi-server `account_card` ignores `game_role_id == cleanUid`, omits `account_id` fallback, runs `preserve()` before `propertyMap` population | Confirmed Defect |
| `F-013` | **MEDIUM** | Data Integrity | `AccountExportMapper.kt` | `intValue()` truncates floats and maps `NaN`/`Infinity` to `0`; malformed `daily_note` container/fields conflated with `Missing` | Confirmed Defect |
| `F-014` | **MEDIUM** | Correctness | `UpgradeCostCalculator.kt` | Early `break` at `cursor == request.toLevel` silently ignores duplicate/overlapping cost segments | Confirmed Defect |
| `F-015` | **MEDIUM** | UX / Correctness | `EnhancementCalculatorSection.kt`, `CharacterEnhancementCalculatorSection.kt` | `+1` owned-quantity stepper unusable for million-unit Mora/EXP totals; rank/level mismatch in legacy calculator | Confirmed Defect |
| `F-017` | **MEDIUM** | Performance | `Bundled*Repository.kt`, `EnhancementCalculatorSection.kt`, `GameDescriptionFormatter.kt`, `ChronicleSections.kt`, `ChroniclePresentationMapper.kt`, `AccountDataJsonPreviewDialog.kt`, `AccountAnalysisSection.kt` | Uncached asset parsing on every open/calculate; per-call `Regex` compilation; $O(N \times M)$ tile scans; main-thread 2 MB JSON line split | Confirmed Performance Defect |
| `F-018` | **MEDIUM** | Reliability | `HoYoLabClient.kt`, `CharacterShowcaseSection.kt`, `HoYoLabPrivateDataCoordinator.kt` | Missing `writeTimeout`/`callTimeout`, uncapped HTTP bodies, unbounded burst concurrency, raw exception leakage, no auth-expiry abort, non-retryable passive failure | Confirmed Reliability Weakness |
| `F-020` | **MEDIUM** | Privacy / Governance | `docs/genshin_865157206.json`, `.obsidian/`, `ChroniclePresentationMapperTest.kt`, `assets/genshin_db/*`, `Genshin*ExperienceCurveCandidate.kt` | Real 1.98 MB export, real UID/IGN in tests, and `.obsidian/` tracked in `main`; `genshin-db` & CC BY-SA 3.0 bundled contrary to `SPECS.md` | Confirmed Governance / Privacy Issue |
| `F-022` | **MEDIUM** | Build/Release & Security | `.github/workflows/build.yml`, `.github/workflows/release.yml` | Actions pinned to mutable tags, Debug secrets in global `GITHUB_ENV`, no Gradle Wrapper, no dependency verification, no Lint gate | Confirmed Security / Build Weakness |
| `F-031` | **MEDIUM** | Correctness (Compose) | `EnhancementCalculatorSection.kt` | `CalculatorMaterialRow` mutates `useAlternateIcon` inside `error` composition lambda instead of `onError` callback | Confirmed Defect |
| `F-032` | **MEDIUM** | Concurrency / UX | `EnhancementCalculatorSection.kt` | Uncancelled calculator `scope.launch` opens stale Materials Dialog after user navigates back via `‹ Change` | Confirmed Defect |
| `F-034` | **MEDIUM** | Maintainability | `MaterialsPlannerSection.kt`, `CharacterEnhancementCalculatorSection.kt`, `WeaponEnhancementCalculatorSection.kt`, `DashboardMetrics.kt`, `EnhancementCalculatorSection.kt` | 1,070+ lines of unreachable legacy planner UI (violating `NATIVE_UI_STANDARD.md` Rule 6) and dead helper composables | Confirmed Dead Code |
| `F-035` | **MEDIUM** | Correctness | `HomeDailyNoteSection.kt` | Parametric Transformer countdown uses `delay(1000)` ticks unanchored to `retrievedAt`/wall-clock time; Daily Note omits `retrievedAt` display | Confirmed Defect |
| `F-037` | **MEDIUM** | Correctness / Edge Case | `WheelNumberPicker.kt` | `update` sets `minValue` before `maxValue`, corrupting `NumberPicker` when new `minValue` exceeds prior `maxValue` | Confirmed Defect |
| `F-023` | **LOW** | Correctness / Edge Cases | `CharacterBuildValidator.kt`, `CharacterFullUpgradePlanCandidateCalculator.kt`, `CharacterExperienceCalculator.kt` | Probable Aloy `rarity == 105` false build error; missing talent-ascension cap cross-check; synthetic-curve overflow guard | Probable Issue / Minor Defect |
| `F-036` | **LOW** | Reliability | `CodexScreen.kt` | `rememberSaveable` on `visualsBackStack` relies on implicit Java `Serializable` without an explicit `listSaver` | Confirmed Weakness |
| `F-038` | **LOW** | Data Fidelity | `WeaponRosterRules.kt` | Groups equipped weapons by template `weapon.id`, misreporting level/refinement when multiple characters equip separate copies of the same weapon | Confirmed Defect |
| `F-021` | **LOW** | Documentation | `README.md`, `AGENTS.md`, `RELEASE_PROCESS.md`, `docs/SPECS.md`, `CodexScreen.kt:316` | Severe drift across toolchain versions, nav destinations, manual UID entry instructions, weekly resin discount claim, security descriptions, duplicate Section 23 | Confirmed Documentation Drift |

---

## E. Updated Dependency & Supply-Chain Assessment (Pass 2 Verified)

* **Repository Hygiene (`settings.gradle.kts` — PASSED):** Enforces `RepositoriesMode.FAIL_ON_PROJECT_REPOS` and restricts resolution exclusively to `google()` (group-filtered in `pluginManagement`) and `mavenCentral()`. No untrusted third-party Maven repositories exist.
* **Dependency Footprint (`gradle/libs.versions.toml` — CLEAN):** Compact, purposeful dependency set (`agp 9.3.1`, `kotlin 2.4.21`, `ksp 2.3.12`, `composeBom 2026.11.01`, `room 2.8.5`, `coroutines 1.11.0`, `okhttp 4.12.0`, `coil 2.7.0`, `lucideIcons 2.2.1`, `org.json 20240303`, `junit 4.13.2`). No redundant DI frameworks, analytics SDKs, or overlapping networking libraries.
* **Remaining Supply-Chain Gaps:** Unpinned GitHub Actions tags (`F-022`), missing Gradle Wrapper (`gradlew`), absence of Gradle dependency checksum verification (`verification-metadata.xml`), and lack of automated vulnerability scanning on transitive dependencies.

---

## F. Cross-System & Adversarial Compound Failure Review

Pass 2 exposed four severe **compound failure chains** spanning multiple layers:
1. **Startup / Rotation -> Storage Exhaustion & Anti-Bot Rate-Limit Chain (`F-025` + `F-026` + `F-009` + `F-018` + `F-002`):** Every launch or rotation fires `refreshData()` -> 9 concurrent HoYoLAB requests (with duplicate `dailyNote` and `getGameRecordCard`) + batched `character/detail` calls -> if HoYoLAB rate-limits (`1034`) the detail batches, `F-002` saves a new ~2 MB snapshot claiming `Available(emptyList())` -> repeated launches steadily bloat Room with unbounded 2 MB snapshots (`F-009`) until `getHistory()` OOMs.
2. **Sign-Out -> Privacy Leak & Stale Overwrite Chain (`F-025` + `F-024` + `F-003`):** User signs out while a refresh is in flight -> `clearSavedCredentials()` leaves `AccountViewModel` untouched and uncancelled -> switching tabs to Visuals/Tools displays the signed-out user's roster, and if a second account signs in, the first account's in-flight coroutine can overwrite the new session's state while un-wiped `WebStorage` persists in WebView.
3. **Export -> Main-Thread Freeze / Binder Crash Chain (`F-027` + `F-028` + `F-017`):** Retrieving a 2 MB export allocates UTF-8 bytes on the main thread (`CodexScreen.kt:275`), opening Preview splits 50,000+ lines on the main thread (`AccountDataJsonPreviewDialog.kt:27`), tapping Copy crashes with `TransactionTooLargeException` (`CodexScreen.kt:575`), and tapping Save writes 2 MB synchronously on the main thread (`CodexScreen.kt:131`).
4. **Silent Error Dead-End Chain (`F-029` + `F-021` + `F-003`):** On expired session, tapping "Analyze Account" on Visuals fails silently (`F-029`); if the user re-authenticates via WebView and `fetchGenshinUid` fails, `CodexScreen.kt:316` instructs them to manually type their UID into an input field that no longer exists (`AccountSettingsSection.kt:75`).

---

## G. Final Updated Remediation Roadmap (Dependency-Ordered Batches)

All 38 findings (`F-001`–`F-038`) map cleanly into the six dependency-ordered batches below:

* **Batch 1 — CI/CD Repair, Release Pipeline Parity & Supply-Chain Hardening (`F-001`, `F-005`, `F-022`):** Add Gradle `9.7.0` Wrapper (`gradlew`); update `release.yml` to use `./gradlew`, install Android `37.1` SDK/build-tools, add `set -euo pipefail`, `chmod 600`, `keytool -list`; fix `build.yml` `room_tests` diff for `main` pushes & PRs and include `integration/security/*` + `app/schemas/*`; pin all Actions to commit SHAs; scope Debug signing env vars to `assembleDebug` only; add `persist-credentials: false`, `concurrency`, and `lintDebug`.
* **Batch 2 — Security & Platform Hardening (`F-003`, `F-004`, `F-010`, `F-011`, `F-030`):** Harden `HoYoLabLoginDialog` (HTTPS host allowlist, disable file/content/mixed content, async `removeAllCookies { flush() }`, `WebStorage.deleteAllData()`, `onRelease` cleanup); harden `HoYoLabClient` (`followRedirects(false)`, `HttpUrl.Builder`, numeric/server validation, timeouts, body cap, sanitized errors); harden `HoYoLabCredentialStore` (isolated prefs, locking, off-main-thread `.commit()`, `setKeySize(256)`, `getExistingKey()`); add `data_extraction_rules.xml` & `network_security_config.xml`; validate `https://` image URLs; enable R8 + keep rules in `proguard-rules.pro`; replace live `WeaponPassiveLookup` Vercel HTTP call with cached offline lookup from bundled `english_weapons_7_2.gzip.b64`.
* **Batch 3 — Session/ViewModel Ownership, Startup Sync Fix & Crash Elimination (`F-024`, `F-025`, `F-026`, `F-027`, `F-028`, `F-029`):** Move private-channel refresh, credential I/O, and SAF write dispatch out of `CodexScreen` into ViewModel/container; add `clearSession()` cancelling active jobs and wiping ViewModel + UI state on sign-out; gate all tabs cleanly on sign-out; decouple lightweight startup/Home private refresh from explicit heavy `analyzeAccount()` (eliminating duplicate calls and startup full exports); make `AccountViewModel` state guards atomic with explicit `Job` ownership and retain `intelligenceOverview` during refresh; pass `accountExportState.errorMessage ?: accountExportState.intelligenceErrorMessage` to `VisualsSection`; fix `TransactionTooLargeException` clipboard crash (replace with Share Sheet or bounded copy with safe fallback); fix dead-end UID-entry error copy (`CodexScreen.kt:316`).
* **Batch 4 — Data Integrity & Deterministic Logic Fixes (`F-002`, `F-006`, `F-007`, `F-008`, `F-012`, `F-013`, `F-014`, `F-018`, `F-023`, `F-035`, `F-038`):** Fix `characters` total detail-batch failure to emit `failed`; match `game_role_id == cleanUid` for `account_card`; aggregate `propertyMap` before enriching; bound concurrency and abort on auth expiry; fix `AccountExportMapper.intValue()` float/`NaN` & malformed `daily_note` mapping; index English display names + `2000`–`2002` in `StatPropertyCatalog`; invert `reviewedAt.isAfter(retrievedAt)` -> `isBefore` in all three knowledge validators; remove `UpgradeCostCalculator` early `break`; compute freshness dynamically against explicit per-section thresholds & `Clock`; anchor `HomeTransformerMetric` to `retrievedAt` + wall clock and display `retrievedAt`; resolve `WeaponRosterRules` duplicate weapon instances; verify Aloy `rarity == 105`.
* **Batch 5 — Room Persistence Retention, Indexing & Deletion (`F-009`):** Add bounded snapshot pruning inside `RoomAccountSnapshotStore.save()`; add metadata-only history DAO query; add `deleteAccountData(uid)` / `clearAll()` to both DAOs; wrap `getLatest()` chunk reads in `withTransaction` and fail explicitly on missing chunks; add `(uid, exportedAtEpochMillis)` index (or scope `getLatest` by `(uid, server)`) and align `private_account_data` identity; migrate `IrminsulDatabaseMigrationTest` to Room `MigrationTestHelper`.
* **Batch 6 — Compose Correctness, Performance, Accessibility, Dead Code & Docs (`F-015`, `F-016`, `F-017`, `F-019`, `F-020`, `F-021`, `F-031`, `F-032`, `F-033`, `F-034`, `F-036`, `F-037`):** Cache bundled character/weapon/visual metadata in memory; fix `EnhancementCalculatorSection` cross-mode filter leak (`F-033`), `CalculatorMaterialRow` composition mutation (`F-031`), uncancelled calculation dialog race (`F-032`), and owned-quantity usability (add wheel/preset increments for large Mora/EXP quantities); fix `CharacterShowcaseSection` empty-list crash, `CharacterShowcaseDetail` root container, `LazyRow` + memoized sorts, and nested `LazyVerticalGrid`s; fix `ScreenErrorBanner` Light-theme contrast, `NumberPicker` Light-theme styling & `minValue`/`maxValue` order (`F-037`), `48.dp` touch targets, TalkBack labels, `enableEdgeToEdge()`, and `visualsBackStack` explicit `listSaver` (`F-036`); precompile `Regex` constants (`GameDescriptionFormatter`, `ChroniclePresentationMapper`) and move JSON preview line splitting to `Dispatchers.Default`; delete 1,070+ lines of orphaned legacy planner UI (`F-034`); remove `docs/genshin_865157206.json`, anonymize test UID/IGN, ignore `.obsidian/`, resolve `genshin-db`/CC BY-SA 3.0 licensing, and reconcile all docs (`README.md`, `AGENTS.md`, `RELEASE_PROCESS.md`, `docs/SPECS.md`).

---

## H. Final Completeness Gate (Pass 2)

**Static Code Audit Status: COMPLETE (100% of first-party production Kotlin & automated test source inspected)**
**Full-Lifecycle Verification Status: PENDING RUNTIME EXECUTION & PHYSICAL-DEVICE VERIFICATION**

* [x] Repository identity confirmed (`berao609/Irminsul-codex`, `main`, `7022bfc43b883aa08856e8779c918922e85e1f96`).
* [x] Repository instructions followed (`AGENTS.md`, `README.md`, `docs/SPECS.md`, `docs/NATIVE_UI_STANDARD.md`, `docs/UI_IMPLEMENTATION_BATCHES.md`, strict audit-only mode).
* [x] Full source inventory created (326 archive entries catalogued).
* [x] **100% of first-party production source inspected** (129 / 129 Kotlin files).
* [x] Security & privacy audit completed across all layers (auth, WebView, HTTP, Keystore, Manifest, ProGuard, `CodexScreen`, `AccountViewModel`, `WeaponPassiveLookup`, CI).
* [x] Data retrieval, integrity, database, migrations, crash/edge-case, architecture, performance, concurrency, UI/accessibility, deterministic calculation, and documentation audits completed.
* [x] **100% of automated test source inspected** (71 / 71 files: 67 JVM + 4 `androidTest`).
* [x] Build, release, and dependency supply-chain configuration inspected (13 / 14 files; only `gradle.properties` excluded).
* [x] Cross-system adversarial review, deduplication (`F-001`–`F-038`), root-cause analysis, and dependency-ordered remediation roadmap (Batches 1–6) completed.
* [ ] **Live Runtime / CI Execution & Physical-Device Testing (Disclosed Limitation):** Executing `gradle testDebugUnitTest`, `gradle connectedDebugAndroidTest`, `gradle lintDebug`, `gradle assembleDebug` / `assembleRelease`, querying live GitHub Actions run logs, inspecting `docs/genshin_865157206.json` for accidental secrets before removal, and physical-device verification (WebView login, Light-theme contrast/pickers, 2 MB export handling, TalkBack, Room upgrade migration) require a Gradle/Android runtime and physical device outside this inspection environment.
