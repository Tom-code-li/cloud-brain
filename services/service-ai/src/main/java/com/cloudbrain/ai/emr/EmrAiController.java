package com.cloudbrain.ai.emr;

import com.cloudbrain.ai.core.service.AiOrchestrator;
import com.cloudbrain.ai.core.spi.AiToolProvider;
import com.cloudbrain.common.core.api.R;
import com.cloudbrain.common.core.constants.DomainStatuses;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Track B Exclusive Package: com.cloudbrain.ai.emr
 * Starter plugin for AI EMR (Voice-to-EMR extraction, source quote attribution, clinical suggestions).
 */
@RestController
@RequestMapping("/api/ai/emr")
public class EmrAiController implements AiToolProvider {

    private final AiOrchestrator orchestrator;

    public EmrAiController(AiOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    @Override
    public String domain() {
        return "EMR";
    }

    @PostMapping("/extract")
    public R<Map<String, Object>> extractEmr(@RequestBody Map<String, Object> payload) {
        String dialogue = String.valueOf(payload.getOrDefault("dialogue", ""));
        Long visitId = payload.get("visitId") instanceof Number n ? n.longValue() : null;
        Long patientId = payload.get("patientId") instanceof Number n ? n.longValue() : null;

        AiOrchestrator.AiExecutionResult res = orchestrator.executeText(
                "OUTPATIENT_AI",
                DomainStatuses.AiSceneCode.EMR_VOICE_EXTRACT,
                "OUTPATIENT_VISIT",
                visitId,
                patientId,
                null,
                "你是医院电子病历助手，请从医患对话中抽取结构化主诉、现病史、既往史、过敏史及每条字段的原文依据(sourceQuote)与置信度。",
                dialogue,
                false,
                () -> "【本地降级病历草稿】主诉与现病史已从对话原文摘录（Track B 将扩展 Paraformer 语音转写与 JSON 结构化字段高亮溯源）。"
        );

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("traceId", res.traceId());
        data.put("modelName", res.modelName());
        data.put("degraded", res.degraded());
        data.put("draft", res.content());
        return R.ok(data);
    }
}
