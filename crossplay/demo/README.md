# 探险手册示例

[通用客户端能力、示例与构建](../docs/ClientContent.md)

`GALExpeditionDemo` 是面向 Spigot 插件作者的完整示例。它把签到规则、权限和世界状态留在服务端。一个签到操作可以从 GAL 菜单、基岩表单、原版库存或可选客户端事件发起，最终调用同一个 Bukkit 方法。示例只在本次服务端进程中保存每名玩家在各世界的签到状态。

## 依赖与安装

需要 SpigotMaster 0.4.9。使用代理时同时需要 BungeeMaster 0.3.6。基岩界面需要代理已有的 Geyser 和 Floodgate。把示例和 SpigotMaster 放在同一个后端的 `plugins/`，完整重启该后端。

从仓库根目录用 JDK 25 编译。示例使用 Java 8 字节码，并以 Spigot 1.12.2 的 Bukkit API 为编译基线。现代 Spigot 使用服务器所需的 Java 运行时。

```powershell
./crossplay/demo/build.ps1 -SpigotJar C:/server/core/spigot-1.12.2.jar -MasterJar crossplay/build/SpigotMaster-0.4.9.jar -Jdk "C:/Program Files/Java/jdk-25"
```

输出为 `crossplay/demo/build/GALExpeditionDemo-1.1.1.jar`。在自己的 Gradle 插件项目里，可将发行版 JAR 配置为 `compileOnly files('libs/SpigotMaster-0.4.9.jar')`，并在 `plugin.yml` 声明 `depend: [SpigotMaster]`。Bukkit 在运行时负责加载依赖。

## 基岩资源附加包

探险手册的基岩资源包内有两个 16 × 16 像素图标。签到按钮引用罗盘 `textures/ui/gal_expedition/check_in.png`，查看通信能力按钮引用信号图 `textures/ui/gal_expedition/connection.png`。按钮路径由 Spigot 的 `GalMenu.Button` 配置，BungeeMaster 把它们传给 Floodgate 表单。 [表单图片路径](https://geysermc.org/wiki/geyser/forms/#simpleform)

在仓库根目录生成附加包。

```powershell
python crossplay/demo/bedrock/build-pack.py
```

将 `crossplay/demo/build/GALExpeditionGuide-Bedrock-1.0.0.mcpack` 放到代理的 `proxy/plugins/Geyser-BungeeCord/packs/`，保留 `.mcpack` 后缀，然后重启代理或重载 Geyser。基岩玩家断开并重新连接时由 Geyser 下发资源包，玩家可直接使用原版基岩客户端，无需手动导入。在本拓扑的 Geyser 配置中，`gameplay.force-resource-packs: true` 要求客户端接受资源包后进入。改图时保留清单 UUID，并同时提升清单的 `header.version` 和 `modules[0].version`。 [Geyser 资源包安装及下发](https://geysermc.org/wiki/geyser/packs/)

该附加包是 Bedrock 资源包，签到、权限和状态变更都在 Spigot 执行。Geyser 代理的资源包下发支持纹理等客户端素材，基岩行为包和脚本需要能运行这些内容的基岩服务端。 [Geyser 对行为包和附加包的支持范围](https://geysermc.org/wiki/geyser/packs/#common-questions)

## 游戏内体验

输入 `/galdemo` 打开探险手册，选择签到或查看通信能力。命令和客户端事件都要求 `galdemo.use`，示例默认授予玩家。输入 `/galdemo inspect` 可直接查看会话状态，并对支持的客户端发起版本查询。

| 玩家端 | `/galdemo` 界面 | 浏览与签到 |
| --- | --- | --- |
| 广告 `mastergal:menu_open` 的 FabricMaster 或 ForgeMaster | GAL 菜单 | 内置菜单回传按钮序号 |
| 已被代理确认的 Geyser/Floodgate 玩家 | 带自定义图标的基岩表单 | 由 BungeeMaster 将表单结果路由到后端 |
| 原版 Java 或仅支持 GAL 通信的 NeoForgeMaster 0.1.0 | Bukkit 库存界面 | 用原版库存选项完成同一操作 |

输入 `/galdemo inspect` 时，接收端有 `mastergal:client_info` 能力才会收到版本请求。这个版本是客户端报告值，适合诊断。可选扩展客户端可以同时订阅签到状态和附近玩家的签到消息，也能主动发起签到和状态查询。界面会根据客户端公布的能力打开。扩展事件需要客户端事先注册相应处理器。 [事件表与载荷约定](EVENTS.md)

## API 与开发步骤

1. 在业务插件 `onEnable()` 取得 Bukkit 已加载的 `SpigotMaster`，调用 `api()` 获取 `GalApi<Player>`。
2. 用独立命名空间登记请求和事件。把授权绑定到回调的 `Player`，检查当前连接、权限和世界。签到示例还用当前世界 UUID 校验客户端提交的数据。
3. 在 `onReady` 同步新会话所需的状态。可以用 `isClientReady` 显示诊断状态，用 `canSendEvent` 和 `canRequest` 检查具体能力。
4. 准备 `GalMenu` 描述与 Bukkit 界面回退；把两种界面的按钮索引映射到同一个业务方法。对于有价交易，在服务器保存一次性请求标识，并在提交时检查价格、库存、余额及当前操作。
5. 用 `whenComplete` 处理请求结果。Bukkit 主线程继续执行游戏逻辑。应用执行异步工作时，在读取或修改 Bukkit 状态前切回主线程。
6. 按游戏内流程验收原版回退、增强界面、直接命令和切换服务器。替换注册动作的插件时完整重启，当前 GAL 公共 API 没有注销已注册处理器的能力。

| API | 输入与返回 |
| --- | --- |
| `SpigotMaster#api()` | 返回 `GalApi<Player>` |
| `GalApi#onReady` | 能力握手完成回调，每次后端连接都可能触发 |
| `GalApi#onEvent`、`sendEvent` | 自定义动作和字节载荷。返回 `true` 表示传输已提交 |
| `GalApi#onRequest`、`request` | 双向请求。处理器返回空数组表示成功且无正文，返回 `null` 表示拒绝。请求接收者可公布其支持的动作。请求失败会以异常完成返回的 `CompletableFuture` |
| `GalApi#canSendEvent`、`canRequest` | 查询当前对端公布的指定能力 |
| `SpigotMaster#listenForEvent` | 注册三段式结构化事件，回调参数为 `Player` 与 `Map<String, Object>` |
| `SpigotMaster#notifyToClient` | 向单名玩家发送结构化事件，返回是否提交 |
| `SpigotMaster#notifyToMultiClients` | 批量发送，按玩家去重，返回提交数量 |
| `SpigotMaster#notifyToClientsNearby` | 发给同世界指定半径内且公布接收能力的玩家，可排除一人，返回提交数量 |
| `SpigotMaster#showMenu` | 1 至 16 个按钮，回调为从零开始的序号。使用带 `Runnable` 的重载时，增强界面无法派发就立即运行原版打开逻辑 |
| `SpigotMaster#supportsBedrockForms`、`showBedrockForm` | 按代理确认的连接类型派发表单。可为按钮引用基岩资源包图标 |

`GalMenu.CLOSED`（`-1`）表示关闭，`GalMenu.UNAVAILABLE`（`-2`）表示不可用或超时。换世界、断开、切服或被其他界面替换时，核心可能直接清理待处理菜单。业务不能依赖关闭回调来恢复资源或解锁交易。应用内会话随连接建立和结束，状态应随需要重新查询。每个协议会话最多 32 个待处理请求，默认超时为 5 秒并定期检查。单条载荷最多 8 KiB，端点最多登记 64 个不同动作。

与核心 API 和传输相关的源码见 [SpigotMaster](../spigot/src/main/java/top/luotiany1/mcqq/crossplay/SpigotMaster.java)、[GalApi](../common/src/main/java/top/luotiany1/mcqq/crossplay/GalApi.java) 和 [GalEventApi](../common/src/main/java/top/luotiany1/mcqq/crossplay/GalEventApi.java)。 [SpigotMaster API 完整说明](../docs/SpigotMaster-GAL.md) · [BungeeMaster 路由](../docs/BungeeMaster-GAL.md)

## 验收流程

1.1.2 增加仅管理员默认可用的 `/galdemo overlay`（权限 `galdemo.overlay`）。启用 SpigotMaster 的 `client-sdk.enabled` 与 `dynamic-extensions` 后，进服会提供一份 class 显示声明，允许后显示持续刷新的“原版事件”进度。使用命令发送一份 JSON 业务界面，点击“确认回传”后，服务端校验玩家连接、权限、界面 ID 与 30 秒有效期，并记录 `OVERLAY_BUTTON_OK`。此演示复用 `GalPrograms.registerBatch/update` 与 `galclient:overlay_v1` / `overlay_result_v1`，用于现有开发服联调。

1. 使用未安装 Master 的 Java 客户端输入 `/galdemo`，检查 Bukkit 界面。点击指南第一格后收到世界签到确认，重复操作只提示已签到。
2. 使用支持 GAL 菜单的客户端输入同一个命令，验证相同功能的原生菜单。输入 `/galdemo inspect`，确认显示就绪及客户端报告版本。
3. 以基岩客户端连接带 Floodgate 的代理，接受连接时下发的资源包。运行 `/galdemo`，确认签到按钮显示罗盘、查看通信能力按钮显示信号图。分别点击按钮，验证签到结果和诊断文本。关闭表单后可再次打开指南。
4. 使用已经注册扩展事件的客户端，验证查看状态、合法签到、错误世界拒绝，以及附近同世界玩家收到的签到通知。切到另一后端，重新检查会话和该后端对应的签到状态。
