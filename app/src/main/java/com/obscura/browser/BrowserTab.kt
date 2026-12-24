package com.obscura.browser

import android.graphics.Bitmap
import android.webkit.WebView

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

    val console = ConsoleLog()
}
