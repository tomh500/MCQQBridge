import hashlib
import unittest
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

from mcqq import private_route, owner_work, owner_console, deputy


class PcStatus(unittest.IsolatedAsyncioTestCase):
    @patch.object(private_route,"call",new_callable=AsyncMock,return_value={"data":{"text":"无"}})
    async def test_owner_only(self, classify):
        bot = SimpleNamespace(group_ai=SimpleNamespace(config={}),settings={"bot_roles":{"owners":["primary"]},
            "private_master_sha256":hashlib.sha256(b"primary").hexdigest()})
        with patch.object(owner_work,"pc_status",new_callable=AsyncMock,return_value="online") as tool:
            self.assertIsNone(await private_route.intent(bot,"other","我电脑开着吗"))
            self.assertIn("无此权限",await deputy.command(bot,"other","电脑状态"))
            self.assertIsNone(await private_route.intent(bot,"primary","别查电脑状态"))
            tool.assert_not_awaited()
            for q in ("我电脑开着吗","我的电脑现在在线吗？","帮我看看PC开机了没"):
                self.assertEqual(await private_route.intent(bot,"primary",q),"online")
            self.assertEqual(await owner_console.handle(bot,"primary","电脑状态"),"online")
            self.assertEqual(tool.await_count,4)
            self.assertIn("/cmd 电脑状态",owner_console.HELP)

    @patch("pathlib.Path.read_text",return_value="10.0.0.2")
    @patch.object(owner_work,"wake_target",return_value="00:11:22:33:44:55")
    async def test_device(self, target, ip):
        with patch.object(owner_work,"probe",new_callable=AsyncMock) as probe:
            probe.side_effect=[(0,""),(0,"10.0.0.2 dev eth0 lladdr 00:11:22:33:44:55 REACHABLE")]
            self.assertIn("现在在线",await owner_work.pc_status())
            probe.side_effect=[(0,""),(0,"10.0.0.2 dev eth0 lladdr f0:11:22:33:44:55 REACHABLE")]
            self.assertIn("无法确认",await owner_work.pc_status())
            probe.side_effect=[(1,"")]
            self.assertIn("没有回应",await owner_work.pc_status())
            probe.reset_mock()
            ip.return_value="localhost; id"
            self.assertIn("无法核实",await owner_work.pc_status())
            probe.assert_not_awaited()

    async def test_agent_loop(self):
        import tempfile
        from pathlib import Path
        with tempfile.TemporaryDirectory() as tmp:
            bot=SimpleNamespace(group_ai=SimpleNamespace(config={}),settings={"database":str(Path(tmp)/"x.db"),
                "bot_roles":{"owners":["primary"]},"private_master_sha256":hashlib.sha256(b"primary").hexdigest()})
            with patch.object(owner_work,"call",new_callable=AsyncMock) as planner, patch.object(owner_console,"handle",new_callable=AsyncMock) as tool:
                planner.side_effect=[{"data":{"text":s}} for s in ('{"query":"电脑状态"}','{"query":"状态"}','{"query":"重启 生存"}')]
                tool.side_effect=["PC在线","SMP可用"]
                result=await owner_work.run_task(bot,"primary","看看电脑和服务器")
                self.assertEqual(tool.await_count,2)
                self.assertIn("SMP可用",result)
                self.assertIn("PC在线",planner.await_args_list[1].args[2]["messages"][1]["content"])

    async def test_owner_natural_reply(self):
        from mcqq.bot import QQBot
        from unittest.mock import Mock
        bot=SimpleNamespace(group_ai=SimpleNamespace(config={},history=None),afterglow=AsyncMock(),
            duplicate=Mock(return_value=False),settings={"bot_roles":{"owners":["primary"]},
            "private_master_sha256":hashlib.sha256(b"primary").hexdigest()})
        bot.afterglow.respond.return_value="在呀"
        with patch.object(private_route,"call",new_callable=AsyncMock) as classify, patch.object(owner_work,"pc_status",new_callable=AsyncMock,return_value="实测在线"):
            for text,action,observation in [("你好","无",None),("我电脑开着吗","电脑状态","实测在线")]:
                classify.return_value={"data":{"text":action}}
                msg=SimpleNamespace(author=SimpleNamespace(user_openid="primary"),content=text,id=text,reply=AsyncMock(return_value={"id":"ok"}))
                await QQBot.on_c2c_message_create(bot,msg)
                self.assertEqual(msg.reply.await_args.kwargs["content"],"在呀")
                self.assertEqual(bot.afterglow.respond.await_args.kwargs["observation"],observation)
            self.assertEqual(classify.await_count,2)
