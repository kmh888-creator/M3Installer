package com.m3.installer.download

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 下载来源模式：镜像源自动解析 / 手动直链 */
enum class SourceMode(val label: String) {
    MIRROR("镜像源"),
    CUSTOM("自定义链接")
}

data class DownloadPrefs(
    val mode: SourceMode = SourceMode.MIRROR,
    val mirrorId: String = MIRROR_AUTO,
    val threads: Int = DEFAULT_THREADS,
    /** SAF 目录树 URI；为空时使用应用私有下载目录 */
    val treeUri: String? = null
) {
    companion object {
        /** 智能选择：应用宝优先，未收录时自动转豌豆荚 */
        const val MIRROR_AUTO = "auto"
        const val MIRROR_TENCENT = "tencent"
        const val MIRROR_WANDOUJIA = "wandoujia"
        const val MIN_THREADS = 8
        const val MAX_THREADS = 64
        const val DEFAULT_THREADS = 16
    }
}

/** 下载设置（SharedPreferences 持久化 + StateFlow 观察） */
object DownloadSettings {

    private const val PREF_NAME = "m3_download_settings"
    private const val KEY_MODE = "mode"
    private const val KEY_MIRROR = "mirror"
    private const val KEY_THREADS = "threads"
    private const val KEY_TREE = "tree_uri"

    private lateinit var prefs: android.content.SharedPreferences

    private val _state = MutableStateFlow(DownloadPrefs())
    val state: StateFlow<DownloadPrefs> = _state.asStateFlow()

    fun init(context: Context) {
        prefs = context.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        _state.value = DownloadPrefs(
            mode = runCatching {
                SourceMode.valueOf(prefs.getString(KEY_MODE, SourceMode.MIRROR.name)!!)
            }.getOrDefault(SourceMode.MIRROR),
            mirrorId = prefs.getString(KEY_MIRROR, DownloadPrefs.MIRROR_AUTO)
                ?: DownloadPrefs.MIRROR_AUTO,
            threads = prefs.getInt(KEY_THREADS, DownloadPrefs.DEFAULT_THREADS)
                .coerceIn(DownloadPrefs.MIN_THREADS, DownloadPrefs.MAX_THREADS),
            treeUri = prefs.getString(KEY_TREE, null)
        )
    }

    fun setMode(mode: SourceMode) {
        prefs.edit().putString(KEY_MODE, mode.name).apply()
        _state.value = _state.value.copy(mode = mode)
    }

    fun setMirror(id: String) {
        prefs.edit().putString(KEY_MIRROR, id).apply()
        _state.value = _state.value.copy(mirrorId = id)
    }

    fun setThreads(threads: Int) {
        val v = threads.coerceIn(DownloadPrefs.MIN_THREADS, DownloadPrefs.MAX_THREADS)
        prefs.edit().putInt(KEY_THREADS, v).apply()
        _state.value = _state.value.copy(threads = v)
    }

    fun setTreeUri(uri: Uri?) {
        val value = uri?.toString()
        prefs.edit().putString(KEY_TREE, value).apply()
        _state.value = _state.value.copy(treeUri = value)
    }
}
