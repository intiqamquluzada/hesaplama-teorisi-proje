package dev.intigam.upmon.web;

import dev.intigam.upmon.monitor.ProtocolMonitor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** "Henüz belli değil" durumunda zaman aşımına uğrayan yüklemeleri periyodik olarak sızıntı diye işaretler. */
@Component
public class LeakDetector {

    private final ProtocolMonitor monitor;

    public LeakDetector(ProtocolMonitor monitor) {
        this.monitor = monitor;
    }

    @Scheduled(fixedDelayString = "${upmon.sweep-interval-ms:1000}")
    public void sweep() {
        monitor.sweepLeaks();
    }
}
