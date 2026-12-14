package dev.intigam.upmon.monitor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Bir uploadId için tutulan otomat örneği (parametrik izleme): durum + sayaç + iz.
 * Değişmez (immutable); her geçiş yeni bir kopya üretir, böylece depo atomik karşılaştır-ve-yaz yapabilir.
 *
 * Not: Jackson'ın fazladan alan üretmemesi için yardımcı metotlar get/is ile başlamaz.
 */
public record UploadSession(
        String uploadId,
        String fileName,
        String state,
        Verdict verdict,
        boolean leaked,
        Map<Integer, Long> parts,
        long createdAt,
        long lastEventAt,
        List<TraceStep> trace,
        int traceLength,
        int rejected,
        String violation) {

    public static final int TRACE_LIMIT = 60;

    public static UploadSession fresh(String uploadId, String fileName, String startState, long now) {
        return new UploadSession(uploadId, fileName, startState, Verdict.INCONCLUSIVE, false,
                new TreeMap<>(), now, now, List.of(), 0, 0, null);
    }

    public int partCount() {
        return parts.size();
    }

    public long totalBytes() {
        long sum = 0;
        for (long size : parts.values()) {
            sum += size;
        }
        return sum;
    }

    public UploadSession advance(String newState, Verdict newVerdict, TraceStep step, long now) {
        return new UploadSession(uploadId, fileName, newState, newVerdict, false, parts, createdAt, now,
                appended(step), traceLength + 1, rejected, violation);
    }

    public UploadSession reject(TraceStep step) {
        return new UploadSession(uploadId, fileName, state, verdict, leaked, parts, createdAt, lastEventAt,
                appended(step), traceLength + 1, rejected + 1, violation);
    }

    public UploadSession trapped(String trapState, String reason, TraceStep step, long now) {
        return new UploadSession(uploadId, fileName, trapState, Verdict.VIOLATION, false, parts, createdAt, now,
                appended(step), traceLength + 1, rejected + 1, violation == null ? reason : violation);
    }

    public UploadSession withPart(int partNumber, long size) {
        Map<Integer, Long> copy = new TreeMap<>(parts);
        copy.put(partNumber, size);
        return new UploadSession(uploadId, fileName, state, verdict, leaked, copy, createdAt, lastEventAt,
                trace, traceLength, rejected, violation);
    }

    public UploadSession withLeaked(boolean value) {
        return new UploadSession(uploadId, fileName, state, verdict, value, parts, createdAt, lastEventAt,
                trace, traceLength, rejected, violation);
    }

    private List<TraceStep> appended(TraceStep step) {
        List<TraceStep> copy = new ArrayList<>(trace);
        copy.add(step);
        if (copy.size() > TRACE_LIMIT) {
            copy = copy.subList(copy.size() - TRACE_LIMIT, copy.size());
        }
        return List.copyOf(copy);
    }
}
