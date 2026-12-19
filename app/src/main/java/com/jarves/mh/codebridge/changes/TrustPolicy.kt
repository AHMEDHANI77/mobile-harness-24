package com.jarves.mh.codebridge.changes

import com.jarves.mh.codebridge.protocol.CodeBridgeOperation
import com.jarves.mh.codebridge.protocol.CodeBridgeOperationType
import com.jarves.mh.codebridge.protocol.PathSafety
import com.jarves.mh.codebridge.settings.CodeBridgeSettings
import com.jarves.mh.codebridge.settings.matchesCodeBridgePattern

enum class CodeBridgeTrustLevel {
    STANDARD,
    SENSITIVE,
    DESTRUCTIVE,
    BLOCKED,
}

data class CodeBridgeTrustAssessment(
    val level: CodeBridgeTrustLevel,
    val reasons: List<String> = emptyList(),
    val sensitiveApprovalRequired: Boolean = level == CodeBridgeTrustLevel.SENSITIVE,
) {
    val requiresSensitiveApproval: Boolean get() = sensitiveApprovalRequired
    val requiresDestructiveApproval: Boolean get() = level == CodeBridgeTrustLevel.DESTRUCTIVE
}

/**
 * Conservative MVP trust policy. Preview is always required; this policy only
 * decides which extra explicit approvals the preview must collect.
 */
object CodeBridgeTrustPolicy {
    fun classify(
        operation: CodeBridgeOperation,
        settings: CodeBridgeSettings = CodeBridgeSettings(),
    ): CodeBridgeTrustAssessment {
        val paths = listOfNotNull(operation.path, operation.targetPath)
        val pathIssues = paths.mapNotNull { path ->
            (PathSafety.validate(path) as? PathSafety.Result.Invalid)?.reason
                ?: "Protected path is blocked.".takeIf { PathSafety.isProtectedPath(path) }
                ?: "User-protected path is blocked.".takeIf {
                    settings.protectedPatterns.any { pattern ->
                        matchesCodeBridgePattern(path, pattern)
                    }
                }
        }
        if (pathIssues.isNotEmpty()) {
            return CodeBridgeTrustAssessment(
                CodeBridgeTrustLevel.BLOCKED,
                pathIssues.distinct(),
            )
        }
        if (operation.type == CodeBridgeOperationType.DELETE ||
            operation.type == CodeBridgeOperationType.RENAME
        ) {
            val sensitiveReasons = paths.flatMap { sensitiveReasons(it, settings) }.distinct()
            return CodeBridgeTrustAssessment(
                CodeBridgeTrustLevel.DESTRUCTIVE,
                listOf(
                    if (operation.type == CodeBridgeOperationType.DELETE) {
                        "Delete operations always require separate approval."
                    } else {
                        "Rename operations always require separate approval."
                    },
                ) + sensitiveReasons,
                sensitiveApprovalRequired = sensitiveReasons.isNotEmpty(),
            )
        }
        val reasons = paths.flatMap { sensitiveReasons(it, settings) }.distinct()
        return if (reasons.isEmpty()) {
            CodeBridgeTrustAssessment(CodeBridgeTrustLevel.STANDARD)
        } else {
            CodeBridgeTrustAssessment(CodeBridgeTrustLevel.SENSITIVE, reasons)
        }
    }

    private fun sensitiveReasons(
        path: String,
        settings: CodeBridgeSettings = CodeBridgeSettings(),
    ): List<String> {
        val lower = path.lowercase()
        val segments = lower.split('/')
        val name = segments.last()
        val reasons = mutableListOf<String>()
        if (settings.sensitivePatterns.any { matchesCodeBridgePattern(path, it) }) {
            reasons += "User-configured sensitive path."
        }
        when {
            name == "androidmanifest.xml" -> reasons += "Android manifest changes can alter permissions and components."
            lower.startsWith(".github/workflows/") -> reasons += "GitHub Actions workflow changes can run code in CI."
            name in setOf(
                "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts",
                "gradle.properties", "libs.versions.toml", "pom.xml", "package.json",
                "package-lock.json", "yarn.lock", "pnpm-lock.yaml", "cargo.toml", "cargo.lock",
                "pubspec.yaml", "pubspec.lock", "dockerfile", "docker-compose.yml",
                "docker-compose.yaml", "makefile", "cmakelists.txt",
            ) -> reasons += "Build or project configuration can change how code is built or executed."
            segments.any { it in setOf("buildsrc", "gradle") } ->
                reasons += "Build-logic changes can change how code is built or executed."
            segments.any { it in setOf("migrations", "migration", "schema", "schemas") } ||
                name.endsWith(".sql") ->
                reasons += "Database schema or migration changes need explicit review."
            name.substringAfterLast('.', "") in setOf("sh", "bash", "zsh", "bat", "cmd", "ps1") ->
                reasons += "Shell scripts are never executed by CodeBridge and need explicit review."
            name.substringAfterLast('.', "") in setOf("properties", "toml", "yaml", "yml") ->
                reasons += "Configuration files need explicit review."
            name in setOf(".gitignore", ".gitattributes", ".editorconfig") ->
                reasons += "Repository configuration needs explicit review."
        }
        return reasons
    }
}
