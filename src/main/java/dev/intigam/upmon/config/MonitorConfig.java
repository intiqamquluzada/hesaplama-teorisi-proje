package dev.intigam.upmon.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.intigam.upmon.automata.Dfa;
import dev.intigam.upmon.automata.UploadProtocol;
import dev.intigam.upmon.monitor.EventLog;
import dev.intigam.upmon.monitor.InMemorySessionStore;
import dev.intigam.upmon.monitor.MonitorMode;
import dev.intigam.upmon.monitor.MonitorSettings;
import dev.intigam.upmon.monitor.ProtocolMonitor;
import dev.intigam.upmon.monitor.SessionStore;
import dev.intigam.upmon.storage.PartStorage;
import dev.intigam.upmon.store.RedisSessionStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.nio.file.Path;

@Configuration
@EnableScheduling
public class MonitorConfig {

    @Bean
    public Dfa protocolDfa() {
        return UploadProtocol.dfa();
    }

    @Bean
    public MonitorSettings monitorSettings(
            @Value("${upmon.mode:STRICT}") MonitorMode mode,
            @Value("${upmon.leak-timeout-seconds:30}") int leakTimeoutSeconds,
            @Value("${upmon.max-parts:10000}") int maxParts) {
        return new MonitorSettings(mode, leakTimeoutSeconds, maxParts);
    }

    @Bean
    public EventLog eventLog() {
        return new EventLog();
    }

    @Bean
    @ConditionalOnProperty(name = "upmon.store", havingValue = "memory", matchIfMissing = true)
    public SessionStore inMemorySessionStore() {
        return new InMemorySessionStore();
    }

    @Bean
    @ConditionalOnProperty(name = "upmon.store", havingValue = "redis")
    public SessionStore redisSessionStore(StringRedisTemplate redis, ObjectMapper mapper) {
        return new RedisSessionStore(redis, mapper);
    }

    @Bean
    public ProtocolMonitor protocolMonitor(Dfa dfa, SessionStore store, MonitorSettings settings, EventLog events) {
        return new ProtocolMonitor(dfa, store, settings, events, System::currentTimeMillis);
    }

    @Bean
    public PartStorage partStorage(
            @Value("${upmon.storage-dir:${java.io.tmpdir}/upmon-storage}") String storageDir) {
        return new PartStorage(Path.of(storageDir));
    }
}
