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
   - [Now in Android](https://github.com/android/nowinandroid): a complete Kotlin and Compose application. It covers navigation, adaptive UI, theming, architecture, and screenshot testing.
   - [Official Jetpack Compose samples](https://github.com/android/compose-samples): focused examples for chat, custom layouts, animations, Material components, and adaptive experiences.
   - [Material Compose Catalog](https://cs.android.com/androidx/platform/frameworks/support/+/androidx-main:compose/integration-tests/material-catalog): implementation and behavior examples for Compose Material components.

3. **UI/UX Pro Max — design research and critique**
   - [UI/UX Pro Max skill](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill): searchable design styles, product patterns, palettes, and typography. It also includes UX, accessibility, and Jetpack Compose guidance.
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

Use reference repositories for ideas and implementation patterns. Verify the source license before copying code, assets, fonts, or other substantial material. Follow its terms and record required attribution. Do not copy proprietary assets. Public availability does not remove reuse restrictions.


## 8. Knowledge graph and matrix

The Home dashboard contains two complementary views of the selected Markdown vault's real link structure.

- **Graph view:** render notes as small interactive satellites distributed through a volumetric 3D space. Do not constrain them to a ring, ellipse, or flat orbital plane.
- Use a deterministic 3D distribution so nodes occupy all directions around the shared origin, including front/back depth. Apply perspective and restrained continuous 3D motion to communicate spatial depth.
- Keep one central sphere at the world-space origin of the graph. It is the spatial anchor of the network, not a screen overlay. It must remain at the centre of the 3D coordinate system as the scene is rendered.
- Do not translate or pan the graph. A one-finger drag on empty canvas orbits the camera around the fixed world-space origin, changing yaw and pitch without moving the central sphere. Horizontal and vertical drags must both move the scene in the direction of the finger; do not invert vertical drag. Two-finger pinch changes zoom only; ignore pinch-centroid movement so it never pans or orbits. A stationary tap on an individual note node opens its Markdown note.
- Keep touch hit areas large enough for reliable node selection even when the visible dots are small.
- Draw an edge only for each uniquely resolved Markdown link. Unresolved and ambiguous links must not appear as confirmed edges.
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
- [User-approved visual category: professional fintech / portfolio dashboards](https://www.google.com/search?q=professional+fintech+mobile+dashboard+portfolio+analytics+UI) — use for clear metric hierarchy and restrained charts. Also study aligned numbers, compact controls, and information density. This is a category reference, not a specific product to clone.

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
- Keep navigation compact and avoid adding a second persistent navigation layer.- Implement with native Kotlin and Jetpack Compose. Do not embed a web dashboard.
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
- Do not allow gestures to translate or pan the graph. One-finger drag orbits the camera around the fixed world-space origin. Two-finger pinch zooms around that origin without changing the camera angle. Note nodes remain individually selectable.
- Keep relationship links visually absent at rest. Show only moving, fine mint data streaks along real Markdown connections, with small packets and no glow.
- Avoid large white surfaces, bright gradients, neon overload, and decorative glow effects that compete with content. The graph's central sun is an intentional, restrained glow focal point.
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
- Render rear nodes and their moving traffic before the central sphere, then render foreground nodes and traffic above it. The sphere must visibly occlude objects behind it when their projected positions overlap.
- Give the central sphere a warm, layered solar glow with a luminous surface. Keep the glow local to the core; do not add halos to nodes or packets.
- Do not translate or pan the graph. One-finger drag orbits the camera around the fixed world-space origin; two-finger pinch zooms without changing the camera angle.
- Only note nodes are interactive. Tapping a node opens the corresponding Markdown note. Keep a finger-friendly invisible hit area around each visible dot.
- Preserve the matrix view as an alternate read-only way to inspect real link relationships.

### Animated connections

- Draw no persistent base line or inactive connection shadow. A link is visible only while its packet and short trail are moving.
- Animate narrow streaks in the actual source-to-target direction of each uniquely resolved Markdown link.
- Keep approximately 50% of all uniquely resolved directed Markdown links active at the same time. Use the integer floor for odd link counts, with one packet when exactly one valid link exists. Scale concurrency with the available link count; do not use a fixed packet cap.
- Keep packets and trails small and thin. Remove node halos, packet glow, and decorative connection highlights.
- Cycle through the real resolved links in a deterministic sequence. Do not fire packets randomly or imply bidirectional transfer unless the underlying Markdown links are bidirectional.

### Performance and accessibility

- Use a deterministic spatial layout and avoid per-frame graph reconstruction or force-directed physics. Support one-finger camera orbit and two-finger pinch zoom while keeping the 3D origin centred; do not add translation or panning.
- Keep continuous motion lightweight. Node hit testing must use the same current 3D projection as rendering.
- Maintain readable labels and reliable node touch targets across different graph sizes.
- Do not allow graph animation to delay vault reading, note opening, or app startup.
- Restore the encrypted local vault listing and derived graph cache immediately, then refresh SAF metadata in the background. Keep the last cached graph visible during refresh and clearly distinguish it from a completed live refresh.
- Reuse the graph only when provider document IDs, paths, names, sizes, and modification times still match. If the provider omits reliable change metadata, rebuild rather than assume freshness.
- Keep note content and edits canonical in the selected vault. Opening and saving a note must always validate the live source revision; cached graph metadata is never an edit source.
- Avoid per-attachment metadata round trips when the SAF child cursor already supplies the MIME type.
- Measure cache restore, provider traversal, note reads, graph resolution, and cache writes. The opt-in `IrminsulStartup` verbose log tag must contain durations and counts only, never note paths or contents. Enable it with `adb shell setprop log.tag.IrminsulStartup VERBOSE` and read it with `adb logcat -s IrminsulStartup:V`.

### Reference material

- [CGI Hologram: Orbit Visualisation](https://www.cgi.com/sites/default/files/2021-11/cgi-hologram-orbital-visualisation-brochure.pdf) — 3D orbital and satellite visualization as a spatial reference, not a requirement to arrange nodes on rings.
- [Contact Plan Designer](https://contact-plan-designer.space/) — directional communication links and animated transfer cues.
- [SCENESCAPES](https://uispace.org/index.html) — cinematic sci-fi interface mood and restrained reactor-console visual language.

Use these references to clarify the volumetric network and data-transfer metaphor. Do not copy their layouts literally or introduce decorative telemetry that does not come from Irminsul data.

## 13. Linear knowledge matrix and neural-flow animation

**Status:** User-directed visual update (2026-12-10).

- Replace the square adjacency-cell grid with a left-to-right, column-based network view inspired by neural-network and AI-engineering visualizations.
- Arrange source notes in the input column, then connected notes in successive processing columns, ending at output notes. Keep the arrangement based on real, uniquely resolved Markdown links. Disconnected or cyclic components must still appear; do not drop notes to make the diagram look cleaner.
- Draw actual directed note links between their source and target nodes. Keep inactive links subdued and make the active data packet clearly travel from one column to the next.
- Animate a forward pass from input toward output, then animate a return pass from output toward input with a backpropagation-style motion. The return pass is a visual effect only. It does not create reverse Markdown links or change note data. It does not mean Irminsul trains a neural network.
- Keep nodes selectable to open their Markdown notes. Support horizontal and vertical scrolling when the workspace exceeds the available phone viewport.
- Use the app's AMOLED and mint visual system. Keep the diagram legible, restrained, and performant. Do not fabricate weights, activations, training metrics, or model computations.


## 14. shadcn/ui component and interaction reference

**Status:** User-approved additional reference (2026-12-11).
Use [shadcn/ui](https://ui.shadcn.com/) as an additional design and component-pattern reference for Irminsul. It complements UI/UX Pro Max; it does not replace the native Android implementation authority.

### Reference responsibilities

- **Official Android / Material 3 / Jetpack Compose:** authoritative for native implementation, platform behavior, accessibility, lifecycle, and Android conventions.
- **UI/UX Pro Max:** design research and critique for visual direction, design systems, typography, color, product patterns, usability, and accessibility.
- **shadcn/ui:** practical reference for component composition, visual hierarchy, interaction states, information density, and reusable interface patterns. Relevant examples include sidebars, command/search interfaces, dialogs, menus, forms, tables, cards, charts, tabs, tooltips, and AI-oriented workspace layouts.
- **Google Android reference applications:** source-level examples for native Compose architecture and implementation.

### Native translation rules

- Irminsul remains a native Kotlin and Jetpack Compose application.
- Treat shadcn/ui as a reference to study and translate, not a dependency to install in the Android app.
- Do not introduce React, Next.js, Tailwind CSS, Radix UI, JavaScript UI runtimes, or WebViews solely to reproduce a shadcn/ui component.
- Recreate suitable patterns with native Compose and Material 3 APIs, shared Irminsul design tokens, and accessible semantics.
- Adapt each pattern to Irminsul's phone-first workspace, AMOLED visual system, slide-out primary navigation, and contextual side-panel model. Do not copy desktop layouts literally when they do not work on a phone.
- Preserve Irminsul's existing product constraints, real-data requirements, privacy boundaries, and performance requirements. A reference pattern never justifies fabricated data or extra persistent chrome.
- Use shadcn/ui examples to inform component behavior and composition, not to override Android Back behavior, system insets, touch ergonomics, adaptive layouts, or accessibility.
- Before copying any code, assets, icons, fonts, or substantial source material, verify the exact license and comply with its terms. Prefer independently implementing the pattern with platform components; record attribution when required.

### Required use during UI work

For substantial redesigns, select relevant shadcn/ui examples when they add value and record the exact component or pattern reviewed. State what is adopted, adapted, or rejected. Review relevant interaction states and responsive behavior, then implement and test the native Compose equivalent.

Do not force a shadcn/ui reference into every screen. Use it when it improves clarity, consistency, usability, or implementation quality.


## 15. Native workspace design and component reference ecosystem

**Status:** User-approved reference adoption (2026-12-11).

Irminsul should look and behave like a professional knowledge-work workspace, not like a conventional Android utility app. Adopt the repositories below as a curated design and engineering reference ecosystem. Translate their visual patterns into Irminsul's design language. Do not reproduce their default branding or make the app look like a component gallery.

### Product visual principle

- **Professional workspace first; mobile-native second.** Use the hierarchy, density, and restraint of a polished desktop knowledge workspace. Adapt it to phone-sized screens.
- Material 3 is the native implementation and accessibility foundation, not a mandate to use default-looking Material screens everywhere.
- Preserve the approved Irminsul visual identity: true-black AMOLED canvas, charcoal-green surfaces, mint accents, warm off-white text, clear typography, subtle separators, and restrained motion (Section 11).
- Prefer spacious work areas, strong content hierarchy, compact purposeful controls, precise alignment, and contextual tools. Avoid excessive rounded cards, oversized pill controls, stacked app bars, decorative gradients, heavy shadows, and unnecessary bottom navigation.
- Use cards only when grouping or hierarchy benefits from them. A workspace may use flat surfaces, split panes, tables, inline metadata, toolbars, and contextual panels instead.
- On phones, adapt desktop patterns through drawers, responsive side panels, progressive disclosure, and focused full-screen work areas. Do not shrink a desktop interface until it becomes cramped.
- Maintain consistency across destinations without forcing every destination into an identical layout.

### Curated repositories

These are approved references to evaluate and selectively use. Approval as a reference does not automatically approve adding a runtime dependency.

| Repository | Intended use in Irminsul | Adoption status |
|---|---|---|
| [KomoUI](https://github.com/derangga/komoui) | Closest Compose-oriented analogue to shadcn/ui; study reusable component APIs, customization, and interaction patterns. | High-priority evaluation; verify current maintenance, API stability, Compose/Kotlin compatibility, and license before any dependency use. |
| [Komposto](https://github.com/Trendyol/komposto) | Study production design-system practices, tokens, component documentation, accessibility, RTL support, and screenshot testing. | Design/engineering reference first; selectively evaluate components only if they fit Irminsul's visual system. |
| [Compose Rich Editor](https://github.com/MohamedRejeb/compose-rich-editor) | Evaluate native rich-text editing, Markdown/HTML interoperability, formatting, selection, and undo/redo for the note editor. | Feature-level technical evaluation; do not adopt as canonical storage until round-trip fidelity and vault compatibility are proven. |
| [Multiplatform Markdown Renderer](https://github.com/mikepenz/multiplatform-markdown-renderer) | Evaluate native Markdown reading and rendering, including GitHub-flavored Markdown and customizable rendering. | High-priority feature evaluation for the reading surface; keep Markdown files as the canonical source. |
| [Vico](https://github.com/patrykandpatrick/vico) | Evaluate native Compose charts for real workspace activity, storage, indexing, and project analytics. | Feature-level evaluation; use only where real data supports a meaningful chart. |
| [Charty](https://github.com/hi-manshu/charty) | Compare chart composition and visualization options, including experimental capabilities. | Secondary research reference; do not select over a more stable option without a concrete requirement. |
| [Kuiver](https://github.com/justdeko/kuiver) | Study graph layout, hierarchy, node/edge rendering, and graph interaction implementation. | Research reference only for the current 3D graph; do not replace its fixed-origin camera and interaction model with incompatible pan/drag behavior. |
| [KmpGraphine](https://github.com/KarpiLabs/kmp-graphine) | Study graph and hierarchy visualization, minimaps, path highlighting, layouts, and large-canvas techniques. | Research reference only; validate interaction and performance fit before considering reuse. |
| [Now in Android](https://github.com/android/nowinandroid) | Continue using as a native Compose reference for architecture, adaptive behavior, navigation, accessibility, and testing. | Existing authoritative implementation reference; not a visual template to copy. |

### Reference use by product area

- **Workspace shell and navigation:** study shadcn/ui and KomoUI for sidebar composition, command/search, menus, dialogs, toolbars, contextual actions, and component states. Retain Irminsul's agreed navigation drawer and contextual side panels.
- **Design-system implementation:** use KomoUI and Komposto to inform reusable Compose components, tokens, accessibility, and component testing. Keep Irminsul's own semantic tokens and visual identity authoritative.
- **Markdown reading and editing:** evaluate Multiplatform Markdown Renderer for display and Compose Rich Editor for editing. These solve different problems and must be assessed separately.
- **Analytics:** compare Vico and Charty against actual analytics requirements. No fabricated metrics, decorative charts, or sample data in production screens.
- **Knowledge graph and matrix:** use Kuiver and KmpGraphine to study algorithms and rendering techniques only where relevant. Preserve the user-approved volumetric graph, fixed world-space origin, no-pan gesture model, and linear knowledge matrix specification in Sections 12–13.

### Dependency adoption gate

Before adding any repository as an application dependency:

1. Confirm the project is active enough for the required use case and inspect recent releases, issues, and known limitations.
2. Verify its exact license, transitive dependencies, security posture, and maintenance ownership.
3. Confirm compatibility with the repository's current Kotlin, Compose, Android Gradle Plugin, and minimum Android versions.
4. Build a small isolated proof of concept and measure startup cost, binary size, runtime performance, accessibility, and behavior on supported screen sizes.
5. Test integration with the selected-folder Markdown vault, SAF permissions, encrypted local metadata, and existing architecture where relevant.
6. Compare the rendered result with Irminsul's approved professional workspace direction. Reject dependencies whose default styling makes the app look generic or overly Android-like unless they can be cleanly themed or wrapped.
7. Record the decision as **adopt**, **adapt**, or **reference only**, with a concrete reason. Avoid adding a library merely because it is available.

### Data and portability safeguards

- Markdown files remain the canonical note content. Do not silently migrate the vault to a proprietary rich-text document format.
- Rich-text editing must preserve frontmatter, Markdown syntax, wikilinks and ordinary links, attachments, code blocks, tables, task lists, and unsupported syntax. Unknown content must not be silently discarded.
- Validate edits by round-trip tests: parse, edit, serialize, reopen, and compare the preserved content and metadata.
- Rendering and chart libraries must not become sources of truth for vault or workspace data.
- Graph libraries must not write visual layout coordinates into Markdown notes unless a separately approved feature explicitly requires it.
- Optional visual libraries must not delay startup, vault access, note opening, or core workspace interactions.

### Visual acceptance

A screen is not accepted merely because it uses Compose or passes compilation. Review the actual rendered UI and ask:

- Does it look like a cohesive professional workspace rather than a default Android app?
- Is the content the visual focus, with controls available when needed?
- Are typography, alignment, spacing, density, and surface contrast intentional?
- Does the phone layout preserve the clarity of the desktop-inspired design without becoming cramped?
- Are selected, focused, hover/pressed, disabled, loading, empty, error, and destructive states coherent?
- Does it remain consistent with the AMOLED palette and Graphify-inspired workspace composition?

The goal is a distinctive Irminsul workspace built with native Android technology—not an Android-themed clone of any reference repository.

## Recorded reference-driven UI audit

**Record date:** 2026-12-07. **Status:** Historical audit record. Re-check the current implementation before treating a finding as current.

### References applied

- [UI/UX Pro Max skill](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill), including its current [Jetpack Compose stack rules](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill/blob/main/.claude/skills/ui-ux-pro-max/data/stacks/jetpack-compose.csv) and [UX guideline catalog](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill/blob/main/.claude/skills/ui-ux-pro-max/data/ux-guidelines.csv). Relevant checks include single-responsibility and stateless composables. Use StateFlow as the UI source of truth and collect state with lifecycle awareness. Keep semantic tokens consistent. Use touch targets of at least 48dp, active navigation state, clear async feedback, and stable lazy-list keys.
- [Google Now in Android](https://github.com/android/nowinandroid), a production Compose app built around Material 3, adaptive UI, and a coherent design system.
- [Android accessibility guidance](https://developer.android.com/guide/topics/ui/accessibility/apps): interactive controls should provide at least 48dp touch targets.
- [Compose lazy-list guidance](https://developer.android.com/develop/ui/compose/lists): use lazy layouts for large data sets and stable keys for state preservation.
- [Compose edge-to-edge and insets guidance](https://developer.android.com/develop/ui/compose/system/insets): important content must remain clear of system bars and gesture areas.

The references are used as design and implementation guidance, not copied wholesale. Irminsul remains native Kotlin/Compose and retains its agreed light theme and five-destination information architecture.

### Findings and changes

| Priority | Finding in baseline | Change in this batch |
|---|---|---|
| High | The primary navigation used the full default Material navigation-bar footprint even though the app has no persistent top bar and the user explicitly wants less chrome. | Replaced it with a compact 64dp Material 3 destination row, retaining all five labeled destinations and applying the navigation-bar system inset separately so gesture navigation is not obscured. |
| High | Home led with generic “Foundation reset” and “What is being built” status cards. It did not provide a clear next action. | Reworked Home around a concise identity, a primary “Open assistant” action, and honest workspace availability copy. Removed the redundant status-card narrative. |
| High | Assistant used full-width message cards and a long introductory paragraph, creating excess vertical and horizontal weight. | Removed redundant introductory copy, aligned user and assistant message bubbles to opposite sides, constrained message width, and retained the empty, loading, error, tool activity, and confirmation states. |
| High | The local-memory opt-in included a large block of explanatory text and a small checkbox-only interaction area. | Shortened the in-context disclosure without removing the key fact that matching memory is shared with the provider for that turn only. Made the whole opt-in row toggleable with checkbox semantics. |
| High | Memory records were eagerly composed inside a vertically scrolling Column, and backup controls competed with the main capture and browse tasks. | Converted the screen to one LazyColumn with record IDs as stable keys. Kept capture and search first; moved backup/restore behind a secondary disclosure after the record list. |
| Medium | Provider consent could only be toggled by tapping the checkbox itself, despite a long label. | Made the full consent row toggleable, exposed checkbox role/state, and increased label text to the shared Material body style. |
| Medium | Spacing tokens existed but several updated screens still used scattered raw values. An unused second typography-role object also duplicated the Material typography source. | Applied shared spacing tokens across the redesigned surfaces and removed the unused duplicate typography object. |
| Medium | Some not-yet-built destinations used generic placeholder statements that were not consistent in tone. | Reworded unavailable Projects, Agents, and Knowledge states to clearly communicate current availability without implying functionality exists. |

### Theme and contrast review

The existing neutral green/gray light palette is coherent and its key foreground/background pairs exceed WCAG AA's 4.5:1 normal-text threshold:

| Pair | Contrast |
|---|---:|
| onSurface / background | 15.37:1 |
| onSurfaceVariant / background | 7.58:1 |
| onPrimaryContainer / primaryContainer | 11.77:1 |
| primary / primaryContainer | 6.11:1 |
| secondary / secondaryContainer | 5.02:1 |
| error / background | 6.06:1 |

The palette is retained rather than changed for novelty. Dynamic/dark theme work remains outside this audit because the agreed interim product decision is a fixed light theme.

### Architecture and behavior review

- Screen state is collected from ViewModels with `collectAsStateWithLifecycle`.
- Destination and Library section selection use `rememberSaveable` and saveable state holders.
- Assistant and Memory use lazy containers for their potentially growing content. Memory records and saved conversations use stable domain IDs. Assistant messages are append-only within a conversation. The current domain contract does not assign persisted message IDs to them.
- The navigation bar keeps labels visible and uses the destination label as the accessible name for its icon.
- System bars remain transparent and edge-to-edge. The compact bottom destination row applies navigation-bar padding instead of drawing interactive items underneath the gesture area.- Provider credentials, consent state, action confirmation, encrypted history, and memory persistence behavior are not changed by this visual work.

### Remaining verification

- CI must pass on the complete audit branch.
- Rendered-screen inspection on an emulator or physical Android device is still required. A passing build is not visual acceptance.
- Confirm compact navigation at gesture and three-button navigation modes, large font scale, narrow width, and keyboard-open states.
- Confirm TalkBack can identify and toggle the two consent controls and operate all five destinations.
- Add paging at the repository layer if memory records become very large. LazyColumn prevents eager UI composition. It does not change the current repository's `recent()` retrieval contract.

## 14. App-wide interaction and motion language

**Status:** User-approved direction (2026-12-12).  
**Reference:** User-supplied TikTok video, “20 High Craft Transitions AI Won't Do Unless You Ask (In under 30 seconds).” The video demonstrates twenty short UI transitions and micro-interactions. Use it as interaction inspiration, not as an asset source or a requirement to reproduce every effect literally.

### Design objective

Make Irminsul feel responsive, precise, and professionally finished through consistent feedback. Motion must clarify state, acknowledge input, reveal hierarchy, or explain a transition. It must not become decoration that competes with the workspace, slow down core tasks, or make an operation appear successful before it has actually succeeded.

This interaction language applies across Home, Assistant, Library/Vault, Memory, Knowledge, Documents, Projects, Agents, settings, dialogs, contextual panels, and reusable controls. It complements the AMOLED visual system and Graphify-inspired workspace composition; it does not replace either.

### Motion quality principles

The user-supplied five-part motion analysis adds a quality and evaluation layer to this interaction catalogue. It does not replace the earlier transition references or require every effect to be used.

The central lesson is that motion can change perceived quality even when layout, color, typography, and components stay constant. Use controlled comparisons during design review: hold the screen, content, and state constant, then change one motion property at a time. This helps reviewers identify whether easing, timing, sequencing, feedback, or spatial origin improves the experience.

Apply these principles:

1. **Natural easing:** Avoid linear interpolation for ordinary interface movement when it makes an element start and stop mechanically. Use ease-out for entrances and settling, ease-in for exits, and ease-in-out for movement between established positions. Use a spring for direct press-and-release feedback when it feels controlled. Linear motion remains appropriate for genuinely linear indicators or time-based progress.
2. **Meaningful sequence:** Stagger a small, related group only when order or hierarchy benefits from a progressive reveal. A starting offset of about 30–50 ms can work for adjacent items. Do not animate large result sets one item at a time, delay access to content, or replay entrance sequences when restoring an existing screen.
3. **Immediate press acknowledgement:** Give touch controls an immediate pressed state. A scale near 0.96 is a useful experiment for suitable buttons and cards, not a mandatory value for every control. Keep the target's hit area stable, avoid clipping or layout shifts, and use a restrained spring or direct state return on release.
4. **Purposeful duration:** Use short durations for direct feedback. A common transition near 200–250 ms is a useful starting point; use longer movement only when it explains a meaningful spatial or content change. A 700 ms transition is not a general-purpose premium setting. Tune by distance, complexity, interruption cost, and device performance.
5. **Causal transform origin:** Make contextual UI appear connected to the control or object that opened it. Menus can expand from the triggering control; panels can enter from their owning screen edge; expanded cards should preserve their relationship to the source card. Use a stable fallback origin when the trigger is no longer visible.

These values are starting points for visual testing, not global constants. Define semantic tokens centrally and tune them with rendered-device evidence. Do not make a transition slower merely to make it noticeable.

### Starting motion ranges

| Category | Initial range | Typical use |
|---|---:|---|
| Micro feedback | 100–160 ms | Press, icon state, checkbox, small selection acknowledgement |
| Standard transition | 180–250 ms | Menus, popovers, concise state changes, small panels |
| Spatial transition | 250–350 ms | Expanding cards, contextual panels, meaningful navigation |
| Stagger offset | 30–50 ms | Small, ordered groups only |
| Press scale | Around 0.96 | Suitable touch controls; validate by component |

Choose easing by motion purpose rather than applying one curve everywhere. Respect system animation settings and reduced-motion preferences. When motion is reduced or disabled, preserve immediate feedback and clear state changes without requiring spatial movement.

### Interaction pattern catalogue

| Reference transition | Irminsul adaptation |
|---|---|
| 3D tilt | Restrained depth response for selected or pressed workspace elements where it adds spatial clarity. Never attach it to the knowledge graph canvas or interfere with orbit, pinch, and node-selection gestures. |
| Number pop-in | Animate real metric/count changes with restrained emphasis. Do not animate fabricated values or imply a trend that the data does not support. |
| Text state swap | Smoothly transition concise status labels such as Saving, Saved, Failed, Connected, or Disconnected. Keep the current state understandable to assistive technology. |
| Confetti burst | Reserve brief celebratory feedback for meaningful user milestones. Do not use it for routine saves, navigation, or background events. |
| Gooey plus reveal | Use a refined expansion for the create/quick-action control where it improves discoverability. Keep the action label and touch target clear. |
| Icon swap | Animate semantically related icon changes such as play/pause, open/close, show/hide, and start/stop. Preserve stable semantics and accessible labels. |
| Success check | Use a restrained check-draw or confirmation transition after the underlying operation reports success. |
| Avatar group hover | Adapt the participant/agent preview to touch through a deliberate press or focus interaction. Only show real participants or agents. |
| Card stack hover | Use subtle elevation, scale, or depth feedback on press/focus for interactive cards. Avoid hover-only affordances and avoid making every content group a card. |
| Error state shake | Use a small, brief error nudge for a directly invalid control when it helps locate the problem. Pair it with persistent, readable error text; never use motion as the only error signal. |
| Input clear dissolve | Give search and clearable text fields a brief, unobtrusive clear transition. Do not delay input or erase content without the user's action. |
| Skeleton loader and reveal | Use content-shaped placeholders for loading states where the expected layout is known, then transition to real content. Keep empty, unavailable, stale, and failed states distinct from loading. |
| Text reveal | Reveal newly received assistant content progressively only when the response stream actually arrives. Avoid replaying long text animations on history restoration or navigation. |
| Shimmer text | Use restrained emphasis for an active AI operation only when it communicates current activity. It must not suggest that the model is thinking when no request is running. |
| Organic shimmer | Use a subtle, low-cost loading treatment when a skeleton is unsuitable. Avoid broad, high-contrast, or continuous shimmer across the workspace. |
| Dropdown menu morph | Animate selectors and contextual menus between closed and open states with consistent geometry and clear focus/selection behavior. |
| Toast open/close | Use a shared notification pattern for concise success, warning, and error feedback. Important or actionable errors must remain available in the relevant screen; a transient toast is not the sole record. |
| Like-button interaction | Adapt the feedback to actual Irminsul toggles such as bookmark, favorite, or pin. Do not introduce a social-like feature solely to imitate the reference. |
| Learn-more hover | Translate hover feedback into touch-pressed, keyboard-focus, and selected states for secondary actions and disclosure links. |
| Checkbox check | Animate the checkmark and state change while preserving immediate, predictable toggle behavior and accessible checked state. |

### Shared motion system

- Define reusable semantic motion tokens for duration, easing, and transition patterns. Use a small coherent set rather than scattered screen-specific animation constants.
- Prefer short, purposeful transitions for control feedback. Longer transitions require a clear navigation or content-hierarchy reason.
- Use native Compose animation APIs and shared components. Keep animation state in the UI layer; do not place persistence, network, provider, or domain operations inside animation callbacks.
- Keep state transitions driven by actual application state. A loading indicator starts when work starts and stops when the operation reaches a real terminal state.
- Do not animate every recomposition or repeatedly replay entrance effects when returning to an existing screen.
- Avoid expensive blur, particle systems, large-area shimmer, continuous tilt, and per-item animation across large lazy lists unless profiling demonstrates acceptable cost.
- Preserve stable list keys and avoid animation patterns that cause content to jump, lose scroll position, or trigger unnecessary recomposition.
- Provide touch, keyboard, focus, and accessibility behavior. Hover is an enhancement, never the only way to discover or operate a control.
- Respect Android animator duration/system animation preferences and reduced-motion settings where supported. Provide a reduced-motion path that preserves state clarity and task completion.
- Keep graph-specific camera and node gestures authoritative. General card/depth effects must never capture or alter graph gestures.

### Feedback and truthfulness requirements

- Never show success animation, success toast, completed check, or positive state swap before the underlying operation confirms success.
- On failure, retain user input and last-known-good content where safe. Show a clear explanation and a usable recovery path.
- Distinguish loading, streaming, stale, empty, unavailable, failed, and completed states. Do not use shimmer or skeletons to conceal an error or unavailable provider.
- Do not expose private content, credentials, or sensitive context through previews, notifications, or animation labels.
- Motion must not block typing, scrolling, navigation, cancellation, approval, or other primary interactions.
- Keep the interface legible without motion. Color, iconography, text, and semantic state must carry the same meaning when animations are disabled.

### Implementation sequence

1. **Shared motion foundation:** inspect the current Compose theme/component structure; define motion tokens and a small reusable set of state/feedback transitions.
2. **Core workspace feedback:** apply state swaps, icon transitions, loading placeholders, toasts, checkbox feedback, selector transitions, and input clearing to existing shared components.
3. **Assistant experience:** add accurate streaming text presentation and active-operation feedback, including tool execution and approval states.
4. **Workspace polish:** apply restrained metric, card, quick-action, and contextual-panel interactions where they improve usability.
5. **Finishing and verification:** consider rare milestone celebrations and depth effects only after the shared patterns are stable; test reduced motion, accessibility, performance, and real-device behavior.

Implement related work in coherent batches rather than one tiny transition per change. Reuse existing components and avoid adding a dependency solely for these effects.

### Acceptance checklist

- Motion tokens and reusable patterns are centralized and consistently applied.
- Every animated state is backed by real application state and has a clear non-animated equivalent.
- No success feedback precedes confirmed operation success.
- Touch, keyboard/focus, TalkBack semantics, and reduced-motion behavior remain usable.
- Graph orbit, pinch, and node selection are unchanged.
- Loading, empty, stale, unavailable, error, and success states remain distinguishable.
- No measurable regression to startup, scrolling, typing, navigation, or large-list performance is introduced.
- Build, lint, relevant unit/UI tests, and screenshot/semantics checks pass.
- Rendered behavior is inspected on a phone-sized Android device. CI alone does not establish visual or interaction acceptance.

The video is a reference for interaction ideas only. Irminsul should adapt these patterns to its own professional workspace, AMOLED palette, native Compose implementation, accessibility requirements, and data-integrity rules—not copy its visuals or add all twenty effects indiscriminately.

## 15. Approved external UI/UX research sources

**Status:** User-approved research sources (2026-12-13).  
**Purpose:** Expand the design-research toolkit for real application flows, interface patterns, interaction behavior, motion, typography, iconography, and visual direction. These are references to investigate—not authorities that override Irminsul's product requirements or this guide.

### Source catalogue

| Source | Primary research use | How to apply it to Irminsul | Limitations and safeguards |
|---|---|---|---|
| [ScreensDesign](https://screensdesign.com/) | Real mobile-app screens, product patterns, and end-to-end user flows. | Study how established apps structure onboarding, navigation, settings, search, forms, empty states, and multi-step tasks. Prefer complete flows over isolated screenshots when evaluating UX. | A screen capture does not reveal the full implementation, accessibility behavior, business rules, or whether a pattern is appropriate for Irminsul. Verify the context before adopting it. |
| [Collect UI](https://collectui.com/) | UI concepts and component-level visual patterns across common interface categories. | Explore alternative treatments for dashboards, cards, forms, controls, data presentation, and other discrete interface problems. Use it to widen the solution space before choosing a native design. | Treat submissions as inspiration, not proof of production usability. Do not copy a visual treatment without checking its interaction, responsive behavior, and accessibility. |
| [Bencho](https://bencho.dev/) | Interactive component examples and micro-interaction behavior. | Inspect timing, feedback, state changes, control affordances, and interaction details. Translate useful behavior into native Jetpack Compose components and the shared motion language in Section 14. | Web/React examples are not implementation instructions for Android. Rebuild with native Compose and validate touch, keyboard, TalkBack, lifecycle, and performance behavior. |
| [MotionSites](https://www.motionsites.ai/) | Motion-led web experiences, animated treatments, and visual effects. | Discover restrained motion ideas for transitions, active states, and visual hierarchy. Use only effects that communicate state or improve task comprehension. | Web and 3D effects may be unsuitable for a phone workspace. Avoid expensive effects, decorative motion, and patterns that impair readability, battery life, or responsiveness. |
| [Arcotype](https://www.arcoty.pe/) | Typeface discovery and typography exploration. | Compare type families, weights, and pairing ideas for hierarchy, readability, dense workspace content, and the Irminsul identity. Evaluate font coverage and legibility at real Android sizes. | Do not introduce a typeface until its license, language coverage, rendering quality, file size, and Android integration are checked. Typography must remain accessible at larger font scales. |
| [Iconly](https://iconly.design/) | App-icon and icon-identity inspiration. | Study visual consistency, silhouette, color, and recognizability when refining Irminsul's app identity or evaluating icon directions. | Reference imagery is not an asset license. Verify ownership and licensing before using any icon artwork; prefer a coherent, legally usable icon set for in-app controls. |
| [Inspora](https://www.inspora.design/) | Broad visual inspiration across product, web, branding, motion, illustration, and 3D work. | Use for visual exploration and mood-board research when a screen or feature needs a fresh direction. Extract principles such as hierarchy, composition, contrast, and restraint rather than reproducing a reference. | Broad inspiration can be visually attractive but functionally untested. Check every proposed pattern against real workspace tasks and the established design system. |
| [Uilora](https://www.uilora.com/) | Polished component examples and fine-grained interaction/motion details, including React Native examples. | Study button, card, feedback, and transition behavior; extract useful motion and component principles, then implement them with shared native Compose components and Section 14 motion tokens. | React/React Native source is not a drop-in Android dependency. Treat premium/free availability as changeable, inspect the exact component and license, and avoid importing a web/mobile runtime solely for visual effects. |
| [ForgeUI](https://www.forgeui.com/) | shadcn/ui-based page blocks and composed interface sections, such as onboarding, account, and workspace layouts. | Study how multiple controls form coherent flows and how spacing, hierarchy, and reusable blocks work together. Adapt only the useful structure to Irminsul's phone-first workspace, navigation drawer, and contextual panels. | Web/Tailwind blocks are not native Compose components. Do not reproduce entire web pages, add React/Tailwind, or introduce persistent chrome that conflicts with the approved information architecture. Verify code and asset licenses before reuse. |
| [UIverse](https://uiverse.io/) | Community gallery of individual UI elements, including buttons, switches, inputs, loaders, and cards. | Explore alternative treatments for individual controls and their interaction states. Use examples to broaden design options, then implement the selected behavior with accessible Compose semantics, touch feedback, and shared design tokens. | Community submissions vary in quality and provenance. Treat them as inspiration, not production-ready code; verify each item's license, accessibility, responsiveness, performance, and state behavior before adapting it. HTML/CSS/React snippets are not directly reusable in native Compose. |

### Research workflow

1. **Start from a user problem.** Identify the screen, task, friction, and relevant state before browsing. Do not collect references without a design question.
2. **Choose the right source.** Use ScreensDesign for real mobile flows; Collect UI, UIverse, and Uilora for individual component alternatives; ForgeUI for composed page/flow patterns; Bencho and MotionSites for interaction and motion; Arcotype for typography; Iconly for icon identity; and Inspora for broad visual exploration.
3. **Capture the useful principle.** Record the problem solved, interaction model, hierarchy, state behavior, and what makes the reference effective. Avoid treating a screenshot as a complete specification.
4. **Adapt to Irminsul.** Preserve the native Android/Kotlin/Jetpack Compose baseline, the current product visual direction, the information architecture, the shared motion rules in Section 14, and the accessibility, privacy, data-integrity, and performance requirements in this guide. Use Uilora for motion/component behavior, ForgeUI for page composition, and UIverse for individual control ideas; translate each selected pattern into native Compose rather than importing its web framework.
5. **Validate before adoption.** Check the pattern in its real task context, including loading, empty, stale, offline, error, success, focus, disabled, and destructive states where relevant. Review phone-sized layouts, large font scales, touch targets, TalkBack, and reduced motion.
6. **Record decisions centrally.** Add durable design decisions and accepted patterns to this guide. Keep this document as the single UI/UX authority; do not create separate reference catalogues for individual websites or design categories.

### Adoption rules

- These sources are approved for research, not blanket approval to copy their designs, source code, assets, or interaction behavior.
- Irminsul's product requirements, native Android conventions, and existing accessibility, privacy, security, and performance standards take precedence over any external reference.
- Prefer patterns demonstrated in real applications when evaluating usability. Use concept galleries and motion showcases to explore options, then validate the chosen approach independently.
- Do not translate a web effect literally when a native interaction is clearer, faster, more accessible, or more familiar.
- Do not add a dependency, font, icon pack, asset, or external service merely because a reference uses it. Follow the dependency and licensing checks already defined in this guide.
- Keep the interface cohesive. A reference is useful only when its contribution fits Irminsul's visual identity and improves a real user task.
