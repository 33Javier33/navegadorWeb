package com.obscura.browser

import android.content.Context

/** Page inspector (elements, console, network...) built on the bundled Eruda library. */
object Inspector {

    const val OPENED = "\"ok\""
    const val CLOSE_SCRIPT = "if (window.eruda && eruda._isInit) eruda.destroy();"

    private var source: String? = null

    /** Script that starts the inspector; [show] also opens its panel. */
    fun openScript(context: Context, show: Boolean): String {
        val script = source ?: build(context).also { source = it }
        return "$script($show)"
    }

    // La librería se ejecuta sin "define" ni "module" para que no choque con los de la página.
    private fun build(context: Context): String =
        "if (!window.eruda) (function (define, module, exports) {\n" +
            read(context, "eruda.js") + "\n}).call(window);\n" + read(context, "boot.js").trim()

    private fun read(context: Context, name: String): String =
        context.assets.open("inspector/$name").bufferedReader().use { it.readText() }
}
