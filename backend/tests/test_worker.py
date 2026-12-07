from __future__ import annotations

import json

import httpx
import pytest

from irminsul_backend.worker import ProviderExecutionError, ProviderExecutor, QueueWorker


def test_provider_executor_sends_one_read_only_turn_without_tools():
    seen = {}

    def handler(request: httpx.Request):
        seen["authorization"] = request.headers["Authorization"]
        seen["body"] = json.loads(request.content)
        return httpx.Response(200, json={"choices": [{"message": {"content": "A concise result."}}]})

    async def scenario():
        async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as client:
            executor = ProviderExecutor(
                "https://provider.example/v1",
                "provider-secret",
                "test-model",
                client=client,
            )
            result = await executor.execute({"prompt": "Summarize the project.", "agent_id": "research"})
        assert result == "A concise result."

    import asyncio
    asyncio.run(scenario())
    assert seen["authorization"] == "Bearer provider-secret"
    assert seen["body"]["model"] == "test-model"
    assert len(seen["body"]["messages"]) == 2
    assert "tools" not in seen["body"]


def test_provider_executor_rejects_remote_plain_http():
    with pytest.raises(ValueError, match="HTTPS"):
        ProviderExecutor("http://provider.example/v1", "key", "model")


def test_provider_executor_rejects_oversized_response():
    def handler(_: httpx.Request):
        return httpx.Response(
            200,
            content=json.dumps({"choices": [{"message": {"content": "x" * 1_048_577}}]}).encode(),
        )

    async def scenario():
        async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as client:
            executor = ProviderExecutor("https://provider.example/v1", "key", "model", client=client)
            with pytest.raises(ProviderExecutionError, match="size limit"):
                await executor.execute({"prompt": "Do a task."})

    import asyncio
    asyncio.run(scenario())


def test_queue_worker_completes_claimed_run():
    calls = []

    def handler(request: httpx.Request):
        calls.append((request.url.path, json.loads(request.content) if request.content else None))
        if request.url.path.endswith("/claim"):
            return httpx.Response(200, json={
                "id": "run-1",
                "lease_token": "lease-token-which-is-long-enough-for-tests",
                "prompt": "Summarize.",
                "approved_digest": None,
            })
        return httpx.Response(200, json={"status": "SUCCEEDED"})

    class FakeExecutor:
        async def execute(self, run):
            assert run["id"] == "run-1"
            return "Completed summary."

    async def scenario():
        async with httpx.AsyncClient(
            base_url="http://automation",
            headers={"X-Worker-Token": "worker-secret"},
            transport=httpx.MockTransport(handler),
        ) as api:
            worker = QueueWorker(api, FakeExecutor())
            assert await worker.run_once()

    import asyncio
    asyncio.run(scenario())
    assert calls[0][0] == "/internal/worker/claim"
    assert calls[1][0] == "/internal/worker/complete/run-1"
    assert calls[1][1]["succeeded"] is True
    assert calls[1][1]["result"] == "Completed summary."


def test_queue_worker_reports_provider_failure_for_retry():
    calls = []

    def handler(request: httpx.Request):
        calls.append((request.url.path, json.loads(request.content) if request.content else None))
        if request.url.path.endswith("/claim"):
            return httpx.Response(200, json={
                "id": "run-2",
                "lease_token": "lease-token-which-is-long-enough-for-tests",
                "prompt": "Summarize.",
            })
        return httpx.Response(200, json={"status": "RETRY_WAIT"})

    class FailingExecutor:
        async def execute(self, run):
            raise RuntimeError("Do not expose provider exception details.")

    async def scenario():
        async with httpx.AsyncClient(
            base_url="http://automation",
            headers={"X-Worker-Token": "worker-secret"},
            transport=httpx.MockTransport(handler),
        ) as api:
            worker = QueueWorker(api, FailingExecutor())
            assert await worker.run_once()

    import asyncio
    asyncio.run(scenario())
    assert calls[1][1]["succeeded"] is False
    assert "Do not expose" not in calls[1][1]["error"]
