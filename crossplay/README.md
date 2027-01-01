# Crossplay · MasterGAL 跨端开发

从 [开发指南与能力矩阵](docs/ClientContent.md) 开始。服务端只安装 Spigot 插件。Java 玩家按自己的加载器选择一份 Master。玩法资源由服务器资源包提供，基岩版使用 Geyser 和 Floodgate。

- [Spigot 玩法示例](demo/README.md) · [月面与供氧](../spigotmod/dimensions/README.md) · [饮水](../spigotmod/GALThirst/README.md)
- [NeoForgeMaster](neoforge/README.md) · [ForgeMaster](../CONTRACT.md)

## 开发者文档

- [SpigotMaster](docs/SpigotMaster-GAL.md)
- [探险手册示例与开发步骤](demo/README.md) · [示例事件协议](demo/EVENTS.md)
- [BungeeMaster](docs/BungeeMaster-GAL.md)
- [FabricMaster](docs/FabricMaster-GAL.md)
- [VanillaMaster 原版 DLL 事件桥](vanilla/README.md)
- [ForgeMaster 版本与构建](../CONTRACT.md)
- [BedrockMaster](docs/BedrockPack.md)
- [界面映射与验收](docs/MenuMapping.md)
- [SpigotMaster 事件迁移矩阵](docs/EventCompatibility.md)

## 与当前拓扑的对应关系

| 位置 | 组件 | 用途 |
| --- | --- | --- |
| Java 客户端 | FabricMaster、ForgeMaster 或 NeoForgeMaster | 协商能力，与 Spigot 交换事件和请求 |
| BungeeCord | BungeeMaster | 路由 Fabric 请求与 Spigot 回包，使用 Floodgate 识别基岩玩家并映射表单 |
| Spigot | SpigotMaster | 读取当前玩家所在世界，提供后端表单接口 |
| Geyser-BungeeCord | BedrockMaster.mcpack | 玩家连接时下载，提供基岩表单按钮图标 |

可选的 `MasterGALMenus` 将通过代理确认身份的基岩玩家引导到 BedWars1058 的快捷购买、商品类别和 GadgetsMenu 主菜单表单。GadgetsMenu 的各分类、购买和神秘箱继续使用原生库存。管理员可按文件启用已审计的 ChestCommands 按钮菜单。Java 客户端（包括 Fabric）继续使用这些插件的库存菜单。业务插件仍可用 `showMenu` 提供专门设计的 Fabric Screen。

典型拓扑在 BungeeCord 代理开放 Java TCP 25565。基岩 26.60 起使用 NetherNet。采用 Geyser 内置信令时，基岩端口通常同时使用 TCP 和 UDP，默认端口为 19132。为大厅、生存等后端分别配置代理路由，同机后端可监听回环地址。Geyser 和 Floodgate 安装在代理层处理基岩身份和表单回调，可使用 `send-floodgate-data: false`。 [Geyser NetherNet 配置](https://geysermc.org/wiki/geyser/setup/)

## Fabric 构建与维护范围

FabricMaster、ForgeMaster、NeoForgeMaster 的重点维护版本为 **26.2、26.3、26.4 和 latest**。各加载器优先选择已适配版本，未来版本开放上限并尝试最近的适配器。游戏和加载器 API 发生变化时功能可能降级或无法加载，实际构建范围以各自版本表为准。

需要原生类型时，先由玩法插件声明，再用 `/masterregistry export` 导出。Java 客户端在启动前安装 `config/mastergal/registry.tsv`，基岩版由 BedrockMaster 构建资源与 Geyser 映射。详见[注册边界与预载步骤](docs/ClientContent.md#原生注册与预载)和[基岩版打包](docs/BedrockPack.md#从注册清单构建)。

26.x 是当前新增功能的维护线。1.21.x 和 Java 21 的 1.20.x 保留已有能力，后续只修兼容性问题。Java 17 的 1.20–1.20.4 作为 legacy 单独维护原始通道适配。各版本共用 GAL v1 通信协议，参与玩法仍由服务端业务插件决定。支持版本以 `fabric/versions.json` 和构建产物的版本索引为准。

## 构建与安装

下方 Gradle 命令只编译单版 Fabric 通信层。打包通用组件与生成可选 API 索引请按[完整构建说明](docs/ClientContent.md#构建与测试)。

从本目录使用 JDK 25、Gradle 9.8 和 Python 3 构建。服务端插件默认编译为 Java 8 字节码，可用 `-JavaRelease 25` 构建 Java 25 专用包。

```powershell
pwsh -File ./build-server.ps1 -Component SpigotMaster -SpigotJar /path/to/spigot-1.12.2.jar
pwsh -File ./build-server.ps1 -Component BungeeMaster -BungeeJar /path/to/BungeeCord.jar -FloodgateJar /path/to/floodgate-bungee.jar
pwsh -File ./build-server.ps1 -Component MasterGALMenus -SpigotJar /path/to/spigot-1.12.2.jar -BedWarsJar /path/to/bedwars.jar
gradle -p fabric -PminecraftTarget=latest build
gradle -p fabric -PminecraftTarget=26.4 build
gradle -p fabric -PminecraftTarget=26.3 build
gradle -p fabric -PminecraftTarget=26.2 build
python bedrock/build-pack.py
```

将路径替换为实际依赖文件的位置。Spigot 1.12.2 可用 Spigot BuildTools 构建。代理依赖使用 BungeeCord 和 Floodgate 的 BungeeCord 发行包。可通过 `-BedWarsJar` 传入兼容的 BedWars1058 21.11.2 JAR 来构建菜单适配器。已有开发服务器目录时可用 `-ServerRoot` 指定根目录。省略 `-Component` 时沿用原来的一次构建入口。Fabric 模块可从仓库根目录使用 `gradle -p crossplay/fabric` 调用。

源码和构建脚本保留在 `crossplay/`，现有 JAR 文件名、Bukkit/Bungee 加载名、Fabric 模组 ID、Java 包名、命令、协议通道和配置路径可继续使用。三个带连字符的名称用于文档、构建组件选项和产品展示。

- 表单部署使用配套的 BungeeMaster 0.3.6 与 SpigotMaster 0.4.9。
- `build/BungeeMaster-0.3.6.jar` 放到 `proxy/plugins/`。
- `build/SpigotMaster-0.4.9.jar` 放到需要接入的 Spigot 后端的 `plugins/`。
- 当本地 BedWars1058 21.11.2 构建依赖存在时，脚本也生成 `build/MasterGALMenus-0.4.3.jar`。它是可选适配器，不属于 MasterGAL 核心。
- `fabric/build/libs/FabricMaster-0.4.11-universal.jar` 与对应的 Fabric API 一起放到客户端 `mods/`。
- `build/BedrockMaster.mcpack` 放到 `proxy/plugins/Geyser-BungeeCord/packs/`。Geyser 会在基岩玩家连接时下发，更新资源包内容时提升清单版本。

## Spigot 与 Fabric 扩展 API

| 操作 | 用途 |
| --- | --- |
| `onEvent` 与 `sendEvent` | 单向通知，例如客户端 UI 操作、服务端状态变更 |
| `onRequest` 与 `request` | 带响应的调用，使用请求 ID 匹配回包 |
| `onReady`、`canRequest`、`canSendEvent` | 在连接建立时协商两端注册的能力 |

Spigot 插件在 `plugin.yml` 声明依赖 `SpigotMaster`，使用 `SpigotMaster#api()` 取得带当前 `Player` 的接口。Fabric Mod 依赖 `fabricmaster`，通过 `FabricMaster.api()` 取得带当前 `Minecraft` 的接口。双方在初始化时用自己的命名空间注册，例如 `myshop:catalog`。应用层自行定义消息内容和版本，由 Spigot 根据当前玩家校验业务动作。

`SpigotMaster#showMenu(Player, GalMenu, IntConsumer)` 是可选的服务端菜单入口。0.3.0 菜单能力使用既有 `GalApi` 事件信道协商，添加的动作名是 `mastergal:menu_open` 与 `mastergal:menu_result`，不会改变 `GalApi` 方法或现有数据包格式。FabricMaster 0.3.0 起显示带 1 至 16 个按钮的自定义 Screen；旧客户端不公布该动作。Floodgate 玩家走表单映射，按钮最多 16 个。既有库存适配器使用仅基岩的 `showBedrockMenu`。业务插件必须把回调当作操作意图，并重新查询当前状态和权限。

事件和请求处理在对应端的游戏线程。单条数据最多 8 KiB，待处理请求最多 32 个，超时或换服会结束原会话的待处理请求。在 Fabric 客户端可用 `/crossplayprobe` 测试客户端请求，`/crossplayevent` 测试双向事件，`/mastergalclient` 测试 Spigot 主动向客户端请求版本。

Carpet 类服务端功能、自定义方块和实体可以把状态与交互定义为协议消息，服务端行为由 Spigot 插件实现，Fabric Mod 实现客户端输入与渲染。局内语音可通过此 API 协商能力和会话，实时音频需要单独的传输通道。

## 基岩版表单和商店接口

基岩玩家可用代理命令 `/crossplay` 查询当前 Spigot 世界，也可用后端命令 `/mastergalform` 验证带资源包图标的表单。后者在玩家点击后由 Spigot 告知按钮编号。

商店插件可依赖 `SpigotMaster`，在主线程调用 `showBedrockForm(Player, BedrockForm, IntConsumer)`。`BedrockForm` 接收标题、正文和最多 16 个按钮，按钮可引用 Bedrock 资源包内的纹理路径。回调索引从 0 开始，也可能返回 `BedrockForm.CLOSED` 或 `BedrockForm.UNAVAILABLE`。返回 `false` 表示当前请求未发出。会话断开后表单作废；购买逻辑可在回调中使用原有商店的购买校验和扣款接口。

现有菜单的入口、保留的库存语义和真机验收步骤见 [界面映射与验收](docs/MenuMapping.md)。Geyser 可向表单提供资源包素材。参见 [Geyser 资源包](https://geysermc.org/wiki/geyser/packs/)和 [Floodgate 表单](https://geysermc.org/wiki/geyser/forms/)。


## ForgeMaster 1.7.10 适配

详见 [原生 1.7.10 加密接入与独立/通用包构建](forge/legacy17/README.md)。
