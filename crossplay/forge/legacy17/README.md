# ForgeMaster 1.7.10 / 群组服接入

Forge 10.13.4.1614，Java 8。客户端与配套服务端都安装 ForgeMaster。第零公理菜单通过 MenuApi.Protocol 接管连接。

TLS 1.2 固定 ECDHE_RSA_WITH_AES_256_GCM_SHA384。客户端只接受打包时提供的 X.509 证书，证书对应私钥由接入节点保存。默认接入端口 25566，可指定显式端口。TLS 成功后客户端发送大端 magic 0x47414c17、uint8 版本 1、uint16 MC 协议 5。接入端确认后端可连接后回复相同 magic、uint8 版本 1、uint8 接受标记 1。随后将原生双向 TCP 字节流转发给回环地址的 Forge 后端。MasterGAL 业务报文使用 Forge 1.7.10 的 MCQQ|GAL17 插件通道，在同一 TLS 通道内传输。

服务端 FML mod 列表检查要求 forgemaster；还要求 MasterGAL 协商完成，超时断开。服务端需监听 127.0.0.1，只有对应接入节点能转发。客户端身份的证明来自 TLS 内的协议响应与 FML mod 列表，改写客户端可以仿造响应。

## 构建

以整合包路径和配套接入证书为参数运行 Build.ps1。已有 0.3.22 Java 8 全量包作为基线，1.7.10 adapter 单独编译、SRG 映射后合并为 0.3.22。独立包仅带 Java 8 共用通信类及本适配器。私钥不要放入 client JAR，也不要提交到源码仓库。

## 接入进程

`java -cp ForgeMaster-1.7.10-0.3.22.jar top.luotiany1.mcqq.crossplay.Legacy17Tunnel /private/cluster.p12 /private/password.txt 25566 25567 [LuoMaster-admission-executable]`

Forge 原生子服监听 127.0.0.1:25567。独立部署和群组服部署使用相同监听进程，也可由 LuoMaster 的生命周期适配器管理此进程。提供第五个参数时，接入进程会调用 LuoMaster 的准入辅助程序，共享群服玩家名额；省略时保持独立接入。LuoMaster 当前是 HTTP 控制平面，接入进程应作为单独的受管网络节点配置。旧版 BungeeCord 代理的数据路径独立于此接入端。

## 验收

在已有开发服建立专用 Forge 1.7.10 后端后，验证两条域名接入、错误证书拒绝、无 mod 拒绝、请求应答、断线重连以及单人模式。生产部署前应验证身份文件及防火墙配置。

LuoMaster 接入示例

在管理员的实际拓扑配置中加入两个节点：

```json
{"id":"galaxy17","depends_on":[],"save":true}
{"id":"galaxy17-ingress","depends_on":["galaxy17"],"save":false}
```

生命周期适配器将 galaxy17 映射到真实 Forge 服务端，并将 galaxy17-ingress 映射到接入进程。LuoMaster 的 maintenance 会先停止入口，再保存并停止后端，然后按反序恢复。Bungee 其他子服路由仍由 Bungee 处理。当前接入只桥接原生 1.7.10 数据流及 GAL 通信，跨子服传送或共享玩家在线列表需要额外的群组侧桥接。

离线验证使用 tools/TlsProbe.java，在 Java 8 的 SSLEngine 间验证真实证书身份与加密报文，无需启动任何游戏服务。
