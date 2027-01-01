from datetime import datetime
import io
from pathlib import Path
from types import SimpleNamespace
import tempfile
import unittest
from unittest.mock import AsyncMock, patch

from mcqq.feature_policy import ZONE
from mcqq.group_agent import GroupAgent
from mcqq.group_ai import History
from mcqq.llm_context import REQUEST_SCOPE, request_scope
from mcqq.llm_memory import image_part
from PIL import Image


class PairTests(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        db = Path(tmp.name) / "test.db"
        self.ai = SimpleNamespace(config={"agent": {"groups": {"g": {"flirt_pair": ["a", "b"]}}}},
                                  history=History(db, db.parent / "images"))
        self.agent = GroupAgent(self.ai, str(db))
        self.now = datetime.now(ZONE)

    def record(self, event, who, text, age=0):
        self.ai.history.add(event, "g", who, text, created=self.now.timestamp()-age)

    async def test_pair_draw_once_and_cooldown(self):
        self.record("1", "b", "想你了", 2)
        self.record("2", "a", "<@b> 我也想你", 1)
        async def reply(*args):
            self.assertTrue(REQUEST_SCOPE.get()["pair_turn"])
            REQUEST_SCOPE.get()["successful"][0] = True
            return "主人又脸红了！"
        self.ai.reply = AsyncMock(side_effect=reply)
        with patch("mcqq.group_agent.secrets.randbelow", side_effect=[600,599,0]) as roll:
            for event, expected in [("2", False), ("2", False), ("3", True), ("4", False)]:
                result = await self.agent.handle("g","a",event,"我也想你","proactive",["1"],self.now,targets={"b"})
                self.assertEqual(bool(result),expected)
            self.assertEqual(roll.call_count,3)
        self.ai.reply.assert_awaited_once()

    def test_both_directions_and_exclusions(self):
        self.record("1","a","亲亲",3)
        self.record("2","b","抱抱",2)
        check = self.agent.pair_exchange
        self.assertTrue(check("g","b","抱抱",[],self.now,None))
        for group,who,text,quote,targets in [
                ("g","c","抱抱",[],None), ("other","b","抱抱",[],None),
                ("g","b","今晚开服吗",[],None), ("g","b","不要抱抱",[],None),
                ("g","b","抱抱",["2"],None), ("g","b","抱抱",[],{"c"})]:
            self.assertFalse(check(group,who,text,quote,self.now,targets))
        self.record("3","c","亲亲",1)
        self.record("4","b","抱抱")
        self.assertFalse(check("g","b","抱抱",[],self.now,None))

    async def test_normal_rate_and_skip(self):
        with patch("mcqq.group_agent.secrets.randbelow", return_value=15):
            self.assertFalse(self.agent.claim("g","event","proactive",self.now))
        messages = [{"role":"system", "content": "群聊"}, {"role":"user", "content":"你好"}]
        self.ai.complete = AsyncMock(return_value="[SKIP]")
        with request_scope(trigger="proactive",pair_turn=True):
            self.assertIsNone(await self.agent.run("g",messages,100,False))
        self.assertIn("始终尊敬",messages[0]["content"])

    async def test_bare_mention_and_image(self):
        self.record("1","b","想你了",3)
        self.record("2","a","<@b>",2)
        self.assertTrue(self.agent.pair_exchange("g","a","",[],self.now,{"b"}))
        self.assertFalse(self.agent.pair_exchange("g","a","",[],self.now,{"c"}))
        self.record("3","b","")
        self.assertTrue(self.agent.pair_exchange("g","b","",[],self.now,None))
        data = io.BytesIO()
        Image.new("RGB",(10,10),"red").save(data,format="GIF",save_all=True,
            append_images=[Image.new("RGB",(10,10),"blue")])
        self.ai.history.attach_image("3",data.getvalue())
        image = self.ai.history.lookup_message("g","3")[2]
        with request_scope(pair_turn=True):
            self.assertTrue(image_part(self.ai,"g",image)["image_url"].startswith("data:image/jpeg"))

    def test_expired_context_is_ignored(self):
        self.record("1","b","想你了",125)
        self.record("2","a","<@b>")
        self.assertFalse(self.agent.pair_exchange("g","a","",[],self.now,{"b"}))
