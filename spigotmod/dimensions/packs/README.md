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
