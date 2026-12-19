"""Check the owner's website countdown and ask configured QQ groups to check in."""

import asyncio
import json
import logging
from datetime import datetime, timedelta

import aiohttp

from .group_reports import BEIJING, CATCHUP, midnight
from .reply_controls import chunks


log = logging.getLogger(__name__)
log.setLevel(logging.INFO)
COUNTDOWN_URL = "https://blog-api.luotiany1.top/api/countdown"
RETRY_DELAY = timedelta(minutes=1)
CLEANUP_NOTE = "请管理员及时清理本Bot及其Bot主人 柠萌小芹菜  R.I.P"


async def read_countdown():
    async with aiohttp.ClientSession(timeout=aiohttp.ClientTimeout(total=15)) as session:
        async with session.get(
            COUNTDOWN_URL, allow_redirects=False, headers={"Cache-Control": "no-cache"},
        ) as response:
            if response.status != 200:
                raise ValueError(f"Countdown API returned HTTP {response.status}")
            countdown = await response.json()
    deadline, server_time = countdown["deadline"], countdown["serverTime"]
    if any(type(value) is not int or value <= 0 for value in (deadline, server_time)):
        raise ValueError("Countdown API must return positive epoch milliseconds")
    remaining = timedelta(milliseconds=deadline - server_time)
    testament = countdown.get("testament")
    return remaining, testament if remaining <= timedelta(0) and isinstance(testament, str) else ""


class CountdownCheckIn:
    def __init__(self, groups, state_path, send):
        self.groups = tuple(dict.fromkeys(groups))
        self.state_path = state_path
        self.send = send

    def save(self, state):
        self.state_path.parent.mkdir(parents=True, exist_ok=True)
        pending = self.state_path.with_suffix(".tmp")
        pending.write_text(json.dumps(state, ensure_ascii=False), encoding="utf-8")
        pending.replace(self.state_path)

    async def check(self, now):
        """Process today's observation, returning whether the day's work is complete."""
        day = midnight(now)
        today = day.date().isoformat()
        try:
            state = json.loads(self.state_path.read_text(encoding="utf-8"))
        except FileNotFoundError:
            if now >= day + CATCHUP:
                self.save({"date": today, "zeros": 0, "messages": [], "sent": {}})
                return True
            state = {"date": "", "zeros": 0}
            self.save(state)

        if state["date"] > today:
            log.warning("Countdown check-in state is ahead of the current date")
            return True

        if state["date"] != today:
            remaining, testament = await read_countdown()
            yesterday = (day.date() - timedelta(days=1)).isoformat()
            if remaining > timedelta(0):
                zeros = 0
                level = "充足" if remaining >= timedelta(days=7) else "不足"
                content = f"当前bot主人生命存续，时间{level}"
            else:
                previous = state["zeros"]
                if previous < 3 and state["date"] != yesterday:
                    previous = 0
                zeros = min(previous + 1, 3)
                content = f"该Bot主人生命倒计时已经归零，请求查询是否存续 当前计次{zeros}/3"
                if zeros == 3:
                    content += "\n如果本人没有回复，请联系认识他的朋友或家人协助确认。"
                    if testament.strip():
                        content += f"\n{CLEANUP_NOTE}\n\n【网站遗嘱原文】\n{testament}"
                    else:
                        log.warning("Countdown API returned no testament for today's 3/3 check-in")
            state = {"date": today, "zeros": zeros, "messages": list(chunks(content)), "sent": {}}
            self.save(state)

        messages = state["messages"]
        for group in self.groups:
            for index in range(state["sent"].get(group, 0), len(messages)):
                try:
                    result = await self.send(group_openid=group, msg_type=0, content=messages[index])
                    if not isinstance(result, dict) or not result.get("id"):
                        raise ValueError("QQ did not return a message ID")
                except Exception:
                    log.exception("Countdown check-in delivery failed for QQ group %s", group)
                    break
                state["sent"][group] = index + 1
                self.save(state)
        return all(state["sent"].get(group, 0) == len(messages) for group in self.groups)

    async def run(self):
        log.info("Countdown check-in enabled for %d QQ groups (00:00 Beijing time)", len(self.groups))
        while True:
            now = datetime.now(BEIJING)
            tomorrow = midnight(now) + timedelta(days=1)
            try:
                complete = await self.check(now)
            except Exception:
                log.exception("Countdown check-in could not complete")
                complete = False
            next_run = tomorrow if complete else min(tomorrow, now + RETRY_DELAY)
            await asyncio.sleep(max(0, (next_run - datetime.now(BEIJING)).total_seconds()))
