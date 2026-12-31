package io.github.n0rthisle.applepods.utils

import java.io.File
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticLogFilesTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun smallLogPreviewReadsEntireFileWithoutTruncation() {
        val file = temporary.newFile("small.txt")
        file.writeText("第一行\n第二行\n第三行")
        val preview = readLogPreview(file, headMaxBytes = 128, tailMaxBytes = 128)
        assertFalse(preview.truncated)
        assertEquals(0L, preview.omittedBytes)
        assertEquals(listOf("第一行", "第二行", "第三行"), preview.lines)
    }

    @Test fun largeUtf8LogPreviewAvoidsCorruptedCharactersAndIncludesHeadAndTail() {
        val file = temporary.newFile("large.txt")
        val content = buildString {
            appendLine("HEAD_MARKER_开始")
            repeat(400) { appendLine("日志第${it}行：中文多字节测试内容_${"甲乙丙丁".repeat(8)}") }
            appendLine("TAIL_MARKER_结束")
        }
        file.writeText(content)

        val preview = readLogPreview(file, headMaxBytes = 512, tailMaxBytes = 512)
        val joined = preview.lines.joinToString("\n")
        assertTrue(preview.truncated)
        assertTrue(preview.omittedBytes > 0L)
        assertTrue(joined.contains("HEAD_MARKER_开始"))
        assertTrue(joined.contains("TAIL_MARKER_结束"))
        assertTrue(joined.contains("已省略中间"))
        assertFalse(joined.contains('\uFFFD'))
    }

    @Test fun pruneOldLogsEnforcesCountAndSizeBudgetsAndProtectsActiveFile() {
        val dir = temporary.newFolder("logs")
        val files = (1..5).map { idx ->
            File(dir, "log_$idx.txt").apply {
                writeBytes(ByteArray(100) { idx.toByte() })
                setLastModified(idx * 1_000L)
            }
        }
        val activeOldest = files.first()
        val deleted = pruneOldLogs(dir, maxFiles = 3, maxTotalBytes = 250L, keepFile = activeOldest)
        assertTrue(deleted >= 2)
        assertTrue(activeOldest.exists())
        assertTrue(files.last().exists())
        assertTrue(dir.listFiles()!!.size <= 3)
    }

    @Test fun exportLogAsZipCreatesValidArchiveAndCleansPreviousZips() {
        val exportDir = temporary.newFolder("export")
        val staleZip = File(exportDir, "old.zip").apply { writeText("stale") }
        val source = temporary.newFile("airpods_log_test.txt")
        val payload = "ApplePods diagnostic capture\n".repeat(100)
        source.writeText(payload)

        val zip = exportLogAsZip(source, exportDir)
        assertFalse(staleZip.exists())
        assertTrue(zip.isFile)
        assertEquals("airpods_log_test.zip", zip.name)
        ZipFile(zip).use { archive ->
            val entry = archive.getEntry("airpods_log_test.txt")
            assertTrue(entry != null)
            val extracted = archive.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
            assertEquals(payload, extracted)
        }
    }

    @Test fun formatFileSizeUsesHumanReadableUnits() {
        assertEquals("512 B", formatFileSize(512))
        assertEquals("2.0 KB", formatFileSize(2_048))
        assertEquals("1.50 MB", formatFileSize(1_572_864))
    }

    @Test fun crashSummaryCapturesCauseAndStackFrames() {
        val summary = ProcessLifecycleTrace.formatCrashSummary(
            "main",
            RuntimeException("outer\nline", IllegalStateException("inner root")),
        )
        assertTrue(summary.contains("thread=main"))
        assertTrue(summary.contains("java.lang.RuntimeException"))
        assertTrue(summary.contains("java.lang.IllegalStateException"))
        assertFalse(summary.contains('\n'))
    }
}
