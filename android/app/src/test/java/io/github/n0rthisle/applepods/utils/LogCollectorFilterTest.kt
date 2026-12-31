package io.github.n0rthisle.applepods.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogCollectorFilterTest {
    private val filteredSystemUids = setOf("1000", "1041")

    @Test
    fun keepsMiLinkMirrorEvenWithSharedSystemUid() {
        assertTrue(keep(line(uid = "1000", tag = "ApplePodsMiLink", message = "State updated")))
        assertTrue(keep(line(uid = "10500", tag = "ApplePodsMiLink", message = "ANC selection confirmed")))
        assertTrue(keep(line(uid = "1000", tag = "am_crash", message = "com.milink.service")))
        assertTrue(keep(line(uid = "1000", tag = "am_proc_died", message = "com.xiaomi.mibrain.speech")))
        assertTrue(keep(line(uid = "1000", tag = "am_proc_died", message = "com.xiaomi.bluetooth")))
    }

    @Test
    fun keepsAllApplePodsHookAndPopupTagsAcrossUids() {
        val retained = setOf("1000", "1002", "10505")
        val tags = listOf(
            "ApplePodsXiaomiFix",
            "ApplePodsNativePopup",
            "ApplePodsConnection",
            "ApplePodsHook",
            "ApplePodsKeepHR",
            "ApplePodsMiLink",
        )
        for (tag in tags) {
            assertTrue("Expected $tag under system UID", LogCollector.shouldKeepLogLine(line("1000", tag = tag), filteredSystemUids, retained))
            assertTrue("Expected $tag under independent UID", LogCollector.shouldKeepLogLine(line("10099", tag = tag), filteredSystemUids, retained))
        }
    }

    @Test
    fun keepsApplePodsAndBluetoothLinesWithoutTagFiltering() {
        assertTrue(keep(line(uid = "10402", tag = "AirPodsService")))
        assertTrue(keep(line(uid = "10402", tag = "NotificationAnnounceTrace")))
        assertTrue(keep(line(uid = "1002", tag = "BluetoothMcpService")))
    }

    @Test
    fun keepsRelevantSystemAudioAndSpatializerTags() {
        assertTrue(keep(line(uid = "1000", tag = "AS.AudioDeviceBroker")))
        assertTrue(keep(line(uid = "1000", tag = "MediaFocusControl")))
        assertTrue(keep(line(uid = "1041", tag = "AudioFlinger")))
        assertTrue(keep(line(uid = "1000", tag = "SpatializerPoseController")))
    }

    @Test
    fun dropsNoisySystemAndAudioserverTags() {
        assertFalse(keep(line(uid = "1000", tag = "SurfaceFlinger")))
        assertFalse(keep(line(uid = "1000", tag = "MiSensorServiceImpl")))
        assertFalse(keep(line(uid = "1041", priority = "D", tag = "PAL")))
    }

    @Test
    fun keepsOnlyPalWarningsAndErrors() {
        assertTrue(keep(line(uid = "1041", priority = "W", tag = "PAL")))
        assertTrue(keep(line(uid = "1041", priority = "E", tag = "PAL")))
        assertFalse(keep(line(uid = "1041", priority = "I", tag = "PAL")))
    }

    @Test
    fun keepsOnlyRelevantActivityManagerLifecycleEvents() {
        assertTrue(
            keep(
                line(
                    uid = "1000",
                    tag = "ActivityManager",
                    message = "Process io.github.n0rthisle.applepods has died"
                )
            )
        )
        assertFalse(
            keep(
                line(
                    uid = "1000",
                    tag = "ActivityManager",
                    message = "Process org.example.unrelated has died"
                )
            )
        )
    }

    @Test
    fun keepsLogcatSectionHeadersAndDiagnostics() {
        assertTrue(keep("--------- beginning of main"))
        assertTrue(keep("logcat: unexpected diagnostic output"))
    }

    @Test fun retainsRootHelpersButNotUnrelatedRootCommands() {
        val retained = setOf("1000", "10505")
        for (uid in listOf("0", "root")) {
            assertTrue(LogCollector.shouldKeepLogLine(line(uid, tag = "RootAvrcpTrace"), filteredSystemUids, retained))
            assertTrue(LogCollector.shouldKeepLogLine(line(uid, tag = "ApplePodsSpectrum"), filteredSystemUids, retained))
            assertFalse(LogCollector.shouldKeepLogLine(line(uid, tag = "adbd"), filteredSystemUids, retained))
        }
        assertFalse(LogCollector.shouldKeepLogLine(line("10600", tag = "RootAvrcpTrace"), filteredSystemUids, retained))
        assertTrue(LogCollector.shouldKeepLogLine(line("u0_a505", tag = "ApplePodsProcess"), filteredSystemUids, retained))
    }

    @Test fun parsesSymbolicNonStandardUidsForCrossUidBluetoothTags() {
        val retained = setOf("1000", "10505")
        assertTrue(LogCollector.shouldKeepLogLine(line("media", tag = "bt_a2dp_hw"), filteredSystemUids, retained))
        assertTrue(LogCollector.shouldKeepLogLine(line("vendor_bt", tag = "vendor.qti.bluetooth"), filteredSystemUids, retained))
        assertFalse(LogCollector.shouldKeepLogLine(line("media", tag = "NuPlayerDriver"), filteredSystemUids, retained))
    }

    @Test fun restrictsWarnOnlyUidsToWarningsAndErrors() {
        val retained = setOf("1000", "10505", "10777")
        val warnOnly = setOf("10777")
        assertFalse(LogCollector.shouldKeepLogLine(line("10777", priority = "D", tag = "XiaoAiTts", message = "speak secret"), filteredSystemUids, retained, warnOnly))
        assertFalse(LogCollector.shouldKeepLogLine(line("10777", priority = "I", tag = "XiaoAiTts", message = "speak secret"), filteredSystemUids, retained, warnOnly))
        assertTrue(LogCollector.shouldKeepLogLine(line("10777", priority = "W", tag = "XiaoAiTts", message = "engine timeout"), filteredSystemUids, retained, warnOnly))
        assertTrue(LogCollector.shouldKeepLogLine(line("10777", priority = "E", tag = "XiaoAiTts", message = "synth failed"), filteredSystemUids, retained, warnOnly))
    }

    @Test fun retainsSystemRestartCallerAndListenerBindingErrors() {
        for (tag in listOf("ActivityTaskManager", "am_proc_start", "am_schedule_service_restart")) {
            assertTrue(keep(line("1000", tag = tag, message = "io.github.n0rthisle.applepods caller=android reason=bound-service")))
            assertFalse(keep(line("1000", tag = tag, message = "org.example.unrelated")))
        }
        assertTrue(keep(line("1000", tag = "NotificationListeners", message = "Service not registered")))
    }

    @Test fun exactPackageUidParsingIgnoresSubstringMatches() {
        val output = """
            package:com.android.bluetoothmidiservice uid:10099
            package:com.android.bluetooth.services uid:10100
            package:com.android.bluetooth uid:1002
        """.trimIndent()
        assertEquals("1002", LogCollector.parseExactPackageUid(output, "com.android.bluetooth"))
        assertNull(LogCollector.parseExactPackageUid("package:com.android.bluetoothmidiservice uid:10099", "com.android.bluetooth"))
    }

    @Test fun crashBufferFilteringRetainsRelevantStacksAndDropsUnrelatedApps() {
        val raw = """
            --------- beginning of crash
            12-30 10:00:00.001 10999 4001 4001 E AndroidRuntime: FATAL EXCEPTION: main
            12-30 10:00:00.002 10999 4001 4001 E AndroidRuntime: Process: com.example.unrelated, PID: 4001
            12-30 10:00:00.003 10999 4001 4001 E AndroidRuntime: java.lang.RuntimeException: boom
            12-30 10:01:00.001 10505 5002 5002 E AndroidRuntime: FATAL EXCEPTION: main
            12-30 10:01:00.002 10505 5002 5002 E AndroidRuntime: Process: io.github.n0rthisle.applepods, PID: 5002
            12-30 10:01:00.003 10505 5002 5002 E AndroidRuntime: java.lang.IllegalStateException: test
        """.trimIndent()
        val filtered = LogCollector.filterCrashBuffer(raw, listOf("io.github.n0rthisle.applepods"))
        assertTrue(filtered.contains("java.lang.IllegalStateException: test"))
        assertFalse(filtered.contains("com.example.unrelated"))
        assertFalse(filtered.contains("java.lang.RuntimeException: boom"))
    }

    private fun keep(value: String): Boolean =
        LogCollector.shouldKeepLogLine(value, filteredSystemUids)

    private fun line(
        uid: String,
        priority: String = "D",
        tag: String,
        message: String = "message"
    ): String = "08-20 14:14:44.220 $uid 2692 5223 $priority $tag: $message"
}
