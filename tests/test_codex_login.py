import tempfile
import unittest
from pathlib import Path
from unittest.mock import AsyncMock, patch

from mcqq.codex_executor import execution_env, verify_login
from mcqq.llm_worker_client import LLMUnavailable


class LoginTests(unittest.IsolatedAsyncioTestCase):
    @patch.dict("os.environ", {}, clear=True)
    def test_proxy_required_without_inheriting_keys(self):
        with self.assertRaisesRegex(LLMUnavailable, "proxy_required"):
            execution_env("/login", "/tmp")
        with patch.dict("os.environ", HTTPS_PROXY="http://localhost:8080", OPENAI_API_KEY="unused"):
            env = execution_env("/login", "/tmp")
            self.assertEqual(env["HTTPS_PROXY"], "http://localhost:8080")
            self.assertNotIn("OPENAI_API_KEY", env)

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        home = Path(folder.name)
        (home / "auth.json").touch()
        self.cfg = {"binary": str(home / "codex"), "home": str(home)}
        self.sample = {"plan": "pro", "email": "test@example.invalid", "resets_at": 100}

    async def test_no_quota_or_shared_home(self):
        with patch("mcqq.codex_executor.OfficialQuota") as factory:
            for snapshot in (None, self.sample):
                with self.assertRaises(LLMUnavailable):
                    await verify_login(self.cfg, self.cfg, snapshot)
            factory.assert_not_called()

    async def test_check_all_fields_without_token_fallback(self):
        reader = AsyncMock()
        reader.account = {"type": "chatgpt"}
        quota_cfg = {"access_token_file": "unused"}
        with patch("mcqq.codex_executor.OfficialQuota", return_value=reader) as factory:
            for key in self.sample:
                reader.read.return_value = {**self.sample, key: "other"}
                with self.assertRaisesRegex(LLMUnavailable, "quota_account_mismatch"):
                    await verify_login(self.cfg, quota_cfg, self.sample)
            reader.read.return_value = self.sample
            await verify_login(self.cfg, quota_cfg, self.sample)
            factory.assert_called_with(self.cfg)
            reader.account = {"type": "apiKey"}
            with self.assertRaises(LLMUnavailable):
                await verify_login(self.cfg, quota_cfg, self.sample)
            self.assertEqual(reader.close.await_count, 5)
