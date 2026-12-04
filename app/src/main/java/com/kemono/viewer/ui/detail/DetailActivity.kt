package com.kemono.viewer.ui.detail

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.kemono.viewer.R
import com.kemono.viewer.data.Repository
import com.kemono.viewer.data.download.DownloadService
import com.kemono.viewer.data.model.PostCard
import com.kemono.viewer.data.net.Api
import com.kemono.viewer.data.store.HistoryStore
import com.kemono.viewer.databinding.ActivityVideoDetailBinding
import com.kemono.viewer.databinding.ItemImageBinding
import com.kemono.viewer.ui.creator.CreatorActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Post detail: metadata, files, photo grid, embedded videos. */
class DetailActivity : AppCompatActivity() {
    private lateinit var b: ActivityVideoDetailBinding
    private var service = ""
    private var user = ""
    private var postId = ""
    private var job: kotlinx.coroutines.Job? = null

    override fun onDestroy() {
        job?.cancel()
        job = null
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityVideoDetailBinding.inflate(layoutInflater)
        setContentView(b.root)
        setSupportActionBar(b.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        b.toolbar.setNavigationOnClickListener { finish() }

        service = intent.getStringExtra(EXTRA_SERVICE).orEmpty()
        user = intent.getStringExtra(EXTRA_USER).orEmpty()
        postId = intent.getStringExtra(EXTRA_ID).orEmpty()
        if (service.isEmpty() || user.isEmpty() || postId.isEmpty()) {
            Toast.makeText(this, R.string.error_invalid_post, Toast.LENGTH_SHORT).show()
            finish(); return
        }

        job = lifecycleScope.launch {
            b.progress.visibility = View.VISIBLE
            val result = withContext(Dispatchers.IO) {
                runCatching { Repository.detail(service, user, postId) }
            }
            // Backed out while the request was in flight: the view tree is gone.
            if (isFinishing || isDestroyed) return@launch
            b.progress.visibility = View.GONE
            val detail = result.getOrNull()
            if (detail == null) {
                val reason = Api.lastError.ifEmpty { result.exceptionOrNull()?.message ?: "" }
                Toast.makeText(this@DetailActivity, getString(R.string.error_with_reason, reason), Toast.LENGTH_LONG).show()
                return@launch
            }
            b.tvTitle.text = detail.displayTitle
            b.tvMeta.text = detail.metaLines.joinToString("\n").ifEmpty { detail.date.take(10) }

            withContext(Dispatchers.IO) {
                HistoryStore.add(PostCard(
                    id = detail.id, title = detail.title,
                    service = detail.service, user = detail.user,
                    date = detail.date, cover = detail.cover,
                    excerpt = detail.excerpt, hasVideo = detail.videos.isNotEmpty(),
                    fileCount = detail.downloads.size,
                ))
            }

            // Download the whole gallery.
            b.btnDownloadAll.visibility = if (detail.images.isEmpty()) View.GONE else View.VISIBLE
            b.btnDownloadAll.setOnClickListener {
                val title = detail.displayTitle.ifEmpty { "post_${detail.id}" }
                DownloadService.startBatch(this@DetailActivity, detail.images, title)
                Toast.makeText(this@DetailActivity, getString(R.string.download_started, detail.images.size), Toast.LENGTH_SHORT).show()
            }

            // Tags → tag feed.
            b.chipContainer.removeAllViews()
            detail.tags.take(8).forEach { tag ->
                val chip = com.google.android.material.chip.Chip(this@DetailActivity)
                chip.text = tag
                chip.isClickable = true
                chip.setOnClickListener {
                    com.kemono.viewer.ui.list.TaggedListActivity.open(this@DetailActivity, tag, tag)
                }
                b.chipContainer.addView(chip)
            }

            // Creator row → creator feed.
            b.tvCreator.text = detail.userName.ifEmpty { "${detail.service}/${detail.user}" }
            b.tvCreator.visibility = View.VISIBLE
            b.tvCreator.setOnClickListener {
                CreatorActivity.open(this@DetailActivity, detail.service, detail.user, detail.userName)
            }

            // Download buttons per file.
            b.downloadContainer.removeAllViews()
            detail.downloads.forEach { d ->
                val btn = com.google.android.material.button.MaterialButton(this@DetailActivity)
                btn.text = d.name
                btn.isAllCaps = false
                btn.setOnClickListener {
                    DownloadService.startSingle(this@DetailActivity, d.url, d.name)
                    Toast.makeText(this@DetailActivity, getString(R.string.download_queued, d.name), Toast.LENGTH_SHORT).show()
                }
                b.downloadContainer.addView(btn)
            }
            b.tvDownloadHeader.visibility = if (detail.downloads.isEmpty()) View.GONE else View.VISIBLE

            // Photo grid.
            val images = detail.images
            b.galleryRecycler.layoutManager = GridLayoutManager(this@DetailActivity, 3)
            b.galleryRecycler.adapter = ImageAdapter(images) { idx ->
                ImageViewerActivity.open(this@DetailActivity, ArrayList(images), idx)
            }
            b.tvGalleryHeader.visibility = if (images.isEmpty()) View.GONE else View.VISIBLE
            b.tvGalleryHeader.text = getString(R.string.detail_gallery) + " (" + images.size + ")"

            // Videos: play in-app when the CDN serves a file we can decode, otherwise
            // hand off to a browser (YouTube/Streamable embeds are not raw media).
            b.videoContainer.removeAllViews()
            detail.videos.forEach { v ->
                val btn = com.google.android.material.button.MaterialButton(this@DetailActivity)
                val name = v.url.substringAfterLast('/').ifEmpty { v.url }
                btn.text = getString(R.string.detail_videos) + ": " + name
                btn.isAllCaps = false
                val playable = isPlayable(v.url)
                btn.setOnClickListener {
                    if (playable) {
                        VideoPlayerActivity.open(this@DetailActivity, v.url, name)
                    } else {
                        openUrl(v.url)
                    }
                }
                b.videoContainer.addView(btn)
            }
            b.tvVideosHeader.visibility = if (detail.videos.isEmpty()) View.GONE else View.VISIBLE
            b.videoContainer.visibility = if (detail.videos.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    /** True for progressive media the platform VideoView can decode itself. */
    private fun isPlayable(url: String): Boolean {
        val l = url.lowercase().substringBefore('?')
        return l.endsWith(".mp4") || l.endsWith(".webm") || l.endsWith(".mkv") || l.endsWith(".mov")
    }

    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { Toast.makeText(this, R.string.open_url_failed, Toast.LENGTH_SHORT).show() }
    }

    class ImageAdapter(
        private val urls: List<String>,
        private val onClick: (Int) -> Unit,
    ) : RecyclerView.Adapter<ImageAdapter.VH>() {
        class VH(val b: ItemImageBinding) : RecyclerView.ViewHolder(b.root)
        override fun onCreateViewHolder(p: ViewGroup, t: Int): VH =
            VH(ItemImageBinding.inflate(LayoutInflater.from(p.context), p, false))

        override fun onBindViewHolder(h: VH, p: Int) {
            // Grid cells are small, so ask for the thumbnail: it is served by
            // img.kemono.cr, which stays reachable when the n1..n4 CDN nodes
            // are blocked. Falls back to the full-size URL when it cannot be
            // derived (e.g. a plain <img> from the post body).
            val full = urls[p]
            val thumb = Api.thumbFor(full).ifEmpty { full }
            h.b.ivImage.load(thumb) {
                crossfade(true)
                placeholder(R.drawable.bg_card)
                error(R.drawable.ic_broken_image)
            }
            h.b.root.setOnClickListener { onClick(p) }
        }
        override fun getItemCount() = urls.size
    }

    companion object {
        private const val EXTRA_ID = "id"
        private const val EXTRA_SERVICE = "service"
        private const val EXTRA_USER = "user"

        fun open(ctx: Context, card: PostCard) {
            ctx.startActivity(Intent(ctx, DetailActivity::class.java)
                .putExtra(EXTRA_ID, card.id)
                .putExtra(EXTRA_SERVICE, card.service)
                .putExtra(EXTRA_USER, card.user))
        }

        fun open(ctx: Context, service: String, user: String, id: String) {
            ctx.startActivity(Intent(ctx, DetailActivity::class.java)
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_SERVICE, service)
                .putExtra(EXTRA_USER, user))
        }
    }
}
