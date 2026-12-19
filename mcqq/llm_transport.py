"""Non-streaming text adapters for group chat, analysis and status probes."""
import logging

log = logging.getLogger(__name__)
log.setLevel(logging.INFO)


def request(cfg, messages, limit):
    protocol = cfg.get("protocol") or cfg.get("provider", "chat")
    protocol = {"openai-compatible": "chat", "responses": "openai", "openai-responses": "openai",
                "openai-chat": "chat", "anthropic-messages": "anthropic"}.get(protocol, protocol)
    paths = {"chat": "chat/completions", "openai": "responses", "anthropic": "messages"}
    if protocol not in paths:
        raise ValueError("Unknown LLM protocol")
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


def parse(protocol, data):
    usage = data.get("usage") or {}
    details = usage.get("prompt_tokens_details") or usage.get("input_tokens_details") or {}
    read = usage.get("cache_read_input_tokens", details.get("cached_tokens", usage.get("prompt_cache_hit_tokens")))
    write = usage.get("cache_creation_input_tokens")
    total = usage.get("prompt_tokens", usage.get("input_tokens"))
    if protocol == "anthropic" and isinstance(total, int):
        total += (read or 0) + (write or 0)
    log.info("LLM usage protocol=%s input=%s cached=%s write=%s output=%s",
             protocol, total, read, write, usage.get("completion_tokens", usage.get("output_tokens")))
    if protocol == "chat":
        text = data["choices"][0]["message"]["content"]
    elif protocol == "openai":
        text = "".join(part["text"] for item in data["output"] if item.get("type") == "message"
                       for part in item["content"] if part.get("type") == "output_text")
    else:
        text = "".join(part["text"] for part in data["content"] if part.get("type") == "text")
    if not isinstance(text, str) or not text.strip():
        raise ValueError("LLM returned no text")
    return text.strip()
