from datetime import datetime, timezone
from pathlib import Path
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import AsyncMock, patch

from mcqq.plugin_api import GroupCommandEvent, PluginContext
from mcqq.plugins import load_group_commands, match_group_command


class PluginAPITests(unittest.IsolatedAsyncioTestCase):
    async def test_manifest_registers_sdk_handler_and_checks_capabilities(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory)
            (path / "plugin.yml").write_text(
                "id: player_probe\nversion: '1.0.0'\napi_version: 1\n"
                "permissions: [master.players.read]\n"
                "commands: [{name: 玩家探测, handler: probe}]\n",
                encoding="utf-8",
            )
            (path / "main.py").write_text(
                "async def probe(ctx):\n"
                "    status = await ctx.master_players()\n"
                "    return f'{ctx.event.argument} {status.online}/{status.capacity}'\n",
                encoding="utf-8",
            )
            install = {"path": str(path), "permissions": ["master.players.read"]}
            installed = load_group_commands({"plugins": {"player_probe": install}})
            command, arg = match_group_command("/玩家探测 Master", installed)
            self.assertTrue(command.sdk)
            self.assertIn("群友情报", installed)
            event = GroupCommandEvent("id", "group", "actor", command.name, arg, datetime.now(timezone.utc))
            host = SimpleNamespace(role_for=AsyncMock())
            context = PluginContext(event, {}, host, command.permissions)
            with patch("mcqq.status_bot.read_master_players", return_value={
                "online_players": 4, "max_players": 12, "proxy_count": 1,
            }):
                self.assertEqual(await command.handler(context), "Master 4/12")
            with self.assertRaises(PermissionError):
                await context.actor_role()
            denied = load_group_commands({"plugins": {"player_probe": {"path": str(path)}}})
            self.assertNotIn("玩家探测", denied)

    async def test_player_command_carries_official_actor_and_target(self):
        host = SimpleNamespace(group_response=AsyncMock(return_value="已执行"))
        event = GroupCommandEvent("event", "group", "actor", "自定命令", "", datetime.now(timezone.utc))
        context = PluginContext(event, {}, host, frozenset({"minecraft.player_command.submit"}))
        self.assertEqual(await context.player_command("lobby", "/help"), "已执行")
        message = host.group_response.await_args.args[0]
        self.assertEqual((message.id, message.group_openid, message.author.member_openid, message.content),
                         ("event", "group", "actor", "/发命令 lobby /help"))
        with self.assertRaises(ValueError):
            await context.player_command("ALL", "/help")
