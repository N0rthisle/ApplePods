package io.github.n0rthisle.applepods.bluetooth

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class AACPManagerSmartRoutingTest {
    @Test
    fun outgoingPlaybackRelayUsesExactOpackLengthAndMediaCategory() {
        assertPlaybackRelay(
            streaming = true,
            appAndState = "Vcom.google.ios.youtubeRhostStreamingStateCYES",
            category = byteArrayOf(0x31, 0x2d, 0x01),
        )
    }

    @Test
    fun outgoingIdleRelayUsesExactOpackLengthAndIdleCategory() {
        assertPlaybackRelay(
            streaming = false,
            appAndState = "BNARhostStreamingStateBNO",
            category = byteArrayOf(0x30, 0x64),
        )
    }

    private fun assertPlaybackRelay(streaming: Boolean, appAndState: String, category: ByteArray) {
        val packet = AACPManager().createMediaInformationPacket("11:22:33:44:55:66", "01:02:03:04:05:06", streaming)
        val fields = ("JplayingApp" + appAndState +
            "IbtAddressQ11:22:33:44:55:66FbtNameGAndroidXotherDeviceAudioCategory").encodeToByteArray()
        val body = byteArrayOf(0x01, 0xe5.toByte()) + fields + category

        assertArrayEquals(byteArrayOf(0x10, 0x00, 0x06, 0x05, 0x04, 0x03, 0x02, 0x01), packet.copyOfRange(0, 8))
        assertEquals(body.size, ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN).getShort(8).toInt())
        assertArrayEquals(body, packet.copyOfRange(10, packet.size))
    }

    @Test
    fun audioCategoryOneSignalsPlaybackIntentEvenWhileHostStillReportsNo() {
        val state = parseSmartRoutingPlaybackState(
            "playingAppBNA" +
                "RhostStreamingStateBNO" +
                "XotherDeviceAudioCategory1"
        )

        assertEquals(false, state.hostStreaming)
        assertEquals(1, state.otherDeviceAudioCategory)
        assertEquals(false, state.playingAppActive)
        assertEquals(true, state.hasRemotePlaybackIntent)
    }

    @Test
    fun macBackgroundAudioHintDoesNotPauseLocalPlayback() {
        val state = parseSmartRoutingPlaybackState(
            "JplayingAppa&com.openai.codex.system-audio-spectrumRhostStreamingStateBNO" +
                "IbtAddressQ11:22:33:44:55:66FbtNameCMacXotherDeviceAudioCategory1"
        )
        assertEquals(true, state.hasRemotePlaybackIntent)
        assertEquals(null, state.streamingReport(fromMac = true))
    }

    @Test
    fun macAppChangesDoNotStartOrStopStreamsButConfirmedPlaybackStillDoes() {
        val hint = parseSmartRoutingPlaybackState(
            "JplayingApp`com.bot.pc.doubao.browser.helperRhostStreamingStateBNOXotherDeviceAudioCategory1"
        )
        assertEquals(null, hint.streamingReport(fromMac = true))
        val started = parseSmartRoutingPlaybackState("RhostStreamingStateCYESXotherDeviceAudioCategory1")
        val stopped = parseSmartRoutingPlaybackState("RhostStreamingStateBNOXotherDeviceAudioCategory0")
        assertEquals(true, started.streamingReport(fromMac = true))
        assertEquals(false, stopped.streamingReport(fromMac = true))
    }

    @Test
    fun idleMacDoesNotSignalPlaybackIntent() {
        val state = parseSmartRoutingPlaybackState(
            "playingAppBNA" +
                "RhostStreamingStateBNO" +
                "XotherDeviceAudioCategory0"
        )

        assertEquals(false, state.hostStreaming)
        assertEquals(0, state.otherDeviceAudioCategory)
        assertEquals(false, state.hasRemotePlaybackIntent)
    }

    @Test
    fun explicitHostStreamingYesSignalsPlaybackIntent() {
        val state = parseSmartRoutingPlaybackState(
            "RhostStreamingStateCYES" +
                "XotherDeviceAudioCategory0"
        )

        assertEquals(true, state.hostStreaming)
        assertEquals(true, state.hasRemotePlaybackIntent)
    }

    @Test
    fun unrelatedYesDoesNotOverrideEncodedHostStreamingNo() {
        val state = parseSmartRoutingPlaybackState(
            "unrelatedFieldCYES" +
                "RhostStreamingStateBNO"
        )

        assertEquals(false, state.hostStreaming)
        assertEquals(false, state.hasRemotePlaybackIntent)
    }

    @Test
    fun iPadPlayingAppSignalsPlaybackWhenAudioCategoryIsOmitted() {
        val state = parseSmartRoutingPlaybackState(
            "PlayingAppVcom.apple.mobilesafariRHostStreamingStateBNO" +
                "IbtAddressQ11:22:33:44:55:66FbtNameDiPad"
        )

        assertEquals(false, state.hostStreaming)
        assertEquals(null, state.otherDeviceAudioCategory)
        assertEquals(true, state.playingAppActive)
        assertEquals(true, state.hasRemotePlaybackIntent)
        assertEquals(true, state.streamingReport(fromMac = false))
    }

    @Test
    fun idleIPhoneWithoutAudioCategoryDoesNotSignalPlayback() {
        val state = parseSmartRoutingPlaybackState(
            "PlayingAppBNARHostStreamingStateBNO" +
                "IbtAddressQ11:22:33:44:55:66FbtNameFiPhone"
        )

        assertEquals(false, state.hostStreaming)
        assertEquals(null, state.otherDeviceAudioCategory)
        assertEquals(false, state.playingAppActive)
        assertEquals(false, state.hasRemotePlaybackIntent)
    }

    @Test
    fun explicitIdleAudioCategoryOverridesForegroundAppleApp() {
        val state = parseSmartRoutingPlaybackState(
            "PlayingAppVcom.apple.mobilesafariRHostStreamingStateBNO" +
                "XotherDeviceAudioCategory0"
        )

        assertEquals(false, state.hostStreaming)
        assertEquals(0, state.otherDeviceAudioCategory)
        assertEquals(true, state.playingAppActive)
        assertEquals(false, state.hasRemotePlaybackIntent)
    }
}
