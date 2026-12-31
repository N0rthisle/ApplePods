package io.github.n0rthisle.applepods.bluetooth

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test

class ATTManagerRecoveryTest {
    private class Listener : AttListener {
        val listening = CountDownLatch(1)
        val incoming = CompletableFuture<AttTransport>()
        val closed = AtomicBoolean(false)

        override fun accept(): AttTransport {
            listening.countDown()
            return incoming.get()
        }

        override fun close() {
            closed.set(true)
            incoming.completeExceptionally(IOException("closed listener"))
        }
    }

    private class Transport(val value: Byte = 1, val unblockOnClose: Boolean = true) : AttTransport {
        val packets = LinkedBlockingQueue<ByteArray>()
        val writes = CopyOnWriteArrayList<ByteArray>()
        val closed = AtomicBoolean(false)
        val connecting = CountDownLatch(1)
        var connectGate: CountDownLatch? = null
        @Volatile var respond = true
        @Volatile var failWrites = false
        @Volatile var rejectWrites = false
        @Volatile var rejectReads = false

        override fun connect() {
            connecting.countDown()
            connectGate?.await(3, TimeUnit.SECONDS)
            if (closed.get()) throw IOException("closed")
        }
        override val input = object : InputStream() {
            override fun read(): Int = error("packet reads required")
            override fun read(buffer: ByteArray, off: Int, len: Int): Int {
                val packet = packets.take()
                if (packet.isEmpty()) return -1
                packet.copyInto(buffer, off)
                return packet.size
            }
        }
        override val output = object : OutputStream() {
            override fun write(value: Int) = error("packet writes required")
            override fun write(data: ByteArray, off: Int, len: Int) {
                if (closed.get() || failWrites) throw IOException("Broken pipe")
                val pdu = data.copyOfRange(off, off + len)
                writes.add(pdu)
                if (respond) {
                    packets.offer(when {
                        pdu[0] == 0x0A.toByte() && rejectReads -> byteArrayOf(0x01, pdu[0], pdu[1], 0, 0x02)
                        pdu[0] == 0x0A.toByte() -> byteArrayOf(0x0B, value)
                        rejectWrites -> byteArrayOf(0x01, pdu[0], pdu[1], 0, 0x03)
                        else -> byteArrayOf(0x13)
                    })
                }
            }
        }
        override fun close() {
            closed.set(true)
            if (unblockOnClose) {
                packets.offer(byteArrayOf())
                connectGate?.countDown()
            }
        }
        fun eof() { packets.offer(byteArrayOf()) }
        fun writeCount() = writes.count { it[0] == 0x12.toByte() }
    }

    private fun manager(log: (String) -> Unit = {}) = ATTManagerv2(log, listOf(10, 10, 10), 200)
    private fun awaitCondition(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (!condition() && System.nanoTime() < deadline) Thread.sleep(5)
        assertTrue("condition not reached", condition())
    }
    private fun ready(transport: Transport) {
        awaitCondition { transport.writes.count { it[0] == 0x0A.toByte() } == 3 }
    }

    @Test fun snapshotsReceiveInitialReadsNotificationsAndAcknowledgedWritesOnly() {
        val peer = Transport()
        val listener = Listener()
        val reports = CopyOnWriteArrayList<Byte>()
        val handle = ATTHandles.LOUD_SOUND_REDUCTION
        manager().use { manager ->
            manager.listen(Any(), { peer }, { listener }, settingsRequested = true,
                onSettingsValue = { id, data -> if (id == handle) reports.add(data.single()) }) { true }
            awaitCondition { manager.settingsState.value == AttSettingsState.READY }
            assertEquals(listOf<Byte>(1), reports.toList())
            peer.packets.offer(byteArrayOf(0x1B, handle.value.toByte(), 0, 0))
            awaitCondition { reports.size == 2 }
            assertTrue(manager.writeCharacteristic(handle, byteArrayOf(1)))
            peer.rejectWrites = true
            assertFalse(manager.writeCharacteristic(handle, byteArrayOf(0)))
            assertEquals(listOf<Byte>(1, 0, 1), reports.toList())
        }
    }

    @Test fun settingsStateTracksConnectingReadingReadyAndDisconnect() {
        val transport = Transport().apply {
            connectGate = CountDownLatch(1)
            respond = false
        }
        ATTManagerv2({}, emptyList(), 2_000).use { manager ->
            assertEquals(AttSettingsState.DISCONNECTED, manager.settingsState.value)
            manager.connect(Any(), { transport }, { true })
            assertEquals(AttSettingsState.CONNECTING, manager.settingsState.value)
            assertTrue(transport.connecting.await(1, TimeUnit.SECONDS))
            assertNull(manager.getCachedCharacteristic(ATTHandles.LOUD_SOUND_REDUCTION))
            assertTrue(transport.writes.isEmpty())

            transport.connectGate!!.countDown()
            awaitCondition { transport.writes.any { it[0] == 0x0A.toByte() } }
            assertEquals(AttSettingsState.READING, manager.settingsState.value)
            transport.respond = true
            transport.packets.offer(byteArrayOf(0x0B, 1))
            awaitCondition { manager.settingsState.value == AttSettingsState.READY }

            val cached = manager.getCachedCharacteristic(ATTHandles.LOUD_SOUND_REDUCTION)!!
            cached[0] = 9
            assertArrayEquals(byteArrayOf(1), manager.getCachedCharacteristic(ATTHandles.LOUD_SOUND_REDUCTION))
            manager.disconnected()
            assertEquals(AttSettingsState.DISCONNECTED, manager.settingsState.value)
            assertNull(manager.getCachedCharacteristic(ATTHandles.LOUD_SOUND_REDUCTION))
        }
    }

    @Test fun rejectedInitialReadsFinishReadyWithoutInventingValuesOrRetrying() {
        val transport = Transport().apply { rejectReads = true }
        val opens = AtomicInteger()
        manager().use { manager ->
            manager.connect(Any(), { opens.incrementAndGet(); transport }, { true })
            awaitCondition { manager.settingsState.value == AttSettingsState.READY }
            assertNull(manager.getCachedCharacteristic(ATTHandles.LOUD_SOUND_REDUCTION))
            assertEquals(1, opens.get())
            assertTrue(manager.isConnected)
            assertFalse(transport.closed.get())
        }
    }

    @Test fun notificationsRefreshTheCachedCharacteristicWithoutAnotherRead() {
        val transport = Transport(1)
        val notified = CountDownLatch(1)
        manager().use { manager ->
            manager.connect(Any(), { transport }, { true })
            awaitCondition { manager.settingsState.value == AttSettingsState.READY }
            val initialReadCount = transport.writes.count { it[0] == 0x0A.toByte() }
            manager.setOnNotificationReceived { handle, value ->
                if (handle == ATTHandles.LOUD_SOUND_REDUCTION.value.toByte() && value.contentEquals(byteArrayOf(0))) {
                    notified.countDown()
                }
            }
            transport.packets.offer(byteArrayOf(0x1B, ATTHandles.LOUD_SOUND_REDUCTION.value.toByte(), 0, 0))
            assertTrue(notified.await(1, TimeUnit.SECONDS))
            assertArrayEquals(byteArrayOf(0), manager.getCachedCharacteristic(ATTHandles.LOUD_SOUND_REDUCTION))
            assertEquals(initialReadCount, transport.writes.count { it[0] == 0x0A.toByte() })
        }
    }

    @Test fun retryReportsConnectingUntilTheReplacementSettingsAreReady() {
        val first = Transport(1)
        val second = Transport(2).apply { connectGate = CountDownLatch(1) }
        val opens = AtomicInteger()
        ATTManagerv2({}, listOf(100), 2_000).use { manager ->
            manager.connect(Any(), { if (opens.getAndIncrement() == 0) first else second }, { true })
            awaitCondition { manager.settingsState.value == AttSettingsState.READY }
            first.eof()
            assertTrue(second.connecting.await(2, TimeUnit.SECONDS))
            assertEquals(AttSettingsState.CONNECTING, manager.settingsState.value)
            assertNull(manager.getCachedCharacteristic(ATTHandles.LOUD_SOUND_REDUCTION))
            second.connectGate!!.countDown()
            awaitCondition { manager.settingsState.value == AttSettingsState.READY }
            assertArrayEquals(byteArrayOf(2), manager.getCachedCharacteristic(ATTHandles.LOUD_SOUND_REDUCTION))
        }
    }

    @Test fun eofRecoversOnlyAttAndRestoresReadsAndSubscriptions() {
        val first = Transport(1)
        val second = Transport(2)
        val opens = AtomicInteger()
        manager().use { manager ->
            manager.connect(Any(), { if (opens.getAndIncrement() == 0) first else second }, { true })
            ready(first)
            manager.enableNotification(ATTCCCDHandles.TRANSPARENCY)
            first.eof()
            ready(second)
            awaitCondition { second.writeCount() == 1 }
            assertTrue(first.closed.get())
            assertEquals(2, opens.get())
            assertArrayEquals(byteArrayOf(2), manager.getCharacteristic(ATTHandles.TRANSPARENCY))
            assertTrue(manager.writeCharacteristic(ATTHandles.HEARING_AID, byteArrayOf(9)))
            assertArrayEquals(byteArrayOf(9), manager.getCharacteristic(ATTHandles.HEARING_AID))
        }
    }

    @Test fun brokenPipeInvalidatesTransportAndDoesNotCacheFailedWrite() {
        val first = Transport(1)
        val second = Transport(2)
        val opens = AtomicInteger()
        manager().use { manager ->
            manager.connect(Any(), { if (opens.getAndIncrement() == 0) first else second }, { true })
            ready(first)
            first.failWrites = true
            assertFalse(manager.writeCharacteristic(ATTHandles.TRANSPARENCY, byteArrayOf(9)))
            ready(second)
            assertTrue(first.closed.get())
            assertArrayEquals(byteArrayOf(2), manager.getCharacteristic(ATTHandles.TRANSPARENCY))
        }
    }

    @Test fun retriesAreBoundedEvenWhenConnectionsImmediatelyEnd() {
        val opens = AtomicInteger()
        val exhausted = CountDownLatch(1)
        manager { if (it.contains("att_retry_exhausted")) exhausted.countDown() }.use { manager ->
            manager.connect(Any(), {
                opens.incrementAndGet()
                Transport().apply { eof() }
            }, { true })
            assertTrue(exhausted.await(3, TimeUnit.SECONDS))
            assertEquals(4, opens.get())
            assertEquals(AttSettingsState.UNAVAILABLE, manager.settingsState.value)
            manager.disconnected()
            assertEquals(AttSettingsState.DISCONNECTED, manager.settingsState.value)
        }
    }

    @Test fun aacpLossPreventsRetry() {
        val first = Transport()
        val valid = AtomicBoolean(true)
        val opens = AtomicInteger()
        val retry = CountDownLatch(1)
        manager { if (it.contains("att_retry attempt=")) retry.countDown() }.use { manager ->
            manager.connect(Any(), { opens.incrementAndGet(); first }, { valid.get() })
            ready(first)
            valid.set(false)
            first.eof()
            assertTrue(retry.await(3, TimeUnit.SECONDS))
            Thread.sleep(50)
            assertEquals(1, opens.get())
            assertTrue(first.closed.get())
            assertEquals(AttSettingsState.DISCONNECTED, manager.settingsState.value)
        }
    }

    @Test fun staleReaderAndDisconnectCannotTearDownReplacement() {
        val first = Transport(unblockOnClose = false)
        val second = Transport(2)
        val oldKey = Any()
        manager().use { manager ->
            manager.connect(oldKey, { first }, { true })
            ready(first)
            manager.connect(Any(), { second }, { true })
            ready(second)
            awaitCondition { manager.settingsState.value == AttSettingsState.READY }
            first.eof()
            manager.disconnected(oldKey)
            manager.writeCharacteristic(ATTHandles.TRANSPARENCY, byteArrayOf(7))
            assertFalse(second.closed.get())
            assertArrayEquals(byteArrayOf(7), manager.getCharacteristic(ATTHandles.TRANSPARENCY))
            assertEquals(AttSettingsState.READY, manager.settingsState.value)
        }
    }

    @Test fun reopeningSettingsOnTheSameAacpSessionReadsFreshValues() {
        val first = Transport(value = 1, unblockOnClose = false)
        val second = Transport(value = 2)
        val key = Any()
        try {
            manager().use { manager ->
                manager.connect(key, { first }, { true })
                awaitCondition { manager.settingsState.value == AttSettingsState.READY }
                manager.disconnected()
                assertTrue(first.closed.get())
                assertNull(manager.getCachedCharacteristic(ATTHandles.LOUD_SOUND_REDUCTION))

                manager.connect(key, { second }, { true })
                awaitCondition { manager.settingsState.value == AttSettingsState.READY }
                first.eof()
                assertArrayEquals(byteArrayOf(2), manager.getCachedCharacteristic(ATTHandles.LOUD_SOUND_REDUCTION))
                assertFalse(second.closed.get())
            }
        } finally {
            first.eof()
        }
    }

    @Test fun incomingBearerStaysOpenWithoutStartingSettingsReadsOrAnOutgoingConnection() {
        val listener = Listener()
        val peer = Transport().apply { respond = false }
        val locallyOpened = AtomicInteger()
        val key = Any()
        manager().use { manager ->
            val outgoing = { locallyOpened.incrementAndGet(); Transport() }
            manager.listen(key, outgoing, { listener }, settingsRequested = false) { true }
            assertTrue(listener.listening.await(1, TimeUnit.SECONDS))
            listener.incoming.complete(peer)
            awaitCondition { manager.isConnected }
            peer.packets.offer(byteArrayOf(0x02, 0x17, 0))
            awaitCondition { peer.writes.isNotEmpty() }
            assertArrayEquals(byteArrayOf(0x03, 0, 0x02), peer.writes.single())
            assertEquals(1L, peer.connecting.count)
            assertEquals(0, locallyOpened.get())

            peer.respond = true
            manager.listen(key, outgoing, { listener }, settingsRequested = true) { true }
            awaitCondition { manager.settingsState.value == AttSettingsState.READY }
            manager.listen(key, outgoing, { listener }, settingsRequested = false) { true }
            assertTrue(manager.isConnected)
            assertFalse(peer.closed.get())
            assertEquals(0, locallyOpened.get())
        }
        assertTrue(peer.closed.get())
        assertTrue(listener.closed.get())
    }

    @Test fun temporaryOutgoingBearerClosesAndRegistersListenerAgain() {
        val first = Listener()
        val second = Listener()
        val outgoing = Transport(value = 1)
        val peer = Transport(value = 2)
        val listenerOpens = AtomicInteger()
        val key = Any()
        ATTManagerv2(connectTimeoutMillis = 200, outgoingBearerLimitMillis = 500).use { manager ->
            val factory = {
                if (listenerOpens.getAndIncrement() == 0) first else {
                    check(outgoing.closed.get())
                    second
                }
            }
            manager.listen(key, { outgoing }, factory, settingsRequested = false) { true }
            assertTrue(first.listening.await(1, TimeUnit.SECONDS))
            manager.listen(key, { outgoing }, factory, settingsRequested = true) { true }
            assertTrue(outgoing.connecting.await(1, TimeUnit.SECONDS))
            assertTrue(first.closed.get())
            awaitCondition { manager.settingsState.value == AttSettingsState.READY }
            assertTrue(second.listening.await(2, TimeUnit.SECONDS))
            assertTrue(outgoing.closed.get())
            assertArrayEquals(byteArrayOf(1), manager.getCachedCharacteristic(ATTHandles.LOUD_SOUND_REDUCTION))

            second.incoming.complete(peer)
            awaitCondition {
                manager.getCachedCharacteristic(ATTHandles.LOUD_SOUND_REDUCTION)?.contentEquals(byteArrayOf(2)) == true
            }
            assertTrue(manager.writeCharacteristic(ATTHandles.LOUD_SOUND_REDUCTION, byteArrayOf(0)))
            assertEquals(1L, peer.connecting.count)
        }
    }

    @Test fun aWriteCanOpenAnotherShortBearerIfTheEarbudsNeverInitiateOne() {
        val firstListener = Listener()
        val nextListener = Listener()
        val firstOutgoing = Transport(value = 1)
        val writeBearer = Transport(value = 1)
        val listenersOpened = AtomicInteger()
        val bearersOpened = AtomicInteger()
        ATTManagerv2(connectTimeoutMillis = 200, outgoingBearerLimitMillis = 500).use { manager ->
            manager.listen(
                Any(),
                { if (bearersOpened.getAndIncrement() == 0) firstOutgoing else writeBearer },
                { if (listenersOpened.getAndIncrement() == 0) firstListener else nextListener },
                settingsRequested = true,
            ) { true }
            awaitCondition { manager.settingsState.value == AttSettingsState.READY }
            assertTrue(nextListener.listening.await(2, TimeUnit.SECONDS))
            assertTrue(manager.writeCharacteristic(ATTHandles.LOUD_SOUND_REDUCTION, byteArrayOf(0)))
            assertTrue(nextListener.closed.get())
            assertEquals(2, bearersOpened.get())
            assertTrue(writeBearer.writes.any {
                it.contentEquals(byteArrayOf(0x12, ATTHandles.LOUD_SOUND_REDUCTION.value.toByte(), 0, 0))
            })
        }
    }

    @Test fun connectTimeoutClosesBlockingSocketBeforeRetry() {
        val first = Transport().apply { connectGate = CountDownLatch(1) }
        val second = Transport(2)
        val opens = AtomicInteger()
        ATTManagerv2({}, listOf(10), 30).use { manager ->
            manager.connect(Any(), { if (opens.getAndIncrement() == 0) first else second }, { true })
            ready(second)
            assertTrue(first.closed.get())
            assertEquals(2, opens.get())
        }
    }

    @Test fun disconnectDuringConnectClosesCandidateAndCancelsRetry() {
        val candidate = Transport().apply { connectGate = CountDownLatch(1) }
        val opens = AtomicInteger()
        manager().use { manager ->
            manager.connect(Any(), { opens.incrementAndGet(); candidate }, { true })
            assertTrue(candidate.connecting.await(3, TimeUnit.SECONDS))
            manager.disconnected()
            awaitCondition { candidate.closed.get() }
            Thread.sleep(50)
            assertEquals(1, opens.get())
            assertTrue(candidate.writes.isEmpty())
            assertEquals(AttSettingsState.DISCONNECTED, manager.settingsState.value)
        }
    }

    @Test fun requestsAreSerializedAndEofWakesPendingRequest() {
        val transport = Transport()
        manager().use { manager ->
            manager.connect(Any(), { transport }, { true })
            ready(transport)
            // Drain bootstrap requests before withholding responses.
            manager.readCharacteristic(ATTHandles.TRANSPARENCY)
            transport.respond = false
            val a = thread { manager.writeCharacteristic(ATTHandles.TRANSPARENCY, byteArrayOf(3)) }
            awaitCondition { transport.writeCount() == 1 }
            val b = thread { manager.writeCharacteristic(ATTHandles.HEARING_AID, byteArrayOf(4)) }
            Thread.sleep(30)
            assertEquals(1, transport.writeCount())
            transport.packets.offer(byteArrayOf(0x13))
            awaitCondition { transport.writeCount() == 2 }
            manager.disconnected()
            a.join(500)
            b.join(500)
            assertFalse(a.isAlive)
            assertFalse(b.isAlive)
            assertNull(manager.getCharacteristic(ATTHandles.TRANSPARENCY))
        }
    }

    @Test fun protocolRejectionDoesNotReconnectOrPretendWriteSucceeded() {
        val transport = Transport()
        val opens = AtomicInteger()
        manager().use { manager ->
            manager.connect(Any(), { opens.incrementAndGet(); transport }, { true })
            ready(transport)
            transport.rejectWrites = true
            assertFalse(manager.writeCharacteristic(ATTHandles.TRANSPARENCY, byteArrayOf(9)))
            assertArrayEquals(byteArrayOf(1), manager.getCharacteristic(ATTHandles.TRANSPARENCY))
            assertEquals(1, opens.get())
            assertFalse(transport.closed.get())
        }
    }

    @Test fun timedOutRequestCannotFeedLateResponseIntoNewSession() {
        val first = Transport(1)
        val second = Transport(2)
        val opens = AtomicInteger()
        manager().use { manager ->
            manager.connect(Any(), { if (opens.getAndIncrement() == 0) first else second }, { true })
            ready(first)
            manager.readCharacteristic(ATTHandles.TRANSPARENCY)
            first.respond = false
            assertNull(manager.readCharacteristic(ATTHandles.TRANSPARENCY, 20))
            first.packets.offer(byteArrayOf(0x0B, 99))
            ready(second)
            assertArrayEquals(byteArrayOf(2), manager.getCharacteristic(ATTHandles.TRANSPARENCY))
        }
    }
}
