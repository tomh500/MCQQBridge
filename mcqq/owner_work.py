"""Owner-only actions. The wake target comes from local deployment, never QQ."""
import asyncio
import re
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


async def consult(bot, prompt):
    if not 1 <= len(prompt) <= 4000:
        return "请提供 1 到 4000 字的任务描述。"
    try:
        result = await call(bot.group_ai.config, "/complete", {
            "mode": "chatgpt", "max_tokens": 1200,
            "messages": [{"role": "system", "content": "仅提供工作建议，无远程执行权限。"},
                         {"role": "user", "content": prompt}],
            "context": {"category": "chat", "role": "owner", "task": "owner_codex", "trigger": "private"}})
    except LLMUnavailable as error:
        if error.code == "sign_in_required":
            return "独立 Codex 授权尚未就绪。"
        return error.public_message
    return "Codex（只读）\n" + result["data"]["text"]
