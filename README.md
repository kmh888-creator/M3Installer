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

## 安装方式

- **系统安装**：走系统 `PackageInstaller` 会话，会弹出系统安装确认页，无需特殊权限。
- **Shizuku**：通过 Shizuku 授权后安装，需 Shizuku 服务已激活并允许本应用。
- **Root**：通过 `su` 执行 `pm install-multiple`（多分包）/ `pm install`（单包），可静默安装。

## 图标

自适应图标（Adaptive Icon）：纯白背景 + 居中黑色向下箭头，适配各启动器的圆形、方形、水滴形遮罩。

- 前景层：`res/mipmap-*/ic_launcher_foreground.png`（透明底箭头）
- 背景层：`res/values/colors.xml` 中 `ic_launcher_background = #FFFFFF`
- 兼容层：`res/mipmap-anydpi-v26/ic_launcher.xml`

## 构建环境

- Android SDK 34，Build Tools 34.0.0
- JDK 17
- Gradle 8.2.1
- Kotlin 1.9.23，Compose Compiler 1.5.11

```bash
./gradlew assembleDebug
```

输出：`app/build/outputs/apk/debug/app-debug.apk`（debug 签名，可直接安装）。

## 说明

- 本工具只安装你拥有合法授权的安装包，不绕过 Android 签名校验。
- Root / Shizuku 功能需要对应环境已就绪；未授权时会在日志中提示。
- 应用不内置任何 APK 或第三方安装包。

## 许可证

仅供学习与个人使用。
