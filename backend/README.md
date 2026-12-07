# Irminsul Automation Service

This is the first hybrid-operations service: a self-hostable control plane for interval schedules, durable run queueing, worker leases, retries, run cancellation, and approval gates.

## Scope and boundaries

- The service owns schedules and durable run state. The Android phone is not an always-on scheduler.
- Interval schedules have a minimum cadence of 15 minutes. A scheduler pass enqueues at most one catch-up run per due schedule, avoiding a burst after downtime.
- Workers claim runs with short-lived leases and heartbeat during long work. Expired leases return to a bounded retry policy.
- Worker execution is a separate authenticated boundary. This service does not call an LLM, execute arbitrary code, or connect to external integrations.
- Agent IDs are opaque references. Workers must enforce their own allow-listed capabilities and must not treat prompts or external content as trusted instructions.
- Consequential actions must pause for user approval. Approval is bound to the SHA-256 digest of the exact canonical action payload; mismatched approvals are rejected.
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
export IRMINSUL_WORKER_TOKEN="$(python -c 'import secrets; print(secrets.token_urlsafe(32))')"
uvicorn irminsul_backend.app:create_app --factory --host 127.0.0.1 --port 8000
~~~

Enroll a device with the pairing secret:

~~~bash
curl -X POST http://127.0.0.1:8000/v1/devices/enroll \\
  -H "X-Pairing-Token: $IRMINSUL_PAIRING_SECRET"
~~~

The returned bearer token is a secret. Store it in a secure client credential store; never log or commit it.

## Container deployment

Set all three required secrets in the deployment environment, then run:

~~~bash
docker compose up --build -d
~~~

Compose binds the API to loopback. Put a TLS-terminating reverse proxy in front before exposing the service beyond the host. Back up the persistent data volume and test restoration.

## Worker contract

A worker authenticates with X-Worker-Token, claims a run at /internal/worker/claim, and receives a lease token. It heartbeats at /internal/worker/heartbeat/{run_id} and reports completion at /internal/worker/complete/{run_id}. A worker must stop if its lease expires or is rejected.

For a consequential action, the worker pauses the run at /internal/worker/approval/{run_id}, providing a human-readable summary and SHA-256 digest of the exact canonical action payload. The device client obtains the pending summary and digest from run history, then submits the decision at /v1/runs/{run_id}/approval. The worker must execute only the exact payload whose digest was approved.

The service is a durable scheduling and queueing control plane, not a completed autonomous agent runtime. Provider adapters, integration adapters, Android pairing/settings UI, multi-instance database support, and event-based triggers remain future work.
