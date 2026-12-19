package com.jarves.mh.codebridge.browser

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarves.mh.R

@Composable
fun BrowserDiagnosticsDashboard(
    snapshot: BrowserDiagnosticSnapshot?,
    sessionCount: Int,
    screenshotReady: Boolean,
    status: String?,
    onClose: () -> Unit,
    onRun: () -> Unit,
    onCaptureScreenshot: () -> Unit,
    onShareScreenshot: () -> Unit,
    onSaveScreenshot: () -> Unit,
    onCopySummary: () -> Unit,
    onExportReport: () -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    stringResource(R.string.codebridge_diagnostic_title),
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                )
                TextButton(onClick = onClose) {
                    Text(stringResource(R.string.codebridge_browser_close_popup))
                }
            }
            Text(stringResource(R.string.codebridge_diagnostic_help), fontSize = 13.sp)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(onClick = onRun) {
                    Text(stringResource(R.string.codebridge_diagnostic_run))
                }
                OutlinedButton(onClick = onCaptureScreenshot) {
                    Text(stringResource(R.string.codebridge_diagnostic_screenshot))
                }
                OutlinedButton(onClick = onCopySummary, enabled = snapshot != null) {
                    Text(stringResource(R.string.codebridge_diagnostic_copy))
                }
                OutlinedButton(onClick = onExportReport, enabled = sessionCount > 0) {
                    Text(stringResource(R.string.codebridge_diagnostic_export))
                }
                OutlinedButton(onClick = onClearLogs) {
                    Text(stringResource(R.string.codebridge_diagnostic_clear))
                }
            }
            if (screenshotReady) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = onShareScreenshot) {
                        Text(stringResource(R.string.codebridge_diagnostic_share_screenshot))
                    }
                    OutlinedButton(onClick = onSaveScreenshot) {
                        Text(stringResource(R.string.codebridge_diagnostic_save_screenshot))
                    }
                }
            }
            status?.let { Text(it, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
            if (snapshot == null) {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(R.string.codebridge_diagnostic_not_run),
                        Modifier.padding(12.dp),
                    )
                }
            } else {
                DiagnosticSection(stringResource(R.string.codebridge_diagnostic_overview)) {
                    DiagnosticLine("Provider", snapshot.provider)
                    DiagnosticLine("URL", snapshot.nativeWebView.url)
                    DiagnosticLine("Title", snapshot.nativeWebView.title.ifBlank { "—" })
                    DiagnosticLine("Page health", snapshot.pageHealth.name)
                    DiagnosticLine("Page reasons", snapshot.pageReasons.joinToString())
                    DiagnosticLine("Adapter health", snapshot.adapter.health.name)
                    DiagnosticLine("Automation readiness", snapshot.automationReadiness.name)
                    DiagnosticLine("Automation reasons", snapshot.automationReasons.joinToString())
                    DiagnosticLine(
                        "Native WebView",
                        "${snapshot.nativeWebView.widthPx}x${snapshot.nativeWebView.heightPx}px · " +
                            "${"%.1f".format(snapshot.nativeWebView.widthDp)}x" +
                            "${"%.1f".format(snapshot.nativeWebView.heightDp)}dp",
                    )
                    DiagnosticLine(
                        "JS viewport",
                        "${snapshot.viewport?.innerWidth ?: 0}x${snapshot.viewport?.innerHeight ?: 0} · " +
                            "DPR ${snapshot.viewport?.devicePixelRatio ?: 0.0}",
                    )
                    DiagnosticLine(
                        "Rendering layer / experiment",
                        "${snapshot.nativeWebView.layerType} · " +
                            "${snapshot.nativeWebView.renderingExperiment} · " +
                            "DeepSeek software=${snapshot.nativeWebView.deepSeekSoftwareLayerActive} · " +
                            "priority=${snapshot.nativeWebView.rendererPriorityPolicy} · " +
                            "multipleWindows=${snapshot.nativeWebView.supportMultipleWindows} · " +
                            "lifecycleResumed=${snapshot.nativeWebView.lifecycleResumed} · " +
                            "generation=${snapshot.nativeWebView.webViewGeneration} · " +
                            "transitions=${snapshot.nativeWebView.providerTransitionCount} · " +
                            "freshDeepSeek=${snapshot.nativeWebView.freshDeepSeekInstance} · " +
                            "plainParity=${snapshot.nativeWebView.plainParityActive} · " +
                            "autoScriptsSuppressed=" +
                            "${snapshot.nativeWebView.automaticScriptsSuppressed} · " +
                            "uaWv=${snapshot.nativeWebView.userAgentHasWebViewMarker}",
                    )
                    DiagnosticLine(
                        "Focus",
                        "documentHasFocus=${snapshot.viewport?.documentHasFocus ?: false} · " +
                            "active=${snapshot.viewport?.activeElementTag.orEmpty().ifBlank { "none" }}" +
                            (snapshot.viewport?.activeElementType.orEmpty()
                                .takeIf { it.isNotBlank() }?.let { " type=$it" } ?: "") +
                            " · visibility=${snapshot.viewport?.visibilityState.orEmpty().ifBlank { "unknown" }}",
                    )
                    DiagnosticLine(
                        "Loading",
                        "${snapshot.nativeWebView.loadingProgress}% · " +
                            "loading=${snapshot.nativeWebView.loading}",
                    )
                    DiagnosticLine("Sessions collected", sessionCount.toString())
                }
                DiagnosticSection(stringResource(R.string.codebridge_diagnostic_rendering)) {
                    DiagnosticLine("Blank", snapshot.blankPage.toString())
                    DiagnosticLine("Header-only", snapshot.headerOnly.toString())
                    DiagnosticLine("Partially rendered", snapshot.partiallyRendered.toString())
                    DiagnosticLine("Hidden/offscreen", snapshot.hiddenOrOffscreen.toString())
                    DiagnosticLine("Overlay detected", snapshot.overlayDetected.toString())
                    DiagnosticLine(
                        "DOM / visible / in viewport",
                        "${snapshot.viewport?.domElementCount ?: 0} / " +
                            "${snapshot.viewport?.visibleElementCount ?: 0} / " +
                            "${snapshot.viewport?.inViewportVisibleElementCount ?: 0}",
                    )
                    DiagnosticLine(
                        "Interactive / editable in viewport",
                        "${snapshot.viewport?.inViewportInteractiveCount ?: 0} / " +
                            "${snapshot.viewport?.inViewportEditableCount ?: 0}",
                    )
                    DiagnosticLine("Iframes / shadow roots", "${snapshot.viewport?.iframeCount ?: 0} / ${snapshot.viewport?.shadowRootCount ?: 0}")
                    DiagnosticLine("Viewport anomalies", snapshot.viewport?.anomalies?.joinToString().orEmpty().ifBlank { "—" })
                    snapshot.overlays.take(5).forEachIndexed { index, overlay ->
                        DiagnosticLine(
                            "Overlay ${index + 1}",
                            "${overlay.tagName} ${overlay.label} · area=${"%.2f".format(overlay.viewportAreaRatio)} · " +
                                "z=${overlay.zIndex} · pointer=${overlay.pointerEvents} · " +
                                "coversComposer=${overlay.coversComposer} · coversAuth=${overlay.coversAuthControl}",
                        )
                    }
                }
                DiagnosticSection(stringResource(R.string.codebridge_diagnostic_js_network)) {
                    DiagnosticLine("JavaScript errors", snapshot.javaScriptErrors.size.toString())
                    snapshot.javaScriptErrors.takeLast(5).forEach {
                        DiagnosticLine(it.category, "${it.sourceHost}:${it.line ?: "?"} · ${it.message}")
                    }
                    DiagnosticLine("Resource failures", snapshot.resourceFailures.size.toString())
                    DiagnosticLine(
                        "SSL errors",
                        snapshot.resourceFailures.count { it.sslError }.toString(),
                    )
                    DiagnosticLine("Main document", snapshot.nativeWebView.mainDocumentStatus)
                    DiagnosticLine("Renderer", snapshot.nativeWebView.rendererStatus)
                    snapshot.resourceFailures.takeLast(5).forEach {
                        DiagnosticLine(
                            it.resourceType,
                            "${it.host} · HTTP=${it.httpStatus ?: "unavailable"} · " +
                                "code=${it.errorCode ?: "unavailable"} · main=${it.mainFrame} · ${it.description}",
                        )
                    }
                }
                DiagnosticSection(stringResource(R.string.codebridge_diagnostic_auth)) {
                    DiagnosticLine("Popup state", snapshot.popupState)
                    DiagnosticLine(
                        "Popup dimensions",
                        "${snapshot.popupWidthPx}x${snapshot.popupHeightPx}px · visible=${snapshot.popupVisible}",
                    )
                    DiagnosticLine("Authentication", snapshot.authenticationStatus)
                    val authElements = snapshot.elements.filter { it.kind.startsWith("AUTH_") }
                    DiagnosticLine(
                        "Auth controls candidates/visually usable",
                        "${authElements.size}/${authElements.count { it.visuallyUsable }}",
                    )
                    authElements.take(20).forEach {
                        DiagnosticLine(
                            it.kind,
                            "${it.tagName} type=${it.inputType.ifBlank { "-" }} ${it.label} · " +
                                "placeholder=${it.placeholder.ifBlank { "-" }} · " +
                                "rect=${it.left.toInt()},${it.top.toInt()} " +
                                "${it.width.toInt()}x${it.height.toInt()} · " +
                                "display=${it.display} · visibility=${it.visibility} · " +
                                "opacity=${it.opacity} · color=${it.color} · bg=${it.backgroundColor} · " +
                                "inside=${it.insideViewport} · usable=${it.visuallyUsable} · " +
                                "disabled=${it.disabled} · covered=${it.coveredBy ?: "no"}",
                        )
                    }
                    snapshot.popupEvents.takeLast(10).forEach {
                        DiagnosticLine(it.type, "${it.url} ${it.detail}".trim())
                    }
                }
                DiagnosticSection(stringResource(R.string.codebridge_diagnostic_adapter)) {
                    DiagnosticLine("Adapter", "${snapshot.adapter.adapterName} · ${snapshot.adapter.adapterVersion}")
                    DiagnosticLine(
                        "Composer candidates/visible/enabled",
                        "${snapshot.adapter.composerCandidates}/${snapshot.adapter.visibleComposers}/${snapshot.adapter.enabledComposers}",
                    )
                    DiagnosticLine(
                        "Send candidates/visible/enabled",
                        "${snapshot.adapter.sendCandidates}/${snapshot.adapter.visibleSendButtons}/${snapshot.adapter.enabledSendButtons}",
                    )
                    DiagnosticLine(
                        "Response candidates/visible",
                        "${snapshot.adapter.responseCandidates}/${snapshot.adapter.visibleResponses}",
                    )
                    DiagnosticLine("Conversation ID", snapshot.adapter.conversationIdAvailable.toString())
                    DiagnosticLine("Login / generating / CAPTCHA", "${snapshot.adapter.loginDetected} / ${snapshot.adapter.generating} / ${snapshot.adapter.captchaDetected}")
                    DiagnosticLine("Confidence", snapshot.adapter.confidence.name)
                    DiagnosticLine("Confidence reasons", snapshot.adapter.confidenceReasons.joinToString())
                    snapshot.elements.filterNot { it.kind.startsWith("AUTH_") }.take(12).forEach {
                        DiagnosticLine(
                            it.kind,
                            "${it.tagName} ${it.label} · rect=${it.left.toInt()},${it.top.toInt()} " +
                                "${it.width.toInt()}x${it.height.toInt()} · usable=${it.visuallyUsable} · " +
                                "disabled=${it.disabled} · covered=${it.coveredBy ?: "no"}",
                        )
                    }
                }
                DiagnosticSection(stringResource(R.string.codebridge_diagnostic_limitations)) {
                    snapshot.limitations.forEach { Text("• $it", fontSize = 12.sp) }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            content()
        }
    }
}

@Composable
private fun DiagnosticLine(label: String, value: String) {
    Text("$label: $value", fontSize = 12.sp)
}
