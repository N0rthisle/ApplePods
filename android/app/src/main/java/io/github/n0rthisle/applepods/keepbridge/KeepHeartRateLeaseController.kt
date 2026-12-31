package io.github.n0rthisle.applepods.keepbridge

/**
 * Coordinates the two independent heart-rate demand sources in AirPodsService:
 * manual user control in ApplePods UI and automatic lease-based reverse wakeup from Keep.
 *
 * Explicit user OFF or session resets clear both sources. Task removal preserves monitoring
 * when ApplePods is hidden from Recents or while Keep holds an active lease.
 */
class KeepHeartRateLeaseController {
    private var manualRequested = false
    private var keepLeaseActive = false
    private var keepLeaseExpiresAtMillis = 0L

    fun isKeepLeaseActive(nowMillis: Long): Boolean =
        keepLeaseActive && nowMillis < keepLeaseExpiresAtMillis

    fun shouldMonitor(nowMillis: Long): Boolean =
        manualRequested || isKeepLeaseActive(nowMillis)

    fun shouldPreserveOnTaskRemoved(
        hiddenFromRecents: Boolean,
        nowMillis: Long
    ): Boolean = hiddenFromRecents || isKeepLeaseActive(nowMillis)

    fun onManualToggle(enabled: Boolean): Boolean {
        if (enabled) {
            manualRequested = true
            return true
        }
        manualRequested = false
        keepLeaseActive = false
        keepLeaseExpiresAtMillis = 0L
        return false
    }

    /**
     * Grants or refreshes a Keep heart-rate lease. Returns true if heart-rate monitoring
     * should be active (caller starts probing if not already running).
     */
    fun onKeepAcquire(nowMillis: Long, ttlMillis: Long): Boolean {
        val safeTtl = ttlMillis.coerceAtLeast(1_000L)
        keepLeaseActive = true
        keepLeaseExpiresAtMillis = nowMillis + safeTtl
        return true
    }

    /**
     * Extends an already active Keep lease. Never restarts monitoring if the lease was
     * already cleared by manual user OFF or session reset.
     */
    fun onKeepRenew(nowMillis: Long, ttlMillis: Long): Boolean {
        if (!isKeepLeaseActive(nowMillis)) {
            keepLeaseActive = false
            keepLeaseExpiresAtMillis = 0L
            return false
        }
        val safeTtl = ttlMillis.coerceAtLeast(1_000L)
        keepLeaseExpiresAtMillis = nowMillis + safeTtl
        return true
    }

    /**
     * Releases the Keep lease. Returns true if AirPodsService should stop probing now
     * (i.e. manual heart-rate monitoring is not enabled).
     */
    fun onKeepRelease(): Boolean {
        val hadLease = keepLeaseActive
        keepLeaseActive = false
        keepLeaseExpiresAtMillis = 0L
        return hadLease && !manualRequested
    }

    /**
     * Evaluates lease timeout. Returns true if the lease expired and monitoring should stop.
     */
    fun onLeaseTimeoutCheck(nowMillis: Long): Boolean {
        if (!keepLeaseActive || nowMillis < keepLeaseExpiresAtMillis) {
            return false
        }
        keepLeaseActive = false
        keepLeaseExpiresAtMillis = 0L
        return !manualRequested
    }

    fun onSessionReset() {
        manualRequested = false
        keepLeaseActive = false
        keepLeaseExpiresAtMillis = 0L
    }
}
