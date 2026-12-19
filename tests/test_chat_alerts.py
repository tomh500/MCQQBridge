import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock

from mcqq.bot import QQBot
from mcqq.chat_alerts import Alerts


class ChatAlerts(unittest.IsolatedAsyncioTestCase):
    rules = Alerts(Path(__file__).resolve().parents[1] / "chat-alerts.yml")

    def test_matches(self):
        for sample in ("老毛", "猫则冬", "帽责动", "Mǎo-Zé-Dòng", "mao2择dong1",
                       "⏰", "违禁词测试1000", "围近慈侧市１０００", "违.禁词测试壹零〇O",
                       "wéijìn cí cè shì yī qiān", "WEI2禁ci2-测shi4 1000",
                       "伟进词测式一千", "违\u200b禁§a词测试幺零零零", "伟禁ci测shi1〇0零"):
            with self.subTest(sample=sample):
                self.assertTrue(self.rules.matches(sample))
        for sample in ("违禁词测试100", "测试1000", "普通聊天", "64", "1", ""):
            self.assertFalse(self.rules.matches(sample))

    async def test_notice(self):
        bot = SimpleNamespace(chat_alerts=self.rules, api=AsyncMock(),
                              settings={"chat_bridge": {"group_aliases": {"g": "一群"}},
                                        "bot_roles": {"owners": ["a"*32]}})
        await QQBot.notify_owner(bot, "other", "违禁词测试1000")
        await QQBot.notify_owner(bot, "g", "违禁词测试1000")
        bot.api.post_group_message.assert_awaited_once_with(
            group_openid="g", msg_type=2, markdown={"content": '<qqbot-at-user id="' + "a"*32 + '" /> 可能有待处理事项'})

    async def test_cmd_isolated(self):
        bot = SimpleNamespace(duplicate=Mock(return_value=False), afterglow=AsyncMock())
        msg = SimpleNamespace(content="/cmd 身份", id="m", author=SimpleNamespace(user_openid="private"), reply=AsyncMock())
        await QQBot.on_c2c_message_create(bot, msg)
        self.assertIn("指纹", msg.reply.await_args.kwargs["content"])
        bot.afterglow.respond.assert_not_called()
