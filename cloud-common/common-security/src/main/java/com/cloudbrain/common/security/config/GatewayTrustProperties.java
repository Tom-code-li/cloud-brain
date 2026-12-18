package com.cloudbrain.common.security.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "cloudbrain.security.gateway")
public class GatewayTrustProperties {
    /**
     * When true, downstream Servlet services reject requests missing a valid X-Gateway-Secret header.
     * Keep false in isolated unit tests; enable true in Docker/production deployments.
     */
    private boolean enforceSecret = false;

    /**
     * Shared internal secret injected by cloud-gateway and validated by downstream services.
     */
    private String secret = "cloud-brain-internal-gateway-secret-change-in-prod";
}
