package com.kemono.viewer.data

import com.kemono.viewer.data.model.CreatorItem
import com.kemono.viewer.data.model.DownloadLink
import com.kemono.viewer.data.model.PagedPosts
import com.kemono.viewer.data.model.PostCard
import com.kemono.viewer.data.model.PostDetail
import com.kemono.viewer.data.model.RandomRef
import com.kemono.viewer.data.model.VideoEmbed
import com.kemono.viewer.data.net.Api
import com.kemono.viewer.data.model.decodeEntities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Repository over the public kemono.cr API (`/api/v1/...`).
 *
 * Post identity is the triple (service, user, id) — the numeric id alone is only
 * unique per creator, which is why list cards carry all three.
 */
object Repository {
    /** The API serves 50 posts per page. */
    const val PAGE_SIZE = 50

    /**
     * Hard offset ceiling. `/api/v1/posts` answers 400 for `o >= 60000`
     * (measured: 50000 works, 60000 fails), so pagination must stop before it.
     */
    const val MAX_OFFSET = 50_000

    /** True once the requested page would fall outside the offset window. */
    private fun pastEnd(page: Int) = (page - 1) * PAGE_SIZE >= MAX_OFFSET

    private fun emptyPage(page: Int) = PagedPosts(emptyList(), page, false)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /**
     * Thumbnail URL.
     *
     * The site's own front end hard-codes `//img.kemono.cr` for every thumbnail
     * (`Ao` in the bundle), and that host answers 200 straight away. Asking
     * `kemono.cr/thumbnail/...` instead only works with a browser User-Agent +
     * Referer — behind ddos-guard an OkHttp-style client is challenged and the
     * request times out, which is exactly why covers never loaded.
     */
    private fun thumbUrl(path: String): String =
        if (path.isBlank()) "" else Api.IMAGE_BASE + "/thumbnail/data" + path

    /**
     * Full-size file URL. [server] is the CDN node the detail API names for this
     * file; when it is missing we fall back to the origin, which 302s onward.
     * The `?f=` query carries the original file name so downloads keep it.
     */
    private fun fileUrl(path: String, server: String = "", name: String = ""): String {
        if (path.isBlank()) return ""
        val base = server.ifBlank { Api.BASE }
        val q = if (name.isBlank()) "" else "?f=" + enc(name)
        return base + "/data" + path + q
    }

    /** First usable attachment path, used as the grid cover. */
    private fun coverPath(o: JSONObject): String {
        val atts = o.optJSONArray("attachments")
        if (atts != null) {
            for (i in 0 until atts.length()) {
                val a = atts.optJSONObject(i) ?: continue
                val p = a.optString("path")
                if (p.isNotEmpty() && isImage(p)) return p
            }
        }
        val file = o.optJSONObject("file")
        val fp = file?.optString("path").orEmpty()
        if (fp.isNotEmpty() && isImage(fp)) return fp
        // Fall back to the first attachment whatever it is (video posts).
        if (atts != null && atts.length() > 0) return atts.optJSONObject(0)?.optString("path").orEmpty()
        return fp
    }

    private fun isImage(p: String): Boolean {
        val l = p.lowercase()
        return l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png") ||
            l.endsWith(".webp") || l.endsWith(".gif") || l.endsWith(".avif") || l.endsWith(".bmp")
    }

    private fun isVideo(p: String): Boolean {
        val l = p.lowercase()
        return l.endsWith(".mp4") || l.endsWith(".webm") || l.endsWith(".mkv") || l.endsWith(".mov")
    }

    private fun parseCard(o: JSONObject): PostCard {
        val file = o.optJSONObject("file")
        val atts = o.optJSONArray("attachments")
        val video = (file?.optString("path").orEmpty().let { isVideo(it) }) ||
            (atts != null && (0 until atts.length()).any {
                isVideo(atts.optJSONObject(it)?.optString("path").orEmpty())
            })
        val count = (atts?.length() ?: 0) + if (file?.optString("path").orEmpty().isNotEmpty()) 1 else 0
        return PostCard(
            id = o.optString("id"),
            title = o.optString("title"),
            service = o.optString("service"),
            user = o.optString("user"),
            date = o.optString("published"),
            cover = thumbUrl(coverPath(o)),
            excerpt = stripHtml(o.optString("substring")),
            hasVideo = video,
            fileCount = count,
        )
    }

    private fun stripHtml(s: String): String =
        decodeEntities(s.replace(Regex("<[^>]*>"), " ")).replace(Regex("\\s+"), " ").trim()

    private fun parsePosts(json: JSONObject, page: Int): PagedPosts {
        val arr = json.optJSONArray("posts") ?: JSONArray()
        val items = ArrayList<PostCard>(arr.length())
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { items.add(parseCard(it)) }
        }
        // `count`/`true_count` are only meaningful for the unfiltered feed; for `tag`/`q`
        // queries the API returns junk values (8, 449, 1 ...) for the same tag at different
        // offsets, so the only trustworthy signal is "did we get a full page back".
        val fullPage = items.size >= PAGE_SIZE
        val hasMore = fullPage && !pastEnd(page + 1)
        return PagedPosts(items, page, hasMore)
    }

    /** Newest posts across all creators. */
    suspend fun latest(page: Int): PagedPosts = withContext(Dispatchers.IO) {
        if (pastEnd(page)) return@withContext emptyPage(page)
        val offset = (page - 1) * PAGE_SIZE
        parsePosts(Api.json("/api/v1/posts?o=$offset"), page)
    }

    /** Keyword search (`q`) or tag filter (`tag`). */
    suspend fun search(query: String, page: Int): PagedPosts = withContext(Dispatchers.IO) {
        if (pastEnd(page)) return@withContext emptyPage(page)
        val offset = (page - 1) * PAGE_SIZE
        parsePosts(Api.json("/api/v1/posts?q=${enc(query.trim())}&o=$offset"), page)
    }

    /** Posts carrying an exact tag. */
    suspend fun tagPosts(tag: String, page: Int): PagedPosts = withContext(Dispatchers.IO) {
        if (pastEnd(page)) return@withContext emptyPage(page)
        val offset = (page - 1) * PAGE_SIZE
        parsePosts(Api.json("/api/v1/posts?tag=${enc(tag)}&o=$offset"), page)
    }

    /** Posts from one creator. */
    suspend fun creatorPosts(service: String, user: String, page: Int): PagedPosts = withContext(Dispatchers.IO) {
        if (pastEnd(page)) return@withContext emptyPage(page)
        val offset = (page - 1) * PAGE_SIZE
        val arr = Api.jsonArray("/api/v1/$service/user/$user/posts?o=$offset")
        val items = ArrayList<PostCard>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            // Creator endpoints omit service/user in some versions; fill them in.
            if (o.optString("service").isEmpty()) o.put("service", service)
            if (o.optString("user").isEmpty()) o.put("user", user)
            items.add(parseCard(o))
        }
        PagedPosts(items, page, items.size >= PAGE_SIZE)
    }

    /** A random post for the home banner, chosen from a random offset. */
    suspend fun randomBanner(): PostCard? = withContext(Dispatchers.IO) {
        val maxOffset = 20_000
        val offset = (0 until 20).random() * 50
        runCatching {
            val json = Api.json("/api/v1/posts?o=${offset.coerceAtMost(maxOffset)}")
            val arr = json.optJSONArray("posts") ?: return@runCatching null
            val withCover = (0 until arr.length())
                .mapNotNull { arr.optJSONObject(it) }
                .map { parseCard(it) }
                .filter { it.cover.isNotEmpty() }
            withCover.randomOrNull()
        }.getOrNull()
    }

    /** Popular tags with post counts (the Explore screen). */
    suspend fun tags(): List<Pair<String, Int>> = withContext(Dispatchers.IO) {
        val arr = Api.jsonArray("/api/v1/posts/tags")
        val out = ArrayList<Pair<String, Int>>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val tag = o.optString("tag")
            if (tag.isNotEmpty()) out.add(tag to o.optInt("post_count"))
        }
        out
    }

    /** Creator profile (display name + avatar). */
    suspend fun profile(service: String, user: String): CreatorItem? = withContext(Dispatchers.IO) {
        runCatching {
            val o = Api.json("/api/v1/$service/user/$user/profile")
            CreatorItem(
                service = service,
                user = user,
                name = o.optString("name"),
                avatar = fileUrl(o.optString("avatar")),
                postCount = o.optInt("post_count"),
            )
        }.getOrNull()
    }

    /**
     * Full post detail.
     *
     * The detail payload is richer than the list one: it carries `attachments`,
     * `previews` and `videos` arrays where each entry names the CDN `server` that
     * actually holds the bytes, so downloads can skip the redirect chain.
     */
    suspend fun detail(service: String, user: String, id: String): PostDetail = withContext(Dispatchers.IO) {
        val root = Api.json("/api/v1/$service/user/$user/post/$id")
        parseDetail(root, service, user, id)
    }

    private suspend fun parseDetail(root: JSONObject, service: String, user: String, id: String): PostDetail {
        val post = root.optJSONObject("post") ?: root
        val title = post.optString("title")
        val contentHtml = post.optString("content")
        val published = post.optString("published")

        val images = LinkedHashSet<String>()
        val videos = mutableListOf<VideoEmbed>()
        val downloads = mutableListOf<DownloadLink>()

        // Preferred media arrays from the detail endpoint.
        val previews = root.optJSONArray("previews")
        val atts = root.optJSONArray("attachments")
        val vids = root.optJSONArray("videos")

        if (atts != null) {
            for (i in 0 until atts.length()) {
                val a = atts.optJSONObject(i) ?: continue
                val path = a.optString("path")
                if (path.isEmpty()) continue
                val server = a.optString("server")
                val name = a.optString("name").ifEmpty { path.substringAfterLast('/') }
                val url = fileUrl(path, server, name)
                if (isImage(path)) images.add(url)
                if (isVideo(path)) videos.add(VideoEmbed(url, "video"))
                downloads.add(DownloadLink(name, url))
            }
        }

        // The post's own file (a video or a full-size image).
        val file = post.optJSONObject("file")
        val filePath = file?.optString("path").orEmpty()
        if (filePath.isNotEmpty()) {
            val name = file?.optString("name").orEmpty().ifEmpty { filePath.substringAfterLast('/') }
            val url = fileUrl(filePath, name = name)
            if (isImage(filePath)) images.add(url)
            if (isVideo(filePath)) videos.add(VideoEmbed(url, "video"))
            if (downloads.none { it.url == url }) downloads.add(0, DownloadLink(name, url))
        }

        // Fall back to embedded <img>/<a> in the HTML content for older posts.
        if (images.isEmpty() && contentHtml.isNotEmpty()) {
            Regex("<img[^>]+src=['\"]([^'\"]+)['\"]", RegexOption.IGNORE_CASE)
                .findAll(contentHtml).forEach { m ->
                    val src = m.groupValues[1]
                    if (src.startsWith("http") && isImage(src)) images.add(src)
                }
        }
        if (previews != null) {
            for (i in 0 until previews.length()) {
                val p = previews.optJSONObject(i) ?: continue
                val path = p.optString("path")
                if (path.isEmpty()) continue
                val url = fileUrl(path, p.optString("server"), p.optString("name"))
                if (isImage(path)) images.add(url)
            }
        }

        // Embeds (youtube / streamable ...) surfaced as external players.
        val embed = post.optJSONObject("embed")
        if (embed != null) {
            val url = embed.optString("url")
            if (url.startsWith("http")) {
                val host = runCatching { java.net.URI(url).host }.getOrDefault("embed")
                videos.add(VideoEmbed(url, host))
            }
        }

        val tagsArr = post.optJSONArray("tags")
        val tags = mutableListOf<String>()
        if (tagsArr != null) {
            for (i in 0 until tagsArr.length()) {
                val t = tagsArr.optJSONObject(i)?.optString("tag").orEmpty()
                if (t.isNotEmpty()) tags.add(t)
            }
        }

        val metaLines = mutableListOf<String>()
        val userName = runCatching { profile(service, user)?.name }.getOrNull().orEmpty()
        if (userName.isNotEmpty()) metaLines.add("$userName ($service)")
        if (published.isNotEmpty()) metaLines.add(published.take(10))

        val cover = images.firstOrNull().orEmpty()

        return PostDetail(
            id = id,
            title = title,
            service = service,
            user = user,
            userName = userName,
            url = "${Api.BASE}/$service/user/$user/post/$id",
            date = published,
            cover = cover,
            contentHtml = contentHtml,
            excerpt = stripHtml(post.optString("substring")),
            images = images.toList(),
            videos = videos,
            downloads = downloads,
            tags = tags,
            metaLines = metaLines,
        )
    }

    /**
     * Every platform the site mirrors, in the order the official UI lists them.
     * Used by the search platform filter.
     */
    val SERVICES = listOf(
        "patreon", "fanbox", "gumroad", "discord",
        "fantia", "boosty", "subscribestar", "dlsite", "afdian",
    )

    /**
     * Posts matching [query], optionally narrowed to one [service].
     *
     * The upstream API accepts a `service` parameter but ignores it for `/posts`
     * (measured: identical payload with and without it), so the filter is applied
     * to the page we just received. That keeps results correct without extra
     * requests; a page simply yields fewer cards when a platform is selected.
     */
    suspend fun searchPosts(query: String, service: String, page: Int): PagedPosts =
        withContext(Dispatchers.IO) {
            if (pastEnd(page)) return@withContext emptyPage(page)
            val offset = (page - 1) * PAGE_SIZE
            val q = query.trim()
            val path = if (q.isEmpty()) "/api/v1/posts?o=$offset"
            else "/api/v1/posts?q=${enc(q)}&o=$offset"
            val parsed = parsePosts(Api.json(path), page)
            if (service.isEmpty()) parsed
            else parsed.copy(items = parsed.items.filter { it.service == service })
        }

    // ---- creator index (the site filters its 108k-entry list client-side) ----

    @Volatile private var creatorIndex: List<CreatorItem>? = null
    @Volatile private var creatorIndexAt: Long = 0L

    private fun creatorItemOf(o: JSONObject) = CreatorItem(
        service = o.optString("service"),
        user = o.optString("id"),
        name = o.optString("name"),
    )

    /**
     * The full creator directory.
     *
     * `/api/v1/creators` has no server-side search and answers with every creator
     * in one ~3.4 MB gzipped array, so it is fetched once and cached in memory;
     * filtering then happens locally, exactly like the official web UI does.
     */
    suspend fun creators(forceRefresh: Boolean = false): List<CreatorItem> = withContext(Dispatchers.IO) {
        val cached = creatorIndex
        val fresh = System.currentTimeMillis() - creatorIndexAt < 30 * 60 * 1000L
        if (!forceRefresh && cached != null && fresh) return@withContext cached
        val arr = JSONArray(Api.getLarge("/api/v1/creators"))
        val out = ArrayList<CreatorItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val c = creatorItemOf(o)
            if (c.user.isNotEmpty()) out.add(c)
        }
        creatorIndex = out
        creatorIndexAt = System.currentTimeMillis()
        out
    }

    /** Local creator search over the cached directory. */
    suspend fun findCreators(query: String, service: String, limit: Int = 60): List<CreatorItem> {
        val all = creators()
        val q = query.trim().lowercase()
        return all.asSequence()
            .filter { service.isEmpty() || it.service == service }
            .filter {
                if (q.isEmpty()) true
                else it.name.lowercase().contains(q) || it.user.lowercase().contains(q)
            }
            .take(limit)
            .toList()
    }

    /** A random post anywhere on the site. */
    suspend fun randomPost(): RandomRef? = withContext(Dispatchers.IO) {
        runCatching {
            val o = Api.json("/api/v1/posts/random")
            RandomRef(
                service = o.optString("service"),
                user = o.optString("artist_id"),
                postId = o.optString("post_id"),
            )
        }.getOrNull()?.takeIf { it.service.isNotEmpty() && it.user.isNotEmpty() }
    }

    /** A random creator. */
    suspend fun randomCreator(): RandomRef? = withContext(Dispatchers.IO) {
        runCatching {
            val o = Api.json("/api/v1/artists/random")
            RandomRef(service = o.optString("service"), user = o.optString("artist_id"))
        }.getOrNull()?.takeIf { it.service.isNotEmpty() && it.user.isNotEmpty() }
    }

    /** A random post that has a cover image, for the home banner. */
    suspend fun randomCoveredPost(): PostCard? = withContext(Dispatchers.IO) {
        repeat(3) {
            val ref = randomPost() ?: return@repeat
            if (ref.postId.isEmpty()) return@repeat
            val card = runCatching {
                parseDetail(Api.json("/api/v1/${ref.service}/user/${ref.user}/post/${ref.postId}"),
                    ref.service, ref.user, ref.postId)
            }.getOrNull() ?: return@repeat
            if (card.cover.isNotEmpty()) {
                return@withContext PostCard(
                    id = card.id, title = card.title, service = card.service,
                    user = card.user, userName = card.userName, date = card.date,
                    cover = card.cover, excerpt = card.excerpt,
                    hasVideo = card.videos.isNotEmpty(), fileCount = card.images.size,
                )
            }
        }
        null
    }
}
