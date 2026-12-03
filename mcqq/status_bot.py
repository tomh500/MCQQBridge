"""Text-only adapter for the two allowed observation commands."""
import asyncio
from collections import OrderedDict
import json
import math
import os
import re
import time

import aiohttp

from .server_status import QUERY_PATH, SERVER_ID


def format_status(data):
    if not isinstance(data, dict):
        raise ValueError("invalid response")
    if type(data.get("schema_version")) is not int or data["schema_version"] != 1:
        raise ValueError("unsupported schema")
    servers = data["servers"]
    if not isinstance(servers, list) or not 1 <= len(servers) <= 32:
        raise ValueError("servers")
    lines = ["【服务器状态】"]
    for item in servers:
        if not isinstance(item, dict):
            raise ValueError("server item")
        server = item["server_id"]
        if not isinstance(server, str) or not SERVER_ID.fullmatch(server):
            raise ValueError("server")
        freshness = item["freshness"]
        if freshness in ("missing", "expired"):
            lines.append(server + ("：状态未知（尚无快照）" if freshness == "missing" else "：状态未知（快照已过期）"))
            continue
        snapshot = item["snapshot"]
        if not isinstance(snapshot, dict):
            raise ValueError("snapshot")
        if freshness not in ("fresh", "stale") or snapshot["availability"] not in ("online", "offline"):
            raise ValueError("availability")
        online, capacity = snapshot["online_players"], snapshot["max_players"]
        if type(online) is not int or type(capacity) is not int or not 0 <= online <= capacity <= 100000 or capacity < 1:
            raise ValueError("players")
        age = item["age_seconds"]
        if type(age) not in (float, int) or not math.isfinite(age) or age < 0:
            raise ValueError("age")
        label = ("在线 " + str(online) + "/" + str(capacity)) if snapshot["availability"] == "online" else "离线"
        if freshness == "stale":
            label = "数据可能过期；最后观测：" + label
        for key, unit, upper in (("tps", " TPS", 1000), ("mspt_ms", " MSPT ms/tick", 60000)):
            value = snapshot[key]
            if value is not None:
                if type(value) not in (float, int) or not math.isfinite(value) or not 0 <= value <= upper:
                    raise ValueError("metric")
                label += f" | {value:g}{unit}"
        lines.append(f"{server}：{label}（{int(age)}秒前）")
    return "\n".join(lines)


async def read_master_players():
    path = os.environ["MCQQ_MASTER_PLAYER_SOCKET"]
    async with asyncio.timeout(3):
        reader, writer = await asyncio.open_unix_connection(path, limit=1024)
        try:
            writer.write(b"players\n")
            await writer.drain()
            data = json.loads(await reader.readline())
        finally:
            writer.close()
    proxies = data["proxy_count"]
    if type(proxies) is not int or not 1 <= proxies <= 32:
        raise ValueError("invalid Master proxy count")
    if "error" not in data:
        counts = data["online_players"], data["max_players"]
        if any(type(value) is not int or not 0 <= value <= 3200000 for value in counts):
            raise ValueError("invalid Master player counts")
    return data


async def master_network_status():
    version = "未知"
    unavailable = "状态服务暂时不可用，请稍后重试。"
    try:
        data = await read_master_players()
        revision = data["revision"]
        commit, commits = revision["commit"], revision["count"]
        if type(commits) is int and commits > 0 and isinstance(commit, str) and re.fullmatch(r"[0-9a-f]{7,40}", commit):
            version = f"{commit}（{commits}）"
        online, capacity = data["online_players"], data["max_players"]
        return version, f"{online}/{capacity} 人"
    except (OSError, EOFError, TimeoutError, ValueError, KeyError, TypeError, AttributeError):
        return version, unavailable


async def reply(bot, message):
    now = time.monotonic()
    limits = getattr(bot, "status_limits", None)
    if limits is None:
        limits = bot.status_limits = OrderedDict()
    group = message.group_openid
    if now - limits.get(group, -100000) < 5:
        return "状态查询过于频繁，请稍后重试。"
    limits[group] = now
    limits.move_to_end(group)
    while len(limits) > 1024:
        limits.popitem(last=False)
    payload = dict(schema_version=1, app_id=bot.settings["app_id"], group_openid=group,
                   member_openid=message.author.member_openid, event_id=message.id)
    try:
        data = await asyncio.wait_for(bot.call_service(QUERY_PATH, payload), timeout=3)
        if not isinstance(data, dict):
            raise ValueError("invalid response")
        if data.get("code") == "rate_limited":
            return "状态查询过于频繁，请稍后重试。"
        if data.get("code") == "disabled":
            return "服务器状态查询尚未启用。"
        return format_status(data)
    except (aiohttp.ClientError, asyncio.TimeoutError, OSError, EOFError, ValueError, KeyError, TypeError, OverflowError):
        return "状态服务暂时不可用，请稍后重试。"
