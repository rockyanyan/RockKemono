package com.kemono.viewer

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import com.kemono.viewer.data.Settings
import com.kemono.viewer.data.download.DownloadStore
import com.kemono.viewer.data.store.FavoriteStore
import com.kemono.viewer.data.store.HistoryStore
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Global Application: settings, local stores, and a Coil loader for gallery images. */
class App : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        instance = this
        Settings.init(this)
        HistoryStore.init(this)
        FavoriteStore.init(this)
        DownloadStore.init(this)
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(applyLanguage(base))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyLanguage(this)
    }

    companion object {
        fun applyLanguage(context: Context): Context {
            val code = if (Settings.isInitialized) Settings.language else Settings.LANG_SYSTEM
            if (code.isEmpty()) return context
            val locale = java.util.Locale(code)
            java.util.Locale.setDefault(locale)
            val config = context.resources.configuration
            config.setLocale(locale)
            return context.createConfigurationContext(config)
        }

        const val Api_HOST = "kemono.cr"
        lateinit var instance: App
            private set
    }

    override fun newImageLoader(): ImageLoader {
        val dispatcher = Dispatcher().apply {
            maxRequests = 4
            maxRequestsPerHost = 2
        }
        // System DNS by default (VPN/proxy friendly). Only pin when configured.
        val client: OkHttpClient = OkHttpClient.Builder()
            .dns(object : Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> {
                    val result = mutableListOf<java.net.InetAddress>()
                    val pinned = Settings.hostIp
                    if (pinned.isNotEmpty() && hostname.equals(Api_HOST, ignoreCase = true)) {
                        runCatching { java.net.InetAddress.getByName(pinned) }
                            .onSuccess { if (!result.contains(it)) result.add(it) }
                    }
                    runCatching {
                        Dns.SYSTEM.lookup(hostname).forEach { if (!result.contains(it)) result.add(it) }
                    }
                    return if (result.isEmpty()) Dns.SYSTEM.lookup(hostname) else result
                }
            })
            .dispatcher(dispatcher)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            // Media requests used to go out with OkHttp's default UA and no
            // Referer. ddos-guard sits in front of the origin and the n1..n4
            // nodes, so a bare OkHttp request is challenged and hangs until the
            // read timeout — that is why covers and full-size images never
            // appeared. img.kemono.cr tolerates any UA, but the same headers
            // also cover the redirected origin requests.
            .addInterceptor { chain ->
                val h = com.kemono.viewer.data.net.Api.imageHeaders()
                var req = chain.request()
                val b = req.newBuilder()
                h.forEach { (k, v) -> if (req.header(k) == null) b.header(k, v) }
                chain.proceed(b.build())
            }
            .build()
        return ImageLoader.Builder(this)
            .okHttpClient(client)
            .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.25).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "image_cache").absoluteFile)
                    .maxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .crossfade(180)
            .build()
    }
}
