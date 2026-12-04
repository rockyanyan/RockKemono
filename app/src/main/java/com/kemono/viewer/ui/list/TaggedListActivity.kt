package com.kemono.viewer.ui.list

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.kemono.viewer.R
import com.kemono.viewer.data.Repository
import com.kemono.viewer.data.model.PagedPosts
import com.kemono.viewer.databinding.ActivityListBinding
import com.kemono.viewer.ui.common.BaseListFragment

/** A list filtered by a tag. */
class TaggedListActivity : AppCompatActivity() {
    private lateinit var b: ActivityListBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityListBinding.inflate(layoutInflater)
        setContentView(b.root)
        setSupportActionBar(b.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        b.toolbar.setNavigationOnClickListener { finish() }

        val tag = intent.getStringExtra(EXTRA_TAG).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifEmpty { tag }
        supportActionBar?.title = title

        val frag = TaggedListFragment().apply {
            arguments = Bundle().apply { putString("tag", tag) }
        }
        supportFragmentManager.beginTransaction().replace(R.id.container, frag).commit()
    }

    class TaggedListFragment : BaseListFragment() {
        override suspend fun fetch(page: Int): PagedPosts =
            Repository.tagPosts(arguments?.getString("tag").orEmpty(), page)
    }

    companion object {
        private const val EXTRA_TAG = "tag"
        private const val EXTRA_TITLE = "title"

        fun open(ctx: Context, tag: String, title: String = tag) {
            ctx.startActivity(Intent(ctx, TaggedListActivity::class.java)
                .putExtra(EXTRA_TAG, tag)
                .putExtra(EXTRA_TITLE, title))
        }
    }
}
