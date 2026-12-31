# VanillaMaster 0.3.0

原版 Java Edition 26.2、26.3、26.4、26.4.1 的 Windows x64 客户端接入工具，目标 JVM 为 Java 25。

## 玩家使用

只需分发 `VanillaMaster-0.3.0.exe` 一份文件。无需安装 Fabric、Forge、NeoForge 或单独的 Java 环境，也不用修改游戏启动参数。

1. 正常启动原版客户端，并保持游戏运行。
2. 打开工具，选择自己的 Minecraft 进程。没有找到时点“刷新”。
3. 点击“可用 mods 列表”，勾选所需功能。首版只有“游戏内语音”，默认勾选。
4. 点击“注入”，等待工具显示游戏已确认接入成功。

工具用 NinaUI 原生控件编写，NinaUI 和 C++ CRT 静态链接。DLL、Java 桥、固定用途的 JVM Attach 辅助程序、精简 Java 运行库及许可证全部内嵌在 EXE 中。JVM 加载 DLL/JAR 需要文件路径，工具会将内嵌文件解包到当前用户私有的 `%LOCALAPPDATA%/VanillaMaster/0.3.0/<构建哈希>/`，逐文件核对内容后使用；玩家不用手动摆放文件。

使用 JVM 官方 Attach/JVMTI 重转换机制，只允许选择当前用户的原版 MC 进程，固定加载本工具内嵌、校验过的组件。禁用 Attach 或动态 Agent 的 JVM 会明确报错；工具不绕过这些限制，也不提权。不要与其他 Master 客户端同时安装。已接入后不重复安装；更改 mod 选择或升级版本需要重启该游戏实例。

## 游戏内语音

0.3.0 将 GalVoice 客户端核心迁入 C++：协议解析、IMA ADPCM、混音、重采样、设备采集与播放、按住发言状态、配置、设置页布局和 HUD 绘制指令均由原生代码执行。Java/JNI 保留 Minecraft 的按键、控件、文本/头像绘制和事件接口适配。实际 GPU 渲染仍经 Minecraft 渲染接口执行；此版本没有独立原生图形覆盖层。

沿用现有 GalVoice 的跨加载器协议和交互，Forge、NeoForge 与 Fabric 使用同一协议：

- 按住鼠标键 4 发言；在 Minecraft 控制设置中可以改键。
- V 或 `/galvoice` 打开语音设置，选择麦克风/播放设备，调整增益和音量。
- 服务端允许时可切换附近/同世界收听。队伍、对局和观战隔离由现有 GalVoice 服务端执行。
- 在菜单中、失去焦点、断线或切服后停止采集并清空旧队列；必须松开后重新按住才能开始下一次发言。
- 发言者提示在聊天栏附近显示，中文和英文文本沿用 GalVoice 资源。
- 配置仍为游戏目录的 `config/galvoice.properties`。按键由原版控制设置保存至该实例的 `options.txt`。

复用 `galvoice:upload_v1`、`galvoice:audio_v1` 和收听模式事件，经 SpigotMaster/BungeeMaster 的现有 GAL 通道转发；与现有 GalVoice 服务端互通。不启用语音时只接入事件桥。麦克风仅在用户按住发言键且满足游戏状态条件时打开。

原生音频后端采用 Windows WinMM，优先 16 kHz 单声道，设备不支持时尝试 48/44.1 kHz 与双声道并转换。系统默认设备沿用空标识；旧 Java 音频后端选定的非默认设备标识会保留并显示“设备不可用”，需在设置中重新选择一次。配置使用 Java Properties 兼容的 Unicode 转义及原子覆盖保存。

## 事件接口

继续提供 `VanillaMaster.listenForEvent`、`notifyToServer`、`listenForFunction`、`callFunction`、`onReady`。本机自定义入口可通过可选 JVM 属性 `vanillamaster.entrypoint` 指定；普通玩家使用工具不需要这些参数。服务器不能下发可执行代码。

```java
public static void initialize() {
    VanillaMaster.listenForEvent("demo", "game", "PlayerReady", data -> {
        VanillaMaster.notifyToServer("demo", "game", "Ack", Map.of("ok", true));
    });
}
```

处理器在游戏主线程注册并执行；请求和事件发送会转交游戏主线程。语音采集和播放使用独立 C++ 工作线程，线程不调用 JNI。普通事件订阅示例和协议见 [探险手册事件](../demo/EVENTS.md)。

`MasterVoiceCore` 静态库及 `native/voice_core.h` 不依赖 Minecraft 类和加载器；`NativeVoiceCore` 是 JNI ABI，`NativeVoiceBindings` 是原版引擎适配。其他加载器可实现同一薄适配后复用核心，本轮未修改 Forge/NeoForge/Fabric 客户端。

## 构建

需要 Java 25 JDK、CMake、MSVC x64 和 Windows SDK。源码入口仍在 MCQQBridge，NinaUI 与 GalVoice 仅作为只读源码依赖，不向上游目录写构建产物。

```powershell
./build.ps1 -Injector `
  -NinaSource C:/Users/you/source/repos/NinaUI `
  -VoiceRoot C:/work/ShengGalaSMP-Plugins/GalVoice
./test.ps1
```

默认使用本机 Fabric Loom 中四个原版客户端 JAR 与版本清单、Gradle 精确依赖缓存。可通过 `-MinecraftJar`、`-Libraries` 指定本地原版文件。客户端 JAR 旁须有 `mojang_minecraft_info.json` 或同名 `.json` 清单。语音适配需要四版 JAR 位于同一缓存根目录的各版本子目录。

产物目录 `build/VanillaMaster-0.3.0` 中的 EXE 就是玩家交付件；同目录 DLL、桥 JAR 与辅助 JAR 用于开发检查，无需一起分发。旧版 0.1.0 的启动加载交付路径保持不变。

## 验证边界

- 四版本 Java 适配器编译、六个目标类八个字节码钩子、数据包 codec 和结构化事件/RPC 回归。
- 在本测试自行创建、未启动游戏的 JVM 中先加载真实客户端类，再通过官方 Attach 加载 DLL，检查已加载类重转换及实际数据包处理。测试不接入玩家进程。
- 每个版本进行 1000 组 C++/Java 编解码逐字节对比；Java 参考实现仅编进测试目录，生产 JAR 不再包含 Java 音频/编解码实现。
- 原生包边界、PTT 焦点/菜单/重连锁、混音上限与过期处理、重采样和饱和裁剪、中文/表情字符配置与重复覆盖保存回归。
- JNI 检查模式验证原生方法与渲染适配签名、会话初始化/关闭和配置持久化，不打开音频设备。
- 单文件资源解包、精简内嵌运行库和隐藏 NinaUI 窗口启动检查。

以上不等于真实玩家验收。真实游戏中的麦克风采集、扬声器播放、HUD、改键、进服对讲和切服仍需实机验收；本轮未修改已有客户端，也未部署服务端。相关测试输出保存在本目录 `build`。

NinaUI 与 GalVoice 的 MIT 许可随内嵌组件保留；精简 Java 运行库保留其原始法律文件。
