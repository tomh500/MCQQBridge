# 圣旮旯维度底座与月面材料

用 Spigot 26.2、SpigotMasterGAL 0.4.7 和 Multiverse-Core 5.8.2 运行月面试验区。试验区采用 Bukkit 重力乘数 0.40。

## 入口

- `/space` 打开航行终端。宣告安全渲染能力的 FabricMasterGAL 或 ForgeMaster 优先显示自定义菜单，基岩通过 Floodgate 表单进入相同流程。其他 Java 客户端使用 Bukkit 库存。
- `/space gal` 使用支持该能力的 MasterGAL 菜单。Fabric 26.3 客户端修复在正常帧绘制菜单，避免打开终端时强制插入一次渲染。`/space vanilla` 强制打开原版库存。`/space chat` 通过聊天显示当前状态与命令。
- `/space status` 查询世界是否可进入。 `/space enter` 通过安全着陆点进入月面。
- `/space return` 优先返回已保存的起点。若起点已被方块阻挡，Multiverse 在附近查找可站立位置，再尝试其他可用世界的安全出生点。
- `/space items` 打开可用物品目录，`/space give <ID> [数量]` 可直接领取。默认仅管理员可领。
- `/space prospect` 查找已加载主世界区块里的锡矿。配置测试矿点后，`/space mine` 先核对矿块，再尝试传送到矿脉上方的安全地表，输出矿石坐标。
- 支持该事件的 GAL 客户端可接收 `shenggala_dimensions / server / Status`。载荷字段为 `version`、`available`、`world`、`inLunarField`。

月面保存为 Multiverse 管理世界 `shenggala_lunar_field`。当前 Spigot 26.2 实测由 Multiverse 使用世界名创建，游戏键为 `minecraft:shenggala_lunar_field`。设置 `auto-load: false` 后由插件在生成器已注册时请求 Multiverse 加载，避免重启时先尝试加载世界再注册生成器。

工作区的 Multiverse-Core 2.5.0 和 `ArenaWorlds` 属于 1.12.2 小游戏后端。本地生存服插件目录和启动日志中没有 Multiverse。此模块采用独立的 Multiverse-Core 5.8.2 在 26.2 测试，使用 `WorldManager` 的公开接口。[Multiverse-Core 5.8.2](https://modrinth.com/plugin/multiverse-core/version/de7TbcZG)

## 0.2.11 火箭整备与装备

- `/space guide` 解锁配方。铁块和两个铁锭可合成三个航行平台组件。用九块组件铺同一高度的 3 × 3，留出中心上方三格净空，手持一级、二级、三级或货运火箭右击中心部署。
- 右击部署的火箭或平台中心打开整备菜单。部署者可以从背包加注燃料或回收火箭，回收时返还余下的燃料。火箭类型、部署者、燃料随实体保存。平台被占用时，需先回收火箭才能拆除组件。
- `/space gear` 或手持装备右击可穿戴。氧气面罩占头部，供氧装置占胸部，一只氧气罐占副手。离开补给区后，氧气耗尽时会消耗装备中的气瓶，轻、中、重型气瓶分别补给 60、120、180 秒。用 `/space oxygen` 检查氧气。
- 装备和整备使用现有 GAL 菜单和服务端库存后备入口。安装候选资源包后使用同一套图标，无需为此更新客户端 Master。

月面出生点附近 9 × 9 补给区恢复氧气。可选的[动态显示扩展](../../crossplay/docs/ClientContent.md#动态显示扩展)仍由服务端下发。拒绝或撤销授权不影响耗氧及返航。

目录现有 36 件可用物品及 17 条配方。实体火箭目前支持部署、加注和回收。玩家登箭、货舱、旧版各储量及预加注子型号、完整起飞和着陆流程待实现。原有 `/space launch` 铁块平台试验入口和 `/space enter` 保留。

## 构建

使用 Java 25，在本目录运行。变量分别指向 Spigot 26.2 API、SpigotMasterGAL 0.4.7、Multiverse-Core 5.8.2 以及 Gson。

~~~powershell
./build.ps1 -SpigotApi $api -MasterJar $master -MultiverseJar $multiverse -GsonJar $gson
python packs/build_packs.py
~~~

产物为 ../build/ShengGalaDimensions-0.2.11.jar。资源包见 [packs](packs/README.md)，含本地 Legacy 素材候选包的构建方式。已合并服务器资源包时将 resource-pack.bundled 设为 true，避免重复请求。联调只通过现有开发服的 start.bat 启动。

## 首批月面材料

0.2.0 在月面新区块加入铜、锡和辉月晶矿脉，保留现有地表、着陆点和存档。着陆点周围 25×25 方块的区域不会生成矿脉。矿脉跟随世界种子，在区块边界连续。已生成的区块继续使用原地层。

| 自定义矿物 | 典型高度 | 掉落 |
| --- | ---: | --- |
| 月面铜矿 | Y 64–70 | 月面粗铜 |
| 月面锡矿 | Y 46–58 | 月面粗锡 |
| 辉月晶矿 | Y 23–44 | 辉月晶屑 |

使用合适的镐采矿。精准采集保留原矿身份，重新放置后可再开采。三种月面原料各一份，无序合成月面勘测灯。勘测灯能放置、持续照明，并在拆下后保留身份。矿物和灯采用原版载体，身份由服务端保存，原版客户端可参与。

默认种子 `426735` 的全新测试世界可在 `19 66 6`、`23 55 5`、`18 28 19` 分别找到铜、锡和辉月晶矿。已有世界先前生成过的区块保留原样，可在未探索区块测试。

`/space blocks` 显示首批可领取的建筑方块 ID，管理员可用 `/space give <ID> [数量]` 领取。隔离服通过了十种建筑方块的放置、掉落和身份核验，并验证同类半砖叠加、混合半砖拒绝以及重启后回收两块。目录对应旧版 73 个登记项，机器、网络和流体效果逐项实现。

0.2.1 的舱门使用 `pressure_hatch_frame` 和 `pressure_hatch_controller`。放置上下两格舱门，使控制器与门的下半格相邻，然后右键控制器。舱门与普通铁门保留各自行为，舱门关闭前检查门扇位置。气密、供氧网络和多格框架仍待接入。 [方块目录](src/main/java/top/luotiany1/dimensions/LunarBlockCatalog.java)

0.2.2 支持给开发环境配置独立的月面世界 `shenggala_lunar_playtest`。从着陆点向 X 正方向走到采矿坑，在 `26 67 8` 可看到露天铜矿。采集任意一种月面原料解锁原版配方书中的勘测灯。三种掉落与勘测灯通过资源包显示原创物品贴图，世界内矿块沿用可采掘的原版载体。旧月面仍可通过原世界名加载。 [资源包与客户端配置](packs/README.md)

0.2.4 的 `shenggala_lunar_terrain` 会在着陆平台之外生成三层月壤角砾岩，Java 资源包将专用载体状态映射到原创岩石模型。月面矿块和基岩版的世界表面仍使用原版外观。启用 `prospecting.world-name` 后，主世界从新区块开始在深板岩中生成小型锡矿脉。开发区原主世界已核实 `-1607 -13 -70` 附近有带服务端标记的锡矿，旧区块没有回填。

## 移植顺序

| 范围 | 进入下一阶段前的验收 |
| --- | --- |
| 方块 | 旧方块注册及元数据变体各有稳定的服务端 ID，明确实体方块、碰撞、朝向、结构状态和各端显示。普通装饰块验证放置、破坏、掉落和存盘。氧气机器、发射台、流体方块各有单独的行为验收。 |
| 物品、配方与流体 | 矿石掉落、加工原料、容器、燃料及对应配方使用相同 ID。工作台、机器、自动合成和返还容器的服务器校验各自通过。 |
| 主世界和月面生成 | 主世界矿石、油藏及结构的数据和生成器连接已经验收的方块。用固定种子和新区块验证矿脉、结构锚点、可替换方块与区块边界。在存档副本中演练再引入既有世界。 |
| 登月 | 逐项接通制造、发射台、燃料、点火、目的地、着陆、氧气和返航。验证失败回退、状态恢复及跨端输入。 |

Java 的 GAL 菜单由客户端代码绘制。Spigot 可以请求加载 Java 资源包，给该菜单提供自己的贴图、字体和图标。基岩版使用 Geyser 分发的 Bedrock 资源包和 Floodgate 表单。当前航行终端使用客户端代码与原版 UI 组件绘制，资源包主题可独立替换。
