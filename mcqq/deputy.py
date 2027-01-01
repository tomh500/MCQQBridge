"""C2C only. A deputy never enters the owner's command dispatcher or profile."""
import hashlib
import logging
from pathlib import Path

import aiohttp

from . import owner_console, status_bot

HELP = ("私聊次管 · 只读查询\n/cmd 身份  查看角色与指纹\n/cmd 状态  查看 SMP 版本与人数\n"
        "/cmd 在线  查询当前在线人数\n/cmd 提醒 状态  查看词表加载情况\n"
        "直接发消息进入个人 Afterglow。电脑、工作助手和服务控制仅限主人。")


def account(uid):
    return hashlib.sha256(uid.encode()).hexdigest()


async def command(bot, uid, text):
    if not uid:
        return "无总代管理权限"
    if text == "身份":
        return "私聊身份指纹 " + account(uid)[:20] + "，次管"
    if text in ("", "帮助", "命令"):
        return HELP
    if text not in ("状态", "在线", "提醒 状态"):
        return "次管无此权限。\n" + HELP
    try:
        with owner_console.connection(bot.settings) as db:
            owner_console.init(db)
        owner_console.audit(bot.settings, "次管 " + account(uid)[:12] + " " + text, "查询")
        if text == "状态":
            version, count = await status_bot.master_network_status()
            return f"SMP {version} 在线人数 {count}"
        if text == "提醒 状态":
            rules = bot.chat_alerts
            return f"词条 {len(rules.words)}，拼音 {len(rules.sounds)}，正则 {len(rules.patterns)}" if rules else "未加载"
        _, players = await status_bot.master_network_status()
        return "SMP 在线人数 " + players
    except Exception as exc:
        logging.getLogger(__name__).warning("Deputy query failed (%s)", type(exc).__name__)
        return "次管查询暂不可用"


async def respond(uid, text):
    if not uid or not text:
        return None
    if text.startswith("/afterglow"):
        return "次管使用个人独立档案，不能导入群记忆或切换主人档案。"
    try:
        path = Path("data/deputy/afterglow.sock")
        async with aiohttp.ClientSession(connector=aiohttp.UnixConnector(path=str(path)),
                                         timeout=aiohttp.ClientTimeout(total=205)) as client:
            async with client.post("http://localhost/chat", allow_redirects=False,
                                   json={"account":account(uid), "text":text}) as result:
                if result.status == 200:
                    return (await result.json())["reply"]
    except (aiohttp.ClientError, OSError, TimeoutError, ValueError, KeyError):
        pass
    return "独立 Afterglow 暂不可用，请稍后重试。"
