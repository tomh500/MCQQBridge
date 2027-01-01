"""Group-issued device grants. Keep signing material outside the package."""
import asyncio
import base64
from collections import OrderedDict
import hashlib
from pathlib import Path
import re
import subprocess
import time

KEY = Path(__file__).resolve().parents[1] / ".vpn-grants" / "issuer.pem"
COMMAND = "/组网授权"
REQUEST = re.compile(r"/组网授权 (G1-[0-9a-f]{32})")


def issue(request, app, group, member):
    if not re.fullmatch(r"G1-[0-9a-f]{32}", request) or not (app and group and member):
        raise ValueError("invalid grant")
    identity = "\0".join((str(app), group, member)).encode("utf-8")
    subject = hashlib.sha256(identity).hexdigest()[:32]
    body = f"{request}.{subject}.{int(time.time())}"
    signature = subprocess.run(
        ["openssl", "dgst", "-sha256", "-sign", str(KEY)],
        input=body.encode("ascii"), capture_output=True, check=True, timeout=3,
    ).stdout
    return body + "." + base64.urlsafe_b64encode(signature).decode("ascii").rstrip("=")


async def handle(bot, message, group, member, text):
    if not text.startswith(COMMAND):
        return False
    groups = bot.settings.get("allowed_groups", [])
    commands = bot.settings.get("chat_bridge", {}).get("command_groups", groups)
    if (not isinstance(groups, list) or not isinstance(commands, list)
            or group not in groups or group not in commands or not member
            or not message.id or getattr(message.author, "bot", False)
            or bot.duplicate("vpn_grant", message.id)):
        return True
    recent = getattr(bot, "_grant_times", None)
    if recent is None:
        recent = bot._grant_times = OrderedDict()
    match = REQUEST.fullmatch(text)
    # Menu help must not consume the issuance cooldown.
    key = (group, member, bool(match))
    now = time.monotonic()
    if key in recent and now - recent[key] < 15:
        return True
    recent[key] = now
    recent.move_to_end(key)
    if len(recent) > 4096:
        recent.popitem(last=False)
    if not match:
        result = "在 GalSMP 直连中点「复制指令」，将完整的 /组网授权 G1-… 发到本群。收到回复后 10 分钟内粘回应用。请勿发送组网密码。"
    elif not KEY.is_file():
        result = "组网授权暂不可用，请联系管理员。"
    else:
        try:
            result = await asyncio.to_thread(issue, match[1], bot.settings.get("app_id"), group, member)
        except (OSError, subprocess.SubprocessError, ValueError):
            result = "组网授权暂不可用，请稍后重试。"
    await bot.send_group_text(group, result, msg_id=message.id, translate=False)
    return True
