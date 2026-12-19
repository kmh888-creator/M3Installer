# M3 Installer

Material 3 风格的 Android 多功能安装器（Jetpack Compose）。支持普通 APK 与多种多分包容器格式，可选择系统安装、Shizuku 授权安装或 Root 静默安装。

## 支持格式

| 格式 | 说明 |
| --- | --- |
| `.apk` | 单个 APK 安装包 |
| `.xapk` | XAPK 容器，内含 base APK 与 Split APK |
| `.apks` | APKS 多分包容器 |
| `.apkm` | APKM 多分包容器 |
| `.zip` | 压缩包内包含若干 APK，自动提取 |

容器内会自动提取所有 `.apk`，并把 `base.apk` 识别为主包；读取清单中的包名与版本号（若提供）。

## 安装方式与前置检测

- **系统安装**：走系统 `PackageInstaller` 会话，会弹出系统安装确认页；需要先在系统设置里允许本应用「安装未知应用」。
- **Shizuku**：通过 Shizuku 授权后安装，需 Shizuku 服务已激活并允许本应用。
- **Root**：通过 `su` 执行 `pm install-multiple`（多分包）/ `pm install`（单包），可静默安装。

每次切换安装方式或回到界面时，会按当前方式检测前置条件：

- **系统安装**：`PackageManager.canRequestPackageInstalls()`，未开启时收起安装包与日志模块，按钮跳转到本应用的未知应用安装权限页。
- **Root**：执行 `su -c id` 探测是否拿到 `uid=0`；未获取时收起模块，按钮重新触发 su 探测以唤起 Root 管理器授权弹窗。
- **Shizuku**：先检测 `Shizuku.pingBinder()` 服务是否存活，再检测 `checkSelfPermission()` 是否已授权；服务未运行时按钮拉起 Shizuku 管理器，未授权时按钮发起授权请求。

前置条件未就绪时，界面只保留「权限未就绪」卡片（开启按钮 + 重新检测文字按钮）；条件满足后才显示安装包选择、开始安装与日志模块。

## 降级安装（底部第二个标签）

底部导航分为「常规安装」与「降级安装」两栏。降级安装页通过 Shizuku 以 shell 权限执行 pm 命令覆盖旧版本：

- 单包：`pm install -d -r --user 0 <apk>`
- 多分包：`pm install-multiple -d -r --user 0 <apk...>`

`-d` 允许版本号更低的包覆盖已安装应用；XAPK / APKS / APKM / ZIP 会先在本地拆出全部 Split APK 再走 install-multiple。系统应用（如设置）在签名一致时可被旧版本覆盖，覆盖结果属于用户更新，不会改动系统分区；签名不一致、系统分区强校验或厂商限制时会在日志中报错。该页同样先检测 Shizuku 服务与授权，未就绪时只显示开启引导。

## Pixel 套件（底部第三个标签）

底部导航新增「Pixel 套件」标签，以 Material 3 界面列出 Android 10~18 机型预装应用清单：

- 目录按系统核心、影像、工具、个性化、应用等分类展示，可按 Android 版本（10~18）筛选。
- 固件核心应用（设置、相机、电话、Play 商店、Google 服务等）使用平台签名、随系统分区预装，**不可作为独立安装包下载或替换**，目录中直接标记为固件内置。
- **下载设置（右上角齿轮）**：
  - 来源切换：`镜像源`（按包名自动解析，默认接入国内可直连的豌豆荚，下载跳转阿里 CDN）/ `自定义链接`（每个应用手动填直链）。
  - 下载线程：8~64 可调，基于 HTTP Range 分片并发；服务器不支持分片时自动退化为单线程。
  - 下载路径：默认 `Android/data/com.m3.installer/files/Download`，也可通过系统文件夹选择器（SAF）指定目录并持久授权。
- 镜像解析会校验详情页包名并识别「相似应用推荐 / 已下架」页面；下载完成、安装前再用 `PackageManager` 校验实际 APK 包名，不一致直接删除并中止，避免装成推荐位的其他应用。
- 下载后的包复用常规安装链路（系统 / Shizuku / Root）；进入页面同样先检测前置权限，未就绪时下载、安装按钮禁用并给出开启引导。

> 说明：Google 未公开提供系统设置、相机等固件应用的独立 APK 下载渠道，国内应用市场也普遍不收录或已下架这类包；镜像源仅能下载其市场内真实存在且包名一致的应用，未收录时会在日志中明确提示，不会用相似应用顶替。

## 系统默认打开方式

应用已在 Manifest 中注册 `ACTION_VIEW` 与 `ACTION_SEND` 过滤器，绑定上述格式的打开入口：

- **`ACTION_VIEW`**：在系统文件管理器中点开 APK / XAPK / APKS / APKM / ZIP，选择「用其他应用打开」→ M3 Installer，文件会自动带回本应用并解析。
- **`ACTION_SEND`**：其他应用分享安装包到本应用时同样自动接收。

过滤器覆盖 `content`、`file` 两种 scheme，以及 `application/vnd.android.package-archive`、`application/octet-stream`、`application/zip` 三种 MIME；接收侧依次尝试 `intent.data`、`ClipData`、`EXTRA_STREAM`，并按扩展名过滤出受支持的格式。

## 图标

自适应图标（Adaptive Icon）：纯白背景 + 居中黑色向下箭头，适配各启动器的圆形、方形、水滴形遮罩。

- 前景层：`res/mipmap-*/ic_launcher_foreground.png`（透明底箭头）
- 背景层：`res/values/colors.xml` 中 `ic_launcher_background = #FFFFFF`

## 构建环境

- Android SDK 34，Build Tools 34.0.0
- JDK 17
- Gradle 8.2.1
- Kotlin 1.9.23，Compose Compiler 1.5.11

```bash
./gradlew assembleDebug
```

输出：`app/build/outputs/apk/debug/app-debug.apk`（debug 签名，可直接安装）。

## 版本

- `1.6.0`：Pixel 套件新增右上角下载设置（镜像源 / 自定义链接切换、8~64 线程、SAF 下载路径）；接入国内直连镜像源解析与 Range 多线程下载，下载前后双重包名校验
- `1.5.0`：底部导航新增「Pixel 套件」标签，列出 Android 10~18 预装应用，固件内置项标记锁定，可分发项支持直链下载并复用系统 / Shizuku / Root 安装链路
- `1.4.1`：日志卡片新增「复制」按钮，一键复制安装日志到剪贴板
- `1.4.0`：底部导航新增「降级安装」标签，通过 Shizuku 执行 `pm install -d -r` / `install-multiple -d -r` 覆盖旧版本（含系统应用覆盖安装）
- `1.3.0`：按安装方式检测前置条件（未知应用安装权限 / Root / Shizuku 服务与授权）；未就绪时收起安装包与日志模块，提供开启按钮与重新检测
- `1.2.0`：移除第三方文件管理器联动，改为绑定系统「用其他应用打开」/ 分享入口；去掉「所有文件访问权限」
- `1.1.0`：MT 管理器选包入口（已在 1.2.0 移除）
- `1.0.0`：首版，APK / XAPK / APKS / APKM / ZIP + 系统 / Shizuku / Root 安装

## 说明

- 本工具只安装你拥有合法授权的安装包，不绕过 Android 签名校验。
- Root / Shizuku 功能需要对应环境已就绪；未授权时会在日志中提示。
- 应用不内置任何 APK 或第三方安装包。

## 许可证

仅供学习与个人使用。
