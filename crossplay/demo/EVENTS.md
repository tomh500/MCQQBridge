# 探险手册事件与请求

示例的应用协议版本是整数 `1`。三段式事件地址分别写作命名空间、来源系统、事件名，并区分大小写。各段支持字母、数字、下划线、点与连字符。转义后的 GAL 动作名最多 80 个 ASCII 字符。通过调用 `listenForEvent`、`notifyToClient` 或客户端 `GalEventApi` 写入三段，转义由 GAL 处理。接收端先注册回调，随后在握手中公布能力。

## 结构化事件

| 方向 | 命名空间 / 来源系统 / 事件 | 字段与含义 |
| --- | --- | --- |
| 客户端 → Spigot | `galdemo / client / OpenGuide` | `version: Integer` 必须为 1。请求打开该玩家的当前指南 |
| 客户端 → Spigot | `galdemo / client / CheckIn` | `version: Integer` 必须为 1，`worldId: String` 必须与玩家当前世界 UUID 相符。权限和重复签到由后端核对 |
| Spigot → 当前玩家 | `galdemo / server / Status` | `version: Integer`、`worldId: String`、`worldName: String`、`checkedIn: Boolean`。在 GAL 会话就绪和首次成功签到时发送 |
| Spigot → 附近玩家 | `galdemo / server / NearbyCheckIn` | `version: Integer`、`worldId: String`、`player: String`。首次成功签到后由后端发送给同世界 24 格内、已登记接收能力的其他玩家 |

结构化载荷使用 `Map<String, Object>`。GAL 数据类型包括空值、布尔值、整数、浮点数、字符串、嵌套 Map/List 和无符号 64 位 `BigInteger`。Byte/Short 按 Integer 解码，Float 按 Double 解码。使用字符串键，单个集合最多 256 项，限制嵌套深度。身份使用网络回调传入的玩家对象。示例中的 `worldId` 是状态匹配条件，真正的世界由 Bukkit 提供。

## 请求与核心菜单

| 方向 | GAL 动作 | 正文与返回 |
| --- | --- | --- |
| 客户端 → Spigot | `galdemo:status` | 请求正文为空，成功返回两个字节 `[1, checkedIn]`，第二个字节为 `0` 或 `1`。权限不足或正文非空时拒绝 |
| Spigot → 客户端 | `mastergal:client_info` | 请求正文为空。具备此内置能力的客户端返回其 Minecraft 版本的 UTF-8 文本。示例限制为 1 至 64 个常见版本字符 |
| Spigot → 客户端 | `mastergal:menu_open` | 核心保留动作。通过 `showMenu` 生成会话内菜单 ID、标题、正文和有序按钮 |
| 客户端 → Spigot | `mastergal:menu_result` | 核心保留动作。返回原菜单 ID 和零起始按钮序号，关闭使用固定状态 |

按钮序号 `0` 是签到、`1` 是检查通信能力。基岩表单使用同一组序号和独立的 PNG 图标，资源由 Geyser 在连接时分发。Bungee 路由插件消息，业务功能注册在 Spigot。业务插件调用 `showMenu` 或公开 GAL API，核心菜单包的二进制格式由 Master 管理。

## 可选客户端接入

现有 Master 有对应菜单能力时，服务端示例可以独立交付。只有希望客户端自己绘制额外界面或新增交互时，才需要把处理器实现到相应客户端能力里。可以把以下逻辑写成同一份使用 `GalApi<Minecraft>` 和 `GalEventApi<Minecraft>` 的绑定，在不同加载器的初始化入口中传入相应 Master 的 `api()`。

```java
GalEventApi<Minecraft> events = new GalEventApi<>(api);
events.listenForEvent("galdemo", "server", "Status", (client, data) -> {
    if (!Integer.valueOf(1).equals(data.get("version"))) {
        return;
    }
    if (data.get("worldId") instanceof String && client.player != null) {
        String status = Boolean.TRUE.equals(data.get("checkedIn")) ? "已签到" : "未签到";
        client.player.sendSystemMessage(Component.literal(status));
    }
});
```

客户端已有有效 `worldId` 后，可以使用以下事件把点击意图交给服务端。

```java
Map<String, Object> data = new HashMap<>();
data.put("version", 1);
data.put("worldId", worldId);
boolean submitted = events.notifyPeer(client, "galdemo", "client", "CheckIn", data);
```

`submitted` 只说明当前连接提交了事件。需要确认结果时，观察 `Status` 或再请求 `galdemo:status`。换服后清除对应连接的缓存并等待新会话。Spigot 自身的权限、库存、世界和业务规则决定操作是否成功。
