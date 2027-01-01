# SpigotMaster 开发者文档

[通用客户端能力、示例与构建](../docs/ClientContent.md)

参阅 [SpigotMaster 事件迁移矩阵](EventCompatibility.md) 了解三段地址和结构化事件入口。

0.4.18 增加 VanillaMaster 的 `vanilla` SDK 身份识别。原版事件桥沿用现有事件/RPC 和 BungeeMaster 0.3.9 转发，无须附加服务端桥插件。基础事件不依赖 `client-sdk.enabled`；启用该选项后可通过 `/mastergalsdk` 查看原版 profile。菜单、目录、显示程序等能力仍按实际动作协商，原版桥不会自动获得 Mod 的渲染能力。

## 适用版本

本文对应 **SpigotMaster 0.4.9**。后端已用 Spigot **1.12.2** 和 **26.2** 完成 Java 协议往返测试。JAR 使用 Java 8 字节码，运行时仍须符合所选 Spigot 核心的要求，测试中分别使用了 Java 8 和 Java 25。Fabric 提供多版本单 JAR 和 **26.2、26.3、26.4 和 latest** 专用构建，接入旧后端时仍需能转换对应 Minecraft 协议的 Via 组件。Bedrock 表单经 BungeeMaster **0.3.6**、Geyser 和 Floodgate 转接，实机按钮验收仍待完成。代理每次进服或换服都重新确认基岩表单能力。

## 安装与编译依赖

将 `SpigotMaster-0.4.9.jar` 放入每个需要接入的后端 `plugins/`。业务插件编译时依赖发行 JAR，运行时由 Bukkit 加载已安装的插件，避免把 MasterGAL 打进业务插件 JAR。

```groovy
dependencies {
    compileOnly files('libs/SpigotMaster-0.4.9.jar')
}
```

在业务插件的 `plugin.yml` 声明 `depend: [SpigotMaster]`。Gradle 片段只配置 MasterGAL，项目原有的 Spigot API 依赖仍用于编译 Bukkit 类型。如果同一业务 JAR 要覆盖 1.12.2，业务代码和依赖也需要兼容 Java 8 与该版本 Bukkit。

## Java API

`top.luotiany1.mcqq.crossplay.SpigotMaster#api()` 返回 `GalApi<Player>`。从业务插件的 `onEnable()` 注册能力。调用、注册和业务处理都应在 Bukkit 主线程上完成。

| 方法 | 行为 |
| --- | --- |
| `onEvent(String, BiConsumer<Player, byte[]>)` | 注册单向事件。回调获得当前连接对应的 Bukkit 玩家及数据 |
| `onRequest(String, BiFunction<Player, byte[], byte[]>)` | 注册同步请求。返回字节数组作为回包，空数组表示成功且正文为空，返回 `null` 表示拒绝。处理器异常也会产生失败回包 |
| `onReady(Consumer<Player>)` | 新会话完成能力交换时回调。通常会在首次接入和切到本后端后各触发一次 |
| `canSendEvent(Player, String)`、`canRequest(Player, String)` | 检查该玩家当前会话是否公布了对应接收能力 |
| `sendEvent(Player, String, byte[])` | 对端公布对应能力时发出事件。返回 `false` 表示当前会话无法发出，`true` 只表示已提交传输 |
| `request(Player, String, byte[])` | 返回 `CompletableFuture<byte[]>`。对端拒绝、能力不可用、传输失败、待处理数达到上限、超时或会话结束时以异常完成 |

服务端额外提供 `showMenu(Player, GalMenu, IntConsumer)`：1 至 16 个有标签按钮，结果回调与表单一样从 0 开始，另有 `GalMenu.CLOSED` 和 `GalMenu.UNAVAILABLE`。最新版 FabricMaster 通过可选能力 `mastergal:menu_open` 显示 Minecraft 原生 Screen，再以 `mastergal:menu_result` 回传按钮序号。已确认 Floodgate 身份的玩家可以接收表单。无法派发时同步返回 `false`，原入口可继续开启库存。

既有库存适配器调用 `supportsBedrockForms(Player)` 和 `showBedrockMenu(Player, GalMenu, IntConsumer)`，确保 Java 客户端直接走库存。表单选择由当前后端待处理表单 ID 和按钮范围匹配，随后消费该次回调。关闭属于取消。离开后端、换世界或成功打开其他库存后，旧回调作废。点击时由业务插件再次确认开放权限、当前菜单及交易条件。

使用自己的命名空间，例如 `examplegal:catalog`。动作名最长 80 个 ASCII 字符，完整格式为 `[a-z0-9_.-]+:[a-z0-9_./-]+`。每个端点最多 64 个不同动作名。同名动作可以分别注册事件和请求，同类处理器重复注册会抛出异常。当前版本暂无公开注销或向现有会话主动刷新能力的接口，建议在初始化阶段完成注册。

每条消息的业务正文最多 8 KiB，每个会话最多 32 个待完成请求。请求时限为 5 秒，由服务端定时检查，因此失败回调可稍晚执行。需要正文为空时传 `new byte[0]`。使用 `whenComplete` 等非阻塞回调，避免在游戏线程上调用 `get()` 或 `join()`。请求处理器适合快速操作。耗时业务可以先回任务编号，异步处理后再通过事件发送结果，发消息及修改 Bukkit 状态前切回主线程。

## 注册表命令

`/masterregistry [export|proxy|control|digest|scope|client <player>]` 需要 `mastergal.status`。玩家执行 `scope` 时，代理依次返回当前后端和全群注册清单的 SHA-256。参见[声明与客户端预载](ClientContent.md#原生注册与预载)。

| 参数 | 返回内容 | 调用者 |
| --- | --- | --- |
| 无 | 当前后端的条目数和 SHA-256，玩家另见自己的客户端摘要或 unavailable | 玩家、控制台 |
| `export` | 异步导出当前快照至 `plugins/SpigotMaster/registry.tsv`，原子替换旧文件 | 玩家、控制台 |
| `proxy` | 代理版本、当前后端、在线数和代理清单摘要 | 玩家 |
| `control` | 代理侧 C++ Master 控制服务状态 | 玩家 |
| `digest` | 代理合并清单的 SHA-256 | 玩家 |

后三项通过当前玩家连接查询 BungeeMaster。导出文件只写入本后端，不会自动覆盖代理或玩家配置。

## 示例插件

[探险手册示例](../demo/README.md) 可构建为完整插件，演示 GAL 菜单、基岩表单、原版界面及双向事件和请求。 [示例事件协议](../demo/EVENTS.md)

以下示例与 [Fabric 示例](FabricMaster-GAL.md#示例-mod) 配对。Fabric 查询目录并接收通知，Spigot 也会主动查询 Fabric 模组状态。

```yaml
name: ExampleGalCatalog
version: 1.0.0
main: top.luotiany1.examplegal.ExampleGalCatalog
depend: [SpigotMaster]
commands:
  galcatalog:
    description: 打开基岩版示例目录
```

```java
package top.luotiany1.examplegal;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import top.luotiany1.mcqq.crossplay.BedrockForm;
import top.luotiany1.mcqq.crossplay.GalApi;
import top.luotiany1.mcqq.crossplay.SpigotMaster;

public final class ExampleGalCatalog extends JavaPlugin {
    private static final byte[] EMPTY = new byte[0];
    private SpigotMaster bridge;

    @Override
    public void onEnable() {
        bridge = (SpigotMaster) getServer().getPluginManager().getPlugin("SpigotMaster");
        GalApi<Player> api = bridge.api();
        api.onRequest("examplegal:catalog", (player, payload) -> {
            if (payload.length != 0) {
                return null;
            }
            return "羊毛\n玻璃".getBytes(StandardCharsets.UTF_8);
        });
        api.onReady(player -> {
            api.sendEvent(player, "examplegal:notice", "目录可用".getBytes(StandardCharsets.UTF_8));
            if (api.canRequest(player, "examplegal:client_status")) {
                api.request(player, "examplegal:client_status", EMPTY).whenComplete((bytes, failure) -> {
                    if (failure == null) {
                        getLogger().info(player.getName() + " 客户端状态 "
                                + new String(bytes, StandardCharsets.UTF_8));
                    }
                });
            }
        });
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            return false;
        }
        Player player = (Player) sender;
        BedrockForm form = new BedrockForm("示例目录", "选择要查看的材料", Arrays.asList(
                new BedrockForm.Button("羊毛", "textures/ui/mastergal/probe.png"),
                new BedrockForm.Button("玻璃")));
        if (!bridge.showBedrockForm(player, form, index -> {
            if (index >= 0) {
                player.sendMessage("已选择 " + form.buttons.get(index).label);
            } else if (index == BedrockForm.UNAVAILABLE) {
                player.sendMessage("当前无法显示基岩版目录");
            }
        })) {
            player.sendMessage("当前连接无法发出新表单");
        }
        return true;
    }
}
```

## 基岩表单与回调

`boolean showBedrockForm(Player, BedrockForm, IntConsumer)` 需要在 Bukkit 主线程调用。表单有标题、正文和 1 至 16 个按钮。标题和按钮标题最多 128 个 Java 字符单位，正文最多 2048。可选图标路径最多 149 个字符，使用资源包中的 `textures/…`，目录及文件名仅使用小写 ASCII 字母、数字、下划线、连字符，可带 `.png` 后缀。填写图标时应同时交付资源包。

| 结果 | 含义 |
| --- | --- |
| 方法返回 `false` | 表单未发出，例如玩家离线、通道不可用或已有待处理表单。此时不会调用回调 |
| 方法返回 `true` | 已尝试向代理发出。代理仍需识别基岩会话并交付表单 |
| 回调值 `0` 至按钮数减一 | 玩家选择了对应位置的按钮。顺序与构造表单时传入的列表一致 |
| `BedrockForm.CLOSED`（`-1`） | 玩家关闭，或代理收到无效选择 |
| `BedrockForm.UNAVAILABLE`（`-2`） | 代理无法投递，玩家是 Java 版，或 1200 服务器 tick 后仍无结果 |

玩家离开当前后端或插件停用时，挂起表单会被清理，业务代码不能依赖必有回调。商店可在回调里根据原菜单映射找商品，并用当前价格、余额、库存、权限重新校验后再提交购买。按钮索引和客户端数据只表示玩家的操作意图。

用 `/mastergalclient` 验证 Spigot 向 Fabric 主动发请求，用 `/mastergalform` 验证 Spigot 发出的基岩表单。相关文档可参阅 [代理路由](BungeeMaster-GAL.md)、[Fabric 开发接入](FabricMaster-GAL.md) 和 [资源包制作](BedrockPack.md)。接口定义见 [GalApi.java](../common/src/main/java/top/luotiany1/mcqq/crossplay/GalApi.java)。


## 按连接选择界面

在 Bukkit 主线程调用 `isClientReady(player)` 可查询 GAL 会话是否已完成握手。发送某项业务事件前，仍通过 `api().canSendEvent(player, action)` 检查对端公布的具体能力。注册接收动作应在业务插件启用时完成。原版玩家用 Bukkit 现有事件和界面完成交互。

服务端玩法插件持有物品、配方、界面状态及资源包配置。Master 的客户端适配只提供可复用的任务和能力，按加载器调用 Fabric API、Forge API 或 NeoForge API。可选集成如 JEI 按客户端实际能力启用。新增 HUD、物品目录或 JEI 功能时，应由玩法插件发送数据，并由通用客户端处理器执行。玩法专用处理器、贴图和规则属于玩法工程。

`showMenu(player, menu, onResult, nativeMenu)` 在增强界面无法派发时同步打开调用方的原版界面。派发成功后由 `onResult` 接收选择或关闭结果。业务插件应在两条路径调用同一套任务、商店或机器逻辑。

例如，一个任务插件可以让两个界面共用领取入口。

```java
GalMenu menu = new GalMenu("每日任务", "完成任务后领取奖励",
        Collections.singletonList(new GalMenu.Button("领取奖励")));
Runnable claim = () -> claimReward(player);
gal.showMenu(player, menu, index -> {
    if (index == 0) {
        claim.run();
    }
}, () -> openTaskInventory(player, claim));
```

`claimReward` 在 Bukkit 主线程重新检查是否完成任务以及是否已领取。

## 构建与控制服

使用 JDK 25 构建。服务端构建脚本的 `-JavaRelease 8` 生成 Java 8 字节码，`-JavaRelease 25` 生成带 `-java25` 文件名的 Java 25 字节码。每个 Bukkit 或 Bungee 进程只安装其中一份，并使用该核心要求的 Java。Java 字节码兼容范围与游戏协议覆盖范围需要分别验证。

`python crossplay/fabric/build-universal.py --gradle <Gradle 9.8 可执行路径> --sdk-adapter <26.2 SDK JAR> <26.3 SDK JAR> <26.4 SDK JAR> <26.4.1 SDK JAR>` 生成一份 Fabric JAR。启动时选取当前游戏的适配器。Fabric Loader 和适配游戏版本的 Fabric API 由客户端提供。26.4 正式版使用正式依赖构建的独立适配器。26.2、26.3、26.4 和 latest 的专用 JAR 可用 Gradle 的 `-PminecraftTarget` 各自构建。

SpigotMaster 和 BungeeMaster 各自的 `config.yml` 支持 `master.enabled` 和 `master.port`。启用后，有 `mastergal.status` 权限的管理员可执行 `/mastergalstatus`，通过回环地址查询 C++ Master 的 `/readyz`。真实实例的端口以部署为准。代理控制台运行命令检查代理端，Bukkit 控制台运行命令检查游戏端。

面向运营的下一步是在 C++ Master 保存按玩家 UUID 标识的处罚状态和变更记录。代理负责接入、在线路由和跨服状态，Bukkit 在各后端执行禁言等游戏内规则。全服禁言需要覆盖 Bukkit 聊天、代理频道以及启用的外部转发。处罚应在换服和重连后重新生效，解除、到期与执行结果均由控制服追踪。目前只接入就绪检查，尚未实现注册、处罚下发或聊天拦截。
## 资源包工作台

在 Gal SMP 开发区双击「资源包管理.bat」，也可运行 `python -X utf8 crossplay/tools/pack_studio.py`。需要 Python 3.10+ 和 Tk、LuoMaster 的 Release 构建，以及菜单、斗地主、饮水、星系与基础素材包。工作台按开发区目录结构查找这些文件，私有素材由部署者提供。

可在开发区的 `resource-pack-sources/modern-input.json` 中用 `dimensions` 指定相对 `spigotmod` 的星系 Java 包路径，用 `registries` 数组指定相对开发区根目录的各后端 `registry.tsv` 文件。预览和生成现代包时，对这些清单逐项检查物品定义、方块默认状态、静态模型继承和自定义贴图路径。实体渲染和运行时交互需另行实测。旧配置未指定清单时跳过检查。

1. 选择全部、经典或现代 Java，添加 ZIP。资源放入 assets/，授权说明可放入 licenses/。系统统一生成包元数据，忽略扩展自己的 pack.mcmeta 和 pack.png。
2. 点击「检查并预览」。相同路径会显示冲突双方。选中扩展可调整投放范围、停用或移除。插件自动登记的包可停用，原文件保留。
3. 点击「生成开发服清单」保存列表。代理启动时读取清单，更新后重启开发代理并重新连接。命令行可用 --preview 或 --build。
4. 在配有发布助手的开发区，「发布到正式服」会先重新生成本地清单，再启动完整发布流程，包含其他待发布的受管插件。发布前检查变更和在线人数。

### 插件登记与请求

在 plugin.yml 声明依赖 SpigotMaster。在开发服把 ZIP 存入当前插件的数据目录，再登记供工作台扫描。登记会执行文件复制，避免在玩家事件或循环任务里调用。正式服自行登记的文件不会回传开发区。

```java
SpigotMaster master = (SpigotMaster) getServer().getPluginManager().getPlugin("SpigotMaster");
// 捕获或抛出 IOException。范围值可选 all、classic、modern。
master.registerResourcePack(this, new java.io.File(getDataFolder(), "items.zip"), "modern");
// 需要时在主线程请求当前已发布的合并包。通常登录时已自动请求。
master.requestResourcePack(player);
```

LuoMaster 在发布机校验两份 ZIP、内容和 SHA-1，输出索引。BungeeMaster 按客户端协议分配，776 及以上接收现代包，连接内切服去重。Java 1.21.6 及以上首次进服显示原版确认弹窗，旧版使用聊天按钮。玩家可选择从服务器下载或自行加载，不操作时不下发。选择下载后 SpigotMaster 下发请求并回传状态。玩家可在模组菜单重试或执行 /galpack，冷却 10 秒。基岩版沿用 Geyser 的 mcpack 分发。保持子服原版资源包字段为空。

### 菜单与测试权限

普通玩家默认有 galhub.open、galhub.switch 和 mastergal.pack。大厅在 GALHub/config.yml 配置 lobby-no-hunger 为 true。饮水的 /thirst refill 需要 galthirst.refill。星系开发期仅向测试人员授予 shenggala.dimensions.use，直达、领取测试物品及矿区传送还需要 shenggala.dimensions.admin。不要向默认组授予这些测试权限。
