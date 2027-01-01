"""Owner-side commands; never send these results through QQ."""
import argparse
import asyncio
import json
import os
from pathlib import Path
import subprocess
from urllib.parse import urlsplit, quote

import aiohttp
import yaml

from .config import read_mapping
from . import llm_worker_client


async def browser_login(cfg):
    data = await llm_worker_client.call(cfg, "/chatgpt/login", {}, timeout=70)
    if data.get("connected"):
        print("ChatGPT authorization is already complete")
        return
    url = data.get("authorization_url", "")
    target = urlsplit(url)
    if target.scheme != "https" or target.netloc != "auth.openai.com":
        raise ValueError("The worker did not return an official authorization URL")
    display = os.environ.get("DISPLAY")
    if display and display not in (":91", ":91.0"):
        chrome = Path.home() / ".local/bin/chrome-via-subscription"
        subprocess.Popen([str(chrome), "--new-tab", url], stdin=subprocess.DEVNULL,
                         stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)
    else:
        # Reuse the existing server Chrome when launched from SSH or its virtual desktop.
        async with aiohttp.ClientSession(trust_env=False, timeout=aiohttp.ClientTimeout(total=10)) as session:
            async with session.put("http://127.0.0.1:9222/json/new?" + quote(url, safe=""), allow_redirects=False) as response:
                response.raise_for_status()
    print("Opened the official authorization page in server Chrome")


async def run(args):
    path = Path(args.config).resolve()
    cfg = read_mapping(path)
    if args.action == "browser-login":
        await browser_login(cfg)
        return
    if args.action == "quota":
        print(json.dumps(await llm_worker_client.call(cfg, "/usage", timeout=90), ensure_ascii=False))
        return
    if args.action == "mode":
        cfg["mode"] = args.value
    elif args.action == "model":
        models = await llm_worker_client.call(cfg, "/chatgpt/models", {}, timeout=60)
        if args.value != "auto-chat" and args.value not in {model["slug"] for model in models}:
            raise SystemExit("Model not present in this account's catalog; configuration kept unchanged")
        cfg.setdefault("chatgpt", {})["chat_model"] = args.value
    else:
        data = await llm_worker_client.call(cfg, "/chatgpt/" + args.action, {}, timeout=70)
        print(json.dumps(data, ensure_ascii=False))
        return
    temporary = path.with_name(path.name + ".mode-tmp")
    with temporary.open("w", encoding="utf-8") as stream:
        temporary.chmod(0o600)
        yaml.safe_dump(cfg, stream, allow_unicode=True, sort_keys=False)
    temporary.replace(path)
    print("Configuration saved; restart mcqq-bot.service to apply it to the BOT")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--config", required=True)
    parser.add_argument("action", choices=("login", "browser-login", "status", "models", "cancel-login", "logout", "mode", "model", "quota"))
    parser.add_argument("value", nargs="?")
    args = parser.parse_args()
    if args.action == "mode" and args.value not in ("api", "chatgpt"):
        parser.error("mode requires api or chatgpt")
    if args.action == "model" and not args.value:
        parser.error("model requires an account model slug or auto-chat")
    try:
        asyncio.run(run(args))
    except llm_worker_client.LLMUnavailable as error:
        raise SystemExit(error.public_message + " (" + error.code + ")") from None


if __name__ == "__main__":
    main()
