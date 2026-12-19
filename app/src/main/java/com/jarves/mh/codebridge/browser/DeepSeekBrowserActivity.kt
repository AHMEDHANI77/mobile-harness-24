package com.jarves.mh.codebridge.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.jarves.mh.R
import com.jarves.mh.codebridge.context.ContextDeliveryKey
import com.jarves.mh.codebridge.context.ContextDeliveryLedger
import com.jarves.mh.codebridge.context.ProjectContextIndex
import com.jarves.mh.codebridge.context.ProjectContextSnapshot
import com.jarves.mh.codebridge.settings.CodeBridgeSettings
import com.jarves.mh.codebridge.settings.CodeBridgeSettingsStore
import com.jarves.mh.codebridge.settings.normalizeWebUrl
import com.jarves.mh.codebridge.settings.originOf
import java.io.File
import java.security.SecureRandom
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

internal object DeepSeekBrowserActivityPolicy {
    const val EXTRA_PROJECT_ID = "project_id"
    const val EXTRA_PROJECT_NAME = "project_name"
    const val EXTRA_PROJECT_ROOT = "project_root"
    const val EXTRA_CAPTURED_TEXT = "captured_text"
    const val COMPOSE_WEBVIEW_HOST = false
    const val JAVASCRIPT_INTERFACE = false
    const val CUSTOM_USER_AGENT = false
    const val CUSTOM_VIEWPORT = false
    const val CUSTOM_LAYER = false
    const val CUSTOM_MULTIPLE_WINDOWS = false
}

/**
 * The real DeepSeek CodeBridge browser. Ahmed's 1217 plain-Activity test
 * rendered sign-in while the Compose AndroidView host stayed white even with
 * identical WebView settings, so the browser itself now lives in a plain
 * Android Views Activity. The WebView is created exactly like the working
 * test: Activity context, only JavaScript + DOM storage enabled, everything
 * else at Android defaults. No JavaScript interface is exposed.
 */
class DeepSeekBrowserActivity : Activity() {
    private lateinit var webView: WebView
    private lateinit var address: EditText
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var chrome: LinearLayout
    private lateinit var expandButton: Button

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var store: CodeBridgeSettingsStore
    private lateinit var settings: CodeBridgeSettings
    private var projectId = "project"
    private var projectName = "Project"
    private var projectRoot = File(".")
    private var currentUrl = CodeBridgeSettings.DEEPSEEK_URL
    private var pageTitle = ""
    private var loading = false
    private var progressValue = 0
    private var health: AdapterHealth? = null
    private var snapshot: ProjectContextSnapshot? = null
    private var nonce: String? = null
    private var diagnosticSnapshot: BrowserDiagnosticSnapshot? = null
    private var diagnosticSessions = listOf<BrowserDiagnosticSnapshot>()
    private var jsErrors = listOf<DiagnosticJavaScriptError>()
    private var resourceFailures = listOf<DiagnosticResourceFailure>()
    private var popupEvents = listOf<DiagnosticPopupEvent>()
    private var mainDocumentStatus = "UNKNOWN"
    private var rendererStatus = "HEALTHY"
    private var captureState = CaptureState.WAITING
    private var captureEngine: CodeBridgeCaptureEngine? = null
    private var autoAttemptKey: String? = null
    private var lastDiagnosticAt = 0L
    private var expanded = false
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var destroyed = false

    private val adapter get() = CodeBridgeAdapterRegistry.forUrl(currentUrl)
    private val origin get() = originOf(currentUrl)
    private val trusted get() = CodeBridgeAdapterRegistry.isTrustedForAutomation(currentUrl)

    private val autoLoop = object : Runnable {
        override fun run() {
            if (destroyed) return
            scope.launch { autoTick() }
            handler.postDelayed(this, 1_500L)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.codebridge_deepseek_browser_title)
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        projectId = intent.getStringExtra(DeepSeekBrowserActivityPolicy.EXTRA_PROJECT_ID)
            ?.takeIf { it.isNotBlank() } ?: "project"
        projectName = intent.getStringExtra(DeepSeekBrowserActivityPolicy.EXTRA_PROJECT_NAME)
            ?.takeIf { it.isNotBlank() } ?: "Project"
        projectRoot = File(
            intent.getStringExtra(DeepSeekBrowserActivityPolicy.EXTRA_PROJECT_ROOT)
                ?.takeIf { it.isNotBlank() } ?: filesDir.absolutePath,
        )
        store = CodeBridgeSettingsStore(applicationContext)
        settings = store.load()
        currentUrl = CodeBridgeBrowserCompatibility.recoveredInitialUrl(settings.lastUrl)

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = browserClient()
            webChromeClient = chromeClient()
            setDownloadListener { url, _, _, _, _ -> openExternal(url) }
        }
        setContentView(buildLayout())
        address.setText(currentUrl)
        setStatus(getString(R.string.codebridge_deepseek_browser_help))
        webView.loadUrl(currentUrl)
        scope.launch { refreshContext() }
        handler.postDelayed(autoLoop, 1_500L)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun button(label: Int, action: () -> Unit): Button = Button(this).apply {
        text = getString(label)
        textSize = 12f
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(8), 0, dp(8), 0)
        setOnClickListener { action() }
    }

    private fun buildLayout(): View {
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            addView(button(R.string.codebridge_browser_back) {
                if (webView.canGoBack()) webView.goBack()
            })
            addView(button(R.string.codebridge_browser_forward) {
                if (webView.canGoForward()) webView.goForward()
            })
            addView(button(R.string.codebridge_browser_reload) { webView.reload() })
            address = EditText(this@DeepSeekBrowserActivity).apply {
                hint = getString(R.string.codebridge_browser_address)
                textSize = 12f
                maxLines = 1
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                textDirection = View.TEXT_DIRECTION_LTR
            }
            addView(
                address,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(button(R.string.codebridge_browser_go) { goAddress() })
            expandButton = button(R.string.codebridge_browser_expand) { toggleExpanded() }
            addView(expandButton)
            addView(button(R.string.codebridge_browser_close_popup) { finish() })
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        status = TextView(this).apply {
            textSize = 12f
            maxLines = 2
            setPadding(dp(8), dp(2), dp(8), dp(2))
        }
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            addView(
                status,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(button(R.string.codebridge_browser_context_short) {
                scope.launch { insertContext(send = false) }
            })
            addView(button(R.string.codebridge_browser_send_short) {
                scope.launch { insertContext(send = true) }
            })
            addView(button(R.string.codebridge_browser_show_details) { showDetails() })
            addView(button(R.string.codebridge_diagnostic_open) {
                scope.launch { showDiagnostics() }
            })
        }
        chrome = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(row1)
            addView(progress)
            addView(row2)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            addView(chrome)
            addView(webView)
        }
    }

    private fun toggleExpanded() {
        expanded = !expanded
        chrome.visibility = if (expanded) View.GONE else View.VISIBLE
        if (expanded) {
            // Small floating restore affordance via title bar long-press is
            // unreliable; keep a slim restore row instead.
            chrome.visibility = View.VISIBLE
            for (i in 0 until chrome.childCount) {
                chrome.getChildAt(i).visibility =
                    if (i == 0) View.VISIBLE else View.GONE
            }
            expandButton.text = getString(R.string.codebridge_browser_collapse)
        } else {
            for (i in 0 until chrome.childCount) {
                chrome.getChildAt(i).visibility = View.VISIBLE
            }
            progress.visibility = if (loading) View.VISIBLE else View.GONE
            expandButton.text = getString(R.string.codebridge_browser_expand)
        }
    }

    private fun goAddress() {
        val url = normalizeWebUrl(address.text.toString())
        if (url == null || !CodeBridgeBrowserCompatibility.isDeepSeekUrl(url)) {
            setStatus("CodeBridge browser supports DeepSeek only. / متصفح CodeBridge يدعم DeepSeek فقط.")
        } else {
            webView.loadUrl(url)
        }
    }

    private fun setStatus(text: String) {
        if (::status.isInitialized) status.text = text
    }

    private fun recordEvent(type: String, url: String, detail: String = "") {
        popupEvents = (popupEvents + DiagnosticPopupEvent(
            timestampMillis = System.currentTimeMillis(),
            type = type,
            url = BrowserDiagnostics.sanitizeUrl(url),
            detail = BrowserDiagnostics.sanitizeText(detail, 160),
        )).takeLast(100)
    }

    private fun onUrl(url: String) {
        if (url.isBlank()) return
        currentUrl = url
        if (::address.isInitialized && !address.hasFocus()) address.setText(url)
        if (!CodeBridgeBrowserCompatibility.isSensitiveAuthUrl(url)) {
            normalizeWebUrl(url)?.let { normalized ->
                if (settings.lastUrl != normalized &&
                    CodeBridgeBrowserCompatibility.isDeepSeekUrl(normalized)
                ) {
                    settings = settings.copy(lastUrl = normalized).normalized()
                    store.save(settings)
                }
            }
        }
    }

    private fun browserClient(): WebViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest,
        ): Boolean {
            val uri = request.url
            if (request.isForMainFrame &&
                CodeBridgeBrowserCompatibility.mainFrameNavigation(uri.toString()) ==
                CodeBridgeBrowserCompatibility.MainFrameNavigation.BLOCK_GOOGLE_GSI_TRANSFORM
            ) {
                recordEvent("GOOGLE_GSI_MAIN_FRAME_BLOCKED", uri.toString())
                setStatus(getString(R.string.codebridge_browser_gsi_blocked))
                return true
            }
            return if (uri.scheme in setOf("https", "http")) {
                false
            } else {
                openExternal(uri.toString())
                true
            }
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            loading = true
            mainDocumentStatus = "LOADING"
            recordEvent("MAIN_NAVIGATION_STARTED", url)
            updateProgress(0)
            onUrl(url)
        }

        override fun onPageFinished(view: WebView, url: String) {
            loading = false
            mainDocumentStatus = "LOADED"
            recordEvent("MAIN_NAVIGATION_FINISHED", url)
            updateProgress(100)
            onUrl(url)
            CookieManager.getInstance().flush()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            recordEvent(
                if (isReload) "MAIN_RELOAD_HISTORY" else "MAIN_REDIRECT_OR_HISTORY", url,
            )
            onUrl(url)
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            mainDocumentStatus = "FAILED_SSL"
            addFailure(error.url.orEmpty(), true, null, error.primaryError,
                "SSL error; certificate validation was not bypassed", ssl = true)
            setStatus("Blocked a page with an invalid TLS certificate.")
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: WebResourceError,
        ) {
            addFailure(request.url.toString(), request.isForMainFrame, null,
                error.errorCode, error.description?.toString().orEmpty())
            if (request.isForMainFrame) {
                loading = false
                mainDocumentStatus = "FAILED_${error.errorCode}"
                updateProgress(100)
                setStatus("Page failed to load (${error.errorCode}).")
            }
        }

        override fun onReceivedHttpError(
            view: WebView,
            request: WebResourceRequest,
            errorResponse: WebResourceResponse,
        ) {
            if (errorResponse.statusCode >= 400) {
                addFailure(request.url.toString(), request.isForMainFrame,
                    errorResponse.statusCode, null,
                    errorResponse.reasonPhrase.orEmpty(), mime = errorResponse.mimeType)
            }
            if (request.isForMainFrame) {
                mainDocumentStatus = "HTTP_${errorResponse.statusCode}"
            }
        }

        override fun onRenderProcessGone(
            view: WebView,
            detail: android.webkit.RenderProcessGoneDetail,
        ): Boolean {
            rendererStatus = if (detail.didCrash()) "CRASHED" else "TERMINATED_BY_SYSTEM"
            recordEvent("MAIN_RENDERER_GONE", view.url.orEmpty())
            setStatus("The browser renderer stopped. Close and reopen DeepSeek.")
            return true
        }
    }

    private fun chromeClient(): WebChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            loading = newProgress < 100
            updateProgress(newProgress)
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            pageTitle = title.orEmpty()
        }

        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
            if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR ||
                message.messageLevel() == ConsoleMessage.MessageLevel.WARNING
            ) {
                val raw = message.message().orEmpty()
                jsErrors = (jsErrors + DiagnosticJavaScriptError(
                    timestampMillis = System.currentTimeMillis(),
                    category = "CONSOLE_${message.messageLevel().name}",
                    message = BrowserDiagnostics.sanitizeText(raw, 300),
                    sourceHost = runCatching {
                        Uri.parse(message.sourceId().orEmpty()).host
                    }.getOrNull().orEmpty(),
                    line = message.lineNumber().takeIf { it > 0 },
                    column = null,
                    phase = "INTERACTION_OR_LATER",
                    level = message.messageLevel().name,
                )).takeLast(100)
            }
            return true
        }

        override fun onShowFileChooser(
            view: WebView,
            callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams,
        ): Boolean {
            fileCallback?.onReceiveValue(null)
            fileCallback = callback
            return runCatching {
                @Suppress("DEPRECATION")
                startActivityForResult(params.createIntent(), REQUEST_FILE)
                true
            }.getOrElse {
                fileCallback = null
                callback.onReceiveValue(null)
                false
            }
        }
    }

    private fun updateProgress(value: Int) {
        progressValue = value
        if (::progress.isInitialized) {
            progress.progress = value
            progress.visibility = if (value in 1..99) View.VISIBLE else View.GONE
        }
    }

    private fun addFailure(
        url: String,
        mainFrame: Boolean,
        httpStatus: Int?,
        errorCode: Int?,
        description: String,
        ssl: Boolean = false,
        mime: String? = null,
    ) {
        val host = runCatching { Uri.parse(url).host }.getOrNull().orEmpty()
        val type = BrowserDiagnostics.resourceType(url, mime)
        resourceFailures = (resourceFailures + DiagnosticResourceFailure(
            timestampMillis = System.currentTimeMillis(),
            url = BrowserDiagnostics.sanitizeUrl(url),
            host = host,
            resourceType = type,
            mainFrame = mainFrame,
            httpStatus = httpStatus,
            errorCode = errorCode,
            description = BrowserDiagnostics.sanitizeText(description, 220),
            sslError = ssl,
            authOrCaptchaLikely = type in setOf("AUTH", "CAPTCHA") ||
                host.contains("accounts.google") || host.contains("captcha"),
        )).takeLast(100)
    }

    private fun openExternal(url: String = currentUrl) {
        val normalized = normalizeWebUrl(url) ?: run {
            setStatus("Enter a valid http(s) address.")
            return
        }
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized))) }
            .onFailure { setStatus("External browser could not be opened.") }
    }

    private suspend fun evaluate(script: String): JSONObject? {
        if (!::webView.isInitialized || destroyed) return null
        val raw = withTimeoutOrNull(3_000L) {
            suspendCancellableCoroutine<String?> { continuation ->
                webView.evaluateJavascript(script) { value ->
                    if (continuation.isActive) continuation.resume(value)
                }
            }
        } ?: return null
        return when (val decoded = runCatching { JSONTokener(raw).nextValue() }.getOrNull()) {
            is JSONObject -> decoded
            is String -> runCatching { JSONObject(decoded) }.getOrNull()
            else -> null
        }
    }

    private fun nativeMetrics(): DiagnosticNativeWebView {
        val metrics = resources.displayMetrics
        val density = metrics.density.toDouble().coerceAtLeast(0.1)
        return DiagnosticNativeWebView(
            widthPx = webView.width,
            heightPx = webView.height,
            widthDp = webView.width / density,
            heightDp = webView.height / density,
            visibility = if (webView.visibility == View.VISIBLE) "VISIBLE" else "OTHER",
            attached = webView.isAttachedToWindow,
            density = density,
            screenWidthPx = metrics.widthPixels,
            screenHeightPx = metrics.heightPixels,
            layoutWidthPx = (webView.parent as? View)?.width ?: 0,
            layoutHeightPx = (webView.parent as? View)?.height ?: 0,
            layerType = when (webView.layerType) {
                View.LAYER_TYPE_HARDWARE -> "HARDWARE"
                View.LAYER_TYPE_SOFTWARE -> "SOFTWARE"
                else -> "NONE"
            },
            renderingExperiment = "DEEPSEEK_PLAIN_ACTIVITY",
            deepSeekSoftwareLayerActive = false,
            rendererPriorityPolicy = "BOUND_DEFAULT",
            supportMultipleWindows = webView.settings.supportMultipleWindows(),
            javaScriptCanOpenWindowsAutomatically =
                webView.settings.javaScriptCanOpenWindowsAutomatically,
            lifecycleResumed = true,
            webViewGeneration = 0,
            providerTransitionCount = 0,
            freshDeepSeekInstance = true,
            plainParityActive = true,
            automaticScriptsSuppressed =
                CodeBridgeBrowserCompatibility.automaticScriptsSuppressed(currentUrl),
            userAgentHasWebViewMarker =
                webView.settings.userAgentString.orEmpty().contains("; wv"),
            url = BrowserDiagnostics.sanitizeUrl(webView.url ?: currentUrl),
            title = BrowserDiagnostics.sanitizeText(webView.title ?: pageTitle, 140),
            userAgent = BrowserDiagnostics.sanitizeUserAgent(webView.settings.userAgentString),
            loadingProgress = progressValue,
            loading = loading,
            rendererStatus = rendererStatus,
            mainDocumentStatus = mainDocumentStatus,
        )
    }

    private suspend fun runDiagnostics(trigger: String): BrowserDiagnosticSnapshot? {
        val healthJson = evaluate(CodeBridgeBrowserScripts.health(adapter))
        if (healthJson != null) {
            health = CodeBridgeAdapterRegistry.evaluateHealth(
                adapter = adapter,
                url = healthJson.optString("url", currentUrl),
                composerCount = healthJson.optInt("composerCount"),
                sendCount = healthJson.optInt("sendCount"),
                sendEnabledCount = healthJson.optInt("sendEnabledCount"),
                responseCount = healthJson.optInt("responseCount"),
                generating = healthJson.optBoolean("generating"),
                loginLikely = healthJson.optBoolean("loginLikely"),
            )
        }
        val diagnosticJson = evaluate(BrowserDiagnosticScript.script(adapter))
        val appVersion = runCatching {
            val info = packageManager.getPackageInfo(packageName, 0)
            "${info.versionName ?: "unknown"} (${info.longVersionCode})"
        }.getOrDefault("unknown")
        val browserVersion = runCatching {
            WebView.getCurrentWebViewPackage()?.let { "${it.packageName} ${it.versionName}" }
        }.getOrNull() ?: BrowserDiagnostics.sanitizeUserAgent(webView.settings.userAgentString)
        val result = BrowserDiagnostics.evaluate(
            sessionId = UUID.randomUUID().toString(),
            timestampMillis = System.currentTimeMillis(),
            trigger = trigger,
            provider = adapter.displayName,
            appVersion = appVersion,
            browserVersion = browserVersion,
            native = nativeMetrics(),
            diagnosticJson = diagnosticJson,
            existingHealth = health,
            trusted = trusted,
            javaScriptErrors = jsErrors,
            resourceFailures = resourceFailures,
            popupEvents = popupEvents,
            popupState = "NONE",
            popupWidthPx = 0,
            popupHeightPx = 0,
            popupVisible = false,
            authenticationStatus = "NOT_ATTEMPTED_OR_UNKNOWN",
        )
        diagnosticSnapshot = result
        diagnosticSessions = (diagnosticSessions + result).takeLast(20)
        lastDiagnosticAt = result.timestampMillis
        setStatus(
            "DeepSeek · page=${result.pageHealth} · adapter=${result.adapter.health} · " +
                "ready=${result.automationReadiness} · $captureState",
        )
        return result
    }

    private suspend fun refreshContext(): ProjectContextSnapshot? {
        val currentOrigin = origin ?: "https://chat.deepseek.com"
        val activeNonce = nonce ?: store.activeNonce(projectId, currentOrigin)
            ?: ByteArray(6).also { SecureRandom().nextBytes(it) }
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
                .also { store.saveActiveNonce(projectId, currentOrigin, it) }
        nonce = activeNonce
        if (captureEngine == null) captureEngine = CodeBridgeCaptureEngine(activeNonce)
        val built = withContext(Dispatchers.IO) {
            runCatching {
                ProjectContextIndex(projectRoot, filesDir, projectId)
                    .snapshot(projectName, activeNonce, settings)
            }.getOrNull()
        }
        snapshot = built
        return built
    }

    private suspend fun insertContext(send: Boolean, automatic: Boolean = false): Boolean {
        val diagnostic = runDiagnostics(
            if (automatic) "BEFORE_AUTO_SEND" else "BEFORE_CONTEXT_INJECTION",
        )
        if (diagnostic == null ||
            diagnostic.pageHealth != DiagnosticPageHealth.HEALTHY ||
            diagnostic.loginDetected || diagnostic.captchaDetected ||
            diagnostic.adapter.visibleComposers != 1 ||
            diagnostic.adapter.enabledComposers != 1
        ) {
            setStatus(
                if (diagnostic?.loginDetected == true) {
                    BrowserDiagnostics.AUTH_REQUIRED_GUIDANCE
                } else {
                    "Automation blocked by diagnostic safety gate: " +
                        (diagnostic?.automationReasons?.joinToString()
                            ?: "diagnostics unavailable")
                },
            )
            return false
        }
        if (send && automatic &&
            diagnostic.automationReadiness != DiagnosticAutomationReadiness.READY
        ) {
            setStatus("Auto-send blocked: " + diagnostic.automationReasons.joinToString())
            return false
        }
        val currentHealth = health
        if (!trusted || currentHealth == null || currentHealth.composerCount != 1 ||
            currentHealth.loginLikely
        ) {
            setStatus(currentHealth?.message ?: "CodeBridge browser supports DeepSeek only.")
            return false
        }
        val built = snapshot ?: refreshContext() ?: run {
            setStatus("Could not build project context.")
            return false
        }
        val ledger = ContextDeliveryLedger(filesDir, projectId)
        val deliveryKey = if (origin != null && currentHealth.conversationId != null) {
            ContextDeliveryKey(projectId, origin!!, currentHealth.conversationId, built.version)
        } else {
            null
        }
        if (send && deliveryKey != null &&
            withContext(Dispatchers.IO) { ledger.wasDelivered(deliveryKey) }
        ) {
            setStatus("Context ${built.version} was already delivered to this conversation.")
            return true
        }
        val inserted = evaluate(CodeBridgeBrowserScripts.insert(adapter, built.contextText))
        if (inserted?.optBoolean("ok") != true) {
            setStatus("Composer changed or became ambiguous; context was not inserted.")
            return false
        }
        if (!send) {
            setStatus("Context inserted. Review it, then send manually. / تم إدخال السياق؛ راجعه ثم أرسل يدويًا.")
            return true
        }
        delay(350)
        val after = runDiagnostics("AFTER_CONTEXT_INSERTION")
        if (after == null || after.pageHealth != DiagnosticPageHealth.HEALTHY ||
            after.loginDetected || after.captchaDetected ||
            after.adapter.visibleComposers != 1 ||
            after.adapter.visibleSendButtons != 1 ||
            after.adapter.enabledSendButtons != 1
        ) {
            setStatus("Context inserted, but Send is not uniquely visible/enabled yet. Review and send manually. / تم إدخال السياق، لكن زر الإرسال غير مؤكد؛ راجعه وأرسل يدويًا.")
            return false
        }
        if (evaluate(CodeBridgeBrowserScripts.send(adapter))?.optBoolean("ok") != true) {
            setStatus("Context inserted, but the send button became ambiguous. Send manually.")
            return false
        }
        var verified = false
        repeat(8) {
            delay(700)
            val marker = evaluate(
                CodeBridgeBrowserScripts.verifySubmitted(
                    "Project context version: ${built.version}",
                ),
            )
            val composerText = evaluate(CodeBridgeBrowserScripts.composerText(adapter))
                ?.optString("text").orEmpty()
            if (marker?.optBoolean("found") == true &&
                !composerText.contains("Project context version: ${built.version}")
            ) {
                verified = true
                return@repeat
            }
        }
        if (!verified) {
            setStatus("Send was clicked but submission could not be verified; delivery was not recorded.")
            return false
        }
        if (deliveryKey != null) {
            withContext(Dispatchers.IO) { ledger.markDelivered(deliveryKey) }
        }
        setStatus("Project context sent and verified. / تم إرسال السياق والتحقق منه.")
        return true
    }

    private suspend fun autoTick() {
        if (destroyed || !::webView.isInitialized) return
        val url = webView.url ?: currentUrl
        if (url != currentUrl) onUrl(url)
        // Plain parity: zero automatic JavaScript on home/sign-in/auth.
        if (!CodeBridgeBrowserCompatibility.automaticScriptsAllowed(url) || loading) return
        if (System.currentTimeMillis() - lastDiagnosticAt >= 15_000L) {
            runDiagnostics("BOUNDED_PERIODIC_CHECK")
        }
        val healthJson = evaluate(CodeBridgeBrowserScripts.health(adapter)) ?: return
        val updated = CodeBridgeAdapterRegistry.evaluateHealth(
            adapter = adapter,
            url = healthJson.optString("url", currentUrl),
            composerCount = healthJson.optInt("composerCount"),
            sendCount = healthJson.optInt("sendCount"),
            sendEnabledCount = healthJson.optInt("sendEnabledCount"),
            responseCount = healthJson.optInt("responseCount"),
            generating = healthJson.optBoolean("generating"),
            loginLikely = healthJson.optBoolean("loginLikely"),
        )
        health = updated
        val built = snapshot
        val attemptKey = listOf(
            updated.origin, updated.conversationId, built?.version, settings.autoSendContext,
        ).joinToString("|")
        if (settings.autoSendContext && trusted && updated.canAutoSend &&
            diagnosticSnapshot?.automationReadiness == DiagnosticAutomationReadiness.READY &&
            built != null && autoAttemptKey != attemptKey
        ) {
            autoAttemptKey = attemptKey
            insertContext(send = true, automatic = true)
        }
        // Capture is read-only and the parser is authoritative, so do not
        // gate it on full automation readiness: a finished CB1 reply was
        // missed when diagnostics were merely DEGRADED. Trusted origin +
        // conversation page + active nonce are enough.
        if (trusted) {
            if (nonce == null) refreshContext()
            if (nonce != null) observeCapture(manual = false)
        }
    }

    private suspend fun observeCapture(manual: Boolean): Boolean {
        if (!trusted) {
            if (manual) setStatus("Capture is available only on the trusted DeepSeek conversation page.")
            return false
        }
        if (nonce == null) refreshContext()
        val activeNonce = nonce ?: run {
            if (manual) setStatus("No active CodeBridge nonce yet. Insert context first.")
            return false
        }
        val captureJson = evaluate(CodeBridgeBrowserScripts.capture(adapter)) ?: run {
            if (manual) setStatus("Could not read the DeepSeek response yet.")
            return false
        }
        val engine = captureEngine ?: CodeBridgeCaptureEngine(activeNonce)
            .also { captureEngine = it }
        val result = engine.observe(
            CaptureObservation(
                text = captureJson.optString("text"),
                generating = captureJson.optBoolean("generating"),
                observedAtMillis = System.currentTimeMillis(),
            ),
        )
        captureState = result.state
        when {
            result.state == CaptureState.VALIDATED && result.protocolText != null -> {
                setResult(
                    RESULT_OK,
                    Intent().putExtra(
                        DeepSeekBrowserActivityPolicy.EXTRA_CAPTURED_TEXT,
                        result.protocolText,
                    ),
                )
                finish()
                return true
            }
            result.state == CaptureState.REJECTED -> setStatus(result.message)
            manual -> setStatus(
                when (result.state) {
                    CaptureState.GENERATING -> "DeepSeek is still generating; capture will retry automatically."
                    CaptureState.STABILIZING -> "Response found; waiting for it to stabilize before capture."
                    else -> "No complete CB1 response found yet. If DeepSeek finished, check that the reply contains CB1 with the active nonce."
                },
            )
        }
        return false
    }

    private suspend fun captureNow() {
        // Manual capture observes twice across the stabilization window so a
        // finished reply returns to diff preview without waiting for polling.
        if (observeCapture(manual = true)) return
        if (captureState == CaptureState.STABILIZING) {
            delay(2_700L)
            observeCapture(manual = true)
        }
    }

    private fun showDetails() {
        val items = arrayOf(
            getString(R.string.codebridge_browser_refresh_context),
            getString(R.string.codebridge_browser_insert_context),
            getString(R.string.codebridge_browser_send_context),
            getString(R.string.codebridge_capture_now),
            getString(R.string.codebridge_diagnostic_open),
            getString(R.string.codebridge_deepseek_plain_test_open),
            getString(R.string.codebridge_browser_clear_site),
            getString(R.string.codebridge_browser_open_external),
            getString(R.string.codebridge_browser_copy_url),
        )
        AlertDialog.Builder(this)
            .setTitle(
                listOfNotNull(
                    pageTitle.takeIf { it.isNotBlank() },
                    origin,
                    snapshot?.let { "context ${it.version} · ${it.entries.size} files" },
                    health?.message,
                ).joinToString("\n"),
            )
            .setItems(items) { _, which ->
                when (which) {
                    0 -> scope.launch {
                        refreshContext()
                        setStatus("Context refreshed: ${snapshot?.version ?: "unavailable"}")
                    }
                    1 -> scope.launch { insertContext(send = false) }
                    2 -> scope.launch { insertContext(send = true) }
                    3 -> scope.launch { captureNow() }
                    4 -> scope.launch { showDiagnostics() }
                    5 -> startActivity(
                        Intent(this, DeepSeekPlainWebViewTestActivity::class.java),
                    )
                    6 -> scope.launch { clearSiteData() }
                    7 -> openExternal()
                    8 -> copyText(currentUrl, "URL copied.")
                }
            }
            .show()
    }

    private suspend fun showDiagnostics() {
        val result = runDiagnostics("MANUAL") ?: return
        AlertDialog.Builder(this)
            .setTitle(R.string.codebridge_diagnostic_title)
            .setMessage(result.summary())
            .setPositiveButton(R.string.codebridge_diagnostic_copy) { _, _ ->
                copyText(result.summary(), "Diagnostic summary copied.")
            }
            .setNeutralButton(R.string.codebridge_diagnostic_export) { _, _ ->
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/json"
                    putExtra(
                        Intent.EXTRA_TITLE,
                        "codebridge-browser-diagnostics-${System.currentTimeMillis()}.json",
                    )
                }
                runCatching {
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, REQUEST_EXPORT)
                }.onFailure { setStatus("Export could not be opened.") }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private suspend fun clearSiteData() {
        evaluate(CodeBridgeBrowserScripts.CLEAR_SITE_DATA)
        delay(1_200L)
        origin?.let { WebStorage.getInstance().deleteOrigin(it) }
        CookieManager.getInstance().removeAllCookies(null)
        webView.clearCache(true)
        webView.clearHistory()
        webView.clearFormData()
        CookieManager.getInstance().flush()
        setStatus("Site data cleared. Sign in again if needed.")
        webView.reload()
    }

    private fun copyText(text: String, message: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("CodeBridge", text))
        setStatus(message)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQUEST_FILE -> {
                val uris = WebChromeClient.FileChooserParams.parseResult(resultCode, data)
                fileCallback?.onReceiveValue(uris)
                fileCallback = null
            }
            REQUEST_EXPORT -> {
                val uri = data?.data
                if (resultCode != RESULT_OK || uri == null) {
                    setStatus("Diagnostic report export cancelled.")
                } else {
                    runCatching {
                        val report = BrowserDiagnostics.reportJson(
                            diagnosticSessions, System.currentTimeMillis(),
                        ).toString(2)
                        contentResolver.openOutputStream(uri)?.use {
                            it.write(report.toByteArray(Charsets.UTF_8))
                        } ?: error("Could not open destination")
                    }.onSuccess { setStatus("Diagnostic JSON report exported.") }
                        .onFailure { setStatus("Export failed: ${it.javaClass.simpleName}.") }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) {
            webView.onResume()
            webView.resumeTimers()
        }
    }

    override fun onPause() {
        if (::webView.isInitialized) webView.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacks(autoLoop)
        scope.cancel()
        if (::webView.isInitialized) {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private companion object {
        const val REQUEST_FILE = 4101
        const val REQUEST_EXPORT = 4102
    }
}
