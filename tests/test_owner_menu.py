import hashlib
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

from mcqq import owner_console as oc


class OwnerMenuTest(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.uid = "owner"
        self.bot = SimpleNamespace(settings={
            "database": str(Path(tmp.name) / "data.db"),
            "bot_roles": {"owners": [self.uid]},
            "private_master_sha256": hashlib.sha256(self.uid.encode()).hexdigest(),
        })

    @patch("mcqq.owner_work.menu", new_callable=AsyncMock, return_value="模型列表")
    async def test_help_and_model_menu(self, menu):
        for command in ("帮助", "命令"):
            reply = await oc.handle(self.bot, self.uid, command)
            self.assertIn("/cmd 私聊", reply)
            self.assertIn("/cmd wake-up", reply)
        menu.assert_not_awaited()
        self.assertEqual(await oc.handle(self.bot, self.uid, ""), "模型列表")
        menu.assert_awaited_once_with(self.bot, self.uid, "", None, oc.connection, oc.HELP)

    async def test_owner_only(self):
        for command in ("帮助", "命令", "私聊", "私聊 状态"):
            self.assertEqual(await oc.handle(self.bot, "other", command), "无总代管理权限")

    @patch("mcqq.private_route.manage", new_callable=AsyncMock, return_value="已处理")
    async def test_private_arguments(self, manage):
        for command, args in (("私聊", ""), ("私聊   状态  ", "状态")):
            self.assertEqual(await oc.handle(self.bot, self.uid, command), "已处理")
            manage.assert_awaited_once_with(self.bot, self.uid, args)
            manage.reset_mock()
        self.assertEqual(await oc.handle(self.bot, self.uid, "私聊状态"), oc.HELP)
        manage.assert_not_awaited()
