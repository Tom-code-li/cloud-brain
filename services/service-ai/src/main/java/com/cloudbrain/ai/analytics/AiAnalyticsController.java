package com.cloudbrain.ai.analytics;

import com.cloudbrain.ai.core.entity.AiCallLogEntity;
import com.cloudbrain.ai.core.mapper.AiCallLogMapper;
import com.cloudbrain.common.core.api.R;
import com.cloudbrain.common.core.constants.DomainStatuses;
import com.cloudbrain.common.security.annotation.RequireRole;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Track E Exclusive Package: com.cloudbrain.ai.analytics
 * Starter AI Governance & Observability Analytics based on real ai_call_log table.
 */
@RestController
@RequestMapping("/api/ai/analytics")
public class AiAnalyticsController {

    private final AiCallLogMapper aiCallLogMapper;

    public AiAnalyticsController(AiCallLogMapper aiCallLogMapper) {
        this.aiCallLogMapper = aiCallLogMapper;
    }

    @GetMapping("/overview")
    @RequireRole(DomainStatuses.RoleCode.SUPER_ADMIN)
    public R<Map<String, Object>> overview() {
        List<AiCallLogEntity> logs = aiCallLogMapper.selectList(null);
        long totalCalls = logs.size();
        long successCalls = logs.stream().filter(l -> "成功".equals(l.getStatus())).count();
        long totalTokens = logs.stream()
                .mapToLong(l -> (l.getPromptTokens() == null ? 0 : l.getPromptTokens())
                        + (l.getCompletionTokens() == null ? 0 : l.getCompletionTokens()))
                .sum();
        double avgLatencyMs = logs.stream()
                .filter(l -> l.getLatencyMs() != null)
                .mapToLong(AiCallLogEntity::getLatencyMs)
                .average()
                .orElse(0.0);

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalCalls", totalCalls);
        stats.put("successCalls", successCalls);
        stats.put("totalTokens", totalTokens);
        stats.put("avgLatencyMs", Math.round(avgLatencyMs));
        return R.ok(stats);
    }
}
