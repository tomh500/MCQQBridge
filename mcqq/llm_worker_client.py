"""Local IPC for an independently proxied LLM process."""
import os
import time
from pathlib import Path

import aiohttp


MESSAGES = {
    "cycle_stop": "本期机器人预算已用尽。",
    "cycle_restricted": "本期机器人预算已限制非必要任务。",
    "sign_in_required": "ChatGPT 尚未授权登录，请服主完成登录后再试。",
    "reauth_required": "ChatGPT 授权已失效，请服主重新登录。",
    "sharing_not_enabled": "ChatGPT 尚未开启套餐额度共享，请服主检查授权设置。",
    "subscription_sharing_usage_limit_exceeded": "ChatGPT 套餐共享额度已用尽，请等待恢复或调整应用额度。",
    "subscription_sharing_user_not_eligible": "当前 ChatGPT 账号尚不支持此应用的套餐接入。",
    "model_selection_required": "尚未找到符合配置的官方模型，请服主检查账号模型列表。",
    "official_provider_required": "API 模式仅允许 OpenAI 官方接口，请服主检查配置。",
    "api_quota_unavailable": "API 用量不能折算为套餐周额度，普通成员调用已停止。",
    "astrbot_unavailable": "AstrBot 群聊服务暂时不可用，请稍后再试。",
    "astrbot_turn_expired": "本次 AstrBot 对话已过期，请重新发起。",
    "astrbot_turn_required": "AstrBot 对话缺少本次群聊授权，已停止调用模型。",
    "astrbot_turn_used": "本次群聊模型请求已处理，不重复消耗额度。",
    "model_not_found": "此模型不在当前 ChatGPT 账号允许的模型列表中。",
    "storage_encryption_unavailable": "ChatGPT 服务加密凭据不可用，请服主检查独立 LLM 服务配置。",
    "worker_unavailable": "独立 LLM 服务暂时不可用，请稍后再试。",
    "configuration_mismatch": "LLM 模式配置已变化，请重载服务后再试。",
    "quota_unavailable": "暂时无法确认官方套餐额度，本次未进入模型响应阶段。",
    "quota_authorization_required": "服务器额度读取授权已过期，请服主重新授权。",
    "quota_plan_unknown": "尚无法识别套餐类型，本次未进入模型响应阶段。",
    "quota_account_mismatch": "模型账号与额度账号不一致，本次未进入模型响应阶段。",
    "chat_hours_closed": "普通成员可在北京时间 04:00–12:00 使用 LLM 对话。",
    "minute_token_limit": "本群本分钟的输入加预留输出预算不足，本次未调用模型。",
    "minute_message_limit": "本群本分钟已达到 10 次 LLM 响应上限。",
    "hourly_weekly_limit": "本类任务已达到一小时的套餐周额度上限，请稍后再试。",
    "weekly_limit": "当前套餐周额度已用尽。",
    "image_budget_unknown": "本次图片用量无法在普通成员预算内确认，已停止调用模型。",
}


class LLMUnavailable(ValueError):
    def __init__(self, code):
        self.code = code if isinstance(code, str) and len(code) < 150 else "worker_unavailable"
        self.public_message = MESSAGES.get(self.code, "对话服务暂时无法回应，请稍后再试。")
        super().__init__(self.code)


def socket_path(config):
    return str(Path(os.path.expandvars(config["worker_socket"])).expanduser())


async def call(config, path, payload=None, *, timeout=200):
    connector = aiohttp.UnixConnector(path=socket_path(config))
    try:
        async with aiohttp.ClientSession(connector=connector, trust_env=False,
                                         timeout=aiohttp.ClientTimeout(total=timeout)) as client:
            async with client.request("GET" if payload is None else "POST", "http://localhost" + path,
                                      json=payload, allow_redirects=False) as response:
                data = await response.json()
                if response.status >= 400:
                    raise LLMUnavailable((data.get("error") or {}).get("code", "worker_unavailable"))
                return data
    except (aiohttp.ClientError, OSError, TimeoutError):
        raise LLMUnavailable("worker_unavailable") from None


async def complete(config, messages, max_tokens):
    from .llm_context import REQUEST_SCOPE
    context = {k: v for k, v in REQUEST_SCOPE.get().items() if k != "successful"}
    moderation = context.get("category") == "moderation"
    return await call(config, "/complete", {"mode": config.get("mode", "api"),
                                            "messages": messages, "max_tokens": max_tokens,
                                            "context": context,
                                            **({"expires_at": time.time()+11} if moderation else {})},
                      timeout=12 if moderation else 200)
