"""Local owner preferences for the single-user Afterglow instance."""
import json
import logging
import os
import re
import time
from pathlib import Path

from .llm_worker_client import LLMUnavailable, call

ROOT = Path("data")
log = logging.getLogger(__name__)
HELP = ("/cmd 私聊 模型 查看订阅模型\n/cmd 私聊 模型 1 2 选择模型和档位\n"
        "/cmd 私聊 API 配置名 启用单独计费的官方 API\n/cmd 私聊 默认 恢复订阅默认\n"
        "API 密钥只在服务器配置，不要发到 QQ。")


def selected(root):
    p = root / "private-selection.json"
    return json.loads(p.read_text("utf8")) if p.exists() else {}


def profile(root, name):
    if not re.fullmatch(r"[a-zA-Z0-9_-]{1,32}", name):
        raise ValueError()
    p = root / "private-api.json"
    if p.is_symlink() or (os.name != "nt" and p.stat().st_mode & 0o077):
        raise ValueError()
    cfg = json.loads(p.read_text("utf8"))[name]
    if (cfg["base_url"].rstrip("/") not in ("https://api.openai.com", "https://api.openai.com/v1")
            or cfg["protocol"] not in ("chat", "responses") or not cfg["api_key"].strip()
            or cfg.get("enabled") is not True or not re.fullmatch(r"[\w.-]{1,100}", cfg["model"])
            or type(cfg["daily_calls"]) is not int or cfg["daily_calls"] <= 0):
        raise ValueError()
    return cfg


async def manage(bot, uid, text):
    from .owner_console import audit, connection, init, owner
    if not owner(bot.settings, uid):
        return "无总代管理权限"
    if text in ("", "状态"):
        cur = selected(ROOT)
        return "Afterglow · " + (" ".join(cur.values()) or "默认订阅") + "\n" + HELP
    if text == "模型":
        rows = list((await call(bot.group_ai.config, "/work-models", timeout=45)).items())
        bot.private_menu = (uid, time.monotonic()+300, rows)
        return "Afterglow · 5 分钟内发 /cmd 私聊 模型 1 2\n" + "\n".join(
            f"{n}. {m} " + " ".join(f"{j}={v}" for j,v in enumerate(levels,1))
            for n,(m,levels) in enumerate(rows,1))
    match = re.fullmatch(r"模型 +([1-9]\d?) +([1-9])", text)
    if match:
        who, expiry, rows = getattr(bot, "private_menu", (None, 0, []))
        if who != uid or time.monotonic() >= expiry:
            return "请先发送 /cmd 私聊 模型"
        try:
            model, levels = rows[int(match[1])-1]
            choice = {"model": model, "effort": levels[int(match[2])-1]}
        except IndexError:
            return "序号超出范围。"
    elif text == "默认":
        choice = {}
    elif text.startswith("API "):
        try:
            cfg = profile(ROOT, text[4:])
        except (KeyError, OSError, TypeError, ValueError):
            return "配置未启用或不合规。请在服务器检查 private-api.json。"
        choice = {"api": text[4:], "model": cfg["model"]}
    else:
        return HELP
    with connection(bot.settings) as db:
        init(db)
    ROOT.mkdir(mode=0o700, exist_ok=True)
    tmp = ROOT / "private-selection.tmp"
    tmp.write_text(json.dumps(choice), encoding="utf8")
    tmp.replace(ROOT / "private-selection.json")
    audit(bot.settings, "Afterglow 模型", " ".join(choice.values()) or "默认")
    return "Afterglow 已设置为 " + (" ".join(choice.values()) or "默认订阅")


async def intent(bot, uid, text):
    from .owner_console import owner, handle, TARGETS
    if not owner(getattr(bot,"settings",{}), uid) or text.startswith(("/", "#")):
        return None
    if not text.strip():
        return None
    question = re.sub(r"[ ，,。？！?!]", "", text)
    pc_query = re.fullmatch(r"(?:请|帮我|麻烦)?(?:查一下|看看|看一下|查查)?(?:我[的家]?)?(?:电脑|PC|主机)"
                    r"(?:现在|还|现在还)?(?:开着|开机|开了|开着机|在线|关机|关了|有没有开机|是否在线|状态)"
                    r"(?:了|着)?(?:吗|没|没有|么|呢|嘛)?", question, re.I)
    allowed = {"状态","在线","唤醒电脑","电脑状态","工作","预算","历史玩家","白名单","玩家概况"}
    allowed.update(f"{op} {target}" for op in ("启动","停止","重启","备份") for target in TARGETS)
    try:
        result = await call(bot.group_ai.config, "/complete", {
            "mode":"chatgpt", "max_tokens":512,
            "messages":[{"role":"system","content":"分类当前主人直接要求的电脑、服务器、在线人数和预算查询或操作，闲聊、否定、转述和不明确返回无。"
                         "需要查证实际数据、分析、计算、对比、调查原因、查询文件、制作文档和表格或要求用 Codex 时均输出工作，即使没有对应选项。"
                         "只问个人电脑是否在线选电脑状态。只有简单在线人数查询选在线。只输出一个选项："+"、".join(sorted(allowed))},
                        {"role":"user","content":text}],
            "context":{"category":"chat","task":"private_intent","trigger":"private","role":"owner"}}, timeout=40)
        action = result["data"]["text"].strip().strip("。.")
    except (LLMUnavailable,KeyError,TypeError,TimeoutError,AttributeError) as exc:
        log.warning("Private classifier failed (%s)", getattr(exc, "code", type(exc).__name__))
        action = ""
    if not action:
        if re.search(r"查|看看|状态|在线|电脑|服务器|codex|harness|执行|唤醒", text, re.I):
            action = "工作"
    if pc_query:
        action = "电脑状态"
    if text in ("wake-up", "wake-pc"):
        action = "唤醒电脑"
    if re.search("不要|别查|别帮|别看|别执行|不想|不用|假如|如果|引用|转发",text):
        return None
    from .owner_work import player_query
    if re.search(r"codex|harness|分析|比较|对比|统计|分别|原因|占用|排行|多少次|哪些|平均", text, re.I):
        action = "工作"
    elif action != "工作":
        action = player_query(text) or action
    if action not in allowed:
        return None
    if action == "唤醒电脑" and text not in ("wake-up","wake-pc") and not re.fullmatch(r"(?:请|帮我|请帮我)?(?:唤醒|叫醒|打开)(?:我的|我)?(?:电脑|PC)[！。!]?", text,re.I):
        return None
    if action == "工作":
        log.info("Private route: owner_codex")
        from .owner_work import run_task
        return await run_task(bot, uid, text)
    log.info("Private route: owner_console")
    return await handle(bot, uid, action)

def reserve(root, name, limit):
    import sqlite3
    from contextlib import closing
    day = int((time.time()+28800)//86400)
    with closing(sqlite3.connect(root/"private-usage.db")) as db, db:
        db.execute("BEGIN IMMEDIATE")
        db.execute("CREATE TABLE IF NOT EXISTS usage(day INTEGER,name TEXT,calls INTEGER,PRIMARY KEY(day,name))")
        db.execute("INSERT OR IGNORE INTO usage VALUES(?,?,0)", (day,name))
        if not db.execute("UPDATE usage SET calls=calls+1 WHERE day=? AND name=? AND calls<?",
                          (day,name,limit)).rowcount:
            raise LLMUnavailable("cycle_stop")
