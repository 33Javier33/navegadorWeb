package com.obscura.browser

import android.app.DownloadManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.text.format.Formatter
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class DownloadsActivity : AppCompatActivity() {

    private lateinit var downloads: Downloads
    private val installer by lazy { Installer(this) }
    private lateinit var list: RecyclerView
    private lateinit var empty: TextView
    private var shown: List<DownloadEntry>? = null

    private val handler = Handler(Looper.getMainLooper())
    private val refresher = Runnable { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        downloads = Downloads(this)
        setContentView(R.layout.activity_list)
        list = findViewById(R.id.list)
        empty = findViewById(R.id.empty)
        findViewById<TextView>(R.id.title).setText(R.string.downloads)
        findViewById<TextView>(R.id.clearAll).isVisible = false
        findViewById<ImageButton>(R.id.backButton).setOnClickListener { finish() }
        empty.setText(R.string.empty_downloads)
        list.layoutManager = LinearLayoutManager(this)
    }

    override fun onResume() {
        super.onResume()
        installer.resume()
        refresh()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refresher)
    }

    private fun refresh() {
        handler.removeCallbacks(refresher)
        val entries = downloads.all()
        if (entries != shown) show(entries)
        if (entries.any { !isFinished(it) }) handler.postDelayed(refresher, 1000)
    }

    private fun show(entries: List<DownloadEntry>) {
        shown = entries
        empty.isVisible = entries.isEmpty()
        val byId = entries.associateBy { it.id }
        val position = list.layoutManager?.onSaveInstanceState()
        list.adapter = PageAdapter(
            entries.map { PageEntry(it.name, describe(it), it.id) },
            R.drawable.ic_more,
            onOpen = { row -> byId[row.time]?.let { open(it) } },
            onAction = { row -> byId[row.time]?.let { showOptions(it) } },
            actionLabel = R.string.menu,
        )
        list.layoutManager?.onRestoreInstanceState(position)
    }

    private fun isFinished(entry: DownloadEntry): Boolean =
        entry.status == DownloadManager.STATUS_SUCCESSFUL || entry.status == DownloadManager.STATUS_FAILED

    private fun describe(entry: DownloadEntry): String {
        val done = Formatter.formatShortFileSize(this, entry.done)
        return when (entry.status) {
            DownloadManager.STATUS_SUCCESSFUL -> {
                val date = DateUtils.formatDateTime(
                    this,
                    entry.time,
                    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL
                )
                "$done · $date"
            }
            DownloadManager.STATUS_FAILED -> getString(R.string.download_failed)
            else -> if (entry.total > 0) {
                getString(R.string.downloading_of, done, Formatter.formatShortFileSize(this, entry.total))
            } else {
                getString(R.string.downloading)
            }
        }
    }

    private fun open(entry: DownloadEntry) {
        if (Installer.isApk(entry)) {
            installer.install(entry)
        } else if (entry.status == DownloadManager.STATUS_SUCCESSFUL) {
            downloads.open(entry)
        } else {
            Toast.makeText(this, describe(entry), Toast.LENGTH_SHORT).show()
        }
    }

    private fun showOptions(entry: DownloadEntry) {
        val options = buildList<Pair<Int, () -> Unit>> {
            if (entry.status == DownloadManager.STATUS_SUCCESSFUL) {
                add((if (Installer.isApk(entry)) R.string.install else R.string.open) to { open(entry) })
                add(R.string.share to { downloads.share(entry) })
            }
            add((if (isFinished(entry)) R.string.delete else R.string.cancel_download) to { confirmDelete(entry) })
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(entry.name)
            .setItems(options.map { getString(it.first) }.toTypedArray()) { _, which ->
                options[which].second()
            }
            .show()
    }

    private fun confirmDelete(entry: DownloadEntry) {
        MaterialAlertDialogBuilder(this)
            .setTitle(entry.name)
            .setMessage(R.string.delete_download_confirm)
            .setPositiveButton(R.string.delete) { _, _ ->
                downloads.delete(entry.id)
                refresh()
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }
}
