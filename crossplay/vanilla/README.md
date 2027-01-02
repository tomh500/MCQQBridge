# VanillaMaster 0.4.3：Java 游戏内界面与事件桥

默认使用 Java 游戏内 Screen 绘制受限 JSON 界面、授权提示和按钮；状态进度条经游戏 HUD 提取阶段绘制，不自动夺取鼠标。支持 `text`、`button`、`progress`，按游戏 GUI 大小缩放。未知控件会拒绝并记录。`VanillaMaster.openDisplay()` 可由本地入口打开当前显示和权限按钮。Escape 关闭当前面板，直到新面板 ID 出现才再次自动打开。原业务 UI 的 TTL、旧会话隔离和按钮回传协议保持一致。

现代适配器要求 Java 25。26.2、26.3、26.4、26.4.1 已通过真实客户端类的编译/变换及协议测试；26.4 的 Screen 和 HUD API 签名变化单独兼容。26.4 之后没有版本上限，尝试最近现代适配器，类布局不匹配则标记失败。未来版本没有实机验证。

原版 1.12.2 使用独立 Java 8 adapter，由本地 MCP snapshot_20171003-1.12 编译，再将自有 class 重映射到真实原版混淆名。钩子覆盖 bib（tick/关闭）、brz（自定义数据包）、biq（HUD）以及聊天图片准备、预览和输入；使用实际 GuiScreen/GuiButton 实现界面，GAL 事件/RPC、显示授权和会话重置复用公共协议。启动及 Attach 前核对原版客户端官方 SHA1 `0f275bc1547d01fa5f56ba34bdc87d981ee12daf`，不把游戏配置名称误当版本。修改过的客户端、Forge、OptiFine 等不在此适配器范围。

## 显式 Java 启动

JAR 同时提供 Main-Class、Premain-Class 和 Agent-Class，使用 JVM 标准 `-javaagent`。基础 Java UI 与 GAL 通信不依赖原生 DLL；内嵌的语音、图片及 1.12.2 原始输入模块通过 JNI 加载。现有启动器可在其完整游戏启动命令中增加：

双击 JAR 或无参数运行会打开 Swing 启动器，启动器本体运行在 Java 25。它列出同用户、主类为 Minecraft 的 JVM；列表刷新不建立 Attach 连接。用户明确选择并点击接入后，根据真实客户端 JAR 选择 Java 8 / Java 25 adapter 并校验目标 Java 版本，再加载本项目 agent；界面等待游戏线程的 `ready` 确认。无法发现目标时也可使用“显式启动”页，逐行填写现有启动器的完整参数，1.12.2 选择 Java 8 可执行文件。

```text
-javaagent:C:/path/VanillaMaster-0.4.3.jar=java
```

也可以复用命令行入口。Java 路径、classpath、游戏目录、资源、原生库路径和账号参数由已有启动器提供；本工具不下载游戏或获取账号。

```text
java -jar VanillaMaster-0.4.3.jar --help
java -jar VanillaMaster-0.4.3.jar launch <java.exe> <完整游戏classpath> [JVM参数] -- [游戏参数]
```

`VanillaLauncher.command(java, agent, jvmArguments, classpath, gameArguments)` 返回保留参数边界的不可变命令列表，供 CrossplayMaster 等 Java 启动器直接复用。启动参数可能含登录令牌，因此不打印命令或账号参数。启动进程、加载 agent 和游戏线程报告 `vanillamaster.status=ready` 是三个不同阶段，启动器不得仅凭进程启动成功宣称接入成功。

`VanillaLauncher.routedCommand(...)` 按真实 classpath 自动选择适配器。现代启动器 JAR 将 Java 8 agent 内嵌为 `META-INF/vanillamaster/java8.jar`；选中 1.12.2 时才提取到当前用户 LocalAppData/VanillaMaster/0.4.3/java8/下按 SHA256 分目录的缓存，复用前逐字节摘要核对。CrossplayMaster 只需嵌入最终现代 JAR 即包含双版本路由；无需额外分发 Java 8 JAR。直接给 Java 8 的 `-javaagent` 必须使用独立 `VanillaMaster-0.4.3-java8.jar`，不能使用 Java 25 外层 JAR。

## 保留 C++ 模式

原有 Windows x64 NinaUI EXE、JVMTI DLL 和 C++ Overlay 管道仍保留。默认接入后使用 Java UI。玩家明确选择旧渲染器时，在游戏 JVM 中设置 `-Dvanillamaster.ui=cpp` 并使用对应 DLL 的 `-agentpath` 或既有显式客户端选择/标准 Attach 流程。Java agent 固定使用 Java UI。Attach 禁用或动态 agent 被 JVM 拒绝时不绕过。

C++ 模式通过 `\\.\pipe\GalClient-<游戏PID>` 使用现有 GalClient，语音登录流程仍在 GalClient 内完成；管道只允许当前用户，消息上限 16 KiB。未接入事件桥的原版连接继续使用服务端兼容入口。GalClient 源码不属于本目录，本次未修改。

## API 与能力边界

继续复用 SpigotMaster / BungeeMaster 现有事件协议，保留 `listenForEvent`、`notifyToServer`、`listenForFunction`、`callFunction`、`onReady`。本地入口注册及处理器运行在游戏线程。GalTrust、GalDisplayClass、GalProgram 仅提取受限显示声明，授权、仅本次、记住、拒绝和撤销沿用 `config/mastergal-display.properties`。

当前 JAR 已内嵌 Windows x64 的 `GalVoice-0.3.4.dll` 和 `MCQQImages-1.2.5.dll`；Java 8 agent 还内嵌 `MCRawInput-0.3.2.dll`。语音使用 JNI 设备与处理能力，图片使用 JNI 解码配合 Java 游戏内预览。模块从本地 JAR 提取到按 SHA256 区分的缓存，加载前校验内容，再由当前 JVM 的 `System.load` 加载；不调用远程线程注入器。DLL 的 Windows x64 限制不改变基础 Java UI 与通信的能力边界。

默认按 F8 打开游戏内模块列表。`VanillaModules.json()`、`mastergal:modules_v1` 及 JVM 属性 `vanillamaster.modules` 只列出已经完成本地安装的 agent/bridge 和模块；资源存在、缓存文件存在或 DLL 刚完成加载都不等于模块安装成功。语音、图片初始化失败时记录错误，不把它们填成 loaded。

原版 1.12.2 的原始输入使用 MCRawInput 0.3.2 的真实 `bib/bic` 适配，通过 Java 8 `NativeControl.installed()` 确认 MouseHelper 已在游戏线程安装后，才把 `rawinput` 加入模块列表。安装完成后，模块页提供“原始输入：开启/关闭”按钮，关闭时回退到传统 LWJGL 位移。`NativeControl.stop()` 请求在游戏线程恢复原对象；DLL 保留至 JVM 退出，不强制卸载。原始输入只接入 1.12.2，不据此声明现代客户端也支持该模块。

## 构建与验证

构建前先准备独立 MCRawInput 0.3.2 x64 产物，默认路径为 `C:/Users/jingy/source/repos/MCRawInput/build-032-x64/Release/MCRawInput.dll`，也可用 `-RawInputRoot` 指定项目目录。`./build.ps1` 先构建本目录 Windows DLL（VanillaMaster、语音、图片），再把原生模块嵌入 Java 8 agent，最后构建并封装现代 JAR 和固定载荷校验辅助 JAR。现代 JAR 内嵌 Java 8 agent，分发时无需另外给玩家提供这三个模块 DLL。

`-SkipNative` 跳过本目录原生编译，复用已有语音、图片和原始输入 DLL，继续构建 Java 8 与现代 JAR；它不是移除原生模块的纯 Java 打包方式，缺少必需 DLL 会报错。`-Injector` 额外打包原有 NinaUI 单文件。输出位于本目录 `build/VanillaMaster-0.4.3`。

Java 8 可单独运行 `./java8/build.ps1`；需先准备上述模块 DLL、本机 JDK 8、官方客户端及依赖、MCP 映射缓存和官方 ASM 9.7.1。ASM 被私有重定位并附许可，不分发 Minecraft class 或映射。无参数启动器 GUI 和现代 adapter 仍要求 Java 25；Java 8 仅用于 1.12.2 的目标 JVM 与独立 agent，不能直接运行现代外层 JAR。

`./test.ps1 -JavaOnly` 检查四版真实客户端类的 Java agent 变换、字节码校验、codec、事件/RPC、显示授权、模型限制、GUI 缩放、Screen 签名和启动参数；`./test.ps1` 额外检查 native agent 启动、仅向测试自身创建的 JVM 显式 Attach、对非游戏进程的拒绝。这些自动回归不启动 Minecraft 或服务器，不能替代实机验收。

`./java8/test.ps1` 在 Java8 -Xverify:all 下加载真实原版客户端类，检查自有字节码的游戏成员链接、数据包上限与 buffer 释放、事件/RPC/模块列表/重置、授权、模型缩放，再通过标准 Attach 对测试自身的子 JVM 重转换已经加载的类。未初始化游戏时明确保持 loading，不伪造 ready。现代无游戏 classpath 的独立启动器回归另检查内嵌 agent 的 Java8 字节码、无游戏 class/未重定位 ASM 泄漏，以及 1.12.2 启动/Attach 路由。

已完成的真实客户端验证：26.3 和原版 1.12.2 的游戏内自定义 UI 通过；1.12.2 原始输入已确认 `installed`，模块页关闭/开启通过。其它现代版本仍以各自已完成的编译、变换和受控回归为准。物理鼠标手感、真实语音通话及联网图片显示尚未验证，不能用 DLL 加载、模块列出或界面打开代替这些结果。

0.3.0 说明保留于 [README-0.3.0.md](README-0.3.0.md)。
