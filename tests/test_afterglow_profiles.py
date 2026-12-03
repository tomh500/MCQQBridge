import json
from pathlib import Path
import tempfile
import unittest
from types import SimpleNamespace
from unittest.mock import Mock

from aiohttp import web
from aiohttp.test_utils import TestServer

from mcqq.afterglow import Afterglow
from mcqq.afterglow_profiles import subject_uid


class AfterglowProfileTests(unittest.IsolatedAsyncioTestCase):
    async def test_scoped_import_and_private_chat_routing(self):
        imported, turns = [], []

        async def import_memories(request):
            self.assertEqual(request.headers["Authorization"], "Bearer example")
            data = await request.json()
            imported.append(data)
            return web.json_response({"imported": len(data["memories"])})

        async def chat(request):
            turns.append(await request.json())
            return web.json_response({"choices": [{"message": {"content": "done"}}]})

        app = web.Application()
        app.router.add_post("/memory/import/mcqq-member", import_memories)
        app.router.add_post("/v1/chat/completions", chat)
        async with TestServer(app) as server:
            with tempfile.TemporaryDirectory() as directory:
                path = Path(directory) / "bridge.json"
                url = str(server.make_url("/"))
                path.write_text(json.dumps({
                    "official_users": ["owner"], "ready": True, "base_url": url, "api_key": "example",
                    "persona_profiles": {"sample": {"group_openid": "groupopaque", "member_openid": "memberopaque",
                        "qq_number": "123456", "group_number": "654321", "base_url": url, "api_key": "example"}},
                }), encoding="utf-8")
                bridge = Afterglow(path)
                history = SimpleNamespace(member_memory_records=Mock(return_value=[("喜欢拼图", 1.25)]))
                self.assertIn("映射缺失", await bridge.respond("owner", "/afterglow create 000000from654321",
                                                            memory_source=history))
                self.assertIn("已导入 1 条", await bridge.respond("owner", "/afterglow create 123456fromgroupopaque",
                                                              memory_source=history))
                history.member_memory_records.assert_called_once_with("groupopaque", "memberopaque")
                self.assertEqual(imported[0]["subject_uid"], subject_uid("groupopaque", "memberopaque"))
                self.assertEqual(imported[0]["memories"][0]["created_at_ms"], 1250)
                self.assertIn("sample（当前）", await bridge.respond("owner", "/afterglow list"))
                self.assertEqual(await bridge.respond("owner", "first"), "done")
                self.assertIn("default", await bridge.respond("owner", "/afterglow switch default"))
                self.assertEqual(await bridge.respond("owner", "second"), "done")
                self.assertNotEqual(turns[0]["conversation_id"], turns[1]["conversation_id"])
                self.assertEqual(turns[1]["messages"], [{"role": "user", "content": "second"}])
