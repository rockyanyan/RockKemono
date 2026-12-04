package com.kemono.viewer.ui.creator

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.kemono.viewer.R
import com.kemono.viewer.data.Repository
import com.kemono.viewer.data.model.PagedPosts
import com.kemono.viewer.databinding.ActivityListBinding
import com.kemono.viewer.ui.common.BaseListFragment

/** All posts from one creator (service + user id). */
class CreatorActivity : AppCompatActivity() {
    private lateinit var b: ActivityListBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityListBinding.inflate(layoutInflater)
        setContentView(b.root)
        setSupportActionBar(b.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        b.toolbar.setNavigationOnClickListener { finish() }

        val service = intent.getStringExtra(EXTRA_SERVICE).orEmpty()
        val user = intent.getStringExtra(EXTRA_USER).orEmpty()
        val name = intent.getStringExtra(EXTRA_NAME).orEmpty()
        supportActionBar?.title = name.ifEmpty { "$service/$user" }

        val frag = CreatorFragment().apply {
            arguments = Bundle().apply {
                putString("service", service)
                putString("user", user)
            }
        }
        supportFragmentManager.beginTransaction().replace(R.id.container, frag).commit()
    }

    class CreatorFragment : BaseListFragment() {
        override suspend fun fetch(page: Int): PagedPosts {
            val service = arguments?.getString("service").orEmpty()
            val user = arguments?.getString("user").orEmpty()
            return Repository.creatorPosts(service, user, page)
        }
    }

    companion object {
        private const val EXTRA_SERVICE = "service"
        private const val EXTRA_USER = "user"
        private const val EXTRA_NAME = "name"

        fun open(ctx: Context, service: String, user: String, name: String = "") {
            ctx.startActivity(Intent(ctx, CreatorActivity::class.java)
                .putExtra(EXTRA_SERVICE, service)
                .putExtra(EXTRA_USER, user)
                .putExtra(EXTRA_NAME, name))
        }
    }
}
