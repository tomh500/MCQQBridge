"""Owner-only LLM worker. Main QQ processes communicate over a Unix socket."""
import asyncio
import json
import os
from pathlib import Path
import re
import socket
import time
from urllib.parse import urlsplit

import aiohttp
from aiohttp import web

from .config import read_mapping
from . import llm_transport
from .llm_worker_client import LLMUnavailable, socket_path
from .cycle_budget import CycleBudget
from .llm_budget import Budget
from .llm_quota import OfficialQuota
from .llm_astrbot_gateway import AstrBotGateway

ASTRBOT_GATEWAY = web.AppKey("astrbot_gateway", AstrBotGateway)


class ChatGPTBridge:
    def __init__(self, config, *, process_factory=asyncio.create_subprocess_exec):
        self.config = config
        self.process_factory = process_factory
        self.process = None
        self.pending = {}
        self.reader = None
        self.sequence = 0
        self.start_lock = asyncio.Lock()

    async def start(self):
        async with self.start_lock:
            if self.process and self.process.returncode is None:
                return
            if self.reader:
                await self.reader
            command = self.config.get("command")
            if not isinstance(command, list) or not command or not all(isinstance(part, str) for part in command):
                raise LLMUnavailable("worker_unavailable")
            self.process = await self.process_factory(*command, stdin=asyncio.subprocess.PIPE,
                stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.DEVNULL, limit=8 * 1024 * 1024)
            self.reader = asyncio.create_task(self.read(), name="chatgpt-worker-ipc")

    async def read(self):
        try:
            while line := await self.process.stdout.readline():
                message = json.loads(line)
                future = self.pending.pop(message.get("id"), None)
                if future is None or future.done():
                    continue
                if "error" in message:
                    future.set_exception(LLMUnavailable(message["error"].get("code")))
                else:
                    future.set_result(message.get("result"))
        except (ValueError, OSError, asyncio.LimitOverrunError):
            pass
        finally:
            for future in self.pending.values():
                if not future.done():
                    future.set_exception(LLMUnavailable("worker_unavailable"))
            self.pending.clear()

    async def call(self, operation, **payload):
        await self.start()
        self.sequence += 1
        request_id = self.sequence
        future = asyncio.get_running_loop().create_future()
        self.pending[request_id] = future
        try:
            self.process.stdin.write((json.dumps({"id": request_id, "operation": operation, **payload}) + "\n").encode())
            await self.process.stdin.drain()
            return await asyncio.wait_for(future, 195)
        except (OSError, TimeoutError):
            raise LLMUnavailable("worker_unavailable") from None
        finally:
            self.pending.pop(request_id, None)

    async def close(self):
        if self.process and self.process.returncode is None:
            self.process.terminate()
            try:
                await asyncio.wait_for(self.process.wait(), 5)
            except TimeoutError:
                self.process.kill()
                await self.process.wait()
        if self.reader:
            await self.reader


def validate_payload(payload):
    if not isinstance(payload, dict):
        raise ValueError("invalid_request")
    messages = payload.get("messages")
    limit = payload.get("max_tokens")
    if not isinstance(messages, list) or not messages or len(messages) > 2000:
        raise ValueError("invalid_request")
    if any(not isinstance(message, dict) or message.get("role") not in ("user", "assistant", "system", "developer")
           or not valid_content(message.get("content")) for message in messages):
        raise ValueError("invalid_request")
    if type(limit) is not int or not 1 <= limit <= 1000000:
        raise ValueError("invalid_request")
    return messages, limit


def valid_content(content):
    if isinstance(content, str):
        return True
    if not isinstance(content, list) or not 1 <= len(content) <= 10:
        return False
    for part in content:
        if not isinstance(part, dict):
            return False
        if part.get("type") == "input_text" and isinstance(part.get("text"), str):
            continue
        if part.get("type") == "input_image" and isinstance(part.get("image_url"), str) and re.fullmatch(
                r"data:" r"image/(?:png|jpeg|webp|gif);base64,[A-Za-z0-9+/=]+", part["image_url"]):
            continue
        return False
    return True


def route(cfg, context):
    if context.get("task") == "private_intent":
        return "gpt-6-luna", "low"
    category = context.get("category", "batch")
    if category == "moderation":
        return "auto-sol", "low"
    if category != "chat":
        return cfg.get("summary_model", "auto-luna"), "medium"
    if context.get("task") == "tool_result" and cfg.get("tool_model"):
        return cfg["tool_model"], cfg.get("tool_effort", "medium")
    if context.get("trigger") == "proactive" and context.get("night"):
        return cfg.get("night_model", "gpt-6-luna"), cfg.get("night_effort", "low")
    if not context.get("trigger"):
        return cfg.get("chat_model", cfg.get("model", "auto-chat")), cfg.get("chat_effort", "low")
    return cfg.get("chat_model", "gpt-6-luna"), cfg.get("chat_effort", "medium")


def create_app(config_path, *, bridge=None, api_complete=None, quota=None):
    config_path = Path(config_path)
    initial = read_mapping(config_path)
    bridge = bridge or ChatGPTBridge(initial.get("chatgpt") or {})
    # A single request at a time makes before/after weekly readings attributable
    # within this worker. Other account sessions can still be counted conservatively.
    slots = asyncio.Semaphore(1)
    limits = initial.get("limits") or {}
    database = limits.get("database") or str(config_path.with_name("llm-usage.db"))
    budget = Budget(database, limits)
    cycle = CycleBudget(database, limits, budget.clock)
    quota = quota or OfficialQuota(initial.get("quota") or {})

    @web.middleware
    async def errors(request, handler):
        try:
            return await handler(request)
        except LLMUnavailable as error:
            return web.json_response({"error": {"code": error.code}}, status=503)
        except (ValueError, KeyError, TypeError):
            return web.json_response({"error": {"code": "invalid_request"}}, status=400)
        except (aiohttp.ClientError, OSError, TimeoutError):
            return web.json_response({"error": {"code": "upstream_unavailable"}}, status=502)

    async def execute(payload):
        messages, limit = validate_payload(payload)
        cfg = read_mapping(config_path)
        if not cfg.get("enabled"):
            raise LLMUnavailable("worker_unavailable")
        mode = cfg.get("mode", "api")
        if payload.get("mode") != mode:
            raise LLMUnavailable("configuration_mismatch")
        context = payload.get("context") or {"category": "batch", "role": "member"}
        if not isinstance(context, dict) or context.get("role", "member") not in ("owner", "admin", "member"):
            raise ValueError("invalid_context")
        private_codex = context.get("task") == "owner_codex"
        if private_codex:
            if mode != "chatgpt" or context.get("category") != "chat" or context.get("role") != "owner":
                raise ValueError("invalid_context")
            if not (cfg.get("chatgpt") or {}).get("codex"):
                raise LLMUnavailable("sign_in_required")
        if context.get("task") == "afterglow":
            from .private_route import selected, profile
            root = config_path.parent / "data"
            choice = selected(root)
            if choice and (context.get("group") != "__afterglow__" or context.get("trigger") != "private"):
                raise ValueError("invalid_context")
            if "api" in choice:
                cfg = profile(root, choice["api"])
                if cfg["model"] != choice["model"]:
                    raise ValueError("changed private profile")
                async with slots:
                    from .private_route import reserve
                    reserve(root, choice["api"], cfg["daily_calls"])
                    protocol, url, headers, body = llm_transport.request(cfg, messages, limit)
                    if api_complete:
                        result = await api_complete(url, headers, body)
                    else:
                        async with aiohttp.ClientSession(trust_env=True, timeout=aiohttp.ClientTimeout(total=180)) as client:
                            async with client.post(url, headers=headers, json=body, allow_redirects=False) as response:
                                if response.status != 200:
                                    raise LLMUnavailable("upstream_unavailable")
                                result = await response.json()
                    return {"protocol":"chatgpt","data":{"text":llm_transport.parse(protocol,result)}}
            if choice:
                private_codex = True
                context = dict(context, work_model=choice["model"], work_effort=choice["effort"])
        moderation = context.get("category") == "moderation"
        if moderation:
            if mode != "chatgpt":
                raise LLMUnavailable("api_quota_unavailable")
            if context.get("task") != "chat_alert_review" or limit > 128:
                raise ValueError("invalid_context")
            expires = payload.get("expires_at")
            if not isinstance(expires, (int, float)) or not time.time() < expires <= time.time()+20:
                raise LLMUnavailable("moderation_expired")
            if slots.locked():
                raise LLMUnavailable("moderation_busy")
        async with slots:
            state = None
            if mode == "chatgpt":
                state = await bridge.call("status")
                if state.get("status") != "connected":
                    raise LLMUnavailable("sign_in_required")
                if not state.get("sharing"):
                    raise LLMUnavailable("sharing_not_enabled")
            elif mode != "api":
                raise ValueError("invalid_mode")
            before = None
            reservation = ticket = None
            data = {}
            if mode == "chatgpt":
                try:
                    before = await quota.read()
                except (ValueError, TimeoutError, OSError):
                    if moderation or limits.get("enabled") and not budget.exempt(context):
                        raise LLMUnavailable("quota_unavailable") from None
                if before and (not before.get("email") or before["email"] != (state.get("identity") or {}).get("email")):
                    raise LLMUnavailable("quota_account_mismatch")
                if moderation and time.time() >= expires:
                    raise LLMUnavailable("moderation_expired")
                chatgpt = cfg.get("chatgpt") or {}
                category = context.get("category", "batch")
                task = context.get("task", category)
                model, effort = route(chatgpt, context)
                use_codex = private_codex or (task != "private_intent" and category == "chat" and chatgpt.get("executor") == "codex")
                if use_codex:
                    from .codex_executor import verify_login
                    if not cycle.valid(before):
                        raise LLMUnavailable("quota_unavailable")
                    choices = await verify_login(chatgpt.get("codex") or {}, initial.get("quota") or {},
                                                 before, catalog=private_codex)
                    if private_codex:
                        model = context.get("work_model", model)
                        effort = context.get("work_effort", effort)
                        if effort not in choices.get(model, []):
                            raise LLMUnavailable("model_selection_required")
                reservation = budget.preflight(context, messages, limit, before)
                try:
                    ticket = cycle.begin(before, model, task, reservation, effort=effort,
                                         private=budget.private_chat(context))
                except Exception:
                    budget.cancel(reservation)
                    raise
            elif limits.get("enabled") and not budget.exempt(context):
                raise LLMUnavailable("api_quota_unavailable")
            try:
                if mode == "chatgpt":
                    if use_codex:
                        from .codex_executor import execute_turn
                        investigate = (task == "owner_codex" and budget.private_chat(context)
                                       and context.get("investigate") is True)
                        data = await execute_turn(chatgpt["codex"], messages, model, effort, limit,
                                                  investigate=investigate)
                    else:
                        data = await bridge.call("complete", messages=messages, max_tokens=limit,
                            model=model, effort=effort, category=category,
                            instant_unmetered=False if moderation else chatgpt.get("instant_unmetered", False))
                    return {"protocol": "chatgpt", "data": data}
                protocol, url, headers, body = llm_transport.request(cfg, messages, limit)
                target = urlsplit(url)
                if target.scheme != "https" or target.hostname != "api.openai.com" or target.port not in (None, 443):
                    raise LLMUnavailable("official_provider_required")
                if api_complete:
                    data = await api_complete(url, headers, body)
                else:
                    async with aiohttp.ClientSession(trust_env=True, timeout=aiohttp.ClientTimeout(total=180)) as client:
                        async with client.post(url, headers=headers, json=body, allow_redirects=False) as response:
                            response.raise_for_status()
                            data = await response.json()
                return {"protocol": protocol, "data": data}
            finally:
                if ticket:
                    try:
                        after = await quota.read() if before else None
                        if after and after.get("email") != before.get("email"):
                            after = None
                    except (ValueError, OSError, TimeoutError):
                        after = None
                    cycle.finish(ticket, after, data)
                    budget.finish(reservation, after)

    async def complete(request):
        return web.json_response(await execute(await request.json()))

    gateway_config = initial.get("astrbot_gateway") or {}
    gateway = AstrBotGateway(gateway_config, execute, validate_payload)

    @web.middleware
    async def private_control(request, handler):
        transport_socket = request.transport.get_extra_info("socket") if request.transport else None
        if gateway_config.get("enabled") and (not transport_socket or transport_socket.family != getattr(socket, "AF_UNIX", None)):
            if request.path not in ("/v1/chat/completions", "/v1/models"):
                raise web.HTTPForbidden()
        return await handler(request)

    async def register_turn(request):
        return web.json_response(gateway.register(await request.json()))

    async def close_turn(request):
        return web.json_response(gateway.close(request.match_info["ticket"]))

    async def health(request):
        cfg = read_mapping(config_path)
        mode = cfg.get("mode", "api")
        if mode == "chatgpt":
            state = await bridge.call("status")
            return web.json_response({"mode": mode, "ready": bool(cfg.get("enabled") and state.get("sharing")
                                      and state.get("status") == "connected"),
                                      "authorization": state.get("status", "disconnected"),
                                      "error_code": (state.get("error") or {}).get("code")})
        return web.json_response({"mode": mode, "ready": bool(cfg.get("enabled") and cfg.get("api_key")
                                  and cfg.get("model") and cfg.get("base_url"))})

    async def control(request):
        operation = request.match_info["operation"]
        if operation not in ("login", "status", "models", "cancel-login", "logout"):
            raise ValueError("invalid_operation")
        data = await bridge.call(operation)
        return web.json_response(data)

    async def usage(request):
        try:
            result = await quota.read()
        except (ValueError, TimeoutError, OSError):
            result = {}
        return web.json_response({**{k: v for k, v in result.items() if k != "email"},
                                  "budget": cycle.report(result)})

    async def work_models(request):
        from .codex_executor import verify_login
        cfg = read_mapping(config_path)
        chat = cfg.get("chatgpt") or {}
        if not cfg.get("enabled") or cfg.get("mode") != "chatgpt" or not chat.get("codex"):
            raise LLMUnavailable("sign_in_required")
        before = await quota.read()
        choices = await verify_login(chat["codex"], initial.get("quota") or {}, before, catalog=True)
        return web.json_response(choices)

    async def cleanup(app):
        await bridge.close()
        await quota.close()

    app = web.Application(middlewares=[errors, private_control], client_max_size=8 * 1024 * 1024)
    app[ASTRBOT_GATEWAY] = gateway
    app.router.add_post("/complete", complete)
    app.router.add_get("/health", health)
    app.router.add_get("/usage", usage)
    app.router.add_get("/work-models", work_models)
    app.router.add_post("/chatgpt/{operation}", control)
    app.router.add_post("/astrbot/turns", register_turn)
    app.router.add_post("/astrbot/turns/{ticket}/close", close_turn)
    app.router.add_get("/v1/models", gateway.models)
    app.router.add_post("/v1/chat/completions", gateway.complete)
    app.on_cleanup.append(cleanup)
    return app


def main():
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument("--config", required=True)
    args = parser.parse_args()
    cfg = read_mapping(args.config)
    path = Path(socket_path(cfg))
    path.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    if path.is_symlink() or (path.exists() and not path.is_socket()):
        raise SystemExit("Unsafe worker socket path")
    os.umask(0o077)
    gateway = cfg.get("astrbot_gateway") or {}
    options = {"host": gateway["host"], "port": int(gateway["port"])} if gateway.get("enabled") else {}
    web.run_app(create_app(args.config), path=str(path), access_log=None, print=None, **options)


if __name__ == "__main__":
    main()
