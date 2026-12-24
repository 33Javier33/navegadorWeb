package com.obscura.browser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class PageEntry(val title: String, val url: String, val time: Long)

class Store(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun bookmarks(): List<PageEntry> = read(KEY_BOOKMARKS).sortedByDescending { it.time }

    fun history(): List<PageEntry> = read(KEY_HISTORY)

    fun isBookmarked(url: String): Boolean = read(KEY_BOOKMARKS).any { it.url == url }

    /** Returns true when the page was added, false when it was removed. */
    fun toggleBookmark(title: String, url: String): Boolean {
        val current = read(KEY_BOOKMARKS)
        val existing = current.firstOrNull { it.url == url }
        return if (existing != null) {
            write(KEY_BOOKMARKS, current - existing)
            false
        } else {
            write(KEY_BOOKMARKS, current + PageEntry(title.ifBlank { url }, url, System.currentTimeMillis()))
            true
        }
    }

    fun removeBookmark(url: String) {
        write(KEY_BOOKMARKS, read(KEY_BOOKMARKS).filterNot { it.url == url })
    }

    fun addHistory(title: String, url: String) {
        if (!url.startsWith("http")) return
        val current = read(KEY_HISTORY).filterNot { it.url == url }
        val entry = PageEntry(title.ifBlank { url }, url, System.currentTimeMillis())
        write(KEY_HISTORY, (listOf(entry) + current).take(MAX_HISTORY))
    }

    fun removeHistory(url: String, time: Long) {
        write(KEY_HISTORY, read(KEY_HISTORY).filterNot { it.url == url && it.time == time })
    }

    fun clearHistory() = write(KEY_HISTORY, emptyList())

    fun clearAll() {
        sp.edit().remove(KEY_HISTORY).remove(KEY_BOOKMARKS).apply()
    }

    private fun read(key: String): List<PageEntry> {
        val raw = sp.getString(key, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val obj = array.optJSONObject(i) ?: return@mapNotNull null
                PageEntry(
                    title = obj.optString("title"),
                    url = obj.optString("url"),
                    time = obj.optLong("time"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun write(key: String, entries: List<PageEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("title", entry.title)
                    .put("url", entry.url)
                    .put("time", entry.time)
            )
        }
        sp.edit().putString(key, array.toString()).apply()
    }

    private companion object {
        const val NAME = "obscura_store"
        const val KEY_BOOKMARKS = "bookmarks"
        const val KEY_HISTORY = "history"
        const val MAX_HISTORY = 400
    }
}
