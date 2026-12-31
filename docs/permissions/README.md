# 权限分组

权限存放在 LuckPerms MySQL 中。正式代理和四个子服共享 `luckperms_`，开发服使用 `dev_luckperms_`。`groups.json` 记录本轮各组显式授权，插件的 OP 默认权限继续用于原有 OP。权限变更使用 LP 命令和 API。

| 组 | 继承 | 权重 | 职责 |
| --- | --- | --- | --- |
| default | 无 | 0 | 未验证访客，可打开导航、查看帮助和返回出生点 |
| builder | default | 5 | 大厅 Essentials 建造权限，限定 `server=lobby` |
| player | builder | 10 | 原 default 权限、正常玩法、传送、家园、邮件、统计和经济 |
| admin2 | player | 20 | 踢出、禁言、临时封禁、玩家查询 |
| admin3 | admin2 | 30 | 封禁、管理传送、查看背包、游戏模式、物品及时间天气管理 |

管理组通过 LP 手动分配。组名中的级别表示职责层级，原版 `ops.json` 的数字等级仍由服务端维护。四服的 `op-permission-level` 为 4。二、三级组没有 OP 授权、LP 管理通配符或 C++ 总代服主凭据。

GALHub 的默认普通权限包改为 OP 默认，LP 给 player 授予 `galhub.common`，访客只授予菜单入口。GALStatus 用 `galstatus.play` 检查建造、方块及实体交互和主动攻击，player 获得此节点，OP 使用原有 OP 默认。插件通过权限提供者查询，不根据玩家名或 Java 内的服主名单放行。

MCQQBridge 2.0.5 在白名单 API 返回有效 `allow` 后通过 LuckPerms API 保存当前会话 UUID 的 player 继承节点，并推送跨服更新。返回有效 `deny` 时移除此直接继承节点。API 故障不会当作解绑结果。历史绑定账号在部署时迁移，后续账号在登录校验或在线重检时自动同步。账号解绑后的手动管理组保留，白名单入口按解绑结果拒绝登录。

代理 LP 的 `apply-bungee-config-permissions` 设为 false。代理配置文件中的旧权限列表不再作为授权来源。C++ 总代的 QQ 服主鉴权使用其独立身份和凭据，与游戏内 LP 组分离。

开发服验收覆盖 default、player、admin2、admin3 的有效权限、各组下 OP 默认权限、普通玩家无管理权限、显式拒绝优先、访客交互拦截，以及代理 API 添加和撤销 player 节点。实际 QQ 新绑定操作仍需由真实 QQ 身份发起。
