package com.obscura.browser

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Saves the files that a page makes by itself (blob: and data: addresses). They are not on the
 * internet, so Android's download manager cannot fetch them: the page hands them over in pieces.
 */
class PageFiles(context: Context) {

    private class Job(val mime: String, val onDone: (Long?) -> Unit) {
        var file: SavedFile? = null
        var source: JavaScriptReplyProxy? = null
        lateinit var giveUp: Runnable
    }

    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val writer = Executors.newSingleThreadExecutor()
    private val jobs = mutableMapOf<String, Job>()
    private val script by lazy { context.assets.open("downloads/files.js").bufferedReader().use { it.readText() } }

    fun connect(web: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        WebViewCompat.addWebMessageListener(web, CHANNEL, setOf("*")) { _, message, _, _, page ->
            message.data?.let { onMessage(it, page) }
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, script, setOf("*"))
        }
    }

    /** For old WebViews, which cannot run a script before the page's own. */
    fun onPageStarted(web: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) web.evaluateJavascript(script, null)
    }

    /** Calls back with the id in the download manager, or null when it could not be saved. */
    fun save(web: WebView, url: String, mime: String, onDone: (Long?) -> Unit) {
        val id = UUID.randomUUID().toString()
        val job = Job(mime, onDone)
        job.giveUp = Runnable { finish(id, null) }
        jobs[id] = job
        main.postDelayed(job.giveUp, TIMEOUT)
        web.evaluateJavascript(
            "$script\nwindow.__pulsoFiles && __pulsoFiles(${JSONObject.quote(id)}, ${JSONObject.quote(url)})", null
        )
    }

    // Una página solo puede escribir en una descarga que ya se pidió: sin ella el mensaje se ignora
    private fun onMessage(json: String, page: JavaScriptReplyProxy) {
        val message = runCatching { JSONObject(json) }.getOrNull() ?: return
        val id = message.optString("id")
        val job = jobs[id] ?: return
        val type = message.optString("type")
        // La página y uno de sus marcos pueden tener el mismo archivo: vale el primero
        if (type == "start" && job.source != null) return
        main.removeCallbacks(job.giveUp)
        main.postDelayed(job.giveUp, TIMEOUT)
        when (type) {
            "start" -> {
                job.source = page
                write(id, page) {
                    job.file = SavedFile.create(context, name(message.optString("name"), message.optString("mime").ifBlank { job.mime }))
                }
            }
            "data" -> write(id, page) { job.file!!.out.write(Base64.decode(message.getString("data"), Base64.DEFAULT)) }
            "end" -> writer.execute {
                val saved = runCatching { job.file!!.finish() }.getOrNull()
                main.post { finish(id, saved) }
            }
            "error" -> finish(id, null)
        }
    }

    private fun write(id: String, page: JavaScriptReplyProxy, work: () -> Unit) = writer.execute {
        val done = runCatching(work).isSuccess
        main.post {
            if (id !in jobs) return@post
            if (done) page.postMessage(id) else finish(id, null)
        }
    }

    private fun finish(id: String, saved: Long?) {
        val job = jobs.remove(id) ?: return
        main.removeCallbacks(job.giveUp)
        if (saved == null) writer.execute { job.file?.discard() }
        job.onDone(saved)
    }

    private fun name(suggested: String, mime: String): String {
        val type = mime.substringBefore(';').trim().lowercase()
        val clean = suggested.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").trim().trimStart('.').takeLast(120)
        if (clean.isEmpty()) return URLUtil.guessFileName("https://localhost/archivo", null, type.ifEmpty { null })
        if (clean.substringAfterLast('.', "").isNotEmpty()) return clean
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: return clean
        return "$clean.$extension"
    }

    private companion object {
        const val CHANNEL = "PulsoArchivos"
        const val TIMEOUT = 20_000L
    }
}

/** A new file in the Downloads folder, listed in Android's downloads once it is finished. */
private class SavedFile(private val context: Context, private val uri: Uri?, private var file: File?, val out: OutputStream) {

    /** Returns the id in the download manager. */
    fun finish(): Long {
        out.close()
        if (uri != null) {
            val resolver = context.contentResolver
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            @Suppress("DEPRECATION")
            val path = resolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
            file = File(path ?: throw IOException("No path"))
        }
        val saved = file!!
        @Suppress("DEPRECATION")
        return (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).addCompletedDownload(
            saved.name, saved.name, true, mimeOf(saved.name), saved.path, saved.length().coerceAtLeast(1), true
        )
    }

    fun discard() {
        runCatching { out.close() }
        if (uri != null) context.contentResolver.delete(uri, null, null) else file?.delete()
    }

    companion object {
        fun create(context: Context, name: String): SavedFile {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(name))
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("No file")
                return SavedFile(context, uri, null, resolver.openOutputStream(uri) ?: throw IOException("No file"))
            }
            @Suppress("DEPRECATION")
            val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
            val file = generateSequence(0) { it + 1 }.map { n ->
                File(folder, if (n == 0) name else "${name.substringBeforeLast('.')} ($n)" + name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" })
            }.first { !it.exists() }
            return SavedFile(context, null, file, file.outputStream())
        }

        // Según la extensión: si no coinciden, Android le agrega otra al nombre
        private fun mimeOf(name: String): String =
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
                ?: "application/octet-stream"
    }
}
