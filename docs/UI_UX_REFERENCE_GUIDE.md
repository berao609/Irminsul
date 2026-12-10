# UI/UX Reference and Implementation Standard

**Status:** Agreed engineering standard  
**Scope:** All Android UI design, implementation, and review in Irminsul  
**Implementation:** Native Kotlin and Jetpack Compose

## 1. Purpose

Irminsul UI decisions must be grounded in established design systems, proven Android implementations, and explicit usability requirements. Do not rely on an agent's aesthetic preference or invent a new visual language independently for each screen.

References are inputs to design reasoning, not templates to copy. Adapt patterns to Irminsul's product purpose, information architecture, user constraints, and native Android behavior.

## 2. Reference hierarchy

Use the following sources, in this order:

1. **Official platform guidance — authoritative**
   - [Material Design 3](https://m3.material.io/)
   - [Android design and quality guidance](https://developer.android.com/design)
   - [Jetpack Compose documentation](https://developer.android.com/compose)
   - [Material 3 for Compose](https://developer.android.com/develop/ui/compose/designsystems/material3)

2. **Google / Android reference implementations — source-level examples**
   - [Now in Android](https://github.com/android/nowinandroid): a complete Kotlin and Compose application, including navigation, adaptive UI, theming, architecture, and screenshot testing.
   - [Official Jetpack Compose samples](https://github.com/android/compose-samples): focused examples for chat, custom layouts, animations, Material components, and adaptive experiences.
   - [Material Compose Catalog](https://cs.android.com/androidx/platform/frameworks/support/+/androidx-main:compose/integration-tests/material-catalog): implementation and behavior examples for Compose Material components.

3. **UI/UX Pro Max — design research and critique**
   - [UI/UX Pro Max skill](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill): searchable design styles, product patterns, color palettes, typography, UX guidelines, accessibility rules, and stack-specific guidance, including Jetpack Compose.
   - Use its design-system and stack guidance when selecting or reviewing a visual direction. Validate recommendations against current Android APIs and official platform guidance.

4. **Other high-quality references**
   - Use relevant, maintained design systems and production applications when they provide a useful pattern not covered above.
   - Record the exact source and the pattern being borrowed. Prefer primary documentation and source code over screenshots or unsourced design galleries.

If a third-party reference conflicts with current official Android or Material guidance, official guidance wins for platform behavior, accessibility, and API usage. Irminsul's agreed product constraints still govern product-specific decisions.

## 3. Required design workflow

For each substantial screen or component redesign:

1. Identify the user task, information hierarchy, important states, and interaction constraints.
2. Review at least two relevant references, including one official Android/Material source where applicable.
3. Consult UI/UX Pro Max for relevant product, style, UX, accessibility, and Jetpack Compose guidance.
4. Define or reuse shared tokens and components before adding one-off styling.
5. Compare the proposed layout against the current app and references. Explain what is adopted, adapted, or rejected and why.
6. Implement with native Compose components and APIs where appropriate.
7. Verify loading, empty, error, success, disabled, selected, and destructive states where applicable.
8. Review accessibility, touch ergonomics, content density, scrolling, insets, and smaller/larger screen behavior.
9. Run automated UI/unit/instrumentation checks and add screenshot or semantics tests when they materially protect the design.
10. Inspect the actual rendered screen or emulator/device result before calling the visual work complete. A successful compile is not visual acceptance.

For small fixes, apply the same principles proportionately; do not create needless process overhead.

## 4. Irminsul-specific UI constraints

- Use native Kotlin and Jetpack Compose. Do not introduce a web UI to imitate a native screen.
- Keep the experience focused, modern, calm, and information-dense only where the task benefits from density.
- Avoid oversized headers, stacked navigation bars, redundant controls, and persistent chrome that consumes useful screen space.
- Put Home, Assistant, Library, Projects, and Agents in a slide-out navigation drawer. Do not keep a persistent bottom navigation bar. Home retains its dashboard hierarchy and includes the knowledge graph as a dashboard section. Keep Memory, Knowledge, Documents, and the full vault browser inside Library.
- Do not reintroduce the removed persistent "Irminsul / Personal AI system" top bar. The Irminsul title belongs on Home only unless a later design decision explicitly changes this.
- Prefer clear hierarchy, concise labels, meaningful iconography, consistent spacing, and purposeful use of cards. Do not turn every group of content into a card.
- Use platform-standard touch targets, semantics, contrast, and focus behavior. Do not trade accessibility or usability for visual similarity.
- Motion must communicate state or hierarchy, remain performant, and respect reduced-motion/system preferences where supported.
- Keep UI state and business logic separated. Visual redesigns must not weaken security, privacy, data integrity, or permission boundaries.

## 5. Design-system consistency

Maintain shared semantic tokens for color, typography, spacing, shape, elevation, and motion. Reuse components for repeated patterns. Page-specific exceptions must be deliberate and documented rather than silently forking the design system.

Do not select colors, typography, gradients, shadows, corner radii, or animation presets solely because they are fashionable. Evaluate them against readability, hierarchy, brand fit, accessibility, and the actual content.

## 6. Review checklist

Before merging meaningful UI changes, confirm:

- The primary user task is obvious without explanatory text.
- Navigation reflects the information architecture and does not duplicate destinations.
- There are no unnecessary persistent bars or obstructive headers. Primary navigation opens in a side drawer. Home remains a dashboard; the graph must fit within its content area without replacing navigation.
- Spacing, typography, color, shapes, and icons are consistent.
- Interactive controls have clear labels, states, and adequate touch targets.
- Empty, loading, error, and success states are intentionally designed.
- Content remains readable at supported font scales and screen sizes.
- Insets, system bars, keyboard, scrolling, and Back behavior work correctly.
- Accessibility semantics and contrast are checked.
- UI tests or screenshot evidence cover the important behavior.
- The implementation is compared with the cited references and deviations are intentional.

## 7. Licensing and provenance

Use reference repositories for ideas and implementation patterns. Before copying code, assets, fonts, or other substantial material, verify the source license and comply with its terms. Record attribution where required. Do not copy proprietary assets or assume that a public repository has no reuse restrictions.


## 8. Knowledge graph and matrix

The Home dashboard contains two complementary views of the selected Markdown vault's real link structure.

- **Graph view:** render notes as small interactive satellites distributed through a volumetric 3D space. Do not constrain them to a ring, ellipse, or flat orbital plane.
- Use a deterministic 3D distribution so nodes occupy all directions around the shared origin, including front/back depth. Apply perspective and restrained continuous 3D motion to communicate spatial depth.
- Keep one central sphere at the world-space origin of the graph. It is the spatial anchor of the network, not a screen overlay. It must remain at the centre of the 3D coordinate system as the scene is rendered.
- Do not make the graph canvas draggable, pannable, or pinch-zoomable. Empty-space gestures must not move, rotate, or scale the graph. Only individual note nodes are interactive; tapping a node opens its Markdown note.
- Keep touch hit areas large enough for reliable node selection even when the visible dots are small.
- Draw an edge only for each uniquely resolved Markdown link. Unresolved and ambiguous links must not appear as confirmed edges.
- **Matrix view:** show a directed adjacency matrix. Rows are source notes, columns are target notes, and a filled cell means the source note links to the target note.
- Both views are derived, read-only projections. They must not write graph data or coordinates into Markdown files.
- Compute expensive layout work away from the UI thread. Do not recompute graph layout every frame. Animate only the shared 3D scene transform and connection packets, not expensive per-node physics.
- Keep the graph within the normal Home dashboard layout and preserve existing app navigation.



## 9. Home dashboard — professional finance / fintech visual direction

**Status:** User-approved information hierarchy; the original light palette is superseded by the app-wide AMOLED direction in Section 11.

The Home dashboard should adopt the visual quality and information hierarchy of a professional finance or wealth-management product. This is a visual and interaction reference only. Irminsul remains a personal knowledge workspace, not a banking or trading app.

### Reference sources

- [UI/UX Pro Max](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill) — design-system research covering styles, product patterns, palettes, typography, UX guidance, accessibility, and stack-specific recommendations, including Jetpack Compose. Use it as a structured design-research and critique reference, not as an unquestioned authority.
- [Material Design 3](https://m3.material.io/) and [Material 3 for Compose](https://developer.android.com/develop/ui/compose/designsystems/material3) — authoritative guidance for native Android components, behavior, accessibility, and theming.
- [Now in Android](https://github.com/android/nowinandroid) — native Compose implementation reference for app structure, navigation, adaptive layouts, and UI quality.
- [User-approved visual category: professional fintech / portfolio dashboards](https://www.google.com/search?q=professional+fintech+mobile+dashboard+portfolio+analytics+UI) — use as visual research for clear metric hierarchy, restrained chart presentation, aligned numerical data, compact controls, and polished information density. This is a category reference, not a specific product to clone.

### Agreed visual characteristics

- Professional, restrained, data-led presentation.
- AMOLED black workspace surfaces with layered charcoal-green panels and a controlled mint accent. See Section 11.
- Strong typography and clear alignment of labels, values, and metrics.
- Charts only when backed by real Irminsul data and useful to a user task.
- Purposeful cards, subtle separators, consistent spacing, and compact controls.
- No oversized decorative hero area, excessive card stacking, or unnecessary persistent chrome.
- Responsive layouts that remain readable and usable on phone-sized screens.

### Home information architecture

Use real workspace data to build a useful overview. Candidate sections:

1. **Workspace overview:** actual counts for notes, memories, projects, and knowledge items, where those data sources are available and reliable.
2. **Activity analytics:** real activity trends over a defined time range. Do not invent historical events or imply unsupported analytics.
3. **Quick actions:** create a note, open the assistant, browse the vault, and create or open a project.
4. **Recent activity:** real recently edited notes, projects, and assistant activity, with clear timestamps and empty states.
5. **Knowledge graph:** retain the actual Markdown-link graph and adjacency matrix as knowledge features. The particle-orb graph is a compact dashboard section, not a replacement for the dashboard.
6. **Workspace health:** show storage, indexing, or synchronization status only when the app can report those states accurately.

### Data integrity and UX rules

- Never display fabricated balances, financial returns, percentages, activity counts, trends, or sample data as if they were real.
- Every metric must have a defined source, meaning, and empty/loading/error behavior.
- Do not add a chart merely to imitate a finance app. Use a chart only when the underlying data supports a meaningful interpretation.
- Preserve vault browsing, Markdown reading and editing, note creation, and all existing destinations.
- Keep navigation compact and avoid adding a second persistent navigation layer.
- Implement with native Kotlin and Jetpack Compose. Do not embed a web dashboard.
- Do not let visual effects or analytics increase startup time or delay core vault workflows.
- Inspect the rendered result on a phone-sized screen and test accessibility, scrolling, touch targets, and font scaling before visual acceptance.

### Design decision

The finance-product reference governs presentation quality and dashboard information hierarchy. It does not change Irminsul's domain model, data semantics, privacy boundaries, or long-term Hybrid Graph RAG direction. The user approved this direction on 2026-12-10.



## 10. Graphify-inspired workspace presentation

**Status:** User-approved app-wide direction, based on the supplied Graphify workspace screenshots (Overview and navigation drawer; 2026-12-10).

The reference is the user's workspace at https://app.graphify.com/berao609-s-workspace. Use the supplied screenshots as the visual authority for the overall workspace composition. This is a presentation and interaction reference, not a request to copy Graphify's product features or web implementation.

### Main screens

- Treat each destination as a visual workspace. Put its primary content, data, and task flow in the main screen area.
- Prefer meaningful visual summaries, graphs, charts, timelines, previews, and structured content when real data supports them. Do not add decorative visualizations or fabricated metrics.
- Keep the main content spacious and reduce persistent navigation and control chrome.
- Preserve native Android and phone-first interaction patterns.

### Navigation drawer

- Open primary navigation from a menu control in the app bar.
- Show the Irminsul workspace identity first, then the primary destinations in a clear vertical list.
- Keep workspace-level settings accessible from the drawer without occupying a permanent navigation slot.
- Use a modal scrim, clear selected state, accessible labels, and standard Back/dismiss behavior.

### Contextual side panels

- Put screen-specific menus and options in an on-demand side panel that enters from the screen edge.
- Use the panel for controls such as filters, sorting, display modes, and screen-specific actions when those controls exist.
- Keep the panel contextual to the current destination. Do not show irrelevant options or duplicate controls already visible in the main screen.
- Do not substitute a bottom sheet for the agreed side-panel pattern on phone screens. Use a responsive side panel with a usable width and a dismissible scrim.
- The panel must not obscure the current task permanently. Support close, outside-tap, and system Back dismissal.

### Product-wide application

Apply these patterns consistently to Home, Assistant, Library/Vault, Memory, Knowledge, Documents, Projects, and Agents. The content and tools differ by destination; the workspace-first layout, slide-out navigation, and contextual options pattern remain consistent.


## 11. App-wide AMOLED visual system

**Status:** User-approved direction (2026-12-10). This section supersedes the light-surface palette in Section 9 and applies to every destination.

### Visual direction

Use an OLED-first dark interface across Home, Assistant, Library/Vault, Memory, Knowledge, Documents, Projects, Agents, settings, dialogs, drawers, and contextual panels.

- Use true black (#000000) for the app's primary background so OLED pixels can turn off.
- Use layered charcoal-green surfaces for cards and panels. Keep elevation visible through small tonal steps, not heavy shadows or bright borders.
- Use soft mint as the primary accent for active controls, focus, graph nodes, and important actions. Use muted sage and cool blue only for secondary information.
- Use warm off-white for primary text and muted sage-grey for secondary text. Keep normal text contrast at or above 4.5:1 and secondary text at or above 3:1.
- Keep the central reactor sphere at the world-space origin of the 3D graph. It must not be independently dragged, animated away from the origin, or pinned as a separate screen overlay.
- Distribute interactive note satellites throughout the surrounding 3D volume in every direction, not on a ring or single orbital perimeter. Use depth and perspective to make the spatial arrangement legible.
- Do not allow empty-space drag, pan, or pinch gestures to move the graph. Only note nodes respond to touch.
- Keep relationship links thin. Animate longer, fine mint data streaks along real Markdown connections, with a small packet and restrained glow.
- Avoid large white surfaces, bright gradients, neon overload, and glow effects that compete with content.
- Use semantic Material 3 color roles across all screens. Do not add page-specific hardcoded colors where a theme role exists.
- System status and navigation bars must use light icons over the dark app surface. Dialogs, navigation drawers, text fields, selection states, and loading/error surfaces must follow the same palette.

### Palette roles

| Role | Color | Use |
|---|---|---|
| Background | #000000 | Main app canvas |
| Surface | #080C0A | Default surface |
| Surface container | #101713 | Cards and grouped content |
| Elevated surface | #17211B / #202B24 | Nested panels and selected containers |
| Primary | #7DE0B2 | Main actions and active states |
| Primary container | #124B36 | Selected/active backgrounds |
| Secondary | #A5C4B5 | Supporting actions and labels |
| Tertiary | #A8C2EF | Secondary data distinction |
| Primary text | #E7F0EA | Main content |
| Secondary text | #B3C1B8 | Supporting content |
| Outline | #718178 | Visible focus and control boundaries |

### Implementation and review

- Implement the palette through the shared Material 3 ColorScheme; use semantic roles instead of screen-local color literals.
- Keep the true-black canvas while giving cards, drawers, dialogs, and sheets enough tonal separation to remain legible.
- Check text, icons, dividers, focus indicators, disabled states, and selected states on actual dark surfaces.
- Keep the interface phone-first, native Compose, and consistent with the Graphify-inspired main workspace and contextual side-panel model.
- Run build, unit, instrumentation, and static-analysis checks. Inspect rendered screens on a phone-sized device before claiming visual acceptance.
- Do not reintroduce an automatic light/dark switch. The app uses the approved AMOLED dark appearance as its default visual system.


## 12. Volumetric 3D knowledge graph

**Status:** User-directed implementation specification (2026-12-10). This section supersedes the ring-orbit and graph-viewport gesture rules in earlier sections.

### Spatial composition

- Treat the graph as a sci-fi volumetric network, not a flat orbital diagram.
- Distribute note nodes throughout a 3D volume around the central origin. Nodes must occupy different directions and depths; do not arrange them on a circular ring, ellipse, or single plane.
- Use a deterministic, evenly distributed 3D point layout as the starting arrangement. Apply perspective projection and slow shared 3D motion so the cloud reads as a volume.
- The central sphere is the origin of the 3D coordinate system. Keep it anchored in world space at (0, 0, 0), with satellites distributed around it.
- The core must not be an independently movable object or a screen-fixed overlay. Its centre is the projected origin of the graph's 3D space.
- Do not use user drag, pan, rotate, or pinch gestures on empty graph space. Empty-space interaction does nothing.
- Only note nodes are interactive. Tapping a node opens the corresponding Markdown note. Keep a finger-friendly invisible hit area around each visible dot.
- Preserve the matrix view as an alternate read-only way to inspect real link relationships.

### Animated connections

- Draw a faint, thin base connection only for a uniquely resolved Markdown link.
- Animate a longer, narrow shooting streak along the connection from source to target.
- Keep the streak visually light: reduce line thickness, packet size, and glow. The longer trail should communicate motion without making the graph look crowded or noisy.
- Offset packet timing per connection so transfers do not flash in lockstep.
- Do not imply bidirectional transfer unless the underlying Markdown links are bidirectional.

### Performance and accessibility

- Use a deterministic spatial layout and avoid per-frame graph reconstruction or force-directed physics.
- Keep continuous motion lightweight. Node hit testing must use the same current 3D projection as rendering.
- Maintain readable labels and reliable node touch targets across different graph sizes.
- Do not allow graph animation to delay vault reading, note opening, or app startup.

### Reference material

- [CGI Hologram: Orbit Visualisation](https://www.cgi.com/sites/default/files/2021-11/cgi-hologram-orbital-visualisation-brochure.pdf) — 3D orbital and satellite visualization as a spatial reference, not a requirement to arrange nodes on rings.
- [Contact Plan Designer](https://contact-plan-designer.space/) — directional communication links and animated transfer cues.
- [SCENESCAPES](https://uispace.org/index.html) — cinematic sci-fi interface mood and restrained reactor-console visual language.

Use these references to clarify the volumetric network and data-transfer metaphor. Do not copy their layouts literally or introduce decorative telemetry that does not come from Irminsul data.

## 12. Orbital satellite knowledge graph

**Status:** User-directed implementation specification (2026-12-10). This section refines the graph treatment in Section 11.

### Visual metaphor

Treat the graph as a compact sci-fi orbital communications system:

- The central sphere is a stationary reactor/core. It stays anchored at the exact visual centre and does not orbit, drift, pulse position, or respond to drag independently.
- Markdown notes are small, individually interactive satellites. Distribute them around one elliptical perimeter, with enough spacing to tap each node.
- Keep the core visibly smaller than the satellite orbit. It is an anchor, not the main object.
- Rotate the satellite network as one coherent system. Do not use independent node wandering, force-directed drift, or separate miniature spheres.
- Draw only resolved Markdown links. A connection line represents an actual relationship in the vault.

### Animated data transfer

- Keep a faint static link to show that a relationship exists.
- Animate a small luminous packet from the source satellite toward the target satellite along that link.
- Give the packet a short fading trail. Offset packet timing per connection so all links do not flash in sync.
- Use mint/near-white for the packet and a restrained glow. The packet must be visible on AMOLED black without turning the whole graph into a neon web.
- Make direction clear: source to target. Do not imply bidirectional transfer unless the underlying links are bidirectional.
- Keep animation smooth and lightweight. Avoid expensive per-node physics and avoid delaying vault reading or note opening.

### Interaction

- Tapping a satellite opens its corresponding Markdown note.
- Keep pinch zoom and pan for the graph workspace. These gestures move the graph viewport, not the core independently.
- Maintain reliable touch hit areas even when the satellite dots remain visually small.
- Preserve the existing matrix view as an alternate way to inspect actual link relationships.

### Reference material

- [CGI Hologram: Orbit Visualisation](https://www.cgi.com/sites/default/files/2021-11/cgi-hologram-orbital-visualisation-brochure.pdf) — orbital satellite paths and 3D system visualization.
- [Contact Plan Designer](https://contact-plan-designer.space/) — communication links that illuminate and sweep from transmitter to receiver.
- [SCENESCAPES](https://uispace.org/index.html) — cinematic sci-fi interface mood and restrained reactor-console visual language.

Use these references to clarify the orbital and data-transfer metaphor. Do not copy their layouts literally or introduce decorative telemetry that does not come from Irminsul data.
