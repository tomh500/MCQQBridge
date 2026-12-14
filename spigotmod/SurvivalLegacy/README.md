# 生存服兼容插件

从现有命令与本地配置重新实现，执行 build.ps1 生成三个独立插件。删除运行目录里的旧版同名插件后再装新版，保留插件数据目录。目标为 Spigot 26.2、Java 25。

- LuoTP 1.0.1 保留 tpa、tpb、tpab，读取 timeout 或 requestTimeout。每个玩家最多参与一条待处理请求，断线、撤回和超时清理双方。点击应答携带随机令牌，防止旧按钮错误同意新请求。直接使用 tpab location 的原义是拒绝并分享坐标。
- LuoProtect 1.1.1 保留 pets、player、named、shoot 四个会话开关。默认全部开启，管理权限 luoprotect.admin 默认仅 OP。保护范围沿用玩家直接造成的伤害。随 GALKillFeed 0.1.3 一起安装，后者通过 BooleanSupplier 读取广播总开关。回滚需配套回滚这两个 JAR。
- ShowGPlugin 2.0.1 保留 showg b、showg a 和 reload。支持原有根键和 bookTexts.<id>。管理员可按完整在线名指定读者。重载检查 ShowG.admin。客户端没有 Master 时打开原生书籍。
