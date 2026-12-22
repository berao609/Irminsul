#!/usr/bin/env python3
"""Revoke encrypted visual specialist qualification for an exact model/profile or corpus release."""

from __future__ import annotations

import argparse
import json
from pathlib import Path

from irminsul_backend.app import ensure_visual_qualification_schema, revoke_visual_model_qualification


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--database", required=True, type=Path)
    parser.add_argument("--provider", default="openrouter", choices=("openrouter",))
    parser.add_argument("--model", required=True)
    parser.add_argument("--profile", required=True, choices=(
        "mathematical_equations", "handwritten_mathematics",
    ))
    parser.add_argument("--dataset-id")
    parser.add_argument("--dataset-version")
    args = parser.parse_args()

    if not args.model.strip():
        raise SystemExit("--model must not be blank.")
    if (args.dataset_id is None) != (args.dataset_version is None):
        raise SystemExit("--dataset-id and --dataset-version must be supplied together.")
    if args.dataset_id is not None and (not args.dataset_id.strip() or not args.dataset_version.strip()):
        raise SystemExit("Dataset ID and version must not be blank.")
    database_path = str(args.database)
    ensure_visual_qualification_schema(database_path)
    deleted = revoke_visual_model_qualification(
        database_path,
        provider_id=args.provider,
        model_id=args.model,
        profile=args.profile,
        dataset_id=args.dataset_id,
        dataset_version=args.dataset_version,
    )
    print(json.dumps({
        "provider_id": args.provider,
        "model_id": args.model,
        "profile": args.profile,
        "dataset_id": args.dataset_id,
        "dataset_version": args.dataset_version,
        "revoked_records": deleted,
    }, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
