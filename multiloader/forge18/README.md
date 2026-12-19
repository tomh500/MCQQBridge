# QQ 图片显示在 Forge 1.8 系列上的适配

Forge 通用包 `[聊天栏直显图片]MCQQImages-1.2.3-forge-universal.jar` 支持 Minecraft 1.8、1.8.8 和 1.8.9。三者都使用 Java 8，适配器分别基于 Forge 11.14.4.1577、11.15.0.1655 和 11.15.1.2318 构建。每个客户端实例安装一份 QQ 图片显示即可。这三个版本属于旧版兼容维护范围。

模组读取现有 MCQQBridge 发送的聊天组件，并仅为受信任 URL 的 `[图片]` 和 `[表情包]` 标签加载预览。它可以与 ForgeMaster 共存，也可以单独使用。受信任地址的配置见 [Forge 1.12.2](../forge112/README.md)。

使用 JDK 8 和 Gradle 2.7 构建。完整打包流程见 [客户端构建说明](../README.md)。

```powershell
foreach ($game in @('1.8', '1.8.8', '1.8.9')) {
    gradle-2.7 -p multiloader/forge18 "-PminecraftTarget=$game" -PembeddedLegacyAdapter build
}
```

重映射后的适配器位于 `multiloader/forge18/build/embedded/<游戏版本>/libs`，由通用包脚本统一封装。
