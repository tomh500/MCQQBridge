"""Independent GitHub repository event polling and durable QQ Markdown delivery."""

import asyncio
import logging
import os
import re
import sqlite3
import time
from contextlib import closing, contextmanager
from datetime import datetime
from pathlib import Path
from urllib.parse import parse_qs, urlencode

import aiohttp

from .chat_mentions import markdown_text


log = logging.getLogger(__name__)
EVENTS = {
    "IssuesEvent": "issues", "IssueCommentEvent": "comments",
    "PushEvent": "push", "PullRequestEvent": "pull_request",
    "PullRequestReviewEvent": "reviews", "PullRequestReviewCommentEvent": "reviews",
}
DEFAULT_EVENTS = ["issues", "push", "pull_request", "comments", "reviews"]


def configured(settings):
    cfg = settings.get("github_notifications") or {}
    if not cfg.get("enabled", False):
        return None
    owner = cfg.get("owner", "")
    if not isinstance(owner, str) or not re.fullmatch(r"[A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?", owner):
        raise ValueError("github_notifications.owner must be a GitHub account name")
    selected = cfg.get("events", DEFAULT_EVENTS)
    if type(cfg.get("watch_all_pushes", False)) is not bool:
        raise ValueError("github_notifications.watch_all_pushes must be boolean")
    watch = cfg.get("watch_main", [])
    if not isinstance(watch, list) or any(not isinstance(name, str) or
            not re.fullmatch(r"[A-Za-z0-9_.-]+", name) for name in watch):
        raise ValueError("github_notifications.watch_main must list repository names")
    if not isinstance(selected, list) or not selected or set(selected) - set(DEFAULT_EVENTS):
        raise ValueError("Invalid github_notifications.events")
    interval = cfg.get("poll_seconds", 60)
    if type(interval) is not int or interval < 60:
        raise ValueError("github_notifications.poll_seconds must be at least 60")
    groups = cfg.get("groups", {})
    if not isinstance(groups, dict):
        raise ValueError("github_notifications.groups must map QQ numbers to group settings")
    allowed = settings.get("allowed_groups", [])
    targets = []
    for number, item in groups.items():
        if not isinstance(item, dict) or type(item.get("enabled", False)) is not bool:
            raise ValueError("Each GitHub notification group requires a boolean enabled setting")
        if not item.get("enabled", False):
            continue
        group = item.get("group_openid", "")
        if not group and str(number) == str(settings.get("group_number", "")) and len(allowed) == 1:
            group = allowed[0]
        if not isinstance(group, str) or not re.fullmatch(r"[A-Fa-f0-9]{32}", group):
            raise ValueError(f"GitHub notification group {number} requires its /本群ID group_openid")
        # The explicit per-feature mapping authorizes this notification only, not MC bridging.
        targets.append(group.upper())
    return {**cfg, "groups": list(dict.fromkeys(targets)), "events": selected, "poll_seconds": interval}


def text(value, limit=300):
    value = " ".join(str(value or "").split())
    return markdown_text(value[:limit] + ("…" if len(value) > limit else ""))


def render(event, repo):
    """Never interpret repository-controlled Markdown, links, or QQ mention tags."""
    kind = EVENTS.get(event.get("type"))
    if not kind:
        return None
    payload = event.get("payload") or {}
    actor = (event.get("actor") or {}).get("login", "未知")
    base = f"https://github.com/{repo}"
    action = payload.get("action", "updated")
    labels = {"opened": "新增", "closed": "关闭", "reopened": "重新打开", "edited": "编辑",
              "created": "新增", "deleted": "删除", "synchronize": "更新提交", "submitted": "提交评审"}
    verb = labels.get(action, str(action))
    lines = [f"# GitHub · {text(repo, 140)}"]
    if kind == "push":
        ref = str(payload.get("ref", "")).removeprefix("refs/heads/").removeprefix("refs/tags/")
        head = payload.get("head") or payload.get("after") or ""
        before = payload.get("before") or ""
        commits = payload.get("commits") or []
        size = payload.get("size", len(commits))
        lines += ["## 📦 Push", f"**作者**：{text(actor, 60)}", f"**分支 / 标签**：{text(ref, 80)}"]
        if size:
            lines.append(f"**提交数**：{text(size, 20)}")
        if re.fullmatch(r"[0-9a-fA-F]{40,64}", str(head)) and set(head) != {"0"}:
            lines.append(f"**最新提交**：{head[:7]}")
            base += (f"/compare/{before}...{head}" if re.fullmatch(r"[0-9a-fA-F]{40,64}", str(before))
                     and set(before) != {"0"} else f"/commit/{head}")
        for commit in commits[:3]:
            lines.append(f"**提交说明**：{text(commit.get('message'), 100)}")
    else:
        item = payload.get("pull_request") or payload.get("issue") or {}
        number = item.get("number") or payload.get("number")
        is_pr = kind in ("pull_request", "reviews") or bool(item.get("pull_request"))
        label = "PR" if is_pr else "Issue"
        number = str(number) if str(number).isdigit() else ""
        if number:
            base += f"/{'pull' if is_pr else 'issues'}/{number}"
        if action == "closed" and item.get("merged"):
            verb, state = "合并", "已合并"
        else:
            state = {"opened": "打开", "reopened": "打开", "closed": "关闭"}.get(
                action, {"open": "打开", "closed": "关闭"}.get(item.get("state"), "更新"))
        detail = payload.get("comment") or payload.get("review") or item
        if kind == "comments":
            verb += "评论"
        elif kind == "reviews":
            verb += "评审"
        lines += [f"## {text(verb, 30)} {label} #{number}", f"**{text(item.get('title'), 160)}**",
                  f"**作者**：{text(actor, 60)}", f"**状态**：{state}"]
        if body := detail.get("body"):
            lines += ["**摘要**", f"> {text(body, 280)}"]
    lines += [f"[在 GitHub 查看 →]({base})"]
    return "\n\n".join(lines)


class RateLimited(Exception):
    def __init__(self, delay):
        self.delay = delay


class GitHubAPIError(ValueError):
    def __init__(self, status):
        super().__init__(f"GitHub API returned HTTP {status}")
        self.status = status


class GitHubNotifications:
    def __init__(self, config, state_path, send):
        self.config, self.path, self.send = config, Path(state_path), send
        self.token = os.environ.get(config.get("token_env", "GITHUB_TOKEN"), "")
        self.poll_interval = config["poll_seconds"]
        self.etags = {}
        self.repos = []
        self.all_pushes = config.get("watch_all_pushes", False) and "push" in config["events"]
        self.pushed = {}
        self.checked = {}
        self.last_activity = {}
        self.watch = {name.casefold() for name in config.get("watch_main", [])} if "push" in config["events"] else set()
        self.refresh_at = 0
        self.path.parent.mkdir(parents=True, exist_ok=True)
        with self.database() as db:
            db.executescript("""
                CREATE TABLE IF NOT EXISTS repositories (name TEXT PRIMARY KEY);
                CREATE TABLE IF NOT EXISTS events (id TEXT PRIMARY KEY, seen REAL NOT NULL);
                CREATE TABLE IF NOT EXISTS main_heads (repo TEXT PRIMARY KEY, sha TEXT, baseline REAL);
                CREATE TABLE IF NOT EXISTS activity_start (owner TEXT PRIMARY KEY, since REAL NOT NULL);
                CREATE TABLE IF NOT EXISTS receipts (
                    event TEXT, recipient TEXT, message_id TEXT, sent REAL, PRIMARY KEY(event, recipient));
                CREATE TABLE IF NOT EXISTS deliveries (
                    event TEXT NOT NULL, recipient TEXT NOT NULL, markdown TEXT NOT NULL,
                    PRIMARY KEY (event, recipient));
            """)
            if self.all_pushes:
                db.execute("INSERT OR IGNORE INTO activity_start VALUES (?, ?)", (config["owner"], time.time()))
            if "initialized_at" not in {row[1] for row in db.execute("PRAGMA table_info(repositories)")}:
                db.execute("ALTER TABLE repositories ADD COLUMN initialized_at REAL")
                # Older databases kept receipt times only; retain the original observation baseline.
                baseline = db.execute("SELECT min(seen) FROM events").fetchone()[0]
                db.execute("UPDATE repositories SET initialized_at=?", (baseline if baseline is not None else time.time(),))

    @contextmanager
    def database(self):
        # Context-manager commits alone do not close sqlite connections.
        with closing(sqlite3.connect(self.path)) as db, db:
            yield db

    async def request(self, session, path, *, etag=None, expected=list, activity_page=False):
        headers = {"Accept": "application/vnd.github+json", "User-Agent": "MCQQBridge-GitHub-Notifications"}
        if self.token:
            headers["Authorization"] = "Bearer " + self.token
        if etag:
            headers["If-None-Match"] = etag
        async with session.get("https://api.github.com" + path, headers=headers, allow_redirects=False) as response:
            self.poll_interval = max(self.poll_interval, int(response.headers.get("X-Poll-Interval", "60")))
            if response.status in (403, 429):
                reset = float(response.headers.get("X-RateLimit-Reset", time.time() + 300)) - time.time()
                raise RateLimited(max(60, reset, float(response.headers.get("Retry-After", "60"))))
            if response.status == 304:
                return None, etag
            if response.status != 200:
                raise GitHubAPIError(response.status)
            value = await response.json()
            if not isinstance(value, expected):
                raise ValueError("GitHub API returned an unexpected JSON type")
            if activity_page:
                link = response.links.get("next", {}).get("url")
                return value, parse_qs(link.query_string).get("after", [None])[0] if link else None
            return value, response.headers.get("ETag")

    async def repositories(self, session):
        owner = self.config["owner"]
        result = []
        pushed = {}
        page = 1
        while True:
            rows, _ = await self.request(session, f"/users/{owner}/repos?type=owner&per_page=100&page={page}")
            for row in rows:
                name = row.get("full_name", "")
                if (not row.get("private") and row.get("visibility", "public") == "public"
                        and re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", name)
                        and name.split("/")[0].casefold() == owner.casefold()):
                    result.append(name)
                    pushed[name] = row.get("pushed_at")
            if len(rows) < 100:
                break
            page += 1
        self.repos = result
        self.pushed = pushed
        # Public unauthenticated requests share 60/hour; leave headroom for discovery/pagination.
        calls = len(result) * (2 if self.all_pushes else 1) + len(self.watch) + page
        self.poll_interval = max(self.poll_interval, calls * 90 if not self.token else 60)
        self.refresh_at = 0 if self.all_pushes else time.time() + 1800

    async def enrich(self, session, event, repo):
        payload = event.get("payload") or {}
        if event.get("type") == "PushEvent" and not payload.get("commits"):
            head = payload.get("head") or payload.get("after") or ""
            if re.fullmatch(r"[0-9a-fA-F]{40,64}", head) and set(head) != {"0"}:
                commit, _ = await self.request(session, f"/repos/{repo}/commits/{head}", expected=dict)
                payload = {**payload, "commits": [{"message": commit.get("commit", {}).get("message", "")}],
                           "size": payload.get("size", "")}
        elif event.get("type") in ("PullRequestEvent", "PullRequestReviewEvent", "PullRequestReviewCommentEvent"):
            item = payload.get("pull_request") or {}
            number = str(item.get("number") or payload.get("number") or "")
            if number.isdigit() and "title" not in item:
                item, _ = await self.request(session, f"/repos/{repo}/pulls/{number}", expected=dict)
                payload = {**payload, "pull_request": item}
        return {**event, "payload": payload}

    def delivery_key(self, repo, event):
        key = str(event["id"])
        payload = event.get("payload") or {}
        sha = payload.get("head") or payload.get("after") or ""
        ref = payload.get("ref") or ""
        if (event.get("type") == "PushEvent" and ref.startswith(("refs/heads/", "refs/tags/"))
                and re.fullmatch("[0-9a-f]{40,64}", sha) and sha.strip("0")):
            prefix = "main" if ref == "refs/heads/main" else f"push:{ref}"
            return f"{prefix}:{repo.casefold()}:{sha}"
        return key

    def enqueue(self, db, repo, event, content):
        key = self.delivery_key(repo, event)
        if key != str(event["id"]):
            if not db.execute("INSERT OR IGNORE INTO events VALUES (?, ?)", (key, time.time())).rowcount:
                return
        db.executemany("INSERT OR IGNORE INTO deliveries VALUES (?, ?, ?)",
                       [(key, group, content) for group in self.config["groups"]])

    async def activity(self, session, repo):
        with self.database() as db:
            since = db.execute("SELECT since FROM activity_start WHERE owner=?", (self.config["owner"],)).fetchone()[0]
            baseline = db.execute("SELECT initialized_at FROM repositories WHERE name=?", (repo,)).fetchone()
            if baseline:
                since = max(since, baseline[0])
        started = time.time()
        since = max(since, self.last_activity.get(repo, 0) - 3600)
        cursor = ""
        visited = set()
        pending = []
        while True:
            rows, token = await self.request(session, f"/repos/{repo}/activity?per_page=100{cursor}",
                                             activity_page=True)
            for row in rows:
                if datetime.fromisoformat(row["timestamp"].replace("Z", "+00:00")).timestamp() < since:
                    break
                if row["activity_type"] in ("push", "force_push", "branch_creation", "pr_merge"):
                    pending.append(row)
            else:
                if token:
                    if token in visited:
                        raise ValueError("GitHub activity cursor did not advance")
                    visited.add(token)
                    cursor = "&" + urlencode({"after": token})
                    continue
            break
        with self.database() as db:
            db.execute("INSERT OR IGNORE INTO repositories VALUES (?, ?)", (repo, since))
        for row in reversed(pending):
            event = {"id": f"activity:{row['id']}", "type": "PushEvent", "actor": row.get("actor"),
                     "payload": {"ref": row["ref"], "before": row.get("before"), "head": row["after"]}}
            with self.database() as db:
                if db.execute("SELECT 1 FROM events WHERE id=?", (self.delivery_key(repo, event),)).fetchone():
                    continue
            try:
                event = await self.enrich(session, event, repo)
            except GitHubAPIError as error:
                if error.status not in (404, 410):
                    raise
            with self.database() as db:
                self.enqueue(db, repo, event, render(event, repo))
        self.last_activity[repo] = started

    def metadata_notice(self, repo):
        stamp = self.pushed[repo]
        if not stamp:
            return
        with self.database() as db:
            since = db.execute("SELECT since FROM activity_start WHERE owner=?", (self.config["owner"],)).fetchone()[0]
            baseline = db.execute("SELECT initialized_at FROM repositories WHERE name=?", (repo,)).fetchone()
            if datetime.fromisoformat(stamp.replace("Z", "+00:00")).timestamp() < max(since, baseline[0] if baseline else 0):
                return
            key = f"metadata:{repo.casefold()}:{stamp}"
            if db.execute("INSERT OR IGNORE INTO events VALUES (?, ?)", (key, time.time())).rowcount:
                self.enqueue(db, repo, {"id": key}, f"# GitHub · {text(repo, 140)}\n\n公开推送时间已更新至 {text(stamp)}，暂无法获取分支和提交详情。")

    async def check_public_pushes(self, session):
        # pushed_at is a fast hint. Periodic reconciliation also covers delayed activity and same-second pushes.
        ok = failed = 0
        for repo in self.repos:
            stamp, deadline = self.checked.get(repo, (None, 0))
            if deadline > time.time() and stamp == self.pushed[repo]:
                continue
            try:
                await self.activity(session, repo)
            except RateLimited:
                raise
            except GitHubAPIError as error:
                failed += 1
                if error.status == 451:
                    self.metadata_notice(repo)
                    self.checked[repo] = (self.pushed[repo], time.time() + 600)
                log.warning("GitHub activity unavailable for %s HTTP %d", repo, error.status)
                continue
            except Exception:
                failed += 1
                log.exception("GitHub activity unavailable for %s", repo)
                continue
            delay = 60 if stamp != self.pushed[repo] and repo in self.checked else 600
            self.checked[repo] = (self.pushed[repo], time.time() + delay)
            ok += 1
        log.info("GitHub public repositories=%d activity checked=%d failed=%d", len(self.repos), ok, failed)

    async def check_main(self, session, repo):
        if repo.split("/")[-1].casefold() not in self.watch or repo not in self.repos:
            return
        key = ("main", repo)
        row, etag = await self.request(session, f"/repos/{repo}/commits/main",
                                       etag=self.etags.get(key), expected=dict)
        if row is None:
            return
        sha = row["sha"]
        if not re.fullmatch("[0-9a-f]{40,64}", sha):
            raise ValueError("Invalid main commit")
        with self.database() as db:
            current = db.execute("SELECT initialized_at FROM repositories WHERE name=?", (repo,)).fetchone()
            if not current:
                return
            last = db.execute("SELECT sha, baseline FROM main_heads WHERE repo=?", (repo,)).fetchone()
            # A changed cutoff means the operator resumed without backfill.
            if last and last[1] == current[0] and last[0] != sha:
                event = {"id": sha, "type": "PushEvent", "actor": row.get("author") or {},
                         "payload": {"ref": "refs/heads/main", "head": sha, "before": last[0],
                                     "size": None, "commits": [{"message": row["commit"]["message"]}]}}
                self.enqueue(db, repo, event, render(event, repo))
            db.execute("INSERT OR REPLACE INTO main_heads VALUES (?, ?, ?)", (repo, sha, current[0]))
        self.etags[key] = etag

    async def collect(self, session, repo):
        with self.database() as db:
            initialized = db.execute("SELECT initialized_at FROM repositories WHERE name=?", (repo,)).fetchone()
        baseline = initialized[0] if initialized else time.time()
        observed = []
        new_etag = None
        for page in range(1, 4):
            rows, etag = await self.request(session, f"/repos/{repo}/events?per_page=100&page={page}",
                                            etag=self.etags.get(repo) if page == 1 else None)
            if rows is None:
                return
            if page == 1:
                new_etag = etag
            observed.extend(rows)
            with self.database() as db:
                known = any(db.execute("SELECT 1 FROM events WHERE id=?", (str(row["id"]),)).fetchone()
                            for row in rows)
            if known or len(rows) < 100:
                break
        else:
            if initialized:
                log.warning("GitHub repository %s reached the 300-event recovery limit; older events may be missing", repo)
        prepared = []
        for event in reversed(observed):
            with self.database() as db:
                known = db.execute("SELECT 1 FROM events WHERE id=?", (str(event["id"]),)).fetchone()
            content = None
            # GitHub can expose previously unseen old events days later. Receipt order is not event time.
            try:
                created = datetime.fromisoformat(event.get("created_at", "").replace("Z", "+00:00"))
                current = created.tzinfo is not None and created.timestamp() >= baseline
            except (TypeError, ValueError, AttributeError):
                current = False
            if not known and initialized and current and EVENTS.get(event.get("type")) in self.config["events"]:
                try:
                    event = await self.enrich(session, event, repo)
                except GitHubAPIError as error:
                    if error.status not in (404, 410):
                        raise
                    # Deleted/force-pushed objects must not block later events in the repository.
                    log.warning("GitHub event detail no longer available in %s; sending the event fields", repo)
                content = render(event, repo)
            prepared.append((event, content))
        with self.database() as db:
            for event, content in prepared:
                event_id = str(event["id"])
                fresh = db.execute("INSERT OR IGNORE INTO events VALUES (?, ?)", (event_id, time.time())).rowcount
                if fresh and initialized and EVENTS.get(event.get("type")) in self.config["events"]:
                    if content:
                        self.enqueue(db, repo, event, content)
            db.execute("INSERT OR IGNORE INTO repositories (name, initialized_at) VALUES (?, ?)", (repo, baseline))
        # Only cache a response after the event/outbox transaction has committed.
        self.etags[repo] = new_etag

    async def deliver(self):
        with self.database() as db:
            pending = db.execute("SELECT event, recipient, markdown FROM deliveries ORDER BY rowid LIMIT 100").fetchall()
        blocked = set()
        for event, group, content in pending:
            if group not in self.config["groups"]:
                with self.database() as db:
                    db.execute("DELETE FROM deliveries WHERE event=? AND recipient=?", (event, group))
                continue
            if group in blocked:
                continue
            try:
                result = await self.send(group_openid=group, msg_type=2, markdown={"content": content})
                if not isinstance(result, dict) or not result.get("id"):
                    raise ValueError("QQ did not return a message ID")
            except Exception:
                log.exception("GitHub Markdown delivery failed; keeping the notification for retry")
                blocked.add(group)
                continue
            with self.database() as db:
                db.execute("INSERT OR REPLACE INTO receipts VALUES (?, ?, ?, ?)",
                           (event, group, str(result["id"]), time.time()))
                db.execute("DELETE FROM deliveries WHERE event=? AND recipient=?", (event, group))

    async def run(self):
        log.info("GitHub notifications enabled for %s (%d QQ groups)", self.config["owner"], len(self.config["groups"]))
        async with aiohttp.ClientSession(timeout=aiohttp.ClientTimeout(total=30)) as session:
            next_poll = 0
            while True:
                try:
                    await self.deliver()
                    if time.time() >= next_poll:
                        if time.time() >= self.refresh_at:
                            await self.repositories(session)
                        next_poll = time.time() + self.poll_interval
                        if self.all_pushes:
                            await self.check_public_pushes(session)
                            await self.deliver()
                        for repo in self.repos:
                            if repo.split("/")[-1].casefold() in self.watch:
                                try:
                                    await self.check_main(session, repo)
                                except RateLimited:
                                    raise
                                except Exception:
                                    log.exception("GitHub main check failed for %s", repo)
                        await self.deliver()
                        for repo in self.repos:
                            try:
                                await self.collect(session, repo)
                            except RateLimited:
                                raise
                            except Exception:
                                log.exception("GitHub event polling failed for %s", repo)
                        await self.deliver()
                except RateLimited as error:
                    next_poll = max(next_poll, time.time() + error.delay)
                    log.warning("GitHub API rate limited; delaying polling for %.0f seconds", next_poll - time.time())
                except Exception:
                    log.exception("GitHub notification poll failed")
                remaining = next_poll - time.time()
                await asyncio.sleep(min(60, remaining) if remaining > 0 else 60)
