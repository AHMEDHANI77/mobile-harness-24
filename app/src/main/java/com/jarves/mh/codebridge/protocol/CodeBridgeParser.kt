package com.jarves.mh.codebridge.protocol

/**
 * Strict CB1 parser. It extracts exactly one protocol transaction from text
 * that may contain surrounding prose, validates it, and never writes files.
 *
 * When [expectedNonce] is supplied, only a BEGIN block carrying that nonce is
 * considered; quoted examples with a placeholder/different nonce are ignored.
 * Without an expected nonce, more than one BEGIN block is ambiguous and is
 * rejected.
 */
object CodeBridgeParser {
    private data class Line(
        val number: Int,
        val start: Int,
        val text: String,
        val terminator: String,
    )

    private data class Directive(
        val name: String,
        val attributes: Map<String, String>,
        val line: Line,
    )

    private val directiveRegex = Regex("""^<<<CB1:(BEGIN|FILE|END_FILE|END)((?: [a-z]+="[^"\r\n]*")*)>>>$""")
    private val attributeRegex = Regex(""" ([a-z]+)="([^"\r\n]*)"""")
    private val nonceRegex = Regex("""[A-Za-z0-9_-]{4,64}""")
    private val transactionIdRegex = Regex("""[A-Za-z0-9._-]{1,128}""")

    fun parse(
        input: String,
        expectedNonce: String? = null,
        limits: CodeBridgeProtocol.Limits = CodeBridgeProtocol.DEFAULT_LIMITS,
    ): CodeBridgeParseResult {
        val inputBytes = input.toByteArray(Charsets.UTF_8).size
        if (inputBytes > limits.maxInputBytes) {
            return failure(
                CodeBridgeErrorCode.INPUT_TOO_LARGE,
                "Input is $inputBytes bytes; limit is ${limits.maxInputBytes}",
            )
        }
        if (expectedNonce != null && !nonceRegex.matches(expectedNonce)) {
            return failure(CodeBridgeErrorCode.INVALID_ATTRIBUTE, "Expected nonce has an invalid format")
        }

        val lines = splitLines(input)
        val begins = lines.mapNotNull { line ->
            parseDirective(line)?.takeIf { it.name == "BEGIN" }
        }
        val selectedBegins = if (expectedNonce == null) {
            begins
        } else {
            begins.filter { it.attributes["nonce"] == expectedNonce }
        }

        if (selectedBegins.isEmpty()) {
            return if (begins.isEmpty()) {
                failure(CodeBridgeErrorCode.NO_PROTOCOL, "No CB1 protocol block was found")
            } else {
                failure(
                    CodeBridgeErrorCode.NONCE_MISMATCH,
                    "No CB1 protocol block matches the expected nonce",
                    begins.first().line.number,
                )
            }
        }
        if (selectedBegins.size > 1) {
            return failure(
                CodeBridgeErrorCode.MULTIPLE_PROTOCOLS,
                "More than one CB1 protocol block was found",
                selectedBegins[1].line.number,
            )
        }

        val begin = selectedBegins.single()
        validateAttributes(
            directive = begin,
            required = setOf("nonce"),
            allowed = setOf("nonce", "tx"),
        )?.let { return it }

        val nonce = begin.attributes.getValue("nonce")
        if (!nonceRegex.matches(nonce)) {
            return failure(CodeBridgeErrorCode.INVALID_ATTRIBUTE, "nonce has an invalid format", begin.line.number)
        }
        if (expectedNonce != null && nonce != expectedNonce) {
            return failure(CodeBridgeErrorCode.NONCE_MISMATCH, "nonce does not match the expected nonce", begin.line.number)
        }
        val transactionId = begin.attributes["tx"]
        if (transactionId != null && !transactionIdRegex.matches(transactionId)) {
            return failure(CodeBridgeErrorCode.INVALID_ATTRIBUTE, "tx has an invalid format", begin.line.number)
        }

        val operations = mutableListOf<CodeBridgeOperation>()
        var index = lines.indexOf(begin.line) + 1
        var endDirective: Directive? = null

        while (index < lines.size) {
            val line = lines[index]
            if (line.text.isBlank()) {
                index++
                continue
            }

            val directive = parseDirective(line)
            if (directive == null) {
                return if (line.text.startsWith("<<<CB1:")) {
                    failure(CodeBridgeErrorCode.MALFORMED_HEADER, "Malformed CB1 directive", line.number)
                } else {
                    failure(
                        CodeBridgeErrorCode.UNEXPECTED_CONTENT,
                        "Unexpected text inside CB1 transaction",
                        line.number,
                    )
                }
            }

            when (directive.name) {
                "END" -> {
                    endDirective = directive
                    index++
                    break
                }
                "FILE" -> {
                    val parsed = parseFileOperation(lines, index, nonce)
                    when (parsed) {
                        is FileParseResult.Failure -> return parsed.result
                        is FileParseResult.Success -> {
                            operations += parsed.operation
                            index = parsed.nextIndex
                        }
                    }
                }
                else -> return failure(
                    CodeBridgeErrorCode.MALFORMED_HEADER,
                    "Unexpected ${directive.name} directive inside CB1 transaction",
                    line.number,
                )
            }
        }

        val end = endDirective ?: return failure(
            CodeBridgeErrorCode.INCOMPLETE_TRANSACTION,
            "CB1 transaction is missing its END directive",
            begin.line.number,
        )

        validateAttributes(
            directive = end,
            required = setOf("nonce", "ops"),
            allowed = setOf("nonce", "ops"),
        )?.let { return it }

        if (end.attributes.getValue("nonce") != nonce) {
            return failure(CodeBridgeErrorCode.NONCE_MISMATCH, "END nonce does not match BEGIN nonce", end.line.number)
        }
        val declaredOps = end.attributes.getValue("ops").toIntOrNull()
            ?: return failure(CodeBridgeErrorCode.INVALID_ATTRIBUTE, "ops must be a positive integer", end.line.number)
        if (declaredOps < 0) {
            return failure(CodeBridgeErrorCode.INVALID_ATTRIBUTE, "ops must be a positive integer", end.line.number)
        }
        if (declaredOps != operations.size) {
            return failure(
                CodeBridgeErrorCode.OPERATION_COUNT_MISMATCH,
                "END declares $declaredOps operations but ${operations.size} were parsed",
                end.line.number,
            )
        }

        val rawText = input.substring(begin.line.start, end.line.start + end.line.text.length)
        val transaction = CodeBridgeTransaction(
            nonce = nonce,
            transactionId = transactionId,
            operations = operations,
            rawText = rawText,
        )
        val validationErrors = CodeBridgeValidator.validate(transaction, limits)
        return if (validationErrors.isEmpty()) {
            CodeBridgeParseResult.Success(transaction)
        } else {
            CodeBridgeParseResult.Failure(validationErrors)
        }
    }

    private sealed interface FileParseResult {
        data class Success(val operation: CodeBridgeOperation, val nextIndex: Int) : FileParseResult
        data class Failure(val result: CodeBridgeParseResult.Failure) : FileParseResult
    }

    private fun parseFileOperation(
        lines: List<Line>,
        startIndex: Int,
        nonce: String,
    ): FileParseResult {
        val directive = parseDirective(lines[startIndex])
            ?: return FileParseResult.Failure(
                failure(CodeBridgeErrorCode.MALFORMED_HEADER, "Malformed FILE directive", lines[startIndex].number),
            )

        validateAttributes(
            directive = directive,
            required = setOf("op", "path"),
            allowed = setOf("op", "path", "to", "base"),
        )?.let { return FileParseResult.Failure(it) }

        val opName = directive.attributes.getValue("op")
        val type = when (opName) {
            "create" -> CodeBridgeOperationType.CREATE
            "update" -> CodeBridgeOperationType.UPDATE
            "delete" -> CodeBridgeOperationType.DELETE
            "rename" -> CodeBridgeOperationType.RENAME
            else -> return FileParseResult.Failure(
                failure(
                    CodeBridgeErrorCode.INVALID_ATTRIBUTE,
                    "Unknown operation '$opName'",
                    directive.line.number,
                ),
            )
        }

        val path = directive.attributes.getValue("path")
        val targetPath = directive.attributes["to"]
        val baseToken = directive.attributes["base"]

        if (type == CodeBridgeOperationType.RENAME && targetPath.isNullOrBlank()) {
            return FileParseResult.Failure(
                failure(
                    CodeBridgeErrorCode.MISSING_ATTRIBUTE,
                    "rename requires a to attribute",
                    directive.line.number,
                ),
            )
        }
        if (type != CodeBridgeOperationType.RENAME && targetPath != null) {
            return FileParseResult.Failure(
                failure(
                    CodeBridgeErrorCode.INVALID_ATTRIBUTE,
                    "to is allowed only for rename",
                    directive.line.number,
                ),
            )
        }
        if (type != CodeBridgeOperationType.UPDATE && baseToken != null) {
            return FileParseResult.Failure(
                failure(
                    CodeBridgeErrorCode.INVALID_ATTRIBUTE,
                    "base is allowed only for update",
                    directive.line.number,
                ),
            )
        }

        if (type == CodeBridgeOperationType.DELETE || type == CodeBridgeOperationType.RENAME) {
            return FileParseResult.Success(
                operation = CodeBridgeOperation(
                    type = type,
                    path = path,
                    targetPath = targetPath,
                    baseToken = baseToken,
                    line = directive.line.number,
                ),
                nextIndex = startIndex + 1,
            )
        }

        val contentLines = mutableListOf<Line>()
        var index = startIndex + 1
        while (index < lines.size) {
            val line = lines[index]
            val innerDirective = parseDirective(line)
            if (innerDirective != null) {
                if (innerDirective.name != "END_FILE") {
                    return FileParseResult.Failure(
                        failure(
                            CodeBridgeErrorCode.INCOMPLETE_TRANSACTION,
                            "File $path is missing its END_FILE directive",
                            directive.line.number,
                        ),
                    )
                }
                validateAttributes(
                    directive = innerDirective,
                    required = setOf("nonce"),
                    allowed = setOf("nonce"),
                )?.let { return FileParseResult.Failure(it) }
                if (innerDirective.attributes.getValue("nonce") != nonce) {
                    return FileParseResult.Failure(
                        failure(
                            CodeBridgeErrorCode.NONCE_MISMATCH,
                            "END_FILE nonce does not match BEGIN nonce",
                            line.number,
                        ),
                    )
                }
                return FileParseResult.Success(
                    operation = CodeBridgeOperation(
                        type = type,
                        path = path,
                        content = reconstructContent(contentLines),
                        baseToken = baseToken,
                        line = directive.line.number,
                    ),
                    nextIndex = index + 1,
                )
            }
            if (line.text.startsWith("<<<CB1:")) {
                return FileParseResult.Failure(
                    failure(
                        CodeBridgeErrorCode.MALFORMED_HEADER,
                        "Malformed or unescaped CB1 directive inside file content",
                        line.number,
                    ),
                )
            }
            contentLines += line
            index++
        }

        return FileParseResult.Failure(
            failure(
                CodeBridgeErrorCode.INCOMPLETE_TRANSACTION,
                "File $path is missing its END_FILE directive",
                directive.line.number,
            ),
        )
    }

    private fun reconstructContent(lines: List<Line>): String {
        if (lines.isEmpty()) return ""
        val joined = buildString {
            for (line in lines) {
                append(unescapeContentLine(line.text))
                append(line.terminator)
            }
        }
        return when {
            joined.endsWith("\r\n") -> joined.dropLast(2)
            joined.endsWith('\n') || joined.endsWith('\r') -> joined.dropLast(1)
            else -> joined
        }
    }

    private fun unescapeContentLine(line: String): String =
        if (line.startsWith("<<<\\CB1:")) "<<<CB1:" + line.removePrefix("<<<\\CB1:") else line

    private fun parseDirective(line: Line): Directive? {
        val match = directiveRegex.matchEntire(line.text) ?: return null
        val attributes = linkedMapOf<String, String>()
        val attributeText = match.groupValues[2]
        for (attributeMatch in attributeRegex.findAll(attributeText)) {
            val name = attributeMatch.groupValues[1]
            val value = attributeMatch.groupValues[2]
            // Duplicate detection happens in validateAttributes via a sentinel:
            // keep the first value and mark duplicates with a NUL-prefixed key.
            if (attributes.containsKey(name)) {
                attributes["\u0000duplicate:$name"] = value
            } else {
                attributes[name] = value
            }
        }
        return Directive(match.groupValues[1], attributes, line)
    }

    private fun validateAttributes(
        directive: Directive,
        required: Set<String>,
        allowed: Set<String>,
    ): CodeBridgeParseResult.Failure? {
        val duplicate = directive.attributes.keys.firstOrNull { it.startsWith("\u0000duplicate:") }
        if (duplicate != null) {
            return failure(
                CodeBridgeErrorCode.DUPLICATE_ATTRIBUTE,
                "Duplicate attribute '${duplicate.removePrefix("\u0000duplicate:")}'",
                directive.line.number,
            )
        }
        val unknown = directive.attributes.keys.firstOrNull { it !in allowed }
        if (unknown != null) {
            return failure(
                CodeBridgeErrorCode.UNKNOWN_ATTRIBUTE,
                "Unknown attribute '$unknown' on ${directive.name}",
                directive.line.number,
            )
        }
        val missing = required.firstOrNull { directive.attributes[it].isNullOrBlank() }
        if (missing != null) {
            return failure(
                CodeBridgeErrorCode.MISSING_ATTRIBUTE,
                "${directive.name} requires attribute '$missing'",
                directive.line.number,
            )
        }
        val invalid = directive.attributes.entries.firstOrNull { (name, value) ->
            // Path values are classified by PathSafety/validator so callers get
            // INVALID_PATH rather than a generic attribute error.
            name !in setOf("path", "to") &&
                (value.any { it.code < 0x20 || it.code == 0x7f } || PathSafety.hasLoneSurrogate(value))
        }
        if (invalid != null) {
            return failure(
                CodeBridgeErrorCode.INVALID_ATTRIBUTE,
                "Attribute '${invalid.key}' contains invalid characters",
                directive.line.number,
            )
        }
        return null
    }

    private fun splitLines(input: String): List<Line> {
        val lines = mutableListOf<Line>()
        var start = 0
        var number = 1
        while (start < input.length) {
            val newline = input.indexOf('\n', start)
            if (newline == -1) {
                lines += Line(number, start, input.substring(start), "")
                break
            }
            val hasCr = newline > start && input[newline - 1] == '\r'
            val textEnd = if (hasCr) newline - 1 else newline
            lines += Line(
                number = number,
                start = start,
                text = input.substring(start, textEnd),
                terminator = if (hasCr) "\r\n" else "\n",
            )
            start = newline + 1
            number++
        }
        return lines
    }

    private fun failure(
        code: CodeBridgeErrorCode,
        message: String,
        line: Int? = null,
    ): CodeBridgeParseResult.Failure =
        CodeBridgeParseResult.Failure(listOf(CodeBridgeError(code, message, line)))
}
