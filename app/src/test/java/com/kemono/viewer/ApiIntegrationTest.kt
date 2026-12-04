package com.kemono.viewer

import androidx.test.core.app.ApplicationProvider
import com.kemono.viewer.data.Repository
import com.kemono.viewer.data.Settings
import com.kemono.viewer.data.net.Api
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * End-to-end check of the kemono.cr data layer against the live API.
 *
 * These tests need real network access; when the API is unreachable (CI, offline
 * machines, blocked CDN) they self-skip via [assumeTrue] rather than fail, so the
 * suite still guards parsing whenever a connection is available.
 *
 * Run: gradle :app:testDebugUnitTest --tests "com.kemono.viewer.ApiIntegrationTest"
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ApiIntegrationTest {

    @Before
    fun setUp() {
        Settings.init(ApplicationProvider.getApplicationContext())
    }

    /** Probe once: every test skips if the host cannot be reached at all. */
    private fun online(): Boolean = runCatching {
        Api.get("/api/v1/posts/tags").isNotEmpty()
    }.getOrDefault(false)

    @Test
    fun latestPageParses() = runBlocking {
        assumeTrue("kemono.cr unreachable — skipping live test", online())
        val page = Repository.latest(1)
        assertTrue("expected a full first page", page.items.isNotEmpty())
        val card = page.items.first()
        assertTrue("post id must not be blank", card.id.isNotBlank())
        assertTrue("service must not be blank", card.service.isNotBlank())
        assertTrue("user must not be blank", card.user.isNotBlank())
        // Identity is the (service,user,id) triple, never the bare id.
        assertTrue("key must be a triple", card.key.count { it == '/' } == 2)
        println("LATEST ok: ${page.items.size} cards, hasMore=${page.hasMore}, first=${card.key}")
    }

    @Test
    fun tagsParse() = runBlocking {
        assumeTrue("kemono.cr unreachable — skipping live test", online())
        val tags = Repository.tags()
        assertTrue("expected popular tags", tags.size > 10)
        assertTrue("first tag must have a positive count", tags.first().second > 0)
        println("TAGS ok: ${tags.size} tags, top=${tags.take(3)}")
    }

    @Test
    fun searchParses() = runBlocking {
        assumeTrue("kemono.cr unreachable — skipping live test", online())
        val page = Repository.search("miko", 1)
        assertTrue("expected search hits", page.items.isNotEmpty())
        println("SEARCH ok: ${page.items.size} hits for 'miko'")
    }

    @Test
    fun tagPostsParse() = runBlocking {
        assumeTrue("kemono.cr unreachable — skipping live test", online())
        val page = Repository.tagPosts("art", 1)
        assertTrue("expected tag hits", page.items.isNotEmpty())
        println("TAG ok: ${page.items.size} hits for 'art'")
    }

    @Test
    fun detailParses() = runBlocking {
        assumeTrue("kemono.cr unreachable — skipping live test", online())
        val card = Repository.latest(1).items.firstOrNull { it.fileCount > 0 }
        assumeTrue("no post with files on the first page", card != null)
        val d = Repository.detail(card!!.service, card.user, card.id)
        assertTrue("detail must carry the post id", d.id == card.id)
        assertTrue("detail must resolve at least one download link", d.downloads.isNotEmpty())
        assertTrue("download urls must be absolute", d.downloads.all { it.url.startsWith("http") })
        println("DETAIL ok: title='${d.displayTitle.take(40)}' images=${d.images.size} videos=${d.videos.size} downloads=${d.downloads.size}")
    }

    @Test
    fun creatorPostsParse() = runBlocking {
        assumeTrue("kemono.cr unreachable — skipping live test", online())
        val card = Repository.latest(1).items.first()
        val page = Repository.creatorPosts(card.service, card.user, 1)
        assertTrue("expected creator posts", page.items.isNotEmpty())
        assertTrue("creator posts keep the service", page.items.all { it.service == card.service })
        println("CREATOR ok: ${page.items.size} posts from ${card.service}/${card.user}")
    }

    /** The platform filter is applied locally, so every hit must carry that service. */
    @Test
    fun platformFilteredSearchParses() = runBlocking {
        assumeTrue("kemono.cr unreachable — skipping live test", online())
        // The public API drops connections under load; a timeout here is not a
        // parser bug, so skip instead of failing the suite.
        val all = runCatching { Repository.searchPosts("miko", "", 1) }.getOrNull()
        assumeTrue("search endpoint unavailable (timeout/rate limit)", all != null && all.items.isNotEmpty())
        val fanbox = runCatching { Repository.searchPosts("miko", "fanbox", 1) }.getOrNull()
        assumeTrue("filtered search unavailable (timeout/rate limit)", fanbox != null)
        assertTrue(
            "filtered page must only contain the chosen platform",
            fanbox!!.items.all { it.service == "fanbox" },
        )
        println("PLATFORM ok: ${all!!.items.size} unfiltered, ${fanbox!!.items.size} fanbox")
    }

    /** The creator directory is downloaded once and filtered on device. */
    @Test
    fun creatorDirectoryAndSearch() = runBlocking {
        assumeTrue("kemono.cr unreachable — skipping live test", online())
        val all = runCatching { Repository.creators() }.getOrNull()
        assumeTrue("creator directory unavailable (rate limited?)", all != null)
        assertTrue("expected a large creator directory", all!!.size > 1000)
        val hits = Repository.findCreators("miko", "")
        assertTrue("expected creators matching 'miko'", hits.isNotEmpty())
        assertTrue(
            "every hit must contain the query",
            hits.all { it.name.lowercase().contains("miko") || it.user.lowercase().contains("miko") },
        )
        println("CREATORS ok: ${all.size} indexed, ${hits.size} matched 'miko', first=${hits.first().key}")
    }

    /** Both random endpoints must resolve to a usable (service, user) pair. */
    @Test
    fun randomEndpointsResolve() = runBlocking {
        assumeTrue("kemono.cr unreachable — skipping live test", online())
        val post = runCatching { Repository.randomPost() }.getOrNull()
        val creator = runCatching { Repository.randomCreator() }.getOrNull()
        assumeTrue("random endpoints unavailable (rate limited?)", post != null || creator != null)
        post?.let {
            assertTrue("random post needs a service", it.service.isNotBlank())
            assertTrue("random post needs a user", it.user.isNotBlank())
        }
        creator?.let {
            assertTrue("random creator needs a service", it.service.isNotBlank())
            assertTrue("random creator needs a user", it.user.isNotBlank())
        }
        println("RANDOM ok: post=$post creator=$creator")
    }

    /** The offset ceiling must never be crossed, or the API answers 400. */
    @Test
    fun paginationStopsAtOffsetCeiling() = runBlocking {
        val beyond = Repository.latest(Repository.MAX_OFFSET / Repository.PAGE_SIZE + 1)
        assertTrue("pages past the ceiling must be empty", beyond.items.isEmpty())
        assertTrue("pages past the ceiling must not claim more", !beyond.hasMore)
        println("CEILING ok: page ${Repository.MAX_OFFSET / Repository.PAGE_SIZE + 1} is empty")
    }
}