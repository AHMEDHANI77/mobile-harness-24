package com.jarves.mh.runtime

import org.json.JSONArray
import java.io.File

data class GitHubActionsRun(
    val id: Long,
    val status: String,
    val conclusion: String?,
    val workflowName: String,
    val branch: String,
    val headSha: String,
    val url: String,
    val createdAt: String,
) {
    val isRunning: Boolean get() = status in setOf("queued", "in_progress", "waiting", "requested", "pending")
    val isSuccess: Boolean get() = status == "completed" && conclusion == "success"
    val isFailure: Boolean get() = status == "completed" && conclusion !in setOf("success", "skipped", "neutral")
}

internal fun parseGitHubRemote(remote: String?): String? {
    val value = remote?.trim().orEmpty()
    val patterns = listOf(
        Regex("""^https://github\.com/([^/]+)/([^/]+?)(?:\.git)?/?$"""),
        Regex("""^git@github\.com:([^/]+)/([^/]+?)(?:\.git)?$"""),
        Regex("""^ssh://git@github\.com/([^/]+)/([^/]+?)(?:\.git)?/?$"""),
    )
    return patterns.firstNotNullOfOrNull { pattern ->
        pattern.matchEntire(value)?.let { "${it.groupValues[1]}/${it.groupValues[2]}" }
    }
}

internal fun parseGitHubActionsRun(json: String): GitHubActionsRun? {
    val array = runCatching { JSONArray(json) }.getOrNull() ?: return null
    if (array.length() == 0) return null
    val item = array.optJSONObject(0) ?: return null
    val id = item.optLong("databaseId", 0L)
    if (id <= 0L) return null
    return GitHubActionsRun(
        id = id,
        status = item.optString("status"),
        conclusion = item.optString("conclusion").takeIf(String::isNotBlank),
        workflowName = item.optString("workflowName", "Android CI"),
        branch = item.optString("headBranch"),
        headSha = item.optString("headSha"),
        url = item.optString("url"),
        createdAt = item.optString("createdAt"),
    )
}

internal fun githubAuthHasWorkflowScope(statusOutput: String): Boolean? {
    val scopesLine = statusOutput.lineSequence().firstOrNull { "Token scopes" in it } ?: return null
    return Regex("""\bworkflow\b""").containsMatchIn(scopesLine)
}

internal fun androidActionsWorkflow(workingDirectory: String = "."): String {
    val dir = workingDirectory.trim('/').ifBlank { "." }
    val defaults = if (dir == ".") "" else """
    defaults:
      run:
        working-directory: $dir
""".trimEnd()
    val artifactPath = if (dir == ".") {
        "app/build/outputs/apk/debug/*.apk"
    } else {
        "$dir/app/build/outputs/apk/debug/*.apk"
    }
    return """
        name: Android CI

        on:
          push:
            branches: [ main, master ]
          pull_request:
            branches: [ main, master ]
          workflow_dispatch:
$defaults
        jobs:
          build:
            runs-on: ubuntu-latest
            steps:
              - uses: actions/checkout@v4
              - uses: actions/setup-java@v4
                with:
                  distribution: temurin
                  java-version: '17'
              - uses: gradle/actions/setup-gradle@v4
                with:
                  gradle-version: '8.14.3'
              - name: Build debug APK
                shell: bash
                run: |
                  if [ -x ./gradlew ]; then
                    ./gradlew assembleDebug --stacktrace
                  else
                    gradle assembleDebug --stacktrace
                  fi
              - name: Upload APK
                uses: actions/upload-artifact@v4
                with:
                  name: app-debug
                  path: $artifactPath
                  if-no-files-found: error
    """.trimIndent() + "\n"
}

internal val ANDROID_GITIGNORE_ENTRIES = listOf(
    ".gradle/",
    "build/",
    "app/build/",
    "local.properties",
    ".idea/",
    "*.iml",
    ".kotlin/",
    ".mobile-harness-actions/",
    // A stray Android stack backup in a project must never be synced:
    // GitHub rejects files over 100 MB and the backup is about 584 MB.
    "android-stack-backup.tar.gz",
    "*.tar.gz",
)

internal fun mergeAndroidGitignore(existing: String): String {
    val present = existing.lineSequence().map(String::trim).toSet()
    val missing = ANDROID_GITIGNORE_ENTRIES.filterNot { it in present }
    if (missing.isEmpty()) return existing
    val prefix = existing.trimEnd()
    return buildString {
        if (prefix.isNotEmpty()) append(prefix).append("\n\n")
        append("# Mobile Harness Android defaults\n")
        missing.forEach { append(it).append('\n') }
    }
}

/** Writes workflow + .gitignore without overwriting an existing workflow. Returns a short result key. */
internal fun installAndroidGitHubFiles(projectRoot: File, androidWorkingDirectory: String = "."): String {
    val workflow = File(projectRoot, ".github/workflows/android.yml")
    val workflowExisted = workflow.isFile
    if (!workflowExisted) {
        workflow.parentFile?.mkdirs()
        workflow.writeText(androidActionsWorkflow(androidWorkingDirectory))
    }
    val gitignore = File(projectRoot, ".gitignore")
    val merged = mergeAndroidGitignore(if (gitignore.isFile) gitignore.readText() else "")
    if (!gitignore.isFile || gitignore.readText() != merged) gitignore.writeText(merged)
    return if (workflowExisted) "workflow-exists" else "workflow-added"
}

internal fun readGitOriginAndBranch(projectRoot: File): Pair<String?, String?> {
    val gitDir = File(projectRoot, ".git")
    val config = when {
        gitDir.isDirectory -> File(gitDir, "config")
        gitDir.isFile -> {
            val pointer = gitDir.readText().trim().removePrefix("gitdir:").trim()
            val resolved = if (File(pointer).isAbsolute) File(pointer) else File(projectRoot, pointer)
            File(resolved, "config")
        }
        else -> return null to null
    }
    var origin: String? = null
    if (config.isFile) {
        var inOrigin = false
        config.readLines().forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("[")) {
                inOrigin = line.equals("[remote \"origin\"]", ignoreCase = true)
            } else if (inOrigin && line.startsWith("url", ignoreCase = true)) {
                origin = line.substringAfter('=', "").trim().takeIf(String::isNotBlank)
            }
        }
    }
    val headFile = when {
        gitDir.isDirectory -> File(gitDir, "HEAD")
        gitDir.isFile -> {
            val pointer = gitDir.readText().trim().removePrefix("gitdir:").trim()
            val resolved = if (File(pointer).isAbsolute) File(pointer) else File(projectRoot, pointer)
            File(resolved, "HEAD")
        }
        else -> null
    }
    val branch = headFile?.takeIf(File::isFile)?.readText()?.trim()
        ?.removePrefix("ref: refs/heads/")?.takeIf { !it.startsWith("ref:") && it.isNotBlank() }
    return origin to branch
}

internal fun isValidGitHubRepoName(name: String): Boolean =
    name.length in 1..100 && Regex("""[A-Za-z0-9._-]+""").matches(name) && name !in setOf(".", "..")
