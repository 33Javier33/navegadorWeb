package com.obscura.browser

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** The PulsoMusic library of the user: liked songs and playlists. Songs open on YouTube. */
class PulsoMusicActivity : AppCompatActivity() {

    private lateinit var library: PulsoLibrary
    private lateinit var dialogs: PulsoDialogs
    private lateinit var title: TextView
    private lateinit var account: TextView
    private lateinit var empty: TextView
    private lateinit var list: RecyclerView
    private var data: PulsoData? = null

    /** The open playlist: null for the first screen, [LIKED] for the liked songs. */
    private var open: String? = null

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = show(null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        library = PulsoLibrary(this)
        dialogs = PulsoDialogs(this, library)
        setContentView(R.layout.activity_list)
        title = findViewById(R.id.title)
        account = findViewById(R.id.clearAll)
        empty = findViewById(R.id.empty)
        list = findViewById(R.id.list)
        list.layoutManager = LinearLayoutManager(this)
        title.setText(R.string.pulso_library)
        findViewById<ImageButton>(R.id.backButton).setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        onBackPressedDispatcher.addCallback(this, back)
        open = savedInstanceState?.getString(KEY_OPEN)
        if (library.isSignedIn) load() else signIn()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_OPEN, open)
    }

    private fun signIn() {
        account.setText(R.string.pulso_enter)
        account.setOnClickListener { signIn() }
        message(R.string.pulso_signed_out)
        dialogs.signIn { load() }
    }

    private fun load() {
        account.setText(R.string.pulso_account)
        account.setOnClickListener { showAccount() }
        message(R.string.pulso_loading)
        library.load { result ->
            if (isDestroyed) return@load
            result.onSuccess {
                data = it
                show(open)
            }.onFailure {
                if (it is SignedOutException) {
                    signIn()
                } else {
                    message(R.string.pulso_failed)
                    toast(dialogs.text(it))
                }
            }
        }
    }

    private fun message(text: Int) {
        list.adapter = null
        empty.setText(text)
        empty.isVisible = true
    }

    private fun show(playlistId: String?) {
        val data = data ?: return
        val playlist = data.playlists.firstOrNull { it.id == playlistId }
        open = playlistId.takeIf { it == LIKED || playlist != null }
        back.isEnabled = open != null
        empty.isVisible = false
        if (open == null) {
            title.setText(R.string.pulso_library)
            val rows = listOf(LIKED to PageEntry(getString(R.string.pulso_liked), count(data.liked), 0)) +
                data.playlists.mapIndexed { index, item -> item.id to PageEntry(item.name, count(item.songs), index + 1L) }
            val enter = { row: PageEntry -> show(rows[row.time.toInt()].first) }
            list.adapter = PageAdapter(
                rows.map { it.second }, R.drawable.ic_chevron, enter, enter, R.string.open, R.drawable.ic_music
            )
            return
        }
        val songs = playlist?.songs ?: data.liked
        title.text = playlist?.name ?: getString(R.string.pulso_liked)
        if (songs.isEmpty()) return message(R.string.pulso_no_songs)
        list.adapter = PageAdapter(
            songs.mapIndexed { index, song -> PageEntry(song.title, song.artist.ifBlank { "YouTube" }, index.toLong()) },
            R.drawable.ic_delete,
            onOpen = { play(songs[it.time.toInt()]) },
            onAction = { confirmRemove(songs[it.time.toInt()], playlist?.id) },
            icon = R.drawable.ic_play,
        )
    }

    private fun count(songs: List<Song>) = resources.getQuantityString(R.plurals.song_count, songs.size, songs.size)

    private fun play(song: Song) {
        // Las canciones de discos o enlaces no son un video: se buscan
        val url = if (PulsoApp.isVideoId(song.id)) "https://m.youtube.com/watch?v=${song.id}"
        else "https://m.youtube.com/results?search_query=" + Uri.encode("${song.artist} ${song.title}".trim())
        setResult(RESULT_OK, Intent().putExtra(PagesActivity.EXTRA_RESULT_URL, url))
        finish()
    }

    private fun confirmRemove(song: Song, playlistId: String?) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pulso_remove)
            .setMessage(song.title)
            .setPositiveButton(R.string.delete) { _, _ ->
                library.change({ it.remove(song.id, playlistId); it }) { result ->
                    if (isDestroyed) return@change
                    result.onSuccess {
                        data = it
                        show(open)
                    }.onFailure { toast(dialogs.text(it)) }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showAccount() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pulso_account)
            .setMessage(getString(R.string.pulso_account_desc, library.email))
            .setPositiveButton(R.string.pulso_sign_out) { _, _ ->
                library.signOut()
                finish()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private companion object {
        const val LIKED = "liked"
        const val KEY_OPEN = "open"
    }
}
