# Agentic Experience and Motion Integration Specification

**Status:** Proposed integration specification; no application implementation authorized by this document  
**Scope:** Native Android presentation enhancements for Irminsul  
**Target branch at inspection:** `integration/unified-ai-workspace-backend`  
**Related pull request:** [#132 — Unified integration](https://github.com/berao609/Irminsul/pull/132)  
**Authority:** `AGENTS.md`, `docs/SPECS.md`, and especially `docs/UI_UX_REFERENCE_GUIDE.md`

## 1. Purpose

Make Irminsul feel like a capable, understandable agentic personal AI environment. Improve how the app communicates assistant activity, agent plans, tool execution, approvals, progress, interruptions, recovery, and results. Improve motion and selected visual effects only where they clarify state or strengthen the existing interface.

This is an enhancement layer over the existing product and design system. It is not a redesign of Irminsul's identity.

### Explicit design-authority decision

The existing `docs/UI_UX_REFERENCE_GUIDE.md` remains the sole UI/UX authority. This initiative must extend and comply with it; it must not create a competing design system.

In particular, retain its established:
- Official Material Design 3 and Android platform guidance.
- Now in Android and official Compose samples as implementation references.
- UI/UX Pro Max as design research and critique.
- Professional finance/portfolio dashboard information hierarchy for Home.
- Graphify-inspired workspace composition and contextual side-panel pattern.
- App-wide AMOLED visual system and existing shared semantic theme tokens.
- Native Kotlin and Jetpack Compose implementation requirement.

**HoYoLAB is not a reference for this initiative and must not be introduced into its specification, design rationale, or implementation.** Do not copy a new palette, layout language, or component system from the four candidate libraries.

## 2. Product outcomes

The experience should be:

1. **Legible:** Users can tell what the assistant or agent is doing and what happened.
2. **Transparent:** Plans, tool calls, approvals, results, and execution history are visible at the appropriate level of detail.
3. **Trustworthy:** Unknown outcomes, permission denials, interrupted work, and recovery limits are represented honestly.
4. **Responsive:** Motion reinforces navigation, hierarchy, and state changes without delaying work.
5. **Distinctive:** A restrained assistant activity identity makes Irminsul feel alive without turning the interface into a light show.
6. **Accessible and efficient:** Effects remain optional enhancements; content and controls remain understandable without animation.

## 3. Scope and non-goals

### In scope

- Assistant and Agent workspace activity presentation.
- Agent run and step timelines.
- Tool invocation, approval, denial, execution, result, failure, and reconciliation states.
- Durable run ownership, interruption, recovery eligibility, and uncertain external-effect communication.
- Assistant activity indicator and state identity.
- Shared motion guidance and reusable native Compose patterns.
- Selective visual effects where they are justified by a real user task.
- Screen-level opportunities across Home, Assistant, Agents, Projects, Library, and contextual panels.
- Accessibility, lifecycle, performance, privacy, test, and visual acceptance requirements.

### Out of scope

- Replacing the existing visual identity, palette, typography, navigation, or information architecture.
- Replacing the existing UI/UX reference guide or adding another app-wide design authority.
- Introducing a WebView, React runtime, CSS runtime, or React Native dependency to reuse web components.
- Changing agent orchestration, execution semantics, permission policy, persistence, or external-effect behavior as part of a visual-only batch.
- Treating animation as evidence that an operation started, completed, succeeded, or was recovered.
- Adding decorative analytics, invented metrics, or fake progress.
- Adding new providers, cloud services, subscriptions, or paid assets without a separate value and licensing assessment.
- Fixing unrelated defects as hidden scope.

## 4. Repository baseline inspected

The following were inspected on `integration/unified-ai-workspace-backend`:

- `AGENTS.md`: native Compose, MVVM/unidirectional state, lifecycle-aware collection, business-logic separation, accessibility, evidence-based reporting, and the three canonical documentation authorities.
- `docs/UI_UX_REFERENCE_GUIDE.md`: current reference hierarchy, workspace composition, AMOLED system, navigation and contextual panels, visual review, and licensing requirements.
- `docs/SPECS.md` and `docs/PROGRESS_MILESTONES.md`: product purpose and active durable execution/recovery work.
- `app/build.gradle.kts` and `gradle/libs.versions.toml`: current Android/Compose build and dependency baseline.
- Presentation sources: `AgentScreen.kt`, `AssistantScreen.kt`, `IrminsulTheme.kt`, `IrminsulNavigation.kt`, and `AgentViewModel.kt`.
- Domain sources: `Agent.kt`, `AgentExecutionStep.kt`, `AgentExecutionJournal.kt`, `AgentRunTransition.kt`, and `AgentEffectReconciliation.kt`.

### Existing UI and state observations

- The Agent screen already supports agent creation/edit/delete, run submission, recent run history, expandable step details, recovery of eligible steps, reconciliation of unknown effects, and an approval dialog.
- The Agent ViewModel exposes bounded step summaries: sequence, tool name, status, timestamps, and whether a mutation before-image exists. It deliberately does not expose raw tool arguments or results in this summary model.
- The Assistant screen already presents provider readiness, conversation history, context controls, streaming state, and messages.
- Screens collect ViewModel state with lifecycle-aware Compose APIs.
- The app already has a shared Material 3 theme and a centralized AMOLED visual direction. The initiative should reuse these rather than hardcode local colors.
- The domain model already distinguishes run states such as queued, running, completed, failed, interrupted, cancelled, rejected, and lease-expired.
- Step states distinguish prepared, awaiting approval, approved, executing, succeeded, failed, rejected, interrupted, lease-expired, outcome-unknown, independently confirmed success/failure, cancelled, and recovery-pending.
- Recovery eligibility is intentionally narrow: only explicitly local-idempotent work can enter recovery-pending. External effects require independent reconciliation; generic replay is not safe.
- Reconciliation records distinguish confirmed success/failure, conflict, unknown, and unsupported outcomes. The UI must preserve these distinctions.
- The domain includes immutable tool-call identity, idempotency, adapter identity/version, and request-fingerprint constraints. These are operational facts, not decorative UI details.

### Baseline limitations and verification gaps

This was a targeted source inspection, not a full screen-by-screen device audit. Before implementation, inspect the complete composables, their preview/test coverage, shared component definitions, theme tokens, navigation host, and actual rendered screens. Do not infer that every state listed in the domain is currently surfaced correctly.

The current Agent UI uses a confirmation dialog for pending tool approval and expandable run cards for history. The specification proposes evaluating more contextual, inline presentation; it does not assume the current dialog is defective without usability inspection.

## 5. Candidate library roles

These resources are references for patterns and ideas. Their web implementations are not assumed to be directly reusable in Android.

| Resource | Potential contribution | Native Irminsul interpretation | Recommendation |
|---|---|---|---|
| affectUI | Agent plans, tool-call cards, approvals, execution timelines, handoffs, traces | Compose components driven by persisted run/step state | Highest priority reference for agent transparency |
| Libraries.dev | Thinking orbs, activity indicators, border beams, voice rings, visual effects | Compose Canvas, Animatable, graphics layers, existing theme tokens | Selective use for assistant identity and activity feedback |
| Transitions.dev | Motion patterns and motion-polish methodology | Compose animation APIs and shared motion tokens | Adopt principles and interaction patterns, not CSS |
| HorizonX | Shader, texture, 3D and visual-asset inspiration | AGSL/RuntimeShader where supported, Compose drawing, bitmap assets, or existing graph renderer | Optional; defer until a concrete screen need is demonstrated |

No candidate library is approved as an app dependency by this specification. Before any code, asset, font, shader, or package is adopted, verify its current source, platform compatibility, maintenance, license, attribution requirements, security implications, and actual value. A public demo or screenshot is not evidence of a reusable license.

### Preferred implementation posture

Start with existing Compose and Android capabilities. Add a dependency only when a specific requirement cannot be met cleanly with the current stack and the dependency has a measurable advantage. Do not import a React/CSS component solely because it looks polished in a browser.

## 6. Agentic state contract

Presentation must be a faithful projection of observable domain state. It must not invent a state machine of its own.

### Run-level presentation

| Domain state | User-facing meaning | Visual treatment |
|---|---|---|
| QUEUED | Waiting to begin | Quiet queued label; no active-thinking animation |
| RUNNING | Work is actively executing | Active indicator with current known activity; elapsed time only if measured |
| COMPLETED | Run reached a confirmed terminal success | Stable success treatment and result summary |
| FAILED | Run failed | Error state with safe, actionable explanation |
| INTERRUPTED | Run stopped before completion | Interrupted state; clearly distinguish from failure |
| CANCELLED | Run was cancelled | Neutral cancelled state |
| REJECTED | Required action was rejected | Explicit rejection state; no success styling |
| LEASE_EXPIRED | Execution ownership expired | Recovery/ownership warning; do not imply another worker resumed |

### Step-level presentation

| Step state | Required communication |
|---|---|
| PREPARED | Step recorded, not yet dispatched |
| AWAITING_APPROVAL | Exact action awaits the user's decision |
| APPROVED | Approval was granted; do not imply execution has completed |
| EXECUTING | Action is currently in progress |
| SUCCEEDED | Original execution reported success |
| FAILED | Execution reported failure |
| REJECTED | User or policy rejected the request |
| INTERRUPTED | Execution was interrupted |
| LEASE_EXPIRED | Ownership lease expired |
| OUTCOME_UNKNOWN | External effect may have happened; outcome is not verified |
| OUTCOME_CONFIRMED_SUCCESS | Independent reconciliation confirmed success |
| OUTCOME_CONFIRMED_FAILURE | Independent reconciliation confirmed failure |
| CANCELLED | Step was cancelled |
| RECOVERY_PENDING | A narrowly eligible local-idempotent step is awaiting guarded recovery |

### Reconciliation outcomes

- **Confirmed success/failure:** show that an independent observation confirmed the result; distinguish it from the original tool response.
- **Conflict:** show that observed external state conflicts with the expected result. Do not offer a blind retry.
- **Outcome unknown:** make uncertainty prominent and explain that Irminsul cannot currently verify whether the effect occurred.
- **Unsupported:** explain that this adapter cannot independently reconcile the effect. Do not imply that repeated retry is safe.

### Truthfulness rules

- Never turn a spinner timeout into failure or success.
- Never turn a network/provider error into proof that an external side effect did not happen.
- Never offer a retry action unless the current domain authorization and retry-safety contract permits it.
- Never expose raw arguments, credentials, private content, encrypted receipts, owner tokens, idempotency keys, or internal fingerprints in ordinary UI.
- Keep detailed evidence available only through an explicitly authorized, appropriately redacted diagnostic view.
- Do not imply undo is available merely because a before-image exists. Undo requires a supported guarded operation and current-state validation.
- A running animation must stop or change when the observed state changes, including cancellation, navigation, process recreation, or provider failure.

## 7. Proposed experience components

These are design proposals, not claims that the components already exist.

### 7.1 Assistant activity identity

Create one reusable activity visual with semantic labels and a restrained motion treatment. The visual may be inspired by the “thinking orb” category, but should be original to Irminsul and use the existing theme.

Potential activity labels:
- Preparing
- Thinking
- Searching
- Planning
- Waiting for approval
- Using a tool
- Verifying a result
- Recovering
- Responding
- Listening or speaking, only if the relevant voice capability is actually active

Rules:
- Map only to real provider/agent events or explicit ViewModel state.
- Do not display a detailed activity label if the backend cannot distinguish it.
- For very short operations, use no animation or a subtle state change; avoid flashing an orb.
- For measurable work, prefer determinate progress.
- For indeterminate work, use a restrained animation and honest wording.
- Do not animate indefinitely after the operation has stopped.
- Provide a static equivalent when reduced motion is enabled or animation is unavailable.
- Expose a concise accessibility announcement when meaningful state changes occur; do not announce every animation frame.

### 7.2 Plan and execution timeline

A run detail view should be able to present:
- User request and selected agent.
- A plan only when the system actually generated and retained one.
- Ordered execution steps with status, timestamps, and safe summaries.
- Tool name and purpose without leaking arguments or sensitive result data.
- Approval decisions and their scope.
- Confirmed outputs and failures.
- Recovery and reconciliation observations where available.

Do not fabricate a plan from the final result. If no plan is persisted, show the sequence of actual steps without labeling it as a plan.

### 7.3 Tool-call card

Each tool call should visually separate:
- Tool identity and user-readable purpose.
- Current state.
- Approval requirement and decision.
- Execution result or safe error.
- Timestamp or duration only when backed by recorded values.
- A details affordance when safe metadata is available.

Avoid displaying raw JSON by default. A technical details view, if later approved, must redact secrets and enforce the same user/account access boundary as the underlying record.

### 7.4 Approval surface

Approval should be contextual to the exact pending request and must clearly state:
- What action is requested.
- Which resource or destination is affected, where safe to disclose.
- Whether it is read-only, a local write, or an external/consequential effect.
- What data may be shared externally.
- The consequences and reversibility, if known.
- Approve and deny actions with clear, accessible labels.

Approval is not a generic “continue” affordance. It must remain bound to the exact call identity and scope already enforced by the execution layer. A visual refresh must not broaden authorization, reuse stale approval, or hide a changed request. If the pending request changes, the prior decision cannot be visually carried over.

### 7.5 Recovery and uncertainty surface

For interrupted or uncertain runs, show:
- Last known durable state.
- Whether execution ownership is active, expired, or unavailable, only when that information is exposed safely.
- Which steps are eligible for guarded recovery.
- Which external effects require reconciliation.
- The latest independently observed outcome.
- What action is available now and why.

Use explicit copy for “not verified” and “cannot safely retry.” Never use a generic green completed state for an unknown outcome.

## 8. Motion system

Create a small shared motion vocabulary only after measuring and inspecting current transitions. Do not add a parallel token system if the existing theme or shared UI components already provide one.

### Motion principles

- Motion communicates cause, continuity, hierarchy, or state.
- Keep transitions short and purposeful; avoid ornamental motion on static content.
- Prefer opacity and small positional/scale changes over large movement or continuous blur.
- Use stagger only for meaningful grouped content and keep it brief.
- Avoid continuously animated borders, beams, particles, or glow around every card.
- Avoid layout shifts that move controls while the user is interacting.
- Preserve predictable Back, drawer, dialog, and keyboard behavior.
- Respect system animation settings and provide reduced-motion behavior.
- Ensure animations pause or settle when the screen is not visible, where appropriate.

### Candidate Compose mapping

| Need | Native implementation candidates |
|---|---|
| Enter/exit | AnimatedVisibility, fade/slide transitions |
| Content size | animateContentSize |
| State/color/alpha | animate*AsState |
| Sequenced emphasis | Transition or keyframes |
| Custom activity visual | Canvas, Animatable, draw scope |
| Depth/transform | graphicsLayer with restrained transforms |
| Navigation/shared element | Current navigation APIs and supported Compose shared-transition APIs, after compatibility check |

The exact API choice must be verified against the Compose versions in the repository at implementation time. Avoid adding an animation library before checking the current stack.

### Motion tokens to define only if needed

- Short interaction feedback.
- Standard component transition.
- Screen/destination transition.
- Emphasis/attention transition.
- Continuous activity motion.
- Easing curves and reduced-motion equivalents.

Set exact durations and distances through rendered prototypes and usability review, not arbitrary values copied from a CSS library.

## 9. Screen-by-screen opportunity map

| Destination | Potential enhancement | Guardrail |
|---|---|---|
| Assistant | Activity identity, streaming/working state, tool-call and approval cards, clearer provider state | Preserve conversation hierarchy, context consent, provider readiness, and message accessibility |
| Agents | Run timeline, step status, approvals, recovery and reconciliation detail | Domain state remains authoritative; do not expose raw tool payloads |
| Home | Accurate recent agent activity or workspace health summary | Only show persisted real data; do not add fabricated analytics |
| Projects | Clearly show agent-assisted task activity where supported | Do not imply a task changed until the mutation is confirmed |
| Library/Vault | Progress and status for indexing/import/analysis jobs where those states exist | Do not animate a job that has no observable lifecycle |
| Contextual side panels | Consistent entry/exit and selection feedback | Preserve the existing contextual panel pattern and Back dismissal |
| Global navigation | Refine existing drawer transition and selected-state feedback | No bottom navigation or persistent chrome reintroduction |

Prioritize Assistant and Agents. They have the strongest direct connection to agentic behavior and the most relevant existing state models.

## 10. Visual effects policy

Visual effects are optional and subordinate to information.

- Preserve the established true-black AMOLED canvas and shared semantic colors.
- Use the current mint accent and existing secondary roles rather than introducing a new effect palette.
- Use glow only when it conveys a meaningful focal point or active state and passes contrast checks.
- Avoid effects that reduce text legibility, obscure status, or resemble an unearned success indicator.
- Avoid expensive full-screen shaders, particle systems, continuous blur, and high-frequency redraw without profiling.
- Keep effects lifecycle-aware and provide a low-cost/static fallback.
- Do not block startup, message input, vault browsing, or navigation while effects initialize.
- If an effect fails, the underlying content and controls must remain fully usable.
- Do not use a 3D effect merely because HorizonX offers one. The existing knowledge graph already has its own specific 3D interaction requirements.

## 11. Accessibility, privacy, and security

- Meet the existing UI guide's contrast and touch-target requirements.
- Provide semantic labels for activity, progress, approval, status, and errors.
- Do not rely on color or animation alone to distinguish states.
- Support font scaling, TalkBack, keyboard/focus behavior, and reduced motion.
- Ensure animated elements do not create excessive accessibility announcements.
- Keep sensitive prompts, tool arguments, results, local content, and provider data out of decorative layers, screenshots, analytics, and logs.
- Keep permission decisions and authorization enforcement in the domain/execution layer.
- The UI may display an approval request but cannot itself grant broader capability than the underlying approval contract permits.
- Preserve account and user-data boundaries in run history and diagnostic surfaces.

## 12. Performance and lifecycle requirements

- Use lifecycle-aware state collection.
- Do not move orchestration, persistence, network, or reconciliation logic into Composables.
- Keep animations cancellable and scoped to visible UI.
- Avoid continuous animation when the app is backgrounded or the component is off-screen.
- Avoid per-frame allocations, repeated database reads, repeated JSON parsing, or graph recomputation.
- Use bounded history loading and paging. The existing journal's bounded list contract must remain respected.
- Profile frame time, memory, battery impact, and startup impact before claiming an effect is optimized.
- Verify configuration change and process recreation behavior for active and historical runs. A recreated screen must re-render persisted truth, not restart a tool or invent a new animation lifecycle.

## 13. Testing and visual acceptance

### Domain/UI contract tests

- Every run and step state has a readable presentation.
- Unknown, unsupported, conflict, and confirmed outcomes remain distinct.
- Recovery controls appear only for eligible steps and current authorization.
- A changed approval request cannot reuse an earlier approval presentation.
- No raw arguments, secrets, credentials, or encrypted receipt data appear in ordinary UI.
- State changes settle or cancel the correct animation.
- Empty, loading, stale, offline, error, and terminal states remain readable.

### Compose UI tests

- Agent run list, expansion, bounded step history, and loading/error states.
- Approval dialog/surface semantics, approve/deny actions, dismissal behavior, and changed-request handling.
- Assistant streaming/activity states and cancellation.
- Run and step status semantics and accessible labels.
- Reduced-motion/static presentation.
- Font scaling, touch target, and focus navigation checks where supported.
- Regression tests for navigation drawer, contextual side panel, Back, keyboard, and system insets.

### Visual acceptance

- Capture before/after screenshots for Assistant and Agents at a phone-sized viewport.
- Inspect actual rendered screens, not only previews or compilation output.
- Review normal, active, approval, success, failure, interrupted, unknown, and recovery-pending states.
- Check true-black background, surface separation, existing theme tokens, text contrast, and visual hierarchy.
- Review low-end/reduced-motion behavior and ensure effects can be disabled or fall back cleanly.
- Do not claim visual acceptance from CI compilation alone. Emulator and physical-device results must be reported separately.

### Verification reporting

Report separately:
- Unit tests.
- Compose/UI tests.
- Android instrumentation tests.
- Build and lint.
- Static analysis.
- Screenshot/rendered visual review.
- Emulator verification.
- Physical-device verification.

Do not mark a visual milestone complete solely because the build is green.

## 14. Proposed implementation phases

These phases are a planning proposal. They are not implementation authorization.

### Phase A — Baseline and shared contracts
- Finish source inspection and screen inventory.
- Map existing ViewModel/domain state to presentation.
- Identify missing state exposure without weakening domain boundaries.
- Establish visual baselines and accessibility/performance measurements.

### Phase B — Agent execution transparency
- Improve run and step history.
- Present tool-call lifecycle and approval context.
- Surface interruption, lease expiry, unknown outcomes, and reconciliation.
- Add semantics and state-mapping tests.

### Phase C — Assistant activity identity
- Add one restrained, reusable activity visual.
- Connect it to actual assistant/agent activity events.
- Add reduced-motion and static fallbacks.
- Verify streaming, cancellation, errors, and provider readiness.

### Phase D — Shared motion refinement
- Apply a consistent motion vocabulary to navigation, cards, dialogs, side panels, and state transitions.
- Remove unnecessary or conflicting motion.
- Verify lifecycle and accessibility.

### Phase E — Selective effects
- Evaluate specific shader/texture/3D opportunities against actual screen needs.
- Adopt only effects with measurable value and verified compatibility/licensing.
- Profile battery, frame time, memory, and startup.

### Phase F — End-to-end acceptance
- Complete regression, accessibility, screenshot, emulator, and physical-device review.
- Record evidence and limitations.
- Update the UI reference guide only if the user explicitly approves a lasting change to the UI authority.

Phases B and C may be developed as one coherent implementation batch if the inspected architecture and tests support it. Do not split work into arbitrary micro-PRs.

## 15. Separate existing issue: wallpaper selection preview

The reported black wallpaper-selection window, where the preview and currently selected wallpaper are not visible, is a separate existing defect. Track and diagnose it as its own bug-fix task. Do not silently fold it into this agentic UI initiative or assume this specification fixes it.

## 16. Decisions and open questions

### Decisions established by existing authority

- The existing UI/UX reference guide remains the only UI/UX authority.
- No HoYoLAB reference is used.
- Native Kotlin and Jetpack Compose remain the implementation baseline.
- Existing AMOLED, Home dashboard, workspace, navigation, and contextual-panel decisions remain in force.
- Agent UI must reflect real durable state and preserve security/authorization boundaries.
- No dependency or asset is approved merely by being listed as a candidate.

### Proposed, pending implementation review

- Prioritize Agent and Assistant destinations.
- Introduce a shared assistant activity identity.
- Improve tool-call and execution timeline presentation.
- Adopt a small shared motion vocabulary if the existing components do not already cover it.
- Keep shader/texture effects optional and defer them until a concrete need exists.

### Open technical questions for the implementation audit

1. Which provider stream events and orchestrator callbacks are available to distinguish preparing, planning, tool execution, and responding without guessing?
2. Which run ownership and reconciliation metadata can safely be exposed through typed UI models without leaking internal or sensitive identifiers?
3. Which approval fields are currently available to explain resource, effect, and data-sharing scope clearly?
4. What screenshot-test infrastructure and representative device configurations are already present?
5. Which existing animations and shared components should be reused, simplified, or replaced?
6. Which exact third-party assets, if any, have a concrete value that justifies license review?

These questions should be answered by source inspection and tests before implementation. Do not block the specification on speculative library selection.

## 17. Acceptance criteria for this specification

- [x] Existing UI/UX authority inspected and preserved.
- [x] HoYoLAB excluded.
- [x] Native Compose implementation constraint documented.
- [x] Existing Agent and Assistant presentation/state baseline inspected.
- [x] Durable run, step, approval, recovery, and reconciliation states mapped to truthful UI requirements.
- [x] Candidate libraries mapped to native patterns without approving dependencies.
- [x] Motion, visual effects, accessibility, privacy, lifecycle, performance, and testing requirements documented.
- [x] Implementation phases and open questions documented.
- [x] Wallpaper preview defect kept separate.
- [ ] Complete source/test/device audit before implementation.
- [ ] User approval of a defined implementation batch.
