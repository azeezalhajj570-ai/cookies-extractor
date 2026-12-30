package com.cookiesextractor.feature.odoo

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.cookiesextractor.core.platform.WebViewProfileNames
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File

/**
 * Odoo 19 WebView client running strictly inside its own isolated Chromium profile
 * ([WebViewProfileNames.ODOO_19]), completely separate from Cookie Manager's
 * `"Default"` and `"cm_primary"` profiles.
 *
 * Security & constraints:
 * - Fails closed if `WebViewFeature.MULTI_PROFILE` is unsupported.
 * - Never overrides `onReceivedSslError` to proceed (default cancels bad TLS certs).
 * - Never registers an unrestricted `addJavascriptInterface` bridge.
 * - Never stores Odoo passwords or API keys; relies strictly on WebView session cookies.
 * - Routes SSO / OAuth flows to Chrome Custom Tabs instead of embedding IdP logins.
 *
 * Known platform flags (documented early, not silently worked around):
 * - `blob:` downloads: Android `DownloadManager` cannot fetch `blob:` URLs directly;
 *   user receives a clear notice.
 * - Inline PDF viewing: Android WebView does not render PDFs natively; PDF URLs trigger
 *   download via `DownloadManager` or external viewer.
 * - WebSocket / long-polling: Odoo 19 bus/discuss connections pause when Android Doze or
 *   backgrounding suspends WebView timers/network; reloading on resume restores state if needed.
 * - SSO redirects: The Odoo server's SSO provider must allow Custom Tabs redirect URI
 *   [OdooConfig.SSO_CALLBACK_URI] (`flowxodoo://sso/callback`) and return `session_id`
 *   only when explicitly configured on the server side.
 */
class OdooWebViewActivity : AppCompatActivity() {

    private lateinit var webViewHost: FrameLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var unsupportedText: View
    private lateinit var ssoButton: MaterialButton
    private lateinit var reloadButton: ImageButton
    private lateinit var clearSessionButton: ImageButton
    private lateinit var webView: WebView
    private var webViewAlive = false
    private var profilesSupported = false

    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var pendingCameraPhotoUri: Uri? = null

    private val serverUrl: String
        get() = OdooConfig.normalizeHttpsServerUrl(
            intent.getStringExtra(EXTRA_SERVER_URL) ?: OdooConfig.DEFAULT_SERVER_URL,
        ) ?: OdooConfig.DEFAULT_SERVER_URL

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = fileChooserCallback ?: return@registerForActivityResult
            fileChooserCallback = null
            val uris = mutableListOf<Uri>()
            if (result.resultCode == RESULT_OK) {
                val data = result.data
                when {
                    data?.clipData != null -> {
                        for (i in 0 until data.clipData!!.itemCount) {
                            data.clipData!!.getItemAt(i).uri?.let { uris.add(it) }
                        }
                    }
                    data?.data != null -> uris.add(data.data!!)
                    pendingCameraPhotoUri != null -> uris.add(pendingCameraPhotoUri!!)
                }
            }
            pendingCameraPhotoUri = null
            callback.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
        }

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (::webView.isInitialized && webViewAlive && webView.canGoBack()) {
                webView.goBack()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_odoo_webview)

        val root: View = findViewById(R.id.odoo_root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime(),
            )
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            WindowInsetsCompat.CONSUMED
        }

        webViewHost = findViewById(R.id.odoo_webview_host)
        progressBar = findViewById(R.id.odoo_progress)
        unsupportedText = findViewById(R.id.odoo_unsupported_text)
        ssoButton = findViewById(R.id.odoo_sso_btn)
        reloadButton = findViewById(R.id.odoo_reload_btn)
        clearSessionButton = findViewById(R.id.odoo_clear_session_btn)

        ssoButton.setOnClickListener { openSsoInCustomTab("$serverUrl/web/login?${OdooConfig.SSO_MOBILE_QUERY_PARAM}") }
        reloadButton.setOnClickListener {
            if (::webView.isInitialized && webViewAlive) webView.reload()
        }
        clearSessionButton.setOnClickListener { confirmClearOdooSession() }

        onBackPressedDispatcher.addCallback(this, backCallback)

        profilesSupported = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        if (!profilesSupported) {
            unsupportedText.visibility = View.VISIBLE
            ssoButton.isEnabled = false
            reloadButton.isEnabled = false
            clearSessionButton.isEnabled = false
            return
        }

        attachIsolatedOdooWebView(savedInstanceState)

        // Handle SSO callback if launched directly via deep link
        if (!handleSsoCallbackIntent(intent)) {
            if (savedInstanceState == null && webView.url.isNullOrEmpty()) {
                webView.loadUrl(serverUrl)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (profilesSupported && ::webView.isInitialized && webViewAlive) {
            handleSsoCallbackIntent(intent)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::webView.isInitialized && webViewAlive) {
            webView.saveState(outState)
        }
    }

    override fun onDestroy() {
        fileChooserCallback?.onReceiveValue(null)
        fileChooserCallback = null
        if (::webView.isInitialized && webViewAlive) {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.destroy()
            webViewAlive = false
        }
        super.onDestroy()
    }

    private fun attachIsolatedOdooWebView(savedInstanceState: Bundle?) {
        val wv = WebView(this)
        // Strictly bind to "odoo_19" — never "Default" or "cm_primary".
        WebViewCompat.setProfile(wv, WebViewProfileNames.ODOO_19)
        webView = wv
        webViewAlive = true
        webViewHost.addView(
            wv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        with(wv.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(false)
        }

        // Scope cookie settings strictly to the "odoo_19" profile jar.
        val cm = currentOdooCookieManager()
        cm?.setAcceptCookie(true)
        cm?.setAcceptThirdPartyCookies(wv, false)

        wv.webViewClient = OdooWebViewClient()
        wv.webChromeClient = OdooWebChromeClient()
        wv.setDownloadListener(OdooDownloadListener())

        if (savedInstanceState != null) {
            wv.restoreState(savedInstanceState)
            backCallback.isEnabled = wv.canGoBack()
        }
    }

    private fun currentOdooCookieManager(): CookieManager? {
        if (!profilesSupported || !::webView.isInitialized || !webViewAlive) return null
        return WebViewCompat.getProfile(webView).cookieManager
    }

    private fun openSsoInCustomTab(url: String) {
        if (!URLUtil.isNetworkUrl(url)) return
        try {
            CustomTabsIntent.Builder().build().launchUrl(this, Uri.parse(url))
            Toast.makeText(this, R.string.odoo_sso_opened, Toast.LENGTH_SHORT).show()
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.odoo_scheme_blocked, Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleSsoCallbackIntent(intent: Intent?): Boolean {
        val data = intent?.dataString ?: return false
        if (!OdooSessionCookieHandoff.isValidCallback(data)) return false
        val cm = currentOdooCookieManager() ?: run {
            Toast.makeText(this, R.string.odoo_sso_callback_no_session, Toast.LENGTH_LONG).show()
            return true
        }

        val code = OdooSessionCookieHandoff.extractCode(data)
        if (code != null) {
            Thread {
                val exchangedSid = OdooSessionCookieHandoff.exchangeCodeForSessionId(serverUrl, code)
                runOnUiThread {
                    if (isFinishing || isDestroyed || !webViewAlive) return@runOnUiThread
                    if (exchangedSid == null) {
                        Toast.makeText(this, R.string.odoo_sso_callback_no_session, Toast.LENGTH_LONG).show()
                        return@runOnUiThread
                    }
                    injectOdooSessionCookie(cm, exchangedSid)
                }
            }.start()
            return true
        }

        Toast.makeText(this, R.string.odoo_sso_callback_no_session, Toast.LENGTH_LONG).show()
        return true
    }

    private fun injectOdooSessionCookie(cm: CookieManager, sessionId: String) {
        val cookieHeader = OdooSessionCookieHandoff.buildSessionCookieHeader(sessionId) ?: return
        // Inject strictly into the isolated "odoo_19" profile cookie jar for the Odoo host.
        cm.setCookie(serverUrl, cookieHeader) {
            cm.flush()
            runOnUiThread {
                if (isFinishing || isDestroyed || !webViewAlive) return@runOnUiThread
                Toast.makeText(this, R.string.odoo_sso_callback_ok, Toast.LENGTH_SHORT).show()
                webView.loadUrl(serverUrl)
            }
        }
    }

    private fun confirmClearOdooSession() {
        if (!profilesSupported) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.odoo_clear_session_title)
            .setMessage(R.string.odoo_clear_session_message)
            .setPositiveButton(R.string.odoo_clear_session_confirm) { _, _ -> clearOdooSession() }
            .setNegativeButton(R.string.odoo_clear_session_cancel, null)
            .show()
    }

    /**
     * Clears cookies/cache/history/DOM storage strictly for the isolated "odoo_19" profile.
     * Never touches Cookie Manager's "Default", "cm_primary", or "ce_<uuid>" profiles.
     */
    private fun clearOdooSession() {
        if (!::webView.isInitialized || !webViewAlive) return
        webView.clearCache(true)
        webView.clearHistory()
        webView.clearFormData()
        webView.evaluateJavascript("try{localStorage.clear();sessionStorage.clear();}catch(e){}", null)
        val cm = currentOdooCookieManager() ?: return
        cm.removeAllCookies {
            cm.flush()
            runOnUiThread {
                if (isFinishing || isDestroyed || !webViewAlive) return@runOnUiThread
                Toast.makeText(this, R.string.odoo_session_cleared, Toast.LENGTH_SHORT).show()
                webView.loadUrl(serverUrl)
            }
        }
    }

    private inner class OdooWebViewClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            val target = request.url.toString()
            return when (OdooSsoRouter.classify(target, serverUrl)) {
                OdooSsoRouter.Action.LOAD_IN_WEBVIEW -> false
                OdooSsoRouter.Action.OPEN_CUSTOM_TAB_SSO -> {
                    openSsoInCustomTab(target)
                    true
                }
                OdooSsoRouter.Action.OPEN_EXTERNAL_DOWNLOAD -> {
                    Toast.makeText(
                        this@OdooWebViewActivity,
                        R.string.odoo_blob_download_unsupported,
                        Toast.LENGTH_LONG,
                    ).show()
                    true
                }
                OdooSsoRouter.Action.BLOCK -> {
                    Toast.makeText(
                        this@OdooWebViewActivity,
                        R.string.odoo_scheme_blocked,
                        Toast.LENGTH_SHORT,
                    ).show()
                    true
                }
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            backCallback.isEnabled = view.canGoBack()
            super.doUpdateVisitedHistory(view, url, isReload)
        }

        override fun onPageFinished(view: WebView, url: String) {
            super.onPageFinished(view, url)
            backCallback.isEnabled = view.canGoBack()
        }
    }

    private inner class OdooWebChromeClient : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            progressBar.progress = newProgress
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams,
        ): Boolean {
            fileChooserCallback?.onReceiveValue(null)
            fileChooserCallback = filePathCallback

            val captureIntent = createCameraCaptureIntent()
            val contentIntent = try {
                fileChooserParams.createIntent()
            } catch (_: Exception) {
                Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
            }

            val chooserIntent = if (captureIntent != null) {
                Intent(Intent.ACTION_CHOOSER).apply {
                    putExtra(Intent.EXTRA_INTENT, contentIntent)
                    putExtra(Intent.EXTRA_TITLE, getString(R.string.odoo_camera_chooser_title))
                    putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(captureIntent))
                }
            } else {
                contentIntent
            }

            return try {
                fileChooserLauncher.launch(chooserIntent)
                true
            } catch (_: ActivityNotFoundException) {
                fileChooserCallback = null
                pendingCameraPhotoUri = null
                false
            }
        }
    }

    private fun createCameraCaptureIntent(): Intent? {
        return try {
            val dir = File(cacheDir, "odoo_camera").apply { mkdirs() }
            val photoFile = File.createTempFile("capture_", ".jpg", dir)
            val uri = FileProvider.getUriForFile(
                this,
                "${packageName}.odoo.fileprovider",
                photoFile,
            )
            pendingCameraPhotoUri = uri
            Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, uri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } catch (_: Exception) {
            pendingCameraPhotoUri = null
            null
        }
    }

    private inner class OdooDownloadListener : DownloadListener {
        override fun onDownloadStart(
            url: String,
            userAgent: String,
            contentDisposition: String,
            mimetype: String,
            contentLength: Long,
        ) {
            // Early flag: blob: links cannot be passed to Android DownloadManager.
            if (url.startsWith("blob:", ignoreCase = true)) {
                Toast.makeText(
                    this@OdooWebViewActivity,
                    R.string.odoo_blob_download_unsupported,
                    Toast.LENGTH_LONG,
                ).show()
                return
            }
            if (!URLUtil.isNetworkUrl(url)) {
                Toast.makeText(
                    this@OdooWebViewActivity,
                    R.string.odoo_scheme_blocked,
                    Toast.LENGTH_SHORT,
                ).show()
                return
            }
            try {
                val filename = URLUtil.guessFileName(url, contentDisposition, mimetype)
                val request = DownloadManager.Request(Uri.parse(url)).apply {
                    setMimeType(mimetype)
                    addRequestHeader("User-Agent", userAgent)
                    // Attach cookies strictly from the isolated "odoo_19" profile jar.
                    currentOdooCookieManager()?.getCookie(url)?.let { cookie ->
                        addRequestHeader("Cookie", cookie)
                    }
                    setTitle(filename)
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
                }
                val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(request)
                Toast.makeText(this@OdooWebViewActivity, R.string.odoo_download_started, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this@OdooWebViewActivity, R.string.odoo_download_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    companion object {
        const val EXTRA_SERVER_URL = "com.cookiesextractor.feature.odoo.SERVER_URL"
    }
}
