package com.jarves.mh.codebridge.protocol

/**
 * Lexical, filesystem-independent path validation for untrusted CB1 paths.
 *
 * This deliberately does not resolve symlinks or touch the filesystem. The
 * apply phase must additionally canonicalize the destination inside the real
 * workspace and reject symlink traversal before writing.
 */
object PathSafety {
    sealed interface Result {
        data object Valid : Result
        data class Invalid(val reason: String) : Result
    }

    fun validate(
        path: String,
        limits: CodeBridgeProtocol.Limits = CodeBridgeProtocol.DEFAULT_LIMITS,
    ): Result {
        if (path.isEmpty()) return Result.Invalid("Path is empty")
        if (path.length > limits.maxPathChars) return Result.Invalid("Path is too long")
        if (path != path.trim()) return Result.Invalid("Path has leading or trailing whitespace")
        if ('\\' in path) return Result.Invalid("Backslash is not allowed in paths")
        if (path.startsWith('/')) return Result.Invalid("Absolute paths are not allowed")
        if (path.endsWith('/')) return Result.Invalid("Path must name a file, not a directory")
        if ("//" in path) return Result.Invalid("Empty path segments are not allowed")
        if (path.any { it.code < 0x20 || it.code == 0x7f }) {
            return Result.Invalid("Control characters are not allowed in paths")
        }
        if (hasLoneSurrogate(path)) return Result.Invalid("Path contains an unpaired surrogate")

        val segments = path.split('/')
        for (segment in segments) {
            if (segment.isEmpty()) return Result.Invalid("Empty path segments are not allowed")
            if (segment == "." || segment == "..") return Result.Invalid("Dot path segments are not allowed")
            if (segment.length > limits.maxPathSegmentChars) return Result.Invalid("Path segment is too long")
            if (segment.endsWith('.') || segment.endsWith(' ')) {
                return Result.Invalid("Path segments must not end with a dot or space")
            }
            if (':' in segment) return Result.Invalid("Colon is not allowed in path segments")
            if (segment.any { it in "<>\"|?*" }) {
                return Result.Invalid("Path segment contains a reserved character")
            }
        }
        return Result.Valid
    }

    fun isValid(
        path: String,
        limits: CodeBridgeProtocol.Limits = CodeBridgeProtocol.DEFAULT_LIMITS,
    ): Boolean = validate(path, limits) is Result.Valid

    /**
     * Paths CodeBridge must never create/update/delete/rename through the text
     * protocol, even with later user approval. Broader sensitive-file approval
     * classification belongs to the trust-policy/apply phase.
     */
    fun isProtectedPath(path: String): Boolean {
        val segments = path.split('/')
        val lowerSegments = segments.map { it.lowercase() }
        val fileName = lowerSegments.lastOrNull().orEmpty()

        if (lowerSegments.any { it == ".git" }) return true
        if (lowerSegments.any { it.startsWith(".mobile-harness") }) return true
        if (fileName == "local.properties") return true
        if (fileName == ".env" || fileName.startsWith(".env.")) return true
        if (fileName.endsWith(".jks") || fileName.endsWith(".keystore") ||
            fileName.endsWith(".p12") || fileName.endsWith(".pfx") ||
            fileName.endsWith(".pem") || fileName.endsWith(".key")
        ) return true
        if (fileName == "id_rsa" || fileName == "id_ed25519" || fileName == "id_ecdsa") return true
        return false
    }

    internal fun hasLoneSurrogate(value: String): Boolean {
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            when {
                ch.isHighSurrogate() -> {
                    if (i + 1 >= value.length || !value[i + 1].isLowSurrogate()) return true
                    i += 2
                }
                ch.isLowSurrogate() -> return true
                else -> i++
            }
        }
        return false
    }
}
