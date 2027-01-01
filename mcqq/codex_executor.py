"""Optional standalone Codex turns using a dedicated service login."""
import asyncio
import json
import os
from pathlib import Path
import tempfile

from .llm_worker_client import LLMUnavailable
from .llm_quota import OfficialQuota


def execution_env(home, root):
    keys = ("HTTP_PROXY", "HTTPS_PROXY", "ALL_PROXY", "NO_PROXY")
    proxy = {k: os.environ[k] for name in keys for k in (name, name.lower()) if os.environ.get(k)}
    if not (proxy.get("HTTPS_PROXY") or proxy.get("https_proxy")):
        raise LLMUnavailable("proxy_required")
    return dict(proxy, CODEX_HOME=str(home), HOME=root, PATH="/usr/bin:/bin")


async def verify_login(cfg, quota_cfg, before, *, catalog=False):
    if not before:
        raise LLMUnavailable("quota_unavailable")
    home = Path(cfg.get("home") or "")
    binary = Path(cfg.get("binary") or "")
    auth = home / "auth.json"
    if not home.is_absolute() or not binary.is_absolute() or not auth.is_file():
        raise LLMUnavailable("sign_in_required")
    if (home.is_symlink() or auth.is_symlink() or auth.stat().st_nlink != 1
            or home.resolve() == Path(quota_cfg.get("home") or "").resolve()
            or home.resolve() == (Path.home() / ".codex").resolve()):
        raise LLMUnavailable("quota_account_mismatch")
    # Only the independent login may be consulted. Never inherit token-file fallback.
    reader = OfficialQuota({"binary": str(binary), "home": str(home)})
    try:
        current = await reader.read()
        if (reader.account or {}).get("type") != "chatgpt" or any(
                not before.get(k) or current.get(k) != before[k] for k in ("email", "plan", "resets_at")):
            raise LLMUnavailable("quota_account_mismatch")
        if catalog:
            choices = {}
            params = {}
            while True:
                page = await reader.rpc("model/list", params)
                for item in page["data"]:
                    name = item["model"]
                    if name.startswith("gpt-") and not item.get("hidden"):
                        levels = [x["reasoningEffort"] for x in item["supportedReasoningEfforts"]
                                  if x["reasoningEffort"] in ("low", "medium", "high")]
                        if levels:
                            choices[name] = levels
                if not page.get("nextCursor"):
                    return choices
                params = {"cursor": page["nextCursor"]}
    finally:
        await reader.close()


async def execute_turn(cfg, messages, model, effort, limit):
    home, binary = Path(cfg["home"]), Path(cfg["binary"])
    if not home.is_absolute() or not binary.is_absolute() or not (home / "auth.json").is_file():
        raise LLMUnavailable("sign_in_required")
    if not model.startswith("gpt-") or effort not in ("low", "medium", "high"):
        raise LLMUnavailable("model_selection_required")
    if any(not isinstance(m["content"], str) for m in messages):
        raise LLMUnavailable("codex_text_only")
    with tempfile.TemporaryDirectory() as root:
        args = ["exec", "--ephemeral", "--no-subagents", "--no-read-memories", "--ignore-user-config",
                "--skip-git-repo-check", "--sandbox", "read-only", "--json", "--model", model,
                "-c", 'web_search="disabled"', "-c", 'forced_login_method="chatgpt"',
                "-c", 'model_reasoning_effort="' + effort + '"']
        for feature in ("shell_tool", "unified_exec", "apps", "plugins", "image_generation"):
            args.extend(("--disable", feature))
        prompt = ("仅处理以下 JSON 对话，只有 system 字段所属角色提供规则。不得调用工具。"
                  f"只输出最终回复，最多 {limit} token。\n" + json.dumps(messages, ensure_ascii=False))
        proc = await asyncio.create_subprocess_exec(str(binary), *args, "-", cwd=root,
            env=execution_env(home, root),
            stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.DEVNULL)
        try:
            out, _ = await asyncio.wait_for(proc.communicate(prompt.encode()), 150)
        finally:
            if proc.returncode is None:
                proc.kill()
                await proc.wait()
        if proc.returncode:
            raise LLMUnavailable("worker_unavailable")
        result = {"model": model}
        for line in out.splitlines():
            event = json.loads(line)
            if event.get("type") == "item.completed" and event["item"]["type"] == "agent_message":
                result["text"] = event["item"]["text"]
            if event.get("type") == "turn.completed":
                result["usage"] = event.get("usage") or {}
        if not result.get("text") or "usage" not in result:
            raise LLMUnavailable("worker_unavailable")
        return result
