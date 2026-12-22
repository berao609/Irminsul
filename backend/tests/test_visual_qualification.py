from __future__ import annotations

import asyncio
from dataclasses import replace
import base64
import hashlib
import json
import sqlite3
import runpy
import sys
import struct
import zlib
from pathlib import Path
from datetime import datetime, timedelta, timezone

import httpx
import pytest
from fastapi import HTTPException
from fastapi.testclient import TestClient

from irminsul_backend.app import (
    Settings,
    create_app,
    database,
    ensure_visual_qualification_schema,
    register_visual_model_qualification,
    revoke_visual_model_qualification,
    require_visual_profile_qualification,
)
from irminsul_backend.visual import VisualAnalysisInput
from irminsul_backend.visual_evaluation import (
    MATH_CONTENT_CATEGORIES,
    MathAnnotation,
    MathAnnotationRecord,
)

TEST_KEY = base64.urlsafe_b64encode(b"q" * 32).decode("ascii")
MODEL_ID = "google/gemini-4-hydrogen"



def _png_fixture(index: int) -> bytes:
    def chunk(kind: bytes, data: bytes) -> bytes:
        return (
            struct.pack(">I", len(data)) + kind + data +
            struct.pack(">I", zlib.crc32(kind + data) & 0xffffffff)
        )

    pixel = bytes((index, 255 - index, index // 2, 255))
    header = struct.pack(">IIBBBBB", 1, 1, 8, 6, 0, 0, 0)
    return (
        b"\x89PNG\r\n\x1a\n" +
        chunk(b"IHDR", header) +
        chunk(b"IDAT", zlib.compress(b"\x00" + pixel)) +
        chunk(b"IEND", b"")
    )


def _qualified_math_cases():
    categories = sorted(MATH_CONTENT_CATEGORIES)
    records = []
    predictions = {}
    for index in range(100):
        case_id = f"math-{index:03d}"
        tag = categories[index // 5] if index < len(categories) * 5 else "algebra"
        transcription = r"\frac{x^2}{2}=y"
        records.append(MathAnnotationRecord(
            case_id=case_id,
            profile="mathematical_equations",
            image_sha256=hashlib.sha256(("image:" + case_id).encode()).hexdigest(),
            annotations=(
                MathAnnotation("reviewer-a", transcription),
                MathAnnotation("reviewer-b", transcription),
            ),
            content_tags=(tag,),
        ))
        predictions[case_id] = transcription
    frozen_records = tuple(records)
    return frozen_records, predictions


def _make_client(tmp_path):
    config = Settings(
        database_path=str(tmp_path / "qualification.db"),
        pairing_secret="test-pairing-secret",
        worker_token="test-worker-secret",
        encryption_key=TEST_KEY,
        scheduler_interval_seconds=3600,
    )
    client = TestClient(create_app(config))
    enrolled = client.post(
        "/v1/devices/enroll",
        headers={"X-Pairing-Token": "test-pairing-secret"},
    )
    assert enrolled.status_code == 201
    client.headers.update({"Authorization": f"Bearer {enrolled.json()['access_token']}"})
    return client


def _register(client, *, evaluated_at=None, expires_at=None, predictions_override=None):
    records, predictions = _qualified_math_cases()
    now = evaluated_at or datetime.now(timezone.utc)
    return register_visual_model_qualification(
        client.app.state.settings.database_path,
        client.app.state.cipher,
        provider_id="openrouter",
        model_id=MODEL_ID,
        profile="mathematical_equations",
        dataset_id="printed-math-reviewed",
        dataset_version="1.0.0",
        records=records,
        predictions=predictions_override if predictions_override is not None else predictions,
        evaluated_at=now,
        expires_at=expires_at or now + timedelta(days=90),
    )


def test_offline_cli_defaults_to_non_mutating_dry_run(tmp_path, monkeypatch, capsys):
    records, predictions = _qualified_math_cases()
    images_root = tmp_path / "images"
    images_root.mkdir()
    annotation_items = []
    for index, record in enumerate(records):
        image_bytes = _png_fixture(index)
        image_path = f"{record.case_id}.png"
        (images_root / image_path).write_bytes(image_bytes)
        image_bound = replace(record, image_sha256=hashlib.sha256(image_bytes).hexdigest())
        annotation_items.append({
            "case_id": image_bound.case_id,
            "profile": image_bound.profile,
            "image_sha256": image_bound.image_sha256,
            "image_path": image_path,
            "annotations": [
                {"annotator_id": annotation.annotator_id, "transcription": annotation.transcription}
                for annotation in image_bound.annotations
            ],
            "adjudicator_id": image_bound.adjudicator_id,
            "adjudicated_transcription": image_bound.adjudicated_transcription,
            "content_tags": list(image_bound.content_tags),
        })
    annotations_path = tmp_path / "annotations.json"
    predictions_path = tmp_path / "predictions.json"
    database_path = tmp_path / "must-not-be-created.db"
    annotations_path.write_text(json.dumps(annotation_items), encoding="utf-8")
    predictions_path.write_text(json.dumps(predictions), encoding="utf-8")
    monkeypatch.delenv("IRMINSUL_ENCRYPTION_KEY", raising=False)
    monkeypatch.setattr(sys, "argv", [
        "register_visual_model_qualification.py",
        "--model", MODEL_ID,
        "--profile", "mathematical_equations",
        "--dataset-id", "dry-run-corpus",
        "--dataset-version", "1.0.0",
        "--annotations", str(annotations_path),
        "--images-root", str(images_root),
        "--predictions", str(predictions_path),
    ])
    script = Path(__file__).resolve().parents[1] / "scripts" / "register_visual_model_qualification.py"
    cli = runpy.run_path(str(script), run_name="qualification_cli")

    assert cli["main"]() == 0
    output = json.loads(capsys.readouterr().out)
    assert output["qualified"] is True
    assert output["registered"] is False
    assert not database_path.exists()

    outside_image = tmp_path / "outside.png"
    outside_image.write_bytes(_png_fixture(200))
    annotation_items[0]["image_path"] = "../outside.png"
    annotations_path.write_text(json.dumps(annotation_items), encoding="utf-8")
    with pytest.raises(SystemExit, match="escapes"):
        cli["main"]()

    annotation_items[0]["image_path"] = f"{annotation_items[0]['case_id']}.png"
    annotation_items[0]["image_sha256"] = "0" * 64
    annotations_path.write_text(json.dumps(annotation_items), encoding="utf-8")
    with pytest.raises(SystemExit, match="SHA-256"):
        cli["main"]()

    annotation_items[0]["image_path"] = f"{annotation_items[0]['case_id']}.png"
    first_image = images_root / annotation_items[0]["image_path"]
    annotation_items[0]["image_sha256"] = hashlib.sha256(first_image.read_bytes()).hexdigest()
    annotations_path.write_text(json.dumps(annotation_items), encoding="utf-8")
    monkeypatch.setenv("IRMINSUL_ENCRYPTION_KEY", TEST_KEY)
    monkeypatch.setattr(sys, "argv", [
        "register_visual_model_qualification.py",
        "--model", MODEL_ID,
        "--profile", "mathematical_equations",
        "--dataset-id", "registered-corpus",
        "--dataset-version", "1.0.0",
        "--annotations", str(annotations_path),
        "--images-root", str(images_root),
        "--predictions", str(predictions_path),
        "--database", str(database_path),
        "--register",
    ])
    assert cli["main"]() == 0
    registered_output = json.loads(capsys.readouterr().out)
    assert registered_output["qualified"] is True
    assert registered_output["registered"] is True
    with sqlite3.connect(database_path) as db:
        stored = db.execute(
            "SELECT evidence_ciphertext FROM visual_model_qualifications"
        ).fetchone()
    assert stored is not None
    assert r"\frac" not in stored[0]

    revoke_script = Path(__file__).resolve().parents[1] / "scripts" / "revoke_visual_model_qualification.py"
    revoke_cli = runpy.run_path(str(revoke_script), run_name="qualification_revoke_cli")
    monkeypatch.setattr(sys, "argv", [
        "revoke_visual_model_qualification.py",
        "--database", str(database_path),
        "--model", MODEL_ID,
        "--profile", "mathematical_equations",
        "--dataset-id", "registered-corpus",
        "--dataset-version", "1.0.0",
    ])
    assert revoke_cli["main"]() == 0
    revoked_output = json.loads(capsys.readouterr().out)
    assert revoked_output["revoked_records"] == 1
    with sqlite3.connect(database_path) as db:
        assert db.execute("SELECT COUNT(*) FROM visual_model_qualifications").fetchone()[0] == 0


def test_registration_scores_full_adjudicated_corpus_and_publishes_exact_model_profile(tmp_path):
    with _make_client(tmp_path) as client:
        evidence = _register(client)
        response = client.get(
            "/v1/visual-analysis/capabilities",
            params={"provider_id": "openrouter", "model_id": MODEL_ID},
        )

        assert evidence.qualified is True
        assert evidence.sample_count == 100
        assert evidence.category_coverage_met is True
        assert response.status_code == 200
        body = response.json()
        assert body["provider_id"] == "openrouter"
        assert body["model_id"] == MODEL_ID
        assert len(body["qualified_profiles"]) == 1
        qualified = body["qualified_profiles"][0]
        assert qualified["profile"] == "mathematical_equations"
        assert qualified["model_version"] == MODEL_ID
        assert qualified["dataset_sha256"] == evidence.dataset_sha256
        assert qualified["evidence_sha256"] == evidence.evidence_sha256
        assert qualified["qualified"] is True


def test_runtime_dispatch_accepts_only_a_persisted_exact_qualified_profile(tmp_path):
    with _make_client(tmp_path) as client:
        _register(client)
        assert client.put("/v1/provider-credentials/openrouter", json={
            "provider_id": "openrouter",
            "api_key": "test-provider-key-never-persist",
        }).status_code == 204
        seen = {}

        def provider(request):
            body = json.loads(request.read().decode("utf-8"))
            seen["model"] = body["model"]
            return httpx.Response(200, json={
                "model": body["model"],
                "choices": [{"message": {"content": r"\frac{x^2}{2}=y"}}],
            })

        client.app.state.visual_provider_client = httpx.AsyncClient(
            transport=httpx.MockTransport(provider)
        )
        payload = {
            "consent_id": "consent-math-qualified-0001",
            "consent_confirmed": True,
            "consent_disclosure_version": "visual-provider-disclosure-v1",
            "consent_confirmed_at": int(datetime.now(timezone.utc).timestamp()),
            "source_document_id": "vault-doc-math-001",
            "source_revision": "revision-math-000001",
            "page": 1,
            "task": "Transcribe the printed equation as LaTeX.",
            "profile": "mathematical_equations",
            "provider_id": "openrouter",
            "model_id": MODEL_ID,
            "mime_type": "image/jpeg",
            "width": 100,
            "height": 100,
            "image_base64": base64.b64encode(b"small-image").decode("ascii"),
        }
        try:
            response = client.post("/v1/visual-analysis", json=payload)
        finally:
            asyncio.run(client.app.state.visual_provider_client.aclose())

        assert response.status_code == 200
        assert seen["model"] == MODEL_ID
        assert response.json()["model_id"] == MODEL_ID
        assert response.json()["model_version"] == MODEL_ID


def test_printed_math_qualification_does_not_authorize_handwritten_profile(tmp_path):
    with _make_client(tmp_path) as client:
        _register(client)
        response = client.get(
            "/v1/visual-analysis/capabilities",
            params={"provider_id": "openrouter", "model_id": MODEL_ID},
        )
        assert response.status_code == 200
        assert [item["profile"] for item in response.json()["qualified_profiles"]] == ["mathematical_equations"]
        assert client.post("/v1/visual-analysis", json={
            "consent_id": "consent-math-unqualified-0001",
            "consent_confirmed": True,
            "consent_disclosure_version": "visual-provider-disclosure-v1",
            "consent_confirmed_at": int(datetime.now(timezone.utc).timestamp()),
            "source_document_id": "vault-doc-math-002",
            "source_revision": "revision-math-000002",
            "page": 1,
            "task": "Transcribe the handwritten equation as LaTeX.",
            "profile": "handwritten_mathematics",
            "provider_id": "openrouter",
            "model_id": MODEL_ID,
            "mime_type": "image/jpeg",
            "width": 100,
            "height": 100,
            "image_base64": base64.b64encode(b"small-image").decode("ascii"),
        }).status_code == 422


def test_revocation_and_expiry_remove_runtime_specialist_eligibility(tmp_path):
    with _make_client(tmp_path) as client:
        _register(client)
        path = client.app.state.settings.database_path
        assert revoke_visual_model_qualification(
            path,
            provider_id="openrouter",
            model_id=MODEL_ID,
            profile="mathematical_equations",
            dataset_id="printed-math-reviewed",
            dataset_version="1.0.0",
        ) == 1
        after_revoke = client.get(
            "/v1/visual-analysis/capabilities",
            params={"provider_id": "openrouter", "model_id": MODEL_ID},
        )
        assert after_revoke.json()["qualified_profiles"] == []

        expired_at = datetime.now(timezone.utc)
        _register(
            client,
            evaluated_at=expired_at - timedelta(days=30),
            expires_at=expired_at - timedelta(seconds=1),
        )
        after_expiry = client.get(
            "/v1/visual-analysis/capabilities",
            params={"provider_id": "openrouter", "model_id": MODEL_ID},
        )
        assert after_expiry.json()["qualified_profiles"] == []


def test_tampered_encrypted_qualification_fails_closed(tmp_path):
    with _make_client(tmp_path) as client:
        _register(client)
        path = client.app.state.settings.database_path
        with sqlite3.connect(path) as db:
            db.execute(
                "UPDATE visual_model_qualifications SET evidence_ciphertext='tampered' "
                "WHERE provider_id='openrouter' AND model_id=? AND profile='mathematical_equations'",
                (MODEL_ID,),
            )
            db.commit()
        response = client.get(
            "/v1/visual-analysis/capabilities",
            params={"provider_id": "openrouter", "model_id": MODEL_ID},
        )
        assert response.status_code == 503


def test_failed_corpus_cannot_be_registered_or_leave_a_partial_record(tmp_path):
    with _make_client(tmp_path) as client:
        records, predictions = _qualified_math_cases()
        now = datetime.now(timezone.utc)
        with pytest.raises(ValueError, match="did not meet"):
            register_visual_model_qualification(
                client.app.state.settings.database_path,
                client.app.state.cipher,
                provider_id="openrouter",
                model_id=MODEL_ID,
                profile="mathematical_equations",
                dataset_id="too-small",
                dataset_version="1.0",
                records=records[:10],
                predictions={key: value for key, value in predictions.items() if key in {record.case_id for record in records[:10]}},
                evaluated_at=now,
                expires_at=now + timedelta(days=90),
            )
        with sqlite3.connect(client.app.state.settings.database_path) as db:
            count = db.execute("SELECT COUNT(*) FROM visual_model_qualifications").fetchone()[0]
        assert count == 0


def test_capability_endpoint_requires_device_authentication(tmp_path):
    with _make_client(tmp_path) as client:
        response = client.get(
            "/v1/visual-analysis/capabilities",
            params={"provider_id": "openrouter", "model_id": MODEL_ID},
            headers={"Authorization": ""},
        )
        assert response.status_code == 401


def test_durable_enqueue_rejects_unqualified_profile_before_creating_job(tmp_path):
    with _make_client(tmp_path) as client:
        payload = {
            "consent_id": "consent-math-queue-000001",
            "consent_confirmed": True,
            "consent_disclosure_version": "visual-provider-disclosure-v1",
            "consent_confirmed_at": int(datetime.now(timezone.utc).timestamp()),
            "source_document_id": "vault-doc-queue-001",
            "source_revision": "revision-queue-000001",
            "page": 1,
            "task": "Transcribe this handwritten equation.",
            "profile": "handwritten_mathematics",
            "provider_id": "openrouter",
            "model_id": MODEL_ID,
            "mime_type": "image/jpeg",
            "width": 100,
            "height": 100,
            "image_base64": base64.b64encode(b"small-image").decode("ascii"),
        }
        response = client.post("/v1/visual-analysis/jobs", json=payload)
        assert response.status_code == 422
        with sqlite3.connect(client.app.state.settings.database_path) as db:
            assert db.execute("SELECT COUNT(*) FROM visual_analysis_jobs").fetchone()[0] == 0


def test_registration_schema_bootstrap_does_not_run_visual_job_recovery(tmp_path):
    with _make_client(tmp_path) as client:
        with sqlite3.connect(client.app.state.settings.database_path) as db:
            device_id = db.execute("SELECT id FROM devices LIMIT 1").fetchone()[0]
            db.execute(
                """INSERT INTO visual_analysis_jobs(
                    id,device_id,status,request_ciphertext,created_at,updated_at
                ) VALUES('running-job',?,'RUNNING','ciphertext',1,1)""",
                (device_id,),
            )
            db.commit()

        ensure_visual_qualification_schema(client.app.state.settings.database_path)

        with sqlite3.connect(client.app.state.settings.database_path) as db:
            status = db.execute(
                "SELECT status FROM visual_analysis_jobs WHERE id='running-job'"
            ).fetchone()[0]
        assert status == "RUNNING"


def test_handwritten_math_requires_a_separate_handwritten_corpus_evaluation(tmp_path):
    with _make_client(tmp_path) as client:
        records, predictions = _qualified_math_cases()
        handwritten_records = tuple(
            replace(record, profile="handwritten_mathematics") for record in records
        )
        now = datetime.now(timezone.utc)
        evidence = register_visual_model_qualification(
            client.app.state.settings.database_path,
            client.app.state.cipher,
            provider_id="openrouter",
            model_id=MODEL_ID,
            profile="handwritten_mathematics",
            dataset_id="handwritten-math-reviewed",
            dataset_version="1.0.0",
            records=handwritten_records,
            predictions=predictions,
            evaluated_at=now,
            expires_at=now + timedelta(days=90),
        )
        response = client.get(
            "/v1/visual-analysis/capabilities",
            params={"provider_id": "openrouter", "model_id": MODEL_ID},
        )

        assert evidence.qualified is True
        assert evidence.required_score == 0.94
        assert [item["profile"] for item in response.json()["qualified_profiles"]] == [
            "handwritten_mathematics"
        ]


def test_dispatch_gate_reloads_evidence_and_denies_after_operator_revocation(tmp_path):
    with _make_client(tmp_path) as client:
        _register(client)
        payload = VisualAnalysisInput.model_validate({
            "consent_id": "consent-math-gate-000001",
            "consent_confirmed": True,
            "consent_disclosure_version": "visual-provider-disclosure-v1",
            "consent_confirmed_at": int(datetime.now(timezone.utc).timestamp()),
            "source_document_id": "vault-doc-gate-001",
            "source_revision": "revision-gate-000001",
            "page": 1,
            "task": "Transcribe the printed equation as LaTeX.",
            "profile": "mathematical_equations",
            "provider_id": "openrouter",
            "model_id": MODEL_ID,
            "mime_type": "image/jpeg",
            "width": 100,
            "height": 100,
            "image_base64": base64.b64encode(b"small-image").decode("ascii"),
        })
        path = client.app.state.settings.database_path
        with database(path) as db:
            accepted = require_visual_profile_qualification(
                db, client.app.state.cipher, payload, datetime.now(timezone.utc)
            )
        assert accepted is not None and accepted.qualified is True

        assert revoke_visual_model_qualification(
            path, provider_id="openrouter", model_id=MODEL_ID,
            profile="mathematical_equations"
        ) == 1
        with database(path) as db:
            with pytest.raises(HTTPException) as error:
                require_visual_profile_qualification(
                    db, client.app.state.cipher, payload, datetime.now(timezone.utc)
                )
        assert error.value.status_code == 422


def test_complete_failed_rerun_revokes_prior_qualification_for_exact_model_profile(tmp_path):
    with _make_client(tmp_path) as client:
        _register(client)
        before = client.get(
            "/v1/visual-analysis/capabilities",
            params={"provider_id": "openrouter", "model_id": MODEL_ID},
        )
        assert [item["profile"] for item in before.json()["qualified_profiles"]] == [
            "mathematical_equations"
        ]

        records, predictions = _qualified_math_cases()
        failed_predictions = {case_id: "z" for case_id in predictions}
        now = datetime.now(timezone.utc)
        with pytest.raises(ValueError, match="did not meet"):
            register_visual_model_qualification(
                client.app.state.settings.database_path,
                client.app.state.cipher,
                provider_id="openrouter",
                model_id=MODEL_ID,
                profile="mathematical_equations",
                dataset_id="printed-math-regression",
                dataset_version="1.0.0",
                records=records,
                predictions=failed_predictions,
                evaluated_at=now,
                expires_at=now + timedelta(days=90),
            )

        after = client.get(
            "/v1/visual-analysis/capabilities",
            params={"provider_id": "openrouter", "model_id": MODEL_ID},
        )
        assert after.json()["qualified_profiles"] == []


def test_incomplete_corpus_does_not_revoke_existing_qualification(tmp_path):
    with _make_client(tmp_path) as client:
        _register(client)
        records, predictions = _qualified_math_cases()
        subset = records[:10]
        subset_ids = {record.case_id for record in subset}
        now = datetime.now(timezone.utc)
        with pytest.raises(ValueError, match="did not meet"):
            register_visual_model_qualification(
                client.app.state.settings.database_path,
                client.app.state.cipher,
                provider_id="openrouter",
                model_id=MODEL_ID,
                profile="mathematical_equations",
                dataset_id="incomplete-rerun",
                dataset_version="1.0.0",
                records=subset,
                predictions={key: value for key, value in predictions.items() if key in subset_ids},
                evaluated_at=now,
                expires_at=now + timedelta(days=90),
            )
        after = client.get(
            "/v1/visual-analysis/capabilities",
            params={"provider_id": "openrouter", "model_id": MODEL_ID},
        )
        assert [item["profile"] for item in after.json()["qualified_profiles"]] == [
            "mathematical_equations"
        ]


def test_old_evaluator_version_is_not_returned_as_current_capability(tmp_path):
    with _make_client(tmp_path) as client:
        _register(client)
        with sqlite3.connect(client.app.state.settings.database_path) as db:
            db.execute(
                "UPDATE visual_model_qualifications SET evaluator_version='visual-evaluator-v3' "
                "WHERE provider_id='openrouter' AND model_id=?",
                (MODEL_ID,),
            )
            db.commit()
        response = client.get(
            "/v1/visual-analysis/capabilities",
            params={"provider_id": "openrouter", "model_id": MODEL_ID},
        )
        assert response.status_code == 200
        assert response.json()["qualified_profiles"] == []


def test_tampered_indexed_score_cannot_override_authenticated_evidence(tmp_path):
    with _make_client(tmp_path) as client:
        _register(client)
        with sqlite3.connect(client.app.state.settings.database_path) as db:
            db.execute(
                "UPDATE visual_model_qualifications SET score=0.1 "
                "WHERE provider_id='openrouter' AND model_id=?",
                (MODEL_ID,),
            )
            db.commit()
        response = client.get(
            "/v1/visual-analysis/capabilities",
            params={"provider_id": "openrouter", "model_id": MODEL_ID},
        )
        assert response.status_code == 503
