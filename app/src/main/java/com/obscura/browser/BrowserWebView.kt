package com.obscura.browser

import android.content.Context
import android.view.View
import android.webkit.WebView

/** A WebView that can go on playing while the app is hidden or the phone is locked. */
class BrowserWebView(context: Context) : WebView(context) {

    /** While true, the page is not told that it stopped being visible. */
    var keepPlaying: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            super.onWindowVisibilityChanged(if (value) View.VISIBLE else windowVisibility)
            if (!value) super.onVisibilityChanged(this, visibility)
        }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(if (keepPlaying) View.VISIBLE else visibility)
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        if (!keepPlaying) super.onVisibilityChanged(changedView, visibility)
    }
}
