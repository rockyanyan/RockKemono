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
import com.kemono.viewer.data.Settings
import com.kemono.viewer.data.model.PagedPosts
import com.kemono.viewer.data.model.PostCard
import com.kemono.viewer.data.net.Api
import com.kemono.viewer.data.store.FavoriteStore
import com.kemono.viewer.ui.adapter.PostAdapter

/**
 * Base fragment for a paged gallery grid. Subclasses can supply a custom layout
 * (e.g. one with a collapsing banner) as long as it contains the standard ids.
 *
 * Every callback is guarded against a destroyed view: switching drawer tabs while
 * a page was still in flight used to touch a dead adapter and crash.
 */
abstract class BaseListFragment : Fragment() {
    protected open fun layoutRes(): Int = R.layout.fragment_grid_list
    protected open fun columns(): Int = Settings.gridColumns

    private var refresh: SwipeRefreshLayout? = null
    private var recycler: RecyclerView? = null
    private var progress: ProgressBar? = null
    private var empty: TextView? = null
    private var bannerCover: ImageView? = null
    private var bannerTitle: TextView? = null
    private var bannerButton: View? = null
    private var adapter: PostAdapter? = null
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
        val cover = bannerCover ?: return
        // The brand art doubles as placeholder/fallback, so a post without a cover
        // still leaves a finished-looking header instead of an empty dark block.
        cover.load(card.cover.ifBlank { null }) {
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
        val rv = recycler ?: return
        val cols = columns().coerceIn(1, 4)
        adapter = PostAdapter(
            onClick = { openDetail(it) },
            onFav = { card, add ->
                if (add) {
                    FavoriteStore.toggle(card)
                    toast(R.string.saved)
                } else {
                    FavoriteStore.remove(card.key)
                }
            },
            isFav = { FavoriteStore.contains(it) },
        )
        rv.layoutManager = GridLayoutManager(requireContext(), cols)
        rv.adapter = adapter
        refresh?.setColorSchemeResources(R.color.accent_red, R.color.accent)
        refresh?.setOnRefreshListener {
            bannerLoaded = false
            onRefresh()
            controller?.reset()
        }
        controller = PagedController(
            // View scope: cancelled automatically once the view is destroyed.
            scope = viewLifecycleOwner.lifecycleScope,
            recycler = rv,
            columns = cols,
            load = { fetch(it) },
            onResult = { result -> handleResult(result) },
            onError = { msg -> showError(msg) },
        )
        controller?.reset()
    }

    override fun onDestroyView() {
        controller?.detach()
        controller = null
        recycler?.adapter = null
        adapter = null
        refresh = null
        recycler = null
        progress = null
        empty = null
        bannerCover = null
        bannerTitle = null
        bannerButton = null
        super.onDestroyView()
    }

    private fun toast(res: Int) {
        if (!isAdded) return
        Toast.makeText(requireContext(), res, Toast.LENGTH_SHORT).show()
    }

    private fun showError(msg: String) {
        if (!isAdded) return
        val reason = Api.lastError.ifEmpty { msg }
        refresh?.isRefreshing = false
        progress?.visibility = View.GONE
        val emptyView = empty ?: return
        if (items.isEmpty()) {
            emptyView.text = getString(R.string.error_with_reason, reason)
            emptyView.visibility = View.VISIBLE
        } else {
            Toast.makeText(requireContext(), getString(R.string.error_with_reason, reason), Toast.LENGTH_LONG).show()
        }
    }

    private fun handleResult(result: PagedPosts?) {
        val rv = recycler ?: return
        val ad = adapter ?: return
        refresh?.isRefreshing = false
        progress?.visibility = View.GONE
        if (result == null) return
        empty?.visibility = View.GONE
        if (result.page <= 1) items.clear()
        items.addAll(result.items.filter { n -> items.none { it.key == n.key } })
        ad.submitList(items.toList())
        if (result.page <= 1) rv.scrollToPosition(0)
        empty?.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        loadBanner()
    }

    open fun openDetail(card: PostCard) {
        val ctx = context ?: return
        com.kemono.viewer.ui.detail.DetailActivity.open(ctx, card)
    }
}
