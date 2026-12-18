package com.cloudbrain.common.security;

import com.cloudbrain.common.core.exception.BusinessException;
import com.cloudbrain.common.security.config.JwtProperties;
import com.cloudbrain.common.security.jwt.JwtTokenProvider;
import com.cloudbrain.common.security.model.UserPrincipal;
import com.cloudbrain.common.security.util.HeaderCodec;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CommonSecurityTest {

    @Test
    void jwtRoundTripAndChineseHeaderCodec() {
        JwtProperties props = new JwtProperties();
        props.setSecret("unit-test-secret-key-with-at-least-32-utf8-bytes!!");
        props.setTtlSeconds(3600);
        JwtTokenProvider provider = new JwtTokenProvider(props);

        UserPrincipal origin = new UserPrincipal(
                11L, "doc_out_zhou", "周彦博", "OUTPATIENT_DOCTOR",
                6L, null, 1L, "OUTPATIENT", "sess-001", "jti-001"
        );
        String token = provider.generateToken(origin);
        UserPrincipal parsed = provider.parseAndVerify(token);

        assertEquals(11L, parsed.userId());
        assertEquals("周彦博", parsed.realName());
        assertEquals("OUTPATIENT_DOCTOR", parsed.roleCode());
        assertEquals(6L, parsed.doctorId());
        assertEquals(1L, parsed.deptId());
        assertEquals("OUTPATIENT", parsed.doctorType());
        assertEquals("sess-001", parsed.sessionId());

        String encoded = HeaderCodec.encode("周彦博");
        assertTrue(encoded.startsWith("b64:"));
        assertEquals("周彦博", HeaderCodec.decode(encoded));
    }

    @Test
    void rejectsWeakSecretAndInvalidToken() {
        JwtProperties weak = new JwtProperties();
        weak.setSecret("too-short");
        assertThrows(IllegalArgumentException.class, () -> new JwtTokenProvider(weak));

        JwtProperties props = new JwtProperties();
        props.setSecret("unit-test-secret-key-with-at-least-32-utf8-bytes!!");
        JwtTokenProvider provider = new JwtTokenProvider(props);
        assertThrows(BusinessException.class, () -> provider.parseAndVerify("invalid.jwt.token"));
    }
}
