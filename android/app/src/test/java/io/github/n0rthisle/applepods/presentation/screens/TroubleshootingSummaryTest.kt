package io.github.n0rthisle.applepods.presentation.screens

import io.github.n0rthisle.applepods.utils.LogCollector
import org.junit.Assert.assertEquals
import org.junit.Test

class TroubleshootingSummaryTest {
    @Test fun mapsRootFailuresAndNotificationStopClearly() {
        assertEquals(
            "采集失败：未获得 Root 权限",
            LogCollector.CaptureResult(null, LogCollector.Status.FAILED, "root_unavailable:denied", 0).summaryText(),
        )
        assertEquals(
            "采集失败：等待 Root 授权超时",
            LogCollector.CaptureResult(null, LogCollector.Status.FAILED, "root_timeout:timeout", 0).summaryText(),
        )
        assertEquals(
            "采集已停止，日志已保存",
            LogCollector.CaptureResult(null, LogCollector.Status.COMPLETE, "notification_stop", 42).summaryText(),
        )
    }
}
