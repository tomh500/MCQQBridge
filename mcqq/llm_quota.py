"""Use only the official app-server account RPCs; never start a model turn."""
import asyncio
import json
import os
from pathlib import Path
import time

from .llm_budget import weekly_snapshot
from .llm_worker_client import LLMUnavailable


class OfficialQuota:
    def __init__(self, config):
        self.config = config
        self.process = None
        self.sequence = 0
        self.lock = asyncio.Lock()
        self.account = None

    async def rpc(self, method, params):
        self.sequence += 1
        request_id = self.sequence
        self.process.stdin.write((json.dumps({"id": request_id, "method": method, "params": params})+"\n").encode())
        await self.process.stdin.drain()
        async with asyncio.timeout(30):
            while raw := await self.process.stdout.readline():
                message = json.loads(raw)
                if "method" in message and "id" in message:
                    # Do not rotate or copy the desktop's refresh token. Its imported
                    # access token is read-only; renew this server's own login instead.
                    self.process.stdin.write((json.dumps({"id": message["id"], "error": {
                        "code": -32001, "message": "Server quota authorization requires renewal"}})+"\n").encode())
                    await self.process.stdin.drain()
                elif message.get("id") == request_id:
                    if message.get("error"):
                        raise LLMUnavailable("quota_unavailable")
                    return message.get("result")
        raise LLMUnavailable("quota_unavailable")

    async def start(self):
        if self.process and self.process.returncode is None and self.account:
            return
        await self.close()
        self.account = None
        binary = self.config.get("binary")
        if not binary:
            raise LLMUnavailable("quota_unavailable")
        env = {**os.environ, "CODEX_HOME": self.config["home"]}
        for key in ("OPENAI_API_KEY", "CODEX_API_KEY"):
            env.pop(key, None)
        Path(env["CODEX_HOME"]).mkdir(parents=True, mode=0o700, exist_ok=True)
        self.process = await asyncio.create_subprocess_exec(binary, "app-server", stdin=asyncio.subprocess.PIPE,
            stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.DEVNULL, env=env, limit=8*1024*1024)
        await self.rpc("initialize", {"clientInfo": {"name": "mcqq_quota_reader", "version": "2.0.1"},
                                      "capabilities": {"experimentalApi": True}})
        self.process.stdin.write(b'{"method":"initialized","params":{}}\n')
        await self.process.stdin.drain()
        account = await self.rpc("account/read", {"refreshToken": False})
        if not (account.get("account") or {}).get("planType"):
            if not self.config.get("access_token_file"):
                raise LLMUnavailable("sign_in_required")
            path = Path(self.config["access_token_file"])
            token = json.loads(path.read_text())
            if token.get("expires_at", 0) <= time.time()+60:
                raise LLMUnavailable("quota_authorization_required")
            await self.rpc("account/login/start", {"type": "chatgptAuthTokens", "accessToken": token["access_token"],
                "chatgptAccountId": token["account_id"], "chatgptPlanType": token["plan"]})
            account = await self.rpc("account/read", {"refreshToken": False})
        self.account = account.get("account") or {}

    async def read(self):
        async with self.lock:
            try:
                await self.start()
                payload = await self.rpc("account/rateLimits/read", {})
                return weekly_snapshot(payload, self.account)
            except (OSError, ValueError, KeyError, TimeoutError):
                raise LLMUnavailable("quota_unavailable") from None

    async def close(self):
        if self.process and self.process.returncode is None:
            self.process.terminate()
            try:
                await asyncio.wait_for(self.process.wait(), 5)
            except TimeoutError:
                self.process.kill()
                await self.process.wait()
