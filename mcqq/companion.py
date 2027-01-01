"""Schedule the owner's native Afterglow conversation without synthesizing user turns."""
import asyncio
from contextlib import closing
from datetime import datetime, timedelta, timezone
import hashlib
import logging
import random
import sqlite3

import aiohttp

from .config import read_mapping
from .owner_console import owner

ZONE = timezone(timedelta(hours=8))
log = logging.getLogger(__name__)
log.setLevel(logging.INFO)


def schedule(path, now, last, weights, gaps=None):
    stamp = now.timestamp()
    if not last or stamp-last < 3600:
        return False
    with closing(sqlite3.connect(path)) as db, db:
        db.execute("BEGIN IMMEDIATE")
        db.execute("CREATE TABLE IF NOT EXISTS rhythm(id INTEGER PRIMARY KEY,last REAL,due REAL,claimed INTEGER)")
        row = db.execute("SELECT last,due,claimed FROM rhythm WHERE id=1").fetchone()
        if row and row[0] == last:
            if row[2] or stamp < row[1]:
                return False
            db.execute("UPDATE rhythm SET claimed=1 WHERE id=1")
            return True
        w = weights if isinstance(weights,list) and len(weights)==24 else [1]*24
        gaps = gaps or {}
        slots = [stamp+i*300 for i in range(1,73)]
        def weight(t):
            hours = (t-last)/3600
            key = "one_to_three_hours" if hours < 3 else "three_to_eight_hours" if hours < 8 else "overnight"
            return max(.001,float(w[datetime.fromtimestamp(t,ZONE).hour])*float(gaps.get(key,1)))
        due = random.SystemRandom().choices(slots, weights=[weight(t) for t in slots])[0]
        db.execute("INSERT OR REPLACE INTO rhythm VALUES(1,?,?,0)", (last,due))
        return False


async def tick(bot, uid, now):
    adapter = bot.afterglow
    flag = adapter.path.parent/"data/owner-proactive.enabled"
    if not flag.is_file() or not owner(bot.settings,uid):
        return
    cfg = read_mapping(adapter.path)
    if not cfg.get("ready") or uid not in cfg.get("official_users", []):
        return
    if await adapter.profiles.selected(uid,cfg.get("persona_profiles") or {}) != "default":
        return
    origin = cfg.get("origins",{}).get(uid)
    session = ("astrbot:" if origin else "qqbot:")+hashlib.sha256((origin or uid).encode()).hexdigest()[:24]
    base = cfg["base_url"].rstrip("/")+"/v1/companion/proactive"
    headers = {"Authorization":"Bearer "+cfg["api_key"]}
    seen = getattr(bot,"owner_activity",0)
    if now.timestamp()-seen < 3600:
        return
    async with aiohttp.ClientSession(headers=headers,timeout=aiohttp.ClientTimeout(total=180)) as client:
        async with client.get(base+"/profile",allow_redirects=False) as resp:
            resp.raise_for_status()
            data = await resp.json()
        last = (data["user_activity_ms"].get(session) or 0)/1000
        weights = (data.get("profile") or {}).get("hour_weights")
        if not await asyncio.to_thread(schedule,flag.with_suffix(".sqlite3"),now,last,weights,(data.get("profile") or {}).get("idle_gap_weights")):
            return
        async with client.post(base,json={"conversation_id":session,"reason":"learned_rhythm"},
                               allow_redirects=False) as resp:
            resp.raise_for_status()
            result = await resp.json()
    text = (result.get("message") or "").strip()
    if (not text or result.get("silenced") or text=="[silent]" or not flag.is_file()
            or (result.get("policy") or {}).get("should_reply") is False
            or getattr(bot,"owner_activity",0)!=seen or not owner(bot.settings,uid)
            or datetime.now(ZONE).date()!=now.date()):
        return
    receipt = await bot.api.post_c2c_message(openid=uid,msg_type=0,content=text)
    log.info("Afterglow opening accepted=%s",bool(receipt and receipt.get("id")))


async def run(bot,uid):
    log.info("Afterglow owner scheduler started")
    while True:
        try:
            await tick(bot,uid,datetime.now(ZONE))
        except Exception as exc:
            log.warning("Afterglow opening unavailable (%s)",type(exc).__name__)
        await asyncio.sleep(300)
