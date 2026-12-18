package com.cloudbrain.gateway.filter;

import com.cloudbrain.common.core.api.R;
import com.cloudbrain.common.core.constants.DomainStatuses;
import com.cloudbrain.common.core.constants.HeaderConstants;
import com.cloudbrain.common.core.exception.BusinessException;
import com.cloudbrain.common.security.config.GatewayTrustProperties;
import com.cloudbrain.common.security.jwt.JwtTokenProvider;
import com.cloudbrain.common.security.model.UserPrincipal;
import com.cloudbrain.common.security.util.HeaderCodec;
import com.cloudbrain.gateway.config.GatewaySecurityProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Component
public class AuthGlobalFilter implements GlobalFilter, Ordered {

    private static final String BLACKLIST_KEY_PREFIX = "auth:blacklist:";
    private static final String SESSION_KEY_PREFIX = "auth:session:";

    private final JwtTokenProvider jwtTokenProvider;
    private final GatewayTrustProperties gatewayTrustProperties;
    private final GatewaySecurityProperties securityProperties;
    private final ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;

    public AuthGlobalFilter(JwtTokenProvider jwtTokenProvider,
                            GatewayTrustProperties gatewayTrustProperties,
                            GatewaySecurityProperties securityProperties,
                            ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider,
                            ObjectMapper objectMapper) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.gatewayTrustProperties = gatewayTrustProperties;
        this.securityProperties = securityProperties;
        this.redisTemplateProvider = redisTemplateProvider;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        if (request.getMethod() == HttpMethod.OPTIONS) {
            return chain.filter(exchange);
        }

        String path = request.getURI().getPath();
        String traceId = UUID.randomUUID().toString().replace("-", "");

        if (isWhitelisted(path)) {
            ServerHttpRequest mutated = stripSensitiveHeaders(request.mutate())
                    .header(HeaderConstants.X_GATEWAY_SECRET, gatewayTrustProperties.getSecret())
                    .header(HeaderConstants.X_TRACE_ID, traceId)
                    .build();
            return chain.filter(exchange.mutate().request(mutated).build());
        }

        String authHeader = request.getHeaders().getFirst(HeaderConstants.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith(HeaderConstants.BEARER_PREFIX)) {
            return writeError(exchange, HttpStatus.UNAUTHORIZED, R.CODE_UNAUTHORIZED, "请先登录后再访问该资源");
        }

        String token = authHeader.substring(HeaderConstants.BEARER_PREFIX.length()).trim();
        UserPrincipal principal;
        try {
            principal = jwtTokenProvider.parseAndVerify(token);
        } catch (BusinessException ex) {
            return writeError(exchange, HttpStatus.UNAUTHORIZED, R.CODE_UNAUTHORIZED, ex.getMessage());
        }

        if (!isRoleAllowed(path, principal.roleCode())) {
            log.warn("RBAC denied: userId={}, role={}, path={}", principal.userId(), principal.roleCode(), path);
            return writeError(exchange, HttpStatus.FORBIDDEN, R.CODE_FORBIDDEN, "当前角色无权访问该模块接口");
        }

        Mono<Boolean> sessionValidMono = validateRedisSession(principal);
        return sessionValidMono.flatMap(valid -> {
            if (!Boolean.TRUE.equals(valid)) {
                return writeError(exchange, HttpStatus.UNAUTHORIZED, R.CODE_UNAUTHORIZED, "登录会话已失效或已在其他设备登录");
            }
            ServerHttpRequest.Builder builder = stripSensitiveHeaders(request.mutate())
                    .header(HeaderConstants.X_GATEWAY_SECRET, gatewayTrustProperties.getSecret())
                    .header(HeaderConstants.X_TRACE_ID, traceId)
                    .header(HeaderConstants.X_USER_ID, String.valueOf(principal.userId()));

            if (principal.username() != null) {
                builder.header(HeaderConstants.X_USERNAME, principal.username());
            }
            if (principal.realName() != null) {
                builder.header(HeaderConstants.X_REAL_NAME, HeaderCodec.encode(principal.realName()));
            }
            if (principal.roleCode() != null) {
                builder.header(HeaderConstants.X_ROLE_CODE, principal.roleCode());
            }
            if (principal.doctorId() != null) {
                builder.header(HeaderConstants.X_DOCTOR_ID, String.valueOf(principal.doctorId()));
            }
            if (principal.patientId() != null) {
                builder.header(HeaderConstants.X_PATIENT_ID, String.valueOf(principal.patientId()));
            }
            if (principal.deptId() != null) {
                builder.header(HeaderConstants.X_DEPT_ID, String.valueOf(principal.deptId()));
            }
            if (principal.doctorType() != null) {
                builder.header(HeaderConstants.X_DOCTOR_TYPE, HeaderCodec.encode(principal.doctorType()));
            }
            if (principal.sessionId() != null) {
                builder.header(HeaderConstants.X_SESSION_ID, principal.sessionId());
            }
            return chain.filter(exchange.mutate().request(builder.build()).build());
        });
    }

    private Mono<Boolean> validateRedisSession(UserPrincipal principal) {
        ReactiveStringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (!securityProperties.isRedisSessionCheck() || redis == null) {
            return Mono.just(true);
        }
        Mono<Boolean> notBlacklisted = principal.jti() == null
                ? Mono.just(true)
                : redis.hasKey(BLACKLIST_KEY_PREFIX + principal.jti()).map(exists -> !Boolean.TRUE.equals(exists));

        return notBlacklisted.flatMap(ok -> {
            if (!ok) {
                return Mono.just(false);
            }
            if (principal.sessionId() == null || principal.sessionId().isBlank()) {
                return Mono.just(true);
            }
            return redis.opsForValue().get(SESSION_KEY_PREFIX + principal.userId())
                    .map(activeSession -> activeSession.equals(principal.sessionId()))
                    .defaultIfEmpty(true);
        }).onErrorResume(ex -> {
            log.warn("Redis session check unavailable, allowing verified JWT fallback: {}", ex.getMessage());
            return Mono.just(true);
        });
    }

    private boolean isWhitelisted(String path) {
        if (path == null) {
            return false;
        }
        return securityProperties.getWhitelist().stream().anyMatch(pattern ->
                path.equals(pattern) || path.startsWith(pattern + "/") || path.contains("/v3/api-docs")
        );
    }

    /**
     * Path-level RBAC matrix across all 6 business domains and AI center.
     */
    boolean isRoleAllowed(String path, String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            return false;
        }
        if (DomainStatuses.RoleCode.SUPER_ADMIN.equals(roleCode)) {
            return true;
        }
        if (path.startsWith("/api/auth/") || path.startsWith("/api/ai/")) {
            return true;
        }
        if (path.startsWith("/api/admin/")) {
            return false;
        }
        if (path.startsWith("/api/outpatient/")
                || path.startsWith("/api/exam-request")
                || path.startsWith("/api/lab-request")
                || path.startsWith("/api/exam-lab-orders")
                || path.startsWith("/api/exam-lab-reports")
                || path.startsWith("/api/prescriptions")
                || path.startsWith("/api/exam-items")
                || path.startsWith("/api/lab-items")
                || path.startsWith("/api/drugs")
                || path.startsWith("/api/fee-orders")) {
            return DomainStatuses.RoleCode.OUTPATIENT_DOCTOR.equals(roleCode);
        }
        if (path.startsWith("/medical-exam/") || path.startsWith("/api/medical-exam/")) {
            return Set.of(DomainStatuses.RoleCode.EXAM_DOCTOR, DomainStatuses.RoleCode.LAB_DOCTOR).contains(roleCode);
        }
        if (path.startsWith("/api/pharmacy/")) {
            return Set.of(DomainStatuses.RoleCode.PHARMACY_DOCTOR, DomainStatuses.RoleCode.OUTPATIENT_DOCTOR).contains(roleCode);
        }
        if (path.startsWith("/registration/") || path.startsWith("/api/registration/")) {
            return Set.of(DomainStatuses.RoleCode.REGISTRATION_DOCTOR, DomainStatuses.RoleCode.PATIENT).contains(roleCode);
        }
        if (path.startsWith("/api/patient/")
                || path.startsWith("/api/medical-record/")
                || path.startsWith("/api/prescription/")
                || path.startsWith("/api/exam/")
                || path.startsWith("/api/fee/")
                || path.startsWith("/api/drug/")) {
            return DomainStatuses.RoleCode.PATIENT.equals(roleCode);
        }
        return true;
    }

    private ServerHttpRequest.Builder stripSensitiveHeaders(ServerHttpRequest.Builder builder) {
        return builder.headers(headers -> {
            headers.remove(HeaderConstants.X_USER_ID);
            headers.remove(HeaderConstants.X_USERNAME);
            headers.remove(HeaderConstants.X_REAL_NAME);
            headers.remove(HeaderConstants.X_ROLE_CODE);
            headers.remove(HeaderConstants.X_DOCTOR_ID);
            headers.remove(HeaderConstants.X_PATIENT_ID);
            headers.remove(HeaderConstants.X_DEPT_ID);
            headers.remove(HeaderConstants.X_DOCTOR_TYPE);
            headers.remove(HeaderConstants.X_SESSION_ID);
            headers.remove(HeaderConstants.X_GATEWAY_SECRET);
        });
    }

    private Mono<Void> writeError(ServerWebExchange exchange, HttpStatus status, int code, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] bytes;
        try {
            bytes = objectMapper.writeValueAsBytes(R.fail(code, message));
        } catch (JsonProcessingException e) {
            bytes = ("{\"code\":" + code + ",\"message\":\"" + message + "\"}").getBytes(StandardCharsets.UTF_8);
        }
        DataBuffer buffer = response.bufferFactory().wrap(bytes);
        return response.writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
