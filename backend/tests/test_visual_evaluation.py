from datetime import datetime, timedelta, timezone

import pytest

from irminsul_backend.visual_evaluation import (
    EvaluationCase,
    evaluate_corpus,
    score_case,
)


def test_printed_math_scoring_preserves_symbol_level_errors():
    exact = EvaluationCase(
        case_id="math-1",
        profile="mathematical_equations",
        reference_text=r"\frac{x^2}{2}=y",
        predicted_text=r"\frac{x^2}{2}=y",
    )
    changed_symbol = EvaluationCase(
        case_id="math-2",
        profile="mathematical_equations",
        reference_text="x^2 + y = 4",
        predicted_text="x^2 + y = 9",
    )
    assert score_case(exact) == 1.0
    assert 0.0 < score_case(changed_symbol) < 1.0


def test_math_scoring_penalizes_missing_superscripts_and_changed_latex_commands():
    missing_power = EvaluationCase(
        case_id="math-power",
        profile="mathematical_equations",
        reference_text=r"x^{2} + \frac{1}{y}",
        predicted_text=r"x + \frac{1}{y}",
    )
    changed_structure = EvaluationCase(
        case_id="math-fraction",
        profile="handwritten_mathematics",
        reference_text=r"\frac{a}{b}",
        predicted_text=r"\sqrt{a}",
    )
    assert score_case(missing_power) < 1.0
    assert score_case(changed_structure) < 1.0


def test_math_scoring_ignores_layout_whitespace_but_not_notation_tokens():
    case = EvaluationCase(
        case_id="math-spacing",
        profile="mathematical_equations",
        reference_text=r"\frac{x^2}{2} = y",
        predicted_text=r"\frac { x ^ 2 } { 2 } = y",
    )
    assert score_case(case) == 1.0


def test_text_evaluation_rejects_blank_reference_but_counts_empty_output_as_failure():
    now = datetime(2026, 12, 19, tzinfo=timezone.utc)
    with pytest.raises(ValueError, match="non-blank reference"):
        evaluate_corpus(
            provider_id="openrouter", model_id="provider/model-version",
            profile="mathematical_equations", dataset_id="reviewed-math",
            dataset_version="1.0.0", dataset_sha256="d" * 64,
            cases=(EvaluationCase("blank-reference", "mathematical_equations"),),
            evaluated_at=now, expires_at=now + timedelta(days=90),
        )
    missing_output = EvaluationCase(
        "missing-output", "handwritten_mathematics",
        reference_text=r"\frac{x}{y}", predicted_text="",
    )
    assert score_case(missing_output) == 0.0


def test_handwriting_scoring_normalizes_unicode_composition_and_whitespace():
    case = EvaluationCase(
        case_id="note-1",
        profile="handwritten_notes",
        reference_text="cafe\u0301  notes",
        predicted_text="café notes",
    )
    assert score_case(case) == 1.0


def test_chart_and_diagram_fact_scoring_penalizes_missing_and_extra_facts():
    case = EvaluationCase(
        case_id="diagram-1",
        profile="diagrams",
        reference_facts=("A connects to B", "B connects to C"),
        predicted_facts=("A connects to B", "C connects to D"),
    )
    assert score_case(case) == pytest.approx(0.5)


def test_fact_scoring_is_order_independent_and_case_insensitive():
    case = EvaluationCase(
        case_id="chart-1",
        profile="charts",
        reference_facts=("Revenue: 10", "Units: USD"),
        predicted_facts=("units: usd", "revenue: 10"),
    )
    assert score_case(case) == 1.0


def test_evidence_never_qualifies_with_too_few_samples():
    now = datetime(2026, 12, 19, tzinfo=timezone.utc)
    evidence = evaluate_corpus(
        provider_id="openrouter",
        model_id="provider/model-version",
        profile="mathematical_equations",
        dataset_id="reviewed-math-corpus",
        dataset_version="1.0.0",
        dataset_sha256="a" * 64,
        cases=(EvaluationCase(
            case_id="case-1",
            profile="mathematical_equations",
            reference_text="x + 1 = 2",
            predicted_text="x + 1 = 2",
        ),),
        evaluated_at=now,
        expires_at=now + timedelta(days=90),
    )
    assert evidence.score == 1.0
    assert evidence.sample_count == 1
    assert evidence.required_samples == 100
    assert evidence.evaluator_version == "visual-evaluator-v2"
    assert evidence.qualified is False


def test_evidence_rejects_mixed_profile_corpus():
    now = datetime(2026, 12, 19, tzinfo=timezone.utc)
    with pytest.raises(ValueError, match="exactly the requested profile"):
        evaluate_corpus(
            provider_id="openrouter",
            model_id="provider/model-version",
            profile="charts",
            dataset_id="reviewed-chart-corpus",
            dataset_version="1.0.0",
            dataset_sha256="b" * 64,
            cases=(
                EvaluationCase("chart-1", "charts", reference_facts=("axis: x",), predicted_facts=("axis: x",)),
                EvaluationCase("diagram-1", "diagrams", reference_facts=("A to B",), predicted_facts=("A to B",)),
            ),
            evaluated_at=now,
            expires_at=now + timedelta(days=90),
        )


def test_evidence_requires_valid_fingerprint_and_expiry():
    now = datetime(2026, 12, 19, tzinfo=timezone.utc)
    case = EvaluationCase("chart-1", "charts", reference_facts=("axis: x",), predicted_facts=("axis: x",))
    with pytest.raises(ValueError, match="SHA-256"):
        evaluate_corpus(
            provider_id="openrouter", model_id="provider/model-version", profile="charts",
            dataset_id="reviewed-chart-corpus", dataset_version="1.0.0",
            dataset_sha256="not-a-hash", cases=(case,), evaluated_at=now,
            expires_at=now + timedelta(days=90),
        )
    with pytest.raises(ValueError, match="timezone-aware and ordered"):
        evaluate_corpus(
            provider_id="openrouter", model_id="provider/model-version", profile="charts",
            dataset_id="reviewed-chart-corpus", dataset_version="1.0.0",
            dataset_sha256="c" * 64, cases=(case,), evaluated_at=now, expires_at=now,
        )
