# BungeeMaster 开发者文档

## 适用版本

本文对应 **BungeeMaster 0.3.9**，目标平台为 **BungeeCord**。发行 JAR 使用 Java 8 字节码，代理进程须满足其 BungeeCord、Floodgate 和 Geyser 构建各自的 Java 下限。本地测试使用 Java 25、支持 Minecraft Java 26.2 和 26.3 协议的 BungeeCord、**Floodgate 2.2.5-SNAPSHOT（b141-81b65cc）** 和 **Geyser-BungeeCord 2.12.1-b1281**。这是已核对的部署组合，以上构建号不代表最低版本要求。测试后端为 Spigot 1.12.2、26.2。其他代理实现需单独适配。

把 `BungeeMaster-0.3.9.jar` 和 Floodgate 的 BungeeCord 版安装到代理的 `plugins/`。插件硬依赖 Floodgate。基岩入口另需 Geyser-BungeeCord，将 Geyser 的 Java 端鉴权模式设为 `floodgate`，后端安装 [SpigotMaster](SpigotMaster-GAL.md)。现有 Geyser 构建的配置项为 `java.auth-type`。MasterGAL 在代理查询基岩身份和发送表单，因此可以保持代理 Floodgate 的 `send-floodgate-data: false`。代理在初次连接和切换后端后向当前后端发送已确认的表单能力，配套的 SpigotMaster 0.4.16 使用该能力路由按钮菜单。

## 扩展点与 API 边界

BungeeMaster 负责会话路由。业务事件、请求处理器和结果回调在 [Spigot API](SpigotMaster-GAL.md) 与 [Fabric API](FabricMaster-GAL.md) 上注册。代理组件没有对外的业务注册方法或会话监听 SDK。代理插件若依赖它的加载顺序，可以在自己的 `bungee.yml` 中声明 `depends: [BungeeMaster]`。需要在代理直接制作独立的基岩界面时，可以依赖 `floodgate`，使用 Floodgate 的公开 API。

| 入口或回调 | 挂载位置和行为 |
| --- | --- |
| `PluginMessageEvent` | BungeeMaster 消费自己登记的通道，检查发出方向和当前后端连接，再转发或处理。其他代理插件应为自己的消息使用独立通道 |
| `ServerSwitchEvent` | 清除旧后端会话，向已协商的 Fabric 客户端发 RESET。新后端经过能力交换后才收到业务消息 |
| `PlayerDisconnectEvent` | 清理该玩家的路由和挂起诊断请求 |
| Floodgate 表单有效回调 | 读取 `clickedButtonId()`，有效索引回到发起表单的 Spigot 会话 |
| Floodgate 表单关闭或无效回调 | 把 `BedrockForm.CLOSED` 传回发起方；无法交付时回传 `BedrockForm.UNAVAILABLE` |

代理上的独立表单使用 `FloodgateApi.getInstance().isFloodgatePlayer(uuid)` 识别玩家，使用 `sendForm(uuid, builder)` 投递。Cumulus 的 `validResultHandler(...)` 接收有效响应，`closedOrInvalidResultHandler(...)` 接收关闭或无效结果。代理直接发出的表单，其回调也由代理插件直接处理。需要 Spigot 校验购买等业务时，由 Spigot 调用 `showBedrockForm(...)`，MasterGAL 会将结果送回对应后端。[Floodgate 表单 API](https://geysermc.org/wiki/geyser/forms/)

## 代理清单

后端名最长 64 个字符，可用英文字母、数字、下划线和连字符。从 0.3.7 起，也可用点分隔非空片段，例如 `survival.2`。不符合格式的后端会跳过清单聚合。

BungeeMaster 在启动时读取 `plugins/BungeeMaster/registry.tsv` 和 `plugins/BungeeMaster/backends/<后端名>/registry.tsv`，同 ID 的类型和载体必须一致。出现冲突时检查代理日志，修正后重启。代理通过 `mcqq:proxy` 响应[后端诊断命令](SpigotMaster-GAL.md#注册表命令)，消息处理使用内存快照。多服合并摘要可以与单服导出不同。代理不改写游戏注册表数字 ID。

0.3.9 起，可在代理插件的 `config.yml` 中启用 `registry.serve-union`，默认关闭。启用后，客户端主动请求的 `mastergal:registry_page_v1` 由代理响应。当前后端须已配置清单并支持该通道。每条玩家连接最多请求 68 次，切换后端不重置。聚合失败或当前后端缺少清单时请求失败。

启用前确认合并清单可供所有相关玩家读取。客户端启动参数 `-Dmaster.registry.sha256=<合并摘要>` 必须使用代理日志里的全群摘要。首次下载后重启游戏生效，已有清单不会被自动覆盖。关闭此选项时仍由各后端提供本服清单。

## 消息通道与会话

| 通道 | 链路 | 用途 |
| --- | --- | --- |
| `mcqq:gal` | Fabric ↔ BungeeCord | MasterGAL 0.2.0 的通用能力交换、事件、请求和结果 |
| `mcqq:galbus` | BungeeCord ↔ 当前 Spigot | 与 Fabric 侧相同的通用帧，沿该玩家当前的后端连接收发 |
| `mcqq:galform` | Spigot ↔ BungeeCord | 发送表单描述、回传按钮索引或失败状态 |
| `mcqq:crossplay`、`mcqq:crossbus` | 对应的客户端和后端旧通道 | 保留世界查询诊断路径 |

Fabric、Forge、NeoForge 或已接入 VanillaMaster 事件桥的原版客户端发 HELLO 公布可接收的动作，代理将其转发给当前后端。Spigot 发 WELCOME 公布自己的接收能力。之后，同一玩家当前连接上的事件、请求和响应才能通过。代理不会将旧后端的回包发给已经切服的玩家。Java 客户端无法借由后端专用通道进入该后端的请求处理器。业务授权、数据格式、幂等性和限流仍由实际处理动作的业务插件负责。BungeeMaster 0.3.9 不检查 SDK loader 名称，原版事件桥沿用现有路由，无须单独的代理协议或插件。

### 调试协议帧

通用帧当前协议版本为 1。帧依次包含 1 字节版本、1 字节类型、4 字节大端请求 ID、1 字节动作名长度、ASCII 动作名和正文。类型依次为 `HELLO (0)`、`WELCOME (1)`、`RESET (2)`、`EVENT (3)`、`REQUEST (4)`、`RESPONSE (5)`、`ERROR (6)`。HELLO 和 WELCOME 正文先写 1 字节能力数，再重复写能力标志、1 字节名称长度和动作名。能力标志为 1 表示可接收事件，2 表示可接收请求，3 表示都支持。请求和响应使用相同的非零 ID 及动作名，事件 ID 为 0。该格式适合排查日志或协议抓包，业务插件采用两端公开回调以减少对代理内部格式的依赖。[GalPacket.java](../common/src/main/java/top/luotiany1/mcqq/crossplay/GalPacket.java)

## 验收与排查

- 确认代理启动日志中 Geyser、Floodgate 和 BungeeMaster 已加载。只用 Java 端进行开发时，BungeeMaster 依然要求代理安装 Floodgate。
- 用 Fabric 的 `/crossplayevent` 与后端的 `/mastergalclient` 验证双向事件和请求。换服时分别确认新旧后端是否安装对应业务插件，并在新后端等待重新协商。
- 基岩玩家执行 `/crossplay` 会打开世界查询表单。用 `/mastergalform` 验证 Spigot 到代理再到客户端的表单路径及回调。分别检查资源包读取、传输连接和游戏内的表单点击。基岩 26.60 起需要 NetherNet，Geyser 的基岩监听地址应按 NetherNet 网络要求配置。 [Geyser NetherNet 排查](https://geysermc.org/blog/preparing-for-nethernet/)
- 只在部分后端失败时，检查当前路由、ViaVersion/ViaBackwards 的版本链和目标后端注册的能力。资源包放置位置及图标路径见 [BedrockMaster](BedrockPack.md)。


## 换服和 C++ 控制服

Bungee 负责当前后端的路由。换服先发 GAL RESET，并为发生重新配置的现代客户端重新声明 GAL 通道。后端和客户端继续使用原有 GAL v1 帧及能力协商。Floodgate 表单仍走代理自己的路径。

可在插件 `config.yml` 设置 `master.enabled` 和 `master.port`，从代理控制台用 `/mastergalstatus` 验证本机 C++ Master 的就绪状态。运营指令和处罚状态由 C++ Master 持有时，代理应负责玩家归属的查询以及代理侧动作，游戏内执行由 Bukkit 后端完成。目前只接入就绪查询。
