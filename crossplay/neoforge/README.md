# NeoForgeMaster

NeoForgeMaster 是连接 SpigotMaster 和 BungeeMaster 的客户端通信组件。当前按 Minecraft 26.2、26.3、26.4 和 26.4.1 构建，使用 Java 25。四个版本共用一份通用 JAR，放入客户端的 `mods`。通信沿用 `mcqq:gal` 插件消息通道。

客户端 API 为 `NeoForgeMaster.api()`、`events()` 和 `onSessionClosed(...)`。接入模组应在客户端主线程调用 API。客户端通过服务端通道广告协商能力，换服后关闭旧会话并重新协商。`/crossplayprobe` 查询当前后端世界，`/crossplayevent` 发送演示事件。

重点维护版本为 **26.2、26.3、26.4、26.4.1**。对应 NeoForge 构建为 26.2.0.93、26.3.0.101、26.4.0.34-beta、26.4.1.7-beta。后续版本默认尝试 26.4 适配器，运行兼容性需逐版验证。

可选的本地清单 `config/mastergal/registry.tsv` 在游戏启动时注册方块及其物品、普通物品和物品展示实体类型。修改后需重启。未安装清单时保留原有通信流程。玩法由依赖 SpigotMaster 的插件提供，模型和贴图使用服务器资源包。

大型物品与配方目录需要玩家确认。收到聊天提醒后，120 秒内输入 `/galcontent` 可查看当前服务器地址、目录命名空间和字节数。可以允许本次加载、拒绝，或稍后处理并浏览已有目录。换服或断线后未处理的请求失效。

## 构建通用包

按[开发指南](../docs/ClientContent.md)准备好 JEI、REI 编译依赖，将 REI 界面使用的 [basic-math-0.6.1.jar](https://maven.shedaniel.me/me/shedaniel/cloth/basic-math/0.6.1/basic-math-0.6.1.jar) 放在同一目录，在下方命令中设置 viewerApiDir。用 JDK 25 从仓库根目录执行。构建脚本逐项比较四个目标的共享 JAR 内容，并分别保留 26.2/26.3 与 26.4/26.4.1 的原生 HUD 注册适配，再生成通用包和 SHA-256 清单。

```powershell
foreach ($target in @('26.2', '26.3', '26.4', '26.4.1')) {
    ./crossplay/neoforge/gradlew.bat -p crossplay/neoforge "-PminecraftTarget=$target" "-PviewerApiDir=$viewerApiDir" jar
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
python crossplay/neoforge/package-universal.py
```

产物位于 `crossplay/neoforge/build/universal/`。

26.4 和 26.4.1 使用 JEI 32.5.0.10 编译 API；REI 暂用 26.3 编译 API，26.4 和 26.4.1 的 JEI、REI 运行兼容性待验证。新增适配已通过构建与包结构检查，真实客户端进服验收待完成。
