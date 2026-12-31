/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.milink

import io.github.n0rthisle.applepods.bluetooth.AacpConnectionSnapshot
import io.github.n0rthisle.applepods.data.Battery
import io.github.n0rthisle.applepods.data.BatteryComponent
import io.github.n0rthisle.applepods.data.BatteryStatus
import io.github.n0rthisle.applepods.utils.SpatialAudioMode
import io.github.n0rthisle.applepods.utils.SpatialAudioRootState
import java.util.ArrayDeque
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MiLinkAirPodsBridgeTest {
    @Test
    fun `forwards each selectable ANC mode with its captured session`() {
        Fixture().use { fixture ->
            fixture.start()
            listOf(2, 3, 4).forEach { fixture.transport.receive(request(ANC, it)) }

            assertEquals(listOf(2, 3, 4), fixture.controls.ancExecuted.map { it.second })
            assertTrue(fixture.controls.ancExecuted.all { it.first == fixture.state.connection })
            assertTrue(fixture.transport.states.isEmpty())
        }
    }

    @Test
    fun `forwards all spatial modes after capability confirmation`() {
        Fixture().use { fixture ->
            fixture.start()
            fixture.drain()
            fixture.transport.states.clear()
            listOf(0, 1, 2).forEach { fixture.transport.receive(request(SPATIAL, it)) }

            assertEquals(
                listOf(SpatialAudioMode.OFF, SpatialAudioMode.FIXED, SpatialAudioMode.HEAD_TRACKED),
                fixture.controls.spatialExecuted.map { it.second },
            )
            assertTrue(fixture.controls.spatialExecuted.all { it.first == fixture.state.connection })
            // Changed preferences publish through the existing Service preference listener.
            assertTrue(fixture.transport.states.isEmpty())
        }
    }

    @Test
    fun `unchanged spatial selection publishes the existing acknowledgement reason`() {
        Fixture().use { fixture ->
            fixture.start()
            fixture.drain()
            fixture.transport.states.clear()
            fixture.controls.spatialChange = SpatialAudioChange.UNCHANGED

            fixture.transport.receive(request(SPATIAL, 1))

            assertEquals(1, fixture.controls.spatialExecuted.size)
            assertEquals(listOf("spatial audio command unchanged"), fixture.transport.reasons())
        }
    }

    @Test
    fun `rejects missing or invalid authentication and modes before forwarding`() {
        Fixture().use { fixture ->
            fixture.start()
            fixture.drain()
            fixture.transport.states.clear()
            listOf(ANC to 2, SPATIAL to 1).forEach { (action, validMode) ->
                val valid = request(action, validMode)
                val invalid = listOf(
                    valid.copy(protocolVersion = -1),
                    valid.copy(protocolVersion = 0),
                    valid.copy(protocolVersion = 2),
                    valid.copy(token = null),
                    valid.copy(token = ""),
                    valid.copy(token = "different-token"),
                    valid.copy(address = null),
                    valid.copy(address = ""),
                    valid.copy(address = OTHER_ADDRESS),
                    valid.copy(mode = -1),
                    valid.copy(mode = if (action == ANC) 1 else 3),
                    valid.copy(mode = 99),
                )
                invalid.forEach(fixture.transport::receive)
                val reason = if (action == ANC) "ANC command rejected"
                    else "spatial audio command rejected"
                assertEquals(List(invalid.size) { reason }, fixture.transport.reasons())
                fixture.transport.states.clear()
            }

            assertTrue(fixture.controls.ancAttempts.isEmpty())
            assertTrue(fixture.controls.spatialAttempts.isEmpty())
        }
    }

    @Test
    fun `rejects disconnected and mismatched control sessions`() {
        val connected = state()
        val unavailable = listOf(
            connected.copy(connected = false),
            connected.copy(connection = connected.connection.copy(connected = false)),
            connected.copy(connection = connected.connection.copy(deviceAddress = OTHER_ADDRESS)),
            connected.copy(connection = connected.connection.copy(deviceAddress = null)),
        )
        unavailable.forEach { value ->
            Fixture(value).use { fixture ->
                fixture.start()
                fixture.drain()
                fixture.transport.states.clear()

                fixture.transport.receive(request(ANC, 2))
                fixture.transport.receive(request(SPATIAL, 1))

                assertTrue(fixture.controls.ancAttempts.isEmpty())
                assertTrue(fixture.controls.spatialAttempts.isEmpty())
                assertEquals(
                    listOf("ANC command rejected", "spatial audio command rejected"),
                    fixture.transport.reasons(),
                )
                assertTrue(fixture.transport.states.all {
                    it[MiLinkAirPodsBridgeContract.EXTRA_CONNECTED] == false
                })
            }
        }
    }

    @Test
    fun `accepts case insensitive request and session addresses`() {
        val value = state().let {
            it.copy(connection = it.connection.copy(deviceAddress = ADDRESS.lowercase()))
        }
        Fixture(value).use { fixture ->
            fixture.start()
            fixture.transport.receive(request(ANC, 2).copy(address = ADDRESS.lowercase()))

            assertEquals(1, fixture.controls.ancExecuted.size)
        }
    }

    @Test
    fun `unknown spatial capability rejects without affecting ANC availability`() {
        Fixture().use { fixture ->
            fixture.start()
            assertFalse(fixture.bridge.spatialAudioCapabilityChecked)

            fixture.transport.receive(request(SPATIAL, 1))
            fixture.transport.receive(request(ANC, 2))

            assertTrue(fixture.controls.spatialAttempts.isEmpty())
            assertEquals(1, fixture.controls.ancExecuted.size)
            assertEquals(listOf("spatial audio command rejected"), fixture.transport.reasons())
            assertEquals(false, fixture.transport.states.single()[
                MiLinkAirPodsBridgeContract.EXTRA_SPATIAL_AUDIO_AVAILABLE
            ])
        }
    }

    @Test
    fun `spatial capability requires both platform and helper with no error`() {
        listOf(
            availableRootState().copy(spatializerAvailable = false),
            availableRootState().copy(helperAvailable = false),
            availableRootState().copy(error = "Root query failed"),
        ).forEach { result ->
            Fixture().use { fixture ->
                fixture.query = { result }
                fixture.start()
                fixture.drain()
                fixture.transport.states.clear()

                fixture.transport.receive(request(SPATIAL, 1))

                assertTrue(fixture.bridge.spatialAudioCapabilityChecked)
                assertFalse(fixture.bridge.spatialAudioAvailable)
                assertTrue(fixture.controls.spatialAttempts.isEmpty())
                assertEquals(listOf("spatial audio command rejected"), fixture.transport.reasons())
            }
        }
    }

    @Test
    fun `state handshake works without authentication and later reports confirmed capability`() {
        Fixture().use { fixture ->
            fixture.start()
            fixture.transport.receive(MiLinkBridgeRequest(MiLinkAirPodsBridgeContract.ACTION_REQUEST_STATE))

            assertEquals(listOf("requested"), fixture.transport.reasons())
            assertEquals(TOKEN, fixture.transport.states.single()[MiLinkAirPodsBridgeContract.EXTRA_TOKEN])
            assertEquals(false, fixture.transport.states.single()[
                MiLinkAirPodsBridgeContract.EXTRA_SPATIAL_AUDIO_AVAILABLE
            ])
            fixture.drain()

            assertEquals(listOf("requested", "spatial audio capability checked"), fixture.transport.reasons())
            assertEquals(true, fixture.transport.states.last()[
                MiLinkAirPodsBridgeContract.EXTRA_SPATIAL_AUDIO_AVAILABLE
            ])
            assertTrue(fixture.controls.ancAttempts.isEmpty())
            assertTrue(fixture.controls.spatialAttempts.isEmpty())
        }
    }

    @Test
    fun `start and repeated handshake requests share one pending capability query`() {
        Fixture().use { fixture ->
            fixture.start()
            fixture.start()
            repeat(3) {
                fixture.transport.receive(MiLinkBridgeRequest(MiLinkAirPodsBridgeContract.ACTION_REQUEST_STATE))
            }
            assertEquals(1, fixture.transport.registrations)
            assertEquals(1, fixture.io.pending)
            assertEquals(0, fixture.queries)

            fixture.drain()
            fixture.transport.receive(MiLinkBridgeRequest(MiLinkAirPodsBridgeContract.ACTION_REQUEST_STATE))
            fixture.drain()

            assertEquals(1, fixture.queries)
            assertEquals(1, fixture.transport.reasons().count { it == "spatial audio capability checked" })
        }
    }

    @Test
    fun `settings capability refresh makes newly enabled spatial controls available`() {
        Fixture().use { fixture ->
            fixture.enabled = false
            fixture.query = { availableRootState().copy(spatializerAvailable = false) }
            fixture.start()
            fixture.drain()
            assertFalse(fixture.bridge.spatialAudioAvailable)

            fixture.enabled = true
            fixture.query = ::availableRootState
            fixture.bridge.refreshSpatialAudioCapability("settings enabled spatial audio")
            assertFalse(fixture.bridge.spatialAudioAvailable)
            fixture.drain()
            fixture.transport.receive(request(SPATIAL, 2))

            assertTrue(fixture.bridge.spatialAudioAvailable)
            assertEquals(listOf(SpatialAudioMode.HEAD_TRACKED), fixture.controls.spatialExecuted.map { it.second })
            assertEquals(true, fixture.transport.states.last()[
                MiLinkAirPodsBridgeContract.EXTRA_SPATIAL_AUDIO_AVAILABLE
            ])
            assertEquals(2, fixture.queries)
        }
    }

    @Test
    fun `disabled feature immediately rejects spatial commands before capability reload`() {
        Fixture().use { fixture ->
            fixture.start()
            fixture.drain()
            assertTrue(fixture.bridge.spatialAudioAvailable)
            fixture.transport.states.clear()

            fixture.enabled = false
            fixture.transport.receive(request(SPATIAL, 2))
            fixture.transport.receive(request(ANC, 2))

            assertFalse(fixture.bridge.spatialAudioAvailable)
            assertTrue(fixture.controls.spatialAttempts.isEmpty())
            assertEquals(1, fixture.controls.ancExecuted.size)
            assertEquals(listOf("spatial audio command rejected"), fixture.transport.reasons())
            assertEquals(false, fixture.transport.states.single()[
                MiLinkAirPodsBridgeContract.EXTRA_SPATIAL_AUDIO_AVAILABLE
            ])
        }
    }

    @Test
    fun `new settings refresh supersedes an in flight capability result`() {
        Fixture().use { fixture ->
            fixture.query = {
                fixture.query = { availableRootState().copy(helperAvailable = false) }
                fixture.bridge.refreshSpatialAudioCapability("helper removed")
                availableRootState()
            }
            fixture.start()
            fixture.drain()

            assertEquals(2, fixture.queries)
            assertTrue(fixture.bridge.spatialAudioCapabilityChecked)
            assertFalse(fixture.bridge.spatialAudioAvailable)
            assertEquals(listOf("spatial audio capability checked"), fixture.transport.reasons())
            assertEquals(false, fixture.transport.states.single()[
                MiLinkAirPodsBridgeContract.EXTRA_SPATIAL_AUDIO_AVAILABLE
            ])
        }
    }

    @Test
    fun `settings refresh cancels capability publication already queued on main`() {
        Fixture().use { fixture ->
            fixture.start()
            fixture.io.runAll()
            assertTrue(fixture.bridge.spatialAudioAvailable)
            assertTrue(fixture.main.pending > 0)

            fixture.query = { availableRootState().copy(spatializerAvailable = false) }
            fixture.bridge.refreshSpatialAudioCapability("platform capability changed")
            fixture.drain()

            assertFalse(fixture.bridge.spatialAudioAvailable)
            assertEquals(listOf("spatial audio capability checked"), fixture.transport.reasons())
            assertEquals(false, fixture.transport.states.single()[
                MiLinkAirPodsBridgeContract.EXTRA_SPATIAL_AUDIO_AVAILABLE
            ])
        }
    }

    @Test
    fun `Max reports one level and limits MiLink middle position to its supported mode`() {
        for (number in listOf("A2096", "A3184", "A3454")) {
            val mode = if (number == "A3454") 4 else 1
            assertEquals(4, MiLinkAncModeMapper.displaySlot(mode, number))
            assertEquals(mode, MiLinkAncModeMapper.commandForSlot(4, number))
            val value = state().copy(modelNumber = number,
                batteries = listOf(Battery(BatteryComponent.HEADPHONES, 72, BatteryStatus.CHARGING)))
            val extras = MiLinkAirPodsBridge.stateExtras(value, false, TOKEN, "battery")
            assertEquals(72, extras["left_battery"])
            assertEquals(true, extras["left_charging"])
            assertEquals(-1, extras["right_battery"])
            assertEquals(-1, extras["case_battery"])
            Fixture().use { fixture ->
                fixture.state = value
                fixture.start()
                fixture.drain()
                fixture.transport.receive(request(ANC, 1))
                fixture.transport.receive(request(ANC, 4))
                fixture.drain()
                assertEquals(listOf(mode), fixture.controls.ancExecuted.map { it.second })
            }
        }
    }

    @Test
    fun `state extras preserve all protocol fields and battery normalization`() {
        val value = state().copy(
            modelNumber = "A3065",
            batteries = listOf(
                Battery(BatteryComponent.LEFT, -20, BatteryStatus.CHARGING),
                Battery(BatteryComponent.RIGHT, 120, BatteryStatus.OPTIMIZED_CHARGING),
                Battery(BatteryComponent.CASE, 60, BatteryStatus.DISCONNECTED),
            ),
            ancMode = 4,
            spatialAudioMode = SpatialAudioMode.HEAD_TRACKED,
        )

        val extras = MiLinkAirPodsBridge.stateExtras(value, true, TOKEN, "ANC status changed")

        assertEquals(
            mapOf(
                "protocol_version" to 1,
                "token" to TOKEN,
                "address" to ADDRESS,
                "name" to "测试 AirPods",
                "model_number" to "A3065",
                "connected" to true,
                "anc_mode" to 4,
                "state_reason" to "ANC status changed",
                "spatial_audio_mode" to 2,
                "spatial_audio_available" to true,
                "left_battery" to 0,
                "right_battery" to 100,
                "case_battery" to -1,
                "left_charging" to true,
                "right_charging" to true,
                "case_charging" to false,
            ),
            extras,
        )
    }

    @Test
    fun `missing battery components stay unknown and spatial selections retain protocol values`() {
        listOf(SpatialAudioMode.OFF, SpatialAudioMode.FIXED, SpatialAudioMode.HEAD_TRACKED)
            .forEachIndexed { modeValue, mode ->
                val extras = MiLinkAirPodsBridge.stateExtras(
                    state().copy(batteries = emptyList(), spatialAudioMode = mode), false, TOKEN, "requested",
                )
                with(MiLinkAirPodsBridgeContract) {
                    assertEquals("", extras[EXTRA_MODEL_NUMBER])
                    assertEquals(modeValue, extras[EXTRA_SPATIAL_AUDIO_MODE])
                    assertEquals(false, extras[EXTRA_SPATIAL_AUDIO_AVAILABLE])
                    listOf(EXTRA_LEFT_BATTERY, EXTRA_RIGHT_BATTERY, EXTRA_CASE_BATTERY).forEach {
                        assertEquals(-1, extras[it])
                    }
                    listOf(EXTRA_LEFT_CHARGING, EXTRA_RIGHT_CHARGING, EXTRA_CASE_CHARGING).forEach {
                        assertEquals(false, extras[it])
                    }
                }
            }
    }

    @Test
    fun `disconnection preserves cached battery ANC and saved spatial mode in broadcasts`() {
        val value = state().copy(
            connected = false,
            batteries = listOf(Battery(BatteryComponent.LEFT, 62, BatteryStatus.NOT_CHARGING)),
            ancMode = 3,
            spatialAudioMode = SpatialAudioMode.FIXED,
        )
        val extras = MiLinkAirPodsBridge.stateExtras(value, false, TOKEN, "AirPods disconnected")

        with(MiLinkAirPodsBridgeContract) {
            assertEquals(false, extras[EXTRA_CONNECTED])
            assertEquals(ADDRESS, extras[EXTRA_ADDRESS])
            assertEquals(62, extras[EXTRA_LEFT_BATTERY])
            assertEquals(false, extras[EXTRA_LEFT_CHARGING])
            assertEquals(3, extras[EXTRA_ANC_MODE])
            assertEquals(1, extras[EXTRA_SPATIAL_AUDIO_MODE])
        }
    }

    @Test
    fun `publication reads current state every time and skips blank addresses`() {
        Fixture().use { fixture ->
            fixture.start()
            fixture.bridge.publishState("initial")
            fixture.state = fixture.state.copy(ancMode = 4, name = "新的名称")
            fixture.bridge.publishState("latest")
            fixture.state = fixture.state.copy(address = "")
            fixture.bridge.publishState("unknown device")

            assertEquals(listOf("initial", "latest"), fixture.transport.reasons())
            assertEquals(2, fixture.transport.states.first()[MiLinkAirPodsBridgeContract.EXTRA_ANC_MODE])
            assertEquals(4, fixture.transport.states.last()[MiLinkAirPodsBridgeContract.EXTRA_ANC_MODE])
            assertEquals("新的名称", fixture.transport.states.last()[MiLinkAirPodsBridgeContract.EXTRA_NAME])
        }
    }

    @Test
    fun `controls reject captured commands when device or same-address session changes`() {
        listOf(false, true).forEach { sameAddress ->
            listOf(ANC to 2, SPATIAL to 1).forEach { (action, mode) ->
                Fixture().use { fixture ->
                    fixture.start()
                    fixture.drain()
                    fixture.transport.states.clear()
                    val original = fixture.state.connection
                    fixture.controls.beforeExecute = {
                        val newAddress = if (sameAddress) ADDRESS else OTHER_ADDRESS
                        fixture.state = fixture.state.copy(
                            address = newAddress,
                            connection = original.copy(generation = original.generation + 1, deviceAddress = newAddress),
                        )
                    }

                    fixture.transport.receive(request(action, mode))

                    assertEquals(1, fixture.controls.ancAttempts.size + fixture.controls.spatialAttempts.size)
                    assertEquals(original, if (action == ANC) fixture.controls.ancAttempts.single().first
                        else fixture.controls.spatialAttempts.single().first)
                    assertTrue(fixture.controls.ancExecuted.isEmpty())
                    assertTrue(fixture.controls.spatialExecuted.isEmpty())
                    assertEquals(listOf(if (action == ANC) "ANC command rejected"
                        else "spatial audio command rejected"), fixture.transport.reasons())
                    assertEquals(if (sameAddress) ADDRESS else OTHER_ADDRESS,
                        fixture.transport.states.single()[MiLinkAirPodsBridgeContract.EXTRA_ADDRESS])
                }
            }
        }
    }

    @Test
    fun `close suppresses queued requests and capability work and is idempotent`() {
        val fixture = Fixture()
        fixture.start()
        val alreadyDeliveredReceiver = checkNotNull(fixture.transport.listener)
        fixture.main.dispatch(EmptyCoroutineContext, Runnable {
            alreadyDeliveredReceiver(request(ANC, 2))
            alreadyDeliveredReceiver(MiLinkBridgeRequest(MiLinkAirPodsBridgeContract.ACTION_REQUEST_STATE))
        })

        fixture.bridge.close()
        fixture.bridge.close()
        fixture.bridge.start()
        fixture.bridge.publishState("closed")
        alreadyDeliveredReceiver(request(SPATIAL, 1))
        fixture.drain()

        assertEquals(1, fixture.transport.registrations)
        assertEquals(1, fixture.transport.unregistrations)
        assertEquals(0, fixture.queries)
        assertEquals(0, fixture.reads)
        assertFalse(fixture.bridge.spatialAudioCapabilityChecked)
        assertTrue(fixture.transport.states.isEmpty())
        assertTrue(fixture.controls.ancAttempts.isEmpty())
        assertTrue(fixture.controls.spatialAttempts.isEmpty())
    }

    @Test
    fun `blocking query returning after close cannot publish or update capability`() {
        Fixture().use { fixture ->
            fixture.query = {
                fixture.bridge.close()
                availableRootState()
            }
            fixture.start()

            fixture.drain()

            assertEquals(1, fixture.queries)
            assertFalse(fixture.bridge.spatialAudioCapabilityChecked)
            assertFalse(fixture.bridge.spatialAudioAvailable)
            assertTrue(fixture.transport.states.isEmpty())
            assertEquals(0, fixture.reads)
            assertEquals(1, fixture.transport.unregistrations)
        }
    }

    @Test
    fun `receiver cleanup failure still cancels bridge work and permits remaining service cleanup`() {
        Fixture().use { fixture ->
            fixture.start()
            fixture.transport.failUnregister = true

            fixture.bridge.close()
            fixture.drain()

            assertEquals(1, fixture.transport.unregistrations)
            assertEquals(0, fixture.queries)
            assertTrue(fixture.transport.states.isEmpty())
        }
    }

    @Test
    fun `close suppresses capability publication already queued on main`() {
        Fixture().use { fixture ->
            fixture.start()
            fixture.io.runAll()
            assertTrue(fixture.bridge.spatialAudioCapabilityChecked)
            assertTrue(fixture.main.pending > 0)

            fixture.bridge.close()
            fixture.drain()

            assertTrue(fixture.transport.states.isEmpty())
            assertEquals(0, fixture.reads)
        }
    }

    @Test
    fun `unknown actions do not read device state or execute controls`() {
        Fixture().use { fixture ->
            fixture.start()
            fixture.transport.receive(request("unrelated.action", 2))
            fixture.transport.receive(request(null, 2))

            assertEquals(0, fixture.reads)
            assertTrue(fixture.transport.states.isEmpty())
            assertTrue(fixture.controls.ancAttempts.isEmpty())
            assertTrue(fixture.controls.spatialAttempts.isEmpty())
        }
    }

    private class Fixture(var state: MiLinkAirPodsState = state()) : AutoCloseable {
        val main = QueuedDispatcher()
        val io = QueuedDispatcher()
        val transport = FakeTransport()
        val controls = FakeControls { state }
        var queries = 0
        var reads = 0
        var enabled = true
        var query: () -> SpatialAudioRootState = ::availableRootState
        val bridge = MiLinkAirPodsBridge(
            stateSource = MiLinkAirPodsStateSource { reads++; state },
            controls = controls,
            transport = transport,
            token = { TOKEN },
            querySpatialAudio = { queries++; query() },
            spatialAudioEnabled = { enabled },
            mainDispatcher = main,
            ioDispatcher = io,
        )

        fun start() = bridge.start()

        fun drain() {
            while (io.pending + main.pending > 0) {
                io.runAll()
                main.runAll()
            }
        }

        override fun close() {
            bridge.close()
            drain()
        }
    }

    private class FakeTransport : MiLinkBridgeTransport {
        var listener: ((MiLinkBridgeRequest) -> Unit)? = null
        var registrations = 0
        var unregistrations = 0
        var failUnregister = false
        val states = mutableListOf<Map<String, Any>>()

        override fun registerReceiver(onRequest: (MiLinkBridgeRequest) -> Unit) {
            registrations++
            listener = onRequest
        }

        override fun unregisterReceiver() {
            unregistrations++
            listener = null
            if (failUnregister) throw IllegalArgumentException("Receiver already unregistered")
        }

        override fun sendState(extras: Map<String, Any>) {
            states.add(extras.toMap())
        }

        fun receive(request: MiLinkBridgeRequest) = checkNotNull(listener).invoke(request)
        fun reasons() = states.map { it[MiLinkAirPodsBridgeContract.EXTRA_STATE_REASON] }
    }

    private class FakeControls(private val currentState: () -> MiLinkAirPodsState) : MiLinkAirPodsControls {
        val ancAttempts = mutableListOf<Pair<AacpConnectionSnapshot, Int>>()
        val ancExecuted = mutableListOf<Pair<AacpConnectionSnapshot, Int>>()
        val spatialAttempts = mutableListOf<Pair<AacpConnectionSnapshot, SpatialAudioMode>>()
        val spatialExecuted = mutableListOf<Pair<AacpConnectionSnapshot, SpatialAudioMode>>()
        var beforeExecute: (() -> Unit)? = null
        var spatialChange = SpatialAudioChange.CHANGED

        private fun isCurrent(connection: AacpConnectionSnapshot): Boolean {
            beforeExecute?.invoke()
            val state = currentState()
            return state.controlSessionAvailable && state.connection == connection
        }

        override fun setAncMode(connection: AacpConnectionSnapshot, mode: Int): Boolean {
            ancAttempts.add(connection to mode)
            if (!isCurrent(connection)) return false
            ancExecuted.add(connection to mode)
            return true
        }

        override fun setSpatialAudioMode(
            connection: AacpConnectionSnapshot,
            mode: SpatialAudioMode,
        ): SpatialAudioChange {
            spatialAttempts.add(connection to mode)
            if (!isCurrent(connection)) return SpatialAudioChange.REJECTED
            spatialExecuted.add(connection to mode)
            return spatialChange
        }
    }

    private class QueuedDispatcher : CoroutineDispatcher() {
        private val tasks = ArrayDeque<Runnable>()
        val pending: Int get() = tasks.size

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            tasks.addLast(block)
        }

        fun runAll() {
            while (true) (tasks.pollFirst() ?: return).run()
        }
    }

    companion object {
        private const val ADDRESS = "AA:BB:CC:DD:EE:FF"
        private const val OTHER_ADDRESS = "11:22:33:44:55:66"
        private const val TOKEN = "existing-bridge-token"
        private const val ANC = MiLinkAirPodsBridgeContract.ACTION_SET_ANC
        private const val SPATIAL = MiLinkAirPodsBridgeContract.ACTION_SET_SPATIAL_AUDIO

        private fun request(action: String?, mode: Int) = MiLinkBridgeRequest(
            action, MiLinkAirPodsBridgeContract.PROTOCOL_VERSION, TOKEN, ADDRESS, mode,
        )

        private fun state() = MiLinkAirPodsState(
            address = ADDRESS,
            name = "测试 AirPods",
            connection = AacpConnectionSnapshot(7, true, ADDRESS),
            connected = true,
            batteries = emptyList(),
            ancMode = 2,
            spatialAudioMode = SpatialAudioMode.OFF,
        )

        private fun availableRootState() = SpatialAudioRootState(
            helperAvailable = true,
            spatializerAvailable = true,
        )
    }
}
