from datetime import datetime, timedelta, timezone
import hashlib

import pytest

from irminsul_backend.visual_evaluation import (
    EvaluationCase,
    FactAnnotation,
    FactAnnotationRecord,
    MathAnnotation,
    MathAnnotationRecord,
    MATH_CONTENT_CATEGORIES,
    PdfEquationAnnotation,
    PdfEquationAnnotationRecord,
    PdfEquationSpan,
    RegionFact,
    RegionFactAnnotation,
    RegionFactAnnotationRecord,
    VisualRegion,
    build_region_fact_evaluation_cases,
    region_fact_corpus_fingerprint,
    evaluate_pdf_equation_candidates,
    build_fact_evaluation_cases,
    evaluate_corpus,
    fact_corpus_fingerprint,
    image_content_sha256,
    build_math_evaluation_cases,
    math_corpus_fingerprint,
    score_case,
    evidence_matches_request,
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
    records = (_math_record(),)
    cases = build_math_evaluation_cases(records, {"math-1": r"\frac{x^2}{2}=y"})
    evidence = evaluate_corpus(
        provider_id="openrouter",
        model_id="provider/model-version",
        profile="mathematical_equations",
        dataset_id="reviewed-math-corpus",
        dataset_version="1.0.0",
        dataset_sha256=math_corpus_fingerprint(records),
        cases=cases,
        evaluated_at=now,
        expires_at=now + timedelta(days=90),
    )
    assert evidence.score == 1.0
    assert evidence.sample_count == 1
    assert evidence.required_samples == 100
    assert evidence.evaluator_version == "visual-evaluator-v4"
    assert len(evidence.evaluation_config_sha256) == 64
    assert len(evidence.evidence_sha256) == 64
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
    case = EvaluationCase(
        "chart-1", "charts", reference_facts=("axis: x",), predicted_facts=("axis: x",),
        annotation_count=2, image_sha256="c" * 64, adjudicated=True,
    )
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

def _chart_record(*, case_id="chart-1", annotations=None, adjudicator_id="", adjudicated_facts=()):
    return FactAnnotationRecord(
        case_id=case_id,
        profile="charts",
        image_sha256="a" * 64,
        annotations=annotations or (
            FactAnnotation("annotator-a", ("x-axis: month", "peak: July")),
            FactAnnotation("annotator-b", ("x-axis: month", "peak: July")),
        ),
        adjudicator_id=adjudicator_id,
        adjudicated_facts=adjudicated_facts,
    )


def test_fact_cases_require_two_independent_annotators_and_bind_image_digest():
    records = (_chart_record(),)
    cases = build_fact_evaluation_cases(records, {"chart-1": ("x-axis: month", "peak: July")})

    assert len(cases) == 1
    assert cases[0].annotation_count == 2
    assert cases[0].image_sha256 == "a" * 64
    assert cases[0].adjudicated is True
    assert cases[0].reference_facts == ("x-axis: month", "peak: July")


def test_fact_case_disagreement_requires_a_distinct_adjudicator():
    disagreement = _chart_record(
        annotations=(
            FactAnnotation("annotator-a", ("x-axis: month", "peak: July")),
            FactAnnotation("annotator-b", ("x-axis: month", "peak: June")),
        )
    )
    with pytest.raises(ValueError, match="distinct adjudicator"):
        build_fact_evaluation_cases((disagreement,), {"chart-1": ("x-axis: month",)})

    adjudicated = _chart_record(
        annotations=disagreement.annotations,
        adjudicator_id="reviewer-c",
        adjudicated_facts=("x-axis: month", "peak: July"),
    )
    cases = build_fact_evaluation_cases((adjudicated,), {"chart-1": ("x-axis: month", "peak: July")})
    assert cases[0].reference_facts == ("x-axis: month", "peak: July")


def test_fact_case_rejects_reused_annotator_identity_and_missing_prediction():
    repeated = _chart_record(annotations=(
        FactAnnotation("same-person", ("fact",)),
        FactAnnotation("same-person", ("fact",)),
    ))
    with pytest.raises(ValueError, match="annotator IDs must be unique"):
        build_fact_evaluation_cases((repeated,), {"chart-1": ("fact",)})
    with pytest.raises(ValueError, match="exactly one result"):
        build_fact_evaluation_cases((_chart_record(),), {})


def test_fact_case_rejects_invalid_image_digest_and_blank_facts():
    invalid_digest = FactAnnotationRecord(
        "chart-1", "charts", "not-a-digest",
        (FactAnnotation("a", ("fact",)), FactAnnotation("b", ("fact",))),
    )
    with pytest.raises(ValueError, match="image SHA-256"):
        build_fact_evaluation_cases((invalid_digest,), {"chart-1": ("fact",)})
    blank_fact = _chart_record(annotations=(
        FactAnnotation("a", (" ",)),
        FactAnnotation("b", (" ",)),
    ))
    with pytest.raises(ValueError, match="non-blank facts"):
        build_fact_evaluation_cases((blank_fact,), {"chart-1": ("fact",)})


def test_fact_corpus_fingerprint_is_stable_across_record_and_annotator_order():
    first = _chart_record(case_id="chart-a")
    second = _chart_record(case_id="chart-b")
    reversed_first = FactAnnotationRecord(
        case_id=first.case_id,
        profile=first.profile,
        image_sha256=first.image_sha256,
        annotations=tuple(
            FactAnnotation(item.annotator_id, tuple(reversed(item.facts)))
            for item in reversed(first.annotations)
        ),
    )
    assert fact_corpus_fingerprint((first, second)) == fact_corpus_fingerprint((second, reversed_first))


def test_fact_corpus_rejects_duplicate_source_images_as_independent_samples():
    first = _chart_record(case_id="chart-a")
    duplicate = FactAnnotationRecord(
        case_id="chart-b",
        profile="charts",
        image_sha256=first.image_sha256,
        annotations=(
            FactAnnotation("annotator-a", ("x-axis: month",)),
            FactAnnotation("annotator-b", ("x-axis: month",)),
        ),
    )
    with pytest.raises(ValueError, match="reuse the same source image"):
        build_fact_evaluation_cases(
            (first, duplicate),
            {"chart-a": ("x-axis: month",), "chart-b": ("x-axis: month",)},
        )


def test_fact_evidence_rejects_unannotated_cases_even_when_score_is_perfect():
    now = datetime(2026, 12, 19, tzinfo=timezone.utc)
    with pytest.raises(ValueError, match="independently annotated"):
        evaluate_corpus(
            provider_id="openrouter", model_id="provider/model-version",
            profile="charts", dataset_id="reviewed-chart-corpus",
            dataset_version="1.0.0", dataset_sha256="d" * 64,
            cases=(EvaluationCase(
                "chart-1", "charts", reference_facts=("axis: x",), predicted_facts=("axis: x",),
            ),),
            evaluated_at=now, expires_at=now + timedelta(days=90),
        )


def test_fact_adjudicator_cannot_reuse_an_annotator_identity():
    record = _chart_record(adjudicator_id="annotator-a", adjudicated_facts=("x-axis: month", "peak: July"))
    with pytest.raises(ValueError, match="adjudicator must be distinct"):
        build_fact_evaluation_cases((record,), {"chart-1": ("x-axis: month",)})


def test_chart_and_diagram_records_cannot_share_one_corpus():
    chart = _chart_record()
    diagram = FactAnnotationRecord(
        case_id="diagram-1",
        profile="diagrams",
        image_sha256="b" * 64,
        annotations=(
            FactAnnotation("annotator-a", ("A connects to B",)),
            FactAnnotation("annotator-b", ("A connects to B",)),
        ),
    )
    with pytest.raises(ValueError, match="exactly one specialist profile"):
        build_fact_evaluation_cases(
            (chart, diagram),
            {"chart-1": ("x-axis: month", "peak: July"), "diagram-1": ("A connects to B",)},
        )


def test_perfect_fact_score_does_not_qualify_a_small_annotated_corpus():
    now = datetime(2026, 12, 19, tzinfo=timezone.utc)
    records = (_chart_record(),)
    cases = build_fact_evaluation_cases(
        records, {"chart-1": ("x-axis: month", "peak: July")}
    )
    evidence = evaluate_corpus(
        provider_id="openrouter",
        model_id="provider/model-version",
        profile="charts",
        dataset_id="reviewed-chart-corpus",
        dataset_version="1.0.0",
        dataset_sha256=fact_corpus_fingerprint(records),
        cases=cases,
        evaluated_at=now,
        expires_at=now + timedelta(days=90),
    )

    assert evidence.score == 1.0
    assert evidence.sample_count == 1
    assert evidence.required_samples == 75
    assert evidence.qualified is False


def test_qualification_rejects_duplicate_images_even_for_prebuilt_evaluation_cases():
    now = datetime(2026, 12, 19, tzinfo=timezone.utc)
    digest = "f" * 64
    cases = tuple(
        EvaluationCase(
            case_id=f"chart-{index}",
            profile="charts",
            reference_facts=("axis: month",),
            predicted_facts=("axis: month",),
            annotation_count=2,
            image_sha256=digest,
            adjudicated=True,
            corpus_sha256="d" * 64,
        )
        for index in (1, 2)
    )
    with pytest.raises(ValueError, match="must not reuse a source image"):
        evaluate_corpus(
            provider_id="openrouter",
            model_id="provider/model-version",
            profile="charts",
            dataset_id="reviewed-chart-corpus",
            dataset_version="1.0.0",
            dataset_sha256="d" * 64,
            cases=cases,
            evaluated_at=now,
            expires_at=now + timedelta(days=90),
        )


def test_image_digest_is_computed_from_exact_nonempty_bytes():
    assert image_content_sha256(b"image-bytes") == "2c8648d103e3dd7ad87660da0f126a1443b6d21ac1bd3ec000c5e24e2373a90c"
    with pytest.raises(ValueError, match="must not be empty"):
        image_content_sha256(b"")




def _pdf_page_record(*, case_id="pdf-page-1", page=1, annotations=None, adjudicator_id="", adjudicated_spans=()):
    return PdfEquationAnnotationRecord(
        case_id=case_id,
        pdf_sha256="a" * 64,
        page=page,
        page_text_sha256="b" * 64,
        annotations=annotations or (
            PdfEquationAnnotation("reviewer-a", (PdfEquationSpan(page, 10, 20),)),
            PdfEquationAnnotation("reviewer-b", (PdfEquationSpan(page, 10, 20),)),
        ),
        adjudicator_id=adjudicator_id,
        adjudicated_spans=adjudicated_spans,
    )


def test_pdf_equation_candidate_evaluation_reports_exact_micro_precision_recall_and_f1():
    records = (
        _pdf_page_record(),
        _pdf_page_record(
            case_id="pdf-hard-negative",
            page=2,
            annotations=(
                PdfEquationAnnotation("reviewer-a", ()),
                PdfEquationAnnotation("reviewer-b", ()),
            ),
        ),
        _pdf_page_record(
            case_id="pdf-page-3",
            page=3,
            annotations=(
                PdfEquationAnnotation("reviewer-a", (PdfEquationSpan(3, 5, 12), PdfEquationSpan(3, 30, 40))),
                PdfEquationAnnotation("reviewer-b", (PdfEquationSpan(3, 5, 12), PdfEquationSpan(3, 30, 40))),
            ),
        ),
    )
    metrics = evaluate_pdf_equation_candidates(records, {
        "pdf-page-1": (PdfEquationSpan(1, 10, 20), PdfEquationSpan(1, 25, 29)),
        "pdf-hard-negative": (PdfEquationSpan(2, 1, 8),),
        "pdf-page-3": (PdfEquationSpan(3, 5, 12),),
    })

    assert (metrics.true_positive, metrics.false_positive, metrics.false_negative) == (2, 2, 1)
    assert metrics.precision == pytest.approx(0.5)
    assert metrics.recall == pytest.approx(2 / 3)
    assert metrics.f1 == pytest.approx(4 / 7)
    assert metrics.page_count == 3
    assert metrics.labeled_equation_count == 3
    assert metrics.predicted_candidate_count == 4
    assert len(metrics.corpus_sha256) == 64


def test_pdf_equation_corpus_rejects_duplicate_source_pages():
    first = _pdf_page_record(case_id="pdf-page-a")
    duplicate = _pdf_page_record(case_id="pdf-page-b")
    with pytest.raises(ValueError, match="must not reuse the same source PDF page"):
        evaluate_pdf_equation_candidates(
            (first, duplicate),
            {"pdf-page-a": (PdfEquationSpan(1, 10, 20),), "pdf-page-b": (PdfEquationSpan(1, 10, 20),)},
        )


def test_pdf_equation_annotations_require_adjudication_when_reviewers_disagree():
    record = _pdf_page_record(annotations=(
        PdfEquationAnnotation("reviewer-a", (PdfEquationSpan(1, 10, 20),)),
        PdfEquationAnnotation("reviewer-b", (PdfEquationSpan(1, 11, 20),)),
    ))
    with pytest.raises(ValueError, match="distinct adjudicator"):
        evaluate_pdf_equation_candidates((record,), {"pdf-page-1": (PdfEquationSpan(1, 10, 20),)})

    adjudicated = _pdf_page_record(
        annotations=record.annotations,
        adjudicator_id="reviewer-c",
        adjudicated_spans=(PdfEquationSpan(1, 10, 20),),
    )
    metrics = evaluate_pdf_equation_candidates(
        (adjudicated,), {"pdf-page-1": (PdfEquationSpan(1, 10, 20),)}
    )
    assert metrics.f1 == 1.0


def test_pdf_equation_evaluator_rejects_bad_provenance_ranges_and_missing_predictions():
    with pytest.raises(ValueError, match="source PDF SHA-256"):
        bad_digest = PdfEquationAnnotationRecord(
            "bad", "not-a-digest", 1, "b" * 64,
            (PdfEquationAnnotation("a", ()), PdfEquationAnnotation("b", ())),
        )
        evaluate_pdf_equation_candidates((bad_digest,), {"bad": ()})

    with pytest.raises(ValueError, match="exactly one result"):
        evaluate_pdf_equation_candidates((_pdf_page_record(),), {})

    with pytest.raises(ValueError, match="match its page"):
        evaluate_pdf_equation_candidates(
            (_pdf_page_record(),),
            {"pdf-page-1": (PdfEquationSpan(2, 10, 20),)},
        )


def test_pdf_equation_empty_predictions_and_empty_gold_have_defined_metrics():
    record = _pdf_page_record(
        annotations=(
            PdfEquationAnnotation("reviewer-a", ()),
            PdfEquationAnnotation("reviewer-b", ()),
        )
    )
    metrics = evaluate_pdf_equation_candidates((record,), {"pdf-page-1": ()})
    assert metrics.true_positive == metrics.false_positive == metrics.false_negative == 0
    assert metrics.precision == metrics.recall == metrics.f1 == 1.0


def _math_record(
    *,
    case_id="math-1",
    profile="mathematical_equations",
    annotations=None,
    adjudicator_id="",
    adjudicated_transcription="",
    content_tags=("algebra", "fractions", "superscripts_subscripts"),
):
    return MathAnnotationRecord(
        case_id=case_id,
        profile=profile,
        image_sha256=hashlib.sha256(case_id.encode("utf-8")).hexdigest(),
        annotations=annotations or (
            MathAnnotation("reviewer-a", r"\frac{x^2}{2}=y"),
            MathAnnotation("reviewer-b", r"\frac{x^2}{2}=y"),
        ),
        adjudicator_id=adjudicator_id,
        adjudicated_transcription=adjudicated_transcription,
        content_tags=content_tags,
    )


def test_math_corpus_rejects_duplicate_source_images_as_independent_samples():
    first = _math_record(case_id="math-a")
    duplicate = MathAnnotationRecord(
        case_id="math-b",
        profile="mathematical_equations",
        image_sha256=first.image_sha256,
        annotations=(
            MathAnnotation("reviewer-a", r"x+y=z"),
            MathAnnotation("reviewer-b", r"x+y=z"),
        ),
        content_tags=("algebra",),
    )
    with pytest.raises(ValueError, match="reuse the same source image"):
        build_math_evaluation_cases(
            (first, duplicate),
            {"math-a": r"\\frac{x^2}{2}=y", "math-b": r"x+y=z"},
        )


def test_math_corpus_requires_two_image_bound_annotators_and_exact_predictions():
    records = (_math_record(),)
    cases = build_math_evaluation_cases(records, {"math-1": r"\frac{x^2}{2}=y"})
    assert cases[0].annotation_count == 2
    assert cases[0].image_sha256 == hashlib.sha256("math-1".encode("utf-8")).hexdigest()
    assert cases[0].adjudicated is True
    assert score_case(cases[0]) == 1.0
    with pytest.raises(ValueError, match="exactly one result"):
        build_math_evaluation_cases(records, {})


def test_math_corpus_keeps_printed_and_handwritten_profiles_separate():
    with pytest.raises(ValueError, match="exactly one supported specialist profile"):
        build_math_evaluation_cases(
            (_math_record(), _math_record(case_id="handwritten-1", profile="handwritten_mathematics")),
            {"math-1": "x", "handwritten-1": "x"},
        )
    handwritten = (_math_record(profile="handwritten_mathematics"),)
    cases = build_math_evaluation_cases(handwritten, {"math-1": r"\frac{x^2}{2}=y"})
    assert cases[0].profile == "handwritten_mathematics"


def test_math_disagreement_requires_distinct_adjudicator_and_final_transcription():
    disputed = _math_record(annotations=(
        MathAnnotation("reviewer-a", r"\frac{x}{2}"),
        MathAnnotation("reviewer-b", r"\frac{x}{3}"),
    ))
    with pytest.raises(ValueError, match="distinct adjudicator"):
        build_math_evaluation_cases((disputed,), {"math-1": r"\frac{x}{2}"})
    adjudicated = _math_record(
        annotations=disputed.annotations,
        adjudicator_id="reviewer-c",
        adjudicated_transcription=r"\frac{x}{2}",
    )
    cases = build_math_evaluation_cases((adjudicated,), {"math-1": r"\frac{x}{2}"})
    assert score_case(cases[0]) == 1.0


def test_math_content_tags_are_required_supported_and_unique():
    predictions = {"math-1": r"\\frac{x^2}{2}=y"}
    with pytest.raises(ValueError, match="requires supported math content category tags"):
        build_math_evaluation_cases((_math_record(content_tags=()),), predictions)
    with pytest.raises(ValueError, match="requires supported math content category tags"):
        build_math_evaluation_cases((_math_record(content_tags=("unknown",)),), predictions)
    with pytest.raises(ValueError, match="category tags must be unique"):
        build_math_evaluation_cases((_math_record(content_tags=("algebra", "algebra")),), predictions)


def test_math_qualification_requires_minimum_coverage_for_every_content_category():
    now = datetime(2026, 12, 20, tzinfo=timezone.utc)
    records = tuple(
        _math_record(case_id=f"math-{index:03d}", content_tags=("algebra",))
        for index in range(100)
    )
    cases = build_math_evaluation_cases(
        records, {record.case_id: r"\frac{x^2}{2}=y" for record in records}
    )
    evidence = evaluate_corpus(
        provider_id="openrouter", model_id="provider/model-version",
        profile="mathematical_equations", dataset_id="reviewed-math-corpus",
        dataset_version="1.0.0", dataset_sha256=math_corpus_fingerprint(records),
        cases=cases, evaluated_at=now, expires_at=now + timedelta(days=90),
    )
    assert evidence.score == 1.0
    assert evidence.category_coverage_met is False
    assert evidence.qualified is False


def test_math_content_tags_are_bound_to_corpus_fingerprint_and_case():
    original = _math_record(content_tags=("algebra", "fractions"))
    reordered = _math_record(content_tags=("fractions", "algebra"))
    changed = _math_record(content_tags=("algebra", "radicals"))
    assert math_corpus_fingerprint((original,)) == math_corpus_fingerprint((reordered,))
    assert math_corpus_fingerprint((original,)) != math_corpus_fingerprint((changed,))
    cases = build_math_evaluation_cases((original,), {"math-1": r"\\frac{x^2}{2}=y"})
    assert cases[0].content_tags == ("algebra", "fractions")


def test_math_annotations_reject_duplicate_reviewers_blank_labels_and_bad_digests():
    duplicate = _math_record(annotations=(
        MathAnnotation("same", "x=1"), MathAnnotation("same", "x=1")
    ))
    with pytest.raises(ValueError, match="annotator IDs must be unique"):
        build_math_evaluation_cases((duplicate,), {"math-1": "x=1"})
    blank = _math_record(annotations=(
        MathAnnotation("a", " "), MathAnnotation("b", " ")
    ))
    with pytest.raises(ValueError, match="non-blank transcriptions"):
        build_math_evaluation_cases((blank,), {"math-1": "x=1"})
    invalid_digest = MathAnnotationRecord(
        "math-1", "mathematical_equations", "invalid",
        (MathAnnotation("a", "x=1"), MathAnnotation("b", "x=1")),
        content_tags=("algebra",),
    )
    with pytest.raises(ValueError, match="image SHA-256"):
        build_math_evaluation_cases((invalid_digest,), {"math-1": "x=1"})


def test_math_corpus_fingerprint_is_stable_and_binds_labels_and_profile():
    first = _math_record()
    reordered = _math_record(annotations=tuple(reversed(first.annotations)))
    assert math_corpus_fingerprint((first,)) == math_corpus_fingerprint((reordered,))
    different = _math_record(profile="handwritten_mathematics")
    assert math_corpus_fingerprint((first,)) != math_corpus_fingerprint((different,))


def test_math_model_qualification_rejects_unannotated_perfect_predictions():
    now = datetime(2026, 12, 19, tzinfo=timezone.utc)
    with pytest.raises(ValueError, match="image-bound, independently annotated"):
        evaluate_corpus(
            provider_id="openrouter",
            model_id="provider/model-version",
            profile="mathematical_equations",
            dataset_id="unreviewed",
            dataset_version="1",
            dataset_sha256="f" * 64,
            cases=(EvaluationCase(
                "unreviewed", "mathematical_equations",
                reference_text="x=1", predicted_text="x=1",
                content_tags=("algebra",),
            ),),
            evaluated_at=now,
            expires_at=now + timedelta(days=90),
        )



def test_fact_scoring_counts_duplicate_predictions_as_false_positives():
    case = EvaluationCase(
        case_id="chart-duplicate",
        profile="charts",
        reference_facts=("x-axis: month", "peak: July"),
        predicted_facts=("x-axis: month", "peak: July", "peak: July"),
    )
    assert score_case(case) == pytest.approx(0.8)


def test_fact_scoring_does_not_discard_blank_prediction_items():
    case = EvaluationCase(
        case_id="diagram-blank",
        profile="diagrams",
        reference_facts=("A connects to B",),
        predicted_facts=("A connects to B", " "),
    )
    assert score_case(case) == pytest.approx(2 / 3)


def _region_chart_record(*, annotations=None, adjudicator_id="", adjudicated_facts=()):
    return RegionFactAnnotationRecord(
        case_id="region-chart-1", profile="charts", image_sha256="a" * 64,
        annotations=annotations or (
            RegionFactAnnotation("reviewer-a", (
                RegionFact("July is the peak", "observation", VisualRegion(0.2, 0.1, 0.8, 0.9)),
                RegionFact("growth accelerates after June", "interpretation", VisualRegion(0.5, 0.2, 0.8, 0.8)),
            )),
            RegionFactAnnotation("reviewer-b", (
                RegionFact("July is the peak", "observation", VisualRegion(0.2, 0.1, 0.8, 0.9)),
                RegionFact("growth accelerates after June", "interpretation", VisualRegion(0.5, 0.2, 0.8, 0.8)),
            )),
        ), adjudicator_id=adjudicator_id, adjudicated_facts=adjudicated_facts,
    )


def test_region_fact_corpus_binds_claims_to_regions_and_distinguishes_inference():
    record = _region_chart_record()
    facts = (
        "interpretation|growth accelerates after june|0.50000000|0.20000000|0.80000000|0.80000000",
        "observation|july is the peak|0.20000000|0.10000000|0.80000000|0.90000000",
    )
    cases = build_region_fact_evaluation_cases((record,), {"region-chart-1": facts})
    assert cases[0].reference_facts == facts
    assert cases[0].annotation_count == 2
    assert cases[0].image_sha256 == "a" * 64
    assert score_case(cases[0]) == 1.0


def test_region_fact_corpus_requires_adjudication_for_disagreement():
    disputed = _region_chart_record(annotations=(
        RegionFactAnnotation("reviewer-a", (RegionFact("peak in July", "observation", VisualRegion(0.1, 0.1, 0.4, 0.4)),)),
        RegionFactAnnotation("reviewer-b", (RegionFact("peak in June", "observation", VisualRegion(0.1, 0.1, 0.4, 0.4)),)),
    ))
    with pytest.raises(ValueError, match="distinct adjudicator"):
        build_region_fact_evaluation_cases((disputed,), {"region-chart-1": ("prediction",)})
    final = RegionFact("peak in July", "observation", VisualRegion(0.1, 0.1, 0.4, 0.4))
    adjudicated = _region_chart_record(annotations=disputed.annotations, adjudicator_id="reviewer-c", adjudicated_facts=(final,))
    cases = build_region_fact_evaluation_cases((adjudicated,), {"region-chart-1": ("prediction",)})
    assert cases[0].reference_facts == ("observation|peak in july|0.10000000|0.10000000|0.40000000|0.40000000",)


def test_region_fact_corpus_rejects_duplicate_source_images():
    first = _region_chart_record()
    duplicate = RegionFactAnnotationRecord(
        case_id="region-chart-duplicate",
        profile="charts",
        image_sha256=first.image_sha256,
        annotations=first.annotations,
    )
    with pytest.raises(ValueError, match="reuse the same source image"):
        build_region_fact_evaluation_cases(
            (first, duplicate),
            {"region-chart-1": ("claim",), "region-chart-duplicate": ("claim",)},
        )


@pytest.mark.parametrize("coords", [(-0.1, 0.1, 0.5, 0.5), (0.1, 0.1, 1.1, 0.5), (0.5, 0.1, 0.4, 0.8), (0.1, 0.5, 0.8, 0.5)])
def test_visual_region_rejects_out_of_bounds_or_empty_boxes(coords):
    with pytest.raises(ValueError):
        VisualRegion(*coords)


def test_region_fact_corpus_rejects_blank_text_and_requires_region_provenance():
    blank = RegionFact(" ", "observation", VisualRegion(0.1, 0.1, 0.5, 0.5))
    record = _region_chart_record(annotations=(
        RegionFactAnnotation("reviewer-a", (blank,)),
        RegionFactAnnotation("reviewer-b", (blank,)),
    ))
    with pytest.raises(ValueError, match="non-blank text"):
        build_region_fact_evaluation_cases((record,), {"region-chart-1": ("claim",)})



def test_region_fact_fingerprint_binds_region_and_annotation_provenance():
    original = _region_chart_record()
    reordered = _region_chart_record(annotations=tuple(reversed(original.annotations)))
    assert region_fact_corpus_fingerprint((original,)) == region_fact_corpus_fingerprint((reordered,))
    changed_region = RegionFact("July is the peak", "observation", VisualRegion(0.25, 0.1, 0.8, 0.9))
    changed = _region_chart_record(annotations=(
        RegionFactAnnotation("reviewer-a", (changed_region,)),
        RegionFactAnnotation("reviewer-b", (changed_region,)),
    ))
    assert region_fact_corpus_fingerprint((original,)) != region_fact_corpus_fingerprint((changed,))



def test_evidence_fingerprint_binds_exact_provider_model_profile_and_predictions():
    now = datetime(2026, 12, 20, tzinfo=timezone.utc)
    records = (_math_record(),)
    exact_cases = build_math_evaluation_cases(records, {"math-1": r"\\frac{x^2}{2}=y"})
    changed_prediction = build_math_evaluation_cases(records, {"math-1": r"\\frac{x^2}{3}=y"})

    def evaluate(*, provider="openrouter", model="provider/model-version", cases=exact_cases):
        return evaluate_corpus(
            provider_id=provider, model_id=model, profile="mathematical_equations",
            dataset_id="reviewed-math-corpus", dataset_version="1.0.0",
            dataset_sha256=math_corpus_fingerprint(records), cases=cases,
            evaluated_at=now, expires_at=now + timedelta(days=90),
        )

    baseline = evaluate()
    assert evaluate(provider="another-provider").evidence_sha256 != baseline.evidence_sha256
    assert evaluate(model="provider/other-model").evidence_sha256 != baseline.evidence_sha256
    assert evaluate(cases=changed_prediction).evidence_sha256 != baseline.evidence_sha256
    assert evaluate(cases=changed_prediction).evaluation_config_sha256 == baseline.evaluation_config_sha256


@pytest.mark.parametrize("field,value", [
    ("image_sha256", None),
    ("annotation_count", True),
    ("reference_facts", ["not", "a", "tuple"]),
    ("adjudicated", 1),
])
def test_qualification_rejects_malformed_prebuilt_case_provenance(field, value):
    from dataclasses import replace

    now = datetime(2026, 12, 20, tzinfo=timezone.utc)
    records = (_math_record(),)
    cases = build_math_evaluation_cases(records, {"math-1": r"\\frac{x^2}{2}=y"})
    malformed = replace(cases[0], **{field: value})
    with pytest.raises(ValueError, match="malformed or untyped provenance"):
        evaluate_corpus(
            provider_id="openrouter", model_id="provider/model-version",
            profile="mathematical_equations", dataset_id="reviewed-math-corpus",
            dataset_version="1.0.0", dataset_sha256=math_corpus_fingerprint(records),
            cases=(malformed,), evaluated_at=now, expires_at=now + timedelta(days=90),
        )


def test_qualification_rejects_dataset_fingerprint_not_bound_to_cases():
    now = datetime(2026, 12, 20, tzinfo=timezone.utc)
    records = (_math_record(),)
    cases = build_math_evaluation_cases(records, {"math-1": r"\\frac{x^2}{2}=y"})
    with pytest.raises(ValueError, match="exact supplied corpus fingerprint"):
        evaluate_corpus(
            provider_id="openrouter", model_id="provider/model-version",
            profile="mathematical_equations", dataset_id="reviewed-math-corpus",
            dataset_version="1.0.0", dataset_sha256="f" * 64, cases=cases,
            evaluated_at=now, expires_at=now + timedelta(days=90),
        )


def test_evidence_currentness_requires_exact_identity_and_unexpired_qualified_record():
    now = datetime(2026, 12, 20, tzinfo=timezone.utc)
    records = tuple(
        _math_record(
            case_id=f"math-{index:03d}",
            content_tags=tuple(sorted(MATH_CONTENT_CATEGORIES)),
        )
        for index in range(100)
    )
    expected = r"\frac{x^2}{2}=y"
    cases = build_math_evaluation_cases(records, {record.case_id: expected for record in records})
    evidence = evaluate_corpus(
        provider_id="openrouter", model_id="provider/model-version",
        profile="mathematical_equations", dataset_id="reviewed-math-corpus",
        dataset_version="1.0.0", dataset_sha256=math_corpus_fingerprint(records),
        cases=cases, evaluated_at=now - timedelta(days=1), expires_at=now + timedelta(days=89),
    )
    assert evidence.qualified is True
    assert evidence.category_coverage_met is True
    assert dict(evidence.category_counts) == {category: 100 for category in MATH_CONTENT_CATEGORIES}
    identity = {
        "provider_id": "openrouter", "model_id": "provider/model-version",
        "profile": "mathematical_equations", "dataset_sha256": math_corpus_fingerprint(records),
        "now": now,
    }
    assert evidence_matches_request(evidence, **identity) is True
    assert evidence_matches_request(evidence, **{**identity, "provider_id": "other-provider"}) is False
    assert evidence_matches_request(evidence, **{**identity, "model_id": "provider/other-model"}) is False
    assert evidence_matches_request(evidence, **{**identity, "profile": "handwritten_mathematics"}) is False
    assert evidence_matches_request(evidence, **{**identity, "dataset_sha256": "0" * 64}) is False
    assert evidence_matches_request(evidence, **{**identity, "now": now + timedelta(days=90)}) is False
    assert evidence_matches_request(evidence, **{**identity, "now": now - timedelta(days=2)}) is False


@pytest.mark.parametrize("tamper", [
    "sample_count", "score", "required_samples", "fractional_required_samples",
    "boolean_required_samples", "required_score", "category_coverage", "category_counts", "duplicate_category", "qualified_flag",
    "malformed_score", "malformed_digest", "expires_before_evaluation",
])
def test_evidence_currentness_rejects_structurally_unqualified_or_tampered_records(tamper):
    from dataclasses import replace

    now = datetime(2026, 12, 20, tzinfo=timezone.utc)
    records = tuple(
        _math_record(
            case_id=f"math-{index:03d}",
            content_tags=tuple(sorted(MATH_CONTENT_CATEGORIES)),
        )
        for index in range(100)
    )
    expected = r"\frac{x^2}{2}=y"
    cases = build_math_evaluation_cases(records, {record.case_id: expected for record in records})
    evidence = evaluate_corpus(
        provider_id="openrouter", model_id="provider/model-version",
        profile="mathematical_equations", dataset_id="reviewed-math-corpus",
        dataset_version="1.0.0", dataset_sha256=math_corpus_fingerprint(records),
        cases=cases, evaluated_at=now - timedelta(days=1), expires_at=now + timedelta(days=89),
    )
    changes = {
        "sample_count": {"sample_count": 1},
        "score": {"score": 0.0},
        "required_samples": {"required_samples": 1},
        "fractional_required_samples": {"required_samples": 100.0},
        "boolean_required_samples": {"required_samples": True},
        "required_score": {"required_score": 0.0},
        "category_coverage": {"category_coverage_met": False},
        "category_counts": {"category_counts": (("algebra", 1),)},
        "duplicate_category": {"category_counts": evidence.category_counts + (evidence.category_counts[0],)},
        "qualified_flag": {"qualified": 1},
        "malformed_score": {"score": "1.0"},
        "malformed_digest": {"dataset_sha256": None},
        "expires_before_evaluation": {"expires_at": (now - timedelta(days=2)).isoformat()},
    }
    tampered = replace(evidence, **changes[tamper])
    assert evidence_matches_request(
        tampered,
        provider_id="openrouter",
        model_id="provider/model-version",
        profile="mathematical_equations",
        dataset_sha256=math_corpus_fingerprint(records),
        now=now,
    ) is False


@pytest.mark.parametrize("profile", [
    "handwritten_notes", "charts_and_diagrams", "engineering_drawing", "visually_rich_screenshot",
])
def test_profiles_without_dedicated_image_annotation_contract_cannot_qualify(profile):
    now = datetime(2026, 12, 20, tzinfo=timezone.utc)
    case = EvaluationCase(
        case_id="unqualified-profile", profile=profile,
        reference_text="visible content", predicted_text="visible content",
        reference_facts=("visible fact",), predicted_facts=("visible fact",),
        annotation_count=2, image_sha256="a" * 64, adjudicated=True,
        corpus_sha256="b" * 64,
    )
    with pytest.raises(ValueError, match="no dedicated independently annotated image-corpus contract"):
        evaluate_corpus(
            provider_id="openrouter", model_id="provider/model-version", profile=profile,
            dataset_id="synthetic", dataset_version="1", dataset_sha256="b" * 64,
            cases=(case,), evaluated_at=now, expires_at=now + timedelta(days=90),
        )


@pytest.mark.parametrize("kind", ["facts", "regions", "math"])
def test_annotation_provenance_rejects_case_and_whitespace_aliases(kind):
    if kind == "facts":
        record = _chart_record(annotations=(
            FactAnnotation("Reviewer-A", ("x-axis: month",)),
            FactAnnotation(" reviewer-a ", ("x-axis: month",)),
        ))
        with pytest.raises(ValueError, match="annotator IDs must be unique"):
            build_fact_evaluation_cases((record,), {"chart-1": ("x-axis: month",)})
    elif kind == "regions":
        fact = RegionFact("Peak is July", "observation", VisualRegion(0.1, 0.1, 0.8, 0.8))
        record = _region_chart_record(annotations=(
            RegionFactAnnotation("Reviewer-A", (fact,)),
            RegionFactAnnotation(" reviewer-a ", (fact,)),
        ))
        with pytest.raises(ValueError, match="annotator IDs must be unique"):
            build_region_fact_evaluation_cases((record,), {"region-chart-1": ("observation|peak is july|0.10000000|0.10000000|0.80000000|0.80000000",)})
    else:
        record = _math_record(annotations=(
            MathAnnotation("Reviewer-A", "x=1"),
            MathAnnotation(" reviewer-a ", "x=1"),
        ))
        with pytest.raises(ValueError, match="annotator IDs must be unique"):
            build_math_evaluation_cases((record,), {"math-1": "x=1"})


@pytest.mark.parametrize("kind", ["facts", "regions", "math"])
def test_adjudicator_must_be_distinct_even_when_annotations_are_unanimous(kind):
    if kind == "facts":
        record = _chart_record(adjudicator_id=" ANNOTATOR-A ")
        with pytest.raises(ValueError, match="adjudicator must be distinct"):
            build_fact_evaluation_cases((record,), {"chart-1": ("x-axis: month", "peak: July")})
    elif kind == "regions":
        record = _region_chart_record(adjudicator_id=" REVIEWER-A ")
        with pytest.raises(ValueError, match="adjudicator must be distinct"):
            build_region_fact_evaluation_cases((record,), {"region-chart-1": ("observation|july is the peak|0.20000000|0.10000000|0.80000000|0.90000000", "interpretation|growth accelerates after june|0.50000000|0.20000000|0.80000000|0.80000000")})
    else:
        record = _math_record(adjudicator_id=" REVIEWER-A ")
        with pytest.raises(ValueError, match="adjudicator must be distinct"):
            build_math_evaluation_cases((record,), {"math-1": r"\frac{x^2}{2}=y"})


@pytest.mark.parametrize("field,value", [
    ("provider_id", None),
    ("model_id", 7),
    ("dataset_id", []),
    ("dataset_version", None),
    ("dataset_sha256", None),
    ("profile", None),
    ("evaluated_at", None),
    ("expires_at", "2026-12-21T00:00:00Z"),
    ("cases", []),
])
def test_evaluation_rejects_malformed_request_metadata(field, value):
    from datetime import datetime, timedelta, timezone

    now = datetime(2026, 12, 20, tzinfo=timezone.utc)
    records = (_math_record(),)
    cases = build_math_evaluation_cases(records, {"math-1": r"\\frac{x^2}{2}=y"})
    request = {
        "provider_id": "openrouter",
        "model_id": "provider/model-version",
        "profile": "mathematical_equations",
        "dataset_id": "reviewed-math-corpus",
        "dataset_version": "1.0.0",
        "dataset_sha256": math_corpus_fingerprint(records),
        "cases": cases,
        "evaluated_at": now,
        "expires_at": now + timedelta(days=90),
    }
    request[field] = value
    with pytest.raises(ValueError):
        evaluate_corpus(**request)


@pytest.mark.parametrize("field,value", [
    ("provider_id", None),
    ("model_id", 7),
    ("profile", None),
    ("dataset_sha256", None),
    ("now", None),
    ("now", "2026-12-20T00:00:00Z"),
])
def test_evidence_currentness_rejects_malformed_request_identity(field, value):
    now = datetime(2026, 12, 20, tzinfo=timezone.utc)
    records = tuple(
        _math_record(
            case_id=f"math-{index:03d}",
            content_tags=tuple(sorted(MATH_CONTENT_CATEGORIES)),
        )
        for index in range(100)
    )
    cases = build_math_evaluation_cases(records, {record.case_id: r"\\frac{x^2}{2}=y" for record in records})
    evidence = evaluate_corpus(
        provider_id="openrouter", model_id="provider/model-version",
        profile="mathematical_equations", dataset_id="reviewed-math-corpus",
        dataset_version="1.0.0", dataset_sha256=math_corpus_fingerprint(records),
        cases=cases, evaluated_at=now, expires_at=now + timedelta(days=90),
    )
    request = {
        "provider_id": "openrouter",
        "model_id": "provider/model-version",
        "profile": "mathematical_equations",
        "dataset_sha256": math_corpus_fingerprint(records),
        "now": now,
    }
    request[field] = value
    assert evidence_matches_request(evidence, **request) is False


@pytest.mark.parametrize("annotations", [
    (
        PdfEquationAnnotation("Reviewer-A", ()),
        PdfEquationAnnotation(" reviewer-a ", ()),
    ),
    (
        PdfEquationAnnotation("Reviewer-A", ()),
        PdfEquationAnnotation("reviewer-b", ()),
    ),
])
def test_pdf_equation_rejects_reviewer_identity_aliases_and_adjudicator_reuse(annotations):
    record = _pdf_page_record(
        annotations=annotations,
        adjudicator_id=" REVIEWER-A ",
        adjudicated_spans=(),
    )
    with pytest.raises(ValueError, match="annotator IDs must be unique|adjudicator must be distinct"):
        evaluate_pdf_equation_candidates((record,), {"pdf-page-1": ()})


@pytest.mark.parametrize("record,predictions", [
    (None, {}),
    (_pdf_page_record(page=True), {"pdf-page-1": ()}),
    (_pdf_page_record(annotations=(PdfEquationAnnotation("reviewer-a", ()),)), {"pdf-page-1": ()}),
    (_pdf_page_record(), {"pdf-page-1": [PdfEquationSpan(1, 10, 20)]}),
    (_pdf_page_record(), {"pdf-page-1": (object(),)}),
])
def test_pdf_equation_evaluator_rejects_malformed_prebuilt_provenance(record, predictions):
    with pytest.raises(ValueError, match="malformed or untyped|validated page spans"):
        evaluate_pdf_equation_candidates((record,), predictions)


def test_pdf_equation_evaluator_rejects_non_tuple_records_and_non_mapping_predictions():
    with pytest.raises(ValueError, match="non-empty tuple"):
        evaluate_pdf_equation_candidates([_pdf_page_record()], {"pdf-page-1": ()})
    with pytest.raises(ValueError, match="case-ID mapping"):
        evaluate_pdf_equation_candidates((_pdf_page_record(),), [])


def test_pdf_equation_evaluator_rejects_boolean_span_coordinates():
    malformed = PdfEquationSpan(True, 10, 20)
    record = _pdf_page_record(
        annotations=(
            PdfEquationAnnotation("reviewer-a", (malformed,)),
            PdfEquationAnnotation("reviewer-b", (malformed,)),
        )
    )
    with pytest.raises(ValueError, match="malformed or untyped provenance"):
        evaluate_pdf_equation_candidates((record,), {"pdf-page-1": (malformed,)})
