# GALDoudizhu 0.1.4

Spigot 1.12.2 三人斗地主，依赖 SpigotMaster。牌面和操作按钮只向本人发送。围桌点牌即可对局。

![牌面和按钮素材预览](preview.png)

## 操作

- OP 或有 `ddz.admin` 的玩家用 `/ddz give` 领取并放置橡木牌桌。管理员右键入座，左键直接拆除空桌或等待中的桌子，排队玩家会收到通知。进行中的对局受保护。
- 普通玩家在五格内站稳，左键或右键点桌排队，不需要建造权限。也可用 `/ddz join`。第三人入座自动发牌。
- 用准星对准私有手牌，左键选择或取消。左键或右键点击牌下按钮。自己的回合可叫地主、不叫、打出此牌、提示或跳过。首次出牌不能跳过，提示只选牌。明牌会向同桌公开后续剩余手牌。点击退出离座。
- 顶部显示当前行动人和 25 秒倒计时，最后 5 秒变红并发出提示音。超时自动不叫、跟牌时跳过、领出时出最小单张。提示、明牌和重复点击不会重置倒计时。三人都不叫则重发。
- 右键空白处或 `/ddz menu` 可打开 Master 操作菜单。命令 `/ddz call|no|play|pass|hint|show|leave|pack` 分别用于叫地主、不叫、出牌、跳过、提示、明牌、离座、重试资源包。别名 `/斗地主`。插件不占用换手键和滚轮。
- 支持单、对、三、三带单或对、顺子、连对、飞机及带翅膀、四带二单或两对、炸弹、王炸。牌局按点数判定，实体牌保留各自的花色。发牌后拦截移动包并保护饱食度和伤害，离座、断线、传送或结算时解锁。

## 构建与测试

用 JDK 25 和 PowerShell 7 执行 `./build.ps1`。通过 MCSERVER_ROOT 指定含 core/spigot-1.12.2.jar 和 _work/MCQQBridge/crossplay/build/SpigotMaster-0.4.9.jar 的工作区。生成 Java 17 字节码，NMS 绑定 v1_12_R1。构建包含 500 局模拟、花色、按钮布局和计时边界检查。

`./test-interaction.ps1` 用模拟的 Bukkit 事件检查无权限入座、拆桌和对局保护，不启动服务器。需要本地 Maven 缓存中有 Mockito 5.19.0、Byte Buddy 及其 Agent 1.17.7 和 Objenesis 3.3。

将 build/GALDoudizhu-0.1.4.jar 放入大厅。build/ddz.zip 由 [Gal SMP 资源包工作台](../../crossplay/docs/SpigotMaster-GAL.md) 合并到经典和现代包。更新时同步发布资源包、索引和插件。BungeeMaster 在启用时读取索引。支持位图字体并加载资源包的玩家可见完整牌面。旧版 1.12 客户端或拒绝资源包时使用花色文字，缺少 Master 菜单能力时回退到背包按钮。

## 美术来源

54 张牌来自 AustinGabriel 的 [Public Domain Playing Cards](https://github.com/AustinGabriel/Public-Domain-and-CC0-Playing-Cards/tree/3765067c32fcef42a30e87022332db729658e7cd)，按 [CC0 1.0](https://github.com/AustinGabriel/Public-Domain-and-CC0-Playing-Cards/blob/3765067c32fcef42a30e87022332db729658e7cd/LICENSE) 提供。原始矢量画布 1500 × 2100，游戏字体使用适合 256 像素图集页的 180 × 252 PNG。代码遵循仓库 Apache-2.0 许可证。

常规构建使用仓库中的 PNG。重新生成时安装 @resvg/resvg-js、playwright-core、Edge 和微软雅黑，运行 `node render.cjs "<素材仓库>/svg cards/card fronts"`。design.html 仅用于离线预览和绘制按钮。
