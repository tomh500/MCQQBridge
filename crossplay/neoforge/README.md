# NeoForgeMaster

NeoForgeMaster 是连接 SpigotMasterGAL 和 BungeeMasterGAL 的客户端通信组件。当前按 Minecraft 26.2 和 26.3 构建，使用 Java 25。两个版本共用一份通用 JAR，放入客户端的 `mods`。通信沿用 `mcqq:gal` 插件消息通道。

客户端 API 为 `NeoForgeMaster.api()`、`events()` 和 `onSessionClosed(...)`。接入模组应在客户端主线程调用 API。客户端通过服务端通道广告协商能力，换服后关闭旧会话并重新协商。`/crossplayprobe` 查询当前后端世界，`/crossplayevent` 发送演示事件。

维护优先级为群组服使用的 26.2 和 Mojang 最新正式版。新增正式版时更新构建矩阵、加载器声明及联测环境。玩法插件继续使用 SpigotMasterGAL；服务器资源包、定制渲染和内容注册分别由对应的内容系统提供。

## 构建通用包

按[开发指南](../docs/ClientContent.md)准备好 JEI、REI 编译依赖，在下方命令中设置 viewerApiDir。用 JDK 25 从仓库根目录执行。构建脚本逐项比较两个目标的 JAR 内容，再生成通用包和 SHA-256 清单。

```powershell
foreach ($target in @('26.2', '26.3')) {
    ./crossplay/neoforge/gradlew.bat -p crossplay/neoforge "-PminecraftTarget=$target" "-PviewerApiDir=$viewerApiDir" jar
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
python crossplay/neoforge/package-universal.py
```

产物位于 `crossplay/neoforge/build/universal/`。
