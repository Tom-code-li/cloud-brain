package com.cloudbrain.gateway.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

@Data
@Component
@ConfigurationProperties(prefix = "cloudbrain.gateway")
public class GatewaySecurityProperties {

    private boolean redisSessionCheck = true;

    private List<String> whitelist = List.of(
            "/api/auth/login",
            "/api/auth/login-force",
            "/api/auth/register",
            "/api/ai/health",
            "/actuator/health",
            "/actuator/info",
            "/v3/api-docs",
            "/swagger-ui"
    );
}
