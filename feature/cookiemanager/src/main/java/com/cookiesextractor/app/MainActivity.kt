package com.cookiesextractor.app

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import com.cookiesextractor.core.platform.PrefsNames
import com.cookiesextractor.core.platform.WebViewProfileNames
import com.cookiesextractor.feature.cookiemanager.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton
import java.util.ArrayDeque
import java.util.UUID

/**
 * FlowX Connector:
 * - Isolated per-profile WebView sessions for X (and any website).
 * - Add, rename, switch, delete, export cookies, and clear individual profiles.
 * - One-click "Link to FlowX" button opening Odoo app-connect in the default browser.
 * - English / Arabic (RTL) localization switcher.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var urlField: EditText
    private lateinit var webViewHost: FrameLayout
    private lateinit var unsupportedPanel: View
    private lateinit var profileButton: MaterialButton
    private lateinit var shareFab: FloatingActionButton
    private lateinit var linkXFab: MaterialButton
    private lateinit var webView: WebView
    private var webViewAlive = false

    private val profilesRepo by lazy { BrowserProfilesRepository(this) }
    private var profileState: BrowserProfileState? = null
    private var profilesSupported = true

    private val openDialogs = ArrayDeque<Dialog>()
    private var syncedUrl: String? = null

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (::webView.isInitialized && webViewAlive && webView.canGoBack()) {
                webView.goBack()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        applySavedLocale()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val rootContainer: View = findViewById(R.id.root_container)
        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { view, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime(),
            )
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            WindowInsetsCompat.CONSUMED
        }

        urlField = findViewById(R.id.url_field)
        val goButton: Button = findViewById(R.id.go_button)
        profileButton = findViewById(R.id.profile_btn)
        val langButton: Button = findViewById(R.id.lang_btn)
        val clearSessionButton: ImageButton = findViewById(R.id.clear_session_btn)
        webViewHost = findViewById(R.id.webview_host)
        unsupportedPanel = findViewById(R.id.unsupported_profiles)
        shareFab = findViewById(R.id.share_fab)
        linkXFab = findViewById(R.id.link_x_fab)

        profileButton.setOnClickListener { showProfileManager() }
        langButton.setOnClickListener { showLanguagePicker() }
        clearSessionButton.setOnClickListener { confirmClearSession() }
        goButton.setOnClickListener { loadUrlFromField() }
        urlField.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                loadUrlFromField()
                true
            } else {
                false
            }
        }
        shareFab.setOnClickListener { onExportCookies() }
        linkXFab.setOnClickListener { onLinkXClicked() }

        onBackPressedDispatcher.addCallback(this, backCallback)

        profilesSupported = BrowserProfileGate.isSupported()
        if (!profilesSupported) {
            applyUnsupportedBrowser()
            return
        }

        val loadedState = profilesRepo.load()
        profileState = loadedState
        flushPendingEngineDeletes()
        updateProfileButton()

        val selected = profileState?.selected()
        if (selected != null) {
            attachBoundWebView(selected.engineName, restoreState = savedInstanceState)
        }

        if (savedInstanceState == null && ::webView.isInitialized && webView.url.isNullOrEmpty()) {
            val initial = profileState?.selected()?.lastUrl ?: getString(R.string.default_url)
            urlField.setText(initial)
            syncedUrl = initial
            commitUrl(initial)
        }
    }

    override fun onPause() {
        persistSelectedUrl()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::webView.isInitialized && webViewAlive) {
            webView.saveState(outState)
        }
    }

    override fun onDestroy() {
        openDialogs.toList().forEach { it.dismiss() }
        destroyBoundWebView()
        super.onDestroy()
    }

    private fun configureWebView() {
        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)
        }
        webView.webViewClient = InAppWebViewClient()
        webView.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message,
            ): Boolean {
                val hit = WebView(view.context)
                var hitDone = false
                hit.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                        if (!hitDone) {
                            hitDone = true
                            val url = request.url.toString()
                            if (URLUtil.isNetworkUrl(url)) {
                                view.loadUrl(url)
                            } else {
                                Toast.makeText(
                                    this@MainActivity,
                                    R.string.toast_scheme_not_loadable,
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                            view.post { hit.destroy() }
                        }
                        return true
                    }
                }
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                transport.webView = hit
                resultMsg.sendToTarget()
                return true
            }
        }

        val cm = currentCookieManager()
        cm?.setAcceptCookie(true)
        cm?.setAcceptThirdPartyCookies(webView, true)
    }

    private inner class InAppWebViewClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            val target = request.url.toString()
            if (URLUtil.isNetworkUrl(target)) {
                return false
            }
            Toast.makeText(this@MainActivity, R.string.toast_scheme_not_loadable, Toast.LENGTH_SHORT).show()
            return true
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            val canGoBack = view.canGoBack()
            if (backCallback.isEnabled != canGoBack) backCallback.isEnabled = canGoBack
            super.doUpdateVisitedHistory(view, url, isReload)
        }

        override fun onPageFinished(view: WebView, url: String) {
            super.onPageFinished(view, url)
            backCallback.isEnabled = view.canGoBack()
            val fieldText = urlField.text.toString()
            if (fieldText.isEmpty() || fieldText == syncedUrl) {
                urlField.setText(url)
                syncedUrl = url
            }
            persistSelectedUrl()
        }
    }

    private fun loadUrlFromField() {
        if (!::webView.isInitialized || !webViewAlive) return
        val raw = urlField.text.toString().trim()
        if (raw.isEmpty()) return
        val normalized = normalizeUrl(raw)
        if (!URLUtil.isNetworkUrl(normalized)) {
            Toast.makeText(this, R.string.toast_scheme_not_loadable, Toast.LENGTH_SHORT).show()
            return
        }
        urlField.setText(normalized)
        syncedUrl = normalized
        commitUrl(normalized)
    }

    private fun normalizeUrl(raw: String): String =
        if (raw.contains("://")) raw else "https://$raw"

    private fun commitUrl(url: String) {
        if (!::webView.isInitialized || !webViewAlive) return
        webView.loadUrl(url)
    }

    // --- Active Profile Cookie Export ---

    private fun onExportCookies() {
        val loadedUrl = if (::webView.isInitialized && webViewAlive) webView.url else null
        val cm = currentCookieManager()
        val reader = cm?.let { manager -> ProfileCookieReader { url -> manager.getCookie(url) } }
        val payload = reader?.structured(loadedUrl, extraUrlsFor(loadedUrl))
        if (payload.isNullOrBlank()) {
            Toast.makeText(this, R.string.toast_no_cookies, Toast.LENGTH_SHORT).show()
            return
        }
        val text = getString(R.string.export_cookies_preamble, payload)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, getString(R.string.export_cookies_chooser_title)))
    }

    private fun extraUrlsFor(loadedUrl: String?): List<String> {
        val host = loadedUrl?.let { CookieCollector.hostFromUrl(it) }
        return if (host == "x.com" || host?.endsWith(".x.com") == true ||
            host == "twitter.com" || host?.endsWith(".twitter.com") == true
        ) {
            listOf("https://x.com", "https://twitter.com")
        } else {
            emptyList()
        }
    }

    // --- Active Profile Clear Session (isolated to current profile only) ---

    private fun confirmClearSession() {
        if (!profilesSupported) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.clear_session_title)
            .setMessage(R.string.clear_session_message)
            .setPositiveButton(R.string.clear_session_confirm) { _, _ -> clearSessionAndReload() }
            .setNegativeButton(R.string.clear_session_cancel, null)
            .create()
            .also { showTracked(it) }
    }

    private fun clearSessionAndReload() {
        if (!::webView.isInitialized || !webViewAlive) return
        val url = webView.url?.takeIf { URLUtil.isNetworkUrl(it) }
        webView.clearCache(true)
        webView.clearHistory()
        webView.clearFormData()
        webView.evaluateJavascript("try{localStorage.clear();sessionStorage.clear();}catch(e){}", null)
        val cm = currentCookieManager()
        if (cm == null) {
            Toast.makeText(this, R.string.toast_session_cleared, Toast.LENGTH_SHORT).show()
            return
        }
        cm.removeAllCookies {
            cm.flush()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                Toast.makeText(this, R.string.toast_session_cleared, Toast.LENGTH_SHORT).show()
                if (url != null && webView.url == url) {
                    commitUrl(url)
                }
            }
        }
    }

    // --- In-App Odoo Account Linking (Stage 2c: POST /x_account/api/link) ---
    // Token split (verified against /root/odooo x_account_xactions/controllers/main.py):
    // - HTTP Cookie header: "odoo_19" profile's session_id (authenticates the caller).
    // - JSON request body:  Cookie Manager active profile's auth_token/ct0 (account being linked).
    private fun onLinkXClicked() {
        if (USE_LEGACY_EXTERNAL_BROWSER_HANDOFF) {
            onLinkXClickedLegacyExternalBrowser()
            return
        }

        val tokens = currentXSessionTokens()
        if (tokens == null) {
            Toast.makeText(this, R.string.link_x_login_first, Toast.LENGTH_LONG).show()
            val host = if (::webView.isInitialized && webViewAlive) {
                webView.url?.let { CookieCollector.hostFromUrl(it) }
            } else {
                null
            }
            if (host != "x.com" && host != "twitter.com") {
                commitUrl("https://x.com/i/flow/login")
            }
            return
        }

        val odooSessionHeader = currentOdooSessionCookieHeader()
        if (odooSessionHeader == null) {
            Toast.makeText(this, R.string.link_x_odoo_login_first, Toast.LENGTH_LONG).show()
            return
        }

        val xCookiePayload = buildString {
            append("auth_token=").append(tokens.authToken)
            tokens.ct0?.let { append("; ct0=").append(it) }
        }

        linkXFab.isEnabled = false
        Toast.makeText(this, R.string.link_x_linking, Toast.LENGTH_SHORT).show()
        Thread {
            val result = FlowXClient.linkAccount(
                serverUrl = FlowXClient.DEFAULT_SERVER_URL,
                token = odooSessionHeader,
                sessionCookie = xCookiePayload,
            )
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                linkXFab.isEnabled = true
                when (result) {
                    is FlowXClient.Result.Ok -> {
                        Toast.makeText(
                            this,
                            getString(R.string.link_x_success_fmt, result.value.username),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    is FlowXClient.Result.Err -> {
                        val msg = if (result.unauthorized) {
                            getString(R.string.link_x_odoo_login_first)
                        } else {
                            getString(R.string.link_x_failed_fmt, result.message)
                        }
                        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }.start()
    }

    /**
     * Reads strictly the "odoo_19" WebView profile's `session_id` cookie.
     * Never reads cookies from Cookie Manager's own profiles ("Default" / "cm_primary" / "ce_*").
     */
    private fun currentOdooSessionCookieHeader(): String? {
        if (!profilesSupported) return null
        return try {
            val odooCookies = ProfileStore.getInstance()
                .getOrCreateProfile(WebViewProfileNames.ODOO_19)
                .cookieManager
                .getCookie(FlowXClient.DEFAULT_SERVER_URL)
            FlowXClient.extractOdooSessionCookieHeader(odooCookies)
        } catch (_: UnsupportedOperationException) {
            null
        }
    }

    /**
     * Legacy external-browser URL-query handoff kept unwired until the new
     * in-app HTTPS POST path is verified on a real device.
     */
    private fun onLinkXClickedLegacyExternalBrowser() {
        val tokens = currentXSessionTokens()
        if (tokens == null) {
            Toast.makeText(this, R.string.link_x_login_first, Toast.LENGTH_LONG).show()
            val host = if (::webView.isInitialized && webViewAlive) {
                webView.url?.let { CookieCollector.hostFromUrl(it) }
            } else {
                null
            }
            if (host != "x.com" && host != "twitter.com") {
                commitUrl("https://x.com/i/flow/login")
            }
            return
        }

        val connectUrl = FlowXClient.buildAppConnectUrl(
            serverUrl = FlowXClient.DEFAULT_SERVER_URL,
            authToken = tokens.authToken,
            ct0 = tokens.ct0,
            profileName = profileState?.selected()?.displayName,
        )
        if (connectUrl == null) {
            Toast.makeText(this, R.string.flowx_https_required, Toast.LENGTH_SHORT).show()
            return
        }

        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(connectUrl)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.toast_scheme_not_loadable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun currentXSessionTokens(): FlowXClient.XSessionTokens? {
        val cm = currentCookieManager() ?: return null
        val currentUrl = if (::webView.isInitialized && webViewAlive) webView.url else null
        val currentHost = currentUrl?.let { CookieCollector.hostFromUrl(it) }
        val currentIsX = currentHost == "x.com" || currentHost?.endsWith(".x.com") == true ||
            currentHost == "twitter.com" || currentHost?.endsWith(".twitter.com") == true
        return FlowXClient.extractXSessionTokens(
            listOf(
                cm.getCookie("https://x.com"),
                cm.getCookie("https://twitter.com"),
                if (currentIsX) cm.getCookie(currentUrl) else null,
            ),
        )
    }

    // --- Language Switcher (EN / AR only, with RTL support) ---

    private fun cmPrefs() = getSharedPreferences(PrefsNames.COOKIE_MANAGER_SETTINGS, MODE_PRIVATE)

    private fun applySavedLocale() {
        val saved = cmPrefs().getString(PREF_APP_LANG, null)
        if (!saved.isNullOrEmpty() && AppCompatDelegate.getApplicationLocales().isEmpty) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(saved))
        }
    }

    private fun showLanguagePicker() {
        val options = listOf(
            getString(R.string.lang_system) to "",
            "English" to "en",
            "العربية" to "ar",
        )
        val current = cmPrefs().getString(PREF_APP_LANG, "") ?: ""
        val labels = options.map { (label, tag) ->
            if (tag == current) "✓ $label" else label
        }.toTypedArray()
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.lang_dialog_title)
            .setItems(labels) { _, which ->
                val tag = options[which].second
                cmPrefs().edit().putString(PREF_APP_LANG, tag).apply()
                AppCompatDelegate.setApplicationLocales(
                    if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList()
                    else LocaleListCompat.forLanguageTags(tag),
                )
            }
            .create()
        showTracked(dialog)
    }

    // --- Isolated Browser Profiles ---

    private fun applyUnsupportedBrowser() {
        unsupportedPanel.visibility = View.VISIBLE
        profileButton.visibility = View.GONE
        shareFab.isEnabled = false
        linkXFab.isEnabled = false
        urlField.isEnabled = false
        findViewById<Button>(R.id.go_button).isEnabled = false
        findViewById<ImageButton>(R.id.clear_session_btn).isEnabled = false
    }

    private fun updateProfileButton() {
        val name = profileState?.selected()?.displayName ?: getString(R.string.profiles_menu)
        profileButton.text = name
    }

    private fun currentCookieManager(): CookieManager? {
        if (!profilesSupported || !::webView.isInitialized || !webViewAlive) return null
        return WebViewCompat.getProfile(webView).cookieManager
    }

    private fun attachBoundWebView(engineName: String, restoreState: Bundle? = null) {
        destroyBoundWebView()
        val wv = WebView(this)
        WebViewCompat.setProfile(wv, engineName)
        webView = wv
        webViewAlive = true
        webViewHost.addView(
            wv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        configureWebView()
        if (restoreState != null) {
            wv.restoreState(restoreState)
            backCallback.isEnabled = wv.canGoBack()
        }
    }

    private fun destroyBoundWebView() {
        if (!::webView.isInitialized || !webViewAlive) return
        persistSelectedUrl()
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
        webViewAlive = false
    }

    private fun persistSelectedUrl() {
        val state = profileState ?: return
        if (!::webView.isInitialized || !webViewAlive) return
        val url = webView.url?.takeIf { URLUtil.isNetworkUrl(it) }
        val next = BrowserProfiles.saveLastUrl(state, url)
        profileState = next
        profilesRepo.save(next)
    }

    private fun flushPendingEngineDeletes() {
        val state = profileState ?: return
        if (state.pendingDeletes.isEmpty()) return
        var next = state
        val store = try {
            ProfileStore.getInstance()
        } catch (_: UnsupportedOperationException) {
            return
        }
        for (name in state.pendingDeletes) {
            try {
                store.deleteProfile(name)
                next = BrowserProfiles.clearPendingDelete(next, name)
            } catch (_: IllegalStateException) {
                // still loaded in this process; retry on the next cold start
            } catch (_: IllegalArgumentException) {
                next = BrowserProfiles.clearPendingDelete(next, name)
            }
        }
        if (next != state) {
            profileState = next
            profilesRepo.save(next)
        }
    }

    private fun showProfileManager() {
        if (!profilesSupported) {
            Toast.makeText(this, R.string.toast_profiles_unsupported, Toast.LENGTH_LONG).show()
            return
        }
        val state = profileState ?: return
        val selected = state.selected()
        val canDeleteSelected = selected != null &&
            !BrowserProfiles.isProtectedEngine(selected.engineName) &&
            state.profiles.size > 1
        val items = mutableListOf<Pair<String, () -> Unit>>()
        for (profile in state.profiles) {
            val mark = if (profile.id == state.selectedId) "✓ " else ""
            items.add((mark + profile.displayName) to { switchToProfile(profile.id) })
        }
        items.add(getString(R.string.profiles_create) to { showCreateProfile() })
        if (selected != null) {
            items.add(getString(R.string.profiles_rename_current) to { showRenameProfile(selected) })
            items.add(getString(R.string.profiles_export) to { onExportCookies() })
            items.add(getString(R.string.profiles_clear) to { confirmClearSession() })
        }
        if (canDeleteSelected) {
            items.add(getString(R.string.profiles_delete_current) to { confirmDeleteProfile(selected) })
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.profiles_title)
            .setItems(items.map { it.first }.toTypedArray()) { _, which ->
                items[which].second()
            }
            .create()
        dialog.listView.setOnItemLongClickListener { _, _, position, _ ->
            if (position < state.profiles.size) {
                dialog.dismiss()
                showProfileActions(state.profiles[position])
                true
            } else {
                false
            }
        }
        showTracked(dialog)
    }

    private fun showProfileActions(profile: BrowserProfile) {
        val isSelected = profile.id == profileState?.selectedId
        val actions = mutableListOf(
            getString(R.string.profiles_switch) to { switchToProfile(profile.id) },
            getString(R.string.profiles_rename) to { showRenameProfile(profile) },
        )
        if (isSelected) {
            actions.add(getString(R.string.profiles_export) to { onExportCookies() })
            actions.add(getString(R.string.profiles_clear) to { confirmClearSession() })
        }
        val canDelete = !BrowserProfiles.isProtectedEngine(profile.engineName) &&
            (profileState?.profiles?.size ?: 0) > 1
        if (canDelete) {
            actions.add(getString(R.string.profiles_delete) to { confirmDeleteProfile(profile) })
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(profile.displayName)
            .setItems(actions.map { it.first }.toTypedArray()) { _, which ->
                actions[which].second()
            }
            .create()
        showTracked(dialog)
    }

    private fun showCreateProfile() {
        val input = profileNameField(BrowserProfiles.suggestedName(profileState ?: return))
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.profiles_create_title)
            .setView(paddedProfileField(input))
            .setPositiveButton(R.string.profiles_create) { _, _ ->
                val id = UUID.randomUUID().toString()
                when (val outcome = BrowserProfiles.create(
                    profileState ?: return@setPositiveButton,
                    input.text.toString(),
                    id,
                    BrowserProfiles.engineNameFor(id),
                    System.currentTimeMillis(),
                )) {
                    is BrowserProfileOutcome.Ok -> {
                        profileState = outcome.state
                        profilesRepo.save(outcome.state)
                        Toast.makeText(this, R.string.toast_profile_created, Toast.LENGTH_SHORT).show()
                        switchToProfile(id)
                    }
                    is BrowserProfileOutcome.Err -> toastProfileError(outcome.error)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        showTracked(dialog)
    }

    private fun showRenameProfile(profile: BrowserProfile) {
        val input = profileNameField(profile.displayName)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.profiles_rename_title)
            .setView(paddedProfileField(input))
            .setPositiveButton(R.string.profiles_rename) { _, _ ->
                when (val outcome = BrowserProfiles.rename(
                    profileState ?: return@setPositiveButton,
                    profile.id,
                    input.text.toString(),
                )) {
                    is BrowserProfileOutcome.Ok -> {
                        profileState = outcome.state
                        profilesRepo.save(outcome.state)
                        updateProfileButton()
                        Toast.makeText(this, R.string.toast_profile_renamed, Toast.LENGTH_SHORT).show()
                    }
                    is BrowserProfileOutcome.Err -> toastProfileError(outcome.error)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        showTracked(dialog)
    }

    private fun confirmDeleteProfile(profile: BrowserProfile) {
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.profiles_delete_title)
            .setMessage(R.string.profiles_delete_message)
            .setPositiveButton(R.string.profiles_delete_confirm) { _, _ -> deleteProfile(profile) }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        showTracked(dialog)
    }

    private fun deleteProfile(profile: BrowserProfile) {
        val state = profileState ?: return
        if (profile.id == state.selectedId) {
            val other = state.profiles.firstOrNull { it.id != profile.id } ?: return
            switchToProfile(other.id)
        }
        when (val outcome = BrowserProfiles.delete(profileState ?: return, profile.id)) {
            is BrowserProfileOutcome.Err -> toastProfileError(outcome.error)
            is BrowserProfileOutcome.Ok -> {
                profileState = outcome.state
                profilesRepo.save(outcome.state)
                flushPendingEngineDeletes()
                updateProfileButton()
                Toast.makeText(this, R.string.toast_profile_deleted, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun switchToProfile(id: String) {
        val state = profileState ?: return
        if (id == state.selectedId && ::webView.isInitialized && webViewAlive) return
        val previousUrl = if (::webView.isInitialized && webViewAlive) {
            webView.url?.takeIf { URLUtil.isNetworkUrl(it) }
        } else {
            null
        }
        when (val outcome = BrowserProfiles.select(state, id, previousUrl)) {
            is BrowserProfileOutcome.Err -> toastProfileError(outcome.error)
            is BrowserProfileOutcome.Ok -> {
                profileState = outcome.state
                profilesRepo.save(outcome.state)
                val dest = outcome.state.selected() ?: return
                attachBoundWebView(dest.engineName)
                val destUrl = dest.lastUrl ?: getString(R.string.default_url)
                urlField.setText(destUrl)
                syncedUrl = destUrl
                commitUrl(destUrl)
                updateProfileButton()
                Toast.makeText(
                    this,
                    getString(R.string.toast_profile_switched_fmt, dest.displayName),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    private fun toastProfileError(error: BrowserProfileError) {
        val res = when (error) {
            BrowserProfileError.BLANK_NAME -> R.string.profiles_error_blank
            BrowserProfileError.DUPLICATE_NAME -> R.string.profiles_error_duplicate
            BrowserProfileError.NOT_FOUND -> R.string.profiles_error_missing
            BrowserProfileError.LAST_PROFILE -> R.string.profiles_error_last
            BrowserProfileError.DEFAULT_ENGINE -> R.string.profiles_error_default
        }
        Toast.makeText(this, res, Toast.LENGTH_SHORT).show()
    }

    private fun profileNameField(initial: String): EditText = EditText(this).apply {
        setText(initial)
        setSelection(initial.length)
        hint = getString(R.string.profiles_name_hint)
        setSingleLine()
    }

    private fun paddedProfileField(field: EditText): FrameLayout {
        val pad = (20 * resources.displayMetrics.density).toInt()
        return FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(field)
        }
    }

    private fun showTracked(dialog: Dialog) {
        dialog.setOnDismissListener { openDialogs.remove(dialog) }
        openDialogs.addLast(dialog)
        dialog.show()
    }

    private companion object {
        const val PREF_APP_LANG = "app_lang"
        const val USE_LEGACY_EXTERNAL_BROWSER_HANDOFF = false
    }
}
