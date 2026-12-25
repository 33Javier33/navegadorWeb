package com.obscura.browser

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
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

/** The open tabs as cards, each with a picture of its page. */
class TabAdapter(
    private val tabs: List<BrowserTab>,
    private val currentId: () -> Int?,
    private val onSelect: (BrowserTab) -> Unit,
    private val onClose: (BrowserTab) -> Unit,
) : RecyclerView.Adapter<TabAdapter.Holder>() {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.tabIcon)
        val title: TextView = view.findViewById(R.id.tabTitle)
        val url: TextView = view.findViewById(R.id.tabUrl)
        val close: ImageButton = view.findViewById(R.id.tabClose)
        val shot: View = view.findViewById(R.id.tabShot)
        val initial: TextView = view.findViewById(R.id.tabInitial)
        val image: ImageView = view.findViewById(R.id.tabImage)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val holder = Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_tab, parent, false))
        holder.shot.clipToOutline = true
        holder.image.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> showTop(holder.image) }
        return holder
    }

    override fun getItemCount(): Int = tabs.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val tab = tabs[position]
        val context = holder.itemView.context
        val site = Uri.parse(tab.url).host?.removePrefix("www.").orEmpty()
        val name = tab.title.ifBlank { site.ifBlank { context.getString(R.string.new_tab) } }
        holder.title.text = name
        holder.url.text = if (tab.isHome) context.getString(R.string.home_page) else site
        val favicon = tab.favicon.takeIf { !tab.incognito && !tab.isHome }
        if (favicon != null) {
            holder.icon.setImageBitmap(favicon)
            holder.icon.imageTintList = null
        } else {
            holder.icon.setImageResource(
                when {
                    tab.incognito -> R.drawable.ic_incognito
                    tab.isHome -> R.drawable.ic_home
                    else -> R.drawable.ic_globe
                }
            )
            holder.icon.imageTintList = ContextCompat.getColorStateList(context, R.color.text_dim)
        }
        // Hasta que haya una imagen de la página, la inicial del sitio con su color
        holder.initial.text = HomePage.monogram(site.ifBlank { name })
        holder.initial.backgroundTintList = ColorStateList.valueOf(
            Color.HSVToColor(floatArrayOf(Math.floorMod(site.hashCode(), 360).toFloat(), 0.5f, 0.5f))
        )
        holder.image.setImageBitmap(tab.shot)
        showTop(holder.image)
        holder.itemView.isSelected = tab.id == currentId()
        holder.itemView.setOnClickListener { onSelect(tab) }
        holder.close.setOnClickListener { onClose(tab) }
    }

    /** Fills the card with the picture without cutting the top of the page. */
    private fun showTop(image: ImageView) {
        val picture = image.drawable ?: return
        if (image.width == 0 || picture.intrinsicWidth <= 0) return
        val scale = maxOf(
            image.width / picture.intrinsicWidth.toFloat(),
            image.height / picture.intrinsicHeight.toFloat()
        )
        image.imageMatrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate((image.width - picture.intrinsicWidth * scale) / 2, 0f)
        }
    }
}

class PageAdapter(
    private val items: List<PageEntry>,
    @DrawableRes private val actionIcon: Int,
    private val onOpen: (PageEntry) -> Unit,
    private val onAction: (PageEntry) -> Unit,
    @StringRes private val actionLabel: Int = R.string.delete,
    @DrawableRes private val icon: Int = R.drawable.ic_globe,
) : RecyclerView.Adapter<PageAdapter.Holder>() {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.pageIcon)
        val title: TextView = view.findViewById(R.id.pageTitle)
        val url: TextView = view.findViewById(R.id.pageUrl)
        val action: ImageButton = view.findViewById(R.id.pageAction)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_page, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val entry = items[position]
        holder.icon.setImageResource(icon)
        holder.title.text = entry.title.ifBlank { entry.url }
        holder.url.text = entry.url
        holder.action.setImageResource(actionIcon)
        holder.action.contentDescription = holder.itemView.context.getString(actionLabel)
        holder.itemView.setOnClickListener { onOpen(entry) }
        holder.action.setOnClickListener { onAction(entry) }
    }
}
