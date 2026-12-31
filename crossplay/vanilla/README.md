# VanillaMaster 0.2.0

原版 Java Edition 26.2、26.3、26.4、26.4.1 的 Windows x64 客户端接入工具，目标 JVM 为 Java 25。

## 玩家使用

只需分发 `VanillaMaster-0.2.0.exe` 一份文件。无需安装 Fabric、Forge、NeoForge 或单独的 Java 环境，也不用修改游戏启动参数。

1. 正常启动原版客户端，并保持游戏运行。
2. 打开工具，选择自己的 Minecraft 进程。没有找到时点“刷新”。
3. 点击“可用 mods 列表”，勾选所需功能。首版只有“游戏内语音”，默认勾选。
4. 点击“注入”，等待工具显示游戏已确认接入成功。

工具用 NinaUI 原生控件编写，NinaUI 和 C++ CRT 静态链接。DLL、Java 桥、固定用途的 JVM Attach 辅助程序、精简 Java 运行库及许可证全部内嵌在 EXE 中。JVM 加载 DLL/JAR 需要文件路径，工具会将内嵌文件解包到当前用户私有的 `%LOCALAPPDATA%/VanillaMaster/0.2.0/<构建哈希>/`，逐文件核对内容后使用；玩家不用手动摆放文件。

使用 JVM 官方 Attach/JVMTI 重转换机制，只允许选择当前用户的原版 MC 进程，固定加载本工具内嵌、校验过的组件。禁用 Attach 或动态 Agent 的 JVM 会明确报错；工具不绕过这些限制，也不提权。不要与其他 Master 客户端同时安装。已接入后不重复安装；更改 mod 选择或升级版本需要重启该游戏实例。

## 游戏内语音

原版适配器复用现有 GalVoice 的跨加载器共用实现：协议/编解码在 `common`，设备和设置在 `client-common`；现代客户端行为与设置页的模板目前位于 Fabric 源码目录，现有 Forge、NeoForge 也从这些模板生成。模板的目录位置不代表 Fabric 专属协议。原版只替换加载器事件、按键注册和绘制入口：

- 按住鼠标键 4 发言；在 Minecraft 控制设置中可以改键。
- V 或 `/galvoice` 打开语音设置，选择麦克风/播放设备，调整增益和音量。
- 服务端允许时可切换附近/同世界收听。队伍、对局和观战隔离由现有 GalVoice 服务端执行。
- 在菜单中、失去焦点、断线或切服后停止采集并清空旧队列；必须松开后重新按住才能开始下一次发言。
- 发言者提示在聊天栏附近显示，中文和英文文本沿用 Fabric 资源。
- 配置仍为游戏目录的 `config/galvoice.properties`。按键由原版控制设置保存至该实例的 `options.txt`。

复用 `galvoice:upload_v1`、`galvoice:audio_v1` 和收听模式事件，经 SpigotMaster/BungeeMaster 的现有 GAL 通道转发；与现有 GalVoice 服务端互通。不启用语音时只接入事件桥。麦克风仅在用户按住发言键且满足游戏状态条件时打开。

## 事件接口

继续提供 `VanillaMaster.listenForEvent`、`notifyToServer`、`listenForFunction`、`callFunction`、`onReady`。本机自定义入口可通过可选 JVM 属性 `vanillamaster.entrypoint` 指定；普通玩家使用工具不需要这些参数。服务器不能下发可执行代码。

```java
public static void initialize() {
    VanillaMaster.listenForEvent("demo", "game", "PlayerReady", data -> {
        VanillaMaster.notifyToServer("demo", "game", "Ack", Map.of("ok", true));
    });
}
```

处理器在游戏主线程注册并执行；请求和事件发送会转交游戏主线程。语音采集和播放使用现有 GalVoice 的独立工作线程。普通事件订阅示例和协议见 [探险手册事件](../demo/EVENTS.md)。

## 构建

需要 Java 25 JDK、CMake、MSVC x64 和 Windows SDK。源码入口仍在 MCQQBridge，NinaUI 与 GalVoice 仅作为只读源码依赖，不向上游目录写构建产物。

```powershell
./build.ps1 -Injector `
  -NinaSource C:/Users/you/source/repos/NinaUI `
  -VoiceRoot C:/work/ShengGalaSMP-Plugins/GalVoice
./test.ps1
```

默认使用本机 Fabric Loom 中四个原版客户端 JAR 与版本清单、Gradle 精确依赖缓存。可通过 `-MinecraftJar`、`-Libraries` 指定本地原版文件。客户端 JAR 旁须有 `mojang_minecraft_info.json` 或同名 `.json` 清单。语音适配需要四版 JAR 位于同一缓存根目录的各版本子目录。

产物目录 `build/VanillaMaster-0.2.0` 中的 EXE 就是玩家交付件；同目录 DLL、桥 JAR 与辅助 JAR 用于开发检查，无需一起分发。旧版 0.1.0 的启动加载交付路径保持不变。

## 验证边界

- 四版本 Java 适配器编译、六个目标类八个字节码钩子、数据包 codec 和结构化事件/RPC 回归。
- 在本测试自行创建、未启动游戏的 JVM 中先加载真实客户端类，再通过官方 Attach 加载 DLL，检查已加载类重转换及实际数据包处理。测试不接入玩家进程。
- 复用 Fabric 的语音编解码、默认设备/音量/收听范围及配置保存回归，不打开音频设备。
- 单文件资源解包、精简内嵌运行库和隐藏 NinaUI 窗口启动检查。

以上不等于真实玩家验收。真实游戏中的麦克风采集、扬声器播放、HUD、改键、进服对讲和切服仍需实机验收；本轮未修改已有客户端，也未部署服务端。相关测试输出保存在本目录 `build`。

NinaUI 与 GalVoice 的 MIT 许可随内嵌组件保留；精简 Java 运行库保留其原始法律文件。
