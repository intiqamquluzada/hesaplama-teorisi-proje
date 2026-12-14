package dev.intigam.upmon.monitor;

import dev.intigam.upmon.automata.Dfa;
import dev.intigam.upmon.automata.Symbol;
import dev.intigam.upmon.automata.UploadProtocol;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

/**
 * Çalışma zamanı izleyicisi. Her uploadId için DFA'nın ayrı bir örneğini (durum + sayaç) yürütür.
 *
 * <ul>
 *   <li>Sıralama kuralları (düzgün dil) DFA'nın geçiş fonksiyonuyla denetlenir.</li>
 *   <li>"Bildirilen parça sayısı = yüklenen parça sayısı" kuralı düzgün değildir (aⁿbⁿ);
 *       otomatın yanındaki sayaçla denetlenir.</li>
 *   <li>Karar üç değerlidir: tuzak durumu = ihlal, kabul durumu = geçerli, diğerleri = henüz belli değil.</li>
 * </ul>
 */
public final class ProtocolMonitor {

    private final Dfa dfa;
    private final SessionStore store;
    private final MonitorSettings settings;
    private final EventLog events;
    private final LongSupplier clock;

    public ProtocolMonitor(Dfa dfa, SessionStore store, MonitorSettings settings, EventLog events, LongSupplier clock) {
        this.dfa = dfa;
        this.store = store;
        this.settings = settings;
        this.events = events;
        this.clock = clock;
    }

    /** init: yeni bir otomat örneği q0'da yaratılır ve init sembolü okunur. */
    public Decision init(String uploadId, String fileName) {
        long now = clock.getAsLong();
        String from = dfa.start();
        String to = dfa.step(from, Symbol.INIT);
        TraceStep step = new TraceStep(Symbol.INIT.token(), true, from, to, now);
        UploadSession session = UploadSession.fresh(uploadId, fileName, from, now)
                .advance(to, verdictOf(to), step, now);
        store.create(session);
        Decision decision = new Decision(true, 201, uploadId, Symbol.INIT.token(), from, to, session.verdict(),
                Decision.RULE_DFA, "Yükleme oturumu açıldı.", session);
        events.publish(now, "transition", decision, session, null);
        return decision;
    }

    /**
     * init dışındaki semboller.
     *
     * @param partNumber    yalnızca PART için
     * @param expectedParts yalnızca COMPLETE için: istemcinin bildirdiği parça sayısı
     */
    public Decision event(String uploadId, Symbol symbol, Integer partNumber, Integer expectedParts) {
        long now = clock.getAsLong();
        AtomicReference<Decision> result = new AtomicReference<>();

        Optional<UploadSession> updated = store.update(uploadId, current -> {
            String from = current.state();
            String target = dfa.step(from, symbol);

            String rule = Decision.RULE_DFA;
            String problem = null;
            if (dfa.isTrap(from)) {
                problem = "Oturum tuzak durumunda; buradan çıkış yok.";
            } else if (dfa.isTrap(target)) {
                problem = explain(from, symbol);
            } else if (symbol == Symbol.PART) {
                boolean isNew = !current.parts().containsKey(partNumber);
                if (partNumber < 1 || partNumber > settings.getMaxParts()
                        || (isNew && current.partCount() >= settings.getMaxParts())) {
                    rule = Decision.RULE_COUNTER;
                    problem = "Parça numarası 1 ile " + settings.getMaxParts() + " arasında olmalı.";
                }
            } else if (symbol == Symbol.COMPLETE
                    && (expectedParts == null || expectedParts != current.partCount())) {
                rule = Decision.RULE_COUNTER;
                problem = "complete " + expectedParts + " parça bildirdi, yüklenen parça sayısı "
                        + current.partCount() + ". Bu kural sayma gerektirir; otomat değil sayaç yakaladı.";
            }

            if (problem == null) {
                TraceStep step = new TraceStep(symbol.token(), true, from, target, now);
                UploadSession next = current.advance(target, verdictOf(target), step, now);
                if (symbol == Symbol.PART && !next.parts().containsKey(partNumber)) {
                    next = next.withPart(partNumber, 0L);
                }
                result.set(new Decision(true, 200, uploadId, symbol.token(), from, target, next.verdict(), rule,
                        accepted(symbol, next), next));
                return next;
            }

            if (settings.getMode() == MonitorMode.STRICT && !dfa.isTrap(from)) {
                TraceStep step = new TraceStep(symbol.token(), false, from, UploadProtocol.TRAP, now);
                UploadSession next = current.trapped(UploadProtocol.TRAP, problem, step, now);
                result.set(new Decision(false, 409, uploadId, symbol.token(), from, UploadProtocol.TRAP,
                        Verdict.VIOLATION, rule, problem, next));
                return next;
            }
            TraceStep step = new TraceStep(symbol.token(), false, from, from, now);
            UploadSession next = current.reject(step);
            result.set(new Decision(false, 409, uploadId, symbol.token(), from, from, next.verdict(), rule,
                    problem, next));
            return next;
        });

        Decision decision;
        if (updated.isEmpty()) {
            // Hiç init görülmemiş bir kimlik: kelime init ile başlamıyor, q0'dan doğrudan tuzağa gider.
            decision = new Decision(false, 404, uploadId, symbol.token(), dfa.start(), UploadProtocol.TRAP,
                    Verdict.VIOLATION, Decision.RULE_DFA,
                    "Bu uploadId için init yapılmamış; kelime init ile başlamak zorunda.", null);
        } else {
            decision = result.get();
        }
        events.publish(now, "transition", decision, decision.session(), null);
        return decision;
    }

    /** Parça diske yazıldıktan sonra boyutu kaydeder (sahipsiz bayt hesabı için). */
    public Optional<UploadSession> recordPartSize(String uploadId, int partNumber, long size) {
        Optional<UploadSession> updated = store.update(uploadId, current -> current.withPart(partNumber, size));
        updated.ifPresent(session -> events.publish(clock.getAsLong(), "update", null, session, null));
        return updated;
    }

    /**
     * "Henüz belli değil" durumunda zaman aşımına uğrayan oturumları sızıntı olarak işaretler.
     * "Eninde sonunda complete ya da abort gelir" bir canlılık (liveness) özelliğidir; sonlu bir
     * ön ekte çürütülemez. Bu yüzden karar otomattan değil zaman aşımından gelir.
     */
    public int sweepLeaks() {
        long now = clock.getAsLong();
        long timeoutMs = settings.getLeakTimeoutSeconds() * 1000L;
        int found = 0;
        for (UploadSession candidate : store.findAll()) {
            if (!isLeakCandidate(candidate, now, timeoutMs)) {
                continue;
            }
            AtomicReference<Boolean> flagged = new AtomicReference<>(false);
            Optional<UploadSession> updated = store.update(candidate.uploadId(), current -> {
                boolean leak = isLeakCandidate(current, now, timeoutMs);
                flagged.set(leak);
                return leak ? current.withLeaked(true) : current;
            });
            if (updated.isPresent() && flagged.get()) {
                found++;
                events.publish(now, "leak", null, updated.get(),
                        settings.getLeakTimeoutSeconds() + " saniyedir ne complete ne abort geldi; "
                                + updated.get().partCount() + " parça depoda sahipsiz duruyor.");
            }
        }
        return found;
    }

    public List<UploadSession> sessions() {
        return store.findAll();
    }

    public Optional<UploadSession> session(String uploadId) {
        return store.find(uploadId);
    }

    /** Protokol dışı yönetim işlemi: oturumu izleyiciden kaldırır. */
    public void remove(String uploadId) {
        Optional<UploadSession> existing = store.find(uploadId);
        store.delete(uploadId);
        existing.ifPresent(session -> events.publish(clock.getAsLong(), "removed", null, session, null));
    }

    public void reset() {
        store.clear();
        events.clear();
        events.publish(clock.getAsLong(), "reset", null, null, null);
    }

    public void settingsChanged() {
        events.publish(clock.getAsLong(), "settings", null, null, null);
    }

    public Verdict verdictOf(String state) {
        if (dfa.isTrap(state)) {
            return Verdict.VIOLATION;
        }
        return dfa.isAccepting(state) ? Verdict.VALID : Verdict.INCONCLUSIVE;
    }

    private static boolean isLeakCandidate(UploadSession session, long now, long timeoutMs) {
        return session.verdict() == Verdict.INCONCLUSIVE && !session.leaked()
                && now - session.lastEventAt() >= timeoutMs;
    }

    private static String accepted(Symbol symbol, UploadSession session) {
        return switch (symbol) {
            case PART -> "Parça kabul edildi; sayaç " + session.partCount() + ".";
            case LIST -> "Parçalar listelendi.";
            case COMPLETE -> "Yükleme tamamlandı; oturum kabul durumunda kapandı.";
            case ABORT -> "Yükleme iptal edildi; oturum kabul durumunda kapandı.";
            case INIT -> "Yükleme oturumu açıldı.";
        };
    }

    private static String explain(String from, Symbol symbol) {
        if (UploadProtocol.COMPLETED.equals(from)) {
            return "Yükleme tamamlanmıştı; complete sonrasında hiçbir çağrı kabul edilmez.";
        }
        if (UploadProtocol.ABORTED.equals(from)) {
            return "Yükleme iptal edilmişti; abort sonrasında hiçbir çağrı kabul edilmez.";
        }
        if (UploadProtocol.OPEN.equals(from) && symbol == Symbol.COMPLETE) {
            return "Hiç parça yüklenmeden complete çağrıldı.";
        }
        if (symbol == Symbol.INIT) {
            return "Açık bir oturumda yeniden init çağrılamaz.";
        }
        return "Bu durumda " + symbol.token() + " çağrısına izin yok.";
    }
}
