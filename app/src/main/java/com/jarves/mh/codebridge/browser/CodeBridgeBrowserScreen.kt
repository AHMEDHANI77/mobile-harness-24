package com.jarves.mh.codebridge.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.view.PixelCopy
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

@Composable
fun CodeBridgeBrowserScreen(
    projectId: String,
    projectName: String,
    projectRoot: File,
    settings: CodeBridgeSettings,
    onSettingsChanged: (CodeBridgeSettings) -> Unit,
    onCaptured: (String) -> Unit,
    onExpandedChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val store = remember { CodeBridgeSettingsStore(context.applicationContext) }
    val recoveredInitialUrl = remember(projectId) {
        CodeBridgeBrowserCompatibility.recoveredInitialUrl(settings.lastUrl)
    }
    var address by remember(projectId) { mutableStateOf(recoveredInitialUrl) }
    var currentUrl by remember(projectId) { mutableStateOf(recoveredInitialUrl) }
    var pageTitle by remember(projectId) { mutableStateOf("") }
    var loading by remember(projectId) { mutableStateOf(false) }
    var progress by remember(projectId) { mutableStateOf(0) }
    var health by remember(projectId) { mutableStateOf<AdapterHealth?>(null) }
    var captureState by remember(projectId) { mutableStateOf(CaptureState.WAITING) }
    var status by remember(projectId) { mutableStateOf<String?>(null) }
    var snapshot by remember(projectId) { mutableStateOf<ProjectContextSnapshot?>(null) }
    var nonce by remember(projectId) { mutableStateOf<String?>(null) }
    var autoAttemptKey by remember(projectId) { mutableStateOf<String?>(null) }
    var deliveredKey by remember(projectId) { mutableStateOf<String?>(null) }
    var webView by remember(projectId) { mutableStateOf<WebView?>(null) }
    var webViewGeneration by remember(projectId) { mutableStateOf(0) }
    var pendingInitialUrl by remember(projectId) { mutableStateOf(recoveredInitialUrl) }
    var webViewInstanceIsDeepSeek by remember(projectId) {
        mutableStateOf(CodeBridgeBrowserCompatibility.isDeepSeekUrl(recoveredInitialUrl))
    }
    var providerTransitionCount by remember(projectId) { mutableStateOf(0) }
    var lifecycleResumed by remember(projectId) { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var pageError by remember(projectId) { mutableStateOf<String?>(null) }
    var blankPage by remember(projectId) { mutableStateOf(false) }
    var blankProbeCount by remember(projectId) { mutableStateOf(0) }
    var pageFinishedAt by remember(projectId) { mutableStateOf(0L) }
    var pageDiagnostics by remember(projectId) { mutableStateOf<String?>(null) }
    var showBrowserDetails by remember(projectId) { mutableStateOf(false) }
    var browserExpanded by remember(projectId) { mutableStateOf(false) }
    var lastConsoleError by remember(projectId) { mutableStateOf<String?>(null) }
    var lastSubresourceError by remember(projectId) { mutableStateOf<String?>(null) }
    var fileCallback by remember(projectId) { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var popupWebView by remember(projectId) { mutableStateOf<WebView?>(null) }
    var popupUrl by remember(projectId) { mutableStateOf("") }
    var popupTitle by remember(projectId) { mutableStateOf("") }
    var showDiagnostics by remember(projectId) { mutableStateOf(false) }
    var diagnosticSnapshot by remember(projectId) { mutableStateOf<BrowserDiagnosticSnapshot?>(null) }
    var diagnosticSessions by remember(projectId) { mutableStateOf<List<BrowserDiagnosticSnapshot>>(emptyList()) }
    var diagnosticJsErrors by remember(projectId) { mutableStateOf<List<DiagnosticJavaScriptError>>(emptyList()) }
    var diagnosticResourceFailures by remember(projectId) { mutableStateOf<List<DiagnosticResourceFailure>>(emptyList()) }
    var diagnosticPopupEvents by remember(projectId) { mutableStateOf<List<DiagnosticPopupEvent>>(emptyList()) }
    var diagnosticPopupState by remember(projectId) { mutableStateOf("NONE") }
    var diagnosticRendererStatus by remember(projectId) { mutableStateOf("UNKNOWN") }
    var diagnosticMainDocumentStatus by remember(projectId) { mutableStateOf("UNKNOWN") }
    var diagnosticStatus by remember(projectId) { mutableStateOf<String?>(null) }
    var diagnosticScreenshot by remember(projectId) { mutableStateOf<File?>(null) }
    var lastDiagnosticAt by remember(projectId) { mutableStateOf(0L) }
    var lastDiagnosticKey by remember(projectId) { mutableStateOf<String?>(null) }
    val pageStartedAtState = remember(projectId) { mutableStateOf(0L) }

    fun recordPopupEvent(type: String, url: String, detail: String = "") {
        diagnosticPopupEvents = (diagnosticPopupEvents + DiagnosticPopupEvent(
            timestampMillis = System.currentTimeMillis(),
            type = type,
            url = BrowserDiagnostics.sanitizeUrl(url),
            detail = BrowserDiagnostics.sanitizeText(detail, 160),
        )).takeLast(100)
    }

    fun closePopup() {
        val closingUrl = popupUrl
        popupWebView?.stopLoading()
        popupWebView?.destroy()
        popupWebView = null
        popupUrl = ""
        popupTitle = ""
        diagnosticPopupState = "CLOSED"
        recordPopupEvent("POPUP_DESTROYED", closingUrl)
    }
    BackHandler(enabled = popupWebView != null) {
        val popup = popupWebView
        if (popup != null && popup.canGoBack()) popup.goBack() else closePopup()
    }
    BackHandler(enabled = popupWebView == null && (browserExpanded || webView?.canGoBack() == true)) {
        when {
            browserExpanded -> {
                browserExpanded = false
                onExpandedChanged(false)
            }
            webView?.canGoBack() == true -> webView?.goBack()
        }
    }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        fileCallback?.onReceiveValue(uris)
        fileCallback = null
    }

    val saveScreenshotLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png"),
    ) { uri ->
        val file = diagnosticScreenshot
        if (uri == null || file == null) {
            diagnosticStatus = "Screenshot save cancelled or no screenshot is available."
        } else {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    file.inputStream().use { input -> input.copyTo(output) }
                } ?: error("Could not open destination")
            }.onSuccess {
                diagnosticStatus = "Screenshot saved to the location you chose."
            }.onFailure {
                diagnosticStatus = "Screenshot save failed: ${it.javaClass.simpleName}."
            }
        }
    }
    val exportReportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) {
            diagnosticStatus = "Diagnostic report export cancelled."
        } else {
            runCatching {
                val report = BrowserDiagnostics.reportJson(
                    diagnosticSessions,
                    System.currentTimeMillis(),
                ).toString(2)
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    output.write(report.toByteArray(Charsets.UTF_8))
                } ?: error("Could not open destination")
            }.onSuccess {
                diagnosticStatus = "Diagnostic JSON report exported."
            }.onFailure {
                diagnosticStatus = "Diagnostic report export failed: ${it.javaClass.simpleName}."
            }
        }
    }

    val adapter = CodeBridgeAdapterRegistry.forUrl(currentUrl)
    val origin = originOf(currentUrl)
    val trusted = CodeBridgeAdapterRegistry.isTrustedForAutomation(currentUrl)
    val ledger = remember(projectId) { ContextDeliveryLedger(context.filesDir, projectId) }

    fun persistLastUrl(url: String) {
        if (CodeBridgeBrowserCompatibility.isSensitiveAuthUrl(url)) return
        val normalized = normalizeWebUrl(url) ?: return
        if (settings.lastUrl != normalized) {
            onSettingsChanged(settings.copy(lastUrl = normalized))
        }
    }

    fun resumeWebViews() {
        webView?.onResume()
        popupWebView?.onResume()
        // resumeTimers is process-global in Android WebView; resuming is safe
        // and counters any earlier global pause. We deliberately never call
        // pauseTimers(), which would freeze every WebView in the app.
        webView?.resumeTimers()
    }

    fun pauseWebViews() {
        popupWebView?.onPause()
        webView?.onPause()
    }

    fun navigateTo(url: String, explicitRetry: Boolean = false) {
        val recreate = CodeBridgeBrowserCompatibility.shouldRecreateWebViewForNavigation(
            currentInstanceIsDeepSeek = webViewInstanceIsDeepSeek,
            targetUrl = url,
            explicitNavigation = true,
            explicitRetry = explicitRetry,
        )
        address = url
        currentUrl = url
        pendingInitialUrl = url
        persistLastUrl(url)
        if (recreate || webView == null) {
            providerTransitionCount += 1
            blankPage = false
            blankProbeCount = 0
            pageFinishedAt = 0L
            pageError = null
            webViewGeneration += 1
        } else {
            webView?.loadUrl(url)
            if (lifecycleResumed) resumeWebViews()
        }
    }

    fun openExternal(url: String = currentUrl) {
        val normalized = normalizeWebUrl(url)
        if (normalized == null) {
            status = "Enter a valid http(s) address."
            return
        }
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(normalized))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { status = "External browser could not be opened." }
    }

    suspend fun evaluateOn(view: WebView?, script: String): JSONObject? {
        if (view == null) return null
        val raw = withTimeoutOrNull(3_000L) {
            suspendCancellableCoroutine<String?> { continuation ->
                view.evaluateJavascript(script) { value ->
                    if (continuation.isActive) continuation.resume(value)
                }
            }
        } ?: return null
        val decoded = runCatching { JSONTokener(raw).nextValue() }.getOrNull()
        return when (decoded) {
            is JSONObject -> decoded
            is String -> runCatching { JSONObject(decoded) }.getOrNull()
            else -> null
        }
    }

    suspend fun evaluate(script: String): JSONObject? = evaluateOn(webView, script)

    fun nativeDiagnosticMetrics(view: WebView): DiagnosticNativeWebView {
        val metrics = context.resources.displayMetrics
        val density = metrics.density.toDouble().coerceAtLeast(0.1)
        val parent = view.parent as? View
        return DiagnosticNativeWebView(
            widthPx = view.width,
            heightPx = view.height,
            widthDp = view.width / density,
            heightDp = view.height / density,
            visibility = when (view.visibility) {
                View.VISIBLE -> "VISIBLE"
                View.INVISIBLE -> "INVISIBLE"
                View.GONE -> "GONE"
                else -> "UNKNOWN"
            },
            attached = view.isAttachedToWindow,
            density = density,
            screenWidthPx = metrics.widthPixels,
            screenHeightPx = metrics.heightPixels,
            layoutWidthPx = parent?.width ?: view.rootView?.width ?: 0,
            layoutHeightPx = parent?.height ?: view.rootView?.height ?: 0,
            layerType = when (view.layerType) {
                View.LAYER_TYPE_HARDWARE -> "HARDWARE"
                View.LAYER_TYPE_SOFTWARE -> "SOFTWARE"
                View.LAYER_TYPE_NONE -> "NONE"
                else -> "UNKNOWN"
            },
            renderingExperiment = if (
                CodeBridgeBrowserCompatibility.isDeepSeekUrl(view.url ?: currentUrl)
            ) {
                "DEEPSEEK_LIFECYCLE_FRESH_WEBVIEW"
            } else {
                "NONE"
            },
            deepSeekSoftwareLayerActive =
                CodeBridgeBrowserCompatibility.deepSeekSoftwareLayerExperimentActive(
                    view.url ?: currentUrl,
                    when (view.layerType) {
                        View.LAYER_TYPE_SOFTWARE -> "SOFTWARE"
                        View.LAYER_TYPE_HARDWARE -> "HARDWARE"
                        View.LAYER_TYPE_NONE -> "NONE"
                        else -> "UNKNOWN"
                    },
                ),
            rendererPriorityPolicy =
                CodeBridgeBrowserCompatibility.rendererPriorityPolicyForUrl(
                    view.url ?: currentUrl,
                ),
            supportMultipleWindows = view.settings.supportMultipleWindows(),
            javaScriptCanOpenWindowsAutomatically =
                view.settings.javaScriptCanOpenWindowsAutomatically,
            lifecycleResumed = lifecycleResumed,
            webViewGeneration = webViewGeneration,
            providerTransitionCount = providerTransitionCount,
            freshDeepSeekInstance = webViewInstanceIsDeepSeek &&
                CodeBridgeBrowserCompatibility.isDeepSeekUrl(view.url ?: currentUrl),
            url = BrowserDiagnostics.sanitizeUrl(view.url ?: currentUrl),
            title = BrowserDiagnostics.sanitizeText(view.title ?: pageTitle, 140),
            userAgent = BrowserDiagnostics.sanitizeUserAgent(view.settings.userAgentString),
            loadingProgress = progress,
            loading = loading,
            rendererStatus = diagnosticRendererStatus,
            mainDocumentStatus = diagnosticMainDocumentStatus,
        )
    }

    suspend fun runDiagnostics(trigger: String): BrowserDiagnosticSnapshot? {
        val view = webView ?: run {
            diagnosticStatus = "WebView is not available yet."
            return null
        }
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
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.versionName ?: "unknown"} (${info.longVersionCode})"
        }.getOrDefault("unknown")
        val browserVersion = runCatching {
            WebView.getCurrentWebViewPackage()?.let {
                "${it.packageName} ${it.versionName ?: "unknown"}"
            }
        }.getOrNull() ?: BrowserDiagnostics.sanitizeUserAgent(view.settings.userAgentString)
        val login = diagnosticJson?.optBoolean("loginDetected") ?: health?.loginLikely ?: false
        val authenticationStatus = when {
            popupWebView != null -> "POPUP_OPEN"
            diagnosticPopupState == "CLOSED" && !login &&
                CodeBridgeAdapterRegistry.forUrl(currentUrl) == adapter &&
                adapter.id == "deepseek" -> "COMPLETED_OBSERVABLE"
            diagnosticPopupEvents.isNotEmpty() -> "UNKNOWN_OR_NOT_COMPLETED"
            else -> "NOT_ATTEMPTED_OR_UNKNOWN"
        }
        val snapshot = BrowserDiagnostics.evaluate(
            sessionId = UUID.randomUUID().toString(),
            timestampMillis = System.currentTimeMillis(),
            trigger = trigger,
            provider = adapter.displayName,
            appVersion = appVersion,
            browserVersion = browserVersion,
            native = nativeDiagnosticMetrics(view),
            diagnosticJson = diagnosticJson,
            existingHealth = health,
            trusted = trusted,
            javaScriptErrors = diagnosticJsErrors,
            resourceFailures = diagnosticResourceFailures,
            popupEvents = diagnosticPopupEvents,
            popupState = diagnosticPopupState,
            popupWidthPx = popupWebView?.width ?: 0,
            popupHeightPx = popupWebView?.height ?: 0,
            popupVisible = popupWebView?.visibility == View.VISIBLE &&
                popupWebView?.isAttachedToWindow == true,
            authenticationStatus = authenticationStatus,
        )
        diagnosticSnapshot = snapshot
        diagnosticSessions = (diagnosticSessions + snapshot).takeLast(20)
        lastDiagnosticAt = snapshot.timestampMillis
        lastDiagnosticKey = "${snapshot.nativeWebView.url}|${pageFinishedAt}"
        diagnosticStatus =
            "Diagnostics complete: page=${snapshot.pageHealth}, " +
                "adapter=${snapshot.adapter.health}, readiness=${snapshot.automationReadiness}."
        return snapshot
    }

    fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return current as? Activity
    }

    fun saveDiagnosticBitmap(bitmap: Bitmap, method: String) {
        runCatching {
            val directory = File(context.cacheDir, "codebridge-diagnostics").apply { mkdirs() }
            val file = File(directory, "codebridge-browser-${System.currentTimeMillis()}.png")
            file.outputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    "PNG compression failed"
                }
            }
            file
        }.onSuccess { file ->
            diagnosticScreenshot = file
            diagnosticStatus =
                "Screenshot captured with $method from the visible browser only. " +
                    "Choose Share or Save; it was not uploaded."
        }.onFailure {
            diagnosticStatus = "Screenshot failed: ${it.javaClass.simpleName}."
        }
        bitmap.recycle()
    }

    fun captureDiagnosticScreenshotFallback(target: WebView, reason: String) {
        runCatching {
            val bitmap = Bitmap.createBitmap(
                target.width,
                target.height,
                Bitmap.Config.ARGB_8888,
            )
            target.draw(Canvas(bitmap))
            bitmap
        }.onSuccess { bitmap ->
            saveDiagnosticBitmap(bitmap, "WebView.draw fallback ($reason)")
        }.onFailure {
            diagnosticStatus = "Screenshot failed: PixelCopy $reason; " +
                "fallback ${it.javaClass.simpleName}."
        }
    }

    fun captureDiagnosticScreenshot() {
        val target = popupWebView ?: webView
        if (target == null || target.width <= 0 || target.height <= 0) {
            diagnosticStatus = "Screenshot failed: visible WebView has zero dimensions."
            return
        }
        val activity = findActivity(context)
        val window = activity?.window
        if (window == null ||
            CodeBridgeBrowserCompatibility.screenshotCaptureMethod(
                hasWindow = true,
                attachedToWindow = target.isAttachedToWindow,
            ) == CodeBridgeBrowserCompatibility.ScreenshotCaptureMethod.WEBVIEW_DRAW_FALLBACK
        ) {
            captureDiagnosticScreenshotFallback(target, "window unavailable")
            return
        }
        // WebView.draw() with a hardware layer produced squashed/blank
        // diagnostic PNGs on Ahmed's phone. PixelCopy reads the actual
        // composited window region occupied by the visible WebView/popup.
        val location = IntArray(2)
        target.getLocationInWindow(location)
        val sourceRect = Rect(
            location[0],
            location[1],
            location[0] + target.width,
            location[1] + target.height,
        )
        val bitmap = Bitmap.createBitmap(
            target.width,
            target.height,
            Bitmap.Config.ARGB_8888,
        )
        runCatching {
            PixelCopy.request(
                window,
                sourceRect,
                bitmap,
                { result ->
                    if (result == PixelCopy.SUCCESS) {
                        saveDiagnosticBitmap(bitmap, "PixelCopy")
                    } else {
                        bitmap.recycle()
                        captureDiagnosticScreenshotFallback(target, "result $result")
                    }
                },
                Handler(Looper.getMainLooper()),
            )
        }.onFailure {
            bitmap.recycle()
            captureDiagnosticScreenshotFallback(target, it.javaClass.simpleName)
        }
    }

    fun shareDiagnosticScreenshot() {
        val file = diagnosticScreenshot ?: run {
            diagnosticStatus = "Capture a screenshot first."
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.files",
                file,
            )
            context.startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).apply {
                        type = "image/png"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    },
                    "Share CodeBridge diagnostic screenshot",
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure {
            diagnosticStatus = "Screenshot share failed: ${it.javaClass.simpleName}."
        }
    }

    suspend fun clearCurrentSiteDataAndReload() {
        val view = webView ?: return
        evaluate(CodeBridgeBrowserScripts.CLEAR_SITE_DATA)
        // Service-worker, Cache Storage and IndexedDB cleanup is async in
        // the page. Give it a moment before the reload races it.
        delay(1_200L)
        origin?.let { WebStorage.getInstance().deleteOrigin(it) }
        clearCookiesFor(origin)
        view.clearCache(true)
        view.clearHistory()
        view.clearFormData()
        CookieManager.getInstance().flush()
        pageError = null
        blankPage = false
        blankProbeCount = 0
        pageFinishedAt = 0L
        pageDiagnostics = null
        lastConsoleError = null
        lastSubresourceError = null
        view.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        status = "Site data cleared for ${origin ?: "current site"}. Sign in again if needed."
        view.reload()
    }

    suspend fun refreshContext(): ProjectContextSnapshot? {
        val currentOrigin = origin ?: return null
        val activeNonce = nonce ?: store.activeNonce(projectId, currentOrigin)
            ?: newNonce().also { store.saveActiveNonce(projectId, currentOrigin, it) }
        nonce = activeNonce
        val built = withContext(Dispatchers.IO) {
            runCatching {
                ProjectContextIndex(projectRoot, context.filesDir, projectId)
                    .snapshot(projectName, activeNonce, settings)
            }.getOrNull()
        }
        snapshot = built
        return built
    }

    suspend fun insertContext(send: Boolean, automatic: Boolean = false): Boolean {
        // Diagnostic safety gate: DOM detection alone is not proof that the
        // provider page is visually usable. This is the only automation
        // behavior change in diagnostic mode.
        val diagnostic = runDiagnostics(
            if (automatic) "BEFORE_AUTO_SEND" else "BEFORE_CONTEXT_INJECTION",
        )
        if (diagnostic == null ||
            diagnostic.pageHealth != DiagnosticPageHealth.HEALTHY ||
            diagnostic.loginDetected || diagnostic.captchaDetected ||
            diagnostic.adapter.visibleComposers != 1 ||
            diagnostic.adapter.enabledComposers != 1
        ) {
            status = if (diagnostic?.loginDetected == true ||
                diagnostic?.automationReasons?.any {
                    it == "AUTH_REQUIRED" || it == "OVERLAY_AUTH_OR_LOGIN"
                } == true
            ) {
                BrowserDiagnostics.AUTH_REQUIRED_GUIDANCE
            } else {
                "Automation blocked by diagnostic safety gate: " +
                    (diagnostic?.automationReasons?.joinToString() ?: "diagnostics unavailable")
            }
            return false
        }
        if (send && automatic &&
            diagnostic.automationReadiness != DiagnosticAutomationReadiness.READY
        ) {
            status = "Auto-send blocked by diagnostic safety gate: " +
                diagnostic.automationReasons.joinToString()
            return false
        }
        // Manual send is re-checked after insertion below: several providers
        // only reveal/enable Send once the composer contains text.
        val currentHealth = health
        if (!trusted || currentHealth == null) {
            status = "CodeBridge browser supports DeepSeek only."
            return false
        }
        if (currentHealth.composerCount != 1 || currentHealth.loginLikely) {
            status = currentHealth.message
            return false
        }
        if (send && automatic && !currentHealth.canAutoSend) {
            status = currentHealth.message
            return false
        }
        if (send && !automatic && !currentHealth.canManualSend) {
            status = currentHealth.message
            return false
        }
        val built = snapshot ?: refreshContext() ?: run {
            status = "Could not build project context."
            return false
        }
        val conversationId = currentHealth.conversationId
        val deliveryKey = if (origin != null && conversationId != null) {
            ContextDeliveryKey(projectId, origin, conversationId, built.version)
        } else null
        if (send && deliveryKey != null && withContext(Dispatchers.IO) {
                ledger.wasDelivered(deliveryKey)
            }
        ) {
            deliveredKey = deliveryKey.stableId()
            status = "Context ${built.version} was already delivered to this conversation."
            return true
        }
        val inserted = evaluate(
            CodeBridgeBrowserScripts.insert(adapter, built.contextText),
        )
        if (inserted?.optBoolean("ok") != true) {
            status = "Composer changed or became ambiguous; context was not inserted."
            return false
        }
        showBrowserDetails = false
        if (!send) {
            status = "Context inserted. Review it, then send manually."
            return true
        }
        delay(350)
        val afterInsert = runDiagnostics("AFTER_CONTEXT_INSERTION")
        if (afterInsert == null ||
            afterInsert.pageHealth != DiagnosticPageHealth.HEALTHY ||
            afterInsert.loginDetected || afterInsert.captchaDetected ||
            afterInsert.adapter.visibleComposers != 1 ||
            afterInsert.adapter.visibleSendButtons != 1 ||
            afterInsert.adapter.enabledSendButtons != 1
        ) {
            status = "Context inserted, but Send is not uniquely visible/enabled yet. " +
                "Review and send manually. / تم إدخال السياق، لكن زر الإرسال غير ظاهر أو غير مفعّل بشكل مؤكد؛ راجعه وأرسل يدويًا."
            return false
        }
        val sent = evaluate(CodeBridgeBrowserScripts.send(adapter))
        if (sent?.optBoolean("ok") != true) {
            status = "Context inserted, but the send button became ambiguous. Send manually."
            return false
        }
        // Verify submission before recording delivery: the marker should be in
        // the conversation and/or the composer should no longer contain it.
        var verified = false
        repeat(8) {
            delay(700)
            val marker = evaluate(
                CodeBridgeBrowserScripts.verifySubmitted("Project context version: ${built.version}"),
            )
            val composer = evaluate(CodeBridgeBrowserScripts.composerText(adapter))
            val composerText = composer?.optString("text").orEmpty()
            if (marker?.optBoolean("found") == true &&
                !composerText.contains("Project context version: ${built.version}")
            ) {
                verified = true
                return@repeat
            }
        }
        if (!verified) {
            status = "Send was clicked but submission could not be verified; delivery was not recorded."
            return false
        }
        if (deliveryKey != null) {
            withContext(Dispatchers.IO) { ledger.markDelivered(deliveryKey) }
            deliveredKey = deliveryKey.stableId()
        }
        status = if (automatic) {
            "Project context sent automatically and verified."
        } else {
            "Project context sent and verified."
        }
        return true
    }

    LaunchedEffect(projectId, origin) {
        nonce = origin?.let { store.activeNonce(projectId, it) }
        snapshot = null
        autoAttemptKey = null
        refreshContext()
    }

    LaunchedEffect(pageFinishedAt, currentUrl, popupWebView) {
        if (pageFinishedAt <= 0L || webView == null) return@LaunchedEffect
        delay(2_500L)
        val key = "${BrowserDiagnostics.sanitizeUrl(currentUrl)}|$pageFinishedAt"
        if (lastDiagnosticKey != key) {
            runDiagnostics(
                if (popupWebView != null) "POPUP_OPEN_SETTLED" else "PAGE_LOAD_SETTLED",
            )
        }
    }

    LaunchedEffect(webView, currentUrl, snapshot?.version, settings.autoSendContext, nonce) {
        val view = webView ?: return@LaunchedEffect
        val captureEngine = CodeBridgeCaptureEngine(nonce)
        while (true) {
            delay(1_500)
            val probe = evaluate(CodeBridgeBrowserScripts.PAGE_PROBE)
            if (probe != null) {
                val metrics = CodeBridgeBrowserCompatibility.PageProbeMetrics(
                    readyState = probe.optString("readyState"),
                    bodyTextLength = probe.optInt("bodyTextLength"),
                    visibleElementCount = probe.optInt("visibleElementCount"),
                    bodyChildCount = probe.optInt("bodyChildCount"),
                    inViewportTextLength = probe.optInt("inViewportTextLength"),
                    inViewportVisibleElementCount = probe.optInt("inViewportVisibleElementCount"),
                    inViewportInteractiveCount = probe.optInt("inViewportInteractiveCount"),
                    inViewportEditableCount = probe.optInt("inViewportEditableCount"),
                    innerWidth = probe.optInt("innerWidth"),
                    innerHeight = probe.optInt("innerHeight"),
                    scrollWidth = probe.optInt("scrollWidth"),
                    scrollHeight = probe.optInt("scrollHeight"),
                    rootWidth = probe.optInt("rootWidth"),
                    rootHeight = probe.optInt("rootHeight"),
                    iframeCount = probe.optInt("iframeCount"),
                    resourceCount = probe.optInt("resourceCount"),
                    colorScheme = probe.optString("colorScheme"),
                    bodyBackground = probe.optString("bodyBackground"),
                    bodyColor = probe.optString("bodyColor"),
                )
                pageDiagnostics = CodeBridgeBrowserCompatibility.diagnosticSummary(
                    metrics,
                    view.settings.userAgentString,
                )
                val blankCandidate = CodeBridgeBrowserCompatibility.isBlankPage(metrics) &&
                    !CodeBridgeBrowserCompatibility.shouldSuppressBlankPage(
                        url = currentUrl,
                        popupOpen = popupWebView != null,
                        metrics = metrics,
                    )
                blankProbeCount = if (blankCandidate) blankProbeCount + 1 else 0
                val finishedFor = if (pageFinishedAt > 0L) {
                    System.currentTimeMillis() - pageFinishedAt
                } else {
                    0L
                }
                blankPage = CodeBridgeBrowserCompatibility.shouldShowBlankPage(
                    consecutiveBlankProbes = blankProbeCount,
                    millisSincePageFinished = finishedFor,
                )
                if (!blankCandidate && pageError?.startsWith("Blank page") == true) {
                    pageError = null
                }
            } else if (pageFinishedAt > 0L &&
                System.currentTimeMillis() - pageFinishedAt >= 8_000L &&
                !CodeBridgeBrowserCompatibility.shouldSuppressBlankPage(
                    url = currentUrl,
                    popupOpen = popupWebView != null,
                    metrics = null,
                )
            ) {
                // A page whose JS never answers the probe is also a blank /
                // hung page from the user's point of view; do not stay silent.
                blankPage = true
                pageDiagnostics = "probe=timeout · ready=unknown · Chrome/" +
                    (Regex("""Chrome/([0-9.]+)""")
                        .find(view.settings.userAgentString.orEmpty())
                        ?.groupValues?.getOrNull(1) ?: "unknown")
            }
            if (loading) continue
            if (System.currentTimeMillis() - lastDiagnosticAt >= 15_000L &&
                pageFinishedAt > 0L
            ) {
                runDiagnostics("BOUNDED_PERIODIC_CHECK")
            }
            val healthJson = evaluate(CodeBridgeBrowserScripts.health(adapter))
            if (healthJson != null) {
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
                    updated.origin,
                    updated.conversationId,
                    built?.version,
                    settings.autoSendContext,
                ).joinToString("|")
                if (settings.autoSendContext && trusted && updated.canAutoSend &&
                    diagnosticSnapshot?.automationReadiness ==
                    DiagnosticAutomationReadiness.READY &&
                    built != null && autoAttemptKey != attemptKey
                ) {
                    autoAttemptKey = attemptKey
                    insertContext(send = true, automatic = true)
                }
            }
            if (trusted && nonce != null && diagnosticSnapshot?.captureAllowed == true) {
                val captureJson = evaluate(CodeBridgeBrowserScripts.capture(adapter))
                if (captureJson != null) {
                    val result = captureEngine.observe(
                        CaptureObservation(
                            text = captureJson.optString("text"),
                            generating = captureJson.optBoolean("generating"),
                            observedAtMillis = System.currentTimeMillis(),
                        ),
                    )
                    captureState = result.state
                    if (result.state == CaptureState.VALIDATED && result.protocolText != null) {
                        status = result.message
                        onCaptured(result.protocolText)
                    } else if (result.state == CaptureState.REJECTED) {
                        status = result.message
                    }
                }
            }
            if (view.url != null && view.url != currentUrl) {
                currentUrl = view.url.orEmpty()
                address = currentUrl
            }
        }
    }

    DisposableEffect(lifecycleOwner, webView, popupWebView) {
        val observer = LifecycleEventObserver { _, event ->
            when (CodeBridgeBrowserCompatibility.lifecycleAction(event.name)) {
                CodeBridgeBrowserCompatibility.WebViewLifecycleAction.RESUME -> {
                    lifecycleResumed = true
                    resumeWebViews()
                }
                CodeBridgeBrowserCompatibility.WebViewLifecycleAction.PAUSE -> {
                    lifecycleResumed = false
                    pauseWebViews()
                }
                CodeBridgeBrowserCompatibility.WebViewLifecycleAction.NONE -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            lifecycleResumed = true
            resumeWebViews()
        }
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(projectId) {
        onDispose {
            CookieManager.getInstance().flush()
            pauseWebViews()
            popupWebView?.stopLoading()
            popupWebView?.destroy()
            popupWebView = null
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        }
    }

    Column(modifier.fillMaxSize()) {
        if (!browserExpanded) {
            Row(
                Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { webView?.takeIf { it.canGoBack() }?.goBack() },
                    modifier = Modifier.height(40.dp).widthIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                ) { Text(stringResource(R.string.codebridge_browser_back), fontSize = 12.sp, maxLines = 1) }
                TextButton(
                    onClick = { webView?.takeIf { it.canGoForward() }?.goForward() },
                    modifier = Modifier.height(40.dp).widthIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                ) { Text(stringResource(R.string.codebridge_browser_forward), fontSize = 12.sp, maxLines = 1) }
                TextButton(
                    onClick = { webView?.reload() },
                    modifier = Modifier.height(40.dp).widthIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                ) { Text(stringResource(R.string.codebridge_browser_reload), fontSize = 12.sp, maxLines = 1) }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        placeholder = {
                            Text(
                                stringResource(R.string.codebridge_browser_address),
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        },
                        modifier = Modifier.weight(1f).height(46.dp),
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp),
                    )
                }
                Button(
                    onClick = {
                        val url = normalizeWebUrl(address)
                        if (url == null || !CodeBridgeBrowserCompatibility.isDeepSeekUrl(url)) {
                            status = "CodeBridge browser supports DeepSeek only. / متصفح CodeBridge يدعم DeepSeek فقط."
                        } else {
                            showBrowserDetails = false
                            navigateTo(url)
                        }
                    },
                    modifier = Modifier.height(40.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                ) { Text(stringResource(R.string.codebridge_browser_go), fontSize = 12.sp) }
                TextButton(
                    onClick = {
                        browserExpanded = true
                        showBrowserDetails = false
                        onExpandedChanged(true)
                    },
                    modifier = Modifier.height(40.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                ) { Text(stringResource(R.string.codebridge_browser_expand), fontSize = 12.sp, maxLines = 1) }
            }
            if (loading) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0, 100) / 100f },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    listOf(
                        "${adapter.displayName} · " +
                            "${diagnosticSnapshot?.adapter?.confidence?.name ?: health?.confidence?.name ?: "UNKNOWN"} · " +
                            "page=${diagnosticSnapshot?.pageHealth?.name ?: "UNKNOWN"} · " +
                            "ready=${diagnosticSnapshot?.automationReadiness?.name ?: "UNKNOWN"} · $captureState",
                        status ?: health?.message.orEmpty(),
                    ).filter { it.isNotBlank() }.joinToString(" — "),
                    modifier = Modifier.weight(1f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                OutlinedButton(
                    enabled = trusted &&
                        diagnosticSnapshot?.pageHealth == DiagnosticPageHealth.HEALTHY &&
                        diagnosticSnapshot?.adapter?.visibleComposers == 1 &&
                        diagnosticSnapshot?.loginDetected != true &&
                        diagnosticSnapshot?.captchaDetected != true,
                    onClick = { scope.launch { insertContext(send = false) } },
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) { Text(stringResource(R.string.codebridge_browser_context_short), fontSize = 12.sp) }
                Button(
                    enabled = trusted &&
                        diagnosticSnapshot?.pageHealth == DiagnosticPageHealth.HEALTHY &&
                        diagnosticSnapshot?.adapter?.visibleComposers == 1 &&
                        diagnosticSnapshot?.loginDetected != true &&
                        diagnosticSnapshot?.captchaDetected != true,
                    onClick = { scope.launch { insertContext(send = true) } },
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) { Text(stringResource(R.string.codebridge_browser_send_short), fontSize = 12.sp) }
                TextButton(
                    onClick = { showBrowserDetails = !showBrowserDetails },
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                ) {
                    Text(
                        stringResource(
                            if (showBrowserDetails) {
                                R.string.codebridge_browser_hide_details
                            } else {
                                R.string.codebridge_browser_show_details
                            },
                        ),
                        fontSize = 12.sp,
                        maxLines = 1,
                    )
                }
                TextButton(
                    onClick = { showDiagnostics = true },
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                ) {
                    Text(
                        stringResource(R.string.codebridge_diagnostic_open),
                        fontSize = 12.sp,
                        maxLines = 1,
                    )
                }
            }
        }
        Box(
            Modifier.fillMaxWidth().weight(1f)
                .heightIn(min = CodeBridgeBrowserCompatibility.MIN_BROWSER_HEIGHT_DP.dp),
        ) {
            key(webViewGeneration) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { viewContext ->
                        createCodeBridgeWebView(
                            context = viewContext,
                            initialUrl = pendingInitialUrl.ifBlank { currentUrl.ifBlank { recoveredInitialUrl } },
                            onUrlChanged = { url ->
                                currentUrl = url
                                address = url
                                persistLastUrl(url)
                            },
                            onTitleChanged = { pageTitle = it },
                            onLoadingChanged = { isLoading, value ->
                                loading = isLoading
                                progress = value
                                if (isLoading) {
                                    blankPage = false
                                    blankProbeCount = 0
                                    pageFinishedAt = 0L
                                    pageError = null
                                } else if (pageFinishedAt == 0L) {
                                    pageFinishedAt = System.currentTimeMillis()
                                    webView?.settings?.cacheMode = WebSettings.LOAD_DEFAULT
                                }
                            },
                            onPageError = { message ->
                                pageError = message
                                status = message
                            },
                            onConsoleDiagnostic = { error ->
                                diagnosticJsErrors =
                                    (diagnosticJsErrors + error).takeLast(100)
                                lastConsoleError = error.message
                            },
                            onResourceFailure = { failure ->
                                diagnosticResourceFailures =
                                    (diagnosticResourceFailures + failure).takeLast(100)
                                if (!failure.mainFrame) {
                                    lastSubresourceError =
                                        "${failure.host} ${failure.resourceType} " +
                                            (failure.httpStatus?.let { "HTTP $it" }
                                                ?: failure.errorCode?.toString().orEmpty()) +
                                            " ${failure.description}"
                                }
                            },
                            onMainDocumentStatus = { diagnosticMainDocumentStatus = it },
                            onRendererStatus = { diagnosticRendererStatus = it },
                            onPageStartedAt = { pageStartedAtState.value = it },
                            onPopupEvent = { type, url, detail ->
                                recordPopupEvent(type, url, detail)
                                if (type == "POPUP_REQUESTED" || type == "POPUP_CREATED") {
                                    diagnosticPopupState = "OPENING"
                                }
                            },
                            onRendererGone = {
                                pageError = "The browser renderer stopped and was restarted."
                                status = pageError
                                webView = null
                                webViewGeneration += 1
                            },
                            onStatus = { status = it },
                            onMainFrameNavigationRequest = { url ->
                                val recreate =
                                    CodeBridgeBrowserCompatibility.shouldRecreateWebViewForNavigation(
                                        currentInstanceIsDeepSeek = webViewInstanceIsDeepSeek,
                                        targetUrl = url,
                                        explicitNavigation = false,
                                    )
                                if (recreate) {
                                    // Post so the old WebView is not destroyed
                                    // inside its own navigation callback.
                                    webView?.post { navigateTo(url) }
                                    true
                                } else {
                                    false
                                }
                            },
                        onPopupCreated = { popup ->
                            if (popupWebView != null) closePopup()
                            popupWebView = popup
                            diagnosticPopupState = "OPEN"
                            popupUrl = popup.url.orEmpty()
                            popupTitle = popup.title.orEmpty()
                            blankPage = false
                            pageError = null
                            status = context.getString(R.string.codebridge_browser_auth_popup)
                        },
                        onPopupChanged = { url, title ->
                            popupUrl = url
                            popupTitle = title
                        },
                        onPopupClosed = {
                            recordPopupEvent("POPUP_CLOSE_REQUESTED", popupUrl)
                            closePopup()
                            status = context.getString(R.string.codebridge_browser_auth_popup_closed)
                            webView?.reload()
                            scope.launch {
                                delay(2_500L)
                                runDiagnostics("POPUP_CLOSED_SETTLED")
                            }
                        },
                            onFileChooser = { callback, params ->
                                fileCallback?.onReceiveValue(null)
                                fileCallback = callback
                                runCatching { fileLauncher.launch(params.createIntent()) }
                                    .onFailure {
                                        fileCallback = null
                                        callback.onReceiveValue(null)
                                        status = "File picker could not be opened."
                                    }
                            },
                        ).also {
                            webView = it
                            webViewInstanceIsDeepSeek =
                                CodeBridgeBrowserCompatibility.isDeepSeekUrl(
                                    pendingInitialUrl,
                                )
                            if (lifecycleResumed) {
                                it.onResume()
                                it.resumeTimers()
                            }
                        }
                    },
                    update = { view ->
                        if (webView !== view) webView = view
                        if (lifecycleResumed) view.onResume()
                    },
                    onRelease = { view ->
                        if (webView === view) webView = null
                        view.stopLoading()
                        view.onPause()
                        view.destroy()
                    },
                )
            }
            if (browserExpanded) {
                Card(
                    Modifier.align(Alignment.TopEnd).padding(8.dp)
                        .widthIn(max = 320.dp),
                ) {
                    Row(
                        Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            "${adapter.displayName} · ${health?.confidence?.name ?: "UNKNOWN"}",
                            modifier = Modifier.weight(1f, fill = false),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(
                            onClick = {
                                browserExpanded = false
                                onExpandedChanged(false)
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        ) {
                            Text(
                                stringResource(R.string.codebridge_browser_collapse),
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
            if (!browserExpanded && showBrowserDetails) {
                Card(
                    Modifier.align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .heightIn(max = 430.dp)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Column(
                        Modifier.padding(10.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            "${adapter.displayName} · ${health?.confidence?.name ?: "UNKNOWN"} · $captureState",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                        )
                        Text(
                            listOfNotNull(
                                pageTitle.takeIf { it.isNotBlank() },
                                origin,
                                snapshot?.let {
                                    "context ${it.version} · ${it.entries.size} files · " +
                                        "${it.changedSincePrevious} changed"
                                },
                                if (trusted) "automation origin trusted" else "automation disabled",
                            ).joinToString(" · "),
                            fontSize = 12.sp,
                        )
                        health?.message?.let { Text(it, fontSize = 12.sp) }
                        status?.let {
                            Text(it, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedButton(onClick = { scope.launch { refreshContext() } }) {
                                Text(stringResource(R.string.codebridge_browser_refresh_context))
                            }
                            OutlinedButton(
                                enabled = trusted &&
                                    diagnosticSnapshot?.pageHealth == DiagnosticPageHealth.HEALTHY &&
                                    diagnosticSnapshot?.adapter?.visibleComposers == 1,
                                onClick = { scope.launch { insertContext(send = false) } },
                            ) { Text(stringResource(R.string.codebridge_browser_insert_context)) }
                            Button(
                                enabled = trusted &&
                                    diagnosticSnapshot?.pageHealth == DiagnosticPageHealth.HEALTHY &&
                                    diagnosticSnapshot?.adapter?.visibleComposers == 1,
                                onClick = { scope.launch { insertContext(send = true) } },
                            ) { Text(stringResource(R.string.codebridge_browser_send_context)) }
                            OutlinedButton(onClick = { showDiagnostics = true }) {
                                Text(stringResource(R.string.codebridge_diagnostic_open))
                            }
                            OutlinedButton(onClick = {
                                context.startActivity(
                                    Intent(context, DeepSeekPlainWebViewTestActivity::class.java),
                                )
                            }) {
                                Text(stringResource(R.string.codebridge_deepseek_plain_test_open))
                            }
                            OutlinedButton(onClick = {
                                scope.launch { clearCurrentSiteDataAndReload() }
                            }) { Text(stringResource(R.string.codebridge_browser_clear_site)) }
                        }
                    }
                }
            }
            if (blankPage || pageError != null) {
                Card(
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                    Column(
                    Modifier.padding(12.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                        Text(
                            stringResource(R.string.codebridge_browser_blank_title),
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            pageError ?: stringResource(R.string.codebridge_browser_blank_help),
                            fontSize = 13.sp,
                        )
                        Text(currentUrl, fontSize = 12.sp)
                        pageDiagnostics?.let {
                            Text(
                                stringResource(R.string.codebridge_browser_diagnostics, it),
                                fontSize = 12.sp,
                            )
                        }
                        lastConsoleError?.let {
                            Text(
                                stringResource(R.string.codebridge_browser_console_error, it),
                                fontSize = 12.sp,
                            )
                        }
                        lastSubresourceError?.let {
                            Text(
                                stringResource(R.string.codebridge_browser_resource_error, it),
                                fontSize = 12.sp,
                            )
                        }
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Button(onClick = {
                                pageError = null
                                blankPage = false
                                blankProbeCount = 0
                                pageFinishedAt = 0L
                                if (CodeBridgeBrowserCompatibility.isDeepSeekUrl(currentUrl)) {
                                    navigateTo(currentUrl, explicitRetry = true)
                                } else {
                                    webView?.settings?.cacheMode = WebSettings.LOAD_NO_CACHE
                                    webView?.reload()
                                }
                            }) { Text(stringResource(R.string.codebridge_browser_retry)) }
                            OutlinedButton(onClick = {
                                scope.launch { clearCurrentSiteDataAndReload() }
                            }) { Text(stringResource(R.string.codebridge_browser_clear_site)) }
                            OutlinedButton(onClick = { openExternal() }) {
                                Text(stringResource(R.string.codebridge_browser_open_external))
                            }
                            OutlinedButton(onClick = {
                                clipboard.setText(AnnotatedString(currentUrl))
                                status = "URL copied."
                            }) { Text(stringResource(R.string.codebridge_browser_copy_url)) }
                        }
                    }
                }
            }
            popupWebView?.let { popup ->
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            TextButton(onClick = {
                                if (popup.canGoBack()) popup.goBack() else closePopup()
                            }) { Text(stringResource(R.string.codebridge_browser_back)) }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    popupTitle.ifBlank {
                                        stringResource(R.string.codebridge_browser_auth_popup)
                                    },
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                )
                                Text(popupUrl, fontSize = 11.sp, maxLines = 1)
                            }
                            TextButton(onClick = { closePopup() }) {
                                Text(stringResource(R.string.codebridge_browser_close_popup))
                            }
                        }
                        AndroidView(
                            modifier = Modifier.fillMaxWidth().weight(1f)
                                .heightIn(min = CodeBridgeBrowserCompatibility.MIN_BROWSER_HEIGHT_DP.dp),
                            factory = { popup },
                            update = { view ->
                                if (popupUrl != view.url.orEmpty()) popupUrl = view.url.orEmpty()
                                if (popupTitle != view.title.orEmpty()) {
                                    popupTitle = view.title.orEmpty()
                                }
                            },
                        )
                    }
                }
            }
            if (showDiagnostics) {
                BrowserDiagnosticsDashboard(
                    snapshot = diagnosticSnapshot,
                    sessionCount = diagnosticSessions.size,
                    screenshotReady = diagnosticScreenshot != null,
                    status = diagnosticStatus,
                    onClose = { showDiagnostics = false },
                    onRun = { scope.launch { runDiagnostics("MANUAL") } },
                    onCaptureScreenshot = { captureDiagnosticScreenshot() },
                    onShareScreenshot = { shareDiagnosticScreenshot() },
                    onSaveScreenshot = {
                        saveScreenshotLauncher.launch(
                            "codebridge-browser-${System.currentTimeMillis()}.png",
                        )
                    },
                    onCopySummary = {
                        diagnosticSnapshot?.let {
                            clipboard.setText(AnnotatedString(it.summary()))
                            diagnosticStatus = "Diagnostic summary copied."
                        }
                    },
                    onExportReport = {
                        exportReportLauncher.launch(
                            "codebridge-browser-diagnostics-${System.currentTimeMillis()}.json",
                        )
                    },
                    onClearLogs = {
                        diagnosticSnapshot = null
                        diagnosticSessions = emptyList()
                        diagnosticJsErrors = emptyList()
                        diagnosticResourceFailures = emptyList()
                        diagnosticPopupEvents = emptyList()
                        diagnosticScreenshot?.delete()
                        diagnosticScreenshot = null
                        lastDiagnosticAt = 0L
                        lastDiagnosticKey = null
                        diagnosticStatus = "Diagnostic logs cleared."
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createCodeBridgeWebView(
    context: android.content.Context,
    initialUrl: String,
    onUrlChanged: (String) -> Unit,
    onTitleChanged: (String) -> Unit,
    onLoadingChanged: (Boolean, Int) -> Unit,
    onPageError: (String) -> Unit,
    onConsoleDiagnostic: (DiagnosticJavaScriptError) -> Unit,
    onResourceFailure: (DiagnosticResourceFailure) -> Unit,
    onMainDocumentStatus: (String) -> Unit,
    onRendererStatus: (String) -> Unit,
    onPageStartedAt: (Long) -> Unit,
    onPopupEvent: (String, String, String) -> Unit,
    onRendererGone: () -> Unit,
    onStatus: (String) -> Unit,
    onMainFrameNavigationRequest: (String) -> Boolean,
    onPopupCreated: (WebView) -> Unit,
    onPopupChanged: (String, String) -> Unit,
    onPopupClosed: () -> Unit,
    onFileChooser: (ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams) -> Unit,
): WebView {
    var mainPageStartedAt = 0L
    var appliedMainRenderingPolicy = ""
    fun consoleDiagnostic(message: ConsoleMessage, popup: Boolean): DiagnosticJavaScriptError {
        val raw = message.message().orEmpty()
        val lower = raw.lowercase()
        val category = when {
            "unhandled" in lower && "rejection" in lower -> "UNHANDLED_PROMISE_REJECTION"
            "cross-origin" in lower || "cors" in lower -> "CROSS_ORIGIN"
            "security" in lower || "blocked" in lower || "content security policy" in lower -> "SECURITY"
            "failed to load resource" in lower || "net::" in lower -> "RESOURCE"
            "uncaught" in lower || "typeerror" in lower || "referenceerror" in lower -> "UNCAUGHT_EXCEPTION"
            else -> "CONSOLE_${message.messageLevel().name}"
        }
        val source = message.sourceId().orEmpty()
        val host = runCatching { Uri.parse(source).host }.getOrNull().orEmpty()
        val now = System.currentTimeMillis()
        return DiagnosticJavaScriptError(
            timestampMillis = now,
            category = category,
            message = BrowserDiagnostics.sanitizeText(raw, 300),
            sourceHost = host,
            line = message.lineNumber().takeIf { it > 0 },
            column = null,
            phase = when {
                popup -> "POPUP"
                mainPageStartedAt > 0L && now - mainPageStartedAt <= 10_000L -> "INITIALIZATION"
                else -> "INTERACTION_OR_LATER"
            },
            level = message.messageLevel().name,
        )
    }
    fun resourceFailure(
        url: String,
        mainFrame: Boolean,
        httpStatus: Int?,
        errorCode: Int?,
        description: String,
        sslError: Boolean = false,
        mimeType: String? = null,
    ): DiagnosticResourceFailure {
        val sanitized = BrowserDiagnostics.sanitizeUrl(url)
        val host = runCatching { Uri.parse(url).host }.getOrNull().orEmpty()
        val type = BrowserDiagnostics.resourceType(url, mimeType)
        return DiagnosticResourceFailure(
            timestampMillis = System.currentTimeMillis(),
            url = sanitized,
            host = host,
            resourceType = type,
            mainFrame = mainFrame,
            httpStatus = httpStatus,
            errorCode = errorCode,
            description = BrowserDiagnostics.sanitizeText(description, 220),
            sslError = sslError,
            authOrCaptchaLikely = type in setOf("AUTH", "CAPTCHA") ||
                host.contains("accounts.google") || host.contains("turnstile") ||
                host.contains("captcha") || host.contains("challenge"),
        )
    }
    CookieManager.getInstance().setAcceptCookie(true)
    WebView.setWebContentsDebuggingEnabled(
        CodeBridgeBrowserCompatibility.webContentsDebuggingEnabled(
            (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
        ),
    )
    onRendererStatus("HEALTHY")
    return WebView(context).apply {
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        // DeepSeek's sign-in/Turnstile page can stay blank when WebView's
        // `; wv` / Version tokens are present. Keep the real Chromium UA,
        // removing only those embedded-WebView markers.
        settings.userAgentString = CodeBridgeBrowserCompatibility.browserUserAgent(
            WebSettings.getDefaultUserAgent(context),
        )
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.loadsImagesAutomatically = true
        settings.mediaPlaybackRequiresUserGesture = true
        // Diagnostics proved disabling wide viewport makes JS report the
        // physical 1080px width instead of about 384 CSS px. Enable the
        // site's device-width viewport without overview zoom-out.
        settings.useWideViewPort = CodeBridgeBrowserCompatibility.USE_WIDE_VIEW_PORT
        settings.loadWithOverviewMode = CodeBridgeBrowserCompatibility.LOAD_WITH_OVERVIEW_MODE
        setInitialScale(CodeBridgeBrowserCompatibility.INITIAL_SCALE_PERCENT)
        settings.textZoom = 100
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.layoutAlgorithm = WebSettings.LayoutAlgorithm.NORMAL
        settings.blockNetworkLoads = false
        settings.blockNetworkImage = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            settings.forceDark = WebSettings.FORCE_DARK_OFF
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            settings.isAlgorithmicDarkeningAllowed = false
        }
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        setBackgroundColor(Color.WHITE)
        // 1216: hardware layer + IMPORTANT renderer priority for every
        // provider. DeepSeek additionally gets a fresh instance, explicit
        // lifecycle resume, and multiple windows disabled at creation.
        appliedMainRenderingPolicy = applyCodeBridgeRenderingPolicy(
            this,
            initialUrl,
            appliedMainRenderingPolicy,
        )
        isVerticalScrollBarEnabled = true
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        @Suppress("DEPRECATION")
        settings.allowFileAccessFromFileURLs = false
        @Suppress("DEPRECATION")
        settings.allowUniversalAccessFromFileURLs = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.safeBrowsingEnabled = true
        // Sign-in providers may use window.open. A real child WebView is
        // created below so window.opener survives; routing the popup URL
        // into this main WebView breaks Google Identity Services with
        // "window.opener is null" on accounts.google.com/gsi/transform.
        // No JS bridge is exposed to either window.
        settings.setSupportMultipleWindows(
            CodeBridgeBrowserCompatibility.supportMultipleWindowsForUrl(initialUrl),
        )
        settings.javaScriptCanOpenWindowsAutomatically =
            CodeBridgeBrowserCompatibility.javaScriptCanOpenWindowsAutomaticallyForUrl(initialUrl)
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (request.isForMainFrame) {
                    appliedMainRenderingPolicy = applyCodeBridgeRenderingPolicy(
                        view,
                        uri.toString(),
                        appliedMainRenderingPolicy,
                    )
                }
                if (request.isForMainFrame &&
                    (uri.scheme == "https" || uri.scheme == "http") &&
                    onMainFrameNavigationRequest(uri.toString())
                ) {
                    return true
                }
                if (request.isForMainFrame &&
                    CodeBridgeBrowserCompatibility.mainFrameNavigation(uri.toString()) ==
                    CodeBridgeBrowserCompatibility.MainFrameNavigation.BLOCK_GOOGLE_GSI_TRANSFORM
                ) {
                    // GSI transform only talks to its opener. If it reaches the
                    // main frame (One Tap auto-popup / stale restore), stay on
                    // the provider page so email login remains available.
                    onPopupEvent(
                        "GOOGLE_GSI_MAIN_FRAME_BLOCKED",
                        uri.toString(),
                        "Existing v3 behavior preserved",
                    )
                    onStatus(context.getString(R.string.codebridge_browser_gsi_blocked))
                    return true
                }
                return if (uri.scheme in setOf("https", "http")) {
                    false
                } else {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }.onFailure { onStatus("External link could not be opened.") }
                    true
                }
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                appliedMainRenderingPolicy = applyCodeBridgeRenderingPolicy(
                    view,
                    url,
                    appliedMainRenderingPolicy,
                )
                mainPageStartedAt = System.currentTimeMillis()
                onPageStartedAt(mainPageStartedAt)
                onMainDocumentStatus("LOADING")
                onPopupEvent("MAIN_NAVIGATION_STARTED", url, "")
                onLoadingChanged(true, 0)
                onUrlChanged(url)
            }

            override fun onPageFinished(view: WebView, url: String) {
                appliedMainRenderingPolicy = applyCodeBridgeRenderingPolicy(
                    view,
                    url,
                    appliedMainRenderingPolicy,
                )
                onMainDocumentStatus("LOADED")
                onPopupEvent("MAIN_NAVIGATION_FINISHED", url, "")
                onLoadingChanged(false, 100)
                onUrlChanged(url)
                if (Uri.parse(url).host == "chat.deepseek.com") {
                    // DeepSeek owns its sign-in layout. A previous injected
                    // height:auto/min-height:0 stylesheet collapsed its
                    // full-height shell to a white page, so only nudge the
                    // native surface to repaint; never restyle the form.
                    view.requestLayout()
                    view.invalidate()
                    view.onResume()
                    view.resumeTimers()
                }
                CookieManager.getInstance().flush()
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                appliedMainRenderingPolicy = applyCodeBridgeRenderingPolicy(
                    view,
                    url,
                    appliedMainRenderingPolicy,
                )
                onPopupEvent(
                    if (isReload) "MAIN_RELOAD_HISTORY" else "MAIN_REDIRECT_OR_HISTORY",
                    url,
                    "",
                )
                onUrlChanged(url)
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: SslError,
            ) {
                handler.cancel()
                onMainDocumentStatus("FAILED_SSL")
                onResourceFailure(
                    resourceFailure(
                        url = error.url.orEmpty(),
                        mainFrame = true,
                        httpStatus = null,
                        errorCode = error.primaryError,
                        description = "SSL error ${error.primaryError}; certificate validation was not bypassed",
                        sslError = true,
                    ),
                )
                onPageError("Blocked a page with an invalid TLS certificate.")
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                onResourceFailure(
                    resourceFailure(
                        url = request.url.toString(),
                        mainFrame = request.isForMainFrame,
                        httpStatus = null,
                        errorCode = error.errorCode,
                        description = error.description?.toString().orEmpty(),
                    ),
                )
                if (request.isForMainFrame) {
                    onMainDocumentStatus("FAILED_${error.errorCode}")
                    onLoadingChanged(false, 100)
                    onPageError(
                        "Page failed to load (${error.errorCode}): " +
                            (error.description?.toString().orEmpty().ifBlank { "network error" }),
                    )
                }
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse,
            ) {
                if (errorResponse.statusCode >= 400) {
                    onResourceFailure(
                        resourceFailure(
                            url = request.url.toString(),
                            mainFrame = request.isForMainFrame,
                            httpStatus = errorResponse.statusCode,
                            errorCode = null,
                            description = errorResponse.reasonPhrase.orEmpty(),
                            mimeType = errorResponse.mimeType,
                        ),
                    )
                }
                if (request.isForMainFrame && errorResponse.statusCode >= 400) {
                    onMainDocumentStatus("HTTP_${errorResponse.statusCode}")
                    onPageError("Page returned HTTP ${errorResponse.statusCode}.")
                } else if (request.isForMainFrame) {
                    onMainDocumentStatus("HTTP_${errorResponse.statusCode}")
                }
            }

            override fun onRenderProcessGone(
                view: WebView,
                detail: RenderProcessGoneDetail,
            ): Boolean {
                onRendererStatus(
                    if (detail.didCrash()) "CRASHED" else "TERMINATED_BY_SYSTEM",
                )
                onPopupEvent(
                    "MAIN_RENDERER_GONE",
                    view.url.orEmpty(),
                    if (detail.didCrash()) "didCrash=true" else "didCrash=false",
                )
                onRendererGone()
                return true
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                onLoadingChanged(newProgress < 100, newProgress)
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                onTitleChanged(title.orEmpty())
            }

            override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                if (consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR ||
                    consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.WARNING
                ) {
                    onConsoleDiagnostic(consoleDiagnostic(consoleMessage, popup = false))
                }
                return true
            }

            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message?,
            ): Boolean {
                onPopupEvent(
                    "POPUP_REQUESTED",
                    view.url.orEmpty(),
                    "isDialog=$isDialog userGesture=$isUserGesture",
                )
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: run {
                    onPopupEvent("POPUP_CREATION_FAILED", view.url.orEmpty(), "No WebViewTransport")
                    return false
                }
                val popup = WebView(context)
                var appliedPopupRenderingPolicy = ""
                onPopupEvent("POPUP_CHILD_CREATED", view.url.orEmpty(), "")
                configureAuthPopup(popup, context, view.settings.userAgentString)
                popup.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        popupView: WebView,
                        request: WebResourceRequest,
                    ): Boolean {
                        val uri = request.url
                        if (request.isForMainFrame) {
                            appliedPopupRenderingPolicy = applyCodeBridgeRenderingPolicy(
                                popupView,
                                uri.toString(),
                                appliedPopupRenderingPolicy,
                            )
                        }
                        onPopupEvent(
                            "POPUP_NAVIGATION_REQUESTED",
                            uri.toString(),
                            "mainFrame=${request.isForMainFrame}",
                        )
                        return if (uri.scheme in setOf("https", "http")) {
                            false
                        } else {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, uri)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }.onFailure { onStatus("External link could not be opened.") }
                            true
                        }
                    }

                    override fun onPageStarted(popupView: WebView, url: String, favicon: Bitmap?) {
                        appliedPopupRenderingPolicy = applyCodeBridgeRenderingPolicy(
                            popupView,
                            url,
                            appliedPopupRenderingPolicy,
                        )
                        onPopupEvent("POPUP_NAVIGATION_STARTED", url, "")
                        onPopupChanged(url, popupView.title.orEmpty())
                    }

                    override fun onPageFinished(popupView: WebView, url: String) {
                        appliedPopupRenderingPolicy = applyCodeBridgeRenderingPolicy(
                            popupView,
                            url,
                            appliedPopupRenderingPolicy,
                        )
                        onPopupEvent(
                            "POPUP_PAGE_LOADED",
                            url,
                            "size=${popupView.width}x${popupView.height} attached=${popupView.isAttachedToWindow}",
                        )
                        onPopupChanged(url, popupView.title.orEmpty())
                        CookieManager.getInstance().flush()
                    }

                    override fun doUpdateVisitedHistory(
                        popupView: WebView,
                        url: String,
                        isReload: Boolean,
                    ) {
                        appliedPopupRenderingPolicy = applyCodeBridgeRenderingPolicy(
                            popupView,
                            url,
                            appliedPopupRenderingPolicy,
                        )
                        onPopupEvent(
                            if (isReload) "POPUP_RELOAD_HISTORY" else "POPUP_REDIRECT_OR_HISTORY",
                            url,
                            "",
                        )
                        onPopupChanged(url, popupView.title.orEmpty())
                    }

                    override fun onReceivedError(
                        popupView: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError,
                    ) {
                        onResourceFailure(
                            resourceFailure(
                                url = request.url.toString(),
                                mainFrame = request.isForMainFrame,
                                httpStatus = null,
                                errorCode = error.errorCode,
                                description = "Popup: " + error.description?.toString().orEmpty(),
                            ),
                        )
                    }

                    override fun onReceivedHttpError(
                        popupView: WebView,
                        request: WebResourceRequest,
                        errorResponse: WebResourceResponse,
                    ) {
                        if (errorResponse.statusCode >= 400) {
                            onResourceFailure(
                                resourceFailure(
                                    url = request.url.toString(),
                                    mainFrame = request.isForMainFrame,
                                    httpStatus = errorResponse.statusCode,
                                    errorCode = null,
                                    description = "Popup: " + errorResponse.reasonPhrase.orEmpty(),
                                    mimeType = errorResponse.mimeType,
                                ),
                            )
                        }
                    }

                    override fun onReceivedSslError(
                        popupView: WebView,
                        handler: SslErrorHandler,
                        error: SslError,
                    ) {
                        handler.cancel()
                        onResourceFailure(
                            resourceFailure(
                                url = error.url.orEmpty(),
                                mainFrame = true,
                                httpStatus = null,
                                errorCode = error.primaryError,
                                description = "Popup SSL error; certificate validation was not bypassed",
                                sslError = true,
                            ),
                        )
                        onStatus("Blocked a sign-in page with an invalid TLS certificate.")
                    }

                    override fun onRenderProcessGone(
                        popupView: WebView,
                        detail: RenderProcessGoneDetail,
                    ): Boolean {
                        onPopupEvent(
                            "POPUP_RENDERER_GONE",
                            popupView.url.orEmpty(),
                            if (detail.didCrash()) "didCrash=true" else "didCrash=false",
                        )
                        onPopupClosed()
                        return true
                    }
                }
                popup.webChromeClient = object : WebChromeClient() {
                    override fun onReceivedTitle(popupView: WebView, title: String?) {
                        onPopupChanged(popupView.url.orEmpty(), title.orEmpty())
                    }

                    override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                        if (consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR ||
                            consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.WARNING
                        ) {
                            onConsoleDiagnostic(consoleDiagnostic(consoleMessage, popup = true))
                        }
                        return true
                    }

                    override fun onCloseWindow(popupView: WebView) {
                        onPopupEvent("POPUP_WINDOW_CLOSE", popupView.url.orEmpty(), "")
                        onPopupClosed()
                    }

                    override fun onCreateWindow(
                        popupView: WebView,
                        isDialog: Boolean,
                        isUserGesture: Boolean,
                        resultMsg: android.os.Message?,
                    ): Boolean {
                        // Nested auth windows reuse the visible popup rather
                        // than destroying the opener chain.
                        onPopupEvent(
                            "POPUP_NESTED_REQUESTED",
                            popupView.url.orEmpty(),
                            "Existing popup reused; routing unchanged",
                        )
                        val nestedTransport =
                            resultMsg?.obj as? WebView.WebViewTransport ?: return false
                        nestedTransport.webView = popupView
                        resultMsg.sendToTarget()
                        return true
                    }

                    override fun onShowFileChooser(
                        popupView: WebView,
                        filePathCallback: ValueCallback<Array<Uri>>,
                        fileChooserParams: FileChooserParams,
                    ): Boolean {
                        onFileChooser(filePathCallback, fileChooserParams)
                        return true
                    }
                }
                popup.setDownloadListener { url, _, _, _, _ ->
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }.onFailure { onStatus("Download link could not be opened externally.") }
                }
                // Attach in Compose first, then hand the child to WebView.
                // This preserves the opener relationship for GSI/OAuth.
                onPopupCreated(popup)
                transport.webView = popup
                resultMsg.sendToTarget()
                onPopupEvent(
                    "POPUP_TRANSPORT_CONNECTED",
                    view.url.orEmpty(),
                    "Child WebView attached through existing v3 flow",
                )
                return true
            }

            override fun onCloseWindow(view: WebView) {
                onPopupEvent("MAIN_WINDOW_CLOSE", view.url.orEmpty(), "")
                onPopupClosed()
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams,
            ): Boolean {
                onFileChooser(filePathCallback, fileChooserParams)
                return true
            }
        }
        setDownloadListener { url, _, _, _, _ ->
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.onFailure { onStatus("Download link could not be opened externally.") }
        }
        loadUrl(initialUrl)
    }
}

/**
 * Applies the host-scoped browser policy once per actual policy change.
 * Every provider uses the hardware layer and IMPORTANT renderer priority.
 * DeepSeek disables multiple windows; other providers keep OAuth popups.
 */
private fun applyCodeBridgeRenderingPolicy(
    view: WebView,
    url: String?,
    currentPolicyKey: String,
): String {
    val layer = CodeBridgeBrowserCompatibility.renderingLayerForUrl(url)
    val priority = CodeBridgeBrowserCompatibility.rendererPriorityPolicyForUrl(url)
    val multipleWindows = CodeBridgeBrowserCompatibility.supportMultipleWindowsForUrl(url)
    val policyKey = "${layer.name}:$priority:multipleWindows=$multipleWindows"
    val desiredLayerType = View.LAYER_TYPE_HARDWARE
    if (policyKey == currentPolicyKey && view.layerType == desiredLayerType &&
        view.settings.supportMultipleWindows() == multipleWindows
    ) {
        return policyKey
    }
    view.setLayerType(desiredLayerType, null)
    view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
    view.settings.setSupportMultipleWindows(multipleWindows)
    view.settings.javaScriptCanOpenWindowsAutomatically =
        CodeBridgeBrowserCompatibility.javaScriptCanOpenWindowsAutomaticallyForUrl(url)
    view.requestLayout()
    view.invalidate()
    return policyKey
}

@SuppressLint("SetJavaScriptEnabled")
private fun configureAuthPopup(popup: WebView, context: android.content.Context, userAgent: String?) {
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(popup, true)
    popup.settings.userAgentString = userAgent
        ?: CodeBridgeBrowserCompatibility.browserUserAgent(WebSettings.getDefaultUserAgent(context))
    popup.settings.javaScriptEnabled = true
    popup.settings.domStorageEnabled = true
    popup.settings.databaseEnabled = true
    popup.settings.cacheMode = WebSettings.LOAD_DEFAULT
    popup.settings.loadsImagesAutomatically = true
    popup.settings.mediaPlaybackRequiresUserGesture = true
    popup.settings.useWideViewPort = CodeBridgeBrowserCompatibility.USE_WIDE_VIEW_PORT
    popup.settings.loadWithOverviewMode = CodeBridgeBrowserCompatibility.LOAD_WITH_OVERVIEW_MODE
    popup.setInitialScale(CodeBridgeBrowserCompatibility.INITIAL_SCALE_PERCENT)
    popup.settings.textZoom = 100
    popup.settings.setSupportZoom(true)
    popup.settings.builtInZoomControls = true
    popup.settings.displayZoomControls = false
    popup.settings.layoutAlgorithm = WebSettings.LayoutAlgorithm.NORMAL
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        @Suppress("DEPRECATION")
        popup.settings.forceDark = WebSettings.FORCE_DARK_OFF
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        popup.settings.isAlgorithmicDarkeningAllowed = false
    }
    popup.layoutDirection = View.LAYOUT_DIRECTION_LTR
    popup.setBackgroundColor(Color.WHITE)
    popup.setLayerType(View.LAYER_TYPE_HARDWARE, null)
    popup.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
    popup.settings.allowFileAccess = false
    popup.settings.allowContentAccess = false
    @Suppress("DEPRECATION")
    popup.settings.allowFileAccessFromFileURLs = false
    @Suppress("DEPRECATION")
    popup.settings.allowUniversalAccessFromFileURLs = false
    popup.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    popup.settings.safeBrowsingEnabled = true
    popup.settings.setSupportMultipleWindows(true)
    popup.settings.javaScriptCanOpenWindowsAutomatically = true
}

private fun clearCookiesFor(origin: String?) {
    if (origin.isNullOrBlank()) return
    val manager = CookieManager.getInstance()
    val host = Uri.parse(origin).host ?: return
    val cookieHeader = manager.getCookie(origin).orEmpty()
    val names = cookieHeader.split(';').mapNotNull {
        it.substringBefore('=').trim().takeIf(String::isNotBlank)
    }
    val domains = generateSequence(host) { current ->
        current.substringAfter('.', "").takeIf { it.contains('.') }
    }.toList()
    names.forEach { name ->
        domains.forEach { domain ->
            manager.setCookie(origin, "$name=; Max-Age=0; Path=/; Domain=$domain")
            manager.setCookie(origin, "$name=; Max-Age=0; Path=/")
        }
    }
}

private fun newNonce(): String = ByteArray(6).also { SecureRandom().nextBytes(it) }
    .joinToString("") { "%02x".format(it.toInt() and 0xff) }
