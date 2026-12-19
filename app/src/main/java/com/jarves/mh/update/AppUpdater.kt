package com.jarves.mh.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.jarves.mh.BuildConfig
import com.jarves.mh.R
import com.jarves.mh.ui.AppStrings
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import org.json.JSONObject

enum class AppUpdateKind { DELTA, FULL, DELTA_SOURCE_MISMATCH }

data class AppUpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val notes: String,
    val kind: AppUpdateKind = AppUpdateKind.FULL,
    val patchUrl: String = "",
    val patchSizeBytes: Long = -1L,
    val patchSha256: String = "",
    val sourceSha256: String = "",
    val targetSha256: String = "",
    val targetSizeBytes: Long = -1L,
) {
    val downloadSizeBytes: Long get() = if (kind == AppUpdateKind.DELTA) patchSizeBytes else sizeBytes
}

class AppUpdater(
    private val context: Context,
    private val manifestUrlOverride: String = "",
) {
    private fun str(@androidx.annotation.StringRes id: Int, vararg args: Any): String =
        AppStrings.get(context, id, *args)

    fun manifestUrl(): String = manifestUrlOverride.ifBlank { BuildConfig.APP_UPDATE_MANIFEST_URL }

    /** Returns null only when the manifest is valid and no newer version exists. */
    fun check(): AppUpdateInfo? {
        val manifestUrl = manifestUrl()
        DeltaManifestValidator.requireHttps(manifestUrl, "manifest")
        val body = downloadText(manifestUrl, MAX_MANIFEST_BYTES)
        val root = JSONObject(body)
        val versionCode = root.optLong("versionCode")
        require(versionCode > 0) { str(R.string.rt_update_manifest_invalid) }
        if (versionCode <= BuildConfig.VERSION_CODE) return null
        val artifact = root.optJSONObject("artifacts")?.optJSONObject(BuildConfig.APP_VARIANT)
            ?: root.optJSONObject(BuildConfig.APP_VARIANT)
            ?: root
        fun field(name: String): String = artifact.optString(name).ifBlank { root.optString(name) }
        fun longField(name: String, fallback: Long = -1L): Long =
            if (artifact.has(name)) artifact.optLong(name, fallback) else root.optLong(name, fallback)

        val versionName = field("versionName").ifBlank { versionCode.toString() }
        val notes = field("releaseNotes").ifBlank { field("notes") }
        val fullUrl = field("fullApkUrl").ifBlank { field("apkUrl") }.ifBlank { field("url") }
        val fullSize = longField("fullSize", longField("sizeBytes", longField("targetSize")))
        val fullSha = field("fullSha256").ifBlank { field("sha256") }.ifBlank { field("targetSha256") }.lowercase()
        val patchUrl = field("patchUrl")

        if (patchUrl.isNotBlank()) {
            val manifest = DeltaManifest(
                versionCode = versionCode,
                versionName = versionName,
                patchUrl = patchUrl,
                patchSize = longField("patchSize"),
                patchSha256 = field("patchSha256").lowercase(),
                sourceSha256 = field("sourceSha256").lowercase(),
                targetSha256 = field("targetSha256").lowercase(),
                targetSize = longField("targetSize"),
                fullApkUrl = fullUrl,
                fullSize = fullSize,
                fullSha256 = fullSha,
                releaseNotes = notes,
            )
            DeltaManifestValidator.validate(manifest, BuildConfig.VERSION_CODE.toLong())
            val installedApk = File(context.applicationInfo.sourceDir)
            val sourceMatches = installedApk.isFile &&
                DeltaPatch.sha256(installedApk).equals(manifest.sourceSha256, ignoreCase = true)
            if (!sourceMatches && fullUrl.isBlank()) {
                return AppUpdateInfo(
                    versionCode, versionName, "", fullSha, fullSize, notes,
                    kind = AppUpdateKind.DELTA_SOURCE_MISMATCH,
                    patchUrl = patchUrl,
                    patchSizeBytes = manifest.patchSize,
                    patchSha256 = manifest.patchSha256,
                    sourceSha256 = manifest.sourceSha256,
                    targetSha256 = manifest.targetSha256,
                    targetSizeBytes = manifest.targetSize,
                )
            }
            if (sourceMatches) {
                return AppUpdateInfo(
                    versionCode, versionName, fullUrl, fullSha, fullSize, notes,
                    kind = AppUpdateKind.DELTA,
                    patchUrl = patchUrl,
                    patchSizeBytes = manifest.patchSize,
                    patchSha256 = manifest.patchSha256,
                    sourceSha256 = manifest.sourceSha256,
                    targetSha256 = manifest.targetSha256,
                    targetSizeBytes = manifest.targetSize,
                )
            }
            // Source mismatch with a full APK available: fall through to full.
        }

        require(fullUrl.isNotBlank()) { str(R.string.rt_update_manifest_invalid) }
        DeltaManifestValidator.requireHttps(fullUrl, "full APK")
        require(fullSize == -1L || fullSize in 1..DeltaPatch.MAX_TARGET_BYTES) {
            str(R.string.rt_update_manifest_invalid)
        }
        require(fullSha.isBlank() || fullSha.matches(Regex("^[0-9a-f]{64}$"))) {
            str(R.string.rt_update_manifest_invalid)
        }
        return AppUpdateInfo(versionCode, versionName, fullUrl, fullSha, fullSize, notes)
    }

    fun download(info: AppUpdateInfo, progress: (Long, Long) -> Unit): File {
        require(info.kind != AppUpdateKind.DELTA_SOURCE_MISMATCH) {
            str(R.string.rt_update_delta_source_mismatch)
        }
        val directory = File(context.filesDir, "updates").also { it.mkdirs() }
        val target = File(directory, "mobile-harness-${BuildConfig.APP_VARIANT}-${info.versionCode}.apk")
        val partial = File(directory, target.name + ".part")
        if (partial.exists()) partial.delete()
        try {
            if (info.kind == AppUpdateKind.DELTA) {
                downloadDelta(info, directory, partial, progress)
            } else {
                downloadToFile(info.apkUrl, partial, info.sizeBytes, DeltaPatch.MAX_TARGET_BYTES, progress)
                if (info.sha256.isNotBlank()) {
                    check(DeltaPatch.sha256(partial).equals(info.sha256, ignoreCase = true)) {
                        str(R.string.rt_update_checksum_failed)
                    }
                }
            }
            verifyApk(partial, info.versionCode)
            if (target.exists()) target.delete()
            check(partial.renameTo(target)) { str(R.string.rt_update_prepare_failed) }
            return target
        } catch (error: Throwable) {
            partial.delete()
            throw error
        }
    }

    private fun downloadDelta(
        info: AppUpdateInfo,
        directory: File,
        partialApk: File,
        progress: (Long, Long) -> Unit,
    ) {
        val patch = File(context.cacheDir, "updates/mobile-harness-${info.versionCode}.mhdelta")
        patch.parentFile?.mkdirs()
        val patchPart = File(patch.parentFile, patch.name + ".part")
        try {
            downloadToFile(info.patchUrl, patchPart, info.patchSizeBytes, DeltaPatch.MAX_PATCH_BYTES, progress)
            check(patchPart.length() == info.patchSizeBytes) { str(R.string.rt_update_delta_patch_size) }
            check(DeltaPatch.sha256(patchPart).equals(info.patchSha256, ignoreCase = true)) {
                str(R.string.rt_update_delta_patch_checksum)
            }
            if (patch.exists()) patch.delete()
            check(patchPart.renameTo(patch)) { str(R.string.rt_update_prepare_failed) }
            val header = DeltaPatch.readHeader(patch)
            check(header.targetVersionCode == info.versionCode) { str(R.string.rt_update_version_mismatch) }
            check(header.sourceSha256.equals(info.sourceSha256, ignoreCase = true)) {
                str(R.string.rt_update_delta_source_mismatch)
            }
            check(header.targetSha256.equals(info.targetSha256, ignoreCase = true)) {
                str(R.string.rt_update_checksum_failed)
            }
            check(header.targetSize == info.targetSizeBytes) { str(R.string.rt_update_delta_target_size) }
            DeltaPatch.apply(File(context.applicationInfo.sourceDir), patch, partialApk) { done, total ->
                // Keep the existing progress UI meaningful during reconstruction.
                progress(done, total)
            }
        } finally {
            patchPart.delete()
            patch.delete()
        }
    }

    private fun downloadText(url: String, maxBytes: Long): String {
        val connection = openHttps(url)
        try {
            val code = connection.responseCode
            check(code in 200..299) { str(R.string.rt_update_manifest_failed, code) }
            check(connection.url.protocol == "https") { str(R.string.rt_update_manifest_invalid) }
            val declared = connection.contentLengthLong
            check(declared == -1L || declared <= maxBytes) { str(R.string.rt_update_manifest_invalid) }
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    check(total <= maxBytes) { str(R.string.rt_update_manifest_invalid) }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            return bytes.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadToFile(
        url: String,
        partial: File,
        expectedSize: Long,
        maxBytes: Long,
        progress: (Long, Long) -> Unit,
    ) {
        DeltaManifestValidator.requireHttps(url, "download")
        partial.parentFile?.mkdirs()
        if (partial.exists()) partial.delete()
        val connection = openHttps(url)
        try {
            val code = connection.responseCode
            check(code in 200..299) { str(R.string.rt_update_download_failed, code) }
            check(connection.url.protocol == "https") { str(R.string.rt_update_manifest_invalid) }
            val declared = connection.contentLengthLong
            check(declared == -1L || declared in 1..maxBytes) { str(R.string.rt_update_download_too_large) }
            if (expectedSize > 0 && declared > 0) {
                check(declared == expectedSize) { str(R.string.rt_update_download_size_mismatch) }
            }
            val total = expectedSize.takeIf { it > 0 } ?: declared
            connection.inputStream.use { input ->
                partial.outputStream().buffered(128 * 1024).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    var downloaded = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        downloaded += count
                        check(downloaded <= maxBytes) { str(R.string.rt_update_download_too_large) }
                        if (expectedSize > 0) {
                            check(downloaded <= expectedSize) { str(R.string.rt_update_download_size_mismatch) }
                        }
                        output.write(buffer, 0, count)
                        progress(downloaded, total)
                    }
                }
            }
            if (expectedSize > 0) {
                check(partial.length() == expectedSize) { str(R.string.rt_update_download_size_mismatch) }
            }
        } catch (error: Throwable) {
            partial.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    private fun openHttps(url: String): HttpURLConnection {
        DeltaManifestValidator.requireHttps(url, "download")
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json, application/octet-stream")
            setRequestProperty("User-Agent", "Mobile-Harness-24/${BuildConfig.VERSION_NAME}")
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyApk(apk: File, expectedVersionCode: Long) {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val archive = context.packageManager.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: error(str(R.string.rt_update_invalid_apk))
        check(archive.packageName == context.packageName) { str(R.string.rt_update_package_mismatch) }
        val archiveVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archive.longVersionCode
        } else {
            archive.versionCode.toLong()
        }
        check(archiveVersion == expectedVersionCode && archiveVersion > BuildConfig.VERSION_CODE) {
            str(R.string.rt_update_version_mismatch)
        }
        val installed = context.packageManager.getPackageInfo(context.packageName, flags)
        val archiveSigners = signerDigests(archive)
        val installedSigners = signerDigests(installed)
        check(archiveSigners.isNotEmpty() && archiveSigners == installedSigners) {
            str(R.string.rt_update_signature_mismatch)
        }
    }

    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo): Set<String> {
        val signers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.takeIf { it.isNotEmpty() } ?: info.signatures
        } else {
            info.signatures
        }
        return signers.orEmpty().map { sha256(it.toByteArray()) }.toSet()
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private companion object {
        const val MAX_MANIFEST_BYTES = 256L * 1024L
    }
}
