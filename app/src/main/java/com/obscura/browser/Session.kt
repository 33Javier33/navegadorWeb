package com.obscura.browser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SavedTab(val title: String, val url: String, val isHome: Boolean, val desktop: Boolean, val selected: Boolean)

/** Open tabs, kept so they can be restored the next time the app starts. */
class Session(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun load(): List<SavedTab> {
        val raw = sp.getString(KEY_TABS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val obj = array.getJSONObject(i)
                SavedTab(
                    title = obj.optString("title"),
                    url = obj.optString("url"),
                    isHome = obj.optBoolean("home"),
                    desktop = obj.optBoolean("desktop"),
                    selected = obj.optBoolean("selected"),
                )
            }
        }.getOrDefault(emptyList())
    }

    /** Incognito tabs are never written to disk. */
    fun save(tabs: List<BrowserTab>, current: BrowserTab?) {
        val array = JSONArray()
        tabs.filter { !it.incognito && (it.isHome || it.url.startsWith("http")) }.forEach { tab ->
            array.put(
                JSONObject()
                    .put("title", tab.title)
                    .put("url", tab.url)
                    .put("home", tab.isHome)
                    .put("desktop", tab.desktop)
                    .put("selected", tab === current)
            )
        }
        sp.edit().putString(KEY_TABS, array.toString()).apply()
    }

    fun clear() = sp.edit().clear().apply()

    private companion object {
        const val NAME = "obscura_session"
        const val KEY_TABS = "tabs"
    }
}
