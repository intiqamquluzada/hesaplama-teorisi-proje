package dev.intigam.upmon.monitor;

/**
 * Arayüze akan olay.
 * kind: "transition" (bir sembol okundu), "update" (oturum verisi değişti), "leak" (zaman aşımı),
 * "removed", "reset", "settings".
 */
public record MonitorEvent(
        long seq,
        long at,
        String kind,
        String uploadId,
        String symbol,
        String from,
        String to,
        boolean accepted,
        int httpStatus,
        String rule,
        String message,
        UploadSession session) {
}
