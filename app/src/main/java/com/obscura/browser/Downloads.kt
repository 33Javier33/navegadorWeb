package com.obscura.browser

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.webkit.MimeTypeMap
import android.widget.Toast
import java.io.InputStream

data class DownloadEntry(val id: Long, val name: String, val status: Int, val done: Long, val total: Long, val time: Long)

/** Files downloaded by the app, as tracked by the system DownloadManager. */
class Downloads(private val context: Context) {

    private val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    fun all(): List<DownloadEntry> = read(DownloadManager.Query()).sortedByDescending { it.time }

    fun find(id: Long): DownloadEntry? = read(DownloadManager.Query().setFilterById(id)).firstOrNull()

    fun read(id: Long): InputStream = ParcelFileDescriptor.AutoCloseInputStream(manager.openDownloadedFile(id))

    /** Removes the entry and deletes its file. */
    fun delete(id: Long) {
        manager.remove(id)
    }

    fun open(entry: DownloadEntry) {
        launch(entry) { uri ->
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mimeType(entry))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun share(entry: DownloadEntry) {
        launch(entry) { uri ->
            val send = Intent(Intent.ACTION_SEND)
                .setType(mimeType(entry))
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            Intent.createChooser(send, context.getString(R.string.share))
        }
    }

    private fun launch(entry: DownloadEntry, intent: (Uri) -> Intent) {
        try {
            context.startActivity(intent(manager.getUriForDownloadedFile(entry.id)!!))
        } catch (e: Exception) {
            Toast.makeText(context, R.string.cannot_open_file, Toast.LENGTH_SHORT).show()
        }
    }

    // Muchos servidores envían un tipo genérico; la extensión identifica mejor el archivo.
    private fun mimeType(entry: DownloadEntry): String =
        MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(entry.name.substringAfterLast('.', "").lowercase())
            ?: manager.getMimeTypeForDownloadedFile(entry.id)
            ?: "*/*"

    private fun read(query: DownloadManager.Query): List<DownloadEntry> =
        manager.query(query)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    // El traductor descarga sus idiomas por la misma vía; no son archivos del usuario.
                    val source = cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_URI))
                    if (source?.startsWith("https://dl.google.com/translate/") != true) add(entry(cursor))
                }
            }
        }.orEmpty()

    private fun entry(cursor: Cursor): DownloadEntry {
        fun column(name: String) = cursor.getColumnIndexOrThrow(name)
        val local = cursor.getString(column(DownloadManager.COLUMN_LOCAL_URI))
        val name = local?.takeIf { it.startsWith("file:") }?.let { Uri.parse(it).lastPathSegment }
            ?: cursor.getString(column(DownloadManager.COLUMN_TITLE))
        return DownloadEntry(
            id = cursor.getLong(column(DownloadManager.COLUMN_ID)),
            name = name.orEmpty(),
            status = cursor.getInt(column(DownloadManager.COLUMN_STATUS)),
            done = cursor.getLong(column(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
            total = cursor.getLong(column(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)),
            time = cursor.getLong(column(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)),
        )
    }
}
