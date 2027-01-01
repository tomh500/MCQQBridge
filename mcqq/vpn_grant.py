"""Group-issued device grants. Keep signing material outside the package."""
import asyncio
import base64
from collections import OrderedDict
import hashlib
from pathlib import Path
import os
import re
import subprocess
import time
import tempfile

KEY = Path(__file__).resolve().parents[1] / ".vpn-grants" / "issuer.pem"
COMMAND = "/组网授权"
REQUEST = re.compile(r"/组网授权 (G1-[0-9a-f]{32}|G2-[A-Za-z0-9_-]{392})")


def _encode(data):
    return base64.urlsafe_b64encode(data).decode("ascii").rstrip("=")


def _seal(request, subject, issued):
    der = base64.urlsafe_b64decode(request[3:])
    prefix = bytes.fromhex("30820122300d06092a864886f70d01010105000382010f003082010a0282010100")
    if len(der) != 294 or not der.startswith(prefix) or not der.endswith(bytes.fromhex("0203010001")):
        raise ValueError("invalid device public key")
    path = KEY.with_name("galsmp.key")
    if path.is_symlink() or path.stat().st_size != 16 or (os.name == "posix" and path.stat().st_mode & 0o077):
        raise PermissionError("invalid enrollment file")
    # Android Keystore on API 26 uses MGF1-SHA1 with OAEP-SHA256.
    with tempfile.TemporaryDirectory() as work:
        public = Path(work) / "device.der"
        public.write_bytes(der)
        wrapped = subprocess.run(
            ["openssl", "pkeyutl", "-encrypt", "-pubin", "-inkey", str(public), "-keyform", "DER",
             "-in", str(path), "-pkeyopt", "rsa_padding_mode:oaep", "-pkeyopt", "rsa_oaep_md:sha256",
             "-pkeyopt", "rsa_mgf1_md:sha1"],
            capture_output=True, check=True, timeout=3,
        ).stdout
    if len(wrapped) != 256:
        raise ValueError("invalid envelope")
    return f"G2-{hashlib.sha256(der).hexdigest()}.{subject}.{issued}." + _encode(wrapped)


def issue(request, app, group, member):
    if not REQUEST.fullmatch(COMMAND + " " + request) or not (app and group and member):
        raise ValueError("invalid grant")
    identity = "\0".join((str(app), group, member)).encode("utf-8")
    subject = hashlib.sha256(identity).hexdigest()[:32]
    issued = int(time.time())
    body = _seal(request, subject, issued) if request.startswith("G2-") else f"{request}.{subject}.{issued}"
    signature = subprocess.run(
        ["openssl", "dgst", "-sha256", "-sign", str(KEY)],
        input=body.encode("ascii"), capture_output=True, check=True, timeout=3,
    ).stdout
    return body + "." + base64.urlsafe_b64encode(signature).decode("ascii").rstrip("=")


def _enabled(group):
    try:
        groups = KEY.with_name("galsmp.groups").read_text(encoding="utf-8").splitlines()
        return group in groups and KEY.with_name("galsmp.key").is_file()
    except OSError:
        return False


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
        result = "在 GalSMP 直连中点「复制指令」，将复制的完整指令发到本群。收到回复后 10 分钟内粘回应用。请勿发送组网密码。"
    elif match[1].startswith("G2-") and not _enabled(group):
        result = "此群尚未配置首次入网授权，请联系管理员。"
    elif not KEY.is_file():
        result = "组网授权暂不可用，请联系管理员。"
    else:
        try:
            result = await asyncio.to_thread(issue, match[1], bot.settings.get("app_id"), group, member)
        except (OSError, subprocess.SubprocessError, ValueError):
            result = "组网授权暂不可用，请稍后重试。"
    await bot.send_group_text(group, result, msg_id=message.id, translate=False)
    return True
