# 群 LLM 独立服务

BOT 通过用户私有 Unix socket 调用 `mcqq.llm_worker`。只有 worker 继承代理环境，BOT 和 API 主进程直连。`mode: chatgpt` 使用官方 Sign in with ChatGPT DevKit；`mode: api` 保留 API 参数，但仅接受 `https://api.openai.com`。两种模式不自动互相回退。

配置 `astrbot_chat` 后，群闲聊经过 `QQ BOT → AstrBot WebChat／人格配置 → 独立 worker → 官方模型`；阶段压缩和批量总结仍从 BOT 调用 worker 的 Luna。当前提问者使用群内稳定的匿名身份编号，每条历史消息另带发言者编号；当前问题总是单独追加，昵称未知时不从群聊内容猜称呼。

AstrBot 使用专用配置和专用 provider，仅指向 worker 的私有兼容接口，关闭第三方回退和自动附加模型任务。BOT 通过 Unix socket 为每次聊天签发短期随机能力票据；HTTP provider 只有该次票据对应的真实 QQ 身份与限额，不能从请求正文伪造管理员角色。每张票据最多进入一次模型请求。自动标题及不带有效票据的调用会在模型前被拦截。WebChat 会话预先命名，并在回复后删除，避免跨成员会话串线。

worker 的 TCP 接口只暴露 `/v1/models` 和 `/v1/chat/completions`，必须通过私密 Bearer key 和来源网段验证；控制、额度、登录、角色签发接口仍仅限 Unix socket。示例部署字段：

```yaml
astrbot_chat:
  base_url: http://127.0.0.1:6185
  key_file: .private-astrbot-key
  config_id: 专用配置ID
  username: api_key:专用API密钥ID
astrbot_gateway:
  enabled: true
  host: 172.18.0.1
  port: 18786
  key_file: /home/ubuntu/.config/mcqq-llm/astrbot-gateway.key
  model: gpt-6.2-sol
  allowed_networks: [127.0.0.1/32, 172.18.0.0/16]
```

部署 `deploy/mcqq-llm-worker.service` 前，将官方 DevKit 固定源码及依赖放在本地缓存，以 `deploy/build_chatgpt_sdk.py` 构建 `worker/chatgpt/sdk.mjs`，连同许可证和 provenance 部署。私有 bundle、凭据、运行数据库不提交仓库。quota reader 使用官方 Codex app-server，仅允许 account 元数据 RPC，不创建模型 turn。

配置保留原 API 字段，新增示例：

```yaml
mode: chatgpt
worker_socket: /run/user/1000/mcqq-llm/worker.sock
chatgpt:
  command: [/usr/bin/node, /home/ubuntu/qqbot-mc/worker/chatgpt/bridge.mjs]
  chat_model: auto-chat
  summary_model: auto-luna
  instant_unmetered: false
limits:
  enabled: true
  tokens_per_minute: 2000
compressed_context:
  enabled: true
  recent_messages: 30
  refresh_seconds: 600
  compression_batch: 40
  summary_chars: 160
  memory_chars: 240
vision:
  enabled: true
  max_images: 2
quota:
  binary: /home/ubuntu/.local/bin/mcqq-quota-codex
  home: /home/ubuntu/.local/share/mcqq-quota
  access_token_file: /home/ubuntu/.config/mcqq-llm/quota-access.json
```

`auto-chat` 从账号真实模型目录选择最轻的 Sol 6.2；只有确认外部应用 Instant 不计费后才设置 `instant_unmetered: true`。`auto-luna` 从真实目录选择 Luna。缺少对应模型会停止，不能用猜测的模型名替代。聊天 low，非聊天 medium。网页 Instant 的额度说明不能直接作为外部应用免费的证据。

群上下文由最近 30 条原文、160 字阶段摘要、最多 240 字相关群及成员向量记忆组成。超过窗口的原文只在明确引用时读取，且限定当前群。摘要按增量缓存，默认十分钟内复用；压缩属于独立非聊天预算，被限制时沿用旧摘要。未覆盖到的旧原文仍留在历史库，不能将短摘要视为无损记忆。日总结继续由既有任务写入历史记忆。

图片首次理解与聊天在一次模型调用内完成，描述缓存并写入对应成员记忆，后续引用缓存。仅接收历史库中的静态 PNG/JPEG/WebP/GIF，最多两张。普通成员的图片消耗无法可靠折算进文本预算，因此当前会在调用前拦截未经识别的图片；主人和 Bot 管理员可理解图片并建立缓存。已缓存图片的文本描述可用于普通聊天。

普通成员北京时间 04:00–12:00 可调用。每群聊天和非聊天分别共享滚动一分钟 10 次、约 1000 汉字预算，以 2000 个估计 token 限制输入加预留输出；包括系统提示、全部上下文和检索记忆。长上下文会被拦截，不自动放宽预算。Plus 每类任务滚动一小时最多消耗 5 个周额度百分点，Pro 系列各 1 个百分点。调用串行，读取官方调用前后百分比；接受最后一次跨上限。官方数据缺失、账号不匹配或读后失败则普通调用暂停。百分比精度及其他会话活动会影响归因，不能换算成固定 token 总量。

主人和 Bot 管理员豁免上述限制；自动星图总结完全豁免。API 计费不能折算为订阅周额度，启用套餐限制时普通成员的 API 调用会停止。管理员仍可用官方 API，相关 API 费用按其 API 账号计算。

聊天提醒使用独立 `moderation` 桶，全天运行且不适用上述管理员豁免。仅官方 ChatGPT Sol low，
限额、历史范围与失败回退见 [聊天提醒](ChatAlerts.md)。`auto-sol` 不受 `instant_unmetered` 影响；
没有 Sol 时停止复核，不改用其他模型或计费渠道。

服务器独立保存授权，关闭 Windows 电脑后可继续运行。部署时运行 `deploy/setup_chatgpt_credential.py ~/.config/mcqq-llm/chatgpt-key.cred`，为本服务创建独立的 systemd 用户加密凭据。worker 通过 `LoadCredentialEncrypted` 获得仅运行时可读的密钥，用于加密 SDK 授权存储。不需要输入密钥环密码，不改动已有系统密钥环；服务重启时由 systemd 自动载入。部署前需验证目标系统支持用户作用域加密凭据。已有加密凭据只校验，不覆盖或换钥。

在 Ubuntu 桌面双击部署的“ChatGPT 授权”，或运行下面的 `browser-login`，在服务器 Chrome 的官方页面登录并确认授权。当前桌面有 DISPLAY 时使用其 Chrome；从 SSH 发起时复用服务器既有虚拟桌面的 Chrome。授权回调只监听服务器回环地址，无需 Windows 转发，也没有“回调密码”。如主动选择 Windows 浏览器，仍可使用 `deploy/chatgpt-login.ps1`，无需 `-UnlockKeyring`。

本地主人命令（不要通过 QQ 暴露）：

```sh
python -m mcqq.llm_admin --config group-ai.yml status
python -m mcqq.llm_admin --config group-ai.yml browser-login
python -m mcqq.llm_admin --config group-ai.yml models
python -m mcqq.llm_admin --config group-ai.yml quota
python -m mcqq.llm_admin --config group-ai.yml mode api
python -m mcqq.llm_admin --config group-ai.yml mode chatgpt
```

切换模式后重启 BOT。修改 worker 启动参数、额度或数据库配置后也需重启 worker。额度读取可以导入短期 access token，不导入桌面 refresh token；过期后可在独立 quota home 中使用官方 CLI `login --device-auth` 建立服务器自己的授权，或更新短期读取凭据。实际可用模型、套餐共享及一次调用的消耗必须以授权后的官方结果为准。
