"""Supported SDK surface for Python plugin API version 1."""

from collections.abc import Mapping
from dataclasses import dataclass, field
from datetime import datetime
import re
from types import SimpleNamespace
from typing import Any, Protocol

from . import status_bot

PERMISSIONS = frozenset({
    "bridge.actor_role.read",
    "master.players.read",
    "minecraft.status.read",
    "minecraft.player_command.submit",
})


class PluginHost(Protocol):
    async def role_for(self, group: str, member: str) -> str: ...
    async def group_response(self, message: object) -> str: ...


@dataclass(frozen=True)
class GroupCommandEvent:
    id: str
    group_id: str
    actor_id: str
    command: str
    argument: str
    received_at: datetime


@dataclass(frozen=True)
class MasterPlayers:
    online: int | None
    capacity: int | None
    proxy_count: int


@dataclass(frozen=True)
class PluginContext:
    event: GroupCommandEvent
    config: Mapping[str, Any]
    _host: PluginHost = field(repr=False)
    _permissions: frozenset[str] = field(repr=False)

    def _require(self, permission):
        if permission not in self._permissions:
            raise PermissionError(f"Plugin capability not granted: {permission}")

    async def actor_role(self) -> str:
        self._require("bridge.actor_role.read")
        return await self._host.role_for(self.event.group_id, self.event.actor_id)

    async def master_players(self) -> MasterPlayers:
        self._require("master.players.read")
        data = await status_bot.read_master_players()
        if "error" in data:
            return MasterPlayers(None, None, data["proxy_count"])
        return MasterPlayers(data.get("online_players"), data.get("max_players"), data["proxy_count"])

    async def minecraft_status(self) -> str:
        self._require("minecraft.status.read")
        return await self._dispatch("/在线")

    async def player_command(self, target: str, command: str) -> str:
        self._require("minecraft.player_command.submit")
        if not re.fullmatch(r"[a-z0-9_-]{1,64}", target) or target == "all":
            raise ValueError("Expected one Minecraft target")
        text = command.strip().removeprefix("/")
        if not text.strip() or any(char in command for char in "\r\n\0"):
            raise ValueError("Expected one Minecraft command")
        return await self._dispatch(f"/发命令 {target} /{text}")

    async def _dispatch(self, content):
        event = self.event
        return await self._host.group_response(SimpleNamespace(
            id=event.id, content=content, group_openid=event.group_id,
            author=SimpleNamespace(member_openid=event.actor_id),
        ))
