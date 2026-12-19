# MC QQ Images

客户端 Fabric Mod，将群服互通消息里可点击的 `[图片]` / `[表情包]` 显示为图片预览，支持 GIF 动画。**同一个 Fabric JAR** 根据游戏版本加载对应的名字映射与渲染接口。Forge 和 NeoForge 使用[各自的发行 JAR](../../multiloader/README.md)。

## 安装

1. 安装 Fabric Loader **0.20.0 或更新版本**。
2. 安装与你的 Minecraft 版本匹配的 Fabric API。
3. 将发布页中的 `[聊天栏直显图片]MCQQImages-1.2.3-fabric-universal.jar` 放进客户端 `mods` 目录并重启游戏。删除旧版 `mcqq-images` JAR，避免同一 Mod 重复安装。

只安装到客户端。Mod 自身所有类使用 Java 17 字节码。Minecraft 1.20–1.20.4 使用 Java 17，1.20.5–1.21.x 使用 Java 21，26.x 游戏本身要求 Java 25。26.4 使用 Fabric API 0.169.4+26.4；26.4 RC1 保留预览兼容。

## 兼容范围与验证状态

支持的正式版本为 **1.20–1.20.6、1.21–1.21.11、26.1、26.1.1、26.1.2、26.2、26.3、26.4**。此外提供 **26.4 RC1** 预览适配。

构建会下载并校验每个版本的官方 Minecraft 客户端、映射、Fabric intermediary 与对应 Fabric API，逐个检查本 Mod 使用的公开字段、方法、纹理构造函数和事件声明。入口没有直接 Minecraft 类型引用；1.21.x 使用每版生成的 intermediary 名字，26.x 使用官方未混淆名字。兼容代码处理旧版点击事件和原始贴图接口、1.21.2–1.21.5 的 Function 渲染接口，以及后续 RenderPipeline、GuiGraphicsExtractor 与 HUD 变化。26.4 与 26.4 RC1 使用新贴图提供器。

PNG 颜色、GIF 合成和播放时间、尺寸限制、URL 规则、反射参数分派和回调行为有自动测试。**26.2、26.3 是优先维护版本；旧版保留兼容性维护。26 个版本均通过 API 检查，通用入口与反射调度通过自动测试，26.2、26.3、26.4 另有聊天换行与预留图位测试。完整的游戏内视觉验收仍需覆盖，尤其需要检查第三方聊天 Mod 和不同渲染后端。** 初始化或渲染不兼容时记录日志并停止预览，不影响原始可点击聊天链接。

## 行为

- 识别带 `open_url` 动作的 `[图片]` / `[表情包]` 标签，无需固定群名；不扫描任意普通网址。
- 图片在聊天记录内占行并跟随消息滚动；点击预览后从缩略图展开到居中画布，画布尺寸按原图和屏幕空间计算。滚轮围绕鼠标缩放，按住左键拖动，图片边缘受画布约束；点击画布外或按 Esc 关闭，GIF 可播放。确认绘制后隐藏可识别的独立图片标签；加载失败、缓存淘汰或无法渲染时恢复标签作为备用链接。
- PNG、JPEG、GIF 可直接预览。未安装 WebP ImageIO 解码器时，WebP 保留点击链接打开。
- 后台下载和解码，纹理上传在客户端线程执行。下载上限8 MiB；最多缓存6张图片；断开服务器时释放纹理，一小时后清理缓存。
- GIF 最多 48 帧，纹理最长边不超过 2048 像素；各帧合计不超过约 800 万像素。查看器使用原图尺寸确定画布，缩放显示使用受限纹理；GIF 保留帧时长和 disposal。
- 默认仅信任 QQ 图片域名；其他服务可在 `config/mcqq-images.properties` 设置以 `/` 结尾的 `trusted-media-bases`，多个前缀用逗号分隔。重定向逐次验证。

## 构建

安装 JDK 25、Python 3.10+，将 `JAVA_HOME` 指向 JDK 后运行：

```sh
python build.py
```

产物：`build/libs/mcqq-images-1.2.3-universal.jar`。验证报告：`build/compatibility-report.json`。

`versions.lock.json` 固定官方元数据和 Fabric API 版本/摘要。构建依赖缓存在 `.cache`，不上传 Minecraft JAR、游戏素材或完整映射；发行 JAR 仅包含自己的代码和所需类的名字桥接表。首次构建需联网，下载约数百MB依赖。没有把 Fabric API、Fabric Loader 或 Minecraft 打进发行 JAR。

## 客户端验收

在目标版本的独立 Fabric 实例中安装同一个发行 JAR，进服后分别接收 PNG/JPEG、透明 PNG、GIF、纯图片和多图片消息；确认颜色、动画时间、点击链接和聊天隐藏状态。重连时旧纹理应释放；打开聊天能再看未过期的缓存。使用 Sodium/Iris 或自定义聊天 Mod 时也应单独验收。反馈问题时注明完整 Minecraft、Java、Fabric Loader/API 版本和 `latest.log` 中的 `[MCQQ Images]` 信息。

MIT License。Minecraft 属于 Mojang/Microsoft，本项目非官方。
