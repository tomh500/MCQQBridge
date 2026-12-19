"""Route private chat to isolated Afterglow instances and import scoped memories."""

import asyncio
from contextlib import closing
import hashlib
import json
import re
import sqlite3

import aiohttp


def subject_uid(group, member):
    identity = json.dumps([group, member], separators=(",", ":")).encode()
    return "mcqq:" + hashlib.sha256(identity).hexdigest()


class AfterglowProfiles:
    def __init__(self, path):
        self.path = path

    def _connect(self):
        self.path.parent.mkdir(parents=True, exist_ok=True)
        return sqlite3.connect(self.path)

    def _read(self, owner):
        with closing(self._connect()) as db:
            db.execute("""CREATE TABLE IF NOT EXISTS afterglow_profile
                          (owner TEXT NOT NULL, name TEXT NOT NULL, active INTEGER NOT NULL,
                           PRIMARY KEY(owner, name))""")
            return dict(db.execute("SELECT name,active FROM afterglow_profile WHERE owner=?", (owner,)))

    def _select(self, owner, name, *, create=False):
        with closing(self._connect()) as db, db:
            db.execute("BEGIN IMMEDIATE")
            if create:
                db.execute("INSERT OR IGNORE INTO afterglow_profile VALUES(?,?,0)", (owner, name))
            db.execute("UPDATE afterglow_profile SET active=(name=?) WHERE owner=?", (name, owner))

    async def selected(self, owner, profiles):
        if not profiles:
            return "default"
        saved = await asyncio.to_thread(self._read, owner)
        return next((name for name, active in saved.items() if active and name in profiles), "default")

    async def command(self, owner, profiles, text, memory_source):
        saved = await asyncio.to_thread(self._read, owner)
        parts = text.split(maxsplit=2)
        active = next((name for name, selected in saved.items() if selected and name in profiles), "default")
        if len(parts) == 2 and parts[1] == "list":
            names = ["default", *(name for name in sorted(saved) if name in profiles)]
            return "Afterglow 人格\n" + "\n".join(name + ("（当前）" if name == active else "") for name in names)
        if len(parts) == 3 and parts[1] == "switch":
            name = parts[2]
            if name != "default" and (name not in profiles or name not in saved):
                return "找不到已创建的人格。"
            await asyncio.to_thread(self._select, owner, name)
            return f"已切换 Afterglow 人格为 {name}。"
        if len(parts) == 3 and parts[1] == "create":
            return await self._create(owner, profiles, parts[2], memory_source)
        return "用法：/afterglow list、/afterglow switch 人格名、/afterglow create QQ号from群号"

    async def _create(self, owner, profiles, selector, memory_source):
        match = re.fullmatch(r"([a-zA-Z0-9_-]{5,64})\s*from\s*([a-zA-Z0-9_-]{5,64})", selector, flags=re.I)
        if match is None:
            return "格式：/afterglow create QQ号from群号，可混用已映射的 OpenID。"
        person, group = match.groups()
        targets = [(name, cfg) for name, cfg in profiles.items() if name != "default" and isinstance(cfg, dict)
                   and person in (cfg.get("qq_number"), cfg.get("member_openid"))
                   and group in (cfg.get("group_number"), cfg.get("group_openid"))]
        if len(targets) != 1:
            return "该账号与群的身份映射缺失或不唯一。"
        if memory_source is None:
            return "群记忆服务暂不可用。"
        name, profile = targets[0]
        group_id, member_id = profile["group_openid"], profile["member_openid"]
        records = await asyncio.to_thread(memory_source.member_memory_records, group_id, member_id)
        if not records:
            return "本群尚无该成员可导出的个人摘要。"
        records = [{"id": hashlib.sha256(text.encode()).hexdigest(), "summary": text,
                    "created_at_ms": round(created * 1000)} for text, created in records if text.strip()]
        if not records:
            return "本群尚无该成员可导出的个人摘要。"
        url = profile["base_url"].rstrip("/") + "/memory/import/mcqq-member"
        headers = {"Authorization": "Bearer " + profile["api_key"]}
        uid = subject_uid(group_id, member_id)
        async with aiohttp.ClientSession(timeout=aiohttp.ClientTimeout(total=120)) as client:
            for offset in range(0, len(records), 50):
                batch = records[offset:offset + 50]
                async with client.post(url, headers=headers, allow_redirects=False,
                                       json={"subject_uid": uid, "memories": batch}) as response:
                    response.raise_for_status()
                    data = await response.json()
                    if data.get("imported") != len(batch):
                        raise ValueError("Afterglow did not confirm the whole memory batch")
        await asyncio.to_thread(self._select, owner, name, create=True)
        return f"已导入 {len(records)} 条个人摘要并切换到 {name}。"
