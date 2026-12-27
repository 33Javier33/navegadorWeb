package com.obscura.browser

import android.app.DownloadManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import kotlin.concurrent.thread

/**
 * Opens Android's installer for a downloaded APK.
 *
 * Android first asks to allow this app as a source of apps, and it closes the app at the moment it
 * is allowed. That is why what was being installed is kept on disk: [resume] carries on with it.
 */
class Installer(private val activity: AppCompatActivity) {

    private val sp = activity.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)
    private val downloads = Downloads(activity)

    fun install(entry: DownloadEntry) {
        if (isAllowed()) return open(entry)
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.install_allow_title)
            .setMessage(R.string.install_allow_desc)
            .setPositiveButton(R.string.install_allow) { _, _ -> askPermission(entry) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Continues the installation that was waiting for the permission. */
    fun resume() {
        val id = sp.getLong(KEY_WAITING, -1L)
        if (id == -1L) return
        sp.edit().remove(KEY_WAITING).commit()
        if (isAllowed()) downloads.find(id)?.let { open(it) }
    }

    private fun isAllowed(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || activity.packageManager.canRequestPackageInstalls()

    private fun askPermission(entry: DownloadEntry) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        // commit: Android puede cerrar la app enseguida
        sp.edit().putLong(KEY_WAITING, entry.id).commit()
        try {
            activity.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
            )
        } catch (e: Exception) {
            // Sin esa pantalla, el propio instalador lleva a permitirlo
            sp.edit().remove(KEY_WAITING).commit()
            open(entry)
        }
    }

    /**
     * Hands the installer a copy that belongs to this app: recent versions of Android close the
     * installer without a word when they cannot check who owns the file.
     */
    private fun open(entry: DownloadEntry) {
        Toast.makeText(activity, R.string.install_preparing, Toast.LENGTH_SHORT).show()
        thread {
            val copy = File(activity.cacheDir, "apk/app.apk")
            val copied = runCatching {
                copy.parentFile!!.mkdirs()
                downloads.read(entry.id).use { input -> copy.outputStream().use { input.copyTo(it, 1 shl 16) } }
            }.isSuccess
            val valid = copied && activity.packageManager.getPackageArchiveInfo(copy.path, 0) != null
            activity.runOnUiThread {
                when {
                    activity.isDestroyed -> Unit
                    valid -> start(FileProvider.getUriForFile(activity, "${activity.packageName}.files", copy))
                    copied -> Toast.makeText(activity, R.string.install_damaged, Toast.LENGTH_LONG).show()
                    else -> downloads.open(entry)
                }
            }
        }
    }

    private fun start(uri: Uri) {
        try {
            activity.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, TYPE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    .apply { clipData = ClipData.newRawUri(null, uri) }
            )
        } catch (e: Exception) {
            Toast.makeText(activity, R.string.cannot_open_file, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        const val TYPE = "application/vnd.android.package-archive"
        private const val NAME = "pulsolink_installer"
        private const val KEY_WAITING = "waiting"

        fun isApk(entry: DownloadEntry): Boolean =
            entry.status == DownloadManager.STATUS_SUCCESSFUL && entry.name.endsWith(".apk", ignoreCase = true)
    }
}
