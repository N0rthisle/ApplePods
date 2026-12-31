/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package io.github.n0rthisle.applepods.bluetooth

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val OUTGOING_BEARER_LIMIT_MS = 12_000L
private const val ATT_REBIND_DELAY_MS = 300L
private const val ATT_RECEIVE_MTU = 512

enum class AttSettingsState {
    DISCONNECTED, CONNECTING, READING, READY, UNAVAILABLE
}

enum class ATTHandles(val value: Int) {
    TRANSPARENCY(0x18),
    LOUD_SOUND_REDUCTION(0x1B),
    HEARING_AID(0x2A)
}

enum class ATTCCCDHandles(val value: Int) {
    TRANSPARENCY(ATTHandles.TRANSPARENCY.value + 1),
    //    LOUD_SOUND_REDUCTION(ATTHandles.LOUD_SOUND_REDUCTION.value + 1), // doesn't work
    HEARING_AID(ATTHandles.HEARING_AID.value + 1)
}

/** One ATT bearer. Closing it must also unblock connect() and input.read(). */
interface AttTransport : Closeable {
    val input: InputStream
    val output: OutputStream
    fun connect()
}

internal interface AttListener : Closeable {
    /** Returns an already connected bearer. Closing this listener must unblock accept(). */
    fun accept(): AttTransport
}

class ATTManagerv2(
    private val log: (String) -> Unit = {},
    private val retryDelaysMillis: List<Long> = listOf(1_000, 2_000, 4_000),
    private val connectTimeoutMillis: Long = 3_000,
    private val outgoingBearerLimitMillis: Long = OUTGOING_BEARER_LIMIT_MS,
) : Closeable {
    private class Pending(val requestOpcode: Byte, val responseOpcode: Byte) {
        val responses = LinkedBlockingQueue<ByteArray>(1)
    }

    private class Session(val transport: AttTransport) {
        val closed = AtomicBoolean(false)
        val requestLock = Any()
        val outputLock = Any()
        var initializing = false
        @Volatile var pending: Pending? = null

        fun send(pdu: ByteArray) = synchronized(outputLock) {
            transport.output.write(pdu)
            transport.output.flush()
        }

        fun close() {
            if (!closed.compareAndSet(false, true)) return
            pending?.responses?.offer(byteArrayOf())
            runCatching { transport.close() }
        }
    }

    private class Connection(
        val key: Any,
        val factory: () -> AttTransport,
        val isValid: () -> Boolean,
        val listen: (() -> AttListener)? = null,
        var settingsRequested: Boolean = true,
        val onSettingsValue: (ATTHandles, ByteArray) -> Unit = { _, _ -> },
    ) {
        val stopped = CountDownLatch(1)
        var outgoingRequested = listen != null && settingsRequested
        var openingOutgoing = false
        var listenerRegistered = false
        var listener: AttListener? = null
        var bearerReady = CountDownLatch(1)
        @Volatile var transport: AttTransport? = null
        @Volatile var session: Session? = null
    }

    private val lock = Any()
    private var connection: Connection? = null
    private var destroyed = false
    private val mutableSettingsState = MutableStateFlow(AttSettingsState.DISCONNECTED)
    val settingsState: StateFlow<AttSettingsState> = mutableSettingsState.asStateFlow()
    private val characteristicList = mutableMapOf<ATTHandles, ByteArray>()
    private val notifications = ConcurrentHashMap.newKeySet<ATTCCCDHandles>()
    @Volatile private var onNotificationReceived: ((Byte, ByteArray) -> Unit)? = null
    private val watchdog = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "ATT-ConnectTimeout").apply { isDaemon = true }
    }

    val isConnected: Boolean
        get() = synchronized(lock) { connection?.session?.closed?.get() == false }

    /** Retry only this AACP session; never reconnect the device or claim audio ownership. */
    fun connect(key: Any, factory: () -> AttTransport, isValid: () -> Boolean) {
        install(Connection(key, factory, isValid))
    }

    internal fun listen(
        key: Any,
        factory: () -> AttTransport,
        openListener: () -> AttListener,
        settingsRequested: Boolean,
        onSettingsValue: (ATTHandles, ByteArray) -> Unit = { _, _ -> },
        isValid: () -> Boolean,
    ) {
        install(Connection(key, factory, isValid, openListener, settingsRequested, onSettingsValue))
    }

    private fun install(next: Connection) {
        val previous = synchronized(lock) {
            if (destroyed) return
            val current = connection
            if (current?.key === next.key) {
                if (current.listen != null) updateSettingsRequest(current, next.settingsRequested)
                return
            }
            val old = connection
            old?.stopped?.countDown()
            connection = next
            characteristicList.clear()
            mutableSettingsState.value = if (next.settingsRequested) AttSettingsState.CONNECTING
            else AttSettingsState.DISCONNECTED
            old
        }
        retire(previous)
        Thread({
            val openListener = next.listen
            if (openListener == null) runConnection(next)
            else runListeningConnection(next, openListener)
        }, "ATT-Connection").apply { isDaemon = true }.start()
    }

    /** Called under [lock]. Only a socket opened by this app is closed on page exit. */
    private fun updateSettingsRequest(owner: Connection, requested: Boolean) {
        if (owner.settingsRequested == requested) return
        owner.settingsRequested = requested
        val session = owner.session?.takeUnless { it.closed.get() }
        if (requested && session != null) {
            initializeSettings(owner, session)
        } else if (requested) {
            requestOutgoingBearer(owner)
        } else {
            owner.outgoingRequested = false
            if (owner.openingOutgoing) {
                session?.close()
                runCatching { owner.transport?.close() }
            }
        }
    }

    private fun requestOutgoingBearer(owner: Connection) {
        owner.outgoingRequested = true
        if (!owner.openingOutgoing) {
            runCatching { owner.listener?.close() }
        }
    }

    /** A stale AACP reader must not tear down a newer ATT connection. */
    fun disconnected(key: Any? = null) {
        val previous = synchronized(lock) {
            val old = connection ?: return
            if (key != null && old.key !== key) return
            old.stopped.countDown()
            connection = null
            characteristicList.clear()
            mutableSettingsState.value = AttSettingsState.DISCONNECTED
            old
        }
        retire(previous)
        log("event=att_stopped")
    }

    override fun close() {
        synchronized(lock) { destroyed = true }
        disconnected()
        watchdog.shutdownNow()
    }

    private fun retire(owner: Connection?) {
        if (owner == null) return
        owner.stopped.countDown()
        val listener = synchronized(lock) {
            owner.bearerReady.countDown()
            owner.listener
        }
        runCatching { listener?.close() }
        owner.session?.close()
        runCatching { owner.transport?.close() }
    }

    private fun valid(owner: Connection): Boolean = synchronized(lock) {
        connection === owner && owner.stopped.count == 1L && !destroyed && owner.isValid()
    }

    private fun current(session: Session): Boolean = synchronized(lock) {
        !session.closed.get() && connection?.let { it.session === session && valid(it) } == true
    }

    private fun updateSettingsState(owner: Connection, state: AttSettingsState): Boolean = synchronized(lock) {
        if (connection !== owner || owner.stopped.count != 1L || destroyed) return false
        if (!owner.isValid()) {
            mutableSettingsState.value = AttSettingsState.DISCONNECTED
            return false
        }
        mutableSettingsState.value = state
        true
    }

    private fun runConnection(owner: Connection) {
        // The budget is per AACP session, including repeated short-lived ATT connections.
        for (attempt in 0..retryDelaysMillis.size) {
            if (attempt > 0) {
                val delay = retryDelaysMillis[attempt - 1]
                log("event=att_retry attempt=$attempt delayMs=$delay")
                if (!updateSettingsState(owner, AttSettingsState.CONNECTING)) return
                if (owner.stopped.await(delay, TimeUnit.MILLISECONDS)) return
            }
            if (!updateSettingsState(owner, AttSettingsState.CONNECTING)) return
            try {
                runBearer(owner, owner.factory(), incoming = false)
            } catch (e: Exception) {
                if (valid(owner)) log("event=att_transport_failed error=${e.javaClass.simpleName}")
            }
        }
        if (updateSettingsState(owner, AttSettingsState.UNAVAILABLE)) {
            log("event=att_retry_exhausted; AACP left unchanged")
        }
    }

    private fun runListeningConnection(owner: Connection, openListener: () -> AttListener) {
        while (valid(owner)) {
            val openOutgoing = synchronized(lock) {
                if (!owner.listenerRegistered || !owner.outgoingRequested) false
                else {
                    owner.outgoingRequested = false
                    owner.openingOutgoing = true
                    true
                }
            }
            if (openOutgoing) {
                try {
                    runBearer(owner, owner.factory(), incoming = false)
                } catch (e: Exception) {
                    if (valid(owner)) log("event=att_transport_failed error=${e.javaClass.simpleName}")
                } finally {
                    synchronized(lock) {
                        owner.openingOutgoing = false
                        signalBearerFinished(owner)
                        if (valid(owner) && owner.settingsRequested && mutableSettingsState.value != AttSettingsState.READY) {
                            mutableSettingsState.value = AttSettingsState.UNAVAILABLE
                        }
                    }
                }
                // Android can deregister this PSM when an outgoing socket closes.
                if (owner.stopped.await(ATT_REBIND_DELAY_MS, TimeUnit.MILLISECONDS)) return
            } else {
                try {
                    if (acceptPeerBearer(owner, openListener) &&
                        owner.stopped.await(ATT_REBIND_DELAY_MS, TimeUnit.MILLISECONDS)) return
                } catch (e: Exception) {
                    val interrupted = synchronized(lock) {
                        !valid(owner) || (owner.listenerRegistered && owner.outgoingRequested)
                    }
                    if (!interrupted) {
                        synchronized(lock) {
                            if (valid(owner) && owner.settingsRequested &&
                                mutableSettingsState.value != AttSettingsState.READY) {
                                mutableSettingsState.value = AttSettingsState.UNAVAILABLE
                            }
                        }
                        log("event=att_listen_failed error=${e.javaClass.simpleName}: ${e.message}")
                        if (owner.stopped.await(1_000, TimeUnit.MILLISECONDS)) return
                    }
                }
            }
        }
    }

    private fun acceptPeerBearer(owner: Connection, openListener: () -> AttListener): Boolean {
        val listener = openListener()
        try {
            synchronized(lock) {
                if (!valid(owner)) return false
                owner.listenerRegistered = true
                if (owner.outgoingRequested) return false
                owner.listener = listener
            }
            log("event=att_listening psm=0x1f")
            runBearer(owner, listener.accept(), incoming = true)
            return true
        } finally {
            runCatching { listener.close() }
            synchronized(lock) {
                if (owner.listener === listener) owner.listener = null
            }
        }
    }

    private fun runBearer(owner: Connection, transport: AttTransport, incoming: Boolean) {
        val temporary = !incoming && owner.listen != null
        var session: Session? = null
        try {
            synchronized(lock) {
                if (!valid(owner) || (temporary && !owner.settingsRequested)) return
                owner.transport = transport
            }
            if (!incoming) connectWithTimeout(transport)
            val connected = Session(transport)
            session = connected
            synchronized(lock) {
                if (!valid(owner) || (temporary && !owner.settingsRequested)) return
                owner.session = connected
                owner.outgoingRequested = false
                owner.bearerReady.countDown()
                initializeSettings(owner, connected)
            }
            log("event=att_connected incoming=$incoming")
            val expiry = if (temporary) watchdog.schedule({
                log("event=att_outgoing_expired")
                connected.close()
            }, outgoingBearerLimitMillis, TimeUnit.MILLISECONDS) else null
            try {
                readLoop(connected)
            } finally {
                expiry?.cancel(false)
            }
        } finally {
            if (session != null) session.close() else runCatching { transport.close() }
            synchronized(lock) {
                if (owner.session === session) owner.session = null
                if (owner.transport === transport) owner.transport = null
                if (!temporary) signalBearerFinished(owner)
                if (connection === owner && owner.listen == null) characteristicList.clear()
            }
        }
    }

    private fun connectWithTimeout(transport: AttTransport) {
        val connecting = AtomicBoolean(true)
        val timeout = watchdog.schedule({
            if (connecting.compareAndSet(true, false)) {
                log("event=att_connect_timeout")
                runCatching { transport.close() }
            }
        }, connectTimeoutMillis, TimeUnit.MILLISECONDS)
        try {
            transport.connect()
            if (!connecting.compareAndSet(true, false)) throw IOException("ATT connect timed out")
        } finally {
            connecting.set(false)
            timeout.cancel(false)
        }
    }

    private fun signalBearerFinished(owner: Connection) {
        owner.bearerReady.countDown()
        owner.bearerReady = CountDownLatch(1)
    }

    private fun initializeSettings(owner: Connection, session: Session) {
        if (!owner.settingsRequested || session.initializing) return
        session.initializing = true
        updateSettingsState(owner, AttSettingsState.READING)
        Thread({ initialize(session) }, "ATT-Initialize").apply { isDaemon = true }.start()
    }

    private fun initialize(session: Session) {
        for (handle in ATTHandles.entries) {
            val value = readCharacteristic(session, handle, 2_000)
            if (!current(session)) return
            if (value != null) notifyValue(session, handle.value.toByte(), value)
        }
        for (handle in notifications) {
            request(session, byteArrayOf(0x12, handle.value.toByte(), 0x00, 0x01), 0x13, 2_000)
        }
        synchronized(lock) {
            // Rejected characteristics leave missing values, but the read attempt has finished.
            if (current(session)) mutableSettingsState.value = AttSettingsState.READY
        }
    }

    fun setOnNotificationReceived(listener: ((Byte, ByteArray) -> Unit)?) {
        onNotificationReceived = listener
    }

    fun enableNotification(handle: ATTCCCDHandles) {
        if (!notifications.add(handle)) return
        val initialized = synchronized(lock) { connection?.session?.initializing == true }
        if (!initialized) return
        writeCharacteristic(handle.value.toByte(), byteArrayOf(0x01))
    }

    fun getCachedCharacteristic(handle: ATTHandles): ByteArray? =
        synchronized(lock) { characteristicList[handle]?.copyOf() }

    fun getCharacteristic(handle: ATTHandles): ByteArray? =
        getCachedCharacteristic(handle) ?: readCharacteristic(handle)

    fun readCharacteristic(handle: ATTHandles, timeoutMillis: Long = 2_000): ByteArray? {
        val session = synchronized(lock) { connection?.session } ?: return null
        return readCharacteristic(session, handle, timeoutMillis)
    }

    private fun readCharacteristic(session: Session, handle: ATTHandles, timeoutMillis: Long): ByteArray? =
        synchronized(session.requestLock) {
            val response = request(session, byteArrayOf(0x0A, handle.value.toByte(), 0x00), 0x0B, timeoutMillis)
                ?: return null
            val value = response.copyOfRange(1, response.size)
            synchronized(lock) {
                if (!current(session)) return null
                characteristicList[handle] = value
            }
            value.copyOf()
        }

    fun writeCharacteristic(handle: ATTHandles, data: ByteArray, timeoutMillis: Long = 2_000): Boolean {
        val session = writableSession() ?: return false
        return synchronized(session.requestLock) {
            val value = data.copyOf()
            request(session, byteArrayOf(0x12, handle.value.toByte(), 0x00) + value, 0x13, timeoutMillis)
                ?: return false
            synchronized(lock) {
                if (!current(session)) return false
                characteristicList[handle] = value
                connection?.onSettingsValue?.invoke(handle, value.copyOf())
                true
            }
        }
    }

    fun writeCharacteristic(handle: Byte, data: ByteArray, timeoutMillis: Long = 2_000) {
        val session = synchronized(lock) { connection?.session } ?: return
        request(session, byteArrayOf(0x12, handle, 0x00) + data, 0x13, timeoutMillis)
    }

    private fun writableSession(): Session? {
        val (owner, ready) = synchronized(lock) {
            val active = connection ?: return null
            active.session?.takeIf(::current)?.let { return it }
            if (active.listen == null || !active.settingsRequested || !valid(active)) return null
            requestOutgoingBearer(active)
            active to active.bearerReady
        }
        if (!ready.await(connectTimeoutMillis + 1_000, TimeUnit.MILLISECONDS)) return null
        return synchronized(lock) { owner.session?.takeIf(::current) }
    }

    private fun request(session: Session, pdu: ByteArray, responseOpcode: Byte, timeoutMillis: Long): ByteArray? =
        synchronized(session.requestLock) {
            if (!current(session)) return null
            val pending = Pending(pdu[0], responseOpcode)
            session.pending = pending
            try {
                if (!current(session)) return null
                session.send(pdu)
                val response = pending.responses.poll(timeoutMillis, TimeUnit.MILLISECONDS)
                if (!current(session)) return null
                if (response == null) {
                    // A late response has no transaction ID. Do not let it satisfy the next request.
                    invalidate(session, "response_timeout")
                    return null
                }
                if (response.isEmpty()) return null
                if (response[0] == 0x01.toByte()) {
                    log("event=att_request_rejected opcode=${pdu[0]} error=${response.last()}")
                    return null
                }
                return response
            } catch (e: Exception) {
                invalidate(session, "request_${e.javaClass.simpleName}")
                return null
            } finally {
                session.pending = null
            }
        }

    private fun invalidate(session: Session, reason: String) {
        synchronized(lock) {
            if (connection?.session !== session || session.closed.get()) return
            characteristicList.clear()
        }
        log("event=att_transport_closed reason=$reason")
        session.close()
    }

    private fun readLoop(session: Session) {
        val buffer = ByteArray(ATT_RECEIVE_MTU)
        while (current(session)) {
            val len = session.transport.input.read(buffer)
            if (len < 0) {
                invalidate(session, "eof")
                return
            }
            if (len == 0 || !current(session)) continue
            val data = buffer.copyOf(len)
            peerReply(data)?.let(session::send)
            val pending = session.pending
            if (pending != null && (data[0] == pending.responseOpcode ||
                    (data[0] == 0x01.toByte() && data.size >= 5 && data[1] == pending.requestOpcode))) {
                pending.responses.offer(data)
            }
            if ((data[0] == 0x1B.toByte() || data[0] == 0x1D.toByte()) &&
                data.size >= 3 && data[2] == 0.toByte() && current(session)) {
                notifyValue(session, data[1], data.copyOfRange(3, data.size))
            }
        }
    }

    /** The bearer is bidirectional, but this app has no ATT attributes to expose. */
    private fun peerReply(pdu: ByteArray): ByteArray? {
        val opcode = pdu[0]
        fun error(code: Byte, hasHandle: Boolean): ByteArray = byteArrayOf(
            0x01, opcode,
            if (hasHandle) pdu.getOrElse(1) { 0 } else 0,
            if (hasHandle) pdu.getOrElse(2) { 0 } else 0,
            code
        )
        return when (opcode.toInt()) {
            0x02 -> if (pdu.size == 3) {
                byteArrayOf(0x03, ATT_RECEIVE_MTU.toByte(), (ATT_RECEIVE_MTU shr 8).toByte())
            } else error(0x04, false)
            0x04, 0x06, 0x08, 0x10 -> error(0x0A, true)
            0x0A, 0x0C, 0x12, 0x16 -> error(0x01, true)
            0x0E, 0x18, 0x20 -> error(0x06, false)
            0x1D -> if (pdu.size >= 3) byteArrayOf(0x1E) else null
            else -> null
        }
    }

    private fun notifyValue(session: Session, handle: Byte, value: ByteArray) {
        synchronized(lock) {
            if (!current(session)) return
            ATTHandles.entries.firstOrNull { it.value == handle.toInt().and(0xff) }?.let {
                characteristicList[it] = value.copyOf()
                connection?.onSettingsValue?.invoke(it, value.copyOf())
            }
        }
        try {
            onNotificationReceived?.invoke(handle, value)
        } catch (e: Exception) {
            log("event=att_notification_failed error=${e.javaClass.simpleName}")
        }
    }
}
