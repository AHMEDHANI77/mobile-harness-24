package com.jarves.mh.codebridge.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CodeBridgeParserTest {
    @Test fun parsesValidMultiFileTransactionWithArbitraryExtensions() {
        val tx = success(
            """
            Here is the change:
            <<<CB1:BEGIN nonce="7f3a" tx="7f3a-3">>>
            <<<CB1:FILE op="create" path="src/main.py">>>
            print("Hello")
            <<<CB1:END_FILE nonce="7f3a">>>
            <<<CB1:FILE op="update" path="notes/readme.custom-ext" base="0123456789ab">>>
            updated
            <<<CB1:END_FILE nonce="7f3a">>>
            <<<CB1:FILE op="rename" path="old/Name.kt" to="new/Name.kt">>>
            <<<CB1:FILE op="delete" path="dead/File.kt">>>
            <<<CB1:END nonce="7f3a" ops="4">>>
            Done.
            """.trimIndent(),
        )

        assertEquals("7f3a", tx.nonce)
        assertEquals("7f3a-3", tx.transactionId)
        assertEquals(4, tx.operations.size)
        assertEquals(CodeBridgeOperationType.CREATE, tx.operations[0].type)
        assertEquals("print(\"Hello\")", tx.operations[0].content)
        assertEquals("0123456789ab", tx.operations[1].baseToken)
        assertEquals("new/Name.kt", tx.operations[2].targetPath)
        assertEquals(CodeBridgeOperationType.DELETE, tx.operations[3].type)
    }

    @Test fun preservesWhitespaceFinalNewlineAndCrlfContent() {
        val input = "<<<CB1:BEGIN nonce=\"abcd\">>>\r\n" +
            "<<<CB1:FILE op=\"create\" path=\"a.txt\">>>\r\n" +
            "  first  \r\n\tsecond\r\n\r\n" +
            "<<<CB1:END_FILE nonce=\"abcd\">>>\r\n" +
            "<<<CB1:END nonce=\"abcd\" ops=\"1\">>>"
        val tx = success(input)
        assertEquals("  first  \r\n\tsecond\r\n", tx.operations.single().content)
    }

    @Test fun emptyFileAndEscapedDelimiterRoundTrip() {
        val tx = success(
            """
            <<<CB1:BEGIN nonce="abcd">>>
            <<<CB1:FILE op="create" path="empty.txt">>>
            <<<CB1:END_FILE nonce="abcd">>>
            <<<CB1:FILE op="create" path="example.txt">>>
            <<<\CB1:BEGIN nonce="example">>>
            path C:\temp\file
            <<<CB1:END_FILE nonce="abcd">>>
            <<<CB1:END nonce="abcd" ops="2">>>
            """.trimIndent(),
        )
        assertEquals("", tx.operations[0].content)
        assertEquals("<<<CB1:BEGIN nonce=\"example\">>>\npath C:\\temp\\file", tx.operations[1].content)
    }

    @Test fun expectedNonceIgnoresQuotedExample() {
        val input = """
            Example only:
            <<<CB1:BEGIN nonce="example">>>
            <<<CB1:FILE op="create" path="wrong.txt">>>
            wrong
            <<<CB1:END_FILE nonce="example">>>
            <<<CB1:END nonce="example" ops="1">>>

            Real response:
            <<<CB1:BEGIN nonce="real123">>>
            <<<CB1:FILE op="create" path="right.txt">>>
            right
            <<<CB1:END_FILE nonce="real123">>>
            <<<CB1:END nonce="real123" ops="1">>>
        """.trimIndent()

        val tx = success(input, expectedNonce = "real123")
        assertEquals("right.txt", tx.operations.single().path)
        failure(input, CodeBridgeErrorCode.MULTIPLE_PROTOCOLS)
        failure(input, CodeBridgeErrorCode.NONCE_MISMATCH, expectedNonce = "missing1")
    }

    @Test fun rejectsNonProtocolAndOrdinaryCodeBlocks() {
        failure("Just a normal answer", CodeBridgeErrorCode.NO_PROTOCOL)
        failure(
            "```kotlin\nfun main() {}\n```",
            CodeBridgeErrorCode.NO_PROTOCOL,
        )
    }

    @Test fun rejectsIncompleteAndMismatchedTransactions() {
        failure(
            """
            <<<CB1:BEGIN nonce="abcd">>>
            <<<CB1:FILE op="create" path="a.txt">>>
            hello
            """.trimIndent(),
            CodeBridgeErrorCode.INCOMPLETE_TRANSACTION,
        )
        failure(
            """
            <<<CB1:BEGIN nonce="abcd">>>
            <<<CB1:FILE op="create" path="a.txt">>>
            hello
            <<<CB1:END_FILE nonce="wxyz">>>
            <<<CB1:END nonce="abcd" ops="1">>>
            """.trimIndent(),
            CodeBridgeErrorCode.NONCE_MISMATCH,
        )
        failure(
            """
            <<<CB1:BEGIN nonce="abcd">>>
            <<<CB1:FILE op="delete" path="a.txt">>>
            <<<CB1:END nonce="abcd" ops="2">>>
            """.trimIndent(),
            CodeBridgeErrorCode.OPERATION_COUNT_MISMATCH,
        )
        failure(
            """
            <<<CB1:BEGIN nonce="abcd">>>
            <<<CB1:END nonce="abcd" ops="0">>>
            """.trimIndent(),
            CodeBridgeErrorCode.EMPTY_TRANSACTION,
        )
    }

    @Test fun rejectsMalformedUnknownDuplicateAndMissingAttributes() {
        failure(
            "<<<CB1:BEGIN nonce=abcd>>>\n<<<CB1:END nonce=\"abcd\" ops=\"0\">>>",
            CodeBridgeErrorCode.NO_PROTOCOL,
        )
        failure(
            """
            <<<CB1:BEGIN nonce="abcd" surprise="x">>>
            <<<CB1:END nonce="abcd" ops="0">>>
            """.trimIndent(),
            CodeBridgeErrorCode.UNKNOWN_ATTRIBUTE,
        )
        failure(
            """
            <<<CB1:BEGIN nonce="abcd" nonce="abcd">>>
            <<<CB1:END nonce="abcd" ops="0">>>
            """.trimIndent(),
            CodeBridgeErrorCode.DUPLICATE_ATTRIBUTE,
        )
        failure(
            """
            <<<CB1:BEGIN nonce="abcd">>>
            <<<CB1:FILE op="rename" path="a.txt">>>
            <<<CB1:END nonce="abcd" ops="1">>>
            """.trimIndent(),
            CodeBridgeErrorCode.MISSING_ATTRIBUTE,
        )
        failure(
            """
            <<<CB1:BEGIN nonce="abcd">>>
            <<<CB1:FILE op="create" path="a.txt" to="b.txt">>>
            x
            <<<CB1:END_FILE nonce="abcd">>>
            <<<CB1:END nonce="abcd" ops="1">>>
            """.trimIndent(),
            CodeBridgeErrorCode.INVALID_ATTRIBUTE,
        )
    }

    @Test fun rejectsUnsafeAndProtectedPaths() {
        val badPaths = listOf(
            "/etc/passwd",
            "../secret.txt",
            "a/../secret.txt",
            "a//b.txt",
            "a/./b.txt",
            "a\\b.txt",
            "C:/temp/file.txt",
            "a/b.txt ",
            "a/b.",
            ".git/config",
            ".env",
            ".env.local",
            "local.properties",
            "release.jks",
            "private.key",
        )
        for (path in badPaths) {
            val result = CodeBridgeParser.parse(singleCreate(path))
            assertTrue("Expected rejection for $path, got $result", result is CodeBridgeParseResult.Failure)
        }
        failure(singleCreate("a/\u0001b.txt"), CodeBridgeErrorCode.INVALID_PATH)
    }

    @Test fun rejectsDuplicateCaseFoldAndConflictingPaths() {
        failure(
            """
            <<<CB1:BEGIN nonce="abcd">>>
            <<<CB1:FILE op="create" path="Src/Main.kt">>>
            a
            <<<CB1:END_FILE nonce="abcd">>>
            <<<CB1:FILE op="update" path="src/main.kt">>>
            b
            <<<CB1:END_FILE nonce="abcd">>>
            <<<CB1:END nonce="abcd" ops="2">>>
            """.trimIndent(),
            CodeBridgeErrorCode.DUPLICATE_PATH,
        )
        failure(
            """
            <<<CB1:BEGIN nonce="abcd">>>
            <<<CB1:FILE op="create" path="feature">>>
            a
            <<<CB1:END_FILE nonce="abcd">>>
            <<<CB1:FILE op="create" path="feature/File.kt">>>
            b
            <<<CB1:END_FILE nonce="abcd">>>
            <<<CB1:END nonce="abcd" ops="2">>>
            """.trimIndent(),
            CodeBridgeErrorCode.CONFLICTING_PATHS,
        )
        failure(
            """
            <<<CB1:BEGIN nonce="abcd">>>
            <<<CB1:FILE op="rename" path="a.txt" to="b.txt">>>
            <<<CB1:FILE op="create" path="b.txt">>>
            b
            <<<CB1:END_FILE nonce="abcd">>>
            <<<CB1:END nonce="abcd" ops="2">>>
            """.trimIndent(),
            CodeBridgeErrorCode.DUPLICATE_PATH,
        )
    }

    @Test fun rejectsBinaryLikeContentAndUnescapedDirective() {
        failure(singleCreate("a.txt", "hello\u0000world"), CodeBridgeErrorCode.INVALID_CONTENT)
        failure(
            """
            <<<CB1:BEGIN nonce="abcd">>>
            <<<CB1:FILE op="create" path="a.txt">>>
            <<<CB1:BEGIN nonce="wxyz">>>
            <<<CB1:END_FILE nonce="abcd">>>
            <<<CB1:END nonce="abcd" ops="1">>>
            """.trimIndent(),
            CodeBridgeErrorCode.MULTIPLE_PROTOCOLS,
        )
    }

    @Test fun enforcesOperationFileAndTransactionLimits() {
        val smallLimits = CodeBridgeProtocol.Limits(
            maxInputBytes = 10_000,
            maxOperations = 1,
            maxFileBytes = 4,
            maxTransactionContentBytes = 5,
        )
        failure(singleCreate("a.txt", "12345"), CodeBridgeErrorCode.FILE_TOO_LARGE, limits = smallLimits)

        val twoOps = """
            <<<CB1:BEGIN nonce="abcd">>>
            <<<CB1:FILE op="delete" path="a.txt">>>
            <<<CB1:FILE op="delete" path="b.txt">>>
            <<<CB1:END nonce="abcd" ops="2">>>
        """.trimIndent()
        failure(twoOps, CodeBridgeErrorCode.TOO_MANY_OPERATIONS, limits = smallLimits)

        val totalLimits = smallLimits.copy(maxOperations = 10, maxFileBytes = 100)
        val twoFiles = """
            <<<CB1:BEGIN nonce="abcd">>>
            <<<CB1:FILE op="create" path="a.txt">>>
            123
            <<<CB1:END_FILE nonce="abcd">>>
            <<<CB1:FILE op="create" path="b.txt">>>
            456
            <<<CB1:END_FILE nonce="abcd">>>
            <<<CB1:END nonce="abcd" ops="2">>>
        """.trimIndent()
        failure(twoFiles, CodeBridgeErrorCode.TRANSACTION_TOO_LARGE, limits = totalLimits)
        failure(
            singleCreate("a.txt", "x"),
            CodeBridgeErrorCode.INPUT_TOO_LARGE,
            limits = smallLimits.copy(maxInputBytes = 10),
        )
    }

    @Test fun baseTokenAndFingerprintAreStableAndProjectScoped() {
        assertEquals(12, CodeBridgeProtocol.baseToken("hello").length)
        assertTrue(CodeBridgeProtocol.isValidBaseToken(CodeBridgeProtocol.baseToken("hello")))

        val tx = success(singleCreate("a.txt", "hello"))
        val same = success(singleCreate("a.txt", "hello"))
        val changed = success(singleCreate("a.txt", "hello!"))
        assertEquals(
            CodeBridgeProtocol.fingerprint(tx, "project-1"),
            CodeBridgeProtocol.fingerprint(same, "project-1"),
        )
        assertNotEquals(
            CodeBridgeProtocol.fingerprint(tx, "project-1"),
            CodeBridgeProtocol.fingerprint(tx, "project-2"),
        )
        assertNotEquals(
            CodeBridgeProtocol.fingerprint(tx, "project-1"),
            CodeBridgeProtocol.fingerprint(changed, "project-1"),
        )
    }

    @Test fun validatorCanBeUsedDirectlyOnConstructedTransaction() {
        val tx = CodeBridgeTransaction(
            nonce = "abcd",
            transactionId = null,
            operations = listOf(
                CodeBridgeOperation(CodeBridgeOperationType.UPDATE, "../escape.txt", content = "x"),
            ),
            rawText = "",
        )
        val errors = CodeBridgeValidator.validate(tx)
        assertTrue(errors.any { it.code == CodeBridgeErrorCode.INVALID_PATH })
    }

    private fun singleCreate(path: String, content: String = "x"): String = """
        <<<CB1:BEGIN nonce="abcd">>>
        <<<CB1:FILE op="create" path="$path">>>
        $content
        <<<CB1:END_FILE nonce="abcd">>>
        <<<CB1:END nonce="abcd" ops="1">>>
    """.trimIndent()

    private fun success(
        input: String,
        expectedNonce: String? = null,
        limits: CodeBridgeProtocol.Limits = CodeBridgeProtocol.DEFAULT_LIMITS,
    ): CodeBridgeTransaction = when (val result = CodeBridgeParser.parse(input, expectedNonce, limits)) {
        is CodeBridgeParseResult.Success -> result.transaction
        is CodeBridgeParseResult.Failure -> fail("Expected success, got ${result.errors}").let {
            throw AssertionError("unreachable")
        }
    }

    private fun failure(
        input: String,
        code: CodeBridgeErrorCode,
        expectedNonce: String? = null,
        limits: CodeBridgeProtocol.Limits = CodeBridgeProtocol.DEFAULT_LIMITS,
    ) {
        when (val result = CodeBridgeParser.parse(input, expectedNonce, limits)) {
            is CodeBridgeParseResult.Success ->
                fail("Expected failure $code, got success ${result.transaction}")
            is CodeBridgeParseResult.Failure ->
                assertTrue(
                    "Expected $code, got ${result.errors}",
                    result.errors.any { it.code == code },
                )
        }
    }
}
