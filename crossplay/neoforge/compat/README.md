# NeoForge 1.21.11 基础通信适配

验证目标：Minecraft 1.21.11、NeoForge 21.11.49、Java 21。版本从 NeoForge 官方 Maven 的已发布元数据核对，依赖由 ModDev 2.0.148 / NeoForm 实际生成并编译。该适配仅维护 GAL 通信，不注册原生内容、SDK、菜单或 HUD 能力。

本目录的 JAR 是通用 Master 的合包输入，不是独立玩家模组。它不提供 `@Mod`、加载器 metadata 或额外发布入口。

## 主线接入

在现有客户端 Mod 的构造阶段，按 Minecraft 1.21.11 分支调用：

```java
Class.forName("top.luotiany1.mcqq.crossplay.neocompat.NeoForgeBasicBridge")
    .getMethod("initialize", net.neoforged.bus.api.IEventBus.class)
    .invoke(null, modBus);
```

也可直接 `new NeoForgeBasicBridge(modBus)`。两者只选一种，每个 JVM 仅初始化一次。不要先加载 26.x 的实现再调用本分支。

- `api()` 返回公共原身份 `top.luotiany1.mcqq.crossplay.GalApi<Minecraft>`。
- `events()` 返回公共原身份 `top.luotiany1.mcqq.crossplay.GalEventApi<Minecraft>`。
- `onSessionClosed(Consumer<Minecraft>)` 在已有 ready 会话断开、换连接、丢失通道或收到 RESET 时通知。API 注册和调用遵守现有公共 API 的客户端主线程契约。

主线需将兼容 JAR 内 `top/luotiany1/mcqq/crossplay/neocompat/**` 合入通用包，并保留根包 Java 8 的 `GalApi`、`GalEventApi`、`GalEventData`、`GalPacket` 等公共辅助类。本目录不重复打包这些公共类。四个内部协议实现从维护中的 common 源生成，改为隔离包，真实编译成 major 65，避免 26.x 内部类的较高 class 版本进入本分支。

外层 metadata 的 Minecraft 下限需允许 1.21.11（通用包可使用 `[1.21.11,)`），并允许对应 NeoForge 加载器；如声明 NeoForge 下限，本轮实际验证值为 21.11.49。这个下限不代表其它旧版本已经兼容。客户端限定和现有 Mod ID 沿用主线，不新增模组入口。当前目录没有改动外层 facade、metadata 或打包脚本。

## 通信与兼容档案

通道 `mcqq:gal` 是可选的双向 PLAY payload。codec 直接读写 GAL frame，无额外 VarInt 长度前缀；超出 `GalPacket.MAX_FRAME` 会拒绝。客户端处理器由真实 NeoForge 注册为 MAIN，接收后再次通过 `enqueueWork` 核对当前连接，所有聊天和会话操作都在客户端主线程执行。

客户端 tick 在远端通道广告存在时发起 HELLO，未就绪时每两秒重试；处理 WELCOME、事件、RPC、超时、连接更换和 RESET。`mastergal:client_info` 返回游戏版本；`mastergal:sdk_profile_v1` 返回 `neoforge|1.21.11|21.11.49|compatibility`，版本字段由实际运行环境读取。`mastergal:registry_v1` 回答 `compatibility`。`mastergal:notice` 显示聊天通知。不声明原生注册、内容加载或菜单渲染能力，也不解释远端可执行代码。

## 构建和 CPU 回归

从仓库根目录，使用现有 Gradle 9.8.0 和本机 JDK：

```powershell
$env:JAVA_HOME = 'C:/Program Files/Java/jdk-25'
& 'C:/Users/jingy/.gradle/wrapper/dists/gradle-9.8.0-bin/3m7h6ceboy5k31n8kzwzuxssm/gradle-9.8.0/bin/gradle.bat' -p crossplay/neoforge/compat --offline jar protocolCheck registrationCheck
```

初次获取依赖需要网络；本轮使用机器已配置的代理，只通过命令参数传入，没有修改全局网络配置。Java 编译使用 Java 21 toolchain 和 `--release 21`，两个 JavaExec 回归也锁定 Java 21。公共 API 编译依赖为主线已生成的 `crossplay/forge/build/libs/ForgeMaster-1.0.0-universal.jar`，不把整个通用包打进兼容 JAR。

产物：`build/libs/NeoForgeMaster-basic-1.21.11-1.0.0.jar`。13 个 class 全为 major 65，均在隔离包内；根公共 API 及其协议辅助类核对为 major 52。

- `protocolCheck`：HELLO/WELCOME、公共 API 身份、兼容档案、非法查询拒绝、双向事件/RPC、公共结构事件 API、RESET 取消待处理 RPC、重连、断开、非法及超大 frame。
- `registrationCheck`：直接调用产品注册方法及 NeoForge 21.11.49 的真实 `RegisterPayloadHandlersEvent` / `RegisterClientPayloadHandlersEvent`，核对实际 `NetworkRegistry` 中的可选双向 PLAY 注册、两个方向处理器、主线程包装、注册 codec、Bukkit 原始字节往返和大小边界。没有使用这些 API 的替身。

本轮没有启动游戏或服务器、修改玩家实例、占用 GPU，也没有提交。真实 NeoForge 客户端加载、Via 进服和实际后端换服仍待主线联调；CPU 注册及协议回归不代替这些验收。1.21.1 和 1.20.6 尚未实现或验证。
