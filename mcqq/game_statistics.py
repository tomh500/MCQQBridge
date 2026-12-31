"""Read GALStatus snapshots for the authenticated bridge and master API."""
import asyncio
import json
from pathlib import Path
import time
import uuid

from aiohttp import web


def read_player(root, player_uuid):
    player_uuid = str(uuid.UUID(player_uuid))
    result = []
    for server in ("lobby", "survival", "bw", "minigames"):
        path = Path(root) / "server" / server / "plugins" / "GALStatus" / "statistics" / (player_uuid + ".json")
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
        except FileNotFoundError:
            continue
        if data.get("schema_version") != 1 or data.get("uuid") != player_uuid:
            raise ValueError("invalid statistics snapshot")
        data["server"] = server
        data["stale"] = time.time() * 1000 - data["updated_at"] > 180000
        if data["stale"]:
            data["online"] = False
        result.append(data)
    return {"uuid": player_uuid, "servers": result}


def register(app, cfg):
    async def player_statistics(request):
        root = cfg.get("game_statistics_root", "/home/ubuntu/mcserver")
        data = await asyncio.to_thread(read_player, root, request.match_info["uuid"])
        return web.json_response(data)

    app.router.add_get("/v1/statistics/{uuid}", player_statistics)
