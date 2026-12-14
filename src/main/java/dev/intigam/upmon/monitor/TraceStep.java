package dev.intigam.upmon.monitor;

/** İzin (trace) bir adımı: okunan sembol ve otomatın verdiği karşılık. */
public record TraceStep(String symbol, boolean accepted, String from, String to, long at) {
}
