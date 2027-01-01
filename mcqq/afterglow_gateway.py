"""Private Afterglow backend. Only chat turns can cross into the metered Worker."""
import hmac
import ipaddress
import json
import os
import time
import uuid

from aiohttp import web

from . import dsh
from .config import read_mapping
from .llm_worker_client import LLMUnavailable, call


def application(config, peer, key):
    if len(key) < 32 or not ipaddress.ip_address(peer).is_private:
        raise ValueError("Invalid private endpoint")
    app = web.Application(client_max_size=512 * 1024)

    async def chat(request):
        if request.remote != peer or not hmac.compare_digest(
                request.headers.get("Authorization", "").encode(), ("Bearer " + key).encode()):
            raise web.HTTPForbidden()
        try:
            body = await request.json()
        except ValueError:
            raise web.HTTPBadRequest() from None
        if not isinstance(body, dict) or body.get("model") not in ("mcqq-afterglow", "mcqq-deputy") or body.get("tools"):
            raise web.HTTPBadRequest()
        messages = body.get("messages")
        limit = body.get("max_completion_tokens") or body.get("max_tokens") or 2048
        if (type(limit) is not int or limit < 1 or not isinstance(messages, list) or not messages
                or any(not isinstance(m, dict) or m.get("role") not in ("system", "user", "assistant")
                       or not isinstance(m.get("content"), str) for m in messages)):
            raise web.HTTPBadRequest()
        payload = {"mode": "chatgpt", "messages": [{"role": m["role"], "content": m["content"]} for m in messages],
                   "max_tokens": min(limit, 4096), "context": {"category": "chat", "role": "member",
                   "group": "__afterglow__", "task": "afterglow", "trigger": "private"}}
        if body["model"] == "mcqq-deputy":
            payload["context"].update(group="__deputy__", task="deputy_chat")
        async def complete(context):
            return (await call(config, "/complete", {**payload, "messages": context}))["data"]["text"]

        try:
            if dsh.enabled():
                text = await dsh.run(payload["messages"], complete)
            else:
                text = await complete(payload["messages"])
        except LLMUnavailable as exc:
            return web.json_response({"error": {"code": exc.code}}, status=403)
        base = {"id": "chatcmpl-" + uuid.uuid4().hex, "created": int(time.time()), "model": body["model"]}
        answer = {"role": "assistant", "content": text}
        if body.get("stream"):
            chunks = [{**base, "object": "chat.completion.chunk",
                       "choices": [{"index": 0, "delta": delta, "finish_reason": reason}]}
                      for delta, reason in ((answer, None), ({}, "stop"))]
            return web.Response(content_type="text/event-stream",
                                text="".join("data: " + json.dumps(c) + "\n\n" for c in chunks) + "data: [DONE]\n\n")
        return web.json_response({**base, "object": "chat.completion",
                                  "choices": [{"index": 0, "message": answer, "finish_reason": "stop"}]})

    app.router.add_post("/v1/chat/completions", chat)
    return app


if __name__ == "__main__":
    host = ipaddress.ip_address(os.environ["MCQQ_BIND"])
    if not host.is_private or host.is_unspecified:
        raise SystemExit("Private bind address required")
    app = application(read_mapping("group-ai.yml"), os.environ["MCQQ_PEER"], os.environ["MCQQ_LOCAL_KEY"])
    web.run_app(app, host=str(host), port=18788, access_log=None, print=None)
