/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * Borrowed directly from Metroloop LoginScreen.kt (https://github.com/Nadib330/Metroloop) (GPL-3.0)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.auth

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.rpooi3.tetherpipe.innertube.YouTubeInnerTubeClient
import com.rpooi3.tetherpipe.subscriptions.YouTubeSubscriptionSyncManager
import org.schabi.newpipe.R
import org.schabi.newpipe.util.ThemeHelper
import org.schabi.newpipe.util.image.CoilHelper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class YouTubeLoginActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var progressBar: LinearProgressIndicator
    private val executor = Executors.newSingleThreadExecutor()
    private val jsInterface = LoginJsInterface()

    @Volatile
    private var isProcessingLogin = false
    private var isSwitchingChannel = false
    private var selectedCandidate: YouTubeAccountCandidate? = null

    private enum class LoginStage {
        AUTHENTICATING,
        CHECKING_ACCOUNTS,
        SELECTING_ACCOUNT,
        SWITCHING_ACCOUNT,
        COMPLETING
    }

    private data class AuthData(
        val cookie: String,
        val visitorData: String,
        val dataSyncId: String,
        val authUser: String
    )

    @Volatile
    private var stage: LoginStage = LoginStage.AUTHENTICATING

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeHelper.setTheme(this)
        super.onCreate(savedInstanceState)

        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )

        setContentView(R.layout.activity_youtube_login)

        isSwitchingChannel = intent.getBooleanExtra(EXTRA_SWITCH_CHANNEL, false)

        val toolbar = findViewById<MaterialToolbar>(R.id.login_toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setHomeAsUpIndicator(R.drawable.ic_nav_back_custom)
        supportActionBar?.title = getString(
            if (isSwitchingChannel) R.string.youtube_switch_channel_title
            else R.string.youtube_sign_in_title
        )
        toolbar.setNavigationOnClickListener { finish() }

        progressBar = findViewById(R.id.login_progress)
        webView = findViewById(R.id.login_webview)

        if (intent.getBooleanExtra(EXTRA_OPEN_TOKEN_LOGIN, false)) {
            showTokenLoginDialog(
                finishOnDismiss = true,
                prefillExisting = intent.getBooleanExtra(EXTRA_SHOW_CURRENT_TOKEN, false)
            )
            return
        }

        configureWebView()
        if (isSwitchingChannel && YouTubeAuthManager.isLoggedIn(this)) {
            restoreYouTubeCookies(YouTubeAuthManager.getCookie(this))
            webView.loadUrl(MUSIC_LANDING_URL)
        } else {
            // Exact Metroloop sign-in entry point (sets .youtube.com cookies & always exposes yt.config_)
            webView.loadUrl(LOGIN_URL)
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, MENU_COMPLETE, 0, R.string.youtube_complete_sign_in)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        menu.add(0, MENU_TOKEN_LOGIN, 1, R.string.youtube_token_login_title)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }
            MENU_COMPLETE -> {
                handleAuthenticatedPage(manual = true)
                true
            }
            MENU_TOKEN_LOGIN -> {
                showTokenLoginDialog(finishOnDismiss = false)
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun configureWebView() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        webView.addJavascriptInterface(jsInterface, "Android")

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                progressBar.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                progressBar.visibility = View.GONE
                val uri = url?.let { runCatching { Uri.parse(it) }.getOrNull() }
                if (isYouTubeLandingHost(uri)) {
                    handleAuthenticatedPage(manual = false)
                }
            }

            // Matches Metroloop LoginScreen.kt exactly: never block http/https Google auth redirects;
            // forward intent:// URLs for 2FA/passkeys.
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val scheme = request.url.scheme?.lowercase()
                if (scheme == "http" || scheme == "https") {
                    return false
                }
                if (scheme == "intent") {
                    runCatching {
                        Intent.parseUri(request.url.toString(), Intent.URI_INTENT_SCHEME).apply {
                            addCategory(Intent.CATEGORY_BROWSABLE)
                            component = null
                            selector = null
                        }.let(::startActivity)
                    }
                }
                return true
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    progressBar.visibility = View.GONE
                }
            }
        }
    }

    private fun restoreYouTubeCookies(cookie: String) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        YouTubeAuthManager.parseCookieString(cookie).forEach { (name, value) ->
            cm.setCookie(
                "https://music.youtube.com",
                "$name=$value; Domain=.youtube.com; Path=/; Secure"
            )
            cm.setCookie(
                "https://www.youtube.com",
                "$name=$value; Domain=.youtube.com; Path=/; Secure"
            )
        }
        cm.flush()
    }

    private fun collectYouTubeCookies(currentUrl: String?): String {
        val cm = CookieManager.getInstance()
        cm.flush()
        val combined = LinkedHashMap<String, String>()
        listOfNotNull(
            "https://music.youtube.com",
            "https://www.youtube.com",
            "https://youtube.com",
            "https://m.youtube.com",
            currentUrl
        ).forEach { u ->
            val raw = cm.getCookie(u).orEmpty()
            YouTubeAuthManager.parseCookieString(raw).forEach { (k, v) ->
                combined[k] = v
            }
        }
        return combined.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun handleAuthenticatedPage(manual: Boolean) {
        if (isProcessingLogin) return
        val currentStage = stage
        if (!manual && currentStage != LoginStage.AUTHENTICATING && currentStage != LoginStage.SWITCHING_ACCOUNT) {
            return
        }

        val initialCookie = collectYouTubeCookies(webView.url)
        if (!manual && !YouTubeAuthManager.hasSupportedYouTubeAuthCookie(initialCookie)) {
            return
        }

        isProcessingLogin = true
        stage = LoginStage.CHECKING_ACCOUNTS
        progressBar.visibility = View.VISIBLE

        executor.execute {
            val authData = extractAuthDataPolling(maxAttempts = if (manual) 8 else 20)
            if (authData == null) {
                runOnUiThread {
                    isProcessingLogin = false
                    stage = currentStage
                    progressBar.visibility = View.GONE
                    if (manual) {
                        Toast.makeText(
                            this,
                            "Could not read YouTube cookies yet. Finish signing in first.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
                return@execute
            }

            if (currentStage == LoginStage.SWITCHING_ACCOUNT) {
                val chosenSyncId = selectedCandidate?.dataSyncId?.takeIf { it.isNotBlank() }
                    ?: authData.dataSyncId
                finalizeCredentials(
                    cookie = authData.cookie,
                    visitorData = authData.visitorData,
                    dataSyncId = chosenSyncId,
                    authUser = authData.authUser
                )
                return@execute
            }

            if (!manual) {
                val availableAccounts = runCatching {
                    YouTubeInnerTubeClient.fetchAccountsList(
                        this,
                        authData.cookie,
                        authData.visitorData,
                        authData.dataSyncId,
                        authData.authUser
                    )
                }.getOrDefault(emptyList())

                if (availableAccounts.size > 1 || (isSwitchingChannel && availableAccounts.isNotEmpty())) {
                    stage = LoginStage.SELECTING_ACCOUNT
                    runOnUiThread {
                        progressBar.visibility = View.GONE
                        isProcessingLogin = false
                        showMetroloopChannelPickerDialog(availableAccounts, authData)
                    }
                    return@execute
                }
            }

            finalizeCredentials(
                cookie = authData.cookie,
                visitorData = authData.visitorData,
                dataSyncId = authData.dataSyncId,
                authUser = authData.authUser
            )
        }
    }

    private fun extractAuthDataPolling(maxAttempts: Int): AuthData? {
        repeat(maxAttempts) { attempt ->
            val currentUrlRef = AtomicReference<String?>()
            val urlLatch = CountDownLatch(1)
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    currentUrlRef.set(webView.url)
                }
                urlLatch.countDown()
            }
            urlLatch.await(1, TimeUnit.SECONDS)

            val cookie = collectYouTubeCookies(currentUrlRef.get())
            val hasAuth = YouTubeAuthManager.hasSupportedYouTubeAuthCookie(cookie)

            val visitorRef = AtomicReference<String?>()
            val syncIdRef = AtomicReference<String?>()
            val authUserRef = AtomicReference<String?>()
            val jsLatch = CountDownLatch(3)

            jsInterface.onVisitorData = {
                visitorRef.set(it)
                jsLatch.countDown()
            }
            jsInterface.onDataSyncId = {
                syncIdRef.set(it)
                jsLatch.countDown()
            }
            jsInterface.onAuthUser = {
                authUserRef.set(it)
                jsLatch.countDown()
            }

            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    webView.evaluateJavascript(
                        "(function(){try{var c=(window.yt&&window.yt.config_)?window.yt.config_:(window.ytcfg&&window.ytcfg.data_?window.ytcfg.data_:{});" +
                            "Android.onRetrieveVisitorData(c.VISITOR_DATA||'');" +
                            "Android.onRetrieveDataSyncId(c.DATASYNC_ID||'');" +
                            "Android.onRetrieveAuthUser(String(c.SESSION_INDEX||'0'));}catch(e){" +
                            "Android.onRetrieveVisitorData('');Android.onRetrieveDataSyncId('');Android.onRetrieveAuthUser('0');}})();",
                        null
                    )
                } else {
                    repeat(3) { jsLatch.countDown() }
                }
            }

            runCatching { jsLatch.await(1_200, TimeUnit.MILLISECONDS) }
            jsInterface.onVisitorData = null
            jsInterface.onDataSyncId = null
            jsInterface.onAuthUser = null

            val visitorData = visitorRef.get()
                ?.takeUnless { it.isBlank() || it == "null" || it == "undefined" }
                .orEmpty()
            val dataSyncId = YouTubeAuthManager.sanitizeDataSyncId(syncIdRef.get())
            val authUser = YouTubeAuthManager.sanitizeAuthUser(authUserRef.get())

            if (hasAuth && (visitorData.isNotBlank() || attempt >= maxAttempts - 1)) {
                val resolvedVisitor = visitorData.ifBlank {
                    YouTubeInnerTubeClient.fetchFreshVisitorData(this)
                        ?: YouTubeAuthManager.DEFAULT_VISITOR_DATA
                }
                return AuthData(
                    cookie = cookie,
                    visitorData = resolvedVisitor,
                    dataSyncId = dataSyncId,
                    authUser = authUser
                )
            }
            runCatching { Thread.sleep(500) }
        }
        return null
    }

    private fun showMetroloopChannelPickerDialog(
        accounts: List<YouTubeAccountCandidate>,
        authData: AuthData
    ) {
        val currentMatch = accounts.firstOrNull { acc ->
            acc.pageId == authData.dataSyncId || acc.dataSyncId == authData.dataSyncId
        } ?: accounts.firstOrNull { it.isSelected } ?: accounts.first()

        var selectedIdx = accounts.indexOf(currentMatch).coerceAtLeast(0)
        selectedCandidate = accounts[selectedIdx]

        val density = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padH = (20 * density).toInt()
            val padT = (8 * density).toInt()
            setPadding(padH, padT, padH, 0)
        }

        val desc = TextView(this).apply {
            setText(R.string.youtube_choose_channel_desc)
            textSize = 14f
            setTextColor(
                ThemeHelper.resolveColorFromAttr(
                    this@YouTubeLoginActivity,
                    com.google.android.material.R.attr.colorOnSurfaceVariant
                )
            )
            setPadding(0, 0, 0, (14 * density).toInt())
        }
        root.addView(desc)

        val scroll = ScrollView(this)
        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(listContainer)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val selectedBg = ThemeHelper.resolveColorFromAttr(
            this, com.google.android.material.R.attr.colorPrimaryContainer
        )
        val unselectedBg = ThemeHelper.resolveColorFromAttr(
            this, com.google.android.material.R.attr.colorSurfaceContainerHigh
        )

        val cardViews = mutableListOf<MaterialCardView>()
        val radioButtons = mutableListOf<RadioButton>()

        fun updateSelection(newIdx: Int) {
            selectedIdx = newIdx
            selectedCandidate = accounts[newIdx]
            cardViews.forEachIndexed { idx, card ->
                card.setCardBackgroundColor(if (idx == newIdx) selectedBg else unselectedBg)
                radioButtons[idx].isChecked = idx == newIdx
            }
        }

        accounts.forEachIndexed { index, acc ->
            val itemView = LayoutInflater.from(this)
                .inflate(R.layout.item_youtube_account_picker, listContainer, false)
            val card = itemView.findViewById<MaterialCardView>(R.id.account_picker_card)
            val avatar = itemView.findViewById<ShapeableImageView>(R.id.account_picker_avatar)
            val nameTv = itemView.findViewById<TextView>(R.id.account_picker_name)
            val handleTv = itemView.findViewById<TextView>(R.id.account_picker_handle)
            val bylineTv = itemView.findViewById<TextView>(R.id.account_picker_byline)
            val radio = itemView.findViewById<RadioButton>(R.id.account_picker_radio)

            nameTv.text = acc.name
            if (!acc.channelHandle.isNullOrBlank()) {
                handleTv.text = acc.channelHandle
                handleTv.visibility = View.VISIBLE
            }
            if (!acc.byline.isNullOrBlank()) {
                bylineTv.text = acc.byline
                bylineTv.visibility = View.VISIBLE
            }
            if (!acc.thumbnailUrl.isNullOrBlank()) {
                CoilHelper.loadAvatar(avatar, acc.thumbnailUrl)
            }

            cardViews.add(card)
            radioButtons.add(radio)
            card.setOnClickListener { updateSelection(index) }
            listContainer.addView(itemView)
        }
        updateSelection(selectedIdx)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.youtube_choose_channel)
            .setView(root)
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val chosen = accounts.getOrNull(selectedIdx) ?: return@setPositiveButton
                selectedCandidate = chosen
                val chosenSyncId = chosen.dataSyncId?.takeIf { it.isNotBlank() } ?: authData.dataSyncId
                if (!chosen.isSelected && !chosen.signinUrl.isNullOrBlank()) {
                    val target = when {
                        chosen.signinUrl.startsWith("http://") || chosen.signinUrl.startsWith("https://") ->
                            chosen.signinUrl
                        chosen.signinUrl.startsWith("/") -> "https://music.youtube.com${chosen.signinUrl}"
                        else -> "https://music.youtube.com/${chosen.signinUrl}"
                    }
                    stage = LoginStage.SWITCHING_ACCOUNT
                    webView.loadUrl(target)
                } else {
                    isProcessingLogin = true
                    stage = LoginStage.COMPLETING
                    progressBar.visibility = View.VISIBLE
                    executor.execute {
                        finalizeCredentials(
                            cookie = authData.cookie,
                            visitorData = authData.visitorData,
                            dataSyncId = chosenSyncId,
                            authUser = authData.authUser
                        )
                    }
                }
            }
            .setCancelable(false)
            .show()
    }

    private fun finalizeCredentials(
        cookie: String,
        visitorData: String,
        dataSyncId: String,
        authUser: String,
        fallbackInfo: YouTubeAccountInfo? = null
    ) {
        var fetchErr: String? = null
        val fetchedInfo = try {
            YouTubeInnerTubeClient.fetchAccountInfo(
                this, cookie, visitorData, dataSyncId, authUser
            )
        } catch (e: Exception) {
            fetchErr = e.message
            null
        }

        val accountInfo = fetchedInfo ?: fallbackInfo

        if (accountInfo == null) {
            runOnUiThread {
                isProcessingLogin = false
                stage = LoginStage.AUTHENTICATING
                progressBar.visibility = View.GONE
                val msg = if (!fetchErr.isNullOrBlank()) {
                    "${getString(R.string.youtube_auth_failed)} ($fetchErr)"
                } else {
                    getString(R.string.youtube_auth_failed)
                }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
            return
        }

        YouTubeAuthManager.saveCredentials(
            context = this,
            cookie = cookie,
            visitorData = visitorData,
            dataSyncId = dataSyncId,
            authUser = authUser,
            accountInfo = accountInfo
        )

        var syncError: String? = null
        var syncedCount = -1
        if (YouTubeAuthManager.isSubscriptionSyncEnabled(this)) {
            try {
                syncedCount = YouTubeSubscriptionSyncManager.syncFromYouTubeBlocking(this, force = true)
            } catch (e: Exception) {
                syncError = e.message
            }
        }

        runOnUiThread {
            isProcessingLogin = false
            progressBar.visibility = View.GONE
            val toastMsg = when {
                syncedCount >= 0 ->
                    "${getString(R.string.youtube_signed_in_toast, accountInfo.name)} • ${getString(R.string.youtube_sync_complete, syncedCount)}"
                !syncError.isNullOrBlank() ->
                    "${getString(R.string.youtube_signed_in_toast, accountInfo.name)} (Sync: $syncError)"
                else ->
                    getString(R.string.youtube_signed_in_toast, accountInfo.name)
            }
            Toast.makeText(this, toastMsg, Toast.LENGTH_LONG).show()
            setResult(Activity.RESULT_OK)
            finish()
        }
    }

    private fun showTokenLoginDialog(
        finishOnDismiss: Boolean,
        prefillExisting: Boolean = false
    ) {
        val initialText = if (prefillExisting && YouTubeAuthManager.isLoggedIn(this)) {
            YouTubeAuthManager.formatExportedToken(this)
        } else {
            YouTubeAuthManager.DEFAULT_TOKEN_TEMPLATE
        }

        val input = EditText(this).apply {
            setText(initialText)
            textSize = 12.5f
            typeface = Typeface.MONOSPACE
            minLines = 9
            maxLines = 15
            isHorizontalScrollBarEnabled = false
            setSelection(text.length)
        }
        val container = FrameLayout(this).apply {
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }

        val dialog: AlertDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.youtube_token_login_title)
            .setView(container)
            .setNegativeButton(android.R.string.cancel) { _, _ ->
                if (finishOnDismiss) finish()
            }
            .setPositiveButton(android.R.string.ok, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val parsed = YouTubeAuthManager.parseMetrolistTokenInput(input.text.toString())
                if (!YouTubeAuthManager.hasSupportedYouTubeAuthCookie(parsed.cookie)) {
                    Toast.makeText(
                        this,
                        R.string.youtube_token_login_missing_cookie,
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }
                val fallbackAccount = parsed.accountName?.takeIf { it.isNotBlank() }?.let {
                    YouTubeAccountInfo(
                        name = it,
                        email = parsed.accountEmail,
                        channelHandle = parsed.accountChannelHandle,
                        thumbnailUrl = null
                    )
                }
                dialog.dismiss()
                progressBar.visibility = View.VISIBLE
                isProcessingLogin = true
                executor.execute {
                    val vd = parsed.visitorData?.takeIf { it.isNotBlank() }
                        ?: YouTubeInnerTubeClient.fetchFreshVisitorData(this)
                        ?: YouTubeAuthManager.DEFAULT_VISITOR_DATA
                    finalizeCredentials(
                        cookie = parsed.cookie,
                        visitorData = vd,
                        dataSyncId = parsed.dataSyncId.orEmpty(),
                        authUser = parsed.authUser ?: "0",
                        fallbackInfo = fallbackAccount
                    )
                }
            }
        }
        dialog.setOnCancelListener {
            if (finishOnDismiss) finish()
        }
        dialog.show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (this::webView.isInitialized && webView.canGoBack() && stage == LoginStage.AUTHENTICATING) {
            webView.goBack()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        if (this::webView.isInitialized) {
            webView.stopLoading()
            webView.removeJavascriptInterface("Android")
            webView.destroy()
        }
        executor.shutdownNow()
        super.onDestroy()
    }

    class LoginJsInterface {
        @Volatile var onVisitorData: ((String?) -> Unit)? = null
        @Volatile var onDataSyncId: ((String?) -> Unit)? = null
        @Volatile var onAuthUser: ((String?) -> Unit)? = null

        @JavascriptInterface
        fun onRetrieveVisitorData(value: String?) {
            onVisitorData?.invoke(value)
        }

        @JavascriptInterface
        fun onRetrieveDataSyncId(value: String?) {
            onDataSyncId?.invoke(value)
        }

        @JavascriptInterface
        fun onRetrieveAuthUser(value: String?) {
            onAuthUser?.invoke(value)
        }
    }

    companion object {
        private const val MUSIC_LANDING_URL = "https://music.youtube.com"
        private const val LOGIN_URL =
            "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com"
        private const val MENU_COMPLETE = 1001
        private const val MENU_TOKEN_LOGIN = 1002
        const val EXTRA_SWITCH_CHANNEL = "switch_channel"
        const val EXTRA_OPEN_TOKEN_LOGIN = "open_token_login"
        const val EXTRA_SHOW_CURRENT_TOKEN = "show_current_token"

        @JvmStatic
        @JvmOverloads
        fun createIntent(
            context: Context,
            switchChannel: Boolean = false,
            openTokenLogin: Boolean = false,
            showCurrentToken: Boolean = false
        ): Intent = Intent(context, YouTubeLoginActivity::class.java).apply {
            putExtra(EXTRA_SWITCH_CHANNEL, switchChannel)
            putExtra(EXTRA_OPEN_TOKEN_LOGIN, openTokenLogin)
            putExtra(EXTRA_SHOW_CURRENT_TOKEN, showCurrentToken)
        }

        private fun isYouTubeLandingHost(uri: Uri?): Boolean {
            if (uri == null || uri.scheme != "https") return false
            val host = uri.host?.lowercase() ?: return false
            return host == "music.youtube.com" || host == "www.youtube.com" ||
                host == "m.youtube.com" || host == "youtube.com"
        }
    }
}
