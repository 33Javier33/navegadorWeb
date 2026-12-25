package com.obscura.browser

import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** The windows to sign in to PulsoMusic and to save songs in its library. */
class PulsoDialogs(private val activity: AppCompatActivity, private val library: PulsoLibrary) {

    /** The email first, and then the code that arrives in it. */
    fun signIn(onCancel: () -> Unit = {}, onDone: () -> Unit) {
        val view = activity.layoutInflater.inflate(R.layout.dialog_pulso_sign_in, null)
        val message = view.findViewById<TextView>(R.id.message)
        val input = view.findViewById<EditText>(R.id.input)
        val error = view.findViewById<TextView>(R.id.error)
        val progress = view.findViewById<View>(R.id.progress)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.pulso_sign_in)
            .setView(view)
            .setPositiveButton(R.string.pulso_send_code, null)
            .setNegativeButton(R.string.cancel, null)
            .setNeutralButton(R.string.pulso_other_email, null)
            .create()
        // Hay que salir a mirar el correo: que un toque fuera no cierre la ventana
        dialog.setCanceledOnTouchOutside(false)
        var signedIn = false
        dialog.setOnDismissListener { if (!signedIn) onCancel() }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        val next = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        val other = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        var email = ""

        fun busy(on: Boolean) {
            progress.isVisible = on
            next.isEnabled = !on
            other.isEnabled = !on
            input.isEnabled = !on
            if (on) error.isVisible = false
        }

        fun step(code: Boolean) {
            message.text = if (code) activity.getString(R.string.pulso_code_sent, email)
            else activity.getString(R.string.pulso_sign_in_desc)
            input.setHint(if (code) R.string.pulso_code else R.string.pulso_email)
            input.inputType = if (code) InputType.TYPE_CLASS_NUMBER
            else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            input.filters = if (code) arrayOf(InputFilter.LengthFilter(6)) else emptyArray()
            input.setText(if (code) "" else email)
            input.setSelection(input.length())
            next.setText(if (code) R.string.pulso_enter else R.string.pulso_send_code)
            other.isVisible = code
            error.isVisible = false
        }

        fun fail(cause: Throwable) {
            error.text = text(cause)
            error.isVisible = true
        }

        step(code = false)
        other.setOnClickListener { step(code = false) }
        next.setOnClickListener {
            val value = input.text.toString().trim()
            if (!other.isVisible) {
                if (!value.contains('@')) return@setOnClickListener fail(PulsoMessage(activity.getString(R.string.pulso_bad_email)))
                email = value
                busy(true)
                library.requestCode(email) { result ->
                    if (!dialog.isShowing) return@requestCode
                    busy(false)
                    result.onSuccess { step(code = true) }.onFailure(::fail)
                }
            } else {
                if (value.length != 6) return@setOnClickListener fail(PulsoMessage(activity.getString(R.string.pulso_bad_code)))
                busy(true)
                library.signIn(email, value) { result ->
                    if (!dialog.isShowing) return@signIn
                    busy(false)
                    result.onSuccess {
                        signedIn = true
                        dialog.dismiss()
                        onDone()
                    }.onFailure(::fail)
                }
            }
        }
    }

    /** Asks where to save the songs: in the liked ones, in a playlist or in a new one. */
    fun add(songs: List<Song>, title: String) {
        if (!library.isSignedIn) return signIn { add(songs, title) }
        val single = songs.singleOrNull()
        val view = activity.layoutInflater.inflate(R.layout.dialog_link, null)
        view.findViewById<TextView>(R.id.linkTitle).text = title
        view.findViewById<TextView>(R.id.linkUrl).text =
            single?.artist?.ifBlank { null } ?: activity.resources.getQuantityString(R.plurals.song_count, songs.size, songs.size)
        val list = view.findViewById<RecyclerView>(R.id.linkList)
        list.layoutManager = LinearLayoutManager(activity)
        val dialog = MaterialAlertDialogBuilder(activity).setView(view).create()
        list.adapter = MenuAdapter(listOf(MenuItem(R.drawable.ic_music, activity.getString(R.string.pulso_loading)) {})) {}
        dialog.show()

        library.load { result ->
            if (!dialog.isShowing) return@load
            val data = result.getOrElse {
                dialog.dismiss()
                if (it is SignedOutException) add(songs, title) else toast(text(it))
                return@load
            }
            fun has(present: List<Song>) = songs.all { song -> present.any { it.id == song.id } }
            val items = mutableListOf<MenuItem>()
            if (single != null) {
                val liked = has(data.liked)
                items += MenuItem(
                    if (liked) R.drawable.ic_check else R.drawable.ic_heart, activity.getString(R.string.pulso_liked)
                ) {
                    save(songs, activity.getString(R.string.pulso_liked)) { library, list -> library.like(list) }
                }
            }
            items += MenuItem(R.drawable.ic_add, activity.getString(R.string.pulso_new_playlist)) {
                newPlaylist(songs, if (single == null) title else "")
            }
            data.playlists.forEach { playlist ->
                val label = playlist.name + " · " + activity.resources.getQuantityString(R.plurals.song_count, playlist.songs.size, playlist.songs.size)
                items += MenuItem(if (has(playlist.songs)) R.drawable.ic_check else R.drawable.ic_music, label) {
                    save(songs, playlist.name) { library, list -> library.addTo(playlist.id, list) }
                }
            }
            list.adapter = MenuAdapter(items) {
                dialog.dismiss()
                it.action()
            }
        }
    }

    private fun newPlaylist(songs: List<Song>, suggested: String) {
        val view = activity.layoutInflater.inflate(R.layout.dialog_pulso_sign_in, null)
        view.findViewById<View>(R.id.message).isVisible = false
        val input = view.findViewById<EditText>(R.id.input)
        input.setHint(R.string.pulso_playlist_name)
        input.filters = arrayOf(InputFilter.LengthFilter(60))
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        input.setText(suggested.take(60))
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.pulso_new_playlist)
            .setView(view)
            .setPositiveButton(R.string.save) { _, _ ->
                val name = input.text.toString().trim().ifEmpty { activity.getString(R.string.pulso_default_playlist) }
                save(songs, name) { library, list ->
                    library.create(name, list)
                    list.size
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun save(songs: List<Song>, place: String, edit: (PulsoData, List<Song>) -> Int?) {
        toast(activity.getString(R.string.pulso_saving))
        library.add(songs, edit) { result ->
            toast(
                result.fold(
                    onSuccess = { added ->
                        when (added) {
                            null -> activity.getString(R.string.pulso_playlist_gone)
                            0 -> activity.getString(R.string.pulso_already, place)
                            1 -> activity.getString(R.string.pulso_added, place)
                            else -> activity.getString(R.string.pulso_added_many, added, place)
                        }
                    },
                    onFailure = ::text,
                )
            )
        }
    }

    fun text(cause: Throwable): String = when (cause) {
        is PulsoMessage -> cause.message.orEmpty()
        is SignedOutException -> activity.getString(R.string.pulso_signed_out)
        else -> activity.getString(R.string.pulso_failed)
    }

    private fun toast(text: String) = Toast.makeText(activity.applicationContext, text, Toast.LENGTH_SHORT).show()
}
