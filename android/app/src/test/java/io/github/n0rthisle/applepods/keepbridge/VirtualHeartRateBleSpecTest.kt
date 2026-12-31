package io.github.n0rthisle.applepods.keepbridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class VirtualHeartRateBleSpecTest {
    private fun parseAdStructures(bytes: ByteArray): Map<Int, ByteArray> {
        val result = LinkedHashMap<Int, ByteArray>()
        var offset = 0
        while (offset < bytes.size) {
            val length = bytes[offset].toInt() and 0xFF
            assertTrue("AD length must be positive", length > 0)
            assertTrue("AD structure exceeds buffer", offset + 1 + length <= bytes.size)
            val type = bytes[offset + 1].toInt() and 0xFF
            val payload = bytes.copyOfRange(offset + 2, offset + 1 + length)
            result[type] = payload
            offset += 1 + length
        }
        assertEquals(bytes.size, offset)
        return result
    }

    @Test
    fun advertisementContainsHeartRateUuidAppearanceAndCompleteName() {
        val adv = VirtualHeartRateBleSpec.buildAdvertisementBytes("AirPods Pro")
        assertTrue("Legacy ADV must fit in 31 bytes", adv.size <= 31)

        val ad = parseAdStructures(adv)
        assertArrayEquals(byteArrayOf(0x06), ad[0x01])
        assertArrayEquals(byteArrayOf(0x0D, 0x18), ad[0x03])
        assertArrayEquals(byteArrayOf(0x40, 0x03), ad[0x19])
        assertEquals("AirPods Pro", String(ad[0x09]!!, StandardCharsets.UTF_8))
        assertFalse(ad.containsKey(0x08))
    }

    @Test
    fun advertisementTruncatesLongMultibyteNameOnUtf8Boundary() {
        val longName = "用户的AirPods Pro 3运动耳机"
        val adv = VirtualHeartRateBleSpec.buildAdvertisementBytes(longName)
        assertTrue("Legacy ADV must fit in 31 bytes", adv.size <= 31)

        val ad = parseAdStructures(adv)
        assertArrayEquals(byteArrayOf(0x0D, 0x18), ad[0x03])
        assertFalse(ad.containsKey(0x09))
        val shortened = String(ad[0x08]!!, StandardCharsets.UTF_8)
        assertTrue(shortened.isNotEmpty())
        assertTrue(longName.startsWith(shortened))
        assertFalse("Must not contain UTF-8 replacement character", shortened.contains('\uFFFD'))
    }

    @Test
    fun heartRateMeasurementEncodesUint8ValuesIncludingHighBpm() {
        for (bpm in listOf(30, 72, 127, 128, 185, 220)) {
            val payload = VirtualHeartRateBleSpec.encodeHeartRateMeasurement(bpm)
            assertEquals(2, payload.size)
            assertEquals(0x06, payload[0].toInt() and 0xFF)
            assertEquals(bpm, payload[1].toInt() and 0xFF)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun heartRateMeasurementRejectsOutOfRangeBpm() {
        VirtualHeartRateBleSpec.encodeHeartRateMeasurement(20)
    }

    @Test
    fun cccdBatteryAndAddressHelpersMatchSpec() {
        assertTrue(VirtualHeartRateBleSpec.isNotificationEnabledValue(byteArrayOf(0x01, 0x00)))
        assertTrue(VirtualHeartRateBleSpec.isNotificationEnabledValue(byteArrayOf(0x02, 0x00)))
        assertFalse(VirtualHeartRateBleSpec.isNotificationEnabledValue(byteArrayOf(0x00, 0x00)))
        assertFalse(VirtualHeartRateBleSpec.isNotificationEnabledValue(null))

        assertArrayEquals(byteArrayOf(100), VirtualHeartRateBleSpec.encodeBatteryLevel(-1))
        assertArrayEquals(byteArrayOf(0), VirtualHeartRateBleSpec.encodeBatteryLevel(0))
        assertArrayEquals(byteArrayOf(82), VirtualHeartRateBleSpec.encodeBatteryLevel(82))
        assertArrayEquals(byteArrayOf(100), VirtualHeartRateBleSpec.encodeBatteryLevel(140))

        assertTrue(VirtualHeartRateBleSpec.isVirtualAddress("02:00:00:00:00:01"))
        assertTrue(VirtualHeartRateBleSpec.isVirtualAddress("02:00:00:00:00:01 "))
        assertFalse(VirtualHeartRateBleSpec.isVirtualAddress("AA:BB:CC:DD:EE:FF"))
        assertFalse(VirtualHeartRateBleSpec.isVirtualAddress(null))
    }
}
