# UI/UX Audit — Reference-Driven Review

**Audit date:** 2026-12-07  
**Baseline:** `main` at `c2587430a498eee628eace983b738d3c0554a6d4`  
**Implementation branch:** `ui/reference-driven-audit-and-polish`  
**Scope:** Current native Compose UI: app shell, Home, Assistant, Library/Memory, provider settings, theme tokens, system bars, and list behavior.

## References applied

- [UI/UX Pro Max skill](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill), including its current [Jetpack Compose stack rules](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill/blob/main/.claude/skills/ui-ux-pro-max/data/stacks/jetpack-compose.csv) and [UX guideline catalog](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill/blob/main/.claude/skills/ui-ux-pro-max/data/ux-guidelines.csv). Relevant checks: single-responsibility/stateless composables, StateFlow as the UI source of truth, lifecycle-aware collection, consistent semantic tokens, minimum 48dp Android touch targets, active navigation state, clear async feedback, and stable lazy-list keys.
- [Google Now in Android](https://github.com/android/nowinandroid), a production Compose app built around Material 3, adaptive UI, and a coherent design system.
- [Android accessibility guidance](https://developer.android.com/guide/topics/ui/accessibility/apps): interactive controls should provide at least 48dp touch targets.
- [Compose lazy-list guidance](https://developer.android.com/develop/ui/compose/lists): use lazy layouts for large data sets and stable keys for state preservation.
- [Compose edge-to-edge and insets guidance](https://developer.android.com/develop/ui/compose/system/insets): important content must remain clear of system bars and gesture areas.

The references are used as design and implementation guidance, not copied wholesale. Irminsul remains native Kotlin/Compose and retains its agreed light theme and five-destination information architecture.

## Findings and changes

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

## Theme and contrast review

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

## Architecture and behavior review

- Screen state is collected from ViewModels with `collectAsStateWithLifecycle`.
- Destination and Library section selection use `rememberSaveable` and saveable state holders.
- Assistant and Memory use lazy containers for their potentially growing content. Memory records and saved conversations use stable domain IDs; assistant messages are append-only within a conversation and have no persisted message ID in the current domain contract.
- The navigation bar keeps labels visible and uses the destination label as the accessible name for its icon.
- System bars remain transparent and edge-to-edge. The compact bottom destination row applies navigation-bar padding instead of drawing interactive items underneath the gesture area.
- Provider credentials, consent state, action confirmation, encrypted history, and memory persistence behavior are not changed by this visual work.

## Remaining verification

- CI must pass on the complete audit branch.
- Rendered-screen inspection on an emulator or physical Android device is still required. A passing build is not visual acceptance.
- Confirm compact navigation at gesture and three-button navigation modes, large font scale, narrow width, and keyboard-open states.
- Confirm TalkBack can identify and toggle the two consent controls and operate all five destinations.
- If memory record counts become very large, add paging at the repository layer; LazyColumn prevents eager UI composition but does not change the current repository's `recent()` retrieval contract.
