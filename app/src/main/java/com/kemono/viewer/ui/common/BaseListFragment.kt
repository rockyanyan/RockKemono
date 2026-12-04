package com.kemono.viewer.ui.common

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import coil.load
import com.kemono.viewer.R
import com.kemono.viewer.data.net.Api
import com.kemono.viewer.data.model.PagedPosts
import com.kemono.viewer.data.model.PostCard
import com.kemono.viewer.data.store.FavoriteStore
import com.kemono.viewer.ui.adapter.PostAdapter

/** Base fragment for a paged gallery grid. Subclasses can supply a custom layout
 *  (e.g. one with a collapsing banner) as long as it contains the standard ids. */
abstract class BaseListFragment : Fragment() {
    protected open fun layoutRes(): Int = R.layout.fragment_grid_list
    protected open fun columns(): Int = 2

    private lateinit var refresh: SwipeRefreshLayout
    private lateinit var recycler: RecyclerView
    private lateinit var progress: ProgressBar
    private lateinit var empty: TextView
    private var bannerCover: ImageView? = null
    private var bannerTitle: TextView? = null
    private var bannerButton: View? = null
    private lateinit var adapter: PostAdapter
    private var controller: PagedController? = null
    private val items = mutableListOf<PostCard>()
    private var bannerLoaded = false

    abstract suspend fun fetch(page: Int): PagedPosts

    /** Called on pull-to-refresh before the list reloads. */
    protected open fun onRefresh() {}

    /** Hook for subclasses that supply a custom banner (e.g. random recommendation).
     *  Called after every page load; subclasses should guard repeated invocations. */
    protected open fun loadBanner() {
        if (bannerLoaded || items.isEmpty()) return
        bannerLoaded = true
        showBanner(items[0])
    }

    protected fun showBanner(card: PostCard) {
        // The brand art doubles as placeholder/fallback, so a post without a cover
        // still leaves a finished-looking header instead of an empty dark block.
        bannerCover?.load(card.cover.ifBlank { null }) {
            crossfade(true)
            placeholder(R.drawable.brand_banner)
            error(R.drawable.brand_banner)
        }
        bannerTitle?.text = card.displayTitle
        bannerButton?.setOnClickListener { openDetail(card) }
    }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        val root = i.inflate(layoutRes(), c, false)
        refresh = root.findViewById(R.id.refresh)
        recycler = root.findViewById(R.id.recycler)
        progress = root.findViewById(R.id.progress)
        empty = root.findViewById(R.id.empty)
        bannerCover = root.findViewById(R.id.iv_banner_cover)
        bannerTitle = root.findViewById(R.id.tv_banner_title)
        bannerButton = root.findViewById(R.id.btn_banner)
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val cols = columns()
        adapter = PostAdapter(
            onClick = { openDetail(it) },
            onFav = { card, add ->
                if (add) {
                    FavoriteStore.toggle(card)
                    Toast.makeText(requireContext(), R.string.saved, Toast.LENGTH_SHORT).show()
                } else {
                    FavoriteStore.remove(card.key)
                }
            },
            isFav = { FavoriteStore.contains(it) },
        )
        recycler.layoutManager = GridLayoutManager(requireContext(), cols)
        recycler.adapter = adapter
        refresh.setColorSchemeResources(R.color.accent_red, R.color.accent)
        refresh.setOnRefreshListener {
            bannerLoaded = false
            onRefresh()
            controller?.reset()
        }
        controller = PagedController(
            scope = lifecycleScope, recycler = recycler, columns = cols,
            load = { fetch(it) },
            onResult = { result -> handleResult(result) },
            onError = { msg -> showError(msg) },
        )
        controller?.reset()
    }

    private fun showError(msg: String) {
        val reason = Api.lastError.ifEmpty { msg }
        refresh.isRefreshing = false
        progress.visibility = View.GONE
        if (items.isEmpty()) {
            empty.text = getString(R.string.error_with_reason, reason)
            empty.visibility = View.VISIBLE
        } else {
            Toast.makeText(requireContext(), getString(R.string.error_with_reason, reason), Toast.LENGTH_LONG).show()
        }
    }

    private fun handleResult(result: PagedPosts?) {
        refresh.isRefreshing = false
        progress.visibility = View.GONE
        if (result == null) return
        empty.visibility = View.GONE
        if (result.page <= 1) items.clear()
        items.addAll(result.items.filter { n -> items.none { it.key == n.key } })
        adapter.submitList(items.toList())
        if (result.page <= 1) recycler.scrollToPosition(0)
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        loadBanner()
    }

    open fun openDetail(card: PostCard) {
        com.kemono.viewer.ui.detail.DetailActivity.open(requireContext(), card)
    }
}
