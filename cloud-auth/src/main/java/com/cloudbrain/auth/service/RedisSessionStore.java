package com.cloudbrain.auth.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages single-device login sessions & revoked JWT blacklist in Redis
 * (replacing the legacy sys_user.status hijack). Gracefully falls back to
 * in-memory store only when Redis is explicitly disabled or unreachable in local dev.
 */
@Slf4j
@Component
public class RedisSessionStore implements SessionStore {

    private static final String SESSION_KEY_PREFIX = "auth:session:";
    private static final String BLACKLIST_KEY_PREFIX = "auth:blacklist:";

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final boolean redisEnabled;
    private final ConcurrentHashMap<Long, String> localFallbackSessions = new ConcurrentHashMap<>();

    public RedisSessionStore(ObjectProvider<StringRedisTemplate> redisTemplateProvider,
                             @Value("${cloudbrain.auth.redis-enabled:true}") boolean redisEnabled) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.redisEnabled = redisEnabled;
    }

    @Override
    public Optional<String> getActiveSession(Long userId) {
        StringRedisTemplate redis = getRedis();
        if (redis != null) {
            try {
                return Optional.ofNullable(redis.opsForValue().get(SESSION_KEY_PREFIX + userId));
            } catch (Exception ex) {
                log.warn("Redis read failed, falling back to local session map: {}", ex.getMessage());
            }
        }
        return Optional.ofNullable(localFallbackSessions.get(userId));
    }

    @Override
    public void saveActiveSession(Long userId, String sessionId, Duration ttl) {
        StringRedisTemplate redis = getRedis();
        if (redis != null) {
            try {
                redis.opsForValue().set(SESSION_KEY_PREFIX + userId, sessionId, ttl);
                return;
            } catch (Exception ex) {
                log.warn("Redis write failed, falling back to local session map: {}", ex.getMessage());
            }
        }
        localFallbackSessions.put(userId, sessionId);
    }

    @Override
    public void clearActiveSession(Long userId) {
        StringRedisTemplate redis = getRedis();
        if (redis != null) {
            try {
                redis.delete(SESSION_KEY_PREFIX + userId);
            } catch (Exception ex) {
                log.warn("Redis delete failed: {}", ex.getMessage());
            }
        }
        localFallbackSessions.remove(userId);
    }

    @Override
    public void blacklistJti(String jti, Duration ttl) {
        if (jti == null || jti.isBlank() || ttl.isNegative() || ttl.isZero()) {
            return;
        }
        StringRedisTemplate redis = getRedis();
        if (redis != null) {
            try {
                redis.opsForValue().set(BLACKLIST_KEY_PREFIX + jti, "1", ttl);
            } catch (Exception ex) {
                log.warn("Redis blacklist write failed: {}", ex.getMessage());
            }
        }
    }

    private StringRedisTemplate getRedis() {
        return redisEnabled ? redisTemplateProvider.getIfAvailable() : null;
    }
}
