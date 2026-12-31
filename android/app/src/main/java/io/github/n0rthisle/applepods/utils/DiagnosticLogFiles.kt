/* Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.utils

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal data class LogPreview(
    val lines: List<String>,
    val truncated: Boolean,
    val omittedBytes: Long,
    val totalBytes: Long,
)

internal fun formatFileSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1_024L -> "$safe B"
        safe < 1_024L * 1_024L -> String.format(Locale.US, "%.1f KB", safe / 1_024.0)
        else -> String.format(Locale.US, "%.2f MB", safe / (1_024.0 * 1_024.0))
    }
}

/**
 * Reads a bounded UTF-8 preview (head + tail) so multi-megabyte captures never OOM or freeze the UI.
 */
internal fun readLogPreview(
    file: File,
    headMaxBytes: Int = 48_000,
    tailMaxBytes: Int = 48_000,
): LogPreview {
    require(headMaxBytes > 0 && tailMaxBytes > 0)
    if (!file.isFile) return LogPreview(emptyList(), truncated = false, omittedBytes = 0L, totalBytes = 0L)
    val total = file.length()
    if (total <= headMaxBytes.toLong() + tailMaxBytes.toLong()) {
        val text = file.readText(Charsets.UTF_8)
        return LogPreview(
            lines = if (text.isEmpty()) emptyList() else text.lines(),
            truncated = false,
            omittedBytes = 0L,
            totalBytes = total,
        )
    }

    var headBytesUsed = 0L
    var tailBytesUsed = 0L
    val headText: String
    val tailText: String

    RandomAccessFile(file, "r").use { raf ->
        val headBuf = ByteArray(headMaxBytes)
        val headRead = raf.read(headBuf).coerceAtLeast(0)
        val headValidEnd = trimTrailingIncompleteUtf8(headBuf, headRead)
        val headLineEnd = findLastNewline(headBuf, headValidEnd).takeIf { it > 0 } ?: headValidEnd
        headBytesUsed = headLineEnd.toLong()
        headText = String(headBuf, 0, headLineEnd, Charsets.UTF_8).trimEnd('\n', '\r')

        val tailStart = (total - tailMaxBytes).coerceAtLeast(headBytesUsed)
        val tailLen = (total - tailStart).toInt().coerceAtLeast(0)
        val tailBuf = ByteArray(tailLen)
        raf.seek(tailStart)
        val tailRead = raf.read(tailBuf).coerceAtLeast(0)
        var tailOffset = skipLeadingUtf8Continuations(tailBuf, tailRead)
        if (tailStart > headBytesUsed) {
            val firstNewline = findFirstNewline(tailBuf, tailOffset, tailRead)
            if (firstNewline in tailOffset until tailRead - 1) {
                tailOffset = firstNewline + 1
            }
        }
        tailBytesUsed = (tailRead - tailOffset).coerceAtLeast(0).toLong()
        tailText = String(tailBuf, tailOffset, (tailRead - tailOffset).coerceAtLeast(0), Charsets.UTF_8)
            .trimStart('\n', '\r')
    }

    val omitted = (total - headBytesUsed - tailBytesUsed).coerceAtLeast(0L)
    val lines = buildList {
        if (headText.isNotEmpty()) addAll(headText.lines())
        add("")
        add(
            "…… 已省略中间 ${formatFileSize(omitted)}（完整日志共 ${formatFileSize(total)}，请通过下方“分享”或“保存”查看）……"
        )
        add("")
        if (tailText.isNotEmpty()) addAll(tailText.lines())
    }
    return LogPreview(lines = lines, truncated = true, omittedBytes = omitted, totalBytes = total)
}

/**
 * Keeps saved logs within count and total-size budgets, deleting oldest files first.
 */
internal fun pruneOldLogs(
    directory: File,
    maxFiles: Int = 12,
    maxTotalBytes: Long = 64L * 1024 * 1024,
    keepFile: File? = null,
): Int {
    if (!directory.isDirectory) return 0
    val candidates = directory.listFiles()
        ?.filter { it.isFile && it.name.endsWith(".txt") }
        ?.sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
        ?: return 0

    var keptCount = 0
    var keptBytes = 0L
    var deleted = 0
    val keepPath = keepFile?.absolutePath
    for (file in candidates) {
        if (keepPath != null && file.absolutePath == keepPath) {
            keptCount++
            keptBytes += file.length()
            continue
        }
        val size = file.length()
        val exceedsCount = keptCount >= maxFiles
        val exceedsBytes = keptCount > 0 && keptBytes + size > maxTotalBytes
        if (exceedsCount || exceedsBytes) {
            if (file.delete()) deleted++
        } else {
            keptCount++
            keptBytes += size
        }
    }
    return deleted
}

/**
 * Compresses a log file into a temporary .zip in [exportDir] for fast sharing.
 */
internal fun exportLogAsZip(sourceFile: File, exportDir: File): File {
    check(sourceFile.isFile) { "Log file does not exist" }
    check(exportDir.isDirectory || exportDir.mkdirs()) { "Unable to create log export directory" }
    exportDir.listFiles()?.filter { it.isFile && it.name.endsWith(".zip") }?.forEach { it.delete() }
    val zipFile = File(exportDir, "${sourceFile.nameWithoutExtension}.zip")
    ZipOutputStream(FileOutputStream(zipFile).buffered()).use { zip ->
        zip.putNextEntry(ZipEntry(sourceFile.name))
        FileInputStream(sourceFile).use { input ->
            val buffer = ByteArray(8_192)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                zip.write(buffer, 0, read)
            }
        }
        zip.closeEntry()
    }
    return zipFile
}

private fun trimTrailingIncompleteUtf8(bytes: ByteArray, length: Int): Int {
    if (length <= 0) return 0
    var index = length - 1
    var continuations = 0
    while (index >= 0 && (bytes[index].toInt() and 0xC0) == 0x80) {
        continuations++
        index--
    }
    if (index < 0) return 0
    val lead = bytes[index].toInt() and 0xFF
    val expectedTotal = when {
        lead and 0x80 == 0 -> 1
        lead and 0xE0 == 0xC0 -> 2
        lead and 0xF0 == 0xE0 -> 3
        lead and 0xF8 == 0xF0 -> 4
        else -> return index
    }
    val actualTotal = 1 + continuations
    return if (actualTotal < expectedTotal) index else length
}

private fun skipLeadingUtf8Continuations(bytes: ByteArray, length: Int): Int {
    var offset = 0
    while (offset < length && (bytes[offset].toInt() and 0xC0) == 0x80) {
        offset++
    }
    return offset
}

private fun findLastNewline(bytes: ByteArray, length: Int): Int {
    for (i in length - 1 downTo 0) {
        if (bytes[i] == '\n'.code.toByte()) return i + 1
    }
    return -1
}

private fun findFirstNewline(bytes: ByteArray, start: Int, length: Int): Int {
    for (i in start until length) {
        if (bytes[i] == '\n'.code.toByte()) return i
    }
    return -1
}
