"""Atomic preflight reservations and separately metered rolling usage buckets."""
from contextlib import closing
from datetime import datetime, timezone, timedelta
import json
import math
import sqlite3
import time
import uuid

from .llm_worker_client import LLMUnavailable

BEIJING = timezone(timedelta(hours=8))


def estimate_tokens(messages, image_tokens=None):
    count = 0
    for message in messages:
        content = message["content"]
        if isinstance(content, list):
            for part in content:
                if part.get("type") == "input_image":
                    # Model-specific image accounting cannot be established from text length.
                    if not image_tokens:
                        raise LLMUnavailable("image_budget_unknown")
                    count += image_tokens
            content = "".join(part.get("text", "") for part in content)
        wide = sum(1 for char in content if ord(char) > 0x2FFF)
        count += wide * 2 + math.ceil((len(content) - wide) / 4) + 8
    return count


def weekly_snapshot(payload, account):
    buckets = payload.get("rateLimitsByLimitId") or {"codex": payload.get("rateLimits")}
    bucket = buckets.get("codex")
    if not isinstance(bucket, dict):
        raise LLMUnavailable("quota_unavailable")
    weekly = next((bucket.get(key) for key in ("primary", "secondary")
                   if isinstance(bucket.get(key), dict) and bucket[key].get("windowDurationMins") == 10080), None)
    plan = bucket.get("planType") or account.get("planType")
    if weekly is None or not isinstance(weekly.get("usedPercent"), (int, float)) or not isinstance(plan, str):
        raise LLMUnavailable("quota_unavailable")
    used = float(weekly["usedPercent"])
    if not 0 <= used <= 100 or not isinstance(weekly.get("resetsAt"), (int, float)):
        raise LLMUnavailable("quota_unavailable")
    return {"plan": plan, "used_percent": used, "resets_at": weekly["resetsAt"],
            "sampled_at": time.time(), "email": account.get("email"), "source": "official-account-rateLimits"}


class Budget:
    def __init__(self, database, config=None, *, clock=time.time):
        self.database = str(database)
        self.config = config or {}
        self.clock = clock
        with closing(self.connect()) as db, db:
            db.executescript("""CREATE TABLE IF NOT EXISTS llm_reservations(
                id TEXT PRIMARY KEY,group_id TEXT NOT NULL,category TEXT NOT NULL,created REAL NOT NULL,
                tokens INTEGER NOT NULL,state TEXT NOT NULL,weekly_before REAL,weekly_after REAL,
                weekly_cost REAL,reset_at REAL,uncertain INTEGER NOT NULL DEFAULT 0);
                CREATE INDEX IF NOT EXISTS llm_budget_window ON llm_reservations(category,created);
            """)

    def connect(self):
        return sqlite3.connect(self.database, timeout=10)

    @staticmethod
    def private_chat(context):
        if context.get("category") != "chat" or context.get("trigger") != "private":
            return False
        task = context.get("task")
        if task in ("owner_codex", "private_intent"):
            return context.get("role") == "owner" and not context.get("group")
        return (task, context.get("group")) in (("afterglow", "__afterglow__"),
                                                ("deputy_chat", "__deputy__"))

    @staticmethod
    def exempt(context):
        if context.get("category") == "moderation":
            return False
        return context.get("role") in ("owner", "admin") or context.get("task") == "automatic_starmap"

    def preflight(self, context, messages, output_limit, snapshot):
        moderation = context.get("category") == "moderation"
        if (not moderation and not self.config.get("enabled")) or self.exempt(context) or self.private_chat(context):
            return None
        now = self.clock()
        category = context.get("category", "batch")
        group = "__moderation__" if moderation else str(context.get("group") or "__scheduled__")
        if category not in ("chat", "batch", "moderation"):
            raise LLMUnavailable("invalid_request")
        hour = datetime.fromtimestamp(now, BEIJING).hour
        if not moderation and not self.config.get("all_day") and context.get("trigger", context.get("task")) not in ("mention", "proactive") and not 4 <= hour < 12:
            raise LLMUnavailable("chat_hours_closed")
        tokens = estimate_tokens(messages, self.config.get("image_tokens")) + output_limit
        minute_tokens = 16000 if moderation else self.config.get("tokens_per_minute", 2000)
        if tokens > (9000 if moderation else minute_tokens):
            raise LLMUnavailable("minute_token_limit")
        if not snapshot or snapshot.get("source") != "official-account-rateLimits" or now - snapshot["sampled_at"] > 120:
            raise LLMUnavailable("quota_unavailable")
        plan = snapshot["plan"].lower()
        cap = 5.0 if plan == "plus" else 1.0 if plan.startswith("pro") else None
        if cap is None:
            raise LLMUnavailable("quota_plan_unknown")
        cap = self.config.get("hourly_points", cap)
        if moderation:
            cap = 0.5
        if snapshot["used_percent"] >= 100:
            raise LLMUnavailable("weekly_limit")
        token = uuid.uuid4().hex
        with closing(self.connect()) as db, db:
            db.execute("BEGIN IMMEDIATE")
            count, used_tokens = db.execute("""SELECT COUNT(*),COALESCE(SUM(tokens),0) FROM llm_reservations
                WHERE group_id=? AND category=? AND created>? AND state<>'cancelled'""", (group, category, now-60)).fetchone()
            if count >= (4 if moderation else 10):
                raise LLMUnavailable("minute_message_limit")
            if used_tokens + tokens > minute_tokens:
                raise LLMUnavailable("minute_token_limit")
            if moderation:
                hour_calls, day_calls = db.execute("""SELECT
                    COALESCE(SUM(created>?),0),COUNT(*) FROM llm_reservations
                    WHERE category='moderation' AND created>? AND state<>'cancelled'""", (now-3600, now-86400)).fetchone()
                if hour_calls >= 12 or day_calls >= 60:
                    raise LLMUnavailable("moderation_call_limit")
                day = db.execute("""SELECT weekly_before,weekly_after,weekly_cost,uncertain FROM llm_reservations
                    WHERE category='moderation' AND created>? AND reset_at=? AND state<>'cancelled'
                    ORDER BY created""", (now-86400, snapshot["resets_at"])).fetchall()
                if any(row[3] or row[1] is None for row in day):
                    raise LLMUnavailable("quota_unavailable")
                spent_day = sum(row[2] or 0 for row in day)
                if spent_day >= 1.0:
                    raise LLMUnavailable("moderation_daily_limit")
            rows = db.execute("""SELECT weekly_before,weekly_after,weekly_cost,uncertain FROM llm_reservations
                WHERE category=? AND created>? AND reset_at=? AND state<>'cancelled' ORDER BY created""",
                (category, now-3600, snapshot["resets_at"])).fetchall()
            if any(row[3] for row in rows):
                raise LLMUnavailable("quota_unavailable")
            spent = sum(row[2] or 0 for row in rows)
            # Charge delayed account updates to this bucket conservatively; parallel
            # activity elsewhere can overcount but cannot be silently called free.
            if rows and not moderation:
                latest = next((row[1] for row in reversed(rows) if row[1] is not None), None)
                if latest is not None:
                    spent += max(0, snapshot["used_percent"] - latest)
            if spent >= cap:
                raise LLMUnavailable("hourly_weekly_limit")
            db.execute("INSERT INTO llm_reservations VALUES(?,?,?,?,?,'reserved',?,NULL,NULL,?,0)",
                       (token, group, category, now, tokens, snapshot["used_percent"], snapshot["resets_at"]))
        return token

    def finish(self, reservation, after):
        if reservation is None:
            return
        with closing(self.connect()) as db, db:
            row = db.execute("SELECT weekly_before,reset_at FROM llm_reservations WHERE id=?", (reservation,)).fetchone()
            if after is None:
                db.execute("UPDATE llm_reservations SET state='done',uncertain=1 WHERE id=?", (reservation,))
            else:
                cost = max(0, after["used_percent"] - row[0]) if after["resets_at"] == row[1] else 0
                db.execute("UPDATE llm_reservations SET state='done',weekly_after=?,weekly_cost=? WHERE id=?",
                           (after["used_percent"], cost, reservation))

    def cancel(self, reservation):
        if reservation:
            with closing(self.connect()) as db, db:
                db.execute("UPDATE llm_reservations SET state='cancelled' WHERE id=?", (reservation,))
