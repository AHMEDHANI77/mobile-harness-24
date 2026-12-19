package com.jarves.mh.codebridge.changes

enum class CodeBridgeDiffLineType { CONTEXT, ADDITION, DELETION, INFO }

data class CodeBridgeDiffLine(
    val type: CodeBridgeDiffLineType,
    val text: String,
    val oldLine: Int? = null,
    val newLine: Int? = null,
)

data class CodeBridgeDiff(
    val lines: List<CodeBridgeDiffLine>,
    val additions: Int,
    val deletions: Int,
    val truncated: Boolean = false,
)

/** Small, bounded line diff for preview. It never writes files. */
object CodeBridgeDiffBuilder {
    private const val MAX_DP_LINES = 900
    private const val MAX_RENDERED_LINES = 1_200

    fun build(oldText: String?, newText: String?): CodeBridgeDiff {
        val oldLines = splitLines(oldText.orEmpty())
        val newLines = splitLines(newText.orEmpty())
        var prefix = 0
        while (prefix < oldLines.size && prefix < newLines.size && oldLines[prefix] == newLines[prefix]) {
            prefix++
        }
        var oldEnd = oldLines.size
        var newEnd = newLines.size
        while (oldEnd > prefix && newEnd > prefix && oldLines[oldEnd - 1] == newLines[newEnd - 1]) {
            oldEnd--
            newEnd--
        }
        val oldMiddle = oldLines.subList(prefix, oldEnd)
        val newMiddle = newLines.subList(prefix, newEnd)
        val result = mutableListOf<CodeBridgeDiffLine>()
        fun contextRange(lines: List<String>, startIndex: Int, isOld: Boolean, limit: Int) {
            lines.take(limit).forEachIndexed { offset, line ->
                result += CodeBridgeDiffLine(
                    CodeBridgeDiffLineType.CONTEXT,
                    line,
                    oldLine = if (isOld) startIndex + offset + 1 else null,
                    newLine = if (isOld) null else startIndex + offset + 1,
                )
            }
        }
        // Keep a little context around the changed region.
        val contextBefore = minOf(prefix, 3)
        contextRange(oldLines.subList(prefix - contextBefore, prefix), prefix - contextBefore, true, contextBefore)

        var additions = 0
        var deletions = 0
        var truncated = false
        if (oldMiddle.size <= MAX_DP_LINES && newMiddle.size <= MAX_DP_LINES) {
            val dp = Array(oldMiddle.size + 1) { IntArray(newMiddle.size + 1) }
            for (i in oldMiddle.indices.reversed()) {
                for (j in newMiddle.indices.reversed()) {
                    dp[i][j] = if (oldMiddle[i] == newMiddle[j]) {
                        dp[i + 1][j + 1] + 1
                    } else {
                        maxOf(dp[i + 1][j], dp[i][j + 1])
                    }
                }
            }
            var i = 0
            var j = 0
            while (i < oldMiddle.size || j < newMiddle.size) {
                when {
                    i < oldMiddle.size && j < newMiddle.size && oldMiddle[i] == newMiddle[j] -> {
                        result += CodeBridgeDiffLine(
                            CodeBridgeDiffLineType.CONTEXT, oldMiddle[i],
                            oldLine = prefix + i + 1, newLine = prefix + j + 1,
                        )
                        i++; j++
                    }
                    j < newMiddle.size && (i == oldMiddle.size || dp[i][j + 1] >= dp[i + 1][j]) -> {
                        result += CodeBridgeDiffLine(
                            CodeBridgeDiffLineType.ADDITION, newMiddle[j], newLine = prefix + j + 1,
                        )
                        additions++; j++
                    }
                    else -> {
                        result += CodeBridgeDiffLine(
                            CodeBridgeDiffLineType.DELETION, oldMiddle[i], oldLine = prefix + i + 1,
                        )
                        deletions++; i++
                    }
                }
            }
        } else {
            truncated = true
            oldMiddle.take(MAX_RENDERED_LINES / 2).forEachIndexed { offset, line ->
                result += CodeBridgeDiffLine(CodeBridgeDiffLineType.DELETION, line, oldLine = prefix + offset + 1)
            }
            newMiddle.take(MAX_RENDERED_LINES / 2).forEachIndexed { offset, line ->
                result += CodeBridgeDiffLine(CodeBridgeDiffLineType.ADDITION, line, newLine = prefix + offset + 1)
            }
            deletions = oldMiddle.size
            additions = newMiddle.size
            result += CodeBridgeDiffLine(
                CodeBridgeDiffLineType.INFO,
                "Diff truncated because the changed region is large.",
            )
        }
        val suffixStart = oldEnd
        val contextAfter = minOf(oldLines.size - suffixStart, 3)
        contextRange(oldLines.subList(suffixStart, suffixStart + contextAfter), suffixStart, true, contextAfter)
        val rendered = if (result.size > MAX_RENDERED_LINES) {
            truncated = true
            result.take(MAX_RENDERED_LINES) + CodeBridgeDiffLine(
                CodeBridgeDiffLineType.INFO,
                "Diff preview truncated; the full file content is still validated before apply.",
            )
        } else {
            result
        }
        return CodeBridgeDiff(rendered, additions, deletions, truncated)
    }

    private fun splitLines(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val lines = normalized.split('\n')
        return if (normalized.endsWith('\n')) lines.dropLast(1) else lines
    }
}
