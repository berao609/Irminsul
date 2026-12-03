# HoYoLAB UI Reference and Evidence

**Purpose:** Single consolidated reference for HoYoLAB source evidence, Battle Chronicle screen composition, calculator patterns, design tokens, and reconstruction limits. It supports the whole-app HoYoLAB Experience Modernization.

**Authority:** Use this file for reference observations, source provenance, token evidence, and uncertainty. Use `docs/Irminsul Codex UI Design Instructions.md` for binding whole-app design decisions, implementation selection, phases, and quality gates. Kotlin/Compose is the current baseline, not a mandatory rendering technology.

## 1. Reference hierarchy

- **HoYoLAB:** Global visual and interaction language for common chrome, palette, typography, surfaces, controls, density, and interaction patterns.
- **Battle Chronicle:** Composition authority for applicable account, character, exploration, and game-mode screens. Preserve distinctive layout, artwork prominence, information hierarchy, contextual surfaces, and mode identity.
- **Calculator:** Task-flow and compact data presentation reference. Adapt interactions to Android and current approved product decisions.
- **Android:** Touch behavior, accessibility, system integration, responsive layout, and platform interaction authority. The implementation may be native, hybrid, WebView, or another justified approach.
- **Irminsul:** Security, privacy, credential protection, account isolation, data integrity, deterministic calculation, and honest data states are protected invariants. Existing architecture and behavior may be redesigned when justified by the approved outcome.

Do not reproduce HoYoLAB source code, protected assets, or proprietary internals. A runtime WebView or external dependency is neither required nor categorically forbidden; evaluate it for authorization, security, privacy, reliability, lifecycle, accessibility, performance, and maintainability.

## 2. Scope

The modernization covers the complete app: shell/navigation, Home, Visuals, Enhancement Calculator and other tools, Account, and Settings. Existing references directly cover only parts of Visuals/Battle Chronicle and the Calculator. Other surfaces require reasoned inference or new Irminsul design decisions, which must be labelled accordingly.

### Battle Chronicle / Visuals
- Account overview and progression summaries.
- Character roster and character details/showcase.
- World exploration overview and region detail.
- Spiral Abyss, Imaginarium Theater, and Stygian Onslaught records, where account data supports them.

Real-Time Notes belong on **Home only**. Event Calendar, Common Tools, TCG, and Serenitea Pot are not part of the Battle Chronicle reference reconstruction; their app destinations remain within whole-app review and redesign.

### Enhancement Calculator
Reference includes home, character selection, character materials, weapon selection, and weapon materials. The native calculator should support selection, current/target levels, character talent levels, calculation, and clear material totals, but the exact interaction pattern is governed by the current UI design instructions and product decisions. Reference captures do not mandate obsolete controls or layouts.

## 3. Evidence and source inventory

Current re-extraction was recorded against `main` at `3a28d714dd9f5d44431832c52663526ca67e71cf` (2026-11-29). This is a historical evidence snapshot; verify newer repository state before relying on it.

### HTML captures (12)
Calculator:
- `docs/calc-home.html`
- `docs/calc-char-select.html`
- `docs/calc-char-matts.html`
- `docs/calc-weap-select.html`
- `docs/weap-calc-matts.html`

Battle Chronicle/account/modes:
- `docs/battle-chro.html`
- `docs/char-roster.html`
- `docs/char-view.html`
- `docs/explo.html`
- `docs/abyss.html`
- `docs/theater.html`
- `docs/stygian.html`

### CSS captures (3)
- `docs/calc-all.css` — calculator aggregate.
- `docs/batt-chronicle-all.css` — Battle Chronicle aggregate.
- `docs/m_55ae43ba.css` — retained shared stylesheet.

The four previously incomplete CSS aliases were intentionally removed. Do not recreate them. The older five-capture extraction is historical and superseded by the 12-capture audit.

### Capture validation snapshot
- All 12 HTML captures were inspected; none contains literal `[object Promise]`.
- The two aggregate CSS files are valid text CSS and passed structural brace-balance checks.
- CSS-to-HTML class-token coverage: Calculator 285/318 (89.6%); Battle Chronicle 783/821 (95.4%). This is selector coverage, not runtime style proof.
- Across captures: 273 style blocks (30 unique contents), 815 rules across unique blocks, 625 unique selectors, 249 property names, 922 property/value pairs, 726 inline-style attributes (113 distinct), 82 color literals in deduplicated inline CSS.
- Aggregate CSS is useful for common/token evidence, not guaranteed complete per-route cascade reconstruction.

## 4. HoYoLAB design token evidence

### Approved native scale
All captured HTML sets root `font-size:104.8px` and `--gpx:0.01rem`, so 1 gpx resolves to 1.048 CSS px in that captured environment. Irminsul's approved native adaptation is **1 gpx coefficient = 1 dp for layout and 1 sp for typography**. This is intentionally not a literal CSS-pixel conversion. Preserve coefficients and centralize the mapping.

### Typography
Common source sizes: 8, 9, 10, 12, 14, 16, 18, 20, and 22 gpx. Common weights: 400, 500, 600, 700. Line heights are contextual; observed examples include 10–40 gpx. Avoid promoting every observed size into a global style. The token table and source evidence should inform shared roles, not create arbitrary type styles.

### Spacing and sizing
Recurring coefficients include 2, 4, 6, 8, 10, 12, 16, 20, and 24 gpx. Commonly observed values include:
- Page insets: 16 dp; compact 12 dp and 8 dp.
- Gaps: 4, 8, and 12 dp.
- Section spacing: 16–24 dp.
- Navigation icon: 24 dp.
- Avatar/icon frames: 16, 20, and 28 dp.
These are baselines, not rigid screen geometry. Reference composition may justify other dimensions.

### Radii
Common observed radii: 2, 4, 6, 8, 10, 12, 16, and 20 gpx. Pills use large sentinel radii. Use a consistent token family while matching contextual components.

### Palette evidence
Calculator aggregate includes:
- Dark blue/slate surfaces: `#0C0F1D`, `#1B1D2A`, `#242734`, `#343746`.
- Accent blue: `#657EF8`.
- Success: `#57D9AD`; information: `#4EA4DC`.
- Warm highlight: `#ECE5D8`; five-star gold: `#FFCC33`.

Battle Chronicle/shared source includes:
- Dark neutral surfaces such as `#2A2A2A`, `#333333`, `#2C323D`.
- HoYoLAB gold: `#D3BC8E`.
- Theater orange: `#F39001`.

The global theme baseline is defined in the UI Design Instructions. Keep app-global roles, Genshin semantic colors, and screen-context colors separate. Do not elevate a component- or region-specific color into a global token without evidence.

### Layout patterns and token use
- Common section header: leading icon/title, optional trailing action.
- Summary data: compact grouped values with primary and secondary hierarchy.
- Exploration: horizontal overview carousel; dedicated detail uses larger vertically stacked regional cards with progression context and progress bars.
- Character: artwork-led detail, horizontal selector, identity/progression, stats, weapon, artifacts, talents, and constellation information.
- Calculator: compact selection, filter/ownership context, target-level controls, material summary, and quantities.
- Flex rows, two-column utility grids, progress rows, compact icon badges, and expandable sections occur in source. Confirm page-specific selectors/screenshots before applying exact geometry.
- Region imagery, gradients, inline colors, and progress values are data/context-specific, not universal tokens.

## 5. Battle Chronicle screen composition

These are observed reference patterns and product translation guidance, not permission to invent data or copy source implementation.

### Account overview
Profile identity and summary metrics precede collectibles/progression counts and My Characters. Secondary summary metrics can collapse/expand. Real-Time Notes are a separate Home-only area.

### Character roster
Screenshot reference shows a four-column portrait grid with element indicators, levels, names, sorting/filter actions. Current Irminsul product decisions may remove controls that are not needed; do not resurrect them solely because the reference contains them.

### Character details
Large character art/background, horizontal portrait selector, character identity and progression, constellation/talent icon rows, stat panel, weapon, and artifact section. Portrait selection changes the displayed character in-place. Tested weapon/artifact/constellation/talent links in HoYoLAB navigate externally to Wiki; Irminsul's approved local progressive disclosure is intentionally different and should remain local.

### World exploration
Overview uses a compact horizontal carousel of region cards with emblem/name, Main Areas Only context, percentage, progress bar, and View More. Dedicated page uses larger vertical region cards with region identity, progression descriptor/level where available, percentage, progress, and contextual backgrounds. Do not hardcode account values or assume every card's visible affordance is interactive.

### Game modes
Spiral Abyss, Theater, and Stygian have distinct mode-specific layouts and records. Keep their identity and data hierarchy; reuse common framing only where it does not flatten their composition. Support period/cycle navigation only when source data and UI behavior justify it.

### Evidence limits
The seven-page screenshot reference is visual evidence but exact viewport measurements/dp conversion are incomplete. Rendered HTML cannot establish original component architecture, all responsive behavior, loading/error/selected states, or server logic. Static screenshot/capture evidence must not be mistaken for observed interactions.

## 6. Research and reconstruction rules

- Research is a one-time offline development process. Revisit only for a specific unresolved question or scope change.
- Separate directly observed behavior, screenshot/DOM evidence, stylesheet evidence, and implementation assumptions.
- Do not infer exact Android dp from CSS pixels or screenshot pixels without density/viewport context.
- Use relevant captures, selector evidence, and screenshots together; no single source proves complete runtime style.
- Reconstruct with the implementation approach selected in Phase 1, shared semantic tokens, and validated account data. Label each important property as directly observed, inferred, or newly designed.
- Use the existing approved game-art URL and caching flow; do not introduce another asset pipeline.
- Missing, zero, stale, unavailable, and failed data must remain distinct.
- Raw reference captures may contain personal account identifiers. Sanitize or restrict them before public repository use; do not repeat account values in derived docs.
- Check provenance/licensing before adding assets. A captured image or visible URL is not redistribution permission.

## 7. Reference artifact status and limitations

- 12 HTML captures and 3 CSS sources are the verified snapshot described above.
- CSS class coverage is incomplete at the per-class level, and 33 original stylesheet chunks are not retained individually (22 calculator, 11 Battle Chronicle).
- No browser `getComputedStyle()` snapshots are available; complete cascade/runtime parity is not claimed.
- Some feature palette literals in Kotlin were not exact source matches: Calculator 19/21, Battle Chronicle 9/10, Game modes 10/12. Unmatched values may be contextual/native choices, not automatically errors.
- The older 5-file source extraction was 211 KB of parsed inventory and is retained in Git history if needed. Its statements about undefined `--gpx` and missing calculator subpage coverage are superseded by the newer 12-capture extraction.
- The detailed raw CSS inventories were research output, not implementation instructions. Retrieve them from Git history only when a concrete selector/declaration question needs them.

## 8. Current source file role
This document is the concise reference/evidence layer. Do not append exhaustive class inventories or duplicated UI implementation rules. Update when source evidence, token evidence, screenshot references, or verified observations change. Do not use the Chronicle/Calculator captures as if they fully specify Home, Account, Settings, navigation, or every tool.
