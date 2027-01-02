# GALThirst 0.1.18

面向 Spigot 26.2、26.3 和 Java 25 的饮水玩法插件。后端需要 SpigotMaster，兼容旧版 SpigotMasterGAL 0.4.8。Java 资源包声明兼容 Minecraft 26.2 至 26.3（格式 88.0 至 97.1）。

`tests/verify.ps1` 默认使用 26.3 核心自带的地狱疣和火药酿造配方。使用 `-SpigotVersion 26.2` 可验证原有酿造流程。两种测试都核对各自核心的依赖清单。

## 玩法

- 生存和冒险模式下有 20 点口渴值。活动增加消耗，先扣解渴储备，再扣口渴值。下界消耗更快。重连保留状态，死亡重生后恢复初始值。
- 在 `/cd` 饮水菜单切换玩法，或使用 `/thirst off` 和 `/thirst on`。关闭后保留口渴、储备和累计消耗，隐藏水条并停止口渴惩罚；重新开启继续原值。实际切换后需等待 60 秒才能再次切换，同状态命令不刷新冷却。个人选择、原值和冷却随玩家数据保存，关闭期间死亡重生也不补水。管理员显式补满仍可修改保存值。
- 支持通用状态栏的客户端始终使用原水滴条，不以动作栏代替骑乘显示；SDK 0.1.12 修复骑乘早退和 Fabric 饥饿条锚点隐藏，旧客户端需自然重启载入更新。上下坐骑不改口渴数据。AFK 暂停消耗时仍刷新水条。
- 开启饮水时，口渴满 20 且解渴储备大于 0 才能快速自然回血；否则饱和回血间隔按玩家自身的慢回间隔下限执行（默认 80 tick，快回默认 10 tick）。口渴低于 4 仍禁止自然回血，失败的回血不扣食物或水分。回血通过核心原有 REGEN 消耗事件累计耗水，先扣储备，不重复直接扣水；关闭玩法、离线和卸载插件时还原原回血间隔。
- 口渴值低时限制冲刺与饱食回血，耗尽后每 10 秒受到 1 点脱水伤害（半颗心），生命值大于 10 点时才会扣血。和平难度会自动补水。Essentials AFK 期间暂停耗水和脱水伤害。
- 双手均可用玻璃瓶、木杯、空陶碗或空水壶取水。天然水质受高度和流动状态影响。熔炉和营火可以净化瓶装水。主手拿装水容器、副手拿滤网时，潜行右键可提高水质。
- 水瓶（含原版水瓶）、陶碗、木杯和水壶最多堆叠 64 个，包括空容器和所有水质、剩余份数。不同水质或剩余份数分别堆叠。旧物品在背包、打开的容器或拾取时自动更新；每次取水、饮用或过滤只转换一件，背包放不下时掉落转换后的物品。
- 普通滤网使用 8 次，木炭滤网使用 16 次，相同剩余次数可以堆叠。潜行过滤和工作台净化都会消耗一次使用次数。脏滤网加线可以恢复为普通滤网。
- 在背包的 2×2 合成栏左上、左下和右下放木板，一次合成 4 个木杯。单件转换后留在手上，成组使用时优先并入背包同类物品。
- 相对 0.1.17，基础耗水 ×1.60；沙漠、恶地和稀树草原及其变体的陆地上再 ×1.45（共 ×2.32）。保留当前 20000 累计阈值、储备优先、夜间 ×0.9、沙漠陆地 ×1.25、下界和抗火修正，入水不吃干旱倍率。没有恢复初版 4000 或旧版 5000 阈值。
- 发布通用状态栏能力的客户端收到水滴状态。其他客户端通过原版动作栏显示口渴。输入 `/thirst` 查看储备，`/thirst items` 查看取水和制作方法。管理员可用 `/thirst give <物品 ID>` 领取测试物品。

所有品质的水瓶使用原版药水外观。Java 资源包把 GAL 的水瓶模型 ID 指向原版药水，基岩映射只包含非药水物品。模型定义没有覆盖普通水瓶。陶碗、木杯、水壶和滤网使用红砖作为载体。

### 旧版对照

以本机提供的 [Thirst Mod 旧版](https://github.com/thetorine/thirstmod/tree/1f099ef736f981066959ed92be35369149765b95) 的 `ItemLoader.java` 和 `ThirstLogic.java` 为准。

| 项目 | GALThirst 做法 |
| --- | --- |
| 滤网 | 沿用四根木棍围住线或木炭的排法、四次使用和线修复；四档水质下提供逐级副手过滤 |
| 木杯与水壶 | 沿用五块木板 U 形与三张皮革 V 形。水壶每次恢复 3 点、装满 5 份；旧版壶的 10 段容量折半以控制随身补水量 |
| 口渴与储备 | 初始 20 点口渴和 5 点储备。每累计 20 点修正后的活动消耗先扣储备，储备不足再扣口渴。保留当前环境修正，并按上文基础和干旱倍率调整；使用现代 Bukkit 活动消耗事件 |
| 饮用 | 储备独立累加并受当前口渴值限制，溢出补水不转储备。保留新版四档水质和对应负面效果 |

旧版饮料商店、酿饮机和专用集雨器没有移植。既有陶碗和瓶装水烹饪配方保留。

各档瓶装水保持原版 `minecraft:potion` 和 `minecraft:water`，只增加显示名称、模型和水质标签。制泥、酿造和饮用后返还玻璃瓶由原版处理。酿成非水药剂时使用原版产物，喷溅或滞留水瓶保留水质标签。没有水质标签的水以及从坩埚取出的水按污水计算，含水瓶倒入坩埚无法抬高水质。

## GAL 接口

`galthirst:state` 支持空正文请求和服务端推送。推送在握手、饮水与每秒更新时尝试发送，客户端需通过 GAL SDK 注册同名接收事件。响应及推送均为 UTF-8 JSON，例如 `{"active":true,"thirst":20,"max":20,"reserve":5}`。该接口只读，现有 Master 客户端可复用通用菜单，专用 HUD 可以订阅这一状态。

`galthirst:hud` 保留给先前的隔离实验。服务端通过 `mastergal:content_catalog_v1` 和 `mastergal:status_row_v1` 主动将目录和水滴状态发给声明了通用能力的客户端。Java 资源包包含从原 MOD 图集裁切的水滴图标和储备标记。

支持压缩目录的客户端收到 23 件物品和全部 11 条配方。有序合成固定九格，空格以空数组保留，普通滤网的制作和修复分别列出。旧版 `galthirst:catalog` 空正文请求与不支持压缩的客户端保留 23 件物品和 5 条配方。

物品记录的 `item` 是原版注册 ID，`id` 是自定义物品模型 ID，`tag` 对应 Bukkit PDC 的 `galthirst:item_id`。`name`、`name_color` 是显示字段。`potion`、`purity`、`servings`、`max_stack` 和 `count` 按需出现。水质整数从 0 到 3，分别代表污水、微浊水、可饮用水和净化水。容器剩余份数变化时保留模型 ID，配方查看器可按模型 ID 匹配同一水质条目。实际堆叠的 PDC 字段为 `galthirst:purity` 和 `galthirst:servings`。普通水瓶只含原版物品和药水 ID。

## 构建

使用 Java 25，在本目录执行下列命令。Spigot API 选择带依赖的 shaded 版本。

~~~powershell
./build.ps1 -SpigotJar $spigotApi -MasterJar $masterJar
python build-pack.py
~~~

输出 build/GALThirst-0.1.18.jar、GALThirst-reference-local-resource-pack.zip、GALThirst-reference-local.json 和 GALThirst-reference-local.mcpack。后两项分别放入 Geyser 的 custom_mappings 和 packs。见[跨端指南](../../crossplay/docs/ClientContent.md)。

### 堆叠回归

先运行 `tests/verify.ps1` 检查水分和原版酿造。在现有生存开发服通过 `start.bat` 启动并加载新 JAR 后，运行 `tests/verify-stack.ps1 -ServerPid <开发服 Java PID>`。探针在该服主线程检查各水质、空杯壶及水壶 1 至 5 份容量的 64 个上限、旧物品迁移、原版水瓶、烹饪配方、主副手单件转换和满背包掉落，不创建服务器、玩家或修改世界。

0.1.13 已通过上述回归，并在开发服 SpigotMaster 0.4.10、正式服 SpigotMasterGAL 0.4.8 上完成启动检查。尚未用真实玩家逐项操作验收。

`tests/RidingToggleProbe.java` 是仅控制台可运行的开发服探针，要求现有开发服绑定 127.0.0.1，测试账号为 `QA_ThirstRide`。将其单独打成临时插件并声明 `thirstprobe` 命令后，依次运行 `thirstprobe prepare`、热重载饮水、`thirstprobe reload`、测试账号断线重连、`thirstprobe reconnect`、`thirstprobe ride`。检查关闭期间重生事件与 tick 不改数值、60 秒冷却与同状态命令、重复热重载回调数量、重连持久化、真实盔甲架/船的上下载具，以及已协商客户端不收到动作栏替代。`thirstprobe rate` 验证七种干旱群系、夜间、入水、下界和抗火的实际扣水路径；`thirstprobe regen` 直接调用现有开发服原生 FoodData.tick，验证快慢回、储备扣除与失败不扣资源，随后重载饮水并运行 `thirstprobe regenreload` 验证间隔恢复。临时载具不落盘，卸载探针时移除；完成后卸载并移出测试 JAR。该探针不启动服务器。图标的真人视觉仍需实际客户端确认。

### 原 MOD 素材的本地构建

用 `python build-pack.py --legacy-items <旧版 textures/items 目录> --reference-textures <新版 assets/thirst/textures 目录>` 生成独立的 `GALThirst-reference-local-*` 文件。旧版素材用于木杯、滤网、水壶，且 `water.png` 和 `filtered_water.png` 按旧版用途分别用于未净化和净化木杯。新版素材补充陶碗和分离的 HUD 图标。处理新版 HUD 需要 Pillow。默认从同级的期望还原目录读取两套素材。缺少素材时停止构建资源包，插件仍可单独编译。

旧版参考树未找到明确的贴图再分发条款。[Thirst was Taken 1.19.2](https://github.com/ghen-git/Thirst-Mod/tree/31fb0e2c251b06b3c218785506b467547316cabe) 元数据标为 MIT，LICENSE 和 CREDITS 则是 Forge 模板。两套原图和含原图的产物只在本地构建目录使用。
