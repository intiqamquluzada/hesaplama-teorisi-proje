package dev.intigam.upmon;

import dev.intigam.upmon.automata.Symbol;
import dev.intigam.upmon.automata.UploadProtocol;
import dev.intigam.upmon.monitor.Decision;
import dev.intigam.upmon.monitor.EventLog;
import dev.intigam.upmon.monitor.InMemorySessionStore;
import dev.intigam.upmon.monitor.MonitorMode;
import dev.intigam.upmon.monitor.MonitorSettings;
import dev.intigam.upmon.monitor.ProtocolMonitor;
import dev.intigam.upmon.monitor.Verdict;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProtocolMonitorTest {

    private final long[] now = {1_000L};
    private MonitorSettings settings;
    private ProtocolMonitor monitor;

    @BeforeEach
    void setUp() {
        settings = new MonitorSettings(MonitorMode.STRICT, 30, 10_000);
        monitor = new ProtocolMonitor(UploadProtocol.dfa(), new InMemorySessionStore(), settings, new EventLog(),
                () -> now[0]);
    }

    @Test
    void strictModeTrapsTheSessionForGood() {
        monitor.init("a", "a.bin");
        Decision refused = monitor.event("a", Symbol.COMPLETE, null, 0);
        assertFalse(refused.accepted());
        assertEquals(409, refused.httpStatus());
        assertEquals(Verdict.VIOLATION, refused.verdict());

        assertFalse(monitor.event("a", Symbol.ABORT, null, null).accepted(), "tuzaktan çıkış yok");
        assertEquals(UploadProtocol.TRAP, monitor.session("a").orElseThrow().state());
    }

    @Test
    void enforceModeRefusesTheCallButKeepsTheState() {
        settings.setMode(MonitorMode.ENFORCE);
        monitor.init("a", "a.bin");
        assertFalse(monitor.event("a", Symbol.COMPLETE, null, 0).accepted());
        assertEquals(UploadProtocol.OPEN, monitor.session("a").orElseThrow().state());
        assertTrue(monitor.event("a", Symbol.PART, 1, null).accepted());
        assertEquals(Verdict.VALID, monitor.event("a", Symbol.COMPLETE, null, 1).verdict());
    }

    @Test
    void counterCatchesWhatTheAutomatonCannot() {
        monitor.init("a", "a.bin");
        monitor.event("a", Symbol.PART, 1, null);
        monitor.event("a", Symbol.PART, 2, null);
        monitor.event("a", Symbol.PART, 2, null); // aynı parçanın yeniden gönderimi sayacı artırmaz
        assertEquals(2, monitor.session("a").orElseThrow().partCount());

        Decision refused = monitor.event("a", Symbol.COMPLETE, null, 3);
        assertFalse(refused.accepted());
        assertEquals(Decision.RULE_COUNTER, refused.rule());
    }

    @Test
    void unknownUploadIdIsAWordThatDoesNotStartWithInit() {
        Decision refused = monitor.event("yok", Symbol.PART, 1, null);
        assertFalse(refused.accepted());
        assertEquals(404, refused.httpStatus());
    }

    @Test
    void inconclusiveSessionsLeakAfterTheTimeout() {
        monitor.init("a", "a.bin");
        monitor.event("a", Symbol.PART, 1, null);

        now[0] += 29_000;
        assertEquals(0, monitor.sweepLeaks());
        now[0] += 2_000;
        assertEquals(1, monitor.sweepLeaks());
        assertTrue(monitor.session("a").orElseThrow().leaked());
        assertEquals(0, monitor.sweepLeaks(), "aynı sızıntı iki kez raporlanmaz");

        assertTrue(monitor.event("a", Symbol.ABORT, null, null).accepted());
        assertFalse(monitor.session("a").orElseThrow().leaked());
    }

    @Test
    void parallelPartsOnOneSessionAreNotLost() {
        monitor.init("a", "a.bin");
        IntStream.rangeClosed(1, 2_000).parallel().forEach(n -> monitor.event("a", Symbol.PART, n, null));
        assertEquals(2_000, monitor.session("a").orElseThrow().partCount());
    }
}
