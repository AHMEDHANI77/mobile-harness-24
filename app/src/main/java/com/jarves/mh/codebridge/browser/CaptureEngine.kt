package com.jarves.mh.codebridge.browser

import com.jarves.mh.codebridge.protocol.CodeBridgeParseResult
import com.jarves.mh.codebridge.protocol.CodeBridgeParser
import com.jarves.mh.codebridge.protocol.CodeBridgeProtocol
import java.security.MessageDigest

enum class CaptureState {
    WAITING,
    GENERATING,
    STABILIZING,
    CAPTURED,
    VALIDATING,
    VALIDATED,
    REJECTED,
    NEEDS_USER_REVIEW,
}

data class CaptureObservation(
    val text: String,
    val generating: Boolean,
    val observedAtMillis: Long,
)

data class CaptureResult(
    val state: CaptureState,
    val protocolText: String? = null,
    val fingerprint: String? = null,
    val message: String = "",
)

/**
 * Pure completion/duplicate logic. Native code polls the page; no JavaScript
 * interface is exposed to websites.
 */
class CodeBridgeCaptureEngine(
    private val expectedNonce: String?,
    private val stableMillis: Long = 2_500,
) {
    private var lastHash: String? = null
    private var stableSinceMillis: Long? = null
    private val deliveredFingerprints = mutableSetOf<String>()

    var state: CaptureState = CaptureState.WAITING
        private set

    fun observe(observation: CaptureObservation): CaptureResult {
        val protocol = extractProtocol(observation.text, expectedNonce)
        if (protocol == null) {
            state = if (observation.generating) CaptureState.GENERATING else CaptureState.WAITING
            lastHash = null
            stableSinceMillis = null
            return CaptureResult(state, message = "No complete CB1 response for the active nonce.")
        }
        val hash = sha256(protocol)
        if (hash in deliveredFingerprints) {
            state = CaptureState.CAPTURED
            return CaptureResult(state, protocol, hash, "Duplicate capture ignored.")
        }
        if (observation.generating) {
            state = CaptureState.GENERATING
            lastHash = hash
            stableSinceMillis = null
            return CaptureResult(state, protocol, hash, "Response is still generating.")
        }
        if (lastHash != hash) {
            lastHash = hash
            stableSinceMillis = observation.observedAtMillis
            state = CaptureState.STABILIZING
            return CaptureResult(state, protocol, hash, "Waiting for response text to stabilize.")
        }
        val since = stableSinceMillis ?: observation.observedAtMillis.also { stableSinceMillis = it }
        if (observation.observedAtMillis - since < stableMillis) {
            state = CaptureState.STABILIZING
            return CaptureResult(state, protocol, hash, "Waiting for response text to stabilize.")
        }
        state = CaptureState.VALIDATING
        return when (val parsed = CodeBridgeParser.parse(protocol, expectedNonce = expectedNonce)) {
            is CodeBridgeParseResult.Success -> {
                deliveredFingerprints += hash
                state = CaptureState.VALIDATED
                CaptureResult(state, protocol, hash, "Complete valid CB1 response captured.")
            }
            is CodeBridgeParseResult.Failure -> {
                state = CaptureState.REJECTED
                CaptureResult(
                    state,
                    protocol,
                    hash,
                    parsed.errors.joinToString("; ") { it.message },
                )
            }
        }
    }

    fun reset() {
        lastHash = null
        stableSinceMillis = null
        state = CaptureState.WAITING
    }

    companion object {
        fun extractProtocol(text: String, expectedNonce: String?): String? {
            if (text.isBlank()) return null
            val beginRegex = if (expectedNonce.isNullOrBlank()) {
                Regex("""(?m)^<<<CB1:BEGIN\s+nonce="[^"]+"(?:\s+tx="[^"]+")?>>>$""")
            } else {
                Regex(
                    """(?m)^<<<CB1:BEGIN\s+nonce="${Regex.escape(expectedNonce)}"(?:\s+tx="[^"]+")?>>>$""",
                )
            }
            // A conversation may contain earlier CB1 blocks (or quoted
            // examples). The newest complete block is the response to capture;
            // requiring exactly one BEGIN made auto-capture silently miss
            // later replies in the same conversation.
            for (begin in beginRegex.findAll(text).toList().asReversed()) {
                val nonce = expectedNonce ?: Regex("""nonce="([^"]+)"""")
                    .find(begin.value)?.groupValues?.getOrNull(1) ?: continue
                val endRegex = Regex(
                    """(?m)^<<<CB1:END\s+nonce="${Regex.escape(nonce)}"\s+ops="\d+">>>$""",
                )
                val end = endRegex.find(text, begin.range.last + 1) ?: continue
                val candidate = text.substring(begin.range.first, end.range.last + 1)
                if (CodeBridgeParser.parse(candidate, expectedNonce = nonce) is CodeBridgeParseResult.Success ||
                    candidate.contains("<<<CB1:FILE ")
                ) {
                    return candidate
                }
            }
            return null
        }

        fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
