"""One isolated DSH loop per turn. Python owns history, credentials and metering."""
import asyncio
import json
import os
import shutil
from pathlib import Path

from .llm_context import request_scope

ROOT = Path(__file__).resolve().parents[1] / "dsh"
NODE = shutil.which("node")
_slots = asyncio.Semaphore(4)


def enabled():
    return bool(NODE and (ROOT / "node_modules/@deepseek-ai/dsh-agent-loop").is_dir()
                and os.getenv("MCQQ_DSH", "1") != "0")


async def run(messages, complete, mode="plain"):
    async with _slots:
        return await _turn(messages, complete, mode)


async def _turn(messages, complete, mode):
    proc = await asyncio.create_subprocess_exec(
        NODE, "--permission", f"--allow-fs-read={ROOT}", "run.mjs", cwd=ROOT,
        env={k: os.environ[k] for k in ("SystemRoot", "PATH") if k in os.environ},
        stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE,
        stderr=asyncio.subprocess.DEVNULL, limit=1024 * 1024)

    async def send(packet):
        proc.stdin.write(json.dumps(packet, ensure_ascii=False).encode() + b"\n")
        await asyncio.wait_for(proc.stdin.drain(), 10)

    try:
        prompt = messages[-1]["content"]
        await send({"mode": mode, "prompt": prompt if isinstance(prompt, str) else "[media]"})
        for step in range(3):
            line = await asyncio.wait_for(proc.stdout.readline(), 10)
            if not line:
                raise RuntimeError("DSH exited before completing the turn")
            packet = json.loads(line)
            if step and packet.get("type") == "done" and isinstance(packet.get("text"), str):
                return packet["text"]
            if packet.get("type") != "generate" or step > 1:
                raise RuntimeError("Unexpected DSH step")
            if step:
                if mode != "clock" or not packet.get("observed"):
                    raise RuntimeError("Unexpected DSH tool")
                messages = [*messages, {"role": "assistant", "content": '{"tool":"clock"}'},
                            {"role": "user", "content": "北京时间 " + packet["observed"] + "，请直接回答。"}]
            with request_scope(**({"task": "tool_result"} if step else {})):
                text = await complete(messages)
            await send({"text": text})
    finally:
        proc.stdin.close()
        if proc.returncode is None:
            try:
                proc.kill()
            except ProcessLookupError:
                pass
        await proc.wait()


async def run_turn(ai, messages, limit, visual, allow_clock):
    async def complete(context):
        return await ai.complete(context, max_tokens=limit)

    return await run(messages, complete, "plain" if visual else "clock" if allow_clock else "chat")
