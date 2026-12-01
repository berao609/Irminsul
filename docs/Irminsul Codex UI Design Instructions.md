# Irminsul Codex — Unified UI Design Instructions

> Target: AI coding agents and contributors implementing the Irminsul Codex native Android UI.
> Platform: Kotlin, Jetpack Compose, Material 3. This is not a Flutter project.
> Design Objective: Very-close HoYoLAB visual and interaction recreation as a native Android app, with high-fidelity Battle Chronicle screen compositions, disciplined anti-slop quality, and modern Android usability.
>
> Irminsul Codex must feel like a native HoYoLAB companion for Genshin Impact: use HoYoLAB as the global visual authority for app identity, color, surfaces, typography, controls, density, and interaction patterns. Reconstruct those patterns in Kotlin and Jetpack Compose. Preserve the distinctive Battle Chronicle composition on screens where it is the content reference. Never transplant a website, source code, or runtime dependency into Android.

---

## 1. Binding Design Priorities

All UI work must follow these priorities:

1. Functional correctness, data integrity, and preservation of existing behavior.
2. HoYoLAB design fidelity. The HoYoLAB mobile experience is the global authority for the app shell, palette, surfaces, typography, controls, density, and interaction language.
3. Screen-reference fidelity. Battle Chronicle remains the content-layout authority for applicable account, character, exploration, and game-mode screens.
4. Native Android usability, accessibility, responsive behavior, and system integration.
5. Anti-slop quality: remove noise and needless decoration without erasing meaningful reference design.
6. Maintainability within the existing Kotlin, Jetpack Compose, and Material 3 architecture.

When authorities conflict, apply the global HoYoLAB design language to shared chrome and common components, preserve the relevant Battle Chronicle composition inside its screen, and adapt only where Android usability or functional correctness requires it. Do not flatten a distinctive screen to force uniformity.

## 2. Design Authorities

### 2.1 HoYoLAB: Global Visual and Interaction Authority

The selected direction is **very close HoYoLAB recreation**, not a loose inspiration. HoYoLAB governs the app-wide design language:

- Global light and dark color systems, accent color, backgrounds, surfaces, outlines, and text hierarchy.
- App shell, navigation chrome, top bars, page headers, tabs, filters, segmented controls, buttons, inputs, selection states, dialogs, sheets, and feedback.
- Compact information density, spacing rhythm, control proportions, radii, and typography hierarchy.
- Common interaction patterns, including selection, expansion, horizontal carousels, filters, and progressive disclosure.
- Consistent behavior across Home, Visuals, calculators, Account, and Settings.

Recreate the visual and interaction intent in native Compose. Do not copy HoYoLAB source code, proprietary internals, or protected assets. Do not embed the website, load remote CSS/components, or make production UI depend on HoYoLAB availability.

The current reference set contains five calculator HTML captures, seven Battle Chronicle HTML captures, and three valid CSS sources: `docs/calc-all.css`, `docs/batt-chronicle-all.css`, and the shared `docs/m_55ae43ba.css`. The two aggregate stylesheets are the intentional replacements for the four deleted incomplete CSS files; do not recreate or rename the old files. Use `docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md` as the consolidated source, token, screen-reference, and evidence authority. The aggregates pass structural checks and contain no `[object Promise]` placeholders. Their HTML class-token coverage is 89.6% for Calculator and 95.4% for Battle Chronicle; this is not proof of complete cascade or runtime computed-style recovery. Thirty-three original hashed stylesheet chunks are absent individually, but that does not establish that their rules are missing from the aggregate files. No browser `getComputedStyle()` snapshots exist. Preserve these limitations, verify screen-specific selectors and responsive rules before relying on them, and label unresolved behavior rather than guessing.

### 2.2 Battle Chronicle: Screen Composition Authority

Battle Chronicle governs WHAT applicable account and Genshin screens present and HOW their content is composed. Preserve its relevant layout, character artwork prominence, identity hierarchy, background treatments, information grouping, progression presentation, and meaningful interactions.

Use `docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md` and the captured references. Distinguish observed facts from assumptions. Battle Chronicle is a development-time blueprint, not a runtime dependency.

### 2.3 Irminsul Anti-Slop Discipline: Quality Filter

- Every visible element must have a purpose.
- No generic AI-generated dashboard composition.
- No unnecessary cards, nested cards, badges, pills, borders, gradients, shadows, icons, or ornamental dividers.
- No redundant data or filler copy.
- Prefer spacing, alignment, and meaningful grouping over unnecessary containers.
- Maintain consistent typography, spacing, radii, and theme tokens.
- Preserve useful information density without sacrificing readability.
- Use abstractions only when they solve a recurring real problem.

These are quality filters, not rigid visual prohibitions. A reference-backed treatment is allowed when it contributes to identity, hierarchy, state, or composition.

### 2.4 Android: Platform and Touch Authority

The Android experience governs how the design works on-device:

- Comfortable, accessible touch targets and discoverable actions.
- Natural scrolling and gesture compatibility.
- Appropriate native navigation, dialogs, sheets, selection controls, and feedback.
- Edge-to-edge rendering with correct system-bar and gesture insets.
- Readable text, accessibility semantics, and content descriptions.
- Responsive layouts for supported screen sizes and orientations.
- Restrained motion and appropriate state preservation.

Use Jetpack Compose and Material 3 as the implementation foundation, not as a mandatory visual template. Verify resolved dependencies and minimum-supported platform before using newer APIs. Never raise the minimum Android version or add dependencies solely for visual effect without approval.

## 3. Battle Chronicles Fidelity Is High

High fidelity is the chosen direction. Do not reduce it to "inspired by" or a loose style reference.

### Preserve faithfully when applicable
- The reference screen's composition and recognizable layout.
- Character-first presentation and artwork prominence.
- Visual hierarchy, proportion, placement, and grouping.
- Section structure and meaningful background treatments.
- Contextual element, rarity, region, and mode identity.
- The relationship between summary information and detailed information.
- Meaningful interaction patterns and state transitions.

### Adapt only where needed
- Touch-target dimensions and interaction affordances.
- Android navigation and system insets.
- Accessibility, text scaling, and readability.
- Scrolling, sheet behavior, responsive layout, and state management.
- Web-specific mechanics that have no useful native equivalent.

Do not replace a distinctive reference layout with generic Material cards, a uniform vertical list, or a dashboard of metric tiles. Do not reproduce web awkwardness when a native interaction can preserve the intent more effectively.

Fidelity means preserving the design intent and composition, not copying pixels, web code, implementation internals, or every decoration.

## 4. Screen-Specific Visual Direction

Screens must share the Irminsul identity without being forced into one generic template.

| Screen / Area | Fidelity | Required direction |
|---|---|---|
| Character Showcase and Character Details | Highest | Character-first composition, prominent artwork, background identity, selector, character identity/progression, stats, weapons, artifacts, talents, constellations. |
| World Exploration | High | Reference-backed region identity, contextual backgrounds, progress presentation, overview/detail hierarchy, and region grouping. |
| Abyss, Theater, Stygian Onslaught, and other supported modes | High | Distinct mode identity, meaningful grouping, team/character presentation, records, results, and period navigation where supported by data. |
| Account Overview | High | Reconstruct reference hierarchy, account summary, collectibles/progression, and My Characters presentation. Keep dense data organized and scannable. |
| Home | Balanced | Clean and useful account overview; preserve established Real-Time Notes placement and avoid redundant account information. |
| Tools and Calculators | Utility-first | Fast task completion, correct calculations, clear inputs/outputs, compact material presentation, and comfortable touch controls. |
| Settings and secondary utility surfaces | Utility-first | Straightforward, accessible, restrained, and consistent with Android conventions. |

Real-Time Notes belong on Home only. Do not duplicate them in Visuals or other destinations.

Do not invent missing account values, exploration counts, records, or progress. Preserve distinctions between actual zero, missing, unavailable, stale, and failed retrieval states.

## 5. HoYoLAB Visual Identity and Theme

HoYoLAB replaces Archival Gold as the global Irminsul Codex identity. The current app uses a fixed Light appearance. There is no manual theme selector, system-theme observer, or theme preference persistence until the planned UI Revamp Batch 11.

### 5.1 Global Palette

Use the captured HoYoLAB Enhancement Calculator palette as the initial global baseline. Values are reference-derived starting tokens and may be refined only when further valid reference evidence or contrast testing supports the change.

| Role | Light | Dark |
|---|---|---|
| App background | #F6F9FB | #0C0F1D |
| Main surface | #FFFFFF | #1B1D2A |
| Elevated surface | #F1F4F9 | #242734 |
| Control surface | #ECEFF4 | #343746 |
| Outline | #DDE3EC | #40434C |
| Primary text | #1B1D2A | #FFFFFF |
| Secondary text | #40434C | #B2BDCE |
| Muted text | #8592A3 | #8592A3 |
| Primary accent | #657EF8 | #657EF8 |
| Accent container | #E1E7FF | #363F7E |
| Success | #238B6B | #57D9AD |
| Information | #287EAF | #4EA4DC |

Use the blue accent for primary actions, active navigation, selected controls, focus, links, and meaningful emphasis. Do not turn every icon, label, border, or surface blue. Keep success, information, warning, and error roles distinct from game identity colors.

### 5.2 Theme Behavior and Surface Hierarchy

- All shared app chrome and common controls currently use the HoYoLAB-derived Light semantic roles.
- Keep the existing Light and Dark palette tokens available for the planned Batch 11 implementation. Until then, render only the Light palette.
- Use tonal separation to distinguish page background, content surface, elevated content, and interactive controls. Do not outline every surface.
- Use the smallest surface treatment that communicates grouping, elevation, or interaction.
- Preserve contextual imagery, gradients, and screen-specific treatments when they are part of the Battle Chronicle or game-mode reference.
- Ensure text, icons, disabled states, focus, selection, and light system bars remain legible in the current fixed Light appearance.
- Do not use separate feature palettes to silently override global app chrome.

### 5.3 Archival Gold Retirement

Archival Gold (#D3BC8E dark / #8E6E35 light) is no longer the global app accent. Remove its use from global primary, secondary, active-navigation, focus, and generic selected-state roles during the theme migration.

Gold remains valid where it carries Genshin meaning or is part of a faithful contextual reference: five-star rarity, in-game reward/material identity, Battle Chronicle artwork or parchment details, and other explicitly reference-backed content. Do not recolor meaningful game identity to match the app accent.

### 5.4 Genshin Semantic and Contextual Colors

- Keep all seven element colors and rarity tones in shared semantic tokens with Light/Dark variants.
- Preserve element, rarity, region, character, and game-mode identity wherever it communicates game information.
- Ensure contrast in both themes; adjust bright tones for legibility rather than removing their identity.
- Keep selected, disabled, warning, error, success, and information states semantically distinct from Genshin identity colors.
- Theater, Stygian Onslaught, and Battle Chronicle may retain contextual palettes inside their content regions. They must not replace the global HoYoLAB shell or common control palette.

### 5.5 Game Assets and Contrast

- Continue using the existing approved dynamic Battle Chronicle JSON artwork URL flow and image-loading/cache path.
- Do not create a new asset pipeline or add a runtime Battle Chronicle dependency as part of UI reconstruction.
- White-on-transparent talent or constellation icons must have an appropriate high-contrast backing in both themes.
- Use permitted, curated assets when available. Do not approximate official Genshin marks with custom drawing if an appropriate permitted asset exists.
- Review provenance, license, and permission before introducing third-party assets. A visible URL or captured screenshot is not redistribution permission.
- Static assets should use Android-supported resource formats. Do not add an SVG renderer or dependency without checking existing support and getting approval when needed.

### 5.6 Planned UI Revamp Batch 11 — Time-Adaptive Theme

**Status:** Proposal only; not implemented.

- Replace the temporary fixed Light appearance with automatic local-time palettes inspired by Genshin Impact's loading-screen atmosphere.
- Proposed visual periods: dawn, day, sunset, and night. Exact time boundaries remain open for design review.
- Use centralized semantic palettes and smooth transitions while preserving fixed game-identity colors such as character rarity and elemental colors.
- Recalculate on app launch and foreground resume, and handle the next period boundary while the app remains open.
- Keep the time-period resolver deterministic and independently unit-tested before Compose integration.
- Do not add a manual Light/Dark/System selector unless separately approved.

## 6. Typography and Data Presentation

- Use the existing shared theme and typography roles. If available and licensing permits, Plus Jakarta Sans or Inter may be used as the primary sans-serif; inspect the actual assets and setup before assuming availability.
- JetBrains Mono is reserved for UIDs, copyable codes, and raw technical data such as JSON. Do not use it for general UI labels or prose.
- Use tabular numerals for changing or comparable values such as Resin, timers, character stats, artifact values, damage, levels, and record counts when supported by the chosen typeface.
- Maintain readable hierarchy among display titles, section headings, labels, supporting text, and values.
- Do not apply arbitrary font sizes repeatedly. Use shared styles for recurring roles; one-off sizes may be used when required by a reference composition.
- Preserve high information density when the reference calls for it, but do not allow text, labels, or stats to become cramped or unreadable.
- Shorten UI copy. Helper text should be brief. Put detailed technical explanations behind a deliberate information affordance when they are not essential to the task.

## 7. Iconography

Maintain a clear distinction between application icons and Genshin domain artwork.

### App UI icons
- Use the existing shared icon registry/wrapper (AppIcons) when present.
- Centralize icon choices, content descriptions, and size conventions.
- Do not scatter direct icon-library calls through feature composables.
- Use accurate, consistent icon metaphors and optical sizing.
- Do not assume Flutter packages or APIs exist in this Kotlin project.

### Genshin assets
- Use approved game assets through existing asset paths and Android-supported resource handling.
- Keep app-shell icons and solid game crests visually balanced when they share a row.
- Do not custom-draw approximations of official emblems when curated permitted assets are available.

Do not add icon dependencies without compatibility, maintenance, licensing, and size review.

## 8. Layout, Geometry, and Components

### 8.1 Spacing

Use the established 4dp/8dp spacing family (4, 8, 12, 16, 20, 24, 32dp) as the default. Reference composition may justify deliberate deviations. Do not distort proportions to force every gap into the scale.

### 8.2 Radii and Shape

- Keep related control shapes consistent.
- Apply the concentric-radius principle to genuinely nested surfaces: innerRadius = outerRadius - padding when it produces a coherent result.
- This is not a requirement to nest surfaces. Avoid unnecessary container nesting.
- Controls grouped within one form should use compatible shapes and sizes. Do not mix shapes arbitrarily.

### 8.3 Surface and Card Usage

- No card-itis. Do not place bordered cards inside bordered cards by default.
- Use surface, spacing, layout, imagery, and hierarchy instead of wrapping every content block.
- Metric tiles, cards, and containers are allowed when they reproduce the reference or improve comprehension, grouping, interaction, or accessibility.
- Do not force every screen into the same card-based structure.
- A component's visual treatment must serve its context; reuse behavior and tokens without flattening screen-specific design.

### 8.4 Shared Compose Components

Inspect the actual package tree and existing components before creating or extending primitives. Recommended patterns include:
- SurfaceGroup
- StatRow / MetricTile
- SectionHeader
- AssetGlyphBadge
- ElementAccentChip
- CodexSheet
- SkeletonBox

These are candidates, not a checklist. Do not build all of them preemptively. Introduce or reuse components when they solve an active, repeated need. Keep abstractions small and testable.

## 9. Navigation Shell and Android Interaction

Preserve existing functional destinations and AI behavior unless an approved implementation batch changes them.

### Main navigation
The intended five logical slots are:
[Home, Visuals, Center AI, Reserved Future Slot, Account]

- Keep the center AI action visually prominent and centered, with adequate spacing and non-overlapping hit targets.
- The reserved slot is layout space only until a real destination is approved and implemented. No fake route, dead click, or placeholder screen.
- Account must not be duplicated in a top-right header if it already has a bottom-navigation destination.
- Keep useful top-bar actions only when implemented and relevant.
- Inspect the current navigation implementation before changing its component. Do not assume a particular Compose API is available; verify project dependencies.

### Touch and behavior guardrails

- Interactive hit targets must be comfortably touchable and meet applicable Android accessibility guidance. Small visual icons may have larger invisible/semantic hit regions.
- Every control must perform the action it advertises. No fake buttons, decorative controls that look interactive, dead click handlers, or controls that only change color without a meaningful result.
- Selection, expanded/collapsed, loading, disabled, success, and error states must be clear.
- Prefer a simple tap when it is more discoverable than a gesture. Do not add hidden gestures without clear affordance.
- Horizontal scrolling must not conflict with vertical scrolling or back gestures.
- Sheets and dialogs must be dismissible, respect system insets, and keep essential controls reachable.
- Preserve state appropriately across navigation and configuration changes according to existing architecture.
- Use haptics only for meaningful events, respect system settings, and avoid repetitive feedback.
- Use Compose semantics and accessibility labels for actions and game artwork where needed.
- Do not implement interaction for appearance alone. Static presentation is acceptable when content is already visible and no interaction adds value.

## 10. Edge-to-Edge, Insets, and Adaptive Layout

Irminsul currently uses a fixed Light appearance and edge-to-edge rendering. Keep new and refactored screens consistent with the Light palette. Retain semantic Light/Dark palette definitions for the planned Batch 11 theme work.

- Use current Scaffold padding and Compose window-inset APIs appropriate to the project's dependency version.
- Do not hardcode device-specific status-bar, navigation-bar, or gesture offsets.
- Avoid double-applying bottom navigation, system-bar, or safe-drawing padding.
- Draw immersive backgrounds and scrolling content edge-to-edge where appropriate; keep interactive and readable content within safe areas.
- Maintain system-bar icon contrast for the active theme.
- Adapt to supported screen sizes and orientations without sacrificing the primary mobile hierarchy.
- Check text scaling, long names, and localized or variable-length content where relevant.
- Do not assume newer Android/Material APIs are available; verify the resolved version before implementation.

## 11. Motion, Feedback, and UI States

- Prefer content-matched loading placeholders (e.g., SkeletonBox) over blank screens with a lone spinner.
- Use compact progress indicators when they clearly communicate an active operation.
- Empty, expired, unavailable, and error states should explain the state concisely and provide a relevant action where possible.
- Do not conflate missing data, retrieval failure, stale data, or actual zero values.
- Use restrained transitions and animation. Typical short transitions around 150–250ms may be suitable, but duration and easing must match context. Do not apply motion everywhere.
- Avoid bouncy, floaty, or attention-seeking animation without a specific purpose.
- Feedback should be immediate and meaningful. Do not claim success before the action actually completes.
- Respect reduced-motion or platform accessibility behavior where applicable.

## 12. Copy, Density, and Action Hierarchy

- Keep labels and helper copy short, specific, and scannable.
- Avoid multi-paragraph disclaimers inside normal workflows.
- Put nonessential caveats behind a concise info affordance or expandable explanation.
- Do not duplicate values already visible in the screen header or another nearby region.
- Preserve the reference's useful density and visual grouping.
- Use one clear primary action when a screen has a dominant task. Secondary actions must remain visually subordinate but discoverable.
- Do not make every action gold or visually prominent.
- Controls, chips, labels, and badges must communicate a real state, identity, filter, or action. Remove filler.

## 13. Reference Research, Reconstruction, and Comparison

Battle Chronicles research is a one-time, offline development process. Repeat targeted research only when a concrete unresolved design question or new scope requires it.

### Research method
1. Read docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md and the relevant captured materials.
2. Inspect the relevant screenshots and states. Do not assume a screenshot proves interaction behavior.
3. Explore controls only when needed to resolve a real implementation question. Record observed behavior separately from assumptions.
4. Use screenshots and layout inspection together. Do not infer exact Android dp measurements from CSS pixels or screenshot pixels without accounting for scale and density.
5. Reconstruct the design locally with Compose, shared theme tokens, and app data.
6. Compare local screenshots against the reference and refine composition, scale, spacing, hierarchy, density, and interaction.
7. Keep the implementation offline and independent of the reference site.

### Evidence guardrails
- Do not invent reference behavior, measurements, colors, or structure. Distinguish confirmed observations from assumptions.
- Do not exhaustively inspect every control unless implementation needs it.
- Use docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md as the research record. Do not create duplicate reference documentation without a concrete need.
- Reference screenshots, DOM captures, and CSS are research artifacts, not production dependencies.
- Do not copy HoYoLAB source code, private implementation, or protected assets.
- Do not embed Battle Chronicles in WebView or load remote CSS, HTML, or components to recreate the design.
- Do not scrape Battle Chronicles at runtime, add a runtime reference inspector, or make UI rendering depend on Battle Chronicles availability.
- The app must render from its own Kotlin/Compose UI, design tokens, and validated local account data.
- Continue using the established approved artwork loading/cache path. Do not create an alternate asset pipeline as a UI shortcut.

## 14. Screen Review and Quality Gates

Before marking a UI task or batch complete, review the changed screen against these requirements:

### Design fidelity
- Does the screen preserve the intended Battle Chronicles composition, hierarchy, artwork prominence, grouping, and identity?
- Has a distinctive layout been flattened into generic cards or lists without a clear reason?
- Are backgrounds, colors, gradients, and decorations meaningful and reference-backed rather than arbitrary?
- Is the screen-specific visual personality preserved while remaining part of Irminsul?

### Anti-slop
- Is every component purposeful?
- Are there redundant cards, duplicated information, unnecessary borders, icons, badges, pills, or decoration?
- Is the information density appropriate to the reference and task?
- Are shared tokens and components used without forcing generic uniformity?

### Android usability
- Are touch targets comfortable, controls discoverable, and states clear?
- Are scrolling and gestures compatible?
- Are system insets, edge-to-edge, navigation, text scaling, and accessibility handled?
- Do sheets/dialogs work naturally on Android and keep content reachable?
- Are animations restrained and feedback meaningful?

### Technical integrity
- Does the UI preserve existing features and data correctness?
- Are missing, stale, unavailable, and failed states represented accurately?
- Are existing architecture and dependency constraints respected?
- Are tests/build checks run as appropriate?
- Is physical-device verification still required and clearly distinguished from automated verification?

Do not declare a batch complete without identifying unresolved regressions and the verification actually performed.

## 15. Final Design Standard

Irminsul Codex must be:
- HoYoLAB-faithful: a very-close native recreation of HoYoLAB's global visual and interaction language.
- Battle Chronicle-faithful: preserve the recognizable composition of applicable Genshin account, character, exploration, and mode screens.
- Purposeful: anti-slop principles remove noise, not identity or useful density.
- Native: designed for Android touch, accessibility, system behavior, and adaptive layouts.
- Semantically accurate: Genshin element, rarity, region, and mode colors retain their meaning.
- Consistent: shared HoYoLAB tokens and common controls coexist with contextual screen layouts.
- Maintainable: native Compose, existing project architecture, deliberate reuse, and no unnecessary dependencies.

The target is a native HoYoLAB-style Genshin companion with Battle Chronicle-level screen fidelity. It must not look like a generic dashboard, a transplanted website, or a decorative game-menu clone.

## 16. HoYoLAB Design Migration Plan

This plan governs the visual migration. It does not authorize screen implementation before the design specification is approved. Work must proceed in dependency order; do not mix unrelated feature changes into a visual migration batch.

### Phase 0 — Specification and Reference Audit (completed)

- This document is the approved project-wide design authority for the HoYoLAB visual direction and native implementation constraints.
- The current HTML/CSS source inventory has been rechecked and token extraction rerun. The replacement aggregate CSS files are `docs/calc-all.css` and `docs/batt-chronicle-all.css`; the four earlier incomplete files were intentionally deleted and must not be recreated.
- Confirmed token observations, source scale, palette cross-checks, class coverage, missing individual stylesheet references, and extraction limitations are recorded in `docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md`.
- Remaining selector/cascade/runtime gaps are explicit. Missing individual stylesheet chunks are not treated as proof that their rules are absent from the aggregates; no computed-style parity is claimed.
- The user has approved proceeding to native screen implementation using the available evidence, with unresolved details verified or labelled during implementation.

**Exit gate:** Passed for the Batch 10 scope. The approved next work is native Battle Chronicle and Enhancement Calculator fidelity implementation; Phase 0 does not certify complete CSS/runtime extraction.

### Phase 1 — Global Theme Foundation

- Replace the global Material light/dark schemes with HoYoLAB-derived semantic roles.
- Keep the app on a fixed Light appearance until UI Revamp Batch 11. Retain semantic Light/Dark palette definitions, but do not expose theme selection, persistence, or system-following behavior before then.
- Separate global app roles from Genshin semantic palettes and contextual Battle Chronicle/game-mode palettes.
- Retire Archival Gold from global app roles while preserving valid rarity and reference-specific gold.
- Consolidate duplicated calculator palette values into the global theme system where their roles genuinely match; do not blindly alias semantically different roles.
- Audit hard-coded colors and migrate shared components to theme roles.

**Exit gate:** the fixed Light scheme uses HoYoLAB semantic roles; no unintended global Archival Gold remains; semantic game colors remain intact. Runtime Dark appearance is deferred to Batch 11.

### Phase 2 — App Shell and Shared Components

- Reconstruct global navigation, top bars, page headers, tabs, buttons, inputs, filter chips, selection states, dialogs, sheets, and feedback using HoYoLAB patterns.
- Align shared spacing, radii, typography, control heights, and density with the reference.
- Preserve the existing five logical navigation slots and Center AI behavior. Do not create a fake destination for the reserved slot.
- Verify edge-to-edge, insets, accessibility, touch targets, and state behavior.

**Exit gate:** shell and reusable controls are coherent in the fixed Light appearance and do not regress navigation or AI behavior.

### Phase 3 — HoYoLAB Utilities and Enhancement Calculator

- Use the calculator captures as the highest-detail reference for compact selectors, ownership tabs, visual filter chips, target inputs, material summaries, rarity treatments, and action hierarchy.
- Preserve calculator functionality, calculations, material data, icon mapping, and ownership interactions.
- Match density and interaction patterns without copying web-specific awkwardness.
- Validate long lists, expanded/collapsed states, and empty/owned states in the fixed Light appearance. Validate Dark appearance in Batch 11.

**Exit gate:** calculator workflows remain correct and the complete interaction path matches the approved reference intent.

### Phase 4 — Account, Character Roster, and Character Details

- Apply the global HoYoLAB shell and common components.
- Preserve Battle Chronicle composition, artwork prominence, character selector behavior, identity/progression hierarchy, and detailed equipment/stat sections.
- Reconcile roster and character detail captures before implementation; do not infer unavailable interactions from static HTML alone.

**Exit gate:** recognizable reference composition, complete data presentation, and no loss of existing character functionality.

### Phase 5 — Exploration and Game Modes

- Migrate World Exploration, Spiral Abyss, Theater, and Stygian Onslaught.
- Preserve each screen's distinct Battle Chronicle structure, contextual artwork, mode identity, and supported record/progression hierarchy.
- Keep HoYoLAB palette authority on shared chrome and common controls; apply contextual colors only inside justified content regions.
- Preserve the distinction between zero, missing, stale, unavailable, and failed data.

**Exit gate:** each supported screen retains its own reference identity while remaining coherent with the global HoYoLAB shell.

### Phase 6 — Home, Account, Settings, and Remaining Surfaces

- Align Home, Account, and Settings with the HoYoLAB global design language.
- Keep Real-Time Notes on Home only.
- Remove remaining Archival Gold app-branding usage and obsolete duplicate palette definitions.
- Review secondary utility surfaces and any remaining theme consumers.

**Exit gate:** no unreviewed legacy global styling remains; all destinations respect the fixed Light appearance without obsolete theme controls or persistence.

### Phase 7 — Regression and Device Verification

- Run relevant unit tests, UI tests, lint, and release/debug builds.
- Compare screenshots against the captured references in the fixed Light appearance. Add Dark appearance comparisons in Batch 11.
- Test navigation, scrolling, selection, dialogs/sheets, keyboard behavior, insets, text scaling, accessibility, and empty/error/loading states.
- Record automated CI separately from physical-device results. Do not claim device verification until the user confirms it.
- Resolve visual regressions before declaring the migration complete.

### Migration Rules

- One phase or tightly related screen batch per implementation change.
- Do not combine visual migration with unrelated feature, data-model, networking, or architecture refactors.
- Preserve existing functionality and data correctness; visual fidelity never justifies fabricated data or broken behavior.
- Reuse the existing architecture and asset pipeline. Do not add dependencies or runtime web dependencies for visual convenience.
- Capture before/after evidence for each migrated screen.
- Keep the migration reversible by making focused changes and retaining semantic token boundaries.
- Do not start Phases 1–7 until Phase 0 has passed its user-approval exit gate.


## 17. Consolidated Native UI Interaction Standard

This section absorbs the former `docs/NATIVE_UI_STANDARD.md`. It is the native implementation policy; HoYoLAB and Battle Chronicle evidence is summarized in `docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md`. When the source reference and these native rules appear to conflict, follow Section 1 priorities and adapt for Android without flattening a distinctive reference screen.


### Surface and layout rules

- Borderless tonal surfaces are the default. Do not add borders, `BorderStroke`, or `OutlinedCard` to ordinary containers unless the reference or a meaningful functional distinction requires them.
- Avoid card-in-card nesting and excessive surface depth. Prefer page background, tonal contrast, whitespace, typography, and meaningful grouping. Reference-backed compositions may use distinct surfaces when needed.
- Repeated data should normally use flat rows, spacing, or subtle dividers rather than individual bordered cards.
- Keep surfaces, outlines, shadows, padding, and radii purposeful. These are quality defaults, not absolute bans that override reference fidelity.
- Use the established spacing family (4, 8, 12, 16, 20, 24, 32 dp) by default. Reference geometry may justify deviations.

### Calculator interaction baseline

Use the current approved calculator flow and active UI batch as the authority. General reference pattern: item selection, target setup, one calculation action, and readable material totals. Selection grids, filters, tabs, and controls are allowed only when approved for the current design. Do not reintroduce removed sorting/search/filter controls just because they appear in source captures or older standards.

- Prefer touch-based selection, steppers, and concealed wheel pickers over keyboard-entry controls for app-managed numeric values when the workflow supports them.
- Never place wheel pickers inline. Open them through a compact trigger in a modal sheet or dialog; dismiss after confirmation or outside tap.
- Material results should be a compact, readable list with aligned required/owned/remaining values. Unknown ownership or incomplete catalog data must not be treated as zero or complete.
- Preserve separate character talent inputs and valid ascension/level constraints. Do not fabricate rank, ownership, or material data.

### Screen-specific surface defaults

- **World Exploration:** region title and hierarchy on the page background; use contextual single-level tonal elements rather than an oversized enclosing card.
- **Tools:** flat headings and entries. Avoid wrapping a calculator in a Tools card.
- **Spiral Abyss and game modes:** use screen-specific composition and meaningful grouping. Do not force nested cards or generic tables when the reference provides another layout.
- **Account Overview:** use as the baseline for tonal contrast, typography, whitespace, and expansion affordances, subject to the current reference direction.


### Input, expansion, and accessibility

- Avoid keyboard-opening text fields for app-managed values when a suitable native selection control exists. This is a design preference, not a blanket prohibition; text input is appropriate when the task genuinely requires it. HoYoLAB authentication remains in its dedicated WebView flow.
- Expansion triggers should be visually restrained but have accessible descriptions and sufficiently large touch targets.
- Sheets/dialogs must be dismissible, respect insets, and keep primary controls reachable.
- Review all UI changes for borders, outlined containers, inline wheel pickers, and keyboard inputs; each hit is contextually reviewed rather than blindly rejected.
- Run relevant unit/UI tests and Debug builds. CI results and physical-device acceptance are separate evidence and must be reported accurately.

### Supersession

The standalone `NATIVE_UI_STANDARD.md` is retired by consolidation. Its rules are integrated here with context-sensitive exceptions for high-fidelity Battle Chronicle composition and the approved ongoing calculator redesign. This section does not authorize screen changes outside the active implementation batch.
