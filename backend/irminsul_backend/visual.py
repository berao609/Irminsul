from __future__ import annotations

import base64
import binascii
import json
import re
from typing import Literal

import httpx
from fastapi import HTTPException
from pydantic import BaseModel, Field, field_validator

OPENROUTER_PROVIDER_ID = "openrouter"
OPENROUTER_ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"
SUPPORTED_VISUAL_MODELS = {"google/gemini-4-hydrogen", "anthropic/claude-opus-4.8"}
MAX_IMAGE_BYTES = 4 * 1024 * 1024
MAX_IMAGE_PIXELS = 12_000_000
MAX_OUTPUT_CHARS = 4_000
MAX_RESPONSE_BYTES = 64 * 1024
MAX_TASK_CHARS = 2_000
MAX_CREDENTIAL_CHARS = 8_192
CONSENT_MAX_AGE_SECONDS = 5 * 60


class VisualAnalysisInput(BaseModel):
    consent_id: str = Field(min_length=16, max_length=128)
    consent_confirmed: Literal[True]
    consent_disclosure_version: Literal["visual-provider-disclosure-v1"]
    consent_confirmed_at: int = Field(gt=0)
    source_document_id: str = Field(min_length=1, max_length=256)
    source_revision: str = Field(min_length=16, max_length=128)
    page: int = Field(ge=1, le=100_000)
    task: str = Field(min_length=1, max_length=MAX_TASK_CHARS)
    provider_id: Literal[OPENROUTER_PROVIDER_ID]
    model_id: str = Field(min_length=3, max_length=160, pattern=r"^[a-z0-9][a-z0-9._-]*/[a-zA-Z0-9][a-zA-Z0-9._:-]*$")
    api_key: str = Field(min_length=1, max_length=MAX_CREDENTIAL_CHARS)
    mime_type: Literal["image/jpeg", "image/png", "image/webp"]
    width: int = Field(gt=0, le=12_000)
    height: int = Field(gt=0, le=12_000)
    image_base64: str = Field(min_length=1, max_length=5_600_000)

    @field_validator("consent_id", "source_document_id", "source_revision", "task", "api_key")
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


async def dispatch_visual_analysis(
    payload: VisualAnalysisInput,
    client: httpx.AsyncClient | None = None,
    *,
    now_epoch_seconds: int,
) -> dict:
    if now_epoch_seconds - payload.consent_confirmed_at < 0 or (
        now_epoch_seconds - payload.consent_confirmed_at > CONSENT_MAX_AGE_SECONDS
    ):
        raise HTTPException(403, "Visual-analysis consent is expired. Review and confirm again.")
    if payload.width * payload.height > MAX_IMAGE_PIXELS:
        raise HTTPException(413, "Rendered page exceeds the verified pixel limit.")

    image = base64.b64decode(payload.image_base64, validate=True)
    prompt = (
        "Analyze only the supplied page image from the user's document. Describe visible content "
        "and broad layout. Transcribe only legible text and mark uncertain readings instead of "
        "guessing. Do not invent missing details or infer content outside this page. "
        f"User task: {payload.task}. Return concise plain text under {MAX_OUTPUT_CHARS} characters. "
        f"This is source page {payload.page}."
    )
    content = [
        {"type": "text", "text": prompt},
        {"type": "image_url", "image_url": {
            "url": f"data:{payload.mime_type};base64,{payload.image_base64}"
        }},
    ]
    body = {
        "model": payload.model_id,
        "messages": [{"role": "user", "content": content}],
        "temperature": 0,
        "max_tokens": 1_400,
        "stream": False,
    }
    headers = {
        "Authorization": f"Bearer {payload.api_key}",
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

    return {
        "consent_id": payload.consent_id,
        "source_document_id": payload.source_document_id,
        "source_revision": payload.source_revision,
        "provider_id": payload.provider_id,
        "model_id": payload.model_id,
        "model_version": model_version if isinstance(model_version, str) else None,
        "page": payload.page,
        "text": result_text[:MAX_OUTPUT_CHARS],
    }
