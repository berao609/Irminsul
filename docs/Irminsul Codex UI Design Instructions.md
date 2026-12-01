# Irminsul Codex — Unified UI Design Instructions

> Target: AI coding agents and contributors implementing the whole Irminsul Codex Android experience.
> Current implementation baseline: Kotlin, Jetpack Compose, and Material 3.
> Design Objective: A whole-app HoYoLAB-led experience modernization with high-fidelity Battle Chronicle compositions where applicable, a coherent global design system, strong Android usability, and disciplined quality.
>
> HoYoLAB references are the primary visual and interaction authority where applicable. Rework the app shell, navigation, Home, Visuals, Calculator/tools, Account, and Settings as one coherent experience. Existing layouts, components, navigation behavior, architecture, and implementation technology may be revised when a justified design or functional requirement supports the change. Preserve useful behavior and protected data/security invariants. Distinguish observed reference evidence, reasoned inference, and newly designed properties.

---

## 1. Binding Design Priorities

All UI work must follow these priorities:

1. Security, privacy, credential protection, account isolation, data integrity, deterministic calculations, and honest data states.
2. HoYoLAB visual and interaction fidelity as the primary global design authority where applicable.
3. Applicable screen-reference fidelity: Battle Chronicle for account, character, exploration, and game-mode composition; HoYoLAB Calculator for calculator workflows and presentation.
4. Functional correctness and preservation of useful existing behavior. Redesign or replace behavior when the approved experience requires it and the change is verified.
5. Android usability, accessibility, responsive behavior, and system integration.
6. Maintainability, performance, reliability, and simplicity. Prefer the least complex implementation that meets the requirements.
7. Anti-slop quality: remove noise without erasing meaningful reference identity.

When authorities conflict, protect the invariants in priority 1, follow the relevant visual/interaction authority, and adapt for Android usability and functional correctness. Existing layouts, components, architecture, and implementation technology are not automatically binding.

## 2. Design Authorities

### 2.1 HoYoLAB: Global Visual and Interaction Authority

The selected direction is **very close HoYoLAB recreation**, not a loose inspiration. HoYoLAB governs the app-wide design language:

- Global light and dark color systems, accent color, backgrounds, surfaces, outlines, and text hierarchy.
- App shell, navigation chrome, top bars, page headers, tabs, filters, segmented controls, buttons, inputs, selection states, dialogs, sheets, and feedback.
- Compact information density, spacing rhythm, control proportions, radii, and typography hierarchy.
- Common interaction patterns, including selection, expansion, horizontal carousels, filters, and progressive disclosure.
- Consistent behavior across Home, Visuals, calculators, Account, and Settings.

Recreate the visual and interaction intent without copying HoYoLAB source code, proprietary internals, or protected assets. Native Compose is the current baseline, not a mandatory implementation choice. A hybrid or WebView approach may be evaluated when it materially improves the result; it must pass security, privacy, accessibility, lifecycle, performance, reliability, and maintainability review. Do not make production behavior depend on unauthorized access or an unreliable external source.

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

Use the current Android implementation as the starting point, not as a mandatory rendering template. Select native, hybrid, WebView, or another suitable approach from documented evidence and trade-offs. Verify dependencies, minimum-supported platform, security boundaries, accessibility, and lifecycle behavior before adoption. Never add complexity or dependencies solely for visual effect.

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

HoYoLAB replaces Archival Gold as the global Irminsul Codex identity. The modernization establishes one semantic theme system for Light, Dark, and proposed time-adaptive atmospheres (dawn, day, sunset, and night). Theme behavior, user controls, local-time boundaries, and transition rules are finalized during Phase 1; the old fixed-Light/Batch 11 split is superseded.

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

- The current app renders a fixed Light appearance. This is an implementation fact, not a target-state restriction.
- Centralize semantic Light and Dark palettes and evaluate the four time-adaptive atmospheres as coordinated theme states, not separate design systems.
- Define whether manual theme selection, system-following behavior, or time-adaptive behavior is exposed during Phase 1; do not assume a selector or preference workflow without a documented decision.
- Use tonal separation to distinguish page background, content surface, elevated content, and interactive controls. Do not outline every surface.
- Use the smallest surface treatment that communicates grouping, elevation, or interaction.
- Preserve contextual imagery, gradients, and screen-specific treatments when they are part of the Battle Chronicle or game-mode reference.
- Ensure text, icons, disabled states, focus, selection, and system bars remain legible in every approved theme state.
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

### 5.6 Theme states and time adaptation

The unified theme system supports semantic Light and Dark palettes and evaluates four time-adaptive atmospheres inspired by Genshin Impact's loading-screen atmosphere: dawn, day, sunset, and night.

- Treat the four atmospheres as variants in one semantic theme system, not four independent design systems.
- Define local-time boundaries, transition behavior, launch/resume refresh, and next-boundary updates during Phase 1.
- Keep game-identity colors (rarity, elements, regions, and mode identity) semantically stable across themes.
- Keep the resolver deterministic and independently testable before UI integration.
- Manual theme selection and system-following behavior remain design decisions for Phase 1; do not invent a preference workflow.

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

Irminsul currently uses a fixed Light appearance and edge-to-edge rendering. Treat Light as the current baseline only; implement and verify all theme states defined by the unified theme system.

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
- Android-appropriate: designed for touch, accessibility, system behavior, and adaptive layouts, regardless of the selected implementation approach.
- Semantically accurate: Genshin element, rarity, region, and mode colors retain their meaning.
- Consistent: shared HoYoLAB tokens and common controls coexist with contextual screen layouts.
- Maintainable: select native Compose, hybrid, or WebView deliberately; avoid unnecessary dependencies and duplicated implementations.

The target is a coherent whole-app HoYoLAB-style Genshin companion with Battle Chronicle-level fidelity where applicable. It must not look like a generic dashboard, an unexamined website transplant, or a decorative game-menu clone.

## 16. HoYoLAB Experience Modernization

**Status:** Whole-app redesign approved. Phase 1 direction and appearance model approved by the project owner on 2026-12-01. Phase 1 specification recording is in progress; application implementation has not started.

**Scope:** Redesign the complete Irminsul Codex experience: app shell, navigation, Home, Visuals/Battle Chronicle, Enhancement Calculator and other tools, Account, and Settings. Existing layouts, components, navigation behavior, architecture, and implementation technology may change where a clear design or functional benefit justifies it.

**Design authority:**
- HoYoLAB is the primary global visual and interaction authority for app identity, shell, palette, typography, surfaces, controls, density, and interaction patterns.
- Battle Chronicle governs applicable account, character, exploration, and game-mode composition.
- HoYoLAB Enhancement Calculator captures govern relevant calculator workflows and presentation.
- Android usability, accessibility, touch behavior, responsive layouts, and system integration guide platform adaptation.
- Security, privacy, credential protection, account isolation, data integrity, deterministic calculations, and honest data states remain protected invariants.

**Reference provenance:** Label important design properties as (1) directly observed in a reference, (2) inferred from incomplete evidence, or (3) newly designed for Irminsul. The reference set is incomplete; do not claim full CSS cascade, runtime, responsive, or interaction recovery. Reasonable design decisions are allowed where evidence is missing, but must not be represented as extracted facts. Never fabricate account values, game facts, material costs, or source-backed behavior.

**Implementation choice:** Kotlin/Compose is the current baseline and preferred starting point, not a hard requirement. Evaluate native, hybrid, WebView, or another suitable approach when justified. Compare fidelity, Android UX/accessibility, security, privacy, data boundaries, performance, lifecycle, offline behavior, maintainability, dependencies, and complexity. Select the simplest approach that meets the outcome. No runtime dependency on HoYoLAB is assumed or required; any such dependency must be explicitly justified and pass security/reliability review.

**Phase 1 approval record (2026-12-01):**
- **Scope and authority:** Approved whole-app scope and reference hierarchy above. HoYoLAB governs global visual/interaction language; Battle Chronicle governs applicable account/game-mode composition; Calculator captures govern calculator workflows; Android governs platform adaptation.
- **Provenance:** Every important design property is labelled Observed, Inferred, or New design. The existing evidence limits in `docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md` remain binding; selector coverage is not runtime CSS proof.
- **Implementation decision:** Retain Kotlin/Jetpack Compose as the preferred implementation baseline. No evidence currently justifies hybrid/WebView or a production dependency on HoYoLAB. Re-evaluate only for a concrete requirement and documented trade-off.
- **Theme architecture:** One semantic theme system. It contains Light and Dark palettes plus four time-adaptive atmospheres (Dawn, Day, Sunset, Night). These are variants in one token system, not separate design systems. Genshin rarity, element, region, and mode identity colors retain their meaning across themes.
- **Appearance modes:** System (default) follows Android appearance; Light and Dark are manual overrides; Time-adaptive is an optional mode driven by device-local time.
- **Time-adaptive boundaries:** Dawn 05:00–07:00; Day 07:00–17:00; Sunset 17:00–19:00; Night 19:00–05:00. Re-evaluate at app launch and resume, update at the next boundary while active, and respond to local-time/time-zone changes.
- **Theme details still to specify:** Exact semantic palette values and how each time atmosphere relates to the Light/Dark palette pair must be defined in the Phase 1 design-system record before implementation. Do not infer this mapping.
- **Verified destination inventory:** Current source has Home, Visuals, Tools, and Account destinations, plus a centered AI entry action. Settings is not a standalone destination. Phase 2 must deliberately review the current arrangement and the older M54 three-destination decision; neither is automatically binding for the redesigned shell.
- **Current behavior inventory:** Home owns profile/account overview, Daily Note, and dashboard content; Visuals owns Chronicle and account-analysis views; Tools owns Calculator and lineup sandbox; Account owns HoYoLAB account/session and export workflows. Real-Time Notes remain Home-only. See the source inventory and existing data contracts before changing behavior.
- **Phase 1 status:** Direction and appearance model are approved. Close Phase 1 only after the detailed semantic token/component specification, reference-to-destination provenance map, and complete destination/behavior inventory are recorded and reviewed. No app implementation is authorized by this approval alone.

### Phase 1 — Reference and Design-System Reconstruction
- Reconcile all available HoYoLAB global, Battle Chronicle, and Calculator evidence.
- Inventory every app destination, current behavior, data contract, and important interaction before redesign.
- Define global semantic colors, Light/Dark palettes, dawn/day/sunset/night theme variants, typography, spacing, radii, surfaces, components, motion, and interaction states.
- Define theme mode behavior, local-time boundaries, transitions, launch/resume refresh, and next-boundary handling.
- Record observed, inferred, and newly designed properties; identify unresolved evidence and design decisions.
- Evaluate implementation approaches and document any architecture/technology change with its measurable benefit and trade-offs.

**Exit gate:** One approved whole-app design specification, theme model, reference/provenance record, implementation decision, and destination/behavior inventory.

### Phase 2 — Application Shell and Navigation
- Redesign global shell, navigation, headers, shared controls, and reusable interaction patterns.
- Review current navigation structure and reserved destinations; retain, change, or remove slots based on a coherent user workflow rather than preserving them by default.
- Establish theme integration, edge-to-edge behavior, insets, accessibility, and responsive foundations.

**Exit gate:** The shared shell and navigation implement the approved design system without breaking required destinations, state ownership, or account boundaries.

### Phase 3 — Core Experience: Home, Account, and Visuals
- Redesign Home and its account overview, profile, Daily Note, and dashboard content.
- Reconstruct Account and account-management surfaces.
- Rebuild Visuals, including Battle Chronicle overview, character roster/details, World Exploration, Spiral Abyss, Imaginarium Theater, and Stygian Onslaught where supported by account data.
- Keep Real-Time Notes on Home only.
- Preserve useful existing workflows and improve or replace weak interactions where justified.

**Exit gate:** Core destinations match the approved design direction, retain accurate source-backed content, and pass focused functional/regression tests.

### Phase 4 — Enhancement Calculator and Other Tools
- Reconstruct Calculator home, character/weapon selection, target setup, and material results against the approved Calculator workflow.
- Review and redesign all remaining tool surfaces for consistent task completion and information hierarchy.
- Preserve deterministic calculation rules and clearly label candidate or incomplete cost data. Automatic material lookup remains the intended workflow; do not require manual material entry as a substitute for missing lookup data.

**Exit gate:** Calculator and tool workflows are visually coherent, functionally correct, and honest about data coverage and uncertainty.

### Phase 5 — Settings and Theme Behavior
- Redesign Settings and all remaining preference/account-configuration surfaces.
- Integrate approved Light/Dark and time-adaptive theme behavior, including lifecycle and preference behavior defined in Phase 1.
- Remove obsolete theme rules, controls, and duplicate design tokens.

**Exit gate:** Settings, theme selection/adaptation, and all destinations behave consistently with the approved design system.

### Phase 6 — Integration, Optimization, and Acceptance
- Run focused unit, integration, Compose/UI, lint, security, and build checks appropriate to each changed layer.
- Compare implemented screens with references and approved inferred/new designs.
- Verify navigation, state restoration, account switching/sign-out, scrolling, selection, dialogs/sheets, keyboard behavior, insets, text scaling, accessibility, and empty/loading/stale/error states.
- Review performance, startup, memory, rendering, dependency size, and implementation complexity where the chosen technology warrants it.
- Record CI, emulator, artifact, and physical-device results separately. Do not claim physical-device acceptance until the user confirms it.

**Exit gate:** Whole-app acceptance criteria are met; unresolved issues and evidence limitations are documented.

### Modernization Rules
- Implement in phase order, with focused changes inside each phase. Do not restart completed work or create competing design authorities.
- Preserve useful behavior where it remains appropriate; redesign or replace it when the approved outcome requires it.
- Never weaken security, privacy, credentials, account isolation, data integrity, deterministic calculations, or honest failure states for visual fidelity.
- Do not fabricate source data, material costs, assets, or reference observations.
- Avoid unnecessary complexity, dependencies, duplicate implementations, and architecture changes without measurable benefit.
- Keep Real-Time Notes on Home only unless the user approves a scope change.
- Existing preferences (no rarity filter, no user-controlled roster sorting, newest-first release order) remain unless deliberately revised.
- Capture before/after evidence and focused regression tests for each meaningful screen/workflow change.
- Do not declare a phase complete without its exit gate and recorded verification evidence.
## 17. Consolidated Android Interaction and Surface Standard

This section consolidates Android interaction and surface guidance. HoYoLAB and Battle Chronicle evidence is summarized in `docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md`. Apply these rules with the implementation approach selected for the modernization; preserve Android usability without flattening a distinctive reference screen.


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
