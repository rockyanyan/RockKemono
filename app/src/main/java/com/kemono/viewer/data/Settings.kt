package com.kemono.viewer.data

import android.content.Context
import android.content.SharedPreferences

/** Global settings for RockKemono. */
object Settings {
    private const val KEY_DOWNLOAD_PATH = "download_path"
    private const val KEY_DOWNLOAD_TREE = "download_tree"
    private const val KEY_ONLY_WIFI = "only_wifi"
    private const val KEY_SHOW_NSFW = "show_nsfw"
    private const val KEY_GRID_COLUMNS = "grid_columns"
    private const val KEY_HOST_IP = "host_ip"
    private const val KEY_LANGUAGE = "language"

    const val BASE_URL = "https://kemono.cr"
    // Language codes: "" = follow system, "en", "zh", "ja"
    const val LANG_SYSTEM = ""
    const val LANG_EN = "en"
    const val LANG_ZH = "zh"
    const val LANG_JA = "ja"

    private lateinit var sp: SharedPreferences

    val isInitialized: Boolean get() = ::sp.isInitialized

    fun init(context: Context) {
        sp = context.getSharedPreferences("kemono_settings", Context.MODE_PRIVATE)
    }

    var downloadPath: String
        get() = sp.getString(KEY_DOWNLOAD_PATH, "").orEmpty()
        set(value) = sp.edit().putString(KEY_DOWNLOAD_PATH, value.trim()).apply()

    /** Persisted SAF tree URI for the chosen download folder (Android 11+ scoped storage). */
    var downloadTreeUri: String
        get() = sp.getString(KEY_DOWNLOAD_TREE, "").orEmpty()
        set(value) = sp.edit().putString(KEY_DOWNLOAD_TREE, value.trim()).apply()

    var onlyWifiDownload: Boolean
        get() = sp.getBoolean(KEY_ONLY_WIFI, false)
        set(value) = sp.edit().putBoolean(KEY_ONLY_WIFI, value).apply()

    var showNsfw: Boolean
        get() = sp.getBoolean(KEY_SHOW_NSFW, true)
        set(value) = sp.edit().putBoolean(KEY_SHOW_NSFW, value).apply()

    var gridColumns: Int
        get() = sp.getInt(KEY_GRID_COLUMNS, 2).coerceIn(1, 4)
        set(value) = sp.edit().putInt(KEY_GRID_COLUMNS, value.coerceIn(1, 4)).apply()

    /** Optional pinned IP for poisoned-DNS networks; empty = use system DNS (VPN/proxy friendly). */
    var hostIp: String
        get() = sp.getString(KEY_HOST_IP, "").orEmpty().trim()
        set(value) = sp.edit().putString(KEY_HOST_IP, value.trim()).apply()

    var language: String
        get() = sp.getString(KEY_LANGUAGE, LANG_SYSTEM).orEmpty()
        set(value) = sp.edit().putString(KEY_LANGUAGE, value).apply()

    fun reset() {
        sp.edit()
            .putString(KEY_DOWNLOAD_PATH, "")
            .putString(KEY_DOWNLOAD_TREE, "")
            .putBoolean(KEY_ONLY_WIFI, false)
            .putBoolean(KEY_SHOW_NSFW, true)
            .putInt(KEY_GRID_COLUMNS, 2)
            .putString(KEY_HOST_IP, "")
            .putString(KEY_LANGUAGE, LANG_SYSTEM)
            .apply()
    }

    fun absolute(path: String): String = when {
        path.startsWith("http://") || path.startsWith("https://") -> path
        path.startsWith("//") -> "https:$path"
        path.startsWith("/") -> BASE_URL + path
        else -> "$BASE_URL/$path"
    }
}
