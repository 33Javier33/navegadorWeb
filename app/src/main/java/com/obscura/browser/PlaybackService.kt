package com.obscura.browser

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

data class PlaybackInfo(
    val title: String,
    val artist: String,
    val artwork: String,
    val playing: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long = SystemClock.elapsedRealtime(),
)

/**
 * Runs in the foreground while YouTube plays, so Android keeps the page alive with the phone
 * locked, and shows the controls in the notification and on the lock screen.
 */
class PlaybackService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var session: MediaSessionCompat
    private lateinit var wakeLock: PowerManager.WakeLock
    private lateinit var wifiLock: WifiManager.WifiLock
    private var artwork: Bitmap? = null
    private var artworkUrl = ""

    // Al desconectar los audífonos no debe seguir sonando por el altavoz.
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = send("pause")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(
                    CHANNEL, getString(R.string.playback), NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        session = MediaSessionCompat(this, "PulsoLink").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = send("play")
                override fun onPause() = send("pause")
                override fun onStop() = send("stop")
                override fun onSkipToNext() = send("next")
                override fun onSkipToPrevious() = send("previous")
                override fun onSeekTo(pos: Long) = send("seek", pos)
            })
            isActive = true
        }
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PulsoLink:playback")
            .apply { setReferenceCounted(false) }
        @Suppress("DEPRECATION")
        wifiLock = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "PulsoLink:playback")
            .apply { setReferenceCounted(false) }
        ContextCompat.registerReceiver(
            this, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.action?.let { send(it) }
        // Android exige mostrar la notificación aunque ya no haya nada que reproducir.
        update()
        if (info == null) finish()
        return START_NOT_STICKY
    }

    /** The app was swiped away from the recent apps list. */
    override fun onTaskRemoved(rootIntent: Intent?) = send("stop")

    override fun onDestroy() {
        instance = null
        handler.removeCallbacksAndMessages(null)
        unregisterReceiver(noisyReceiver)
        releaseLocks()
        session.release()
        super.onDestroy()
    }

    private fun send(action: String, value: Long = 0) {
        controller?.invoke(action, value) ?: finish()
    }

    private fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun update() {
        val state = info
        val playing = state?.playing == true
        val title = state?.title.orEmpty().ifBlank { getString(R.string.app_name) }
        loadArtwork(state?.artwork.orEmpty())

        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, state?.artist)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, state?.durationMs?.takeIf { it > 0 } ?: -1L)
                .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, artwork)
                .build()
        )
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_SEEK_TO
                )
                .setState(
                    if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    state?.positionMs ?: 0L,
                    if (playing) 1f else 0f,
                    state?.updatedAt ?: SystemClock.elapsedRealtime()
                )
                .build()
        )

        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PENDING_FLAGS
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_play)
            .setColor(ContextCompat.getColor(this, R.color.accent))
            .setContentTitle(title)
            .setContentText(state?.artist)
            .setLargeIcon(artwork)
            .setContentIntent(open)
            .setDeleteIntent(command("stop"))
            .setOngoing(playing)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(R.drawable.ic_previous, getString(R.string.previous), command("previous"))
            .addAction(
                if (playing) R.drawable.ic_pause else R.drawable.ic_play,
                getString(if (playing) R.string.pause else R.string.play),
                command(if (playing) "pause" else "play")
            )
            .addAction(R.drawable.ic_next, getString(R.string.next), command("next"))
            .setStyle(
                MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2)
            )
            .build()
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            }
        )

        handler.removeCallbacks(releaseLater)
        if (playing) {
            wakeLock.acquire(6 * 60 * 60 * 1000L)
            wifiLock.acquire()
        } else {
            // Margen para que cargue el vídeo siguiente antes de que el teléfono se duerma.
            handler.postDelayed(releaseLater, 30_000)
        }
    }

    private val releaseLater = Runnable { releaseLocks() }

    private fun releaseLocks() {
        if (wakeLock.isHeld) wakeLock.release()
        if (wifiLock.isHeld) wifiLock.release()
    }

    private fun command(action: String): PendingIntent = PendingIntent.getService(
        this, action.hashCode(), Intent(this, PlaybackService::class.java).setAction(action), PENDING_FLAGS
    )

    private fun loadArtwork(url: String) {
        if (url == artworkUrl) return
        artworkUrl = url
        artwork = null
        if (url.isEmpty()) return
        thread {
            val bitmap = runCatching {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                connection.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull() ?: return@thread
            handler.post {
                if (url == artworkUrl && instance === this) {
                    artwork = bitmap
                    update()
                }
            }
        }
    }

    companion object {
        private const val CHANNEL = "playback"
        private const val NOTIFICATION_ID = 7
        private const val PENDING_FLAGS =
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        private var instance: PlaybackService? = null
        private var info: PlaybackInfo? = null

        /** Receives the notification, lock screen and headset buttons. */
        var controller: ((action: String, value: Long) -> Unit)? = null

        fun show(context: Context, state: PlaybackInfo) {
            info = state
            val running = instance
            if (running != null) {
                running.update()
                return
            }
            // Android puede negarlo si la app ya no está a la vista.
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, PlaybackService::class.java))
            }
        }

        fun stop() {
            info = null
            instance?.finish()
        }
    }
}
