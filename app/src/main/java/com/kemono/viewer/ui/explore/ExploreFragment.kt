package com.kemono.viewer.ui.explore

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.kemono.viewer.R
import com.kemono.viewer.data.Repository
import com.kemono.viewer.data.net.Api
import com.kemono.viewer.databinding.FragmentExploreBinding
import com.kemono.viewer.ui.list.TaggedListActivity
import kotlinx.coroutines.launch

/** Tag cloud built from the live tag index. */
class ExploreFragment : Fragment() {
    private var _b: FragmentExploreBinding? = null
    private val b get() = _b
    private var tagAdapter: TagAdapter? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        val bind = FragmentExploreBinding.inflate(i, c, false)
        _b = bind
        return bind.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val bind = _b ?: return
        bind.recycler.layoutManager = LinearLayoutManager(requireContext())
        tagAdapter = TagAdapter(emptyList()) { tag ->
            TaggedListActivity.open(requireContext(), tag, tag)
        }
        bind.recycler.adapter = tagAdapter
        bind.refresh.setOnRefreshListener { load() }
        load()
    }

    override fun onDestroyView() {
        _b?.recycler?.adapter = null
        tagAdapter = null
        _b = null
        super.onDestroyView()
    }

    private fun load() {
        val bind = _b ?: return
        bind.refresh.isRefreshing = true
        bind.empty.visibility = View.GONE
        viewLifecycleOwner.lifecycleScope.launch {
            val tags = runCatching { Repository.tags() }.getOrNull()
            val cur = _b ?: return@launch
            cur.refresh.isRefreshing = false
            if (tags == null) {
                cur.empty.text = getString(R.string.error_with_reason, Api.lastError.ifEmpty { "Failed" })
                cur.empty.visibility = View.VISIBLE
                return@launch
            }
            tagAdapter?.submit(tags)
            cur.empty.visibility = if (tags.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    /** Public so tests can inject a fixed tag list without network access. */
    class TagAdapter(
        private var tags: List<Pair<String, Int>>,
        private val onClick: (String) -> Unit,
    ) : RecyclerView.Adapter<TagAdapter.VH>() {

        class VH(val chips: ChipGroup) : RecyclerView.ViewHolder(chips)

        fun submit(list: List<Pair<String, Int>>) {
            tags = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val group = ChipGroup(parent.context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                setPadding(0, 8, 0, 8)
            }
            return VH(group)
        }

        override fun getItemCount(): Int = 1

        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.chips.removeAllViews()
            for ((tag, count) in tags) {
                val chip = Chip(holder.chips.context).apply {
                    text = if (count > 0) "$tag \u00b7 $count" else tag
                    isClickable = true
                    setOnClickListener { onClick(tag) }
                }
                holder.chips.addView(chip)
            }
        }
    }
}
