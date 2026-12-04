package com.kemono.viewer.data.model

/**
 * A post card in list views.
 *
 * Kemono identifies a post by the triple (service, user, id); the numeric id alone
 * is not unique across creators, so [key] carries the full identity.
 */
data class PostCard(
    val id: String,
    val title: String,
    val service: String,
    val user: String,
    val userName: String = "",
    val date: String = "",
    val cover: String = "",
    val excerpt: String = "",
    val hasVideo: Boolean = false,
    val fileCount: Int = 0,
) {
    val displayTitle: String get() = decodeEntities(title).ifBlank { "(untitled)" }

    /** Stable key used by favorites / history / diffing. */
    val key: String get() = "$service/$user/$id"
}

/** A creator (service + user id + display name). */
data class CreatorItem(
    val service: String,
    val user: String,
    val name: String,
    val avatar: String = "",
    val postCount: Int = 0,
) {
    val key: String get() = "$service/$user"
    val displayName: String get() = decodeEntities(name).ifBlank { key }
}

/** A download link extracted from a post (file or attachment). */
data class DownloadLink(
    val name: String,
    val url: String,
    val size: Long = 0L,
)

/** An embedded video player URL from a post. */
data class VideoEmbed(
    val url: String,
    val provider: String,
)

/** Full post detail. */
data class PostDetail(
    val id: String,
    val title: String,
    val service: String,
    val user: String,
    val userName: String,
    val url: String,
    val date: String,
    val cover: String,
    val contentHtml: String,
    val excerpt: String,
    val images: List<String>,
    val videos: List<VideoEmbed>,
    val downloads: List<DownloadLink>,
    val tags: List<String>,
    val metaLines: List<String>,
) {
    val displayTitle: String get() = decodeEntities(title).ifBlank { "(untitled)" }
    val key: String get() = "$service/$user/$id"
}

/** What `/api/v1/posts/random` and `/api/v1/artists/random` answer. */
data class RandomRef(
    val service: String,
    val user: String,
    val postId: String = "",
)

data class PagedPosts(
    val items: List<PostCard>,
    val page: Int,
    val hasMore: Boolean,
)

/** Decode common HTML entities that appear in titles and content. */
fun decodeEntities(s: String): String = s
    .replace("&#8211;", "-")
    .replace("&#8220;", "\"")
    .replace("&#8221;", "\"")
    .replace("&#8217;", "'")
    .replace("&#8216;", "'")
    .replace("&#038;", "&")
    .replace("&#039;", "'")
    .replace("&amp;", "&")
    .replace("&quot;", "\"")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&nbsp;", " ")
    .replace("&hellip;", "...")
    .replace("&mdash;", "-")
    .replace("&ndash;", "-")
