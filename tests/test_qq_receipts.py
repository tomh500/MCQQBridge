from collections import OrderedDict
from types import SimpleNamespace
import unittest
from unittest.mock import AsyncMock

from botpy.message import C2CMessage
from mcqq.bot import QQBot


class Receipts(unittest.IsolatedAsyncioTestCase):
    def test_all_parts_must_be_accepted(self):
        ok = {"id": "outbound-id"}
        audit = {"message_audit": {"audit_id": "private"}}
        for receipts, expected in [([ok, ok], "accepted"), ([ok, audit], "pending"),
                                   ([ok, None], "unconfirmed"), ([], "unconfirmed")]:
            with self.assertLogs("mcqq.bot", "INFO") as capture:
                QQBot.log_llm_receipt(SimpleNamespace(id="inbound-id"), receipts, "proactive")
            line = capture.output[0]
            self.assertIn("status=" + expected, line)
            self.assertNotIn("inbound-id", line)
            self.assertNotIn("outbound-id", line)

    async def test_private_sdk_split_and_duplicate(self):
        bot = QQBot.__new__(QQBot)
        bot.seen = OrderedDict()
        bot.group_ai = SimpleNamespace(history=object())
        content = "私" * 1800
        bot.afterglow = SimpleNamespace(respond=AsyncMock(return_value=content))
        api = SimpleNamespace(post_c2c_message=AsyncMock(return_value={"id": "ok"}))
        msg = C2CMessage(api, "event", {"id": "private-id", "content": "test",
                                        "author": {"user_openid": "private-user"}})
        with self.assertLogs("mcqq.bot", "INFO") as capture:
            await bot.on_c2c_message_create(msg)
            await bot.on_c2c_message_create(msg)
        calls = api.post_c2c_message.await_args_list
        self.assertEqual([c.kwargs["msg_seq"] for c in calls], [1, 2])
        self.assertEqual("".join(c.kwargs["content"] for c in calls), content)
        bot.afterglow.respond.assert_awaited_once()
        self.assertIn("route=afterglow", capture.output[-1])
        self.assertIn("status=accepted", capture.output[-1])
        self.assertNotIn("private-user", str(capture.output))
