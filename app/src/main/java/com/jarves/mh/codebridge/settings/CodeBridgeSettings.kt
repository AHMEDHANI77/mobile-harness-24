package com.jarves.mh.codebridge.settings

import android.content.Context
import java.net.URI

data class CodeBridgeSiteCalibration(
    val composerSelector: String = "",
    val sendSelector: String = "",
    val responseSelector: String = "",
) {
    val isConfigured: Boolean
        get() = composerSelector.isNotBlank() || sendSelector.isNotBlank() || responseSelector.isNotBlank()
}

data class CodeBridgeSettings(
    val autoApplySafe: Boolean = false,
    val autoSendContext: Boolean = true,
    val maxContextChars: Int = 12_000,
    val maxOperations: Int = 50,
    val maxFileKiB: Int = 512,
    val maxTransactionKiB: Int = 2_048,
    val protectedPatterns: List<String> = emptyList(),
    val excludedPatterns: List<String> = emptyList(),
    val sensitivePatterns: List<String> = emptyList(),
    val favoriteUrls: List<String> = DEFAULT_FAVORITES,
    val lastUrl: String = DEFAULT_FAVORITES.first(),
) {
    fun normalized(): CodeBridgeSettings = copy(
        maxContextChars = maxContextChars.coerceIn(2_000, 60_000),
        maxOperations = maxOperations.coerceIn(1, 200),
        maxFileKiB = maxFileKiB.coerceIn(16, 4_096),
        maxTransactionKiB = maxTransactionKiB.coerceIn(64, 8_192),
        protectedPatterns = cleanPatterns(protectedPatterns),
        excludedPatterns = cleanPatterns(excludedPatterns),
        sensitivePatterns = cleanPatterns(sensitivePatterns),
        favoriteUrls = favoriteUrls.mapNotNull(::normalizeWebUrl).distinct().take(20)
            .ifEmpty { DEFAULT_FAVORITES },
        lastUrl = normalizeWebUrl(lastUrl) ?: DEFAULT_FAVORITES.first(),
    )

    companion object {
        val DEFAULT_FAVORITES = listOf(
            "https://chatgpt.com/",
            "https://claude.ai/",
            "https://gemini.google.com/app",
            "https://chat.deepseek.com/",
            "https://grok.com/",
            "https://www.perplexity.ai/",
        )
    }
}

class CodeBridgeSettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun load(): CodeBridgeSettings = CodeBridgeSettings(
        autoApplySafe = preferences.getBoolean(KEY_AUTO_APPLY, false),
        autoSendContext = preferences.getBoolean(KEY_AUTO_SEND, true),
        maxContextChars = preferences.getInt(KEY_CONTEXT_CHARS, 12_000),
        maxOperations = preferences.getInt(KEY_MAX_OPERATIONS, 50),
        maxFileKiB = preferences.getInt(KEY_MAX_FILE_KIB, 512),
        maxTransactionKiB = preferences.getInt(KEY_MAX_TRANSACTION_KIB, 2_048),
        protectedPatterns = decodeList(preferences.getString(KEY_PROTECTED, null)),
        excludedPatterns = decodeList(preferences.getString(KEY_EXCLUDED, null)),
        sensitivePatterns = decodeList(preferences.getString(KEY_SENSITIVE, null)),
        favoriteUrls = decodeList(preferences.getString(KEY_FAVORITES, null))
            .ifEmpty { CodeBridgeSettings.DEFAULT_FAVORITES },
        lastUrl = preferences.getString(KEY_LAST_URL, null) ?: CodeBridgeSettings.DEFAULT_FAVORITES.first(),
    ).normalized()

    fun save(settings: CodeBridgeSettings) {
        val value = settings.normalized()
        preferences.edit()
            .putBoolean(KEY_AUTO_APPLY, value.autoApplySafe)
            .putBoolean(KEY_AUTO_SEND, value.autoSendContext)
            .putInt(KEY_CONTEXT_CHARS, value.maxContextChars)
            .putInt(KEY_MAX_OPERATIONS, value.maxOperations)
            .putInt(KEY_MAX_FILE_KIB, value.maxFileKiB)
            .putInt(KEY_MAX_TRANSACTION_KIB, value.maxTransactionKiB)
            .putString(KEY_PROTECTED, encodeList(value.protectedPatterns))
            .putString(KEY_EXCLUDED, encodeList(value.excludedPatterns))
            .putString(KEY_SENSITIVE, encodeList(value.sensitivePatterns))
            .putString(KEY_FAVORITES, encodeList(value.favoriteUrls))
            .putString(KEY_LAST_URL, value.lastUrl)
            .apply()
    }

    fun calibration(origin: String): CodeBridgeSiteCalibration {
        val prefix = calibrationPrefix(origin)
        return CodeBridgeSiteCalibration(
            composerSelector = preferences.getString(prefix + "composer", "").orEmpty(),
            sendSelector = preferences.getString(prefix + "send", "").orEmpty(),
            responseSelector = preferences.getString(prefix + "response", "").orEmpty(),
        )
    }

    fun saveCalibration(origin: String, calibration: CodeBridgeSiteCalibration) {
        val prefix = calibrationPrefix(origin)
        preferences.edit()
            .putString(prefix + "composer", calibration.composerSelector.trim().take(500))
            .putString(prefix + "send", calibration.sendSelector.trim().take(500))
            .putString(prefix + "response", calibration.responseSelector.trim().take(500))
            .apply()
    }

    fun activeNonce(projectId: String, origin: String): String? =
        preferences.getString("nonce.${stableKey(projectId)}.${stableKey(origin)}", null)

    fun saveActiveNonce(projectId: String, origin: String, nonce: String) {
        preferences.edit()
            .putString("nonce.${stableKey(projectId)}.${stableKey(origin)}", nonce)
            .apply()
    }

    private fun calibrationPrefix(origin: String): String = "calibration.${stableKey(origin)}."

    private fun stableKey(value: String): String =
        value.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(120)

    companion object {
        private const val PREFERENCES_NAME = "codebridge_settings"
        private const val KEY_AUTO_APPLY = "auto_apply_safe"
        private const val KEY_AUTO_SEND = "auto_send_context"
        private const val KEY_CONTEXT_CHARS = "max_context_chars"
        private const val KEY_MAX_OPERATIONS = "max_operations"
        private const val KEY_MAX_FILE_KIB = "max_file_kib"
        private const val KEY_MAX_TRANSACTION_KIB = "max_transaction_kib"
        private const val KEY_PROTECTED = "protected_patterns"
        private const val KEY_EXCLUDED = "excluded_patterns"
        private const val KEY_SENSITIVE = "sensitive_patterns"
        private const val KEY_FAVORITES = "favorite_urls"
        private const val KEY_LAST_URL = "last_url"
    }
}

fun normalizeWebUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null
    val candidate = if ("://" in trimmed) trimmed else "https://$trimmed"
    val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
    if (uri.scheme !in setOf("https", "http") || uri.host.isNullOrBlank()) return null
    if (!uri.userInfo.isNullOrBlank()) return null
    return uri.toASCIIString()
}

fun originOf(url: String?): String? {
    if (url.isNullOrBlank()) return null
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    val host = uri.host?.lowercase() ?: return null
    if (scheme !in setOf("https", "http")) return null
    val port = if (uri.port == -1 || (scheme == "https" && uri.port == 443) ||
        (scheme == "http" && uri.port == 80)
    ) "" else ":${uri.port}"
    return "$scheme://$host$port"
}

fun matchesCodeBridgePattern(path: String, pattern: String): Boolean {
    val normalizedPath = path.replace('\\', '/').trim('/').lowercase()
    val normalizedPattern = pattern.replace('\\', '/').trim().trim('/').lowercase()
    if (normalizedPath.isBlank() || normalizedPattern.isBlank()) return false
    if (normalizedPattern == normalizedPath) return true
    if (normalizedPattern.endsWith("/**")) {
        val prefix = normalizedPattern.removeSuffix("/**")
        return normalizedPath == prefix || normalizedPath.startsWith("$prefix/")
    }
    if (normalizedPattern.startsWith("*.")) {
        return normalizedPath.substringAfterLast('/') .endsWith(normalizedPattern.removePrefix("*"))
    }
    if ('*' in normalizedPattern) {
        val regex = Regex(
            "^" + normalizedPattern.split('*').joinToString(".*") { Regex.escape(it) } + "$",
        )
        return regex.matches(normalizedPath) || regex.matches(normalizedPath.substringAfterLast('/'))
    }
    return normalizedPath.startsWith("$normalizedPattern/") ||
        normalizedPath.split('/').contains(normalizedPattern)
}

private fun cleanPatterns(patterns: List<String>): List<String> =
    patterns.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(100)

private fun encodeList(values: List<String>): String =
    values.joinToString("\n") { it.replace("\n", " ") }

private fun decodeList(value: String?): List<String> =
    value.orEmpty().lines().map { it.trim() }.filter { it.isNotBlank() }
