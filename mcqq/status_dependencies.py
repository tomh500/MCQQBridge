"""Read-only dependency checks for the QQ status card."""

import asyncio
import logging
import re
import sqlite3
import time

import aiohttp
import pymongo
import pymysql
import redis
import yaml

from .config import read_mapping
from .llm_transport import daily_cache

log = logging.getLogger(__name__)
UNAVAILABLE = "暂不可用"
DEFAULT_LLM_TIMEOUT_MS = 5000


async def llm_available(group_ai, timeout_ms=DEFAULT_LLM_TIMEOUT_MS):
    if group_ai is None or not group_ai.configured():
        return False
    if type(timeout_ms) is not int or timeout_ms <= 0:
        timeout_ms = DEFAULT_LLM_TIMEOUT_MS
    task = asyncio.create_task(group_ai.complete([{"role": "user", "content": "hi"}], max_tokens=64, meter=False),
                               name="mcqq-status-llm-probe")
    try:
        result = await asyncio.wait_for(task, timeout_ms / 1000)
        return isinstance(result, str) and bool(result.strip())
    except (aiohttp.ClientError, OSError, TimeoutError, ValueError, KeyError, IndexError, TypeError) as error:
        log.info("Status LLM probe failed (%s)", type(error).__name__)
        return False


async def llm_cache_rate(group_ai):
    history = getattr(group_ai, "history", None)
    if history is None:
        return "暂无用量数据"
    try:
        return await asyncio.wait_for(asyncio.to_thread(daily_cache, getattr(history, "local", history)), 2)
    except (sqlite3.Error, TimeoutError):
        return UNAVAILABLE


async def integration_versions(settings, group_ai):
    astrbot = settings.get("astrbot_status_base_url")
    if not astrbot and group_ai is not None:
        astrbot = (group_ai.config.get("astrbot_chat") or {}).get("base_url")
    async with aiohttp.ClientSession(timeout=aiohttp.ClientTimeout(total=2)) as client:
        return await asyncio.gather(_astrbot_version(client, astrbot),
                                    _afterglow_version(client, settings.get("afterglow_connection")))


async def _read_version(client, url, key, *, wrapped=False):
    async with client.get(url, allow_redirects=False) as response:
        response.raise_for_status()
        payload = await response.json()
    if wrapped:
        payload = payload["data"]
    value = payload.get(key)
    return value if isinstance(value, str) and re.fullmatch(r"v?[0-9][0-9A-Za-z.+-]{0,39}", value) else UNAVAILABLE


async def _astrbot_version(client, base_url):
    if isinstance(base_url, str) and base_url:
        try:
            return await _read_version(client, base_url.rstrip("/") + "/api/v1/stats/versions",
                                       "astrbot_version", wrapped=True)
        except (aiohttp.ClientError, OSError, TimeoutError, ValueError, KeyError, TypeError, AttributeError):
            pass
    return UNAVAILABLE


async def _afterglow_version(client, connection_file):
    if connection_file:
        try:
            config = await asyncio.to_thread(read_mapping, connection_file)
            if config.get("ready"):
                return await _read_version(client, config["base_url"].rstrip("/") + "/healthz", "version")
        except (aiohttp.ClientError, OSError, TimeoutError, ValueError, KeyError, TypeError, AttributeError, yaml.YAMLError):
            pass
    return UNAVAILABLE


def _mysql_count(options, table, predicate="", parameters=()):
    options = {**options, "connect_timeout": 2, "read_timeout": 2, "write_timeout": 2}
    with pymysql.connect(**options) as connection, connection.cursor() as cursor:
        cursor.execute(f"SELECT /*+ MAX_EXECUTION_TIME(1500) */ COUNT(*) FROM {table}{predicate}", parameters)
        return cursor.fetchone()[0]


def _sql_count(history):
    if history is None:
        return 0
    local = getattr(history, "local", history)
    memory = getattr(history, "mysql", None)
    raw = getattr(history, "raw_sql", None)
    cache = getattr(history, "cache_sql", None)
    if memory is None:
        with local.connect() as connection:
            count = connection.execute("SELECT COUNT(*) FROM group_ai_memory").fetchone()[0]
    else:
        count = _mysql_count(memory, "mcqq_group_ai_memory")
    if raw is not None:
        count += _mysql_count(raw.options, "mcqq_group_ai_history")
    if cache is not None:
        count += _mysql_count(cache.options, "mcqq_group_ai_cache", " WHERE expires>%s", (time.time(),))
    return count


def _mongo_count(history):
    collection = getattr(history, "raw", None)
    return collection.count_documents({}, hint="_id_", maxTimeMS=1500) if collection is not None else 0


def _known_redis_count(history):
    names = history.redis_keys()
    # Include pre-index avatars while they age out of Redis.
    if history.profiles is not None:
        profiles = history.profiles.find({}, {"group": 1, "member": 1, "avatar": 1}, max_time_ms=1000)
        for profile in profiles:
            member = f"{profile['group']}:{profile['member']}"
            names.add(history.cache_key("avatar-member", member))
            if profile.get("avatar"):
                names.add(history.cache_key("avatar-url", profile["avatar"]))
    names = list(names)
    count = 0
    deadline = time.monotonic() + 1.5
    for offset in range(0, len(names), 100):
        if time.monotonic() >= deadline:
            raise TimeoutError("Redis status timeout")
        with history.cache.pipeline(transaction=False) as pipe:
            for name in names[offset:offset+100]:
                pipe.get(name)
            count += sum(value is not None for value in pipe.execute())
    return count


def _redis_count(history):
    client = getattr(history, "cache", None)
    if client is None:
        return 0
    if getattr(history, "restricted_redis", False):
        return _known_redis_count(history)
    try:
        return _scan_count(history, client)
    except redis.exceptions.NoPermissionError:
        history.restricted_redis = True
        return _known_redis_count(history)


def _scan_count(history, client):
    prefix = re.sub(r"([\\*?\[\]])", r"\\\1", history.key_prefix)
    deadline = time.monotonic() + 1.5
    cursor, keys = 0, set()
    while True:
        cursor, batch = client.scan(cursor, match=prefix + ":*", count=200)
        if batch:
            with client.pipeline(transaction=False) as pipeline:
                for key in batch:
                    pipeline.ttl(key)
                keys.update(key for key, ttl in zip(batch, pipeline.execute()) if ttl >= 0)
        if not cursor:
            return len(keys)
        if time.monotonic() >= deadline:
            raise TimeoutError("Redis cache scan exceeded its status budget")


async def cache_counts(history):
    async def count(check):
        try:
            return await asyncio.wait_for(asyncio.to_thread(check, history), timeout=2.5)
        except (OSError, TimeoutError, sqlite3.Error, pymysql.MySQLError,
                pymongo.errors.PyMongoError, redis.RedisError) as error:
            log.info("Status cache count failed (%s)", type(error).__name__)
            return UNAVAILABLE

    return await asyncio.gather(count(_sql_count), count(_mongo_count), count(_redis_count))
