#!/usr/bin/env python3
"""Register a specialist model only from a reviewed, image-bound math corpus and predictions.

Run from the backend directory. The default is a non-mutating dry run; IRMINSUL_ENCRYPTION_KEY is required only when using --register:
  python scripts/register_visual_model_qualification.py \
      --model google/gemini-4-hydrogen --profile mathematical_equations \
      --dataset-id printed-math-reviewed --dataset-version 1.0.0 \
      --annotations corpus.json --images-root images/ --predictions predictions.json

Add --register --database data/irminsul.db to persist a passing result. A complete failed
registered run revokes the previous approval for that exact model/profile.

The script never calls a model or downloads images. Predictions must be generated and reviewed
separately; this command re-builds the canonical annotation cases and runs the backend evaluator.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any

from irminsul_backend.app import PayloadCipher, register_visual_model_qualification
from irminsul_backend.visual_evaluation import (
    MathAnnotation,
    MathAnnotationRecord,
    build_math_evaluation_cases,
    math_corpus_fingerprint,
    evaluate_corpus,
)


def _read_json(path: Path) -> Any:
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise SystemExit(f"Could not read valid JSON from {path}: {error}") from error


def _load_records(path: Path, images_root: Path) -> tuple[MathAnnotationRecord, ...]:
    payload = _read_json(path)
    if not isinstance(payload, list) or not payload:
        raise SystemExit("Annotation corpus must be a non-empty JSON array.")
    try:
        root = images_root.resolve(strict=True)
    except OSError as error:
        raise SystemExit(f"Could not resolve --images-root: {error}") from error
    if not root.is_dir():
        raise SystemExit("--images-root must point to a directory.")
    records = []
    try:
        for item in payload:
            if not isinstance(item, dict):
                raise ValueError("Each corpus item must be an object.")
            image_path_value = item["image_path"]
            if not isinstance(image_path_value, str) or not image_path_value.strip():
                raise ValueError("Each sample requires a relative image_path.")
            relative_image = Path(image_path_value)
            if relative_image.is_absolute():
                raise ValueError("Image paths must be relative to --images-root.")
            image_file = (root / relative_image).resolve(strict=True)
            if not image_file.is_relative_to(root) or not image_file.is_file():
                raise ValueError("Image path escapes --images-root or is not a regular file.")
            image_size = image_file.stat().st_size
            if image_size <= 0 or image_size > 20 * 1024 * 1024:
                raise ValueError("Each corpus image must be between 1 byte and 20 MiB.")
            with image_file.open("rb") as image_stream:
                header = image_stream.read(12)
            is_jpeg = header.startswith(b"\\xff\\xd8\\xff")
            is_png = header.startswith(b"\\x89PNG\\r\\n\\x1a\\n")
            is_webp = header[:4] == b"RIFF" and header[8:12] == b"WEBP"
            if not (is_jpeg or is_png or is_webp):
                raise ValueError("Corpus source must be a JPEG, PNG, or WebP image.")
            digest = hashlib.sha256()
            with image_file.open("rb") as image_stream:
                for chunk in iter(lambda: image_stream.read(1024 * 1024), b""):
                    digest.update(chunk)
            if digest.hexdigest() != item["image_sha256"]:
                raise ValueError("Source image SHA-256 does not match its annotation record.")
            annotations = item["annotations"]
            if not isinstance(annotations, list):
                raise ValueError("Each sample requires an annotations array.")
            records.append(MathAnnotationRecord(
                case_id=item["case_id"],
                profile=item["profile"],
                image_sha256=item["image_sha256"],
                annotations=tuple(MathAnnotation(
                    annotator_id=annotation["annotator_id"],
                    transcription=annotation["transcription"],
                ) for annotation in annotations),
                adjudicator_id=item.get("adjudicator_id", ""),
                adjudicated_transcription=item.get("adjudicated_transcription", ""),
                content_tags=tuple(item["content_tags"]),
            ))
    except (KeyError, TypeError, ValueError, OSError) as error:
        raise SystemExit(f"Annotation corpus schema is invalid: {error}") from error
    return tuple(records)


def _load_predictions(path: Path) -> dict[str, str]:
    payload = _read_json(path)
    if not isinstance(payload, dict) or not payload or any(
        not isinstance(key, str) or not isinstance(value, str)
        for key, value in payload.items()
    ):
        raise SystemExit("Predictions must be a non-empty JSON object of case ID to model text.")
    return payload


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--database", type=Path)
    parser.add_argument("--model", required=True)
    parser.add_argument("--profile", required=True, choices=(
        "mathematical_equations", "handwritten_mathematics",
    ))
    parser.add_argument("--dataset-id", required=True)
    parser.add_argument("--dataset-version", required=True)
    parser.add_argument("--annotations", required=True, type=Path)
    parser.add_argument("--images-root", required=True, type=Path)
    parser.add_argument("--predictions", required=True, type=Path)
    parser.add_argument("--expires-days", type=int, default=90)
    parser.add_argument("--register", action="store_true", help="Persist a passing result; otherwise perform a non-mutating evaluation only.")
    args = parser.parse_args()

    if args.expires_days < 1 or args.expires_days > 365:
        raise SystemExit("--expires-days must be between 1 and 365.")
    records = _load_records(args.annotations, args.images_root)
    predictions = _load_predictions(args.predictions)
    cases = build_math_evaluation_cases(records, predictions)
    dataset_sha256 = math_corpus_fingerprint(records)
    now = datetime.now(timezone.utc)
    evidence = evaluate_corpus(
        provider_id="openrouter",
        model_id=args.model,
        profile=args.profile,
        dataset_id=args.dataset_id,
        dataset_version=args.dataset_version,
        dataset_sha256=dataset_sha256,
        cases=cases,
        evaluated_at=now,
        expires_at=now + timedelta(days=args.expires_days),
    )
    registered = False
    if args.register:
        if args.database is None:
            raise SystemExit("--database is required when --register is set.")
        encryption_key = os.getenv("IRMINSUL_ENCRYPTION_KEY", "")
        if not encryption_key:
            raise SystemExit("IRMINSUL_ENCRYPTION_KEY must be configured; no plaintext evidence store is supported.")
        database_path = str(args.database)
        cipher = PayloadCipher(encryption_key)
        try:
            evidence = register_visual_model_qualification(
                database_path,
                cipher,
                provider_id="openrouter",
                model_id=args.model,
                profile=args.profile,
                dataset_id=args.dataset_id,
                dataset_version=args.dataset_version,
                records=records,
                predictions=predictions,
                evaluated_at=now,
                expires_at=now + timedelta(days=args.expires_days),
            )
            registered = True
        except ValueError as error:
            print(json.dumps({
                "qualified": False,
                "registered": False,
                "provider_id": evidence.provider_id,
                "model_id": evidence.model_id,
                "profile": evidence.profile,
                "dataset_sha256": evidence.dataset_sha256,
                "sample_count": evidence.sample_count,
                "score": evidence.score,
                "evidence_sha256": evidence.evidence_sha256,
                "category_coverage_met": evidence.category_coverage_met,
                "category_counts": dict(evidence.category_counts),
                "error": str(error),
            }, sort_keys=True))
            return 2
    print(json.dumps({
        "qualified": evidence.qualified,
        "registered": registered,
        "provider_id": evidence.provider_id,
        "model_id": evidence.model_id,
        "profile": evidence.profile,
        "dataset_id": evidence.dataset_id,
        "dataset_version": evidence.dataset_version,
        "dataset_sha256": evidence.dataset_sha256,
        "evaluator_version": evidence.evaluator_version,
        "sample_count": evidence.sample_count,
        "score": evidence.score,
        "required_score": evidence.required_score,
        "required_samples": evidence.required_samples,
        "evaluation_config_sha256": evidence.evaluation_config_sha256,
        "evidence_sha256": evidence.evidence_sha256,
        "category_coverage_met": evidence.category_coverage_met,
        "category_counts": dict(evidence.category_counts),
        "expires_at": evidence.expires_at,
    }, sort_keys=True))
    return 0 if evidence.qualified else 2


if __name__ == "__main__":
    raise SystemExit(main())
