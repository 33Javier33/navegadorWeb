package com.obscura.browser

import android.app.role.RoleManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

class SettingsActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var store: Store
    private lateinit var engineValue: TextView
    private lateinit var homeValue: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        store = Store(this)
        setContentView(R.layout.activity_settings)

        findViewById<ImageButton>(R.id.backButton).setOnClickListener { finish() }
        engineValue = findViewById(R.id.searchEngineValue)
        homeValue = findViewById(R.id.homePageValue)

        findViewById<TextView>(R.id.versionText).text =
            getString(R.string.version, BuildConfig.VERSION_NAME)
        findViewById<TextView>(R.id.brandText).text = getString(R.string.brand)

        bindSwitch(R.id.switchJavascript, { prefs.javascript }, { prefs.javascript = it })
        bindSwitch(R.id.switchForceDark, { prefs.forceDark }, { prefs.forceDark = it })
        bindSwitch(R.id.switchTranslate, { prefs.autoTranslate }, { prefs.autoTranslate = it })
        bindSwitch(
            R.id.switchThirdParty,
            { prefs.blockThirdPartyCookies },
            { prefs.blockThirdPartyCookies = it }
        )
        bindSwitch(R.id.switchDoNotTrack, { prefs.doNotTrack }, { prefs.doNotTrack = it })

        bindSwitch(R.id.switchHttpsOnly, { prefs.httpsOnly }, { prefs.httpsOnly = it })
        bindSwitch(R.id.switchBlockTrackers, { prefs.blockTrackers }, { prefs.blockTrackers = it })
        bindSwitch(R.id.switchBlockAds, { prefs.blockAds }, { prefs.blockAds = it })
        bindSwitch(R.id.switchBlockPopups, { prefs.blockPopups }, { prefs.blockPopups = it })
        bindSwitch(R.id.switchClearOnExit, { prefs.clearOnExit }, { prefs.clearOnExit = it })

        findViewById<View>(R.id.rowSearchEngine).setOnClickListener { pickSearchEngine() }
        findViewById<View>(R.id.rowHomePage).setOnClickListener { editHomePage() }
        findViewById<View>(R.id.rowUpdates).setOnClickListener { checkUpdates() }
        findViewById<View>(R.id.rowClearData).setOnClickListener { confirmClearData() }
        findViewById<View>(R.id.rowDefaultBrowser).setOnClickListener { requestDefaultBrowser() }
    }

    override fun onResume() {
        super.onResume()
        engineValue.text = prefs.searchEngine.label
        homeValue.text = prefs.homepage.ifBlank { getString(R.string.app_name) }
    }

    private fun bindSwitch(id: Int, get: () -> Boolean, set: (Boolean) -> Unit) {
        val switch = findViewById<MaterialSwitch>(id)
        switch.isChecked = get()
        switch.setOnCheckedChangeListener { _, checked -> set(checked) }
    }

    private fun pickSearchEngine() {
        val engines = SearchEngine.values()
        val labels = engines.map { it.label }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.search_engine)
            .setSingleChoiceItems(labels, engines.indexOf(prefs.searchEngine)) { dialog, which ->
                prefs.searchEngine = engines[which]
                engineValue.text = engines[which].label
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun editHomePage() {
        val input = EditText(this).apply {
            setText(prefs.homepage)
            hint = prefs.searchEngine.homeUrl
            setSingleLine()
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.home_page)
            .setView(box)
            .setPositiveButton(R.string.save) { _, _ -> prefs.homepage = input.text.toString() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun checkUpdates() {
        toast(R.string.checking_updates)
        Updates(this).check { result ->
            if (isDestroyed) return@check
            val update = result.getOrNull()
            when {
                result.isFailure -> toast(R.string.update_check_failed)
                update == null -> toast(R.string.up_to_date)
                else -> {
                    // La pantalla principal descarga e instala.
                    startActivity(
                        Intent(this, MainActivity::class.java)
                            .setAction(MainActivity.ACTION_UPDATE)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    )
                }
            }
        }
    }

    private fun confirmClearData() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.clear_data)
            .setMessage(R.string.clear_data_confirm)
            .setPositiveButton(R.string.clear) { _, _ ->
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
                store.clearAll()
                toast(R.string.data_cleared)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun requestDefaultBrowser() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
                if (roleManager.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                    toast(R.string.default_browser_already)
                } else {
                    startActivity(roleManager.createRequestRoleIntent(RoleManager.ROLE_BROWSER))
                }
                return
            }
        }
        runCatching {
            startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        }.onFailure { toast(R.string.default_browser_unavailable) }
    }

    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
