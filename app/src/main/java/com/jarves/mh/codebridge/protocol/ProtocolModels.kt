package com.jarves.mh.codebridge.protocol

/** File operations understood by the CB1 protocol. */
enum class CodeBridgeOperationType {
    CREATE,
    UPDATE,
    DELETE,
    RENAME,
}

/**
 * One validated file operation.
 *
 * [content] is present only for CREATE and UPDATE. It is the exact text after
 * CB1 delimiter unescaping and after removing the single line terminator that
 * precedes END_FILE. [targetPath] is present only for RENAME. [baseToken] is
 * the optional 12-hex optimistic-concurrency token for UPDATE.
 */
data class CodeBridgeOperation(
    val type: CodeBridgeOperationType,
    val path: String,
    val targetPath: String? = null,
    val content: String? = null,
    val baseToken: String? = null,
    val line: Int = 0,
)

/** A complete CB1 transaction. Parsing never writes to a workspace. */
data class CodeBridgeTransaction(
    val nonce: String,
    val transactionId: String?,
    val operations: List<CodeBridgeOperation>,
    /** Exact extracted protocol block, including BEGIN and END lines. */
    val rawText: String,
)

enum class CodeBridgeErrorCode {
    NO_PROTOCOL,
    MULTIPLE_PROTOCOLS,
    INPUT_TOO_LARGE,
    MALFORMED_HEADER,
    UNKNOWN_ATTRIBUTE,
    DUPLICATE_ATTRIBUTE,
    MISSING_ATTRIBUTE,
    INVALID_ATTRIBUTE,
    NONCE_MISMATCH,
    INCOMPLETE_TRANSACTION,
    EMPTY_TRANSACTION,
    OPERATION_COUNT_MISMATCH,
    TOO_MANY_OPERATIONS,
    FILE_TOO_LARGE,
    TRANSACTION_TOO_LARGE,
    INVALID_PATH,
    PROTECTED_PATH,
    DUPLICATE_PATH,
    CONFLICTING_PATHS,
    INVALID_CONTENT,
    UNEXPECTED_CONTENT,
}

data class CodeBridgeError(
    val code: CodeBridgeErrorCode,
    val message: String,
    val line: Int? = null,
)

sealed interface CodeBridgeParseResult {
    data class Success(val transaction: CodeBridgeTransaction) : CodeBridgeParseResult
    data class Failure(val errors: List<CodeBridgeError>) : CodeBridgeParseResult
}
