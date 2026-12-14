package dev.intigam.upmon.monitor;

/** Çalışırken arayüzden değiştirilebilen ayarlar. */
public final class MonitorSettings {

    private volatile MonitorMode mode;
    private volatile int leakTimeoutSeconds;
    private final int maxParts;

    public MonitorSettings(MonitorMode mode, int leakTimeoutSeconds, int maxParts) {
        this.mode = mode;
        this.leakTimeoutSeconds = leakTimeoutSeconds;
        this.maxParts = maxParts;
    }

    public MonitorMode getMode() {
        return mode;
    }

    public void setMode(MonitorMode mode) {
        this.mode = mode;
    }

    public int getLeakTimeoutSeconds() {
        return leakTimeoutSeconds;
    }

    public void setLeakTimeoutSeconds(int leakTimeoutSeconds) {
        this.leakTimeoutSeconds = Math.max(1, leakTimeoutSeconds);
    }

    /** S3'teki 10.000 parça sınırının karşılığı. */
    public int getMaxParts() {
        return maxParts;
    }
}
