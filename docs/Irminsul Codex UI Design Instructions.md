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
- The approved appearance modes are System (default), Light, Dark, and optional Time-adaptive. Their behavior is specified in §5.6.
- Use one semantic token system with a Light and Dark palette family. Dawn/Day select the Light family; Sunset/Night select the Dark family. Do not create four independent palettes.
- Atmosphere-specific color deltas are not yet evidenced or approved. Until separately specified, each atmosphere uses its mapped Light/Dark palette without invented tint changes.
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

The unified theme system supports semantic Light and Dark palettes and four time-adaptive atmospheres inspired by Genshin Impact's loading-screen atmosphere. The project owner approved this mapping on 2026-12-01:

| Atmosphere | Device-local time | Palette family |
|---|---|---|
| Dawn | 05:00–07:00 | Light |
| Day | 07:00–17:00 | Light |
| Sunset | 17:00–19:00 | Dark |
| Night | 19:00–05:00 | Dark |

**Appearance modes**
- **System (default):** Follow Android's current Light/Dark appearance. Use the neutral Day atmosphere label; do not apply time-based switching.
- **Light:** Force the Light palette family. Use the Day atmosphere label; do not apply time-based switching.
- **Dark:** Force the Dark palette family. Use the Night atmosphere label; do not apply time-based switching.
- **Time-adaptive:** Select the atmosphere and mapped palette family from device-local time using the table above.

**Lifecycle and resolver requirements**
- Re-evaluate on app launch and resume.
- While active, schedule the next transition at 07:00, 17:00, 19:00, or 05:00 local time as applicable.
- Recalculate immediately when the device clock, date, or time zone changes.
- Use the device-local time zone; do not hardcode UTC or the Philippines time zone.
- Keep the resolver deterministic and independently testable. Inject a clock/time source for tests.
- At exact boundary times, the new interval is active: Dawn begins at 05:00, Day at 07:00, Sunset at 17:00, and Night at 19:00.
- Manual modes do not switch palette family at time boundaries.

**Palette constraints**
- Dawn and Day currently share the approved Light palette; Sunset and Night share the approved Dark palette. No separate numeric atmosphere tint values have been approved. Do not invent them.
- Atmosphere identity may be represented by the resolved state and later by additional semantic tokens only when supported by new evidence or an approved design decision.
- Keep Genshin identity colors (rarity, elements, regions, and mode identity) semantically stable across all palette families.

The Light/Dark semantic values are recorded in §5.1. The approved mapping is part of the completed Phase 1 design specification.

## 6. Typography and Data Presentation

- Use the existing shared theme and typography roles. If available and licensing permits, Plus Jakarta Sans or Inter may be used as the primary sans-serif; inspect the actual assets and setup before assuming availability. Do not bundle a font without license and repository-asset verification.
- JetBrains Mono is reserved for UIDs, copyable codes, and raw technical data such as JSON. Do not use it for general UI labels or prose.
- The captured native scale is 1 gpx coefficient = 1 sp. Common observed sizes are 8, 9, 10, 12, 14, 16, 18, 20, and 22 sp; weights are 400, 500, 600, and 700. These are source values, not a mandate to use every size as a global style.
- Approved shared role mapping (owner approval 2026-12-01): display 22sp/700; screen title 20sp/600; secondary title 18sp/600; section title 16sp/600; body 14sp/400; supporting body 12sp/400; compact label 10sp/500. 8–9sp is reserved for dense reference-backed metadata only and must remain legible at user text scaling. This role mapping is a New design decision, not a directly observed HoYoLAB style table.
- Use tabular numerals for changing or comparable values such as Resin, timers, character stats, artifact values, damage, levels, and record counts when supported by the chosen typeface.
- Maintain readable hierarchy among display titles, section headings, labels, supporting text, and values. Use contextual line heights and do not force one global line-height ratio.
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

Use the established 4dp/8dp spacing family (4, 8, 12, 16, 20, 24, 32dp) as the default. The reference also contains compact 2, 6, and 10dp coefficients; use them only where a specific composition supports them. Typical page insets are 16dp, with compact 12dp/8dp variants; common gaps are 4dp/8dp/12dp and section spacing is 16–24dp. Navigation icons are commonly 24dp. These are reference-derived baselines, not rigid geometry. Do not distort proportions to force every gap into the scale.

### 8.2 Radii and Shape

- The observed radius family is 2, 4, 6, 8, 10, 12, 16, and 20dp; pills use a large sentinel radius. Use this as a shared scale, selecting by component context rather than assigning every value a use by default.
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

### 9.1 Primary navigation

**Owner-approved Phase 2 primary navigation and nested-navigation contract (2026-12-01):**
- Use four evenly distributed primary destinations: **Home, Visuals, Tools, and Account**. No center gap, reserved slot, or placeholder destination.
- Make the selected destination clear through icon/label treatment and accessible semantics.
- Maintain an independent navigation stack for each primary destination. Switching tabs preserves each tab's current destination and working state; returning restores that tab's prior valid state.
- Nested destinations use a contextual title and a clear Back action. Android system Back and app-bar Back perform the same logical pop and must not close the app while an in-app destination remains on the stack.
- Keep bottom navigation visible on ordinary nested destinations.
- A genuinely full-screen expanded Visuals view hides bottom navigation completely. The expanded view provides an appropriate return action and restores the previous Visuals destination and working state, including selections, filters, and viewport position where supported.
- Other full-screen, system-owned, or modal flows may hide bottom navigation only when retaining it would interfere with the task or platform interaction; document the reason and restoration behavior.
- Deep links, dialogs, sheets, full-screen transitions, and system activities must not corrupt the selected tab or any nested stack.

### 9.2 On-demand, context-aware AI assistant

**Owner-approved direction (2026-12-01):** Irminsul AI is an on-demand assistant, hidden by default rather than a persistent floating control. Invocation must not consume a primary-navigation slot or obscure the active tool. The exact invocation affordance remains a Phase 2 shell decision; do not assume an Android-wide system gesture is available to an ordinary app.

- Provide a consistent assistant surface that can be invoked from relevant primary destinations and nested workflows without losing the user's current route, selection, or in-progress work.
- On invocation, compile the user's **current working context**, not merely the stored account JSON. This includes the active destination and route, selected entity, current tool configuration, user-edited or simulated state, relevant results, and supporting account facts where useful.
- Each feature owns a context adapter/provider that exposes its relevant state through a shared, typed context contract. Examples include character details, enhancement calculator, lineup simulator, interactive map, and external integrations such as Paimon.moe or Akasha. Add adapters as real features are introduced; do not build speculative empty integrations.
- The context compiler combines only the relevant adapter output and any necessary account/domain facts. It must not require each feature to implement a separate AI integration, and it must not create a duplicate account or tool-state store.
- Prefer structured, versionable JSON for the internal context contract. Keep serialization and provider transport behind boundaries so the context model is independent of the selected AI provider. Context is internal input, not a visible chat message or chatbox transcript.
- Context may include deterministic calculations and results from their authoritative application/domain owners. AI can interpret and help act on them, but must not replace deterministic calculations with guesses.
- Preserve provenance, source, freshness, assumptions, and data-quality states (available, stale, partial, missing, unavailable, or failed). Never turn missing values into zero or imply stale/partial data is current and complete.
- Generate or refresh context when AI is invoked or when a request requires newer relevant state. Do not continuously capture the screen or silently take screenshots, scrape rendered UI, or send the whole account by default.
- Send only the minimum context needed for the current request. Never include HoYoLAB cookies, passwords, session headers, provider keys, or other authentication secrets.
- External provider use requires user configuration and consent. The current AI sheet remains a UI shell until provider configuration, context transport, and message/response workflows are implemented; do not imply these capabilities are already active.
- The assistant may perform supported app actions through explicit application capabilities. It must not mutate arbitrary internal state. Show the proposed action and obtain confirmation before consequential, destructive, or persistent changes; preserve user control and report failures honestly.

### 9.3 Shared app bar and Settings access

- Use a consistent app-bar foundation with screen-specific title, navigation affordance, and relevant actions.
- **Owner-approved:** Show the Irminsul Codex app title only on Home. Other primary destinations use their own screen titles; nested destinations use their contextual page titles.
- **Owner-approved:** Settings is accessible only from within the Account screen. Do not place a Settings action in the shared app bar or on other primary destinations.
- On nested destinations, show Back and the nested screen title. Do not add a global Settings shortcut.
- Do not add unrelated actions to the header or repeat information already visible in the screen content.
- Account remains a primary destination. Do not add a second Account shortcut in the app bar.
- Settings owns app preferences such as appearance mode and other app-level configuration. HoYoLAB credentials, account switching, and export remain in Account unless a later approved information-architecture decision explicitly moves them.

### 9.4 Touch, state, and behavior guardrails

- Interactive hit targets must be comfortably touchable and meet applicable Android accessibility guidance (target at least 48dp where practical). Small visual icons may have larger semantic hit regions.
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


### Phase 1 consolidated design specification (2026-12-01)

The following record consolidates existing reference evidence and approved decisions. Provenance labels apply to each row: **Observed** means supported by captured HoYoLAB HTML/CSS or screenshot evidence; **Inferred** means a reasoned translation where direct evidence is incomplete; **New design** means an Irminsul decision not claimed as a HoYoLAB observation.

#### Global design-system baseline

| Area | Specification | Provenance / status |
|---|---|---|
| Light/Dark palette | Use the exact semantic roles and values in §5.1 as the initial global baseline. | Observed calculator palette, consolidated as global starting tokens |
| Global accent | HoYoLAB blue #657EF8 for primary actions, active navigation, selection, focus, and links. | Observed |
| Gold | Retire Archival Gold from global app roles; retain gold for five-star identity and reference-backed Chronicle content. | Observed + approved product decision |
| Typography source scale | 8, 9, 10, 12, 14, 16, 18, 20, 22sp; weights 400, 500, 600, 700. | Observed |
| Typography role mapping | Display 22/700; screen title 20/600; secondary title 18/600; section title 16/600; body 14/400; supporting 12/400; compact label 10/500. | New design; owner-approved 2026-12-01 |
| Spacing | Default 4, 8, 12, 16, 20, 24, 32dp; compact 2, 6, 10dp only when composition requires. Typical page inset 16dp; compact 12/8dp. | Observed coefficients, normalized native scale |
| Radii | 2, 4, 6, 8, 10, 12, 16, 20dp; large sentinel radius for pills. | Observed |
| Surface hierarchy | Page background, main surface, elevated surface, control surface, outline; borderless tonal grouping by default. | Observed + inferred Android adaptation |
| Motion | Restrained transitions; typical 150–250ms when motion clarifies state. | New design guidance |
| Touch/accessibility | Comfortable Android touch targets, semantic labels, text scaling, and reachable controls. | Android platform requirement |
| Common components | Headers, tabs, segmented controls, buttons, inputs, selection states, sheets/dialogs, progress rows, compact data rows, expandable sections, and material summaries. | Observed patterns, adapted natively |
| Component dimensions | Use source proportions where evidence exists; use Android accessibility dimensions where the web capture does not establish a safe touch size. Do not invent fixed heights globally. | Inferred |

The detailed palette table remains authoritative in §5.1. Typography, spacing, radii, component and motion rules remain authoritative in §§6–11. This consolidation does not create a parallel token namespace.

#### Atmosphere mapping (owner-approved)

| Atmosphere | Local interval | Palette family |
|---|---|---|
| Dawn | 05:00–07:00 | Light |
| Day | 07:00–17:00 | Light |
| Sunset | 17:00–19:00 | Dark |
| Night | 19:00–05:00 | Dark |

Appearance modes, lifecycle behavior, exact boundary semantics, and the prohibition on invented atmosphere tint values are specified in §5.6.

#### Reference-to-destination provenance

| Destination / area | Reference evidence | Provenance and limits |
|---|---|---|
| Global shell, typography, controls, palette | Shared CSS docs/m_55ae43ba.css, calculator CSS, captured calculator/Chronicle chrome | Observed where selectors and captures support it; shell details absent from captures are Inferred/New design |
| Home | No direct Home capture | New design using existing Home content and shared global language; do not claim Chronicle evidence specifies Home |
| Visuals: account overview | docs/battle-chro.html | Observed composition; dynamic account values and unsupported fields must remain absent/unknown |
| Visuals: character roster | docs/char-roster.html | Observed four-column portrait grid and element indicators; current product decisions remove rarity filtering and user sorting |
| Visuals: character detail | docs/char-view.html | Observed artwork-led composition, selector, identity/progression, stats, weapon, artifacts, talents, constellations |
| Visuals: World Exploration | docs/explo.html | Observed overview carousel and region detail hierarchy; region progress must be account-backed |
| Visuals: Spiral Abyss | docs/abyss.html | Observed mode-specific composition; only source-backed records and fields |
| Visuals: Imaginarium Theater | docs/theater.html | Observed mode-specific composition; only source-backed records and fields |
| Visuals: Stygian Onslaught | docs/stygian.html | Observed mode-specific composition; retain summary-only presentation where source data is limited |
| Tools: calculator home | docs/calc-home.html | Observed calculator entry and task hierarchy |
| Tools: character selection/materials | docs/calc-char-select.html, docs/calc-char-matts.html | Observed selection and material presentation; do not restore obsolete controls automatically |
| Tools: weapon selection/materials | docs/calc-weap-select.html, docs/weap-calc-matts.html | Observed selection and material presentation |
| Tools: Lineup Simulator | No direct HoYoLAB capture | New Irminsul tool design; preserve its four-character sandbox semantics unless revised |
| Account and authentication/export | No direct matching capture | Inferred/New design based on existing account workflows and Android security requirements |
| Settings and appearance preferences | No direct capture | New design; use Android conventions and the approved appearance contract |
| On-demand AI assistant | No direct matching capture; current feature is a UI shell | New design; hidden by default, invoked explicitly, and supplied with internal structured context from feature-owned adapters; provider/action workflows remain unimplemented |

The seven-page screenshot set is not present in the current repository tree; use the HTML/CSS evidence and preserve the limitations in docs/HOYOLAB_UI_REFERENCE_AND_EVIDENCE.md. Selector coverage is not computed-style or runtime proof.

#### Verified current destination and behavior inventory

This inventory describes the current source baseline, not the approved future navigation arrangement. Phase 2 may reorganize destinations but must account for these behaviors explicitly.

| Current destination / entry | Existing behavior and content | Important constraints |
|---|---|---|
| Home | Account profile/overview, Daily Note, Resin information, Visual Dashboard/account intelligence | Real-Time Notes remain Home-only; preserve cache/freshness/error distinctions |
| Visuals | Account/Chronicle overview, character roster and details, weapon roster, World Exploration, Spiral Abyss, Imaginarium Theater, Stygian Onslaught, Account Analysis | Use supported account payloads only; preserve newest-first roster order; no rarity filter or user sorting |
| Tools | Enhancement Calculator and four-character Lineup Simulator | Calculator uses automatic catalogue lookup and deterministic calculations; candidate costs remain labelled; no manual material entry as a substitute for missing lookup data |
| Account | HoYoLAB sign-in, credential management, account info, account data export preview/save, sign-out | Credentials remain protected; account switch/sign-out must clear prior-account state and prevent late results crossing account boundaries |
| Center AI action | Opens a bottom sheet / entry surface | UI shell only; no functioning provider configuration, send, or response workflow is claimed |
| Settings | No standalone destination or general appearance preference system in current source | Future surface; do not claim existing theme preference persistence |

Current shell has four destinations (Home, Visuals, Tools, Account) plus the centered AI action. Historical M54 three-destination documentation is not binding. Phase 2 decides the final structure. Do not create a fake route for reserved navigation space.

#### Implementation approach

Retain Kotlin/Jetpack Compose as the preferred baseline. The available references are development-time evidence only. No current requirement demonstrates a need for runtime HoYoLAB content, embedded reference pages, remote CSS, or WebView rendering. Keep the app independent of HoYoLAB availability and preserve the existing layered domain/data/integration boundaries unless a measured requirement justifies change.

**Phase 1 status:** Owner approved the whole-app design direction, atmosphere mapping, semantic palette baseline, and typography role mapping on 2026-12-01. Reference provenance, destination/behavior inventory, token/component guidance, and implementation baseline are consolidated here and in the reference evidence document. Phase 1 exit gate is closed. Phase 2 may begin; this approval does not authorize application implementation outside the phase scope.


**Exit gate:** One approved whole-app design specification, theme model, reference/provenance record, implementation decision, and destination/behavior inventory.

### Phase 2 — Application Shell and Navigation
- Implement the owner-approved four-destination shell (Home, Visuals, Tools, Account), independent per-tab navigation stacks, nested Back behavior, app-bar rules, and Settings placement.
- Remove the centered AI navigation action. AI remains hidden by default and is invoked explicitly through the approved in-app entry affordance; do not assume an Android-wide system gesture.
- Build the shared context contract and compiler around feature-owned context adapters. Support current working state from account screens and interactive tools, including calculator targets/results, lineup configurations, map state, and future external integrations as those features are implemented.
- Keep context structured, provider-independent, minimal, freshness/provenance-aware, and internal to the assistant request. Do not show it in the chatbox, capture screenshots, scrape rendered UI, duplicate app state, or send raw account JSON wholesale.
- Let AI request relevant supporting account facts and deterministic domain results beyond the active screen when the task requires them.
- Add a capability boundary for supported assistant actions. Route actions through existing application/domain functions, require confirmation for consequential or persistent changes, and report action failures honestly.
- Preserve security: exclude HoYoLAB credentials, provider keys, session headers, and other secrets from context and logs. External provider use requires user configuration and consent.
- AI invocation is screen-aware and non-interruptive:
  - On ordinary screens, expose a compact AI action in the app bar when it fits without displacing important screen actions.
  - When the app bar is unsuitable, provide a feature-owned contextual entry point in a non-obstructive location.
  - In full-screen viewers and interactive experiences, hide the AI entry by default. A secondary entry is allowed only when it does not cover content, controls, gestures, or the primary task.
  - Never force a persistent floating button, overlay, reserved navigation slot, or layout interruption to expose AI.
  - Opening and closing the assistant must preserve and restore the exact working state, including selections, inputs, scroll/viewport, and in-progress tool configuration where supported.
  - All entry points invoke the same assistant and shared context compiler; entry-point placement must not create separate AI integrations.
- Preserve each tab and nested route's working state through switching, navigation, and process recreation where supported. Keep system Back and app-bar Back on the same stack operation. Ordinary nested pages retain bottom navigation; elaborate expanded Visuals views hide it completely.
- Integrate the approved semantic theme system, edge-to-edge behavior, system insets, accessibility, keyboard avoidance, and responsive foundations.
- Keep provider configuration, consent, context transport, and message/response workflows explicitly inactive until implemented.

**Phase 2 design and implementation status:** The on-demand context-aware assistant architecture, app-title placement (Home only), Settings placement (Account only), screen-aware/non-interruptive AI invocation rules, four-destination shell, and nested-navigation contract are owner-approved (2026-12-01). The shell implementation is on `main`: independent saveable tab stacks, route-keyed state restoration, shared Back behavior, four equal bottom-navigation items without a reserved AI slot, and contextual app-bar AI actions. Build #1672 passed all 49 Android 17 emulator instrumentation tests (zero skipped/failed), and CodeQL #202 passed. The typed schema-v1 context contract and provider-independent compiler are implemented under `app/src/main/java/com/irminsul/codex/domain/assistant/`; they select active state plus explicitly requested supporting facts, preserve provenance/freshness/data states, mark absent providers unavailable, and reject duplicate contributions and known credential-related field names. Build #1676 passed lint, 467 unit tests, APK build, Room schema, signature, and artifact uploads. CodeQL #206 passed. Build #1677 and CodeQL #207 are documentation-head checks and were in progress when this status was recorded. Feature context providers, JSON serialization/transport, provider configuration/consent, message/response workflow, and guarded actions remain pending. Focused Compose coverage for full-screen/navigation restoration is still required before declaring the shell stable.

**Exit gate:** The owner-approved shell contract is implemented; all required destinations and nested navigation work; AI entry placement is safe and context is structured/privacy-bounded; Settings is reachable; theme, insets, accessibility, and state ownership are integrated; focused functional and regression tests pass.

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
