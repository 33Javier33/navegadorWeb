package com.obscura.browser

import android.content.Context
import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.UnrecoverableKeyException
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Login(val id: String, val site: String, val user: String, val password: String)

/** Android destroyed the key (the screen lock was removed): the saved passwords cannot be read. */
class VaultLostException : Exception()

/**
 * Saved passwords. User and password are encrypted with a key that never leaves the phone's secure
 * hardware and that Android only lets the app use right after the owner unlocks it with their
 * fingerprint or screen lock ([Unlocker]). Only the site name is readable without that.
 *
 * The file is left out of Android backups: without this phone's key it would be useless.
 */
class Vault(context: Context, private val keys: Keys = PhoneKeys) {

    interface Keys {
        /** The existing key, or null when there is none. */
        fun find(): SecretKey?
        fun create(): SecretKey
        fun delete()
    }

    private val file = AtomicFile(File(context.noBackupFilesDir, "passwords.json"))

    val isEmpty: Boolean get() = read().logins.isEmpty()

    fun has(site: String): Boolean = read().logins.any { it.getString("site") == site }

    /** The saved logins of a site, or all of them. Needs the vault unlocked. */
    fun logins(site: String? = null): List<Login> {
        val rows = read().logins.filter { site == null || it.getString("site") == site }
        if (rows.isEmpty()) return emptyList()
        val key = keys.find() ?: throw VaultLostException()
        return rows.map { row ->
            val cipher = Cipher.getInstance(CIPHER)
            try {
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes(row.getString("iv"))))
            } catch (e: KeyPermanentlyInvalidatedException) {
                throw VaultLostException()
            }
            cipher.updateAAD(label(row.getString("id"), row.getString("site")))
            val data = JSONObject(String(cipher.doFinal(bytes(row.getString("data")))))
            Login(row.getString("id"), row.getString("site"), data.getString("user"), data.getString("password"))
        }.sortedWith(compareBy({ it.site }, { it.user.lowercase() }))
    }

    /**
     * Adds a login, or replaces the one with the same [id] or the same site and user.
     * Needs the vault unlocked.
     */
    fun save(site: String, user: String, password: String, id: String? = null) {
        val replaced = logins(site).filter { it.user == user }.map { it.id } + listOfNotNull(id)
        val content = read()
        val newId = id ?: UUID.randomUUID().toString()
        val cipher = Cipher.getInstance(CIPHER)
        try {
            cipher.init(Cipher.ENCRYPT_MODE, keys.find() ?: newKey(content))
        } catch (e: KeyPermanentlyInvalidatedException) {
            cipher.init(Cipher.ENCRYPT_MODE, newKey(content))
        }
        cipher.updateAAD(label(newId, site))
        val data = cipher.doFinal(JSONObject().put("user", user).put("password", password).toString().toByteArray())
        val row = JSONObject().put("id", newId).put("site", site).put("iv", text(cipher.iv)).put("data", text(data))
        write(content.copy(logins = content.logins.filterNot { it.getString("id") in replaced } + row, never = content.never - site))
    }

    /** Never replaces a key that saved passwords still depend on. */
    private fun newKey(content: Content): SecretKey {
        if (content.logins.isNotEmpty()) throw VaultLostException()
        keys.delete()
        return keys.create()
    }

    fun delete(id: String) {
        val content = read()
        write(content.copy(logins = content.logins.filterNot { it.getString("id") == id }))
    }

    /** Sites where the user asked not to be offered to save. */
    fun isNever(site: String): Boolean = site in read().never

    fun never(site: String) {
        val content = read()
        write(content.copy(never = content.never + site))
    }

    /** Starts over: the only way out when Android destroyed the key. */
    fun reset() {
        write(read().copy(logins = emptyList()))
        keys.delete()
    }

    private data class Content(val logins: List<JSONObject>, val never: Set<String>)

    private fun read(): Content {
        if (!file.baseFile.exists()) return Content(emptyList(), emptySet())
        val json = JSONObject(String(file.readFully()))
        val logins = json.getJSONArray("logins")
        val never = json.getJSONArray("never")
        return Content(
            (0 until logins.length()).map { logins.getJSONObject(it) },
            (0 until never.length()).map { never.getString(it) }.toSet(),
        )
    }

    private fun write(content: Content) {
        val json = JSONObject().put("logins", JSONArray(content.logins)).put("never", JSONArray(content.never))
        val out = file.startWrite()
        try {
            out.write(json.toString().toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    /** Ties the encrypted text to its site: moved to another one, it no longer opens. */
    private fun label(id: String, site: String) = "$id $site".toByteArray()
    private fun text(data: ByteArray) = Base64.encodeToString(data, Base64.NO_WRAP)
    private fun bytes(data: String) = Base64.decode(data, Base64.NO_WRAP)

    /** The key in Android's keystore. */
    private object PhoneKeys : Keys {
        private const val ALIAS = "pulsolink_passwords"
        private const val STORE = "AndroidKeyStore"
        private const val UNLOCKED_SECONDS = 30

        private fun store() = KeyStore.getInstance(STORE).apply { load(null) }

        override fun find(): SecretKey? = try {
            store().getKey(ALIAS, null) as SecretKey?
        } catch (e: UnrecoverableKeyException) {
            null
        }

        override fun delete() {
            try {
                store().deleteEntry(ALIAS)
            } catch (e: KeyStoreException) {
                // Android already destroyed it with the screen lock; a new key takes its place
            }
        }

        override fun create(): SecretKey {
            val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                spec.setUserAuthenticationParameters(
                    UNLOCKED_SECONDS,
                    KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
                )
            } else {
                @Suppress("DEPRECATION")
                spec.setUserAuthenticationValidityDurationSeconds(UNLOCKED_SECONDS)
            }
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply { init(spec.build()) }.generateKey()
        }
    }

    companion object {
        private const val CIPHER = "AES/GCM/NoPadding"

        /** The site a password belongs to, or null when the page is not secure (https). */
        fun siteOf(url: String): String? {
            val uri = Uri.parse(url)
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            val host = uri.host?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotEmpty() } ?: return null
            return if (uri.port == -1 || uri.port == 443) host else "$host:${uri.port}"
        }
    }
}
