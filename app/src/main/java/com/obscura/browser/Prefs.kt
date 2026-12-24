package com.obscura.browser

import android.content.Context
import android.net.Uri

enum class SearchEngine(
    val key: String,
    val label: String,
    val actionUrl: String,
    val queryParam: String,
) {
    DUCKDUCKGO("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/", "q"),
    GOOGLE("google", "Google", "https://www.google.com/search", "q"),
    BRAVE("brave", "Brave", "https://search.brave.com/search", "q"),
    STARTPAGE("startpage", "Startpage", "https://www.startpage.com/sp/search", "query"),
    BING("bing", "Bing", "https://www.bing.com/search", "q");

    fun search(query: String): String =
        actionUrl + (if (actionUrl.contains('?')) "&" else "?") + queryParam + "=" + Uri.encode(query)

    val homeUrl: String get() = actionUrl

    companion object {
        fun from(key: String?): SearchEngine = values().firstOrNull { it.key == key } ?: DUCKDUCKGO
    }
}

class Prefs(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    var searchEngine: SearchEngine
        get() = SearchEngine.from(sp.getString(KEY_ENGINE, null))
        set(value) = sp.edit().putString(KEY_ENGINE, value.key).apply()

    var homepage: String
        get() = sp.getString(KEY_HOME, "").orEmpty()
        set(value) = sp.edit().putString(KEY_HOME, value.trim()).apply()

    var javascript: Boolean
        get() = sp.getBoolean(KEY_JS, true)
        set(value) = sp.edit().putBoolean(KEY_JS, value).apply()

    var forceDark: Boolean
        get() = sp.getBoolean(KEY_FORCE_DARK, true)
        set(value) = sp.edit().putBoolean(KEY_FORCE_DARK, value).apply()

    var autoTranslate: Boolean
        get() = sp.getBoolean(KEY_AUTO_TRANSLATE, false)
        set(value) = sp.edit().putBoolean(KEY_AUTO_TRANSLATE, value).apply()

    var blockThirdPartyCookies: Boolean
        get() = sp.getBoolean(KEY_THIRD_PARTY, true)
        set(value) = sp.edit().putBoolean(KEY_THIRD_PARTY, value).apply()

    var doNotTrack: Boolean
        get() = sp.getBoolean(KEY_DNT, true)
        set(value) = sp.edit().putBoolean(KEY_DNT, value).apply()

    var httpsOnly: Boolean
        get() = sp.getBoolean(KEY_HTTPS_ONLY, true)
        set(value) = sp.edit().putBoolean(KEY_HTTPS_ONLY, value).apply()

    var blockTrackers: Boolean
        get() = sp.getBoolean(KEY_BLOCK_TRACKERS, true)
        set(value) = sp.edit().putBoolean(KEY_BLOCK_TRACKERS, value).apply()

    var blockAds: Boolean
        get() = sp.getBoolean(KEY_BLOCK_ADS, true)
        set(value) = sp.edit().putBoolean(KEY_BLOCK_ADS, value).apply()

    var blockPopups: Boolean
        get() = sp.getBoolean(KEY_BLOCK_POPUPS, true)
        set(value) = sp.edit().putBoolean(KEY_BLOCK_POPUPS, value).apply()

    var clearOnExit: Boolean
        get() = sp.getBoolean(KEY_CLEAR_ON_EXIT, false)
        set(value) = sp.edit().putBoolean(KEY_CLEAR_ON_EXIT, value).apply()

    val startUrl: String get() = homepage.ifBlank { searchEngine.homeUrl }

    private companion object {
        const val NAME = "obscura_prefs"
        const val KEY_ENGINE = "search_engine"
        const val KEY_HOME = "homepage"
        const val KEY_JS = "javascript"
        const val KEY_FORCE_DARK = "force_dark"
        const val KEY_AUTO_TRANSLATE = "auto_translate"
        const val KEY_THIRD_PARTY = "third_party_cookies"
        const val KEY_DNT = "do_not_track"
        const val KEY_HTTPS_ONLY = "https_only"
        const val KEY_BLOCK_TRACKERS = "block_trackers"
        const val KEY_BLOCK_ADS = "block_ads"
        const val KEY_BLOCK_POPUPS = "block_popups"
        const val KEY_CLEAR_ON_EXIT = "clear_on_exit"
    }
}
