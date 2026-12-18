package com.cloudbrain.common.security.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "cloudbrain.security.jwt")
public class JwtProperties {
    /**
     * HS256 signing secret (must be at least 32 UTF-8 bytes).
     * Always override via JWT_SECRET environment variable in non-local environments.
     */
    private String secret = "cloud-brain-v2-dev-only-jwt-secret-change-in-prod-64bytes";

    /**
     * Token expiration in seconds (default 4 hours).
     */
    private long ttlSeconds = 14400L;

    /**
     * Token issuer claim.
     */
    private String issuer = "cloud-brain-auth";
}
