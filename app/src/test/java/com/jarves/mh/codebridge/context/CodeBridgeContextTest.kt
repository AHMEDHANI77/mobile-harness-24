package com.jarves.mh.codebridge.context

import com.jarves.mh.codebridge.settings.CodeBridgeSettings
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeBridgeContextTest {
    @Test
    fun indexExcludesSecretsAndTracksChanges() {
        val root = Files.createTempDirectory("codebridge-project").toFile()
        val store = Files.createTempDirectory("codebridge-store").toFile()
        try {
            File(root, "src").mkdirs()
            File(root, "src/Main.kt").writeText("fun main() = Unit\n")
            File(root, ".env").writeText("API_KEY=secret\n")
            File(root, "private-notes.txt").writeText("do not include\n")
            val index = ProjectContextIndex(root, store, "project-1")
            val settings = CodeBridgeSettings(excludedPatterns = listOf("private-*.txt"))
            val first = index.snapshot("Demo", "nonce123", settings)
            assertTrue(first.contextText.contains("src/Main.kt"))
            assertFalse(first.contextText.contains("API_KEY"))
            assertFalse(first.contextText.contains("private-notes"))
            assertEquals(1, first.entries.size)

            File(root, "src/Main.kt").writeText("fun main() { println(1) }\n")
            val second = index.snapshot("Demo", "nonce123", settings)
            assertTrue(first.version != second.version)
            assertEquals(1, second.changedSincePrevious)
        } finally {
            root.deleteRecursively()
            store.deleteRecursively()
        }
    }

    @Test
    fun deliveryLedgerPreventsDuplicateContextSends() {
        val store = Files.createTempDirectory("codebridge-ledger").toFile()
        try {
            val ledger = ContextDeliveryLedger(store, "project-1")
            val key = ContextDeliveryKey(
                projectId = "project-1",
                origin = "https://chat.deepseek.com",
                conversationId = "https://chat.deepseek.com/c/abc",
                contextVersion = "version1",
            )
            assertFalse(ledger.wasDelivered(key))
            ledger.markDelivered(key)
            assertTrue(ledger.wasDelivered(key))
            assertFalse(ledger.wasDelivered(key.copy(contextVersion = "version2")))
        } finally {
            store.deleteRecursively()
        }
    }
}
