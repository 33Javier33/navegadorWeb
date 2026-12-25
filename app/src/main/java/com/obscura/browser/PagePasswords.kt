package com.obscura.browser

import android.content.Context
import org.json.JSONObject

/** The scripts that connect the login forms of a page with the saved passwords. */
object PagePasswords {

    /** Name of the channel the page script talks through. */
    const val CHANNEL = "PulsoClaves"

    /** Runs in every page; it only reports what is typed in that same page. */
    fun watchScript(context: Context): String =
        context.assets.open("passwords/watch.js").bufferedReader().use { it.readText() }

    /** Evaluates to true when the page still shows a password field: the login did not go through. */
    const val STILL_ASKING =
        "[].some.call(document.querySelectorAll('input[type=password]'),function(e){return e.getClientRects().length>0})"

    /** Fills the form, only if the page is still on the site the password belongs to. */
    fun fillScript(context: Context, login: Login): String {
        val script = context.assets.open("passwords/fill.js").bufferedReader().use { it.readText() }
        val data = JSONObject().put("site", login.site).put("user", login.user).put("password", login.password)
        // JSON is valid JavaScript except for these two line separators
        return "($script)(${data.toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")})"
    }
}
