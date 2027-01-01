"""Run inside the installed Afterglow image, without mounting owner data."""
import asyncio
import json
import os
from pathlib import Path
import re
import sys

ROOT = Path("/accounts")


async def turn():
    import httpx
    from xuwen.chat_api.app import create_app
    from xuwen.config import Settings

    settings = Settings(_env_file=None, self_uid=Path.cwd().name, friend_uid="assistant",
                        self_name="用户", friend_name="助手", relationship_type="friend",
                        persona_template="friend", chat_model="mcqq-deputy",
                        web_fetch_enabled=False, web_access_enabled=False,
                        update_check_enabled=False, proactive_enabled=False)
    app = create_app(settings)
    async with app.router.lifespan_context(app):
        headers = {"Authorization": "Bearer " + settings.xuwen_api_key.get_secret_value()}
        async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://localhost",
                                     headers=headers) as client:
            r = await client.post("/v1/chat/completions", json={
                "model":"afterglow", "stream":False, "conversation_id":"private",
                "messages":[{"role":"user","content":sys.stdin.read()}]})
            r.raise_for_status()
            data = r.json()
            reply = data["choices"][0]["message"]["content"]
            if not data.get("policy", {}).get("should_reply", True) or reply == "[silent]":
                reply = None
            return {"reply":reply}


def server():
    from fastapi import FastAPI, HTTPException

    app = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)
    slots = asyncio.Semaphore(1)

    @app.post("/chat")
    async def chat(body: dict):
        key, text = body.get("account"), body.get("text")
        if (not isinstance(key, str) or not re.fullmatch("[0-9a-f]{64}", key)
                or not isinstance(text, str) or not 0 < len(text) <= 8000):
            raise HTTPException(400)
        folder = ROOT/key
        folder.mkdir(mode=0o700, exist_ok=True)
        if folder.is_symlink():
            raise HTTPException(403)
        # Afterglow also uses relative paths and process-global caches.
        async with slots:
            proc = await asyncio.create_subprocess_exec(
                sys.executable, str(Path(__file__).resolve()), "turn", cwd=folder,
                stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE)
            try:
                out, err = await asyncio.wait_for(proc.communicate(text.encode()), 185)
                if proc.returncode:
                    print("Afterglow turn failed", re.findall(rb"\b\w+(?:Error|Exception)\b",err)[-2:], flush=True)
                    raise HTTPException(503)
                return json.loads(out.rsplit(b"MCQQ_RESULT=",1)[1])
            finally:
                if proc.returncode is None:
                    proc.kill()
                    await proc.wait()
    return app


if __name__ == "__main__":
    os.umask(0o077)
    if sys.argv[1:] == ["turn"]:
        print("MCQQ_RESULT=" + json.dumps(asyncio.run(turn())))
    else:
        import uvicorn
        path = ROOT/"afterglow.sock"
        if path.is_socket():
            path.unlink()
        uvicorn.run(server(), uds=str(path), access_log=False)
