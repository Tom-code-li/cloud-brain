package com.cloudbrain.ai.emr;

import com.cloudbrain.common.core.api.R;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Track B Exclusive Package: com.cloudbrain.ai.emr
 * Converges legacy /api/ai/outpatient/suggestions traffic routed by cloud-gateway (/api/ai/** -> service-ai)
 * into the unified Spring AI AiOrchestrator pipeline (PHI masking + ai_call_log + structured fallback).
 */
@RestController
@RequestMapping("/api/ai/outpatient")
public class OutpatientAiCompatController {

    private final EmrAiService emrAiService;

    public OutpatientAiCompatController(EmrAiService emrAiService) {
        this.emrAiService = emrAiService;
    }

    @PostMapping("/suggestions")
    public R<Map<String, Object>> generateSuggestion(@RequestBody Map<String, Object> payload) {
        return R.ok(emrAiService.generateOutpatientSuggestion(payload));
    }
}
