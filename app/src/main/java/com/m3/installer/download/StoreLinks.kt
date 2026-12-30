package com.m3.installer.download

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 镜像源未收录时的「单独下载链接」出口。
 *
 * 只生成国内可直连或手机上已安装商店的官方详情页，不接入需要翻墙的站点。
 * Play 商店优先尝试 market:// 协议，无 Play 时回退网页。
 */
object StoreLinks {

    data class Link(val label: String, val url: String, val market: Boolean = false)

    fun links(pkg: String): List<Link> = listOf(
        Link("Play 商店（官方）", "market://details?id=$pkg", market = true),
        Link("Play 商店网页", "https://play.google.com/store/apps/details?id=$pkg"),
        Link("应用宝", "https://sj.qq.com/appdetail/$pkg"),
        Link("豌豆荚", "https://www.wandoujia.com/apps/$pkg"),
        Link("豌豆荚历史版本", "https://www.wandoujia.com/apps/$pkg/history"),
        Link("小米应用商店", "https://app.mi.com/details?id=$pkg")
    )

    fun open(context: Context, link: Link): Boolean {
        val uri = Uri.parse(link.url)
        val intent = Intent(Intent.ACTION_VIEW, uri)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            if (link.market && intent.resolveActivity(context.packageManager) == null) {
                val web = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=${uri.getQueryParameter("id")}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(web)
            } else {
                context.startActivity(intent)
            }
            true
        }.getOrDefault(false)
    }
}
