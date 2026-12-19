package com.jarves.mh.codebridge.browser

import java.net.URI
import java.net.URLDecoder
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

/**
 * Diagnostic-only evidence model for the CodeBridge embedded browser.
 *
 * This layer deliberately separates visual page health, adapter element
 * detection, and automation readiness. DOM matches alone never prove that a
 * provider page is usable.
 */
enum class DiagnosticPageHealth { HEALTHY, DEGRADED, FAILED, UNKNOWN }
enum class DiagnosticAdapterHealth { HEALTHY, DEGRADED, FAILED, UNKNOWN }
enum class DiagnosticAutomationReadiness { READY, NOT_READY, NEEDS_MANUAL_INSPECTION }

data class DiagnosticNativeWebView(
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val widthDp: Double = 0.0,
    val heightDp: Double = 0.0,
    val visibility: String = "UNKNOWN",
    val attached: Boolean = false,
    val density: Double = 0.0,
    val screenWidthPx: Int = 0,
    val screenHeightPx: Int = 0,
    val layoutWidthPx: Int = 0,
    val layoutHeightPx: Int = 0,
    val layerType: String = "UNKNOWN",
    val renderingExperiment: String = "NONE",
    val deepSeekSoftwareLayerActive: Boolean = false,
    val rendererPriorityPolicy: String = "UNKNOWN",
    val supportMultipleWindows: Boolean = true,
    val javaScriptCanOpenWindowsAutomatically: Boolean = true,
    val lifecycleResumed: Boolean = false,
    val webViewGeneration: Int = 0,
    val providerTransitionCount: Int = 0,
    val freshDeepSeekInstance: Boolean = false,
    val plainParityActive: Boolean = false,
    val automaticScriptsSuppressed: Boolean = false,
    val userAgentHasWebViewMarker: Boolean = false,
    val url: String = "",
    val title: String = "",
    val userAgent: String = "",
    val loadingProgress: Int = 0,
    val loading: Boolean = false,
    val rendererStatus: String = "UNKNOWN",
    val mainDocumentStatus: String = "UNKNOWN",
)

data class DiagnosticViewport(
    val innerWidth: Int = 0,
    val innerHeight: Int = 0,
    val outerWidth: Int = 0,
    val outerHeight: Int = 0,
    val devicePixelRatio: Double = 0.0,
    val documentClientWidth: Int = 0,
    val documentClientHeight: Int = 0,
    val bodyClientWidth: Int = 0,
    val bodyClientHeight: Int = 0,
    val scrollX: Double = 0.0,
    val scrollY: Double = 0.0,
    val readyState: String = "",
    val visibilityState: String = "",
    val url: String = "",
    val domElementCount: Int = 0,
    val visibleElementCount: Int = 0,
    val inViewportVisibleElementCount: Int = 0,
    val interactiveElementCount: Int = 0,
    val inViewportInteractiveCount: Int = 0,
    val inViewportEditableCount: Int = 0,
    val inViewportTextLength: Int = 0,
    val bodyTextLength: Int = 0,
    val iframeCount: Int = 0,
    val shadowRootCount: Int = 0,
    val offscreenVisibleCount: Int = 0,
    val resourceTimingCount: Int = 0,
    val openerAvailable: Boolean = false,
    val documentHasFocus: Boolean = false,
    val activeElementTag: String = "",
    val activeElementType: String = "",
    val activeElementRole: String = "",
    val anomalies: List<String> = emptyList(),
)

data class DiagnosticElement(
    val kind: String,
    val tagName: String,
    val role: String,
    val label: String,
    val placeholder: String,
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
    val width: Double,
    val height: Double,
    val display: String,
    val visibility: String,
    val opacity: Double,
    val insideViewport: Boolean,
    val intersectsViewport: Boolean,
    val nonZeroDimensions: Boolean,
    val disabled: Boolean,
    val editable: Boolean,
    val coveredBy: String?,
    val associatedWithComposer: Boolean = false,
    val inputType: String = "",
    val color: String = "",
    val backgroundColor: String = "",
) {
    val visuallyUsable: Boolean
        get() = display != "none" && visibility != "hidden" && opacity > 0.05 &&
            nonZeroDimensions && intersectsViewport && coveredBy == null
}

data class DiagnosticOverlay(
    val tagName: String,
    val role: String,
    val label: String,
    val left: Double,
    val top: Double,
    val width: Double,
    val height: Double,
    val viewportAreaRatio: Double,
    val position: String,
    val zIndex: String,
    val opacity: Double,
    val backgroundColor: String,
    val pointerEvents: String,
    val coversComposer: Boolean,
    val coversAuthControl: Boolean,
) {
    val classification: String
        get() = BrowserDiagnostics.classifyOverlay(this)

    val blocking: Boolean
        get() = BrowserDiagnostics.isBlockingOverlay(this)

    val guidance: String
        get() = BrowserDiagnostics.overlayGuidance(classification)
}

data class DiagnosticJavaScriptError(
    val timestampMillis: Long,
    val category: String,
    val message: String,
    val sourceHost: String,
    val line: Int?,
    val column: Int?,
    val phase: String,
    val level: String,
)

data class DiagnosticResourceFailure(
    val timestampMillis: Long,
    val url: String,
    val host: String,
    val resourceType: String,
    val mainFrame: Boolean,
    val httpStatus: Int?,
    val errorCode: Int?,
    val description: String,
    val sslError: Boolean = false,
    val authOrCaptchaLikely: Boolean = false,
)

data class DiagnosticPopupEvent(
    val timestampMillis: Long,
    val type: String,
    val url: String,
    val detail: String = "",
)

data class DiagnosticAdapterState(
    val adapterId: String,
    val adapterName: String,
    val adapterVersion: String,
    val health: DiagnosticAdapterHealth,
    val composerCandidates: Int,
    val visibleComposers: Int,
    val enabledComposers: Int,
    val sendCandidates: Int,
    val visibleSendButtons: Int,
    val enabledSendButtons: Int,
    val responseCandidates: Int,
    val visibleResponses: Int,
    val conversationIdAvailable: Boolean,
    val loginDetected: Boolean,
    val generating: Boolean,
    val captchaDetected: Boolean,
    val confidence: AdapterConfidence,
    val confidenceReasons: List<String>,
)

data class BrowserDiagnosticSnapshot(
    val sessionId: String,
    val timestampMillis: Long,
    val trigger: String,
    val provider: String,
    val appVersion: String,
    val browserVersion: String,
    val nativeWebView: DiagnosticNativeWebView,
    val viewport: DiagnosticViewport?,
    val pageHealth: DiagnosticPageHealth,
    val pageReasons: List<String>,
    val blankPage: Boolean,
    val headerOnly: Boolean,
    val partiallyRendered: Boolean,
    val hiddenOrOffscreen: Boolean,
    val overlayDetected: Boolean,
    val loginDetected: Boolean,
    val captchaDetected: Boolean,
    val adapter: DiagnosticAdapterState,
    val automationReadiness: DiagnosticAutomationReadiness,
    val automationReasons: List<String>,
    val captureAllowed: Boolean,
    val elements: List<DiagnosticElement>,
    val overlays: List<DiagnosticOverlay>,
    val javaScriptErrors: List<DiagnosticJavaScriptError>,
    val resourceFailures: List<DiagnosticResourceFailure>,
    val popupEvents: List<DiagnosticPopupEvent>,
    val popupState: String,
    val popupWidthPx: Int,
    val popupHeightPx: Int,
    val popupVisible: Boolean,
    val authenticationStatus: String,
    val limitations: List<String>,
) {
    fun summary(): String = buildString {
        appendLine("CodeBridge Browser Diagnostic")
        appendLine("Provider: $provider")
        appendLine("URL: ${nativeWebView.url}")
        appendLine("Page health: $pageHealth (${pageReasons.joinToString()})")
        appendLine("Adapter health: ${adapter.health} · confidence ${adapter.confidence}")
        appendLine(
            "Composer candidates/visible/enabled: " +
                "${adapter.composerCandidates}/${adapter.visibleComposers}/${adapter.enabledComposers}",
        )
        appendLine(
            "Send candidates/visible/enabled: " +
                "${adapter.sendCandidates}/${adapter.visibleSendButtons}/${adapter.enabledSendButtons}",
        )
        val authElements = elements.filter { it.kind.startsWith("AUTH_") }
        if (authElements.isNotEmpty() || loginDetected) {
            appendLine(
                "Auth controls candidates/visually usable: " +
                    "${authElements.size}/${authElements.count { it.visuallyUsable }}",
            )
        }
        appendLine("Automation readiness: $automationReadiness (${automationReasons.joinToString()})")
        appendLine(
            "Native WebView: ${nativeWebView.widthPx}x${nativeWebView.heightPx}px · " +
                "JS viewport: ${viewport?.innerWidth ?: 0}x${viewport?.innerHeight ?: 0}",
        )
        appendLine(
            "Rendering layer: ${nativeWebView.layerType} · experiment=" +
                "${nativeWebView.renderingExperiment} · DeepSeek software active=" +
                "${nativeWebView.deepSeekSoftwareLayerActive} · renderer priority=" +
                "${nativeWebView.rendererPriorityPolicy} · multipleWindows=" +
                "${nativeWebView.supportMultipleWindows} · lifecycleResumed=" +
                "${nativeWebView.lifecycleResumed} · generation=" +
                "${nativeWebView.webViewGeneration} · transitions=" +
                "${nativeWebView.providerTransitionCount} · freshDeepSeek=" +
                nativeWebView.freshDeepSeekInstance +
                " · plainParity=${nativeWebView.plainParityActive}" +
                " · autoScriptsSuppressed=${nativeWebView.automaticScriptsSuppressed}" +
                " · uaWebViewMarker=${nativeWebView.userAgentHasWebViewMarker}",
        )
        appendLine(
            "Focus: documentHasFocus=${viewport?.documentHasFocus ?: false} · " +
                "active=${viewport?.activeElementTag.orEmpty().ifBlank { "none" }}" +
                (viewport?.activeElementType.orEmpty().takeIf { it.isNotBlank() }
                    ?.let { " type=$it" } ?: "") +
                " · visibility=${viewport?.visibilityState.orEmpty().ifBlank { "unknown" }}",
        )
        appendLine(
            "Visible/interactive/editable in viewport: " +
                "${viewport?.inViewportVisibleElementCount ?: 0}/" +
                "${viewport?.inViewportInteractiveCount ?: 0}/" +
                "${viewport?.inViewportEditableCount ?: 0}",
        )
        appendLine("JS errors: ${javaScriptErrors.size} · resource failures: ${resourceFailures.size}")
        appendLine("Popup: $popupState · authentication: $authenticationStatus")
        append("Session: $sessionId · ${Instant.ofEpochMilli(timestampMillis)}")
    }

    fun toJson(): JSONObject {
        val page = JSONObject()
            .put("url", nativeWebView.url)
            .put("title", nativeWebView.title)
            .put("readyState", viewport?.readyState ?: JSONObject.NULL)
            .put("health", pageHealth.name)
            .put("reasons", JSONArray(pageReasons))
            .put("blankPage", blankPage)
            .put("headerOnly", headerOnly)
            .put("partiallyRendered", partiallyRendered)
            .put("hiddenOrOffscreen", hiddenOrOffscreen)
            .put("overlayDetected", overlayDetected)
            .put("loginDetected", loginDetected)
            .put("captchaDetected", captchaDetected)
        val native = JSONObject()
            .put("widthPx", nativeWebView.widthPx)
            .put("heightPx", nativeWebView.heightPx)
            .put("widthDp", nativeWebView.widthDp)
            .put("heightDp", nativeWebView.heightDp)
            .put("visibility", nativeWebView.visibility)
            .put("attached", nativeWebView.attached)
            .put("density", nativeWebView.density)
            .put("screenWidthPx", nativeWebView.screenWidthPx)
            .put("screenHeightPx", nativeWebView.screenHeightPx)
            .put("layoutWidthPx", nativeWebView.layoutWidthPx)
            .put("layoutHeightPx", nativeWebView.layoutHeightPx)
            .put("layerType", nativeWebView.layerType)
            .put("renderingExperiment", nativeWebView.renderingExperiment)
            .put("deepSeekSoftwareLayerActive", nativeWebView.deepSeekSoftwareLayerActive)
            .put("rendererPriorityPolicy", nativeWebView.rendererPriorityPolicy)
            .put("supportMultipleWindows", nativeWebView.supportMultipleWindows)
            .put(
                "javaScriptCanOpenWindowsAutomatically",
                nativeWebView.javaScriptCanOpenWindowsAutomatically,
            )
            .put("lifecycleResumed", nativeWebView.lifecycleResumed)
            .put("webViewGeneration", nativeWebView.webViewGeneration)
            .put("providerTransitionCount", nativeWebView.providerTransitionCount)
            .put("freshDeepSeekInstance", nativeWebView.freshDeepSeekInstance)
            .put("plainParityActive", nativeWebView.plainParityActive)
            .put("automaticScriptsSuppressed", nativeWebView.automaticScriptsSuppressed)
            .put("userAgentHasWebViewMarker", nativeWebView.userAgentHasWebViewMarker)
            .put("userAgent", nativeWebView.userAgent)
            .put("loadingProgress", nativeWebView.loadingProgress)
            .put("loading", nativeWebView.loading)
            .put("rendererStatus", nativeWebView.rendererStatus)
            .put("mainDocumentStatus", nativeWebView.mainDocumentStatus)
        val viewportJson = viewport?.let {
            JSONObject()
                .put("innerWidth", it.innerWidth)
                .put("innerHeight", it.innerHeight)
                .put("outerWidth", it.outerWidth)
                .put("outerHeight", it.outerHeight)
                .put("devicePixelRatio", it.devicePixelRatio)
                .put("documentClientWidth", it.documentClientWidth)
                .put("documentClientHeight", it.documentClientHeight)
                .put("bodyClientWidth", it.bodyClientWidth)
                .put("bodyClientHeight", it.bodyClientHeight)
                .put("scrollX", it.scrollX)
                .put("scrollY", it.scrollY)
                .put("readyState", it.readyState)
                .put("visibilityState", it.visibilityState)
                .put("url", it.url)
                .put("domElementCount", it.domElementCount)
                .put("visibleElementCount", it.visibleElementCount)
                .put("inViewportVisibleElementCount", it.inViewportVisibleElementCount)
                .put("interactiveElementCount", it.interactiveElementCount)
                .put("inViewportInteractiveCount", it.inViewportInteractiveCount)
                .put("inViewportEditableCount", it.inViewportEditableCount)
                .put("inViewportTextLength", it.inViewportTextLength)
                .put("bodyTextLength", it.bodyTextLength)
                .put("iframeCount", it.iframeCount)
                .put("shadowRootCount", it.shadowRootCount)
                .put("offscreenVisibleCount", it.offscreenVisibleCount)
                .put("resourceTimingCount", it.resourceTimingCount)
                .put("openerAvailable", it.openerAvailable)
                .put("documentHasFocus", it.documentHasFocus)
                .put("activeElementTag", it.activeElementTag)
                .put("activeElementType", it.activeElementType)
                .put("activeElementRole", it.activeElementRole)
                .put("anomalies", JSONArray(it.anomalies))
        } ?: JSONObject.NULL
        return JSONObject()
            .put("reportVersion", 1)
            .put("sessionId", sessionId)
            .put("timestamp", Instant.ofEpochMilli(timestampMillis).toString())
            .put("timestampMillis", timestampMillis)
            .put("trigger", trigger)
            .put("appVersion", appVersion)
            .put("browserVersion", browserVersion)
            .put("provider", provider)
            .put("page", page)
            .put("nativeWebView", native)
            .put("viewport", viewportJson)
            .put(
                "javascript",
                JSONObject()
                    .put("errorCount", javaScriptErrors.size)
                    .put("errors", JSONArray(javaScriptErrors.map { it.toJson() })),
            )
            .put(
                "resources",
                JSONObject()
                    .put("failedCount", resourceFailures.size)
                    .put("sslErrorCount", resourceFailures.count { it.sslError })
                    .put("failures", JSONArray(resourceFailures.map { it.toJson() })),
            )
            .put(
                "authentication",
                JSONObject()
                    .put("popupCount", popupEvents.count { it.type == "POPUP_REQUESTED" })
                    .put("lastPopupState", popupState)
                    .put("popupWidthPx", popupWidthPx)
                    .put("popupHeightPx", popupHeightPx)
                    .put("popupVisible", popupVisible)
                    .put("completionStatus", authenticationStatus)
                    .put(
                        "authControlCandidates",
                        elements.count { it.kind.startsWith("AUTH_") },
                    )
                    .put(
                        "authControlsVisuallyUsable",
                        elements.count { it.kind.startsWith("AUTH_") && it.visuallyUsable },
                    )
                    .put("events", JSONArray(popupEvents.map { it.toJson() })),
            )
            .put(
                "adapter",
                JSONObject()
                    .put("id", adapter.adapterId)
                    .put("name", adapter.adapterName)
                    .put("version", adapter.adapterVersion)
                    .put("health", adapter.health.name)
                    .put("composerCandidates", adapter.composerCandidates)
                    .put("visibleComposers", adapter.visibleComposers)
                    .put("enabledComposers", adapter.enabledComposers)
                    .put("sendCandidates", adapter.sendCandidates)
                    .put("visibleSendButtons", adapter.visibleSendButtons)
                    .put("enabledSendButtons", adapter.enabledSendButtons)
                    .put("responseCandidates", adapter.responseCandidates)
                    .put("visibleResponses", adapter.visibleResponses)
                    .put("conversationIdAvailable", adapter.conversationIdAvailable)
                    .put("loginDetected", adapter.loginDetected)
                    .put("generating", adapter.generating)
                    .put("captchaDetected", adapter.captchaDetected)
                    .put("confidence", adapter.confidence.name)
                    .put("confidenceReasons", JSONArray(adapter.confidenceReasons)),
            )
            .put(
                "automation",
                JSONObject()
                    .put("readiness", automationReadiness.name)
                    .put("reasons", JSONArray(automationReasons))
                    .put("captureAllowed", captureAllowed),
            )
            .put("elements", JSONArray(elements.map { it.toJson() }))
            .put("overlays", JSONArray(overlays.map { it.toJson() }))
            .put("limitations", JSONArray(limitations))
    }
}

object BrowserDiagnostics {
    const val AUTH_REQUIRED_GUIDANCE: String =
        "AUTH_REQUIRED: أكمل تسجيل الدخول أو أغلق نافذة الدخول يدويًا، ثم أعد تشغيل التشخيص؛ الأتمتة متوقفة. / Sign in or close the sign-in dialog manually, then re-run diagnostics; automation is paused."
    const val ADAPTER_DIAGNOSTIC_VERSION = "existing-selectors-diagnostic-v1"
    val LIMITATIONS = listOf(
        "Android WebView does not expose a complete network log; only WebViewClient callbacks are recorded.",
        "ConsoleMessage exposes console errors/warnings and source line, but not every uncaught exception or Promise rejection; no page error handler is installed because diagnostic scripts are read-only.",
        "Cross-origin iframe contents and closed shadow roots cannot be inspected.",
        "Resource timing does not reliably expose HTTP status; native HTTP/error callbacks are used where available.",
        "Authentication completion is inferred only from observable popup/main-page state, never from tokens or cookies.",
    )

    fun sanitizeUrl(raw: String?): String {
        val value = raw.orEmpty().trim()
        if (value.isBlank()) return ""
        val uri = runCatching { URI(value) }.getOrNull() ?: return "[invalid-url]"
        val scheme = uri.scheme?.lowercase() ?: return "[invalid-url]"
        val host = uri.host?.lowercase() ?: return "$scheme:[redacted]"
        val port = if (uri.port > 0) ":${uri.port}" else ""
        val path = uri.rawPath.orEmpty().ifBlank { "/" }
        val sensitiveKeys = setOf(
            "code", "token", "access_token", "refresh_token", "id_token", "auth",
            "authorization", "password", "secret", "session", "sid", "key", "api_key",
            "client_secret", "assertion", "credential", "otp", "state", "nonce",
        )
        val authLike = host == "accounts.google.com" ||
            listOf("/oauth", "/auth", "/callback", "/login", "/signin", "/sign_in")
                .any { path.lowercase().contains(it) }
        val query = uri.rawQuery.orEmpty().split('&').filter { it.isNotBlank() }
            .joinToString("&") { part ->
                val key = part.substringBefore('=')
                val decodedKey = runCatching {
                    URLDecoder.decode(key, Charsets.UTF_8.name())
                }.getOrDefault(key).lowercase()
                if (authLike || decodedKey in sensitiveKeys ||
                    sensitiveKeys.any { decodedKey.contains(it) }
                ) {
                    "$key=[redacted]"
                } else {
                    val decoded = runCatching {
                        URLDecoder.decode(part.substringAfter('=', ""), Charsets.UTF_8.name())
                    }.getOrDefault("")
                    if (decoded.length > 80 || decoded.count { it.isLetterOrDigit() } > 48) {
                        "$key=[redacted]"
                    } else {
                        part.take(160)
                    }
                }
            }
        return "$scheme://$host$port$path" + if (query.isBlank()) "" else "?$query"
    }

    fun sanitizeText(raw: String?, maxLength: Int = 240): String {
        var value = raw.orEmpty()
            .replace(Regex("""https?://[^\s"'<>]+""")) { sanitizeUrl(it.value) }
            .replace(Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b"""), "[email]")
            .replace(Regex("""\b[A-Za-z0-9_-]{32,}\b"""), "[token]")
            .replace(Regex("""(?i)\b(password|token|secret|authorization)\s*[:=]\s*\S+"""), "$1=[redacted]")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (value.length > maxLength) value = value.take(maxLength) + "…"
        return value
    }

    fun sanitizeUserAgent(raw: String?): String {
        val chrome = Regex("""Chrome/([0-9.]+)""").find(raw.orEmpty())?.groupValues?.getOrNull(1)
        val android = Regex("""Android ([0-9.]+)""").find(raw.orEmpty())?.groupValues?.getOrNull(1)
        return listOfNotNull(
            android?.let { "Android $it" },
            chrome?.let { "Chrome/$it" },
            if (raw.orEmpty().contains("Mobile")) "Mobile" else null,
            if (raw.orEmpty().contains("; wv")) "WebView-marker-present" else "WebView-marker-absent",
        ).joinToString(" · ").ifBlank { "UNKNOWN" }
    }

    fun resourceType(url: String, mimeType: String? = null): String {
        val lowerMime = mimeType.orEmpty().lowercase()
        val path = runCatching { URI(url).path.orEmpty().lowercase() }.getOrDefault("")
        return when {
            lowerMime.contains("javascript") || path.endsWith(".js") || path.endsWith(".mjs") -> "SCRIPT"
            lowerMime.contains("css") || path.endsWith(".css") -> "STYLESHEET"
            lowerMime.startsWith("image/") || Regex("""\.(png|jpe?g|gif|webp|svg|ico)$""").containsMatchIn(path) -> "IMAGE"
            lowerMime.contains("font") || Regex("""\.(woff2?|ttf|otf)$""").containsMatchIn(path) -> "FONT"
            lowerMime.contains("html") -> "DOCUMENT"
            path.contains("turnstile") || path.contains("captcha") || path.contains("challenge") -> "CAPTCHA"
            path.contains("auth") || path.contains("oauth") || path.contains("login") -> "AUTH"
            else -> "OTHER_OR_UNAVAILABLE"
        }
    }

    fun parseViewport(json: JSONObject?, native: DiagnosticNativeWebView): DiagnosticViewport? {
        if (json == null) return null
        val innerWidth = json.optInt("innerWidth")
        val innerHeight = json.optInt("innerHeight")
        val anomalies = mutableListOf<String>()
        if (innerWidth <= 0) anomalies += "ZERO_VIEWPORT_WIDTH"
        if (innerHeight <= 0) anomalies += "ZERO_VIEWPORT_HEIGHT"
        if (innerWidth in 1..199) anomalies += "EXTREMELY_SMALL_VIEWPORT_WIDTH"
        if (innerHeight in 1..199) anomalies += "EXTREMELY_SMALL_VIEWPORT_HEIGHT"
        if (json.optInt("documentClientWidth") <= 0) anomalies += "ZERO_DOCUMENT_WIDTH"
        if (json.optInt("documentClientHeight") <= 0) anomalies += "ZERO_DOCUMENT_HEIGHT"
        if (json.optInt("bodyClientWidth") <= 0) anomalies += "ZERO_BODY_WIDTH"
        if (json.optInt("bodyClientHeight") <= 0) anomalies += "ZERO_BODY_HEIGHT"
        if (native.widthPx > 0 && innerWidth > 0) {
            val expectedCssWidth = native.widthPx / native.density.coerceAtLeast(0.1)
            if (kotlin.math.abs(expectedCssWidth - innerWidth) > expectedCssWidth * 0.35) {
                anomalies += "NATIVE_JS_WIDTH_MISMATCH"
            }
        }
        if (native.heightPx > 0 && innerHeight > 0) {
            val expectedCssHeight = native.heightPx / native.density.coerceAtLeast(0.1)
            if (kotlin.math.abs(expectedCssHeight - innerHeight) > expectedCssHeight * 0.45) {
                anomalies += "NATIVE_JS_HEIGHT_MISMATCH"
            }
        }
        if (json.optInt("offscreenVisibleCount") > 0) anomalies += "VISIBLE_ELEMENTS_OFFSCREEN"
        return DiagnosticViewport(
            innerWidth = innerWidth,
            innerHeight = innerHeight,
            outerWidth = json.optInt("outerWidth"),
            outerHeight = json.optInt("outerHeight"),
            devicePixelRatio = json.optDouble("devicePixelRatio", 0.0),
            documentClientWidth = json.optInt("documentClientWidth"),
            documentClientHeight = json.optInt("documentClientHeight"),
            bodyClientWidth = json.optInt("bodyClientWidth"),
            bodyClientHeight = json.optInt("bodyClientHeight"),
            scrollX = json.optDouble("scrollX", 0.0),
            scrollY = json.optDouble("scrollY", 0.0),
            readyState = json.optString("readyState"),
            visibilityState = json.optString("visibilityState"),
            url = sanitizeUrl(json.optString("url")),
            domElementCount = json.optInt("domElementCount"),
            visibleElementCount = json.optInt("visibleElementCount"),
            inViewportVisibleElementCount = json.optInt("inViewportVisibleElementCount"),
            interactiveElementCount = json.optInt("interactiveElementCount"),
            inViewportInteractiveCount = json.optInt("inViewportInteractiveCount"),
            inViewportEditableCount = json.optInt("inViewportEditableCount"),
            inViewportTextLength = json.optInt("inViewportTextLength"),
            bodyTextLength = json.optInt("bodyTextLength"),
            iframeCount = json.optInt("iframeCount"),
            shadowRootCount = json.optInt("shadowRootCount"),
            offscreenVisibleCount = json.optInt("offscreenVisibleCount"),
            resourceTimingCount = json.optInt("resourceTimingCount"),
            openerAvailable = json.optBoolean("openerAvailable"),
            documentHasFocus = json.optBoolean("documentHasFocus"),
            // Tag/type/role only. The probe never reads an input value.
            activeElementTag = sanitizeText(json.optString("activeElementTag"), 40),
            activeElementType = sanitizeText(json.optString("activeElementType"), 40),
            activeElementRole = sanitizeText(json.optString("activeElementRole"), 80),
            anomalies = anomalies,
        )
    }

    fun parseElements(json: JSONObject?): List<DiagnosticElement> {
        val array = json?.optJSONArray("elements") ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                add(
                    DiagnosticElement(
                        kind = item.optString("kind"),
                        tagName = item.optString("tagName"),
                        role = sanitizeText(item.optString("role"), 80),
                        label = sanitizeText(item.optString("label"), 140),
                        placeholder = sanitizeText(item.optString("placeholder"), 140),
                        left = item.optDouble("left", 0.0),
                        top = item.optDouble("top", 0.0),
                        right = item.optDouble("right", 0.0),
                        bottom = item.optDouble("bottom", 0.0),
                        width = item.optDouble("width", 0.0),
                        height = item.optDouble("height", 0.0),
                        display = item.optString("display"),
                        visibility = item.optString("visibility"),
                        opacity = item.optDouble("opacity", 1.0),
                        insideViewport = item.optBoolean("insideViewport"),
                        intersectsViewport = item.optBoolean("intersectsViewport"),
                        nonZeroDimensions = item.optBoolean("nonZeroDimensions"),
                        disabled = item.optBoolean("disabled"),
                        editable = item.optBoolean("editable"),
                        coveredBy = parseCoveredBy(item),
                        associatedWithComposer = item.optBoolean("associatedWithComposer"),
                        inputType = sanitizeText(item.optString("inputType"), 40),
                        color = sanitizeText(item.optString("color"), 80),
                        backgroundColor = sanitizeText(item.optString("backgroundColor"), 80),
                    ),
                )
            }
        }
    }

    /**
     * evaluateJavascript/JSON bridges have represented a JS null both as
     * JSONObject.NULL and as the literal string "null" (Ahmed's 1211
     * diagnostics). Both, plus blank, mean "not covered".
     */
    fun parseCoveredBy(item: JSONObject): String? {
        if (!item.has("coveredBy") || item.isNull("coveredBy")) return null
        val raw = item.opt("coveredBy") ?: return null
        if (raw === JSONObject.NULL) return null
        val value = raw.toString().trim()
        if (value.isBlank() || value.equals("null", ignoreCase = true) ||
            value.equals("undefined", ignoreCase = true)
        ) {
            return null
        }
        return sanitizeText(value, 140).takeIf { it.isNotBlank() }
    }

    fun classifyOverlay(overlay: DiagnosticOverlay): String {
        val label = overlay.label.lowercase()
        val role = overlay.role.lowercase()
        val tag = overlay.tagName.lowercase()
        val transparent = overlay.backgroundColor.equals("transparent", true) ||
            Regex("""rgba\(\s*0\s*,\s*0\s*,\s*0\s*,\s*0(?:\.0+)?\s*\)""")
                .containsMatchIn(overlay.backgroundColor.lowercase()) ||
            "bg-transparent" in label
        // pointer-events:none cannot intercept touches, even when a large
        // A large shell element geometrically covers the composer.
        // It is evidence to report, never an auth/blocking overlay.
        if (overlay.pointerEvents.equals("none", ignoreCase = true)) {
            return "NON_BLOCKING_OVERLAY"
        }
        return when {
            listOf("captcha", "turnstile", "challenge", "verify you are human", "checking your browser")
                .any { it in label } -> "CAPTCHA_OR_CHALLENGE"
            overlay.coversAuthControl ||
                listOf(
                    "sign in", "log in", "login", "continue with google", "continue with apple",
                    "continue with email", "password", "تسجيل الدخول", "المتابعة باستخدام",
                    "البريد الإلكتروني", "كلمة المرور",
                ).any { it in label } -> "AUTH_OR_LOGIN"
            listOf(
                "download now", "get the app", "open in app", "best in the app",
                "تنزيل الآن", "الأفضل في التطبيق", "تقييم", "افتح في التطبيق",
            ).any { it in label } -> "APP_INSTALL_PROMO"
            tag in setOf("main", "footer", "header", "nav") ||
                role in setOf("main", "banner", "contentinfo", "navigation") ->
                "LAYOUT_CONTAINER"
            transparent && overlay.pointerEvents != "none" &&
                overlay.viewportAreaRatio >= 0.45 -> "TRANSPARENT_TOUCH_BLOCKER"
            listOf("modal", "backdrop", "overlay", "dialog", "loading").any { it in label } ||
                role in setOf("dialog", "alertdialog") -> "MODAL_OR_BACKDROP"
            else -> "UNKNOWN_OVERLAY"
        }
    }

    fun isBlockingOverlay(overlay: DiagnosticOverlay): Boolean {
        if (overlay.pointerEvents.equals("none", ignoreCase = true)) return false
        if (overlay.viewportAreaRatio < 0.45) return false
        return when (overlay.classification) {
            "CAPTCHA_OR_CHALLENGE", "AUTH_OR_LOGIN" ->
                overlay.coversComposer || overlay.coversAuthControl ||
                    overlay.viewportAreaRatio >= 0.7
            "TRANSPARENT_TOUCH_BLOCKER" -> overlay.pointerEvents != "none"
            "APP_INSTALL_PROMO" ->
                overlay.coversComposer || overlay.coversAuthControl ||
                    (overlay.pointerEvents != "none" && overlay.viewportAreaRatio >= 0.7)
            "MODAL_OR_BACKDROP" ->
                overlay.pointerEvents != "none" &&
                    (overlay.coversComposer || overlay.coversAuthControl ||
                        overlay.viewportAreaRatio >= 0.7)
            else -> false
        }
    }

    fun overlayGuidance(classification: String): String = when (classification) {
        "CAPTCHA_OR_CHALLENGE" ->
            "أكمل التحقق يدويًا؛ الأتمتة متوقفة. / Complete the challenge manually; automation is paused."
        "AUTH_OR_LOGIN" -> AUTH_REQUIRED_GUIDANCE
        "APP_INSTALL_PROMO" ->
            "أغلق إعلان التطبيق يدويًا إذا ظهر زر إغلاق؛ لن يتم تجاوزه تلقائيًا. / Close the app promo manually if a close control is visible; it will not be bypassed automatically."
        "TRANSPARENT_TOUCH_BLOCKER" ->
            "طبقة شفافة تحجب اللمس؛ أغلق النافذة أو أكمل تسجيل الدخول يدويًا. / A transparent layer is blocking touches; close it or complete sign-in manually."
        "MODAL_OR_BACKDROP" ->
            "أغلق النافذة المنبثقة يدويًا؛ الأتمتة متوقفة. / Close the modal manually; automation is paused."
        else -> ""
    }

    fun parseOverlays(json: JSONObject?): List<DiagnosticOverlay> {
        val array = json?.optJSONArray("overlays") ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                add(
                    DiagnosticOverlay(
                        tagName = item.optString("tagName"),
                        role = sanitizeText(item.optString("role"), 80),
                        label = sanitizeText(item.optString("label"), 140),
                        left = item.optDouble("left", 0.0),
                        top = item.optDouble("top", 0.0),
                        width = item.optDouble("width", 0.0),
                        height = item.optDouble("height", 0.0),
                        viewportAreaRatio = item.optDouble("viewportAreaRatio", 0.0),
                        position = item.optString("position"),
                        zIndex = item.optString("zIndex"),
                        opacity = item.optDouble("opacity", 1.0),
                        backgroundColor = item.optString("backgroundColor"),
                        pointerEvents = item.optString("pointerEvents"),
                        coversComposer = item.optBoolean("coversComposer"),
                        coversAuthControl = item.optBoolean("coversAuthControl"),
                    ),
                )
            }
        }
    }

    fun evaluate(
        sessionId: String,
        timestampMillis: Long,
        trigger: String,
        provider: String,
        appVersion: String,
        browserVersion: String,
        native: DiagnosticNativeWebView,
        diagnosticJson: JSONObject?,
        existingHealth: AdapterHealth?,
        trusted: Boolean,
        javaScriptErrors: List<DiagnosticJavaScriptError>,
        resourceFailures: List<DiagnosticResourceFailure>,
        popupEvents: List<DiagnosticPopupEvent>,
        popupState: String,
        popupWidthPx: Int,
        popupHeightPx: Int,
        popupVisible: Boolean,
        authenticationStatus: String,
    ): BrowserDiagnosticSnapshot {
        val viewport = parseViewport(diagnosticJson, native)
        val elements = parseElements(diagnosticJson)
        val overlays = parseOverlays(diagnosticJson)
        val login = diagnosticJson?.optBoolean("loginDetected") ?: existingHealth?.loginLikely ?: false
        val captcha = diagnosticJson?.optBoolean("captchaDetected") ?: false
        val generating = diagnosticJson?.optBoolean("generating") ?: existingHealth?.generating ?: false
        val blank = viewport != null &&
            viewport.inViewportTextLength <= 2 &&
            viewport.inViewportVisibleElementCount <= 2 &&
            viewport.inViewportInteractiveCount == 0
        val headerOnly = viewport != null && !blank &&
            viewport.innerHeight >= 240 &&
            viewport.inViewportTextLength <= 60 &&
            viewport.inViewportVisibleElementCount <= 20 &&
            viewport.inViewportInteractiveCount <= 3 &&
            viewport.inViewportEditableCount == 0
        val composers = elements.filter { it.kind == "COMPOSER" }
        val sends = elements.filter { it.kind == "SEND" }
        val responses = elements.filter { it.kind == "RESPONSE" }
        val visibleComposers = composers.count { it.visuallyUsable && it.editable }
        val enabledComposers = composers.count { it.visuallyUsable && it.editable && !it.disabled }
        val visibleSends = sends.count { it.visuallyUsable }
        val enabledSends = sends.count { it.visuallyUsable && !it.disabled }
        val visibleResponses = responses.count { it.visuallyUsable }
        val authElements = elements.filter { it.kind.startsWith("AUTH_") }
        val usableAuthControls = authElements.count { it.visuallyUsable }
        val blockingOverlays = overlays.filter { it.blocking }
        val overlayDetected = blockingOverlays.isNotEmpty()
        // Modern SPA shells often keep scrolling in an inner container, so
        // body height can be 0, and sidebars/history can add many offscreen
        // elements. Neither is evidence of a blank page when the viewport is
        // correct and real content/composer are painted inside it (1211
        // diagnostics: composers were visible at 384x668).
        val hiddenOrOffscreen = viewport != null &&
            viewport.visibleElementCount > 10 &&
            viewport.inViewportVisibleElementCount <= 2
        val partiallyRendered = viewport != null && !blank && !headerOnly &&
            (viewport.inViewportVisibleElementCount <= 12 ||
                viewport.inViewportTextLength <= 40)
        val benignAnomalies = setOf("ZERO_BODY_HEIGHT", "VISIBLE_ELEMENTS_OFFSCREEN")
        val seriousAnomalies = viewport?.anomalies.orEmpty().filterNot { it in benignAnomalies }
        val viewportCorrect = viewport != null && viewport.innerWidth > 0 &&
            viewport.innerHeight > 0 &&
            "NATIVE_JS_WIDTH_MISMATCH" !in viewport.anomalies &&
            "NATIVE_JS_HEIGHT_MISMATCH" !in viewport.anomalies
        val mainLoaded = native.mainDocumentStatus == "LOADED" ||
            native.loadingProgress >= 100 ||
            viewport?.readyState in setOf("interactive", "complete")
        val contentEvidence = viewport != null &&
            viewport.inViewportVisibleElementCount >= 12 &&
            viewport.inViewportInteractiveCount >= 3 &&
            viewport.inViewportTextLength >= 40
        val visuallyUsableEvidence = viewportCorrect && mainLoaded &&
            contentEvidence && visibleComposers == 1 && enabledComposers == 1
        val pageReasons = mutableListOf<String>()
        val pageHealth = when {
            viewport == null -> {
                pageReasons += "JS_DIAGNOSTIC_UNAVAILABLE"
                DiagnosticPageHealth.UNKNOWN
            }
            native.rendererStatus.contains("CRASH") || native.rendererStatus.contains("TERMINATED") -> {
                pageReasons += "RENDERER_NOT_HEALTHY"
                DiagnosticPageHealth.FAILED
            }
            native.mainDocumentStatus.startsWith("FAILED") ||
                native.mainDocumentStatus.startsWith("HTTP_4") ||
                native.mainDocumentStatus.startsWith("HTTP_5") -> {
                pageReasons += "MAIN_DOCUMENT_FAILED"
                DiagnosticPageHealth.FAILED
            }
            viewport.innerWidth <= 0 || viewport.innerHeight <= 0 -> {
                pageReasons += "ZERO_JS_VIEWPORT"
                DiagnosticPageHealth.FAILED
            }
            blank -> {
                pageReasons += "BLANK_PAGE"
                DiagnosticPageHealth.FAILED
            }
            headerOnly -> {
                pageReasons += "HEADER_ONLY_PAGE"
                DiagnosticPageHealth.FAILED
            }
            captcha -> {
                pageReasons += "CAPTCHA_OR_CHALLENGE_DETECTED"
                DiagnosticPageHealth.DEGRADED
            }
            login -> {
                pageReasons += "AUTH_REQUIRED"
                pageReasons += "LOGIN_SCREEN_DETECTED"
                pageReasons += if (usableAuthControls > 0) {
                    "AUTH_CONTROLS_VISUALLY_USABLE"
                } else {
                    // Login DOM exists but no auth control is actually
                    // painted/usable in the viewport (DeepSeek white-page
                    // evidence), which is different from a normal sign-in.
                    "AUTH_CONTROLS_NOT_VISUALLY_USABLE"
                }
                DiagnosticPageHealth.DEGRADED
            }
            overlayDetected -> {
                pageReasons += "BLOCKING_OVERLAY"
                pageReasons += blockingOverlays.map { "OVERLAY_${it.classification}" }
                DiagnosticPageHealth.DEGRADED
            }
            visuallyUsableEvidence -> {
                pageReasons += "VISUALLY_USABLE"
                pageReasons += viewport.anomalies.filter { it in benignAnomalies }
                DiagnosticPageHealth.HEALTHY
            }
            partiallyRendered || hiddenOrOffscreen -> {
                pageReasons += if (partiallyRendered) "PARTIALLY_RENDERED" else "CONTENT_OFFSCREEN"
                DiagnosticPageHealth.DEGRADED
            }
            seriousAnomalies.isNotEmpty() -> {
                pageReasons += seriousAnomalies
                DiagnosticPageHealth.DEGRADED
            }
            resourceFailures.any { it.mainFrame } -> {
                pageReasons += "CRITICAL_RESOURCE_FAILURES"
                DiagnosticPageHealth.DEGRADED
            }
            contentEvidence && viewportCorrect && mainLoaded -> {
                pageReasons += "VISUALLY_USABLE"
                pageReasons += viewport.anomalies.filter { it in benignAnomalies }
                DiagnosticPageHealth.HEALTHY
            }
            else -> {
                pageReasons += "INSUFFICIENT_VISUAL_EVIDENCE"
                DiagnosticPageHealth.DEGRADED
            }
        }
        val conversationAvailable = existingHealth?.conversationId != null
        val confidenceReasons = mutableListOf<String>()
        if (pageHealth != DiagnosticPageHealth.HEALTHY) confidenceReasons += "PAGE_NOT_HEALTHY"
        if (composers.isEmpty()) confidenceReasons += "NO_COMPOSER_CANDIDATES"
        if (visibleComposers != 1) confidenceReasons += "VISIBLE_COMPOSER_COUNT_$visibleComposers"
        if (sends.isEmpty()) confidenceReasons += "NO_SEND_CANDIDATES"
        if (visibleSends != 1) confidenceReasons += "VISIBLE_SEND_COUNT_$visibleSends"
        if (enabledSends != 1) confidenceReasons += "ENABLED_SEND_COUNT_$enabledSends"
        if (!conversationAvailable) confidenceReasons += "NO_RELIABLE_CONVERSATION_ID"
        if (login) confidenceReasons += "LOGIN_DETECTED"
        if (captcha) confidenceReasons += "CAPTCHA_DETECTED"
        if (generating) confidenceReasons += "GENERATING"
        if (!trusted) confidenceReasons += "ORIGIN_NOT_TRUSTED"
        val confidence = when {
            pageHealth == DiagnosticPageHealth.HEALTHY && trusted &&
                visibleComposers == 1 && visibleSends == 1 && conversationAvailable &&
                !login && !captcha && !generating -> AdapterConfidence.HIGH
            pageHealth != DiagnosticPageHealth.FAILED &&
                pageHealth != DiagnosticPageHealth.UNKNOWN &&
                visibleComposers == 1 && !login && !captcha -> AdapterConfidence.MEDIUM
            else -> AdapterConfidence.LOW
        }
        if (confidenceReasons.isEmpty()) confidenceReasons += "ALL_VISIBILITY_CHECKS_PASSED"
        val adapterHealth = when {
            viewport == null -> DiagnosticAdapterHealth.UNKNOWN
            visibleComposers == 1 && visibleSends == 1 && !login && !captcha ->
                DiagnosticAdapterHealth.HEALTHY
            visibleComposers == 1 && !login && !captcha -> DiagnosticAdapterHealth.DEGRADED
            else -> DiagnosticAdapterHealth.FAILED
        }
        val adapter = DiagnosticAdapterState(
            adapterId = existingHealth?.adapterId ?: provider.lowercase(),
            adapterName = provider,
            adapterVersion = ADAPTER_DIAGNOSTIC_VERSION,
            health = adapterHealth,
            composerCandidates = diagnosticJson?.optInt("composerCandidateCount", composers.size)
                ?: composers.size,
            visibleComposers = visibleComposers,
            enabledComposers = enabledComposers,
            sendCandidates = diagnosticJson?.optInt("sendCandidateCount", sends.size) ?: sends.size,
            visibleSendButtons = visibleSends,
            enabledSendButtons = enabledSends,
            responseCandidates = diagnosticJson?.optInt("responseCandidateCount", responses.size)
                ?: responses.size,
            visibleResponses = visibleResponses,
            conversationIdAvailable = conversationAvailable,
            loginDetected = login,
            generating = generating,
            captchaDetected = captcha,
            confidence = confidence,
            confidenceReasons = confidenceReasons,
        )
        val automationReasons = mutableListOf<String>()
        val readiness = when {
            pageHealth == DiagnosticPageHealth.HEALTHY &&
                adapterHealth == DiagnosticAdapterHealth.HEALTHY &&
                trusted && enabledComposers == 1 && enabledSends == 1 &&
                conversationAvailable && !login && !captcha && !generating -> {
                automationReasons += "PAGE_AND_ADAPTER_HEALTHY"
                DiagnosticAutomationReadiness.READY
            }
            pageHealth == DiagnosticPageHealth.HEALTHY &&
                visibleComposers == 1 && !login && !captcha && !generating -> {
                automationReasons += if (visibleSends == 1 && enabledSends == 1 &&
                    !conversationAvailable
                ) {
                    "MANUAL_SEND_READY_NO_CONVERSATION_ID"
                } else {
                    "MANUAL_INSPECTION_REQUIRED"
                }
                automationReasons += confidenceReasons
                DiagnosticAutomationReadiness.NEEDS_MANUAL_INSPECTION
            }
            else -> {
                automationReasons += "PAGE_NOT_VISUALLY_USABLE_OR_ADAPTER_NOT_READY"
                automationReasons += pageReasons
                automationReasons += confidenceReasons
                DiagnosticAutomationReadiness.NOT_READY
            }
        }
        // Capture can wait on a healthy page before the first response
        // exists; blank/header-only/login/CAPTCHA/unknown pages are blocked.
        val captureAllowed = pageHealth == DiagnosticPageHealth.HEALTHY &&
            !login && !captcha
        return BrowserDiagnosticSnapshot(
            sessionId = sessionId,
            timestampMillis = timestampMillis,
            trigger = trigger,
            provider = provider,
            appVersion = appVersion,
            browserVersion = browserVersion,
            nativeWebView = native,
            viewport = viewport,
            pageHealth = pageHealth,
            pageReasons = pageReasons.distinct(),
            blankPage = blank,
            headerOnly = headerOnly,
            partiallyRendered = partiallyRendered,
            hiddenOrOffscreen = hiddenOrOffscreen,
            overlayDetected = overlayDetected,
            loginDetected = login,
            captchaDetected = captcha,
            adapter = adapter,
            automationReadiness = readiness,
            automationReasons = automationReasons.distinct(),
            captureAllowed = captureAllowed,
            elements = elements,
            overlays = overlays,
            javaScriptErrors = javaScriptErrors,
            resourceFailures = resourceFailures,
            popupEvents = popupEvents,
            popupState = popupState,
            popupWidthPx = popupWidthPx,
            popupHeightPx = popupHeightPx,
            popupVisible = popupVisible,
            authenticationStatus = authenticationStatus,
            limitations = LIMITATIONS,
        )
    }

    fun reportJson(
        sessions: List<BrowserDiagnosticSnapshot>,
        exportedAtMillis: Long,
    ): JSONObject = JSONObject()
        .put("reportVersion", 1)
        .put("exportedAt", Instant.ofEpochMilli(exportedAtMillis).toString())
        .put("sessionCount", sessions.size)
        .put("sessions", JSONArray(sessions.map { it.toJson() }))
        .put("limitations", JSONArray(LIMITATIONS))
}

private fun DiagnosticJavaScriptError.toJson(): JSONObject = JSONObject()
    .put("timestamp", Instant.ofEpochMilli(timestampMillis).toString())
    .put("category", category)
    .put("message", message)
    .put("sourceHost", sourceHost)
    .put("line", line ?: JSONObject.NULL)
    .put("column", column ?: JSONObject.NULL)
    .put("phase", phase)
    .put("level", level)

private fun DiagnosticResourceFailure.toJson(): JSONObject = JSONObject()
    .put("timestamp", Instant.ofEpochMilli(timestampMillis).toString())
    .put("url", url)
    .put("host", host)
    .put("resourceType", resourceType)
    .put("mainFrame", mainFrame)
    .put("httpStatus", httpStatus ?: JSONObject.NULL)
    .put("errorCode", errorCode ?: JSONObject.NULL)
    .put("description", description)
    .put("sslError", sslError)
    .put("authOrCaptchaLikely", authOrCaptchaLikely)

private fun DiagnosticPopupEvent.toJson(): JSONObject = JSONObject()
    .put("timestamp", Instant.ofEpochMilli(timestampMillis).toString())
    .put("type", type)
    .put("url", url)
    .put("detail", detail)

private fun DiagnosticElement.toJson(): JSONObject = JSONObject()
    .put("kind", kind)
    .put("tagName", tagName)
    .put("role", role)
    .put("label", label)
    .put("placeholder", placeholder)
    .put(
        "rect",
        JSONObject()
            .put("left", left).put("top", top).put("right", right).put("bottom", bottom)
            .put("width", width).put("height", height),
    )
    .put("display", display)
    .put("visibility", visibility)
    .put("opacity", opacity)
    .put("insideViewport", insideViewport)
    .put("intersectsViewport", intersectsViewport)
    .put("nonZeroDimensions", nonZeroDimensions)
    .put("disabled", disabled)
    .put("editable", editable)
    .put("coveredBy", coveredBy ?: JSONObject.NULL)
    .put("associatedWithComposer", associatedWithComposer)
    .put("inputType", inputType)
    .put("color", color)
    .put("backgroundColor", backgroundColor)
    .put("visuallyUsable", visuallyUsable)

private fun DiagnosticOverlay.toJson(): JSONObject = JSONObject()
    .put("tagName", tagName)
    .put("role", role)
    .put("label", label)
    .put(
        "rect",
        JSONObject().put("left", left).put("top", top)
            .put("width", width).put("height", height),
    )
    .put("viewportAreaRatio", viewportAreaRatio)
    .put("position", position)
    .put("zIndex", zIndex)
    .put("opacity", opacity)
    .put("backgroundColor", backgroundColor)
    .put("pointerEvents", pointerEvents)
    .put("coversComposer", coversComposer)
    .put("coversAuthControl", coversAuthControl)
    .put("classification", classification)
    .put("blocking", blocking)
    .put("guidance", guidance)
