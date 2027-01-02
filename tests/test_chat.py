import asyncio
import tempfile
import unittest
from collections import OrderedDict
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock, patch

from aiohttp.test_utils import TestClient, TestServer
from botpy.api import BotAPI
from botpy.errors import ServerError
from mcqq.bot import QQBot
from mcqq.service import create_app
from mcqq.store import Store

PLAYER = "12345678-1234-4234-8234-123456789abc"


class DeliveryTests(unittest.IsolatedAsyncioTestCase):
    async def test_failed_ack_retries_without_resending(self):
        bot = QQBot.__new__(QQBot)
        bot.call_service = AsyncMock(side_effect=[TimeoutError(), {}, {}])
        bot.deliver_game_chat = AsyncMock()
        items = [dict(id=i, group="mc") for i in (1, 2)]
        completed, retry = set(), {}
        await bot.deliver_chat_group(items, completed, retry)
        self.assertIn("mc", retry)
        retry.clear()
        await bot.deliver_chat_group(items, completed, retry)
        self.assertEqual([c.args[0] for c in bot.deliver_game_chat.await_args_list], items)
        self.assertEqual(bot.call_service.await_count, 3)

    async def test_group_failures_do_not_block_other_groups(self):
        bot = QQBot.__new__(QQBot)
        sent, acked = [], []
        messages = [dict(id=i, group=g) for i, g in enumerate(["left", "busy", "mc", "busy", "mc"])]
        polls = 0

        async def service(path, data):
            nonlocal polls
            if path.endswith("ack-qq"):
                acked.extend(data["ids"])
                return
            polls += 1
            if polls == 3:
                raise asyncio.CancelledError
            return {"messages": [m for m in messages if m["id"] not in acked]}

        async def send(item):
            sent.append(item["id"])
            if item["group"] == "left":
                raise ServerError("消息发送失败，机器人非群成员")
            if item["group"] == "busy":
                raise asyncio.TimeoutError

        bot.call_service = service
        bot.deliver_game_chat = send
        with patch("mcqq.bot.asyncio.sleep", new_callable=AsyncMock) as sleep:
            with self.assertRaises(asyncio.CancelledError):
                await bot.chat_delivery()
        self.assertEqual([c.args[0] for c in sleep.await_args_list], [1, 1])
        self.assertCountEqual(sent, [0, 1, 2, 4])
        self.assertCountEqual(acked, [0, 2, 4])
        self.assertLess(sent.index(2), sent.index(4))


class ChatTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.cfg = dict(database=str(Path(self.temp.name)/"db"), app_id="app", allowed_groups=["group"],
                        bot_token="b"*40, proxy_token="p"*40, chat_bridge={"servers": ["lobby", "survival", "bw"],
                                                                            "command_targets": ["lobby", "survival", "proxy"]},
                        bot_roles={"owners": ["owner"], "admins": ["admin"]})
        self.client = TestClient(TestServer(create_app(self.cfg)))
        await self.client.start_server()

    async def asyncTearDown(self):
        await self.client.close()
        self.temp.cleanup()

    async def post(self, route, payload, proxy=False):
        response = await self.client.post("/v1/chat/"+route, json=payload,
                                          headers={"Authorization": "Bearer "+self.cfg["proxy_token" if proxy else "bot_token"]})
        return response

    def qq(self, **extra):
        return dict(app_id="app", group_openid="group", member_openid="member", event_id="qq1", text="hello  /op @a %name% & 任意符号", **extra)

    async def test_scope_dedup_identity_and_ack(self):
        self.assertEqual((await self.post("from-qq", self.qq(), True)).status, 401)
        self.assertEqual((await self.post("to-game", {})).status, 401)
        bad = self.qq(); bad["group_openid"] = "elsewhere"
        self.assertEqual((await self.post("from-qq", bad)).status, 409)
        for _ in range(2): self.assertEqual((await self.post("from-qq", self.qq())).status, 200)
        messages = (await (await self.post("to-game", {}, True)).json())["messages"]
        self.assertEqual(len(messages), 1)
        self.assertEqual(messages[0]["qq_id"], "member")
        self.assertEqual(messages[0]["text"], self.qq()["text"])
        await self.post("ack-game", {"ids": [messages[0]["id"]]}, True)
        self.assertEqual((await (await self.post("to-game", {}, True)).json())["messages"], [])

    async def test_bound_player_name_qq_nickname_and_server_scope(self):
        store = Store(self.cfg["database"])
        store.bind(dict(app_id="app", group_openid="group", member_openid="member", event_id="bind", action="bind", platform="java", name="Steve"),
                   dict(uuid=PLAYER, name="Steve", platform="java"))
        for event, fields in (
            ("first", {"nickname": "QQ 名字", "role": "admin"}),
            ("card", {"nickname": "QQ 名字", "group_nickname": "群昵称", "role": "admin"}),
            ("cached", {"nickname": "更新的 QQ 名字", "role": "admin"}),
        ):
            self.assertEqual((await self.post("from-qq", dict(self.qq(**fields), event_id=event))).status, 200)
        messages = (await (await self.post("to-game", {}, True)).json())["messages"]
        self.assertEqual([(m["uuid"], m["name"], m["role"], m["qq_id"]) for m in messages], [
            (PLAYER, "Steve", "admin", "member"),
            (PLAYER, "群昵称", "admin", "member"),
            (PLAYER, "群昵称", "admin", "member"),
        ])
        game = dict(uuid=PLAYER, name="Steve", server="other", event_id="game1", text="/op  @a %s & !")
        self.assertEqual((await self.post("from-game", game, True)).status, 403)
        game["server"] = "survival"
        self.assertEqual((await self.post("from-game", game, True)).status, 200)
        self.assertEqual((await (await self.post("to-qq", {})).json())["messages"][0]["text"], "[游戏内]群昵称:"+game["text"])

    async def test_unbound_sender_names_are_scoped_to_the_source_group(self):
        self.cfg["allowed_groups"] = ["group", "other"]
        cases = (
            ("other", {"group_nickname": "乙群昵称", "nickname": "QQ 全局名"}, "乙群昵称"),
            ("group", {"nickname": "QQ 全局名"}, "QQ 全局名"),
            ("group", {"group_nickname": "甲群昵称", "nickname": "QQ 全局名"}, "甲群昵称"),
            ("group", {"nickname": "QQ 新名字", "group_nickname": "  "}, "甲群昵称"),
            ("group", {"group_nickname": "甲群新昵称", "nickname": "QQ 新名字"}, "甲群新昵称"),
            ("other", {}, "乙群昵称"),
            ("group", {"nickname": "PRIVATE-MEMBER-ID", "group_nickname": "private-member-id",
                       "member_openid": "private-member-id"}, "群友"),
        )
        for index, (group, fields, _) in enumerate(cases):
            data = {**self.qq(), **fields, "group_openid": group, "event_id": f"event-{index}"}
            self.assertEqual((await self.post("from-qq", data)).status, 200)
        messages = (await (await self.post("to-game", {}, True)).json())["messages"]
        self.assertEqual([(m["uuid"], m["name"]) for m in messages], [
            ("", expected) for _, _, expected in cases
        ])

    async def test_explicit_group_routes_and_alias(self):
        self.cfg["allowed_groups"] = ["group", "other"]
        self.cfg["chat_bridge"].update(inbound_groups=["group"], group_aliases={"group": "测试群"})
        forbidden = self.qq(); forbidden["group_openid"] = "other"
        self.assertEqual((await self.post("from-qq", forbidden)).status, 403)
        self.assertEqual((await self.post("from-qq", self.qq())).status, 200)
        incoming = (await (await self.post("to-game", {}, True)).json())["messages"]
        self.assertEqual(incoming[0]["group_name"], "测试群")
        game = dict(uuid=PLAYER, name="Steve", server="lobby", event_id="target", text="hello", group="other")
        self.assertEqual((await self.post("from-game", game, True)).status, 200)
        outgoing = (await (await self.post("to-qq", {})).json())["messages"]
        self.assertEqual([item["group"] for item in outgoing], ["other"])
        game.update(group="unknown", event_id="bad")
        self.assertEqual((await self.post("from-game", game, True)).status, 403)

    async def test_independent_direction_lists_and_target_restriction(self):
        self.cfg["allowed_groups"] = ["group", "other"]
        self.cfg["chat_bridge"].update(inbound_groups=["group"], outbound_groups=["other"])
        self.assertEqual((await self.post("from-qq", self.qq())).status, 200)
        game = dict(uuid=PLAYER, name="Steve", server="lobby", event_id="broadcast", text="hello")
        self.assertEqual((await self.post("from-game", game, True)).status, 200)
        messages = (await (await self.post("to-qq", {})).json())["messages"]
        self.assertEqual([m["group"] for m in messages], ["other"])
        game.update(event_id="blocked", group="group")
        self.assertEqual((await self.post("from-game", game, True)).status, 403)
        self.cfg["chat_bridge"]["outbound_groups"] = []
        game.update(event_id="none", group="")
        self.assertEqual((await self.post("from-game", game, True)).status, 200)
        self.assertEqual(len((await (await self.post("to-qq", {})).json())["messages"]), 1)

    async def test_said_mention_checks_group_and_uses_botpy_markdown(self):
        self.cfg["allowed_groups"] = ["group", "other"]
        self.cfg["chat_bridge"]["mention_groups"] = ["group", "other"]
        member = "A" * 32
        for group, sender in [("group", member), ("other", "B" * 32)]:
            data = self.qq(nickname="QQ昵称", group_nickname="同名 群友")
            data.update(group_openid=group, member_openid=sender, text=f'hi <@!{sender}>')
            self.assertEqual((await self.post("from-qq", data)).status, 200)
        incoming = (await (await self.post("to-game", {}, True)).json())["messages"]
        self.assertEqual(incoming[0]["mention_name"], "同名 群友")
        self.assertEqual(incoming[0]["text"], "hi @群成员")
        token = incoming[0]["mention_ref"]
        self.assertRegex(token, r"^[0-9a-f]{16}$")
        self.assertNotEqual(token, incoming[1]["mention_ref"])

        game = dict(uuid=PLAYER, name="Steve", server="lobby", event_id="mention",
                    text=f'hi @同名 群友〔qq:{token}〕 <qqbot-at-everyone /> <@all> @everyone')
        self.assertEqual((await self.post("from-game", game, True)).status, 200)
        outgoing = (await (await self.post("to-qq", {})).json())["messages"]
        self.assertEqual([item["group"] for item in outgoing], ["group", "other"])
        self.assertNotIn("mention", outgoing[1])
        self.assertNotIn(token, outgoing[0]["text"])
        self.assertNotIn("<", outgoing[0]["text"])
        self.assertNotIn("@everyone", outgoing[0]["text"])

        bot = QQBot.__new__(QQBot)
        bot.settings = self.cfg
        state = {"allow_proactive_msg": True, "member_openid": "C" * 32}
        profile = {"member_openid": member, "bot": False}
        request = AsyncMock(side_effect=[state, profile, {}])
        bot.api = BotAPI(SimpleNamespace(request=request))
        await bot.deliver_game_chat(outgoing[0])
        self.assertEqual([call.args[0].url.rsplit("/v2/", 1)[-1] for call in request.await_args_list],
                         ["groups/group/bot_state", f"groups/group/members/{member}", "groups/group/messages"])
        body = request.await_args.kwargs["json"]
        self.assertEqual(body["msg_type"], 2)
        self.assertIsNone(body["msg_id"])
        content = body["markdown"]["content"]
        self.assertEqual(content.count("<"), 1)
        self.assertIn(f'hi <qqbot-at-user id="{member}" /> ', content)
        self.assertNotIn("@everyone", content)

        for checks in ([{"allow_proactive_msg": False}, {}],
                       [state, {"member_openid": "D" * 32, "bot": False}, {}],
                       [state, RuntimeError("member removed"), {}],
                       [state, {"member_openid": member, "bot": True}, {}]):
            request.side_effect = checks
            await bot.deliver_game_chat(outgoing[0])
            body = request.await_args.kwargs["json"]
            self.assertEqual(body["msg_type"], 0)
            self.assertEqual(body["content"], outgoing[0]["text"])
        request.side_effect = [state, profile, TimeoutError()]
        request.reset_mock()
        with self.assertRaises(TimeoutError):
            await bot.deliver_game_chat(outgoing[0])
        self.assertEqual(request.await_count, 3)

        for event, target, body in [
            ("other", "other", game["text"]),
            ("forged", "group", game["text"].replace(token, "0" * 16)),
            ("renamed", "group", game["text"].replace("同名 群友", "其他人")),
        ]:
            request_data = dict(game, event_id=event, group=target, text=body)
            self.assertEqual((await self.post("from-game", request_data, True)).status, 200)
        with Store(self.cfg["database"]).connect() as db:
            db.execute("UPDATE chat_mention_refs SET expires=0")
        self.assertEqual((await self.post("from-game", dict(game, event_id="expired", group="group"), True)).status, 200)
        outgoing = (await (await self.post("to-qq", {})).json())["messages"]
        self.assertTrue(all("mention" not in item for item in outgoing[1:]))

    async def test_invalid_outbound_configuration_rejected(self):
        for value in ("group", ["unknown"], None):
            cfg = dict(self.cfg, chat_bridge={"outbound_groups": value})
            with self.assertRaises(ValueError):
                create_app(cfg)

    async def test_group_role_is_trusted_bot_metadata(self):
        for role in ("member", "admin", "owner"):
            data = self.qq(role=role)
            data["event_id"] = role
            self.assertEqual((await self.post("from-qq", data)).status, 200)
        messages = (await (await self.post("to-game", {}, True)).json())["messages"]
        self.assertEqual([m["role"] for m in messages], ["member", "admin", "owner"])
        self.assertEqual((await self.post("from-qq", self.qq(role="invented"))).status, 400)
        self.assertEqual((await self.post("from-qq", self.qq(role="owner"), True)).status, 401)

    async def test_group_command_permission_is_independent_from_chat(self):
        bot = QQBot.__new__(QQBot)
        bot.settings = self.cfg
        bot.settings["chat_bridge"]["command_groups"] = ["other"]
        bot.call_service = AsyncMock()
        message = SimpleNamespace(content="/本群ID", group_openid="group",
                                  author=SimpleNamespace(member_openid="member"), id="event")
        self.assertEqual(await bot.group_response(message), "本群 group_openid：group")
        bot.call_service.assert_not_awaited()
        message.group_openid = "other"
        self.assertEqual(await bot.group_response(message), "本群 group_openid：other")
        bot.settings["chat_bridge"]["command_groups"] = "group"
        message.group_openid = "group"
        self.assertEqual(await bot.group_response(message), "本群 group_openid：group")
        message.content = "/帮助"
        self.assertEqual(await bot.group_response(message), "本群暂未开放机器人命令。")

    async def test_cross_group_message_preserves_spaces_and_checks_destination(self):
        from mcqq.commands import parse
        self.assertEqual(parse('/跨群信息 [朋友群]  hello /op @a !'),
                         ('cross_group', '朋友群', 'hello /op @a !'))
        self.assertEqual(parse('/跨群信息 朋友群 hello !'),
                         ('cross_group_implicit', '朋友群', '朋友群 hello !'))
        self.assertEqual(parse('/跨群信息 ALL hello'), ('cross_group', 'ALL', 'hello'))
        self.assertEqual(parse('/跨群信息'), ('cross_group_list', None, None))
        self.cfg['allowed_groups'] = ['group', 'other']
        self.cfg['chat_bridge']['outbound_groups'] = ['other']
        self.cfg['chat_bridge']['group_aliases'] = {'other': '朋友群'}
        bot = QQBot.__new__(QQBot)
        bot.settings = self.cfg
        bot.api = SimpleNamespace(post_group_message=AsyncMock())
        bot.group_name = AsyncMock(return_value='官方群名')
        message = SimpleNamespace(content='/跨群信息 [朋友群] hello /op @a !',
                                  group_openid='group', author=SimpleNamespace(member_openid='member', nickname='小明'), id='cross1')
        self.assertEqual(await bot.group_response(message), '已发送到 1 个群。')
        bot.api.post_group_message.assert_awaited_once_with(group_openid='other', msg_type=0,
                                                               content='【跨群信息｜官方群名】小明：hello /op @a !')
        message.content = '/跨群信息 [unknown] hello'
        self.assertIn('目标群未找到', await bot.group_response(message))
        message.content = '/跨群信息'
        self.assertIn('朋友群：other', await bot.group_response(message))
        self.cfg['chat_bridge']['outbound_groups'] = ['group', 'other']
        message.content = '/跨群信息 ALL hello everyone'
        bot.api.post_group_message.reset_mock()
        self.assertEqual(await bot.group_response(message), '已发送到 1 个群。')
        bot.api.post_group_message.assert_awaited_once_with(
            group_openid='other', msg_type=0, content='【跨群信息｜官方群名】小明：hello everyone')
        message.content = '/跨群信息 朋友群 hello  world'
        self.assertEqual(await bot.group_response(message), '已发送到 1 个群。')
        self.assertTrue(bot.api.post_group_message.await_args.kwargs['content'].endswith('hello  world'))
        for body in ('你好', 'hello  everyone'):
            message.content = '/跨群信息 ' + body
            response = await bot.group_response(message)
            self.assertTrue(response.startswith('已发送到 1 个群。\n⚠️'))
            self.assertIn('/跨群信息 群别名 信息', response)
            self.assertTrue(bot.api.post_group_message.await_args.kwargs['content'].endswith('：' + body))
        bot.api.post_group_message.reset_mock()
        message.content = '/跨群信息 [朋友群'
        self.assertIn('格式', await bot.group_response(message))
        message.content = '/跨群信息 ' + 'A' * 32 + ' 给指定群'
        self.assertIn('目标群未找到', await bot.group_response(message))
        bot.api.post_group_message.assert_not_awaited()

    def cross_group_bot(self):
        self.cfg['allowed_groups'] = ['group', 'other', 'third']
        self.cfg['chat_bridge']['group_aliases'] = {'group': '一群', 'other': '二群', 'third': 'MC群'}
        bot = QQBot.__new__(QQBot)
        bot.settings = self.cfg
        bot.seen = OrderedDict()
        bot.api = SimpleNamespace(post_group_message=AsyncMock(), post_group_file=AsyncMock())
        bot.group_name = AsyncMock(return_value='')
        bot.reply_group_text = AsyncMock()
        bot.relay_group = AsyncMock()
        return bot

    @staticmethod
    def cross_group_message(event, text, *, group='group', member='member', raw=None):
        return SimpleNamespace(id=event, content=text, group_openid=group, raw_data=raw or {},
                               author=SimpleNamespace(member_openid=member, nickname='小明'))

    async def test_game_relay_converts_mentions_and_sends_group_card(self):
        bot = self.cross_group_bot()
        bot.call_service = AsyncMock(return_value={})
        member = "A" * 32
        text = f"<@{member}> <@{'B' * 32}> 你好"
        message = self.cross_group_message("mention", text, raw={
            "content": text,
            "author": {"card": "群内发件人", "nickname": "全局昵称"},
            "mentions": [{"member_openid": member, "member_nickname": "群内称呼"}],
        })
        await QQBot.relay_group(bot, message)
        path, payload = bot.call_service.call_args.args
        self.assertEqual(path, "/v1/chat/from-qq")
        self.assertEqual(payload["text"], "[tag 群内称呼] [tag 未知群成员] 你好")
        self.assertEqual(payload["group_nickname"], "群内发件人")
        self.assertEqual(payload["nickname"], "小明")

    async def test_game_relay_adds_one_same_group_reply_excerpt(self):
        from mcqq.qq_reply import RecentGroupMessages

        bot = self.cross_group_bot()
        bot.recent_group_messages = RecentGroupMessages()
        bot.relay_group = QQBot.relay_group.__get__(bot)
        bot.call_service = AsyncMock(return_value={})
        sender_id = "A" * 32
        original = self.cross_group_message("original", "出发", raw={
            "content": f"出发 <@{sender_id}>",
            "message_scene": {"ext": ["msg_idx=original-index"]},
            "author": {"member_nickname": "群内原作者", "member_openid": sender_id},
        })
        await bot.on_group_message_create(original)
        reply = {"content": "收到", "message_type": 103,
                 "message_scene": {"ext": ["msg_idx=reply-index", "ref_msg_idx=original-index"]},
                 "msg_elements": [{"msg_idx": "original-index", "content": "出发",
                                   "attachments": [{"content_type": "image/png", "url": "https://qpic.cn/a.png"}]}]}
        await bot.on_group_message_create(self.cross_group_message("reply", "收到", raw=reply))
        payload = bot.call_service.call_args.args[1]
        self.assertEqual(payload["text"], "收到 [回复 群内原作者:出发 @群成员]")
        self.assertEqual(payload["media"], [])
        self.assertNotIn(sender_id, payload["text"])

        await bot.on_group_message_create(self.cross_group_message("foreign", "收到", group="other", raw={
            "content": "收到", "message_reference": {"message_id": "original", "group_openid": "group"},
            "referenced_message": {"group_openid": "group", "content": "出发"},
        }))
        self.assertEqual(bot.call_service.call_args.args[1]["text"], "收到")
        await bot.on_group_message_create(self.cross_group_message("uncached", "收到", group="other", raw={
            "content": "收到", "message_reference": {"message_id": "original"},
        }))
        self.assertEqual(bot.call_service.call_args.args[1]["text"], "收到")

        inline = {"content": "收到", "message_type": 103, "ref_msg_idx": "inline-index",
                  "msg_elements": [{"msg_idx": "inline-index", "author": {"username": sender_id},
                                    "content": f"联系 {sender_id}"}]}
        await bot.on_group_message_create(self.cross_group_message("inline", "收到", raw=inline))
        self.assertEqual(bot.call_service.call_args.args[1]["text"], "收到 [回复 群友:联系 [已隐藏]]")

    async def test_cross_group_mode_renewal_scope_and_expiry(self):
        bot = self.cross_group_bot()
        message = self.cross_group_message
        with patch('mcqq.bot.time.monotonic', return_value=100) as clock:
            start = message('start', '/跨群信息 临时全量模式 一群, 二群,other')
            await bot.on_group_message_create(start)
            self.assertIn('2 小时', bot.reply_group_text.await_args.args[1])
            bot.reply_group_text.reset_mock()
            first = message('first', '这是一段\n普通聊天')
            await bot.on_group_message_create(first)
            await bot.on_group_at_message_create(first)
            bot.api.post_group_message.assert_awaited_once_with(
                group_openid='other', msg_type=0, content='【跨群信息｜一群】小明：这是一段\n普通聊天')
            bot.reply_group_text.assert_not_awaited()
            another = message('another', '其他人发言', member='different')
            await bot.on_group_message_create(another)
            bot.relay_group.assert_awaited_once_with(another)
            clock.return_value = 200
            await bot.on_group_message_create(message('renew', '/跨群信息 临时全量模式 MC群'))
            await bot.on_group_message_create(message('invalid', '/跨群信息 临时全量模式 二群,未知群'))
            self.assertIn('未知群', bot.reply_group_text.await_args.args[1])
            clock.return_value = 7399
            await bot.on_group_message_create(message('still-active', '续期内'))
            self.assertEqual(bot.api.post_group_message.await_args.kwargs['group_openid'], 'third')
            clock.return_value = 7400
            expired = message('expired', '刚刚到期')
            await bot.on_group_message_create(expired)
            bot.relay_group.assert_awaited_with(expired)

    async def test_cross_group_mode_all_failures_and_stop(self):
        bot = self.cross_group_bot()
        message = self.cross_group_message
        await bot.on_group_message_create(message('start', '/跨群信息 临时全量模式'))
        bot.reply_group_text.reset_mock()
        bot.api.post_group_message.side_effect = [{}, RuntimeError('QQ send failed')]
        with self.assertLogs('mcqq.bot', level='ERROR'):
            await bot.on_group_message_create(message('partial', '部分成功'))
        self.assertEqual([call.kwargs['group_openid'] for call in bot.api.post_group_message.await_args_list],
                         ['other', 'third'])
        self.assertIn('发送失败：MC群', bot.reply_group_text.await_args.args[1])
        await bot.on_group_message_create(message('stop', '/跨群信息 结束全量模式'))
        normal = message('normal', '已结束')
        await bot.on_group_message_create(normal)
        bot.relay_group.assert_awaited_once_with(normal)

    async def test_cross_group_stop_cancels_pending_scope_lookup(self):
        bot = self.cross_group_bot()
        message = self.cross_group_message
        lookup_started = asyncio.Event()
        lookup_result = asyncio.get_running_loop().create_future()

        async def resolve(_):
            lookup_started.set()
            return await lookup_result

        bot.match_cross_groups = resolve
        start = asyncio.create_task(bot.on_group_message_create(
            message('start', '/跨群信息 临时全量模式 等待群名查询')))
        await asyncio.wait_for(lookup_started.wait(), 1)
        await bot.on_group_message_create(message('stop', '/跨群信息 结束全量模式'))
        lookup_result.set_result(['other'])
        await start
        normal = message('normal', '停止后继续聊天')
        await bot.on_group_message_create(normal)
        bot.api.post_group_message.assert_not_awaited()
        bot.relay_group.assert_awaited_once_with(normal)

    async def test_cross_group_mode_can_be_managed_for_a_mentioned_member(self):
        bot = self.cross_group_bot()
        bot.role_for = AsyncMock(return_value="member")
        message = self.cross_group_message
        subject = "A" * 32
        mention = "<@!" + subject + ">"
        enable = "/跨群信息 临时全量模式 二群,third !" + mention
        stop = "/跨群信息 结束全量模式 " + mention
        await bot.on_group_message_create(message("rejected-start", enable))
        self.assertIn("只有 Bot 主人或管理员", bot.reply_group_text.await_args.args[1])
        self.assertIsNone(bot.active_cross_group_mode(subject))

        bot.role_for.return_value = "admin"
        await bot.on_group_message_create(message("admin-start", enable, member="admin"))
        bot.role_for.assert_awaited_with("group", "admin")
        self.assertIn("为指定成员开启", bot.reply_group_text.await_args.args[1])
        self.assertIsNone(bot.active_cross_group_mode("admin"))
        bot.reply_group_text.reset_mock()
        await bot.on_group_message_create(message("forward", "正在聊天", member=subject.lower()))
        self.assertEqual([item.kwargs["group_openid"] for item in bot.api.post_group_message.await_args_list],
                         ["other", "third"])
        bot.reply_group_text.assert_not_awaited()

        bot.role_for.return_value = "member"
        await bot.on_group_message_create(message("rejected-stop", stop))
        self.assertIsNotNone(bot.active_cross_group_mode(subject))
        bot.role_for.return_value = "owner"
        await bot.on_group_message_create(message("owner-stop", stop, member="owner"))
        self.assertIn("结束指定成员", bot.reply_group_text.await_args.args[1])
        self.assertIsNone(bot.active_cross_group_mode(subject))

        raw = {"mentions": [{"member_openid": subject}]}
        await bot.on_group_message_create(message(
            "owner-all", "/跨群信息 临时全量模式 !@群友", member="owner", raw=raw))
        self.assertIsNone(bot.active_cross_group_mode(subject)[1])

    async def test_cross_group_quote_uses_qq_receipt_and_takes_priority_over_mode(self):
        bot = self.cross_group_bot()
        message = self.cross_group_message
        bot.api.post_group_message.return_value = {'id': 'sent', 'ext_info': {'ref_idx': 'REFIDX_sent'}}
        await bot.on_group_message_create(message('send', '/跨群信息 二群 你好'))
        await bot.on_group_message_create(message('start', '/跨群信息 临时全量模式 MC群', group='other'))
        bot.reply_group_text.reset_mock()
        bot.api.post_group_message.reset_mock()
        quote = {'message_scene': {'ext': ['msg_idx=REFIDX_reply', 'ref_msg_idx=REFIDX_sent']},
                 'msg_elements': [{'msg_idx': 'REFIDX_sent', 'content': '【跨群信息｜一群】小明：你好'}]}
        response = message('reply', '收到', group='other', raw=quote)
        await bot.on_group_message_create(response)
        await bot.on_group_at_message_create(response)
        bot.api.post_group_message.assert_awaited_once_with(
            group_openid='group', msg_type=0, content='【跨群信息｜二群】小明：收到')
        bot.reply_group_text.assert_not_awaited()
        for group, raw in (('third', quote), ('other', {'msg_elements': quote['msg_elements']})):
            unrelated = message('unrelated-' + group, '普通引用', group=group, member='other-user', raw=raw)
            await bot.on_group_message_create(unrelated)
            bot.relay_group.assert_awaited_with(unrelated)

    async def test_cross_group_mode_forwards_attachments_without_copying_quoted_content(self):
        bot = self.cross_group_bot()
        message = self.cross_group_message
        await bot.on_group_message_create(message('start', '/跨群信息 临时全量模式 二群'))
        bot.reply_group_text.reset_mock()
        bot.api.post_group_file.return_value = {'file_info': 'uploaded-image'}
        image_url = 'https://multimedia.nt.qq.com.cn/image'
        raw = {'attachments': [{'content_type': 'image/png', 'url': image_url}],
               'msg_elements': [{'content': '被引用的正文'}]}
        await bot.on_group_message_create(message('image', '', raw=raw))
        bot.api.post_group_file.assert_awaited_once_with(group_openid='other', file_type=1, url=image_url)
        bot.api.post_group_message.assert_awaited_once_with(
            group_openid='other', msg_type=7, content='【跨群信息｜一群】小明：',
            media={'file_info': 'uploaded-image'})
        bot.reply_group_text.assert_not_awaited()

    async def test_cross_group_mode_skips_local_only_scope_and_keeps_normal_chat(self):
        bot = self.cross_group_bot()
        message = self.cross_group_message
        await bot.on_group_message_create(message('start', '/跨群信息 临时全量模式 一群', group='other'))
        bot.reply_group_text.reset_mock()

        local = message('local', '在一群发言')
        await bot.on_group_message_create(local)
        bot.api.post_group_message.assert_not_awaited()
        bot.reply_group_text.assert_not_awaited()
        bot.relay_group.assert_awaited_once_with(local)

        await bot.on_group_message_create(message('remote', '回到二群发言', group='other'))
        bot.api.post_group_message.assert_awaited_once_with(
            group_openid='group', msg_type=0, content='【跨群信息｜二群】小明：回到二群发言')

    async def test_cross_group_sticker_caption_and_mentions(self):
        bot = self.cross_group_bot()
        message = self.cross_group_message
        target, cached, unknown = 'A' * 32, 'B' * 32, 'C' * 32
        history = SimpleNamespace(profile_name=Mock(side_effect=lambda group, member:
            '芹菜' if (group, member) == ('other', cached) else ''))
        await bot.on_group_message_create(message('start', '/跨群信息 临时全量模式 一群', group='other'))
        bot.group_ai = SimpleNamespace(history=history, capture=AsyncMock())
        bot.reply_group_text.reset_mock()
        bot.api.post_group_file.return_value = {'file_info': 'uploaded-image'}
        url = 'https://multimedia.nt.qq.com.cn/sticker'
        raw = {'mentions': [{'member_openid': target, 'member_nickname': '对立酱'}],
               'attachments': [{'content_type': 'image/png', 'url': url}]}
        sticker = '<faceType=6,faceId="0",ext="eyJ0ZXh0IjoiIn0=">'
        text = f'<@{target.lower()}> {sticker} <@!{cached}> <@{unknown}> 继续聊'
        await bot.on_group_message_create(message('sticker', text, group='other', raw=raw))
        bot.api.post_group_file.assert_awaited_once_with(group_openid='group', file_type=1, url=url)
        bot.api.post_group_message.assert_awaited_once_with(
            group_openid='group', msg_type=7,
            content='【跨群信息｜二群】小明：[tag 对立酱] [表情包] [tag 芹菜] [tag 未知群成员] 继续聊',
            media={'file_info': 'uploaded-image'})
        bot.reply_group_text.assert_not_awaited()

        await bot.on_group_message_create(message('mention-only', f'<@{cached}>', group='other'))
        bot.api.post_group_message.assert_awaited_with(
            group_openid='group', msg_type=0, content='【跨群信息｜二群】小明：[tag 芹菜]')
        await bot.on_group_message_create(message('face-only', '{"faceType":6,"faceId":"0"}', group='other'))
        bot.api.post_group_message.assert_awaited_with(
            group_openid='group', msg_type=0, content='【跨群信息｜二群】小明：[表情包]')

    async def test_remote_command_requires_binding_and_backend_token(self):
        identity = dict(app_id='app', group_openid='group', member_openid='member', event_id='cmd1',
                        command='/say  hi ! @a', target='survival', mode='player')
        response = await self.client.post('/v1/command/submit', json=identity,
                                          headers={'Authorization': 'Bearer ' + self.cfg['bot_token']})
        self.assertEqual(response.status, 409)
        Store(self.cfg['database']).bind(dict(app_id='app', group_openid='group', member_openid='member',
                                              event_id='bind', action='bind', platform='java', name='Steve'),
                                         dict(uuid=PLAYER, name='Steve', platform='java'))
        async def command(route, body, proxy=False):
            return await self.client.post('/v1/command/' + route, json=body,
                headers={'Authorization': 'Bearer ' + self.cfg['proxy_token' if proxy else 'bot_token']})
        self.assertEqual((await command('submit', identity)).status, 200)
        self.assertEqual((await command('poll', {'server': 'survival'})).status, 401)
        batch = await (await command('poll', {'server': 'survival'}, True)).json()
        self.assertEqual(batch['commands'][0]['command'], identity['command'])
        self.assertEqual((await (await command('poll', {'server': 'survival'}, True)).json())['commands'], [])
        self.assertEqual((await command('complete', {'server': 'survival', 'event': 'cmd1', 'result': '已执行'}, True)).status, 200)
        self.assertEqual((await (await command('result', identity)).json())['results'][0]['result'], '已执行')

    async def test_console_command_roles_and_all_targets(self):
        async def command(route, body, proxy=False):
            return await self.client.post('/v1/command/' + route, json=body,
                headers={'Authorization': 'Bearer ' + self.cfg['proxy_token' if proxy else 'bot_token']})
        data = dict(app_id='app', group_openid='group', event_id='admin1', command='/say  hi !',
                    target='survival', mode='console', member_openid='member')
        self.assertEqual((await command('submit', data)).status, 403)
        data['member_openid'] = 'admin'
        self.assertEqual((await command('submit', data)).status, 200)
        data.update(event_id='admin2', target='proxy')
        self.assertEqual((await command('submit', data)).status, 403)
        data.update(event_id='owner1', target='ALL', member_openid='owner')
        self.assertEqual((await command('submit', data)).status, 200)
        for server in ('lobby', 'survival', 'proxy'):
            batch = await (await command('poll', {'server': server}, True)).json()
            self.assertTrue(any(job['event'] == 'owner1' and job['mode'] == 'console' for job in batch['commands']))
            await command('complete', {'server': server, 'event': 'owner1', 'result': 'ok'}, True)
        result = await (await command('result', data)).json()
        self.assertEqual(result['state'], 'done')
        self.assertEqual([item['server'] for item in result['results']], ['lobby', 'proxy', 'survival'])

    async def test_owner_can_grant_and_revoke_admin_without_restart(self):
        from mcqq.bot import mentioned_member
        target = 'A' * 32
        message = SimpleNamespace(raw_data={}, content='/设bot管理 <@!' + target + '>')
        self.assertEqual(mentioned_member(message, '<@!' + target + '>'), target)
        async def command(route, body):
            return await self.client.post('/v1/command/' + route, json=body,
                headers={'Authorization': 'Bearer ' + self.cfg['bot_token']})
        role = dict(app_id='app', group_openid='group', member_openid='member', event_id='role1',
                    target_member_openid=target, action='add')
        self.assertEqual((await command('admin', role)).status, 403)
        role['member_openid'] = 'owner'
        self.assertEqual((await command('admin', role)).status, 200)
        issued = dict(app_id='app', group_openid='group', member_openid=target, event_id='issued1',
                      mode='console', target='lobby', command='/say hi')
        self.assertEqual((await command('submit', issued)).status, 200)
        issued.update(event_id='issued2', target='ALL')
        self.assertEqual((await command('submit', issued)).status, 403)
        role.update(event_id='role2', action='remove')
        self.assertEqual((await command('admin', role)).status, 200)
        issued.update(event_id='issued3', target='lobby')
        self.assertEqual((await command('submit', issued)).status, 403)

    def test_machine_status_format(self):
        from mcqq.system_info import format_system_info
        self.assertEqual(format_system_info('Ubuntu 26.04', 90182, 8*1048576, 3*1048576,
                                            'abc1234 (101)', '123abcd（8）', '4.27.4', '0.3.7'),
                         '【圣旮旯通用式状态】\n系统：Ubuntu 26.04\n框架版本号：2.0\nQQ桥版本：abc1234 (101)\n'
                         'Master版本：123abcd（8）\nAstrBot接入：4.27.4\nAfterglow接入：0.3.7\n'
                         '已运作：1天1小时3分钟\n记忆体：5.0/8.0 GiB（62%）')

    async def test_group_intelligence_shortcuts_warn_and_use_normal_handlers(self):
        bot = self.cross_group_bot()
        bot.daily_reports = SimpleNamespace()
        bot.group_ai = SimpleNamespace(capture=AsyncMock())
        bot.manual_group_report = AsyncMock()
        bot.run_group_plugin = AsyncMock()
        mention = "<@!" + "A" * 32 + ">"
        star = self.cross_group_message("star", "/群情报")
        profile = self.cross_group_message("profile", "/群情报 " + mention)

        await bot.on_group_message_create(star)
        await bot.on_group_at_message_create(star)
        await bot.on_group_message_create(profile)
        bot.manual_group_report.assert_awaited_once()
        self.assertEqual(bot.manual_group_report.await_args.args[0], star)
        bot.run_group_plugin.assert_awaited_once()
        self.assertEqual(bot.run_group_plugin.await_args.args[1:3], (mention, profile))
        self.assertEqual([call.args[1] for call in bot.reply_group_text.await_args_list],
                         ["⚠️ 这是非标准用法，建议使用：/群情报 今日",
                          "⚠️ 这是非标准用法，建议使用：/群情报 成员 " + mention])

    async def test_console_said_uses_console_identity(self):
        response = await self.post('from-game', dict(source='console', server='survival', event_id='console1',
                                                     text='hello  @a !'), True)
        self.assertEqual(response.status, 200)
        self.assertEqual((await (await self.post('to-qq', {})).json())['messages'][0]['text'],
                         '[Console]Console:hello  @a !')
        self.assertEqual((await (await self.post('to-game', {}, True)).json())['messages'][0]['source'], 'console')

    def test_format_config_preserves_other_settings(self):
        from deploy.configure_chat_format import updated
        text = 'globalChat="old"\nlocalChat="old"\ndefaultPrefix="[Member]"\nother="unchanged"\n'
        result = updated(text)
        self.assertIn('other="unchanged"', result)
        self.assertNotIn('[Member]', result)
        self.assertEqual(result.count('%mcqq_origin%'), 2)

    async def test_fallback_expiry_and_persistence(self):
        game = dict(uuid=PLAYER, name="Steve", server="bw", event_id="game1", text="test")
        await self.post("from-game", game, True)
        self.assertEqual((await (await self.post("to-qq", {})).json())["messages"][0]["text"], "[游戏内]Steve:test")
        with Store(self.cfg["database"]).connect() as db:
            db.execute("UPDATE chat_queue SET created=0")
        self.assertEqual((await (await self.post("to-qq", {})).json())["messages"], [])

    async def test_full_message_commands_self_echo_and_duplicate_at(self):
        bot = QQBot.__new__(QQBot)
        bot.settings = self.cfg
        bot.seen = OrderedDict()
        bot.call_service = AsyncMock(return_value={"ok": True})
        bot.group_response = AsyncMock(return_value="help")
        m = SimpleNamespace(id="1", content="hello", group_openid="group", author=SimpleNamespace(member_openid="member", bot=False, member_role="admin"), reply=AsyncMock())
        await bot.on_group_message_create(m)
        bot.call_service.assert_awaited_once()
        self.assertEqual(bot.call_service.call_args.args[1]["role"], "admin")
        bot.group_response.assert_not_awaited()
        await bot.on_group_at_message_create(m)
        m.reply.assert_not_awaited()
        m.id="2"; m.content="/群服互通"
        await bot.on_group_message_create(m)
        m.reply.assert_awaited_once_with(content="help")
        bot.call_service.reset_mock(); m.id="3"; m.content="hello"; m.author.bot=True
        await bot.on_group_message_create(m)
        bot.call_service.assert_not_awaited()

    async def test_empty_and_mention_only_messages_do_not_reply(self):
        bot = QQBot.__new__(QQBot)
        bot.settings = self.cfg
        bot.seen = OrderedDict()
        bot.group_response = AsyncMock(return_value="help")
        bot.relay_group = AsyncMock()
        m = SimpleNamespace(id="1", content="", author=SimpleNamespace(bot=False), reply=AsyncMock())
        await bot.on_group_message_create(m)
        m.id = "2"; m.content = "<@!123> "
        await bot.on_group_at_message_create(m)
        m.reply.assert_not_awaited()
        bot.group_response.assert_not_awaited()
        bot.relay_group.assert_not_awaited()
