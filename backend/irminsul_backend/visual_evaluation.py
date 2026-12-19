"""Deterministic scoring primitives for specialist visual-model evaluations.

This module scores human-labelled predictions. It does not call providers, create labels,
or grant runtime capability. A model can be allowlisted only after an independently
reviewed corpus produces a valid, unexpired evidence record.
"""
from __future__ import annotations

import math
import re
import unicodedata
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Literal

VisualProfile = Literal[
    "mathematical_equations", "handwritten_mathematics", "charts", "diagrams",
    "charts_and_diagrams", "engineering_drawing", "handwritten_notes",
    "visually_rich_screenshot",
]

TEXT_PROFILES = {
    "mathematical_equations", "handwritten_mathematics", "handwritten_notes",
}
FACT_PROFILES = {
    "charts", "diagrams", "charts_and_diagrams", "engineering_drawing",
    "visually_rich_screenshot",
}
# These are initial release gates, not claims that any model has met them.
PROFILE_GATES: dict[str, tuple[int, float]] = {
    "mathematical_equations": (100, 0.97),
    "handwritten_mathematics": (100, 0.94),
    "handwritten_notes": (100, 0.95),
    "charts": (75, 0.92),
    "diagrams": (75, 0.92),
    "charts_and_diagrams": (100, 0.92),
    "engineering_drawing": (100, 0.97),
    "visually_rich_screenshot": (75, 0.90),
}
EVALUATOR_VERSION = "visual-evaluator-v1"


@dataclass(frozen=True)
class EvaluationCase:
    case_id: str
    profile: VisualProfile
    reference_text: str = ""
    predicted_text: str = ""
    reference_facts: tuple[str, ...] = ()
    predicted_facts: tuple[str, ...] = ()


@dataclass(frozen=True)
class EvaluationEvidence:
    provider_id: str
    model_id: str
    profile: VisualProfile
    dataset_id: str
    dataset_version: str
    dataset_sha256: str
    evaluator_version: str
    sample_count: int
    score: float
    required_score: float
    required_samples: int
    evaluated_at: str
    expires_at: str
    qualified: bool


def _normalize(value: str) -> str:
    return re.sub(r"\s+", " ", unicodedata.normalize("NFC", value)).strip()


def _character_error_rate(reference: str, prediction: str) -> float:
    """Unicode-codepoint edit distance divided by reference length."""
    left, right = _normalize(reference), _normalize(prediction)
    if not left:
        return 0.0 if not right else 1.0
    previous = list(range(len(right) + 1))
    for row, char in enumerate(left, start=1):
        current = [row]
        for column, other in enumerate(right, start=1):
            current.append(min(
                current[-1] + 1,
                previous[column] + 1,
                previous[column - 1] + (char != other),
            ))
        previous = current
    return previous[-1] / len(left)


def _fact_f1(reference: tuple[str, ...], prediction: tuple[str, ...]) -> float:
    expected = {_normalize(item).casefold() for item in reference if _normalize(item)}
    actual = {_normalize(item).casefold() for item in prediction if _normalize(item)}
    if not expected and not actual:
        return 1.0
    if not expected or not actual:
        return 0.0
    true_positive = len(expected & actual)
    precision = true_positive / len(actual)
    recall = true_positive / len(expected)
    return 2 * precision * recall / (precision + recall) if precision + recall else 0.0


def score_case(case: EvaluationCase) -> float:
    if case.profile in TEXT_PROFILES:
        return max(0.0, 1.0 - _character_error_rate(case.reference_text, case.predicted_text))
    if case.profile in FACT_PROFILES:
        return _fact_f1(case.reference_facts, case.predicted_facts)
    raise ValueError(f"Unsupported specialist profile: {case.profile}")


def evaluate_corpus(
    *,
    provider_id: str,
    model_id: str,
    profile: VisualProfile,
    dataset_id: str,
    dataset_version: str,
    dataset_sha256: str,
    cases: tuple[EvaluationCase, ...],
    evaluated_at: datetime,
    expires_at: datetime,
) -> EvaluationEvidence:
    if not provider_id.strip() or not model_id.strip() or not dataset_id.strip() or not dataset_version.strip():
        raise ValueError("Provider, model, dataset ID, and dataset version are required.")
    if not re.fullmatch(r"[a-fA-F0-9]{64}", dataset_sha256):
        raise ValueError("Dataset fingerprint must be a SHA-256 hex digest.")
    if expires_at.tzinfo is None or evaluated_at.tzinfo is None or expires_at <= evaluated_at:
        raise ValueError("Evaluation and expiry timestamps must be timezone-aware and ordered.")
    if not cases or any(case.profile != profile for case in cases):
        raise ValueError("Corpus must contain cases for exactly the requested profile.")
    if len({case.case_id for case in cases}) != len(cases):
        raise ValueError("Evaluation case IDs must be unique.")
    required_samples, required_score = PROFILE_GATES[profile]
    score = math.fsum(score_case(case) for case in cases) / len(cases)
    return EvaluationEvidence(
        provider_id=provider_id,
        model_id=model_id,
        profile=profile,
        dataset_id=dataset_id,
        dataset_version=dataset_version,
        dataset_sha256=dataset_sha256.lower(),
        evaluator_version=EVALUATOR_VERSION,
        sample_count=len(cases),
        score=score,
        required_score=required_score,
        required_samples=required_samples,
        evaluated_at=evaluated_at.astimezone(timezone.utc).isoformat(),
        expires_at=expires_at.astimezone(timezone.utc).isoformat(),
        qualified=len(cases) >= required_samples and score >= required_score,
    )
