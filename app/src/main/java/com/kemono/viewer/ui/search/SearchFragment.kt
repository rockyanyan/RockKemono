package com.kemono.viewer.ui.search

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.kemono.viewer.R
import com.kemono.viewer.data.Repository
import com.kemono.viewer.data.model.CreatorItem
import com.kemono.viewer.data.model.PostCard
import com.kemono.viewer.data.store.FavoriteStore
import com.kemono.viewer.databinding.FragmentSearchBinding
import com.kemono.viewer.ui.adapter.CreatorAdapter
import com.kemono.viewer.ui.adapter.PostAdapter
import com.kemono.viewer.ui.creator.CreatorActivity
import com.kemono.viewer.ui.detail.DetailActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Search with two modes and a platform filter.
 *
 *  - Posts: server-side `q` search, narrowed to the selected platform locally
 *    (the API ignores `service` on `/posts`).
 *  - Creators: the API has no creator search endpoint, so the directory is
 *    downloaded once, cached, and filtered on device.
 */
class SearchFragment : Fragment() {
    private companion object {
        /** How many consecutive platform-filtered-empty pages to walk before stopping. */
        const val MAX_EMPTY_PAGES = 8
    }

    private lateinit var b: FragmentSearchBinding

    private val posts = mutableListOf<PostCard>()
    private lateinit var postAdapter: PostAdapter
    private lateinit var creatorAdapter: CreatorAdapter

    private var query = ""
    private var platform = ""
    private var creatorsMode = false
    private var page = 0
    private var loading = false
    private var hasMore = true
    private var job: Job? = null
    // A platform filter can empty several pages in a row; stop instead of
    // hammering the API (it rate-limits hard) when nothing turns up.
    private var emptyStreak = 0

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        b = FragmentSearchBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        postAdapter = PostAdapter(
            onClick = { DetailActivity.open(requireContext(), it) },
            onFav = { card, add ->
                if (add) FavoriteStore.toggle(card) else FavoriteStore.remove(card.key)
            },
            isFav = { FavoriteStore.contains(it) },
        )
        creatorAdapter = CreatorAdapter { c ->
            CreatorActivity.open(requireContext(), c.service, c.user, c.displayName)
        }

        b.recycler.layoutManager = GridLayoutManager(requireContext(), 2)
        b.recycler.adapter = postAdapter

        buildPlatformChips()

        b.btnSearch.setOnClickListener { doSearch() }
        b.etQuery.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) { doSearch(); true } else false
        }
        b.groupMode.setOnCheckedStateChangeListener { _, ids ->
            val wantCreators = ids.firstOrNull() == R.id.chipCreators
            if (wantCreators != creatorsMode) {
                creatorsMode = wantCreators
                applyMode()
                if (query.isNotEmpty() || creatorsMode) doSearch()
            }
        }
        b.recycler.addOnScrollListener(object : androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: androidx.recyclerview.widget.RecyclerView, dx: Int, dy: Int) {
                if (creatorsMode || dy <= 0 || loading || !hasMore) return
                val lm = rv.layoutManager as? GridLayoutManager ?: return
                if (lm.findLastVisibleItemPosition() >= lm.itemCount - 4) loadMore()
            }
        })
    }

    /** Platform chips: "All" plus every mirrored service. */
    private fun buildPlatformChips() {
        val group = b.groupPlatform
        group.removeAllViews()
        val all = Chip(requireContext()).apply {
            text = getString(R.string.platform_all)
            isCheckable = true
            isChecked = true
            id = View.generateViewId()
            setOnClickListener { selectPlatform("") }
        }
        group.addView(all)
        for (svc in Repository.SERVICES) {
            val chip = Chip(requireContext()).apply {
                text = svc
                isCheckable = true
                id = View.generateViewId()
                tag = svc
                setOnClickListener { selectPlatform(svc) }
            }
            group.addView(chip)
        }
    }

    private fun selectPlatform(svc: String) {
        platform = svc
        if (query.isNotEmpty() || creatorsMode) doSearch()
    }

    /** Creators are a one-column list; posts are a two-column grid. */
    private fun applyMode() {
        // Layout manager first: RecyclerView expects it to exist before an adapter.
        b.recycler.layoutManager = if (creatorsMode) {
            LinearLayoutManager(requireContext())
        } else {
            GridLayoutManager(requireContext(), 2)
        }
        b.recycler.adapter = if (creatorsMode) creatorAdapter else postAdapter
        b.empty.text = getString(
            if (creatorsMode) R.string.search_empty_creators else R.string.search_empty_hint
        )
        b.empty.visibility = View.VISIBLE
        creatorAdapter.submitList(emptyList())
        postAdapter.submitList(emptyList())
        posts.clear()
    }

    private fun doSearch() {
        val q = b.etQuery.text?.toString()?.trim().orEmpty()
        if (q.isEmpty() && platform.isEmpty() && !creatorsMode) {
            Toast.makeText(requireContext(), R.string.search_hint, Toast.LENGTH_SHORT).show()
            return
        }
        query = q
        page = 0
        hasMore = true
        emptyStreak = 0
        posts.clear()
        postAdapter.submitList(emptyList())
        creatorAdapter.submitList(emptyList())
        job?.cancel()
        if (creatorsMode) searchCreators() else loadMore()
    }

    private fun searchCreators() {
        if (loading) return
        loading = true
        b.progress.visibility = View.VISIBLE
        b.empty.visibility = View.GONE
        job = lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { Repository.findCreators(query, platform) }
            }
            b.progress.visibility = View.GONE
            loading = false
            val list: List<CreatorItem>? = result.getOrNull()
            if (list == null) {
                b.empty.text = getString(R.string.error_network)
                b.empty.visibility = View.VISIBLE
                return@launch
            }
            creatorAdapter.submitList(list)
            b.empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun loadMore() {
        if (loading || !hasMore) return
        loading = true
        b.progress.visibility = View.VISIBLE
        job = lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { Repository.searchPosts(query, platform, page + 1) }.getOrNull()
            }
            b.progress.visibility = View.GONE
            loading = false
            if (result == null) {
                b.empty.text = getString(R.string.error_network)
                b.empty.visibility = if (posts.isEmpty()) View.VISIBLE else View.GONE
                return@launch
            }
            page = result.page
            // A platform filter can empty a page even though more pages exist,
            // so keep paging until something shows up or the feed runs out.
            val fresh = result.items.filter { n -> posts.none { it.key == n.key } }
            emptyStreak = if (fresh.isEmpty()) emptyStreak + 1 else 0
            posts.addAll(fresh)
            hasMore = result.hasMore && emptyStreak < MAX_EMPTY_PAGES
            postAdapter.submitList(posts.toList())
            if (posts.isEmpty() && hasMore) {
                loading = false
                loadMore()
                return@launch
            }
            b.empty.visibility = if (posts.isEmpty() && page > 0) View.VISIBLE else View.GONE
        }
    }
}
