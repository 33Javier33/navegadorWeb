package com.obscura.browser

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** The other Pulso apps, which can play YouTube videos. */
enum class PulsoApp(private val packageName: String, val label: Int) {
    MUSIC("cl.carlospnauto.music", R.string.open_in_pulsomusic),
    MEDIA("cl.carlospnauto.app", R.string.open_in_pulsomedia);

    fun isInstalled(context: Context): Boolean =
        context.packageManager.getLaunchIntentForPackage(packageName) != null

    fun intent(videoId: String): Intent {
        val intent = Intent(Intent.ACTION_VIEW).setPackage(packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return when (this) {
            MUSIC -> intent.setData(Uri.parse("$SITE/play/$videoId?app=music"))
            // PulsoTube solo lee el vídeo al abrirse: si ya estaba abierta, hay que empezar de nuevo.
            MEDIA -> intent.setData(Uri.parse("$SITE/tube?play=$videoId"))
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
    }

    /** Opens a whole playlist, ready to listen, save and share in the community. */
    fun intent(playlist: PulsoPlaylist): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("$SITE/music/playlist/compartida?app=music#" + playlist.encode()))
            .setPackage(packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    companion object {
        private const val SITE = "https://peliculas-neon.vercel.app"
        private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
        private val VIDEO_PATHS = setOf("shorts", "live", "embed")

        fun playlistId(url: String): String? {
            val uri = Uri.parse(url)
            val host = uri.host?.lowercase() ?: return null
            if (host != "youtube.com" && !host.endsWith(".youtube.com")) return null
            return uri.getQueryParameter("list")?.takeIf { it.isNotBlank() }
        }

        fun isVideoId(id: String): Boolean = VIDEO_ID.matches(id)

        /** The video of a YouTube link, or null for any other address. */
        fun videoId(url: String): String? {
            val uri = Uri.parse(url)
            val host = uri.host?.lowercase() ?: return null
            val path = uri.pathSegments
            val id = when {
                host == "youtu.be" -> path.firstOrNull()
                host != "youtube.com" && !host.endsWith(".youtube.com") -> null
                path.firstOrNull() == "watch" -> uri.getQueryParameter("v")
                path.firstOrNull() in VIDEO_PATHS -> path.getOrNull(1)
                else -> null
            }
            return id?.takeIf { VIDEO_ID.matches(it) }
        }
    }
}

class PulsoPlaylist(val name: String, private val tracks: List<JSONObject>) {

    val size: Int get() = tracks.size

    val songs: List<Song>
        get() = tracks.map { Song(it.getString("y"), it.getString("t"), it.optString("a")) }

    /** The format of the shared playlist links of PulsoMusic: "j" and the JSON in base64. */
    fun encode(): String {
        val json = JSONObject().put("n", name.take(60)).put("k", JSONArray(tracks)).toString()
        return "j" + Base64.encodeToString(
            json.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
    }

    companion object {
        /** Reads the [id, title, artist] list sent by the YouTube page; null when it is empty. */
        fun parse(name: String, tracks: JSONArray): PulsoPlaylist? {
            val songs = (0 until tracks.length()).mapNotNull { tracks.optJSONArray(it) }
                .filter { PulsoApp.isVideoId(it.optString(0)) && it.optString(1).isNotBlank() }
                .map {
                    JSONObject().put("y", it.getString(0)).put("t", it.getString(1).take(140))
                        .put("a", it.optString(2).take(80))
                }
            return if (songs.isEmpty()) null else PulsoPlaylist(name, songs)
        }
    }
}
