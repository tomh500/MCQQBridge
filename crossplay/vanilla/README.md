# VanillaMaster 0.4.2：原版事件桥

支持本地已验证的 Minecraft Java 26.2、26.3、26.4、26.4.1，Windows x64、Java 25。

玩家正常启动原版，打开 `VanillaMaster-0.4.2.exe`，选择自己的客户端后接入。无需修改 JVM 启动参数。NinaUI、DLL、桥 JAR 和精简 Attach 运行库内嵌于单文件；缓存仍位于当前用户的 LocalAppData。使用 JVM 官方 Attach/JVMTI，不绕过 JVM 禁用的 Attach 或动态 Agent。

新版只负责双向事件、结构化事件/RPC、主线程分发、重连和本机 Overlay IPC。只转换 Minecraft、DiscardedPayload、ClientCommonPacketListenerImpl 三个类的四个方法，不安装 HUD、按键、语言或命令钩子。生产 JAR 不包含语音、音频设备或 Screen 类。

直接复用现有 SpigotMaster / BungeeMaster 通道，不需要新增服务端桥插件。SpigotMaster 0.4.18 接受 `vanilla` SDK 身份；BungeeMaster 0.3.9 的通用转发已经支持该连接。`/mastergalclient` 查询游戏版本，启用 SDK 扩展时 `/mastergalsdk` 显示 `vanilla <游戏版本> SDK 0.4.2`。菜单、目录和原生注册表能力仍按实际实现协商。未接入事件桥的纯原版连接仍走既有服务端回退。

0.4.2 复用 Mod 端的 `GalTrust`、`GalDisplayClass` 和 `GalProgram` 接收单个显示规则或 class 显示批次。class 仅提取受限常量规则；授权提示、声明预览、拒绝、仅本次、记住信任、撤销和进度状态由 C++ Overlay 绘制。信任记录沿用游戏目录的 `config/mastergal-display.properties`，按服务器地址及声明摘要保存。原始 JSON 业务界面在自身 TTL 内优先显示，按钮仍经现有事件回传；旧会话的授权按钮不会作用于新会话。

语音和 C++ UI 已拆到独立项目 `mcserver/_work/galclient`。先在 GalClient 完成 QQ 身份登录，再选择已接入事件桥的游戏窗口连接 Overlay。服务端通过 `galclient:overlay_v1` 发送受限 JSON 界面描述，通过 `galclient:overlay_result_v1` 接收按钮事件。协议和示例见 GalClient 项目 README。普通事件仍使用 `VanillaMaster.listenForEvent`、`notifyToServer`、`listenForFunction`、`callFunction`、`onReady`，原有 API 保持兼容。

Overlay 命名管道是 `\\.\pipe\GalClient-<游戏PID>`，仅当前 Windows 用户可访问，GalClient 核对实际连接的游戏 PID。数据不超过 16 KiB。退出游戏、切服、连接断开时关闭 IPC，旧界面随管道关闭或 TTL 到期隐藏。

构建：`./build.ps1 -Injector`；回归：`./test.ps1`。测试在自建 JVM 中使用四版真实客户端类验证字节码、codec、事件/RPC、重转换及空闲 IPC，不启动 Minecraft 或服务器。真实游戏交互、全屏兼容和 Overlay 视觉呈现仍需实机验证。

0.3.0 交付目录和产物保持原样，其实现及说明保留在 Git 历史和 [README-0.3.0.md](README-0.3.0.md)。旧语音源码保留供历史参考，不进入 0.4.2 构建。
