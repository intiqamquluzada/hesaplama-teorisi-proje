package dev.intigam.upmon.web;

import dev.intigam.upmon.monitor.EventLog;
import dev.intigam.upmon.monitor.MonitorEvent;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** İzleyici olaylarını Server-Sent Events ile bağlı tarayıcılara yayar. */
@Component
public class SseHub {

    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();

    public SseHub(EventLog events) {
        events.subscribe(this::broadcast);
    }

    public SseEmitter connect() {
        SseEmitter emitter = new SseEmitter(0L); // zaman aşımı yok
        emitters.add(emitter);
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(error -> emitters.remove(emitter));
        return emitter;
    }

    private void broadcast(MonitorEvent event) {
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name("monitor").data(event, MediaType.APPLICATION_JSON));
            } catch (Exception e) {
                emitters.remove(emitter);
            }
        }
    }

    /** Ara vekillerin boşta kalan bağlantıyı kapatmaması ve kopan istemcilerin ayıklanması için. */
    @Scheduled(fixedDelay = 15000)
    public void heartbeat() {
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().comment("hb"));
            } catch (Exception e) {
                emitters.remove(emitter);
            }
        }
    }
}
