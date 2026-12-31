/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.bluetooth

import io.github.n0rthisle.applepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import java.lang.reflect.Proxy
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AACPManagerSessionResetTest {
    @Test fun outgoingCommandsNeverBecomeConfirmedSettings() {
        val manager = AACPManager()

        manager.sendControlCommand(personalizedVolume.value, byteArrayOf(1))
        manager.sendControlCommand(personalizedVolume.value, 2.toByte())
        manager.sendControlCommand(personalizedVolume.value, true)
        manager.sendControlCommand(personalizedVolume.value, 2)

        assertTrue(manager.getConfirmedControlCommandStates().isEmpty())
        manager.receivePacket(controlPacket(personalizedVolume, 1))
        manager.sendControlCommand(personalizedVolume.value, byteArrayOf(2))

        assertArrayEquals(byteArrayOf(1), manager.getConfirmedControlCommandStates()[personalizedVolume])
    }

    @Test fun receivedSettingsAreConfirmedBeforeObserversAreNotified() {
        val manager = AACPManager()
        var calls = 0
        manager.registerControlCommandListener(personalizedVolume, object : AACPManager.ControlCommandListener {
            override fun onControlCommandReceived(controlCommand: AACPManager.ControlCommand) {
                assertArrayEquals(controlCommand.value, manager.getConfirmedControlCommandStates()[personalizedVolume])
                calls++
            }
        })

        manager.receivePacket(controlPacket(personalizedVolume, 1))
        manager.receivePacket(controlPacket(personalizedVolume, 2))

        assertEquals(2, calls)
        assertArrayEquals(byteArrayOf(2), manager.getConfirmedControlCommandStates()[personalizedVolume])
        assertArrayEquals(byteArrayOf(2), manager.getControlCommandStatus(personalizedVolume)?.value)
        assertEquals(1, manager.controlCommandStatusList.size)
    }

    @Test fun controlCommandListenerDistinguishesOutgoingWritesFromConfirmedReports() {
        val manager = AACPManager()
        val listening = ControlCommandIdentifiers.LISTENING_MODE
        val events = mutableListOf<Pair<Int, Boolean>>()
        manager.registerControlCommandListener(listening, object : AACPManager.ControlCommandListener {
            override fun onControlCommandReceived(controlCommand: AACPManager.ControlCommand) {
                events += controlCommand.value.first().toInt() to controlCommand.confirmedByAirPods
            }
        })

        manager.sendControlCommand(listening.value, 2.toByte())
        assertTrue(events.isNotEmpty())
        assertTrue(events.all { it == (2 to false) })
        assertTrue(manager.getConfirmedControlCommandStates().isEmpty())

        events.clear()
        manager.receivePacket(controlPacket(listening, 3))

        assertEquals(listOf(3 to true), events)
        assertArrayEquals(byteArrayOf(3), manager.getConfirmedControlCommandStates()[listening])
    }

    @Test fun ownershipCacheTracksConfirmedTransitionsWithoutInitialOrDuplicateLoss() {
        val manager = AACPManager()
        val ownership = ControlCommandIdentifiers.OWNS_CONNECTION
        val changes = mutableListOf<Boolean>()
        val callback = AACPManager.PacketCallback::class.java
        manager.setPacketCallback(Proxy.newProxyInstance(callback.classLoader, arrayOf(callback)) { _, method, args ->
            if (method.name == "onOwnershipChangeReceived") {
                val owns = args[0] as Boolean
                assertEquals(owns, manager.owns)
                assertArrayEquals(
                    byteArrayOf(if (owns) 1 else 0), manager.getControlCommandStatus(ownership)?.value
                )
                changes += owns
            }
            null
        } as AACPManager.PacketCallback)

        manager.receivePacket(controlPacket(ownership, 0))
        assertArrayEquals(byteArrayOf(0), manager.getControlCommandStatus(ownership)?.value)
        manager.sendControlCommand(ownership.value, 1)
        assertFalse(manager.owns)
        repeat(2) { manager.receivePacket(controlPacket(ownership, 1)) }
        assertTrue(manager.owns)
        repeat(2) { manager.receivePacket(controlPacket(ownership, 0)) }

        assertFalse(manager.owns)
        assertEquals(listOf(true, false), changes)
        assertArrayEquals(byteArrayOf(0), manager.getConfirmedControlCommandStates()[ownership])
        assertEquals(1, manager.controlCommandStatusList.size)
    }

    @Test fun confirmedSettingsAreIsolatedFromMutableProtocolAndReturnedArrays() {
        val manager = AACPManager()
        manager.registerControlCommandListener(personalizedVolume, object : AACPManager.ControlCommandListener {
            override fun onControlCommandReceived(controlCommand: AACPManager.ControlCommand) {
                controlCommand.value[0] = 2
            }
        })
        manager.receivePacket(controlPacket(personalizedVolume, 1))
        val returned = manager.getConfirmedControlCommandStates()
        assertArrayEquals(byteArrayOf(1), returned[personalizedVolume])

        returned.getValue(personalizedVolume)[0] = 3

        assertArrayEquals(byteArrayOf(1), manager.getConfirmedControlCommandStates()[personalizedVolume])
    }

    @Test fun disconnectClearsConfirmedSettingsForTheNextSession() {
        val manager = AACPManager()
        manager.receivePacket(controlPacket(personalizedVolume, 1))

        manager.disconnected()

        assertTrue(manager.getConfirmedControlCommandStates().isEmpty())
        manager.receivePacket(controlPacket(personalizedVolume, 2))
        assertArrayEquals(byteArrayOf(2), manager.getConfirmedControlCommandStates()[personalizedVolume])
    }

    @Test fun registeredControlObserverReceivesTheNextSessionsPackets() {
        val manager = AACPManager()
        val received = mutableListOf<Int>()
        manager.registerControlCommandListener(personalizedVolume, observer(received))
        manager.receivePacket(controlPacket(personalizedVolume, 0))
        assertTrue(received.isNotEmpty())
        assertTrue(received.all { it == 0 })

        manager.disconnected()
        received.clear()
        manager.receivePacket(controlPacket(personalizedVolume, 1))

        assertTrue(received.isNotEmpty())
        assertTrue(received.all { it == 1 })
        assertArrayEquals(byteArrayOf(1), manager.getControlCommandStatus(personalizedVolume)?.value)
    }

    @Test fun explicitUnregisterStopsCallbacksAfterSessionReset() {
        val manager = AACPManager()
        val received = mutableListOf<Int>()
        val listener = observer(received)
        manager.registerControlCommandListener(personalizedVolume, listener)
        manager.receivePacket(controlPacket(personalizedVolume, 0))
        assertTrue(received.isNotEmpty())

        manager.disconnected()
        manager.unregisterControlCommandListener(personalizedVolume, listener)
        received.clear()
        manager.receivePacket(controlPacket(personalizedVolume, 1))

        assertTrue(received.isEmpty())
        assertArrayEquals(byteArrayOf(1), manager.getControlCommandStatus(personalizedVolume)?.value)
    }

    @Test fun repeatedDisconnectsDoNotEmitOrMultiplyObserverCallbacks() {
        val manager = AACPManager()
        val received = mutableListOf<Int>()
        manager.registerControlCommandListener(personalizedVolume, observer(received))
        manager.receivePacket(controlPacket(personalizedVolume, 0))
        val callbacksPerPacket = received.size
        assertTrue(callbacksPerPacket > 0)
        received.clear()

        repeat(3) { manager.disconnected() }
        assertTrue(received.isEmpty())
        manager.receivePacket(controlPacket(personalizedVolume, 1))

        assertEquals(callbacksPerPacket, received.size)
        assertTrue(received.all { it == 1 })
    }

    @Test fun headphoneAccommodationReadbackDecodesPhoneAndMediaIndependently() {
        val manager = AACPManager()
        val packet = byteArrayOf(4, 0, 4, 0, 0x53, 0, 0x84.toByte(), 0, 2, 2, 1, 2)
            .copyOf(140)

        manager.receivePacket(packet)
        assertTrue(manager.eqOnPhone)
        assertFalse(manager.eqOnMedia)

        packet[10] = 2
        packet[11] = 1
        manager.receivePacket(packet)
        assertFalse(manager.eqOnPhone)
        assertTrue(manager.eqOnMedia)
    }

    @Test fun connectedDeviceRefreshRetainsTheTypeOnlyForMatchingDevices() {
        val manager = AACPManager()
        manager.receivePacket(connectedDevicePacket(1))
        manager.connectedDevices.single().type = "Mac"

        manager.receivePacket(connectedDevicePacket(1))
        assertEquals("Mac", manager.connectedDevices.single().type)

        manager.receivePacket(connectedDevicePacket(2))
        assertNull(manager.connectedDevices.single().type)
    }

    @Test fun disconnectClearsOwnershipControlCachesDevicesAndLocalAudioRoute() {
        val manager = AACPManager()
        manager.receivePacket(controlPacket(personalizedVolume, 1))
        manager.receivePacket(controlPacket(ControlCommandIdentifiers.OWNS_CONNECTION, 1))
        manager.receivePacket(connectedDevicePacket(1))
        manager.receivePacket(connectedDevicePacket(2))
        manager.receivePacket(audioSourcePacket())
        assertTrue(manager.owns)
        assertTrue(manager.controlCommandStatusList.isNotEmpty())
        assertTrue(manager.oldConnectedDevices.isNotEmpty())
        assertTrue(manager.connectedDevices.isNotEmpty())
        assertTrue(manager.hasLocalHeartRateRoute(localMac))
        assertEquals(localMac, manager.audioSource?.mac)

        manager.disconnected()

        assertFalse(manager.owns)
        assertTrue(manager.controlCommandStatusList.isEmpty())
        assertTrue(manager.oldConnectedDevices.isEmpty())
        assertTrue(manager.connectedDevices.isEmpty())
        assertFalse(manager.hasLocalHeartRateRoute(localMac))
        assertNull(manager.audioSource)
    }

    @Test fun disconnectResetsHeartRateServiceFallbackForTheNextSession() {
        val manager = AACPManager()
        assertEquals(20, manager.prepareHeartRateSamplingSession().serviceId)
        assertEquals(19, manager.advanceHeartRateServiceFallback().serviceId)

        manager.disconnected()

        assertEquals(20, manager.prepareHeartRateSamplingSession().serviceId)
    }

    private fun observer(received: MutableList<Int>) = object : AACPManager.ControlCommandListener {
        override fun onControlCommandReceived(controlCommand: AACPManager.ControlCommand) {
            received += controlCommand.value.first().toInt()
        }
    }

    private fun controlPacket(identifier: ControlCommandIdentifiers, value: Int): ByteArray =
        byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x09, 0x00, identifier.value,
            value.toByte(), 0x00, 0x00, 0x00)

    private fun connectedDevicePacket(lastMacByte: Int): ByteArray =
        byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x2E, 0x00, 0x00, 0x00, 0x01,
            0x11, 0x22, 0x33, 0x44, 0x55, lastMacByte.toByte(), 0x00, 0x00)

    private fun audioSourcePacket(): ByteArray =
        byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x0E, 0x00,
            0x66, 0x55, 0x44, 0x33, 0x22, 0x11, 0x02)

    private val personalizedVolume = ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG
    private val localMac = "11:22:33:44:55:66"
}
