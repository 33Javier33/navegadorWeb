package com.obscura.browser

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors

/** A song as PulsoMusic knows it: the YouTube video with that id. */
data class Song(val id: String, val title: String, val artist: String = "", val duration: String = "")

/** The session is no longer valid: the user has to sign in again. */
class SignedOutException : IOException()

/** An answer from the account service, written for the user. */
class PulsoMessage(message: String) : IOException(message)

/**
 * The library of the user's PulsoMusic account: the same one PulsoMusic and PulsoMedia keep, so what
 * is saved here shows up there. Every callback runs on the main thread.
 */
class PulsoLibrary(context: Context) {

    // Con el token se entra a la cuenta: fuera de las copias de seguridad de Android
    private val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, "pulsomusic.json"))

    val email: String? get() = session()?.optString("email")
    val isSignedIn: Boolean get() = session() != null

    /** Sends a 6 digit code to the email. */
    fun requestCode(email: String, onResult: (Result<Unit>) -> Unit) = run(onResult) {
        call(JSONObject().put("action", "requestCode").put("email", email))
        Unit
    }

    fun signIn(email: String, code: String, onResult: (Result<Unit>) -> Unit) = run(onResult) {
        val answer = call(
            JSONObject().put("action", "verifyCode").put("email", email).put("code", code).put("device", "PulsoLink")
        )
        write(JSONObject().put("email", answer.getString("email")).put("token", answer.getString("token")))
    }

    fun signOut() {
        val token = session()?.optString("token") ?: return
        file.delete()
        run<Unit>({}) { call(JSONObject().put("action", "logout").put("token", token)) }
    }

    fun load(onResult: (Result<PulsoData>) -> Unit) = run(onResult) { fetch().first }

    /** Applies [edit] on the latest version of the library and saves it. */
    fun <T> change(edit: (PulsoData) -> T, onResult: (Result<T>) -> Unit) = run(onResult) { store(edit) }

    /** Like [change], completing first the songs whose artist is unknown. */
    fun <T> add(songs: List<Song>, edit: (PulsoData, List<Song>) -> T, onResult: (Result<T>) -> Unit) = run(onResult) {
        val complete = if (songs.size == 1) songs.map(::complete) else songs
        store { edit(it, complete) }
    }

    private fun <T> store(edit: (PulsoData) -> T): T {
        var (data, version) = fetch()
        repeat(4) {
            val result = edit(data)
            val answer = send(
                JSONObject().put("action", "save").put("token", token())
                    .put("data", data.json.toString()).put("base", version)
            )
            when {
                answer.optBoolean("ok") -> return result
                // PulsoMusic guardó algo en este mismo momento: se repite sobre lo suyo
                answer.optString("error") == "conflict" -> {
                    data = PulsoData(JSONObject(answer.getString("data")))
                    version = answer.getLong("updatedAt")
                }
                else -> fail(answer)
            }
        }
        throw IOException("The library keeps changing")
    }

    private fun fetch(): Pair<PulsoData, Long> {
        val answer = call(JSONObject().put("action", "load").put("token", token()))
        val data = if (answer.isNull("data")) "" else answer.getString("data")
        // Si no se entiende lo guardado, falla aquí: nunca se guarda encima
        return PulsoData(if (data.isEmpty()) JSONObject().put("v", 1) else JSONObject(data)) to answer.optLong("updatedAt")
    }

    private fun complete(song: Song): Song {
        if (song.artist.isNotBlank() && song.title.isNotBlank()) return song
        val video = Uri.encode("https://www.youtube.com/watch?v=${song.id}")
        val info = runCatching { JSONObject(read(open("$videoInfo?format=json&url=$video", 6_000))) }.getOrNull()
        return song.copy(
            title = info?.optString("title")?.ifBlank { null } ?: song.title.ifBlank { "YouTube" },
            artist = info?.optString("author_name") ?: song.artist,
        )
    }

    private fun call(body: JSONObject): JSONObject = send(body).also { if (!it.optBoolean("ok")) fail(it) }

    private fun fail(answer: JSONObject): Nothing {
        val error = answer.optString("error")
        if (error == "session") {
            file.delete()
            throw SignedOutException()
        }
        throw if (error.isBlank()) IOException("No answer") else PulsoMessage(error)
    }

    private fun send(body: JSONObject): JSONObject {
        val connection = open("$site/api/cuenta", 30_000)
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write(body.toString().toByteArray()) }
        return JSONObject(read(connection))
    }

    private fun open(url: String, timeout: Int) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = timeout
        useCaches = false
    }

    private fun read(connection: HttpURLConnection): String = try {
        val stream = if (connection.responseCode < 400) connection.inputStream else connection.errorStream
        stream?.bufferedReader()?.use { it.readText() } ?: throw IOException("HTTP ${connection.responseCode}")
    } finally {
        connection.disconnect()
    }

    private fun token(): String = session()?.optString("token") ?: throw SignedOutException()

    private fun session(): JSONObject? =
        runCatching { JSONObject(String(file.readFully())) }.getOrNull()?.takeIf { it.optString("token").isNotEmpty() }

    private fun write(session: JSONObject) {
        val out = file.startWrite()
        out.write(session.toString().toByteArray())
        file.finishWrite(out)
    }

    private fun <T> run(onResult: (Result<T>) -> Unit, work: () -> T) {
        worker.execute {
            val result = runCatching(work)
            main.post { onResult(result) }
        }
    }

    companion object {
        /** Changeable for tests. */
        internal var site = "https://peliculas-neon.vercel.app"
        internal var videoInfo = "https://www.youtube.com/oembed"

        // De a uno: dos canciones agregadas seguidas no se pisan
        private val worker = Executors.newSingleThreadExecutor()
        private val main = Handler(Looper.getMainLooper())
    }
}

/** The library as PulsoMusic stores it. What this app does not know about is kept as it came. */
class PulsoData(val json: JSONObject) {

    class Playlist(val id: String, val name: String, val songs: List<Song>)

    val liked: List<Song> get() = songs(array(json, "saved"))

    val playlists: List<Playlist>
        get() = objects(array(json, "playlists")).map {
            Playlist(it.optString("id"), it.optString("name"), songs(array(it, "tracks")))
        }

    /** Returns how many of the songs were new. */
    fun like(songs: List<Song>, now: Long = System.currentTimeMillis()): Int {
        val saved = objects(array(json, "saved"))
        val fresh = missing(songs, saved).map { song ->
            track(song).put("savedAt", now).put("artist", artistOf(song))
        }
        json.put("saved", JSONArray(fresh + saved))
        return fresh.size
    }

    /** Returns how many of the songs were new, or null when the playlist no longer exists. */
    fun addTo(playlistId: String, songs: List<Song>, now: Long = System.currentTimeMillis()): Int? {
        val playlist = find(playlistId) ?: return null
        val tracks = objects(array(playlist, "tracks"))
        val fresh = missing(songs, tracks).map(::track)
        if (fresh.isNotEmpty()) {
            playlist.put("tracks", JSONArray((tracks + fresh).take(MAX_TRACKS))).put("updatedAt", now)
        }
        return fresh.size
    }

    fun create(name: String, songs: List<Song>, now: Long = System.currentTimeMillis()) {
        val playlist = JSONObject().put("id", "pl-" + UUID.randomUUID().toString().take(13)).put("name", name)
            .put("createdAt", now).put("updatedAt", now)
            .put("tracks", JSONArray(missing(songs, emptyList()).map(::track)))
        json.put("playlists", JSONArray(listOf(playlist) + objects(array(json, "playlists"))))
    }

    /** Takes a song out of a playlist, or out of the liked ones when [playlistId] is null. */
    fun remove(songId: String, playlistId: String?, now: Long = System.currentTimeMillis()) {
        val owner = if (playlistId == null) json else find(playlistId) ?: return
        val key = if (playlistId == null) "saved" else "tracks"
        owner.put(key, JSONArray(objects(array(owner, key)).filter { it.optString("id") != songId }))
        if (playlistId != null) owner.put("updatedAt", now)
    }

    private fun find(playlistId: String) =
        objects(array(json, "playlists")).firstOrNull { it.optString("id") == playlistId }

    private fun missing(songs: List<Song>, present: List<JSONObject>): List<Song> {
        val ids = present.map { it.optString("id") }.toMutableSet()
        return songs.filter { ids.add(it.id) }
    }

    private fun track(song: Song) = JSONObject()
        .put("id", song.id)
        .put("title", song.title)
        .put("channelTitle", song.artist)
        .put("thumbnail", "https://i.ytimg.com/vi/${song.id}/hqdefault.jpg")
        .put("publishedAt", "")
        .put("description", "")
        .apply { if (song.duration.isNotEmpty()) put("duration", song.duration) }

    private fun songs(tracks: JSONArray) = objects(tracks).map {
        Song(it.optString("id"), it.optString("title"), it.optString("channelTitle"), it.optString("duration"))
    }

    private fun array(owner: JSONObject, key: String) = owner.optJSONArray(key) ?: JSONArray()

    private fun objects(array: JSONArray) = (0 until array.length()).mapNotNull { array.optJSONObject(it) }

    companion object {
        private const val MAX_TRACKS = 2000
        private val CHANNEL_ENDING = Regex("""\s*-?\s*(Topic|VEVO|Official)\s*$""", RegexOption.IGNORE_CASE)

        /** The artist, like PulsoMusic works it out: "Artist - Song", or else the channel. */
        fun artistOf(song: Song): String {
            var depth = 0
            for (i in 1 until song.title.length - 1) {
                when (song.title[i]) {
                    '(', '[' -> depth++
                    ')', ']' -> depth = maxOf(0, depth - 1)
                    '-', '–', '—', '|' -> if (depth == 0 && song.title[i - 1] == ' ' && song.title[i + 1] == ' ') {
                        val artist = song.title.take(i).trim()
                        if (artist.isNotEmpty() && artist.length < 60) return artist
                        break
                    }
                }
            }
            return song.artist.replace(CHANNEL_ENDING, "").trim().ifEmpty { "Desconocido" }
        }
    }
}
