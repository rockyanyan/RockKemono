package com.kemono.viewer.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.kemono.viewer.R
import com.kemono.viewer.data.model.PostCard
import com.kemono.viewer.databinding.ItemVideoBinding

/** Grid adapter for post cards. */
class PostAdapter(
    private val onClick: (PostCard) -> Unit,
    private val onFav: (PostCard, Boolean) -> Unit,
    private val isFav: (String) -> Boolean,
) : ListAdapter<PostCard, PostAdapter.VH>(Diff()) {

    class VH(val b: ItemVideoBinding) : RecyclerView.ViewHolder(b.root)

    class Diff : DiffUtil.ItemCallback<PostCard>() {
        override fun areItemsTheSame(a: PostCard, b: PostCard) = a.key == b.key
        override fun areContentsTheSame(a: PostCard, b: PostCard) = a == b
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemVideoBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        val b = holder.b
        b.root.setOnClickListener { onClick(item) }
        b.ivCover.load(item.cover) {
            crossfade(true)
            placeholder(R.drawable.bg_card)
            error(R.drawable.ic_broken_image)
        }
        b.tvTitle.text = item.displayTitle
        val meta = buildString {
            if (item.date.isNotEmpty()) append(item.date.take(10))
            if (item.fileCount > 0) {
                if (isNotEmpty()) append("  ")
                append(item.fileCount).append(" files")
            }
        }
        b.tvMeta.text = meta
        b.tvBadge.visibility = if (item.hasVideo) View.VISIBLE else View.GONE
        if (item.hasVideo) b.tvBadge.text = "VIDEO"
        val fav = isFav(item.key)
        b.btnFav.setImageResource(if (fav) R.drawable.ic_favorite else R.drawable.ic_favorite_border)
        b.btnFav.setOnClickListener {
            val now = !isFav(item.key)
            onFav(item, now)
            b.btnFav.setImageResource(if (now) R.drawable.ic_favorite else R.drawable.ic_favorite_border)
        }
    }
}
