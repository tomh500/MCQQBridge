# GALHub

主菜单按 `essentials.afk` 权限提供“进入挂机 / 结束挂机”，调用 Essentials 原有 `/afk`。挂机期间免疫伤害并保留饥饿和饱和度。静止 C03/现代移动包被过滤；首次实际移动或现代方向键输入通过原生线程队列先解除 Essentials AFK，再交给原生处理。保活和其他通信不受影响，手动解除、聊天和交互仍按 Essentials 配置执行。卸载移除连接钩子。饮水冻结由 GALThirst 的独立改动提供，不包含在此功能中。

普通操作完成后默认重新打开当前页。玩家可在 `/cd → 显示设置 → 操作后自动返回` 关闭此功能，偏好按子服和 UUID 保存。`menu.reopen-after-action` 控制未设置偏好时的默认值。

返回按钮保留在上一级入口；关闭按钮放在增强菜单末尾、原生菜单右下角。关闭原生菜单会清理对应会话，打开新页时不会误清理新会话。切服、输入和其他插件接管的界面不会强制弹回。

0.1.15：普通动作的自动返回设置可由玩法通过 `resumeMenu(Player, Runnable)` 复用；`shouldReopen(Player)` 可只读取偏好。新 Master 的 preferences API 可用时以 `galhub:reopen` 跨服保存，同时保留本服配置作为离线或旧 Master 回退；异步读取不会覆盖玩家刚作出的选择。狐狸伙伴 1.0.3 已接入。真实物品容器不自动关闭或重开。

`/cd` 与 `/galhub` 打开同一个服务器菜单。使用玩家本人的身份执行原插件命令，功能按本服插件及权限显示。服务器按钮连接 `lobby`、`survival`、`bw`、`minigames`，使用 BungeeCord 的 Connect 子通道。

## 接入

1. 在四个子服分别安装 GALHub。移除 ChestCommands 菜单文件中 commands 下的 `cd` 别名，停用示例菜单的指南针绑定。`menu`、`lobbymenu` 统一进入 GALHub，不授予示例菜单权限。大厅可配置 `navigation.compass-menu: true`；生存服普通指南针保持原用途。迁移脚本 `patch-runtime.py --root <工作区> --backup <备份目录>` 只修改相关导航字段并备份原文件。BW 的旧导航 open_command 绑定需停用，由 GALHub 的同名别名接管；DeluxeMenus 的内部菜单、奖励条件和执行规则保留，Citizens 既有玩家命令、冷却和 NPC 数据也保留。
2. SpigotMaster 提供 Java 客户端菜单和基岩表单。没有客户端支持时自动回落到背包，`/galmenu native` 也可选用背包。GALInput 负责文本输入，缺少它时仍能阅读、清空邮件和按页选择在线玩家。
3. `galhub.open`、`galhub.switch` 默认允许。邮箱要求 `essentials.mail`，写信另需 `essentials.mail.send`。`galhub.common` 默认授予普通传送、回家、地标、邮件和私聊所需的 Essentials 节点；LuckPerms 显式拒绝仍然优先。管理员、建造绕过及调试权限不在该基线中。菜单始终使用玩家本人身份执行。
4. 开发工作区运行 `./build.ps1` 编译并执行规则测试。编译依赖 Spigot 1.12.2、SpigotMaster 0.4.9 和 EssentialsX 2.22.0，不把这些服务端依赖打包。

## 玩家流程

- 邮箱沿用本服 Essentials 用户数据，收件人可从本服可见在线玩家和离线玩家中搜索选择，或输入完整名字，包括基岩名前缀。正文限 180 字的单行文本，最后一段预览才显示发送按钮。取消、退出和重新打开菜单会使旧确认失效。阅读仍由 Essentials 在聊天栏展示，输入页码可翻页。按编号删除和清空都要确认，邮箱变化时要求重新核对。
- 生存服前往与邀请分别使用 LuoTP 的 `tpa`、`tpb`。菜单也提供 `tpab agree|deny|location|cancel`。不带参数的 `/tpa` 与 `/tpb` 也可直接打开选择页，带参数命令照常执行。选择列表每页 10 人，支持姓名搜索，发送前再次检查 UUID、可见性和在线状态。未安装 LuoTP 且启用 Essentials 的子服使用其传送命令。
- 起床战争使用 API 查询实际房间，再由玩家本人执行 `bw join`；未配置的模式明确提示未开放。`/cd bedwars` 打开模式页。既有 Citizens 导航命令进入同一入口；收藏品与成长奖励仍由原插件检查条件。小游戏使用 `mg menu`，0.5.4 开始优先显示 GalMenu。生存服还提供狐狸伙伴、再平衡说明、饮水状态和击杀广播入口。
- 切服菜单中的“第零公理：在星光抵达以前（官方多人服）”是尚未开放的独立 1.7.10 Forge 项目占位。按钮只打开说明，不发送 BungeeCord Connect，不注册实际后端或启动进程。
- 安装 Minigames 0.5.3 后，具有 `minigames.manage` 的管理员可从主菜单进入“小游戏管理”，等同于 `/mg admin`；实际操作仍由小游戏插件验权。
- 显示设置提供设备信息和菜单偏好。只有 GALDevice 当前确认符合条件且本服启用 GALTouchCombat 时，才在首页显示当前战斗偏好，并在首页和设置页提供触屏与 Java 战斗切换，执行时仍需通过两插件的资格校验。

## 菜单美术

在本目录运行 `npm install --no-save --no-package-lock sharp` 和 `python artwork/build.py`，也可用 NODE_PATH 指向已安装的 sharp。脚本先写出 SVG 控件和 HTML 设计稿，再将整张 sheet.svg 渲染为 PNG，依据 layout.json 裁切 28 个独立控件。build/art 下的 preview.png 是设计预览，游戏内的文字、被选项与布局由客户端实时绘制。面板和卡片取按钮贴图相同目录中的 panel、banner、card、hover。客户端不含玩法贴图。

将 GALHub-java.zip 合入当前服务器资源包，保留目标版本的 pack.mcmeta，重算 SHA-1。基岩端把 GALHub-bedrock.mcpack 与 BedrockMaster.mcpack 一起交给 Geyser。旧客户端在不识别资源时仍能用原生命令或背包。

LuoTP 1.0.1 的应答按钮绑定请求令牌。分享位置前二次确认，操作会拒绝传送并告诉原请求人你当前的世界和坐标。旧版 LuoTP 无法绑定令牌时，菜单不提供此选项。

安装 ShengGalaDimensions 且未被 `shenggala.dimensions.deny.play` 禁用时显示星系探索；各动作仍由原插件验证权限。

0.1.19：补全创造模式的自动返回；设置开关刷新本页，聊天接收连接代理现有 /ignoremsg 四档，击杀广播按钮操作后返回。

0.1.20：主菜单去掉重复的生存再平衡，模组玩法入口保留。聊天接收按钮显示代理真实四档状态；每次进设置查询，切换收到确认后才刷新，直接 /ignoremsg 后重新进入也同步。查询超时明确显示暂不可用，不假定默认值。请求编号与菜单会话共同防止过期回复抢占后续界面。广播设置页显示当前范围及位置。

代理 MCQQBridge 2.0.4 同步支持只读查询和带编号回执；兼容旧版一字节切换请求。通道只接受当前后端代表当前连接玩家的固定操作。

0.1.21：补全普通玩家功能的默认权限基线（galhub.common），使已展示的导航、邮件和传送入口无需另行补权。代理使用 LuckPerms 时还需启用 apply-bungee-config-permissions 以接入 BungeeCord 自身的 permissions/groups；后端 OP 不会自动变为代理管理员。基岩表单保持客户端原生控件，图标由表单按钮图片提供，避免不完整 JSON UI 替换清空原生容器。
