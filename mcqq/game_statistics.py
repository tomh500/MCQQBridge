"""Read GALStatus snapshots for the authenticated bridge and master API."""
import asyncio
import json
import contextlib
import logging
from pathlib import Path
import time
import uuid

from aiohttp import web

from .game_statistics_history import History, bedwars_rows

log = logging.getLogger(__name__)
SERVERS = ("lobby", "survival", "bw", "minigames")


def read_player(root, player_uuid):
    player_uuid = str(uuid.UUID(player_uuid))
    result = []
    for server in SERVERS:
        path = Path(root) / "server" / server / "plugins" / "GALStatus" / "statistics" / (player_uuid + ".json")
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
        except FileNotFoundError:
            continue
        if data.get("schema_version") not in (1, 2) or data.get("uuid") != player_uuid:
            raise ValueError("invalid statistics snapshot")
        data["server"] = server
        data["stale"] = time.time() * 1000 - data["updated_at"] > 180000
        if data["stale"]:
            data["online"] = False
        result.append(data)
    bw = next((item for item in result if item["server"] == "bw"), None)
    cached = bw and not bw["stale"] and bw["online"] and bw.get("native", {}).get("bedwars1058", {}).get("available")
    if not cached:
        try:
            native = bedwars_rows(root, player_uuid)
            if native:
                if bw is None:
                    bw = {"schema_version": 2, "uuid": player_uuid, "server": "bw", "online": False,
                          "statistics": {}, "stale": False, "updated_at": int(time.time() * 1000)}
                    result.append(bw)
                bw.setdefault("native", {})["bedwars1058"] = native[0]
        except Exception as failure:
            log.warning("Native BW statistics unavailable (%s)", type(failure).__name__)
    return {"uuid": player_uuid, "servers": result}


def collect_snapshots(root, history, seen, native_bucket):
    snapshots = []
    updated = {}
    acknowledged = []
    for server in SERVERS:
        directory = Path(root) / "server" / server / "plugins/GALStatus/statistics"
        for path in directory.glob("*.json"):
            try:
                item = json.loads(path.read_text(encoding="utf-8"))
                player = str(uuid.UUID(path.stem))
                if item.get("uuid") != player or item.get("schema_version") not in (1, 2):
                    raise ValueError("snapshot identity")
                timestamp = int(item["updated_at"])
                key = (server, player)
                if seen.get(key) == timestamp:
                    continue
                item["server"] = server
                snapshots.append(item)
                updated[key] = timestamp
            except (OSError, ValueError, KeyError, TypeError):
                log.warning("Skipping invalid %s statistics snapshot", server)
        outbox = directory.parent / "statistics-outbox"
        for path in sorted(outbox.glob("*.json"))[:250]:
            try:
                item = json.loads(path.read_text(encoding="utf-8"))
                player = str(uuid.UUID(item["uuid"]))
                if not path.name.startswith(player + "-") or item.get("schema_version") not in (1, 2):
                    raise ValueError("outbox identity")
                item["server"] = server
                int(item["updated_at"])
                snapshots.append(item)
                acknowledged.append(path)
            except (OSError, ValueError, KeyError, TypeError):
                log.warning("Skipping invalid %s queued snapshot", server)
    bucket = int(time.time() // 60) * 60000
    next_native_bucket = native_bucket
    if native_bucket != bucket:
        try:
            for row in bedwars_rows(root):
                snapshots.append({"schema_version": 2, "server": "bw", "uuid": row["uuid"],
                                  "name": row["name"], "updated_at": bucket, "observation_only": True,
                                  "native": {"bedwars1058": row}})
            next_native_bucket = bucket
        except Exception as failure:
            log.warning("Native BW history ingestion failed (%s)", type(failure).__name__)
    history.save(snapshots)
    for path in acknowledged:
        try:
            path.unlink(missing_ok=True)
        except OSError:
            log.warning("Statistics queue cleanup deferred")
    return updated, next_native_bucket


def register(app, cfg):
    root = cfg.get("game_statistics_root", "/home/ubuntu/mcserver")
    storage = cfg.get("group_ai_storage", {})
    history = History(storage, cfg.get("game_statistics_history_table", "mcqq_game_statistics_snapshots")) if storage.get("mysql") else None

    async def player_statistics(request):
        data = await asyncio.to_thread(read_player, root, request.match_info["uuid"])
        return web.json_response(data)

    async def player_history(request):
        if history is None:
            raise web.HTTPServiceUnavailable(text="统计历史数据库未配置。")
        player = str(uuid.UUID(request.match_info["uuid"]))
        start = int(request.query.get("start", "0"))
        end = int(request.query.get("end", str(int(time.time() * 1000))))
        limit = int(request.query.get("limit", "200"))
        if start < 0 or end < start or not 1 <= limit <= 1000:
            raise ValueError("statistics interval")
        try:
            result = await asyncio.to_thread(history.read, player, start, end, limit)
        except Exception as failure:
            log.warning("Statistics history query failed (%s)", type(failure).__name__)
            raise web.HTTPServiceUnavailable(text="统计历史暂时不可用。")
        return web.json_response(result)

    async def ingestion():
        seen, native_bucket = {}, None
        initialized = False
        while True:
            try:
                if not initialized:
                    await asyncio.to_thread(history.initialize)
                    initialized = True
                    log.info("Game statistics MySQL history ready")
                updated, native_bucket = await asyncio.to_thread(collect_snapshots, root, history, seen, native_bucket)
                seen.update(updated)
            except Exception as failure:
                log.warning("Statistics history ingestion failed (%s)", type(failure).__name__)
            await asyncio.sleep(15)

    async def context(application):
        task = asyncio.create_task(ingestion())
        yield
        task.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await task

    if history is not None:
        app.cleanup_ctx.append(context)
    app.router.add_get("/v1/statistics/{uuid}", player_statistics)
    app.router.add_get("/v1/statistics/{uuid}/history", player_history)
