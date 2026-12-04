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
import com.kemono.viewer.data.net.Api
import com.kemono.viewer.databinding.FragmentSearchBinding
import com.kemono.viewer.ui.adapter.CreatorAdapter
import com.kemono.viewer.ui.adapter.PostAdapter
import com.kemono.viewer.ui.creator.CreatorActivity
import com.kemono.viewer.ui.detail.DetailActivity
import com.kemono.viewer.data.store.FavoriteStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Search across posts or creators, optionally narrowed to one mirror platform. */
class SearchFragment : Fragment() {
    private var _b: FragmentSearchBinding? = null
    private val b get() = _b

    private var postAdapter: PostAdapter? = null
    private var creatorAdapter: CreatorAdapter? = null

    private var query: String = ""
    private var platform: String = ""
    private var creatorsMode = false
    private var page = 0
    private var loading = false
    private var hasMore = true
    private var emptyStreak = 0
    private var job: Job? = null
    private val posts = mutableListOf<PostCard>()

    private companion object {
        /** Pages can legitimately contain zero rows after platform filtering. */
        const val MAX_EMPTY_PAGES = 8
    }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        val bind = FragmentSearchBinding.inflate(i, c, false)
        _b = bind
        return bind.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val bind = _b ?: return
        postAdapter = PostAdapter(
            onClick = { DetailActivity.open(requireContext(), it) },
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
        creatorAdapter = CreatorAdapter { item -> openCreator(item) }

        bind.recycler.layoutManager = GridLayoutManager(requireContext(), 2)
        bind.recycler.adapter = postAdapter

        buildPlatformChips()
        bind.btnSearch.setOnClickListener { doSearch() }
        bind.etQuery.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                doSearch()
                true
            } else false
        }
        bind.groupMode.setOnCheckedStateChangeListener { _, ids ->
            val wantCreators = ids.firstOrNull() == R.id.chipCreators
            if (wantCreators == creatorsMode) return@setOnCheckedStateChangeListener
            creatorsMode = wantCreators
            applyMode()
            doSearch()
        }
        applyMode()
    }

    override fun onDestroyView() {
        job?.cancel()
        job = null
        loading = false
        _b?.recycler?.adapter = null
        postAdapter = null
        creatorAdapter = null
        _b = null
        super.onDestroyView()
    }

    private fun toast(res: Int) {
        val ctx = context ?: return
        Toast.makeText(ctx, res, Toast.LENGTH_SHORT).show()
    }

    private fun buildPlatformChips() {
        val bind = _b ?: return
        bind.groupPlatform.removeAllViews()
        val all = Chip(requireContext()).apply {
            text = getString(R.string.platform_all)
            isCheckable = true
            isChecked = true
            tag = ""
            setOnClickListener { selectPlatform("") }
        }
        bind.groupPlatform.addView(all)
        for (svc in Repository.SERVICES) {
            val chip = Chip(requireContext()).apply {
                text = svc
                isCheckable = true
                tag = svc
                setOnClickListener { selectPlatform(svc) }
            }
            bind.groupPlatform.addView(chip)
        }
    }

    private fun selectPlatform(svc: String) {
        if (platform == svc) return
        platform = svc
        doSearch()
    }

    /** Swap adapter + layout manager together; order matters for stable scrolling. */
    private fun applyMode() {
        val bind = _b ?: return
        if (creatorsMode) {
            bind.recycler.layoutManager = LinearLayoutManager(requireContext())
            bind.recycler.adapter = creatorAdapter
            bind.empty.text = getString(R.string.search_empty_creators)
        } else {
            bind.recycler.layoutManager = GridLayoutManager(requireContext(), 2)
            bind.recycler.adapter = postAdapter
            bind.empty.text = getString(R.string.search_empty_hint)
        }
        bind.recycler.adapter?.notifyDataSetChanged()
    }

    private fun openCreator(item: CreatorItem) {
        val ctx = context ?: return
        CreatorActivity.open(ctx, item.service, item.user, item.name)
    }

    private fun doSearch() {
        val bind = _b ?: return
        val q = bind.etQuery.text?.toString()?.trim().orEmpty()
        if (q.isEmpty() && platform.isEmpty() && !creatorsMode) {
            toast(R.string.search_empty_hint)
            return
        }
        query = q
        page = 0
        hasMore = true
        loading = false
        emptyStreak = 0
        posts.clear()
        postAdapter?.submitList(emptyList())
        creatorAdapter?.submitList(emptyList())
        bind.empty.visibility = View.GONE
        job?.cancel()
        if (creatorsMode) searchCreators() else loadMore()
    }

    private fun searchCreators() {
        val bind = _b ?: return
        loading = true
        bind.progress.visibility = View.VISIBLE
        job = viewLifecycleOwner.lifecycleScope.launch {
            val result = runCatching { Repository.findCreators(query, platform) }
            // Guard: the view is gone when the tab was switched mid-flight.
            val cur = _b ?: return@launch
            loading = false
            cur.progress.visibility = View.GONE
            val list = result.getOrNull()
            if (list == null) {
                cur.empty.text = getString(R.string.error_with_reason, Api.lastError.ifEmpty { "Search failed" })
                cur.empty.visibility = View.VISIBLE
                return@launch
            }
            creatorAdapter?.submitList(list)
            cur.empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun loadMore() {
        val bind = _b ?: return
        if (loading || !hasMore) return
        loading = true
        bind.progress.visibility = View.VISIBLE
        job = viewLifecycleOwner.lifecycleScope.launch {
            delay(120)
            val result = runCatching { Repository.searchPosts(query, platform, page + 1) }
            val cur = _b ?: return@launch
            loading = false
            cur.progress.visibility = View.GONE
            val paged = result.getOrNull()
            if (paged == null) {
                if (posts.isEmpty()) {
                    cur.empty.text = getString(R.string.error_with_reason, Api.lastError.ifEmpty { "Search failed" })
                    cur.empty.visibility = View.VISIBLE
                }
                hasMore = false
                return@launch
            }
            page = paged.page
            emptyStreak = if (paged.items.isEmpty()) emptyStreak + 1 else 0
            hasMore = paged.hasMore && emptyStreak < MAX_EMPTY_PAGES
            posts.addAll(paged.items.filter { n -> posts.none { it.key == n.key } })
            postAdapter?.submitList(posts.toList())
            cur.empty.visibility = if (posts.isEmpty()) View.VISIBLE else View.GONE
            // Filtered pages can be empty but still have more behind them: keep going.
            if (posts.isEmpty() && hasMore) loadMore()
        }
    }
}
