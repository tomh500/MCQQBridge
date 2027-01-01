"""Private-only adapter for the existing Afterglow OpenAI-compatible endpoint."""
import asyncio
import hashlib
import json
import logging
import sqlite3
import re
from pathlib import Path

import aiohttp
import yaml

from .afterglow_profiles import AfterglowProfiles

log = logging.getLogger(__name__)


class Afterglow:
    def __init__(self, connection_path):
        self.path = Path(connection_path)
        self.locks = {}
        self.profiles = AfterglowProfiles(self.path.parent / "data" / "afterglow-profiles.sqlite3")

    async def respond(self, user_openid, text, *, memory_source=None, observation=None):
        try:
            from .config import read_mapping
            cfg = read_mapping(self.path)
        except (OSError, ValueError, yaml.YAMLError):
            return "Afterglow 私聊接入尚未配置，请联系管理员。"
        if user_openid not in cfg.get("official_users", []):
            return "此私聊功能仅向已授权用户开放。"
        if not cfg.get("ready"):
            return "Afterglow 暂未就绪。"
        if text in ("/续温状态", "续温状态"):
            return "Afterglow 已就绪。"
        if text.startswith(("/续温 ", "续温 ")):
            text = text.split(maxsplit=1)[1]
        if not text.strip():
            return None
        lock = self.locks.setdefault(user_openid, asyncio.Lock())
        async with lock:
            profiles = cfg.get("persona_profiles") or {}
            try:
                active = await self.profiles.selected(user_openid, profiles)
            except (OSError, sqlite3.Error):
                return "Afterglow 人格选择暂时无法读取。"
            if text == "/afterglow" or text.startswith("/afterglow "):
                try:
                    return await self.profiles.command(user_openid, profiles, text, memory_source)
                except (aiohttp.ClientError, OSError, TimeoutError, ValueError, KeyError, sqlite3.Error) as error:
                    log.warning("Afterglow persona command failed (%s)", type(error).__name__)
                    return "人物记忆导入或切换暂未完成，请稍后重试。"
            backend = cfg if active == "default" else profiles[active]
            # Existing AstrBot origin can be configured per owner to retain its conversation ID.
            origin = cfg.get("origins", {}).get(user_openid)
            if active != "default":
                session = "qqbot:" + hashlib.sha256(f"{user_openid}:{active}".encode()).hexdigest()[:24]
            else:
                session = ("astrbot:" + hashlib.sha256(origin.encode()).hexdigest()[:24]
                           if origin else "qqbot:" + hashlib.sha256(user_openid.encode()).hexdigest()[:24])
            history = []
            if observation:
                history.append({"role":"assistant", "content":"本轮工具返回的数据：" + observation[:2400]})
            request = {"model": "afterglow", "stream": False, "conversation_id": session,
                       "messages": history + [{"role": "user", "content": text}]}
            try:
                async with aiohttp.ClientSession(timeout=aiohttp.ClientTimeout(total=180)) as client:
                    async with client.post(backend["base_url"].rstrip("/") + "/v1/chat/completions",
                                           headers={"Authorization": "Bearer " + backend["api_key"]}, json=request) as response:
                        if response.status != 200:
                            return "Afterglow 暂时无法回复，请稍后重试。"
                        data = await response.json()
                if data.get("policy", {}).get("should_reply") is False:
                    return None
                reply = data["choices"][0]["message"]["content"]
                if not isinstance(reply, str) or not reply.strip() or reply.strip() == "[silent]":
                    return None
                token = re.search(r"\[sticker[:=]([\w-]{1,32})\]", reply)
                if token:
                    clean = re.sub(r"\[sticker[:=][^\]]*\]", "", reply).strip()
                    url = backend["base_url"].rstrip("/") + "/v1/stickers/" + token[1] + "/image"
                    async with aiohttp.ClientSession(timeout=aiohttp.ClientTimeout(total=15)) as client:
                        async with client.get(url, headers={"Authorization":"Bearer "+backend["api_key"]},
                                              allow_redirects=False) as resp:
                            if resp.status == 200 and resp.content_type in ("image/jpeg","image/png","image/gif"):
                                if resp.content_length and resp.content_length <= 5*1024*1024:
                                    return clean, await resp.read()
                    return clean or None
                return reply
            except (aiohttp.ClientError, asyncio.TimeoutError, KeyError, IndexError, TypeError, ValueError):
                log.warning("Afterglow private request failed")
                return "Afterglow 连接失败，请稍后重试。"
