# MCQQBridge 插件开发指南

插件 API 1 使用 Python 3.11 及以上版本。群命令处理器接收公开的 `PluginContext`，可以读取命令事件、查询 Master 和游戏服，以及通过 QQ 桥提交有权限的玩家指令。QQ 官方机器人可以通过 WebSocket Gateway 接收事件。连接、鉴权、消息去重、回复格式和发送由 QQ 桥维护。

## 写一个群命令

把以下两个文件放在安装配置旁的 `plugins/network_players/` 下。

**plugin.yml**

```yaml
api_version: 1
id: network_players
version: "1.0.0"
entrypoint: main.py
permissions: [master.players.read]
commands:
  - name: 全网人数
    handler: online
    category: entertainment
    schedule: always
    argument: text
```

**main.py**

```python
from mcqq.plugin_api import PluginContext


async def online(ctx: PluginContext) -> str:
    status = await ctx.master_players()
    if status.online is None:
        return "全网在线人数暂时不可用。"
    return f"在线 {status.online}/{status.capacity} 人，共 {status.proxy_count} 个代理。"
```

管理员在 `settings.yml` 中登记目录并授予能力。相对路径以配置文件所在目录为准。重启机器人后，在开放命令的群发送 `/全网人数`。

```yaml
plugins:
  network_players:
    path: plugins/network_players
    enabled: true
    permissions: [master.players.read]
```

每个插件目录有一份 `plugin.yml`，可以声明多个命令。命令名称不含斜线和空白，保留命令和重复名称会被拒绝。处理器必须用 `async def`，返回字符串、PNG 字节或 `None`。`argument: mention` 会把已验证的目标成员标识传入 `ctx.event.argument`。`ctx.event` 还提供事件 ID、群 ID、发起者 ID、命令名和北京时间。`ctx.config` 来自清单与安装配置的 `settings` 合并。

## 能力与权限

| 能力 | 方法 | 请求边界 |
| --- | --- | --- |
| `bridge.actor_role.read` | `await ctx.actor_role()` | 查询本次 QQ 事件发起者在 QQ 桥中的角色。 |
| `master.players.read` | `await ctx.master_players()` | 读取 Master 汇总的在线人数、容量和代理数。代理数据不完整时，人数和容量为 `None`。 |
| `minecraft.status.read` | `await ctx.minecraft_status()` | 通过现有 QQ 桥状态接口查询已登记游戏服，沿用群权限和查询限流。 |
| `minecraft.player_command.submit` | `await ctx.player_command(target, command)` | 以发起者绑定的玩家身份向一个已登记目标提交指令。QQ 桥校验账号、目标、权限和事件幂等。 |

插件获得的能力同时取决于清单声明和管理员授予的权限。Python 插件在机器人进程中运行，安装者需要信任插件代码。声明式能力约束 SDK 调用，Python 进程内代码仍具备所在进程的文件和网络权限。

Master 维护、控制台指令和任意插件信道写入暂未开放。首版的游戏通信复用 BungeeCord 和 Spigot 已部署的状态与玩家指令协议。后续双向自定义事件应单独定义信道、消息版本、允许的来源和目标、超时及一次性请求 ID。

## 扩展方向

群命令是首个稳定入口。群消息、私聊、游戏事件、定时任务和插件间请求可以沿用同一份清单，并分别声明事件订阅和权限。新事件类型需要明确消息来源、重复交付语义、回复约束和插件并发限制。

Python 负责首版进程内 SDK，可以直接复用现有异步和 Bot 生命周期。Lua 可以在独立执行器里通过受限 RPC 复用相同的事件与能力模型。C++ 可以编译成独立插件进程，通过同一套版本化 RPC 接口开发。执行器进程与主程序分开后，插件语言可以由清单声明，核心 SDK 无需新增一套耦合 Python 内部对象的接口。

现有 `群友情报` 的清单位于 `mcqq/plugins/manifests/member_intel/plugin.yml`，继续使用原有配额、排队提示和 PNG 回覆。
