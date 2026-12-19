package com.jarves.mh.codebridge.browser

import com.jarves.mh.codebridge.settings.originOf
import java.net.URI

enum class AdapterConfidence { HIGH, MEDIUM, LOW }

data class CodeBridgeSiteAdapter(
    val id: String,
    val displayName: String,
    val origins: Set<String>,
    val composerSelectors: List<String>,
    val sendSelectors: List<String>,
    val responseSelectors: List<String>,
    val generatingSelectors: List<String>,
    val conversationPathHints: List<String> = emptyList(),
    val verifiedOnDevice: Boolean = false,
) {
    fun matches(url: String?): Boolean = originOf(url) in origins
}

data class AdapterHealth(
    val adapterId: String,
    val origin: String?,
    val composerCount: Int,
    val sendCount: Int,
    val sendEnabledCount: Int = sendCount,
    val responseCount: Int,
    val generating: Boolean,
    val loginLikely: Boolean,
    val conversationId: String?,
    val confidence: AdapterConfidence,
    val message: String,
) {
    val canManualSend: Boolean
        // DeepSeek may hide or disable Send until text exists. Manual
        // insert+send therefore re-checks Send after insertion; this flag
        // only proves a unique composer is safe to insert into.
        get() = composerCount == 1 && !generating && !loginLikely

    val canAutoSend: Boolean
        get() = confidence == AdapterConfidence.HIGH && canManualSend &&
            sendEnabledCount == 1 && conversationId != null
}

object CodeBridgeAdapterRegistry {
    val deepSeek = CodeBridgeSiteAdapter(
        id = "deepseek",
        displayName = "DeepSeek",
        origins = setOf("https://chat.deepseek.com"),
        composerSelectors = listOf(
            "textarea[placeholder*='message deepseek' i]",
            "textarea[placeholder*='send a message' i]",
            "textarea[placeholder*='message' i]",
            "#chat-input textarea",
            "textarea",
        ),
        sendSelectors = listOf(
            "button[aria-label*='send message' i]",
            "[role='button'][aria-label*='send' i]",
            "button[aria-label*='send' i]",
            "button[type='submit']",
        ),
        responseSelectors = listOf("[class*='assistant']", "main"),
        generatingSelectors = listOf("button[aria-label*='stop' i]"),
        conversationPathHints = listOf("/a/chat/s/", "/chat/"),
    )

    val providers = listOf(deepSeek)

    fun forUrl(url: String?): CodeBridgeSiteAdapter = deepSeek

    fun isTrustedForAutomation(url: String?): Boolean {
        val origin = originOf(url) ?: return false
        return origin in deepSeek.origins
    }

    fun conversationId(adapter: CodeBridgeSiteAdapter, url: String?): String? {
        if (url.isNullOrBlank()) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val path = uri.path.orEmpty()
        val origin = originOf(url) ?: return null
        val hinted = adapter.conversationPathHints.firstOrNull { hint ->
            path.contains(hint) && path.substringAfter(hint).trim('/').isNotBlank()
        }
        if (hinted != null) return "$origin$path"
        val segments = path.trim('/').split('/').filter { it.isNotBlank() }
        val likelyId = segments.lastOrNull()?.takeIf { segment ->
            segment.length >= 8 && segment.any(Char::isDigit) &&
                segment !in setOf("app", "chat", "new", "search")
        }
        return likelyId?.let { "$origin$path" }
    }

    fun evaluateHealth(
        adapter: CodeBridgeSiteAdapter,
        url: String?,
        composerCount: Int,
        sendCount: Int,
        sendEnabledCount: Int = sendCount,
        responseCount: Int,
        generating: Boolean,
        loginLikely: Boolean,
    ): AdapterHealth {
        val origin = originOf(url)
        val conversationId = conversationId(adapter, url)
        val trusted = adapter.matches(url)
        val confidence = when {
            !trusted || origin == null || loginLikely -> AdapterConfidence.LOW
            composerCount == 1 && sendCount == 1 && conversationId != null -> AdapterConfidence.HIGH
            composerCount == 1 && sendCount <= 1 -> AdapterConfidence.MEDIUM
            else -> AdapterConfidence.LOW
        }
        val message = when {
            loginLikely -> BrowserDiagnostics.AUTH_REQUIRED_GUIDANCE
            !trusted -> "CodeBridge browser supports DeepSeek only."
            composerCount != 1 -> "Composer is ambiguous or missing; automation stopped."
            sendCount != 1 -> "Composer is ready for manual context insertion; Send will be re-checked after insertion."
            generating -> "The site is generating a response."
            sendEnabledCount != 1 -> "Send button found; it should enable after context is inserted."
            conversationId == null -> "Composer and send button found; insert + manual send is available, auto-send needs a reliable conversation ID."
            else -> "Adapter health is high."
        }
        return AdapterHealth(
            adapterId = adapter.id,
            origin = origin,
            composerCount = composerCount,
            sendCount = sendCount,
            sendEnabledCount = sendEnabledCount,
            responseCount = responseCount,
            generating = generating,
            loginLikely = loginLikely,
            conversationId = conversationId,
            confidence = confidence,
            message = message,
        )
    }
}
