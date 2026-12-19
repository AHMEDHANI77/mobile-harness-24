package com.jarves.mh.codebridge.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeBridgeBrowserLogicTest {
    @Test
    fun plainDeepSeekTestUsesNearDefaultWebViewPolicy() {
        assertEquals("https://chat.deepseek.com/sign_in", DeepSeekPlainWebViewTestPolicy.URL)
        assertTrue(DeepSeekPlainWebViewTestPolicy.JAVA_SCRIPT_ENABLED)
        assertTrue(DeepSeekPlainWebViewTestPolicy.DOM_STORAGE_ENABLED)
        assertFalse(DeepSeekPlainWebViewTestPolicy.CUSTOM_USER_AGENT)
        assertFalse(DeepSeekPlainWebViewTestPolicy.CUSTOM_VIEWPORT)
        assertFalse(DeepSeekPlainWebViewTestPolicy.CUSTOM_LAYER)
        assertFalse(DeepSeekPlainWebViewTestPolicy.CUSTOM_MULTIPLE_WINDOWS)
        assertFalse(DeepSeekPlainWebViewTestPolicy.JAVASCRIPT_INTERFACE)
    }

    @Test
    fun deepSeekConversationCanReachHighConfidence() {
        val url = "https://chat.deepseek.com/a/chat/s/abc123456"
        val adapter = CodeBridgeAdapterRegistry.forUrl(url)
        val health = CodeBridgeAdapterRegistry.evaluateHealth(
            adapter = adapter,
            url = url,
            composerCount = 1,
            sendCount = 1,
            responseCount = 2,
            generating = false,
            loginLikely = false,
        )
        assertEquals("deepseek", adapter.id)
        assertEquals(listOf("deepseek"), CodeBridgeAdapterRegistry.providers.map { it.id })
        assertEquals(AdapterConfidence.HIGH, health.confidence)
        assertTrue(health.canAutoSend)
        assertTrue(CodeBridgeAdapterRegistry.isTrustedForAutomation(url))
    }

    @Test
    fun ambiguousComposerAndRemovedProvidersFailSafe() {
        val adapter = CodeBridgeAdapterRegistry.forUrl("https://example.com/chat/12345678")
        val health = CodeBridgeAdapterRegistry.evaluateHealth(
            adapter = adapter,
            url = "https://example.com/chat/12345678",
            composerCount = 2,
            sendCount = 1,
            responseCount = 1,
            generating = false,
            loginLikely = false,
        )
        assertEquals(AdapterConfidence.LOW, health.confidence)
        assertFalse(health.canAutoSend)
        listOf(
            "https://chatgpt.com/",
            "https://claude.ai/",
            "https://gemini.google.com/app",
            "https://grok.com/",
            "https://www.perplexity.ai/",
            "https://example.com/",
        ).forEach { url ->
            assertFalse(CodeBridgeAdapterRegistry.isTrustedForAutomation(url))
            assertEquals(
                "https://chat.deepseek.com/",
                CodeBridgeBrowserCompatibility.recoveredInitialUrl(url),
            )
        }
    }

    @Test
    fun disabledSendButtonStillIdentifiesComposerAndManualSendPath() {
        val url = "https://chat.deepseek.com/a/chat/s/abc123456"
        val adapter = CodeBridgeAdapterRegistry.forUrl(url)
        val health = CodeBridgeAdapterRegistry.evaluateHealth(
            adapter = adapter,
            url = url,
            composerCount = 1,
            sendCount = 1,
            sendEnabledCount = 0,
            responseCount = 0,
            generating = false,
            loginLikely = false,
        )
        assertEquals(AdapterConfidence.HIGH, health.confidence)
        assertTrue(health.canManualSend)
        assertFalse(health.canAutoSend)
        assertTrue(health.message.contains("enable after context"))
        val enabled = CodeBridgeAdapterRegistry.evaluateHealth(
            adapter, url, 1, 1, 1, 0,
            generating = false, loginLikely = false,
        )
        assertTrue(enabled.canAutoSend)
    }

    @Test
    fun deepSeekSelectorsAndScriptsAreRetained() {
        val adapter = CodeBridgeAdapterRegistry.deepSeek
        assertTrue(adapter.composerSelectors.any { it.contains("deepseek") })
        assertTrue(adapter.sendSelectors.any { it.contains("send") })
        val healthScript = CodeBridgeBrowserScripts.health(adapter)
        assertTrue(healthScript.contains("sendEnabledCount"))
        assertTrue(healthScript.contains("sendCandidateItems"))
        assertTrue(healthScript.contains("isSearchOrLoginField"))
    }

    @Test
    fun browserChromeDefaultsCompactAndExpandedUsesNoLayoutHeight() {
        assertEquals(
            CodeBridgeBrowserCompatibility.BrowserChromeMode.COMPACT,
            CodeBridgeBrowserCompatibility.defaultChromeMode(),
        )
        assertTrue(
            CodeBridgeBrowserCompatibility.detailsOverlayPage(
                CodeBridgeBrowserCompatibility.BrowserChromeMode.COMPACT, true,
            ),
        )
        assertEquals(
            0,
            CodeBridgeBrowserCompatibility.layoutChromeHeightDp(
                CodeBridgeBrowserCompatibility.BrowserChromeMode.EXPANDED,
            ),
        )
        assertTrue(
            CodeBridgeBrowserCompatibility.layoutChromeHeightDp(
                CodeBridgeBrowserCompatibility.BrowserChromeMode.COMPACT,
            ) <= 92,
        )
    }

    @Test
    fun mobileViewportPolicyMatchesPlainWebViewDefaults() {
        assertFalse(CodeBridgeBrowserCompatibility.USE_WIDE_VIEW_PORT)
        assertFalse(CodeBridgeBrowserCompatibility.LOAD_WITH_OVERVIEW_MODE)
        assertEquals(0, CodeBridgeBrowserCompatibility.INITIAL_SCALE_PERCENT)
        assertEquals(384, CodeBridgeBrowserCompatibility.expectedCssViewportWidth(1080, 2.8125f))
        assertTrue(CodeBridgeBrowserCompatibility.isPhysicalPixelViewport(1080, 1080, 2.8125f))
        assertFalse(CodeBridgeBrowserCompatibility.isPhysicalPixelViewport(384, 1080, 2.8125f))
    }

    @Test
    fun deepSeekUsesPlainParityLifecycleAndFreshInstancePolicy() {
        val deepSeek = "https://chat.deepseek.com/sign_in"
        assertEquals(
            CodeBridgeBrowserCompatibility.RenderingLayer.NONE,
            CodeBridgeBrowserCompatibility.renderingLayerForUrl(deepSeek),
        )
        assertEquals(
            "BOUND_DEFAULT",
            CodeBridgeBrowserCompatibility.rendererPriorityPolicyForUrl(deepSeek),
        )
        assertFalse(
            CodeBridgeBrowserCompatibility.deepSeekSoftwareLayerExperimentActive(
                deepSeek,
                "SOFTWARE",
            ),
        )
        assertFalse(CodeBridgeBrowserCompatibility.supportMultipleWindowsForUrl(deepSeek))
        assertFalse(
            CodeBridgeBrowserCompatibility.javaScriptCanOpenWindowsAutomaticallyForUrl(deepSeek),
        )
        assertFalse(
            CodeBridgeBrowserCompatibility.supportMultipleWindowsForUrl(
                "https://accounts.google.com/signin",
            ),
        )
        assertFalse(CodeBridgeBrowserCompatibility.automaticScriptsAllowed(deepSeek))
        assertTrue(CodeBridgeBrowserCompatibility.automaticScriptsSuppressed(deepSeek))
        assertFalse(
            CodeBridgeBrowserCompatibility.automaticScriptsAllowed(
                "https://chat.deepseek.com/",
            ),
        )
        assertTrue(
            CodeBridgeBrowserCompatibility.automaticScriptsAllowed(
                "https://chat.deepseek.com/a/chat/s/abc123",
            ),
        )
        assertEquals(
            CodeBridgeBrowserCompatibility.WebViewLifecycleAction.RESUME,
            CodeBridgeBrowserCompatibility.lifecycleAction("ON_RESUME"),
        )
        assertEquals(
            CodeBridgeBrowserCompatibility.WebViewLifecycleAction.PAUSE,
            CodeBridgeBrowserCompatibility.lifecycleAction("ON_PAUSE"),
        )
        assertEquals(
            CodeBridgeBrowserCompatibility.WebViewLifecycleAction.NONE,
            CodeBridgeBrowserCompatibility.lifecycleAction("ON_CREATE"),
        )
        assertTrue(
            CodeBridgeBrowserCompatibility.shouldRecreateWebViewForNavigation(
                currentInstanceIsDeepSeek = false,
                targetUrl = deepSeek,
                explicitNavigation = false,
            ),
        )
        assertFalse(
            CodeBridgeBrowserCompatibility.shouldRecreateWebViewForNavigation(
                currentInstanceIsDeepSeek = true,
                targetUrl = "https://chat.deepseek.com/a/chat/s/abc",
                explicitNavigation = true,
            ),
        )
        assertTrue(
            CodeBridgeBrowserCompatibility.shouldRecreateWebViewForNavigation(
                currentInstanceIsDeepSeek = true,
                targetUrl = deepSeek,
                explicitNavigation = true,
                explicitRetry = true,
            ),
        )
        assertTrue(
            CodeBridgeBrowserCompatibility.shouldRecreateWebViewForNavigation(
                currentInstanceIsDeepSeek = true,
                targetUrl = "https://example.com/",
                explicitNavigation = true,
            ),
        )
        assertFalse(
            CodeBridgeBrowserCompatibility.shouldRecreateWebViewForNavigation(
                currentInstanceIsDeepSeek = true,
                targetUrl = "https://accounts.google.com/signin",
                explicitNavigation = false,
            ),
        )
        assertTrue(CodeBridgeBrowserCompatibility.webContentsDebuggingEnabled(true))
        assertFalse(CodeBridgeBrowserCompatibility.webContentsDebuggingEnabled(false))
    }

    @Test
    fun headerOnlyProviderShellCountsAsBlank() {
        assertTrue(
            CodeBridgeBrowserCompatibility.isBlankPage(
                CodeBridgeBrowserCompatibility.PageProbeMetrics(
                    readyState = "complete",
                    bodyTextLength = 900,
                    visibleElementCount = 80,
                    bodyChildCount = 4,
                    inViewportTextLength = 13,
                    inViewportVisibleElementCount = 8,
                    inViewportInteractiveCount = 2,
                    inViewportEditableCount = 0,
                    innerWidth = 393,
                    innerHeight = 640,
                ),
            ),
        )
        assertFalse(
            CodeBridgeBrowserCompatibility.isBlankPage(
                CodeBridgeBrowserCompatibility.PageProbeMetrics(
                    readyState = "complete",
                    bodyTextLength = 900,
                    visibleElementCount = 80,
                    bodyChildCount = 4,
                    inViewportTextLength = 13,
                    inViewportVisibleElementCount = 8,
                    inViewportInteractiveCount = 2,
                    inViewportEditableCount = 1,
                    innerWidth = 393,
                    innerHeight = 640,
                ),
            ),
        )
    }

    @Test
    fun captureWaitsForStabilityAndIgnoresQuotedNonce() {
        val protocol = """
            <<<CB1:BEGIN nonce="abc123" tx="abc123-1">>>
            <<<CB1:FILE op="create" path="hello.txt">>>
            Hello
            <<<CB1:END_FILE nonce="abc123">>>
            <<<CB1:END nonce="abc123" ops="1">>>
        """.trimIndent()
        val quoted = protocol.replace("abc123", "quoted1")
        val engine = CodeBridgeCaptureEngine(expectedNonce = "abc123", stableMillis = 1_000)
        assertEquals(
            CaptureState.WAITING,
            engine.observe(CaptureObservation(quoted, false, 0)).state,
        )
        assertEquals(
            CaptureState.STABILIZING,
            engine.observe(CaptureObservation(protocol, false, 100)).state,
        )
        assertEquals(
            CaptureState.STABILIZING,
            engine.observe(CaptureObservation(protocol, false, 500)).state,
        )
        val validated = engine.observe(CaptureObservation(protocol, false, 1_200))
        assertEquals(CaptureState.VALIDATED, validated.state)
        assertNotNull(validated.protocolText)
        assertEquals(
            CaptureState.CAPTURED,
            engine.observe(CaptureObservation(protocol, false, 2_500)).state,
        )
    }

    @Test
    fun captureExtractsLatestBlockWhenConversationHasEarlierBlocks() {
        fun block(path: String) = """
            <<<CB1:BEGIN nonce="abc123" tx="abc123-$path">>>
            <<<CB1:FILE op="create" path="$path">>>
            Hello
            <<<CB1:END_FILE nonce="abc123">>>
            <<<CB1:END nonce="abc123" ops="1">>>
        """.trimIndent()
        val conversation = block("old.txt") + "\n\n" + block("new.txt")
        val extracted = CodeBridgeCaptureEngine.extractProtocol(conversation, "abc123")
        assertNotNull(extracted)
        assertTrue(extracted!!.contains("new.txt"))
        assertFalse(extracted.contains("old.txt"))
    }

    @Test
    fun deepSeekCompatibilityUserAgentKeepsDefaultWebViewMarkers() {
        val defaultUa =
            "Mozilla/5.0 (Linux; Android 14; 24117RN76G Build/UP1A; wv) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 " +
                "Chrome/138.0.7204.179 Mobile Safari/537.36"
        val ua = CodeBridgeBrowserCompatibility.browserUserAgent(defaultUa)
        assertEquals(defaultUa, ua)
        assertTrue(ua.contains("; wv"))
        assertTrue(ua.contains("Version/"))
    }

    @Test
    fun blankPageDetectionRequiresFinishedEmptyDom() {
        assertTrue(CodeBridgeBrowserCompatibility.isBlankPage("complete", 0, 0, 1))
        assertTrue(CodeBridgeBrowserCompatibility.isBlankPage("interactive", 2, 2, 2))
        assertFalse(CodeBridgeBrowserCompatibility.isBlankPage("loading", 0, 0, 0))
        assertFalse(CodeBridgeBrowserCompatibility.isBlankPage("complete", 20, 0, 1))
        assertFalse(CodeBridgeBrowserCompatibility.isBlankPage("complete", 0, 12, 1))
        // Regression: DeepSeek can have a full DOM while nothing painted is
        // inside the short embedded viewport. That is blank to the user.
        assertTrue(
            CodeBridgeBrowserCompatibility.isBlankPage(
                CodeBridgeBrowserCompatibility.PageProbeMetrics(
                    readyState = "complete",
                    bodyTextLength = 400,
                    visibleElementCount = 80,
                    bodyChildCount = 3,
                    inViewportTextLength = 0,
                    inViewportVisibleElementCount = 1,
                    inViewportInteractiveCount = 0,
                    innerWidth = 393,
                    innerHeight = 260,
                ),
            ),
        )
        assertFalse(
            CodeBridgeBrowserCompatibility.isBlankPage(
                CodeBridgeBrowserCompatibility.PageProbeMetrics(
                    readyState = "complete",
                    bodyTextLength = 400,
                    visibleElementCount = 80,
                    bodyChildCount = 3,
                    inViewportTextLength = 20,
                    inViewportVisibleElementCount = 10,
                    inViewportInteractiveCount = 2,
                ),
            ),
        )
        assertFalse(CodeBridgeBrowserCompatibility.shouldShowBlankPage(1, 10_000))
        assertFalse(CodeBridgeBrowserCompatibility.shouldShowBlankPage(2, 3_999))
        assertTrue(CodeBridgeBrowserCompatibility.shouldShowBlankPage(2, 4_000))
    }

    @Test
    fun diagnosticSanitizerRemovesUrlsAndLongTokens() {
        val diagnostic = CodeBridgeBrowserCompatibility.sanitizedDiagnostic(
            "Failed https://chat.deepseek.com/?token=abcdefghijklmnopqrstuvwxyz123456 " +
                "abcdefghijklmnopqrstuvwxyz123456",
        )
        assertEquals("Failed [url] [token]", diagnostic)
    }

    @Test
    fun diagnosticsAndClearScriptCoverBlankPageEvidence() {
        val summary = CodeBridgeBrowserCompatibility.diagnosticSummary(
            CodeBridgeBrowserCompatibility.PageProbeMetrics(
                readyState = "complete",
                bodyTextLength = 400,
                visibleElementCount = 80,
                bodyChildCount = 3,
                inViewportTextLength = 0,
                inViewportVisibleElementCount = 1,
                inViewportInteractiveCount = 0,
                innerWidth = 393,
                innerHeight = 260,
                iframeCount = 1,
                resourceCount = 25,
                colorScheme = "dark",
            ),
            "Mozilla/5.0 Chrome/138.0.7204.179 Mobile Safari/537.36",
        )
        assertTrue(summary.contains("viewport=393x260"))
        assertTrue(summary.contains("text=400/0"))
        assertTrue(summary.contains("Chrome/138.0.7204.179"))
        assertTrue(CodeBridgeBrowserScripts.CLEAR_SITE_DATA.contains("getRegistrations"))
        assertTrue(CodeBridgeBrowserScripts.CLEAR_SITE_DATA.contains("caches.delete"))
        assertTrue(CodeBridgeBrowserScripts.CLEAR_SITE_DATA.contains("indexedDB.deleteDatabase"))
        assertTrue(CodeBridgeBrowserScripts.PAGE_PROBE.contains("inViewportInteractiveCount"))
    }

    @Test
    fun googleGsiTransformIsBlockedOnlyAsMainFrameDestination() {
        assertTrue(
            CodeBridgeBrowserCompatibility.isGoogleGsiTransform(
                "https://accounts.google.com/gsi/transform?client_id=x",
            ),
        )
        assertEquals(
            CodeBridgeBrowserCompatibility.MainFrameNavigation.BLOCK_GOOGLE_GSI_TRANSFORM,
            CodeBridgeBrowserCompatibility.mainFrameNavigation(
                "https://accounts.google.com/gsi/transform",
            ),
        )
        assertEquals(
            CodeBridgeBrowserCompatibility.MainFrameNavigation.ALLOW,
            CodeBridgeBrowserCompatibility.mainFrameNavigation("https://chat.deepseek.com/sign_in"),
        )
        assertEquals(
            CodeBridgeBrowserCompatibility.MainFrameNavigation.ALLOW,
            CodeBridgeBrowserCompatibility.mainFrameNavigation(
                "https://chat.deepseek.com/sign_in",
            ),
        )
        assertFalse(
            CodeBridgeBrowserCompatibility.isGoogleGsiTransform(
                "https://accounts.google.com.evil.example/gsi/transform",
            ),
        )
    }

    @Test
    fun authIntermediatesAreNotPersistedAndBlankCardIsSuppressedOnlyThere() {
        assertTrue(
            CodeBridgeBrowserCompatibility.isSensitiveAuthUrl(
                "https://accounts.google.com/gsi/transform",
            ),
        )
        assertTrue(
            CodeBridgeBrowserCompatibility.isSensitiveAuthUrl(
                "https://chat.deepseek.com/auth/callback?code=secret",
            ),
        )
        assertFalse(
            CodeBridgeBrowserCompatibility.isSensitiveAuthUrl(
                "https://chat.deepseek.com/sign_in",
            ),
        )
        assertEquals(
            "https://chat.deepseek.com/",
            CodeBridgeBrowserCompatibility.recoveredInitialUrl(
                "https://accounts.google.com/gsi/transform",
            ),
        )
        assertEquals(
            "https://chat.deepseek.com/sign_in",
            CodeBridgeBrowserCompatibility.recoveredInitialUrl(
                "https://chat.deepseek.com/sign_in",
            ),
        )
        val collapsed = CodeBridgeBrowserCompatibility.PageProbeMetrics(
            readyState = "complete",
            bodyTextLength = 0,
            visibleElementCount = 0,
            bodyChildCount = 0,
            innerWidth = 1080,
            innerHeight = 0,
        )
        assertTrue(
            CodeBridgeBrowserCompatibility.shouldSuppressBlankPage(
                "https://accounts.google.com/gsi/transform",
                popupOpen = false,
                metrics = collapsed,
            ),
        )
        assertTrue(
            CodeBridgeBrowserCompatibility.shouldSuppressBlankPage(
                "https://chat.deepseek.com/sign_in",
                popupOpen = true,
                metrics = null,
            ),
        )
        // DeepSeek's own blank sign-in page must still produce diagnostics.
        assertFalse(
            CodeBridgeBrowserCompatibility.shouldSuppressBlankPage(
                "https://chat.deepseek.com/sign_in",
                popupOpen = false,
                metrics = collapsed.copy(innerHeight = 640),
            ),
        )
        assertTrue(CodeBridgeBrowserCompatibility.MIN_BROWSER_HEIGHT_DP >= 320)
        // 1214: the old DeepSeek stylesheet forced height:auto/min-height:0
        // and collapsed the sign-in shell (bodyClientHeight=0, white page).
        // No height-collapsing DeepSeek script may be reintroduced.
        assertFalse(CodeBridgeBrowserScripts.PAGE_PROBE.contains("codebridge-deepseek-layout"))
        assertFalse(CodeBridgeBrowserScripts.PAGE_PROBE.contains("min-height"))
        assertFalse(CodeBridgeBrowserScripts.CLEAR_SITE_DATA.contains("chat.deepseek.com"))
    }

    @Test
    fun captureRejectsGeneratingAndIncompleteResponses() {
        val incomplete = "<<<CB1:BEGIN nonce=\"abc123\">>>\n<<<CB1:FILE op=\"create\" path=\"x.txt\">>>"
        val engine = CodeBridgeCaptureEngine(expectedNonce = "abc123")
        assertNull(CodeBridgeCaptureEngine.extractProtocol(incomplete, "abc123"))
        assertEquals(
            CaptureState.GENERATING,
            engine.observe(CaptureObservation(incomplete, true, 0)).state,
        )
    }
    @Test
    fun screenshotUsesPixelCopyOnlyWithAttachedWindow() {
        assertEquals(
            CodeBridgeBrowserCompatibility.ScreenshotCaptureMethod.PIXEL_COPY,
            CodeBridgeBrowserCompatibility.screenshotCaptureMethod(
                hasWindow = true,
                attachedToWindow = true,
            ),
        )
        assertEquals(
            CodeBridgeBrowserCompatibility.ScreenshotCaptureMethod.WEBVIEW_DRAW_FALLBACK,
            CodeBridgeBrowserCompatibility.screenshotCaptureMethod(
                hasWindow = false,
                attachedToWindow = true,
            ),
        )
        assertEquals(
            CodeBridgeBrowserCompatibility.ScreenshotCaptureMethod.WEBVIEW_DRAW_FALLBACK,
            CodeBridgeBrowserCompatibility.screenshotCaptureMethod(
                hasWindow = true,
                attachedToWindow = false,
            ),
        )
    }


    @Test
    fun deepSeekBrowserUsesPlainActivityNotComposeHost() {
        assertFalse(DeepSeekBrowserActivityPolicy.COMPOSE_WEBVIEW_HOST)
        assertFalse(DeepSeekBrowserActivityPolicy.JAVASCRIPT_INTERFACE)
        assertFalse(DeepSeekBrowserActivityPolicy.CUSTOM_USER_AGENT)
        assertFalse(DeepSeekBrowserActivityPolicy.CUSTOM_VIEWPORT)
        assertFalse(DeepSeekBrowserActivityPolicy.CUSTOM_LAYER)
        assertFalse(DeepSeekBrowserActivityPolicy.CUSTOM_MULTIPLE_WINDOWS)
        assertFalse(
            CodeBridgeBrowserCompatibility.automaticScriptsAllowed(
                "https://chat.deepseek.com/sign_in",
            ),
        )
        assertTrue(
            CodeBridgeBrowserCompatibility.automaticScriptsAllowed(
                "https://chat.deepseek.com/a/chat/s/abc123",
            ),
        )
    }
}
