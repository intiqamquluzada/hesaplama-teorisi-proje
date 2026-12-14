package dev.intigam.upmon.web;

import dev.intigam.upmon.automata.Dfa;
import dev.intigam.upmon.automata.UploadProtocol;
import dev.intigam.upmon.monitor.EventLog;
import dev.intigam.upmon.monitor.MonitorMode;
import dev.intigam.upmon.monitor.MonitorSettings;
import dev.intigam.upmon.monitor.ProtocolMonitor;
import dev.intigam.upmon.monitor.SessionStore;
import dev.intigam.upmon.storage.PartStorage;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.LinkedHashMap;
import java.util.Map;

/** Arayüzün kullandığı yönetim uçları. Bunlar protokolün parçası değildir, izleyiciden geçmez. */
@RestController
@RequestMapping("/api/monitor")
public class MonitorController {

    private final ProtocolMonitor monitor;
    private final MonitorSettings settings;
    private final EventLog events;
    private final SessionStore store;
    private final PartStorage storage;
    private final SseHub hub;
    private final Dfa dfa;

    public MonitorController(ProtocolMonitor monitor, MonitorSettings settings, EventLog events,
                             SessionStore store, PartStorage storage, SseHub hub, Dfa dfa) {
        this.monitor = monitor;
        this.settings = settings;
        this.events = events;
        this.store = store;
        this.storage = storage;
        this.hub = hub;
        this.dfa = dfa;
    }

    /** Sayfa açılışında gereken her şey: otomat, oturumlar, son olaylar, ayarlar. */
    @GetMapping("/snapshot")
    public Map<String, Object> snapshot() {
        Dfa minimal = dfa.minimize();
        Map<String, Object> automaton = new LinkedHashMap<>();
        automaton.put("regex", UploadProtocol.REGEX);
        automaton.put("full", dfa.describe());
        automaton.put("minimal", minimal.describe());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("now", System.currentTimeMillis());
        body.put("store", store.kind());
        body.put("settings", settingsView());
        body.put("automaton", automaton);
        body.put("sessions", monitor.sessions());
        body.put("events", events.recent());
        return body;
    }

    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        return hub.connect();
    }

    @PutMapping("/settings")
    public Map<String, Object> updateSettings(@RequestBody SettingsRequest request) {
        if (request.mode() != null) {
            settings.setMode(request.mode());
        }
        if (request.leakTimeoutSeconds() != null) {
            settings.setLeakTimeoutSeconds(request.leakTimeoutSeconds());
        }
        monitor.settingsChanged();
        return settingsView();
    }

    /** Oturumu ve diskteki parçalarını kaldırır (ör. tuzağa düşmüş bir oturumun artıklarını temizlemek için). */
    @DeleteMapping("/sessions/{uploadId}")
    public void remove(@PathVariable("uploadId") String uploadId) {
        storage.deleteParts(uploadId);
        monitor.remove(uploadId);
    }

    @PostMapping("/reset")
    public void reset() {
        storage.clear();
        monitor.reset();
    }

    private Map<String, Object> settingsView() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("mode", settings.getMode());
        view.put("leakTimeoutSeconds", settings.getLeakTimeoutSeconds());
        view.put("maxParts", settings.getMaxParts());
        return view;
    }

    public record SettingsRequest(MonitorMode mode, Integer leakTimeoutSeconds) {
    }
}
