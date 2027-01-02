# Irminsul Automation Service

## Current Rust migration status

- The Python FastAPI service and worker remain the only operational backend implementation.
- The Rust workspace in `backend/rust/` is an in-progress migration target. It currently contains a pure execution-state crate only.
- Rust does not yet provide the HTTP API, SQLite persistence, encryption adapter, scheduler, or worker process.
- Do not route service traffic to Rust or allow Rust and Python to write to the same database until parity, migration, recovery, and rollback gates pass.

This is the first hybrid-operations service: a self-hostable control plane for interval schedules, durable run queueing, worker leases, retries, run cancellation, and approval gates.

## Scope and boundaries

- The service owns schedules and durable run state. The Android phone is not an always-on scheduler.
- Interval schedules have a minimum cadence of 15 minutes. A scheduler pass enqueues at most one catch-up run per due schedule, avoiding a burst after downtime.
- Event triggers match an exact lowercase event type and optional exact typed scalar fields. Event ingestion accepts either a paired-device bearer token or a dedicated event-source token. Source tokens are scoped to event ingestion only and restricted to an explicit allowlist of 1–20 event types. They are stored as SHA-256 hashes, shown once at creation, revocable independently, and automatically revoked when their parent device is disconnected. Each device may have at most 25 active sources. Event IDs are idempotent within each source identity; each accepted event is evaluated once. Use a distinct source token for every external publisher; never distribute a device bearer token.
- Event payloads are limited to 8 KiB, 32 flat scalar fields, and bounded field/string sizes. Trigger match criteria and prompts are encrypted at rest. Matching events create durable `event` runs whose event context is explicitly labelled untrusted data.
- Trigger CRUD is available at `/v1/event-triggers`; source credentials are managed through `GET/POST /v1/event-sources` and `DELETE /v1/event-sources/{source_id}`; authenticated event ingestion is `POST /v1/events` with `X-Event-Source-Token` for external publishers or device bearer auth for the Android client. Deleting a trigger cancels its queued, retry-waiting, and approval-waiting runs while preserving run history. Event receipts are retained to prevent replay; no event receipt cleanup policy is implemented yet.
- Workers claim runs with short-lived leases and heartbeat during long work. Expired leases return to a bounded retry policy.
- The separate worker authenticates to the queue and executes one bounded, read-only OpenAI-compatible chat completion per run. It sends no tools and has no access to app memory or external integrations.
- The initial provider adapter accepts an OpenAI-compatible chat-completions endpoint. Provider credentials stay in worker environment variables and are not stored in the service database.
- Agent IDs are opaque labels in this service; the worker does not resolve them to Android agent profiles. Each automation prompt must contain the complete task instructions. Workers must treat prompts and external content as untrusted input.
- The approval API is a hand-off contract for future tool-capable workers. Approval is bound to the SHA-256 digest of the exact canonical action payload; mismatched completion digests are rejected. The included read-only worker cannot request or execute consequential actions.
- Device bearer tokens and worker lease tokens are stored only as SHA-256 hashes. Worker authentication uses a separate secret.
- Prompts, results, errors, and approval summaries use AES-256-GCM authenticated encryption with a deployment-owned 32-byte key. Losing this key makes those payloads unrecoverable; back it up separately from the database.
- This initial service uses SQLite for a portable single-instance deployment. Multi-instance and PostgreSQL operation are not claimed.

## Run locally

Python 3.12+ is required.

~~~bash
cd backend
python -m venv .venv
source .venv/bin/activate
pip install -e '.[test]'
export IRMINSUL_ENCRYPTION_KEY="$(python -c 'import base64, secrets; print(base64.urlsafe_b64encode(secrets.token_bytes(32)).decode())')"
export IRMINSUL_PAIRING_SECRET="$(python -c 'import secrets; print(secrets.token_urlsafe(32))')"
export IRMINSUL_AI_API_KEY='your-provider-key'
export IRMINSUL_AI_MODEL='your-openai-compatible-model'
export IRMINSUL_AI_BASE_URL='https://api.openai.com/v1'
export IRMINSUL_WORKER_TOKEN="$(python -c 'import secrets; print(secrets.token_urlsafe(32))')"
uvicorn irminsul_backend.app:create_app --factory --host 127.0.0.1 --port 8000
~~~

In a second shell, export the same worker token and provider settings, then start the worker:

~~~bash
python -m irminsul_backend.worker
~~~

Enroll a device with the pairing secret:

~~~bash
curl -X POST http://127.0.0.1:8000/v1/devices/enroll \\
  -H "X-Pairing-Token: $IRMINSUL_PAIRING_SECRET"
~~~

The returned bearer token is a secret. Store it in a secure client credential store; never log or commit it. The worker API key is configured separately in the worker environment and is never returned to the Android client.

## Container deployment

Set the encryption, pairing, worker, and provider credentials in the deployment environment, then run:

~~~bash
docker compose up --build -d
~~~

Compose binds the API to loopback. Put a TLS-terminating reverse proxy in front before exposing the service beyond the host. Back up the persistent data volume and test restoration.

## Worker contract

The included worker process authenticates with X-Worker-Token, claims a run at /internal/worker/claim, and receives a short-lived lease token. It makes one read-only chat-completion request and reports the result at /internal/worker/complete/{run_id}. The provider request timeout is shorter than the lease duration. Future workers that perform longer tasks must heartbeat at /internal/worker/heartbeat/{run_id} and stop if their lease expires or is rejected.

A future tool-capable worker can opt in to approved-action queue entries by claiming with supports_approved_actions=true. It must pause a consequential action at /internal/worker/approval/{run_id}, providing a human-readable summary and SHA-256 digest of the exact canonical action payload. The device client obtains the pending summary and digest from run history, then submits the decision at /v1/runs/{run_id}/approval. Completion is rejected unless the worker supplies the same executed_action_digest. The included read-only worker does not opt in and cannot claim approved-action runs.

The service includes a bounded single-turn provider worker, but it is not a multi-step autonomous agent runtime. The worker executes the automation's complete prompt; it does not retrieve local Android agent instructions or memories. The worker cannot call tools or integrations. Additional provider adapters, integration adapters, Android event-trigger management/event-source integrations, multi-instance database support, and a bounded event-receipt retention policy remain future work.


## Authenticated visual-analysis dispatch (synchronous, single-page contract)

POST /v1/visual-analysis accepts one locally rendered page from an authenticated paired device and routes it through the shared OpenRouter chat-completions gateway. The client supplies an explicit allowlisted model ID; the server does not accept arbitrary provider URLs, redirects, or tools. The request binds recent one-shot consent to the disclosure version, source document/revision, page, task, provider, and exact model. This is synchronous single-page dispatch, not a durable background job.

OpenRouter credentials are provisioned separately through the authenticated per-device credential endpoints. The backend encrypts each credential at rest with AES-GCM and device/provider-bound associated data; status exposes only a domain-separated HMAC-SHA-256 fingerprint keyed by the high-entropy provider credential. Android and the backend compute the same opaque rotation value without sharing the backend encryption key. The visual-analysis request body contains no provider key. Credential lookup is scoped to the authenticated device, and device revocation deletes that device's stored credentials. The encryption key remains a deployment secret; operators with access to the running service and key can decrypt credentials.

Request limits include a 4 MiB image, 12 MP rendered page, 2,000-character task, 4,000-character result, 64 KiB provider response, and five-minute consent freshness window. Deploy behind TLS; the endpoint must not be exposed over plaintext HTTP. Reverse proxies and APM must not record credential-provisioning request bodies. Multi-page context and durable asynchronous job execution remain unimplemented. Consent is authenticated as coming from a paired device; it is not cryptographic proof of UI state against a compromised client.
