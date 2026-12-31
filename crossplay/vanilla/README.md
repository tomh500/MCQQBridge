# VanillaMaster 0.1.0

原版 Windows x64 客户端的 DLL 事件桥，目标为 Java Edition 26.2、26.3、26.4、26.4.1，使用 Java 25。无需 Fabric、Forge 或 NeoForge。

C++ DLL 通过 JVM JVMTI 在启动时加载，经 JNI 调用 Java Class-File API，为客户端 tick、自定义数据包 codec 和接收入口添加钩子。复用 SpigotMaster 的 `mcqq:gal`、能力协商、结构化事件及 RPC，不改变服务端协议。服务器只能发送数据，入口类由本机 JVM 参数指定。

这是启动时 DLL 接入；不附加已运行的游戏进程。DLL 和 Java 桥必须放在同一目录，保留文件名：

```text
VanillaMaster-0.1.0.dll
VanillaMaster-0.1.0.jar
```

在原版实例的 JVM 参数中添加（路径按实际位置填写）：

```text
"-agentpath:C:\MC\VanillaMaster-0.1.0\VanillaMaster-0.1.0.dll"
-Dvanillamaster.entrypoint=top.luotiany1.example.ClientEvents
```

将自己的事件类 JAR 加入同一实例的 Java classpath。入口只加载本机类，不接收服务器下发代码。只安装 DLL/桥 JAR 而未配置入口时，客户端仍能协商和响应 `mastergal:client_info`，但没有自定义游戏事件处理器。不要和其他 Master 客户端重复安装。

快速试用可将入口参数换成下面这一行，使用桥 JAR 内置的示例。它在聊天栏显示握手成功、SpigotMaster 通知和现有探险手册示例的状态/附近签到事件：

```text
-Dvanillamaster.entrypoint=top.luotiany1.mcqq.crossplay.VanillaExample
```

## 简单事件接口

```java
package top.luotiany1.example;

import java.util.Map;
import top.luotiany1.mcqq.crossplay.VanillaMaster;

public final class ClientEvents {
    public static void initialize() {
        VanillaMaster.listenForEvent("demo", "game", "PlayerReady", data -> {
            System.out.println("服务端游戏事件：" + data);
            VanillaMaster.notifyToServer("demo", "game", "Ack", Map.of("ok", true));
        });
        VanillaMaster.listenForFunction("demo", "game", "ClientStatus",
                args -> Map.of("ready", true));
    }
}
```

在 `initialize()` 中一次注册所有处理器，入口与回调都在游戏主线程执行。处理器不要阻塞主线程。`notifyToServer()` 返回 `CompletableFuture<Boolean>`：对端未声明事件时为 `false`；`callFunction()` 返回 `CompletableFuture<Map<String,Object>>`，支持超时、对端错误和会话关闭失败。调用接口会转交游戏主线程，并在调用时复制数据。

已有二进制 GAL 动作使用 `listenForEvent("mastergal:notice", bytes -> ...)` 和 `notifyToServer("namespace:action", bytes)`。`onReady(() -> ...)` 在每次会话握手成功时触发；可在这里开始发送请求。

服务端对应调用示例（`master` 为现有 `SpigotMasterGAL` 实例）：

```java
master.listenForEvent("demo", "game", "Ack", (player, data) -> {
    // 根据玩家对象与服务端游戏状态处理确认。
});
// 玩家已完成 GAL 握手后调用：
master.notifyToClient(player, "demo", "game", "PlayerReady", Map.of("name", player.getName()));
```

服务端使用现有 SpigotMaster `GalEventApi`，注册 `Ack`、发送 `PlayerReady`，三段名称及大小写保持一致。示例参见 [事件示例](../demo/EVENTS.md)。这是订阅服务器明确转发的游戏事件，不会自动转发全部 Bukkit 事件；权限及游戏规则继续由服务器检查。

## 构建与验证

安装 Java 25 JDK、CMake、Visual Studio C++ x64 工具，准备本地原版客户端 JAR 和启动器 libraries：

```powershell
./build.ps1 -MinecraftJar C:/cache/26.2/minecraft-client.jar -Libraries C:/MC/libraries
./test.ps1 -MinecraftCache C:/cache -Libraries C:/MC/libraries
```

测试缓存目录下分别提供 `26.2/minecraft-client.jar` 等四个版本。默认使用本机 Fabric Loom 客户端缓存、相邻的 `mojang_minecraft_info.json` 和对应 Gradle 依赖缓存；也可通过 `-Libraries` 指定启动器依赖目录。客户端 JAR 旁必须有 `mojang_minecraft_info.json` 或同名 `.json` 版本清单，用于准确选择各版本依赖。运行不需要 Fabric。产物在 `build/VanillaMaster-0.1.0`。

自动测试不启动游戏或服务器：验证四版本三个注入入口的字节码，实际以 `-agentpath` 加载 DLL，测试消息 codec、帧长限制、原版其他频道回退，以及双向结构化事件、RPC、重置和再次握手。真实客户端连接现有开发服、切服、断线和重连仍须单独验证。

0.1.0 本机记录：26.2、26.3、26.4、26.4.1 均通过上述离线回归，包含游戏阶段与配置阶段完整自定义包编码/解码、客户端频道注册。尚未完成真实玩家进服验收，也未部署到现有客户端或正式服。

只提供事件和请求响应能力；没有声明自定义菜单渲染、Fabric 原生注册、JEI 或其他加载器能力。原版服务器和未安装 SpigotMaster 的服务器不会建立事件会话。重连会清除旧会话，上一连接排队中的事件不会进入新连接。
