package io.github.n0rthisle.applepods.bluetooth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AACPManagerProximityPrivacyTest {
    @Test fun suppressesRawPacketLoggingForProximityKeysResponse() {
        val manager = AACPManager()
        val proximityResponse = byteArrayOf(
            0x04, 0x00, 0x04, 0x00,
            AACPManager.Companion.Opcodes.PROXIMITY_KEYS_RSP, 0x00,
            0x01, // key count
            0x01, 0x00, 0x04, 0x00, // key type=1, len=4
            0x11, 0x22, 0x33, 0x44,
        )
        assertTrue(manager.receivePacket(proximityResponse))
    }

    @Test fun doesNotSuppressOrdinaryControlCommandPacket() {
        val manager = AACPManager()
        val controlPacket = byteArrayOf(
            0x04, 0x00, 0x04, 0x00,
            AACPManager.Companion.Opcodes.CONTROL_COMMAND, 0x00,
            0x0D, 0x01, 0x00, 0x00, 0x00,
        )
        assertFalse(manager.receivePacket(controlPacket))
    }
}
