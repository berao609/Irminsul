from __future__ import annotations

import base64
import binascii
import json
import re
from typing import Literal

import httpx
from fastapi import HTTPException
from pydantic import BaseModel, Field, field_validator, model_validator

OPENROUTER_PROVIDER_ID = "openrouter"
OPENROUTER_ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"
SUPPORTED_VISUAL_MODELS = {"google/gemini-4-hydrogen", "anthropic/claude-opus-4.8"}
MAX_IMAGE_BYTES = 4 * 1024 * 1024
MAX_IMAGE_PIXELS = 12_000_000
MAX_VISUAL_PAGES = 3
MAX_TOTAL_IMAGE_BYTES = 8 * 1024 * 1024
MAX_OUTPUT_CHARS = 4_000
MAX_RESPONSE_BYTES = 64 * 1024
MAX_TASK_CHARS = 2_000
CONSENT_MAX_AGE_SECONDS = 5 * 60

# Specialist profiles stay disabled until each exact model has passed its own evaluation corpus.
SPECIALIST_PROFILE_MODELS: dict[str, set[str]] = {
    "mathematical_equations": set(),
    "handwritten_mathematics": set(),
    "charts": set(),
    "diagrams": set(),
    "charts_and_diagrams": set(),
    "engineering_drawing": set(),
    "handwritten_notes": set(),
    "visually_rich_screenshot": set(),
}
PROFILE_INSTRUCTIONS = {
    "mathematical_equations": (
        "Transcribe mathematical expressions into LaTeX. Preserve equation order and visible "
        "symbols. Mark uncertain symbols with an explicit uncertainty note; never silently guess."
    ),
    "handwritten_mathematics": (
        "Transcribe handwritten mathematical expressions into LaTeX. Preserve line and equation "
        "order. Distinguish uncertain glyphs and never silently normalize ambiguous notation."
    ),
    "charts": (
        "Interpret only visible chart structure. Report chart type, axis labels, units, legend, "
        "series, and trends. Distinguish directly read values from estimates; do not invent data."
    ),
    "diagrams": (
        "Describe visible components, labels, connectors, direction, and spatial relationships. "
        "Do not infer hidden components or unsupported causal relationships."
    ),
    "charts_and_diagrams": (
        "Interpret charts and diagrams separately. Preserve labels, units, connectors, directions, "
        "and spatial relationships. Mark uncertain readings and do not invent missing details."
    ),
    "engineering_drawing": (
        "Transcribe visible drawing annotations and dimensions with units. Distinguish measured "
        "labels from inferred geometry. Do not infer tolerances or dimensions that are not shown."
    ),
    "handwritten_notes": (
        "Transcribe visible handwriting in reading order. Preserve uncertain words with markers; "
        "do not silently correct spelling or infer missing text."
    ),
    "visually_rich_screenshot": (
        "Describe page layout and visible UI or document regions, including tables and charts only "
        "when directly legible. Preserve region boundaries and do not infer hidden content."
    ),
}


class VisualPageInput(BaseModel):
    page: int = Field(ge=1, le=100_000)
    mime_type: Literal["image/jpeg", "image/png", "image/webp"]
    width: int = Field(gt=0, le=12_000)
    height: int = Field(gt=0, le=12_000)
    image_base64: str = Field(min_length=1, max_length=5_600_000)

    @field_validator("image_base64")
    @classmethod
    def valid_base64(cls, value: str) -> str:
        try:
            decoded = base64.b64decode(value, validate=True)
        except (binascii.Error, ValueError) as error:
            raise ValueError("Image payload must be valid base64.") from error
        if not decoded or len(decoded) > MAX_IMAGE_BYTES:
            raise ValueError("Each rendered page is limited to 4 MiB.")
        return value

class VisualAnalysisInput(BaseModel):
    consent_id: str = Field(min_length=16, max_length=128)
    consent_confirmed: Literal[True]
    consent_disclosure_version: Literal["visual-provider-disclosure-v1"]
    consent_confirmed_at: int = Field(gt=0)
    source_document_id: str = Field(min_length=1, max_length=256)
    source_revision: str = Field(min_length=16, max_length=128)
    page: int = Field(ge=1, le=100_000)
    task: str = Field(min_length=1, max_length=MAX_TASK_CHARS)
    profile: Literal[
        "general_document", "mathematical_equations", "handwritten_mathematics",
        "charts", "diagrams", "charts_and_diagrams", "engineering_drawing",
        "handwritten_notes", "visually_rich_screenshot"
    ] = "general_document"
    provider_id: Literal[OPENROUTER_PROVIDER_ID]
    model_id: str = Field(min_length=3, max_length=160, pattern=r"^[a-z0-9][a-z0-9._-]*/[a-zA-Z0-9][a-zA-Z0-9._:-]*$")
    mime_type: Literal["image/jpeg", "image/png", "image/webp"]
    width: int = Field(gt=0, le=12_000)
    height: int = Field(gt=0, le=12_000)
    image_base64: str = Field(min_length=1, max_length=5_600_000)
    pages: list[VisualPageInput] | None = Field(default=None, min_length=1, max_length=MAX_VISUAL_PAGES)

    @model_validator(mode="after")
    def validate_page_set(self):
        if self.pages is None:
            self.pages = [VisualPageInput(page=self.page, mime_type=self.mime_type, width=self.width, height=self.height, image_base64=self.image_base64)]
        numbers = [item.page for item in self.pages]
        if len(set(numbers)) != len(numbers) or numbers != sorted(numbers):
            raise ValueError("Selected pages must be unique and in ascending order.")
        first = self.pages[0]
        if (first.page, first.mime_type, first.width, first.height, first.image_base64) != (self.page, self.mime_type, self.width, self.height, self.image_base64):
            raise ValueError("Legacy first-page fields must match the first selected page.")
        if sum(len(base64.b64decode(item.image_base64)) for item in self.pages) > MAX_TOTAL_IMAGE_BYTES:
            raise ValueError("Selected pages exceed the 8 MiB aggregate image budget.")
        return self

    @model_validator(mode="after")
    def verified_profile_model_pair(self):
        if self.profile != "general_document" and self.model_id not in SPECIALIST_PROFILE_MODELS[self.profile]:
            raise ValueError("No evaluated capability evidence exists for this specialist profile and exact model.")
        return self

    @field_validator("consent_id", "source_document_id", "source_revision", "task")
    @classmethod
    def reject_blank_values(cls, value: str) -> str:
        if not value.strip():
            raise ValueError("Value must not be blank.")
        return value

    @field_validator("model_id")
    @classmethod
    def supported_model(cls, value: str) -> str:
        if value not in SUPPORTED_VISUAL_MODELS:
            raise ValueError("Visual model is not in the server-approved capability allowlist.")
        return value

    @field_validator("source_revision")
    @classmethod
    def valid_revision(cls, value: str) -> str:
        if not re.fullmatch(r"[A-Za-z0-9._:-]{16,128}", value):
            raise ValueError("Source revision format is invalid.")
        return value

    @field_validator("image_base64")
    @classmethod
    def valid_base64(cls, value: str) -> str:
        try:
            decoded = base64.b64decode(value, validate=True)
        except (binascii.Error, ValueError) as error:
            raise ValueError("Image payload must be valid base64.") from error
        if not decoded or len(decoded) > MAX_IMAGE_BYTES:
            raise ValueError("Image payload exceeds the 4 MiB limit.")
        return value


def _validate_returned_model_identity(
    requested_model_id: str,
    returned_model_id: object,
    *,
    specialist: bool,
) -> None:
    """Reject specialist output when the provider does not attest the exact requested model."""
    if specialist and returned_model_id != requested_model_id:
        raise HTTPException(
            502,
            "Visual-analysis provider model identity did not match the requested specialist model; result rejected.",
        )


async def dispatch_visual_analysis(
    payload: VisualAnalysisInput,
    client: httpx.AsyncClient | None = None,
    *,
    api_key: str,
    now_epoch_seconds: int,
    consent_prevalidated: bool = False,
) -> dict:
    if not consent_prevalidated and (now_epoch_seconds - payload.consent_confirmed_at < 0 or (
        now_epoch_seconds - payload.consent_confirmed_at > CONSENT_MAX_AGE_SECONDS
    )):
        raise HTTPException(403, "Visual-analysis consent is expired. Review and confirm again.")
    pages = payload.pages or []
    if not pages or len(pages) > MAX_VISUAL_PAGES:
        raise HTTPException(413, "Selected page count exceeds the visual-analysis limit.")
    if any(page.width * page.height > MAX_IMAGE_PIXELS for page in pages):
        raise HTTPException(413, "A rendered page exceeds the verified pixel limit.")
    if sum(len(base64.b64decode(page.image_base64, validate=True)) for page in pages) > MAX_TOTAL_IMAGE_BYTES:
        raise HTTPException(413, "Selected pages exceed the aggregate image-byte limit.")

    profile_instruction = PROFILE_INSTRUCTIONS.get(payload.profile)
    if payload.profile == "general_document":
        profile_instruction = (
            "Describe visible content and broad layout. Transcribe only legible text and mark "
            "uncertain readings instead of guessing. Do not invent missing details or infer content "
            "outside the supplied page."
        )
    if len(pages) == 1:
        prompt = (
            "Analyze only the supplied page image from the user's document. "
            f"{profile_instruction} User task: {payload.task}. "
            f"Return concise plain text under {MAX_OUTPUT_CHARS} characters. "
            f"This is source page {pages[0].page}."
        )
    else:
        page_list = ", ".join(str(page.page) for page in pages)
        prompt = (
            "Analyze the supplied pages as a bounded multi-page set. Keep every page distinct; "
            "do not infer missing content or merge facts across pages. "
            f"{profile_instruction} Return ONLY JSON shaped as {{\"pages\":[{{\"page\":2,\"text\":\"...\"}}]}}, "
            "with one entry per supplied page and the exact source page numbers. "
            f"User task: {payload.task}. Supplied source pages: {page_list}. "
            f"Keep combined text under {MAX_OUTPUT_CHARS} characters."
        )
    content = [{"type": "text", "text": prompt}]
    for page in pages:
        content.append({"type": "text", "text": f"Source page {page.page}:"})
        content.append({"type": "image_url", "image_url": {"url": f"data:{page.mime_type};base64,{page.image_base64}"}})
    body = {
        "model": payload.model_id,
        "messages": [{"role": "user", "content": content}],
        "temperature": 0,
        "max_tokens": 2_400 if len(pages) > 1 else 1_400,
        "stream": False,
    }
    headers = {
        "Authorization": f"Bearer {api_key}",
        "Content-Type": "application/json",
        "Accept": "application/json",
    }

    async def send(active_client: httpx.AsyncClient) -> tuple[int, bytes]:
        try:
            async with active_client.stream(
                "POST", OPENROUTER_ENDPOINT, headers=headers, json=body,
                timeout=httpx.Timeout(75.0, connect=15.0),
            ) as response:
                chunks: list[bytes] = []
                total = 0
                async for chunk in response.aiter_bytes():
                    total += len(chunk)
                    if total > MAX_RESPONSE_BYTES:
                        raise HTTPException(502, "Visual-analysis provider response exceeded the size limit.")
                    chunks.append(chunk)
                return response.status_code, b"".join(chunks)
        except HTTPException:
            raise
        except httpx.TimeoutException as error:
            raise HTTPException(504, "Visual-analysis provider request timed out.") from error
        except httpx.HTTPError as error:
            raise HTTPException(502, "Visual-analysis provider could not be reached.") from error

    if client is None:
        async with httpx.AsyncClient(follow_redirects=False) as owned:
            status_code, response_body = await send(owned)
    else:
        status_code, response_body = await send(client)

    if status_code < 200 or status_code >= 300:
        status = status_code
        if status in (401, 403):
            raise HTTPException(502, "Visual-analysis provider rejected the supplied credential.")
        if status == 429:
            raise HTTPException(503, "Visual-analysis provider rate limit was reached.")
        if status in (408, 504):
            raise HTTPException(504, "Visual-analysis provider request timed out.")
        if status == 413:
            raise HTTPException(413, "Visual-analysis provider rejected the image size.")
        raise HTTPException(502, f"Visual-analysis provider returned HTTP {status}.")

    try:
        data = json.loads(response_body)
        choices = data["choices"]
        message = choices[0]["message"]
        content_value = message["content"]
        if isinstance(content_value, str):
            result_text = content_value.strip()
        elif isinstance(content_value, list):
            result_text = "".join(
                item.get("text", "") for item in content_value
                if isinstance(item, dict) and item.get("type") == "text"
            ).strip()
        else:
            result_text = ""
        model_version = data.get("model")
    except (ValueError, KeyError, IndexError, TypeError) as error:
        raise HTTPException(502, "Visual-analysis provider returned an unsupported response.") from error
    if not result_text:
        raise HTTPException(502, "Visual-analysis provider returned no text result.")
    _validate_returned_model_identity(
        payload.model_id, model_version, specialist=payload.profile != "general_document"
    )
    common = {"consent_id": payload.consent_id, "source_document_id": payload.source_document_id,
              "source_revision": payload.source_revision, "provider_id": payload.provider_id,
              "model_id": payload.model_id, "model_version": model_version if isinstance(model_version, str) else None}
    if len(pages) == 1:
        return {**common, "page": pages[0].page, "text": result_text[:MAX_OUTPUT_CHARS]}
    try:
        returned = json.loads(result_text)["pages"]
        if not isinstance(returned, list):
            raise ValueError("pages must be a list")
        allowed = {page.page for page in pages}
        seen = set()
        results = []
        remaining = MAX_OUTPUT_CHARS
        for item in returned:
            if not isinstance(item, dict) or type(item.get("page")) is not int:
                raise ValueError("invalid page result")
            number, text_value = item["page"], item.get("text")
            if number not in allowed or number in seen or not isinstance(text_value, str):
                raise ValueError("page result outside authorized scope")
            seen.add(number)
            cleaned = text_value.strip()
            if cleaned:
                if len(cleaned) > remaining:
                    raise ValueError("combined output exceeds budget")
                remaining -= len(cleaned)
                results.append({"page": number, "text": cleaned})
        if not results:
            raise ValueError("no page-specific results")
    except (ValueError, KeyError, TypeError) as error:
        raise HTTPException(502, "Visual-analysis provider returned invalid page-specific output.") from error
    return {**common, "pages": results, "state": "complete" if seen == allowed else "partial"}
