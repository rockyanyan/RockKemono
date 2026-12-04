package com.kemono.viewer

import com.kemono.viewer.data.net.Api
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * URL construction for media.
 *
 * These are the rules the live site uses (see its bundle: `Ao = "//img.kemono.cr"`
 * and `"".concat(Ao,"/thumbnail/data").concat(path)`), and getting them wrong is
 * what made covers and the gallery fail on networks where the `n1..n4` CDN nodes
 * are unreachable while `img.kemono.cr` still answers.
 */
class MediaUrlTest {

    private val png = "/5e/ed/5eed06421a9ec787dce18f6dd8a839c2cd63c1891435a74374d15485814ad259.png"

    @Test
    fun thumbnailsUseTheImageHost() {
        // kemono.cr/thumbnail/... is challenged by ddos-guard for non-browser
        // clients; img.kemono.cr answers immediately.
        assertEquals("https://img.kemono.cr/thumbnail/data$png", Api.IMAGE_BASE + "/thumbnail/data" + png)
        assertTrue(Api.IMAGE_BASE.endsWith("img.kemono.cr"))
        assertTrue("thumbnails must not go through the origin", !Api.IMAGE_BASE.contains("//kemono.cr"))
    }

    @Test
    fun thumbForDerivesFromAnyCdnNode() {
        for (host in listOf("n1", "n2", "n3", "n4")) {
            val full = "https://$host.kemono.cr/data$png"
            assertEquals("https://img.kemono.cr/thumbnail/data$png", Api.thumbFor(full))
        }
    }

    @Test
    fun thumbForKeepsTheQueryOut() {
        val full = "https://n2.kemono.cr/data$png?f=name.png"
        assertEquals("https://img.kemono.cr/thumbnail/data$png", Api.thumbFor(full))
    }

    @Test
    fun thumbForIgnoresForeignUrls() {
        assertEquals("", Api.thumbFor("https://example.com/pic.png"))
        assertEquals("", Api.thumbFor(""))
    }
}
