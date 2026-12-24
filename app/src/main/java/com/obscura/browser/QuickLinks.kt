package com.obscura.browser

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

data class QuickLink(val label: String, val url: String)

/** Shortcuts shown on the home page. */
class QuickLinks(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun all(): List<QuickLink> {
        val raw = sp.getString(KEY_LINKS, null) ?: return HomePage.defaultLinks
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val obj = array.getJSONObject(i)
                QuickLink(obj.getString("label"), obj.getString("url"))
            }
        }.getOrDefault(HomePage.defaultLinks)
    }

    fun save(links: List<QuickLink>) {
        val array = JSONArray()
        links.forEach { array.put(JSONObject().put("label", it.label).put("url", it.url)) }
        sp.edit().putString(KEY_LINKS, array.toString()).apply()
    }

    companion object {
        const val MAX_LABEL = 16
        private const val NAME = "obscura_quick_links"
        private const val KEY_LINKS = "links"

        /** Returns a complete web address, or null when the text is not one. */
        fun normalizeUrl(input: String): String? {
            val text = input.trim()
            if (text.isEmpty() || text.any { it.isWhitespace() }) return null
            val url = if (text.contains("://")) text else "https://$text"
            val uri = Uri.parse(url)
            val host = uri.host.orEmpty()
            val valid = uri.scheme?.lowercase() in setOf("http", "https") &&
                (host.trim('.').contains('.') || host == "localhost")
            return if (valid) url else null
        }

        /** Short name for a page: "PulsoMedia — Música y radios" becomes "PulsoMedia". */
        fun shortLabel(title: String, url: String): String =
            title.split(" - ", " — ", " – ", " | ", " · ", ": ").first().trim()
                .ifBlank { Uri.parse(url).host.orEmpty().removePrefix("www.") }
                .take(MAX_LABEL).trim()
    }
}
