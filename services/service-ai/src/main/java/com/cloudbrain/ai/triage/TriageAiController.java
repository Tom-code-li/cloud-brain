package com.cloudbrain.ai.triage;

import com.cloudbrain.ai.core.service.AiOrchestrator;
import com.cloudbrain.ai.core.spi.AiToolProvider;
import com.cloudbrain.common.api.client.RegistrationFeeClient;
import com.cloudbrain.common.core.api.R;
import com.cloudbrain.common.core.constants.DomainStatuses;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Track A Exclusive Package: com.cloudbrain.ai.triage
 * Starter plugin for AI Triage (Pre-visit): Red-Flag Guard + Tool Calling + Multimodal Lab/DrugBox Analysis.
 */
@RestController
@RequestMapping("/api/ai/triage")
public class TriageAiController implements AiToolProvider {

    private final RedFlagGuard redFlagGuard;
    private final AiOrchestrator orchestrator;
    private final ObjectProvider<RegistrationFeeClient> registrationFeeClientProvider;

    public TriageAiController(RedFlagGuard redFlagGuard,
                              AiOrchestrator orchestrator,
                              ObjectProvider<RegistrationFeeClient> registrationFeeClientProvider) {
        this.redFlagGuard = redFlagGuard;
        this.orchestrator = orchestrator;
        this.registrationFeeClientProvider = registrationFeeClientProvider;
    }

    @Override
    public String domain() {
        return "TRIAGE";
    }

    @PostMapping("/consult")
    public R<Map<String, Object>> consult(@RequestBody Map<String, Object> payload) {
        String symptom = String.valueOf(payload.getOrDefault("symptom", ""));
        Long patientId = payload.get("patientId") instanceof Number n ? n.longValue() : null;
        String patientName = payload.get("patientName") instanceof String s ? s : null;

        var redFlag = redFlagGuard.evaluate(symptom);
        if (redFlag.isPresent()) {
            Map<String, Object> urgent = new LinkedHashMap<>();
            urgent.put("emergencyBlocked", true);
            urgent.put("riskLevel", "紧急");
            urgent.put("ruleCode", redFlag.get().ruleCode());
            urgent.put("warning", redFlag.get().warningMessage());
            urgent.put("recommendedDept", "急诊科");
            return R.ok(urgent);
        }

        AiOrchestrator.AiExecutionResult res = orchestrator.executeText(
                "TRIAGE_AI",
                DomainStatuses.AiSceneCode.TRIAGE_CONSULT,
                "AI_CONSULTATION",
                null,
                patientId,
                patientName,
                "你是医院智能导诊助理，根据患者主诉与实时排班工具推荐合适门诊科室和医生，输出简洁、安全、可解释的导诊建议。",
                "患者症状描述：" + symptom,
                true,
                () -> "【本地降级导诊建议】结合症状「" + symptom + "」，建议优先预约对应内科门诊（如呼吸与危重症医学科/心血管内科/消化内科），就诊前请携带既往检查记录。"
        );

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("emergencyBlocked", false);
        data.put("riskLevel", "普通");
        data.put("traceId", res.traceId());
        data.put("modelName", res.modelName());
        data.put("degraded", res.degraded());
        data.put("advice", res.content());
        return R.ok(data);
    }

    @Tool(name = "search_departments_and_schedules",
          description = "查询医院当前启用的门诊科室以及指定日期的可预约医生排班余号")
    public List<Map<String, Object>> searchDepartmentsAndSchedules(
            @ToolParam(description = "可选科室ID") Long deptId,
            @ToolParam(description = "可选就诊日期 YYYY-MM-DD") String workDate) {
        RegistrationFeeClient client = registrationFeeClientProvider.getIfAvailable();
        if (client == null) {
            return List.of();
        }
        try {
            R<List<Map<String, Object>>> resp = client.listAvailableSchedules(deptId, null, workDate);
            return resp != null && resp.isSuccess() && resp.getData() != null ? resp.getData() : List.of();
        } catch (Exception ex) {
            return List.of();
        }
    }
}
