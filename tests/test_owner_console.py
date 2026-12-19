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
