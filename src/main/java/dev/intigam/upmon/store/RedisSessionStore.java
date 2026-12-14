package dev.intigam.upmon.store;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.intigam.upmon.monitor.SessionStore;
import dev.intigam.upmon.monitor.UploadSession;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Oturumları Redis'te tutar: upmon:session:{uploadId} -> JSON, upmon:sessions -> kimlik kümesi.
 *
 * Geçişler atomik olmalı: aynı uploadId'ye paralel gelen iki parça aynı durumu okuyup birbirinin
 * yazdığını ezmemeli. Bunun için küçük bir Lua betiğiyle karşılaştır-ve-yaz (CAS) yapılır; değer
 * arada değiştiyse geçiş yeni değer üzerinden yeniden hesaplanır.
 */
public final class RedisSessionStore implements SessionStore {

    private static final String KEY_PREFIX = "upmon:session:";
    private static final String INDEX_KEY = "upmon:sessions";
    private static final int MAX_ATTEMPTS = 50;

    private static final DefaultRedisScript<Long> COMPARE_AND_SET = new DefaultRedisScript<>(
            "if redis.call('GET', KEYS[1]) == ARGV[1] then "
                    + "redis.call('SET', KEYS[1], ARGV[2]) return 1 "
                    + "else return 0 end",
            Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    public RedisSessionStore(StringRedisTemplate redis, ObjectMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
    }

    @Override
    public void create(UploadSession session) {
        redis.opsForValue().set(key(session.uploadId()), write(session));
        redis.opsForSet().add(INDEX_KEY, session.uploadId());
    }

    @Override
    public Optional<UploadSession> find(String uploadId) {
        String json = redis.opsForValue().get(key(uploadId));
        return json == null ? Optional.empty() : Optional.of(read(json));
    }

    @Override
    public List<UploadSession> findAll() {
        Set<String> ids = redis.opsForSet().members(INDEX_KEY);
        List<UploadSession> sessions = new ArrayList<>();
        if (ids == null || ids.isEmpty()) {
            return sessions;
        }
        List<String> keys = ids.stream().map(RedisSessionStore::key).toList();
        List<String> values = redis.opsForValue().multiGet(keys);
        if (values != null) {
            for (String json : values) {
                if (json != null) {
                    sessions.add(read(json));
                }
            }
        }
        return sessions;
    }

    @Override
    public Optional<UploadSession> update(String uploadId, UnaryOperator<UploadSession> change) {
        String key = key(uploadId);
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            String currentJson = redis.opsForValue().get(key);
            if (currentJson == null) {
                return Optional.empty();
            }
            UploadSession next = change.apply(read(currentJson));
            Long swapped = redis.execute(COMPARE_AND_SET, List.of(key), currentJson, write(next));
            if (swapped != null && swapped == 1L) {
                return Optional.of(next);
            }
        }
        throw new IllegalStateException("Oturum güncellenemedi (çok fazla eş zamanlı yazma): " + uploadId);
    }

    @Override
    public void delete(String uploadId) {
        redis.delete(key(uploadId));
        redis.opsForSet().remove(INDEX_KEY, uploadId);
    }

    @Override
    public void clear() {
        Set<String> ids = redis.opsForSet().members(INDEX_KEY);
        if (ids != null && !ids.isEmpty()) {
            redis.delete(ids.stream().map(RedisSessionStore::key).toList());
        }
        redis.delete(INDEX_KEY);
    }

    @Override
    public String kind() {
        return "redis";
    }

    private static String key(String uploadId) {
        return KEY_PREFIX + uploadId;
    }

    private String write(UploadSession session) {
        try {
            return mapper.writeValueAsString(session);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private UploadSession read(String json) {
        try {
            return mapper.readValue(json, UploadSession.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
