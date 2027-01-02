# Crossplay 三加载器合包

玩家分别安装一个 CrossplayMaster、GalVoice、MCQQImages 通用 JAR。每个 JAR 同时包含 Fabric、Forge、NeoForge 入口；运行时只选择当前平台的实现。公开 API 保持原包名，平台实现重定位并保留真实 Java 字节码版本。旧 Forge 扫描的外层 class 全为 Java 8，现代实现放在隔离的嵌套 JAR 中。

| 平台 | 常规适配范围 | 基础通信试验 |
| --- | --- | --- |
| Fabric | 现有 1.20–1.21.11 目标及 26.1、26.1.1、26.1.2、26.2、26.3、26.4-rc-1、26.4、26.4.1 | Master 1.19.4 |
| Forge | 1.8、1.8.8、1.8.9、1.12.2、1.16.5、1.20.1、1.21.11，以及上述 26.x 正式版 | 复用对应通信适配器 |
| NeoForge | 26.2、26.3、26.4、26.4.1 | Master 1.21.11 |

常规范围内三组件均有构建目标。图片另保留 Forge 1.21.4 适配。基础通信试验只有 Master，未加入图片、语音和客户端 SDK。其协议/初始化回归不代表 ViaVersion 进服或跨服实测。

TODO：ViaVersion 额外版本采用惰性维护，仅以能够加载和基础通信为目标，后续维护较慢。当前只实现表中两个新增旧版目标，没有声明覆盖 ViaVersion 的全部版本。未来版本不设依赖上限，尝试最近适配器；API 不兼容时降级，不能据依赖范围认定已验证。

CrossplayMaster 直接 `java -jar` 运行时打开原版客户端启动器，GUI 需要 Java 25。默认关联旧 Java 时，会核对 JAVA_HOME 或标准安装目录内已有的 Java 25 并转交启动；找不到则提示安装路径要求。目标原版 1.12.2 使用 Java 8 agent。默认 Java 游戏内 UI，保留显式选择的旧 C++ 模式。语音和图片 JNI DLL 内嵌，原版 1.12.2 另含 RawInput 0.3.2；模块列表仅登记实际初始化完成的组件。详见 [VanillaMaster](../vanilla/README.md)。

`package.py` 接收各加载器已构建 JAR，分别生成三个群文件；不会启动、替换玩家客户端或发布服务端。`verify.py` 检查三包共同安装时的包隔离、JPMS、旧扫描器字节码以及 Fabric SDK 0.1.12、原版内嵌模块，输出 `dist/crossplay/verification.json`。`qa` 和 `qa-neoforge` 只加载正式 JAR 在标题页运行检查，不创建世界或服务器。构建、CPU 回归、真实客户端启动和联网功能验证应分别记录。

`qa-basic-fabric` 使用正式 Knot 启动，支持 `-PminecraftTarget=1.19.4`（Java 17）和 `1.20.6`（Java 21）。`-PloaderOnly=true` 在真实 Loader 完成解析后检查内嵌 Master 已选中、26.x SDK 数量为零，然后退出，不初始化图形。省略该参数会继续验证客户端初始化。QA 本身不依赖 `fabricmaster`，避免掩盖外壳遗漏内嵌组件依赖的问题。

基础 Fabric 1.19.4 和 NeoForge 1.21.11 可显式使用 `-PqaServer=127.0.0.1:25565`，在现有开发代理就绪后验证握手和只读 `mastergal:world` 请求，写入 `communication-result.txt` 并退出；超时记失败。该模式不会启动服务器。Spigot 使用后端 `mcqq:galbus`，客户端使用 `mcqq:gal`，联调必须经过 BungeeMaster 转换，不能以直连后端替代代理链路。
