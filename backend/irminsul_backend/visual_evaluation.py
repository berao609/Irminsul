"""Deterministic scoring primitives for specialist visual-model evaluations.

This module scores human-labelled predictions. It does not call providers, create labels,
or grant runtime capability. A model can be allowlisted only after an independently
reviewed corpus produces a valid, unexpired evidence record.
"""
from __future__ import annotations

import hashlib
import json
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
# Only profiles with dedicated, image-bound annotation builders can produce qualification
# evidence. Other prompt profiles remain non-qualifiable until their own corpus contracts exist.
ANNOTATED_IMAGE_PROFILES = {
    "mathematical_equations", "handwritten_mathematics", "charts", "diagrams",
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
MATH_CONTENT_CATEGORIES = frozenset({
    "arithmetic", "algebra", "fractions", "decimals", "radicals",
    "superscripts_subscripts", "greek_symbols", "operators_relations",
    "inequalities", "calculus", "limits_series", "matrices_determinants",
    "vectors_geometry", "piecewise_functions", "multiline_derivations",
    "dense_notation", "ambiguous_glyphs",
})
MATH_CATEGORY_MIN_CASES = 5
EVALUATOR_VERSION = "visual-evaluator-v4"


@dataclass(frozen=True)
class EvaluationCase:
    case_id: str
    profile: VisualProfile
    reference_text: str = ""
    predicted_text: str = ""
    reference_facts: tuple[str, ...] = ()
    predicted_facts: tuple[str, ...] = ()
    annotation_count: int = 0
    image_sha256: str = ""
    adjudicated: bool = False
    corpus_sha256: str = ""
    content_tags: tuple[str, ...] = ()


@dataclass(frozen=True)
class FactAnnotation:
    annotator_id: str
    facts: tuple[str, ...]


@dataclass(frozen=True)
class MathAnnotation:
    annotator_id: str
    transcription: str


@dataclass(frozen=True)
class MathAnnotationRecord:
    """Image-bound human transcription labels for one printed or handwritten math sample."""
    case_id: str
    profile: Literal["mathematical_equations", "handwritten_mathematics"]
    image_sha256: str
    annotations: tuple[MathAnnotation, ...]
    adjudicator_id: str = ""
    adjudicated_transcription: str = ""
    content_tags: tuple[str, ...] = ()


@dataclass(frozen=True)
class VisualRegion:
    """Normalized image region; coordinates are fractions of image width and height."""
    x_min: float
    y_min: float
    x_max: float
    y_max: float

    def __post_init__(self) -> None:
        values = (self.x_min, self.y_min, self.x_max, self.y_max)
        if not all(math.isfinite(value) and 0.0 <= value <= 1.0 for value in values):
            raise ValueError("Visual region coordinates must be finite normalized values.")
        if self.x_min >= self.x_max or self.y_min >= self.y_max:
            raise ValueError("Visual regions must have positive width and height.")


@dataclass(frozen=True)
class RegionFact:
    """A claim tied to an image region and explicitly classified as observed or inferred."""
    text: str
    kind: Literal["observation", "interpretation"]
    region: VisualRegion


@dataclass(frozen=True)
class RegionFactAnnotation:
    annotator_id: str
    facts: tuple[RegionFact, ...]


@dataclass(frozen=True)
class RegionFactAnnotationRecord:
    case_id: str
    profile: Literal["charts", "diagrams"]
    image_sha256: str
    annotations: tuple[RegionFactAnnotation, ...]
    adjudicator_id: str = ""
    adjudicated_facts: tuple[RegionFact, ...] = ()

@dataclass(frozen=True)
class FactAnnotationRecord:
    case_id: str
    profile: Literal["charts", "diagrams"]
    image_sha256: str
    annotations: tuple[FactAnnotation, ...]
    adjudicator_id: str = ""
    adjudicated_facts: tuple[str, ...] = ()




@dataclass(frozen=True, order=True)
class PdfEquationSpan:
    """One exact equation-candidate span in a PDF page's extracted UTF-16 text."""
    page: int
    start_utf16: int
    end_utf16: int

    def __post_init__(self) -> None:
        if self.page < 1 or self.start_utf16 < 0 or self.end_utf16 <= self.start_utf16:
            raise ValueError("PDF equation spans require a page and a non-empty UTF-16 range.")


@dataclass(frozen=True)
class PdfEquationAnnotation:
    annotator_id: str
    spans: tuple[PdfEquationSpan, ...]


@dataclass(frozen=True)
class PdfEquationAnnotationRecord:
    """Human labels for one PDF page, bound to exact source and page-text digests."""
    case_id: str
    pdf_sha256: str
    page: int
    page_text_sha256: str
    annotations: tuple[PdfEquationAnnotation, ...]
    adjudicator_id: str = ""
    adjudicated_spans: tuple[PdfEquationSpan, ...] = ()


@dataclass(frozen=True)
class PdfEquationCandidateMetrics:
    true_positive: int
    false_positive: int
    false_negative: int
    precision: float
    recall: float
    f1: float
    page_count: int
    labeled_equation_count: int
    predicted_candidate_count: int
    corpus_sha256: str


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
    evaluation_config_sha256: str
    evidence_sha256: str
    qualified: bool
    category_counts: tuple[tuple[str, int], ...] = ()
    category_coverage_met: bool | None = None


def _normalize(value: str) -> str:
    return re.sub(r"\s+", " ", unicodedata.normalize("NFC", value)).strip()


def _canonical_reviewer_id(value: str) -> str:
    """Compare reviewer identities without whitespace or case aliases."""
    return unicodedata.normalize("NFC", value).strip().casefold()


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
    left = re.sub(r"\s+", "", unicodedata.normalize("NFC", reference))
    right = re.sub(r"\s+", "", unicodedata.normalize("NFC", prediction))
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
    # Treat annotations as a set of facts but predictions as a multiset: repeating a
    # correct fact is still an extra model claim and must reduce precision. Blank output
    # items are also false claims rather than silently disappearing during normalization.
    from collections import Counter

    expected_items = [_normalize(item).casefold() for item in reference]
    predicted_items = [_normalize(item).casefold() for item in prediction]
    if any(not item for item in expected_items):
        raise ValueError("Reference facts must not contain blank values.")
    expected = Counter(expected_items)
    actual = Counter(predicted_items)
    if not expected and not actual:
        return 1.0
    if not expected or not actual:
        return 0.0
    true_positive = sum((expected & actual).values())
    precision = true_positive / sum(actual.values())
    recall = true_positive / sum(expected.values())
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



def image_content_sha256(image_bytes: bytes) -> str:
    """Return the digest of the exact image bytes used by an annotation case."""
    if not image_bytes:
        raise ValueError("Evaluation images must not be empty.")
    return hashlib.sha256(image_bytes).hexdigest()


def _require_unique_image_digests(records: tuple[FactAnnotationRecord | RegionFactAnnotationRecord | MathAnnotationRecord, ...]) -> None:
    """Reject duplicate source images so one image cannot inflate independent sample counts."""
    digests: dict[str, str] = {}
    for record in records:
        digest = record.image_sha256.lower()
        previous = digests.get(digest)
        if previous is not None:
            raise ValueError(
                f"Cases {previous} and {record.case_id} reuse the same source image; "
                "each corpus sample must use a distinct image."
            )
        digests[digest] = record.case_id


def build_fact_evaluation_cases(
    records: tuple[FactAnnotationRecord, ...],
    predictions: dict[str, tuple[str, ...]],
) -> tuple[EvaluationCase, ...]:
    """Build fact-scoring cases only from image-bound, independently annotated records."""
    if not records:
        raise ValueError("Fact corpus must contain at least one annotated image.")
    _require_unique_image_digests(records)
    if len({record.profile for record in records}) != 1:
        raise ValueError("A fact corpus must contain exactly one specialist profile.")
    case_ids = [record.case_id for record in records]
    if any(not case_id.strip() for case_id in case_ids) or len(set(case_ids)) != len(case_ids):
        raise ValueError("Fact corpus case IDs must be non-blank and unique.")
    if set(predictions) != set(case_ids):
        raise ValueError("Predictions must contain exactly one result for every corpus case.")

    cases: list[EvaluationCase] = []
    for record in records:
        if record.profile not in {"charts", "diagrams"}:
            raise ValueError("Fact annotation records support only separate chart or diagram profiles.")
        if not re.fullmatch(r"[a-fA-F0-9]{64}", record.image_sha256):
            raise ValueError(f"Case {record.case_id} requires an image SHA-256 digest.")
        annotator_ids = [item.annotator_id.strip() for item in record.annotations]
        canonical_annotator_ids = [_canonical_reviewer_id(value) for value in annotator_ids]
        if len(annotator_ids) < 2 or any(not value for value in annotator_ids):
            raise ValueError(f"Case {record.case_id} requires at least two named annotators.")
        if len(set(canonical_annotator_ids)) != len(canonical_annotator_ids):
            raise ValueError(f"Case {record.case_id} annotator IDs must be unique.")
        canonical_adjudicator_id = _canonical_reviewer_id(record.adjudicator_id)
        if canonical_adjudicator_id and canonical_adjudicator_id in set(canonical_annotator_ids):
            raise ValueError(f"Case {record.case_id} adjudicator must be distinct from annotators.")
        normalized_annotations: list[frozenset[str]] = []
        for annotation in record.annotations:
            facts = [_normalize(fact).casefold() for fact in annotation.facts]
            if not facts or any(not fact for fact in facts):
                raise ValueError(f"Case {record.case_id} annotations require non-blank facts.")
            if len(set(facts)) != len(facts):
                raise ValueError(f"Case {record.case_id} annotations must not repeat facts.")
            normalized_annotations.append(frozenset(facts))

        unanimous = all(value == normalized_annotations[0] for value in normalized_annotations[1:])
        if unanimous:
            reference_facts = record.annotations[0].facts
            if record.adjudicated_facts and {
                _normalize(fact).casefold() for fact in record.adjudicated_facts
            } != normalized_annotations[0]:
                raise ValueError(f"Case {record.case_id} adjudication conflicts with unanimous annotations.")
        else:
            adjudicator = record.adjudicator_id.strip()
            if not adjudicator or not record.adjudicated_facts:
                raise ValueError(f"Case {record.case_id} disagreement requires a distinct adjudicator and final facts.")
            adjudicated_normalized = [_normalize(fact).casefold() for fact in record.adjudicated_facts]
            if any(not fact for fact in adjudicated_normalized):
                raise ValueError(f"Case {record.case_id} adjudicated facts must be non-blank.")
            if len(set(adjudicated_normalized)) != len(adjudicated_normalized):
                raise ValueError(f"Case {record.case_id} adjudicated facts must not repeat facts.")
            reference_facts = record.adjudicated_facts

        cases.append(EvaluationCase(
            case_id=record.case_id,
            profile=record.profile,
            reference_facts=tuple(reference_facts),
            predicted_facts=predictions[record.case_id],
            annotation_count=len(record.annotations),
            image_sha256=record.image_sha256.lower(),
            adjudicated=True,
            corpus_sha256=fact_corpus_fingerprint(records),
        ))
    return tuple(cases)


def _region_fact_key(fact: RegionFact) -> tuple[str, str, float, float, float, float]:
    text = _normalize(fact.text).casefold()
    if not text:
        raise ValueError("Region facts must contain non-blank text.")
    if fact.kind not in {"observation", "interpretation"}:
        raise ValueError("Region facts must be classified as observation or interpretation.")
    region = fact.region
    return (fact.kind, text, region.x_min, region.y_min, region.x_max, region.y_max)


def build_region_fact_evaluation_cases(
    records: tuple[RegionFactAnnotationRecord, ...],
    predictions: dict[str, tuple[str, ...]],
) -> tuple[EvaluationCase, ...]:
    """Build region-grounded chart/diagram cases with separate observation/inference labels."""
    if not records:
        raise ValueError("Region fact corpus must contain at least one annotated image.")
    _require_unique_image_digests(records)
    profiles = {record.profile for record in records}
    if len(profiles) != 1:
        raise ValueError("A region fact corpus must contain exactly one specialist profile.")
    ids = [record.case_id for record in records]
    if any(not value.strip() for value in ids) or len(set(ids)) != len(ids):
        raise ValueError("Region fact case IDs must be non-blank and unique.")
    if set(predictions) != set(ids):
        raise ValueError("Predictions must contain exactly one result for every region fact case.")
    cases = []
    for record in records:
        if record.profile not in {"charts", "diagrams"}:
            raise ValueError("Region facts support only chart or diagram profiles.")
        if not re.fullmatch(r"[a-fA-F0-9]{64}", record.image_sha256):
            raise ValueError(f"Case {record.case_id} requires an image SHA-256 digest.")
        annotator_ids = [item.annotator_id.strip() for item in record.annotations]
        canonical_annotator_ids = [_canonical_reviewer_id(value) for value in annotator_ids]
        if len(annotator_ids) < 2 or any(not value for value in annotator_ids):
            raise ValueError(f"Case {record.case_id} requires at least two named annotators.")
        if len(set(canonical_annotator_ids)) != len(canonical_annotator_ids):
            raise ValueError(f"Case {record.case_id} annotator IDs must be unique.")
        canonical_adjudicator_id = _canonical_reviewer_id(record.adjudicator_id)
        if canonical_adjudicator_id and canonical_adjudicator_id in set(canonical_annotator_ids):
            raise ValueError(f"Case {record.case_id} adjudicator must be distinct from annotators.")
        labels = []
        for annotation in record.annotations:
            if not annotation.facts:
                raise ValueError(f"Case {record.case_id} annotations require region-bound facts.")
            keys = tuple(sorted(_region_fact_key(fact) for fact in annotation.facts))
            if len(set(keys)) != len(keys):
                raise ValueError(f"Case {record.case_id} annotations must not repeat region facts.")
            labels.append(keys)
        if all(label == labels[0] for label in labels[1:]):
            reference = record.annotations[0].facts
            if record.adjudicated_facts and tuple(sorted(_region_fact_key(x) for x in record.adjudicated_facts)) != labels[0]:
                raise ValueError(f"Case {record.case_id} adjudication conflicts with unanimous annotations.")
        else:
            adjudicator = record.adjudicator_id.strip()
            if not adjudicator or not record.adjudicated_facts:
                raise ValueError(f"Case {record.case_id} disagreement requires a distinct adjudicator and final region facts.")
            reference = record.adjudicated_facts
        encoded = tuple("|".join((kind, text, format(x1, ".8f"), format(y1, ".8f"), format(x2, ".8f"), format(y2, ".8f")))
                        for kind, text, x1, y1, x2, y2 in sorted(_region_fact_key(x) for x in reference))
        cases.append(EvaluationCase(
            case_id=record.case_id, profile=record.profile, reference_facts=encoded,
            predicted_facts=predictions[record.case_id], annotation_count=len(record.annotations),
            image_sha256=record.image_sha256.lower(), adjudicated=True,
            corpus_sha256=region_fact_corpus_fingerprint(records),
        ))
    return tuple(cases)

def fact_corpus_fingerprint(records: tuple[FactAnnotationRecord, ...]) -> str:
    """Fingerprint image digests and annotation provenance in a stable order."""
    payload = []
    for record in sorted(records, key=lambda item: item.case_id):
        payload.append({
            "case_id": record.case_id,
            "profile": record.profile,
            "image_sha256": record.image_sha256.lower(),
            "annotations": [
                {"annotator_id": item.annotator_id.strip(), "facts": sorted(item.facts, key=lambda fact: (_normalize(fact).casefold(), fact))}
                for item in sorted(record.annotations, key=lambda item: item.annotator_id.strip())
            ],
            "adjudicator_id": record.adjudicator_id,
            "adjudicated_facts": sorted(record.adjudicated_facts, key=lambda fact: (_normalize(fact).casefold(), fact)),
        })
    canonical = json.dumps(payload, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    return hashlib.sha256(canonical.encode("utf-8")).hexdigest()




def build_math_evaluation_cases(
    records: tuple[MathAnnotationRecord, ...],
    predictions: dict[str, str],
) -> tuple[EvaluationCase, ...]:
    """Build math transcription cases from image-bound double annotations and adjudication.

    Printed equations and handwritten mathematics are intentionally separate corpora.
    Labels are transcription references, not proof of mathematical equivalence or correctness.
    """
    if not records:
        raise ValueError("Math corpus must contain at least one annotated image.")
    _require_unique_image_digests(records)
    profiles = {record.profile for record in records}
    if len(profiles) != 1 or not profiles.issubset({"mathematical_equations", "handwritten_mathematics"}):
        raise ValueError("A math corpus must contain exactly one supported specialist profile.")
    case_ids = [record.case_id for record in records]
    if any(not case_id.strip() for case_id in case_ids) or len(set(case_ids)) != len(case_ids):
        raise ValueError("Math corpus case IDs must be non-blank and unique.")
    if set(predictions) != set(case_ids):
        raise ValueError("Predictions must contain exactly one result for every math case.")
    if any(not isinstance(value, str) for value in predictions.values()):
        raise ValueError("Math predictions must be text transcriptions.")

    cases: list[EvaluationCase] = []
    for record in records:
        if not record.content_tags or any(
            not isinstance(tag, str) or tag not in MATH_CONTENT_CATEGORIES for tag in record.content_tags
        ):
            raise ValueError(f"Case {record.case_id} requires supported math content category tags.")
        if len(set(record.content_tags)) != len(record.content_tags):
            raise ValueError(f"Case {record.case_id} math content category tags must be unique.")
        if not re.fullmatch(r"[a-fA-F0-9]{64}", record.image_sha256):
            raise ValueError(f"Case {record.case_id} requires an image SHA-256 digest.")
        annotator_ids = [item.annotator_id.strip() for item in record.annotations]
        canonical_annotator_ids = [_canonical_reviewer_id(value) for value in annotator_ids]
        if len(annotator_ids) < 2 or any(not value for value in annotator_ids):
            raise ValueError(f"Case {record.case_id} requires at least two named annotators.")
        if len(set(canonical_annotator_ids)) != len(canonical_annotator_ids):
            raise ValueError(f"Case {record.case_id} annotator IDs must be unique.")
        canonical_adjudicator_id = _canonical_reviewer_id(record.adjudicator_id)
        if canonical_adjudicator_id and canonical_adjudicator_id in set(canonical_annotator_ids):
            raise ValueError(f"Case {record.case_id} adjudicator must be distinct from annotators.")
        normalized: list[str] = []
        for annotation in record.annotations:
            transcription = _normalize_math(annotation.transcription)
            if not transcription:
                raise ValueError(f"Case {record.case_id} annotations require non-blank transcriptions.")
            normalized.append(transcription)
        unanimous = all(value == normalized[0] for value in normalized[1:])
        if unanimous:
            reference = record.annotations[0].transcription
            if record.adjudicated_transcription and (
                _normalize_math(record.adjudicated_transcription) != normalized[0]
            ):
                raise ValueError(f"Case {record.case_id} adjudication conflicts with unanimous annotations.")
        else:
            adjudicator = record.adjudicator_id.strip()
            final = _normalize_math(record.adjudicated_transcription)
            if not adjudicator or not final:
                raise ValueError(
                    f"Case {record.case_id} disagreement requires a distinct adjudicator and final transcription."
                )
            reference = record.adjudicated_transcription

        cases.append(EvaluationCase(
            case_id=record.case_id,
            profile=record.profile,
            reference_text=reference,
            predicted_text=predictions[record.case_id],
            annotation_count=len(record.annotations),
            image_sha256=record.image_sha256.lower(),
            adjudicated=True,
            corpus_sha256=math_corpus_fingerprint(records),
            content_tags=tuple(sorted(record.content_tags)),
        ))
    return tuple(cases)


def _normalize_math(value: str) -> str:
    return re.sub(r"\s+", "", unicodedata.normalize("NFC", value))


def math_corpus_fingerprint(records: tuple[MathAnnotationRecord, ...]) -> str:
    """Fingerprint exact image digests, profile, independent labels, and adjudication."""
    payload = []
    for record in sorted(records, key=lambda item: item.case_id):
        payload.append({
            "case_id": record.case_id,
            "profile": record.profile,
            "image_sha256": record.image_sha256.lower(),
            "annotations": [
                {"annotator_id": item.annotator_id.strip(),
                 "transcription": _normalize_math(item.transcription)}
                for item in sorted(record.annotations, key=lambda item: item.annotator_id.strip())
            ],
            "adjudicator_id": record.adjudicator_id.strip(),
            "adjudicated_transcription": _normalize_math(record.adjudicated_transcription),
            "content_tags": sorted(record.content_tags),
        })
    canonical = json.dumps(payload, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    return hashlib.sha256(canonical.encode("utf-8")).hexdigest()



def evaluate_pdf_equation_candidates(
    records: tuple[PdfEquationAnnotationRecord, ...],
    predictions: dict[str, tuple[PdfEquationSpan, ...]],
) -> PdfEquationCandidateMetrics:
    """Measure exact page+UTF-16-span detection precision/recall against adjudicated labels.

    This evaluates candidate segmentation only. It does not score OCR, equation transcription,
    mathematical correctness, or semantic equivalence. Empty-label pages are valid hard negatives.
    """
    if not isinstance(records, tuple) or not records:
        raise ValueError("PDF equation corpus must be a non-empty tuple of labeled pages.")
    if not isinstance(predictions, dict):
        raise ValueError("PDF equation predictions must be a case-ID mapping.")
    for record in records:
        if (
            not isinstance(record, PdfEquationAnnotationRecord)
            or not isinstance(record.case_id, str)
            or not record.case_id.strip()
            or type(record.page) is not int
            or record.page < 1
            or not isinstance(record.pdf_sha256, str)
            or not isinstance(record.page_text_sha256, str)
            or not isinstance(record.annotations, tuple)
            or len(record.annotations) < 2
            or not isinstance(record.adjudicator_id, str)
            or not isinstance(record.adjudicated_spans, tuple)
        ):
            raise ValueError("PDF equation records contain malformed or untyped provenance fields.")
        if any(
            not isinstance(annotation, PdfEquationAnnotation)
            or not isinstance(annotation.annotator_id, str)
            or not annotation.annotator_id.strip()
            or not isinstance(annotation.spans, tuple)
            or any(
                not isinstance(span, PdfEquationSpan)
                or type(span.page) is not int
                or type(span.start_utf16) is not int
                or type(span.end_utf16) is not int
                for span in annotation.spans
            )
            for annotation in record.annotations
        ) or any(
            not isinstance(span, PdfEquationSpan)
            or type(span.page) is not int
            or type(span.start_utf16) is not int
            or type(span.end_utf16) is not int
            for span in record.adjudicated_spans
        ):
            raise ValueError("PDF equation annotations contain malformed or untyped provenance fields.")
    case_ids = [record.case_id for record in records]
    if len(set(case_ids)) != len(case_ids):
        raise ValueError("PDF equation case IDs must be unique.")
    if any(not isinstance(key, str) for key in predictions) or set(predictions) != set(case_ids):
        raise ValueError("Predictions must contain exactly one result for every PDF page case.")
    if any(
        not isinstance(spans, tuple) or any(
            not isinstance(span, PdfEquationSpan)
            or type(span.page) is not int
            or type(span.start_utf16) is not int
            or type(span.end_utf16) is not int
            for span in spans
        )
        for spans in predictions.values()
    ):
        raise ValueError("PDF equation predictions must be tuples of validated page spans.")

    source_pages = [(record.pdf_sha256.lower(), record.page) for record in records]
    if len(set(source_pages)) != len(source_pages):
        raise ValueError("PDF equation corpus must not reuse the same source PDF page as an independent sample.")

    true_positive = false_positive = false_negative = 0
    canonical_records = []
    for record in records:
        if not re.fullmatch(r"[a-fA-F0-9]{64}", record.pdf_sha256):
            raise ValueError(f"Case {record.case_id} requires the source PDF SHA-256 digest.")
        if not re.fullmatch(r"[a-fA-F0-9]{64}", record.page_text_sha256):
            raise ValueError(f"Case {record.case_id} requires the exact page-text SHA-256 digest.")
        if record.page < 1 or not record.annotations:
            raise ValueError(f"Case {record.case_id} requires a valid page and at least two annotations.")
        annotators = [item.annotator_id.strip() for item in record.annotations]
        canonical_annotators = [_canonical_reviewer_id(value) for value in annotators]
        if len(canonical_annotators) < 2:
            raise ValueError(f"Case {record.case_id} requires at least two named annotators.")
        if len(set(canonical_annotators)) != len(canonical_annotators):
            raise ValueError(f"Case {record.case_id} annotator IDs must be unique after normalization.")
        adjudicator = record.adjudicator_id.strip()
        canonical_adjudicator = _canonical_reviewer_id(adjudicator)
        if adjudicator and canonical_adjudicator in set(canonical_annotators):
            raise ValueError(f"Case {record.case_id} adjudicator must be distinct from every annotator.")

        normalized: list[frozenset[PdfEquationSpan]] = []
        for annotation in record.annotations:
            spans = annotation.spans
            if len(set(spans)) != len(spans) or any(span.page != record.page for span in spans):
                raise ValueError(f"Case {record.case_id} annotation spans must be unique and match its page.")
            normalized.append(frozenset(spans))
        unanimous = all(value == normalized[0] for value in normalized[1:])
        if unanimous:
            gold = normalized[0]
            if record.adjudicated_spans and frozenset(record.adjudicated_spans) != gold:
                raise ValueError(f"Case {record.case_id} adjudication conflicts with unanimous labels.")
        else:
            if not adjudicator or not record.adjudicated_spans:
                raise ValueError(f"Case {record.case_id} disagreement requires a distinct adjudicator and final spans.")
            if len(set(record.adjudicated_spans)) != len(record.adjudicated_spans) or any(
                span.page != record.page for span in record.adjudicated_spans
            ):
                raise ValueError(f"Case {record.case_id} adjudicated spans must be unique and match its page.")
            gold = frozenset(record.adjudicated_spans)

        predicted = predictions[record.case_id]
        if len(set(predicted)) != len(predicted) or any(span.page != record.page for span in predicted):
            raise ValueError(f"Case {record.case_id} predicted spans must be unique and match its page.")
        true_positive += len(gold & set(predicted))
        false_positive += len(set(predicted) - gold)
        false_negative += len(gold - set(predicted))
        canonical_records.append({
            "case_id": record.case_id,
            "pdf_sha256": record.pdf_sha256.lower(),
            "page": record.page,
            "page_text_sha256": record.page_text_sha256.lower(),
            "annotators": sorted(
                ({"id": item.annotator_id.strip(), "spans": sorted(
                    (span.page, span.start_utf16, span.end_utf16) for span in item.spans
                )} for item in record.annotations),
                key=lambda item: item["id"],
            ),
            "adjudicator_id": record.adjudicator_id.strip(),
            "adjudicated_spans": sorted(
                (span.page, span.start_utf16, span.end_utf16) for span in record.adjudicated_spans
            ),
        })

    predicted_count = true_positive + false_positive
    labeled_count = true_positive + false_negative
    precision = true_positive / predicted_count if predicted_count else (1.0 if labeled_count == 0 else 0.0)
    recall = true_positive / labeled_count if labeled_count else (1.0 if predicted_count == 0 else 0.0)
    f1 = 2 * precision * recall / (precision + recall) if precision + recall else 0.0
    canonical = json.dumps(sorted(canonical_records, key=lambda item: item["case_id"]),
                           ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    return PdfEquationCandidateMetrics(
        true_positive=true_positive,
        false_positive=false_positive,
        false_negative=false_negative,
        precision=precision,
        recall=recall,
        f1=f1,
        page_count=len(records),
        labeled_equation_count=labeled_count,
        predicted_candidate_count=predicted_count,
        corpus_sha256=hashlib.sha256(canonical.encode("utf-8")).hexdigest(),
    )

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
    if (
        not isinstance(provider_id, str)
        or not isinstance(model_id, str)
        or not isinstance(dataset_id, str)
        or not isinstance(dataset_version, str)
        or not provider_id.strip()
        or not model_id.strip()
        or not dataset_id.strip()
        or not dataset_version.strip()
    ):
        raise ValueError("Provider, model, dataset ID, and dataset version are required as non-blank strings.")
    if not isinstance(profile, str) or profile not in ANNOTATED_IMAGE_PROFILES:
        raise ValueError("This specialist profile has no dedicated independently annotated image-corpus contract.")
    if not isinstance(dataset_sha256, str) or not re.fullmatch(r"[a-fA-F0-9]{64}", dataset_sha256):
        raise ValueError("Dataset fingerprint must be a SHA-256 hex digest.")
    if (
        not isinstance(evaluated_at, datetime)
        or not isinstance(expires_at, datetime)
        or evaluated_at.utcoffset() is None
        or expires_at.utcoffset() is None
        or expires_at <= evaluated_at
    ):
        raise ValueError("Evaluation and expiry timestamps must be timezone-aware and ordered.")
    if not isinstance(cases, tuple) or not cases:
        raise ValueError("Corpus must be a non-empty tuple of evaluation cases.")
    if any(not isinstance(case, EvaluationCase) for case in cases):
        raise ValueError("Corpus entries must be validated EvaluationCase records.")
    for case in cases:
        if (
            not isinstance(case.case_id, str)
            or not case.case_id.strip()
            or not isinstance(case.profile, str)
            or not isinstance(case.reference_text, str)
            or not isinstance(case.predicted_text, str)
            or not isinstance(case.reference_facts, tuple)
            or any(not isinstance(value, str) for value in case.reference_facts)
            or not isinstance(case.predicted_facts, tuple)
            or any(not isinstance(value, str) for value in case.predicted_facts)
            or type(case.annotation_count) is not int
            or not isinstance(case.image_sha256, str)
            or not isinstance(case.corpus_sha256, str)
            or type(case.adjudicated) is not bool
            or not isinstance(case.content_tags, tuple)
            or any(not isinstance(tag, str) for tag in case.content_tags)
        ):
            raise ValueError("Evaluation cases contain malformed or untyped provenance fields.")
    if any(case.profile != profile for case in cases):
        raise ValueError("Corpus must contain cases for exactly the requested profile.")
    if len({case.case_id for case in cases}) != len(cases):
        raise ValueError("Evaluation case IDs must be unique.")
    image_digests = [case.image_sha256.lower() for case in cases]
    if any(image_digests) and len(set(image_digests)) != len(image_digests):
        raise ValueError("Evaluation cases must not reuse a source image as independent samples.")
    if any(not case.case_id.strip() for case in cases):
        raise ValueError("Every evaluation case requires a non-blank ID.")
    if profile in TEXT_PROFILES and any(not case.reference_text.strip() for case in cases):
        raise ValueError("Text-recognition cases require non-blank reference text.")
    if profile in FACT_PROFILES and any(
        not case.reference_facts and not case.predicted_facts for case in cases
    ):
        raise ValueError("Fact-recognition cases require at least one reference or predicted fact.")
    if profile in FACT_PROFILES and any(
        case.annotation_count < 2
        or not re.fullmatch(r"[a-fA-F0-9]{64}", case.image_sha256)
        or not case.adjudicated
        for case in cases
    ):
        raise ValueError("Fact-recognition evidence requires image-bound, independently annotated and adjudicated cases.")
    if profile in {"mathematical_equations", "handwritten_mathematics"} and any(
        not case.content_tags
        or any(not isinstance(tag, str) or tag not in MATH_CONTENT_CATEGORIES for tag in case.content_tags)
        or len(set(case.content_tags)) != len(case.content_tags)
        for case in cases
    ):
        raise ValueError("Math-recognition evidence requires supported, unique content category tags.")
    if profile in {"mathematical_equations", "handwritten_mathematics"} and any(
        case.annotation_count < 2
        or not re.fullmatch(r"[a-fA-F0-9]{64}", case.image_sha256)
        or not case.adjudicated
        for case in cases
    ):
        raise ValueError("Math-recognition evidence requires image-bound, independently annotated and adjudicated cases.")
    if any(case.corpus_sha256.lower() != dataset_sha256.lower() for case in cases):
        raise ValueError("Evaluation cases must be bound to the exact supplied corpus fingerprint.")
    required_samples, required_score = PROFILE_GATES[profile]
    category_counts: dict[str, int] = {}
    if profile in {"mathematical_equations", "handwritten_mathematics"}:
        for case in cases:
            for tag in case.content_tags:
                category_counts[tag] = category_counts.get(tag, 0) + 1
    category_counts_tuple = tuple(sorted(category_counts.items()))
    category_coverage_met = (
        all(category_counts.get(category, 0) >= MATH_CATEGORY_MIN_CASES for category in MATH_CONTENT_CATEGORIES)
        if profile in {"mathematical_equations", "handwritten_mathematics"}
        else None
    )
    score = math.fsum(score_case(case) for case in cases) / len(cases)
    # Freeze the scoring contract and the exact evaluated material. This makes evidence
    # distinguishable when the profile gate, evaluator implementation, labels, predictions,
    # provider/model identity, or evaluation window changes.
    config_payload = {
        "evaluator_version": EVALUATOR_VERSION,
        "profile": profile,
        "gate": {"required_samples": required_samples, "required_score": required_score},
        "math_content_categories": sorted(MATH_CONTENT_CATEGORIES) if profile in {"mathematical_equations", "handwritten_mathematics"} else [],
        "math_category_min_cases": MATH_CATEGORY_MIN_CASES if profile in {"mathematical_equations", "handwritten_mathematics"} else None,
        "scoring": {
            "mathematical_equations": "min(nfc-no-whitespace-character-similarity,latex-token-edit-similarity)",
            "handwritten_mathematics": "min(nfc-no-whitespace-character-similarity,latex-token-edit-similarity)",
            "handwritten_notes": "nfc-whitespace-normalized-character-edit-similarity",
            "fact_profiles": "casefolded-fact-multiset-micro-f1-per-case-mean",
        },
    }
    config_canonical = json.dumps(config_payload, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    config_sha256 = hashlib.sha256(config_canonical.encode("utf-8")).hexdigest()
    evaluated_at_utc = evaluated_at.astimezone(timezone.utc).isoformat()
    expires_at_utc = expires_at.astimezone(timezone.utc).isoformat()
    cases_payload = []
    for case in sorted(cases, key=lambda item: item.case_id):
        cases_payload.append({
            "case_id": case.case_id,
            "profile": case.profile,
            "reference_text": case.reference_text,
            "predicted_text": case.predicted_text,
            "reference_facts": list(case.reference_facts),
            "predicted_facts": list(case.predicted_facts),
            "annotation_count": case.annotation_count,
            "image_sha256": case.image_sha256.lower(),
            "adjudicated": case.adjudicated,
            "content_tags": list(sorted(case.content_tags)),
        })
    evidence_payload = {
        "provider_id": provider_id.strip().lower(),
        "model_id": model_id.strip(),
        "profile": profile,
        "dataset_id": dataset_id.strip(),
        "dataset_version": dataset_version.strip(),
        "dataset_sha256": dataset_sha256.lower(),
        "evaluation_config_sha256": config_sha256,
        "cases": cases_payload,
        "score": format(score, ".17g"),
        "category_counts": dict(category_counts_tuple),
        "category_coverage_met": category_coverage_met,
        "evaluated_at": evaluated_at_utc,
        "expires_at": expires_at_utc,
    }
    evidence_canonical = json.dumps(evidence_payload, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    evidence_sha256 = hashlib.sha256(evidence_canonical.encode("utf-8")).hexdigest()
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
        evaluated_at=evaluated_at_utc,
        expires_at=expires_at_utc,
        evaluation_config_sha256=config_sha256,
        evidence_sha256=evidence_sha256,
        qualified=(
            len(cases) >= required_samples
            and score >= required_score
            and category_coverage_met is not False
        ),
        category_counts=category_counts_tuple,
        category_coverage_met=category_coverage_met,
    )



def evidence_matches_request(
    evidence: EvaluationEvidence,
    *,
    provider_id: str,
    model_id: str,
    profile: VisualProfile,
    dataset_sha256: str,
    now: datetime,
) -> bool:
    """Validate freshness and exact identity for evidence loaded from the trusted encrypted registry.

    This helper is not a signature by itself. The runtime gate must load the evidence from the
    authenticated, encrypted qualification table before using this check to authorize dispatch.
    """
    if (
        not isinstance(evidence, EvaluationEvidence)
        or not isinstance(provider_id, str)
        or not isinstance(model_id, str)
        or not isinstance(profile, str)
        or not isinstance(dataset_sha256, str)
        or not isinstance(now, datetime)
        or now.utcoffset() is None
    ):
        return False
    if (
        not provider_id.strip()
        or not model_id.strip()
        or not re.fullmatch(r"[a-fA-F0-9]{64}", dataset_sha256)
    ):
        return False
    if evidence.qualified is not True or evidence.evaluator_version != EVALUATOR_VERSION:
        return False
    if (
        not isinstance(evidence.provider_id, str)
        or not isinstance(evidence.model_id, str)
        or not isinstance(evidence.dataset_id, str)
        or not isinstance(evidence.dataset_version, str)
        or not evidence.provider_id.strip()
        or not evidence.model_id.strip()
        or not evidence.dataset_id.strip()
        or not evidence.dataset_version.strip()
        or evidence.provider_id.strip().lower() != provider_id.strip().lower()
        or evidence.model_id != model_id
        or evidence.profile != profile
        or not isinstance(evidence.dataset_sha256, str)
        or not isinstance(dataset_sha256, str)
        or evidence.dataset_sha256.lower() != dataset_sha256.lower()
        or not re.fullmatch(r"[a-fA-F0-9]{64}", evidence.dataset_sha256)
    ):
        return False
    if profile not in ANNOTATED_IMAGE_PROFILES:
        return False
    required_samples, required_score = PROFILE_GATES[profile]
    if (
        type(evidence.sample_count) is not int
        or evidence.sample_count < required_samples
        or type(evidence.required_samples) is not int
        or evidence.required_samples != required_samples
        or type(evidence.score) not in {int, float}
        or not math.isfinite(evidence.score)
        or not 0.0 <= evidence.score <= 1.0
        or evidence.score < required_score
        or type(evidence.required_score) not in {int, float}
        or evidence.required_score != required_score
    ):
        return False
    if profile in {"mathematical_equations", "handwritten_mathematics"}:
        if not isinstance(evidence.category_counts, tuple):
            return False
        try:
            counts = dict(evidence.category_counts)
        except (TypeError, ValueError):
            return False
        if (
            evidence.category_coverage_met is not True
            or len(counts) != len(evidence.category_counts)
            or set(counts) != MATH_CONTENT_CATEGORIES
            or any(type(counts[category]) is not int or counts[category] < MATH_CATEGORY_MIN_CASES
                   for category in MATH_CONTENT_CATEGORIES)
        ):
            return False
    elif evidence.category_coverage_met is not None or evidence.category_counts:
        return False
    if (
        not isinstance(evidence.evaluation_config_sha256, str)
        or not re.fullmatch(r"[a-fA-F0-9]{64}", evidence.evaluation_config_sha256)
    ):
        return False
    if (
        not isinstance(evidence.evidence_sha256, str)
        or not re.fullmatch(r"[a-fA-F0-9]{64}", evidence.evidence_sha256)
    ):
        return False
    try:
        evaluated_at = datetime.fromisoformat(evidence.evaluated_at)
        expires_at = datetime.fromisoformat(evidence.expires_at)
    except (TypeError, ValueError):
        return False
    if (
        evaluated_at.tzinfo is None
        or expires_at.tzinfo is None
        or expires_at <= evaluated_at
    ):
        return False
    current = now.astimezone(timezone.utc)
    return evaluated_at <= current < expires_at



def region_fact_corpus_fingerprint(records: tuple[RegionFactAnnotationRecord, ...]) -> str:
    """Fingerprint image-bound labels, normalized regions, reviewer identities and adjudication."""
    payload = []
    for record in sorted(records, key=lambda item: item.case_id):
        def serialize(facts: tuple[RegionFact, ...]) -> list[dict[str, object]]:
            return [
                {
                    "text": _normalize(fact.text), "kind": fact.kind,
                    "region": [fact.region.x_min, fact.region.y_min, fact.region.x_max, fact.region.y_max],
                }
                for fact in sorted(facts, key=_region_fact_key)
            ]
        payload.append({
            "case_id": record.case_id, "profile": record.profile,
            "image_sha256": record.image_sha256.lower(),
            "annotations": [
                {"annotator_id": item.annotator_id.strip(), "facts": serialize(item.facts)}
                for item in sorted(record.annotations, key=lambda item: item.annotator_id.strip())
            ],
            "adjudicator_id": record.adjudicator_id.strip(),
            "adjudicated_facts": serialize(record.adjudicated_facts),
        })
    canonical = json.dumps(payload, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    return hashlib.sha256(canonical.encode("utf-8")).hexdigest()

