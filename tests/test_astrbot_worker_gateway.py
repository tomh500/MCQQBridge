import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import AsyncMock, patch

from aiohttp import web
from aiohttp.test_utils import TestClient, TestServer
import yaml

from mcqq.astrbot_chat import AstrBotChat
from mcqq.group_ai import GroupAI
from mcqq.llm_astrbot_gateway import framework_prompt
from mcqq.llm_worker import ASTRBOT_GATEWAY, create_app
from mcqq.llm_budget import Budget
from mcqq.llm_worker_client import LLMUnavailable


class GatewayTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.root = Path(self.folder.name)
        self.key = "fixture-private-authentication-key-0123456789"
        (self.root / "key").write_text(self.key)
        cfg = {"enabled": True, "mode": "chatgpt", "astrbot_gateway": {
            "enabled": True, "key_file": str(self.root / "key"), "model": "gpt-6.2-sol"}}
        path = self.root / "config.yml"
        path.write_text(yaml.safe_dump(cfg))
        self.bridge = AsyncMock()
        self.bridge.call.return_value = {"status": "connected", "sharing": True, "text": "回答当前提问者"}
        self.app = create_app(path, bridge=self.bridge)
        self.gateway = self.app[ASTRBOT_GATEWAY]
        self.client = TestClient(TestServer(self.app))
        await self.client.start_server()
        self.addAsyncCleanup(self.client.close)
        self.messages = [{"role": "system", "content": "当前提问者为 A"},
                         {"role": "user", "content": "历史群友 B：大学过得不顺"},
                         {"role": "user", "content": "当前提问者 A：说话"}]

    def register(self, **changes):
        return self.gateway.register({"mode": "chatgpt", "messages": self.messages, "max_tokens": 400,
            "context": {"group": "group", "actor": "A", "role": "owner", "category": "chat"},
            "identity": "当前提问者为 A，不能把 B 的经历当成 A", **changes})["ticket"]

    async def invoke(self, ticket, **changes):
        return await self.client.post("/v1/chat/completions", headers={"Authorization": "Bearer "+self.key}, json={
            "model": "gpt-6.2-sol", "messages": [{"role": "system", "content": "AstrBot 人格"},
                {"role": "user", "content": framework_prompt(self.messages, ticket)}], **changes})

    async def test_framework_persona_current_speaker_and_shared_worker_are_used(self):
        ticket = self.register()
        response = await self.invoke(ticket, context={"role": "member"})
        self.assertEqual(response.status, 200)
        self.assertEqual((await response.json())["choices"][0]["message"]["content"], "回答当前提问者")
        args = self.bridge.call.await_args.kwargs
        self.assertEqual(args["model"], "auto-chat")
        self.assertEqual(args["messages"][0]["content"], "AstrBot 人格")
        self.assertIn("不能把 B 的经历当成 A", args["messages"][-1]["content"])
        replay = await self.invoke(ticket)
        self.assertEqual((await replay.json())["error"]["code"], "astrbot_turn_used")
        self.assertEqual(sum(call.args == ("complete",) for call in self.bridge.call.await_args_list), 1)

    async def test_tcp_cannot_register_owner_context_and_key_is_required(self):
        response = await self.client.post("/astrbot/turns", json={"context": {"role": "owner"}})
        self.assertEqual(response.status, 403)
        response = await self.client.get("/v1/models")
        self.assertEqual(response.status, 401)
        self.bridge.call.assert_not_awaited()

    async def test_automatic_title_and_unrelated_calls_cannot_spend_quota(self):
        ticket = self.register()
        response = await self.invoke(ticket, messages=[{"role": "user", "content":
            "Generate a conversation title for:\n"+framework_prompt(self.messages, ticket)}])
        self.assertEqual((await response.json())["error"]["code"], "astrbot_turn_required")
        self.bridge.call.assert_not_awaited()
        self.assertFalse(self.gateway.turns[ticket]["used"])

    async def test_http_body_cannot_elevate_a_members_quota_role(self):
        ticket = self.register(context={"group": "group", "actor": "A", "role": "member", "category": "chat"})
        with patch.object(Budget, "preflight", autospec=True, return_value=None) as preflight:
            response = await self.invoke(ticket, context={"role": "owner"})
        self.assertEqual(response.status, 200)
        self.assertEqual(preflight.call_args.args[1]["role"], "member")

    async def test_budget_failure_stops_model_and_returns_the_original_reason(self):
        ticket = self.register()
        with patch.object(Budget, "preflight", side_effect=LLMUnavailable("minute_token_limit")):
            response = await self.invoke(ticket)
        self.assertEqual((await response.json())["error"]["code"], "minute_token_limit")
        self.assertEqual(self.gateway.close(ticket)["error"], "minute_token_limit")
        self.assertEqual(sum(call.args == ("complete",) for call in self.bridge.call.await_args_list), 0)

    async def test_sse_transport_has_one_completion_and_no_reasoning(self):
        response = await self.invoke(self.register(), stream=True)
        self.assertEqual(response.content_type, "text/event-stream")
        text = await response.text()
        self.assertIn("[DONE]", text)
        self.assertIn("回答当前提问者", text)
        self.assertNotIn("reasoning", text)

    async def test_astrbot_session_is_named_and_deleted_without_title_inference(self):
        session_state = {"named": False, "deleted": False}
        framework = web.Application()
        async def new_session(request):
            return web.json_response({"status": "ok", "data": {"session_id": "fixture-session"}})
        async def name_session(request):
            session_state["named"] = bool((await request.json())["display_name"])
            return web.json_response({"status": "ok"})
        async def chat(request):
            self.assertTrue(session_state["named"])
            body = await request.json()
            self.assertEqual(body["username"], "api_key:fixture")
            response = await self.client.post("/v1/chat/completions", headers={"Authorization": "Bearer "+self.key},
                json={"model": "gpt-6.2-sol", "messages": [{"role": "system", "content": "AstrBot 人格"},
                    {"role": "user", "content": body["message"][0]["text"]}]})
            data = await response.json()
            return web.Response(content_type="text/event-stream", text="data: "+json.dumps(
                {"type": "plain", "data": data["choices"][0]["message"]["content"]})+"\n\ndata: {\"type\":\"end\"}\n\n")
        async def remove(request):
            session_state["deleted"] = True
            return web.json_response({"status": "ok"})
        framework.router.add_get("/api/v1/chat/sessions/new", new_session)
        framework.router.add_patch("/api/v1/chat/sessions/{session}", name_session)
        framework.router.add_delete("/api/v1/chat/sessions/{session}", remove)
        framework.router.add_post("/api/v1/chat", chat)
        async def ipc(config, route, payload=None, **kwargs):
            if route == "/astrbot/turns":
                return self.gateway.register(payload)
            return self.gateway.close(route.split("/")[-2])
        async with TestServer(framework) as server:
            adapter = AstrBotChat({"base_url": str(server.make_url("/")), "key_file": "key",
                                  "username": "api_key:fixture", "config_id": "official-only"}, self.root)
            from mcqq.llm_context import request_scope
            with patch("mcqq.astrbot_chat.llm_worker_client.call", side_effect=ipc), request_scope(
                    group="group", actor="A", role="owner", category="chat"):
                result = await adapter.reply_prepared({"mode": "chatgpt"}, self.messages, max_tokens=400, identity="当前提问者 A")
        self.assertEqual(result["text"], "回答当前提问者")
        self.assertTrue(session_state["deleted"])

    async def test_current_questioner_is_separate_from_latest_historical_member(self):
        path = self.root / "group-ai.yml"
        path.write_text("enabled: true\nmode: chatgpt\nworker_socket: fixture\n", encoding="utf-8")
        ai = GroupAI({"database": str(self.root / "history.db"), "group_ai_config": str(path)})
        ai.history.add("a", "group", "A", "说话", display_name="我")
        ai.history.add("b", "group", "B", "大学过得不顺", display_name="群友B")
        ai.complete = AsyncMock(return_value="你好")
        self.assertEqual(await ai.reply("group", "说话", "A"), "你好")
        messages = ai.complete.await_args.args[0]
        self.assertEqual(messages[-1]["role"], "user")
        self.assertIn("当前消息：说话", messages[-1]["content"])
        current = json.loads(messages[1]["content"].split("：", 1)[1].split("。只向", 1)[0])
        self.assertEqual(current["nickname"], "我")
        self.assertNotEqual(current["id"], ai.speaker_identity("group", "B", [])["id"])
