import tempfile
import sqlite3
import unittest
from datetime import datetime, timezone
from contextlib import closing
from pathlib import Path
from unittest.mock import AsyncMock, MagicMock, patch

from mcqq.github_notifications import GitHubAPIError, GitHubNotifications, RateLimited, configured, render
from mcqq.github_resume import advance


GROUP = "A" * 32
OTHER = "B" * 32


def settings():
    return {"github_notifications": {
        "enabled": True, "owner": "tomh500", "poll_seconds": 60,
        "groups": {"585458270": {"enabled": True, "group_openid": GROUP}},
    }}


def issue(identity, kind="IssuesEvent"):
    return {"id": str(identity), "type": kind, "created_at": datetime.now(timezone.utc).isoformat(),
            "actor": {"login": "contributor"}, "payload": {
        "action": "opened", "issue": {"number": 18, "title": "支持 Windows Arm64", "state": "open",
                                       "body": "使用场景与问题说明"},
    }}


class ConfigTests(unittest.TestCase):
    def test_group_is_independent_of_minecraft_bridge(self):
        self.assertEqual(configured(settings())["groups"], [GROUP])
        self.assertIsNone(configured({}))

    def test_disabled_group_is_not_sent_to_and_requires_no_openid(self):
        cfg = settings()
        cfg["github_notifications"]["groups"]["another"] = {"enabled": False}
        self.assertEqual(configured(cfg)["groups"], [GROUP])

    def test_numeric_group_is_never_used_as_openid(self):
        cfg = settings()
        cfg["github_notifications"]["groups"]["585458270"]["group_openid"] = "585458270"
        with self.assertRaises(ValueError):
            configured(cfg)

    def test_reuses_unambiguous_existing_group_number_mapping(self):
        cfg = settings()
        cfg.update(group_number="585458270", allowed_groups=[GROUP])
        del cfg["github_notifications"]["groups"]["585458270"]["group_openid"]
        self.assertEqual(configured(cfg)["groups"], [GROUP])
        cfg["allowed_groups"].append(OTHER)
        with self.assertRaises(ValueError):
            configured(cfg)

    def test_rejects_invalid_owner_events_and_poll_interval(self):
        for key, value in (("owner", "../evil"), ("events", ["invalid"]), ("poll_seconds", 1)):
            cfg = settings()
            cfg["github_notifications"][key] = value
            with self.subTest(key=key), self.assertRaises(ValueError):
                configured(cfg)


class RenderTests(unittest.TestCase):
    def test_long_escaped_fields_fit_one_markdown_message(self):
        for kind in ("IssuesEvent", "PushEvent"):
            event = {"type": kind, "actor": {"login": "_" * 80}, "payload": {
                "action": "_" * 100, "issue": {"number": 12345678, "title": "_" * 300,
                "body": "_" * 1000, "state": "open"}, "ref": "_" * 200,
                "head": "a" * 40, "before": "b" * 40, "commits": [{"message": "_" * 300}] * 3}}
            self.assertLessEqual(len(render(event, "_" * 39 + "/" + "_" * 100)), 1700)

    def test_issue_markdown_has_title_author_status_summary_and_link(self):
        content = render(issue(1), "tomh500/MCQQBridge")
        for value in ("# GitHub", "新增 Issue #18", "Windows Arm64", "contributor", "打开",
                      "使用场景", "https://github.com/tomh500/MCQQBridge/issues/18"):
            self.assertIn(value, content)

    def test_pr_merge_and_open_event_keep_distinct_meaning(self):
        event = issue(1, "PullRequestEvent")
        event["payload"]["pull_request"] = event["payload"].pop("issue")
        event["payload"]["pull_request"].update(merged=True, state="closed")
        self.assertIn("新增 PR #18", render(event, "tomh500/project"))
        event["payload"]["action"] = "closed"
        self.assertIn("合并 PR #18", render(event, "tomh500/project"))
        self.assertIn("/pull/18", render(event, "tomh500/project"))

    def test_push_ref_commit_messages_and_compare_link(self):
        event = {"type": "PushEvent", "actor": {"login": "tomh500"}, "payload": {
            "ref": "refs/heads/main", "head": "a" * 40, "before": "b" * 40,
            "commits": [{"message": "修复通知"}], "size": 2}}
        content = render(event, "tomh500/MCQQBridge")
        self.assertIn("Push", content)
        self.assertIn("main", content)
        self.assertIn("修复通知", content)
        self.assertIn("/compare/" + "b" * 40 + "..." + "a" * 40, content)

    def test_untrusted_markdown_cannot_inject_links_or_qq_mentions(self):
        event = issue(1)
        event["payload"]["issue"]["body"] = '[click](https://evil.test) <qqbot-at-everyone /> @everyone **bold**'
        content = render(event, "tomh500/MCQQBridge")
        self.assertNotIn("<qqbot-", content)
        self.assertNotIn("[click](", content)
        self.assertNotIn("@everyone", content)
        self.assertIn(r"\*\*bold\*\*", content)

    def test_comments_and_reviews(self):
        for kind, key in (("IssueCommentEvent", "comment"), ("PullRequestReviewEvent", "review")):
            event = issue(1, kind)
            event["payload"].update(action="created", **{key: {"body": "请检查"}})
            content = render(event, "tomh500/project")
            self.assertIn("请检查", content)
            self.assertIn("评论" if key == "comment" else "评审", content)


class MonitorTests(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        folder = self.enterContext(tempfile.TemporaryDirectory())
        self.path = Path(folder) / "notifications.db"
        self.send = AsyncMock(return_value={"id": "sent"})
        self.cfg = configured(settings())
        self.monitor = self.make_monitor()
        self.monitor.request = AsyncMock()

    def make_monitor(self):
        return GitHubNotifications(self.cfg, self.path, self.send)

    async def collect(self, events, etag="etag"):
        self.monitor.request.return_value = (events, etag)
        await self.monitor.collect(None, "tomh500/project")

    async def main(self, char):
        self.monitor.repos = ["tomh500/project"]
        self.monitor.request = AsyncMock(return_value=(
            {"sha": char * 40, "commit": {"message": "更新"}, "author": None}, char))
        await self.monitor.check_main(None, "tomh500/project")

    async def test_main_before_delayed_event_and_receipt(self):
        self.cfg["watch_main"] = ["project"]
        self.monitor = self.make_monitor()
        self.monitor.request = AsyncMock()
        await self.collect([issue(1)])
        await self.main("a")
        await self.monitor.deliver()
        self.send.assert_not_called()
        await self.main("b")
        await self.monitor.deliver()
        self.monitor = self.make_monitor()
        self.monitor.request = AsyncMock()
        push = {**issue(2, "PushEvent"), "payload": {"ref": "refs/heads/main", "head": "b"*40,
                                                     "commits": [{"message": "更新"}]}}
        await self.collect([push, issue(1)])
        await self.main("b")
        await self.monitor.deliver()
        self.send.assert_awaited_once()
        with self.monitor.database() as db:
            self.assertEqual(db.execute("SELECT recipient,message_id FROM receipts").fetchall(), [(GROUP,"sent")])

    async def test_event_first_and_resume(self):
        self.cfg["watch_main"] = ["project"]
        self.monitor = self.make_monitor()
        self.monitor.request = AsyncMock()
        await self.collect([issue(1)])
        await self.main("a")
        push = {**issue(2, "PushEvent"), "payload": {"ref": "refs/heads/main", "head": "b"*40,
                                                     "commits": [{"message": "更新"}]}}
        await self.collect([push])
        await self.main("b")
        await self.monitor.deliver()
        advance(self.path, self.path.with_suffix(".bak"))
        await self.main("c")
        await self.monitor.deliver()
        self.send.assert_awaited_once()

    async def test_no_extra_requests_without_opt_in(self):
        await self.main("a")
        self.monitor.request.assert_not_called()

    async def test_all_public_refs_and_delayed_events(self):
        self.cfg["watch_all_pushes"] = True
        m = self.monitor = self.make_monitor()
        now = datetime.now(timezone.utc).isoformat()
        names = ["tomh500/project", "tomh500/another"]
        repos = [{"full_name": n, "pushed_at": now} for n in names]
        repos.append({"full_name": "tomh500/hidden", "private": True})
        row = {"id": 22, "activity_type": "push", "timestamp": now, "after": "a"*40,
               "ref": "refs/heads/master"}
        detail = ({"commit": {"message": "修复自动通知"}}, None)
        m.request = AsyncMock(side_effect=[(repos, None), ([row], "a+b"),
            ([dict(row, id=21, ref="refs/heads/topic")], None), detail, detail, ([row], None), detail])
        await m.repositories(None)
        await m.check_public_pushes(None)
        self.assertEqual(m.repos, names)
        self.assertIn("after=a%2Bb", m.request.await_args_list[2].args[1])
        m.request = AsyncMock()
        await self.collect([{**issue(9, "PushEvent"), "payload": {**row, "commits": [{"message":"x"}]}}])
        await m.deliver()
        self.assertEqual(self.send.await_count, 3)
        for call in self.send.await_args_list:
            self.assertIn("修复自动通知", call.kwargs["markdown"]["content"])

    async def test_public_metadata_fallback_and_history(self):
        self.cfg["watch_all_pushes"] = True
        m = self.make_monitor()
        m.repos = ["tomh500/a", "tomh500/b"]
        m.pushed = {m.repos[0]: datetime.now(timezone.utc).isoformat(), m.repos[1]: None}
        m.request = AsyncMock(side_effect=[GitHubAPIError(451), ([{"timestamp":"2020-01-01T00:00:00Z"}], None)])
        await m.check_public_pushes(None)
        await m.check_public_pushes(None)
        await m.deliver()
        self.send.assert_awaited_once()
        self.assertIn("公开推送时间", self.send.await_args.kwargs["markdown"]["content"])

    async def test_resume_skips_delayed_events_and_keeps_backup(self):
        await self.collect([issue(1)])
        delayed = issue(2)
        backup = self.path.with_suffix(".bak")
        self.assertEqual(advance(self.path, backup), 1)
        with closing(sqlite3.connect(backup)) as db:
            self.assertEqual(db.execute("SELECT id FROM events").fetchall(), [("1",)])
        with self.assertRaises(FileExistsError):
            advance(self.path, backup)
        await self.collect([issue(3), delayed, issue(1)], "fresh")
        with self.assertRaises(ValueError):
            advance(self.path, self.path.with_suffix(".other"))
        with self.monitor.database() as db:
            self.assertEqual(db.execute("SELECT event FROM deliveries").fetchall(), [("3",)])
        await self.monitor.deliver()
        self.send.assert_awaited_once()

    async def test_first_run_records_baseline_without_historical_spam(self):
        await self.collect([issue(1)])
        await self.monitor.deliver()
        self.send.assert_not_awaited()
        await self.collect([issue(2), issue(1)])
        await self.monitor.deliver()
        self.send.assert_awaited_once()
        self.assertEqual(self.send.await_args.kwargs["msg_type"], 2)

    async def test_delayed_old_push_is_recorded_without_sending_after_restart(self):
        await self.collect([issue(1)])
        delayed = {**issue(31524715310, "PushEvent"), "created_at": "2026-12-26T14:35:41Z",
                   "payload": {"ref": "refs/heads/sq/flux0210", "head": "cbbafb7195351bb6192d7e7d0ed6525f8d005709"}}
        self.monitor = self.make_monitor()
        self.monitor.request = AsyncMock(return_value=([issue(3), delayed, issue(1)], "new"))
        await self.monitor.collect(None, "tomh500/project")
        await self.monitor.deliver()
        self.send.assert_awaited_once()
        self.assertNotIn("Push", self.send.await_args.kwargs["markdown"]["content"])
        self.monitor.request.assert_awaited_once()
        with self.monitor.database() as db:
            self.assertIsNotNone(db.execute("SELECT 1 FROM events WHERE id='31524715310'").fetchone())

    async def test_missing_invalid_or_naive_event_times_do_not_send(self):
        await self.collect([issue(1)])
        rows = [{**issue(n), "created_at": value} for n, value in enumerate(
            (None, "invalid", "2026-12-28T08:53:00", ""), start=2)]
        await self.collect(rows + [issue(1)])
        await self.monitor.deliver()
        self.send.assert_not_awaited()

    async def test_legacy_database_migration_preserves_first_observation_and_deduplication(self):
        legacy = self.path.with_name("legacy.db")
        with closing(sqlite3.connect(legacy)) as db, db:
            db.executescript("CREATE TABLE repositories (name TEXT PRIMARY KEY);"
                             "CREATE TABLE events (id TEXT PRIMARY KEY, seen REAL NOT NULL);")
            db.execute("INSERT INTO repositories VALUES ('tomh500/project')")
            db.execute("INSERT INTO events VALUES ('1', 1798382045)")
        migrated = GitHubNotifications(self.cfg, legacy, self.send)
        delayed = {**issue(2, "PushEvent"), "created_at": "2026-12-26T14:35:41Z"}
        recent = {**issue(3), "created_at": "2026-12-27T15:00:00Z"}
        migrated.request = AsyncMock(return_value=([recent, delayed, issue(1)], "new"))
        await migrated.collect(None, "tomh500/project")
        await migrated.deliver()
        self.send.assert_awaited_once()
        with migrated.database() as db:
            self.assertEqual(db.execute("SELECT initialized_at FROM repositories").fetchone()[0], 1798382045)

    async def test_restart_deduplicates_and_preserves_failed_recipient_only(self):
        self.cfg["groups"].append(OTHER)
        await self.collect([issue(1)])
        await self.collect([issue(2), issue(1)])
        self.send.side_effect = [{"id": "ok"}, None, {"id": "retried"}]
        with self.assertLogs("mcqq.github_notifications", level="ERROR"):
            await self.monitor.deliver()
        restarted = self.make_monitor()
        restarted.request = AsyncMock(return_value=([issue(2), issue(1)], "new"))
        await restarted.collect(None, "tomh500/project")
        await restarted.deliver()
        self.assertEqual([call.kwargs["group_openid"] for call in self.send.await_args_list], [GROUP, OTHER, OTHER])

    async def test_disabled_recipient_pending_delivery_is_removed(self):
        await self.collect([issue(1)])
        await self.collect([issue(2), issue(1)])
        self.cfg["groups"] = []
        await self.monitor.deliver()
        self.send.assert_not_awaited()
        with self.monitor.database() as db:
            self.assertEqual(db.execute("SELECT count(*) FROM deliveries").fetchone()[0], 0)

    async def test_event_filter_ignores_issues_but_captures_push(self):
        await self.collect([issue(1)])
        self.cfg["events"] = ["push"]
        push = {**issue(3, "PushEvent"), "payload": {"ref": "refs/heads/main"}}
        await self.collect([push, issue(2), issue(1)])
        await self.monitor.deliver()
        self.send.assert_awaited_once()
        self.assertIn("Push", self.send.await_args.kwargs["markdown"]["content"])

    async def test_304_does_not_reenqueue(self):
        await self.collect([issue(1)])
        await self.collect(None)
        await self.monitor.deliver()
        self.send.assert_not_awaited()
        self.assertEqual(self.monitor.request.await_args.kwargs["etag"], "etag")

    async def test_fetch_failure_preserves_cursor_and_etag(self):
        await self.collect([issue(1)], "old")
        self.monitor.request.side_effect = ValueError("network unavailable")
        with self.assertRaises(ValueError):
            await self.monitor.collect(None, "tomh500/project")
        self.assertEqual(self.monitor.etags["tomh500/project"], "old")
        self.monitor.request.side_effect = None
        await self.collect([issue(2), issue(1)])
        await self.monitor.deliver()
        self.send.assert_awaited_once()

    async def test_pagination_recovers_more_than_one_page_in_chronological_order(self):
        await self.collect([issue(1)])
        self.monitor.request.side_effect = [([issue(n) for n in range(102, 2, -1)], "new"),
                                            ([issue(2), issue(1)], None)]
        await self.monitor.collect(None, "tomh500/project")
        await self.monitor.deliver()
        await self.monitor.deliver()
        self.assertEqual(self.send.await_count, 101)
        with self.monitor.database() as db:
            self.assertEqual(db.execute("SELECT count(*) FROM events").fetchone()[0], 102)

    async def test_compact_push_and_pr_events_are_enriched(self):
        event = {"type": "PushEvent", "payload": {"head": "a" * 40}}
        self.monitor.request.return_value = ({"commit": {"message": "提交说明"}}, None)
        enriched = await self.monitor.enrich(None, event, "tomh500/project")
        self.assertIn("提交说明", render(enriched, "tomh500/project"))
        event = {"type": "PullRequestEvent", "payload": {"number": 3, "pull_request": {"number": 3}}}
        self.monitor.request.return_value = ({"number": 3, "title": "PR标题", "state": "open"}, None)
        enriched = await self.monitor.enrich(None, event, "tomh500/project")
        self.assertIn("PR标题", render(enriched, "tomh500/project"))

    async def test_missing_commit_detail_does_not_block_later_events(self):
        await self.collect([issue(1)])
        push = {**issue(2, "PushEvent"), "payload": {"head": "a" * 40}}
        self.monitor.request.side_effect = [([issue(3), push, issue(1)], "new"), GitHubAPIError(404)]
        with self.assertLogs("mcqq.github_notifications", level="WARNING"):
            await self.monitor.collect(None, "tomh500/project")
        await self.monitor.deliver()
        self.assertEqual(self.send.await_count, 2)

    async def test_repository_discovery_includes_others_contributions_but_excludes_private_and_foreign(self):
        self.monitor.request.return_value = ([{"full_name": "tomh500/project"},
                                             {"full_name": "other/project"},
                                             {"full_name": "tomh500/private", "private": True}], None)
        await self.monitor.repositories(None)
        self.assertEqual(self.monitor.repos, ["tomh500/project"])

    async def test_rate_limit_honors_reset_and_retry_after(self):
        session = MagicMock()
        response = session.get.return_value.__aenter__.return_value
        response.status = 429
        response.headers = {"Retry-After": "120", "X-RateLimit-Reset": "1000"}
        with patch("mcqq.github_notifications.time.time", return_value=900):
            with self.assertRaises(RateLimited) as raised:
                await self.make_monitor().request(session, "/repos/tomh500/project/events")
        self.assertEqual(raised.exception.delay, 120)


if __name__ == "__main__":
    unittest.main()
