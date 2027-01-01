import asyncio
from types import SimpleNamespace
import unittest
from unittest.mock import AsyncMock, Mock, patch
from mcqq import vpn_grant


class TestVpnGrant(unittest.TestCase):
    def setUp(self):
        self.bot = SimpleNamespace(
            settings={"allowed_groups": ["a", "b"], "app_id": "app", "chat_bridge": {"command_groups": ["a", "c"]}},
            duplicate=Mock(return_value=False), send_group_text=AsyncMock())
        self.msg = SimpleNamespace(id="1", author=SimpleNamespace(bot=False))
        self.cmd = "/组网授权 G1-" + "a" * 32

    def call(self, group="a", member="u", cmd=None):
        return asyncio.run(vpn_grant.handle(self.bot, self.msg, group, member, cmd or self.cmd))

    def test_only_permitted_nonbot_members(self):
        self.assertFalse(self.call(cmd="/今日老婆"))
        for group in ["x", "b", "c"]:
            self.assertTrue(self.call(group))
        self.assertTrue(self.call(member=""))
        self.msg.author.bot = True
        self.assertTrue(self.call())
        self.bot.send_group_text.assert_not_called()

    def test_malformed(self):
        for i, suffix in enumerate(["x", " 123", "\n", "."]):
            self.assertTrue(self.call(member=str(i), cmd=self.cmd + suffix))
        self.assertEqual(self.bot.send_group_text.await_count, 4)
        self.assertNotIn("a" * 32, self.bot.send_group_text.call_args.args[1])

    @patch("mcqq.vpn_grant.KEY")
    @patch("mcqq.vpn_grant.issue", return_value="signed")
    def test_panel_help_then_immediate_request(self, issue, key):
        from mcqq.commands import HELP
        self.assertIn("/组网授权", HELP)
        self.call(cmd="/组网授权")
        self.assertIn("复制指令", self.bot.send_group_text.call_args.args[1])
        issue.assert_not_called()
        self.msg.id = "2"
        self.call()
        self.assertEqual(self.bot.send_group_text.await_count, 2)
        self.assertEqual(self.bot.send_group_text.call_args.args[1], "signed")

    @patch("mcqq.vpn_grant.KEY")
    @patch("mcqq.vpn_grant.issue", return_value="signed")
    def test_member_from_event_and_limit(self, issue, key):
        self.call()
        self.call()
        issue.assert_called_once_with(self.cmd.split()[1], "app", "a", "u")
        self.bot.send_group_text.assert_awaited_once_with("a", "signed", msg_id="1", translate=False)

    @patch("mcqq.vpn_grant.subprocess.run", return_value=SimpleNamespace(stdout=b"123"))
    def test_binding(self, run):
        req = self.cmd.split()[1]
        a = vpn_grant.issue(req, "app", "g", "user1")
        b = vpn_grant.issue(req, "app", "g", "user2")
        self.assertNotEqual(a.split(".")[1], b.split(".")[1])
        self.assertNotIn("user1", a)
        self.assertEqual(run.call_args.kwargs["input"], b.rsplit(".", 1)[0].encode())
        self.assertTrue(run.call_args.kwargs["check"])
        with self.assertRaises(ValueError):
            vpn_grant.issue(req + ".evil", "app", "g", "user")

    def test_group_enrollment_scope(self):
        cmd = "/组网授权 G2-" + "A" * 392
        with patch.object(vpn_grant, "_enabled", return_value=False), patch.object(vpn_grant, "issue") as sign:
            self.call(cmd=cmd)
            sign.assert_not_called()
            self.assertIn("尚未配置", self.bot.send_group_text.call_args.args[1])
        with patch.object(vpn_grant, "_enabled", return_value=True), patch.object(vpn_grant, "KEY"), patch.object(vpn_grant, "issue", return_value="device grant") as sign:
            self.call(group="b", cmd=cmd)
            self.call(group="c", cmd=cmd)
            sign.assert_not_called()
            self.call(member="second", cmd=cmd)
            sign.assert_called_once_with(cmd.split()[1], "app", "a", "second")

    def test_invalid_device_key(self):
        with self.assertRaises(ValueError):
            vpn_grant.issue("G2-" + "A" * 392, "app", "group", "member")
