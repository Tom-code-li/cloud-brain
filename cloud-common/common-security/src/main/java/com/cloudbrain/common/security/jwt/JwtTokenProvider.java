package com.cloudbrain.common.security.jwt;

import com.cloudbrain.common.core.api.R;
import com.cloudbrain.common.core.exception.BusinessException;
import com.cloudbrain.common.security.config.JwtProperties;
import com.cloudbrain.common.security.model.UserPrincipal;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

public class JwtTokenProvider {

    private final JwtProperties properties;
    private final SecretKey signingKey;

    public JwtTokenProvider(JwtProperties properties) {
        this.properties = properties;
        String secret = properties.getSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("cloudbrain.security.jwt.secret must be at least 32 bytes");
        }
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public String generateToken(UserPrincipal principal) {
        Instant now = Instant.now();
        Instant expiry = now.plusSeconds(properties.getTtlSeconds());
        String jti = principal.jti() != null && !principal.jti().isBlank()
                ? principal.jti()
                : UUID.randomUUID().toString().replace("-", "");

        var builder = Jwts.builder()
                .id(jti)
                .issuer(properties.getIssuer())
                .subject(String.valueOf(principal.userId()))
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry))
                .claim("username", principal.username())
                .claim("realName", principal.realName())
                .claim("roleCode", principal.roleCode())
                .claim("sessionId", principal.sessionId());

        if (principal.doctorId() != null) {
            builder.claim("doctorId", principal.doctorId());
        }
        if (principal.patientId() != null) {
            builder.claim("patientId", principal.patientId());
        }
        if (principal.deptId() != null) {
            builder.claim("deptId", principal.deptId());
        }
        if (principal.doctorType() != null && !principal.doctorType().isBlank()) {
            builder.claim("doctorType", principal.doctorType());
        }
        return builder.signWith(signingKey, Jwts.SIG.HS256).compact();
    }

    public UserPrincipal parseAndVerify(String token) {
        if (token == null || token.isBlank()) {
            throw new BusinessException(R.CODE_UNAUTHORIZED, 401, "未提供有效登录令牌");
        }
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            Long userId = Long.valueOf(claims.getSubject());
            return new UserPrincipal(
                    userId,
                    claims.get("username", String.class),
                    claims.get("realName", String.class),
                    claims.get("roleCode", String.class),
                    toLong(claims.get("doctorId")),
                    toLong(claims.get("patientId")),
                    toLong(claims.get("deptId")),
                    claims.get("doctorType", String.class),
                    claims.get("sessionId", String.class),
                    claims.getId()
            );
        } catch (JwtException | IllegalArgumentException ex) {
            throw new BusinessException(R.CODE_UNAUTHORIZED, 401, "登录令牌无效或已过期");
        }
    }

    public long getRemainingSeconds(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            Date exp = claims.getExpiration();
            if (exp == null) {
                return properties.getTtlSeconds();
            }
            long diff = (exp.getTime() - System.currentTimeMillis()) / 1000L;
            return Math.max(diff, 0L);
        } catch (Exception ex) {
            return 0L;
        }
    }

    private static Long toLong(Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof Number number) {
            return number.longValue();
        }
        String text = val.toString().trim();
        return text.isEmpty() ? null : Long.valueOf(text);
    }
}
