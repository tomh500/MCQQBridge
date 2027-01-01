"""Owner-only actions. The wake target comes from local deployment, never QQ."""
import asyncio
import re
import time
from pathlib import Path

from .llm_worker_client import LLMUnavailable, call


async def wake():
    matches = re.findall(r"^alias wake-pc='wakeonlan ((?:[0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2})'$",
                         (Path.home()/".bashrc").read_text(), re.M)
    if len(matches) != 1:
        raise ValueError("wake target not configured")
    proc = await asyncio.create_subprocess_exec("/usr/bin/wakeonlan", matches[0],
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
