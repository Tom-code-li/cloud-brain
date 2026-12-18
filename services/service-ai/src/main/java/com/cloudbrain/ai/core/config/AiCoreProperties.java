package com.cloudbrain.ai.core.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "cloudbrain.ai")
public class AiCoreProperties {
    /**
     * Enables explicit degraded fallback (degraded=true) when API key is missing or upstream fails.
     */
    private boolean mockFallback = true;

    /**
     * Enables PHI (patient name/phone/ID card) masking before sending prompts to external LLM APIs.
     */
    private boolean phiMaskingEnabled = true;

    private String provider = "aliyun-bailian";
    private String chatModel = "qwen-plus";
    private String visionModel = "qwen-vl-max";
    private String asrModel = "paraformer-v2";
    private String embeddingModel = "text-embedding-v3";
}
