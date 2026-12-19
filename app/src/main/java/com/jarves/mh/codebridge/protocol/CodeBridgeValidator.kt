package com.jarves.mh.codebridge.protocol

/**
 * Semantic validation for a parsed CB1 transaction.
 *
 * The parser already enforces grammar. This validator enforces transaction
 * level invariants that do not require filesystem access: protected paths,
 * duplicate/conflicting paths, content safety, and size/count limits.
 * Existence checks (create must not exist, update source must exist, stale
 * base token, symlink checks) belong to the later workspace phase.
 */
object CodeBridgeValidator {
    fun validate(
        transaction: CodeBridgeTransaction,
        limits: CodeBridgeProtocol.Limits = CodeBridgeProtocol.DEFAULT_LIMITS,
    ): List<CodeBridgeError> {
        val errors = mutableListOf<CodeBridgeError>()

        if (transaction.operations.isEmpty()) {
            errors += error(CodeBridgeErrorCode.EMPTY_TRANSACTION, "Transaction has no operations")
        }
        if (transaction.operations.size > limits.maxOperations) {
            errors += error(
                CodeBridgeErrorCode.TOO_MANY_OPERATIONS,
                "Transaction has ${transaction.operations.size} operations; limit is ${limits.maxOperations}",
            )
        }

        var totalContentBytes = 0L
        val affectedPaths = mutableListOf<Pair<String, CodeBridgeOperation>>()

        for (operation in transaction.operations) {
            validatePath(operation.path, operation, limits, errors)
            affectedPaths += operation.path to operation

            if (operation.type == CodeBridgeOperationType.RENAME) {
                val target = operation.targetPath
                if (target.isNullOrBlank()) {
                    errors += error(
                        CodeBridgeErrorCode.MISSING_ATTRIBUTE,
                        "RENAME requires a target path",
                        operation.line,
                    )
                } else {
                    validatePath(target, operation, limits, errors)
                    affectedPaths += target to operation
                    if (target.equals(operation.path, ignoreCase = true)) {
                        errors += error(
                            CodeBridgeErrorCode.CONFLICTING_PATHS,
                            "RENAME source and target are the same path: ${operation.path}",
                            operation.line,
                        )
                    }
                }
            } else if (operation.targetPath != null) {
                errors += error(
                    CodeBridgeErrorCode.INVALID_ATTRIBUTE,
                    "Only RENAME may have a target path",
                    operation.line,
                )
            }

            when (operation.type) {
                CodeBridgeOperationType.CREATE,
                CodeBridgeOperationType.UPDATE,
                -> {
                    val content = operation.content
                    if (content == null) {
                        errors += error(
                            CodeBridgeErrorCode.INVALID_CONTENT,
                            "${operation.type} requires file content",
                            operation.line,
                        )
                    } else {
                        val bytes = content.toByteArray(Charsets.UTF_8).size
                        totalContentBytes += bytes
                        if (bytes > limits.maxFileBytes) {
                            errors += error(
                                CodeBridgeErrorCode.FILE_TOO_LARGE,
                                "File ${operation.path} is $bytes bytes; limit is ${limits.maxFileBytes}",
                                operation.line,
                            )
                        }
                        validateContent(operation, content, errors)
                    }
                }
                CodeBridgeOperationType.DELETE,
                CodeBridgeOperationType.RENAME,
                -> {
                    if (operation.content != null) {
                        errors += error(
                            CodeBridgeErrorCode.INVALID_CONTENT,
                            "${operation.type} must not carry file content",
                            operation.line,
                        )
                    }
                }
            }

            if (operation.baseToken != null) {
                if (operation.type != CodeBridgeOperationType.UPDATE) {
                    errors += error(
                        CodeBridgeErrorCode.INVALID_ATTRIBUTE,
                        "base is allowed only for UPDATE",
                        operation.line,
                    )
                } else if (!CodeBridgeProtocol.isValidBaseToken(operation.baseToken)) {
                    errors += error(
                        CodeBridgeErrorCode.INVALID_ATTRIBUTE,
                        "base must be 12 lowercase hex characters",
                        operation.line,
                    )
                }
            }
        }

        if (totalContentBytes > limits.maxTransactionContentBytes) {
            errors += error(
                CodeBridgeErrorCode.TRANSACTION_TOO_LARGE,
                "Transaction content is $totalContentBytes bytes; limit is ${limits.maxTransactionContentBytes}",
            )
        }

        validatePathConflicts(affectedPaths, errors)
        return errors
    }

    private fun validatePath(
        path: String,
        operation: CodeBridgeOperation,
        limits: CodeBridgeProtocol.Limits,
        errors: MutableList<CodeBridgeError>,
    ) {
        when (val result = PathSafety.validate(path, limits)) {
            is PathSafety.Result.Invalid -> errors += error(
                CodeBridgeErrorCode.INVALID_PATH,
                "Invalid path '$path': ${result.reason}",
                operation.line,
            )
            PathSafety.Result.Valid -> {
                if (PathSafety.isProtectedPath(path)) {
                    errors += error(
                        CodeBridgeErrorCode.PROTECTED_PATH,
                        "Protected path is not allowed: $path",
                        operation.line,
                    )
                }
            }
        }
    }

    private fun validateContent(
        operation: CodeBridgeOperation,
        content: String,
        errors: MutableList<CodeBridgeError>,
    ) {
        if (PathSafety.hasLoneSurrogate(content)) {
            errors += error(
                CodeBridgeErrorCode.INVALID_CONTENT,
                "File ${operation.path} contains an unpaired surrogate",
                operation.line,
            )
            return
        }
        val bad = content.firstOrNull { ch ->
            (ch.code < 0x20 && ch != '\t' && ch != '\n' && ch != '\r') || ch.code == 0x7f
        }
        if (bad != null) {
            errors += error(
                CodeBridgeErrorCode.INVALID_CONTENT,
                "File ${operation.path} contains a disallowed control character U+%04X".format(bad.code),
                operation.line,
            )
        }
    }

    private fun validatePathConflicts(
        affectedPaths: List<Pair<String, CodeBridgeOperation>>,
        errors: MutableList<CodeBridgeError>,
    ) {
        val seen = mutableMapOf<String, Pair<String, CodeBridgeOperation>>()
        for ((path, operation) in affectedPaths) {
            val key = path.lowercase()
            val previous = seen.putIfAbsent(key, path to operation)
            if (previous != null) {
                errors += error(
                    CodeBridgeErrorCode.DUPLICATE_PATH,
                    "Path is used more than once in one transaction: $path",
                    operation.line,
                )
            }
        }

        // A file and a child of that file cannot both be affected, e.g.
        // create "a" and create "a/b.txt" in the same transaction.
        val unique = affectedPaths.distinctBy { it.first.lowercase() }
        for (i in unique.indices) {
            for (j in unique.indices) {
                if (i == j) continue
                val parent = unique[i].first.lowercase()
                val child = unique[j].first.lowercase()
                if (child.startsWith("$parent/")) {
                    errors += error(
                        CodeBridgeErrorCode.CONFLICTING_PATHS,
                        "Conflicting paths in one transaction: ${unique[i].first} and ${unique[j].first}",
                        unique[j].second.line,
                    )
                }
            }
        }
    }

    private fun error(
        code: CodeBridgeErrorCode,
        message: String,
        line: Int? = null,
    ) = CodeBridgeError(code, message, line.takeIf { it != null && it > 0 })
}
