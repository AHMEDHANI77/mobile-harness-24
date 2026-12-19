package com.jarves.mh.update

import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.Deflater
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeltaPatchTest {
    @Test
    fun magicMatchesGeneratorFormat() {
        assertEquals("MHDELTA1\u0000", DeltaPatch.MAGIC.toString(Charsets.US_ASCII))
        assertEquals(9, DeltaPatch.MAGIC.size)
    }

    @Test
    fun roundTripCopyAndLiteral() {
        val dir = createTempDir()
        try {
            val sourceBytes = ByteArray(200_000) { (it * 31 % 251).toByte() }
            val literal = "hello delta update".toByteArray()
            val targetBytes = sourceBytes.copyOfRange(0, 80_000) + literal +
                sourceBytes.copyOfRange(120_000, sourceBytes.size)
            val source = File(dir, "source.apk").apply { writeBytes(sourceBytes) }
            val patch = File(dir, "update.mhdelta").apply {
                writeBytes(
                    buildPatch(
                        sourceBytes, targetBytes, 1212,
                        listOf(
                            Op.Copy(0, 80_000),
                            Op.Literal(literal),
                            Op.Copy(120_000, 80_000),
                        ),
                    ),
                )
            }
            val output = File(dir, "output.apk.part")
            val header = DeltaPatch.apply(source, patch, output)
            assertEquals(1212L, header.targetVersionCode)
            assertArrayEquals(targetBytes, output.readBytes())
            assertEquals(sha256(targetBytes), DeltaPatch.sha256(output))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rejectsWrongSourceAndCorruptPatch() {
        val dir = createTempDir()
        try {
            val sourceBytes = ByteArray(50_000) { it.toByte() }
            val targetBytes = sourceBytes.copyOf().also { it[10] = 99 }
            val patchBytes = buildPatch(
                sourceBytes, targetBytes, 1212,
                listOf(Op.Copy(0, 10), Op.Literal(byteArrayOf(99)), Op.Copy(11, 49_989)),
            )
            val wrongSource = File(dir, "wrong.apk").apply { writeBytes(ByteArray(50_000) { 7 }) }
            val patch = File(dir, "update.mhdelta").apply { writeBytes(patchBytes) }
            assertThrows(IllegalArgumentException::class.java) {
                DeltaPatch.apply(wrongSource, patch, File(dir, "out.part"))
            }

            val source = File(dir, "source.apk").apply { writeBytes(sourceBytes) }
            val corrupt = File(dir, "corrupt.mhdelta").apply {
                writeBytes(patchBytes.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0x55).toByte() })
            }
            assertThrows(Exception::class.java) {
                DeltaPatch.apply(source, corrupt, File(dir, "out2.part"))
            }
            assertTrue(!File(dir, "out2.part").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rejectsOutOfBoundsCopy() {
        val dir = createTempDir()
        try {
            val sourceBytes = ByteArray(1_000) { it.toByte() }
            val targetBytes = ByteArray(1_000) { it.toByte() }
            val source = File(dir, "source.apk").apply { writeBytes(sourceBytes) }
            val patch = File(dir, "bad.mhdelta").apply {
                writeBytes(buildPatch(sourceBytes, targetBytes, 1212, listOf(Op.Copy(900, 200))))
            }
            assertThrows(IllegalArgumentException::class.java) {
                DeltaPatch.apply(source, patch, File(dir, "out.part"))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun largeCopyStreamsWithoutLoadingTargetIntoMemory() {
        val dir = createTempDir()
        try {
            val source = File(dir, "large-source.apk")
            val block = ByteArray(1024 * 1024) { (it % 253).toByte() }
            source.outputStream().use { out -> repeat(16) { out.write(block) } }
            val sourceBytesHash = DeltaPatch.sha256(source)
            // Target is the same 16 MiB; patch is a single copy operation.
            val patch = File(dir, "large.mhdelta")
            patch.outputStream().use { out ->
                out.write(DeltaPatch.MAGIC)
                out.write(varint(source.length()))
                out.write(hexToBytes(sourceBytesHash))
                out.write(varint(source.length()))
                out.write(hexToBytes(sourceBytesHash))
                out.write(varint(1212))
                out.write(varint(1))
                out.write(1)
                out.write(varint(0))
                out.write(varint(source.length()))
            }
            val output = File(dir, "large-output.part")
            DeltaPatch.apply(source, patch, output)
            assertEquals(source.length(), output.length())
            assertEquals(sourceBytesHash, DeltaPatch.sha256(output))
            assertTrue(patch.length() < 1_000)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun manifestValidationRequiresHttpsHashesAndNewerVersion() {
        val valid = DeltaManifest(
            versionCode = 1212,
            versionName = "1.0.11-test",
            patchUrl = "https://github.com/AHMEDHANI77/mobile-harness-24/releases/download/v1212/update.mhdelta",
            patchSize = 123_456,
            patchSha256 = "a".repeat(64),
            sourceSha256 = "b".repeat(64),
            targetSha256 = "c".repeat(64),
            targetSize = 142_000_000,
            fullApkUrl = "https://github.com/AHMEDHANI77/mobile-harness-24/releases/download/v1212/app.apk",
            fullSize = 142_000_000,
            fullSha256 = "c".repeat(64),
        )
        DeltaManifestValidator.validate(valid, currentVersionCode = 1211)
        assertThrows(IllegalArgumentException::class.java) {
            DeltaManifestValidator.validate(valid.copy(patchUrl = "http://example.com/x.mhdelta"), 1211)
        }
        assertThrows(IllegalArgumentException::class.java) {
            DeltaManifestValidator.validate(valid.copy(patchSha256 = "not-a-hash"), 1211)
        }
        assertThrows(IllegalArgumentException::class.java) {
            DeltaManifestValidator.validate(valid.copy(versionCode = 1211), 1211)
        }
        assertThrows(IllegalArgumentException::class.java) {
            DeltaManifestValidator.validate(valid.copy(patchSize = DeltaPatch.MAX_PATCH_BYTES + 1), 1211)
        }
    }

    private sealed interface Op {
        data class Copy(val offset: Long, val length: Long) : Op
        data class Literal(val bytes: ByteArray) : Op
    }

    private fun buildPatch(source: ByteArray, target: ByteArray, versionCode: Long, ops: List<Op>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(DeltaPatch.MAGIC)
        out.write(varint(source.size.toLong()))
        out.write(MessageDigest.getInstance("SHA-256").digest(source))
        out.write(varint(target.size.toLong()))
        out.write(MessageDigest.getInstance("SHA-256").digest(target))
        out.write(varint(versionCode))
        out.write(varint(ops.size.toLong()))
        for (op in ops) {
            when (op) {
                is Op.Copy -> {
                    out.write(1)
                    out.write(varint(op.offset))
                    out.write(varint(op.length))
                }
                is Op.Literal -> {
                    val compressed = deflate(op.bytes)
                    out.write(2)
                    out.write(varint(op.bytes.size.toLong()))
                    out.write(varint(compressed.size.toLong()))
                    out.write(compressed)
                }
            }
        }
        return out.toByteArray()
    }

    private fun deflate(bytes: ByteArray): ByteArray {
        val deflater = Deflater(9)
        return try {
            deflater.setInput(bytes)
            deflater.finish()
            val buffer = ByteArray(bytes.size + 64)
            val count = deflater.deflate(buffer)
            buffer.copyOf(count)
        } finally {
            deflater.end()
        }
    }

    private fun varint(value: Long): ByteArray {
        var remaining = value
        val out = ByteArrayOutputStream()
        while (true) {
            val byte = (remaining and 0x7f).toInt()
            remaining = remaining ushr 7
            if (remaining == 0L) {
                out.write(byte)
                return out.toByteArray()
            }
            out.write(byte or 0x80)
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun hexToBytes(hex: String): ByteArray =
        hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
