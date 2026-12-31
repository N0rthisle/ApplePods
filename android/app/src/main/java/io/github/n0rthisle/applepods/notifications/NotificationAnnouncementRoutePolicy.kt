/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.
*/

package io.github.n0rthisle.applepods.notifications

object NotificationAnnouncementRoutePolicy {
    fun confirmsIdleLocalRoute(
        controlSessionConnected: Boolean,
        audioSourceIsIdle: Boolean,
        audioSourceAddress: String?,
        localAddress: String,
        headsetAddress: String?,
        routedOutputAddresses: List<String>
    ): Boolean {
        if (!controlSessionConnected || !audioSourceIsIdle || localAddress.isBlank() ||
            headsetAddress.isNullOrBlank() || routedOutputAddresses.isEmpty()
        ) return false
        val sourceIsLocalOrUnassigned = audioSourceAddress.equals(localAddress, ignoreCase = true) ||
            audioSourceAddress == "00:00:00:00:00:00"
        return sourceIsLocalOrUnassigned &&
            routedOutputAddresses.all { it.equals(headsetAddress, ignoreCase = true) }
    }

    fun canAnnounce(
        localOwnsConnection: Boolean,
        remoteDeviceStreaming: Boolean,
        activeAudioSourceIsLocal: Boolean,
        activeAudioSourceIsRemote: Boolean,
        confirmedIdleLocalRoute: Boolean = false
    ): Boolean {
        if (remoteDeviceStreaming || activeAudioSourceIsRemote) return false
        return localOwnsConnection || activeAudioSourceIsLocal || confirmedIdleLocalRoute
    }
}
