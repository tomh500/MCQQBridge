import io
import json
from pathlib import Path
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import AsyncMock

from PIL import Image

from mcqq.group_ai import History
from mcqq.llm_memory import ContextCache, image_part, phase_memory, save_visual_answer, visual_context
from mcqq.llm_worker import validate_payload
from mcqq.llm_context import quoted_message_ids


class MemoryTests(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        root = Path(self.folder.name)
        self.history = History(root / "history.db", root / "images")
        self.ai = SimpleNamespace(history=self.history, context_cache=ContextCache(root / "cache.db"),
            check=lambda value: value, config={"compressed_context": {"enabled": True, "recent_messages": 30},
                                              "vision": {"enabled": True}},
            analyze_json=AsyncMock(return_value={"summary": "旧聊天摘要", "members": {"u1": "喜欢月球"}}))

    async def test_incremental_summary_reuses_database_cache(self):
        for index in range(70):
            self.history.add(str(index), "group", "member", f"message {index}")
        self.assertEqual(await phase_memory(self.ai, "group"), "旧聊天摘要")
        self.assertEqual(await phase_memory(self.ai, "group"), "旧聊天摘要")
        self.ai.analyze_json.assert_awaited_once()
        self.assertIn("message 0", self.ai.analyze_json.await_args.args[1])
        self.assertNotIn("message 69", self.ai.analyze_json.await_args.args[1])
        self.assertIsNone(self.ai.context_cache.get("other-group", "phase"))

    def test_relationship_is_scoped_to_one_group(self):
        from mcqq.group_agent import GroupAgent
        agent = object.__new__(GroupAgent)
        agent.ai = SimpleNamespace(config={"agent": {"groups": {"g": {"relationship_note": "群内关系"}}}})
        self.assertIn("群内关系", agent.persona("g", "角色"))
        self.assertNotIn("群内关系", agent.persona("other", "角色"))

    def test_context_separates_speaker_mentions_and_other_groups(self):
        self.history.add("a", "g", "a", "你好", display_name="阿甲")
        self.history.add("b", "g", "b", "你好", display_name="阿乙")
        self.history.save_summaries("g", [("a", "喜欢红石"), ("b", "喜欢建筑"), ("c", "喜欢钓鱼")])
        self.history.save_summaries("other", [("a", "喜欢种田")])
        self.assertEqual(self.history.recall("g", "阿乙喜欢什么", "a", contextual=True),
                         ["当前提问者本人：喜欢红石", '另一个成员"阿乙"：喜欢建筑'])
        self.history.add("c", "g", "c", "你好", display_name="阿乙")
        self.assertEqual(self.history.recall("g", "阿乙喜欢什么", "a", contextual=True),
                         ["当前提问者本人：喜欢红石"])

    async def test_visual_description_is_persisted_and_image_not_reuploaded(self):
        image = io.BytesIO()
        Image.new("RGB", (2, 2), "red").save(image, format="PNG")
        self.history.add("event", "group", "member", "图片")
        self.history.attach_image("event", image.getvalue())
        rows = self.history.recent("group")
        descriptions, parts, owners = await visual_context(self.ai, "group", rows)
        self.assertEqual(len(parts), 1)
        validate_payload({"messages": [{"role": "user", "content": parts}], "max_tokens": 100})
        answer = await save_visual_answer(self.ai, "group", json.dumps({"reply": "看到了", "images": ["红色方块"]}), owners)
        self.assertEqual(answer, "看到了")
        descriptions, parts, _ = await visual_context(self.ai, "group", rows)
        self.assertEqual(parts, [])
        self.assertEqual(descriptions, ["红色方块"])
        self.assertIsNotNone(self.history.recall("group", "红色", "member"))
        self.assertEqual(self.history.recall("other", "红色", "member"), [])

    def test_quote_lookup_is_scoped_to_current_group(self):
        self.history.add("old-event", "group", "member", "old original")
        self.assertEqual(self.history.lookup_message("group", "old-event")[1], "old original")
        self.assertIsNone(self.history.lookup_message("other", "old-event"))
        message = SimpleNamespace(raw_data={"message_reference": {"message_id": "old-event"}})
        self.assertEqual(quoted_message_ids(message), ["old-event"])

    def test_unsafe_image_reference_and_remote_url_are_rejected(self):
        self.assertIsNone(image_part(self.ai, "group", "../private-file"))
        with self.assertRaises(ValueError):
            validate_payload({"messages": [{"role": "user", "content": [{"type": "input_image", "image_url": "https://example.invalid/private"}]}], "max_tokens": 100})
