# Crossplay 开发指南

适用于 SpigotMaster 0.4.9、FabricMaster 0.4.11、ForgeMaster 0.3.10 和 NeoForgeMaster 0.1.6。先构建[探险手册](../demo/README.md)了解通信，再看[供氧](../../spigotmod/dimensions/README.md)与[饮水](../../spigotmod/GALThirst/README.md)如何共用 HUD 和配方目录。所有玩法均在独立 Spigot 插件中维护。

## 从一个插件到多个客户端

1. 在 plugin.yml 中声明 `depend: [SpigotMaster]`，编译时以 compileOnly 引入服务端 JAR。不要把 Master 或加载器依赖打入自己的插件。
2. 在主线程用 Bukkit 注册配方、监听交互、保存世界和玩家状态。注册的原型由服务端克隆。物品、实体 ID 必须以前缀“插件名转小写加冒号”开头。注册放在 onEnable，插件停用时注销。
3. Master 握手后按对端声明的动作发包。用 `/mastergalsdk` 查看玩家当前能力。换服和断线后必须重建状态，勿重用此前的能力或未完成的请求。
4. 菜单按钮、合成、消耗、放置和传送都需在服务端检查权限、库存和位置。资源包只提供素材。玩家拒绝加载或没有 Master 时，保留命令、库存菜单和原版载体。

### 基础模式

默认 `client-sdk.enabled` 为 false。事件、函数、普通菜单、Bukkit 物品和实体身份仍然可用。下面的代码放在名为 `Expedition` 的 JavaPlugin 中，示例用 Java 25。添加 Bukkit、java.util 和 `top.luotiany1.mcqq.crossplay` 相关导入。

```java
var master = (SpigotMaster) getServer().getPluginManager().getPlugin("SpigotMaster");
master.items().register(this, Map.of("expedition:sample", new ItemStack(Material.FLINT)));
master.entities().register(this, "expedition:guide", EntityType.ARMOR_STAND,
    entity -> entity.setCustomName("向导"));
master.events().listenForFunction("expedition", "server", "status",
    (player, args) -> Map.of("world", player.getWorld().getName()));
```

用 `master.items().create("expedition:sample")` 取副本，或用 `/galgive @s expedition:sample 1` 领取，权限为 `mastergal.give`。示例燧石只演示注册。正式物品要设置唯一模型 ID 和 PDC，用 register 的第三个参数传入模型读取器，才能把创造栏提交的模型还原为服务端原型。实体可用 `master.entities().spawn(id, location)` 生成、用 `identify(entity)` 查询。这里保留原版载体与服务端身份，`/minecraft:give` 和 `/minecraft:summon` 仍按服务端原版注册表解析。

事件接口沿用命名空间、系统、事件名三段地址。`listenForEvent` 对应 `notifyPeer`，`listenForFunction` 对应返回 CompletableFuture 的 `callFunction`。只有已注册匹配处理器的对端才能执行对应动作。异步返回需处理超时、断线及异常，不要在服务器主线程用 join 等待。具体映射见[事件迁移矩阵](EventCompatibility.md)。

### 原生注册与预载

支持原生注册的 Fabric、Forge 和 NeoForge 客户端在启动时会核对已配置的 `master.registry.sha256`。若本地清单与指定摘要不符、清单无法解析或预检发现 ID 已占用，本次启动使用兼容模式。已有文件会保留，更新清单时需同时更新指定摘要。

Java 客户端可在游戏启动时注册普通方块及同名方块物品、独立物品和物品展示实体类型。玩法插件可以在 Bukkit 主线程上一次声明本插件的所有类型。下例使用 `top.luotiany1.mcqq.crossplay.GalRegistry`。

```java
master.registry().register(this, new GalRegistry(List.of(
    new GalRegistry.Entry(GalRegistry.Kind.BLOCK, "expedition:ore", "minecraft:stone"),
    new GalRegistry.Entry(GalRegistry.Kind.ITEM, "expedition:sample", "minecraft:flint"),
    new GalRegistry.Entry(GalRegistry.Kind.ENTITY, "expedition:marker", "minecraft:item_display")
)));
```

再次提交会替换本插件的整批声明。插件停用时服务端移除该批声明。每个 ID 只能使用一次，命名空间须与插件小写名称相同。清单为 ASCII TSV，每行依次是类型、ID、原版载体，以制表符分隔，最多 4096 条、512 KiB。普通物品与实体身份 API 不会自动生成这些声明。

1. 启用玩法插件后执行 [`/masterregistry export`](SpigotMaster-GAL.md#注册表命令)，检查导出条目、载体和摘要。多个后端共用入口时先协调所有 ID，见[代理清单](BungeeMaster-GAL.md#代理清单)。
2. 在独立游戏配置中，将经审核的清单放到客户端 `config/mastergal/registry.tsv`。安装对应加载器的 Master 和所需依赖，完整重启游戏。清单对整个游戏进程生效，换服不会卸载条目。缺少文件时保持普通通信模式。
3. 登录后用 `/masterregistry` 对照摘要。客户端通过 `mastergal:registry_v1` 回报本地原生清单摘要或明确的 `compatibility`。摘要匹配显示 `NATIVE_REPORTED`，不一致显示 `MANIFEST_MISMATCH`。客户端明确回退显示 `COMPATIBILITY_REPORTED`。缺少有效回报时显示 `NO_REPORT`。更改清单后需重启游戏，资源包重载无法更新注册表。回报只用于诊断，不作为授权依据。

SpigotMaster 0.4.16 与 BungeeMaster 0.3.8 会对摘要不一致的客户端异步核对群服清单。代理记录的本服摘要匹配本服当前清单、客户端回报匹配全群清单时，状态更新为 `PROXY_NATIVE_REPORTED`。缺少后端清单、代理不可用或摘要不符时保留 `MANIFEST_MISMATCH`。`matches(player)` 仍只表示本服摘要精确匹配。

Spigot 维护声明和原版载体。客户端注册不会改写服务端原版注册表、世界存档或协议数字 ID。未实现双向 ID 转换时，网络传输和实际放置仍使用兼容载体，原版邻接更新仍可能影响载体。模型、贴图和语言文件由资源包提供。实体展示不包含自定义 AI，食用、工具、掉落与合成规则由玩法插件负责。客户端不下载执行服务器提供的 Java 类。

#### 可选的首次下载

默认不请求清单。也可从可信来源取得后端导出的 64 位小写 SHA-256，在客户端 JVM 参数加入 `-Dmaster.registry.sha256=<摘要>`，将占位符换成实际值。使用游戏目录作为工作目录，在尚未安装清单时连接支持 `mastergal:registry_page_v1` 的后端。看到安装成功日志后退出，移除参数并重新启动游戏。

客户端每个通信实例最多核对四次清单头，只发起一次完整下载。每次请求一页，每页最多 8192 字节。下载完成后在后台解析、比对摘要和规范编码，写入工作目录下的 `config/mastergal/registry.tsv`。已有文件不会被覆盖。目录为符号链接、文件系统不支持硬链接或校验失败时，请按上述手动预载步骤检查安装。首次连接仍使用已有注册表。

### 增强模式

在 SpigotMaster 的 config.yml 中设置下列配置，重启后生效。不要混淆独立的 `master.enabled` 控制服务。

```yaml
client-sdk:
  enabled: true
```

| 26.2、26.3、26.4 和 latest 的客户端 | 物品与配方展示 | 缺少可选依赖时 |
| --- | --- | --- |
| FabricMaster + Fabric API | 服务器创造栏、JEI 和 REI 适配 | 使用创造栏或服务端入口 |
| ForgeMaster | `/galcontent` 目录 | 暂无 JEI、REI 或专用创造栏适配 |
| NeoForgeMaster | `/galcontent`、JEI 和 REI 适配 | 目录或服务端入口，暂无专用创造栏 |
| 原版、旧适配器 | 按已协商的事件和菜单能力选择 | Bukkit 原版库存、动作栏、命令 |
| 基岩版 | BungeeMaster、Floodgate 表单 | Geyser 映射、基岩包和命令 |

前三者支持通用状态行。JEI、REI 仅在客户端实际装有兼容版本时可用。此表反映代码适配范围。当前验证包括协议测试、Fabric 模拟 JEI 调用、三端构建和 Spigot 启动，实机搜索、取物、换服、拒绝资源包与基岩交互仍需验收。

```java
// 注册一次，full 和 subset 为本插件生成的 UTF-8 JSON 字节数组。
master.sdk().content().onReadyCatalog(full, subset, player -> player.hasPermission("expedition.use"));

// 在主线程按需调用。sprite 名称来自服务器资源包。
var sprites = Map.of("full", "expedition:air/full", "half", "expedition:air/half",
                     "empty", "expedition:air/empty");
if (!master.sdk().content().row(player, "expedition:air", 10, air, 0, sprites)) {
    showVanillaStatus(player, air);
}
master.sdk().menu(player, menu, button -> handleButton(player, button),
    () -> openInventoryMenu(player));
```

`showVanillaStatus`、`handleButton` 和 `openInventoryMenu` 由玩法插件提供。离开玩法区域时用 `hide(player, "expedition:air")` 清除状态行。发包失败时应执行回退。`master.sdk().client(player).supports(GalSdk.Capability.JEI)` 查询当前快照，`refresh(player)` 异步查询加载器、游戏版本、SDK 版本与可选能力。`mastergal:sdk_profile_v1` 返回最多 256 字节的 `loader|mc|sdk|features`。客户端自报数据只能用于界面选择。

### 动态显示扩展

此能力默认关闭。它只允许在客户端执行显示指令，现支持 Fabric、Forge、NeoForge 的 26.2、26.3、26.4 和 latest 适配器。服务器中的 SpigotMaster/config.yml 需要同时启用两个开关并重启。

```yaml
client-sdk:
  enabled: true
  dynamic-extensions: true
```

首次握手时，客户端收到扩展名和 SHA-256 摘要。玩家在本地界面选择“拒绝”“仅本次”或“记住信任”。按 Esc 仅拒绝本次。拒绝后原有 HUD、指令、Bukkit 游戏规则仍有效。允许后才发起程序请求，客户端重新计算摘要、解析并校验全部指令。后续只同步数值。

- 记住的允许和拒绝绑定到玩家实际连接的服务器地址、程序 ID、协议版本和完整内容摘要。修改程序、换地址均须重新授权。代理后的后端共用入口地址，相同程序共用已保存的决定。摘要用于核对内容，不能证明服务器身份。
- 进服后用 Ctrl + F8 清除此连接收到的扩展授权和拒绝记录，立即停用，重连再选。也可以在关闭游戏后清除客户端 config/mastergal-display.properties 中的全部决定。写入失败时界面会提醒玩家。
- 每次会话最多接受 4 个扩展。每个程序最多 8 条分支，整数上限 99999。首个满足“当前值小于等于阈值”的分支绘制一行文字和进度条。阈值严格递增，末项等于最大值。没有循环、文件访问、任意方法调用或 Java 字节码加载指令。客户端执行路径固定在本地 HUD 回调中。
- `mastergal:program_offer_v1` 只公布 ID 和摘要。`mastergal:program_fetch_v1` 是授权后的单次请求，服务端重新校验资格。`mastergal:program_state_v1` 携带摘要和数值，-1 隐藏。三秒没有更新会停止绘制。`mastergal:program_stop_v1` 终止订阅。服务端不得以客户端发起请求为权限凭据。

在插件的 onEnable 阶段注册。下例以插件名 Expedition 为前提。不要依赖 HUD 作为唯一提示，保留服务端回退。

```java
var air = new GalProgram("expedition:air",
    "MAX 180\nLE 15 FF8152 氧气告急\nLE 180 65DFEA 随身氧气");
master.programs().register(this, air, p -> p.hasPermission("expedition.use"));
// 在主线程每秒更新，退出玩法时用 -1 隐藏。
master.programs().update(player, air, seconds);
```

[月面供氧](../../spigotmod/dimensions/src/main/java/top/luotiany1/dimensions/LunarLifeSupport.java) 是首个用例。程序定义在玩法插件中。Master 只解析通用规则。[协议回归测试](../../spigotmod/dimensions/src/test/java/top/luotiany1/mcqq/crossplay/LunarProgramTest.java) 通过真实 GAL 数据帧连接模拟玩家和服务端，覆盖默认关闭、同意、拒绝、摘要变更、重放、篡改、权限丢失、撤销与四档读数。尚未在三端游戏窗口中操作这些按钮。

### API 索引和可执行动作

API 索引的覆盖范围以生成时的版本表为准。`versions()` 返回加载器、游戏版本、依赖版本、文件、记录数及依赖 SHA-256。`inventory("fabric", "26.2")` 等返回按行读取的 TSV，记录所扫描包内的公开类型及可见成员签名。两者需开启增强功能并安装带索引的构建，在后台线程用 try-with-resources 关闭读取器。遇到缺失文件时降级。

索引不能描述注册时机、线程和跨端状态语义。新增能力需在公共接口定义输入、结果与回退，再由每个加载器实现并声明处理器。客户端只调用本地已安装的处理器。协议没有下载并执行任意 .class 的入口。需要初始化阶段注册的新类型须提前安装并协调服务端 ID、存档和网络编码。

## 构建与测试

从 crossplay 目录执行，使用 JDK 25 和 Python 3。基础版只需传入 Spigot API。下列路径变量由构建者设置。

```powershell
./build-server.ps1 -Component SpigotMaster -SpigotJar $spigot112
# 可选，先按下文构建所有适配器，备齐 Gradle 缓存，再生成索引
python sdk/generate.py
./build-server.ps1 -Component SpigotMaster -SpigotJar $spigot26 -JavaRelease 25 -WithApiIndex
```

索引生成器读取 GRADLE_USER_HOME 下的缓存。更换依赖后重跑生成器。未加 `-WithApiIndex` 的包仍支持所有已实现的通用动作，查询签名文件会抛出 FileNotFoundException。

Fabric 先为 26.2、26.3、26.4 和 latest 分别构建单版 Master，再编译四个适配器。下例中 `$deps` 指向按游戏版本分目录准备的依赖。Gradle 的 `sdkClasspath` 任务生成编译类路径。无需提供启动令牌。每个目录另外放入本版的 fabric-api.jar 和 jei.jar，以及用于编译的 rei.jar。26.4 和 26.4.1 构建使用 26.3 的 REI JAR，26.4.1 使用 26.4 的 JEI JAR，运行兼容性待验证。

```powershell
foreach ($mc in '26.2','26.3','26.4','26.4.1') {
    gradle -p fabric "-PminecraftTarget=$mc" build sdkClasspath
    if ($LASTEXITCODE) { throw "Fabric $mc failed" }
    python client-sdk/fabric/build.py --minecraft $mc --game-args "fabric/build/$mc/sdk-classpath.args" --fabric-api "$deps/$mc/fabric-api.jar" --master "fabric/build/$mc/libs/FabricMaster-0.4.11+$mc.jar" --jei "$deps/$mc/jei.jar" --rei "$deps/$mc/rei.jar"
    if ($LASTEXITCODE) { throw "SDK $mc failed" }
}
python fabric/build-universal.py --sdk-adapter client-sdk/build/MasterGALClientSDK-Fabric-0.1.6+26.2.jar client-sdk/build/MasterGALClientSDK-Fabric-0.1.6+26.3.jar client-sdk/build/MasterGALClientSDK-Fabric-0.1.6+26.4.jar client-sdk/build/MasterGALClientSDK-Fabric-0.1.6+26.4.1.jar
```

Forge 构建见[契约](../../CONTRACT.md)。[NeoForge 构建](../neoforge/README.md)的 viewerApiDir 指向含 `jei-neoforge-26.2.jar`、`rei-neoforge-26.2.jar`、对应 26.3 文件及 `jei-neoforge-26.4.jar` 的目录。26.4 暂用 26.3 的 REI 编译 API，REI 的 26.4 运行兼容性尚未验证。JEI 和 REI 用作编译依赖，不随 Master 分发。

从本目录用 JDK 25 运行 `./test-programs.ps1`。默认按插件描述和 Gradle 声明选择已构建的包，使用开发服 Spigot 26.3 清单中的依赖。用 `-SpigotVersion 26.2` 切换版本，或用 `-SpigotJar $spigot112` 传入包含 Bukkit 接口的完整 Spigot 1.12.2 JAR。脚本逐个加载 Fabric 通用包中的 SDK，并验证 Forge 和 NeoForge 通用包与月面插件的交互。测试使用模拟玩家，不启动服务器。

测试入口在 common/src/test、spigot/src/test 和 client-sdk/fabric/tests。`python client-sdk/compat/test.py` 验证 26.2、26.3、26.4 的屏幕绘制调用与鼠标坐标，不启动服务器。GalContentTest 需要一个超过 8192 字节、压缩后能装入单帧的目录文件。构建 Fabric 适配器时传入 `--probe-catalog` 和 `--second-catalog` 可验证两份目录是否能并存。开发服只通过对应 start.bat 启动。

## 协议字段

单帧正文最多 8192 字节。压缩前不超过 65536 字节且压缩后可装入一帧的目录可使用 gzip。更大的完整目录通过 `mastergal:catalog_offer_v1` 声明原始大小，客户端按顺序拉取。单份目录不超过 1 MiB 自动接收，超过时须先获本次许可。旧客户端可使用调用方提供的小目录。物品和配方条数仍受目录格式约束。

### 批量显示扩展

VanillaMaster 0.4.2 也使用这一套 class 显示协议和 `GalTrust`。连接 GalClient 0.1.1 的 C++ Overlay 后，在本机窗口中预览声明、选择本次或记住授权、查看状态并撤销权限。无需为原版另建服务端传输；业务按钮沿用 `galclient:overlay_result_v1`。开发服演示见 `/galdemo overlay`，该命令默认仅管理员可用。

启用上述两个 client-sdk 开关后，插件在启动时调用 `GalPrograms.registerBatch(owner, declarations, allowed)`。用 LinkedHashMap 按顺序填写本地显示 ID 和 class 文件字节。返回的 GalProgram 按同一顺序供 update 使用。每个插件一批，每次连接最多四批，每批 1 到 32 个类，每类最多 8192 字节。

现代客户端先检查整批声明，再显示一次授权页。可在原版书本中逐个检查反汇编。拒绝和仅本次允许均在断线时失效。记住信任绑定服务器地址、插件、显示 ID、顺序及每个文件的完整内容。变更后需重新确认。目录的免询问额度不适用于显示授权。

只接受空默认构造和返回固定显示规则字符串的 `public static String display()`。客户端解析常量并由本地 HUD 绘制，不定义 JVM 类，也不调用传入的方法。

## `mastergal:content_catalog_v1`

JSON 包含 `version: 1`、`namespace`、`items` 和 `recipes`。同一命名空间的新快照覆盖旧快照，空快照清除此目录。多个命名空间的目录可以同时存在。

- 物品用 `item` 指定客户端已有的原版载体 ID。自定义条目还需要该目录命名空间内的 `id` 和 `name`。可选 `name_color`、`count`、`max_stack`、`potion` 及 `pdc`。`pdc` 的键必须属于同一命名空间，值为整数或字符串。
- 配方由 `id`、`label`、`inputs` 及 `output` 描述。`inputs` 是最多九个槽位的数组，每个槽位列出可替换原料。服务器的实际判定仍由已注册的配方和玩法插件处理。
- Fabric 26.2、26.3、26.4 和 latest 把目录送进「服务器物品」创造栏。有 JEI 时，按自定义模型 ID 注册条目并关联「服务器配方」类别。目录里的同一载体可以存在多个独立条目。

## `mastergal:status_row_v1`

JSON 包含命名空间内的 `id`、`visible`、`slots`、`value`、`reserve` 和 `sprites`。这是一排最多十格的状态指示，每格两点。`sprites` 提供同一命名空间的 `full`、`half`、`empty` 以及可选的 `marker`。资源位于 Java 资源包的 `textures/gui/sprites`。状态由服务端定期刷新，断开连接或三秒没有更新后清除。
