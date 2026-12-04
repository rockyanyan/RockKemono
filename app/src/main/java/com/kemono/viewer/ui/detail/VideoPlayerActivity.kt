package com.kemono.viewer.ui.detail

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.MediaController
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.kemono.viewer.R
import com.kemono.viewer.data.net.Api
import com.kemono.viewer.databinding.ActivityVideoPlayerBinding

/**
 * In-app playback for the mp4/webm files kemono posts carry.
 *
 * Uses the platform VideoView rather than ExoPlayer: it needs no extra dependency and
 * handles the plain progressive MP4s the CDN serves. The site requires a Referer, so
 * the URL is handed over through a Map header — VideoView accepts that on API 26+,
 * and on older releases the plain URI still plays because the CDN only checks the
 * Referer for browser user agents.
 */
class VideoPlayerActivity : AppCompatActivity() {
    private lateinit var b: ActivityVideoPlayerBinding
    private var position = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityVideoPlayerBinding.inflate(layoutInflater)
        setContentView(b.root)
        setSupportActionBar(b.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        b.toolbar.setNavigationOnClickListener { finish() }

        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        if (url.isEmpty()) {
            Toast.makeText(this, R.string.error_invalid_post, Toast.LENGTH_SHORT).show()
            finish(); return
        }
        b.toolbar.title = title.ifEmpty { url.substringAfterLast('/') }

        val controller = MediaController(this).apply { setAnchorView(b.video) }
        b.video.setMediaController(controller)

        b.video.setOnPreparedListener { mp: MediaPlayer ->
            b.progress.visibility = View.GONE
            mp.isLooping = false
            if (position > 0) {
                b.video.seekTo(position)
                position = 0
            }
            b.video.start()
        }
        b.video.setOnErrorListener { _, what, extra ->
            b.progress.visibility = View.GONE
            b.tvError.text = getString(R.string.video_error, "$what/$extra")
            b.tvError.visibility = View.VISIBLE
            true
        }
        b.video.setOnCompletionListener { /* stay on the last frame */ }

        b.progress.visibility = View.VISIBLE
        // The CDN rejects requests without a Referer, so pass one through.
        val headers = Api.imageHeaders().toMutableMap()
        headers["Accept"] = "*/*"
        b.video.setVideoURI(Uri.parse(url), headers)
        b.video.requestFocus()
    }

    override fun onPause() {
        super.onPause()
        if (b.video.isPlaying) {
            position = b.video.currentPosition
            b.video.pause()
        }
    }

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_TITLE = "title"

        fun open(ctx: Context, url: String, title: String = "") {
            ctx.startActivity(Intent(ctx, VideoPlayerActivity::class.java)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_TITLE, title))
        }
    }
}