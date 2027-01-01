"""Produce a separate private candidate. Never overwrite the live configuration."""
import argparse
from contextlib import closing
import json
import os
from pathlib import Path
import sqlite3

import yaml


def upgrade(cfg, personas=None):
    cfg["backend"] = "harness"
    cfg.setdefault("agent", {}).setdefault("proactive", True)
    if cfg.get("mode") == "chatgpt":
        cfg.setdefault("chatgpt", {}).update(chat_model="gpt-6-luna", chat_effort="medium",
            night_model="gpt-6-luna", night_effort="low", summary_model="gpt-6-luna")
        limits = cfg.setdefault("limits", {})
        limits.update(all_day=True, tokens_per_minute=max(48000, limits.get("tokens_per_minute", 0)))
        limits.setdefault("unverified_per_hour", 3)
        limits.setdefault("hourly_points", 4)
        limits.setdefault("image_tokens", 2048)
    if "astrbot_gateway" in cfg:
        cfg["astrbot_gateway"]["enabled"] = False
    if personas and not cfg.get("examples"):
        with closing(sqlite3.connect(Path(personas).resolve().as_uri()+"?mode=ro", uri=True)) as db:
            rows = db.execute("SELECT begin_dialogs FROM personas WHERE system_prompt=?", (cfg["system_prompt"],)).fetchall()
        if len(rows) != 1:
            raise ValueError("Expected one exact persona match")
        dialogs = json.loads(rows[0][0] or "[]")
        if not isinstance(dialogs, list) or not all(isinstance(v, str) for v in dialogs):
            raise ValueError("Unknown persona dialogue structure")
        cfg["examples"] = [{"role": ("user", "assistant")[i % 2], "content": v} for i,v in enumerate(dialogs)]
    return cfg


def snow(cfg):
    cfg.setdefault("statusCommand", {}).update(enabled=False, swallow=False)
    return cfg


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--personas")
    parser.add_argument("--snowluma", action="store_true")
    args = parser.parse_args()
    source = args.source.read_text(encoding="utf-8")
    if args.snowluma:
        data = json.dumps(snow(json.loads(source)), ensure_ascii=False, indent=2)
    else:
        data = yaml.safe_dump(upgrade(yaml.safe_load(source), args.personas), allow_unicode=True, sort_keys=False)
    with os.fdopen(os.open(args.output, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600), "w", encoding="utf-8") as out:
        out.write(data)


if __name__ == "__main__":
    main()
