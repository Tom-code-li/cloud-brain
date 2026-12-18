package com.cloudbrain.gateway;

import com.cloudbrain.common.core.constants.DomainStatuses;
import com.cloudbrain.common.core.constants.HeaderConstants;
import com.cloudbrain.common.security.config.GatewayTrustProperties;
import com.cloudbrain.common.security.config.JwtProperties;
import com.cloudbrain.common.security.jwt.JwtTokenProvider;
import com.cloudbrain.common.security.model.UserPrincipal;
import com.cloudbrain.common.security.util.HeaderCodec;
import com.cloudbrain.gateway.config.GatewaySecurityProperties;
import com.cloudbrain.gateway.filter.AuthGlobalFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class AuthGlobalFilterTest {

    private JwtTokenProvider jwtTokenProvider;
    private AuthGlobalFilter filter;

    @BeforeEach
    void setUp() {
        JwtProperties jwtProps = new JwtProperties();
        jwtProps.setSecret("gateway-unit-test-secret-key-at-least-32-bytes!!");
        jwtTokenProvider = new JwtTokenProvider(jwtProps);

        GatewayTrustProperties trustProps = new GatewayTrustProperties();
        trustProps.setSecret("test-internal-secret");

        GatewaySecurityProperties secProps = new GatewaySecurityProperties();
        secProps.setRedisSessionCheck(false);

        @SuppressWarnings("unchecked")
        ObjectProvider<ReactiveStringRedisTemplate> redisProvider = Mockito.mock(ObjectProvider.class);
        filter = new AuthGlobalFilter(jwtTokenProvider, trustProps, secProps, redisProvider, new ObjectMapper());
    }

    @Test
    void rejectsMissingTokenWith401() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/roles").build()
        );
        filter.filter(exchange, ex -> Mono.empty()).block();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void enforcesRbacAndRejectsPatientAccessingAdminWith403() {
        String token = jwtTokenProvider.generateToken(new UserPrincipal(
                31L, "patient_guo", "郭晓彤", DomainStatuses.RoleCode.PATIENT,
                null, 1L, null, null, "s1", "j1"
        ));
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/department")
                        .header(HeaderConstants.AUTHORIZATION, "Bearer " + token)
                        .build()
        );
        filter.filter(exchange, ex -> Mono.empty()).block();
        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
    }

    @Test
    void stripsSpoofedHeadersAndEncodesChineseRealName() {
        String token = jwtTokenProvider.generateToken(new UserPrincipal(
                11L, "doc_out_zhou", "周彦博", DomainStatuses.RoleCode.OUTPATIENT_DOCTOR,
                6L, null, 1L, DomainStatuses.DoctorType.OUTPATIENT, "s2", "j2"
        ));
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/outpatient/patients")
                        .header(HeaderConstants.AUTHORIZATION, "Bearer " + token)
                        .header(HeaderConstants.X_USER_ID, "99999")
                        .header(HeaderConstants.X_ROLE_CODE, "SUPER_ADMIN")
                        .build()
        );

        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            forwarded.set(ex);
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();
        assertNotNull(forwarded.get());
        var headers = forwarded.get().getRequest().getHeaders();
        assertEquals("11", headers.getFirst(HeaderConstants.X_USER_ID));
        assertEquals("6", headers.getFirst(HeaderConstants.X_DOCTOR_ID));
        assertEquals("OUTPATIENT_DOCTOR", headers.getFirst(HeaderConstants.X_ROLE_CODE));
        assertEquals("test-internal-secret", headers.getFirst(HeaderConstants.X_GATEWAY_SECRET));
        assertEquals("周彦博", HeaderCodec.decode(headers.getFirst(HeaderConstants.X_REAL_NAME)));
    }
}
