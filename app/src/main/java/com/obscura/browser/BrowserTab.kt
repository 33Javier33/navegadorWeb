package com.obscura.browser

import android.graphics.Bitmap
import androidx.webkit.ScriptHandler

/** What was typed in a login form. Only kept in memory, and for a short time. */
class LoginAttempt(val site: String, val user: String, val password: String, val page: Int, val time: Long)

class BrowserTab(val id: Int, val incognito: Boolean) {
    lateinit var webView: BrowserWebView
    var title: String = ""
    var url: String = ""
    var desktop: Boolean = false
    var isHome: Boolean = false
    var loading: Boolean = false
    var favicon: Bitmap? = null

    /** Picture of the page for the tabs screen. Only kept in memory. */
    var shot: Bitmap? = null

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

    /** A login typed in this tab, until it is known whether it worked. */
    var attempt: LoginAttempt? = null

    val console = ConsoleLog()
}
