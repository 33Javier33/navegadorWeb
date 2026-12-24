package com.obscura.browser

import android.graphics.Bitmap
import android.webkit.WebView
import androidx.webkit.ScriptHandler

class BrowserTab(val id: Int, val incognito: Boolean) {
    lateinit var webView: WebView
    var title: String = ""
    var url: String = ""
    var desktop: Boolean = false
    var isHome: Boolean = false
    var loading: Boolean = false
    var favicon: Bitmap? = null

    /** Restored from the previous session and not loaded yet. */
    var pending: Boolean = false

    /** The page inspector stays on while browsing in this tab. */
    var inspecting: Boolean = false

    /** Changes with every page load, so late results for a previous page are ignored. */
    var pageNumber: Int = 0
    var translating: Boolean = false
    var translationRun: Int = 0

    /** Ad blocking script that runs at the start of every page. */
    var adScript: ScriptHandler? = null

    val console = ConsoleLog()
}
