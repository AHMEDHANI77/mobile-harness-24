package com.jarves.mh.codebridge.browser

import com.jarves.mh.codebridge.settings.CodeBridgeSiteCalibration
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
        // Claude/Gemini/ChatGPT may hide or disable Send until text exists.
        // Manual insert+send therefore re-checks Send after insertion; this
        // flag only proves a unique composer is safe to insert into.
        get() = composerCount == 1 && !generating && !loginLikely

    val canAutoSend: Boolean
        get() = confidence == AdapterConfidence.HIGH && canManualSend &&
            sendEnabledCount == 1 && conversationId != null
}

object CodeBridgeAdapterRegistry {
    val generic = CodeBridgeSiteAdapter(
        id = "generic",
        displayName = "Generic semantic adapter",
        origins = emptySet(),
        composerSelectors = listOf(
            "textarea[placeholder*='message' i]",
            "textarea[placeholder*='prompt' i]",
            "textarea[placeholder*='ask' i]",
            "textarea[aria-label*='message' i]",
            "[contenteditable='true'][role='textbox']",
            "[contenteditable='true'][aria-label*='message' i]",
            "[contenteditable='true'][aria-label*='prompt' i]",
            "textarea",
        ),
        sendSelectors = listOf(
            "button[data-testid*='send' i]",
            "button[aria-label*='send message' i]",
            "button[aria-label*='send prompt' i]",
            "button[aria-label*='send' i]",
            "button[aria-label*='submit' i]",
            "button[type='submit']",
        ),
        responseSelectors = listOf(
            "[data-message-author-role='assistant']",
            "[data-role='assistant']",
            "article",
            "[role='log']",
            "main",
        ),
        generatingSelectors = listOf(
            "button[aria-label*='stop' i]",
            "button[data-testid*='stop' i]",
            "[aria-busy='true']",
        ),
    )

    val providers = listOf(
        CodeBridgeSiteAdapter(
            id = "chatgpt",
            displayName = "ChatGPT",
            origins = setOf("https://chatgpt.com", "https://chat.openai.com"),
            composerSelectors = listOf(
                "#prompt-textarea[contenteditable='true']",
                "[data-testid='prompt-textarea'][contenteditable='true']",
                "form .ProseMirror[contenteditable='true'][role='textbox']",
                ".ProseMirror[contenteditable='true'][aria-label*='ChatGPT' i]",
                "div[contenteditable='true'][data-placeholder*='ChatGPT' i]",
                "div[contenteditable='true'][aria-label*='اسأل' i]",
                "div[contenteditable='true'][aria-label*='message' i]",
                "textarea[name='prompt-textarea']",
                "textarea[data-id='root']",
                "form textarea[placeholder*='ChatGPT' i]",
                "form textarea[placeholder*='اسأل' i]",
                "form textarea[placeholder*='message' i]",
                "form [contenteditable='true'][role='textbox']",
            ),
            sendSelectors = listOf(
                "#composer-submit-button",
                "button[data-testid='send-button']",
                "button[data-testid='composer-submit-button']",
                "form button[aria-label='Send prompt' i]",
                "form button[aria-label='Send message' i]",
                "form button[aria-label='إرسال الرسالة' i]",
                "form button[aria-label='إرسال' i]",
            ),
            responseSelectors = listOf("[data-message-author-role='assistant']"),
            generatingSelectors = listOf("[data-testid='stop-button']", "button[aria-label*='stop' i]"),
            conversationPathHints = listOf("/c/"),
        ),
        CodeBridgeSiteAdapter(
            id = "claude",
            displayName = "Claude",
            origins = setOf("https://claude.ai"),
            composerSelectors = listOf(
                "div[contenteditable='true'].ProseMirror",
                "[data-testid='chat-input'] [contenteditable='true']",
                "div[contenteditable='true'][aria-label*='prompt' i]",
                "div[contenteditable='true'][aria-label*='message' i]",
                "fieldset div[contenteditable='true']",
                "div[contenteditable='true']",
            ),
            sendSelectors = listOf(
                "button[aria-label*='send message' i]",
                "[data-testid='send-message']",
                "button[aria-label*='send' i]",
                "button[type='submit']",
            ),
            responseSelectors = listOf("[data-testid='assistant-message']", ".font-claude-message", "main"),
            generatingSelectors = listOf("button[aria-label*='stop' i]"),
            conversationPathHints = listOf("/chat/"),
        ),
        CodeBridgeSiteAdapter(
            id = "gemini",
            displayName = "Gemini",
            origins = setOf("https://gemini.google.com"),
            composerSelectors = listOf(
                "rich-textarea .ql-editor[contenteditable='true']",
                ".ql-editor[contenteditable='true'][aria-label*='prompt' i]",
                "div[contenteditable='true'][aria-label*='enter a prompt' i]",
                "textarea[aria-label*='prompt' i]",
            ),
            sendSelectors = listOf(
                "button.send-button",
                "button[data-test-id='send-button']",
                "button[data-testid='send-button']",
                ".send-button-container button",
                "button[aria-label*='send message' i]",
                "button[aria-label*='send prompt' i]",
                "button[aria-label*='إرسال الرسالة' i]",
                "button[aria-label*='إرسال' i]",
                "button[aria-label*='send' i]",
            ),
            responseSelectors = listOf("model-response", "message-content", "main"),
            generatingSelectors = listOf("button[aria-label*='stop' i]"),
            conversationPathHints = listOf("/app/"),
        ),
        CodeBridgeSiteAdapter(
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
        ),
        CodeBridgeSiteAdapter(
            id = "grok",
            displayName = "Grok",
            origins = setOf("https://grok.com"),
            composerSelectors = listOf(
                "textarea[placeholder*='ask anything' i]",
                "textarea[placeholder*='ask grok' i]",
                "div[contenteditable='true'][aria-label*='ask' i]",
                "textarea",
            ),
            sendSelectors = listOf(
                "button[aria-label*='send message' i]",
                "button[aria-label*='send' i]",
                "button[type='submit']",
            ),
            responseSelectors = listOf("[data-role='assistant']", "main"),
            generatingSelectors = listOf("button[aria-label*='stop' i]"),
            conversationPathHints = listOf("/chat/", "/c/"),
        ),
        CodeBridgeSiteAdapter(
            id = "perplexity",
            displayName = "Perplexity",
            origins = setOf("https://www.perplexity.ai", "https://perplexity.ai"),
            composerSelectors = listOf(
                "div#ask-input[contenteditable='true']",
                "[data-testid='ask-input'][contenteditable='true']",
                "textarea[placeholder*='ask anything' i]",
                "textarea[placeholder*='follow up' i]",
                "[data-testid='ask-input']",
                "textarea[aria-label*='ask' i]",
                "textarea",
            ),
            sendSelectors = listOf(
                "button[aria-label*='submit' i]",
                "button[aria-label*='send' i]",
                "button[type='submit']",
            ),
            responseSelectors = listOf("[class*='prose']", "main"),
            generatingSelectors = listOf("button[aria-label*='stop' i]"),
            conversationPathHints = listOf("/search/"),
        ),
    )

    fun forUrl(url: String?): CodeBridgeSiteAdapter =
        providers.firstOrNull { it.matches(url) } ?: generic

    fun isTrustedForAutomation(url: String?, calibration: CodeBridgeSiteCalibration): Boolean {
        val origin = originOf(url) ?: return false
        if (!origin.startsWith("https://")) return false
        return providers.any { origin in it.origins } || calibration.isConfigured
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
        calibrated: Boolean,
    ): AdapterHealth {
        val origin = originOf(url)
        val conversationId = conversationId(adapter, url)
        val trusted = adapter != generic || calibrated
        val confidence = when {
            !trusted || origin == null || loginLikely -> AdapterConfidence.LOW
            composerCount == 1 && sendCount == 1 && conversationId != null -> AdapterConfidence.HIGH
            composerCount == 1 && sendCount <= 1 -> AdapterConfidence.MEDIUM
            else -> AdapterConfidence.LOW
        }
        val message = when {
            loginLikely -> BrowserDiagnostics.AUTH_REQUIRED_GUIDANCE
            !trusted -> "Unsupported site. Calibrate selectors before automation."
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
