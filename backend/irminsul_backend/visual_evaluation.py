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
EVALUATOR_VERSION = "visual-evaluator-v2"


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


def _edit_distance(left: list[str], right: list[str]) -> int:
    previous = list(range(len(right) + 1))
    for row, token in enumerate(left, start=1):
        current = [row]
        for column, other in enumerate(right, start=1):
            current.append(min(
                current[-1] + 1,
                previous[column] + 1,
                previous[column - 1] + (token != other),
            ))
        previous = current
    return previous[-1]


def _character_similarity(reference: str, prediction: str) -> float:
    """Unicode-codepoint similarity after NFC and whitespace normalization."""
    left, right = _normalize(reference), _normalize(prediction)
    if not left:
        return 1.0 if not right else 0.0
    return max(0.0, 1.0 - _edit_distance(list(left), list(right)) / len(left))


_MATH_TOKEN = re.compile(r"\\[A-Za-z]+|\\.|[A-Za-z]+|\d+(?:\.\d+)?|[^\s]")


def _math_character_similarity(reference: str, prediction: str) -> float:
    # TeX whitespace is layout syntax in these transcription fixtures, not a symbol.
    left = re.sub(r"\\s+", "", unicodedata.normalize("NFC", reference))
    right = re.sub(r"\\s+", "", unicodedata.normalize("NFC", prediction))
    return _character_similarity(left, right)


def _math_tokens(value: str) -> list[str]:
    # Keep LaTeX commands, braces, operators, digits, and identifiers distinct.
    # This scores transcription fidelity; it does not prove mathematical equivalence.
    return _MATH_TOKEN.findall(unicodedata.normalize("NFC", value))


def _math_token_similarity(reference: str, prediction: str) -> float:
    expected, actual = _math_tokens(reference), _math_tokens(prediction)
    if not expected:
        return 1.0 if not actual else 0.0
    return max(0.0, 1.0 - _edit_distance(expected, actual) / len(expected))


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
    if case.profile in {"mathematical_equations", "handwritten_mathematics"}:
        # Require both character-level and notation-token fidelity. A high score is
        # transcription agreement only, never a proof of mathematical equivalence.
        return min(
            _math_character_similarity(case.reference_text, case.predicted_text),
            _math_token_similarity(case.reference_text, case.predicted_text),
        )
    if case.profile == "handwritten_notes":
        return _character_similarity(case.reference_text, case.predicted_text)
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
    if any(not case.case_id.strip() for case in cases):
        raise ValueError("Every evaluation case requires a non-blank ID.")
    if profile in TEXT_PROFILES and any(not case.reference_text.strip() for case in cases):
        raise ValueError("Text-recognition cases require non-blank reference text.")
    if profile in FACT_PROFILES and any(
        not case.reference_facts and not case.predicted_facts for case in cases
    ):
        raise ValueError("Fact-recognition cases require at least one reference or predicted fact.")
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
