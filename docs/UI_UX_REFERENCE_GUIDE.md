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
- The current destinations are Home, Assistant, Library, Projects, and Agents. Home is a graph-first workspace: hide persistent navigation chrome there and expose secondary destinations and Settings through a compact menu. Keep Memory, Knowledge, and Documents inside Library.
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
- There are no unnecessary persistent bars or obstructive headers. The graph-first Home screen must reserve the canvas for the knowledge graph.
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


## 8. Knowledge graph motion and interaction

The Home graph must behave like a living force-directed knowledge network, not a static scatter plot or radial diagram.

- Use a continuously advancing, lightweight physics simulation while the graph is visible.
- Apply node repulsion, spring attraction along real Markdown links, and only a weak center force. Do not arrange nodes in circles, rings, grids, or fixed rows.
- Keep a subtle independent drift after the main layout settles. Motion must remain calm and must not distract from reading labels or following links.
- Preserve stable initial placement for the same graph, then let the live simulation evolve. Simulation state is transient; do not write positions or graph indexes into the user's Markdown vault.
- Keep node selection, pan, pinch zoom, and readable labels responsive while the simulation runs. Pause frame work when the graph is not visible and respect system animation/reduced-motion preferences where available.
- Keep force calculations bounded to the existing graph scan limit. Avoid unbounded work on the UI thread; use a frame-clock-driven, bounded update and profile on a physical device.

**References:** [Obsidian Graph View](https://obsidian.md/help/plugins/graph) documents repel, link, and center forces. [Graphify](https://github.com/Graphify-Labs/graphify) is the requested connected-graph visual reference. [Obsidian Floating Graph](https://community.obsidian.md/plugins/floating-graph) demonstrates slowly drifting nodes on a canvas.
