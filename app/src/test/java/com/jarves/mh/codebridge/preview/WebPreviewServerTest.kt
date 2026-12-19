package com.jarves.mh.codebridge.preview

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPreviewServerTest {
    @Test
    fun detectorFindsStaticAndPackageProjects() {
        val root = Files.createTempDirectory("preview-detect").toFile()
        try {
            assertNull(WebPreviewDetector.detect(root))
            File(root, "package.json").writeText("{}")
            assertEquals(root.canonicalFile, WebPreviewDetector.detect(root))
            File(root, "dist").mkdirs()
            File(root, "dist/index.html").writeText("<h1>dist</h1>")
            assertEquals(File(root, "dist").canonicalFile, WebPreviewDetector.detect(root))
            File(root, "index.html").writeText("<h1>root</h1>")
            assertEquals(root.canonicalFile, WebPreviewDetector.detect(root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun serverServesIndexAssetsAndBlocksTraversal() {
        val root = Files.createTempDirectory("preview-serve").toFile()
        try {
            File(root, "index.html").writeText("<h1>Expense</h1>")
            File(root, "style.css").writeText("body{}")
            val info = WebPreviewManager.start("test-project", root)
            try {
                assertTrue(info.port > 0)
                assertTrue(get(info.url).contains("Expense"))
                assertTrue(get(info.url + "style.css").contains("body{}"))
                assertEquals(403, status(info.url + "..%2Fsecret.txt"))
                assertEquals(404, status(info.url + "missing.js"))
            } finally {
                WebPreviewManager.stop("test-project")
            }
            assertNull(WebPreviewManager.current("test-project"))
        } finally {
            WebPreviewManager.stop()
            root.deleteRecursively()
        }
    }

    private fun get(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        return connection.inputStream.bufferedReader().use { it.readText() }
    }

    private fun status(url: String): Int {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        return connection.responseCode
    }
}
