package io.github.n0rthisle.applepods.keepbridge;

/** Thread-safe state shared by the virtual BLE hooks and the ApplePods broadcast receiver. */
public final class KeepHeartRateState {
    public static final long STALE_AFTER_MILLIS = 6_500L;
    public static final long WARMUP_STALE_AFTER_MILLIS = 30_000L;
    public static final int MIN_BPM = 30;
    public static final int MAX_BPM = 220;

    private boolean enabled;
    private boolean streaming;
    private int bpm = -1;
    private long receivedAtElapsedRealtime;
    private String deviceName = VirtualHeartRateBleSpec.DEFAULT_DEVICE_NAME;
    private int batteryLevel = -1;

    public synchronized void update(
            boolean enabled,
            boolean streaming,
            int bpm,
            long receivedAtElapsedRealtime
    ) {
        update(enabled, streaming, bpm, receivedAtElapsedRealtime, deviceName, batteryLevel);
    }

    public synchronized void update(
            boolean enabled,
            boolean streaming,
            int bpm,
            long receivedAtElapsedRealtime,
            String deviceName,
            int batteryLevel
    ) {
        this.enabled = enabled;
        this.streaming = streaming;
        this.bpm = bpm;
        this.receivedAtElapsedRealtime = receivedAtElapsedRealtime;
        this.deviceName = VirtualHeartRateBleSpec.sanitizeDeviceName(deviceName);
        this.batteryLevel = (batteryLevel >= 0 && batteryLevel <= 100) ? batteryLevel : -1;
    }

    public synchronized boolean isActive(long nowElapsedRealtime) {
        return enabled
                && streaming
                && bpm >= MIN_BPM
                && bpm <= MAX_BPM
                && receivedAtElapsedRealtime > 0L
                && nowElapsedRealtime - receivedAtElapsedRealtime <= STALE_AFTER_MILLIS;
    }

    /**
     * Returns true while ApplePods heart-rate monitoring is enabled and fresh enough for the
     * virtual BLE peripheral to be discoverable and connectable (including warmup before the
     * first non-warmup BPM arrives).
     */
    public synchronized boolean isAdvertising(long nowElapsedRealtime) {
        if (!enabled || receivedAtElapsedRealtime <= 0L) {
            return false;
        }
        long age = nowElapsedRealtime - receivedAtElapsedRealtime;
        if (age < 0L) {
            return false;
        }
        if (streaming) {
            return bpm >= MIN_BPM && bpm <= MAX_BPM && age <= STALE_AFTER_MILLIS;
        }
        return age <= WARMUP_STALE_AFTER_MILLIS;
    }

    public synchronized long getStaleDelayMillis() {
        return streaming ? STALE_AFTER_MILLIS : WARMUP_STALE_AFTER_MILLIS;
    }

    public synchronized int getBpm(long nowElapsedRealtime) {
        return isActive(nowElapsedRealtime) ? bpm : -1;
    }

    public synchronized String getDeviceName() {
        return deviceName;
    }

    public synchronized int getBatteryLevel() {
        return batteryLevel;
    }
}
