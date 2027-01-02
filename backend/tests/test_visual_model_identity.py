import pytest
from fastapi import HTTPException

from irminsul_backend.visual import _validate_returned_model_identity


def test_specialist_response_must_attest_exact_requested_model_id():
    _validate_returned_model_identity(
        "google/gemini-4-hydrogen",
        "google/gemini-4-hydrogen",
        specialist=True,
    )


@pytest.mark.parametrize("returned_model", [None, "", "google/another-model"])
def test_specialist_response_rejects_missing_or_different_model_id(returned_model):
    with pytest.raises(HTTPException) as error:
        _validate_returned_model_identity(
            "google/gemini-4-hydrogen",
            returned_model,
            specialist=True,
        )
    assert error.value.status_code == 502
    assert "identity did not match" in error.value.detail


def test_general_document_response_does_not_claim_specialist_qualification():
    _validate_returned_model_identity(
        "google/gemini-4-hydrogen",
        "google/another-model",
        specialist=False,
    )
