"""Shared transport and metering for Direct LLM and GroupAgent."""
import asyncio
import logging
import sqlite3

import aiohttp

from . import llm_transport, llm_worker_client

log = logging.getLogger(__name__)


class LLMGateway:
    def __init__(self, ai):
        self.ai = ai

    def configured(self):
        mode = self.ai.config.get("mode", "api")
        if self.ai.config.get("worker_socket") and mode in ("api", "chatgpt"):
            return bool(self.ai.config.get("enabled"))
        return bool(mode == "api" and self.ai.config.get("enabled") and self.ai.config.get("api_key")
                    and self.ai.config.get("base_url") and self.ai.config.get("model"))

    async def complete(self, messages, *, max_tokens=500, meter=True):
        cfg = self.ai.config
        if not self.configured():
            raise ValueError("Group LLM disabled or incomplete")
        if language := cfg.get("output_language"):
            guidance = "输出用语：" + language
            if messages and messages[0]["role"] == "system":
                messages = [{**messages[0], "content": messages[0]["content"] + "\n" + guidance}, *messages[1:]]
            else:
                messages = [{"role": "system", "content": guidance}, *messages]
        if cfg.get("worker_socket"):
            reply = await llm_worker_client.complete(cfg, messages, max_tokens)
            protocol, result = reply["protocol"], reply["data"]
        else:
            protocol, url, headers, body = llm_transport.request(cfg, messages, max_tokens)
            async with aiohttp.ClientSession(timeout=aiohttp.ClientTimeout(total=60)) as client:
                async with client.post(url, headers=headers, json=body, allow_redirects=False) as response:
                    response.raise_for_status()
                    result = await response.json()
        if meter and protocol != "chatgpt":
            local = getattr(self.ai.history, "local", self.ai.history)
            try:
                usage = result.get("usage") or {}
                await asyncio.to_thread(llm_transport.daily_cache, local, llm_transport.usage_counts(protocol, result),
                                        usage.get("completion_tokens", usage.get("output_tokens")))
            except sqlite3.Error:
                log.warning("LLM cache usage could not be saved")
        return llm_transport.parse(protocol, result)
