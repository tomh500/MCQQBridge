# 圣旮旯月面材料资源包

初版四张原创 16 × 16 像素图共用一份 `sprites.json`。月面粗铜是带青绿色氧化边的橙铜楔块，月面粗锡是灰蓝色层片，辉月晶屑是带青色晶面的细长碎晶，月面勘测灯是有提手和琥珀色灯窗的仪器。

```powershell
python .\build_packs.py
```

| `dist` 产物 | 用途 |
| --- | --- |
| `shenggala-lunar-java.zip` | Java 26.2–26.3，可直接放进隔离客户端的 `resourcepacks`；服务端下发需配置可下载的 HTTP(S) 地址。 |
| `resource-pack.sha1` | Java ZIP 的下发校验值。 |
| `shenggala-lunar.mcpack` | 基岩贴图包，对应 `proxy/plugins/Geyser-BungeeCord/packs/`。 |
| `shenggala-lunar.json` | Geyser v2 物品映射，对应 `proxy/plugins/Geyser-BungeeCord/custom_mappings/`。 |

## 0.2.10 本地 Legacy 素材候选包

从 `spigotmod/dimensions` 构建到独立的本地输出目录。可选流程需要 Python Pillow 与 NumPy，默认构建沿用项目素材。候选包的贴图数据由构建器从提供的官方源码工作树读取，Git 中只维护来源、映射和哈希。

```powershell
python .\packs\build_packs.py --legacy-source '..\期望还原\星系主体-1.7.10\参考源码仓库' --output '..\build\dimensions-0.2.13-legacy-pack'
.\build.ps1
python .\packs\verify_foundation.py '..\build\ShengGalaDimensions-0.2.13.jar' '..\build\dimensions-0.2.13-legacy-pack'
```

| 使用位置 | 来源与范围 |
| --- | --- |
| 月壤角砾岩 | 使用旧版月球表层的顶面、侧面、底面贴图。Java 世界中的专用载体状态也会使用这套模型。 |
| 月面铜矿、锡矿与月岩砖楼梯 | 采用字节一致的旧版贴图，供物品模型使用。世界里的铜锡矿和楼梯当前仍由各自的原版载体状态绘制。 |
| 压缩板、芯片、鼻锥、尾翼、引擎、燃料和氧气面罩 | 使用与 1.7.10 字节一致的物品贴图。粗铜、粗锡借用对应金属锭图标，仍是各自的粗矿物品。 |
| 氧气背具和三种气瓶 | 使用官方 Legacy 的后续版本贴图。与旧版 JAR 的像素存在差异。 |
| `/space` 菜单 | 使用独立的芯片、月球和地球图标。通用菜单和原版后备入口继续提供三个操作，地球图标采用 Legacy 版本。 |
| Java 氧气 HUD | 从官方 `gui.png` 取气瓶轮廓和容量填充，裁剪区域与 1.7.10 的 RGBA 像素一致。适配当前通用 HUD 的空、半、满三种状态。 |
| 航行平台组件与整备界面（0.2.11） | 组件物品模型沿用与 1.7.10 字节一致的发射台图片，世界方块沿用磨制深板岩。火箭整备和装备界面引用已有物品图标。四种火箭各自使用对应 OBJ 模型和材质渲染的物品图标。 |
| 基础身份与贴图（0.2.13） | 190 个物品及具名变体、66 个方块的物品模型绑定已核对的 Legacy 素材，其余使用载体外观。这个数字统计绑定 ID，同一图片可能用于多个 ID。基础方块放入世界后仍按载体状态渲染。 |

辉月晶屑、辉月晶矿、月面勘测灯沿用项目贴图。模型按固定视角渲染为 64 × 64 像素的物品图标，布旗变体沿用相同的基础模型，空氧气罐沿用同规格氧气罐材质。旧版整屏 UI、三维实体模型、文字、声音和地图均未纳入候选包。基岩包提供物品图标和表单图标，氧气 HUD 仍由现有服务端后备入口提供。

`legacy-textures.json` 记录逐项来源及对照结果。构建读取官方固定提交的文件，逐项校验 SHA-256，并在生成的 ZIP 和 MCPACK 内附上 MIT 声明。旧 JAR 仅用来比对，JAR 内的独立许可未作为打包授权。候选包请单独使用，现有组合脚本只合并 `assets/`，会丢掉包内的许可文件。 [官方固定提交的 MIT 许可](https://github.com/TeamGalacticraft/Galacticraft-Legacy/blob/acec4429525eb30452298c2034d1e5d5d4b41046/LICENSE) · [官方仓库保留的历史许可](https://github.com/TeamGalacticraft/Galacticraft-Legacy/blob/acec4429525eb30452298c2034d1e5d5d4b41046/etc/OLD_LICENSE.txt)

Java 包支持资源格式 88.0–97.1，全部物品模型位于 `shenggaladimensions` 命名空间。更新对外下载地址时可沿用 DuiliSauce 的 SHA-1 文件名约定。Bedrock 更新需保留清单 UUID，同步递增 `header.version` 和 `modules[0].version`。Geyser 通过 `gameplay.enable-custom-content` 启用映射，通过 `gameplay.force-resource-packs` 要求客户端接受基岩包。 [Java 26.2](https://www.minecraft.net/en-us/article/minecraft-java-edition-26-2) · [Java 26.3](https://www.minecraft.net/en-us/article/minecraft-java-edition-26-3) · [Geyser 物品映射](https://geysermc.org/wiki/geyser/custom-items/) · [Geyser 资源包](https://geysermc.org/wiki/geyser/packs/)

0.2.8 目录现有 32 件物品。附加素材和形状同时参考 blocks.json、building-items.json 和 build_packs.py。

## 物品注册契约

Bukkit 通过 `ItemMeta#setItemModel` 为已识别的月面物品栈写入表中的完整键，原本的 PDC 身份仍用于玩法规则。Geyser 用同一 `minecraft:item_model` 值及配对载体选择映射，Bedrock 自定义物品具有相同的标识。启用专有 `item_model` 时应同步提供资源包，客户端缺少对应模型时会显示缺失模型。

| 名称 | 载体 | `minecraft:item_model` |
| --- | --- | --- |
| 月面粗铜 | `minecraft:raw_copper` | `shenggaladimensions:lunar_copper_sample` |
| 月面粗锡 | `minecraft:raw_iron` | `shenggaladimensions:lunar_tin_sample` |
| 辉月晶屑 | `minecraft:amethyst_shard` | `shenggaladimensions:lunar_crystal_shard` |
| 月面勘测灯 | `minecraft:pearlescent_froglight` | `shenggaladimensions:survey_lamp` |

## 世界方块外观

物品贴图用于库存、手持和掉落实体。矿脉与放到世界里的勘测灯会按原版载体方块状态渲染，资源包无法读取 Bukkit 存档标记来区分同状态的方块。需要只更改月面实例时，原版 Java 可用专用载体状态配套模型或独立的显示实体，Geyser 的方块映射也需要可区分的状态。带客户端 Mod 的方案可以同步月面身份和坐标，并由已安装的渲染逻辑引用资源包模型，MasterGAL 事件可传输这些数据。 [Geyser 方块映射](https://geysermc.org/wiki/geyser/custom-blocks/)

本地验证使用 Java 26.2 和 26.3 客户端 JAR 的原生资源包与物品模型解码器，四个模型都能解析，四张 PNG 都能读取。实际游戏中的基岩端持握、摆放与拆除流程仍需界面验收。

本地测试可追加 `--local-reference-jar <1.7.10 JAR 路径>`。构建器核对 3.0.12.504 文件哈希，按 block-variants.csv 和 item-variants.csv 加载贴图，并复用已有模型的渲染图。包含本地参考素材的资源包仅限本机使用，不随公开源码分发。只传 `--legacy-source` 时，依赖本地 JAR 的独立变体可能保留原版载体外观。
