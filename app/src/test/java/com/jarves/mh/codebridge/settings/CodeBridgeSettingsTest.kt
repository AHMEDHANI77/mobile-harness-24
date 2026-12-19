package com.jarves.mh.codebridge.settings

import com.jarves.mh.codebridge.changes.CodeBridgeTrustLevel
import com.jarves.mh.codebridge.changes.CodeBridgeTrustPolicy
import com.jarves.mh.codebridge.protocol.CodeBridgeOperation
import com.jarves.mh.codebridge.protocol.CodeBridgeOperationType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeBridgeSettingsTest {
    @Test
    fun patternsMatchPathsExtensionsAndDirectories() {
        assertTrue(matchesCodeBridgePattern("docs/private/note.txt", "docs/private/**"))
        assertTrue(matchesCodeBridgePattern("src/generated/Model.kt", "*.kt"))
        assertTrue(matchesCodeBridgePattern("config/local.json", "config"))
        assertFalse(matchesCodeBridgePattern("src/Main.kt", "docs/**"))
    }

    @Test
    fun userPatternsAffectTrustPolicy() {
        val settings = CodeBridgeSettings(
            protectedPatterns = listOf("protected/**"),
            sensitivePatterns = listOf("*.rules"),
        )
        val blocked = CodeBridgeTrustPolicy.classify(
            CodeBridgeOperation(
                CodeBridgeOperationType.UPDATE,
                "protected/file.txt",
                content = "x",
            ),
            settings,
        )
        val sensitive = CodeBridgeTrustPolicy.classify(
            CodeBridgeOperation(
                CodeBridgeOperationType.UPDATE,
                "app.rules",
                content = "x",
            ),
            settings,
        )
        assertEquals(CodeBridgeTrustLevel.BLOCKED, blocked.level)
        assertEquals(CodeBridgeTrustLevel.SENSITIVE, sensitive.level)
    }

    @Test
    fun urlsAreNormalizedAndCredentialsRejected() {
        assertEquals("https://chatgpt.com/", normalizeWebUrl("chatgpt.com/"))
        assertEquals(null, normalizeWebUrl("https://user:pass@example.com/"))
        assertEquals("https://claude.ai", originOf("https://claude.ai/chat/abc"))
    }
}
