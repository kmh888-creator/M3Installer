package com.m3.installer.download

import android.net.Uri
import com.m3.installer.model.PixelApp

/**
 * 网页搜索兜底：商店未收录的系统组件（如「设置」），
 * 交给用户选择搜索引擎，在浏览器结果页自行进入可信下载站。
 */
object SearchEngines {

    const val BING = "bing"
    const val YANDEX = "yandex"

    data class Engine(val id: String, val label: String)

    val entries = listOf(
        Engine(BING, "必应 Bing"),
        Engine(YANDEX, "Yandex")
    )

    /** 搜索词同时给出中文名、包名与下载意图，便于定位安装包页面。 */
    fun queryFor(app: PixelApp): String =
        "${app.name} ${app.packageName} apk 下载 安装包"

    fun searchUrl(engineId: String, query: String): String {
        val q = Uri.encode(query)
        return when (engineId) {
            YANDEX -> "https://yandex.com/search/?text=$q"
            else -> "https://www.bing.com/search?q=$q"
        }
    }
}
