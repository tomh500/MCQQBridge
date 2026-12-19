import json
import tempfile
import unittest
from datetime import datetime, timedelta
from pathlib import Path
from unittest.mock import AsyncMock, MagicMock, patch

from mcqq.countdown_check_in import CLEANUP_NOTE, CountdownCheckIn, read_countdown
from mcqq.group_reports import BEIJING


class CountdownCheckInTests(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        directory = self.enterContext(tempfile.TemporaryDirectory())
        self.state = Path(directory) / "state.json"
        self.send = AsyncMock(return_value={"id": "sent"})
        self.countdown = self.enterContext(patch("mcqq.countdown_check_in.read_countdown"))
        self.first_day = datetime(2026, 11, 22, tzinfo=BEIJING)

    def monitor(self):
        return CountdownCheckIn(["first", "second"], self.state, self.send)

    async def test_counts_consecutive_days_and_resets_when_extended(self):
        self.countdown.return_value = (timedelta(), "原文§a")
        for offset in (0, 1, 2, 3, 4, 6):
            self.assertTrue(await self.monitor().check(self.first_day + timedelta(days=offset)))
        self.assertTrue(await self.monitor().check(self.first_day + timedelta(days=6, minutes=1)))
        messages = [call.kwargs["content"] for call in self.send.await_args_list[::2]]
        self.assertEqual(len(messages), 6)
        for index, message in enumerate(messages, 1):
            self.assertIn(f"当前计次{min(index, 3)}/3", message)
        self.assertTrue(all("原文§a" not in message for message in messages[:2]))
        self.assertTrue(all(CLEANUP_NOTE in message and message.endswith("原文§a") for message in messages[2:]))

        now = self.first_day + timedelta(days=7)
        self.countdown.return_value = (timedelta(days=7), "")
        await self.monitor().check(now)
        self.assertEqual(self.send.await_args.kwargs["content"], "当前bot主人生命存续，时间充足")
        self.assertEqual(json.loads(self.state.read_text(encoding="utf-8"))["zeros"], 0)

        self.countdown.return_value = (timedelta(seconds=1), "")
        await self.monitor().check(now + timedelta(days=1))
        self.assertEqual(self.send.await_args.kwargs["content"], "当前bot主人生命存续，时间不足")
        self.countdown.return_value = (timedelta(), "")
        await self.monitor().check(now + timedelta(days=2))
        self.assertIn("当前计次1/3", self.send.await_args.kwargs["content"])

    async def test_restart_retries_only_the_group_without_a_message_id(self):
        self.countdown.return_value = (timedelta(), "")
        self.send.side_effect = [{"id": "first-message"}, None, {"id": "second-message"}]
        with self.assertLogs("mcqq.countdown_check_in", level="ERROR"):
            self.assertFalse(await self.monitor().check(self.first_day))
        self.assertTrue(await self.monitor().check(self.first_day + timedelta(minutes=1)))
        self.assertEqual([call.kwargs["group_openid"] for call in self.send.await_args_list], ["first", "second", "second"])
        self.countdown.assert_awaited_once()

    async def test_recovery_on_second_or_third_day_cancels_the_run(self):
        for prior_zeros in (1, 2):
            with self.subTest(prior_zeros=prior_zeros):
                self.state.unlink(missing_ok=True)
                self.send.reset_mock()
                self.countdown.return_value = (timedelta(), "应当不发送的原文")
                for offset in range(prior_zeros):
                    await self.monitor().check(self.first_day + timedelta(days=offset))
                resumed = self.first_day + timedelta(days=prior_zeros)
                self.countdown.return_value = (timedelta(days=4), "")
                await self.monitor().check(resumed)
                self.assertEqual(self.send.await_args.kwargs["content"], "当前bot主人生命存续，时间不足")
                self.assertEqual(json.loads(self.state.read_text(encoding="utf-8"))["zeros"], 0)
                self.countdown.return_value = (timedelta(), "应当不发送的原文")
                await self.monitor().check(resumed + timedelta(days=1))
                self.assertIn("当前计次1/3", self.send.await_args.kwargs["content"])
                self.assertTrue(all("应当不发送的原文" not in call.kwargs["content"]
                                    for call in self.send.await_args_list))

    async def test_fetch_failure_never_counts_as_zero(self):
        self.countdown.side_effect = ValueError("missing countdown")
        with self.assertRaises(ValueError):
            await self.monitor().check(self.first_day)
        self.send.assert_not_awaited()
        self.countdown.side_effect = None
        self.countdown.return_value = (timedelta(), "")
        await self.monitor().check(self.first_day + timedelta(minutes=6))
        self.assertIn("当前计次1/3", self.send.await_args.kwargs["content"])

    async def test_first_start_during_day_waits_for_midnight(self):
        self.assertTrue(await self.monitor().check(self.first_day + timedelta(hours=12)))
        self.countdown.assert_not_awaited()
        self.send.assert_not_awaited()

    async def test_api_uses_server_time_and_rejects_invalid_timestamps(self):
        with patch("mcqq.countdown_check_in.aiohttp.ClientSession") as session:
            request = MagicMock()
            session.return_value.__aenter__.return_value.get = request
            response = request.return_value.__aenter__.return_value
            response.status = 200
            response.json = AsyncMock(return_value={"deadline": 2000, "serverTime": 3500, "testament": "原文"})
            self.assertEqual(await read_countdown(), (timedelta(milliseconds=-1500), "原文"))
            response.json.return_value["deadline"] = 4000
            self.assertEqual(await read_countdown(), (timedelta(milliseconds=500), ""))
            response.json.return_value["deadline"] = False
            with self.assertRaises(ValueError):
                await read_countdown()
