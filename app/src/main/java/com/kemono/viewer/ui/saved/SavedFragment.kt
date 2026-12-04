package com.kemono.viewer.ui.saved

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.kemono.viewer.data.model.PostCard
import com.kemono.viewer.data.store.FavoriteStore
import com.kemono.viewer.databinding.FragmentGridListBinding
import com.kemono.viewer.ui.adapter.PostAdapter
import com.kemono.viewer.ui.detail.DetailActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Locally favorited galleries. */
class SavedFragment : Fragment() {
    private lateinit var b: FragmentGridListBinding
    private lateinit var adapter: PostAdapter

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        b = FragmentGridListBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        adapter = PostAdapter(
            onClick = { DetailActivity.open(requireContext(), it) },
            onFav = { card, add -> if (add) FavoriteStore.toggle(card) else FavoriteStore.remove(card.key); refresh() },
            isFav = { FavoriteStore.contains(it) },
        )
        b.recycler.layoutManager = GridLayoutManager(requireContext(), 2)
        b.recycler.adapter = adapter
        b.refresh.isEnabled = false
        b.progress.visibility = View.GONE
        refresh()
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) { FavoriteStore.all() }
            adapter.submitList(list)
            b.empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        }
    }
}
