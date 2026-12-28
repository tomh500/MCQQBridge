"""Non-streaming text adapters for group chat, analysis and status probes."""
import logging
from datetime import datetime, timedelta, timezone

log = logging.getLogger(__name__)
log.setLevel(logging.INFO)


def request(cfg, messages, limit):
    protocol = cfg.get("protocol") or cfg.get("provider", "chat")
    protocol = {"openai-compatible": "chat", "responses": "openai", "openai-responses": "openai",
                "openai-chat": "chat", "anthropic-messages": "anthropic"}.get(protocol, protocol)
    paths = {"chat": "chat/completions", "openai": "responses", "anthropic": "messages"}
    if protocol not in paths:
        raise ValueError("Unknown LLM protocol")
    if protocol in ("chat", "anthropic"):
        converted = []
        for message in messages:
            content = message.get("content")
            if isinstance(content, list):
                parts = []
                for part in content:
                    if part["type"] == "input_text":
                        parts.append({"type": "text", "text": part["text"]})
                    elif protocol == "chat":
                        parts.append({"type": "image_url", "image_url": {"url": part["image_url"], "detail": "low"}})
                    else:
                        prefix, data = part["image_url"].split(",", 1)
                        parts.append({"type": "image", "source": {"type": "base64",
                                      "media_type": prefix[5:].split(";")[0], "data": data}})
                message = {**message, "content": parts}
            converted.append(message)
        messages = converted
    root = cfg["base_url"].rstrip("/")
    if not root.endswith("/v1"):
        root += "/v1"
    body = {"model": cfg["model"], "stream": False}
    if cfg.get("temperature") is not None:
        body["temperature"] = cfg["temperature"]
    if protocol == "anthropic":
        headers = {"x-api-key": cfg["api_key"], "anthropic-version": "2023-06-01"}
        system = [{"type": "text", "text": m["content"]} for m in messages if m["role"] == "system"]
        if system:
            if cfg.get("cache_control"):
                system[0]["cache_control"] = {"type": "ephemeral"}
            body["system"] = system
        body.update(messages=[m for m in messages if m["role"] != "system"], max_tokens=limit)
    else:
        headers = {"Authorization": "Bearer " + cfg["api_key"]}
        if cfg.get("prompt_cache_key"):
            body["prompt_cache_key"] = cfg["prompt_cache_key"]
        if protocol == "openai":
            body.update(input=messages, max_output_tokens=limit, store=False)
        else:
            body.update(messages=messages, max_tokens=limit)
    return protocol, root + "/" + paths[protocol], headers, body


def usage_counts(protocol, data):
    usage = data.get("usage") or {}
    details = usage.get("prompt_tokens_details") or usage.get("input_tokens_details") or {}
    read = usage.get("cache_read_input_tokens", details.get("cached_tokens", usage.get("prompt_cache_hit_tokens")))
    write = usage.get("cache_creation_input_tokens")
    total = usage.get("prompt_tokens", usage.get("input_tokens"))
    if protocol == "anthropic" and isinstance(total, int):
        total += sum(x for x in (read, write) if type(x) is int)
    return total, read, write


def daily_cache(local, counts=None, output=None):
    day = datetime.now(timezone(timedelta(hours=8))).date().isoformat()
    with local.connect() as db:
        db.execute("""CREATE TABLE IF NOT EXISTS mcqq_llm_daily(
            day TEXT PRIMARY KEY, input_tokens INTEGER, cached INTEGER, requests INTEGER)""")
        if counts:
            total, read, _ = counts
            if type(output) is int and output >= 0 and type(total) is int and total >= 0:
                hit = read if type(read) is int and 0 <= read <= total else 0
                db.execute("""CREATE TABLE IF NOT EXISTS master_usage(
                    day TEXT PRIMARY KEY, inputs INTEGER, hits INTEGER, outputs INTEGER, calls INTEGER)""")
                db.execute("""INSERT INTO master_usage VALUES(?,?,?,?,1) ON CONFLICT(day) DO UPDATE SET
                    inputs=inputs+excluded.inputs,hits=hits+excluded.hits,
                    outputs=outputs+excluded.outputs,calls=calls+1""", (day, total, hit, output))
            if type(total) is int and type(read) is int and total > 0 and 0 <= read <= total:
                db.execute("""INSERT INTO mcqq_llm_daily VALUES(?,?,?,1)
                    ON CONFLICT(day) DO UPDATE SET input_tokens=input_tokens+excluded.input_tokens,
                    cached=cached+excluded.cached, requests=requests+1""", (day, total, read))
        row = db.execute("SELECT input_tokens,cached,requests FROM mcqq_llm_daily WHERE day=?", (day,)).fetchone()
    if not row:
        return "暂无用量数据"
    total, read, requests = row
    return f"{read / total:.2%}（{read:,}/{total:,} tokens，{requests} 次）"


def parse(protocol, data):
    usage = data.get("usage") or {}
    total, read, write = usage_counts(protocol, data)
    log.info("LLM usage protocol=%s input=%s cached=%s write=%s output=%s",
             protocol, total, read, write, usage.get("completion_tokens", usage.get("output_tokens")))
    if protocol == "chatgpt":
        text = data["text"]
    elif protocol == "chat":
        text = data["choices"][0]["message"]["content"]
    elif protocol == "openai":
        text = "".join(part["text"] for item in data["output"] if item.get("type") == "message"
                       for part in item["content"] if part.get("type") == "output_text")
    else:
        text = "".join(part["text"] for part in data["content"] if part.get("type") == "text")
    if not isinstance(text, str) or not text.strip():
        raise ValueError("LLM returned no text")
    return text.strip()
