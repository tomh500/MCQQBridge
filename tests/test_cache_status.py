import tempfile
import unittest
from pathlib import Path
from unittest.mock import MagicMock

from mcqq.group_ai import History
from mcqq.llm_transport import daily_cache, usage_counts
from mcqq.status_dependencies import _redis_count


class CacheStatusTests(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        root = Path(folder.name)
        self.local = History(root / "test.db", root / "images", initialize=False)

    def test_weighted_cache_rate_and_missing_fields(self):
        self.assertEqual(daily_cache(self.local), "暂无用量数据")
        for protocol, usage in [
            ("chat", {"prompt_tokens": 100, "prompt_cache_hit_tokens": 0}),
            ("openai", {"input_tokens": 300, "input_tokens_details": {"cached_tokens": 200}}),
            ("anthropic", {"input_tokens": 40, "cache_read_input_tokens": 40, "cache_creation_input_tokens": 20}),
            ("chat", {"prompt_tokens": 900}),
            ("chat", {"prompt_tokens": 5, "prompt_cache_hit_tokens": 12}),
        ]:
            daily_cache(self.local, usage_counts(protocol, {"usage": usage}))
        reopened = History(self.local.database, self.local.image_dir, initialize=False)
        self.assertEqual(daily_cache(reopened), "48.00%（240/500 tokens，3 次）")

    def test_redis_excludes_expired_and_deduplicates(self):
        history = MagicMock(key_prefix="group")
        history.cache.scan.return_value = (0, [b"a", b"a", b"expired"])
        pipe = history.cache.pipeline.return_value.__enter__.return_value
        pipe.execute.return_value = [10, 10, -2]
        self.assertEqual(_redis_count(history), 1)
