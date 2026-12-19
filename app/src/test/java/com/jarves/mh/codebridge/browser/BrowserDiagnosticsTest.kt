package com.jarves.mh.codebridge.browser

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserDiagnosticsTest {
    private fun native(
        url: String = "https://chat.deepseek.com/a/chat/s/abc123456",
        layerType: String = "HARDWARE",
        renderingExperiment: String = "NONE",
        deepSeekSoftwareLayerActive: Boolean = false,
        rendererPriorityPolicy: String = "IMPORTANT",
        supportMultipleWindows: Boolean = false,
        lifecycleResumed: Boolean = true,
        webViewGeneration: Int = 3,
        providerTransitionCount: Int = 2,
        freshDeepSeekInstance: Boolean = true,
        plainParityActive: Boolean = false,
        automaticScriptsSuppressed: Boolean = false,
        userAgentHasWebViewMarker: Boolean = false,
    ) =
        DiagnosticNativeWebView(
            widthPx = 1080,
            heightPx = 1800,
            widthDp = 360.0,
            heightDp = 600.0,
            visibility = "VISIBLE",
            attached = true,
            density = 3.0,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            layoutWidthPx = 1080,
            layoutHeightPx = 1800,
            layerType = layerType,
            renderingExperiment = renderingExperiment,
            deepSeekSoftwareLayerActive = deepSeekSoftwareLayerActive,
            rendererPriorityPolicy = rendererPriorityPolicy,
            supportMultipleWindows = supportMultipleWindows,
            javaScriptCanOpenWindowsAutomatically = supportMultipleWindows,
            lifecycleResumed = lifecycleResumed,
            webViewGeneration = webViewGeneration,
            providerTransitionCount = providerTransitionCount,
            freshDeepSeekInstance = freshDeepSeekInstance,
            plainParityActive = plainParityActive,
            automaticScriptsSuppressed = automaticScriptsSuppressed,
            userAgentHasWebViewMarker = userAgentHasWebViewMarker,
            url = BrowserDiagnostics.sanitizeUrl(url),
            title = "DeepSeek",
            userAgent = "Android 14 · Chrome/138 · Mobile",
            loadingProgress = 100,
            loading = false,
            rendererStatus = "HEALTHY",
            mainDocumentStatus = "LOADED",
        )

    private fun diagnosticJson(
        blank: Boolean = false,
        headerOnly: Boolean = false,
        login: Boolean = false,
        captcha: Boolean = false,
        visibleComposer: Boolean = true,
        visibleSend: Boolean = true,
        coveredComposer: Boolean = false,
        coveredByValue: Any? = null,
        bodyClientHeight: Int = 600,
        offscreenVisibleCount: Int = 0,
        overlays: JSONArray = JSONArray(),
        authElements: JSONArray = JSONArray(),
    ): JSONObject {
        fun element(kind: String, visible: Boolean, editable: Boolean, covered: Boolean = false) =
            JSONObject()
                .put("kind", kind)
                .put("tagName", if (kind == "SEND") "button" else "div")
                .put("role", if (editable) "textbox" else "button")
                .put("label", kind.lowercase())
                .put("placeholder", "")
                .put("left", 20).put("top", 500).put("right", 340).put("bottom", 550)
                .put("width", 320).put("height", 50)
                .put("display", if (visible) "block" else "none")
                .put("visibility", if (visible) "visible" else "hidden")
                .put("opacity", if (visible) 1.0 else 0.0)
                .put("insideViewport", visible)
                .put("intersectsViewport", visible)
                .put("nonZeroDimensions", visible)
                .put("disabled", false)
                .put("editable", editable)
                .put(
                    "coveredBy",
                    when {
                        covered -> "div overlay"
                        coveredByValue == null -> JSONObject.NULL
                        else -> coveredByValue
                    },
                )
                .put("associatedWithComposer", kind == "SEND")
        val allElements = JSONArray()
            .put(element("COMPOSER", visibleComposer, true, coveredComposer))
            .put(element("SEND", visibleSend, false))
            .put(element("RESPONSE", true, false))
        for (i in 0 until authElements.length()) allElements.put(authElements.optJSONObject(i))
        return JSONObject()
            .put("innerWidth", 360)
            .put("innerHeight", 600)
            .put("outerWidth", 360)
            .put("outerHeight", 600)
            .put("devicePixelRatio", 3.0)
            .put("documentClientWidth", 360)
            .put("documentClientHeight", 600)
            .put("bodyClientWidth", 360)
            .put("bodyClientHeight", bodyClientHeight)
            .put("readyState", "complete")
            .put("visibilityState", "visible")
            .put("url", "https://chat.deepseek.com/a/chat/s/abc123456")
            .put("domElementCount", if (blank) 3 else 200)
            .put("visibleElementCount", if (blank) 1 else 100)
            .put(
                "inViewportVisibleElementCount",
                when {
                    blank -> 1
                    headerOnly -> 8
                    else -> 80
                },
            )
            .put("interactiveElementCount", if (blank) 0 else 20)
            .put(
                "inViewportInteractiveCount",
                when {
                    blank -> 0
                    headerOnly -> 2
                    else -> 12
                },
            )
            .put("inViewportEditableCount", if (visibleComposer && !blank && !headerOnly) 1 else 0)
            .put(
                "inViewportTextLength",
                when {
                    blank -> 0
                    headerOnly -> 20
                    else -> 900
                },
            )
            .put("bodyTextLength", if (blank) 0 else 1200)
            .put("iframeCount", 0)
            .put("shadowRootCount", 1)
            .put("offscreenVisibleCount", offscreenVisibleCount)
            .put("resourceTimingCount", 30)
            .put("openerAvailable", false)
            .put("documentHasFocus", true)
            .put("activeElementTag", "input")
            .put("activeElementType", "password")
            .put("activeElementRole", "")
            .put("activeElementValue", "must-not-be-reported")
            .put("composerCandidateCount", 1)
            .put("sendCandidateCount", 1)
            .put("responseCandidateCount", 1)
            .put("loginDetected", login)
            .put("captchaDetected", captcha)
            .put("generating", false)
            .put("elements", allElements)
            .put("overlays", overlays)
    }

    private fun evaluate(
        json: JSONObject?,
        url: String = "https://chat.deepseek.com/a/chat/s/abc123456",
        nativeOverride: DiagnosticNativeWebView? = null,
    ): BrowserDiagnosticSnapshot {
        val adapter = CodeBridgeAdapterRegistry.forUrl(url)
        val health = CodeBridgeAdapterRegistry.evaluateHealth(
            adapter = adapter,
            url = url,
            composerCount = 1,
            sendCount = 1,
            sendEnabledCount = 1,
            responseCount = 1,
            generating = false,
            loginLikely = json?.optBoolean("loginDetected") ?: false,
        )
        return BrowserDiagnostics.evaluate(
            sessionId = "session-1",
            timestampMillis = 1_700_000_000_000,
            trigger = "MANUAL",
            provider = adapter.displayName,
            appVersion = "test",
            browserVersion = "WebView test",
            native = nativeOverride ?: native(url),
            diagnosticJson = json,
            existingHealth = health,
            trusted = true,
            javaScriptErrors = emptyList(),
            resourceFailures = emptyList(),
            popupEvents = emptyList(),
            popupState = "NONE",
            popupWidthPx = 0,
            popupHeightPx = 0,
            popupVisible = false,
            authenticationStatus = "NOT_ATTEMPTED_OR_UNKNOWN",
        )
    }

    @Test
    fun healthyVisiblePageCanBeReadyAndHighConfidence() {
        val snapshot = evaluate(diagnosticJson())
        assertEquals(DiagnosticPageHealth.HEALTHY, snapshot.pageHealth)
        assertEquals(DiagnosticAdapterHealth.HEALTHY, snapshot.adapter.health)
        assertEquals(DiagnosticAutomationReadiness.READY, snapshot.automationReadiness)
        assertEquals(AdapterConfidence.HIGH, snapshot.adapter.confidence)
        assertTrue(snapshot.captureAllowed)
    }

    @Test
    fun blankAndHeaderOnlyPagesAreNeverReadyOrHigh() {
        val blank = evaluate(diagnosticJson(blank = true))
        assertEquals(DiagnosticPageHealth.FAILED, blank.pageHealth)
        assertEquals(DiagnosticAutomationReadiness.NOT_READY, blank.automationReadiness)
        assertEquals(AdapterConfidence.LOW, blank.adapter.confidence)
        assertFalse(blank.captureAllowed)

        val header = evaluate(diagnosticJson(headerOnly = true, visibleComposer = false))
        assertTrue(header.headerOnly)
        assertEquals(DiagnosticPageHealth.FAILED, header.pageHealth)
        assertEquals(DiagnosticAutomationReadiness.NOT_READY, header.automationReadiness)
        assertEquals(AdapterConfidence.LOW, header.adapter.confidence)
    }

    @Test
    fun hiddenOrCoveredComposerDoesNotCountAsVisible() {
        val hidden = evaluate(diagnosticJson(visibleComposer = false))
        assertEquals(0, hidden.adapter.visibleComposers)
        assertEquals(DiagnosticAutomationReadiness.NOT_READY, hidden.automationReadiness)

        val covered = evaluate(diagnosticJson(coveredComposer = true))
        assertEquals(0, covered.adapter.visibleComposers)
        assertEquals(AdapterConfidence.LOW, covered.adapter.confidence)
    }

    @Test
    fun loginAndCaptchaBlockAutomation() {
        val login = evaluate(diagnosticJson(login = true))
        assertEquals(DiagnosticPageHealth.DEGRADED, login.pageHealth)
        assertEquals(DiagnosticAutomationReadiness.NOT_READY, login.automationReadiness)
        assertFalse(login.captureAllowed)

        val captcha = evaluate(diagnosticJson(captcha = true))
        assertEquals(DiagnosticAutomationReadiness.NOT_READY, captcha.automationReadiness)
        assertEquals(AdapterConfidence.LOW, captcha.adapter.confidence)
    }

    @Test
    fun healthyPageMissingSendNeedsManualInspection() {
        val snapshot = evaluate(diagnosticJson(visibleSend = false))
        assertEquals(DiagnosticPageHealth.HEALTHY, snapshot.pageHealth)
        assertEquals(
            DiagnosticAutomationReadiness.NEEDS_MANUAL_INSPECTION,
            snapshot.automationReadiness,
        )
        assertEquals(AdapterConfidence.MEDIUM, snapshot.adapter.confidence)
    }

    @Test
    fun unknownDiagnosticIsNotReady() {
        val snapshot = evaluate(null)
        assertEquals(DiagnosticPageHealth.UNKNOWN, snapshot.pageHealth)
        assertEquals(DiagnosticAdapterHealth.UNKNOWN, snapshot.adapter.health)
        assertEquals(DiagnosticAutomationReadiness.NOT_READY, snapshot.automationReadiness)
    }

    @Test
    fun urlsAndTextAreRedacted() {
        val sanitized = BrowserDiagnostics.sanitizeUrl(
            "https://noSend.ai/auth/callback?code=secret123&next=/chat/abc#token=secret",
        )
        assertFalse(sanitized.contains("secret123"))
        assertFalse(sanitized.contains("#"))
        assertTrue(sanitized.contains("code=[redacted]"))
        assertTrue(sanitized.contains("next=[redacted]"))

        val text = BrowserDiagnostics.sanitizeText(
            "user@example.com token=abcdefghijklmnopqrstuvwxyz123456 https://example.com/?token=secret",
        )
        assertFalse(text.contains("user@example.com"))
        assertFalse(text.contains("abcdefghijklmnopqrstuvwxyz123456"))
        assertFalse(text.contains("token=secret"))
    }

    @Test
    fun reportHasStableSchemaAndMultipleSessions() {
        val snapshot = evaluate(diagnosticJson())
        val report = BrowserDiagnostics.reportJson(listOf(snapshot, snapshot), 1_700_000_100_000)
        assertEquals(1, report.getInt("reportVersion"))
        assertEquals(2, report.getInt("sessionCount"))
        val session = report.getJSONArray("sessions").getJSONObject(0)
        assertEquals("session-1", session.getString("sessionId"))
        assertEquals("READY", session.getJSONObject("automation").getString("readiness"))
        assertTrue(session.has("nativeWebView"))
        assertTrue(session.has("viewport"))
        assertTrue(session.has("limitations"))
        assertTrue(snapshot.summary().contains("Automation readiness: READY"))
        assertEquals(
            "HARDWARE",
            session.getJSONObject("nativeWebView").getString("layerType"),
        )
        assertEquals(
            "NONE",
            session.getJSONObject("nativeWebView").getString("renderingExperiment"),
        )
        assertTrue(session.getJSONObject("viewport").getBoolean("documentHasFocus"))
        assertEquals(
            "input",
            session.getJSONObject("viewport").getString("activeElementTag"),
        )
        assertEquals(
            "password",
            session.getJSONObject("viewport").getString("activeElementType"),
        )
        assertFalse(session.toString().contains("must-not-be-reported"))
        assertTrue(snapshot.summary().contains("active=input type=password"))
    }

    @Test
    fun deepSeekLifecycleAndFocusEvidenceAreReported() {
        val url = "https://chat.deepseek.com/sign_in"
        val snapshot = evaluate(
            diagnosticJson(login = true),
            url = url,
            nativeOverride = native(
                url = url,
                layerType = "NONE",
                renderingExperiment = "DEEPSEEK_PLAIN_PARITY",
                deepSeekSoftwareLayerActive = false,
                rendererPriorityPolicy = "BOUND_DEFAULT",
                supportMultipleWindows = false,
                lifecycleResumed = true,
                webViewGeneration = 4,
                providerTransitionCount = 1,
                freshDeepSeekInstance = true,
                plainParityActive = true,
                automaticScriptsSuppressed = true,
                userAgentHasWebViewMarker = true,
            ),
        )
        val nativeJson = snapshot.toJson().getJSONObject("nativeWebView")
        assertEquals("NONE", nativeJson.getString("layerType"))
        assertEquals(
            "DEEPSEEK_PLAIN_PARITY",
            nativeJson.getString("renderingExperiment"),
        )
        assertFalse(nativeJson.getBoolean("deepSeekSoftwareLayerActive"))
        assertEquals("BOUND_DEFAULT", nativeJson.getString("rendererPriorityPolicy"))
        assertFalse(nativeJson.getBoolean("supportMultipleWindows"))
        assertTrue(nativeJson.getBoolean("lifecycleResumed"))
        assertEquals(4, nativeJson.getInt("webViewGeneration"))
        assertEquals(1, nativeJson.getInt("providerTransitionCount"))
        assertTrue(nativeJson.getBoolean("freshDeepSeekInstance"))
        assertTrue(nativeJson.getBoolean("plainParityActive"))
        assertTrue(nativeJson.getBoolean("automaticScriptsSuppressed"))
        assertTrue(nativeJson.getBoolean("userAgentHasWebViewMarker"))
        assertTrue(snapshot.summary().contains("lifecycleResumed=true"))
        assertTrue(snapshot.summary().contains("plainParity=true"))
        assertTrue(snapshot.summary().contains("autoScriptsSuppressed=true"))
        assertTrue(snapshot.summary().contains("documentHasFocus=true"))
    }

    @Test
    fun diagnosticScriptIsReadOnlyAndUsesExistingSelectors() {
        val adapter = CodeBridgeAdapterRegistry.forUrl("https://chat.deepseek.com/")
        val script = BrowserDiagnosticScript.script(adapter)
        assertTrue(script.contains("message deepseek"))
        assertTrue(script.contains("elementFromPoint"))
        assertTrue(script.contains("document.hasFocus()"))
        assertTrue(script.contains("document.activeElement"))
        assertTrue(script.contains("activeElementType"))
        assertFalse(script.contains("activeElement.value"))
        assertFalse(script.contains(".value"))
        assertTrue(script.contains("getBoundingClientRect"))
        assertFalse(script.contains(".click("))
        assertFalse(script.contains("dispatchEvent"))
        assertFalse(script.contains("addEventListener"))
        assertFalse(script.contains("localStorage"))
        assertFalse(script.contains("document.cookie"))
    }

    @Test
    fun resourceTypesAreClassified() {
        assertEquals("SCRIPT", BrowserDiagnostics.resourceType("https://example.com/app.js"))
        assertEquals("STYLESHEET", BrowserDiagnostics.resourceType("https://example.com/app.css"))
        assertEquals(
            "CAPTCHA",
            BrowserDiagnostics.resourceType("https://challenges.example.com/turnstile/v0"),
        )
    }
    @Test
    fun coveredByNullRepresentationsDoNotCoverComposer() {
        for (value in listOf<Any?>(null, "null", " NULL ", "", "undefined")) {
            val snapshot = evaluate(diagnosticJson(coveredByValue = value))
            assertEquals(1, snapshot.adapter.visibleComposers)
            assertEquals(null, snapshot.elements.first { it.kind == "COMPOSER" }.coveredBy)
        }
        val covered = evaluate(diagnosticJson(coveredByValue = "div backdrop"))
        assertEquals(0, covered.adapter.visibleComposers)
    }

    @Test
    fun spaZeroBodyHeightAndOffscreenElementsDoNotBlockVisibleComposer() {
        val snapshot = evaluate(
            diagnosticJson(bodyClientHeight = 0, offscreenVisibleCount = 161),
        )
        assertEquals(DiagnosticPageHealth.HEALTHY, snapshot.pageHealth)
        assertTrue(snapshot.pageReasons.contains("ZERO_BODY_HEIGHT"))
        assertTrue(snapshot.pageReasons.contains("VISIBLE_ELEMENTS_OFFSCREEN"))
        assertEquals(1, snapshot.adapter.visibleComposers)
        assertEquals(AdapterConfidence.HIGH, snapshot.adapter.confidence)
        assertEquals(DiagnosticAutomationReadiness.READY, snapshot.automationReadiness)
    }

    @Test
    fun overlayClassificationSeparatesBlockersFromLayoutContainers() {
        fun overlay(
            tag: String,
            label: String,
            pointerEvents: String,
            coversAuth: Boolean = false,
        ) = DiagnosticOverlay(
            tagName = tag,
            role = "",
            label = label,
            left = 0.0,
            top = 0.0,
            width = 384.0,
            height = 668.0,
            viewportAreaRatio = 1.0,
            position = "fixed",
            zIndex = "auto",
            opacity = 1.0,
            backgroundColor = "rgba(0, 0, 0, 0)",
            pointerEvents = pointerEvents,
            coversComposer = false,
            coversAuthControl = coversAuth,
        )
        val transparent = overlay(
            "div",
            "fixed inset-0 bg-transparent pointer-events-auto",
            "auto",
        )
        assertEquals("TRANSPARENT_TOUCH_BLOCKER", transparent.classification)
        assertTrue(transparent.blocking)
        assertTrue(transparent.guidance.contains("يدويًا"))

        val promo = overlay(
            "div",
            "الأفضل في التطبيق. ١٫٤ مليون تقييم تنزيل الآن",
            "none",
        )
        assertEquals("NON_BLOCKING_OVERLAY", promo.classification)
        assertFalse(promo.blocking)

        val layout = overlay("main", "x158lel9 x78zum5", "auto")
        assertEquals("LAYOUT_CONTAINER", layout.classification)
        assertFalse(layout.blocking)

        val auth = overlay("span", "xixxii4", "none", coversAuth = true)
        assertEquals("NON_BLOCKING_OVERLAY", auth.classification)
        assertFalse(auth.blocking)

        // A large shell with pointer-events:none cannot intercept touches.
        val shell = overlay("div", "ng-star-inserted", "none", coversAuth = true)
        assertEquals("NON_BLOCKING_OVERLAY", shell.classification)
        assertFalse(shell.blocking)

        val blockingAuth = overlay("div", "mobile-auth-dialog sign in", "auto", coversAuth = true)
        assertEquals("AUTH_OR_LOGIN", blockingAuth.classification)
        assertTrue(blockingAuth.blocking)
        assertTrue(blockingAuth.guidance.contains("AUTH_REQUIRED"))
        assertTrue(blockingAuth.guidance.contains("أعد تشغيل التشخيص"))
    }

    @Test
    fun blockingOverlayKeepsAutomationNotReadyWithGuidance() {
        val overlays = JSONArray().put(
            JSONObject()
                .put("tagName", "div")
                .put("role", "")
                .put("label", "fixed inset-0 bg-transparent pointer-events-auto")
                .put("left", 0).put("top", 0).put("width", 360).put("height", 600)
                .put("viewportAreaRatio", 1.0)
                .put("position", "fixed")
                .put("zIndex", "auto")
                .put("opacity", 1.0)
                .put("backgroundColor", "rgba(0, 0, 0, 0)")
                .put("pointerEvents", "auto")
                .put("coversComposer", false)
                .put("coversAuthControl", false),
        )
        val snapshot = evaluate(diagnosticJson(overlays = overlays))
        assertTrue(snapshot.overlayDetected)
        assertEquals(DiagnosticPageHealth.DEGRADED, snapshot.pageHealth)
        assertEquals(DiagnosticAutomationReadiness.NOT_READY, snapshot.automationReadiness)
        assertTrue(snapshot.automationReasons.contains("OVERLAY_TRANSPARENT_TOUCH_BLOCKER"))
        val reportOverlay = snapshot.toJson()
            .getJSONArray("overlays").getJSONObject(0)
        assertEquals("TRANSPARENT_TOUCH_BLOCKER", reportOverlay.getString("classification"))
        assertTrue(reportOverlay.getBoolean("blocking"))
        assertTrue(reportOverlay.getString("guidance").contains("يدويًا"))
    }


    @Test
    fun manualReadinessDoesNotRequireConversationIdOrVisibleSendBeforeInsertion() {
        val deepSeek = evaluate(diagnosticJson(), url = "https://chat.deepseek.com/")
        assertEquals(DiagnosticPageHealth.HEALTHY, deepSeek.pageHealth)
        assertEquals(DiagnosticAdapterHealth.HEALTHY, deepSeek.adapter.health)
        assertEquals(AdapterConfidence.MEDIUM, deepSeek.adapter.confidence)
        assertEquals(
            DiagnosticAutomationReadiness.NEEDS_MANUAL_INSPECTION,
            deepSeek.automationReadiness,
        )
        assertTrue(deepSeek.automationReasons.contains("MANUAL_SEND_READY_NO_CONVERSATION_ID"))
        assertFalse(deepSeek.adapter.conversationIdAvailable)

        val noSend = evaluate(
            diagnosticJson(visibleSend = false),
            url = "https://chat.deepseek.com/",
        )
        assertEquals(1, noSend.adapter.visibleComposers)
        assertEquals(0, noSend.adapter.visibleSendButtons)
        assertEquals(AdapterConfidence.MEDIUM, noSend.adapter.confidence)
        assertEquals(
            DiagnosticAutomationReadiness.NEEDS_MANUAL_INSPECTION,
            noSend.automationReadiness,
        )
    }

    @Test
    fun authRequiredGuidanceIsExplicitAndBilingual() {
        val login = evaluate(diagnosticJson(login = true), url = "https://chat.deepseek.com/sign_in")
        assertTrue(login.pageReasons.contains("AUTH_REQUIRED"))
        assertTrue(login.automationReasons.contains("AUTH_REQUIRED"))
        assertTrue(BrowserDiagnostics.AUTH_REQUIRED_GUIDANCE.contains("أكمل تسجيل الدخول"))
        assertTrue(BrowserDiagnostics.AUTH_REQUIRED_GUIDANCE.contains("re-run diagnostics"))
        val health = CodeBridgeAdapterRegistry.evaluateHealth(
            adapter = CodeBridgeAdapterRegistry.forUrl("https://chat.deepseek.com/"),
            url = "https://chat.deepseek.com/",
            composerCount = 1,
            sendCount = 0,
            responseCount = 0,
            generating = false,
            loginLikely = true,
        )
        assertTrue(health.message.contains("AUTH_REQUIRED"))
    }

    @Test
    fun deepSeekSendSelectorsAndScriptsExcludeDialogButtons() {
        val adapter = CodeBridgeAdapterRegistry.forUrl("https://chat.deepseek.com/")
        assertEquals("deepseek", adapter.id)
        assertFalse(adapter.sendSelectors.any { it.contains("composer-submit-button") })
        val healthScript = CodeBridgeBrowserScripts.health(adapter)
        assertTrue(healthScript.contains("isDialogOrAuthButton"))
        assertTrue(healthScript.contains("mobile-auth-dialog"))
        assertTrue(healthScript.contains("إغلاق"))
        val diagnosticScript = BrowserDiagnosticScript.script(adapter)
        assertTrue(diagnosticScript.contains("mobile-auth-dialog"))
        assertTrue(diagnosticScript.contains("message deepseek"))
    }

    @Test
    fun authControlsDistinguishUsableSignInFromWhiteLoginPage() {
        fun auth(kind: String, type: String, usable: Boolean) = JSONObject()
            .put("kind", kind).put("tagName", if (kind == "AUTH_INPUT") "input" else "button")
            .put("role", "").put("label", if (type == "password") "password" else "Log in with Google")
            .put("placeholder", if (type == "email") "Email" else "")
            .put("inputType", type)
            .put("color", "rgb(0, 0, 0)").put("backgroundColor", "rgb(255, 255, 255)")
            .put("left", 32).put("top", 200).put("right", 352).put("bottom", 248)
            .put("width", 320).put("height", 48)
            .put("display", if (usable) "block" else "block")
            .put("visibility", if (usable) "visible" else "hidden")
            .put("opacity", if (usable) 1.0 else 0.0)
            .put("insideViewport", usable).put("intersectsViewport", usable)
            .put("nonZeroDimensions", true).put("disabled", false)
            .put("editable", kind == "AUTH_INPUT")
            .put("coveredBy", JSONObject.NULL)
            .put("associatedWithComposer", false)
            // Even if a hostile/buggy probe sent a value, parsing/JSON must
            // never carry credential values through.
            .put("value", "super-secret-password")
        val usable = evaluate(
            diagnosticJson(
                login = true,
                visibleComposer = false,
                visibleSend = false,
                authElements = JSONArray()
                    .put(auth("AUTH_INPUT", "email", true))
                    .put(auth("AUTH_INPUT", "password", true))
                    .put(auth("AUTH_BUTTON", "", true)),
            ),
            url = "https://chat.deepseek.com/sign_in",
        )
        assertTrue(usable.pageReasons.contains("AUTH_CONTROLS_VISUALLY_USABLE"))
        assertFalse(usable.pageReasons.contains("AUTH_CONTROLS_NOT_VISUALLY_USABLE"))
        assertEquals(AdapterConfidence.LOW, usable.adapter.confidence)
        assertEquals(DiagnosticAutomationReadiness.NOT_READY, usable.automationReadiness)
        val usableJson = usable.toJson().toString()
        assertTrue(usableJson.contains("AUTH_INPUT"))
        assertTrue(usableJson.contains("\"inputType\":\"password\""))
        assertFalse(usableJson.contains("super-secret-password"))
        assertFalse(usableJson.contains("\"value\""))
        assertEquals(
            3,
            usable.toJson().getJSONObject("authentication")
                .getInt("authControlsVisuallyUsable"),
        )
        assertTrue(usable.summary().contains("Auth controls candidates/visually usable: 3/3"))

        val white = evaluate(
            diagnosticJson(
                login = true,
                visibleComposer = false,
                visibleSend = false,
                bodyClientHeight = 0,
                authElements = JSONArray()
                    .put(auth("AUTH_INPUT", "email", false))
                    .put(auth("AUTH_INPUT", "password", false)),
            ),
            url = "https://chat.deepseek.com/sign_in",
        )
        assertTrue(white.pageReasons.contains("AUTH_CONTROLS_NOT_VISUALLY_USABLE"))
        assertEquals(AdapterConfidence.LOW, white.adapter.confidence)
        assertEquals(DiagnosticAutomationReadiness.NOT_READY, white.automationReadiness)
    }

    @Test
    fun diagnosticScriptDescribesAuthControlsWithoutReadingValues() {
        val adapter = CodeBridgeAdapterRegistry.forUrl("https://chat.deepseek.com/sign_in")
        val script = BrowserDiagnosticScript.script(adapter)
        assertTrue(script.contains("AUTH_INPUT"))
        assertTrue(script.contains("AUTH_COOKIE_CONTROL"))
        assertTrue(script.contains("inputType"))
        assertTrue(script.contains("backgroundColor"))
        assertFalse(script.contains(".value"))
        assertFalse(script.contains("getAttribute('value')"))
        assertFalse(script.contains("document.cookie"))
    }
}
