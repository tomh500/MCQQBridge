# 权限分组

权限存放在 LuckPerms MySQL 中。正式代理和四个子服共享 `luckperms_`，开发服使用 `dev_luckperms_`。`groups.json` 记录本轮各组显式授权，插件的 OP 默认权限继续用于原有 OP。权限变更使用 LP 命令和 API。

| 组 | 继承 | 权重 | 职责 |
| --- | --- | --- | --- |
| default | 无 | 0 | 未验证访客，可打开导航、查看帮助和返回出生点 |
| builder | default | 5 | 生存服建造组，限定 `server=survival`，生存服不安装 AntiBuild |
| player | default，生存服另继承 builder | 10 | 原 default 权限、正常玩法、传送、家园、邮件、统计和经济 |
| admin2 | player | 20 | 踢出、禁言、临时封禁、玩家查询 |
| admin3 | admin2 | 30 | 封禁、管理传送、查看背包、游戏模式、物品及时间天气管理 |

管理组通过 LP 手动分配。组名中的级别表示职责层级，原版 `ops.json` 的数字等级仍由服务端维护。四服的 `op-permission-level` 为 4。二、三级组没有 OP 授权、LP 管理通配符或 C++ 总代服主凭据。

GALHub 的默认普通权限包改为 OP 默认，LP 给 player 授予 `galhub.common`，访客只授予菜单入口。GALStatus 用 `galstatus.play` 检查建造、方块及实体交互和主动攻击，player 获得此节点，OP 使用原有 OP 默认。插件通过权限提供者查询，不根据玩家名或 Java 内的服主名单放行。

MCQQBridge 2.0.5 在白名单 API 返回有效 `allow` 后通过 LuckPerms API 保存当前会话 UUID 的 player 继承节点，并推送跨服更新。返回有效 `deny` 时移除此直接继承节点。API 故障不会当作解绑结果。历史绑定账号在部署时迁移，后续账号在登录校验或在线重检时自动同步。账号解绑后的手动管理组保留，白名单入口按解绑结果拒绝登录。

代理 LP 的 `apply-bungee-config-permissions` 设为 false。代理配置文件中的旧权限列表不再作为授权来源。C++ 总代的 QQ 服主鉴权使用其独立身份和凭据，与游戏内 LP 组分离。

开发服验收覆盖 default、player、admin2、admin3 的有效权限、各组下 OP 默认权限、普通玩家无管理权限、显式拒绝优先、访客交互拦截，以及代理 API 添加和撤销 player 节点。实际 QQ 新绑定操作仍需由真实 QQ 身份发起。

MCQQBridge 2.0.6 与 MCQQSpigot 2.0.3 同步 Essentials 和 BungeeChat 的限时禁言、永久禁言及解除状态。大厅和生存的 `/mute`、`/unmute` 交给所在子服的 Essentials 执行，保留 Essentials 的权限检查和时间语法。`admin2` 增加 `essentials.mute.offline`，用于管理其他子服的玩家，`admin3` 继承此权限。代理原生禁言变更每秒同步到子服，子服没有在线消息载体时在下一次玩家连接后收敛。

认证使用每子服独立的 32 字节随机密钥和标准 HMAC-SHA256。代理运行目录保存 `MCQQBridge/mute-sync-keys.json`，内容为代理子服名称到 Base64 密钥的映射。子服运行目录保存 `MCQQSpigot/mute-sync.key`，内容为对应密钥。消息包含时间戳、操作 ID 和状态修订号，重发使用相同操作 ID。子服待确认变更和代理修订状态保存在各自运行目录，密钥、数据库凭据和这些运行数据均不进入源码。

群服邮件限流在两服的 MCQQSpigot 配置中启用 `mail-rate-limit.enabled`，`per-minute` 为 100，正式 `table-prefix` 为 `mcqq_mail_rate_`，开发使用 `dev_mcqq_mail_rate_`。邮件独立连接既有 `storage.sql` 配置中的 MySQL，共享表名前缀，通用键值存储可继续使用 YAML。事务锁定 guard 的单行，按数据库时间清理 60 秒前的 entries，再预留投递额度，重试使用稳定 UUID。表中只有投递标识和时间，邮件正文仍保存在 Essentials。

数据库事务运行在已有存储工作线程，通过固定且校验参数的 SQL 批次减少网络往返。邮件事件最多等待 100 毫秒，数据库异常、初始化未完成或超时均取消投递，未知结果保守占用额度。本服核心补丁检查实际投递结果，取消的邮件不会返回错误成功提示，插件随后补充具体失败原因。群发先报告排队，结束后报告成功和失败数量。配置原生 `mails-per-minute` 为 1000000，实际群服额度由共享事务控制。已有其他插件取消的邮件不会申请额度。

两服 Essentials 开启中文提示、交易和余额更新日志、UUID 日志和默认支付确认，关闭牛奶桶彩蛋。生存服 `respawn-listener-priority` 为 `none`。登录无新邮件提醒保留。EssentialsXChat 停用，私聊、回复、忽略的全部 Essentials 别名和命名空间入口列入禁用配置，由现有代理聊天处理。大厅核心本地补丁为 `2.22.1+local.1`，生存核心为 `2.22.1+local.2`，修复 Trade 日志查询名字缓存前缺少标准化的问题，配套模块只同步版本标记。
