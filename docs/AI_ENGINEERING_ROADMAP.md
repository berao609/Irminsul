# AI Engineering Strategy and Roadmap

**Document role:** AI engineering quality requirements, evaluation strategy, and staged implementation direction.  
**Product:** Irminsul, an Android-first personal AI system.  
**Status:** Proposed roadmap. Existing repository rules and product specifications remain authoritative.  
**Baseline:** `main` at `8155e9491af71332c3a4f80d1e653a7dc1aa01f6`.

## 1. Purpose

Irminsul must be engineered as a dependable AI system, not only as an application that calls language models.

The system must retrieve relevant evidence, preserve user knowledge, respect permissions, explain uncertainty, and execute only authorized work.

This roadmap adds an AI engineering quality discipline to the existing product architecture. It does not replace the Android, memory, knowledge, vault, project, agent, or backend roadmaps.

## 2. Engineering principles

1. **Evidence before generation.** Ground factual answers in authorized, traceable evidence. State when evidence is missing, conflicting, stale, or incomplete.
2. **Deterministic behavior first.** Use ordinary code for rules and outcomes that can be checked exactly. Use models for interpretation and tasks that need model capabilities.
3. **Permission checks at execution boundaries.** Retrieval, context compilation, and tool execution must enforce the applicable source and action permissions. A graph link or model instruction cannot grant access.
4. **Provider neutrality.** Keep model, embedding, and external-service protocols behind replaceable adapters. Do not make a provider-specific protocol the internal domain contract.
5. **Observable execution.** Make retrieval and agent behavior diagnosable without creating unrestricted copies of personal data.
6. **Evaluation before expansion.** Establish measurable acceptance criteria before adding broader autonomous behavior.
7. **Honest status and reporting.** Separate implemented, verified, in-progress, proposed, and unverified capabilities.

## 3. Scope and architecture boundaries

AI engineering spans the existing Irminsul architecture:

- **Assistant and orchestration:** context preparation, model selection, planning, tool selection, response synthesis, and bounded delegation.
- **Memory and knowledge:** capture, revision history, graph relationships, provenance, temporal validity, and evidence state.
- **Retrieval:** source adapters, consent scopes, lexical and structured retrieval, graph expansion, semantic retrieval, ranking, and evidence assembly.
- **Agents and automations:** scoped execution, approval, cancellation, retries, audit history, and recovery.
- **Integrations:** provider adapters, MCP interoperability, repositories, files, and external services.
- **Infrastructure:** encrypted persistence, observability, deployment, evaluation, and recovery.

Keep these as responsibility boundaries. Do not add deployable services, frameworks, databases, or abstractions without a measured need.

The canonical user data remains in its designated source of truth. Search indexes, embeddings, extracted passages, graph projections, summaries, and caches are derived data. They must be rebuildable and must not silently become competing canonical records.

## 4. Evaluation strategy

Evaluation is a product quality and safety requirement. It is not limited to checking whether a model response sounds useful.

### 4.1 Evaluation layers

Use several evaluation methods. Do not ask an LLM judge to verify behavior that code can check exactly.

**Deterministic tests**

Use code-based assertions for:

- Source consent and allowlist enforcement.
- Exact record identity and revision validation.
- Deleted, stale, unavailable, or integrity-failed references.
- Graph expansion limits and source-scope isolation.
- Provenance presence and source classification.
- Structured output schemas and tool argument validation.
- Approval requirements, denial behavior, and action-state transitions.
- Cancellation, retry, and partial-source failure behavior.

A violation of a security, privacy, data-integrity, or authorization invariant is a hard failure.

**Retrieval evaluations**

Maintain a versioned, synthetic or explicitly approved evaluation corpus. Record relevance labels and expected source boundaries.

Measure suitable metrics, including:

- Precision@k and Recall@k.
- Mean reciprocal rank (MRR).
- Normalized discounted cumulative gain (nDCG).
- Source coverage and per-source contribution.
- Retrieval latency and resource use.

Metrics must be interpreted against the dataset and task. Synthetic results do not establish real-world quality.

**Answer and agent evaluations**

Assess:

- Faithfulness to retrieved evidence.
- Citation and provenance correctness.
- Relevance and completeness.
- Temporal and conflict handling.
- Appropriate uncertainty.
- Tool selection and argument correctness.
- Task completion and truthful failure reporting.

Use human-reviewed reference examples for representative tasks. Add model-assisted judges only for qualities that lack reliable deterministic assertions.

### 4.2 LLM-as-a-Judge controls

A model judge is an evaluator, not an authority.

- Define the rubric and scoring scale.
- Compare judge results with human labels.
- Measure agreement and identify systematic bias.
- Recalibrate when the judge model or rubric changes.
- Keep security, consent, and data-integrity checks deterministic.
- Record evaluator model, version, rubric version, and dataset version.

Do not use a judge score alone to approve consequential actions or override a deterministic failure.

### 4.3 Real-world trace review

Build the evaluation set from observed failure modes, not only anticipated happy paths.

Review production traces only under an explicit privacy and consent policy. Prefer redacted metadata, synthetic reproductions, and user-approved examples.

A target such as 100 reviewed traces is a useful investigation goal, not a universal release gate. Set sample sizes based on task diversity, risk, and statistical confidence.

## 5. Execution observability

Irminsul should provide end-to-end traces for assistant and agent runs.

A trace should link the relevant stages:

1. User request and execution identifier.
2. Applicable permissions and source allowlist.
3. Context compilation and prompt-template version.
4. Retrieval sources, methods, candidate counts, and selected evidence identifiers.
5. Graph expansion and reference-resolution outcomes.
6. Model provider, model identifier, and capability selection.
7. Tool calls, validated arguments, approval outcomes, and results.
8. Response validation and completion state.
9. Latency, token usage, retries, and errors.
10. Applicable evaluation results.

### 5.1 Privacy and retention

Observability must not become an unrestricted second copy of personal knowledge.

- Do not log credentials, secrets, decrypted memory, or full private tool payloads.
- Prefer opaque record identifiers and structured, redacted metadata.
- Store sensitive trace payloads only when a documented use case requires them and the user has authorized that use.
- Apply encryption, access controls, retention limits, and deletion behavior.
- Keep provider data-sharing consent separate from local diagnostic collection.
- Do not send trace content to a third-party observability service without an explicit integration and data-handling review.

Trace completeness must not weaken source consent or data minimization.

## 6. Workflow and tool interoperability

Use deterministic workflows for predictable operations. Use model planning only where interpretation or flexible sequencing adds value.

Keep internal tool contracts provider-neutral. Each tool must declare and validate:

- Stable name and typed input/output.
- Read, write, or consequential-action classification.
- Required source and action permissions.
- Input, output, and execution limits.
- Timeout and cancellation behavior.
- Error semantics and audit requirements.

Enforce authorization inside the tool execution boundary. Never trust a model-generated permission claim.

### 6.1 MCP boundary

Model Context Protocol (MCP) is an interoperability option for external tools and services.

- Use native Irminsul contracts inside the application.
- Add MCP adapters when external interoperability provides concrete value.
- Expose only explicitly allowlisted capabilities.
- Apply the same authentication, authorization, validation, limits, and audit rules as native tools.
- Treat remote tool descriptions and results as untrusted data.
- Do not require MCP for local operation or core product behavior.

MCP adoption is a design choice for specific integration needs, not a requirement to rewrite internal interfaces.

## 7. CI/CD quality gates

Extend the existing GitHub Actions workflow as evaluation capabilities become reliable.

Trigger relevant evaluations when changes affect:

- Retrieval adapters, ranking, filters, or graph traversal.
- Context compilation and prompt templates.
- Model or embedding provider adapters.
- Tool contracts, permissions, or orchestration.
- Evaluation datasets, metrics, or judge rubrics.

Use staged enforcement:

1. Run deterministic unit and integration tests as required checks.
2. Run synthetic retrieval evaluations for affected retrieval paths.
3. Run model-assisted evaluations as informational checks while their stability and cost are measured.
4. Promote calibrated evaluations to required checks when they have stable datasets, thresholds, and reproducible execution.
5. Block merge or release on defined hard failures and material regressions.

Do not run expensive model evaluations for unrelated changes. Keep evaluation fixtures synthetic or explicitly approved. Pin dataset and evaluator versions so results can be compared.

A passing evaluation does not replace Android build, lint, backend tests, CodeQL, security review, or device verification.

## 8. Model selection and cost control

Introduce model routing only after task requirements and evaluation baselines exist.

Routing may consider:

- Task type and complexity.
- Required context length and model capabilities.
- Quality thresholds and evaluation results.
- Latency and token cost.
- Provider availability and failure behavior.
- User provider preferences and privacy restrictions.

Prefer deterministic parsers and local code for simple extraction and structured transformations when they meet the quality requirement.

Never route sensitive context to a new provider without the required user authorization. Do not silently weaken quality or privacy to reduce cost.

Measure cost and latency by task category. Add caching only with explicit invalidation, privacy, and data-freshness rules.

## 9. Cryptographic agility and post-quantum readiness

Treat post-quantum cryptography as a security architecture workstream, not an immediate algorithm replacement.

Assess:

- Current encryption and key-management boundaries.
- Versioning of encrypted records and backup formats.
- Key rotation and recovery procedures.
- Cryptographic agility and migration compatibility.
- Applicable standards and platform support for post-quantum key establishment and signatures.
- Data sensitivity and confidentiality lifetime.

Prefer established standards and vetted platform or library implementations. Do not design custom cryptography.

Any migration must preserve data recovery, backup compatibility, and existing security boundaries. Do not replace current encryption algorithms without a threat-model, compatibility review, and tested migration plan.

## 10. Staged implementation roadmap

The sequence below is a planning dependency, not a claim that each phase has started. Update progress only when source changes and verification support the status.

### Stage A — Complete and measure retrieval foundations

- Complete the planned Hybrid Graph RAG capabilities.
- Preserve source consent, exact reference resolution, provenance, temporal validity, and partial-failure behavior.
- Extend synthetic retrieval evaluations across all supported source families.
- Establish approved evaluation data and relevance labels.
- Measure retrieval quality and resource limits before selecting further infrastructure.

### Stage B — Establish AI evaluation contracts

- Define task-specific evaluation schemas and datasets.
- Add deterministic answer, tool, permission, and provenance assertions.
- Add human-reviewed reference examples.
- Define thresholds and regression policy.
- Keep LLM judges informational until calibrated.

### Stage C — Add privacy-preserving observability

- Introduce trace identifiers and stage-level events.
- Record retrieval, model, tool, approval, and completion metadata.
- Add latency, token, retry, and failure measurements.
- Define retention, deletion, encryption, and access controls.
- Verify that logs do not contain secrets or unrestricted personal content.

### Stage D — Strengthen agent orchestration

- Standardize provider-neutral tool contracts.
- Add bounded workflow composition and recovery.
- Preserve explicit approval for consequential actions.
- Add MCP adapters only for justified integrations.
- Verify authorization, cancellation, retries, and audit history.

### Stage E — Enforce AI regression gates

- Run deterministic and retrieval evaluations in CI.
- Add calibrated model evaluations for selected tasks.
- Track quality, latency, and cost regressions.
- Require stable, reproducible checks before making them merge gates.

### Stage F — Optimize production execution

- Introduce capability-aware model routing.
- Measure provider reliability and task-specific cost.
- Add justified caching and provider recovery.
- Preserve privacy, quality, and user provider preferences.

### Continuous security work

Review cryptographic agility, provider security, data retention, integration permissions, and recovery throughout all stages. Post-quantum migration proceeds only after a separate evidence-based design and compatibility assessment.

## 11. Current baseline and known gaps

This section records the repository state used when this roadmap was proposed. It must be reconciled with current source and CI before implementation planning.

**Established foundations include:**

- Provider-neutral assistant transports and context compilation.
- Encrypted local memory, knowledge graph, project/task, conversation, and agent records.
- Per-turn source consent and bounded retrieval.
- Vault-aware lexical retrieval with source revision evidence.
- Unified consent-scoped multi-source retrieval and rank fusion.
- Encrypted cross-source graph references.
- Exact reference resolution with source-native revision checks.
- A provider-neutral shared tool runtime with risk-based approval controls, now exposing confirmed local writes for candidate memory, inferred graph entities, projects/tasks, and Markdown vault notes to both Assistant chat and internal agents.
- A self-hostable automation control plane with a bounded read-only worker.

**Known gaps at this baseline include:**

- Full semantic/vector retrieval and complete Hybrid Graph RAG.
- Production document ingestion, chunking, embeddings, and vector indexing.
- A unified end-to-end retrieval-to-agent workflow.
- A complete assistant/agent trace and observability system.
- A broad, human-reviewed evaluation suite for real assistant tasks.
- Calibrated LLM-as-a-Judge evaluators.
- CI gates for model-based evaluation.
- Capability-aware model routing and measured cost optimization.
- A post-quantum cryptography migration assessment.

The current retrieval evaluation work includes synthetic metrics and deterministic controls. The open end-to-end graph-linked retrieval evaluation PR adds deterministic six-family coverage and a small production retrieval-contract/ranking correction; it does not establish answer-quality evaluation or production observability.

## 12. Learning references

Use technical references to support implementation decisions. Do not treat a book, course, or vendor article as an architectural authority.

Suggested reading:

- *AI Engineering: Building Applications with Foundation Models* — Chip Huyen.
- *Evals for AI Engineers* — Shreya Shankar and Hamel Husain, subject to publication and availability.
- Official model-provider documentation, API references, engineering articles, and research papers.
- Official MCP specification and security guidance.

Read material alongside a real Irminsul implementation problem. Validate current APIs, licensing, compatibility, and operational constraints before adopting a technology.

## 13. Decision and status policy

This document proposes an engineering roadmap. It does not authorize an immediate architecture rewrite or declare future work complete.

- Existing `AGENTS.md` rules remain mandatory.
- `docs/SPECS.md` remains the product and architecture authority.
- `docs/PROGRESS_MILESTONES.md` remains the authority for active work and verified outcomes.
- Update this roadmap when implementation evidence changes its assumptions or sequence.
- Record material technology choices in the appropriate architecture decision section of `docs/SPECS.md`.
- Do not duplicate detailed implementation status across documents.

