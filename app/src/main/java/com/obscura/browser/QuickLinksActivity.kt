package com.obscura.browser

import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar

class QuickLinksActivity : AppCompatActivity() {

    private lateinit var quickLinks: QuickLinks
    private lateinit var list: RecyclerView
    private lateinit var empty: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        quickLinks = QuickLinks(this)
        setContentView(R.layout.activity_list)
        list = findViewById(R.id.list)
        empty = findViewById(R.id.empty)
        findViewById<TextView>(R.id.title).setText(R.string.quick_links)
        findViewById<ImageButton>(R.id.backButton).setOnClickListener { finish() }
        findViewById<TextView>(R.id.clearAll).apply {
            setText(R.string.add)
            setOnClickListener { edit(null) }
        }
        empty.setText(R.string.empty_quick_links)
        list.layoutManager = LinearLayoutManager(this)
        refresh()
    }

    private fun refresh() {
        val links = quickLinks.all()
        empty.isVisible = links.isEmpty()
        list.adapter = PageAdapter(
            links.mapIndexed { index, link -> PageEntry(link.label, link.url, index.toLong()) },
            R.drawable.ic_delete,
            onOpen = { row -> edit(row.time.toInt()) },
            onAction = { row -> remove(row.time.toInt()) },
        )
    }

    private fun update(links: List<QuickLink>) {
        quickLinks.save(links)
        refresh()
    }

    private fun remove(index: Int) {
        val before = quickLinks.all()
        update(before.filterIndexed { i, _ -> i != index })
        Snackbar.make(list, R.string.quick_link_removed, Snackbar.LENGTH_LONG)
            .setBackgroundTint(getColor(R.color.surface2))
            .setTextColor(getColor(R.color.text))
            .setActionTextColor(getColor(R.color.accent))
            .setAction(R.string.undo) { update(before) }
            .show()
    }

    private fun edit(index: Int?) {
        val current = index?.let { quickLinks.all().getOrNull(it) }
        val name = EditText(this).apply {
            hint = getString(R.string.name)
            filters = arrayOf(InputFilter.LengthFilter(QuickLinks.MAX_LABEL))
            setSingleLine()
            setText(current?.label)
        }
        val address = EditText(this).apply {
            hint = getString(R.string.web_address)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(current?.url)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val side = (22 * resources.displayMetrics.density).toInt()
            setPadding(side, side / 3, side, 0)
            addView(name)
            addView(address)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(if (current == null) R.string.add_quick_link else R.string.edit_quick_link)
            .setView(box)
            .setPositiveButton(R.string.save) { _, _ -> save(index, name.text.toString(), address.text.toString()) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun save(index: Int?, name: String, address: String) {
        val url = QuickLinks.normalizeUrl(address)
        if (url == null) {
            Toast.makeText(this, R.string.invalid_address, Toast.LENGTH_SHORT).show()
            return
        }
        val link = QuickLink(QuickLinks.shortLabel(name, url), url)
        val links = quickLinks.all().toMutableList()
        if (index != null && index in links.indices) links[index] = link else links.add(link)
        update(links)
    }
}
