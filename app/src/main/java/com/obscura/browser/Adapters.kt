package com.obscura.browser

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.recyclerview.widget.RecyclerView

data class MenuItem(@DrawableRes val icon: Int, val label: String, val action: () -> Unit)

class MenuAdapter(
    private val items: List<MenuItem>,
    private val onClick: (MenuItem) -> Unit,
) : RecyclerView.Adapter<MenuAdapter.Holder>() {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.menuIcon)
        val label: TextView = view.findViewById(R.id.menuLabel)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_menu, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.icon.setImageResource(item.icon)
        holder.label.text = item.label
        holder.itemView.setOnClickListener { onClick(item) }
    }
}

class TabAdapter(
    private val tabs: List<BrowserTab>,
    private val currentId: Int?,
    private val onSelect: (BrowserTab) -> Unit,
    private val onClose: (BrowserTab) -> Unit,
) : RecyclerView.Adapter<TabAdapter.Holder>() {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.tabIcon)
        val title: TextView = view.findViewById(R.id.tabTitle)
        val url: TextView = view.findViewById(R.id.tabUrl)
        val close: ImageButton = view.findViewById(R.id.tabClose)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_tab, parent, false))

    override fun getItemCount(): Int = tabs.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val tab = tabs[position]
        val context = holder.itemView.context
        holder.title.text = tab.title.ifBlank { context.getString(R.string.new_tab) }
        holder.url.text = if (tab.isHome) context.getString(R.string.app_name) else tab.url
        holder.icon.setImageResource(
            if (tab.incognito) R.drawable.ic_incognito else R.drawable.ic_globe
        )
        holder.itemView.alpha = if (tab.id == currentId) 1f else 0.72f
        holder.itemView.setOnClickListener { onSelect(tab) }
        holder.close.setOnClickListener { onClose(tab) }
    }
}

class PageAdapter(
    private val items: List<PageEntry>,
    @DrawableRes private val actionIcon: Int,
    private val onOpen: (PageEntry) -> Unit,
    private val onAction: (PageEntry) -> Unit,
    @StringRes private val actionLabel: Int = R.string.delete,
) : RecyclerView.Adapter<PageAdapter.Holder>() {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.pageTitle)
        val url: TextView = view.findViewById(R.id.pageUrl)
        val action: ImageButton = view.findViewById(R.id.pageAction)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_page, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val entry = items[position]
        holder.title.text = entry.title.ifBlank { entry.url }
        holder.url.text = entry.url
        holder.action.setImageResource(actionIcon)
        holder.action.contentDescription = holder.itemView.context.getString(actionLabel)
        holder.itemView.setOnClickListener { onOpen(entry) }
        holder.action.setOnClickListener { onAction(entry) }
    }
}
