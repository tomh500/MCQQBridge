# GALStatus 0.3.0

四服每 60 秒采集一次，加入、退出和正常停服时补充快照。`schema_version=2` 保留原版统计，同时增加 `tracked_online_ms`，从安装本版开始累计真实连接毫秒，包含 AFK。旧文件缺少这个字段时从零开始记录。原版游戏 tick 继续使用原统计字段。计时使用单调时钟，写盘线程读取上次累计值，重连及正常重启后接续。

BW 的 `native.bedwars1058` 读取已加载的原生缓存，包含胜负、普通及最终击杀、死亡、拆床和场次。缓存未就绪会标记不可用。QQ API 同时只读 BW 现有 SQLite 或 MySQL 历史数据，在线时优先原生缓存。原版统计与 BW 原生统计分别保留各自口径。

`scoreboard.enabled=false` 用于 BW，仅采集数据。其他子服使用统一风格，`scoreboard.yield-to-game=true` 时遇到玩法侧栏让出，玩法侧栏消失后恢复。

QQ API 使用现有 MySQL 凭据写入 `mcqq_game_statistics_snapshots`，按服、UUID、采样毫秒去重。`statistics-outbox` 保存待入库快照，确认提交后清理。历史不自动删除。`GET /v1/statistics/<UUID>/history?start=<毫秒>&end=<毫秒>&limit=200` 返回实际采样时间和截断标记，沿用 `bot_token` 鉴权。快照精度为 60 秒，活动统计应保留实际边界时间，并处理缺失基线及计数重置。

新增 `/galstats` 个人统计及原版全部统计分类导出，覆盖采集、合成、使用、拾取、丢弃、实体击杀、移动距离和累计游戏时间。原版统计随游戏账号加载，已存在的历史统计在玩家下次登录后进入导出文件。侧栏游戏时间显示小时和分钟。

每分钟在服务端线程读取在线玩家统计，退出和停服时保存离线快照，专用写盘线程通过临时文件和原子替换写入 `plugins/GALStatus/statistics/<UUID>.json`。API 兼容版本 1、2，`updated_at` 是 Unix 毫秒，原版统计使用原始计量单位，时间为 tick、距离为厘米。各子服独立保留统计，汇总方按实际用途选择统计口径。

QQ API 提供 `GET /v1/statistics/<UUID>`，沿用现有 `bot_token` Bearer 鉴权，QQ 桥与 C++ 总代可经受控后端调用此接口。默认读取 `/home/ubuntu/mcserver`，可用 API 配置 `game_statistics_root` 指定运行根目录。结果包含各服快照和 `stale`，超过三分钟的快照按离线返回。客户端游戏插件消息不能调用此服务接口。

LP 权限 `galstatus.stats` 允许查询个人统计，`galstatus.play` 允许正常建造和交互，两者默认 OP，由 LP 的 player 组授予。访客可移动及使用授权菜单，方块破坏、放置、交互和主动攻击受玩法权限检查。权限分组维护说明见 `docs/permissions`。

大厅和生存服个人状态侧栏：圣旮旯群组服、所在子服、生命/饥饿、等级、玩家/生物击杀、死亡、游戏时间、当前子服在线数和 /cd 提示，不展示服务器地址。每秒只更新变化的行；兼容 1.12.2 的行长限制。停用时恢复原计分板。

lobby 默认 false。仅大厅设置为 true，并在迁移前通过 /locate Village 确认 village-x/z。在附近寻找地面安全点，更新世界与 Essentials default/newbies 出生点；村庄半径默认 96 格，设置以该半径两倍为边长的原版可见方形边界，越界返回与此方形范围一致。加入大厅时返回村庄，空槽发放右键菜单星星，不覆盖已有物品。现有建筑和地图保持原样。

构建使用 `./build.ps1`。四服分别配置 `server-id`，BW 关闭本插件侧栏。配置与出生点是服务器运行状态，不从开发世界复制到生产。

管理员可用 `/galstatus scanvillages [中心X 中心Z]` 比较附近自然村庄：在当前 1.12.2 大厅查询结构位置，分 tick 采样 96×96 区域的地面高度、水面与平原比例，结果写入插件运行目录 village-survey.csv。过程可能生成未探索区块；不是创建另一台测试服。该勘察入口只在 1.12.2 实测，不作为新版生存服功能。

修改现有 village-x/z/radius 后 `/galstatus reload` 应用世界、Essentials 出生点及活动范围；只对大厅启用。先在本地检查村庄房屋地基和道路，不能仅凭第一个安全站立点判断整座村庄平坦。管理权限 galstatus.admin 默认仅 OP/控制台。

0.1.3：大厅启动和 reload 按 village-radius 设置实际世界边界，中心为最终安全出生点；不再把边界推到六千万格。生存服 lobby=false 不改世界边界。

0.1.4：支持 border.min-x/max-x/min-z/max-z（两角方块坐标，包含边缘方块）与 border.padding（默认 0.5）。出生点和边界中心独立；原版边界只能为正方形，以较长边包住两个方块角并加余量。启用前检查出生点也在范围内，越界返回读取实际 WorldBorder。没有显式两角配置时沿用 village-radius 的兼容行为。

构建包含纯坐标回归：两点顺序、负 Z、包含两张用户截图站位的玩家碰撞箱、出生点与越界判定。/galstatus 的权限保持仅管理员。
