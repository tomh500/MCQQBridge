import hashlib
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

from mcqq import owner_console as oc


class ConsoleTest(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.uid = "a"*32
        self.bot = SimpleNamespace(settings={"database": str(Path(tmp.name)/"data.db"),
            "bot_roles": {"owners": [self.uid]}, "private_master_sha256": hashlib.sha256(self.uid.encode()).hexdigest()})

    async def cmd(self, text):
        return await oc.handle(self.bot, self.uid, text)

    async def test_identity(self):
        for uid in ["", "b"*32]:
            self.assertIn("无总代", await oc.handle(self.bot, uid, "重启 大厅"))
        self.assertFalse(oc.owner({"bot_roles":{"owners":[self.uid]}}, self.uid))
        self.assertIsNone(oc.parse_change("停止 proxy;id"))
        self.assertIsNone(oc.parse_change("备份 qq-bot"))

    @patch.object(oc.status_bot, "master_network_status", new_callable=AsyncMock, return_value=("test","0"))
    @patch.object(oc, "native", new_callable=AsyncMock, return_value="done")
    async def test_once(self, native, network):
        code = (await self.cmd("重启 大厅")).split()[-1]
        native.assert_not_called()
        self.assertIn("无总代", await oc.handle(self.bot, "b"*32, "确认 "+code))
        self.assertEqual(await self.cmd("确认 "+code), "done")
        self.assertIn("无效", await self.cmd("确认 "+code))
        native.assert_awaited_once_with(self.uid, "restart", "lobby", "--confirm")

    async def test_maintenance(self):
        for cmd in ["维护 开 15分钟", "维护 关"]:
            code = (await self.cmd(cmd)).split()[-1]
            await self.cmd("确认 "+code)
            self.assertEqual(oc.maintenance(self.bot.settings)>oc.time.time(), "开" in cmd)
        self.assertIn("完成", await self.cmd("审计 10"))
        self.assertEqual(oc.parse_change("公告 全服 abc"), ("announce", "abc"))

    async def test_wake_is_immediate_and_audited(self):
        with patch("mcqq.owner_work.wake", new_callable=AsyncMock) as wake:
            self.assertIsNone(oc.parse_change("wake-up other"))
            self.assertIn("无总代", await oc.handle(self.bot, "unknown", "wake-up"))
            await self.cmd("wake-up; id")
            wake.assert_not_called()
            self.assertIn("唤醒包", await self.cmd("wake-up"))
            wake.assert_awaited_once_with()
            self.assertFalse(getattr(self.bot, "owner_pending", None))
            wake.side_effect = RuntimeError()
            self.assertIn("操作未完成", await self.cmd("唤醒电脑"))
            with oc.connection(self.bot.settings) as db:
                rows = db.execute("SELECT result FROM master_audit ORDER BY rowid").fetchall()
            self.assertEqual([r[0] for r in rows], ["开始", "完成", "开始", "失败"])

    async def test_private_codex(self):
        self.bot.group_ai = SimpleNamespace(config={})
        with patch("mcqq.owner_work.call", new_callable=AsyncMock) as call:
            self.assertIn("无总代", await oc.handle(self.bot, "unknown", "Codex hello"))
            call.assert_not_called()
            call.return_value = {"data": {"text": "/cmd wake-up"}}
            self.assertIn("只读", await self.cmd("Codex hello"))
            self.assertEqual(call.await_args.args[2]["context"]["task"], "owner_codex")
            self.assertFalse(getattr(self.bot, "owner_pending", None))

    async def test_work_models(self):
        self.bot.group_ai = SimpleNamespace(config={})
        with patch("mcqq.owner_work.call", new_callable=AsyncMock) as call:
            call.return_value = {"gpt-test": ["low", "medium"]}
            self.assertIn("无总代", await oc.handle(self.bot, "other", "模型"))
            call.assert_not_called()
            self.assertIn("刷新", await self.cmd("模型 1 2"))
            self.assertIn("gpt-test", await self.cmd(""))
            self.assertIn("超出", await self.cmd("模型 1 3"))
            self.assertIn("medium", await self.cmd("模型 1 2"))
            call.return_value = {"data": {"text": "ok"}}
            await self.cmd("Codex hello")
            ctx = call.await_args.args[2]["context"]
            self.assertEqual((ctx["work_model"],ctx["work_effort"]), ("gpt-test","medium"))
