package com.m3.installer.model

/** Android 版本（API 级别）区间：Android 10 ~ 18 */
object AndroidVersion {
    const val MIN_API = 29
    const val MAX_API = 38

    fun apiLabels(): List<Pair<Int, String>> = listOf(
        29 to "10",
        30 to "11",
        31 to "12",
        32 to "12L",
        33 to "13",
        34 to "14",
        35 to "15",
        36 to "16",
        37 to "17",
        38 to "18"
    )

    fun label(api: Int): String =
        apiLabels().firstOrNull { it.first == api }?.second ?: "API $api"
}

/**
 * Pixel 机型自带应用条目。
 *
 * @param systemApp 固件平台签名、随系统分区预装的核心应用，不可作为独立 APK 下载/替换
 * @param webSearchOnly 无商店收录，点击后改为选择搜索引擎上网查找安装包
 * @param sourceUrl 可选的直链；为空表示暂无公开独立安装包
 */
data class PixelApp(
    val name: String,
    val packageName: String,
    val category: String,
    val minApi: Int,
    val maxApi: Int,
    val systemApp: Boolean,
    val webSearchOnly: Boolean = false,
    val sourceUrl: String? = null,
    val note: String = ""
)

object PixelCatalog {

    val apps: List<PixelApp> = listOf(
        PixelApp(
            "设置", "com.android.settings", "系统核心", 29, 38, true,
            webSearchOnly = true,
            note = "系统组件无官方独立安装包，可上网搜索适配本机型/版本的安装包，下载后自行核对包名与签名。"
        ),
        PixelApp(
            "电话", "com.google.android.dialer", "系统核心", 29, 38, true,
            note = "Pixel 拨号器，随固件预装"
        ),
        PixelApp(
            "信息", "com.google.android.apps.messaging", "系统核心", 29, 38, true
        ),
        PixelApp(
            "相机", "com.google.android.GoogleCamera", "影像", 29, 38, true,
            note = "Pixel Camera 依赖 Pixel 专属影像框架与硬件"
        ),
        PixelApp(
            "相册", "com.google.android.apps.photos", "影像", 29, 38, true
        ),
        PixelApp(
            "录音机", "com.google.android.apps.recorder", "工具", 29, 38, true
        ),
        PixelApp(
            "壁纸", "com.google.android.apps.wallpaper", "个性化", 29, 38, true
        ),
        PixelApp(
            "计算器", "com.google.android.calculator", "工具", 29, 38, false
        ),
        PixelApp(
            "时钟", "com.google.android.deskclock", "工具", 29, 38, false
        ),
        PixelApp(
            "通讯录", "com.google.android.contacts", "系统核心", 29, 38, false
        ),
        PixelApp(
            "日历", "com.google.android.calendar", "工具", 29, 38, false
        ),
        PixelApp(
            "文件", "com.google.android.apps.files", "工具", 29, 38, false
        ),
        PixelApp(
            "地图", "com.google.android.apps.maps", "应用", 29, 38, false
        ),
        PixelApp(
            "Gmail", "com.google.android.gm", "应用", 29, 38, false
        ),
        PixelApp(
            "YouTube", "com.google.android.youtube", "应用", 29, 38, false
        ),
        PixelApp(
            "翻译", "com.google.android.apps.translate", "工具", 29, 38, false
        ),
        PixelApp(
            "Play 商店", "com.android.vending", "系统核心", 29, 38, true
        ),
        PixelApp(
            "Google 服务", "com.google.android.gms", "系统核心", 29, 38, true
        ),
        PixelApp(
            "Google 搜索", "com.google.android.googlequicksearchbox", "系统核心", 29, 38, true
        )
    )
}
