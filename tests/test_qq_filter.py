from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
from unittest import IsolatedAsyncioTestCase
from unittest.mock import AsyncMock

from mcqq.bot import QQBot
from mcqq.chat_alerts import Alerts


class QQFilterTest(IsolatedAsyncioTestCase):
    async def test_priority_and_notice(self):
        word = "Q7霜橙V93"
        with TemporaryDirectory() as tmp:
            path = Path(tmp) / "alerts.yml"
            path.write_text(f"groups: [g]\nwords: [{word}]\npinyin: []\nregex: []\n", encoding="utf8")
            data = path.parent / "data"
            data.mkdir()
            yellow = Alerts(path, qq=True)
            self.assertEqual(yellow.level(word), "黄线")
            self.assertEqual(yellow.qq_filter.token(word[2]), "suan")
            self.assertEqual(yellow.qq_filter.token(word[3]), "cen")
            (data / "qq-red.txt").write_text(word, encoding="utf8")
            self.assertEqual(Alerts(path, qq=True).level(word), "红线")
            (data / "qq-direct.txt").write_text(word, encoding="utf8")
            alerts = Alerts(path, qq=True)
            self.assertEqual(alerts.level(word), "红线直报")
            self.assertEqual(Alerts(path).level(word), "黄线")
            self.assertIsNone(alerts.level(""))
            alerts.reviewer.review = AsyncMock()
            bot = SimpleNamespace(chat_alerts=alerts, api=AsyncMock(), settings={
                "chat_bridge": {"group_aliases": {"group": "g"}}, "bot_roles": {"owners": ["a"*32]}})
            await QQBot.notify_owner(bot, "group", word)
            alerts.reviewer.review.assert_not_awaited()
            bot.api.post_group_message.assert_awaited_once()
            content = bot.api.post_group_message.await_args.kwargs["markdown"]["content"]
            self.assertIn("红线直报", content)
            self.assertIn("a"*32, content)
            self.assertNotIn(word, content)

            (data / "qq-a.txt").write_text(word, encoding="utf8")
            bot.chat_alerts = Alerts(path, qq=True)
            for error in (None, PermissionError()):
                bot.api.reset_mock()
                bot.api._http.request.side_effect = error
                await QQBot.notify_owner(bot, "group", word, "b"*32, "message-id")
                bot.api._http.request.assert_awaited_once()
                route = bot.api._http.request.await_args.args[0]
                self.assertEqual(route.method, "DELETE")
                self.assertTrue(route.url.endswith("/groups/group/messages/message-id"))
                bot.api.post_group_message.assert_awaited_once()
                content = bot.api.post_group_message.await_args.kwargs["markdown"]["content"]
                self.assertIn("A类违规，已尝试自动处理", content)
                self.assertEqual("撤回未确认" in content, error is not None)
                self.assertIn("a"*32, content)
                self.assertIn("b"*32, content)
                self.assertNotIn(word, content)
