package com.obscura.browser

import android.Manifest
import android.annotation.SuppressLint
import android.app.Dialog
import android.app.DownloadManager
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.text.Editable
import android.text.TextWatcher
import android.util.Base64
import android.view.Gravity
import android.view.KeyEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebStorage
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.webkit.ProfileStore
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var store: Store
    private lateinit var session: Session
    private lateinit var quickLinks: QuickLinks
    private lateinit var downloads: Downloads
    private lateinit var updates: Updates
    private var checkingUpdate = false

    private val installer by lazy { Installer(this) }
    private val pageFiles by lazy { PageFiles(this) }
    private val pulsoDialogs by lazy { PulsoDialogs(this, PulsoLibrary(this)) }

    private lateinit var vault: Vault
    private val unlocker = Unlocker(this)
    private var passwordOffer: Snackbar? = null
    private var savingPassword = false

    /** Already saved or answered, so the same login is not offered again. */
    private val knownLogins = mutableSetOf<Triple<String, String, String>>()

    /** The tab whose YouTube video keeps playing in the background. */
    private var mediaTab: BrowserTab? = null
    private val pageTranslator by lazy { PageTranslator(this) }
    private val translationOffered = mutableSetOf<String>()

    private lateinit var webContainer: FrameLayout
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var urlBar: EditText
    private lateinit var progress: ProgressBar
    private lateinit var siteIcon: ImageView
    private lateinit var clearButton: ImageButton
    private lateinit var reloadButton: ImageButton
    private lateinit var backButton: ImageButton
    private lateinit var forwardButton: ImageButton
    private lateinit var bookmarkButton: ImageButton
    private lateinit var tabCount: TextView

    private val tabs = mutableListOf<BrowserTab>()
    private var currentTab: BrowserTab? = null
    private var nextTabId = 1

    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingPermissionRequest: PermissionRequest? = null
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private val activeDownloads = mutableSetOf<Long>()
    private var finishedDownload: Long? = null

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (activeDownloads.remove(id)) onDownloaded(id)
        }
    }

    private fun onDownloaded(id: Long) {
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            offerToOpen(id)
        } else {
            finishedDownload = id
        }
    }

    private var appliedJs: Boolean? = null
    private var appliedDark: Boolean? = null
    private var appliedThirdParty: Boolean? = null
    private var appliedAds: Boolean? = null

    private val homeLogo: String by lazy {
        val bytes = resources.openRawResource(R.raw.logo).use { it.readBytes() }
        Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    private val mobileUserAgent: String by lazy { WebSettings.getDefaultUserAgent(this) }

    /** Old WebView versions cannot keep separate cookies and storage for incognito tabs. */
    private val incognitoIsolated: Boolean by lazy {
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    }

    private val quickLinksLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            currentTab?.let { if (it.isHome) loadHome(it) }
        }

    private val pagesLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val url = result.data?.getStringExtra(PagesActivity.EXTRA_RESULT_URL)
            if (result.resultCode == RESULT_OK && !url.isNullOrBlank()) {
                openUrl(url)
            } else {
                // Some bookmarks may have been deleted in the list
                currentTab?.let { if (it.isHome) loadHome(it) }
            }
        }

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = pendingFileCallback
            pendingFileCallback = null
            if (callback == null) return@registerForActivityResult
            if (result.resultCode != RESULT_OK) {
                callback.onReceiveValue(null)
                return@registerForActivityResult
            }
            val data = result.data
            val clip = data?.clipData
            val uris = when {
                clip != null -> Array(clip.itemCount) { clip.getItemAt(it).uri }
                data?.data != null -> arrayOf(data.data!!)
                else -> emptyArray()
            }
            callback.onReceiveValue(uris)
        }

    private val mediaPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val request = pendingPermissionRequest
            pendingPermissionRequest = null
            if (request == null) return@registerForActivityResult
            if (grants.isNotEmpty() && grants.values.all { it }) {
                request.grant(request.resources)
            } else {
                toast(R.string.camera_mic_denied)
                request.deny()
            }
        }

    private var afterStoragePermission: (() -> Unit)? = null
    private val storagePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val action = afterStoragePermission
            afterStoragePermission = null
            if (granted) action?.invoke() else toast(R.string.download_failed)
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        vault = Vault(this)
        store = Store(this)
        session = Session(this)
        quickLinks = QuickLinks(this)
        downloads = Downloads(this)
        updates = Updates(this)
        AdBlocker.load(this)
        PlaybackService.controller = ::onMediaAction
        setContentView(R.layout.activity_main)
        bindViews()
        setupListeners()
        // El aviso lo envía el proveedor de descargas, que es otra app: debe ser EXPORTED.
        ContextCompat.registerReceiver(
            this,
            downloadReceiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_EXPORTED
        )
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleBack()
        })
        discardOldIncognitoData()
        openInitialTabs(savedInstanceState != null)
    }

    private fun openInitialTabs(recreated: Boolean) {
        // Al volver desde Recientes, Android repite el enlace original: no hay que abrirlo otra vez.
        val replayed = recreated ||
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        val external = !replayed && intent.action in setOf(
            Intent.ACTION_VIEW, Intent.ACTION_SEND, Intent.ACTION_WEB_SEARCH
        )
        val restored = restoreTabs(select = !external)
        if (external || !restored) openFromIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString?.let { newTab(normalize(it)) }
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
                ?.let { newTab(normalize(extractUrl(it))) }
            Intent.ACTION_WEB_SEARCH -> intent.getStringExtra(SearchManager.QUERY)
                ?.let { newTab(prefs.searchEngine.search(it)) }
            ACTION_UPDATE -> checkUpdates(asked = true)
            else -> Unit
        }
    }

    private fun bindViews() {
        webContainer = findViewById(R.id.webContainer)
        fullscreenContainer = findViewById(R.id.fullscreenContainer)
        urlBar = findViewById(R.id.urlBar)
        progress = findViewById(R.id.progress)
        siteIcon = findViewById(R.id.siteIcon)
        clearButton = findViewById(R.id.clearButton)
        reloadButton = findViewById(R.id.reloadButton)
        backButton = findViewById(R.id.backButton)
        forwardButton = findViewById(R.id.forwardButton)
        bookmarkButton = findViewById(R.id.bookmarkButton)
        tabCount = findViewById(R.id.tabCount)
    }

    private fun setupListeners() {
        urlBar.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO || event?.keyCode == KeyEvent.KEYCODE_ENTER) {
                navigateFromBar()
                true
            } else {
                false
            }
        }
        urlBar.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                urlBar.selectAll()
                clearButton.visibility = if (urlBar.text.isNotEmpty()) View.VISIBLE else View.GONE
            } else {
                clearButton.visibility = View.GONE
                currentTab?.let { syncUrlBar(it) }
            }
        }
        urlBar.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                clearButton.visibility =
                    if (urlBar.hasFocus() && !s.isNullOrEmpty()) View.VISIBLE else View.GONE
            }
        })
        clearButton.setOnClickListener { urlBar.setText("") }
        reloadButton.setOnClickListener {
            val tab = currentTab ?: return@setOnClickListener
            when {
                tab.loading -> tab.webView.stopLoading()
                tab.isHome -> loadHome(tab)
                else -> tab.webView.reload()
            }
        }
        backButton.setOnClickListener { currentTab?.webView?.takeIf { it.canGoBack() }?.goBack() }
        forwardButton.setOnClickListener { currentTab?.webView?.takeIf { it.canGoForward() }?.goForward() }
        findViewById<ImageButton>(R.id.homeButton).setOnClickListener { currentTab?.let { loadHome(it) } }
        bookmarkButton.setOnClickListener { toggleBookmark() }
        findViewById<View>(R.id.tabsButton).setOnClickListener { showTabs() }
        findViewById<ImageButton>(R.id.menuButton).setOnClickListener { showMenu() }
    }

    private fun openFromIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> newTab(normalize(intent.dataString.orEmpty()))
            Intent.ACTION_SEND -> newTab(
                normalize(extractUrl(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()))
            )
            Intent.ACTION_WEB_SEARCH -> newTab(
                prefs.searchEngine.search(intent.getStringExtra(SearchManager.QUERY).orEmpty())
            )
            else -> newTab()
        }
    }

    // region tabs

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(tab: BrowserTab): BrowserWebView {
        val web = BrowserWebView(this)
        if (tab.incognito && incognitoIsolated) {
            ProfileStore.getInstance().getOrCreateProfile(INCOGNITO_PROFILE)
            WebViewCompat.setProfile(web, INCOGNITO_PROFILE)
        }
        web.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        web.setBackgroundColor(ContextCompat.getColor(this, R.color.bg))
        val settings = web.settings
        settings.javaScriptEnabled = prefs.javascript
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.mediaPlaybackRequiresUserGesture = false
        settings.javaScriptCanOpenWindowsAutomatically = !prefs.blockPopups
        settings.setSupportMultipleWindows(!prefs.blockPopups)
        settings.allowFileAccess = false
        settings.allowContentAccess = true
        settings.setGeolocationEnabled(true)
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.userAgentString = if (tab.desktop) DESKTOP_USER_AGENT else mobileUserAgent
        applyDarkMode(settings)
        cookieManager(tab).apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, !prefs.blockThirdPartyCookies)
        }
        web.webViewClient = TabClient(tab)
        web.webChromeClient = TabChrome(tab)
        web.setOnLongClickListener { onLongPress(tab) }
        applyAdBlocking(tab, web)
        connectYouTube(tab, web)
        connectPasswords(tab, web)
        pageFiles.connect(web)
        web.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            startDownload(tab, url, userAgent, contentDisposition, mimeType)
        })
        return web
    }

    private fun applyAdBlocking(tab: BrowserTab, web: WebView) {
        tab.adScript?.remove()
        tab.adScript = null
        if (prefs.blockAds && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            tab.adScript = WebViewCompat.addDocumentStartJavaScript(web, AdBlocker.script(this), setOf("*"))
        }
    }

    /** Lets YouTube pages report what they play, to keep it on with the app hidden or locked. */
    private fun connectYouTube(tab: BrowserTab, web: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) return
        WebViewCompat.addWebMessageListener(web, "PulsoMedia", YOUTUBE_ORIGINS) { _, message, _, isMainFrame, _ ->
            if (isMainFrame) message.data?.let { onMediaState(tab, it) }
        }
        val script = assets.open("media/youtube.js").bufferedReader().use { it.readText() }
        WebViewCompat.addDocumentStartJavaScript(web, script, YOUTUBE_ORIGINS)
    }

    // region passwords

    /** Lets login forms report what is typed, to offer saving it or filling in a saved one. */
    private fun connectPasswords(tab: BrowserTab, web: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) return
        WebViewCompat.addWebMessageListener(web, PagePasswords.CHANNEL, setOf("*")) { _, message, origin, isMainFrame, _ ->
            // The site comes from the WebView, not from the page: a page cannot pass for another
            val site = Vault.siteOf(origin.toString())
            if (isMainFrame && site != null) message.data?.let { onLoginForm(tab, site, it) }
        }
        WebViewCompat.addDocumentStartJavaScript(web, PagePasswords.watchScript(this), setOf("*"))
    }

    private fun onLoginForm(tab: BrowserTab, site: String, json: String) {
        val message = runCatching { JSONObject(json) }.getOrNull() ?: return
        when (message.optString("type")) {
            "focus" -> if (tab === currentTab && vault.has(site)) offerFill(tab)
            "try" -> {
                val login = LoginAttempt(site, message.optString("user").trim(), message.optString("password"), tab.pageNumber, System.currentTimeMillis())
                val known = Triple(site, login.user, login.password) in knownLogins
                tab.attempt = login.takeIf {
                    !tab.incognito && !known && it.password.isNotEmpty() && !vault.isNever(site)
                }
            }
            "done" -> offerSave(tab)
        }
    }

    /** After a login a page loads: if it no longer asks for a password, the login worked. */
    private fun checkLogin(tab: BrowserTab) {
        val attempt = tab.attempt ?: return
        if (attempt.page == tab.pageNumber) return
        tab.webView.postDelayed({
            if (tab.attempt !== attempt || tab !in tabs) return@postDelayed
            tab.webView.evaluateJavascript(PagePasswords.STILL_ASKING) { asking ->
                if (tab.attempt !== attempt) return@evaluateJavascript
                if (asking == "true") tab.attempt = null else offerSave(tab)
            }
        }, 1_000)
    }

    private fun offerSave(tab: BrowserTab) {
        val login = tab.attempt ?: return
        tab.attempt = null
        if (savingPassword || isFinishing || isDestroyed || System.currentTimeMillis() - login.time > 60_000) return
        savingPassword = true
        val user = EditText(this).apply {
            setText(login.user)
            setHint(R.string.user)
            setSingleLine()
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(user)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.save_password)
            .setMessage(getString(R.string.save_password_desc, login.site))
            .setView(box)
            .setPositiveButton(R.string.save) { _, _ ->
                unlocker.ask {
                    val name = user.text.toString().trim()
                    vault.save(login.site, name, login.password)
                    knownLogins += Triple(login.site, name, login.password)
                    toast(R.string.password_saved)
                }
            }
            .setNegativeButton(R.string.not_now) { _, _ ->
                knownLogins += Triple(login.site, login.user, login.password)
            }
            .setNeutralButton(R.string.never_here) { _, _ -> vault.never(login.site) }
            .setOnDismissListener { savingPassword = false }
            .show()
    }

    private fun offerFill(tab: BrowserTab) {
        if (passwordOffer?.isShownOrQueued == true || unlocker.isAsking) return
        passwordOffer = Snackbar.make(webContainer, R.string.password_available, 8_000)
            .setAnchorView(R.id.bottomBar)
            .setBackgroundTint(ContextCompat.getColor(this, R.color.surface2))
            .setTextColor(ContextCompat.getColor(this, R.color.text))
            .setActionTextColor(ContextCompat.getColor(this, R.color.accent))
            .setAction(R.string.use_password) { usePassword(tab) }
            .also { it.show() }
    }

    private fun usePassword(tab: BrowserTab) {
        val site = Vault.siteOf(tab.webView.url.orEmpty()) ?: return
        unlocker.ask {
            val logins = vault.logins(site)
            if (logins.size == 1) {
                fill(tab, logins[0])
            } else if (logins.isNotEmpty()) {
                MaterialAlertDialogBuilder(this)
                    .setTitle(site)
                    .setItems(logins.map { it.user }.toTypedArray()) { _, index -> fill(tab, logins[index]) }
                    .show()
            }
        }
    }

    private fun fill(tab: BrowserTab, login: Login) {
        // The page may have changed while unlocking
        if (tab !== currentTab || Vault.siteOf(tab.webView.url.orEmpty()) != login.site) return
        knownLogins += Triple(login.site, login.user, login.password)
        tab.webView.evaluateJavascript(PagePasswords.fillScript(this, login)) { result ->
            if (result == "\"none\"") toast(R.string.password_not_filled)
        }
    }

    // endregion

    private fun onMediaState(tab: BrowserTab, json: String) {
        val state = runCatching { JSONObject(json) }.getOrNull() ?: return
        val shared = state.optString("share")
        if (shared.isNotEmpty()) {
            if (tab !== currentTab || !isYouTube(shared) || !shared.startsWith("https://")) return
            val title = state.optString("title")
            val tracks = state.optJSONArray("tracks")
            val playlist = tracks?.let { PulsoPlaylist.parse(title, it) }
            if (tracks != null && playlist == null) toast(R.string.playlist_not_read)
            val song = PulsoApp.videoId(shared)?.let {
                Song(it, title, state.optString("artist"), state.optString("duration"))
            }
            showLinkMenu(tab, shared, title, image = "", playlist = playlist, song = song)
            return
        }
        val playing = state.optBoolean("playing")
        if (tab !in tabs) return
        if (mediaTab !== tab) {
            if (!playing) return
            stopMedia()
            mediaTab = tab
            tab.webView.keepPlaying = true
        }
        val id = state.optString("id")
        PlaybackService.show(
            this,
            PlaybackInfo(
                // Lo que se ve en incógnito no aparece en la pantalla de bloqueo.
                title = if (tab.incognito) "" else state.optString("title"),
                artist = if (tab.incognito) "" else state.optString("artist"),
                artwork = if (tab.incognito || !VIDEO_ID.matches(id)) "" else "https://i.ytimg.com/vi/$id/hqdefault.jpg",
                playing = playing,
                positionMs = (state.optDouble("position", 0.0) * 1000).toLong(),
                durationMs = (state.optDouble("duration", 0.0) * 1000).toLong(),
            )
        )
    }

    private fun onMediaAction(action: String, value: Long) {
        if (action == "stop") {
            stopMedia()
            return
        }
        mediaTab?.webView?.evaluateJavascript(
            "window.__pulsoMedia && __pulsoMedia('$action', ${value / 1000.0})", null
        )
    }

    /** Adds the Pulso apps installed on the phone when the link is a YouTube video. */
    private fun pulsoOptions(url: String, playlist: PulsoPlaylist? = null): List<Pair<Int, () -> Unit>> {
        val id = PulsoApp.videoId(url)
        if (id == null && playlist == null) return emptyList()
        return PulsoApp.values().filter { it.isInstalled(this) }.map { app ->
            app.label to {
                onMediaAction("pause", 0)
                try {
                    startActivity(playlist?.let { app.intent(it) } ?: app.intent(id.orEmpty()))
                } catch (e: ActivityNotFoundException) {
                    toast(R.string.pulso_app_failed)
                }
            }
        }
    }

    private fun stopMedia() {
        PlaybackService.stop()
        val tab = mediaTab ?: return
        mediaTab = null
        tab.webView.evaluateJavascript("window.__pulsoMedia && __pulsoMedia('stop')", null)
        tab.webView.keepPlaying = false
        if (tab === currentTab && !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            tab.webView.onPause()
        }
    }

    private fun cookieManager(tab: BrowserTab): CookieManager {
        val profile = if (tab.incognito && incognitoIsolated) {
            ProfileStore.getInstance().getProfile(INCOGNITO_PROFILE)
        } else {
            null
        }
        return profile?.cookieManager ?: CookieManager.getInstance()
    }

    /** Removes what a previous run left behind if the app was killed with incognito tabs open. */
    private fun discardOldIncognitoData() {
        if (!incognitoIsolated) return
        runCatching { ProfileStore.getInstance().deleteProfile(INCOGNITO_PROFILE) }
            .onFailure { clearIncognitoData() }
    }

    private fun clearIncognitoData() {
        if (!incognitoIsolated) return
        ProfileStore.getInstance().getProfile(INCOGNITO_PROFILE)?.apply {
            cookieManager.removeAllCookies(null)
            cookieManager.flush()
            webStorage.deleteAllData()
            geolocationPermissions.clearAll()
        }
    }

    private fun restoreTabs(select: Boolean): Boolean {
        if (prefs.clearOnExit) return false
        val saved = session.load()
        saved.forEach { entry ->
            val tab = BrowserTab(id = nextTabId++, incognito = false)
            tab.title = entry.title
            tab.url = entry.url
            tab.isHome = entry.isHome
            tab.desktop = entry.desktop
            tab.pending = true
            tab.webView = createWebView(tab)
            tab.webView.visibility = View.GONE
            webContainer.addView(tab.webView)
            tabs.add(tab)
        }
        if (saved.isEmpty()) return false
        if (select) selectTab(tabs[saved.indexOfFirst { it.selected }.coerceAtLeast(0)])
        return true
    }

    private fun saveSession() {
        if (prefs.clearOnExit) session.clear() else session.save(tabs, currentTab)
    }

    private fun applyDarkMode(settings: WebSettings) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, prefs.forceDark)
        } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            WebSettingsCompat.setForceDark(
                settings,
                if (prefs.forceDark) WebSettingsCompat.FORCE_DARK_ON
                else WebSettingsCompat.FORCE_DARK_OFF
            )
        }
    }

    private fun newTab(
        url: String? = null,
        incognito: Boolean = false,
        select: Boolean = true,
    ): BrowserTab {
        val tab = BrowserTab(id = nextTabId++, incognito = incognito)
        tab.webView = createWebView(tab)
        tab.webView.visibility = View.GONE
        webContainer.addView(tab.webView)
        tabs.add(tab)
        if (select) selectTab(tab) else updateUi()
        if (url.isNullOrBlank()) loadHome(tab) else load(tab, url)
        return tab
    }

    private fun selectTab(tab: BrowserTab) {
        currentTab?.let { old ->
            val web = old.webView
            if (old !== tab && old in tabs && old.shot == null && !old.pending && web.width > 0 && web.height > 0) {
                val height = (web.width * 1.2f).toInt().coerceAtMost(web.height)
                drawShot(old, Bitmap.createBitmap(SHOT_WIDTH, SHOT_WIDTH * height / web.width, Bitmap.Config.RGB_565))
            }
        }
        currentTab = tab
        tabs.forEach { it.webView.visibility = if (it === tab) View.VISIBLE else View.GONE }
        syncUrlBar(tab)
        updateUi()
        if (tab.pending) {
            tab.pending = false
            if (tab.isHome) loadHome(tab) else load(tab, tab.url)
        }
    }

    private fun closeTab(tab: BrowserTab) {
        val index = tabs.indexOf(tab)
        if (index < 0) return
        if (tab === mediaTab) stopMedia()
        tabs.removeAt(index)
        tab.translating = false
        tab.pageNumber++
        webContainer.removeView(tab.webView)
        tab.webView.stopLoading()
        val lastIncognito = tab.incognito && tabs.none { it.incognito }
        if (lastIncognito && incognitoIsolated) tab.webView.clearCache(true)
        tab.webView.destroy()
        if (lastIncognito) clearIncognitoData()
        if (tabs.isEmpty()) {
            newTab()
        } else if (currentTab === tab) {
            selectTab(tabs[index.coerceAtMost(tabs.lastIndex)])
        }
        updateUi()
    }

    private fun load(tab: BrowserTab, url: String) {
        val target = if (prefs.httpsOnly) upgradeToHttps(url) else url
        tab.isHome = false
        tab.url = target
        tab.loading = true
        val headers = if (prefs.doNotTrack) mapOf("DNT" to "1") else emptyMap()
        if (headers.isEmpty()) tab.webView.loadUrl(target) else tab.webView.loadUrl(target, headers)
        if (tab === currentTab) {
            syncUrlBar(tab)
            updateUi()
        }
    }

    private fun loadHome(tab: BrowserTab) {
        if (prefs.homepage.isNotBlank()) {
            load(tab, normalize(prefs.homepage))
            return
        }
        tab.isHome = true
        tab.url = ""
        tab.title = getString(R.string.app_name)
        tab.loading = false
        tab.webView.loadDataWithBaseURL(
            HomePage.BASE_URL,
            HomePage.html(prefs.searchEngine, quickLinks.all(), store.bookmarks(), getString(R.string.brand), homeLogo),
            "text/html",
            "utf-8",
            null
        )
        if (tab === currentTab) {
            syncUrlBar(tab)
            updateUi()
        }
    }

    private fun openUrl(input: String) {
        val tab = currentTab ?: newTab()
        load(tab, normalize(input))
    }

    private fun navigateFromBar() {
        val text = urlBar.text.toString()
        urlBar.clearFocus()
        hideKeyboard()
        openUrl(text)
    }

    private fun normalize(input: String): String {
        val text = input.trim()
        if (text.isEmpty()) return prefs.startUrl
        if (text.contains("://")) return text
        if (text.startsWith("about:") || text.startsWith("data:") || text.startsWith("javascript:")) {
            return text
        }
        val looksLikeHost = !text.contains(' ') &&
            (text.contains('.') || text == "localhost" ||
                text.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?$")))
        return if (looksLikeHost) "https://$text" else prefs.searchEngine.search(text)
    }

    private fun upgradeToHttps(url: String): String {
        if (!url.startsWith("http://")) return url
        val host = Uri.parse(url).host ?: return url
        val isLocal = host == "localhost" || host.endsWith(".local") ||
            host.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))
        return if (isLocal) url else "https://" + url.removePrefix("http://")
    }

    private fun extractUrl(text: String): String {
        val match = Regex("""https?://\S+""").find(text)
        return match?.value ?: text.trim()
    }

    private fun syncUrlBar(tab: BrowserTab) {
        if (urlBar.hasFocus()) return
        val text = if (tab.isHome) "" else tab.url
        if (urlBar.text.toString() != text) urlBar.setText(text)
    }

    private fun updateUi() {
        val tab = currentTab ?: return
        val canBack = tab.webView.canGoBack()
        val canForward = tab.webView.canGoForward()
        backButton.isEnabled = canBack
        forwardButton.isEnabled = canForward
        backButton.alpha = if (canBack) 1f else 0.32f
        forwardButton.alpha = if (canForward) 1f else 0.32f
        tabCount.text = if (tabs.size > 99) "99+" else tabs.size.toString()
        reloadButton.setImageResource(if (tab.loading) R.drawable.ic_close else R.drawable.ic_refresh)

        val bookmarked = !tab.isHome && store.isBookmarked(tab.url)
        bookmarkButton.setImageResource(if (bookmarked) R.drawable.ic_star else R.drawable.ic_star_outline)
        bookmarkButton.imageTintList = ContextCompat.getColorStateList(
            this,
            if (bookmarked) R.color.accent else R.color.text_dim
        )

        when {
            tab.incognito -> {
                siteIcon.setImageResource(R.drawable.ic_incognito)
                siteIcon.imageTintList = ContextCompat.getColorStateList(this, R.color.accent)
            }
            tab.url.startsWith("https://") -> {
                siteIcon.setImageResource(R.drawable.ic_lock)
                siteIcon.imageTintList = ContextCompat.getColorStateList(this, R.color.text_dim)
            }
            else -> {
                siteIcon.setImageResource(R.drawable.ic_globe)
                siteIcon.imageTintList = ContextCompat.getColorStateList(this, R.color.text_dim)
            }
        }
    }

    private fun handleBack() {
        if (customView != null) {
            exitFullscreen()
            return
        }
        val tab = currentTab
        when {
            tab == null -> moveTaskToBack(true)
            tab.webView.canGoBack() -> tab.webView.goBack()
            tabs.size > 1 -> closeTab(tab)
            else -> moveTaskToBack(true)
        }
    }

    // endregion

    // region web clients

    private inner class TabClient(private val tab: BrowserTab) : WebViewClient() {

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            handleUrl(tab, request.url.toString())

        @Deprecated("Deprecated in Java")
        override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
            handleUrl(tab, url)

        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest,
        ): WebResourceResponse? {
            if (prefs.blockTrackers && !request.isForMainFrame &&
                Trackers.isTracker(request.url.host)
            ) {
                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
            }
            if (prefs.blockAds && !request.isForMainFrame && AdBlocker.isAd(request.url.host)) {
                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
            }
            return null
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            tab.loading = true
            tab.shot = null
            tab.favicon = null
            if (url != HomePage.BASE_URL) {
                tab.console.clear()
                tab.pageNumber++
                if (tab === mediaTab && !isYouTube(url)) stopMedia()
                tab.isHome = false
                tab.url = url
                if (prefs.blockAds && tab.adScript == null) {
                    view.evaluateJavascript(AdBlocker.script(this@MainActivity), null)
                }
                pageFiles.onPageStarted(view)
                // Cuanto antes se inicia, más peticiones y mensajes captura.
                if (tab.inspecting) openInspector(tab, show = false)
            }
            if (tab === currentTab) {
                progress.visibility = View.VISIBLE
                progress.progress = 8
                updateUi()
            }
        }

        override fun onPageFinished(view: WebView, url: String) {
            tab.loading = false
            if (tab === currentTab) {
                progress.visibility = View.GONE
                syncUrlBar(tab)
                updateUi()
            }
            if (!tab.incognito && !tab.isHome && tab.url.startsWith("http") &&
                !url.startsWith(HomePage.BASE_URL)
            ) {
                store.addHistory(view.title ?: tab.url, tab.url)
            }
            if (tab.inspecting && url.startsWith("http") && !url.startsWith(HomePage.BASE_URL)) {
                openInspector(tab, show = false)
            }
            if (url.startsWith("http") && !url.startsWith(HomePage.BASE_URL)) checkLanguage(tab)
            checkLogin(tab)
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: WebResourceError,
        ) {
            tab.console.add("red", "${error.description} (${error.errorCode})", request.url.toString())
            if (!request.isForMainFrame) return
            if (error.errorCode == ERROR_UNKNOWN) return
            val failed = request.url.toString()
            if (failed.startsWith("data:") || failed.startsWith("about:")) return
            tab.loading = false
            tab.isHome = false
            tab.attempt = null
            tab.url = failed
            if (tab === currentTab) {
                progress.visibility = View.GONE
                updateUi()
            }
            view.loadDataWithBaseURL(
                HomePage.BASE_URL,
                HomePage.errorHtml(
                    failed,
                    getString(R.string.page_not_found),
                    getString(R.string.error_hint),
                    getString(R.string.retry)
                ),
                "text/html",
                "utf-8",
                null
            )
        }

        override fun onReceivedHttpError(
            view: WebView,
            request: WebResourceRequest,
            errorResponse: WebResourceResponse,
        ) {
            tab.console.add("red", "HTTP ${errorResponse.statusCode}", request.url.toString())
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            tab.console.add("red", "Certificado no válido", error.url)
            handler.cancel()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            if (tab === currentTab) {
                if (!url.startsWith(HomePage.BASE_URL)) tab.url = url
                updateUi()
            }
        }
    }

    private inner class TabChrome(private val tab: BrowserTab) : WebChromeClient() {

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (tab !== currentTab) return
            progress.progress = newProgress
            progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
        }

        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
            val level = when (message.messageLevel()) {
                ConsoleMessage.MessageLevel.ERROR -> "error"
                ConsoleMessage.MessageLevel.WARNING -> "aviso"
                else -> "log"
            }
            val source = message.sourceId().orEmpty()
            tab.console.add(
                level,
                message.message().orEmpty(),
                if (source.isBlank()) "" else "$source:${message.lineNumber()}"
            )
            return true
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            tab.title = title.orEmpty()
            if (tab === currentTab) updateUi()
        }

        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            tab.favicon = icon
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams,
        ): Boolean {
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = filePathCallback
            return try {
                val chooser = fileChooserParams.createIntent()
                // Una página puede pedir ".json"; Android solo entiende tipos como "image/png"
                if (chooser.type?.matches(Regex("""[\w.+*-]+/[\w.+*-]+""")) == false) chooser.type = "*/*"
                fileChooserLauncher.launch(chooser)
                true
            } catch (e: ActivityNotFoundException) {
                pendingFileCallback = null
                false
            }
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            val needed = mutableListOf<String>()
            if (request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) {
                needed += Manifest.permission.CAMERA
            }
            if (request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) {
                needed += Manifest.permission.RECORD_AUDIO
            }
            if (needed.isEmpty()) {
                request.deny()
                return
            }
            val missing = needed.filter {
                ContextCompat.checkSelfPermission(this@MainActivity, it) !=
                    PackageManager.PERMISSION_GRANTED
            }
            if (missing.isEmpty()) {
                request.grant(request.resources)
            } else {
                pendingPermissionRequest = request
                mediaPermissionLauncher.launch(missing.toTypedArray())
            }
        }

        override fun onGeolocationPermissionsShowPrompt(
            origin: String,
            callback: GeolocationPermissions.Callback,
        ) {
            MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle(R.string.permission_needed)
                .setMessage(origin)
                .setPositiveButton(android.R.string.ok) { _, _ -> callback.invoke(origin, true, false) }
                .setNegativeButton(android.R.string.cancel) { _, _ ->
                    callback.invoke(origin, false, false)
                }
                .show()
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (customView != null) {
                callback.onCustomViewHidden()
                return
            }
            customView = view
            customViewCallback = callback
            fullscreenContainer.addView(
                view,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            fullscreenContainer.visibility = View.VISIBLE
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            WindowInsetsControllerCompat(window, window.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }

        override fun onHideCustomView() = exitFullscreen()

        override fun onCreateWindow(
            view: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message,
        ): Boolean {
            val newTab = newTab(null, incognito = tab.incognito)
            val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
            transport.webView = newTab.webView
            resultMsg.sendToTarget()
            return true
        }
    }

    private fun exitFullscreen() {
        val view = customView ?: return
        fullscreenContainer.removeView(view)
        fullscreenContainer.visibility = View.GONE
        customView = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        WindowInsetsControllerCompat(window, window.decorView)
            .show(WindowInsetsCompat.Type.systemBars())
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
    }

    private fun handleUrl(tab: BrowserTab, url: String): Boolean = when {
        url == "obscura:retry" -> {
            if (tab.url.isNotBlank()) load(tab, tab.url)
            true
        }
        // Only from the home page: a website must not open it
        url == HomePage.ALL_BOOKMARKS -> {
            if (tab.isHome) showBookmarks()
            true
        }
        url.startsWith("http://") -> {
            val upgraded = if (prefs.httpsOnly) upgradeToHttps(url) else url
            if (upgraded != url) {
                load(tab, upgraded)
                true
            } else {
                false
            }
        }
        url.startsWith("https://") -> false
        url.startsWith("about:") || url.startsWith("data:") || url.startsWith("javascript:") -> false
        url.startsWith("intent:") -> {
            try {
                // Una página solo puede abrir lo que las apps ofrecen a la web: nunca una
                // pantalla concreta, ni las internas de este navegador
                startActivity(
                    Intent.parseUri(url, Intent.URI_INTENT_SCHEME).apply {
                        addCategory(Intent.CATEGORY_BROWSABLE)
                        component = null
                        selector = null
                    }
                )
            } catch (e: Exception) {
                toastText(url)
            }
            true
        }
        else -> {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (e: Exception) {
                // Ninguna app lo abre, o Android no lo permite (file:)
                toastText(url)
            }
            true
        }
    }

    // endregion

    // region ui actions

    private fun showBookmarks() =
        pagesLauncher.launch(PagesActivity.intent(this, PagesActivity.MODE_BOOKMARKS))

    private fun toggleBookmark() {
        val tab = currentTab ?: return
        if (tab.isHome || !tab.url.startsWith("http")) return
        val title = tab.webView.title?.takeIf { it.isNotBlank() } ?: tab.url
        val added = store.toggleBookmark(title, tab.url)
        toast(if (added) R.string.bookmark_added else R.string.bookmark_removed)
        updateUi()
    }

    private fun showMenu() {
        val tab = currentTab ?: return
        val view = layoutInflater.inflate(R.layout.dialog_menu, null)
        val popup = PopupWindow(view, dp(272), ViewGroup.LayoutParams.WRAP_CONTENT, true)
        view.findViewById<TextView>(R.id.menuBadge).visibility =
            if (tab.incognito) View.VISIBLE else View.GONE

        val bookmarked = !tab.isHome && store.isBookmarked(tab.url)
        val items = buildList {
            add(MenuItem(R.drawable.ic_add, getString(R.string.new_tab)) {
                popup.dismiss()
                newTab()
            })
            add(MenuItem(R.drawable.ic_incognito, getString(R.string.new_incognito_tab)) {
                popup.dismiss()
                newTab(incognito = true)
                if (!incognitoIsolated) toast(R.string.incognito_not_isolated)
            })
            add(MenuItem(R.drawable.ic_book, getString(R.string.bookmarks)) {
                popup.dismiss()
                showBookmarks()
            })
            add(MenuItem(R.drawable.ic_history, getString(R.string.history)) {
                popup.dismiss()
                pagesLauncher.launch(
                    PagesActivity.intent(this@MainActivity, PagesActivity.MODE_HISTORY)
                )
            })
            add(MenuItem(R.drawable.ic_download, getString(R.string.downloads)) {
                popup.dismiss()
                startActivity(Intent(this@MainActivity, DownloadsActivity::class.java))
            })
            add(MenuItem(R.drawable.ic_music, getString(R.string.pulso_library)) {
                popup.dismiss()
                pagesLauncher.launch(Intent(this@MainActivity, PulsoMusicActivity::class.java))
            })
            PulsoApp.videoId(tab.url)?.takeIf { !tab.isHome }?.let { id ->
                add(MenuItem(R.drawable.ic_playlist_add, getString(R.string.pulso_add)) {
                    popup.dismiss()
                    addCurrentSong(tab, id)
                })
            }
            add(MenuItem(R.drawable.ic_key, getString(R.string.passwords)) {
                popup.dismiss()
                startActivity(Intent(this@MainActivity, PasswordsActivity::class.java))
            })
            if (!tab.isHome && Vault.siteOf(tab.url)?.let { vault.has(it) } == true) {
                add(MenuItem(R.drawable.ic_key, getString(R.string.use_saved_password)) {
                    popup.dismiss()
                    usePassword(tab)
                })
            }
            if (tab.isHome) {
                add(MenuItem(R.drawable.ic_home, getString(R.string.edit_quick_links)) {
                    popup.dismiss()
                    quickLinksLauncher.launch(Intent(this@MainActivity, QuickLinksActivity::class.java))
                })
            }
            if (!tab.isHome) {
                pulsoOptions(tab.url).forEach { (label, action) ->
                    add(MenuItem(R.drawable.ic_play, getString(label)) {
                        popup.dismiss()
                        action()
                    })
                }
                if (PulsoApp.playlistId(tab.url) != null) {
                    add(MenuItem(R.drawable.ic_share, getString(R.string.share_playlist)) {
                        popup.dismiss()
                        tab.webView.evaluateJavascript("window.__pulsoMedia && __pulsoMedia('playlist')", null)
                    })
                }
                add(MenuItem(R.drawable.ic_home, getString(R.string.add_to_home)) {
                    popup.dismiss()
                    addToHome(tab)
                })
                add(
                    MenuItem(
                        R.drawable.ic_translate,
                        getString(if (tab.translating) R.string.show_original else R.string.translate)
                    ) {
                        popup.dismiss()
                        toggleTranslation(tab)
                    }
                )
                add(
                    MenuItem(
                        R.drawable.ic_inspect,
                        getString(if (tab.inspecting) R.string.close_inspector else R.string.inspect)
                    ) {
                        popup.dismiss()
                        toggleInspector(tab)
                    }
                )
                add(MenuItem(R.drawable.ic_code, getString(R.string.console)) {
                    popup.dismiss()
                    showConsole(tab)
                })
                add(MenuItem(R.drawable.ic_search, getString(R.string.find_in_page)) {
                    popup.dismiss()
                    showFindDialog(tab)
                })
                add(
                    MenuItem(
                        R.drawable.ic_desktop,
                        getString(if (tab.desktop) R.string.mobile_mode else R.string.desktop_mode)
                    ) {
                        popup.dismiss()
                        toggleDesktop(tab)
                    }
                )
                add(
                    MenuItem(
                        if (bookmarked) R.drawable.ic_star else R.drawable.ic_star_outline,
                        getString(
                            if (bookmarked) R.string.remove_bookmark else R.string.add_bookmark
                        )
                    ) {
                        popup.dismiss()
                        toggleBookmark()
                    }
                )
                add(MenuItem(R.drawable.ic_share, getString(R.string.share)) {
                    popup.dismiss()
                    shareUrl(tab.url)
                })
                add(MenuItem(R.drawable.ic_copy, getString(R.string.copy_link)) {
                    popup.dismiss()
                    copyUrl(tab.url)
                })
            }
            add(MenuItem(R.drawable.ic_settings, getString(R.string.settings)) {
                popup.dismiss()
                startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
            })
            add(MenuItem(R.drawable.ic_shield, getString(R.string.about)) {
                popup.dismiss()
                showAbout()
            })
        }

        val list = view.findViewById<RecyclerView>(R.id.menuList)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = MenuAdapter(items) { it.action() }
        val anchor = findViewById<View>(R.id.menuButton)
        // Si no cabe entero en la pantalla, la lista se desplaza.
        view.measure(
            View.MeasureSpec.makeMeasureSpec(popup.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.UNSPECIFIED
        )
        popup.height = view.measuredHeight.coerceAtMost(popup.getMaxAvailableHeight(anchor) - dp(8))
        popup.elevation = dp(12).toFloat()
        popup.animationStyle = R.style.Obscura_MenuAnimation
        popup.setBackgroundDrawable(ContextCompat.getDrawable(this, R.drawable.bg_card))
        popup.showAsDropDown(anchor, -dp(6), 0, Gravity.END)
    }

    private fun addToHome(tab: BrowserTab) {
        if (!tab.url.startsWith("http")) return
        val links = quickLinks.all()
        if (links.none { it.url == tab.url }) {
            quickLinks.save(links + QuickLink(QuickLinks.shortLabel(tab.title, tab.url), tab.url))
        }
        toast(R.string.added_to_home)
    }

    /** Keeps translating while the user browses, or offers to do it on pages in other languages. */
    private fun checkLanguage(tab: BrowserTab) {
        pageTranslator.detect(tab) { language ->
            if (language == null || language == PageTranslator.TARGET) return@detect
            if (tab.translating || prefs.autoTranslate) {
                startTranslation(tab, language)
                return@detect
            }
            val host = Uri.parse(tab.url).host.orEmpty()
            if (tab !== currentTab || !translationOffered.add(host)) return@detect
            showTranslationMessage(R.string.page_in_other_language, R.string.translate_action) {
                if (tab in tabs) startTranslation(tab, language)
            }
        }
    }

    private fun toggleTranslation(tab: BrowserTab) {
        if (tab.translating) {
            tab.translating = false
            pageTranslator.restore(tab)
            return
        }
        if (!prefs.javascript) {
            toast(R.string.translate_needs_javascript)
            return
        }
        pageTranslator.detect(tab) { language ->
            when (language) {
                null -> toast(R.string.translate_unknown)
                PageTranslator.TARGET -> toast(R.string.translate_already)
                else -> startTranslation(tab, language)
            }
        }
    }

    private fun startTranslation(tab: BrowserTab, language: String) {
        if (!tab.translating) toast(R.string.translating)
        tab.translating = true
        pageTranslator.start(tab, language) {
            tab.translating = false
            showTranslationMessage(R.string.translate_failed, R.string.translate_with_google) {
                newTab(
                    "https://translate.google.com/translate?sl=auto&tl=es&u=" + Uri.encode(tab.url),
                    incognito = tab.incognito
                )
            }
        }
    }

    private fun showTranslationMessage(message: Int, action: Int, onAction: () -> Unit) {
        Snackbar.make(webContainer, message, 8_000)
            .setAnchorView(R.id.bottomBar)
            .setBackgroundTint(ContextCompat.getColor(this, R.color.surface2))
            .setTextColor(ContextCompat.getColor(this, R.color.text))
            .setActionTextColor(ContextCompat.getColor(this, R.color.accent))
            .setAction(action) { onAction() }
            .show()
    }

    private fun toggleInspector(tab: BrowserTab) {
        if (!tab.inspecting && !prefs.javascript) {
            toast(R.string.inspector_needs_javascript)
            return
        }
        tab.inspecting = !tab.inspecting
        // Permite usar también las herramientas de Chrome desde un computador conectado por USB.
        WebView.setWebContentsDebuggingEnabled(tabs.any { it.inspecting })
        if (tab.inspecting) {
            openInspector(tab, show = true)
        } else {
            tab.webView.evaluateJavascript(Inspector.CLOSE_SCRIPT, null)
        }
    }

    private fun openInspector(tab: BrowserTab, show: Boolean) {
        tab.webView.evaluateJavascript(Inspector.openScript(this, show)) { result ->
            if (show && result != Inspector.OPENED) toast(R.string.inspector_blocked)
        }
    }

    private fun showConsole(tab: BrowserTab) {
        val output = TextView(this).apply {
            text = if (tab.console.isEmpty) getString(R.string.console_empty) else tab.console.text()
            setTextColor(ContextCompat.getColor(context, R.color.text))
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(22), dp(8), dp(22), 0)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.console)
            .setView(ScrollView(this).apply { addView(output) })
            .setPositiveButton(R.string.copy_for_claude) { _, _ ->
                val report = tab.console.report(tab.url, tab.webView.settings.userAgentString)
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("console", report))
                toast(R.string.console_copied)
            }
            .setNeutralButton(R.string.clean) { _, _ -> tab.console.clear() }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showTabs() {
        hideKeyboard()
        val dialog = Dialog(this, R.style.Theme_Obscura)
        val view = layoutInflater.inflate(R.layout.dialog_tabs, null)
        val list = view.findViewById<RecyclerView>(R.id.tabList)
        val total = view.findViewById<TextView>(R.id.tabsTotal)
        total.text = tabs.size.toString()
        val columns = (resources.configuration.screenWidthDp / 190).coerceIn(2, 5)
        list.layoutManager = GridLayoutManager(this, columns)

        lateinit var adapter: TabAdapter
        val close = { tab: BrowserTab ->
            val index = tabs.indexOf(tab)
            if (index >= 0) {
                val last = tabs.size == 1
                closeTab(tab)
                if (last) {
                    dialog.dismiss()
                } else {
                    adapter.notifyItemRemoved(index)
                    // El borde pasa a la pestaña que queda abierta
                    adapter.notifyItemRangeChanged(0, tabs.size)
                    total.text = tabs.size.toString()
                }
            }
        }
        adapter = TabAdapter(
            tabs,
            currentId = { currentTab?.id },
            onSelect = { tab ->
                dialog.dismiss()
                selectTab(tab)
            },
            onClose = close,
        )
        list.adapter = adapter
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
            override fun onMove(list: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder) = false

            override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) {
                tabs.getOrNull(holder.bindingAdapterPosition)?.let(close)
            }
        }).attachToRecyclerView(list)
        list.scrollToPosition(tabs.indexOf(currentTab).coerceAtLeast(0))

        view.findViewById<View>(R.id.tabsBack).setOnClickListener { dialog.dismiss() }
        view.findViewById<View>(R.id.addTab).setOnClickListener {
            dialog.dismiss()
            newTab()
        }
        view.findViewById<View>(R.id.addIncognito).setOnClickListener {
            dialog.dismiss()
            newTab(incognito = true)
        }
        view.findViewById<View>(R.id.closeAllTabs).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.close_all_confirm)
                .setPositiveButton(R.string.close_all) { _, _ ->
                    dialog.dismiss()
                    // La actual al final, para no cargar las demás por el camino
                    (tabs.filter { it !== currentTab } + listOfNotNull(currentTab)).forEach(::closeTab)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        currentTab?.let { tab ->
            takeShot(tab) { if (dialog.isShowing) adapter.notifyItemChanged(tabs.indexOf(tab)) }
        }
        dialog.setContentView(view)
        dialog.show()
    }

    /** Pictures the top of the page the user is looking at. */
    private fun takeShot(tab: BrowserTab, onReady: () -> Unit) {
        val web = tab.webView
        if (tab.pending || web.width == 0 || web.height == 0) return
        val height = (web.width * 1.2f).toInt().coerceAtMost(web.height)
        val shot = Bitmap.createBitmap(SHOT_WIDTH, SHOT_WIDTH * height / web.width, Bitmap.Config.RGB_565)
        val page = tab.pageNumber
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Copia lo que está en pantalla, también los videos
            val at = IntArray(2).also { web.getLocationInWindow(it) }
            val area = Rect(at[0], at[1], at[0] + web.width, at[1] + height)
            try {
                PixelCopy.request(window, area, shot, { result ->
                    if (result == PixelCopy.SUCCESS && tab in tabs && tab.pageNumber == page) {
                        tab.shot = shot
                        onReady()
                    }
                }, Handler(Looper.getMainLooper()))
            } catch (e: IllegalArgumentException) {
                // La ventana aún no tiene nada dibujado: queda la inicial del sitio
            }
        } else {
            drawShot(tab, shot)
            onReady()
        }
    }

    /** Pictures a tab that is about to be left, which no longer will be on screen. */
    private fun drawShot(tab: BrowserTab, shot: Bitmap) {
        val web = tab.webView
        val scale = shot.width.toFloat() / web.width
        Canvas(shot).apply {
            scale(scale, scale)
            translate(-web.scrollX.toFloat(), -web.scrollY.toFloat())
            web.draw(this)
        }
        tab.shot = shot
    }

    private fun showFindDialog(tab: BrowserTab) {
        val web = tab.webView
        val input = EditText(this).apply {
            hint = getString(R.string.search_in_page_hint)
            setSingleLine()
            setTextColor(ContextCompat.getColor(context, R.color.text))
            setHintTextColor(ContextCompat.getColor(context, R.color.text_dim))
        }
        val counter = TextView(this).apply {
            setTextColor(ContextCompat.getColor(context, R.color.text_dim))
            textSize = 12f
            setPadding(0, dp(8), 0, 0)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(6), dp(22), 0)
            addView(input)
            addView(counter)
        }
        web.setFindListener { active, total, _ ->
            counter.text = if (total == 0) getString(R.string.no_matches)
            else getString(R.string.matches, active, total)
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString().orEmpty()
                if (query.isBlank()) {
                    web.clearMatches()
                    counter.text = ""
                } else {
                    web.findAllAsync(query)
                }
            }
        })
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.find_in_page)
            .setView(box)
            .setPositiveButton(R.string.close, null)
            .setOnDismissListener {
                web.setFindListener(null)
                web.clearMatches()
            }
            .show()
        input.requestFocus()
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    }

    private fun toggleDesktop(tab: BrowserTab) {
        tab.desktop = !tab.desktop
        tab.webView.settings.userAgentString =
            if (tab.desktop) DESKTOP_USER_AGENT else mobileUserAgent
        if (!tab.isHome) tab.webView.reload()
        toast(if (tab.desktop) R.string.desktop_mode else R.string.mobile_mode)
    }

    private fun shareUrl(url: String) {
        if (url.isBlank()) return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
        }
        startActivity(Intent.createChooser(send, getString(R.string.share)))
    }

    private fun copyUrl(url: String) {
        if (url.isBlank()) return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("url", url))
        toast(R.string.link_copied)
    }

    private fun showAbout() {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.app_name) + " · " + getString(R.string.version, BuildConfig.VERSION_NAME))
            .setMessage(
                getString(R.string.developed_by) + "\n\n" +
                    getString(R.string.about_text) + "\n\n" +
                    getString(R.string.open_source)
            )
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun startDownload(
        tab: BrowserTab,
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
    ) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            // Android 9 y anteriores: sin este permiso no se puede escribir en Descargas
            afterStoragePermission = { startDownload(tab, url, userAgent, contentDisposition, mimeType) }
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (url.startsWith("blob:") || url.startsWith("data:")) {
            pageFiles.save(tab.webView, url, mimeType) { id ->
                if (isDestroyed) return@save
                if (id == null) toast(R.string.download_failed) else onDownloaded(id)
                closeEmptyTab(tab)
            }
            return
        }
        try {
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                if (mimeType.isNotBlank()) setMimeType(mimeType)
                addRequestHeader("User-Agent", userAgent)
                cookieManager(tab).getCookie(url)?.let { addRequestHeader("Cookie", it) }
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    URLUtil.guessFileName(url, contentDisposition, mimeType)
                )
            }
            activeDownloads += (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            toast(R.string.download_started)
            closeEmptyTab(tab)
        } catch (e: Exception) {
            toast(R.string.download_failed)
        }
    }

    /** A tab opened only to download a file never shows a page: it would stay blank. */
    private fun closeEmptyTab(tab: BrowserTab) {
        if (tabs.size < 2 || tab.isHome || tab !in tabs || tab.webView.copyBackForwardList().size > 0) return
        tab.webView.post { if (tab in tabs && tabs.size > 1) closeTab(tab) }
    }

    /** Returns false when there is no link or image, so the page can select text as usual. */
    private fun onLongPress(tab: BrowserTab): Boolean {
        val hit = tab.webView.hitTestResult
        val isImage = hit.type == WebView.HitTestResult.IMAGE_TYPE ||
            hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
        val isLink = hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
            hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
        if (!isImage && !isLink) return false
        val handler = Handler(Looper.getMainLooper()) { message ->
            if (!isFinishing && tab === currentTab) {
                showLinkMenu(
                    tab,
                    link = if (isLink) message.data.getString("url").orEmpty() else "",
                    text = message.data.getString("title").orEmpty().trim(),
                    image = if (isImage) message.data.getString("src") ?: hit.extra.orEmpty() else "",
                )
            }
            true
        }
        tab.webView.requestFocusNodeHref(handler.obtainMessage())
        return true
    }

    private fun showLinkMenu(
        tab: BrowserTab,
        link: String,
        text: String,
        image: String,
        playlist: PulsoPlaylist? = null,
        song: Song? = PulsoApp.videoId(link)?.let { Song(it, text) },
    ) {
        val view = layoutInflater.inflate(R.layout.dialog_link, null)
        val dialog = MaterialAlertDialogBuilder(this).setView(view).create()
        val items = mutableListOf<MenuItem>()
        fun option(icon: Int, label: Int, action: () -> Unit) {
            items += MenuItem(icon, getString(label)) {
                dialog.dismiss()
                action()
            }
        }
        if (playlist != null) {
            option(R.drawable.ic_playlist_add, R.string.pulso_add_playlist) {
                pulsoDialogs.add(playlist.songs, playlist.name)
            }
        } else if (song != null) {
            option(R.drawable.ic_playlist_add, R.string.pulso_add) { addSong(song) }
        }
        pulsoOptions(link, playlist).forEach { (label, action) -> option(R.drawable.ic_play, label, action) }
        if (link.startsWith("http")) {
            option(R.drawable.ic_add, R.string.open_in_new_tab) { openInBackground(tab, link) }
            if (!tab.incognito) {
                option(R.drawable.ic_incognito, R.string.open_in_incognito) {
                    newTab(link, incognito = true)
                    if (!incognitoIsolated) toast(R.string.incognito_not_isolated)
                }
            }
        }
        if (link.isNotBlank() && !link.startsWith("javascript:")) {
            option(R.drawable.ic_copy, R.string.copy_link) { copyUrl(link) }
            if (text.isNotBlank()) {
                option(R.drawable.ic_copy, R.string.copy_link_text) { copyText(text) }
            }
        }
        if (link.startsWith("http")) {
            option(R.drawable.ic_download, R.string.download_link) { downloadLink(tab, link) }
            if (!store.isBookmarked(link)) {
                option(R.drawable.ic_star_outline, R.string.add_bookmark) {
                    store.toggleBookmark(text, link)
                    toast(R.string.bookmark_added)
                }
            }
            option(R.drawable.ic_share, R.string.share_link) { shareUrl(link) }
        }
        if (image.startsWith("http")) {
            option(R.drawable.ic_globe, R.string.open_image) { openInBackground(tab, image) }
            option(R.drawable.ic_download, R.string.download_image) { downloadLink(tab, image) }
            option(R.drawable.ic_share, R.string.share_image) { shareUrl(image) }
        }
        if (items.isEmpty()) return

        val address = link.ifBlank { image }
        view.findViewById<TextView>(R.id.linkTitle).text =
            text.ifBlank { Uri.parse(address).host ?: address } +
                playlist?.let { " · " + getString(R.string.songs, it.size) }.orEmpty()
        view.findViewById<TextView>(R.id.linkUrl).text = address
        val list = view.findViewById<RecyclerView>(R.id.linkList)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = MenuAdapter(items) { it.action() }
        dialog.show()
    }

    private fun addSong(song: Song) = pulsoDialogs.add(listOf(song), song.title.ifBlank { "YouTube" })

    /** Asks the page for the artist and duration, which the address does not have. */
    private fun addCurrentSong(tab: BrowserTab, id: String) {
        val known = Song(id, tab.title.removeSuffix(" - YouTube"))
        tab.webView.evaluateJavascript("window.__pulsoMedia && __pulsoMedia('song')") { json ->
            val info = runCatching { JSONObject(json) }.getOrNull()?.takeIf { it.optString("id") == id }
            addSong(info?.let { Song(id, it.optString("title"), it.optString("artist"), it.optString("duration")) } ?: known)
        }
    }

    /** Links opened from an incognito tab stay in incognito. */
    private fun openInBackground(from: BrowserTab, url: String) {
        val tab = newTab(url, incognito = from.incognito, select = false)
        Snackbar.make(webContainer, R.string.tab_opened, Snackbar.LENGTH_LONG)
            .setAnchorView(R.id.bottomBar)
            .setBackgroundTint(ContextCompat.getColor(this, R.color.surface2))
            .setTextColor(ContextCompat.getColor(this, R.color.text))
            .setActionTextColor(ContextCompat.getColor(this, R.color.accent))
            .setAction(R.string.view_tab) { if (tab in tabs) selectTab(tab) }
            .show()
    }

    private fun copyText(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("text", text))
        toast(R.string.text_copied)
    }

    /** Asks the server for the file type first, so the file is saved with the right name. */
    private fun downloadLink(tab: BrowserTab, link: String) {
        val url = if (prefs.httpsOnly) upgradeToHttps(link) else link
        val userAgent = tab.webView.settings.userAgentString
        val cookies = cookieManager(tab).getCookie(url)
        thread {
            var disposition = ""
            var type = ""
            runCatching {
                val connection = URL(url).openConnection() as HttpURLConnection
                try {
                    connection.requestMethod = "HEAD"
                    connection.connectTimeout = 6000
                    connection.readTimeout = 6000
                    connection.setRequestProperty("User-Agent", userAgent)
                    cookies?.let { connection.setRequestProperty("Cookie", it) }
                    if (connection.responseCode in 200..299) {
                        disposition = connection.getHeaderField("Content-Disposition").orEmpty()
                        type = connection.contentType.orEmpty().substringBefore(';').trim()
                    }
                } finally {
                    connection.disconnect()
                }
            }
            runOnUiThread {
                if (!isDestroyed && tab in tabs) startDownload(tab, url, userAgent, disposition, type)
            }
        }
    }

    private fun checkUpdates(asked: Boolean) {
        if (checkingUpdate || updates.toInstall != null) return
        checkingUpdate = true
        updates.check { result ->
            checkingUpdate = false
            val update = result.getOrNull()
            if (update == null || isFinishing || isDestroyed) return@check
            if (asked || !updates.isPostponed(update)) offerUpdate(update)
        }
    }

    private fun offerUpdate(update: Update) {
        // Si ya se descargó y no se llegó a instalar, no hace falta bajarla otra vez
        val ready = updates.download(update)?.let { downloads.find(it) }?.takeIf { Installer.isApk(it) }
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.update_available, update.name))
            .setMessage(update.notes)
            .setPositiveButton(if (ready != null) R.string.install else R.string.update_now) { _, _ ->
                if (ready != null) installer.install(ready) else downloadUpdate(update)
            }
            .setNegativeButton(R.string.update_later) { _, _ -> updates.postpone(update) }
            .show()
    }

    private fun downloadUpdate(update: Update) {
        try {
            val request = DownloadManager.Request(Uri.parse(update.url)).apply {
                setMimeType("application/vnd.android.package-archive")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    "pulsolink-${update.name}.apk"
                )
            }
            val id = (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            activeDownloads += id
            updates.setDownload(update, id)
            toast(R.string.update_downloading)
        } catch (e: Exception) {
            toast(R.string.download_failed)
        }
    }

    /** Continues an accepted update if Android closed the app while it was downloading. */
    private fun resumeUpdate() {
        val id = updates.toInstall ?: return
        when (downloads.find(id)?.status) {
            DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PAUSED -> activeDownloads += id
            else -> {
                activeDownloads -= id
                offerToOpen(id)
            }
        }
    }

    private fun offerToOpen(id: Long) {
        val entry = downloads.find(id)
        if (entry?.status != DownloadManager.STATUS_SUCCESSFUL) {
            if (id == updates.toInstall) updates.installerOpened()
            if (entry == null) return
            toast(R.string.download_failed)
            return
        }
        if (id == updates.toInstall) {
            // Ya aceptó actualizar: Android pide la confirmación final.
            updates.installerOpened()
            installer.install(entry)
            return
        }
        if (Installer.isApk(entry)) {
            MaterialAlertDialogBuilder(this)
                .setTitle(entry.name)
                .setMessage(R.string.install_question)
                .setPositiveButton(R.string.install) { _, _ -> installer.install(entry) }
                .setNegativeButton(R.string.not_now, null)
                .show()
            return
        }
        Snackbar.make(webContainer, getString(R.string.download_complete, entry.name), 10_000)
            .setAnchorView(R.id.bottomBar)
            .setBackgroundTint(ContextCompat.getColor(this, R.color.surface2))
            .setTextColor(ContextCompat.getColor(this, R.color.text))
            .setActionTextColor(ContextCompat.getColor(this, R.color.accent))
            .setAction(R.string.open) { downloads.open(entry) }
            .show()
    }

    // endregion

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(urlBar.windowToken, 0)
    }

    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()

    private fun toastText(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onPause() {
        super.onPause()
        if (currentTab !== mediaTab) currentTab?.webView?.onPause()
        CookieManager.getInstance().flush()
        saveSession()
    }

    override fun onResume() {
        super.onResume()
        currentTab?.webView?.onResume()
        tabs.forEach {
            it.webView.settings.javaScriptCanOpenWindowsAutomatically = !prefs.blockPopups
            it.webView.settings.setSupportMultipleWindows(!prefs.blockPopups)
        }
        applyPrefsChanges()
        if (updates.isDue()) checkUpdates(asked = false)
        installer.resume()
        finishedDownload?.let {
            finishedDownload = null
            offerToOpen(it)
        }
        resumeUpdate()
    }

    private fun applyPrefsChanges() {
        val changed = appliedJs != null && (appliedJs != prefs.javascript ||
            appliedDark != prefs.forceDark || appliedThirdParty != prefs.blockThirdPartyCookies ||
            appliedAds != prefs.blockAds)
        appliedJs = prefs.javascript
        appliedDark = prefs.forceDark
        appliedThirdParty = prefs.blockThirdPartyCookies
        appliedAds = prefs.blockAds
        if (!changed) return
        tabs.forEach { tab ->
            tab.webView.settings.javaScriptEnabled = prefs.javascript
            applyDarkMode(tab.webView.settings)
            applyAdBlocking(tab, tab.webView)
            CookieManager.getInstance()
                .setAcceptThirdPartyCookies(tab.webView, !prefs.blockThirdPartyCookies)
            if (!tab.isHome && !tab.pending) tab.webView.reload()
        }
        currentTab?.let { if (it.isHome) loadHome(it) }
    }

    override fun onDestroy() {
        unregisterReceiver(downloadReceiver)
        stopMedia()
        PlaybackService.controller = null
        if (prefs.clearOnExit) {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            tabs.forEach { it.webView.clearCache(true) }
        }
        tabs.forEach { it.pageNumber++ }
        pageTranslator.close()
        val hadIncognito = tabs.any { it.incognito }
        tabs.forEach { it.webView.destroy() }
        if (hadIncognito) clearIncognitoData()
        tabs.clear()
        super.onDestroy()
    }

    companion object {
        private const val SHOT_WIDTH = 360
        private const val INCOGNITO_PROFILE = "incognito"
        private val YOUTUBE_ORIGINS = setOf("https://youtube.com", "https://*.youtube.com")
        private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")

        private fun isYouTube(url: String): Boolean {
            val host = Uri.parse(url).host ?: return false
            return host == "youtube.com" || host.endsWith(".youtube.com")
        }

        const val ACTION_UPDATE = "com.obscura.browser.UPDATE"

        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/122.0.0.0 Safari/537.36"
    }
}
