package com.kemono.viewer.ui.detail

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import coil.load
import com.kemono.viewer.R
import com.kemono.viewer.data.net.Api
import com.kemono.viewer.databinding.ActivityImageViewerBinding
import com.kemono.viewer.databinding.ItemViewerImageBinding
import androidx.fragment.app.Fragment

/** Fullscreen swipeable image viewer. */
class ImageViewerActivity : AppCompatActivity() {
    private lateinit var b: ActivityImageViewerBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityImageViewerBinding.inflate(layoutInflater)
        setContentView(b.root)
        val urls = intent.getStringArrayListExtra(EXTRA_URLS) ?: arrayListOf()
        val start = intent.getIntExtra(EXTRA_INDEX, 0)

        b.toolbar.setNavigationOnClickListener { finish() }
        b.pager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount() = urls.size
            override fun createFragment(pos: Int) = ImageFragment.newInstance(urls[pos])
        }
        b.pager.setCurrentItem(start, false)
        b.pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(pos: Int) { updateCounter(pos + 1, urls.size) }
        })
        updateCounter(start + 1, urls.size)
    }

    private fun updateCounter(cur: Int, total: Int) {
        b.tvCounter.text = "$cur / $total"
    }

    class ImageFragment : Fragment() {
        private var url: String = ""
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            url = arguments?.getString(ARG_URL).orEmpty()
        }
        override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
            val b = ItemViewerImageBinding.inflate(i, c, false)
            // Full-size bytes live on the n1..n4 CDN, which is blocked on some
            // networks while img.kemono.cr keeps working. Show the thumbnail
            // first (it arrives in seconds) and only then ask for the original,
            // so a blocked CDN degrades to a smaller image instead of a blank
            // screen that sits behind a 15 s connect timeout.
            val thumb = Api.thumbFor(url)
            if (thumb.isEmpty()) {
                b.ivImage.load(url) {
                    crossfade(true)
                    listener(onSuccess = { _, _ -> b.progress.visibility = View.GONE })
                }
            } else {
                b.ivImage.load(thumb) {
                    crossfade(true)
                    listener(onSuccess = { _, _ ->
                        b.progress.visibility = View.GONE
                        b.ivImage.load(url) {
                            crossfade(true)
                            listener(onSuccess = { _, _ -> b.progress.visibility = View.GONE })
                        }
                    })
                }
            }
            b.ivImage.setOnClickListener { activity?.finish() }
            return b.root
        }
        companion object {
            private const val ARG_URL = "url"
            fun newInstance(url: String) = ImageFragment().apply {
                arguments = Bundle().apply { putString(ARG_URL, url) }
            }
        }
    }

    companion object {
        private const val EXTRA_URLS = "urls"
        private const val EXTRA_INDEX = "index"
        fun open(ctx: Context, urls: ArrayList<String>, index: Int) {
            ctx.startActivity(Intent(ctx, ImageViewerActivity::class.java)
                .putStringArrayListExtra(EXTRA_URLS, urls)
                .putExtra(EXTRA_INDEX, index))
        }
    }
}
