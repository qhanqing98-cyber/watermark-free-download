package com.pcxx.douyindl.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.pcxx.douyindl.databinding.ItemSiteBinding

/** 浏览器首页的网站网格适配器 */
class SiteAdapter(
    private val onClick: (BrowserSite) -> Unit,
    private val onLongClick: (BrowserSite) -> Unit,
) : RecyclerView.Adapter<SiteAdapter.VH>() {

    private val items = mutableListOf<BrowserSite>()

    fun submit(list: List<BrowserSite>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemSiteBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])

    inner class VH(private val b: ItemSiteBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(site: BrowserSite) {
            b.tvSiteIcon.text = site.name.take(1)
            b.tvSiteName.text = site.name
            b.root.setOnClickListener { onClick(site) }
            b.root.setOnLongClickListener {
                onLongClick(site)
                true
            }
        }
    }
}
