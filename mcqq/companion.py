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


def schedule(path, now, last, weights):
    if not last or now.timestamp() - last < 10800 or now.hour*60+now.minute < 510:
        return False
    day = now.date().isoformat()
    with closing(sqlite3.connect(path)) as db, db:
        db.execute("BEGIN IMMEDIATE")
        db.execute("CREATE TABLE IF NOT EXISTS openings(day TEXT PRIMARY KEY, due INTEGER, claimed INTEGER)")
        row = db.execute("SELECT due,claimed FROM openings WHERE day=?", (day,)).fetchone()
        minute = now.hour*60+now.minute
        if not row:
            slots = list(range(minute,1435))
            if not slots:
                return False
            w = weights if isinstance(weights,list) and len(weights)==24 else [1]*24
            due = random.SystemRandom().choices(slots, weights=[max(.01,float(w[i//60])) for i in slots])[0]
            db.execute("INSERT INTO openings VALUES(?,?,0)", (day,due))
        elif row[1] or minute < row[0]:
            return False
        else:
            db.execute("UPDATE openings SET claimed=1 WHERE day=?", (day,))
            return True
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
    if now.timestamp()-seen < 10800:
        return
    async with aiohttp.ClientSession(headers=headers,timeout=aiohttp.ClientTimeout(total=180)) as client:
        async with client.get(base+"/profile",allow_redirects=False) as resp:
            resp.raise_for_status()
            data = await resp.json()
        last = (data["user_activity_ms"].get(session) or 0)/1000
        weights = (data.get("profile") or {}).get("hour_weights")
        if not await asyncio.to_thread(schedule,flag.with_suffix(".sqlite3"),now,last,weights):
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
