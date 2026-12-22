# Offline visual specialist qualification

The registrar is intentionally offline. It does not call OpenRouter, download source images, create labels, or infer model identity from a provider family. The operator supplies a reviewed annotation corpus and predictions produced by one exact model ID.

## Printed or handwritten mathematics corpus

The annotation file is a JSON array. Each sample must have a unique case ID, a SHA-256 digest of the exact source image, two or more independent reviewer annotations, and one or more supported math content tags. If reviewers disagree, provide a distinct adjudicator ID and final transcription.

    [
      {
        "case_id": "sample-0001",
        "profile": "mathematical_equations",
        "image_sha256": "64-character-lowercase-sha256",
        "annotations": [
          {"annotator_id": "reviewer-a", "transcription": "\\frac{x^2}{2}=y"},
          {"annotator_id": "reviewer-b", "transcription": "\\frac{x^2}{2}=y"}
        ],
        "adjudicator_id": "",
        "adjudicated_transcription": "",
        "content_tags": ["algebra", "fractions"]
      }
    ]

Supported math tags are defined by visual_evaluation.MATH_CONTENT_CATEGORIES. Each of the 17 categories must appear in at least five reviewed samples. A corpus release must contain at least 100 unique source images and one profile only.

The predictions file is a JSON object mapping every exact case_id to that model's transcription. It must contain exactly one prediction per source sample. Keep printed and handwritten runs separate.

## Evaluate, then explicitly register

Run from the backend/ directory. The default command is a non-mutating dry run and does not require the encryption key:

    python scripts/register_visual_model_qualification.py \
      --model google/gemini-4-hydrogen \
      --profile mathematical_equations \
      --dataset-id printed-math-reviewed \
      --dataset-version 1.0.0 \
      --annotations /secure/corpus/printed-math.json \
      --predictions /secure/results/gemini-4-hydrogen-printed.json

The command rebuilds evaluation cases from the annotation records, computes the corpus fingerprint, and runs the canonical v4 scorer. The initial gates are at least 100 samples, a score of 0.97 for printed equations or 0.94 for handwritten mathematics, and at least five samples in every math category. A qualified dry run is not runtime authorization.

To persist a passing result, add --register and --database, and configure IRMINSUL_ENCRYPTION_KEY:

    python scripts/register_visual_model_qualification.py \
      --database data/irminsul.db \
      --model google/gemini-4-hydrogen \
      --profile mathematical_equations \
      --dataset-id printed-math-reviewed \
      --dataset-version 1.0.0 \
      --annotations /secure/corpus/printed-math.json \
      --predictions /secure/results/gemini-4-hydrogen-printed.json \
      --expires-days 90 \
      --register

A failed dry run changes nothing. A complete, independently adjudicated failed run with --register revokes prior approval for that exact model/profile; an undersized or category-incomplete corpus does not. There is no HTTP endpoint for registering evidence. Runtime eligibility can also be revoked by the local revoke_visual_model_qualification operator function. The authenticated capability endpoint is read-only.

Do not use synthetic fixtures, generated labels, copied predictions from another model, or unreviewed public datasets to qualify a specialist. Preserve the original source images and annotation records under their applicable license/consent controls; this workflow stores only hashes and encrypted evaluation evidence in the backend database.
