package com.jarves.mh.codebridge.browser

/**
 * Pure compatibility helpers for the CodeBridge browser.
 *
 * Ahmed's 1217 plain-Activity test proved DeepSeek sign-in renders with a
 * near-default WebView: default User-Agent (including `; wv`), default
 * viewport/zoom/layer/multiple-window behavior, only JavaScript and DOM
 * storage enabled, and no CodeBridge scripts. The embedded DeepSeek browser
 * therefore uses plain parity instead of trying to imitate Chrome.
 */
internal object CodeBridgeBrowserCompatibility {
    /** Minimum visible browser height; status/error cards overlay instead of collapsing it. */
    const val MIN_BROWSER_HEIGHT_DP = 320

    /** Android WebView defaults, matching the working plain Activity. */
    const val USE_WIDE_VIEW_PORT = false
    const val LOAD_WITH_OVERVIEW_MODE = false
    const val INITIAL_SCALE_PERCENT = 0

    enum class ScreenshotCaptureMethod { PIXEL_COPY, WEBVIEW_DRAW_FALLBACK }

    enum class RenderingLayer { NONE, SOFTWARE, HARDWARE }

    fun isDeepSeekUrl(url: String?): Boolean =
        parseUrl(url)?.host == "chat.deepseek.com"

    fun renderingLayerForUrl(url: String?): RenderingLayer = RenderingLayer.NONE

    fun deepSeekSoftwareLayerExperimentActive(url: String?, layerType: String): Boolean = false

    fun rendererPriorityPolicyForUrl(url: String?): String = "BOUND_DEFAULT"

    /** Plain Activity default: multiple windows are not enabled. */
    fun supportMultipleWindowsForUrl(url: String?): Boolean = false

    fun javaScriptCanOpenWindowsAutomaticallyForUrl(url: String?): Boolean =
        supportMultipleWindowsForUrl(url)

    enum class WebViewLifecycleAction { RESUME, PAUSE, NONE }

    fun lifecycleAction(eventName: String): WebViewLifecycleAction = when (eventName) {
        "ON_RESUME" -> WebViewLifecycleAction.RESUME
        "ON_PAUSE" -> WebViewLifecycleAction.PAUSE
        else -> WebViewLifecycleAction.NONE
    }

    /**
     * Recreate only on provider transitions that change the instance-scoped
     * DeepSeek policy, or on an explicit DeepSeek retry. Ordinary DeepSeek
     * navigation/reload and in-page auth redirects away from DeepSeek do not
     * recreate, avoiding loops and preserving redirect flows.
     */
    fun shouldRecreateWebViewForNavigation(
        currentInstanceIsDeepSeek: Boolean,
        targetUrl: String?,
        explicitNavigation: Boolean,
        explicitRetry: Boolean = false,
    ): Boolean {
        val targetIsDeepSeek = isDeepSeekUrl(targetUrl)
        if (explicitRetry && targetIsDeepSeek) return true
        if (!currentInstanceIsDeepSeek && targetIsDeepSeek) return true
        if (explicitNavigation && currentInstanceIsDeepSeek && !targetIsDeepSeek) return true
        return false
    }

    fun webContentsDebuggingEnabled(isDebuggable: Boolean): Boolean = isDebuggable

    fun screenshotCaptureMethod(
        hasWindow: Boolean,
        attachedToWindow: Boolean,
    ): ScreenshotCaptureMethod =
        if (hasWindow && attachedToWindow) {
            ScreenshotCaptureMethod.PIXEL_COPY
        } else {
            ScreenshotCaptureMethod.WEBVIEW_DRAW_FALLBACK
        }

    fun expectedCssViewportWidth(nativeWidthPx: Int, density: Float): Int =
        if (nativeWidthPx <= 0 || density <= 0f) 0 else kotlin.math.round(nativeWidthPx / density).toInt()

    fun isPhysicalPixelViewport(innerWidth: Int, nativeWidthPx: Int, density: Float): Boolean {
        val expected = expectedCssViewportWidth(nativeWidthPx, density)
        return expected > 0 && innerWidth > expected * 3 / 2
    }

    /**
     * Browser-first chrome state. Details are overlays
     * in COMPACT mode; EXPANDED hides all layout chrome and leaves only a
     * floating status pill, so the WebView receives the full height.
     */
    enum class BrowserChromeMode { COMPACT, EXPANDED }

    fun defaultChromeMode(): BrowserChromeMode = BrowserChromeMode.COMPACT

    fun detailsOverlayPage(mode: BrowserChromeMode, detailsOpen: Boolean): Boolean =
        mode == BrowserChromeMode.COMPACT && detailsOpen

    fun layoutChromeHeightDp(mode: BrowserChromeMode): Int =
        if (mode == BrowserChromeMode.EXPANDED) 0 else 92

    enum class MainFrameNavigation { ALLOW, BLOCK_GOOGLE_GSI_TRANSFORM }

    private data class ParsedUrl(val scheme: String, val host: String, val path: String, val query: String)

    private fun parseUrl(url: String?): ParsedUrl? {
        val match = Regex("""^([a-zA-Z][a-zA-Z0-9+.-]*)://([^/?#]+)([^?#]*)(?:\?([^#]*))?""")
            .find(url.orEmpty().trim()) ?: return null
        val authority = match.groupValues[2].substringAfterLast('@')
        val host = authority.substringBefore(':').lowercase().trimEnd('.')
        return ParsedUrl(
            scheme = match.groupValues[1].lowercase(),
            host = host,
            path = match.groupValues[3].ifBlank { "/" }.lowercase(),
            query = match.groupValues[4].lowercase(),
        )
    }

    /** GSI transform is a popup/opener bridge page, never a main-frame destination. */
    fun isGoogleGsiTransform(url: String?): Boolean {
        val parsed = parseUrl(url) ?: return false
        return parsed.host == "accounts.google.com" &&
            (parsed.path == "/gsi/transform" || parsed.path.startsWith("/gsi/transform/"))
    }

    fun mainFrameNavigation(url: String?): MainFrameNavigation =
        if (isGoogleGsiTransform(url)) {
            MainFrameNavigation.BLOCK_GOOGLE_GSI_TRANSFORM
        } else {
            MainFrameNavigation.ALLOW
        }

    /**
     * Auth intermediates must not be restored as the last site. Their URLs can
     * also contain one-time codes, so they are not persisted at all.
     */
    fun isSensitiveAuthUrl(url: String?): Boolean {
        val parsed = parseUrl(url) ?: return false
        if (parsed.host == "accounts.google.com") return true
        val path = parsed.path
        return path.contains("/oauth") || path.contains("/auth/callback") ||
            path.contains("/callback") && (
                parsed.query.contains("code=") || parsed.query.contains("token=")
                )
    }

    fun isAuthRedirectUrl(url: String?): Boolean {
        val parsed = parseUrl(url) ?: return false
        if (parsed.host == "accounts.google.com") return true
        return listOf("/sign_in", "/signin", "/login", "/oauth", "/auth/")
            .any { parsed.path.contains(it) }
    }

    fun shouldSuppressBlankPage(
        url: String?,
        popupOpen: Boolean,
        metrics: PageProbeMetrics?,
    ): Boolean = popupOpen || isSensitiveAuthUrl(url) || metrics?.innerHeight == 0
    // Provider sign-in pages (DeepSeek /sign_in, auth pages) are real pages:
    // if they stay blank, the diagnostic card must still appear. Only popup /
    // OAuth intermediates and a collapsed viewport suppress it.

    fun recoveredInitialUrl(url: String): String =
        if (isDeepSeekUrl(url)) url else "https://chat.deepseek.com/"

    /** Plain parity: keep Android WebView's default UA exactly as supplied. */
    fun browserUserAgent(defaultUserAgent: String): String = defaultUserAgent

    fun isDeepSeekConversationUrl(url: String?): Boolean {
        if (!isDeepSeekUrl(url)) return false
        val path = parseUrl(url)?.path.orEmpty()
        return listOf("/a/chat/s/", "/chat/").any { hint ->
            path.contains(hint) && path.substringAfter(hint).trim('/').isNotBlank()
        }
    }

    /**
     * No automatic probe/health/diagnostic/capture JavaScript runs on
     * DeepSeek home, sign-in, or auth pages. It resumes only when the URL
     * itself proves a conversation is open. Manual diagnostics and manual
     * context insertion remain explicit user actions.
     */
    fun automaticScriptsAllowed(url: String?): Boolean =
        isDeepSeekConversationUrl(url)

    fun automaticScriptsSuppressed(url: String?): Boolean =
        isDeepSeekUrl(url) && !automaticScriptsAllowed(url)

    data class PageProbeMetrics(
        val readyState: String,
        val bodyTextLength: Int,
        val visibleElementCount: Int,
        val bodyChildCount: Int,
        val inViewportTextLength: Int = bodyTextLength,
        val inViewportVisibleElementCount: Int = visibleElementCount,
        val inViewportInteractiveCount: Int = 0,
        val inViewportEditableCount: Int = 0,
        val innerWidth: Int = 0,
        val innerHeight: Int = 0,
        val scrollWidth: Int = 0,
        val scrollHeight: Int = 0,
        val rootWidth: Int = 0,
        val rootHeight: Int = 0,
        val iframeCount: Int = 0,
        val resourceCount: Int = 0,
        val colorScheme: String = "",
        val bodyBackground: String = "",
        val bodyColor: String = "",
    )

    fun isBlankPage(metrics: PageProbeMetrics): Boolean {
        if (metrics.readyState != "complete" && metrics.readyState != "interactive") return false
        // A DOM can contain lots of text/elements while the user still sees
        // only white: content may be off-screen, transparent, white-on-white,
        // below a collapsed viewport, or inside a blocked challenge frame.
        // The user-visible viewport is therefore the deciding signal.
        if (metrics.inViewportTextLength <= 2 &&
            metrics.inViewportVisibleElementCount <= 2 &&
            metrics.inViewportInteractiveCount == 0
        ) return true
        // Provider screenshots showed only a header (or a tiny
        // login card) in a squeezed viewport: some painted elements, almost
        // no text, and no composer/editable field. Treat that header-only
        // shell as blank so diagnostics/retry appear instead of silent white.
        return metrics.innerHeight >= 240 &&
            metrics.inViewportTextLength <= 60 &&
            metrics.inViewportVisibleElementCount <= 20 &&
            metrics.inViewportInteractiveCount <= 3 &&
            metrics.inViewportEditableCount == 0
    }

    fun isBlankPage(
        readyState: String,
        bodyTextLength: Int,
        visibleElementCount: Int,
        bodyChildCount: Int,
    ): Boolean = isBlankPage(
        PageProbeMetrics(
            readyState = readyState,
            bodyTextLength = bodyTextLength,
            visibleElementCount = visibleElementCount,
            bodyChildCount = bodyChildCount,
        ),
    )

    fun shouldShowBlankPage(
        consecutiveBlankProbes: Int,
        millisSincePageFinished: Long,
    ): Boolean = consecutiveBlankProbes >= 2 && millisSincePageFinished >= 4_000L

    fun diagnosticSummary(metrics: PageProbeMetrics, userAgent: String?): String {
        val chrome = Regex("""Chrome/([0-9.]+)""").find(userAgent.orEmpty())
            ?.groupValues?.getOrNull(1) ?: "unknown"
        return listOf(
            "ready=${metrics.readyState.ifBlank { "unknown" }}",
            "viewport=${metrics.innerWidth}x${metrics.innerHeight}",
            "scroll=${metrics.scrollWidth}x${metrics.scrollHeight}",
            "root=${metrics.rootWidth}x${metrics.rootHeight}",
            "text=${metrics.bodyTextLength}/${metrics.inViewportTextLength}",
            "visible=${metrics.visibleElementCount}/${metrics.inViewportVisibleElementCount}",
            "interactive=${metrics.inViewportInteractiveCount}",
            "editable=${metrics.inViewportEditableCount}",
            "iframes=${metrics.iframeCount}",
            "resources=${metrics.resourceCount}",
            "scheme=${metrics.colorScheme.ifBlank { "unknown" }}",
            "bg=${metrics.bodyBackground.ifBlank { "unknown" }}",
            "fg=${metrics.bodyColor.ifBlank { "unknown" }}",
            "Chrome/$chrome",
        ).joinToString(" · ").take(420)
    }

    fun sanitizedDiagnostic(raw: String?): String? {
        val cleaned = raw.orEmpty()
            .replace(Regex("""https?://\S+"""), "[url]")
            .replace(Regex("""\b[A-Za-z0-9_-]{32,}\b"""), "[token]")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(220)
        return cleaned.takeIf { it.isNotBlank() }
    }
}
