# QQ 图片显示客户端

使用当前客户端加载器对应的发行 JAR。三份产物使用同一个 Mod ID `mcqq_images`，每个实例放一份即可。

| 加载器 | 版本范围 | Java 运行时 |
| --- | --- | --- |
| Fabric | 1.20–1.20.6、1.21–1.21.11、26.1–26.3、26.4 RC1 | 1.20–1.20.4 可用 Java 17，1.20.5–1.21.x 使用 Java 21，26.x 使用 Java 25 |
| Forge | 1.8、1.8.8、1.8.9、1.12.2、26.2、26.3 | 1.8 系列和 1.12.2 使用 Java 8，26.x 使用 Java 25 |
| NeoForge | 26.2、26.3 | Java 25 |

优先维护 Fabric 26.2 和最新正式版，以及 Forge 1.12.2、26.2 和最新正式版。旧版以兼容性修复为主。26.4 RC1 属于预览。Forge 1.8.1–1.8.7、1.13–26.1.x、26.4 与 NeoForge 其他版本尚未纳入打包矩阵。

QQ 图片由现有 MCQQBridge 代理将可点击的聊天标签转发给玩家。客户端只处理受信任的媒体 URL 并显示图片。Fabric 需要适配游戏的 Fabric API，Forge 和 NeoForge 使用各自加载器。该功能独立于 Master-GAL 自定义消息通道，可以与相应的 Master 和语音模组一起安装。

## 构建

先用 Java 8 构建旧 Forge 适配器。

```powershell
multiloader/forge112/gradlew.bat -p multiloader/forge112 build previewProbe
foreach ($game in @('1.8', '1.8.8', '1.8.9')) {
    gradle-2.7 -p multiloader/forge18 "-PminecraftTarget=$game" -PembeddedLegacyAdapter build
}
```

现代版使用 JDK 25，从项目根目录运行以下命令。

```powershell
python fabric/universal/build.py
multiloader/forge/gradlew.bat -p multiloader/forge build
multiloader/forge/gradlew.bat -p multiloader/forge build -Pminecraft_version=26.2 -Pforge_version=65.1.3
multiloader/neoforge/gradlew.bat -p multiloader/neoforge build
multiloader/neoforge/gradlew.bat -p multiloader/neoforge build -Pneo_version=26.2.0.93
python multiloader/package_by_loader.py
```

产物和 SHA-256 清单位于 `dist/client/1.2.0-beta.2`。旧 Forge 只扫描外层 Java 8 类，由 Mod 入口按游戏版本加载对应适配器。现代 Forge 将外层作为游戏库，并通过 Jar-in-Jar 加载现代 Mod。26.2 和 26.3 的现代 Forge、NeoForge 输出分别作逐项字节比较。一旦相同加载器的两个游戏目标产生了不同代码，构建会停下来，避免误发一份只兼容单个目标的 JAR。

26.x 需要 Java 25 启动游戏，Forge/NeoForge 的模组字节码和 Mixin 兼容级别使用 Java 21。Forge 捆绑的 Mixin 0.8.7 无法解析 `JAVA_25` 配置项。早期 Forge 的独立构建说明见 [Forge 1.12.2](forge112/README.md)，Fabric 资源包与客户端依赖见 [Fabric](../fabric/universal/README.md)。
