# QQ 图片显示 for Forge 1.8.9

在 Minecraft 1.8.9、Forge 11.15.1.2318 和 Java 8 的客户端中，将 `mcqq-images-forge-1.8.9-1.2.0-beta.2.jar` 放入 `mods/`。同一客户端只安装一份 QQ 图片显示。1.8.9 适配属于旧版兼容维护范围。

模组读取现有 MCQQBridge 发送的聊天组件，并仅为受信任 URL 的 `[图片]` 和 `[表情包]` 标签加载预览。它可以与 ForgeMaster 共存，也可以单独使用。受信任地址的配置和其他行为与 [Forge 1.12.2](../forge112/README.md) 相同。

使用 JDK 8 和 Gradle 2.7 构建。从项目根目录运行：

```powershell
gradle -p multiloader/forge18 build
```

产物位于 `multiloader/forge18/build/libs/`，经过 ForgeGradle 重映射，可直接安装。构建从 Forge 1.12.2 的源码复用 Java 8 图片处理逻辑，并生成 1.8.9 的游戏 API 绑定。
