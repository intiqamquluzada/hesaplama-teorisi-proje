package dev.intigam.upmon.monitor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Son olayların halka tamponu ve canlı dinleyiciler (SSE). */
public final class EventLog {

    private static final int CAPACITY = 200;

    private final Deque<MonitorEvent> recent = new ArrayDeque<>();
    private final List<Consumer<MonitorEvent>> listeners = new CopyOnWriteArrayList<>();
    private long seq;

    public void subscribe(Consumer<MonitorEvent> listener) {
        listeners.add(listener);
    }

    public void publish(long at, String kind, Decision decision, UploadSession session, String message) {
        MonitorEvent event;
        synchronized (this) {
            seq++;
            if (decision != null) {
                event = new MonitorEvent(seq, at, kind, decision.uploadId(), decision.symbol(), decision.from(),
                        decision.to(), decision.accepted(), decision.httpStatus(), decision.rule(),
                        decision.message(), decision.session());
            } else {
                event = new MonitorEvent(seq, at, kind, session == null ? null : session.uploadId(), null, null,
                        null, true, 0, null, message, session);
            }
            if ("transition".equals(kind) || "leak".equals(kind)) {
                recent.addLast(event);
                if (recent.size() > CAPACITY) {
                    recent.removeFirst();
                }
            }
        }
        for (Consumer<MonitorEvent> listener : listeners) {
            listener.accept(event);
        }
    }

    public synchronized List<MonitorEvent> recent() {
        return new ArrayList<>(recent);
    }

    public synchronized void clear() {
        recent.clear();
    }
}
