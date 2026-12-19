package com.jarves.mh.codebridge.browser

import com.jarves.mh.codebridge.settings.CodeBridgeSiteCalibration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeBridgeBrowserLogicTest {
    @Test
    fun knownProviderAndConversationCanReachHighConfidence() {
        val adapter = CodeBridgeAdapterRegistry.forUrl("https://chatgpt.com/c/abc123456")
        val health = CodeBridgeAdapterRegistry.evaluateHealth(
            adapter = adapter,
            url = "https://chatgpt.com/c/abc123456",
            composerCount = 1,
            sendCount = 1,
            responseCount = 2,
            generating = false,
            loginLikely = false,
            calibrated = false,
        )
        assertEquals("chatgpt", adapter.id)
        assertEquals(AdapterConfidence.HIGH, health.confidence)
        assertTrue(health.canAutoSend)
    }

    @Test
    fun ambiguousComposerAndUnsupportedSiteFailSafe() {
        val adapter = CodeBridgeAdapterRegistry.forUrl("https://example.com/chat/12345678")
        val health = CodeBridgeAdapterRegistry.evaluateHealth(
            adapter = adapter,
            url = "https://example.com/chat/12345678",
            composerCount = 2,
            sendCount = 1,
            responseCount = 1,
            generating = false,
            loginLikely = false,
            calibrated = false,
        )
        assertEquals(AdapterConfidence.LOW, health.confidence)
        assertFalse(health.canAutoSend)
        assertFalse(
            CodeBridgeAdapterRegistry.isTrustedForAutomation(
                "https://example.com/",
                CodeBridgeSiteCalibration(),
            ),
        )
        assertTrue(
            CodeBridgeAdapterRegistry.isTrustedForAutomation(
                "https://example.com/",
                CodeBridgeSiteCalibration(composerSelector = "textarea"),
            ),
        )
    }

    @Test
    fun disabledSendButtonStillIdentifiesComposerAndManualSendPath() {
        val adapter = CodeBridgeAdapterRegistry.forUrl("https://claude.ai/chat/abc123456")
        val health = CodeBridgeAdapterRegistry.evaluateHealth(
            adapter = adapter,
            url = "https://claude.ai/chat/abc123456",
            composerCount = 1,
            sendCount = 1,
            sendEnabledCount = 0,
            responseCount = 0,
            generating = false,
            loginLikely = false,
            calibrated = false,
        )
        assertEquals(AdapterConfidence.HIGH, health.confidence)
        assertTrue(health.canManualSend)
        assertFalse(health.canAutoSend)
        assertTrue(health.message.contains("enable after context"))
        val enabled = CodeBridgeAdapterRegistry.evaluateHealth(
            adapter, "https://claude.ai/chat/abc123456", 1, 1, 1, 0,
            generating = false, loginLikely = false, calibrated = false,
        )
        assertTrue(enabled.canAutoSend)
    }

    @Test
    fun providerSelectorsCoverScreenshotProviders() {
        val byId = CodeBridgeAdapterRegistry.providers.associateBy { it.id }
        assertTrue(byId.getValue("chatgpt").composerSelectors.any { it.contains("prompt-textarea") })
        assertTrue(byId.getValue("chatgpt").composerSelectors.any { it.contains("ProseMirror") })
        assertTrue(byId.getValue("chatgpt").composerSelectors.any { it.contains("اسأل") })
        assertTrue(byId.getValue("chatgpt").sendSelectors.any { it.contains("composer-submit-button") })
        assertTrue(byId.getValue("chatgpt").sendSelectors.any { it.contains("إرسال") })
        assertTrue(byId.getValue("claude").composerSelectors.any { it.contains("ProseMirror") })
        assertTrue(byId.getValue("gemini").composerSelectors.any { it.contains("ql-editor") })
        assertTrue(byId.getValue("perplexity").composerSelectors.any { it.contains("ask") })
        assertTrue(byId.getValue("deepseek").composerSelectors.any { it.contains("deepseek") })
        assertTrue(byId.getValue("grok").composerSelectors.any { it.contains("ask") })
        val healthScript = CodeBridgeBrowserScripts.health(
            byId.getValue("gemini"), CodeBridgeSiteCalibration(),
        )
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
    fun mobileViewportPolicyUsesCssPixelsNotPhysicalPixels() {
        assertTrue(CodeBridgeBrowserCompatibility.USE_WIDE_VIEW_PORT)
        assertFalse(CodeBridgeBrowserCompatibility.LOAD_WITH_OVERVIEW_MODE)
        assertEquals(0, CodeBridgeBrowserCompatibility.INITIAL_SCALE_PERCENT)
        assertEquals(384, CodeBridgeBrowserCompatibility.expectedCssViewportWidth(1080, 2.8125f))
        assertTrue(CodeBridgeBrowserCompatibility.isPhysicalPixelViewport(1080, 1080, 2.8125f))
        assertFalse(CodeBridgeBrowserCompatibility.isPhysicalPixelViewport(384, 1080, 2.8125f))
    }

    @Test
    fun deepSeekOnlyUsesSoftwareLayerAndDefaultRendererPriority() {
        assertEquals(
            CodeBridgeBrowserCompatibility.RenderingLayer.SOFTWARE,
            CodeBridgeBrowserCompatibility.renderingLayerForUrl(
                "https://chat.deepseek.com/sign_in",
            ),
        )
        assertEquals(
            "BOUND_DEFAULT",
            CodeBridgeBrowserCompatibility.rendererPriorityPolicyForUrl(
                "https://chat.deepseek.com/sign_in",
            ),
        )
        assertTrue(
            CodeBridgeBrowserCompatibility.deepSeekSoftwareLayerExperimentActive(
                "https://chat.deepseek.com/sign_in",
                "SOFTWARE",
            ),
        )
        assertFalse(
            CodeBridgeBrowserCompatibility.deepSeekSoftwareLayerExperimentActive(
                "https://chat.deepseek.com/sign_in",
                "HARDWARE",
            ),
        )
        listOf(
            "https://claude.ai/new",
            "https://chatgpt.com/",
            "https://gemini.google.com/app",
            "https://grok.com/",
            "https://www.perplexity.ai/",
            "https://deepseek.example.com/",
            "https://chat.deepseek.com.evil.example/sign_in",
            null,
        ).forEach { url ->
            assertEquals(
                CodeBridgeBrowserCompatibility.RenderingLayer.HARDWARE,
                CodeBridgeBrowserCompatibility.renderingLayerForUrl(url),
            )
            assertEquals(
                "IMPORTANT",
                CodeBridgeBrowserCompatibility.rendererPriorityPolicyForUrl(url),
            )
            assertFalse(
                CodeBridgeBrowserCompatibility.deepSeekSoftwareLayerExperimentActive(
                    url,
                    "SOFTWARE",
                ),
            )
        }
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
    fun deepSeekCompatibilityUserAgentRemovesOnlyWebViewMarkers() {
        val defaultUa =
            "Mozilla/5.0 (Linux; Android 14; 24117RN76G Build/UP1A; wv) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 " +
                "Chrome/138.0.7204.179 Mobile Safari/537.36"
        val ua = CodeBridgeBrowserCompatibility.browserUserAgent(defaultUa)
        assertEquals(
            "Mozilla/5.0 (Linux; Android 14; 24117RN76G Build/UP1A) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/138.0.7204.179 Mobile Safari/537.36",
            ua,
        )
        assertFalse(ua.contains("; wv"))
        assertFalse(ua.contains("Version/"))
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
            CodeBridgeBrowserCompatibility.mainFrameNavigation("https://claude.ai/login"),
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
                "https://claude.ai/auth/callback?code=secret",
            ),
        )
        assertFalse(
            CodeBridgeBrowserCompatibility.isSensitiveAuthUrl(
                "https://chat.deepseek.com/sign_in",
            ),
        )
        assertEquals(
            "https://claude.ai/",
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
                "https://claude.ai/login",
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

}
