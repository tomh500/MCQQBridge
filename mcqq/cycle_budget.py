"""Aggregate measured subscription deltas. Account readings are not per-app receipts."""
from contextlib import closing
import logging
import sqlite3
import time
import uuid

from .llm_worker_client import LLMUnavailable

log = logging.getLogger(__name__)


class CycleBudget:
    def __init__(self, path, limits, clock=time.time):
        self.path, self.cfg, self.clock = path, limits, clock
        with closing(self.connect()) as db, db:
            db.executescript("""
                CREATE TABLE IF NOT EXISTS agent_usage(
                    id TEXT PRIMARY KEY, created REAL, reset REAL, model TEXT, task TEXT,
                    before REAL, after REAL, cost REAL, inputs INTEGER, cached INTEGER, outputs INTEGER);
                CREATE INDEX IF NOT EXISTS agent_cycle ON agent_usage(reset,created);
            """)
            if db.execute("SELECT 1 FROM sqlite_master WHERE name='llm_reservations'").fetchone():
                db.execute("""INSERT OR IGNORE INTO agent_usage(id,created,reset,model,task,before,after,cost)
                    SELECT id,created,reset_at,'legacy',category,weekly_before,weekly_after,weekly_cost
                    FROM llm_reservations WHERE state!='cancelled' AND NOT EXISTS
                    (SELECT 1 FROM agent_usage WHERE agent_usage.id=llm_reservations.id)""")

    def connect(self):
        return sqlite3.connect(self.path, timeout=10)

    def valid(self, sample):
        return bool(sample and sample.get("source") == "official-account-rateLimits"
                    and 0 <= self.clock() - sample["sampled_at"] <= 120
                    and sample["resets_at"] > self.clock() and 0 <= sample["used_percent"] <= 100)

    def status(self, db, sample):
        now = self.clock()
        known = self.valid(sample)
        reset = sample["resets_at"] if known else db.execute(
            "SELECT MAX(reset) FROM agent_usage WHERE reset>?", (now,)).fetchone()[0]
        rows = db.execute("""SELECT model,count(*),sum(cost),sum(cost IS NULL),
            sum(inputs),sum(cached),sum(outputs) FROM agent_usage
            WHERE reset=? OR (reset IS NULL AND created>?) GROUP BY model""", (reset, now-604800)).fetchall()
        spent = round(sum(r[2] or 0 for r in rows), 6)
        missing = sum(r[3] for r in rows)
        coarse = db.execute("""SELECT COUNT(*) FROM agent_usage
            WHERE reset=? AND cost=0 AND model!='legacy'""", (reset,)).fetchone()[0]
        return dict(coarse_calls=coarse, reset=reset, account_remaining=100-sample["used_percent"] if known else None,
                    observed=spent, unverified=not known or bool(missing or coarse), uncertain_calls=missing,
                    level="stop" if spent >= 8 else "restricted" if spent >= 7.5 else "warning" if spent >= 6 else "normal",
                    models={m: dict(calls=n, inputs=i, cached=c, outputs=o) for m,n,_,_,i,c,o in rows})

    def report(self, sample):
        with closing(self.connect()) as db:
            return self.status(db, sample)

    def begin(self, sample, model, task, reservation=None):
        with closing(self.connect()) as db, db:
            db.execute("BEGIN IMMEDIATE")
            state = self.status(db, sample)
            if state["level"] == "stop" or state["account_remaining"] == 0:
                raise LLMUnavailable("cycle_stop")
            if state["level"] == "restricted" and task not in ("mention", "chat_alert_review"):
                raise LLMUnavailable("cycle_restricted")
            if state["unverified"]:
                count = db.execute("SELECT COUNT(*) FROM agent_usage WHERE created>?", (self.clock()-3600,)).fetchone()[0]
                cap = self.cfg.get("unverified_per_hour", 3)
                if self.valid(sample) and not state["uncertain_calls"]:
                    cap = self.cfg.get("coarse_per_hour", 60)
                if count >= cap:
                    raise LLMUnavailable("quota_unavailable")
            if state["level"] != "normal":
                log.warning("Subscription budget %s %.2f", state["level"], state["observed"])
            for column, key, value in (("model","model_calls",model), ("task","task_calls",task)):
                limit = self.cfg.get(key, {}).get(value)
                if limit is not None and db.execute(
                    f"SELECT COUNT(*) FROM agent_usage WHERE {column}=? AND (reset=? OR reset IS NULL AND created>?)",
                    (value, state["reset"], self.clock()-604800)).fetchone()[0] >= limit:
                    raise LLMUnavailable("cycle_restricted")
            token = reservation or uuid.uuid4().hex
            db.execute("INSERT INTO agent_usage(id,created,reset,model,task,before) VALUES(?,?,?,?,?,?)",
                       (token, self.clock(), state["reset"], model, task,
                        sample["used_percent"] if self.valid(sample) else None))
            return token

    def finish(self, token, sample, result):
        usage = result.get("usage") or {}
        with closing(self.connect()) as db, db:
            reset, before = db.execute("SELECT reset,before FROM agent_usage WHERE id=?", (token,)).fetchone()
            after = cost = None
            if before is not None and self.valid(sample) and reset == sample["resets_at"]:
                after = sample["used_percent"]
                if after >= before:
                    cost = after-before
            db.execute("""UPDATE agent_usage SET model=COALESCE(?,model),after=?,cost=?,inputs=?,cached=?,outputs=?
                          WHERE id=?""", (result.get("model"), after, cost, usage.get("input_tokens"),
                          usage.get("cached_input_tokens", (usage.get("input_tokens_details") or {}).get("cached_tokens")),
                          usage.get("output_tokens"), token))
