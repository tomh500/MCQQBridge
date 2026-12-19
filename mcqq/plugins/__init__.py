"""Manifest loading and registration for built-in and installed plugins."""
from dataclasses import dataclass, replace
from importlib.resources import files
from importlib.util import module_from_spec, spec_from_file_location
from inspect import iscoroutinefunction
import logging
from pathlib import Path
import re
import sys

import yaml

from ..plugin_api import PERMISSIONS
from . import member_intel

log = logging.getLogger(__name__)
API_VERSION = 1
RESERVED_COMMANDS = frozenset("""
    机器状态情报 伺服器情报 状态情报 情报 status 在线 服务器 帮助 help 本群ID 群服互通
    SMP头衔 SMP账号 服状态 群情报 群讯息情报统计 发命令 大发命令 跨群信息 跨群消息
    设bot管理 取缔bot管理 取消bot管理 设置头衔 清除头衔 绑定Java 绑定基岩 关联基岩
    我的绑定 换绑Java 换绑基岩 解绑 解除关联 绑定 换绑 引导验证 今日老婆 换老婆 展开
    历史讯息向量化
    """.split())


@dataclass(frozen=True)
class GroupCommand:
    name: str
    category: str
    schedule: str
    argument: str
    config: dict
    handler: object
    plugin: str
    sdk: bool = False
    permissions: frozenset[str] = frozenset()


def load_command(plugin, handler):
    config = yaml.safe_load(files(__package__).joinpath("manifests", plugin, "plugin.yml").read_text(encoding="utf-8"))
    spec = config["command"]
    if not spec["name"] or not spec["category"] or spec.get("argument") not in ("mention", "text"):
        raise ValueError(f"Invalid group command manifest for {plugin}")
    return GroupCommand(spec["name"], spec["category"], spec["schedule"], spec["argument"], config, handler, plugin)


COMMANDS = {command.name: command for command in (load_command("member_intel", member_intel.handle),)}


def _load_external(plugin, options, registered):
    if not re.fullmatch(r"[a-z][a-z0-9_]{0,63}", plugin):
        raise ValueError("invalid plugin id")
    root = Path(options["path"]).resolve()
    manifest = yaml.safe_load((root / "plugin.yml").read_text(encoding="utf-8"))
    if not isinstance(manifest, dict) or manifest.get("id") != plugin or manifest.get("api_version") != API_VERSION:
        raise ValueError("plugin id or API version mismatch")
    if not isinstance(manifest.get("version"), str) or not manifest["version"]:
        raise ValueError("plugin version must be a nonempty string")
    if not isinstance(manifest.get("settings", {}), dict):
        raise ValueError("plugin settings must be a mapping")
    requested = manifest.get("permissions", [])
    granted = options.get("permissions", [])
    if (not isinstance(requested, list) or not isinstance(granted, list)
            or not all(isinstance(value, str) for value in requested + granted)
            or not set(requested) <= PERMISSIONS.intersection(granted)):
        raise ValueError("plugin requested an unknown or ungranted capability")
    entry = root / manifest.get("entrypoint", "main.py")
    if not entry.resolve().is_relative_to(root) or entry.suffix != ".py" or not entry.is_file():
        raise ValueError("entrypoint must be a Python file inside the plugin")
    specs = manifest.get("commands")
    if not isinstance(specs, list) or not specs:
        raise ValueError("plugin must register at least one command")
    taken = {name.casefold() for name in registered} | {name.casefold() for name in RESERVED_COMMANDS}
    for command in specs:
        if not isinstance(command, dict):
            raise ValueError("command must be a mapping")
        name = command["name"]
        if (not isinstance(name, str) or not re.fullmatch(r"[^/\s]{1,32}", name)
                or name.casefold() in taken or command.get("argument", "text") not in ("mention", "text")
                or not isinstance(command.get("handler"), str) or not command["handler"].isidentifier()):
            raise ValueError("invalid or duplicate plugin command")
        taken.add(name.casefold())

    module_name = f"mcqq_external_{plugin}"
    spec = spec_from_file_location(module_name, entry, submodule_search_locations=[str(root)])
    module = module_from_spec(spec)
    sys.modules[module_name] = module
    try:
        spec.loader.exec_module(module)
        commands = []
        for command in specs:
            handler = getattr(module, command["handler"])
            if not iscoroutinefunction(handler):
                raise ValueError("plugin command handler must be async")
            commands.append(GroupCommand(
                command["name"], command.get("category", "entertainment"), command.get("schedule", "always"),
                command.get("argument", "text"), {"command": command, "settings": manifest.get("settings", {})},
                handler, plugin, sdk=True, permissions=frozenset(requested),
            ))
    except Exception:
        sys.modules.pop(module_name, None)
        raise
    return commands


def load_group_commands(settings):
    commands = dict(COMMANDS)
    for plugin, options in (settings.get("plugins") or {}).items():
        if not isinstance(options, dict) or not options.get("path") or not options.get("enabled", True):
            continue
        try:
            for command in _load_external(plugin, options, commands):
                commands[command.name] = command
        except Exception as error:
            log.error("Could not load plugin %s (%s): %s", plugin, type(error).__name__, error)
    return commands


def match_group_command(text, commands=None):
    commands = COMMANDS if commands is None else commands
    pieces = text[1:].split(maxsplit=1) if text.startswith("/") else []
    return (commands.get(pieces[0]), pieces[1] if len(pieces) > 1 else "") if pieces else (None, "")


def configure_group_command(command, settings):
    overrides = settings.get("plugins", {}).get(command.plugin, {})
    if not overrides.get("enabled", True):
        return None
    if not overrides:
        return command
    spec = command.config["command"]
    options = overrides.get("command", {})
    runtime = {**spec, **options}
    if "quota" in spec:
        runtime["quota"] = {**spec["quota"], **options.get("quota", {})}
    return replace(command, schedule=runtime.get("schedule", command.schedule), config={
        **command.config,
        "command": runtime,
        "skill": {**command.config.get("skill", {}), **overrides.get("skill", {})},
        "settings": {**command.config.get("settings", {}), **overrides.get("settings", {})},
    })


def quota_config(command):
    quota = command.config["command"].get("quota")
    return quota if quota and quota.get("enabled", True) else None
