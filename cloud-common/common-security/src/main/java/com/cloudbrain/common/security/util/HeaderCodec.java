package com.cloudbrain.common.security.util;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Safe Base64URL codec for passing UTF-8 Chinese strings (e.g. X-Real-Name)
 * across HTTP/1.1 headers between cloud-gateway and downstream services.
 */
public final class HeaderCodec {

    private static final String PREFIX = "b64:";

    private HeaderCodec() {
    }

    public static String encode(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        return PREFIX + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static String decode(String headerValue) {
        if (headerValue == null || headerValue.isEmpty()) {
            return "";
        }
        if (headerValue.startsWith(PREFIX)) {
            byte[] decoded = Base64.getUrlDecoder().decode(headerValue.substring(PREFIX.length()));
            return new String(decoded, StandardCharsets.UTF_8);
        }
        return headerValue;
    }
}
