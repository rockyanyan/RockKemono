package com.kemono.viewer.data.download

/** A single file download task, persisted by DownloadStore. */
data class DownloadTask(
    val id: Long = System.currentTimeMillis() + (Math.random() * 1000).toLong(),
    val url: String,
    val fileName: String,
    val filePath: String = "",
    val totalBytes: Long = 0L,
    val doneBytes: Long = 0L,
    val status: Int = STATUS_PENDING,
    val mime: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val error: String = "",
) {
    companion object {
        const val STATUS_PENDING = 0
        const val STATUS_RUNNING = 1
        const val STATUS_DONE = 3
        const val STATUS_FAILED = 4
    }
}
