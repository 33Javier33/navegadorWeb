package com.obscura.browser

import android.content.Context
import android.content.Intent
import android.net.Uri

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

    companion object {
        private const val SITE = "https://peliculas-neon.vercel.app"
        private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
        private val VIDEO_PATHS = setOf("shorts", "live", "embed")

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
