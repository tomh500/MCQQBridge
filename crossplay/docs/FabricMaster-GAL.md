# FabricMaster 开发者文档

[通用客户端能力、示例与构建](../docs/ClientContent.md)

参阅 [SpigotMaster 事件迁移矩阵](EventCompatibility.md) 了解三段地址和结构化事件入口。

## 适用版本

安装 `FabricMaster-0.4.11-universal.jar` 和与 Minecraft 版本匹配的 Fabric API。模组 ID 为 `fabricmaster`。单 JAR 内含按精确游戏版本加载的适配器，完整构建矩阵见 [versions.json](../fabric/versions.json)。也可分别构建 26.2、26.3、26.4 和 latest 专用 JAR。一次只安装一份。

| 维护范围 | Java | 用途 |
| --- | --- | --- |
| **26.2、26.3、26.4 和 latest（重点维护）** | 25 | 优先维护和验收 |
| 26.1、26.1.1、26.1.2 | 25 | 仅已有适配能力 |
| 1.20.5、1.20.6 和 1.21.x | 21 | 保持已有能力，只修兼容性问题 |
| 1.20–1.20.4 | 17 | Legacy，单独维护原始插件消息通道 |
| 26.4 RC1 | 25 | 保留预览适配器；26.4 正式版使用独立构建 |

通用包要求 Fabric Loader 0.20.0 或更新版本。按对应游戏版本安装 Fabric API，其 Networking、Client Command 和 Lifecycle Events 模块为运行依赖。构建使用 JDK 25、Gradle 9.8 和 Loom 1.19.7。

从 0.3.0 起，客户端也支持 MasterGAL 服务端菜单动作：服务器最多传 16 个按钮，Mod 绘制为原生 Screen，再只回传按钮序号。界面允许在游戏窗口本地绘制，服务端仍需把选择映射到自己的权限、价格、库存与对局校验。客户端处理 Screen 的绘制、输入、关闭和会话清理。BedWars1058 与 ChestCommands 的 Java 入口继续使用插件库存。该动作继续复用 BungeeMaster 0.2.0 引入的通用事件转发。

FabricMaster 0.4.11 的 `latest` 编译目标是 26.4.1。通用包与最新 SDK 使用 `>=26.4.1`，保留旧版本精确匹配。更新的游戏版本尝试最新适配器并跳过未经验证的剑防御混入。离线测试覆盖 27.1 路由选择，游戏内兼容性需另测。旧 ID `fabricmastergal` 作为别名保留，通用包保留旧 Java API 入口。

原生注册适用于 26.2、26.3、26.4、26.4.1。启动前按[预载步骤](ClientContent.md#原生注册与预载)安装清单。

## 把 FabricMaster 加入你的 Mod

1. 在客户端 `mods/` 安装与游戏版本匹配的 FabricMaster JAR 和 Fabric API。
2. 把同一个 MasterGAL JAR 加入开发项目的 Gradle 依赖。使用面向 Minecraft 26.x 的 Fabric Loom 项目时，可以用 `implementation files(...)`。把 MasterGAL 作为外部依赖发给用户，避免用 `include` 或 Shadow 将它装入你的 Mod。
3. 你的 `fabric.mod.json` 声明 `"environment": "client"`，注册你的 `client` 入口，并加入 `"fabricmaster": ">=0.4.11"` 到 `depends`。服务端的对应业务插件通过 [SpigotMaster](SpigotMaster-GAL.md) 接入。

```groovy
dependencies {
implementation files('libs/FabricMaster-0.4.11+26.3.jar')
}
```

## 客户端 API 与回调

`top.luotiany1.mcqq.crossplay.FabricMaster.api()` 返回 `GalApi<Minecraft>`。这里的 `Minecraft` 是当前客户端实例，当前后端由 MasterGAL 会话确定。请在 `ClientModInitializer#onInitializeClient()` 注册动作，在客户端游戏线程调用接口。

| 方法 | 用法 |
| --- | --- |
| `onEvent(String, BiConsumer<Minecraft, byte[]>)` | 接收 Spigot 发送的单向通知，可以更新当前客户端控件或状态 |
| `onRequest(String, BiFunction<Minecraft, byte[], byte[]>)` | 处理 Spigot 主动发出的请求。立即返回字节数组，空数组表示成功且无正文，`null` 表示拒绝 |
| `onReady(Consumer<Minecraft>)` | 在新会话交换能力后初始化界面或请求快照。每次重连和换服按新会话处理，可重复执行 |
| `canSendEvent(Minecraft, String)`、`canRequest(Minecraft, String)` | 检查当前后端是否公布对应能力，用于控制按钮或提示 |
| `sendEvent(Minecraft, String, byte[])` | 发送动作。返回 `true` 表示提交传输，`false` 表示没有公布对应能力 |
| `request(Minecraft, String, byte[])` | 异步获得回包。用 `whenComplete` 处理失败；不要在客户端线程上阻塞等待 |

动作名最长 80 个 ASCII 字符，使用 `命名空间:动作`，格式为 `[a-z0-9_.-]+:[a-z0-9_./-]+`。每端最多 64 个不同动作名，单条正文最多 8 KiB，每个会话最多 32 个待完成请求。超时阈值为 5 秒，实际由游戏 tick 检查。断开和换服会使旧请求异常结束；需要显示的界面状态应随连接失效清理，并在新会话准备好后重新请求。客户端处理器或完成回调应尽快返回。如果在其他线程对 Future 注册异步后续操作，访问游戏对象前用 `client.execute(...)` 切回客户端线程。

## 示例 Mod

以下代码与 [Spigot 示例](SpigotMaster-GAL.md#示例插件) 配对。将 `top.luotiany1.examplegal.ExampleGalClient` 写入你的 `fabric.mod.json` 的 `entrypoints.client`。

```java
package top.luotiany1.examplegal;

import java.nio.charset.StandardCharsets;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import top.luotiany1.mcqq.crossplay.FabricMaster;
import top.luotiany1.mcqq.crossplay.GalApi;

public final class ExampleGalClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        GalApi<Minecraft> api = FabricMaster.api();
        api.onEvent("examplegal:notice", (client, payload) ->
                message(client, new String(payload, StandardCharsets.UTF_8)));
        api.onRequest("examplegal:client_status", (client, payload) ->
                payload.length == 0 ? "ready".getBytes(StandardCharsets.UTF_8) : null);
        api.onReady(client -> {
            if (api.canRequest(client, "examplegal:catalog")) {
                api.request(client, "examplegal:catalog", new byte[0]).whenComplete((data, failure) -> {
                    if (failure != null) {
                        message(client, "目录暂不可用");
                    } else {
                        String catalog = new String(data, StandardCharsets.UTF_8);
                        message(client, "可查看 " + catalog.replace('\n', '、'));
                    }
                });
            }
        });
    }

    private static void message(Minecraft client, String text) {
        if (client.player != null) {
            client.player.sendSystemMessage(Component.literal(text));
        }
    }
}
```

## 验收与排查

- `/crossplayevent` 会发出客户端事件，并展示 Spigot 返回的事件。它能验证通用事件通道。
- `/mastergalclient` 由 Spigot 主动请求 Fabric 返回游戏版本，用于验证反向请求及回包。
- `/crossplayprobe` 查询当前世界。它在通用请求可用时优先使用通用 API，必要时使用旧版探测通道。因此，单独此命令成功不足以验证业务能力已经交换。
- 业务按钮不可用时，先检查正确的客户端构建，再检查 Mod 是否在初始化阶段注册了动作、玩家当前后端是否安装对应业务插件，以及动作名和方向是否相同。换服后重新等待 `onReady`。

API 定义可参阅 [GalApi.java](../common/src/main/java/top/luotiany1/mcqq/crossplay/GalApi.java)，代理的通道和会话约束见 [BungeeMaster](BungeeMaster-GAL.md)。
