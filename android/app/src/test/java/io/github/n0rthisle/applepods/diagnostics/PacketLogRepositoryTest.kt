package io.github.n0rthisle.applepods.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PacketLogRepositoryTest {
    @Test fun recordsOrderedTimestampedHexWithoutMutatingCallerBuffer() {
        var now = 1_000L
        PacketLogRepository(maxEntries = 4, clockMillis = { now }).use { repository ->
            val packet = byteArrayOf(0, 0x0a, 0x7f, 0x80.toByte(), 0xff.toByte())
            repository.record(packet, "AirPods")
            packet.fill(0)
            now = 2_000L
            repository.record(byteArrayOf(0x01), "AirPods")

            assertEquals(
                listOf(
                    "atMs=1000 AirPods: 00 0A 7F 80 FF",
                    "atMs=2000 AirPods: 01",
                ),
                repository.snapshot(),
            )
        }
    }

    @Test fun keepsDuplicatePacketsAndEvictsOldestBeyondCapacity() {
        var now = 10L
        PacketLogRepository(maxEntries = 3, clockMillis = { now++ }).use { repository ->
            listOf(1, 2, 1, 3).forEach { repository.record(byteArrayOf(it.toByte()), "AirPods") }
            assertEquals(
                listOf(
                    "atMs=11 AirPods: 02",
                    "atMs=12 AirPods: 01",
                    "atMs=13 AirPods: 03",
                ),
                repository.snapshot(),
            )
        }
    }

    @Test fun clearAndCloseDropHistoryAndIgnoreSubsequentWrites() {
        val repository = PacketLogRepository(maxEntries = 4, clockMillis = { 42L })
        repository.record(byteArrayOf(1), "AirPods")
        repository.clear()
        assertTrue(repository.snapshot().isEmpty())

        repository.record(byteArrayOf(2), "AirPods")
        repository.close()
        repository.record(byteArrayOf(3), "AirPods")
        assertTrue(repository.snapshot().isEmpty())
    }
}
