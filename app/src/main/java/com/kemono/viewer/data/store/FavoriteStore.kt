package com.kemono.viewer.data.store

import android.content.Context
import android.content.SharedPreferences
import com.kemono.viewer.data.model.PostCard
import org.json.JSONArray
import org.json.JSONObject

/** Local favorites (the site's favorites require login). */
object FavoriteStore {
    private const val KEY = "favorites_v2"
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        sp = context.getSharedPreferences("favorites", Context.MODE_PRIVATE)
    }

    fun all(): List<PostCard> {
        val raw = sp.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i -> readCard(arr.getJSONObject(i)) }
        }.getOrDefault(emptyList())
    }

    fun contains(key: String): Boolean = all().any { it.key == key }

    /** Returns true if now favorited. */
    fun toggle(card: PostCard): Boolean {
        val list = all()
        return if (list.any { it.key == card.key }) {
            save(list.filterNot { it.key == card.key }); false
        } else {
            save(listOf(card) + list); true
        }
    }

    fun remove(key: String) = save(all().filterNot { it.key == key })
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

    internal fun readCard(o: JSONObject): PostCard? {
        val id = o.optString("id")
        if (id.isEmpty()) return null
        return PostCard(
            id = id,
            title = o.optString("title"),
            service = o.optString("service"),
            user = o.optString("user"),
            date = o.optString("date"),
            cover = o.optString("cover"),
            excerpt = o.optString("excerpt"),
            hasVideo = o.optBoolean("hasVideo"),
            fileCount = o.optInt("fileCount"),
        )
    }
}
