package com.kemono.viewer.ui.history

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.kemono.viewer.R
import com.kemono.viewer.data.store.FavoriteStore
import com.kemono.viewer.data.store.HistoryStore
import com.kemono.viewer.databinding.FragmentHistoryBinding
import com.kemono.viewer.ui.adapter.PostAdapter
import com.kemono.viewer.ui.detail.DetailActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Recently viewed galleries, backed by HistoryStore. */
class HistoryFragment : Fragment() {
    private lateinit var b: FragmentHistoryBinding
    private lateinit var adapter: PostAdapter

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        b = FragmentHistoryBinding.inflate(i, c, false)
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

        b.btnClear.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.history_clear)
                .setMessage(R.string.history_clear_confirm)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    HistoryStore.clear()
                    refresh()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        refresh()
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) { HistoryStore.all() }
            adapter.submitList(list)
            b.empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            b.tvCount.text = getString(R.string.history_count, list.size)
        }
    }
}
