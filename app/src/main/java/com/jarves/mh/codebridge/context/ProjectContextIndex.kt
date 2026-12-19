package com.jarves.mh.codebridge.context

import com.jarves.mh.codebridge.changes.CodeBridgeContextBuilder
import com.jarves.mh.codebridge.settings.CodeBridgeSettings
import com.jarves.mh.codebridge.settings.matchesCodeBridgePattern
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

data class ProjectIndexEntry(
    val path: String,
    val size: Long,
    val modifiedMillis: Long,
    val contentHash: String,
)

data class ProjectContextSnapshot(
    val version: String,
    val entries: List<ProjectIndexEntry>,
    val changedSincePrevious: Int,
    val contextText: String,
)

data class ContextDeliveryKey(
    val projectId: String,
    val origin: String,
    val conversationId: String,
    val contextVersion: String,
    val protocolVersion: String = "CB1",
) {
    fun stableId(): String = listOf(
        projectId,
        origin,
        conversationId,
        contextVersion,
        protocolVersion,
    ).joinToString("\u001f") { "${it.length}:$it" }
}

class ContextDeliveryLedger(private val storeRoot: File, private val projectId: String) {
    private val file: File
        get() = File(storeRoot, "codebridge/${safe(projectId)}/context-deliveries.tsv")

    @Synchronized
    fun wasDelivered(key: ContextDeliveryKey): Boolean =
        readIds().contains(sha256(key.stableId()))

    @Synchronized
    fun markDelivered(key: ContextDeliveryKey) {
        val id = sha256(key.stableId())
        if (wasDelivered(key)) return
        file.parentFile?.mkdirs()
        file.appendText("$id\t${System.currentTimeMillis()}\n", Charsets.UTF_8)
    }

    private fun readIds(): Set<String> {
        if (!file.isFile) return emptySet()
        return file.readLines(Charsets.UTF_8)
            .mapNotNull { it.substringBefore('\t').takeIf(String::isNotBlank) }
            .toSet()
    }

    private fun safe(value: String): String =
        value.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(100).ifBlank { "project" }
}

/**
 * Lightweight reconciling index. It scans metadata and hashes small text
 * files when CodeBridge opens or before context delivery; it does not run a
 * background daemon or upload anything by itself.
 */
class ProjectContextIndex(
    private val projectRoot: File,
    private val storeRoot: File,
    private val projectId: String,
) {
    fun snapshot(
        projectName: String,
        nonce: String,
        settings: CodeBridgeSettings,
    ): ProjectContextSnapshot {
        val root = projectRoot.canonicalFile
        val previous = readPrevious()
        val entries = scan(root, settings)
        val previousByPath = previous.associateBy { it.path }
        val currentByPath = entries.associateBy { it.path }
        val changed = (previousByPath.keys + currentByPath.keys).count { path ->
            previousByPath[path] != currentByPath[path]
        }
        val version = versionOf(entries)
        writeIndex(entries, version)
        val context = CodeBridgeContextBuilder.build(
            projectName = projectName,
            projectRoot = root,
            nonce = nonce,
            maxChars = settings.maxContextChars,
            excludedPatterns = settings.excludedPatterns,
            contextVersion = version,
        )
        return ProjectContextSnapshot(version, entries, changed, context)
    }

    private fun scan(root: File, settings: CodeBridgeSettings): List<ProjectIndexEntry> {
        if (!root.isDirectory) return emptyList()
        val result = mutableListOf<ProjectIndexEntry>()
        fun visit(directory: File, depth: Int) {
            if (depth > MAX_DEPTH || result.size >= MAX_ENTRIES) return
            val children = directory.listFiles().orEmpty()
                .filterNot { Files.isSymbolicLink(it.toPath()) }
                .sortedBy { it.name.lowercase() }
            for (child in children) {
                if (result.size >= MAX_ENTRIES) return
                val relative = child.relativeTo(root).invariantSeparatorsPath
                if (settings.excludedPatterns.any { matchesCodeBridgePattern(relative, it) }) continue
                if (child.isDirectory) {
                    if (child.name.lowercase() !in EXCLUDED_DIRECTORIES) visit(child, depth + 1)
                } else if (child.isFile && !isExcludedFile(child)) {
                    result += ProjectIndexEntry(
                        path = relative,
                        size = child.length(),
                        modifiedMillis = child.lastModified(),
                        contentHash = if (child.length() <= MAX_HASH_BYTES) {
                            sha256(child.readBytes())
                        } else {
                            "large:${child.length()}:${child.lastModified()}"
                        },
                    )
                }
            }
        }
        visit(root, 0)
        return result.sortedBy { it.path }
    }

    private fun indexFile(): File =
        File(storeRoot, "codebridge/${safe(projectId)}/project-index.tsv")

    private fun readPrevious(): List<ProjectIndexEntry> {
        val file = indexFile()
        if (!file.isFile) return emptyList()
        return file.readLines(Charsets.UTF_8).drop(1).mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 4) return@mapNotNull null
            ProjectIndexEntry(
                path = parts[0],
                size = parts[1].toLongOrNull() ?: return@mapNotNull null,
                modifiedMillis = parts[2].toLongOrNull() ?: return@mapNotNull null,
                contentHash = parts[3],
            )
        }
    }

    private fun writeIndex(entries: List<ProjectIndexEntry>, version: String) {
        val file = indexFile()
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(
            buildString {
                appendLine("# version=$version")
                entries.forEach {
                    appendLine("${it.path}\t${it.size}\t${it.modifiedMillis}\t${it.contentHash}")
                }
            },
            Charsets.UTF_8,
        )
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
    }

    private fun versionOf(entries: List<ProjectIndexEntry>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        entries.forEach { entry ->
            digest.update(entry.path.toByteArray(Charsets.UTF_8))
            digest.update(0)
            digest.update(entry.contentHash.toByteArray(Charsets.UTF_8))
            digest.update(0)
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }.take(16)
    }

    private fun isExcludedFile(file: File): Boolean {
        val name = file.name.lowercase()
        val extension = name.substringAfterLast('.', "")
        return extension in BINARY_EXTENSIONS ||
            name == ".env" || name.startsWith(".env.") ||
            name == "local.properties" ||
            name.contains("secret") || name.contains("credential") ||
            name.startsWith("id_rsa") || name.startsWith("id_ed25519") ||
            extension in setOf("pem", "key", "p8", "ppk") ||
            file.length() > 2L * 1024L * 1024L
    }

    private fun safe(value: String): String =
        value.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(100).ifBlank { "project" }

    companion object {
        private const val MAX_ENTRIES = 2_000
        private const val MAX_DEPTH = 10
        private const val MAX_HASH_BYTES = 512L * 1024L
        private val EXCLUDED_DIRECTORIES = setOf(
            ".git", ".gradle", ".idea", "build", "node_modules", ".next", "dist", "out",
            "target", ".cxx", ".externalNativeBuild", "__pycache__", ".venv", "venv",
        )
        private val BINARY_EXTENSIONS = setOf(
            "apk", "aab", "jar", "aar", "so", "dll", "dylib", "exe", "bin", "class",
            "png", "jpg", "jpeg", "gif", "webp", "ico", "mp3", "mp4", "mov", "zip",
            "tar", "gz", "xz", "zst", "pdf", "keystore", "jks", "p12", "pfx",
        )
    }
}

internal fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
    .digest(bytes)
    .joinToString("") { "%02x".format(it.toInt() and 0xff) }

internal fun sha256(text: String): String = sha256(text.toByteArray(Charsets.UTF_8))
