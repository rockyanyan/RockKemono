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
import com.kemono.viewer.R
import com.kemono.viewer.data.Repository
import com.kemono.viewer.data.model.PostCard
import com.kemono.viewer.data.store.FavoriteStore
import com.kemono.viewer.databinding.FragmentSearchBinding
import com.kemono.viewer.ui.adapter.PostAdapter
import com.kemono.viewer.ui.detail.DetailActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Keyword search over gallery titles. */
class SearchFragment : Fragment() {
    private lateinit var b: FragmentSearchBinding
    private val items = mutableListOf<PostCard>()
    private lateinit var adapter: PostAdapter
    private var query = ""
    private var page = 0
    private var loading = false
    private var hasMore = true

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        b = FragmentSearchBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        adapter = PostAdapter(
            onClick = { DetailActivity.open(requireContext(), it) },
            onFav = { card, add ->
                if (add) FavoriteStore.toggle(card) else FavoriteStore.remove(card.key)
            },
            isFav = { FavoriteStore.contains(it) },
        )
        b.recycler.layoutManager = GridLayoutManager(requireContext(), 2)
        b.recycler.adapter = adapter
        b.btnSearch.setOnClickListener { doSearch() }
        b.etQuery.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) { doSearch(); true } else false
        }
        b.recycler.addOnScrollListener(object : androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: androidx.recyclerview.widget.RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as? GridLayoutManager ?: return
                if (dy > 0 && !loading && hasMore && query.isNotEmpty() &&
                    lm.findLastVisibleItemPosition() >= lm.itemCount - 4) loadMore()
            }
        })
    }

    private fun doSearch() {
        val q = b.etQuery.text?.toString()?.trim().orEmpty()
        if (q.isEmpty()) { Toast.makeText(requireContext(), R.string.search_hint, Toast.LENGTH_SHORT).show(); return }
        query = q
        page = 0
        hasMore = true
        items.clear()
        adapter.submitList(emptyList())
        loadMore()
    }

    private fun loadMore() {
        if (loading || !hasMore) return
        loading = true
        b.progress.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { Repository.search(query, page + 1) }.getOrNull()
            }
            b.progress.visibility = View.GONE
            loading = false
            if (result == null) {
                Toast.makeText(requireContext(), R.string.error_network, Toast.LENGTH_SHORT).show()
                return@launch
            }
            page = result.page
            hasMore = result.hasMore
            items.addAll(result.items.filter { n -> items.none { it.key == n.key } })
            adapter.submitList(items.toList())
            b.empty.visibility = if (items.isEmpty() && page > 0) View.VISIBLE else View.GONE
        }
    }
}
