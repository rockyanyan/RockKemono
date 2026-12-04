package com.kemono.viewer.data.store

import android.content.Context
import android.content.SharedPreferences
import com.kemono.viewer.data.model.PostCard
import org.json.JSONArray
import org.json.JSONObject

/** Recently viewed posts. */
object HistoryStore {
    private const val KEY = "history_v2"
    private const val MAX = 120
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        sp = context.getSharedPreferences("history", Context.MODE_PRIVATE)
    }

    fun all(): List<PostCard> {
        val raw = sp.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i -> FavoriteStore.readCard(arr.getJSONObject(i)) }
        }.getOrDefault(emptyList())
    }

    fun add(card: PostCard) {
        save((listOf(card) + all().filterNot { it.key == card.key }).take(MAX))
    }

    fun clear() = sp.edit().remove(KEY).apply()

    private fun save(list: List<PostCard>) {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(JSONObject().apply {
                put("id", c.id); put("title", c.title)
                put("service", c.service); put("user", c.user)
                put("date", c.date); put("cover", c.cover); put("excerpt", c.excerpt)
                put("hasVideo", c.hasVideo); put("fileCount", c.fileCount)
            })
        }
        sp.edit().putString(KEY, arr.toString()).apply()
    }
}
