package com.cloudbrain.ai.core.controller;

import com.cloudbrain.ai.core.config.AiCoreProperties;
import com.cloudbrain.ai.core.service.AiOrchestrator;
import com.cloudbrain.ai.core.spi.AiToolProvider;
import com.cloudbrain.common.core.api.R;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/ai")
public class AiHealthController {

    private final AiCoreProperties properties;
    private final AiOrchestrator orchestrator;
    private final List<AiToolProvider> toolProviders;

    public AiHealthController(AiCoreProperties properties,
                              AiOrchestrator orchestrator,
                              List<AiToolProvider> toolProviders) {
        this.properties = properties;
        this.orchestrator = orchestrator;
        this.toolProviders = toolProviders;
    }

    @GetMapping("/health")
    public R<Map<String, Object>> health() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("status", "UP");
        info.put("provider", properties.getProvider());
        info.put("chatModel", properties.getChatModel());
        info.put("visionModel", properties.getVisionModel());
        info.put("phiMaskingEnabled", properties.isPhiMaskingEnabled());
        info.put("liveApiKeyConfigured", orchestrator.hasRealApiKey());
        info.put("loadedToolDomains", toolProviders.stream().map(AiToolProvider::domain).toList());
        return R.ok(info);
    }
}
