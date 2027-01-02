# Fabric 1.19.4 基础 GAL 通信

验证目标为 Minecraft 1.19.4、Fabric API 0.87.2+1.19.4、Fabric Loader 0.20.1、Java 17。Fabric API 版本从官方 Maven 元数据核对，Loader 从官方 `meta.fabricmc.net` 的 1.19.4 loader 列表核对。使用现有 Loom 1.19.7 的 remap 插件与官方 Mojang mappings，真实编译并重映射为 intermediary；没有修改 class major。

本目录只维护 GAL 基础通信，不提供原生内容、SDK、菜单或 HUD 功能。产物是主线通用包的合包输入，不是另一个玩家安装入口。本目录不修改主线源码、metadata 或打包脚本。

## 接入接口

入口是 `top.luotiany1.mcqq.crossplay.fabriccompat.FabricClientBasic1194`，实现 `ClientModInitializer`。主线 1.19.4 分支可静态调用或反射调用 `initialize()`，它会创建实例并调用 `onInitializeClient()`；也可将这个类选为客户端 initializer。两个入口只用一个，不重复初始化。

```java
Class.forName("top.luotiany1.mcqq.crossplay.fabriccompat.FabricClientBasic1194")
    .getMethod("initialize").invoke(null);
```

- `api()` 返回原公共身份 `top.luotiany1.mcqq.crossplay.GalApi<Minecraft>`。
- `events()` 返回原公共身份 `top.luotiany1.mcqq.crossplay.GalEventApi<Minecraft>`。
- `onSessionClosed(Consumer<Minecraft>)` 注册 ready 会话关闭通知。所有公共 API 注册与调用仍遵守客户端主线程契约。

合包使用 `build/libs/FabricMaster-basic-1.19.4-1.0.0.jar` 中的 `top/luotiany1/mcqq/crossplay/fabriccompat/**`。根包 Java 8 `GalApi`、`GalEventApi`、`GalEventData`、`GalPacket` 等公共类由主线保留；兼容包不重复打包它们。四个内部协议源从 common 生成并改为隔离包，避免引用主线高版本内部实现。

外层 Minecraft 版本范围需允许 1.19.4，基础引导也须允许 Java 17 后再选择具体版本实现。玩家实例须安装匹配 1.19.4 的 Fabric API；本产物没有捆绑整个 API。实际 API 自身 metadata 要求 `fabricloader >=0.14.21`、`java >=17`、`minecraft >=1.19.4- <1.19.5-`。本轮测试 Loader 为 0.20.1，未对更早 Loader 作运行验证；不需要把主线其它已验证版本的 Loader 下限一律提高到 0.20.1。

## 传输与兼容档案

使用 Fabric API 旧 raw-channel 的 `mcqq:gal` 全局接收器，立即复制收到的 `FriendlyByteBuf`，再提交到客户端线程，核对当前连接及连接仍有效后处理。发送同样限定在客户端线程。payload 直接包含 GAL frame，没有额外 VarInt 长度前缀；双向都限制 frame 上限。

tick 根据真实通道广告发起 HELLO，未 ready 时每两秒重试，处理 WELCOME、事件、RPC、超时及 RESET。JOIN、DISCONNECT、连接更换和通道消失关闭旧会话。`mastergal:client_info` 回答实际 Minecraft 版本；`mastergal:sdk_profile_v1` 回答 `fabric|1.19.4|0.20.1|compatibility`（两个版本字段在运行时读取）；`mastergal:registry_v1` 回答 `compatibility`。`mastergal:notice` 显示聊天通知。不执行远端代码，不注册内容或渲染能力。

## 构建与受控测试

从仓库根目录，使用现有 Gradle 9.8.0：

```powershell
$env:JAVA_HOME = 'C:/Program Files/Java/jdk-25'
& 'C:/Users/jingy/.gradle/wrapper/dists/gradle-9.8.0-bin/3m7h6ceboy5k31n8kzwzuxssm/gradle-9.8.0/bin/gradle.bat' -p crossplay/fabric/compat --offline remapJar protocolCheck transportCheck
```

Gradle 自身可使用 JDK 25，实际编译及两个 JavaExec 测试锁定 Java 17 toolchain，使用 `--release 17`。初次获取依赖需要网络；本轮仅用命令参数引用现有本机代理，未修改全局网络设置。公共 API 的 compileOnly/test 依赖是主线已有 `crossplay/forge/build/libs/ForgeMaster-1.0.0-universal.jar`。

- `protocolCheck`：HELLO/WELCOME、原公共 API 身份、compatibility 档案、非法查询拒绝、双向事件/RPC、公共结构事件/函数 API、RESET 取消待处理 RPC、重新协商、断开、非法及超大 frame。
- `transportCheck`：在普通 Java 17 测试 JVM 中调用真实产品初始化器与 Fabric API 注册全局 receiver；核对原公共 API 身份、真实 `FriendlyByteBuf` 原始字节往返、无额外长度前缀、双向大小限制、重复初始化拒绝及测试 receiver 清理。没有启动客户端，也没有用替身 API 冒充注册成功。
- remap 产物 13 个 class 均为 major 61；manifest 声明 `Fabric-Mapping-Namespace: intermediary`，主入口真实引用 `net/minecraft/class_310` 等 intermediary 类，已无 named Minecraft 类引用。公共 API 不重复打包。

本轮未启动游戏或服务器、修改玩家实例、占用 GPU 或提交。实际 Fabric 客户端加载、Via 进服、后台换服仍待主线联调；受控注册测试不代表这些实机步骤已通过。范围只覆盖 1.19.4，不声明 1.14–1.19 的其它版本。
