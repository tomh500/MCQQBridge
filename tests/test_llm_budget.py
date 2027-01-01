from datetime import datetime
from pathlib import Path
import tempfile
import unittest

from mcqq.llm_budget import Budget, BEIJING, estimate_tokens, weekly_snapshot
from mcqq.llm_worker_client import LLMUnavailable


class BudgetTests(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.now = datetime(2026, 12, 29, 5, 0, tzinfo=BEIJING).timestamp()
        self.budget = Budget(Path(self.folder.name) / "budget.db", {"enabled": True}, clock=lambda: self.now)
        self.context = {"category": "chat", "group": "group", "role": "member"}
        self.messages = [{"role": "user", "content": "hi"}]

    def snapshot(self, used=13, plan="prolite"):
        return {"plan": plan, "used_percent": used, "resets_at": 1800000000,
                "sampled_at": self.now, "source": "official-account-rateLimits"}

    def reserve(self, used=13, context=None):
        return self.budget.preflight(context or self.context, self.messages, 10, self.snapshot(used))

    def test_shared_group_minute_message_limit_and_separate_batch_bucket(self):
        for _ in range(10):
            self.budget.finish(self.reserve(), self.snapshot())
        with self.assertRaisesRegex(LLMUnavailable, "minute_message_limit"):
            self.reserve()
        self.assertIsNotNone(self.reserve(context={**self.context, "category": "batch"}))

    def test_full_input_plus_reserved_output_blocks_before_model(self):
        with self.assertRaisesRegex(LLMUnavailable, "minute_token_limit"):
            self.budget.preflight(self.context, [{"role": "user", "content": "字"*1000}], 500, self.snapshot())
        self.assertGreater(estimate_tokens([{"role": "user", "content": "字"*1000}]), 2000)

    def test_pro_hour_gate_and_independent_nonchat_budget(self):
        self.budget.finish(self.reserve(), self.snapshot(14))
        self.now += 61
        with self.assertRaisesRegex(LLMUnavailable, "hourly_weekly_limit"):
            self.reserve(14)
        self.assertIsNotNone(self.reserve(14, {**self.context, "category": "batch"}))
        self.now += 3600
        self.assertIsNotNone(self.reserve(14))

    def test_plus_allows_five_percentage_points_not_one(self):
        token = self.budget.preflight(self.context, self.messages, 10, self.snapshot(10, "plus"))
        self.budget.finish(token, self.snapshot(14, "plus"))
        self.now += 61
        token = self.budget.preflight(self.context, self.messages, 10, self.snapshot(14, "plus"))
        self.budget.finish(token, self.snapshot(15, "plus"))
        self.now += 61
        with self.assertRaisesRegex(LLMUnavailable, "hourly_weekly_limit"):
            self.budget.preflight(self.context, self.messages, 10, self.snapshot(15, "plus"))

    def test_time_window_owner_admin_and_automatic_chart_exemptions(self):
        self.now = datetime(2026, 12, 29, 12, 0, tzinfo=BEIJING).timestamp()
        with self.assertRaisesRegex(LLMUnavailable, "chat_hours_closed"):
            self.reserve()
        for context in ({**self.context, "role": "owner"}, {**self.context, "role": "admin"},
                        {**self.context, "task": "automatic_starmap"}):
            self.assertIsNone(self.budget.preflight(context, self.messages, 100000, None))

    def test_unknown_usage_and_failed_after_read_fail_closed(self):
        with self.assertRaisesRegex(LLMUnavailable, "quota_unavailable"):
            self.budget.preflight(self.context, self.messages, 10, None)
        self.budget.finish(self.reserve(), None)
        self.now += 61
        with self.assertRaisesRegex(LLMUnavailable, "quota_unavailable"):
            self.reserve()

    def test_weekly_window_can_be_primary_and_missing_is_not_zero(self):
        result = weekly_snapshot({"rateLimitsByLimitId": {"codex": {"planType": "prolite", "primary": {
            "usedPercent": 13, "windowDurationMins": 10080, "resetsAt": 1800000000}}}}, {})
        self.assertEqual(result["used_percent"], 13)
        self.assertEqual(result["plan"], "prolite")
        with self.assertRaises(LLMUnavailable):
            weekly_snapshot({"rateLimits": {}}, {})

    def test_moderation_is_all_day_metered_even_for_owner_and_disabled_chat_limits(self):
        self.now = datetime(2026, 12, 29, 22, 0, tzinfo=BEIJING).timestamp()
        self.budget.config["enabled"] = False
        context = {"category": "moderation", "role": "owner", "task": "automatic_starmap"}
        token = self.reserve(context=context)
        self.assertIsNotNone(token)
        self.budget.finish(token, self.snapshot(13.5))
        self.now += 61
        with self.assertRaisesRegex(LLMUnavailable, "hourly_weekly_limit"):
            self.reserve(13.5, context)

    def test_moderation_global_minute_hour_and_day_call_caps_survive_reopen(self):
        context = {"category": "moderation", "role": "member"}
        for hour in range(5):
            for minute in range(3):
                for group in range(4):
                    self.budget.finish(self.reserve(context={**context, "group": str(group)}), self.snapshot())
                with self.assertRaisesRegex(LLMUnavailable, "minute_message_limit"):
                    self.reserve(context=context)
                self.now += 61
            with self.assertRaisesRegex(LLMUnavailable, "moderation_call_limit"):
                self.reserve(context=context)
            self.now += 3601
        reopened = Budget(self.budget.database, {"enabled": False}, clock=lambda: self.now)
        with self.assertRaisesRegex(LLMUnavailable, "moderation_call_limit"):
            reopened.preflight(context, self.messages, 10, self.snapshot())

    def test_moderation_daily_usage_cap_and_unsettled_reservations(self):
        context = {"category": "moderation", "role": "member"}
        token = self.reserve(context=context)
        with self.assertRaisesRegex(LLMUnavailable, "quota_unavailable"):
            self.reserve(context=context)
        self.budget.finish(token, self.snapshot(13.5))
        self.now += 3601
        token = self.reserve(13.5, context)
        self.budget.finish(token, self.snapshot(14))
        self.now += 3601
        with self.assertRaisesRegex(LLMUnavailable, "moderation_daily_limit"):
            self.reserve(14, context)

    def test_moderation_does_not_charge_other_sessions_between_reviews(self):
        context = {"category": "moderation", "role": "member"}
        self.budget.finish(self.reserve(context=context), self.snapshot(13))
        self.now += 61
        token = self.reserve(18, context)
        self.assertIsNotNone(token)
        self.budget.finish(token, self.snapshot(18))
