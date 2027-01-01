import json
import tempfile
import time
import unittest
from pathlib import Path
from unittest.mock import AsyncMock, patch

from aiohttp.test_utils import TestClient, TestServer
import yaml

from mcqq.group_ai import GroupAI
from mcqq.llm_worker import create_app, validate_payload
from mcqq.llm_worker_client import LLMUnavailable
from mcqq import llm_transport, status_dependencies


class WorkerTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.root = Path(self.folder.name)
        self.config = self.root / "group-ai.yml"
        self.bridge = AsyncMock()
        self.bridge.call.return_value = {"status": "connected", "sharing": True, "text": "ChatGPT answer"}
        self.api = AsyncMock(return_value={"choices": [{"message": {"content": "API answer"}}]})

    async def client(self, mode="chatgpt", *, extra=None, quota=None):
        self.config.write_text(yaml.safe_dump({"enabled": True, "mode": mode, "api_key": "synthetic-api-key",
            "base_url": "https://api.openai.com", "model": "synthetic-model", "worker_socket": "/not-used-in-app-test",
            **(extra or {})}), encoding="utf-8")
        app = create_app(self.config, bridge=self.bridge, api_complete=self.api, quota=quota)
        client = TestClient(TestServer(app))
        await client.start_server()
        self.addAsyncCleanup(client.close)
        return client

    async def test_chatgpt_uses_independent_bridge_without_api_credentials(self):
        client = await self.client()
        payload = {"mode": "chatgpt", "messages": [{"role": "user", "content": "synthetic question"}], "max_tokens": 500}
        response = await client.post("/complete", json=payload)
        result = await response.json()
        self.assertEqual(response.status, 200)
        self.assertEqual(llm_transport.parse(result["protocol"], result["data"]), "ChatGPT answer")
        self.api.assert_not_awaited()
        self.assertNotIn("api_key", self.bridge.call.await_args.kwargs)

    async def test_api_mode_preserves_request_and_usage(self):
        client = await self.client("api")
        response = await client.post("/complete", json={"mode": "api", "messages": [{"role": "user", "content": "hello"}], "max_tokens": 50})
        data = await response.json()
        self.assertEqual(llm_transport.parse(data["protocol"], data["data"]), "API answer")
        args = self.api.await_args.args
        self.assertEqual(args[0], "https://api.openai.com/v1/chat/completions")
        self.assertEqual(args[1]["Authorization"], "Bearer synthetic-api-key")
        self.assertEqual(args[2]["max_tokens"], 50)
        self.bridge.call.assert_not_awaited()

    async def test_api_third_party_endpoint_is_blocked_before_network(self):
        client = await self.client("api", extra={"base_url": "https://unapproved.invalid"})
        response = await client.post("/complete", json={"mode": "api", "messages": [{"role": "user", "content": "hello"}], "max_tokens": 50})
        self.assertEqual((await response.json())["error"]["code"], "official_provider_required")
        self.api.assert_not_awaited()

    async def test_measured_hour_gate_stops_the_next_model_call(self):
        from datetime import datetime
        from mcqq.llm_budget import Budget, BEIJING
        now = datetime(2026, 12, 29, 5, 0, tzinfo=BEIJING).timestamp()
        snapshot = {"plan": "prolite", "used_percent": 13, "resets_at": 1800000000,
                    "sampled_at": now, "source": "official-account-rateLimits", "email": "fixture@example.invalid"}
        quota = AsyncMock()
        quota.read.side_effect = [snapshot, {**snapshot, "used_percent": 14}, {**snapshot, "used_percent": 14}]
        self.bridge.call.return_value = {"status": "connected", "sharing": True, "text": "ok",
                                         "identity": {"email": snapshot["email"]}}
        with patch("mcqq.llm_worker.Budget", side_effect=lambda database, config: Budget(database, config, clock=lambda: now)):
            client = await self.client(extra={"limits": {"enabled": True}}, quota=quota)
        payload = {"mode": "chatgpt", "messages": [{"role": "user", "content": "hi"}], "max_tokens": 50,
                   "context": {"role": "member", "category": "chat", "group": "fixture"}}
        first = await client.post("/complete", json=payload)
        self.assertEqual(first.status, 200)
        second = await client.post("/complete", json=payload)
        self.assertEqual((await second.json())["error"]["code"], "hourly_weekly_limit")
        self.assertEqual(sum(call.args == ("complete",) for call in self.bridge.call.await_args_list), 1)
        self.api.assert_not_awaited()

    async def test_login_and_limit_errors_never_fall_back_to_api(self):
        client = await self.client()
        for code in ("sign_in_required", "subscription_sharing_usage_limit_exceeded"):
            self.bridge.call.side_effect = LLMUnavailable(code)
            response = await client.post("/complete", json={"mode": "chatgpt", "messages": [{"role": "user", "content": "hello"}], "max_tokens": 50})
            self.assertEqual(response.status, 503)
            self.assertEqual((await response.json())["error"]["code"], code)
        self.api.assert_not_awaited()

    async def test_status_does_not_invoke_model_or_fetch_catalog(self):
        client = await self.client()
        self.bridge.call.return_value = {"status": "disconnected", "sharing": False}
        response = await client.get("/health")
        self.assertEqual((await response.json())["ready"], False)
        self.bridge.call.assert_awaited_once_with("status")
        self.api.assert_not_awaited()

    async def test_browser_login_refuses_an_unofficial_url_before_opening(self):
        from mcqq.llm_admin import browser_login
        with patch("mcqq.llm_admin.llm_worker_client.call", new=AsyncMock(return_value={
                "authorization_url": "https://auth.openai.com.unapproved.invalid/authorize"})), \
             patch("mcqq.llm_admin.subprocess.Popen") as browser:
            with self.assertRaises(ValueError):
                await browser_login({})
            browser.assert_not_called()

    async def test_client_cannot_change_server_mode(self):
        client = await self.client()
        response = await client.post("/complete", json={"mode": "api", "messages": [{"role": "user", "content": "hello"}], "max_tokens": 50})
        self.assertEqual((await response.json())["error"]["code"], "configuration_mismatch")
        self.api.assert_not_awaited()
        self.bridge.call.assert_not_awaited()

    async def test_moderation_routes_to_sol_low_without_chat_exemption(self):
        snapshot = {"plan": "prolite", "used_percent": 13, "resets_at": 1900000000,
                    "sampled_at": time.time(), "source": "official-account-rateLimits", "email": "fixture@example.invalid"}
        quota = AsyncMock()
        quota.read.return_value = snapshot
        self.bridge.call.return_value = {"status": "connected", "sharing": True, "text": "ok",
                                         "identity": {"email": snapshot["email"]}}
        client = await self.client(extra={"limits": {"enabled": False}, "chatgpt": {"instant_unmetered": True}}, quota=quota)
        response = await client.post("/complete", json={"mode": "chatgpt", "messages": [{"role": "user", "content": "⏰"}],
            "max_tokens": 128, "expires_at": time.time()+11,
            "context": {"category": "moderation", "task": "chat_alert_review", "role": "owner"}})
        self.assertEqual(response.status, 200)
        args = self.bridge.call.await_args.kwargs
        self.assertEqual(args["model"], "auto-sol")
        self.assertEqual(args["effort"], "low")
        self.assertFalse(args["instant_unmetered"])
        self.assertEqual(quota.read.await_count, 2)
        self.api.assert_not_awaited()

    async def test_expired_moderation_never_reaches_model(self):
        client = await self.client()
        response = await client.post("/complete", json={"mode": "chatgpt", "messages": [{"role": "user", "content": "⏰"}],
            "max_tokens": 128, "expires_at": time.time()-1,
            "context": {"category": "moderation", "task": "chat_alert_review", "role": "member"}})
        self.assertEqual((await response.json())["error"]["code"], "moderation_expired")
        self.bridge.call.assert_not_awaited()

    async def test_group_memory_and_reply_use_ipc_even_without_api_key(self):
        self.config.write_text(yaml.safe_dump({"enabled": True, "mode": "chatgpt", "worker_socket": "test.sock"}), encoding="utf-8")
        ai = GroupAI({"database": str(self.root / "test.db"), "group_ai_config": str(self.config)})
        self.assertTrue(ai.configured())
        ai.history.add("event", "group", "member", "记住我喜欢月球")
        ai.history.remember("group", "喜欢月球", {}, "member")
        with patch("mcqq.llm_worker_client.complete", new=AsyncMock(return_value={"protocol": "chatgpt", "data": {"text": "记住了"}})) as ipc:
            self.assertEqual(await ai.reply("group", "你好", "member"), "记住了")
            self.assertTrue(any("记住我喜欢月球" in message["content"] for message in ipc.await_args.args[1]))
        self.assertEqual(ai.history.recent("group")[-1][1], "记住了")
        with patch("mcqq.llm_worker_client.complete", new=AsyncMock(side_effect=LLMUnavailable("sign_in_required"))):
            self.assertIn("尚未授权登录", await ai.reply("group", "又见面了", "member"))

    async def test_status_card_uses_worker_metadata(self):
        self.config.write_text(yaml.safe_dump({"enabled": True, "mode": "chatgpt", "worker_socket": "test.sock"}), encoding="utf-8")
        ai = GroupAI({"database": str(self.root / "test.db"), "group_ai_config": str(self.config)})
        with patch("mcqq.llm_worker_client.call", new=AsyncMock(return_value={"ready": False})) as metadata:
            self.assertFalse(await status_dependencies.llm_available(ai))
            metadata.assert_awaited_once_with(ai.config, "/health", timeout=5)
        self.assertEqual(await status_dependencies.llm_cache_rate(ai), "ChatGPT 用量以官方套餐额度为准")

    def test_rejects_untrusted_request_shapes(self):
        for payload in ({}, {"messages": [{"role": "analysis", "content": "private"}], "max_tokens": 500},
                        {"messages": [{"role": "user", "content": "hello"}], "max_tokens": True}):
            with self.assertRaises(ValueError):
                validate_payload(payload)
