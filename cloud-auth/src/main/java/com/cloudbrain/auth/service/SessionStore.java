package com.cloudbrain.auth.service;

import java.time.Duration;
import java.util.Optional;

public interface SessionStore {
    Optional<String> getActiveSession(Long userId);
    void saveActiveSession(Long userId, String sessionId, Duration ttl);
    void clearActiveSession(Long userId);
    void blacklistJti(String jti, Duration ttl);
}
