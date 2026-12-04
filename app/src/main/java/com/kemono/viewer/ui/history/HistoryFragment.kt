package com.kemono.viewer.ui.history

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.kemono.viewer.R
import com.kemono.viewer.data.Settings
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
    private var _b: FragmentHistoryBinding? = null
    private var adapter: PostAdapter? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        val bind = FragmentHistoryBinding.inflate(i, c, false)
        _b = bind
        return bind.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val bind = _b ?: return
        adapter = PostAdapter(
            onClick = { DetailActivity.open(requireContext(), it) },
            onFav = { card, add ->
                if (add) FavoriteStore.toggle(card) else FavoriteStore.remove(card.key)
                refresh()
            },
            isFav = { FavoriteStore.contains(it) },
        )
        bind.recycler.layoutManager = GridLayoutManager(requireContext(), Settings.gridColumns)
        bind.recycler.adapter = adapter

        bind.btnClear.setOnClickListener {
            val ctx = context ?: return@setOnClickListener
            MaterialAlertDialogBuilder(ctx)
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

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroyView() {
        _b?.recycler?.adapter = null
        adapter = null
        _b = null
        super.onDestroyView()
    }

    private fun refresh() {
        val ad = adapter ?: return
        // View scope: a result landing after the view is gone must not touch it.
        viewLifecycleOwner.lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) { HistoryStore.all() }
            val bind = _b ?: return@launch
            ad.submitList(list)
            bind.empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            bind.tvCount.text = getString(R.string.history_count, list.size)
        }
    }
}
