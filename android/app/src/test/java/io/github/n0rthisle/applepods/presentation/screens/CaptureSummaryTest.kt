package io.github.n0rthisle.applepods.presentation.screens

import io.github.n0rthisle.applepods.utils.LogCollector
import io.github.n0rthisle.applepods.utils.LogCollector.CaptureResult
import io.github.n0rthisle.applepods.utils.LogCollector.Status
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureSummaryTest {
    private val log = File("capture.txt")

    @Test fun stopDuringStartupReportsSavedSnapshots() {
        val status = LogCollector.stoppedStatus(liveConfirmed = false, stopMarkerObserved = false)
        assertEquals(Status.PARTIAL, status)
        val result = CaptureResult(log, status, "stopped_before_logcat_start:user_stop", 0)
        assertEquals("采集已停止，已保存部分日志", result.summaryText())
    }

    @Test fun stopWithoutReadyMarkerDoesNotClaimCompleteCapture() {
        val status = LogCollector.stoppedStatus(liveConfirmed = false, stopMarkerObserved = true)
        assertEquals(Status.PARTIAL, status)
        assertEquals("采集已停止，已保存部分日志", CaptureResult(log, status, "user_stop", 5).summaryText())
    }

    @Test fun stopAfterBothMarkersReportsSavedLog() {
        val status = LogCollector.stoppedStatus(liveConfirmed = true, stopMarkerObserved = true)
        assertEquals(Status.COMPLETE, status)
        assertEquals("采集已停止，日志已保存", CaptureResult(log, status, "user_stop", 10).summaryText())
    }

    @Test fun savedFileDoesNotHideTimeoutOrWriteFailure() {
        val timeout = CaptureResult(log, Status.FAILED, "stop_drain_timeout:user_stop", 0)
        assertEquals("采集失败：结束采集超时", timeout.summaryText())
        val partial = CaptureResult(File("capture.partial.txt"), Status.PARTIAL, "finalization_failed:IO", 4)
        assertEquals("采集部分完成：日志未能完整保存", partial.summaryText())
    }

    @Test fun formatsCaptureDurationAsMinutesSecondsAndHours() {
        assertEquals("00:00", formatCaptureDuration(-500L))
        assertEquals("00:00", formatCaptureDuration(999L))
        assertEquals("00:05", formatCaptureDuration(5_000L))
        assertEquals("01:23", formatCaptureDuration(83_400L))
        assertEquals("59:59", formatCaptureDuration(3_599_999L))
        assertEquals("01:00:00", formatCaptureDuration(3_600_000L))
        assertEquals("01:02:03", formatCaptureDuration(3_723_000L))
    }
}
