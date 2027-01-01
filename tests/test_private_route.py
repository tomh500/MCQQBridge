import hashlib
import json
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

from mcqq import private_route as route, owner_console, llm_worker


class PrivateTests(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.bot = SimpleNamespace(settings={
            "database": str(self.root/"t.db"), "bot_roles":{"owners":["owner"]},
            "private_master_sha256":hashlib.sha256(b"owner").hexdigest()},
            group_ai=SimpleNamespace(config={}))

    async def test_private(self):
        with patch.object(route,"ROOT",self.root), patch.object(route,"call",new_callable=AsyncMock) as call:
            call.return_value = {"test":["low","medium"]}
            await owner_console.handle(self.bot,"owner","私聊 模型")
            await owner_console.handle(self.bot,"owner","私聊 模型 1 2")
            self.assertEqual(route.selected(self.root),{"model":"test","effort":"medium"})
            self.assertFalse(hasattr(self.bot,"work_menu"))
            await owner_console.handle(self.bot,"owner","私聊 默认")
            self.assertEqual(route.selected(self.root),{})

    async def test_intent(self):
        with patch.object(route,"call",new_callable=AsyncMock) as call:
            for uid, text in [("other","唤醒电脑"),("owner","/cmd 状态")]:
                self.assertIsNone(await route.intent(self.bot,uid,text))
            call.assert_not_called()
            call.return_value={"data":{"text":"唤醒电脑"}}
            self.assertIsNone(await route.intent(self.bot,"owner","电脑今天有点卡"))
            self.assertEqual(llm_worker.route({},call.await_args.args[2]["context"]),("gpt-6-luna","low"))
            with patch("mcqq.owner_work.wake",new_callable=AsyncMock) as wake:
                await route.intent(self.bot,"owner","帮我唤醒电脑")
                wake.assert_awaited_once()
            call.return_value={"data":{"text":"任意命令"}}
            self.assertIsNone(await route.intent(self.bot,"owner","看看服务器"))

    async def test_incomplete_classification(self):
        with patch.object(route, "call", side_effect=route.LLMUnavailable("response_incomplete")), \
                patch("mcqq.owner_work.run_task", new_callable=AsyncMock, return_value="查询完成") as task:
            for text in ("晚上好", "不用查服务器状态"):
                self.assertIsNone(await route.intent(self.bot, "owner", text))
            task.assert_not_awaited()
            self.assertEqual(await route.intent(self.bot, "owner", "看看服务器和电脑"), "查询完成")
            task.assert_awaited_once()

    async def test_player_reports(self):
        from mcqq.store import Store
        from mcqq.bot import QQBot
        from unittest.mock import Mock
        folder = self.root / "players/data"
        folder.mkdir(parents=True)
        for ext in ("dat", "dat_old"):
            (folder / ("12345678-1234-1234-1234-123456789abc."+ext)).touch()
        self.bot.settings["survival_world"] = str(self.root)
        with Store(self.bot.settings["database"]).connect() as db:
            db.execute("INSERT INTO bindings VALUES ('s','g','secretABCDEF','java','u','Alex',0)")
        self.bot.group_ai.history = None
        self.bot.duplicate = Mock(return_value=False)
        self.bot.afterglow = AsyncMock()
        self.bot.afterglow.respond.return_value = None
        with patch.object(route,"call",new_callable=AsyncMock,return_value={"data":{"text":"在线"}}):
            self.assertIsNone(await route.intent(self.bot,"other","白名单"))
            for text, expected in [("目前SMP有几个玩家进入过","1 个不同玩家"),
                                   ("你看看白名单有几个人 都叫啥 绑定的QQ呢","Alex")]:
                msg = SimpleNamespace(author=SimpleNamespace(user_openid="owner"), content=text,
                                      id=text, reply=AsyncMock(return_value={"id":"ok"}))
                await QQBot.on_c2c_message_create(self.bot,msg)
                result = msg.reply.await_args.kwargs["content"]
                self.assertIn(expected,result)
                self.assertNotIn("secret",result)
                obs = self.bot.afterglow.respond.await_args.kwargs["observation"]
                self.assertNotIn("ABCDEF",obs)
                self.assertNotIn("Alex",obs)

    def test_profiles(self):
        p=self.root/"private-api.json"
        cfg={"enabled":True,"model":"test","base_url":"https://api.openai.com/v1",
             "api_key":"dummy","daily_calls":1,"protocol":"responses"}
        p.write_text(json.dumps({"one":cfg,"two":dict(cfg,base_url="https://example.org")}))
        p.chmod(0o600)
        self.assertEqual(route.profile(self.root,"one"),cfg)
        with self.assertRaises(ValueError):
            route.profile(self.root,"two")
        route.reserve(self.root,"one",1)
        with self.assertRaises(route.LLMUnavailable):
            route.reserve(self.root,"one",1)

    async def test_sticker_only(self):
        from mcqq.bot import QQBot
        from collections import OrderedDict
        bot=QQBot.__new__(QQBot)
        bot.seen=OrderedDict()
        bot.group_ai=SimpleNamespace(history=None)
        bot.afterglow=SimpleNamespace(respond=AsyncMock(return_value=("",b"png")))
        api=SimpleNamespace(_http=SimpleNamespace(request=AsyncMock(return_value={"file_info":"mock"})),
                            post_c2c_message=AsyncMock(return_value={"id":"ok"}))
        msg=SimpleNamespace(author=SimpleNamespace(user_openid="user"),content="hi",id="test",reply=AsyncMock())
        with patch.object(QQBot,"api",new=api,create=True):
            await bot.on_c2c_message_create(msg)
        msg.reply.assert_not_called()
        api.post_c2c_message.assert_awaited_once()
