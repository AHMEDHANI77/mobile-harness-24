package com.jarves.mh.codebridge.changes

import com.jarves.mh.codebridge.protocol.CodeBridgeProtocol
import com.jarves.mh.codebridge.settings.matchesCodeBridgePattern
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files

/** Builds a short, copyable project context. It never sends anything anywhere. */
object CodeBridgeContextBuilder {
    private const val MAX_CHARS = 12_000
    private const val MAX_TREE_ENTRIES = 300
    private const val MAX_DEPTH = 6
    private const val MAX_INCLUDED_FILE_CHARS = 3_000
    private const val MAX_INCLUDED_FILES = 5

    private val excludedDirectories = setOf(
        ".git", ".gradle", ".idea", "build", "node_modules", ".next", "dist", "out",
        "target", ".cxx", ".externalNativeBuild", "__pycache__", ".venv", "venv",
    )
    private val binaryExtensions = setOf(
        "apk", "aab", "jar", "aar", "so", "dll", "dylib", "exe", "bin", "class",
        "png", "jpg", "jpeg", "gif", "webp", "ico", "mp3", "mp4", "mov", "zip",
        "tar", "gz", "xz", "zst", "pdf", "keystore", "jks", "p12", "pfx",
    )

    fun build(
        projectName: String,
        projectRoot: File,
        nonce: String,
        maxChars: Int = MAX_CHARS,
        excludedPatterns: List<String> = emptyList(),
        contextVersion: String? = null,
    ): String {
        val root = projectRoot.canonicalFile
        val entries = mutableListOf<String>()
        collect(root, root, 0, entries, excludedPatterns)
        val included = includedFiles(root, entries)
        val builder = StringBuilder()
        builder.appendLine("You are helping edit the project \"$projectName\" in Mobile Harness.")
        builder.appendLine("Return file changes ONLY as one CodeBridge CB1 transaction using nonce \"$nonce\".")
        builder.appendLine("Do not include terminal commands. Create/update bodies are full file contents.")
        builder.appendLine("For update operations, copy the shown base token when one is provided.")
        if (!contextVersion.isNullOrBlank()) {
            builder.appendLine("Project context version: $contextVersion")
        }
        builder.appendLine()
        builder.appendLine("Protocol example:")
        builder.appendLine("<<<CB1:BEGIN nonce=\"$nonce\" tx=\"$nonce-1\">>>")
        builder.appendLine("<<<CB1:FILE op=\"create\" path=\"src/example.txt\">>>")
        builder.appendLine("full file content")
        builder.appendLine("<<<CB1:END_FILE nonce=\"$nonce\">>>")
        builder.appendLine("<<<CB1:END nonce=\"$nonce\" ops=\"1\">>>")
        builder.appendLine()
        builder.appendLine("Project tree (secrets, build output, caches and large binaries excluded):")
        entries.take(MAX_TREE_ENTRIES).forEach { builder.appendLine(it) }
        if (entries.size > MAX_TREE_ENTRIES) {
            builder.appendLine("… tree truncated at $MAX_TREE_ENTRIES entries")
        }
        if (included.isNotEmpty()) {
            builder.appendLine()
            builder.appendLine("Selected file contents:")
            included.forEach { (path, content, base) ->
                builder.appendLine()
                builder.appendLine("--- $path (base=\"$base\") ---")
                builder.appendLine(content.take(MAX_INCLUDED_FILE_CHARS))
                if (content.length > MAX_INCLUDED_FILE_CHARS) builder.appendLine("… file truncated in context")
            }
        }
        val text = builder.toString()
        val limit = maxChars.coerceIn(2_000, 60_000)
        return if (text.length <= limit) text else text.take(limit) + "\n… context truncated\n"
    }

    private fun collect(
        root: File,
        directory: File,
        depth: Int,
        entries: MutableList<String>,
        excludedPatterns: List<String>,
    ) {
        if (depth > MAX_DEPTH || entries.size >= MAX_TREE_ENTRIES) return
        val children = directory.listFiles().orEmpty()
            .filterNot { Files.isSymbolicLink(it.toPath()) }
            .filterNot { it.isDirectory && it.name.lowercase() in excludedDirectories }
            .filterNot { it.isFile && isExcludedFile(it) }
            .filterNot { child ->
                val relative = child.relativeTo(root).invariantSeparatorsPath
                excludedPatterns.any { matchesCodeBridgePattern(relative, it) }
            }
            .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
        children.forEach { child ->
            if (entries.size >= MAX_TREE_ENTRIES) return
            val relative = child.relativeTo(root).invariantSeparatorsPath
            entries += if (child.isDirectory) "$relative/" else relative
            if (child.isDirectory) collect(root, child, depth + 1, entries, excludedPatterns)
        }
    }

    private fun includedFiles(root: File, entries: List<String>): List<Triple<String, String, String>> {
        val priorityNames = listOf(
            "readme.md", "build.gradle.kts", "build.gradle", "settings.gradle.kts",
            "settings.gradle", "package.json", "cargo.toml", "pubspec.yaml",
            "androidmanifest.xml", "mainactivity.kt", "main.kt", "main.py", "index.html",
        )
        val candidates = entries
            .filterNot { it.endsWith('/') }
            .sortedWith(
                compareBy<String> { path ->
                    val index = priorityNames.indexOf(path.substringAfterLast('/').lowercase())
                    if (index < 0) Int.MAX_VALUE else index
                }.thenBy { it.count { ch -> ch == '/' } }.thenBy { it.length },
            )
        val result = mutableListOf<Triple<String, String, String>>()
        var used = 0
        for (path in candidates) {
            if (result.size >= MAX_INCLUDED_FILES || used >= 8_000) break
            val file = File(root, path)
            if (!file.isFile || file.length() > 64 * 1024 || isExcludedFile(file)) continue
            val content = decodeUtf8(file.readBytes()) ?: continue
            if (looksSecret(content)) continue
            val clipped = content.take(MAX_INCLUDED_FILE_CHARS)
            result += Triple(path, clipped, CodeBridgeProtocol.baseToken(content))
            used += clipped.length
        }
        return result
    }

    private fun isExcludedFile(file: File): Boolean {
        val name = file.name.lowercase()
        val extension = name.substringAfterLast('.', "")
        return extension in binaryExtensions ||
            name == ".env" || name.startsWith(".env.") ||
            name == "local.properties" ||
            name.contains("secret") || name.contains("credential") ||
            name.startsWith("id_rsa") || name.startsWith("id_ed25519") ||
            extension in setOf("pem", "key", "p8", "ppk") ||
            file.length() > 2L * 1024L * 1024L
    }

    private fun looksSecret(content: String): Boolean {
        val lower = content.lowercase()
        return listOf(
            "-----begin private key-----",
            "api_key=", "apikey=", "secret=", "password=", "passwd=",
            "aws_secret_access_key", "github_pat_", "ghp_", "sk-",
        ).any { it in lower }
    }

    private fun decodeUtf8(bytes: ByteArray): String? {
        if (bytes.any { it == 0.toByte() }) return null
        return runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        }.getOrNull()
    }
}
