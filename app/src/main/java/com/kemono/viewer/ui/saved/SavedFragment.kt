package com.kemono.viewer.ui.saved

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import com.kemono.viewer.R
import com.kemono.viewer.data.Settings
import com.kemono.viewer.data.model.PostCard
import com.kemono.viewer.data.store.FavoriteStore
import com.kemono.viewer.databinding.FragmentGridListBinding
import com.kemono.viewer.ui.adapter.PostAdapter
import com.kemono.viewer.ui.detail.DetailActivity

/** Locally stored favourites (no paging, no network). */
class SavedFragment : Fragment() {
    private var _b: FragmentGridListBinding? = null
    private var adapter: PostAdapter? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        val bind = FragmentGridListBinding.inflate(i, c, false)
        _b = bind
        return bind.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val bind = _b ?: return
        bind.refresh.isEnabled = false
        bind.progress.visibility = View.GONE
        adapter = PostAdapter(
            onClick = { DetailActivity.open(requireContext(), it) },
            onFav = { card, add ->
                if (!add) FavoriteStore.remove(card.key)
                reload()
            },
            isFav = { FavoriteStore.contains(it) },
        )
        bind.recycler.layoutManager = GridLayoutManager(requireContext(), Settings.gridColumns)
        bind.recycler.adapter = adapter
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    override fun onDestroyView() {
        _b?.recycler?.adapter = null
        adapter = null
        _b = null
        super.onDestroyView()
    }

    private fun reload() {
        val bind = _b ?: return
        val ad = adapter ?: return
        val items: List<PostCard> = FavoriteStore.all()
        ad.submitList(items)
        bind.empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }
}
