"""Owner-only actions. The wake target comes from local deployment, never QQ."""
import asyncio
import ipaddress
import re
import time
from pathlib import Path

from .llm_worker_client import LLMUnavailable, call


class PlayerReport(str):
    """Only the summary may be sent to a model."""
    def __new__(cls, summary, details=""):
        value = super().__new__(cls, summary)
        value.details = details
        return value


def player_query(text):
    roster = re.search(r"白名单|绑定的?[ ]*QQ|QQ绑定", text, re.I)
    history = re.search(r"进过|进入过|来过|玩过|登录过|历史玩家|累计玩家|进服人数|进过服", text)
    if roster and history:
        return "玩家概况"
    if roster:
        return "白名单"
    if history and re.search(r"SMP|玩家|服务器|生存服|进服|进过服", text, re.I):
        return "历史玩家"


def player_report(settings, query):
    import sqlite3
    import uuid
    from contextlib import closing
    summary, details = [], []
    if query in ("历史玩家", "玩家概况"):
        world = Path(settings.get("survival_world", Path.home()/"mcserver/server/survival/world"))
        folder = world/"players/data"
        if not folder.is_dir():
            folder = world/"playerdata"
        try:
            saves = set()
            for p in folder.iterdir():
                if p.suffix == ".dat" and p.is_file():
                    try:
                        saves.add(uuid.UUID(p.stem))
                    except ValueError:
                        continue
            summary.append(f"生存服当前存档有 {len(saves)} 个不同玩家 UUID，已删除的存档不计。")
        except OSError:
            summary.append("无法读取生存服玩家存档。")
    if query in ("白名单", "玩家概况"):
        uri = Path(settings["database"]).resolve().as_uri() + "?mode=ro"
        with closing(sqlite3.connect(uri, uri=True)) as db:
            rows = db.execute("""SELECT game_name,platform,member_openid,bedrock_name
                FROM bindings LEFT JOIN links USING(subject) ORDER BY game_name COLLATE NOCASE""").fetchall()
        summary.append(f"白名单有 {len(rows)} 个主账号，另有 {sum(bool(r[3]) for r in rows)} 个关联基岩账号。"
                       "绑定表只记录 QQ OpenID，没有数字 QQ 号。明细由系统单独附上。")
        for name, platform, member, linked in rows:
            suffix = "，关联基岩 " + linked if linked else ""
            details.append(f"{name}（{platform}{suffix}） · QQ OpenID 尾号 {member[-6:]}")
    return PlayerReport("\n".join(summary), "\n".join(details))


def wake_target():
    matches = re.findall(r"^alias wake-pc='wakeonlan ((?:[0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2})'$",
                         (Path.home()/".bashrc").read_text(), re.M)
    if len(matches) != 1:
        raise ValueError("wake target not configured")
    return matches[0].lower()


async def probe(*argv):
    proc = await asyncio.create_subprocess_exec(*argv, stdout=asyncio.subprocess.PIPE,
                                                stderr=asyncio.subprocess.DEVNULL)
    try:
        output, _ = await asyncio.wait_for(proc.communicate(), 3)
        return proc.returncode, output.decode("ascii", "replace")
    finally:
        if proc.returncode is None:
            proc.kill()
            await proc.wait()


async def pc_status():
    try:
        target = wake_target()
        ip = ipaddress.IPv4Address(Path("data/owner-pc.ip").read_text().strip())
        if not any(ip in ipaddress.ip_network(net) for net in ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")):
            raise ValueError()
        code, _ = await probe("/usr/bin/ping", "-n", "-c", "1", "-W", "1", str(ip))
        if code != 0:
            return "电脑没有回应，可能已关机、休眠或网络不通。可以发 /cmd wake-up。"
        status, neighbors = await probe("/usr/sbin/ip", "neigh", "show", str(ip))
        rows = [line.lower().split() for line in neighbors.splitlines() if line.strip()]
        if status or len(rows) != 1 or rows[0][0] != str(ip) or "lladdr " + target not in " ".join(rows[0]):
            return "内网地址有回应，但无法确认是你的电脑。请检查地址绑定。"
        return "你的电脑现在在线，内网有回应，设备地址与唤醒目标一致。"
    except (OSError, ValueError, TimeoutError):
        return "暂时无法核实电脑状态，请检查服务器的电脑地址配置和网络。"


async def wake():
    proc = await asyncio.create_subprocess_exec("/usr/bin/wakeonlan", wake_target(),
        stdout=asyncio.subprocess.DEVNULL, stderr=asyncio.subprocess.DEVNULL)
    try:
        if await asyncio.wait_for(proc.wait(), 5):
            raise RuntimeError("wake failed")
    finally:
        if proc.returncode is None:
            proc.kill()
            await proc.wait()


async def menu(bot, uid, text, selection, connection, help_text):
    prefix = help_text + "\n" if not text else ""
    if text in ("", "模型", "Codex", "codex"):
        try:
            models = await call(bot.group_ai.config, "/work-models", timeout=45)
        except LLMUnavailable as error:
            return prefix + error.public_message
        rows = list(models.items())
        bot.work_menu = (uid, time.monotonic()+300, rows)
        current = " ".join(selection) if selection else "跟随默认配置"
        lines = [prefix + "私信 Codex · " + current]
        for i, (model, levels) in enumerate(rows, 1):
            lines.append(f"{i}. {model} " + " ".join(f"{j}={v}" for j,v in enumerate(levels, 1)))
        return "\n".join(lines + ["5 分钟内发送 /cmd 模型 1 2 选择第 1 个模型第 2 档。"])
    owner, expires, rows = getattr(bot, "work_menu", (None, 0, []))
    if uid != owner or expires <= time.monotonic():
        return "请先发送 /cmd 模型 刷新列表。"
    match = re.fullmatch(r"(?:模型 )?([1-9][0-9]?) +([1-9])", text)
    if not match:
        return "请使用 /cmd 模型 模型号 档位号"
    try:
        model, levels = rows[int(match[1])-1]
        effort = levels[int(match[2])-1]
    except IndexError:
        return "序号超出范围。"
    with connection(bot.settings) as db:
        db.execute("INSERT OR REPLACE INTO owner_work_model VALUES(?,?,?)", (uid,model,effort))
    return f"私信 Codex 已选择 {model} {effort}"


async def consult(bot, prompt, selection=None):
    if not 1 <= len(prompt) <= 4000:
        return "请提供 1 到 4000 字的任务描述。"
    try:
        result = await call(bot.group_ai.config, "/complete", {
            "mode": "chatgpt", "max_tokens": 1200,
            "messages": [{"role": "system", "content": "仅提供工作建议，无远程执行权限。"},
                         {"role": "user", "content": prompt}],
            "context": {"category": "chat", "role": "owner", "task": "owner_codex", "trigger": "private",
                        **(dict(zip(("work_model", "work_effort"), selection)) if selection else {})}})
    except LLMUnavailable as error:
        if error.code == "sign_in_required":
            return "独立 Codex 授权尚未就绪。"
        return error.public_message
    return "Codex（只读）\n" + result["data"]["text"]


class Artifact(str):
    def __new__(cls, filename, body):
        value = super().__new__(cls, "工作已完成，文件正文将由系统附上。")
        value.body = filename + "\n" + body
        return value


class Investigation(str):
    def reconcile(self, reply):
        body = reply[0] if isinstance(reply, tuple) else reply
        if not body or body.startswith("Afterglow "):
            return str(self)
        numbers = r"\d+(?:\.\d+)?%?"
        if set(re.findall(numbers, self)) - set(re.findall(numbers, body)):
            return body + "\n\n" + str(self)
        return reply


async def run_task(bot, uid, text):
    """Codex selects bounded observations. Only Luo handles operations."""

    from . import owner_console as console
    if not console.owner(bot.settings, uid) or not 1 <= len(text) <= 4000:
        return "请求未授权或超长。"
    with console.connection(bot.settings) as db:
        console.init(db)
        selection = db.execute("SELECT model,effort FROM owner_work_model WHERE owner=?", (uid,)).fetchone()
    payload = {"mode":"chatgpt","max_tokens":1800,
               "messages":[{"role":"user","content":text}],
               "context":{"category":"chat","role":"owner","task":"owner_codex",
                          "trigger":"private","investigate":True,
                          **(dict(zip(("work_model","work_effort"),selection)) if selection else {})}}
    try:
        result = (await call(bot.group_ai.config, "/complete", payload))["data"]
        count = result.get("queries", 0)
        if result.get("artifact"):
            console.audit(bot.settings, "Codex 工作", f"查询 {count} 次，生成 {result['filename']}")
            return Artifact(result["filename"],result["artifact"])
        console.audit(bot.settings, "Codex 调查", f"查询 {count} 次")
        if count and result.get("text"):
            return Investigation(result["text"])
    except LLMUnavailable as exc:
        console.audit(bot.settings, "Codex 调查", exc.code)
        return Investigation("调查未完成。" + exc.public_message)
    return Investigation("本次任务未获得可验证的工具结果。")
