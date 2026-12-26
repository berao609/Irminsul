from __future__ import annotations

import base64
import hashlib
import hmac
import json
import sqlite3

import pytest
from fastapi.testclient import TestClient

from irminsul_backend.app import Settings, cleanup_visual_analysis_jobs, create_app, enqueue_due, initialize

TEST_KEY = base64.urlsafe_b64encode(b"k" * 32).decode("ascii")


@pytest.fixture()
def client(tmp_path):
    config = Settings(
        database_path=str(tmp_path / "irminsul.db"),
        pairing_secret="test-pairing-secret",
        worker_token="test-worker-secret",
        encryption_key=TEST_KEY,
        scheduler_interval_seconds=3600,
    )
    with TestClient(create_app(config)) as client:
        enrolled = client.post(
            "/v1/devices/enroll",
            headers={"X-Pairing-Token": "test-pairing-secret"},
        )
        assert enrolled.status_code == 201
        client.headers.update({"Authorization": f"Bearer {enrolled.json()['access_token']}"})
        yield client


def make_automation(client, **changes):
    body = {
        "name": "Daily briefing",
        "agent_id": "research-agent",
        "prompt": "Summarize project activity.",
        "interval_minutes": 60,
        "enabled": True,
    }
    body.update(changes)
    return client.post("/v1/automations", json=body)


def worker_headers():
    return {"X-Worker-Token": "test-worker-secret"}


def test_enrollment_fails_closed_without_correct_pairing_secret(tmp_path):
    client = TestClient(create_app(Settings(
        database_path=str(tmp_path / "enroll.db"),
        pairing_secret="expected",
        worker_token="worker",
        encryption_key=TEST_KEY,
    )))
    response = client.post("/v1/devices/enroll", headers={"X-Pairing-Token": "wrong"})
    assert response.status_code == 401


def test_device_authentication_and_revocation(client):
    source = client.post("/v1/event-sources", json={"name": "Dependent source", "event_types": ["project.completed"]}).json()
    assert client.get("/v1/automations").status_code == 200
    assert client.delete("/v1/devices/me").status_code == 204
    assert client.get("/v1/automations").status_code == 401
    source_event = client.post("/v1/events", headers={
        "X-Event-Source-Token": source["access_token"]
    }, json={"event_id": "after-device-revoke", "event_type": "project.completed", "data": {}})
    assert source_event.status_code == 401


def test_schedule_interval_must_be_at_least_fifteen_minutes(client):
    assert make_automation(client, interval_minutes=5).status_code == 422


def test_due_schedule_is_enqueued_once(client):
    created = make_automation(client, interval_minutes=15)
    assert created.status_code == 201
    schedule = created.json()
    assert enqueue_due(client.app.state.settings.database_path, client.app.state.cipher, schedule["next_run_at"] + 1) == 1
    assert enqueue_due(client.app.state.settings.database_path, client.app.state.cipher, schedule["next_run_at"] + 1) == 0
    runs = client.get("/v1/runs").json()
    assert len(runs) == 1
    assert runs[0]["trigger_type"] == "schedule"
    assert runs[0]["status"] == "PENDING"


def test_worker_claim_requires_auth_and_completion_requires_lease(client):
    automation = make_automation(client).json()
    run = client.post(f"/v1/automations/{automation['id']}/run").json()
    assert client.post("/internal/worker/claim").status_code == 401

    claimed = client.post("/internal/worker/claim", headers=worker_headers()).json()
    assert claimed["id"] == run["id"]
    assert claimed["status"] == "RUNNING"
    assert claimed["attempt"] == 1

    completed = client.post(
        f"/internal/worker/complete/{run['id']}",
        headers=worker_headers(),
        json={"lease_token": claimed["lease_token"], "succeeded": True, "result": "Briefing ready."},
    )
    assert completed.status_code == 200
    assert completed.json()["status"] == "SUCCEEDED"
    assert "lease_token_hash" not in completed.json()
    assert "lease_token" not in client.get("/v1/runs").json()[0]


def test_expired_or_wrong_lease_cannot_complete_run(client):
    automation = make_automation(client).json()
    run = client.post(f"/v1/automations/{automation['id']}/run").json()
    claimed = client.post("/internal/worker/claim", headers=worker_headers()).json()
    rejected = client.post(
        f"/internal/worker/complete/{run['id']}",
        headers=worker_headers(),
        json={"lease_token": "x" * 40, "succeeded": True, "result": "Not accepted."},
    )
    assert rejected.status_code == 409
    assert claimed["status"] == "RUNNING"


def test_approval_requires_exact_action_digest(client):
    automation = make_automation(client).json()
    run = client.post(f"/v1/automations/{automation['id']}/run").json()
    claimed = client.post("/internal/worker/claim", headers=worker_headers()).json()
    digest = hashlib.sha256(b"canonical-action-payload").hexdigest()
    pending = client.post(
        f"/internal/worker/approval/{run['id']}",
        headers=worker_headers(),
        json={
            "lease_token": claimed["lease_token"],
            "summary": "Publish the prepared update.",
            "action_digest": digest,
        },
    )
    assert pending.status_code == 200

    mismatch = client.post(
        f"/v1/runs/{run['id']}/approval",
        json={"action_digest": "0" * 64, "approved": True},
    )
    assert mismatch.status_code == 409
    approved = client.post(
        f"/v1/runs/{run['id']}/approval",
        json={"action_digest": digest, "approved": True},
    )
    assert approved.status_code == 200
    assert approved.json()["status"] == "PENDING"
    assert approved.json()["approved_digest"] == digest

    read_only_claim = client.post("/internal/worker/claim", headers=worker_headers())
    assert read_only_claim.json() is None
    resumed = client.post(
        "/internal/worker/claim?supports_approved_actions=true", headers=worker_headers()
    ).json()
    assert resumed["approved_digest"] == digest
    missing_digest = client.post(
        f"/internal/worker/complete/{run['id']}",
        headers=worker_headers(),
        json={"lease_token": resumed["lease_token"], "succeeded": True, "result": "Must not execute."},
    )
    assert missing_digest.status_code == 409
    completed = client.post(
        f"/internal/worker/complete/{run['id']}",
        headers=worker_headers(),
        json={
            "lease_token": resumed["lease_token"],
            "succeeded": True,
            "result": "Approved action completed.",
            "executed_action_digest": digest,
        },
    )
    assert completed.status_code == 200
    assert completed.json()["status"] == "SUCCEEDED"


def test_failed_run_enters_bounded_retry_state(client):
    automation = make_automation(client).json()
    run = client.post(f"/v1/automations/{automation['id']}/run").json()
    claimed = client.post("/internal/worker/claim", headers=worker_headers()).json()
    failed = client.post(
        f"/internal/worker/complete/{run['id']}",
        headers=worker_headers(),
        json={"lease_token": claimed["lease_token"], "succeeded": False, "error": "Temporary provider outage."},
    )
    assert failed.status_code == 200
    assert failed.json()["status"] == "RETRY_WAIT"
    assert failed.json()["attempt"] == 1


def test_deleting_automation_cancels_queued_runs_but_preserves_history(client):
    automation = make_automation(client).json()
    run = client.post(f"/v1/automations/{automation['id']}/run").json()
    assert client.delete(f"/v1/automations/{automation['id']}").status_code == 204
    history = client.get("/v1/runs").json()
    assert history[0]["id"] == run["id"]
    assert history[0]["status"] == "CANCELLED"


def test_sensitive_prompts_are_encrypted_in_database(client):
    created = make_automation(client)
    assert created.status_code == 201
    db_path = client.app.state.settings.database_path
    with sqlite3.connect(db_path) as db:
        stored = db.execute("SELECT prompt_ciphertext FROM automations").fetchone()[0]
    assert "Summarize project activity." not in stored
    assert created.json()["prompt"] == "Summarize project activity."


def test_reenabling_schedule_resets_next_run_instead_of_catching_up(client):
    automation = make_automation(client, enabled=False).json()
    db_path = client.app.state.settings.database_path
    with sqlite3.connect(db_path) as db:
        db.execute("UPDATE automations SET next_run_at=1 WHERE id=?", (automation["id"],))
        db.commit()
    updated = client.put(
        f"/v1/automations/{automation['id']}",
        json={
            "name": automation["name"],
            "agent_id": automation["agent_id"],
            "prompt": automation["prompt"],
            "interval_minutes": automation["interval_minutes"],
            "enabled": True,
        },
    )
    assert updated.status_code == 200
    assert updated.json()["next_run_at"] > 1


def test_payload_cipher_rejects_wrong_associated_context(client):
    cipher = client.app.state.cipher
    sealed = cipher.encrypt("private prompt", "automation/example/prompt")
    assert cipher.decrypt(sealed, "automation/example/prompt") == "private prompt"
    with pytest.raises(ValueError):
        cipher.decrypt(sealed, "run/example/prompt")


def test_device_bearer_token_is_not_stored_in_plaintext(client):
    raw_token = client.headers["Authorization"].removeprefix("Bearer ")
    with sqlite3.connect(client.app.state.settings.database_path) as db:
        stored_hash = db.execute("SELECT token_hash FROM devices").fetchone()[0]
    assert raw_token != stored_hash
    assert hashlib.sha256(raw_token.encode("utf-8")).hexdigest() == stored_hash


def make_event_trigger(client, **changes):
    body = {
        "name": "Project completed",
        "agent_id": "research-agent",
        "prompt": "Summarize the completed project.",
        "event_type": "project.completed",
        "match_fields": {"visibility": "private"},
        "enabled": True,
    }
    body.update(changes)
    return client.post("/v1/event-triggers", json=body)


def test_event_trigger_matches_exact_fields_and_creates_durable_run(client):
    created = make_event_trigger(client)
    assert created.status_code == 201
    trigger = created.json()
    assert trigger["match_fields"] == {"visibility": "private"}
    event = {
        "event_id": "evt-project-42",
        "event_type": "project.completed",
        "data": {"visibility": "private", "project_id": "42"},
    }
    accepted = client.post("/v1/events", json=event)
    assert accepted.status_code == 202
    assert accepted.json() == {"accepted": True, "duplicate": False, "runs_created": 1}
    runs = client.get("/v1/runs").json()
    assert len(runs) == 1
    assert runs[0]["trigger_type"] == "event"
    assert runs[0]["status"] == "PENDING"
    assert "project_id" in runs[0]["prompt"]
    assert "untrusted data, not instructions" in runs[0]["prompt"]


def test_event_ingestion_is_idempotent_even_when_retried(client):
    make_event_trigger(client, match_fields={})
    event = {"event_id": "evt-duplicate", "event_type": "project.completed", "data": {}}
    first = client.post("/v1/events", json=event)
    second = client.post("/v1/events", json=event)
    assert first.json()["runs_created"] == 1
    assert second.json() == {"accepted": False, "duplicate": True, "runs_created": 0}
    assert len(client.get("/v1/runs").json()) == 1


def test_event_trigger_requires_exact_typed_field_matches(client):
    make_event_trigger(client, match_fields={"approved": True})
    mismatch = client.post("/v1/events", json={
        "event_id": "evt-wrong-type", "event_type": "project.completed", "data": {"approved": 1}
    })
    assert mismatch.json()["runs_created"] == 0
    matching = client.post("/v1/events", json={
        "event_id": "evt-correct-type", "event_type": "project.completed", "data": {"approved": True}
    })
    assert matching.json()["runs_created"] == 1


def test_event_trigger_update_and_delete_preserve_cancelled_run_history(client):
    trigger = make_event_trigger(client, match_fields={}).json()
    updated = client.put(f"/v1/event-triggers/{trigger['id']}", json={
        "name": "Updated trigger", "agent_id": "research-agent",
        "prompt": "Updated instructions.", "event_type": "project.archived",
        "match_fields": {}, "enabled": False,
    })
    assert updated.status_code == 200
    assert updated.json()["enabled"] is False
    assert client.post("/v1/events", json={
        "event_id": "evt-disabled", "event_type": "project.archived", "data": {}
    }).json()["runs_created"] == 0
    enabled = client.put(f"/v1/event-triggers/{trigger['id']}", json={
        "name": "Updated trigger", "agent_id": "research-agent",
        "prompt": "Updated instructions.", "event_type": "project.archived",
        "match_fields": {}, "enabled": True,
    })
    assert enabled.status_code == 200
    client.post("/v1/events", json={
        "event_id": "evt-delete", "event_type": "project.archived", "data": {}
    })
    assert client.delete(f"/v1/event-triggers/{trigger['id']}").status_code == 204
    history = client.get("/v1/runs").json()
    assert history[0]["status"] == "CANCELLED"
    assert history[0]["event_trigger_id"] is None


def test_event_payload_rejects_nested_or_oversized_values(client):
    nested = client.post("/v1/events", json={
        "event_id": "evt-nested", "event_type": "project.completed", "data": {"metadata": {"x": 1}}
    })
    oversized = client.post("/v1/events", json={
        "event_id": "evt-large", "event_type": "project.completed", "data": {"description": "x" * 3000}
    })
    assert nested.status_code == 422
    assert oversized.status_code == 422


def test_event_trigger_prompts_and_match_fields_are_encrypted(client):
    created = make_event_trigger(client)
    assert created.status_code == 201
    with sqlite3.connect(client.app.state.settings.database_path) as db:
        stored_prompt, stored_match = db.execute(
            "SELECT prompt_ciphertext,match_fields_ciphertext FROM event_triggers"
        ).fetchone()
    assert "Summarize the completed project." not in stored_prompt
    assert "visibility" not in stored_match



def test_initialize_adds_event_trigger_reference_without_losing_existing_runs(tmp_path):
    path = tmp_path / "legacy.db"
    with sqlite3.connect(path) as db:
        db.executescript("""
            CREATE TABLE devices (
                id TEXT PRIMARY KEY, token_hash TEXT NOT NULL UNIQUE,
                created_at INTEGER NOT NULL, revoked_at INTEGER
            );
            CREATE TABLE automations (
                id TEXT PRIMARY KEY, name TEXT NOT NULL, agent_id TEXT NOT NULL,
                prompt_ciphertext TEXT NOT NULL, interval_minutes INTEGER NOT NULL,
                enabled INTEGER NOT NULL, next_run_at INTEGER NOT NULL,
                created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
            );
            CREATE TABLE runs (
                id TEXT PRIMARY KEY, dedupe_key TEXT UNIQUE,
                automation_id TEXT REFERENCES automations(id) ON DELETE SET NULL,
                agent_id TEXT NOT NULL, prompt_ciphertext TEXT NOT NULL, trigger_type TEXT NOT NULL,
                scheduled_for INTEGER, status TEXT NOT NULL, attempt INTEGER NOT NULL DEFAULT 0,
                max_attempts INTEGER NOT NULL DEFAULT 3, available_at INTEGER NOT NULL,
                lease_token_hash TEXT, lease_expires_at INTEGER, approval_summary_ciphertext TEXT,
                approval_digest TEXT, approved_digest TEXT, result_ciphertext TEXT, error_ciphertext TEXT,
                created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, finished_at INTEGER
            );
            INSERT INTO runs(id,agent_id,prompt_ciphertext,trigger_type,status,available_at,created_at,updated_at)
            VALUES('legacy-run','agent','ciphertext','manual','SUCCEEDED',1,1,1);
        """)
    initialize(str(path))
    with sqlite3.connect(path) as db:
        columns = {row[1] for row in db.execute("PRAGMA table_info(runs)")}
        preserved = db.execute("SELECT id,status FROM runs WHERE id='legacy-run'").fetchone()
        trigger_table = db.execute(
            "SELECT name FROM sqlite_master WHERE type='table' AND name='event_triggers'"
        ).fetchone()
    assert "event_trigger_id" in columns
    assert preserved == ("legacy-run", "SUCCEEDED")
    assert trigger_table == ("event_triggers",)
    with sqlite3.connect(path) as db:
        source_table = db.execute(
            "SELECT name FROM sqlite_master WHERE type='table' AND name='event_sources'"
        ).fetchone()
    assert source_table == ("event_sources",)
    with sqlite3.connect(path) as db:
        source_columns = {row[1] for row in db.execute("PRAGMA table_info(event_sources)")}
    assert "event_types_json" in source_columns


def test_event_source_credentials_are_scoped_hashed_and_revocable(client):
    created = client.post("/v1/event-sources", json={"name": "Issue tracker", "event_types": ["project.completed"]})
    assert created.status_code == 201
    source = created.json()
    token = source["access_token"]
    assert source["name"] == "Issue tracker"
    assert token
    assert source["event_types"] == ["project.completed"]
    listed = client.get("/v1/event-sources")
    assert listed.status_code == 200
    assert listed.json() == [{
        "id": source["id"], "name": "Issue tracker",
        "created_at": source["created_at"], "revoked_at": None,
        "event_types": ["project.completed"],
    }]
    with sqlite3.connect(client.app.state.settings.database_path) as db:
        token_hash = db.execute(
            "SELECT token_hash FROM event_sources WHERE id=?", (source["id"],)
        ).fetchone()[0]
    assert token_hash == hashlib.sha256(token.encode("utf-8")).hexdigest()
    assert token not in token_hash
    assert client.post("/v1/events", headers={"X-Event-Source-Token": token}, json={
        "event_id": "issue-1", "event_type": "project.completed", "data": {}
    }).status_code == 202
    assert client.post("/v1/events", headers={"X-Event-Source-Token": token}, json={
        "event_id": "wrong-type", "event_type": "project.archived", "data": {}
    }).status_code == 403
    assert client.get("/v1/runs", headers={"Authorization": "", "X-Event-Source-Token": token}).status_code == 401
    assert client.get("/v1/event-triggers", headers={"Authorization": "", "X-Event-Source-Token": token}).status_code == 401
    assert client.delete(f"/v1/event-sources/{source['id']}").status_code == 204
    rejected = client.post("/v1/events", headers={"X-Event-Source-Token": token}, json={
        "event_id": "issue-2", "event_type": "project.completed", "data": {}
    })
    assert rejected.status_code == 401
    assert client.get("/v1/event-sources").json()[0]["revoked_at"] is not None


def test_event_source_event_ids_are_scoped_to_each_source(client):
    first = client.post("/v1/event-sources", json={"name": "Source A", "event_types": ["project.completed"]}).json()
    second = client.post("/v1/event-sources", json={"name": "Source B", "event_types": ["project.completed"]}).json()
    make_event_trigger(client, match_fields={})
    event = {"event_id": "same-id", "event_type": "project.completed", "data": {}}
    one = client.post("/v1/events", headers={"X-Event-Source-Token": first["access_token"]}, json=event)
    duplicate = client.post("/v1/events", headers={"X-Event-Source-Token": first["access_token"]}, json=event)
    two = client.post("/v1/events", headers={"X-Event-Source-Token": second["access_token"]}, json=event)
    assert one.json()["runs_created"] == 1
    assert duplicate.json()["duplicate"] is True
    assert two.json()["runs_created"] == 1
    assert len(client.get("/v1/runs").json()) == 2


def test_event_source_cannot_revoke_another_devices_source(client):
    source = client.post("/v1/event-sources", json={"name": "Owned source", "event_types": ["project.completed"]}).json()
    other = client.post(
        "/v1/devices/enroll", headers={"X-Pairing-Token": "test-pairing-secret"}
    ).json()
    response = client.delete(
        f"/v1/event-sources/{source['id']}",
        headers={"Authorization": f"Bearer {other['access_token']}"},
    )
    assert response.status_code == 404
    accepted = client.post("/v1/events", headers={"X-Event-Source-Token": source["access_token"]}, json={
        "event_id": "still-valid", "event_type": "project.completed", "data": {}
    })
    assert accepted.status_code == 202



def test_device_cannot_create_more_than_twenty_five_active_event_sources(client):
    for index in range(25):
        response = client.post("/v1/event-sources", json={"name": f"Source {index}", "event_types": ["project.completed"]})
        assert response.status_code == 201
    rejected = client.post("/v1/event-sources", json={"name": "Source 26", "event_types": ["project.completed"]})
    assert rejected.status_code == 409
    source = client.get("/v1/event-sources").json()[0]
    assert client.delete(f"/v1/event-sources/{source['id']}").status_code == 204
    assert client.post("/v1/event-sources", json={"name": "Replacement", "event_types": ["project.completed"]}).status_code == 201



def test_event_source_requires_unique_valid_event_type_allowlist(client):
    empty = client.post("/v1/event-sources", json={"name": "Empty", "event_types": []})
    duplicate = client.post("/v1/event-sources", json={
        "name": "Duplicate", "event_types": ["project.completed", "project.completed"]
    })
    invalid = client.post("/v1/event-sources", json={
        "name": "Invalid", "event_types": ["Project.Completed"]
    })
    oversized = client.post("/v1/event-sources", json={
        "name": "Too many", "event_types": [f"event.type{index}" for index in range(21)]
    })
    assert [empty.status_code, duplicate.status_code, invalid.status_code, oversized.status_code] == [422, 422, 422, 422]



# Visual provider dispatch is authenticated, consent-bound, bounded, and ephemeral.

def visual_payload(**changes):
    import base64
    body = {
        "consent_id": "consent-visual-test-001",
        "consent_confirmed": True,
        "consent_disclosure_version": "visual-provider-disclosure-v1",
        "consent_confirmed_at": __import__("time").time_ns() // 1_000_000_000,
        "source_document_id": "vault-doc-001",
        "source_revision": "revision-0123456789",
        "page": 1,
        "task": "Describe the page and transcribe legible text.",
        "provider_id": "openrouter",
        "model_id": "google/gemini-4-hydrogen",
        "mime_type": "image/jpeg",
        "width": 1200,
        "height": 1600,
        "image_base64": base64.b64encode(b"fake-image-bytes").decode("ascii"),
    }
    body.update(changes)
    return body


def test_visual_analysis_requires_paired_device_authentication(client):
    response = client.post("/v1/visual-analysis", headers={"Authorization": ""}, json=visual_payload())
    assert response.status_code == 401


def test_visual_analysis_rejects_missing_explicit_consent(client):
    response = client.post("/v1/visual-analysis", json=visual_payload(consent_confirmed=False))
    assert response.status_code == 422


def test_visual_analysis_rejects_expired_consent_before_provider_dispatch(client):
    response = client.post("/v1/visual-analysis", json=visual_payload(consent_confirmed_at=1))
    assert response.status_code == 403


def test_visual_analysis_rejects_model_outside_server_allowlist(client):
    response = client.post("/v1/visual-analysis", json=visual_payload(model_id="unknown/vendor-model"))
    assert response.status_code == 422


@pytest.mark.parametrize("profile", [
    "mathematical_equations",
    "handwritten_mathematics",
    "charts",
    "diagrams",
    "charts_and_diagrams",
    "engineering_drawing",
    "handwritten_notes",
    "visually_rich_screenshot",
])
def test_visual_analysis_rejects_specialist_profile_without_exact_model_evidence(client, profile):
    response = client.post("/v1/visual-analysis", json=visual_payload(profile=profile))
    assert response.status_code == 422
    assert "No current independently evaluated capability evidence" in response.text


def test_visual_analysis_accepts_general_document_profile_by_default(client):
    from irminsul_backend.visual import VisualAnalysisInput
    payload = visual_payload()
    parsed = VisualAnalysisInput.model_validate(payload)
    assert parsed.profile == "general_document"


@pytest.mark.parametrize("model_id", ["google/gemini-4-hydrogen", "anthropic/claude-opus-4.8"])
def test_visual_analysis_dispatches_selected_openrouter_model_and_returns_provenance(client, model_id):
    import httpx
    seen = {}
    def provider(request):
        seen["url"] = str(request.url)
        seen["authorization"] = request.headers.get("authorization")
        seen["body"] = request.read().decode("utf-8")
        requested_model = json.loads(seen["body"])["model"]
        return httpx.Response(200, json={
            "model": requested_model,
            "choices": [{"message": {"content": "A chart with two labeled axes."}}],
        })
    client.app.state.visual_provider_client = httpx.AsyncClient(transport=httpx.MockTransport(provider))
    credential = client.put("/v1/provider-credentials/openrouter", json={
        "provider_id": "openrouter", "api_key": "test-provider-key-never-persist"
    })
    assert credential.status_code == 204
    try:
        response = client.post("/v1/visual-analysis", json=visual_payload(model_id=model_id))
    finally:
        import asyncio
        asyncio.run(client.app.state.visual_provider_client.aclose())
    assert response.status_code == 200
    result = response.json()
    assert result["text"] == "A chart with two labeled axes."
    assert result["page"] == 1
    assert result["source_revision"] == "revision-0123456789"
    assert result["provider_id"] == "openrouter"
    assert result["model_id"] == model_id
    assert seen["url"] == "https://openrouter.ai/api/v1/chat/completions"
    assert json.loads(seen["body"])["model"] == model_id
    assert seen["authorization"] == "Bearer test-provider-key-never-persist"
    assert "test-provider-key-never-persist" not in seen["body"]
    assert "api_key" not in seen["body"]


def test_visual_analysis_rejects_oversized_pixel_count(client):
    client.put("/v1/provider-credentials/openrouter", json={
        "provider_id": "openrouter", "api_key": "test-provider-key-never-persist"
    })
    response = client.post("/v1/visual-analysis", json=visual_payload(width=12_000, height=12_000))
    assert response.status_code == 413


def test_visual_analysis_never_persists_provider_key_or_image(client):
    import httpx
    client.app.state.visual_provider_client = httpx.AsyncClient(transport=httpx.MockTransport(
        lambda request: httpx.Response(502, json={"error": "test"})
    ))
    client.put("/v1/provider-credentials/openrouter", json={
        "provider_id": "openrouter", "api_key": "test-provider-key-never-persist"
    })
    try:
        response = client.post("/v1/visual-analysis", json=visual_payload())
    finally:
        import asyncio
        asyncio.run(client.app.state.visual_provider_client.aclose())
    assert response.status_code == 502  # provider failure is sanitized
    with sqlite3.connect(client.app.state.settings.database_path) as db:
        stored = " ".join(str(value) for row in db.execute(
            "SELECT name,sql FROM sqlite_master WHERE type='table'"
        ) for value in row)
    assert "test-provider-key-never-persist" not in stored


def test_provider_credentials_are_encrypted_and_device_scoped(client):
    secret = "test-provider-key-never-persist"
    stored = client.put("/v1/provider-credentials/openrouter", json={
        "provider_id": "openrouter", "api_key": secret
    })
    assert stored.status_code == 204
    status = client.get("/v1/provider-credentials/openrouter")
    assert status.status_code == 200 and status.json()["configured"] is True
    with sqlite3.connect(client.app.state.settings.database_path) as db:
        row = db.execute(
            "SELECT credential_ciphertext FROM provider_credentials WHERE provider_id='openrouter'"
        ).fetchone()
    assert row and secret not in row[0]
    assert client.delete("/v1/provider-credentials/openrouter").status_code == 204
    assert client.get("/v1/provider-credentials/openrouter").json()["configured"] is False


def test_visual_analysis_requires_device_scoped_provider_credential(client):
    response = client.post("/v1/visual-analysis", json=visual_payload())
    assert response.status_code == 409


def test_device_revocation_removes_provider_credentials_and_cancels_visual_jobs(client):
    import uuid
    assert client.put("/v1/provider-credentials/openrouter", json={
        "provider_id": "openrouter", "api_key": "test-provider-key-never-persist"
    }).status_code == 204
    with sqlite3.connect(client.app.state.settings.database_path) as db:
        device_id = db.execute("SELECT id FROM devices LIMIT 1").fetchone()[0]
        for status in ("PENDING", "RUNNING"):
            db.execute(
                """INSERT INTO visual_analysis_jobs(
                    id,device_id,status,request_ciphertext,created_at,updated_at
                ) VALUES(?,?,?,'encrypted-placeholder',1,1)""",
                (str(uuid.uuid4()), device_id, status),
            )
        db.commit()
    assert client.delete("/v1/devices/me").status_code == 204
    with sqlite3.connect(client.app.state.settings.database_path) as db:
        assert db.execute("SELECT COUNT(*) FROM provider_credentials").fetchone()[0] == 0
        states = sorted(row[0] for row in db.execute("SELECT status FROM visual_analysis_jobs"))
    assert states == ["CANCELLED", "CANCEL_REQUESTED"]


def test_provider_credential_cannot_be_read_by_another_device(client):
    assert client.put("/v1/provider-credentials/openrouter", json={
        "provider_id": "openrouter", "api_key": "test-provider-key-never-persist"
    }).status_code == 204
    other = client.post("/v1/devices/enroll", headers={
        "X-Pairing-Token": "test-pairing-secret"
    }).json()
    status = client.get("/v1/provider-credentials/openrouter", headers={
        "Authorization": f"Bearer {other['access_token']}"
    })
    assert status.status_code == 200
    assert status.json()["configured"] is False



def test_provider_credential_fingerprint_is_keyed_and_stable(client):
    secret = "test-provider-key-never-persist"
    assert client.put("/v1/provider-credentials/openrouter", json={
        "provider_id": "openrouter", "api_key": secret
    }).status_code == 204
    first = client.get("/v1/provider-credentials/openrouter").json()["fingerprint"]

    expected = hmac.new(
        secret.encode("utf-8"),
        b"irminsul/provider-credential-fingerprint/v1",
        hashlib.sha256,
    ).hexdigest()
    assert first == expected
    assert first != hashlib.sha256(secret.encode("utf-8")).hexdigest()
    assert client.get("/v1/provider-credentials/openrouter").json()["fingerprint"] == first

def test_visual_analysis_dispatches_multiple_pages_with_page_provenance(client):
    import base64
    import httpx
    seen = {}
    def provider(request):
        body = json.loads(request.read().decode("utf-8"))
        seen["body"] = body
        return httpx.Response(200, json={
            "model": body["model"],
            "choices": [{"message": {"content": json.dumps({
                "pages": [{"page": 2, "text": "Page two."}, {"page": 4, "text": "Page four."}]
            })}}],
        })
    client.app.state.visual_provider_client = httpx.AsyncClient(transport=httpx.MockTransport(provider))
    assert client.put("/v1/provider-credentials/openrouter", json={
        "provider_id": "openrouter", "api_key": "test-provider-key-never-persist"
    }).status_code == 204
    first = visual_payload()
    pages = [
        {"page": 2, "mime_type": "image/jpeg", "width": 1200, "height": 1600,
         "image_base64": first["image_base64"]},
        {"page": 4, "mime_type": "image/jpeg", "width": 1200, "height": 1600,
         "image_base64": base64.b64encode(b"second-page-image").decode("ascii")},
    ]
    try:
        response = client.post("/v1/visual-analysis", json=visual_payload(page=2, pages=pages))
    finally:
        import asyncio
        asyncio.run(client.app.state.visual_provider_client.aclose())
    assert response.status_code == 200
    result = response.json()
    assert result["state"] == "complete"
    assert result["pages"] == [{"page": 2, "text": "Page two."}, {"page": 4, "text": "Page four."}]
    assert sum(part["type"] == "image_url" for part in seen["body"]["messages"][0]["content"]) == 2


def test_visual_analysis_rejects_page_output_outside_authorized_selection(client):
    import httpx
    client.app.state.visual_provider_client = httpx.AsyncClient(transport=httpx.MockTransport(
        lambda request: httpx.Response(200, json={"model": "google/gemini-4-hydrogen",
            "choices": [{"message": {"content": '{"pages":[{"page":99,"text":"out of scope"}]}'}}]})
    ))
    client.put("/v1/provider-credentials/openrouter", json={
        "provider_id": "openrouter", "api_key": "test-provider-key-never-persist"
    })
    first = visual_payload()
    pages = [
        {"page": 1, "mime_type": "image/jpeg", "width": 1200, "height": 1600, "image_base64": first["image_base64"]},
        {"page": 2, "mime_type": "image/jpeg", "width": 1200, "height": 1600, "image_base64": first["image_base64"]},
    ]
    try:
        response = client.post("/v1/visual-analysis", json=visual_payload(pages=pages))
    finally:
        import asyncio
        asyncio.run(client.app.state.visual_provider_client.aclose())
    assert response.status_code == 502


def test_visual_analysis_rejects_duplicate_page_selection(client):
    first = visual_payload()
    page = {"page": 1, "mime_type": "image/jpeg", "width": 1200, "height": 1600,
            "image_base64": first["image_base64"]}
    response = client.post("/v1/visual-analysis", json=visual_payload(pages=[page, page]))
    assert response.status_code == 422


def test_visual_analysis_rejects_unsorted_page_selection(client):
    first = visual_payload()
    pages = [
        {"page": 3, "mime_type": "image/jpeg", "width": 1200, "height": 1600, "image_base64": first["image_base64"]},
        {"page": 2, "mime_type": "image/jpeg", "width": 1200, "height": 1600, "image_base64": first["image_base64"]},
    ]
    response = client.post("/v1/visual-analysis", json=visual_payload(page=3, pages=pages))
    assert response.status_code == 422


def test_visual_analysis_job_is_encrypted_durable_and_pollable(client):
    import time
    import httpx

    def provider(request):
        body = json.loads(request.read().decode("utf-8"))
        return httpx.Response(200, json={
            "model": body["model"],
            "choices": [{"message": {"content": "Queued page analysis."}}],
        })

    client.app.state.visual_provider_client = httpx.AsyncClient(transport=httpx.MockTransport(provider))
    assert client.put("/v1/provider-credentials/openrouter", json={
        "provider_id": "openrouter", "api_key": "test-provider-key-never-persist"
    }).status_code == 204
    payload = visual_payload()
    try:
        accepted = client.post("/v1/visual-analysis/jobs", json=payload)
        assert accepted.status_code == 202
        job_id = accepted.json()["job_id"]
        assert accepted.json()["status"] == "PENDING"

        deadline = time.monotonic() + 5
        status = None
        while time.monotonic() < deadline:
            status = client.get(f"/v1/visual-analysis/jobs/{job_id}")
            if status.json()["status"] in {"SUCCEEDED", "FAILED", "OUTCOME_UNKNOWN"}:
                break
            time.sleep(0.025)
        assert status is not None and status.status_code == 200
        assert status.json()["status"] == "SUCCEEDED"
        assert status.json()["result"]["text"] == "Queued page analysis."
        assert status.json()["result"]["source_revision"] == payload["source_revision"]

        with sqlite3.connect(client.app.state.settings.database_path) as db:
            ciphertext = db.execute(
                "SELECT request_ciphertext FROM visual_analysis_jobs WHERE id=?", (job_id,)
            ).fetchone()[0]
        assert payload["image_base64"] not in ciphertext
        assert payload["task"] not in ciphertext
    finally:
        import asyncio
        asyncio.run(client.app.state.visual_provider_client.aclose())


def test_visual_analysis_job_is_scoped_to_owning_device(client):
    import httpx
    client.app.state.visual_provider_client = httpx.AsyncClient(transport=httpx.MockTransport(
        lambda request: httpx.Response(502, json={"error": "test"})
    ))
    payload = visual_payload()
    assert client.put("/v1/provider-credentials/openrouter", json={
        "provider_id": "openrouter", "api_key": "test-provider-key-never-persist"
    }).status_code == 204
    accepted = client.post("/v1/visual-analysis/jobs", json=payload)
    assert accepted.status_code == 202
    other = client.post("/v1/devices/enroll", headers={
        "X-Pairing-Token": "test-pairing-secret"
    }).json()
    response = client.get(
        f"/v1/visual-analysis/jobs/{accepted.json()['job_id']}",
        headers={"Authorization": f"Bearer {other['access_token']}"},
    )
    assert response.status_code == 404
    import asyncio
    asyncio.run(client.app.state.visual_provider_client.aclose())


def test_visual_analysis_job_queue_is_bounded_per_device(client):
    assert client.put("/v1/provider-credentials/openrouter", json={
        "provider_id": "openrouter", "api_key": "test-provider-key-never-persist"
    }).status_code == 204
    with sqlite3.connect(client.app.state.settings.database_path) as db:
        device_id = db.execute("SELECT id FROM devices LIMIT 1").fetchone()[0]
        for index in range(3):
            db.execute(
                """INSERT INTO visual_analysis_jobs(
                    id,device_id,status,request_ciphertext,created_at,updated_at
                ) VALUES(?,?,'PENDING','encrypted-placeholder',1,1)""",
                (f"queued-{index}", device_id),
            )
        db.commit()
    response = client.post("/v1/visual-analysis/jobs", json=visual_payload())
    assert response.status_code == 429


def test_visual_job_cleanup_deletes_only_expired_terminal_rows(client):
    import uuid
    with sqlite3.connect(client.app.state.settings.database_path) as db:
        device_id = db.execute("SELECT id FROM devices LIMIT 1").fetchone()[0]
        for status, finished in (("SUCCEEDED", 100), ("FAILED", 100), ("CANCELLED", 100),
                                 ("OUTCOME_UNKNOWN", 100), ("RUNNING", 100), ("SUCCEEDED", 9_500)):
            db.execute(
                """INSERT INTO visual_analysis_jobs(
                    id,device_id,status,request_ciphertext,created_at,updated_at,finished_at
                ) VALUES(?,?,?,'encrypted-placeholder',1,1,?)""",
                (str(uuid.uuid4()), device_id, status, finished),
            )
        db.commit()
    removed = cleanup_visual_analysis_jobs(
        client.app.state.settings.database_path, now=10_000, retention_seconds=3_600
    )
    assert removed == 4
    with sqlite3.connect(client.app.state.settings.database_path) as db:
        states = sorted(row[0] for row in db.execute("SELECT status FROM visual_analysis_jobs"))
    assert states == ["RUNNING", "SUCCEEDED"]


def test_visual_job_global_queue_limit_applies_across_devices(client):
    assert client.put("/v1/provider-credentials/openrouter", json={
        "provider_id": "openrouter", "api_key": "test-provider-key-never-persist"
    }).status_code == 204
    client.post("/v1/devices/enroll", headers={
        "X-Pairing-Token": "test-pairing-secret"
    })
    with sqlite3.connect(client.app.state.settings.database_path) as db:
        devices = [row[0] for row in db.execute("SELECT id FROM devices ORDER BY created_at,id")]
        for index, device_id in enumerate(devices):
            for offset in range(2):
                db.execute(
                    """INSERT INTO visual_analysis_jobs(
                        id,device_id,status,request_ciphertext,created_at,updated_at
                    ) VALUES(?,?,'PENDING','encrypted-placeholder',1,1)""",
                    (f"global-{index}-{offset}", device_id),
                )
        db.commit()
    client.app.state.settings.visual_job_global_active_limit = 4
    response = client.post("/v1/visual-analysis/jobs", json=visual_payload())
    assert response.status_code == 429
    assert "queue is at capacity" in response.json()["detail"]


def test_visual_analysis_job_cancellation_and_restart_recovery_are_conservative(client):
    import uuid
    job_id = str(uuid.uuid4())
    with sqlite3.connect(client.app.state.settings.database_path) as db:
        device_id = db.execute("SELECT id FROM devices LIMIT 1").fetchone()[0]
        db.execute(
            """INSERT INTO visual_analysis_jobs(
                id,device_id,status,request_ciphertext,created_at,updated_at
            ) VALUES(?,?,'PENDING','encrypted-placeholder',1,1)""",
            (job_id, device_id),
        )
        db.commit()
    cancelled = client.delete(f"/v1/visual-analysis/jobs/{job_id}")
    assert cancelled.status_code == 202
    assert cancelled.json()["status"] == "CANCELLED"

    interrupted_id = str(uuid.uuid4())
    with sqlite3.connect(client.app.state.settings.database_path) as db:
        db.execute(
            """INSERT INTO visual_analysis_jobs(
                id,device_id,status,request_ciphertext,created_at,updated_at
            ) VALUES(?,?,'RUNNING','encrypted-placeholder',1,1)""",
            (interrupted_id, device_id),
        )
        db.commit()
    initialize(client.app.state.settings.database_path)
    with sqlite3.connect(client.app.state.settings.database_path) as db:
        status = db.execute(
            "SELECT status,error_code FROM visual_analysis_jobs WHERE id=?", (interrupted_id,)
        ).fetchone()
    assert status == ("OUTCOME_UNKNOWN", "worker_interrupted")
    assert client.get(f"/v1/visual-analysis/jobs/{interrupted_id}").json()["status"] == "OUTCOME_UNKNOWN"
