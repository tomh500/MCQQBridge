"""Private QQ owner console. No chat content is interpreted by a shell."""
import asyncio
import hashlib
import hmac
import json
import logging
import re
import secrets
import sqlite3
import struct
import time
from contextlib import closing, contextmanager
from datetime import datetime, timedelta
from pathlib import Path

from . import chat_alerts, status_bot, status_dependencies
from .group_reports import BEIJING, midnight

TARGETS = {"代理": "proxy", "大厅": "lobby", "生存": "survival", "起床": "bw",
           "小游戏": "minigames", "接口": "qq-api", "机器人": "qq-bot"}
ACTIONS = {"启动": "start", "停止": "stop", "重启": "restart", "备份": "backup"}
HELP = (
    "总代 · 超管私信命令\n/cmd 身份  查看角色与指纹\n/cmd 帮助  只看命令，不拉取模型\n"
    "\n【电脑与 Agent】\n/cmd 电脑状态  检查当前在线情况，也可以问“我电脑开着吗”\n"
    "/cmd wake-up  立即发送唤醒包，稍后再查状态\n"
    "/cmd Agent 查电脑和服务器状态  多步查询，也可直接自然聊天\n"
    "/cmd Codex 任务描述  只读咨询，不执行终端命令\n"
    "/cmd 模型  查看工作模型与档位\n/cmd 模型 1 2  五分钟内选择第 1 个模型第 2 档\n"
    "\n【Afterglow 私聊】\n/cmd 私聊  查看当前设置与独立 API 用法\n"
    "/cmd 私聊 模型  查看回复模型\n/cmd 私聊 模型 1 2  选择回复模型与档位\n"
    "/cmd 私聊 默认  恢复默认订阅\n/续温状态  检查私聊配置\n"
    "\n【查询】\n/cmd 状态  服务与维护概况\n/cmd 在线  各服人数与玩家\n"
    "/cmd 历史玩家  生存服存档人数\n/cmd 白名单  主账号、关联账号和绑定标识尾号\n"
    "/cmd 诊断 生存  指定服务指标\n/cmd 用量  今日用量与缓存命中率\n"
    "/cmd 预算  套餐余量、重置时间与模型分布\n/cmd 审计 10  最近 10 条操作，最多 20 条\n"
    "\n【群务与提醒】\n/cmd 日报 一群 昨天  支持一群、二群及今天、昨天\n"
    "/cmd 公告 全服 内容  发布游戏公告\n/cmd 提醒 状态  检查词表\n"
    "/cmd 提醒 测试 文本  检查命中\n/cmd 提醒 重载  重新读取词表\n"
    "\n【服务】\n/cmd 重启 生存  也支持启动、停止、备份\n"
    f"目标可选{'、'.join(TARGETS)}，接口和机器人不支持备份\n"
    "/cmd 维护 开 15分钟  暂停普通玩家登录，支持 1–1440 分钟\n"
    "/cmd 维护 关  恢复登录\n收到验证码后，60 秒内发 /cmd 确认 验证码 或 /cmd 取消"
)
log = logging.getLogger(__name__)


def owner(cfg, uid):
    expected = cfg.get("private_master_sha256", "")
    return bool(uid and cfg.get("bot_roles", {}).get("owners") == [uid]
                and hmac.compare_digest(hashlib.sha256(uid.encode()).hexdigest(), expected))


@contextmanager
def connection(cfg):
    with closing(sqlite3.connect(cfg["database"])) as db, db:
        yield db


def maintenance(cfg):
    with connection(cfg) as db:
        row = db.execute("SELECT until FROM master_maintenance WHERE id=1").fetchone()
        return row[0] if row else 0


def init(db):
    db.execute("CREATE TABLE IF NOT EXISTS owner_work_model(owner TEXT PRIMARY KEY, model TEXT, effort TEXT)")
    db.execute("CREATE TABLE IF NOT EXISTS master_maintenance(id INTEGER PRIMARY KEY, until REAL)")
    db.execute("CREATE TABLE IF NOT EXISTS master_audit(created REAL, action TEXT, result TEXT)")


def audit(cfg, action, result):
    with connection(cfg) as db:
        db.execute("INSERT INTO master_audit VALUES(?,?,?)", (time.time(), action, result))


async def native(uid, *args):
    proc = await asyncio.create_subprocess_exec(str(Path.home()/".local/bin/luo-moss"), "--c2c", *args,
        stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.DEVNULL)
    out, _ = await proc.communicate((uid+"\n").encode())
    if proc.returncode:
        raise RuntimeError("master unavailable")
    return out.decode().strip()


async def packet_length(reader):
    value = 0
    for shift in (0, 7, 14):
        byte = (await reader.readexactly(1))[0]
        value |= (byte & 127) << shift
        if byte < 128:
            return value
    raise ValueError("status length")


async def server_players(name, port):
    try:
        async with asyncio.timeout(3):
            reader, writer = await asyncio.open_connection("127.0.0.1", port)
            try:
                hello = b"\0\xff\xff\xff\xff\x0f\x09127.0.0.1" + struct.pack(">HB", port, 1)
                writer.write(bytes([len(hello)]) + hello + b"\x01\x00")
                await writer.drain()
                size = await packet_length(reader)
                if size > 131072 or await reader.readexactly(1) != b"\0":
                    raise ValueError("status packet")
                length = await packet_length(reader)
                if length >= size:
                    raise ValueError("payload")
                info = json.loads(await reader.readexactly(length))["players"]
                names = [item["name"] for item in info.get("sample", []) if re.fullmatch(r"[\w.]{1,32}", item["name"])]
                return f"{name} {int(info['online'])} 人 " + " ".join(names[:20])
            finally:
                writer.close()
    except (OSError, TimeoutError, ValueError, TypeError, KeyError, asyncio.IncompleteReadError):
        return name+" 暂无快照"


def usage_today(cfg):
    with connection(cfg) as db:
        if not db.execute("SELECT 1 FROM sqlite_master WHERE name='master_usage'").fetchone():
            return "暂无完整样本"
        row = db.execute("SELECT inputs,hits,outputs,calls FROM master_usage WHERE day=?",
                         (datetime.now(BEIJING).date().isoformat(),)).fetchone()
    if not row:
        return "暂无完整样本"
    inputs, hits, outputs, calls = row
    cost = ((inputs-hits)*0.36 + hits*0.0072 + outputs*1.44)/1e6
    return (f"完整样本 {calls} 次，输入 {inputs}，输出 {outputs}\n"
            f"按当前单价估算 {cost:.5f}，按次 {calls*0.04:.4f}")


def group_for(bot, alias):
    cfg = bot.settings
    groups = [g for g in cfg["allowed_groups"] if cfg["chat_bridge"]["group_aliases"].get(g) == alias]
    if len(groups) == 1 and groups[0] in bot.daily_reports.groups:
        return groups[0]
    raise ValueError("group")


def parse_change(text):
    if text in ("唤醒电脑", "wake-up", "wake-pc"):
        return "wake", None
    args = text.split()
    if len(args) == 2 and args[0] in ACTIONS:
        target = TARGETS.get(args[1], args[1])
        if target in TARGETS.values() and not (args[0] == "备份" and target.startswith("qq-")):
            return ACTIONS[args[0]], target
    if text == "维护 关":
        return "maintenance", 0
    match = re.fullmatch(r"维护 开 (\d{1,4})分钟", text)
    if match and 1 <= int(match[1]) <= 1440:
        return "maintenance", int(match[1])
    if re.fullmatch(r"公告 全服 [^\x00-\x1f§]{1,300}", text):
        return "announce", text[6:]
    if re.fullmatch("日报 (一群|二群) (今天|昨天)", text):
        return "report", args[1:]
    return None


async def execute(bot, uid, op, value):
    cfg = bot.settings
    if op == "wake":
        from .owner_work import wake
        await wake()
        return "已发送唤醒包，尚未确认电脑上线。"
    if op in ACTIONS.values():
        result = await native(uid, op, value, "--confirm")
        if value == "qq-bot":
            return "已安排 5 秒后操作机器人。"
        return result
    if op == "report":
        group, start, end = value
        images, _ = await bot.daily_reports.report(group, start, end, manual=True)
        if not images:
            raise ValueError("empty report")
        for i, image in enumerate(images, 1):
            await bot.send_group_report_image(group, image, sequence=i)
        return "日报已发送"
    with connection(cfg) as db:
        if op == "maintenance":
            db.execute("INSERT OR REPLACE INTO master_maintenance VALUES(1,?)", (time.time()+60*value,))
            return f"暂停普通玩家登录 {value} 分钟" if value else "维护已关闭"
        if op == "announce":
            payload = dict(source="console", text=value, name="Console", uuid="", group_name="控制台", role="member")
            db.execute("INSERT INTO chat_queue(direction,event,payload,created) VALUES('game',?,?,?)",
                       ("master:"+secrets.token_hex(16), json.dumps(payload), time.time()))
            return "已加入游戏公告队列，等待代理接收"
    raise ValueError("operation")


async def handle(bot, uid, text):
    cfg = getattr(bot, "settings", {})
    granted = owner(cfg, uid)
    if text == "身份" and uid:
        return "私聊身份指纹 " + hashlib.sha256(uid.encode()).hexdigest()[:20] + ("，总代超级管理员" if granted else "，未授权")
    if not granted:
        return "无总代管理权限"
    try:
        return await dispatch(bot, uid, text)
    except Exception as exc:
        log.warning("Owner command unavailable (%s)", type(exc).__name__)
        return "操作未完成，请检查服务状态和审计记录。"


async def audited_execute(bot, uid, op, value, label):
    cfg = bot.settings
    audit(cfg, label, "开始")
    try:
        result = await execute(bot, uid, op, value)
    except Exception:
        audit(cfg, label, "失败")
        raise
    audit(cfg, label, "完成")
    return result


async def dispatch(bot, uid, text):
    if text in ("历史玩家", "白名单", "玩家概况"):
        from .owner_work import player_report
        with connection(bot.settings) as db:
            init(db)
        audit(bot.settings, text, "查询")
        return await asyncio.to_thread(player_report, bot.settings, text)
    if text.startswith(("Agent ", "agent ")):
        from .owner_work import run_task
        return await run_task(bot, uid, text[6:].strip())
    if text in ("电脑状态", "电脑", "pc", "PC"):
        from .owner_work import pc_status
        return await pc_status()
    if text in ("帮助", "命令"):
        return HELP
    if text == "私聊" or text.startswith("私聊 "):
        from .private_route import manage
        return await manage(bot, uid, text[2:].strip())
    cfg = bot.settings
    with connection(cfg) as db:
        init(db)
    with connection(cfg) as db:
        selection = db.execute("SELECT model,effort FROM owner_work_model WHERE owner=?", (uid,)).fetchone()
    if text in ("", "模型", "Codex", "codex") or text.startswith("模型 ") or re.fullmatch(r"\d+ +\d+", text):
        from .owner_work import menu
        return await menu(bot, uid, text, selection, connection, HELP)
    if text.startswith(("Codex ", "codex ")):
        from .owner_work import consult
        return await consult(bot, text[6:].strip(), selection)
    if text == "预算":
        from .llm_worker_client import call
        info = (await call(bot.group_ai.config, "/usage", timeout=40))["budget"]
        reset = info["reset"]
        reset = datetime.fromtimestamp(reset, BEIJING).strftime("%Y-%m-%d %H:%M") if reset else "未知"
        lines = ["预算不可验证，账号读数不足以精确归因" if info["unverified"] else "账号差值估算，非机器人精确账单",
                 f"观测 {info['observed']:.3f}% / 8%  {info['level']}",
                 f"账号剩余 {info['account_remaining']}%  北京时间重置 {reset}" if info["account_remaining"] is not None
                 else f"账号余量未知  北京时间重置 {reset}"]
        for model, row in info["models"].items():
            stats = "/".join(str(row[k]) if row[k] is not None else "未知" for k in ("inputs", "cached", "outputs"))
            lines.append(f"{model} {row['calls']}次 输入/缓存/输出 {stats}")
        for route in info.get("routes", []):
            lines.append(f"{route['model']} 请求强度 {route['effort']} {route['calls']}次")
        return "\n".join(lines)
    if text == "取消":
        bot.owner_pending = None
        return "已取消"
    if text.startswith("确认 "):
        pending = getattr(bot, "owner_pending", None)
        bot.owner_pending = None
        if not pending or pending[0] != uid or pending[1] < time.monotonic() or pending[2] != text[3:]:
            return "验证码无效或过期，请重新发起"
        op, value, label = pending[3:]
        return await audited_execute(bot, uid, op, value, label)
    change = parse_change(text)
    if change:
        op, value = change
        if op == "wake":
            return await audited_execute(bot, uid, op, value, text)
        note = ""
        if op == "report":
            group = group_for(bot, value[0])
            now = datetime.now(BEIJING)
            end = midnight(now) if value[1] == "昨天" else now
            start = midnight(now) - timedelta(days=int(value[1] == "昨天"))
            rows = await asyncio.to_thread(bot.daily_reports.history.day, group, start.timestamp(), end.timestamp())
            note = f"{start.date()}，{len(rows)} 条样本"
            value = (group, start, end)
        if op in ("stop", "restart", "backup"):
            note = "当前 SMP " + (await status_bot.master_network_status())[1] + "，目标服务将中断"
            if op == "stop" and value == "qq-bot":
                note += "，停止后需 SSH 启动机器人"
        code = f"{secrets.randbelow(1000000):06d}"
        bot.owner_pending = (uid, time.monotonic()+60, code, op, value, "公告" if op=="announce" else text)
        return f"{text}\n{note}\n60 秒内发送 /cmd 确认 {code}"
    if re.fullmatch(r"审计( \d{1,2})?", text):
        count = min(20, max(1, int(text[3:] or 10)))
        with connection(cfg) as db:
            rows = db.execute("SELECT * FROM master_audit ORDER BY rowid DESC LIMIT ?", (count,))
            return "\n".join(f"{datetime.fromtimestamp(t, BEIJING):%m-%d %H:%M} {a} {r}" for t,a,r in rows) or "暂无记录"
    if text == "提醒 重载":
        fresh = await asyncio.to_thread(chat_alerts.Alerts, cfg["chat_alerts_file"], qq=True)
        current = getattr(bot.chat_alerts, "qq_filter", None)
        if current and not current.files.issubset(fresh.qq_filter.files):
            return "重载失败，保留原词表"
        if not (await bot.call_service("/v1/chat/reload", {})).get("ok"):
            return "重载失败，保留原词表"
        bot.chat_alerts = fresh
        audit(cfg, text, "完成")
        return "已重载群和游戏提醒"
    if text == "提醒 状态":
        rules = bot.chat_alerts
        return (f"词条 {len(rules.words)}，拼音 {len(rules.sounds)}，正则 {len(rules.patterns)}\n"
                f"本次启动群提醒失败 {getattr(bot,'notice_errors',0)} 次") if rules else "未加载"
    if text.startswith("提醒 测试 "):
        return "命中" if await asyncio.to_thread(bot.chat_alerts.matches, text[6:]) else "未命中"
    if text in ("用量", "用量 今天"):
        rate = await status_dependencies.llm_cache_rate(bot.group_ai)
        return f"今日 LLM 输入缓存命中率 {rate}\n{usage_today(cfg)}"
    if text in ("状态","在线") or text.startswith("诊断 "):
        version, players = await status_bot.master_network_status()
        if text == "在线":
            ports = {"大厅":25500, "生存":25501, "起床":25502, "小游戏":25503}
            snapshots = await asyncio.gather(*(server_players(k,v) for k,v in ports.items()))
            return "SMP 在线人数 " + players + "\n" + "\n".join(snapshots)
        args = ["status"]
        if text.startswith("诊断 "):
            target = TARGETS.get(text[3:], text[3:])
            if target not in TARGETS.values():
                return HELP
            args.append(target)
        state = await native(uid, *args)
        left = max(0, int(maintenance(cfg)-time.time()))
        health = await status_dependencies.llm_available(bot.group_ai, cfg.get("llm_status_timeout_ms", 5000))
        if len(args) == 2:
            from . import system_info
            state += "\n" + await asyncio.to_thread(system_info.read_extra_metrics)
            try:
                group = next(g for g in cfg["allowed_groups"] if cfg["chat_bridge"]["group_aliases"].get(g)=="一群")
                payload = dict(schema_version=1, app_id=cfg["app_id"], group_openid=group,
                               member_openid=uid, event_id=secrets.token_hex(12))
                data = await bot.call_service(status_bot.QUERY_PATH, payload)
                state += "\n" + status_bot.format_status(data)
            except Exception:
                state += "\nTPS 快照暂不可用"
        return f"{state}\nSMP 在线人数 {players}\n维护剩余 {left} 秒\nLLM {'可用' if health else '暂不可用'}"
    return HELP
