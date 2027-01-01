import hashlib
import unittest
from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock, patch

from mcqq import deputy
from mcqq.bot import QQBot


class DeputyTest(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self.bot = SimpleNamespace(settings={"c2c_deputies":True, "bot_roles":{"owners":["primary"]},
            "private_master_sha256":hashlib.sha256(b"primary").hexdigest()},
            duplicate=Mock(return_value=False), afterglow=AsyncMock(), group_ai=SimpleNamespace(history=None))

    async def send(self, uid, text):
        msg = SimpleNamespace(id="id", content=text, author=SimpleNamespace(user_openid=uid,id="primary"),
                              reply=AsyncMock(return_value={"id":"reply"}))
        await QQBot.on_c2c_message_create(self.bot,msg)
        return msg.reply.await_args.kwargs["content"] if msg.reply.await_count else None

    async def test_roles(self):
        self.assertIn("超级管理员",await self.send("primary","/cmd 身份"))
        self.assertIn("次管",await self.send("other","/cmd 身份"))
        self.assertIsNone(await self.send(None,"/cmd 身份"))
        self.bot.owner_pending=("primary",)
        for op in ("重启 生存","确认 123456","取消","唤醒电脑","Codex hi","审计","私聊","模型","维护 关"):
            self.assertIn("无此权限",await self.send("other","/cmd "+op))
        self.assertEqual(self.bot.owner_pending,("primary",))
        self.bot.settings["c2c_deputies"]=False
        self.assertIn("未授权",await self.send("other","/cmd 身份"))

    @patch.object(deputy,"respond",new_callable=AsyncMock,return_value="ok")
    async def test_isolation(self, respond):
        for uid in ("alice","bob"):
            self.assertEqual(await self.send(uid,"wake-up"),"ok")
            respond.assert_awaited_with(uid,"wake-up")
        self.assertNotEqual(deputy.account("alice"),deputy.account("bob"))
        self.bot.afterglow.respond.assert_not_awaited()
        self.bot.afterglow.respond.return_value="owner"
        with patch("mcqq.private_route.intent",new_callable=AsyncMock,return_value=None):
            self.assertEqual(await self.send("primary","hi"),"owner")
        self.assertEqual(respond.await_count,2)
