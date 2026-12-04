package com.kemono.viewer.data.download

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** SharedPreferences-backed store for download tasks (survives process death). */
object DownloadStore {
    private const val PREF = "kemono_downloads"
    private lateinit var ctx: Context

    fun init(context: Context) { ctx = context.applicationContext }

    private val prefs get() = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun all(): List<DownloadTask> = runCatching {
        val arr = JSONArray(prefs.getString("tasks", "[]") ?: "[]")
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            DownloadTask(
                id = o.optLong("id"), url = o.optString("url"),
                fileName = o.optString("fileName"), filePath = o.optString("filePath"),
                totalBytes = o.optLong("totalBytes"), doneBytes = o.optLong("doneBytes"),
                status = o.optInt("status"), mime = o.optString("mime"),
                createdAt = o.optLong("createdAt"), error = o.optString("error"),
            )
        }.sortedByDescending { it.createdAt }
    }.getOrDefault(emptyList())

    fun upsert(task: DownloadTask) {
        val list = all().toMutableList()
        val idx = list.indexOfFirst { it.id == task.id }
        if (idx >= 0) list[idx] = task else list.add(task)
        persist(list)
    }

    fun remove(id: Long) = persist(all().filter { it.id != id })

    fun clear() = persist(emptyList())

    private fun persist(list: List<DownloadTask>) {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(JSONObject().apply {
                put("id", t.id); put("url", t.url); put("fileName", t.fileName)
                put("filePath", t.filePath); put("totalBytes", t.totalBytes)
                put("doneBytes", t.doneBytes); put("status", t.status)
                put("mime", t.mime); put("createdAt", t.createdAt); put("error", t.error)
            })
        }
        prefs.edit().putString("tasks", arr.toString()).apply()
    }
}
