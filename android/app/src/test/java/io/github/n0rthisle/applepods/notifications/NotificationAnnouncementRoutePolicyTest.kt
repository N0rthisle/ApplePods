package io.github.n0rthisle.applepods.notifications

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationAnnouncementRoutePolicyTest {
    private val localAddress = "AA:BB:CC:DD:EE:01"
    private val headsetAddress = "AA:BB:CC:DD:EE:02"
    private val otherAddress = "AA:BB:CC:DD:EE:03"

    private fun idleRoute(
        sourceAddress: String? = localAddress,
        routedOutputs: List<String> = listOf(headsetAddress),
        connected: Boolean = true,
        idle: Boolean = true
    ) = NotificationAnnouncementRoutePolicy.confirmsIdleLocalRoute(
        controlSessionConnected = connected,
        audioSourceIsIdle = idle,
        audioSourceAddress = sourceAddress,
        localAddress = localAddress,
        headsetAddress = headsetAddress,
        routedOutputAddresses = routedOutputs
    )

    @Test
    fun `confirms local and unassigned idle sources with speech routed to current headset`() {
        assertTrue(idleRoute())
        assertTrue(idleRoute(sourceAddress = "00:00:00:00:00:00"))
        assertTrue(idleRoute(routedOutputs = listOf(headsetAddress.lowercase())))
    }

    @Test
    fun `does not infer idle local route from unknown or remote source`() {
        assertFalse(idleRoute(sourceAddress = null))
        assertFalse(idleRoute(sourceAddress = otherAddress))
        assertFalse(idleRoute(idle = false))
    }

    @Test
    fun `requires live session and speech routed exclusively to current headset`() {
        assertFalse(idleRoute(connected = false))
        assertFalse(idleRoute(routedOutputs = emptyList()))
        assertFalse(idleRoute(routedOutputs = listOf(otherAddress)))
        assertFalse(idleRoute(routedOutputs = listOf(headsetAddress, "")))
    }

    @Test
    fun `allows announcement only when phone owns the AirPods audio route`() {
        assertTrue(
            NotificationAnnouncementRoutePolicy.canAnnounce(
                localOwnsConnection = true,
                remoteDeviceStreaming = false,
                activeAudioSourceIsLocal = false,
                activeAudioSourceIsRemote = false
            )
        )
    }

    @Test
    fun `allows announcement when AirPods confirm this phone is the active audio source`() {
        assertTrue(
            NotificationAnnouncementRoutePolicy.canAnnounce(
                localOwnsConnection = false,
                remoteDeviceStreaming = false,
                activeAudioSourceIsLocal = true,
                activeAudioSourceIsRemote = false
            )
        )
    }

    @Test
    fun `blocks announcement while Mac or another remote device is streaming`() {
        assertFalse(
            NotificationAnnouncementRoutePolicy.canAnnounce(
                localOwnsConnection = true,
                remoteDeviceStreaming = true,
                activeAudioSourceIsLocal = true,
                activeAudioSourceIsRemote = false
            )
        )
        assertFalse(
            NotificationAnnouncementRoutePolicy.canAnnounce(
                localOwnsConnection = true,
                remoteDeviceStreaming = false,
                activeAudioSourceIsLocal = false,
                activeAudioSourceIsRemote = true
            )
        )
    }

    @Test
    fun `allows an idle confirmed local route even without ownership`() {
        assertTrue(
            NotificationAnnouncementRoutePolicy.canAnnounce(
                localOwnsConnection = false,
                remoteDeviceStreaming = false,
                activeAudioSourceIsLocal = false,
                activeAudioSourceIsRemote = false,
                confirmedIdleLocalRoute = true
            )
        )
    }

    @Test
    fun `remote playback blocks even a confirmed idle local route`() {
        assertFalse(
            NotificationAnnouncementRoutePolicy.canAnnounce(
                localOwnsConnection = false,
                remoteDeviceStreaming = true,
                activeAudioSourceIsLocal = false,
                activeAudioSourceIsRemote = false,
                confirmedIdleLocalRoute = true
            )
        )
        assertFalse(
            NotificationAnnouncementRoutePolicy.canAnnounce(
                localOwnsConnection = false,
                remoteDeviceStreaming = false,
                activeAudioSourceIsLocal = false,
                activeAudioSourceIsRemote = true,
                confirmedIdleLocalRoute = true
            )
        )
    }

    @Test
    fun `fails closed while local ownership is unknown or lost`() {
        assertFalse(
            NotificationAnnouncementRoutePolicy.canAnnounce(
                localOwnsConnection = false,
                remoteDeviceStreaming = false,
                activeAudioSourceIsLocal = false,
                activeAudioSourceIsRemote = false
            )
        )
    }
}
