# GALDevice

Java 8 字节码，独立的代理与子服插件。源代码使用当前工作区的 Floodgate 和 Geyser API 编译。

`GALDeviceProxy-0.1.0.jar` 安装到 Bungee，`GALDevice-0.1.0.jar` 安装到需要检测的子服。两端配置的 `shared-secret` 必须为同一组 32 字节随机值的 Base64。未设置时检测不可用，`eligible` 返回 false。保留现有代理认证与后端网络隔离。

代理从 Floodgate 获取平台，从 GeyserConnection.inputMode() 获取当前输入方式。已检查当前 Geyser 的该方法读取 InputCache.getInputMode()。设备型号通过当前 Geyser 的 getClientData().getDeviceModel() 读取，API 缺失时型号为空。设备型号不参与战斗资格。

子服插件名 `GALDevice`。公开 `boolean eligible(org.bukkit.entity.Player)` 和 `Snapshot snapshot(Player)`，均由服务器主线程调用。快照公开只读字段 `bedrock`、`platform`、`inputMode`、`deviceModel`。失去信号超过 5 秒时 snapshot 返回 null，eligible 返回 false。可以通过插件实例反射调用 eligible，避免对检测插件的硬依赖。

`/device` 查看自己，`/device <在线玩家>` 需要 `galdevice.inspect`，默认仅 OP。所有设备信息只留内存，退出和停用即删除。

每 2 秒生成当前连接独立随机挑战。回复必须经 HMAC-SHA256 验证并匹配 UUID 与未消费挑战，3 秒内有效。消费后拒绝重放，退出清理，代理校验消息来源为玩家当前后端连接。玩家自行发来的同频道消息会在代理取消。会话切换后旧回复无法匹配新后端挑战。未知平台、未知输入、Java、Windows 平台和控制器均不获得资格。当前支持确认的非 Windows 平台为 GOOGLE、IOS、OSX、AMAZON、GEARVR、TVOS、PS4、NX、XBOX、LINUX，且输入必须为 TOUCH。

平台、型号、输入信息源于基岩客户端报告。它们用于兼容性偏好，无法构成对恶意修改客户端的硬件证明。原始 DeviceModel 不存数据库、不写日志、不发送给其他玩家。

构建与协议测试

```powershell
./build.ps1
javac --release 8 -encoding UTF-8 -cp build/spigot -d build/test WireTest.java
java -cp 'build/spigot;build/test' top.luotiany1.device.WireTest
```

此处验证签名、篡改、错误密钥、包长限制和平台/输入资格边界。需要真人基岩客户端验证运行中切换触屏、手柄、键鼠以及切服。后台启动与实际客户端联调由主任务执行。
