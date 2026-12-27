package com.obscura.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

data class Update(val code: Int, val name: String, val url: String, val notes: String)

/** Looks for new versions of the app in its GitHub repository. */
class Updates(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    /** Whether enough time has passed to check again without being asked. */
    fun isDue(now: Long = System.currentTimeMillis()): Boolean =
        now - sp.getLong(KEY_CHECKED, 0) !in 0 until CHECK_INTERVAL

    fun isPostponed(update: Update, now: Long = System.currentTimeMillis()): Boolean =
        sp.getInt(KEY_POSTPONED, 0) == update.code &&
            now - sp.getLong(KEY_POSTPONED_AT, 0) in 0 until POSTPONE_TIME

    fun postpone(update: Update) {
        sp.edit().putInt(KEY_POSTPONED, update.code)
            .putLong(KEY_POSTPONED_AT, System.currentTimeMillis()).apply()
    }

    /** Remembers the download of an update, so it is not lost if Android closes the app. */
    fun setDownload(update: Update, id: Long) =
        sp.edit().putInt(KEY_DOWNLOAD_CODE, update.code).putLong(KEY_DOWNLOAD, id).putBoolean(KEY_INSTALL, true).apply()

    /** The download of this update, when there is one. */
    fun download(update: Update): Long? =
        sp.getLong(KEY_DOWNLOAD, -1L).takeIf { it != -1L && sp.getInt(KEY_DOWNLOAD_CODE, 0) == update.code }

    /** The accepted update that has not reached the installer yet. */
    val toInstall: Long?
        get() = sp.getLong(KEY_DOWNLOAD, -1L).takeIf {
            it != -1L && sp.getBoolean(KEY_INSTALL, false) && sp.getInt(KEY_DOWNLOAD_CODE, 0) > BuildConfig.VERSION_CODE
        }

    fun installerOpened() = sp.edit().putBoolean(KEY_INSTALL, false).apply()

    /** Calls back on the main thread; the update is null when the app is up to date. */
    fun check(onResult: (Result<Update?>) -> Unit) {
        thread {
            val result = runCatching { parse(download(), BuildConfig.VERSION_CODE) }
            if (result.isSuccess) {
                sp.edit().putLong(KEY_CHECKED, System.currentTimeMillis()).apply()
            }
            main.post { onResult(result) }
        }
    }

    private fun download(): String {
        val connection = URL(VERSION_URL).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.useCaches = false
            check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val REPOSITORY = "33Javier33/navegadorWeb"
        const val VERSION_URL = "https://raw.githubusercontent.com/$REPOSITORY/main/dist/version.json"
        const val APK_PREFIX = "https://github.com/$REPOSITORY/"
        private const val CHECK_INTERVAL = 60 * 60 * 1000L
        private const val POSTPONE_TIME = 24 * 60 * 60 * 1000L
        private const val NAME = "obscura_updates"
        private const val KEY_CHECKED = "checked"
        private const val KEY_DOWNLOAD = "download"
        private const val KEY_DOWNLOAD_CODE = "download_code"
        private const val KEY_INSTALL = "install"
        private const val KEY_POSTPONED = "postponed"
        private const val KEY_POSTPONED_AT = "postponed_at"

        fun parse(json: String, installed: Int): Update? {
            val data = JSONObject(json)
            val update = Update(
                code = data.getInt("versionCode"),
                name = data.getString("versionName"),
                url = data.getString("url"),
                notes = data.optString("notes"),
            )
            require(update.url.startsWith(APK_PREFIX)) { "Dirección no permitida" }
            return update.takeIf { it.code > installed }
        }
    }
}
