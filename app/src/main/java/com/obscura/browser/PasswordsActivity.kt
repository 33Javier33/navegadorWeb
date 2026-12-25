package com.obscura.browser

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** The saved passwords. Opens with the fingerprint or screen lock, and locks again when left. */
class PasswordsActivity : AppCompatActivity() {

    private lateinit var vault: Vault
    private lateinit var list: RecyclerView
    private lateinit var empty: TextView
    private var logins: List<Login> = emptyList()
    private val unlocker = Unlocker(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Out of screenshots, screen recordings and the recent apps preview
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        vault = Vault(this)
        setContentView(R.layout.activity_list)
        list = findViewById(R.id.list)
        empty = findViewById(R.id.empty)
        findViewById<TextView>(R.id.title).setText(R.string.passwords)
        findViewById<ImageButton>(R.id.backButton).setOnClickListener { finish() }
        val add = findViewById<TextView>(R.id.clearAll)
        add.setText(R.string.add)
        add.isVisible = false
        empty.setText(R.string.empty_passwords)
        empty.isVisible = false
        list.layoutManager = LinearLayoutManager(this)
        unlocker.ask(onCancel = ::finish) {
            refresh()
            add.isVisible = true
            add.setOnClickListener { edit(null) }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!unlocker.isAsking) finish()
    }

    private fun refresh() = show(vault.logins())

    private fun show(items: List<Login>) {
        logins = items
        empty.isVisible = logins.isEmpty()
        list.adapter = PageAdapter(
            logins.mapIndexed { index, login -> PageEntry(login.site, login.user, index.toLong()) },
            R.drawable.ic_delete,
            onOpen = { row -> edit(logins[row.time.toInt()]) },
            onAction = { row -> confirmDelete(logins[row.time.toInt()]) },
        )
    }

    private fun edit(login: Login?) {
        val view = layoutInflater.inflate(R.layout.dialog_password, null)
        val site = view.findViewById<EditText>(R.id.site)
        val user = view.findViewById<EditText>(R.id.user)
        val password = view.findViewById<EditText>(R.id.password)
        login?.let {
            site.setText(it.site)
            user.setText(it.user)
            password.setText(it.password)
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(if (login == null) R.string.add_password else R.string.password)
            .setView(view)
            .setPositiveButton(R.string.save, null)
            .setNegativeButton(R.string.cancel, null)
            .apply { if (login != null) setNeutralButton(R.string.copy_password, null) }
            .create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { copy(password.text.toString()) }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = siteFrom(site.text.toString())
            when {
                name == null -> toast(R.string.invalid_address)
                password.text.isEmpty() -> toast(R.string.password_missing)
                else -> unlocker.ask {
                    vault.save(name, user.text.toString().trim(), password.text.toString(), login?.id)
                    dialog.dismiss()
                    refresh()
                    toast(R.string.password_saved)
                }
            }
        }
    }

    /** Accepts "facebook.com" as well as a full address. */
    private fun siteFrom(input: String): String? {
        val text = input.trim().replace(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
        return QuickLinks.normalizeUrl(text)?.let { Vault.siteOf(it) }
    }

    private fun confirmDelete(login: Login) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_password)
            .setMessage("${login.site}\n${login.user}")
            .setPositiveButton(R.string.delete) { _, _ ->
                vault.delete(login.id)
                show(logins - login)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun copy(password: String) {
        val clip = ClipData.newPlainText("", password)
        // Android then hides it in the clipboard preview
        clip.description.extras = PersistableBundle().apply {
            putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
        }
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
        toast(R.string.password_copied)
    }

    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()
}
