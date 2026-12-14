# GALDoudizhu 0.1.1

Spigot 1.12.2 三人斗地主。SpigotMasterGAL 负责菜单派发和回调，插件负责牌局、手牌实体、资源包和输入。游戏内没有浏览器，也不需要专属客户端模组。

![离线素材预览，实际位置由 MC 和 Master 菜单决定](preview.png)

## 围桌玩法

- 管理员执行 `/ddz give`，放置带名字的橡木木板。浮空名字显示“加入此局斗地主”。空桌可由有 ddz.admin 权限的管理员潜行破坏。
- 三人各自面对牌桌，在五格内站稳，右键木板或输入 `/ddz join`。入座请求资源包。发牌前走远自动离座。
- 牌以两行私人浮空标记排列，只有本人收到这些实体。对准手牌按攻击键切换选择。滚轮可移动光标，滚动后 2.5 秒内攻击优先操作光标牌。快捷栏上方同步显示牌序。
- F 叫地主或打出选牌，潜行加 F 不叫或跳过。右键或 `/ddz menu` 打开原生菜单。提示只选牌，明牌会向同桌持续公开剩余手牌。
- `/ddz call|no|play|pass|hint|show|leave|pack` 分别对应叫地主、不叫、出牌、跳过、提示、明牌、离座和重新请求资源包。别名 `/斗地主`。
- 先叫先得，三人不叫重发。无下注、积分或倍数。支持单、对、三、三带单/对、顺子、连对、飞机及带翅膀、四带二单/两对、炸弹、王炸。双单可同点，双对必须不同点。提示提供一种可行组合。
- 发牌后拦截 1.12.2 的 PacketPlayInFlying 及子类，保留视角用于瞄准，同时保护伤害和饥饿。出完、离座、断线、传送、单轮超时约 45 秒或插件停止时解锁。请在安全平地摆桌。

## 构建与资源

用 JDK 25、PowerShell 7，在本目录运行 `./build.ps1`。可用环境变量 MCSERVER_ROOT 指向含 core/spigot-1.12.2.jar 和 server/lobby/plugins/SpigotMasterGAL-0.4.7.jar 的目录。脚本编译 Java 17 字节码、运行 500 局规则测试，输出 build/GALDoudizhu-0.1.1.jar。NMS 绑定 v1_12_R1。遵循仓库 Apache-2.0 许可证。

包内含 ddz.zip。默认监听 127.0.0.1:25548，供本机客户端使用。跨机器接入需把 config.yml 的 pack-url 改为玩家可访问的同一 ZIP 地址。若已有其他服务器资源包，应先合并资源和字体定义再构建，旧版客户端一次只能加载一个服务器包。

新版 FabricMasterGAL、ForgeMaster、NeoForgeMaster 通过原生菜单显示资源包字体。ViaVersion 或 Master 客户端档案用于识别支持字体的版本。Forge 1.12.2 使用 ForgeMaster 0.3.7 的通用按钮贴图支持和文字手牌。资源包拒绝时回退文字，无法派发 Master 菜单时使用原版背包。没有新的玩法专属协议。

design.html 是离线 SVG 画板。安装 playwright-core 并确保本机有 Edge 和微软雅黑，执行 `node render.cjs` 可重新输出 7 个按钮、45 个牌面状态、字体映射与预览。常规构建直接打包已有 PNG。
