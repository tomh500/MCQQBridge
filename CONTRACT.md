# ForgeMaster 接入契约

[跨端 SDK、能力表与回退](crossplay/docs/ClientContent.md)。重点维护版本为 **26.2、26.3、26.4、26.4.1**，均支持状态行与 /galcontent 浏览器。旧版本的联调记录仅描述原有通信测试。

## 安装与 API

- 通用包位于 `crossplay/forge/build/libs/ForgeMaster-0.3.10-universal.jar`。实际目标见下表。
- 模组 ID 为 `forgemaster`。旧版依赖模组声明 `required-after:forgemaster@[0.3.1,)`。现代 Forge 在 `mods.toml` 声明 `modId="forgemaster"`、`mandatory=true`、`versionRange="[0.3.1,)"`、`ordering="AFTER"`、`side="CLIENT"`。
- 入口为 `top.luotiany1.mcqq.crossplay.ForgeMaster`。`api()` 提供 `GalApi<Minecraft>`，`events()` 提供 `GalEventApi<Minecraft>`，`onSessionClosed(Consumer<Minecraft>)` 通知其他模组清理旧会话。客户端初始化阶段注册请求、事件和 `onReady` 回调。游戏状态与 API 均在客户端线程访问。
- 1.12.2 的 MCP 开发包为 `crossplay/forge/build/libs/ForgeMaster-0.3.10-dev.jar`。现代 Forge 可用 `compileOnly files(...)` 引用通用包。发行时安装独立的 ForgeMaster 客户端依赖。

| Minecraft | Forge 构建 | Java | 安装包 |
| --- | --- | --- | --- |
| 1.8 | 11.14.4.1577 | 8 | 通用包 |
| 1.8.8 | 11.15.0.1655 | 8 | 通用包 |
| 1.8.9 | 11.15.1.2318 | 8 | 通用包 |
| 1.12.2 | 14.23.5.2860 | 8 | 通用包 |
| 1.16.5 | 36.2.42 | 8 | 通用包，GAL 通信 |
| 1.20.1 | 47.4.29 | 17 | 通用包，GAL 通信 |
| 1.21.11 | 61.2.5 | 21 | 通用包 |
| 26.1 | 62.0.9 | 25 | 通用包 |
| 26.1.1 | 63.0.2 | 25 | 通用包 |
| 26.1.2 | 64.1.6 | 25 | 通用包 |
| 26.2 | 65.1.6 | 25 | 通用包 |
| 26.3 | 66.1.9 | 25 | 通用包 |
| 26.4 | 67.0.6 | 25 | 通用包 |
| 26.4.1 | 68.0.2 | 25 | 通用包 |

26.2 起可在启动时读取本机 `config/mastergal/registry.tsv`，注册方块及其物品、普通物品和物品展示实体类型。注册成功后通过 `mastergal:registry_v1` 返回清单摘要。更早版本保留通信能力。后续版本默认尝试最新适配器，需逐版验证加载器兼容性。

可选 JVM 参数 `-Dmaster.registry.sha256=<64 位小写十六进制摘要>` 启用分页同步。请先通过可信渠道确认摘要。客户端校验格式和 SHA-256 后才会创建清单，不覆盖已有文件。重启游戏后生效。服务器资源包提供模型与贴图。

客户端沿 `mcqq:gal` 收发 GAL v1 帧，`mcqq:crossplay` 为兼容世界查询。代理继续沿 `mcqq:galbus`、`mcqq:crossbus` 与 Spigot 通信。1.16.5 提供 GAL 请求、事件和会话 API。收到 WELCOME 后业务方可以发送已公布的动作。换服 RESET、撤销通道和断线会清理旧会话。重新协商后从 `onReady` 同步状态。

## 本地构建

从仓库根目录运行。旧版步骤使用 JDK 8。

```powershell
crossplay/forge/gradlew.bat -p crossplay/forge build
foreach ($target in '1.8', '1.8.8', '1.8.9') {
    crossplay/forge/legacy18/gradlew.bat -p crossplay/forge/legacy18 "-PminecraftTarget=$target" setupCIWorkspace build
    if ($LASTEXITCODE) { throw "Build failed for $target" }
}
```

现代适配和单包打包使用 JDK 25。

```powershell
foreach ($target in '1.16.5', '1.20.1') {
    crossplay/forge/modern/gradlew.bat -p crossplay/forge/modern "-PminecraftTarget=$target" renameJar
    if ($LASTEXITCODE) { throw "Build failed for $target" }
}
foreach ($target in '1.21.11', '26.1', '26.1.1', '26.1.2', '26.2', '26.3', '26.4', '26.4.1') {
    crossplay/forge/modern/gradlew.bat -p crossplay/forge/modern "-PminecraftTarget=$target" jar
    if ($LASTEXITCODE) { throw "Build failed for $target" }
}
javac --release 8 -d crossplay/forge/build/routing-test crossplay/forge/modern/src/routing/java/top/luotiany1/mcqq/crossplay/GalGeneration.java crossplay/forge/tools/GenerationTest.java
if ($LASTEXITCODE) { throw "Routing test compilation failed" }
java -cp crossplay/forge/build/routing-test top.luotiany1.mcqq.crossplay.GenerationTest
if ($LASTEXITCODE) { throw "Routing test failed" }
python crossplay/forge/build-universal.py
```

合包要求已声明的 26.x 适配字节码一致，并检查所有类在 Java 8 的字节码版本内，以便旧版 FML 扫描。三个 1.8 系列目标共用源代码，各自根据游戏和 Forge 接口构建，运行时由 FML 的 Minecraft 版本选择适配。1.12.2 使用 ForgeGradle 3.0.197，1.8 系列使用 ForgeGradle 2.1，现代 Forge 使用 ForgeGradle 7.0.41。Forge 36.2.42 和 47.4.29 的发行适配使用 SRG，61.2.5 及表中 26.x 使用 Mojang 名。

## 本地验收

- 1.16.5 使用 Forge 36.2.42 和 Java 8，经本地 BungeeCord 与 ViaVersion 连入两个 Spigot 1.12.2 后端。双向请求、原始和结构化事件、换服取消挂起请求及重新握手均通过，换服后客户端日志无 Forge 过滤器重复注册错误。
- 1.8、1.8.8、1.8.9、1.20.1、1.21.11、26.1、26.1.1 和 26.1.2 已在表中对应 Forge 和 Java 上完成客户端启动验证。
- 1.12.2、26.2 和 26.3 使用同版本的双 Spigot 后端，经本地 BungeeCord 复测请求、原始事件、结构化事件和换服后的 RESET。挂起请求取消，客户端在新后端重新协商。1.12.2 也验证了菜单第二个按钮回传。
- 1.8、1.8.8、1.8.9 都使用通用 JAR 通过本地 BungeeCord 和 ViaVersion、ViaBackwards、ViaRewind 连入两个 Spigot 1.12.2 后端。验证了双向请求、事件、挂起请求取消和换服重新握手。
- 26.2、26.3 与 Forge 版 QQ 图片 Mod 同时加载。Java 8、17、21、25 均通过共享 GAL 会话和菜单编解码测试。
- 当前覆盖限于上表。26.4 使用 Forge 67.0.6 构建；新增适配尚未完成真实客户端进服验收。1.20.1 配的是 Forge GAL 通信适配，其进服链路仍待实测。

## 维护范围

重点维护 **26.2、26.3、26.4、26.4.1**。1.12.2 保持兼容。其他版本优先验证通信、能力协商及 RESET。NeoForge 的注册和连接阶段 API 由 NeoForgeMaster 适配，共用清单和 GAL 协议。
