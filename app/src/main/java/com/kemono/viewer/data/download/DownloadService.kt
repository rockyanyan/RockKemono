package com.kemono.viewer.data.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.widget.Toast
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.DocumentsContract
import android.util.Log
import androidx.core.app.NotificationCompat
import com.kemono.viewer.R
import com.kemono.viewer.data.Settings
import com.kemono.viewer.data.net.Api
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

/** Foreground download service: file + batch gallery downloads with HTTP Range resume.
 *  Supports app-private storage, a typed absolute path, and SAF tree folders
 *  (Android 11+ scoped storage requires writing through ContentResolver). */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<Long, Job>()

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIF_ID, buildNotification(getString(R.string.downloading_idle)))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_BATCH -> {
                val urls = intent.getStringArrayExtra(EXTRA_URLS) ?: emptyArray()
                val title = intent.getStringExtra(EXTRA_TITLE) ?: getString(R.string.app_name)
                enqueueBatch(urls.toList(), title)
            }
            ACTION_SINGLE -> {
                val url = intent.getStringExtra(EXTRA_URL) ?: return START_STICKY
                val name = intent.getStringExtra(EXTRA_NAME) ?: "file"
                enqueueOne(url, name, "")
            }
            ACTION_CANCEL -> {
                val id = intent.getLongExtra(EXTRA_ID, -1L)
                jobs.remove(id)?.cancel()
                DownloadStore.all().find { it.id == id }?.let {
                    DownloadStore.upsert(it.copy(status = DownloadTask.STATUS_FAILED, error = getString(R.string.download_cancelled)))
                }
            }
            ACTION_RETRY_ALL -> retryFailed()
        }
        return START_STICKY
    }

    private fun enqueueBatch(urls: List<String>, title: String) {
        if (urls.isEmpty()) return
        val folder = sanitize(title).take(60).ifEmpty { "gallery_" + System.currentTimeMillis() }
        urls.forEach { url -> enqueueOne(url, folder, url) }
    }

    private fun enqueueOne(url: String, group: String, source: String) {
        val name = derivedName(source.ifEmpty { url })
        val task = DownloadTask(url = url, fileName = name, mime = guessMime(name))
        DownloadStore.upsert(task)
        val job = scope.launch { run(task, group) }
        jobs[task.id] = job
    }

    private fun run(task: DownloadTask, group: String) {
        if (Settings.onlyWifiDownload && !isWifi()) {
            DownloadStore.upsert(task.copy(status = DownloadTask.STATUS_FAILED, error = getString(R.string.download_wifi_only)))
            notifyProgress(0, 0, getString(R.string.download_wifi_only))
            jobs.remove(task.id); stopSelfIfIdle(); return
        }

        // Resolve a writable target. Returns null only when the chosen folder is unavailable.
        val target = openTarget(task.fileName, group)
        if (target == null) {
            val reason = getString(R.string.download_folder_error)
            DownloadStore.upsert(task.copy(status = DownloadTask.STATUS_FAILED, error = reason))
            notifyProgress(0, 0, reason)
            jobs.remove(task.id); stopSelfIfIdle(); return
        }
        val (out, location, resumeSupported) = target
        var done = resumeOffset(location, resumeSupported)

        var current = task.copy(filePath = location, status = DownloadTask.STATUS_RUNNING, doneBytes = done)
        DownloadStore.upsert(current)
        try {
            val builder = Request.Builder()
                .url(task.url)
                .header("User-Agent", Api.imageHeaders()["User-Agent"] ?: "Mozilla/5.0")
                .header("Referer", Api.imageHeaders()["Referer"] ?: (Api.BASE + "/"))
            if (done > 0) builder.header("Range", "bytes=$done-")
            Api.downloadClient().newCall(builder.build()).execute().use { resp ->
                val append = resp.code == 206 && done > 0
                if (!resp.isSuccessful && resp.code != 206) throw IllegalStateException("HTTP ${resp.code}")
                val total = if (append) done + (resp.body?.contentLength() ?: 0)
                            else (resp.body?.contentLength() ?: 0)

                // out was opened in append mode for File resume, or "wt" for a fresh SAF document.
                out.use { o ->
                    resp.body?.byteStream()?.use { input ->
                        val buf = ByteArray(64 * 1024)
                        var n: Int
                        var last = 0L
                        while (input.read(buf).also { n = it } != -1) {
                            o.write(buf, 0, n)
                            done += n
                            if (done - last > 150_000L) {
                                last = done
                                DownloadStore.upsert(current.copy(doneBytes = done, totalBytes = total))
                                notifyProgress(done, total, task.fileName)
                            }
                        }
                    }
                }
                DownloadStore.upsert(current.copy(
                    status = DownloadTask.STATUS_DONE, doneBytes = done,
                    totalBytes = if (total > 0) total else done, error = ""
                ))
                notifyProgress(done, if (total > 0) total else done, getString(R.string.download_done) + ": " + task.fileName)
            }
        } catch (e: Exception) {
            Log.w("DownloadService", "failed ${task.url}: ${e.message}")
            val reason = describeFailure(e, task.url)
            DownloadStore.upsert(current.copy(status = DownloadTask.STATUS_FAILED, error = reason))
            notifyProgress(0, 0, getString(R.string.download_failed) + ": " + task.fileName)
        } finally {
            jobs.remove(task.id)
            stopSelfIfIdle()
        }
    }

    /**
     * Turn an OkHttp failure into something a user can act on.
     *
     * The media hosts (`n1..n4.kemono.cr`) are frequently unreachable on
     * mainland ISPs — the TCP connect just times out — and the raw
     * "timeout"/"Failed to connect" text gives no hint about that. A failed
     * connect therefore reports the host and points at the network, while a
     * read timeout (connection established, bytes stopped) stays distinct.
     */
    private fun describeFailure(e: Exception, url: String): String {
        val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
        val msg = e.message.orEmpty()
        return when {
            e is java.net.SocketTimeoutException && msg.contains("connect", ignoreCase = true) ->
                getString(R.string.download_error_unreachable, host)
            e is java.net.ConnectException || e is java.net.UnknownHostException ->
                getString(R.string.download_error_unreachable, host)
            e is java.net.SocketTimeoutException ->
                getString(R.string.download_error_stalled, host)
            e is java.io.IOException && msg.contains("unexpected end of stream", ignoreCase = true) ->
                getString(R.string.download_error_stalled, host)
            msg.isBlank() -> getString(R.string.download_failed)
            else -> msg
        }
    }

    /**
     * Open a writable stream for this download.
     * Returns [OutputStream, locationString, resumeSupported].
     * location is either an absolute path (File storage) or a content:// URI (SAF).
     */
    private fun openTarget(name: String, group: String): Triple<OutputStream, String, Boolean>? {
        val treeUriStr = Settings.downloadTreeUri
        if (treeUriStr.isNotBlank()) {
            // SAF tree — required for custom folders on Android 11+.
            val treeUri = runCatching { Uri.parse(treeUriStr) }.getOrNull() ?: return null
            val resolver = contentResolver
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            val root = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId)
            val folderUri = findOrCreateFolder(resolver, treeUri, root, group) ?: return null
            val finalName = uniqueNameSaf(resolver, treeUri, folderUri, name)
            val mime = guessMime(finalName)
            val doc = runCatching {
                DocumentsContract.createDocument(resolver, folderUri, mime, finalName)
            }.getOrNull() ?: return null
            val os = runCatching { resolver.openOutputStream(doc, "wt") }.getOrNull()
                ?: return null
            // SAF streams are freshly created/truncated, so HTTP Range resume is not reused.
            return Triple(os, doc.toString(), false)
        }

        // File-based storage: typed absolute path, else app-private default.
        val base = saveDir()
        val dir = File(base, group)
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) return null
        val file = File(dir, uniqueName(name, dir))
        val os = runCatching { FileOutputStream(file, file.exists()) }.getOrNull() ?: return null
        return Triple(os, file.absolutePath, true)
    }

    /** Existing bytes resumed for a File target; SAF starts at 0. */
    private fun resumeOffset(location: String, resumeSupported: Boolean): Long =
        if (resumeSupported) runCatching { File(location).length() }.getOrDefault(0L) else 0L

    private fun findOrCreateFolder(
        resolver: android.content.ContentResolver,
        treeUri: Uri,
        parent: Uri,
        name: String,
    ): Uri? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, DocumentsContract.getDocumentId(parent))
        val projection = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        resolver.query(childrenUri, projection, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                if (name.equals(c.getString(1), ignoreCase = true)) {
                    return DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0))
                }
            }
        }
        return runCatching {
            DocumentsContract.createDocument(resolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, name)
        }.getOrNull()
    }

    private fun uniqueNameSaf(
        resolver: android.content.ContentResolver,
        treeUri: Uri,
        folder: Uri,
        name: String,
    ): String {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, DocumentsContract.getDocumentId(folder))
        val projection = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val existing = HashSet<String>()
        resolver.query(childrenUri, projection, null, null, null)?.use { c ->
            while (c.moveToNext()) existing.add(c.getString(0))
        }
        if (!existing.contains(name)) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (existing.contains("${base}_$i$ext")) i++
        return "${base}_$i$ext"
    }

    private fun retryFailed() {
        DownloadStore.all().filter { it.status == DownloadTask.STATUS_FAILED }.forEach { t ->
            DownloadStore.upsert(t.copy(status = DownloadTask.STATUS_PENDING, error = ""))
            val job = scope.launch { run(t.copy(status = DownloadTask.STATUS_PENDING), "") }
            jobs[t.id] = job
        }
    }

    private fun isWifi(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return true
        val net = cm.activeNetwork ?: return true
        val caps = cm.getNetworkCapabilities(net) ?: return true
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
               caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    /** File-system fallback: typed path when no SAF tree, else app-private. */
    private fun saveDir(): File {
        val custom = Settings.downloadPath
        return if (custom.isNotBlank()) File(custom)
               else getExternalFilesDir("Downloads") ?: File(cacheDir, "downloads")
    }

    private fun derivedName(raw: String): String {
        var v = try { URLDecoder.decode(raw, "UTF-8") } catch (e: Exception) { raw }
        v = v.substringAfterLast("/").substringBefore("?").substringBefore("#")
        v = v.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        if (v.isBlank() || !v.contains(".")) v = "image_" + System.currentTimeMillis() + ".jpg"
        return v.take(120)
    }

    private fun guessMime(name: String): String = when {
        name.endsWith(".png", true) -> "image/png"
        name.endsWith(".webp", true) -> "image/webp"
        name.endsWith(".jpeg", true) || name.endsWith(".jpg", true) -> "image/jpeg"
        else -> "application/octet-stream"
    }

    private fun sanitize(s: String): String =
        s.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(60)

    private fun uniqueName(name: String, dir: File): String {
        val f = File(dir, name)
        if (!f.exists()) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (File(dir, "${base}_$i$ext").exists()) i++
        return "${base}_$i$ext"
    }

    private fun stopSelfIfIdle() { if (jobs.isEmpty()) stopSelf() }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL, getString(R.string.download_notification_channel), NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun notifyProgress(done: Long, total: Long, text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        val p = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
        nm.notify(NOTIF_ID, buildNotification(text, p, total > 0))
    }

    private fun buildNotification(text: String, progress: Int = 0, determinate: Boolean = false): android.app.Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, com.kemono.viewer.ui.MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .setProgress(100, progress, !determinate)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { super.onDestroy(); scope.cancel() }

    companion object {
        const val ACTION_BATCH = "batch"
        const val ACTION_SINGLE = "single"
        const val ACTION_CANCEL = "cancel"
        const val ACTION_RETRY_ALL = "retry_all"
        const val EXTRA_URLS = "urls"
        const val EXTRA_URL = "url"
        const val EXTRA_NAME = "name"
        const val EXTRA_TITLE = "title"
        const val EXTRA_ID = "id"
        private const val CHANNEL = "kemono_downloads"
        private const val NOTIF_ID = 1001

        fun startBatch(ctx: Context, urls: List<String>, title: String) {
            if (urls.isEmpty()) return
            val i = Intent(ctx, DownloadService::class.java).apply {
                action = ACTION_BATCH
                putExtra(EXTRA_URLS, urls.toTypedArray())
                putExtra(EXTRA_TITLE, title)
            }
            start(ctx, i)
        }

        fun startSingle(ctx: Context, url: String, name: String) {
            val i = Intent(ctx, DownloadService::class.java).apply {
                action = ACTION_SINGLE
                putExtra(EXTRA_URL, url); putExtra(EXTRA_NAME, name)
            }
            start(ctx, i)
        }

        fun cancel(ctx: Context, id: Long) {
            val i = Intent(ctx, DownloadService::class.java).apply { action = ACTION_CANCEL; putExtra(EXTRA_ID, id) }
            start(ctx, i)
        }

        fun retryAll(ctx: Context) {
            val i = Intent(ctx, DownloadService::class.java).apply { action = ACTION_RETRY_ALL }
            start(ctx, i)
        }

        /**
         * Starting a foreground service from the background throws on Android 12+.
         * Never let that escape: a failed enqueue must not take the UI down.
         */
        private fun start(ctx: Context, i: Intent): Boolean = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }.onFailure {
            runCatching {
                Toast.makeText(ctx, R.string.download_service_blocked, Toast.LENGTH_LONG).show()
            }
        }.isSuccess
    }
}
