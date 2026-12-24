package com.obscura.browser

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class PagesActivity : AppCompatActivity() {

    private lateinit var store: Store
    private lateinit var list: RecyclerView
    private lateinit var empty: TextView
    private lateinit var title: TextView
    private lateinit var clearAll: TextView
    private var mode: String = MODE_BOOKMARKS

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_BOOKMARKS
        setContentView(R.layout.activity_list)
        list = findViewById(R.id.list)
        empty = findViewById(R.id.empty)
        title = findViewById(R.id.title)
        clearAll = findViewById(R.id.clearAll)

        title.setText(if (mode == MODE_HISTORY) R.string.history else R.string.bookmarks)
        list.layoutManager = LinearLayoutManager(this)
        findViewById<ImageButton>(R.id.backButton).setOnClickListener { finish() }
        clearAll.isVisible = mode == MODE_HISTORY
        clearAll.setOnClickListener { confirmClear() }
        refresh()
    }

    private fun refresh() {
        val entries = if (mode == MODE_HISTORY) store.history() else store.bookmarks()
        empty.isVisible = entries.isEmpty()
        empty.setText(
            if (mode == MODE_HISTORY) R.string.empty_history else R.string.empty_bookmarks
        )
        list.adapter = PageAdapter(
            entries,
            R.drawable.ic_delete,
            onOpen = { entry ->
                setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT_URL, entry.url))
                finish()
            },
            onAction = { entry ->
                if (mode == MODE_HISTORY) {
                    store.removeHistory(entry.url, entry.time)
                } else {
                    store.removeBookmark(entry.url)
                }
                refresh()
            }
        )
    }

    private fun confirmClear() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.history)
            .setMessage(R.string.clear_data_confirm)
            .setPositiveButton(R.string.clear) { _, _ ->
                store.clearHistory()
                refresh()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    companion object {
        const val MODE_BOOKMARKS = "bookmarks"
        const val MODE_HISTORY = "history"
        const val EXTRA_MODE = "mode"
        const val EXTRA_RESULT_URL = "url"

        fun intent(context: Context, mode: String): Intent =
            Intent(context, PagesActivity::class.java).putExtra(EXTRA_MODE, mode)
    }
}
