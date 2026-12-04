package com.kemono.viewer.data.net

import android.util.Log
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * kemono.cr API client.
 *
 * Important quirks of the upstream API:
 *  - It rejects plain JSON clients; every request must send `Accept: text/css`
 *    (the site does this to dodge scrapers that sniff content type).
 *  - Media lives on rotating CDN nodes (n1..n4.kemono.cr); the detail API tells
 *    us which `server` a file is on, so we never rely on the redirect chain.
 *  - The API is rate limited: 50 posts per page, and rapid pagination can time
 *    out, so calls are retried with a backoff.
 *
 * Network policy: system DNS by default (VPN/proxy friendly). An optional pinned
 * IP can be configured for networks where the site's DNS is poisoned.
 */
object Api {
    private const val TAG = "KemonoApi"
    const val HOST = "kemono.cr"
    const val BASE = "https://kemono.cr"

    /**
     * Thumbnail host. The site's bundle sets `Ao = "//img.kemono.cr"` and routes
     * every `post-card__image` / gallery thumbnail through it. Hitting
     * `kemono.cr/thumbnail/...` instead is rejected by ddos-guard for non-browser
     * clients, so covers must come from here.
     */
    const val IMAGE_BASE = "https://img.kemono.cr"

    /** The API only answers when it believes it is talking to a browser CSS fetch. */
    private const val ACCEPT_API = "text/css"

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** Last error message, surfaced in the UI so failures are visible. */
    @Volatile
    var lastError: String = ""

    private val siteDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val pinned = com.kemono.viewer.data.Settings.hostIp
            val isSite = hostname.equals(HOST, ignoreCase = true) ||
                hostname.endsWith(".kemono.cr", ignoreCase = true)
            if (!isSite || pinned.isEmpty()) return Dns.SYSTEM.lookup(hostname)
            val result = mutableListOf<InetAddress>()
            runCatching { InetAddress.getByName(pinned) }
                .onSuccess { if (!result.contains(it)) result.add(it) }
                .onFailure { Log.w(TAG, "pinned IP invalid: $pinned") }
            runCatching {
                Dns.SYSTEM.lookup(hostname).forEach { if (!result.contains(it)) result.add(it) }
            }
            return if (result.isEmpty()) Dns.SYSTEM.lookup(hostname) else result
        }
    }

    @Volatile
    private var client: OkHttpClient? = null

    private fun buildClient() = OkHttpClient.Builder()
        .dns(siteDns)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * Client for binary downloads.
     *
     * Deliberately has NO `callTimeout`: that is a deadline for the whole call,
     * so the 60 s used for JSON requests silently killed every download that
     * took longer than a minute — large videos could never finish and reported
     * a bare "timeout" failure. Only per-socket timeouts apply here.
     */
    private fun buildDownloadClient() = buildClient().newBuilder()
        .callTimeout(0, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .connectTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun client(): OkHttpClient = client ?: synchronized(this) { client ?: buildClient().also { client = it } }

    @Volatile
    private var dlClient: OkHttpClient? = null

    /** Rebuild the clients after network settings change (pinned IP). */
    fun invalidate() {
        synchronized(this) {
            client = null
            dlClient = null
        }
    }

    /** Configured client (site-aware DNS, redirects, no call deadline) for binary downloads. */
    fun downloadClient(): OkHttpClient =
        dlClient ?: synchronized(this) { dlClient ?: buildDownloadClient().also { dlClient = it } }

    /** GET with retries — the API drops connections under load and behind Cloudflare. */
    fun get(path: String, tries: Int = 4): String {
        val url = if (path.startsWith("http")) path else BASE + path
        var last: Exception? = null
        repeat(tries) { attempt ->
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", UA)
                    .header("Accept", ACCEPT_API)
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .header("Referer", "$BASE/")
                    .header("Connection", "close")
                    .build()
                client().newCall(req).execute().use { resp ->
                    // 429 means we paged too fast; back off much harder than for a blip.
                    if (resp.code == 429) {
                        lastError = "Rate limited by the server — slow down"
                        throw RateLimitedException()
                    }
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val body = resp.body?.string() ?: throw IllegalStateException("empty body")
                    if (body.length < 2) throw IllegalStateException("short body")
                    lastError = ""
                    return body
                }
            } catch (e: Exception) {
                last = e
                if (e is RateLimitedException) {
                    Log.w(TAG, "GET $url attempt $attempt rate limited")
                    if (attempt < tries - 1) Thread.sleep(2_500L * (attempt + 1))
                } else {
                    lastError = describe(e)
                    Log.w(TAG, "GET $url attempt $attempt failed: ${e.message}")
                    if (attempt < tries - 1) Thread.sleep(700L * (attempt + 1))
                }
            }
        }
        throw last ?: IllegalStateException("GET failed")
    }

    @Volatile
    private var bigClient: OkHttpClient? = null

    private fun bigClient(): OkHttpClient = bigClient ?: synchronized(this) {
        bigClient ?: buildClient().newBuilder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .callTimeout(180, TimeUnit.SECONDS)
            .build()
            .also { bigClient = it }
    }

    /**
     * GET for the few multi-megabyte payloads (`/api/v1/creators` is ~3.4 MB gzipped,
     * 12 MB of JSON). The default 60 s call timeout is too tight for those on mobile.
     */
    fun getLarge(path: String, tries: Int = 3): String {
        val url = if (path.startsWith("http")) path else BASE + path
        var last: Exception? = null
        repeat(tries) { attempt ->
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", UA)
                    .header("Accept", ACCEPT_API)
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .header("Referer", "$BASE/")
                    .header("Connection", "close")
                    .build()
                bigClient().newCall(req).execute().use { resp ->
                    if (resp.code == 429) {
                        lastError = "Rate limited by the server — slow down"
                        throw RateLimitedException()
                    }
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val body = resp.body?.string() ?: throw IllegalStateException("empty body")
                    lastError = ""
                    return body
                }
            } catch (e: Exception) {
                last = e
                lastError = describe(e)
                Log.w(TAG, "GET-LARGE $url attempt $attempt failed: ${e.message}")
                if (attempt < tries - 1) Thread.sleep(1_500L * (attempt + 1))
            }
        }
        throw last ?: IllegalStateException("GET failed")
    }

    /** The API answered 429; retried with a long backoff instead of a short one. */
    private class RateLimitedException : IllegalStateException("HTTP 429")

    /** Turn an exception into a short, user-readable reason. */
    private fun describe(e: Exception): String = when (e) {
        is java.net.UnknownHostException -> "DNS resolve failed (try VPN or set an IP in Settings)"
        is javax.net.ssl.SSLException -> "TLS handshake failed (check proxy/VPN)"
        is java.net.SocketTimeoutException -> "Connection timed out (network slow or blocked)"
        is java.io.IOException -> "Network error: ${e.message ?: "I/O failure"}"
        else -> "${e.javaClass.simpleName}: ${e.message ?: "unknown"}"
    }

    fun json(path: String): JSONObject = JSONObject(get(path))
    fun jsonArray(path: String): JSONArray = JSONArray(get(path))

    /**
     * Read a response header via GET (HEAD is often stripped by the CDN, which
     * previously made pagination look like it ended after page 1).
     */
    fun header(path: String, name: String): String? = try {
        val url = if (path.startsWith("http")) path else BASE + path
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept", ACCEPT_API)
            .header("Referer", "$BASE/")
            .header("Connection", "close")
            .build()
        client().newCall(req).execute().use { resp: Response -> resp.header(name) }
    } catch (e: Exception) {
        lastError = describe(e)
        null
    }

    /**
     * Thumbnail URL for a full-size media URL, or "" when it cannot be derived.
     *
     * Full-size files live on `n1..n4.kemono.cr` (`/data/...`), which is
     * unreachable on some networks while `img.kemono.cr` keeps working — the
     * site's own gallery shows `img.kemono.cr/thumbnail/data{path}` for every
     * grid cell for exactly that reason. Deriving the same URL here lets the
     * detail gallery render even when the CDN nodes are blocked.
     */
    fun thumbFor(url: String): String {
        val i = url.indexOf("/data/")
        if (i < 0) return ""
        val path = url.substring(i + 5).substringBefore('?')
        if (path.isEmpty()) return ""
        return IMAGE_BASE + "/thumbnail/data" + path
    }

    /**
     * Headers for media requests (Coil images, VideoView, downloads).
     *
     * `img.kemono.cr` answers without any of these, but the `n1..n4` nodes and
     * the origin sit behind ddos-guard, which challenges non-browser agents —
     * so send a browser UA everywhere.
     */
    fun imageHeaders(): Map<String, String> = mapOf(
        "User-Agent" to UA,
        "Accept" to "image/avif,image/webp,image/apng,image/*,*/*;q=0.8",
        "Referer" to "$BASE/",
        "Accept-Language" to "en-US,en;q=0.9",
    )
}
