# MCQQBridge 3.0 群助手迁移与运维

审计基线为 MCQQBridge dd33efa 和 LuoMaster 6146bae。源码分支 feature/luo-groupagent-3。下图虚线表示需要控制面安装方配置的边界。

## 旧链路

```mermaid
flowchart LR
  QQ --> Bot --> GroupAI --> AstrBotChat --> AstrBot
  AstrBot --> Ticket[一次性授权网关] --> Worker --> ChatGPT
  GroupAI --> Worker
  Bot --> Afterglow
  Bot --> API --> Minecraft
```

## 新链路

```mermaid
flowchart TD
  Master[C++ Luo Master] -- lifecycle --> Units[systemd 用户服务]
  Units --> QQ[QQ Gateway]
  Units --> API[MCQQ API]
  Units --> W[LLM Worker]
  QQ --> Agent[GroupAgent / DSH AgentLoop]
  QQ --> Direct[日报 / 成员分析 / 提醒复核]
  QQ --> Services[GitHub / 娱乐 / 其他插件]
  QQ --> Private[Afterglow 私聊] --> Adapter[mcqq-afterglow / DSH AgentLoop] --> W
  QQ --> Owner[服主任务鉴权] --> Codex
  Owner -->|执行结果| Private
  QQ --> API --> MC[BungeeCord / Spigot / Crossplay]
  Agent <--> History[短期历史 / 资料 / 长期记忆]
  Agent --> G[LLM Gateway]
  Direct --> G
  G --> W
  G --> Protocol[已有直连 API 协议适配器]
  W --> Budget[订阅预算与任务路由]
  Budget --> Subscription[授权 ChatGPT]
  Budget -. 独立授权 .-> Codex[Codex 文本执行器]
```

## 陪伴会话与服主任务

在仓库根目录运行 `npm ci --prefix dsh --ignore-scripts`，确保 Bot 与 Afterglow 网关能找到 Node 22.22.1 或已验证的兼容版本。运行 `python -m unittest discover -s tests -p test_dsh.py` 确认三项测试实际执行。重启 mcqq-bot 和 mcqq-afterglow。无需 DeepSeek API Key 或数据库迁移。

DSH 0.4.0-rc.2 每轮启动独立 AgentLoop，进程内会话随本轮结束释放。GroupAI 和 Afterglow 分别维护跨轮历史、人格和记忆。原始角色、图片、计费上下文留在 Python 网关。群聊仅授权角色可请求一次时钟，二次推理单独计量。私聊不注册工具，服主工作继续由原有 Codex 路由执行。主动消息仍由现有调度与抽样策略触发。

在上述两个服务中设置环境变量 `MCQQ_DSH=0` 并重启即可回退至群聊 SDK 与私聊原网关。未安装 Node 或 DSH 时也走兼容路径。已开始的推理失败不会自动转另一后端重复请求。

## 依赖审计与取舍

| 模块 | 数据与执行边界 |
|---|---|
| bot.py、commands.py、config.py | SDK 身份、允许群与指令群交集、缓存、命令、转发、任务启停。保留绑定、白名单、跨服、GitHub、娱乐与 #sl 原入口。 |
| group_ai.py、group_agent.py | GroupAI 保留历史门面、角色、图像、引用、过滤和群锁。Harness 判断是否参与、选人格、限制工具与多步任务。 |
| llm_gateway.py、llm_transport.py | Direct 和 Agent 共用 complete。保留 Responses、Chat Completions、Anthropic Messages 与自定义兼容 API。直连 API 和订阅是不同计费边界，Worker 的 API 地址仍限官方。 |
| llm_worker.py、llm_budget.py、cycle_budget.py | 订阅登录与共享检查、串行采样、原有分钟和小时预检、跨功能周期账本。额度不足不自动改用付费 API。 |
| astrbot_chat.py、llm_astrbot_gateway.py | 旧配置未指定 backend 且有 astrbot_chat 时仍可按旧方式工作。迁移后不加载群聊客户端，关闭旧 TCP 网关。保留兼容代码供回滚。 |
| afterglow.py、afterglow_profiles.py | 仅私聊授权用户及其人格、会话和显式导入，不把群上下文自动送往私聊。私聊独立服务的外部调用不在本 Worker 账本内。 |
| owner_console.py、group_reports.py、plugins/member_intel.py | 私聊身份校验后查询预算。日报、摘要和分析继续用 Direct，保留批处理、图表和降级逻辑。 |

兼容路径由 OpenAI Agents SDK 0.30.0 执行 Runner 和白名单工具，最多两轮，关闭追踪。GatewayModel 通过原有网关推理，保留异步历史层。LangGraph 的检查点适合可恢复的多步骤工作流，现有只读工具最多追加一次推理。Mem0 的模型提取和独立向量存储会引入额外调用及数据副本。本次沿用 SQLite、MySQL 和现有检索，未新增托管记忆服务。维护性评估限于接口和项目依赖，未对三个候选做实机性能比较。

## 配置与行为

以下为已有 group-ai.yml 的增量示例。保持原有 socket、权限、登录和路径配置。

```yaml
backend: harness
mode: chatgpt
agent:
  enabled: true
  proactive: true
  cooldown_seconds: 60
  groups:
    "example-group":
      persona: "你是小鱼，简洁自然地参与讨论。"
      bot_ids: ["example-bot"]
      tools:
        clock: [admin, owner]
      events:
        欢迎: "向新成员问好"
      schedule:
        "12:30": "问问大家午餐吃了什么"
chatgpt:
  chat_model: gpt-6-luna
  chat_effort: medium
  night_model: gpt-6-luna
  night_effort: low
  summary_model: gpt-6-luna
limits:
  enabled: true
  all_day: true
  tokens_per_minute: 48000
  image_tokens: 2048
  hourly_points: 4
  coarse_per_hour: 60
  unverified_per_hour: 3
```

- 北京时间 07:00 至 18:00 前主动用 Medium，其余时段主动用 Low。明确 @ 全天 Medium，跳过随机抽样。模型目录与实测支持这两档，订阅差价未确认。提醒复核沿用 Sol Low。可用 tool_model 和 tool_effort 指定已授权的工具后续模型。
- SDK @ 回调、OpenID、结构化 mentions 和 settings.yml 的 group_ai_mention_names 文本别名均可触发。普通消息用 secrets.randbelow(1000) 小于 15 判定，七天内按群和事件持久化去重。消息上限、冷却、预算及模型跳过都会降低实际发言率。无法识别的第三方机器人需加入 bot_ids。
- 管理员可用 /群助手 暂停、恢复、关闭主动、开启主动、触发 欢迎、记忆、记忆 10、添加 内容、修正 标识 内容、删除 标识。每条命令均以 /群助手 和空格开头。查看结果在当前群可见。默认不删除旧记忆，显式设置正整数 memory_days 会按日清理超过该天数的本群长期记忆，启用前备份。记忆筛选不能保证事实正确。
- 工具只开放显式授权的北京时间查询。群文本不会传入 shell。Codex 适配器需要独立服务账号的有效官方登录、chatgpt.executor 设为 codex、chatgpt.codex 下 binary 和 home 绝对路径。只支持文本，使用临时只读目录并禁用 shell 等能力。未开通独立登录时保持现有 ChatGPT 桥，不能将额度查询凭据拿来启动推理。
- 私聊所有者使用 /cmd 预算。按官方 resets_at 分桶，原 llm_reservations 幂等导入 agent_usage。6% 预警、7.5% 仅保留明确 @ 和提醒复核、8% 拦截后续订阅请求。model_calls 和 task_calls 可分别配置模型和任务次数上限。前后读数含其他会话、延迟及取整误差，单次请求也可能跨阈值。读数不变时标记不可验证并保守限制，缺失样本时原严格任务拒绝，其他请求走兜底上限。输入 token 只用于限速。无法据此保证真实消耗精确低于 8%。

## 升级和回滚

1. 核对实际服务路径、进程、源码哈希及授权模型。保留私有配置和 SQLite 一致性备份，核对外部存储选择。不要把配置、消息或密钥提交到 Git。
2. 用 `python -m mcqq.migrate_agent group-ai.yml group-ai.next.yml --personas /path/to/data_v4.db` 生成权限 0600 的新文件。人格按系统提示词唯一精确匹配，已有 examples 优先。原有 group_ai_history、group_ai_memory、group_ai_profiles 和外部存储继续使用。首次启动增建 agent_events、agent_switch 和 agent_usage。未导入 AstrBot 独有的私聊记录。
3. 先停 mcqq-bot，再停 mcqq-llm-worker，安装已验证文件及候选配置。先启动 Worker，检查 /health、/usage 和模型，再启动 Bot，核对 on_ready、群数、错误和重启计数。API 和游戏服无需重启。
4. 恢复旧后端时还原备份配置及对应代码，按相同顺序重启。新增表可保留。正常回滚不还原整个业务库，防止丢失升级后的新消息和绑定。保留新周期账本。
5. SnowLuma 源码 f2ea335 的 packages/onebot/src/instance.ts 在 statusCommand.enabled 为 false 时直接放行。用 `python -m mcqq.migrate_agent --snowluma account.json account.next.json` 生成关闭 enabled 和 swallow 的账号配置，核对后由实例加载。现有 #sl 仍精确映射 /伺服器情报，未安装 SnowLuma 时无需额外部署。


## 控制面

LuoMaster 6f4c8a6 提供独立 Linux 目标 luo-mcqq，复用 lifecycle 和 Node。安装到服务用户的 ~/.local/bin，examples 下对应的 service 和 timer 放入 ~/.config/systemd/user。将 mcqq/luo_lifecycle.py 设为 0700，运行 systemctl --user daemon-reload 和 systemctl --user enable --now luo-mcqq.timer。用 luo-mcqq check "$HOME/qqbot-mc/mcqq/luo_lifecycle.py" --afterglow 检查状态。

每轮结束约两分钟后再次检查。状态 0 正常，3 人工停止，4 失败，2 未知。仅恢复失败单元，启动 Bot 前要求 API 和 Worker 都运行。通过 journalctl --user -u luo-mcqq.service 查看结果。业务就绪另查 QQ 连接与 Worker。游戏备份节点保持独立。

## 私信与执行器

主人私信 /cmd wake-up 或 /cmd 唤醒电脑 通过身份校验后立即调用固定 wakeonlan，审计记录开始与结果。唤醒包发出不保证上线。其他变更仍需确认。主人发送 /cmd 模型 获取可用目录，五分钟内按 /cmd 模型序号 档位序号 选择，仅影响私聊 Codex 工作。目标来自本机 ~/.bashrc 中单一的 wake-pc 别名，仅解析固定格式，禁止传入地址。/cmd Codex 任务描述 走独立只读执行器，缺少独立登录则拒绝。群聊默认保持订阅网关，管理员可按前文手动切换。未安装 DSH，未开启第三方模型。Afterglow 0.4.2 保留原私聊入口，工作命令由 QQ Gateway 截取。未开放 RDP 或终端转发。

## 验证与回滚

2027-01-01 Python 284 项中 269 通过、15 跳过，前一阶段 Node 4 项通过。WSL 模拟生命周期通过恢复、只查、依赖停用及异常场景。生产三单元状态正常，重启后 QQ 重连。SDK 经真实订阅 Worker 调用 gpt-6-luna 返回指定数字，独立 Codex 未登录时拒绝。Afterglow 健康检查为 0.4.2。尚缺真实 QQ 群聊和私聊往返、关机唤醒、远程工作以及精确费用对比。

回退本轮先停用并停止 luo-mcqq.timer 和对应 oneshot，停止 Bot 和 Worker。从运行目录 backups/supervisor-20270101-112641 还原四个原模块到 mcqq，撤下本轮新增的 sdk_agent.py、owner_work.py、Bot 的 95-agents.conf、监管单元与二进制，重载用户单元后依次启动 Worker、Bot。SDK 单独安装在 .agents-030，仅 Bot 通过 PYTHONPATH 加载。无需还原数据库。Afterglow 可单独从 .backups/mcqq3-20270101-111145 恢复 compose 配置，先核对数据兼容性，保留后续消息。

### 2027-01-01 预算回归与实测

Python 共 285 项，270 项通过，15 项跳过。新表 agent_routes 按调用 ID 保存请求别名与请求强度，实际模型仍由 agent_usage 记录。旧记录不推断强度。模型别名限流跨重启生效，尚未到期的预算不会因上游调整未来重置时间而提前清空。/cmd 预算 分列请求强度，Worker 的 /usage 另提供分档输入、缓存与输出。

在生产 Worker 使用合成改约题，各调用一次 gpt-6-luna。Low 用时 5.0 秒，Medium 用时 3.1 秒，均正确回答周五下午三点。每档输入 61、缓存 0、输出 11。账号余量均为 94%，无法区分单次套餐费用，也不能推断聊天能力相同。保留北京时间 07–18 点 Medium，其余主动 Low。

回退时停止 Bot 和 Worker，从 backups/routes-20270101-113036 还原 cycle_budget.py、llm_worker.py 和 owner_console.py 后依次启动 Worker 和 Bot。旧版本忽略新增表，保留线上用量数据。备份中的 usage.db 已检查完整性，仅供故障恢复。

### QQ 收发验收

用 journalctl --user -u mcqq-bot.service -o cat 配合 grep 'QQ reply route=' 查看回执。mention、proactive、afterglow 和 owner_console 分别表示明确提及、随机参与、私聊适配器和主人控制台。accepted 要求每段都有消息 ID，pending 表示仍需审核，unconfirmed 表示存在缺失回执。平台接收与客户端实际可见需分别确认。私聊状态回复只能验证适配器，应另发普通私聊核对模型回复。

2027-01-01 分段回执版本本地 287 项，272 通过、15 跳过。SDK 对象与模拟发送测试覆盖分段、去重和部分回执。线上仅重启 Bot，确认 QQ 重连及三单元健康，尚无本轮实际群聊和私聊回执。回滚时停止 Bot，从 backups/receipts-20270101-113411 恢复 bot.py 到 mcqq 后再启动。

### 独立 Codex 登录预检

服务用户在独立的 0700 目录完成官方 ChatGPT 登录。chatgpt.codex.home 指向该目录，binary 指向官方 CLI，均使用绝对路径。禁止复用默认个人目录或 quota.home，禁止链接登录文件。只开主人私信时保留原群聊 executor。Worker 通过独立 app-server 核对登录类型、邮箱、套餐及重置时间，无法核对时拒绝推理。此检查不读取登录文件内容，不提供额度查询令牌作为回退。验证通过后仍只允许现有只读文本执行。

2027-01-01 Python 289 项，274 通过、15 跳过。生产只重启 Worker，未登录路径返回独立授权未就绪，未验证已登录推理。回退先停用 Codex，停止 Worker，从 backups/login-20270101-113639 恢复 codex_executor.py、llm_quota.py 和 llm_worker.py 到 mcqq 后启动 Worker。

### Afterglow 0.4.2 私聊推理

安装 deploy/mcqq-afterglow.service 到用户单元目录。服务从 ~/.config/mcqq-afterglow.env 读取 MCQQ_BIND（Docker 网桥地址）、MCQQ_PEER（唯一授权容器地址）和 MCQQ_LOCAL_KEY（独立随机值，至少 32 字符）。启动前核对容器地址。重建网络后地址改变时需同步配置并重启用户服务，否则拒绝访问。仅允许该容器调用固定文本接口，客户端不能指定权限、任务或工具。流式协议在 Worker 返回完整应答后分帧。

在 Afterglow 的 compose.override.yaml 给 backend 增加 env_file，引用 ~/.config/mcqq-afterglow-container.env 的绝对路径。设置 OPENAI_BASE_URL 为 http://网桥地址:18788/v1，CHAT_MODEL 为 mcqq-afterglow，OPENAI_API_KEY 仅使用上述内部随机值。两份环境文件权限 0600。不得将任何订阅凭据写入容器。使用 docker compose up -d --no-deps backend，显式指定 -f 时必须同时加载覆盖文件。原 .env 保留历史配置，禁止单独加载旧后端进行推理。回退时停用私聊推理和适配器，保留私聊数据及旧版配置备份 .backups/agent-gateway-20270101，恢复前核对官方路由。

2027-01-01 Python 291 项中 276 通过、15 跳过。生产容器原生 LLMClient 在适配器重启前后分别返回指定数字 732 和 736。无鉴权请求返回 403。账本按 afterglow 任务记录 gpt-6-luna medium。未用真实 QQ 私聊触发，未验证私聊人格对话。

### 适配器监管

示例单元启用 --afterglow。未部署私聊适配器时移除此参数，仍按原有三个节点运行。私聊适配器仅依赖 Worker。其故障不会阻止群聊恢复。监管范围是用户服务，容器就绪仍需单独检查 healthz 和业务回执。

2027-01-01 Python 292 项中 277 通过、15 跳过。WSL 编译并通过八组生命周期模拟用例。生产检查和定时器日志均显示四节点正常，未在生产制造故障。回退时停止 luo-mcqq.timer 和 luo-mcqq.service，从 backups/luo-private-20270101-114539 恢复二进制、用户单元和生命周期脚本至原位置，再执行用户级 daemon-reload 并启动定时器。

### 2027-01-01 独立授权验收

独立服务目录完成 ChatGPT 浏览器授权，已核对账号、套餐及重置时间。执行器继承 Worker 的代理环境，缺少 HTTPS 代理时拒绝调用。仅主人私聊 /cmd Codex 使用独立只读执行器。生产直接调用 consult 返回指定数字 827，账本 owner_codex 记录 gpt-6-luna，输入 7282、输出 5。此测试未经过 QQ 私聊。同期群聊平台接受 2 次提及回复和 4 次主动回复，尚未核对客户端显示。代理改动回归共 293 项，278 通过、15 跳过。

回退时停止 Worker，核对 backups/private-codex-20270101-135056 的配置差异，仅撤回 chatgpt.codex 并恢复 codex_executor.py，再启动 Worker。不要复制或删除登录凭据。

## 私聊与总代

普通私聊交给 Afterglow。主人输入 /cmd 帮助 获取分类菜单。/cmd 模型 管理只读工作助手，/cmd 私聊 模型 单独列出 Afterglow 的订阅模型。五分钟内用 /cmd 私聊 模型 1 2 选择，/cmd 私聊 默认 恢复默认路由。单用户 Afterglow 实例共用一个私聊选择，不应用于多人共用实例。

可选的独立 API 配置放在运行目录 data/private-api.json，权限 0600。以下示例默认关闭。仅允许 OpenAI 官方地址，protocol 选 chat 或 responses。开通计费并在服务器设置密钥及 enabled 后，主人用 /cmd 私聊 API personal 手动切换。不要把密钥发送给 QQ。独立调用按北京时间每日计数，失败也计一次。

~~~json
{"personal":{"enabled":false,"api_key":"","base_url":"https://api.openai.com/v1","protocol":"responses","model":"MODEL_ID","daily_calls":20}}
~~~

主人当前私信涉及服务器时，由 Luna Low 分类，只接受既有命令。服务更改仍需验证码，唤醒无需验证码。Afterglow 回复和导入记录不能调用操作。Windows 管理终端使用 deploy/luo-screen.ps1 -Server 用户@主机 -IdentityFile 密钥路径。Ctrl+A 再按数字切换窗口，Ctrl+A 再按 D 分离。

导入原始聊天使用 Afterglow 的 qqexporter_v5 解析器、独立 LanceDB 和原生人格生成器。为每个档案分开配置人物、库、图片、表情与人格路径。切换前备份 compose.override.yaml，回退时恢复旧文件并重建 backend。QQ 适配器通过 /v1/stickers 获取已登记的表情，允许单独发送。回退代码时恢复同一批次的 Bot、Worker、私聊适配器与命令文件并重启两个服务。

## 私聊次管

默认关闭。部署时将 deploy/deputy_afterglow.py 与 deploy/deputy-compose.yml 放到 Bot 运行目录，创建权限 0700 的 data/deputy。使用 Afterglow 0.4.2 镜像，按宿主运行账号调整 Compose 的 UID/GID。deputy.env 仅放本地 EMBEDDING_* 配置、API_AUTH_REQUIRED=true 及独立随机 XUWEN_API_KEY，权限 0600。第二份 env_file 沿用指向本地计量网关的配置。不得挂载主人数据目录或主人角色配置。

设置 AFTERGLOW_IMAGE 后执行 docker compose -p mcqq-deputy -f deputy-compose.yml up -d --wait。依赖 afterglow-backend 的网络命名空间，重建主容器时需同时重建次管容器。次管请求串行运行，每次从该用户的独立目录加载原生 Afterglow，使用 friend 模板。独立会话共享机器人总预算，避免并发占满内存。

在 settings.yml 启用 c2c_deputies: true 并重启 Bot。该模式依赖 QQ 端限制能私信的人，所有具有有效 user_openid 的非主人私信用户均获得 /cmd 身份、状态、在线、提醒 状态。群角色不变。关闭时移除该配置并重启 Bot，停止独立容器，保留 data/deputy 以便恢复。

## 主人私聊与工具调用

普通私信先由 Luna Low 判断意图。闲聊直接交给 Afterglow，单项查询由总代执行，复杂调查使用独立 Codex CLI 会话和临时 stdio MCP 服务。Codex 可在本轮超时内自行编写多条只读 SQL，按查询结果调整下一步。工具数据随当轮请求交给 Afterglow，不改人格文件。次管不进入主人工作流程。

在运行目录的 data/owner-pc.ip 写入一行私有 IPv4。服务器用 ping 和邻居表核对现有 wake-pc 别名中的设备地址。没有回应时不能断定关机。设备地址和个人配置均留在服务器。

直接问“我电脑开着吗”或“帮我看看电脑和服务器的状态”。用 /cmd 帮助 查看命令，用 /cmd Agent 查电脑和服务器状态 直接查看工具结果。自主调查只读本轮服务器快照。用 /cmd Agent 对比各服插件数量 验证，检查审计中的查询次数。唤醒使用单独的明确请求。需要确认的服务器操作仍需在 60 秒内发送确认命令。回滚自主调查时恢复同一批次的 private_route、owner_work、llm_worker、codex_executor，停用 luo_mcp 并重启 mcqq-bot 和 mcqq-llm-worker。

## 私聊主动开场

在 bridge.json 同目录的 data 下创建空文件 owner-proactive.enabled 启用，移除即可暂停。只针对已验证的主人和默认 Afterglow 档案。沿用同一 conversation_id，从原生画像获取时段权重和最近活动时间，调用 /v1/companion/proactive。每次用户发言后空闲至少一小时，结合历史时段及间隔画像安排下一次尝试。没有新回复时不追发。预定时间和领取状态保存在 owner-proactive.sqlite3。平台拒绝时不重复发送。回滚时先关闭开关，恢复 bot.py 并重启 mcqq-bot。群聊仍由独立 GroupAgent 处理。

服务器调查要求 Codex CLI 与同版本 codex-code-mode-host 同目录部署。临时快照包含主机负载、内存、磁盘、插件和日志文件元数据、匿名游戏统计与绑定关系，以及近期模型计量。只开放内存库的只读查询，不提供原始聊天、系统终端或数据库文件访问。

主人工作会话使用 Codex CLI 的 --approve-for-me。只在本轮临时工作区编辑文件，result.md 或 result.csv 的 UTF-8 正文随私信返回，最多 12000 字节。不会发布临时路径。群聊及次管不进入该入口。服务器 Shell 保持关闭，生产服务变更由总代确认。
