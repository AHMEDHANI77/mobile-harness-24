package com.jarves.mh.codebridge.protocol

import java.security.MessageDigest

/**
 * CB1 protocol constants and pure helpers.
 *
 * Grammar (one directive per line; attributes are double-quoted):
 *
 * ```
 * <<<CB1:BEGIN nonce="7f3a" tx="7f3a-3">>>
 * <<<CB1:FILE op="create" path="src/main.py">>>
 * print("Hello")
 * <<<CB1:END_FILE nonce="7f3a">>>
 * <<<CB1:FILE op="update" path="src/app.kt" base="9c41be02aa17">>>
 * ...full replacement content...
 * <<<CB1:END_FILE nonce="7f3a">>>
 * <<<CB1:FILE op="rename" path="old/Name.kt" to="new/Name.kt">>>
 * <<<CB1:FILE op="delete" path="dead/File.kt">>>
 * <<<CB1:END nonce="7f3a" ops="4">>>
 * ```
 *
 * Rules:
 * - `nonce` is required on BEGIN, END_FILE and END and must match.
 * - `tx` is optional. `ops` is required on END and must equal the number of
 *   FILE operations.
 * - CREATE and UPDATE carry a body terminated by END_FILE. DELETE and RENAME
 *   have no body and no END_FILE.
 * - `to` is required only for RENAME. `base` is allowed only for UPDATE and,
 *   when present, is 12 lowercase hex characters.
 * - A content line that would literally start with `<<<CB1:` is written as
 *   `<<<\\CB1:`; the parser removes exactly that one escape backslash.
 * - The line terminator immediately before END_FILE is a delimiter, not file
 *   content. Therefore an empty body is an empty file, and a file ending in a
 *   newline has one extra blank line before END_FILE.
 * - Paths are project-relative, use `/`, and are validated lexically here.
 *   Filesystem canonicalization and symlink checks belong to the later
 *   workspace/apply phase.
 */
object CodeBridgeProtocol {
    const val VERSION = "CB1"

    data class Limits(
        val maxInputBytes: Int = 2_621_440, // 2.5 MiB including prose/headers.
        val maxOperations: Int = 50,
        val maxFileBytes: Int = 524_288, // 512 KiB of UTF-8 text per file.
        val maxTransactionContentBytes: Int = 2_097_152, // 2 MiB total content.
        val maxPathChars: Int = 240,
        val maxPathSegmentChars: Int = 100,
    ) {
        init {
            require(maxInputBytes > 0)
            require(maxOperations > 0)
            require(maxFileBytes > 0)
            require(maxTransactionContentBytes > 0)
            require(maxPathChars > 0)
            require(maxPathSegmentChars > 0)
        }
    }

    val DEFAULT_LIMITS = Limits()

    /** First 12 hex chars of SHA-256(content), used as the UPDATE base token. */
    fun baseToken(content: String): String = sha256Hex(content.toByteArray(Charsets.UTF_8)).take(12)

    fun isValidBaseToken(value: String): Boolean =
        value.length == 12 && value.all { it in '0'..'9' || it in 'a'..'f' }

    /**
     * Stable idempotency fingerprint for a parsed transaction in one project.
     * Fields are length-prefixed so different field boundaries cannot collide
     * through simple concatenation.
     */
    fun fingerprint(transaction: CodeBridgeTransaction, projectId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun field(value: String?) {
            val bytes = (value ?: "").toByteArray(Charsets.UTF_8)
            digest.update(bytes.size.toString().toByteArray(Charsets.US_ASCII))
            digest.update(':'.code.toByte())
            digest.update(bytes)
            digest.update(0)
        }
        field(VERSION)
        field(projectId)
        field(transaction.nonce)
        field(transaction.transactionId)
        for (operation in transaction.operations) {
            field(operation.type.name)
            field(operation.path)
            field(operation.targetPath)
            field(operation.baseToken)
            field(operation.content)
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    internal fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
