package com.jarves.mh.codebridge.changes

import com.jarves.mh.codebridge.protocol.CodeBridgeOperation
import com.jarves.mh.codebridge.protocol.CodeBridgeOperationType
import com.jarves.mh.codebridge.protocol.CodeBridgeParser
import com.jarves.mh.codebridge.protocol.CodeBridgeParseResult
import com.jarves.mh.codebridge.protocol.CodeBridgeProtocol
import com.jarves.mh.codebridge.protocol.CodeBridgeTransaction
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CodeBridgeTransactionTest {
    @Test
    fun trustClassificationMarksSensitiveAndDestructive() {
        assertEquals(
            CodeBridgeTrustLevel.STANDARD,
            CodeBridgeTrustPolicy.classify(op(CodeBridgeOperationType.UPDATE, "src/Main.kt")).level,
        )
        assertEquals(
            CodeBridgeTrustLevel.SENSITIVE,
            CodeBridgeTrustPolicy.classify(op(CodeBridgeOperationType.UPDATE, "app/build.gradle.kts")).level,
        )
        assertEquals(
            CodeBridgeTrustLevel.SENSITIVE,
            CodeBridgeTrustPolicy.classify(op(CodeBridgeOperationType.UPDATE, ".github/workflows/android.yml")).level,
        )
        assertEquals(
            CodeBridgeTrustLevel.DESTRUCTIVE,
            CodeBridgeTrustPolicy.classify(op(CodeBridgeOperationType.DELETE, "src/Old.kt")).level,
        )
        val sensitiveDelete = CodeBridgeTrustPolicy.classify(
            op(CodeBridgeOperationType.DELETE, "app/build.gradle.kts"),
        )
        assertEquals(CodeBridgeTrustLevel.DESTRUCTIVE, sensitiveDelete.level)
        assertTrue(sensitiveDelete.requiresDestructiveApproval)
        assertTrue(sensitiveDelete.requiresSensitiveApproval)
        assertEquals(
            CodeBridgeTrustLevel.BLOCKED,
            CodeBridgeTrustPolicy.classify(op(CodeBridgeOperationType.UPDATE, "../outside.kt")).level,
        )
    }

    @Test
    fun diffCountsAdditionsAndDeletions() {
        val diff = CodeBridgeDiffBuilder.build("a\nb\nc\n", "a\nx\nc\nd\n")
        assertEquals(2, diff.additions)
        assertEquals(1, diff.deletions)
        assertTrue(diff.lines.any { it.type == CodeBridgeDiffLineType.ADDITION && it.text == "x" })
    }

    @Test
    fun applyCreateUpdateRenameDeleteThenUndo() {
        withTempProject { root, store ->
            File(root, "src").mkdirs()
            File(root, "src/Main.kt").writeText("old\n")
            File(root, "src/Old.kt").writeText("rename me\n")
            File(root, "src/Delete.kt").writeText("delete me\n")
            val engine = CodeBridgeTransactionEngine(root, store, "project-1")
            val tx = transaction(
                op(CodeBridgeOperationType.CREATE, "src/New.kt", content = "new\n"),
                op(
                    CodeBridgeOperationType.UPDATE, "src/Main.kt", content = "updated\n",
                    base = CodeBridgeProtocol.baseToken("old\n"),
                ),
                op(CodeBridgeOperationType.RENAME, "src/Old.kt", target = "src/Renamed.kt"),
                op(CodeBridgeOperationType.DELETE, "src/Delete.kt"),
            )
            val plan = engine.plan(tx)
            assertTrue(plan.errors.toString(), plan.canApply)
            assertTrue(plan.requiresDestructiveApproval)
            engine.apply(tx, sensitiveApproved = false, destructiveApproved = true)
            assertEquals("new\n", File(root, "src/New.kt").readText())
            assertEquals("updated\n", File(root, "src/Main.kt").readText())
            assertEquals("rename me\n", File(root, "src/Renamed.kt").readText())
            assertFalse(File(root, "src/Delete.kt").exists())
            assertEquals("APPLIED", engine.history().first().state)

            engine.undoLatest()
            assertFalse(File(root, "src/New.kt").exists())
            assertEquals("old\n", File(root, "src/Main.kt").readText())
            assertEquals("rename me\n", File(root, "src/Old.kt").readText())
            assertEquals("delete me\n", File(root, "src/Delete.kt").readText())
            assertEquals("UNDONE", engine.history().first().state)
        }
    }

    @Test
    fun createOnExistingEmptyFileWritesWithoutReplaceApproval() {
        withTempProject { root, store ->
            File(root, "index.html").writeText("")
            val engine = CodeBridgeTransactionEngine(root, store, "project-1")
            val tx = transaction(
                op(CodeBridgeOperationType.CREATE, "index.html", content = "<h1>Hi</h1>\n"),
            )
            val plan = engine.plan(tx)
            assertTrue(plan.errors.toString(), plan.canApply)
            assertTrue(plan.operations.single().existedBefore)
            assertFalse(plan.operations.single().replacesExisting)
            assertFalse(plan.requiresReplaceApproval)
            engine.apply(tx, sensitiveApproved = false, destructiveApproved = false)
            assertEquals("<h1>Hi</h1>\n", File(root, "index.html").readText())
            engine.undoLatest()
            assertTrue(File(root, "index.html").exists())
            assertEquals("", File(root, "index.html").readText())
        }
    }

    @Test
    fun createOnExistingNonEmptyFileRequiresReplaceApprovalAndUndoRestores() {
        withTempProject { root, store ->
            File(root, "script.js").writeText("old();\n")
            val engine = CodeBridgeTransactionEngine(root, store, "project-1")
            val tx = transaction(
                op(CodeBridgeOperationType.CREATE, "script.js", content = "new();\n"),
            )
            val plan = engine.plan(tx)
            assertTrue(plan.errors.toString(), plan.canApply)
            assertTrue(plan.operations.single().replacesExisting)
            assertTrue(plan.requiresReplaceApproval)
            assertEquals("old();\n", plan.operations.single().oldContent)
            try {
                engine.apply(tx, sensitiveApproved = false, destructiveApproved = false)
                fail("replace without approval should fail")
            } catch (expected: CodeBridgeTransactionException) {
                assertTrue(expected.message.orEmpty().contains("explicit approval"))
            }
            assertEquals("old();\n", File(root, "script.js").readText())
            engine.apply(
                tx,
                sensitiveApproved = false,
                destructiveApproved = false,
                replaceApproved = true,
            )
            assertEquals("new();\n", File(root, "script.js").readText())
            assertTrue(engine.history().first().summary.contains("replace script.js"))
            engine.undoLatest()
            assertEquals("old();\n", File(root, "script.js").readText())
        }
    }

    @Test
    fun approvedReplaceOfMultipleExistingWebFilesAppliesAndUndoRestores() {
        withTempProject { root, store ->
            File(root, "index.html").writeText("old html\n")
            File(root, "style.css").writeText("old css\n")
            File(root, "script.js").writeText("old js\n")
            val engine = CodeBridgeTransactionEngine(root, store, "project-1")
            val tx = transaction(
                op(CodeBridgeOperationType.CREATE, "index.html", content = "new html\n"),
                op(CodeBridgeOperationType.CREATE, "style.css", content = "new css\n"),
                op(CodeBridgeOperationType.CREATE, "script.js", content = "new js\n"),
            )
            val plan = engine.plan(tx)
            assertTrue(plan.errors.toString(), plan.canApply)
            assertTrue(plan.requiresReplaceApproval)
            try {
                engine.apply(tx, sensitiveApproved = false, destructiveApproved = false)
                fail("replace without approval should fail")
            } catch (expected: CodeBridgeTransactionException) {
                assertTrue(expected.message.orEmpty().contains("explicit approval"))
            }
            assertEquals("old css\n", File(root, "style.css").readText())
            engine.apply(
                tx,
                sensitiveApproved = false,
                destructiveApproved = false,
                replaceApproved = true,
            )
            assertEquals("new html\n", File(root, "index.html").readText())
            assertEquals("new css\n", File(root, "style.css").readText())
            assertEquals("new js\n", File(root, "script.js").readText())
            engine.undoLatest()
            assertEquals("old html\n", File(root, "index.html").readText())
            assertEquals("old css\n", File(root, "style.css").readText())
            assertEquals("old js\n", File(root, "script.js").readText())
        }
    }

    @Test
    fun duplicateAndStaleBaseAreBlocked() {
        withTempProject { root, store ->
            File(root, "a.txt").writeText("one\n")
            val engine = CodeBridgeTransactionEngine(root, store, "project-1")
            val stale = transaction(
                op(
                    CodeBridgeOperationType.UPDATE, "a.txt", content = "two\n",
                    base = CodeBridgeProtocol.baseToken("different\n"),
                ),
            )
            assertFalse(engine.plan(stale).canApply)

            val tx = transaction(op(CodeBridgeOperationType.CREATE, "b.txt", content = "b\n"))
            engine.apply(tx, sensitiveApproved = false, destructiveApproved = false)
            val duplicatePlan = engine.plan(tx)
            assertEquals("APPLIED", duplicatePlan.duplicateState)
            try {
                engine.apply(tx, sensitiveApproved = false, destructiveApproved = false)
                fail("duplicate apply should fail")
            } catch (expected: CodeBridgeTransactionException) {
                assertTrue(expected.message.orEmpty().contains("already"))
            }
        }
    }

    @Test
    fun symlinkEscapeIsBlocked() {
        withTempProject { root, store ->
            val outside = Files.createTempDirectory("codebridge-outside").toFile()
            try {
                Files.createSymbolicLink(File(root, "linked").toPath(), outside.toPath())
                val engine = CodeBridgeTransactionEngine(root, store, "project-1")
                val plan = engine.plan(
                    transaction(op(CodeBridgeOperationType.CREATE, "linked/evil.txt", content = "x")),
                )
                assertFalse(plan.canApply)
                assertFalse(File(outside, "evil.txt").exists())
            } finally {
                outside.deleteRecursively()
            }
        }
    }

    @Test
    fun rollbackRestoresEarlierOperationsOnFailure() {
        withTempProject { root, store ->
            File(root, "a.txt").writeText("before\n")
            val engine = CodeBridgeTransactionEngine(root, store, "project-1") { index ->
                if (index == 1) error("injected apply failure")
            }
            val tx = transaction(
                op(CodeBridgeOperationType.UPDATE, "a.txt", content = "after\n"),
                op(CodeBridgeOperationType.CREATE, "blocked/b.txt", content = "b\n"),
            )
            assertTrue(engine.plan(tx).canApply)
            try {
                engine.apply(tx, sensitiveApproved = false, destructiveApproved = false)
                fail("apply should fail")
            } catch (expected: CodeBridgeTransactionException) {
                assertTrue(expected.message.orEmpty().contains("rolled back"))
            }
            assertEquals("before\n", File(root, "a.txt").readText())
            assertEquals("ROLLED_BACK", engine.history().first().state)
        }
    }

    @Test
    fun contextExcludesSecretsAndBuildOutput() {
        withTempProject { root, _ ->
            File(root, "src").mkdirs()
            File(root, "src/Main.kt").writeText("fun main() = Unit\n")
            File(root, ".env").writeText("SECRET=hidden\n")
            File(root, "build").mkdirs()
            File(root, "build/generated.txt").writeText("generated\n")
            File(root, "release.keystore").writeBytes(byteArrayOf(1, 2, 3))
            val context = CodeBridgeContextBuilder.build("Demo", root, "abcd1234")
            assertTrue(context.contains("src/Main.kt"))
            assertTrue(context.contains("nonce=\"abcd1234\""))
            assertFalse(context.contains("SECRET=hidden"))
            assertFalse(context.contains("build/generated.txt"))
            assertFalse(context.contains("release.keystore"))
            val longContent = "x".repeat(4_000) + "\n"
            File(root, "README.md").writeText(longContent)
            val longContext = CodeBridgeContextBuilder.build("Demo", root, "abcd1234")
            assertTrue(longContext.contains("base=\"${CodeBridgeProtocol.baseToken(longContent)}\""))
        }
    }

    @Test
    fun parserPayloadPlansAgainstWorkspace() {
        withTempProject { root, store ->
            val payload = """
                Here is the change:
                <<<CB1:BEGIN nonce="test1234" tx="test1234-1">>>
                <<<CB1:FILE op="create" path="codebridge-test.txt">>>
                Hello from CodeBridge
                <<<CB1:END_FILE nonce="test1234">>>
                <<<CB1:END nonce="test1234" ops="1">>>
            """.trimIndent()
            val parsed = CodeBridgeParser.parse(payload)
            assertTrue(parsed is CodeBridgeParseResult.Success)
            val tx = (parsed as CodeBridgeParseResult.Success).transaction
            val engine = CodeBridgeTransactionEngine(root, store, "project-1")
            assertTrue(engine.plan(tx).canApply)
        }
    }

    private fun op(
        type: CodeBridgeOperationType,
        path: String,
        target: String? = null,
        content: String? = null,
        base: String? = null,
    ) = CodeBridgeOperation(type, path, targetPath = target, content = content, baseToken = base)

    private fun transaction(vararg operations: CodeBridgeOperation) = CodeBridgeTransaction(
        nonce = "test1234",
        transactionId = "test1234-${operations.size}-${operations.joinToString { it.path }.hashCode()}",
        operations = operations.toList(),
        rawText = "test",
    )

    private fun withTempProject(block: (root: File, store: File) -> Unit) {
        val root = Files.createTempDirectory("codebridge-root").toFile()
        val store = Files.createTempDirectory("codebridge-store").toFile()
        try {
            block(root, store)
        } finally {
            root.deleteRecursively()
            store.deleteRecursively()
        }
    }
}
