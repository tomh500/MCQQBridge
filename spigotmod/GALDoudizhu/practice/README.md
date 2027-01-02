# 斗地主陪练工具

仅供管理员从服务器控制台临时加载，依赖已启用的 GALDoudizhu，不注册外部监听端口或登录会话，不修改正版验证、代理转发或玩家权限。对手通过私有 CraftPlayer 与空 Netty Channel 调用斗地主自身的入座、提示、出牌和离座逻辑，不写玩家存档。

从本目录运行 `./build.ps1`。在现有开发服完成验证后，可用已经安装的 PluginControl 单独加载生成的 JAR。不要为此复制测试服务器。

控制台命令：

- `ddzpractice start <玩家名>`：该玩家须已在一张空桌入座，只补齐两个陪练。陪练每次思考约 2.25 秒，保留玩家叫地主的机会。
- `ddzpractice stop`：结束陪练，清理私有展示、座位和空 Channel。
- `ddzpractice selftest`：只用于现有开发服，用三个合成玩家完成一局并清理，输出 `SELFTEST_PASS`。这不能代替真人牌面视觉验收。

玩家断线、对局结束或 45 分钟上限到达时清理陪练。测试结束后通过 PluginControl 正常卸载，再将工具 JAR 移出运行 plugins 目录。普通玩家不能执行这些控制台命令。

`./build.ps1 -WorldProbe` 另外构建仅供本地现有开发服使用的 DdzWorldProbe。启动现有大厅后执行 `ddzpractice selftest`，探针检查私有节点确为无名装备模型，并通过空 Channel 注入真实视角与 ATTACK 包，检查选择、取消、提示和出牌。预期日志为 `WORLD_MODEL_PACKET_STATE_PASS`、`WORLD_ATTACK_INPUT_PASS` 和 `SELFTEST_PASS`；探针结束自动禁用。验证完正常停止开发服并移走两个测试 JAR，禁止将探针发布到正式服。
