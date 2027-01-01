# QQ 图片显示客户端

使用当前客户端加载器对应的发行 JAR。三份产物使用同一个 Mod ID `mcqq_images`，每个实例放一份即可。

| 加载器 | 版本范围 | Java 运行时 |
| --- | --- | --- |
| Fabric | 1.20–1.20.6、1.21–1.21.11、26.1–26.4、26.4 RC1 | 1.20–1.20.4 可用 Java 17，1.20.5–1.21.x 使用 Java 21，26.x 使用 Java 25 |
| Forge | 1.8、1.8.8、1.8.9、1.12.2、1.21.4、26.2–26.4 | 1.8 系列和 1.12.2 使用 Java 8，1.21.4 使用 Java 21，26.x 使用 Java 25 |
| NeoForge | 26.2–26.4 | Java 25 |

优先维护 Fabric 26.2 和最新正式版，以及 Forge 1.12.2、1.21.4、26.2、26.3 和最新正式版。旧版以兼容性修复为主。26.4 RC1 保留预览兼容。Forge 1.8.1–1.8.7、1.13–1.21.3、1.21.5–26.1.x 与 NeoForge 其他版本尚未纳入打包矩阵。

QQ 图片由现有 MCQQBridge 代理将可点击的聊天标签转发给玩家。客户端只处理受信任的媒体 URL 并显示图片。Fabric 需要 Fabric Loader 0.20.0 或更新版及适配游戏的 Fabric API，Forge 和 NeoForge 使用各自加载器。该功能独立于 Master-GAL 自定义消息通道，可以与相应的 Master 和语音模组一起安装。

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
multiloader/forge1214/gradlew.bat -p multiloader/forge1214 build
multiloader/forge/gradlew.bat -p multiloader/forge build
multiloader/forge/gradlew.bat -p multiloader/forge build "-Pminecraft_version=26.3" "-Pforge_version=66.1.2"
multiloader/forge/gradlew.bat -p multiloader/forge build "-Pminecraft_version=26.2" "-Pforge_version=65.1.3"
multiloader/neoforge/gradlew.bat -p multiloader/neoforge build
multiloader/neoforge/gradlew.bat -p multiloader/neoforge build "-Pneo_version=26.3.0.101"
multiloader/neoforge/gradlew.bat -p multiloader/neoforge build "-Pneo_version=26.2.0.93"
python multiloader/package_by_loader.py
```

产物和 SHA-256 清单位于 `dist/client/1.2.4`。旧 Forge 只扫描外层 Java 8 类，由 Mod 入口按游戏版本加载对应适配器。Forge 通用包在外层按游戏版本选择 1.21.4 或 26.x 客户端适配；26.x 通过 Jar-in-Jar 加载现代 Mod。26.2、26.3 和 26.4 的现代 Forge、NeoForge 输出分别作逐项字节比较。一旦相同加载器的多个游戏目标产生了不同代码，构建会停下来，避免误发一份只兼容单个目标的 JAR。

26.x 需要 Java 25 启动游戏，Forge/NeoForge 的模组字节码和 Mixin 兼容级别使用 Java 21。Forge 捆绑的 Mixin 0.8.7 无法解析 `JAVA_25` 配置项。早期 Forge 的独立构建说明见 [Forge 1.12.2](forge112/README.md)，Fabric 资源包与客户端依赖见 [Fabric](../fabric/universal/README.md)。

26.4 构建基于 Forge 67.0.6、NeoForge 26.4.0.34-beta 和 Fabric API 0.169.4+26.4。现代加载器根据运行时 API 选择纹理注册与绘制方式：26.2/26.3 使用动态贴图，26.4 使用 Base64TextureProvider2d 与新 GUI blit。NeoForge 加载器本身仍为 beta。

群文件产物命名为 `[聊天栏直显图片]MCQQImages-1.2.4-<fabric|forge|neoforge>-universal.jar`，每个文件覆盖上表对应加载器的全部版本。验证包括 26 个 Fabric 游戏版本的真实 API 声明、26.2/26.3/26.4 聊天换行、图片解码与查看器探针、旧 Forge 媒体探针，以及现代 Forge 1.21.4 独立 API 构建、Forge/NeoForge 26.2/26.3/26.4 构建以及三目标完整 JAR 条目一致性。尚未进行真实客户端进服、图片渲染和第三方模组组合的视觉验收。

1.2.4 为 Fabric、Forge 1.21.4、Forge/NeoForge 26.x 共用完整响应体下载器，10 秒总时限覆盖响应头、响应体和全部重定向；超时与中断取消请求，下载累计最多 8 MiB，跳转逐次校验受信任 URL。解码与 PNG 编码均在下载线程完成，主线程只接收编码帧并注册纹理。Forge/NeoForge 的 `build` 还会运行 `verifyImagePipeline`，使用本机 HTTP 测试端点检查停滞响应、慢速响应、重定向总时限、长度和 URL 限制、中断后线程恢复，并检查上传闭包不包含解码或编码调用；不启动 Minecraft。GIF 探针检查新增编码阶段保留帧颜色、延时和尺寸。

1.2.3 修复 26.4 的聊天组件和聊天窗口渲染签名变化。新旧回调使用 Mixin 注入组，每组必须恰好命中一个目标；26.4 查看器从 GUI 提取器读取鼠标坐标。现代包显式声明资源包元数据，避免 Forge 使用缺失或不兼容的默认值。Forge/NeoForge 的 `build` 现在自动运行 `verifyHooks`，直接检查所选游戏 JAR 中的注入目标、回调参数和 Shadow 方法。也可使用 `verifyHooks "-PruntimeClientJar=<实际客户端JAR绝对路径>"` 检查已安装的 Forge。回归检查已覆盖 Forge 66.0.0、66.1.2、67.0.0、67.0.6；旧 1.2.2 在同一检查中因缺少 26.4 渲染目标而失败。`tools/VerifyPackMetadata.java` 可在对应原版客户端及其依赖类路径下检查真实元数据解析，已验证 26.3 与 26.4；它只初始化静态注册表，不启动客户端或服务器。
