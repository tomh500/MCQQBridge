# GALThirst 0.1.8

面向 Spigot 26.2 和 Java 25 的饮水玩法插件。后端依赖 SpigotMasterGAL 0.4.5。Java 资源包声明兼容 Minecraft 26.2 至 26.3（格式 88.0 至 97.1）。

## 玩法

- 生存和冒险模式下有 20 点口渴值。活动增加消耗，先扣解渴储备，再扣口渴值。下界消耗更快。重连保留状态，死亡重生后恢复初始值。
- 口渴值低时限制冲刺与饱食回血，耗尽后受到脱水伤害。和平难度会自动补水。
- 双手均可用玻璃瓶、空陶碗或空水壶取水。天然水质受高度和流动状态影响。熔炉和营火可以净化瓶装水。主手拿装水容器、副手拿沙滤器时，潜行右键可提高一级水质。
- 三个黏土球合成生陶碗，熔炉烧制成陶碗。四张皮革和一根线合成水壶，装满后可饮用三次。沙子、砂砾、纸各一个合成沙滤器。低水质可能引发恶心、饥饿或中毒，牛奶和西瓜片也可补水。
- 发布通用状态栏能力的客户端收到水滴状态。其他客户端通过原版动作栏显示口渴。输入 `/thirst` 查看储备，`/thirst items` 查看取水和制作方法。管理员可用 `/thirst give <物品 ID>` 领取测试物品。

水瓶使用原版药水物品，陶碗、水壶和沙滤器使用原版红砖作为载体。建议加载随附的 Java 资源包，以显示各自的模型与水质颜色。沙滤器使用副手交互，配方和容器是 Spigot 版实现。第三方模组机器、流体管道和食物联动未覆盖。

各档瓶装水保持原版 `minecraft:potion` 和 `minecraft:water`，只增加显示名称、模型和水质标签。制泥、酿造和饮用后返还玻璃瓶由原版处理。酿成非水药剂时使用原版产物，喷溅或滞留水瓶保留水质标签。没有水质标签的水以及从坩埚取出的水按污水计算，含水瓶倒入坩埚无法抬高水质。

## GAL 接口

`galthirst:state` 支持空正文请求和服务端推送。推送在握手、饮水与每秒更新时尝试发送，客户端需通过 GAL SDK 注册同名接收事件。响应及推送均为 UTF-8 JSON，例如 `{"active":true,"thirst":20,"max":20,"reserve":5}`。该接口只读，现有 Master 客户端可复用通用菜单，专用 HUD 可以订阅这一状态。

`galthirst:hud` 保留给先前的隔离实验。服务端通过 `mastergal:content_catalog_v1` 和 `mastergal:status_row_v1` 主动将目录和水滴状态发给声明了通用能力的客户端。Java 资源包包含原创水滴图标和储备标记。

`galthirst:catalog` 接受空正文请求，返回 UTF-8 JSON。顶层包含 `version: 1`、`items` 和 `recipes`。每条配方的 `inputs` 是槽位列表，各槽位列出可替换原料。配方包含 `id`、`type`、`ticks` 和 `output`。六条配方从已注册的 Bukkit 配方读取。

物品记录的 `item` 是原版注册 ID，`id` 是自定义物品模型 ID，`tag` 对应 Bukkit PDC 的 `galthirst:item_id`。`name`、`name_color` 是显示字段。`potion`、`purity`、`servings`、`max_stack` 和 `count` 按需出现。水质整数从 0 到 3，分别代表污水、微浊水、可饮用水和净化水。容器剩余份数变化时保留模型 ID，配方查看器可按模型 ID 匹配同一水质条目。实际堆叠的 PDC 字段为 `galthirst:purity` 和 `galthirst:servings`。普通水瓶只含原版物品和药水 ID。

## 构建

使用 Java 25，在本目录执行下列命令。Spigot API 选择带依赖的 shaded 版本。

~~~powershell
./build.ps1 -SpigotJar $spigotApi -MasterJar $masterJar
python build-pack.py
~~~

输出 build/GALThirst-0.1.8.jar、GALThirst-resource-pack.zip、GALThirst.json 和 GALThirst.mcpack。后两项分别放入 Geyser 的 custom_mappings 和 packs。目录含 16 件物品、6 条配方。见[跨端指南](../../crossplay/docs/ClientContent.md)。

### 原 MOD 素材的本地构建

可用 `python build-pack.py --reference-textures <Thirst-Mod 的 assets/thirst/textures 目录>` 构建独立的 `GALThirst-reference-local-*` 文件。该模式需要 Pillow，复用生陶碗、陶碗、盛水陶碗、沙滤器，以及水滴与储备 HUD 图标。参考版本没有独立的分级水瓶或水壶贴图，这些条目沿用项目已有图形。

素材来自 [Thirst was Taken 1.19.2](https://github.com/ghen-git/Thirst-Mod/tree/31fb0e2c251b06b3c218785506b467547316cabe)。模组元数据标为 MIT，仓库中的 LICENSE 和 CREDITS 则是 Forge 模板，这一版本的贴图再分发授权无法明确确认。原图和含原图的产物只在本地构建目录使用。
