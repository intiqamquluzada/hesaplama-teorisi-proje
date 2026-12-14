package dev.intigam.upmon.monitor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

public final class InMemorySessionStore implements SessionStore {

    private final ConcurrentHashMap<String, UploadSession> sessions = new ConcurrentHashMap<>();

    @Override
    public void create(UploadSession session) {
        sessions.put(session.uploadId(), session);
    }

    @Override
    public Optional<UploadSession> find(String uploadId) {
        return Optional.ofNullable(sessions.get(uploadId));
    }

    @Override
    public List<UploadSession> findAll() {
        return new ArrayList<>(sessions.values());
    }

    @Override
    public Optional<UploadSession> update(String uploadId, UnaryOperator<UploadSession> change) {
        return Optional.ofNullable(sessions.computeIfPresent(uploadId, (id, current) -> change.apply(current)));
    }

    @Override
    public void delete(String uploadId) {
        sessions.remove(uploadId);
    }

    @Override
    public void clear() {
        sessions.clear();
    }

    @Override
    public String kind() {
        return "memory";
    }
}
