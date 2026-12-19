package com.jarves.mh.codebridge.changes

import com.jarves.mh.codebridge.protocol.CodeBridgeOperation
import com.jarves.mh.codebridge.protocol.CodeBridgeOperationType
import com.jarves.mh.codebridge.protocol.CodeBridgeProtocol
import com.jarves.mh.codebridge.protocol.CodeBridgeTransaction
import com.jarves.mh.codebridge.settings.CodeBridgeSettings
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

data class CodeBridgePlannedOperation(
    val operation: CodeBridgeOperation,
    val trust: CodeBridgeTrustAssessment,
    val oldContent: String?,
    val newContent: String?,
    val diff: CodeBridgeDiff,
    val binary: Boolean = false,
    val existedBefore: Boolean = false,
    val replacesExisting: Boolean = false,
)

data class CodeBridgePlan(
    val transaction: CodeBridgeTransaction,
    val fingerprint: String,
    val operations: List<CodeBridgePlannedOperation>,
    val errors: List<String>,
    val duplicateState: String? = null,
) {
    val canApply: Boolean get() = errors.isEmpty()
    val requiresSensitiveApproval: Boolean
        get() = operations.any { it.trust.requiresSensitiveApproval }
    val requiresDestructiveApproval: Boolean
        get() = operations.any { it.trust.requiresDestructiveApproval }
    val requiresReplaceApproval: Boolean
        get() = operations.any { it.replacesExisting }
    val additions: Int get() = operations.sumOf { it.diff.additions }
    val deletions: Int get() = operations.sumOf { it.diff.deletions }
}

data class CodeBridgeHistoryEntry(
    val fingerprint: String,
    val state: String,
    val createdAtMillis: Long,
    val operationCount: Int,
    val summary: String,
)

data class CodeBridgeApplyResult(
    val fingerprint: String,
    val message: String,
)

class CodeBridgeTransactionException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

/**
 * Filesystem transaction engine for CodeBridge MVP.
 *
 * The project root is supplied by Mobile Harness, never by the AI response.
 * Journals and backups live outside the workspace under [storeRoot].
 */
class CodeBridgeTransactionEngine(
    private val projectRoot: File,
    private val storeRoot: File,
    private val projectId: String,
    private val settingsProvider: () -> CodeBridgeSettings = { CodeBridgeSettings() },
    private val applyFailureHook: ((Int) -> Unit)? = null,
) {
    private val root: File = projectRoot.canonicalFile

    fun plan(transaction: CodeBridgeTransaction): CodeBridgePlan {
        val fingerprint = CodeBridgeProtocol.fingerprint(transaction, projectId)
        val errors = mutableListOf<String>()
        if (!root.isDirectory) errors += "Project workspace does not exist."
        val planned = transaction.operations.map { operation ->
            val trust = CodeBridgeTrustPolicy.classify(operation, settingsProvider())
            if (trust.level == CodeBridgeTrustLevel.BLOCKED) {
                errors += "${operation.path}: ${trust.reasons.joinToString(" ")}"
            }
            planOperation(operation, trust, errors)
        }
        val duplicateState = readJournal(fingerprint)?.state
            ?.takeIf { it == STATE_APPLIED || it == STATE_UNDONE }
        return CodeBridgePlan(transaction, fingerprint, planned, errors.distinct(), duplicateState)
    }

    fun apply(
        transaction: CodeBridgeTransaction,
        sensitiveApproved: Boolean,
        destructiveApproved: Boolean,
        replaceApproved: Boolean = false,
        allowReapply: Boolean = false,
    ): CodeBridgeApplyResult {
        val plan = plan(transaction)
        if (!plan.canApply) {
            throw CodeBridgeTransactionException(plan.errors.joinToString("\n"))
        }
        if (plan.duplicateState != null && !allowReapply) {
            throw CodeBridgeTransactionException(
                "This CodeBridge transaction was already ${plan.duplicateState.lowercase()}. " +
                    "Use explicit reapply only after reviewing the preview again.",
            )
        }

        if (plan.requiresSensitiveApproval && !sensitiveApproved) {
            throw CodeBridgeTransactionException("Sensitive changes require explicit approval.")
        }
        if (plan.requiresDestructiveApproval && !destructiveApproved) {
            throw CodeBridgeTransactionException("Delete/rename changes require separate explicit approval.")
        }
        if (plan.requiresReplaceApproval && !replaceApproved) {
            throw CodeBridgeTransactionException("Replacing an existing non-empty file requires explicit approval.")
        }
        val journalDir = journalDir(plan.fingerprint)
        val backupDir = File(journalDir, "backups")
        val createdDirectories = mutableListOf<String>()
        val records = mutableListOf<JournalOperation>()
        try {
            if (journalDir.exists() && !allowReapply) {
                throw CodeBridgeTransactionException("A journal already exists for this transaction.")
            }
            if (journalDir.exists()) {
                // Explicit reapply keeps the old journal as an archived sibling.
                val archive = File(journalDir.parentFile, "${plan.fingerprint}.archived-${System.currentTimeMillis()}")
                check(journalDir.renameTo(archive)) { "Could not archive the previous CodeBridge journal." }
            }
            check(backupDir.mkdirs() || backupDir.isDirectory) { "Could not create CodeBridge backup folder." }
            transaction.operations.forEachIndexed { index, operation ->
                val source = resolve(operation.path)
                val existed = source.exists()
                val backupName = if (existed) {
                    val name = "$index.bin"
                    source.inputStream().buffered().use { input ->
                        File(backupDir, name).outputStream().buffered().use(input::copyTo)
                    }
                    name
                } else {
                    null
                }
                records += JournalOperation(
                    type = operation.type,
                    path = operation.path,
                    targetPath = operation.targetPath,
                    existedBefore = existed,
                    backupName = backupName,
                    executableBefore = existed && source.canExecute(),
                    newContentSha256 = operation.content?.let { sha256(it.toByteArray(Charsets.UTF_8)) },
                )
            }
            writeJournal(
                Journal(
                    fingerprint = plan.fingerprint,
                    state = STATE_PREPARED,
                    createdAtMillis = System.currentTimeMillis(),
                    operations = records,
                    createdDirectories = createdDirectories,
                ),
            )

            transaction.operations.forEachIndexed { index, operation ->
                applyFailureHook?.invoke(index)
                when (operation.type) {
                    CodeBridgeOperationType.CREATE,
                    CodeBridgeOperationType.UPDATE -> {
                        val target = resolve(operation.path)
                        ensureParentDirectories(target, createdDirectories)
                        writeAtomically(target, operation.content.orEmpty().toByteArray(Charsets.UTF_8))
                        val record = records.first { it.path == operation.path && it.type == operation.type }
                        if (record.executableBefore) target.setExecutable(true, false)
                    }
                    CodeBridgeOperationType.DELETE -> {
                        val target = resolve(operation.path)
                        check(target.delete()) { "Could not delete ${operation.path}." }
                    }
                    CodeBridgeOperationType.RENAME -> {
                        val source = resolve(operation.path)
                        val target = resolve(checkNotNull(operation.targetPath))
                        ensureParentDirectories(target, createdDirectories)
                        moveFile(source, target)
                    }
                }
                // Persist directories created so far for crash/rollback recovery.
                writeJournal(
                    Journal(
                        fingerprint = plan.fingerprint,
                        state = STATE_PREPARED,
                        createdAtMillis = readJournal(plan.fingerprint)?.createdAtMillis
                            ?: System.currentTimeMillis(),
                        operations = records,
                        createdDirectories = createdDirectories.distinct(),
                    ),
                )
            }
            val prepared = checkNotNull(readJournal(plan.fingerprint))
            writeJournal(prepared.copy(state = STATE_APPLIED, createdDirectories = createdDirectories.distinct()))
            pruneHistory()
            return CodeBridgeApplyResult(plan.fingerprint, "Applied ${transaction.operations.size} CodeBridge operation(s).")
        } catch (error: Throwable) {
            val rollbackError = runCatching {
                rollbackRecords(records, backupDir, createdDirectories)
            }.exceptionOrNull()
            runCatching {
                val existing = readJournal(plan.fingerprint)
                if (existing != null) {
                    writeJournal(
                        existing.copy(
                            state = if (rollbackError == null) STATE_ROLLED_BACK else STATE_ROLLBACK_FAILED,
                            createdDirectories = createdDirectories.distinct(),
                        ),
                    )
                }
            }
            val suffix = rollbackError?.let { " Rollback also failed: ${it.message}" }.orEmpty()
            throw CodeBridgeTransactionException(
                "CodeBridge apply failed and was rolled back: ${error.message}$suffix",
                error,
            )
        }
    }

    fun history(limit: Int = 20): List<CodeBridgeHistoryEntry> {
        val dir = transactionsDir()
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.contains(".archived-") }
            .mapNotNull { readJournal(it.name) }
            .sortedByDescending { it.createdAtMillis }
            .take(limit)
            .map { journal ->
                CodeBridgeHistoryEntry(
                    fingerprint = journal.fingerprint,
                    state = journal.state,
                    createdAtMillis = journal.createdAtMillis,
                    operationCount = journal.operations.size,
                    summary = journal.operations.joinToString(", ") { op ->
                        when (op.type) {
                            CodeBridgeOperationType.CREATE ->
                                if (op.existedBefore) "replace ${op.path}" else "create ${op.path}"
                            CodeBridgeOperationType.UPDATE -> "update ${op.path}"
                            CodeBridgeOperationType.DELETE -> "delete ${op.path}"
                            CodeBridgeOperationType.RENAME -> "rename ${op.path} → ${op.targetPath}"
                        }
                    },
                )
            }
    }

    fun undoLatest(): CodeBridgeApplyResult {
        val latest = history(50).firstOrNull { it.state == STATE_APPLIED }
            ?: throw CodeBridgeTransactionException("No applied CodeBridge transaction is available to undo.")
        return undo(latest.fingerprint)
    }

    fun undo(fingerprint: String): CodeBridgeApplyResult {
        val journal = readJournal(fingerprint)
            ?: throw CodeBridgeTransactionException("CodeBridge history entry was not found.")
        if (journal.state != STATE_APPLIED) {
            throw CodeBridgeTransactionException("Only an applied CodeBridge transaction can be undone.")
        }
        verifyUndoState(journal)
        val backupDir = File(journalDir(fingerprint), "backups")
        try {
            rollbackRecords(journal.operations, backupDir, journal.createdDirectories)
            writeJournal(journal.copy(state = STATE_UNDONE))
            return CodeBridgeApplyResult(fingerprint, "Undid ${journal.operations.size} CodeBridge operation(s).")
        } catch (error: Throwable) {
            throw CodeBridgeTransactionException("CodeBridge undo failed: ${error.message}", error)
        }
    }

    private fun planOperation(
        operation: CodeBridgeOperation,
        trust: CodeBridgeTrustAssessment,
        errors: MutableList<String>,
    ): CodeBridgePlannedOperation {
        var oldContent: String? = null
        var binary = false
        var existedBefore = false
        var replacesExisting = false
        try {
            val source = resolve(operation.path)
            validateExistingSegments(operation.path)
            operation.targetPath?.let { validateExistingSegments(it) }
            when (operation.type) {
                CodeBridgeOperationType.CREATE -> {
                    validateParentChain(operation.path)
                    if (Files.isSymbolicLink(source.toPath())) {
                        errors += "${operation.path}: symbolic links are not allowed in CodeBridge paths."
                    } else if (source.exists() && !source.isFile) {
                        errors += "${operation.path}: create target exists and is not a regular file."
                    } else if (source.isFile) {
                        existedBefore = true
                        val bytes = readBounded(source)
                        val decoded = decodeUtf8(bytes)
                        if (decoded == null) {
                            binary = true
                            errors += "${operation.path}: existing file is binary or not valid UTF-8; text replacement is blocked."
                        } else {
                            oldContent = decoded
                            replacesExisting = decoded.isNotEmpty()
                        }
                    }
                }
                CodeBridgeOperationType.UPDATE,
                CodeBridgeOperationType.DELETE,
                CodeBridgeOperationType.RENAME -> {
                    if (!source.isFile || Files.isSymbolicLink(source.toPath())) {
                        errors += "${operation.path}: source file does not exist or is not a regular file."
                    } else {
                        val bytes = readBounded(source)
                        val decoded = decodeUtf8(bytes)
                        if (decoded == null) {
                            binary = true
                            if (operation.type == CodeBridgeOperationType.UPDATE) {
                                errors += "${operation.path}: existing file is binary or not valid UTF-8; text update is blocked."
                            }
                        } else {
                            oldContent = decoded
                            if (operation.type == CodeBridgeOperationType.UPDATE &&
                                operation.baseToken != null &&
                                CodeBridgeProtocol.baseToken(decoded) != operation.baseToken
                            ) {
                                errors += "${operation.path}: file changed since the context was copied (stale base)."
                            }
                        }
                    }
                    if (operation.type == CodeBridgeOperationType.RENAME) {
                        val target = resolve(checkNotNull(operation.targetPath))
                        if (target.exists() || Files.isSymbolicLink(target.toPath())) {
                            errors += "${operation.targetPath}: rename target already exists."
                        }
                        validateParentChain(checkNotNull(operation.targetPath))
                    }
                }
            }
        } catch (error: Throwable) {
            errors += "${operation.path}: ${error.message ?: "unsafe path"}"
        }
        val newContent = when (operation.type) {
            CodeBridgeOperationType.CREATE,
            CodeBridgeOperationType.UPDATE -> operation.content.orEmpty()
            CodeBridgeOperationType.DELETE -> null
            CodeBridgeOperationType.RENAME -> oldContent
        }
        val diff = if (binary) {
            CodeBridgeDiff(
                listOf(CodeBridgeDiffLine(CodeBridgeDiffLineType.INFO, "Binary file; text diff is unavailable.")),
                additions = 0,
                deletions = 0,
            )
        } else if (operation.type == CodeBridgeOperationType.RENAME) {
            CodeBridgeDiff(
                listOf(
                    CodeBridgeDiffLine(
                        CodeBridgeDiffLineType.INFO,
                        "Rename ${operation.path} → ${operation.targetPath}",
                    ),
                ),
                additions = 0,
                deletions = 0,
            )
        } else {
            CodeBridgeDiffBuilder.build(oldContent, newContent)
        }
        return CodeBridgePlannedOperation(operation, trust, oldContent, newContent, diff, binary, existedBefore, replacesExisting)
    }

    private fun verifyUndoState(journal: Journal) {
        journal.operations.forEach { record ->
            val source = resolve(record.path)
            when (record.type) {
                CodeBridgeOperationType.CREATE,
                CodeBridgeOperationType.UPDATE -> {
                    if (!source.isFile || Files.isSymbolicLink(source.toPath())) {
                        throw CodeBridgeTransactionException(
                            "Cannot undo: ${record.path} no longer exists as a regular file.",
                        )
                    }
                    val currentHash = sha256(readBounded(source, MAX_UNDO_VERIFY_BYTES))
                    if (record.newContentSha256 != null && currentHash != record.newContentSha256) {
                        throw CodeBridgeTransactionException(
                            "Cannot undo: ${record.path} changed after CodeBridge applied it.",
                        )
                    }
                }
                CodeBridgeOperationType.DELETE -> {
                    if (source.exists()) {
                        throw CodeBridgeTransactionException(
                            "Cannot undo: ${record.path} was recreated after deletion.",
                        )
                    }
                }
                CodeBridgeOperationType.RENAME -> {
                    val target = resolve(checkNotNull(record.targetPath))
                    if (source.exists() || !target.isFile || Files.isSymbolicLink(target.toPath())) {
                        throw CodeBridgeTransactionException(
                            "Cannot undo rename: ${record.path} or ${record.targetPath} changed after apply.",
                        )
                    }
                }
            }
        }
    }

    private fun rollbackRecords(
        records: List<JournalOperation>,
        backupDir: File,
        createdDirectories: List<String>,
    ) {
        records.asReversed().forEach { record ->
            val source = resolve(record.path)
            when (record.type) {
                CodeBridgeOperationType.CREATE -> {
                    if (record.existedBefore) {
                        val backup = File(backupDir, checkNotNull(record.backupName))
                        check(backup.isFile) { "Missing backup for ${record.path}." }
                        ensureParentDirectories(source, mutableListOf())
                        writeAtomically(source, backup.readBytes())
                        if (record.executableBefore) source.setExecutable(true, false)
                    } else if (source.exists() && !source.delete()) {
                        error("Could not remove created file ${record.path}.")
                    }
                }
                CodeBridgeOperationType.UPDATE,
                CodeBridgeOperationType.DELETE -> {
                    val backup = File(backupDir, checkNotNull(record.backupName))
                    check(backup.isFile) { "Missing backup for ${record.path}." }
                    ensureParentDirectories(source, mutableListOf())
                    writeAtomically(source, backup.readBytes())
                    if (record.executableBefore) source.setExecutable(true, false)
                }
                CodeBridgeOperationType.RENAME -> {
                    val target = resolve(checkNotNull(record.targetPath))
                    if (target.exists()) {
                        ensureParentDirectories(source, mutableListOf())
                        if (source.exists()) check(source.delete()) { "Could not clear ${record.path} during rollback." }
                        moveFile(target, source)
                    } else if (!source.exists()) {
                        val backup = File(backupDir, checkNotNull(record.backupName))
                        check(backup.isFile) { "Missing backup for ${record.path}." }
                        ensureParentDirectories(source, mutableListOf())
                        writeAtomically(source, backup.readBytes())
                    }
                    if (record.executableBefore && source.exists()) source.setExecutable(true, false)
                }
            }
        }
        createdDirectories.sortedByDescending { it.count { ch -> ch == '/' } }.forEach { relative ->
            val dir = resolve(relative)
            if (dir.isDirectory && dir.listFiles().isNullOrEmpty()) dir.delete()
        }
    }

    private fun resolve(relativePath: String): File {
        val target = File(root, relativePath).canonicalFile
        check(target.toPath().startsWith(root.toPath()) && target != root) {
            "Path escapes the project workspace."
        }
        return target
    }

    private fun validateExistingSegments(relativePath: String) {
        var cursor = root
        relativePath.split('/').forEach { segment ->
            cursor = File(cursor, segment)
            check(!Files.isSymbolicLink(cursor.toPath())) {
                "Symbolic links are not allowed in CodeBridge paths."
            }
            if (cursor.exists()) {
                check(cursor.canonicalFile.toPath().startsWith(root.toPath())) {
                    "Path escapes the project workspace."
                }
            }
        }
    }

    private fun validateParentChain(relativePath: String) {
        val parent = relativePath.substringBeforeLast('/', "")
        if (parent.isBlank()) return
        var cursor = root
        parent.split('/').forEach { segment ->
            cursor = File(cursor, segment)
            check(!Files.isSymbolicLink(cursor.toPath())) {
                "Symbolic links are not allowed in CodeBridge paths."
            }
            check(!cursor.exists() || cursor.isDirectory) {
                "A parent path is an existing file, not a directory."
            }
        }
    }

    private fun ensureParentDirectories(target: File, createdDirectories: MutableList<String>) {
        val parent = target.parentFile ?: return
        val missing = mutableListOf<File>()
        var cursor: File? = parent
        while (cursor != null && cursor != root && !cursor.exists()) {
            missing += cursor
            cursor = cursor.parentFile
        }
        missing.asReversed().forEach { dir ->
            check(!Files.isSymbolicLink(dir.toPath())) { "Symbolic link in destination path." }
            check(dir.mkdir() || dir.isDirectory) { "Could not create folder ${dir.name}." }
            createdDirectories += dir.relativeTo(root).invariantSeparatorsPath
        }
        check(parent.canonicalFile.toPath().startsWith(root.toPath())) {
            "Destination escapes the project workspace."
        }
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val parent = checkNotNull(target.parentFile)
        val temporary = File(parent, ".codebridge-${UUID.randomUUID()}.tmp")
        try {
            temporary.outputStream().buffered().use { it.write(bytes) }
            moveFile(temporary, target, replace = true)
        } finally {
            temporary.delete()
        }
    }

    private fun moveFile(source: File, target: File, replace: Boolean = false) {
        val options = if (replace) {
            arrayOf(StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } else {
            arrayOf(StandardCopyOption.ATOMIC_MOVE)
        }
        runCatching { Files.move(source.toPath(), target.toPath(), *options) }
            .getOrElse {
                if (replace) {
                    Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } else {
                    Files.move(source.toPath(), target.toPath())
                }
            }
    }

    private fun readBounded(file: File, maxBytes: Long = MAX_EXISTING_FILE_BYTES): ByteArray {
        check(file.length() <= maxBytes) {
            "Existing file is larger than the CodeBridge MVP limit (${maxBytes / 1024} KiB)."
        }
        return file.readBytes()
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

    private fun transactionsDir(): File = File(storeRoot, "codebridge/$projectId/transactions")
    private fun journalDir(fingerprint: String): File = File(transactionsDir(), fingerprint)
    private fun journalFile(fingerprint: String): File = File(journalDir(fingerprint), "journal.properties")

    private fun writeJournal(journal: Journal) {
        val dir = journalDir(journal.fingerprint)
        check(dir.mkdirs() || dir.isDirectory) { "Could not create CodeBridge journal folder." }
        val lines = mutableListOf<String>()
        lines += "fingerprint=${journal.fingerprint}"
        lines += "state=${journal.state}"
        lines += "createdAt=${journal.createdAtMillis}"
        lines += "createdDirectories=${journal.createdDirectories.joinToString(",") { encode(it) }}"
        journal.operations.forEachIndexed { index, op ->
            lines += "op.$index.type=${op.type.name}"
            lines += "op.$index.path=${encode(op.path)}"
            lines += "op.$index.target=${encode(op.targetPath.orEmpty())}"
            lines += "op.$index.existed=${op.existedBefore}"
            lines += "op.$index.backup=${op.backupName.orEmpty()}"
            lines += "op.$index.executable=${op.executableBefore}"
            lines += "op.$index.newSha=${op.newContentSha256.orEmpty()}"
        }
        val target = journalFile(journal.fingerprint)
        val temporary = File(dir, "journal-${UUID.randomUUID()}.tmp")
        try {
            temporary.writeText(lines.joinToString("\n") + "\n", Charsets.UTF_8)
            moveFile(temporary, target, replace = true)
        } finally {
            temporary.delete()
        }
    }

    private fun readJournal(fingerprint: String): Journal? {
        val file = journalFile(fingerprint)
        if (!file.isFile) return null
        val values = file.readLines(Charsets.UTF_8)
            .mapNotNull { line ->
                val separator = line.indexOf('=')
                if (separator <= 0) null else line.substring(0, separator) to line.substring(separator + 1)
            }
            .toMap()
        val operations = mutableListOf<JournalOperation>()
        var index = 0
        while (true) {
            val type = values["op.$index.type"] ?: break
            operations += JournalOperation(
                type = CodeBridgeOperationType.valueOf(type),
                path = decode(values["op.$index.path"].orEmpty()),
                targetPath = decode(values["op.$index.target"].orEmpty()).ifBlank { null },
                existedBefore = values["op.$index.existed"] == "true",
                backupName = values["op.$index.backup"]?.ifBlank { null },
                executableBefore = values["op.$index.executable"] == "true",
                newContentSha256 = values["op.$index.newSha"]?.ifBlank { null },
            )
            index++
        }
        return Journal(
            fingerprint = values["fingerprint"] ?: fingerprint,
            state = values["state"] ?: STATE_PREPARED,
            createdAtMillis = values["createdAt"]?.toLongOrNull() ?: 0L,
            operations = operations,
            createdDirectories = values["createdDirectories"].orEmpty()
                .split(',')
                .filter { it.isNotBlank() }
                .map(::decode),
        )
    }

    private fun pruneHistory() {
        val entries = history(200)
        entries.drop(MAX_HISTORY_ENTRIES)
            .filter { it.state != STATE_APPLIED }
            .forEach { journalDir(it.fingerprint).deleteRecursively() }
    }

    private data class Journal(
        val fingerprint: String,
        val state: String,
        val createdAtMillis: Long,
        val operations: List<JournalOperation>,
        val createdDirectories: List<String>,
    )

    private data class JournalOperation(
        val type: CodeBridgeOperationType,
        val path: String,
        val targetPath: String?,
        val existedBefore: Boolean,
        val backupName: String?,
        val executableBefore: Boolean,
        val newContentSha256: String?,
    )

    companion object {
        const val STATE_PREPARED = "PREPARED"
        const val STATE_APPLIED = "APPLIED"
        const val STATE_UNDONE = "UNDONE"
        const val STATE_ROLLED_BACK = "ROLLED_BACK"
        const val STATE_ROLLBACK_FAILED = "ROLLBACK_FAILED"
        private const val MAX_EXISTING_FILE_BYTES = 2L * 1024L * 1024L
        private const val MAX_UNDO_VERIFY_BYTES = 2L * 1024L * 1024L
        private const val MAX_HISTORY_ENTRIES = 20

        private fun encode(value: String): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))

        private fun decode(value: String): String =
            if (value.isBlank()) "" else String(Base64.getUrlDecoder().decode(value), Charsets.UTF_8)

        private fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
