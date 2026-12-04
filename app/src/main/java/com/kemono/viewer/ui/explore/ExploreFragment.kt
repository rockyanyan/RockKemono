package com.kemono.viewer.ui.explore

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.kemono.viewer.R
import com.kemono.viewer.data.Repository
import com.kemono.viewer.data.net.Api
import com.kemono.viewer.databinding.FragmentExploreBinding
import com.kemono.viewer.ui.list.TaggedListActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Tag cloud built from `/api/v1/posts/tags`, ordered by post count. */
class ExploreFragment : Fragment() {
    private lateinit var b: FragmentExploreBinding

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        b = FragmentExploreBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.recycler.layoutManager = GridLayoutManager(requireContext(), 1)
        b.refresh.setColorSchemeResources(R.color.accent_red, R.color.accent)
        b.refresh.setOnRefreshListener { load() }
        load()
    }

    private fun load() {
        lifecycleScope.launch {
            b.refresh.isRefreshing = true
            val result = withContext(Dispatchers.IO) {
                runCatching { Repository.tags() }
            }
            b.refresh.isRefreshing = false
            val tags = result.getOrNull()
            if (tags.isNullOrEmpty()) {
                val reason = Api.lastError.ifEmpty {
                    result.exceptionOrNull()?.message ?: getString(R.string.error_network)
                }
                Toast.makeText(requireContext(), getString(R.string.error_with_reason, reason), Toast.LENGTH_LONG).show()
                return@launch
            }
            b.recycler.adapter = TagAdapter(tags) { tag ->
                TaggedListActivity.open(requireContext(), tag, tag)
            }
        }
    }

    /** One section: a "TAGS" header plus a wrapping chip group. */
    class TagAdapter(
        private val tags: List<Pair<String, Int>>,
        private val onClick: (String) -> Unit,
    ) : RecyclerView.Adapter<TagAdapter.VH>() {

        class VH(val root: LinearLayout, val header: TextView, val group: ChipGroup) :
            RecyclerView.ViewHolder(root)

        override fun onCreateViewHolder(p: ViewGroup, t: Int): VH {
            val ll = LinearLayout(p.context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = RecyclerView.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                setPadding(0, 0, 0, 24)
            }
            val header = TextView(p.context).apply {
                textSize = 13f
                setTextColor(p.context.getColor(R.color.text_muted))
                setPadding(32, 32, 32, 12)
            }
            val group = ChipGroup(p.context).apply {
                isSingleLine = false
                setPadding(24, 0, 24, 0)
            }
            ll.addView(header)
            ll.addView(group)
            return VH(ll, header, group)
        }

        override fun onBindViewHolder(h: VH, pos: Int) {
            h.header.text = h.root.context.getString(R.string.explore_tags)
            h.group.removeAllViews()
            tags.forEach { (tag, count) ->
                val chip = Chip(h.root.context).apply {
                    text = if (count > 0) "$tag · $count" else tag
                    isClickable = true
                    isCheckable = false
                    setOnClickListener { onClick(tag) }
                }
                h.group.addView(chip)
            }
        }

        override fun getItemCount() = 1
    }
}
