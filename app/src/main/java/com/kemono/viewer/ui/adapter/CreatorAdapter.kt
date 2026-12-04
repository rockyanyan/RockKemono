package com.kemono.viewer.ui.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.kemono.viewer.R
import com.kemono.viewer.data.model.CreatorItem
import com.kemono.viewer.databinding.ItemCreatorBinding

/** Single-column list of creators returned by the creator search. */
class CreatorAdapter(
    private val onClick: (CreatorItem) -> Unit,
) : ListAdapter<CreatorItem, CreatorAdapter.VH>(Diff()) {

    class VH(val b: ItemCreatorBinding) : RecyclerView.ViewHolder(b.root)

    class Diff : DiffUtil.ItemCallback<CreatorItem>() {
        override fun areItemsTheSame(a: CreatorItem, b: CreatorItem) = a.key == b.key
        override fun areContentsTheSame(a: CreatorItem, b: CreatorItem) = a == b
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemCreatorBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        val b = holder.b
        b.root.setOnClickListener { onClick(item) }
        b.ivAvatar.load(item.avatar) {
            crossfade(true)
            placeholder(R.drawable.bg_circle)
            error(R.drawable.ic_person)
        }
        b.tvName.text = item.displayName
        b.tvService.text = if (item.postCount > 0) {
            b.root.context.getString(R.string.creator_service_posts, item.service, item.postCount)
        } else {
            item.service
        }
    }
}
