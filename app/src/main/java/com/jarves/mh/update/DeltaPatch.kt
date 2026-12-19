package com.jarves.mh.update

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.Inflater

/**
 * MHDELTA1 exact binary reconstruction format.
 *
 * Header: magic, source size/hash, target size/hash, target versionCode,
 * operation count. Operations are copy-from-source or zlib-compressed literal.
 * All integers are unsigned LEB128. The format contains no executable content.
 */
object DeltaPatch {
    val MAGIC = "MHDELTA1\u0000".toByteArray(Charsets.US_ASCII)
    const val MAX_PATCH_BYTES = 96L * 1024L * 1024L
    const val MAX_TARGET_BYTES = 512L * 1024L * 1024L
    const val MAX_OPERATIONS = 1_000_000L
    const val MAX_LITERAL_RAW_BYTES = 8L * 1024L * 1024L
    const val MAX_LITERAL_COMPRESSED_BYTES = 16L * 1024L * 1024L

    data class Header(
        val sourceSize: Long,
        val sourceSha256: String,
        val targetSize: Long,
        val targetSha256: String,
        val targetVersionCode: Long,
        val operationCount: Long,
    )

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).buffered(128 * 1024).use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHex()
    }

    fun readHeader(patch: File): Header {
        require(patch.isFile) { "Delta patch is missing" }
        require(patch.length() in 1..MAX_PATCH_BYTES) { "Delta patch size is invalid" }
        return BufferedInputStream(FileInputStream(patch), 64 * 1024).use { input ->
            readHeader(input)
        }
    }

    /**
     * Applies [patch] to [source], writing only to [outputPart]. The caller owns
     * renaming the verified output. Source and target hashes are both checked.
     */
    fun apply(source: File, patch: File, outputPart: File, progress: (Long, Long) -> Unit = { _, _ -> }): Header {
        require(source.isFile) { "Installed APK is missing" }
        require(patch.isFile && patch.length() in 1..MAX_PATCH_BYTES) { "Delta patch size is invalid" }
        outputPart.parentFile?.mkdirs()
        if (outputPart.exists()) require(outputPart.delete()) { "Could not clear partial update" }

        val header = readHeader(patch)
        require(source.length() == header.sourceSize) { "Installed APK size does not match delta source" }
        require(sha256(source).equals(header.sourceSha256, ignoreCase = true)) {
            "Installed APK does not match delta source; a full APK update is required"
        }

        val digest = MessageDigest.getInstance("SHA-256")
        var written = 0L
        try {
            RandomAccessFile(source, "r").use { sourceFile ->
                BufferedInputStream(FileInputStream(patch), 64 * 1024).use { input ->
                    val parsed = readHeader(input)
                    require(parsed == header) { "Delta header changed while reading" }
                    BufferedOutputStream(FileOutputStream(outputPart), 128 * 1024).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        repeat(header.operationCount.toInt()) {
                            when (val tag = input.read()) {
                                1 -> {
                                    val offset = readVarLong(input)
                                    val length = readVarLong(input)
                                    require(length > 0) { "Delta copy length is invalid" }
                                    require(offset <= header.sourceSize && length <= header.sourceSize - offset) {
                                        "Delta copy range is outside the installed APK"
                                    }
                                    require(length <= header.targetSize - written) { "Delta output exceeds target size" }
                                    sourceFile.seek(offset)
                                    var remaining = length
                                    while (remaining > 0) {
                                        val count = sourceFile.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                                        require(count > 0) { "Installed APK ended during delta copy" }
                                        output.write(buffer, 0, count)
                                        digest.update(buffer, 0, count)
                                        written += count
                                        remaining -= count
                                        progress(written, header.targetSize)
                                    }
                                }
                                2 -> {
                                    val rawLength = readVarLong(input)
                                    val compressedLength = readVarLong(input)
                                    require(rawLength in 1..MAX_LITERAL_RAW_BYTES) { "Delta literal size is invalid" }
                                    require(compressedLength in 1..MAX_LITERAL_COMPRESSED_BYTES) {
                                        "Delta compressed literal size is invalid"
                                    }
                                    require(rawLength <= header.targetSize - written) { "Delta output exceeds target size" }
                                    val compressed = readExactly(input, compressedLength.toInt())
                                    val inflated = inflateExactly(compressed, rawLength.toInt())
                                    output.write(inflated)
                                    digest.update(inflated)
                                    written += inflated.size
                                    progress(written, header.targetSize)
                                }
                                else -> error("Unknown delta operation: $tag")
                            }
                        }
                        require(input.read() == -1) { "Delta patch has trailing data" }
                    }
                }
            }
            require(written == header.targetSize) { "Delta output size does not match target" }
            require(outputPart.length() == header.targetSize) { "Delta output file size does not match target" }
            require(digest.digest().toHex().equals(header.targetSha256, ignoreCase = true)) {
                "Delta output SHA-256 does not match target"
            }
            return header
        } catch (error: Throwable) {
            outputPart.delete()
            throw error
        }
    }

    private fun readHeader(input: InputStream): Header {
        val magic = readExactly(input, MAGIC.size)
        require(magic.contentEquals(MAGIC)) { "Not an MHDELTA1 patch" }
        val sourceSize = readVarLong(input)
        val sourceHash = readExactly(input, 32).toHex()
        val targetSize = readVarLong(input)
        val targetHash = readExactly(input, 32).toHex()
        val versionCode = readVarLong(input)
        val operations = readVarLong(input)
        require(sourceSize in 1..MAX_TARGET_BYTES) { "Delta source size is invalid" }
        require(targetSize in 1..MAX_TARGET_BYTES) { "Delta target size is invalid" }
        require(versionCode > 0) { "Delta target version is invalid" }
        require(operations in 1..MAX_OPERATIONS) { "Delta operation count is invalid" }
        return Header(sourceSize, sourceHash, targetSize, targetHash, versionCode, operations)
    }

    internal fun readVarLong(input: InputStream): Long {
        var result = 0L
        var shift = 0
        while (true) {
            val byte = input.read()
            require(byte >= 0) { "Delta patch ended unexpectedly" }
            require(shift < 63) { "Delta integer is too large" }
            val low = (byte and 0x7f).toLong()
            require(low <= (Long.MAX_VALUE ushr shift)) { "Delta integer overflow" }
            result = result or (low shl shift)
            if ((byte and 0x80) == 0) return result
            shift += 7
            require(shift < 70) { "Delta integer is too long" }
        }
    }

    private fun readExactly(input: InputStream, length: Int): ByteArray {
        val bytes = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val count = input.read(bytes, offset, length - offset)
            require(count > 0) { "Delta patch ended unexpectedly" }
            offset += count
        }
        return bytes
    }

    private fun inflateExactly(compressed: ByteArray, rawLength: Int): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(compressed)
            val output = ByteArray(rawLength)
            var offset = 0
            while (offset < rawLength) {
                val count = inflater.inflate(output, offset, rawLength - offset)
                require(count > 0) { "Delta literal is corrupt or truncated" }
                offset += count
            }
            require(inflater.finished()) { "Delta literal has extra decompressed data" }
            require(inflater.remaining == 0) { "Delta literal has trailing compressed data" }
            return output
        } finally {
            inflater.end()
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

data class DeltaManifest(
    val versionCode: Long,
    val versionName: String,
    val patchUrl: String,
    val patchSize: Long,
    val patchSha256: String,
    val sourceSha256: String,
    val targetSha256: String,
    val targetSize: Long,
    val fullApkUrl: String = "",
    val fullSize: Long = -1L,
    val fullSha256: String = "",
    val releaseNotes: String = "",
)

object DeltaManifestValidator {
    private val sha256Pattern = Regex("^[0-9a-fA-F]{64}$")

    fun validate(manifest: DeltaManifest, currentVersionCode: Long) {
        require(manifest.versionCode > currentVersionCode) { "Update version is not newer than the installed app" }
        require(manifest.versionName.isNotBlank() && manifest.versionName.length <= 80) { "Update version name is invalid" }
        requireHttps(manifest.patchUrl, "patch")
        require(manifest.patchSize in 1..DeltaPatch.MAX_PATCH_BYTES) { "Delta patch size is invalid" }
        require(manifest.targetSize in 1..DeltaPatch.MAX_TARGET_BYTES) { "Update APK size is invalid" }
        require(sha256Pattern.matches(manifest.patchSha256)) { "Delta patch SHA-256 is invalid" }
        require(sha256Pattern.matches(manifest.sourceSha256)) { "Delta source SHA-256 is invalid" }
        require(sha256Pattern.matches(manifest.targetSha256)) { "Update APK SHA-256 is invalid" }
        if (manifest.fullApkUrl.isNotBlank()) {
            requireHttps(manifest.fullApkUrl, "full APK")
            require(manifest.fullSize == -1L || manifest.fullSize in 1..DeltaPatch.MAX_TARGET_BYTES) {
                "Full APK size is invalid"
            }
            require(manifest.fullSha256.isBlank() || sha256Pattern.matches(manifest.fullSha256)) {
                "Full APK SHA-256 is invalid"
            }
        }
        require(manifest.releaseNotes.length <= 8_000) { "Release notes are too long" }
    }

    fun requireHttps(url: String, label: String) {
        require(url.startsWith("https://") && url.length <= 2_048 && !url.any { it.isWhitespace() || it.isISOControl() }) {
            "Update $label URL must be a valid HTTPS URL"
        }
    }
}
