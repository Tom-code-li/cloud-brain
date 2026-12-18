package com.cloudbrain.mcp.tools;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Spring AI MCP Server Tools for Post-Visit Care & Pharmacy Real-Time Verification.
 * Track C owns this module in Part 2 and will wire live PharmacyStockClient / MinIO .ics / RabbitMQ push.
 */
@Slf4j
@Service
public class HospitalPostVisitTools {

    @Tool(name = "verify_pharmacy_stock_and_reserve",
          description = "核验院内药房指定药品的实时库存状态，返回是否充足与备药建议")
    public Map<String, Object> verifyPharmacyStockAndReserve(
            @ToolParam(description = "药品编码或名称") String drugKeyword,
            @ToolParam(description = "处方需求数量") int requiredQuantity) {
        log.info("MCP tool verify_pharmacy_stock_and_reserve called: drug={}, qty={}", drugKeyword, requiredQuantity);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("drugKeyword", drugKeyword);
        result.put("requiredQuantity", requiredQuantity);
        result.put("stockStatus", "AVAILABLE");
        result.put("message", "已登记药房库存核验请求（Track C 可接入 PharmacyStockClient 实时查库）");
        return result;
    }

    @Tool(name = "build_and_push_medication_schedule",
          description = "根据结构化处方明细生成通俗易懂的早/中/晚服药时间表与饮食禁忌提醒")
    public Map<String, Object> buildAndPushMedicationSchedule(
            @ToolParam(description = "患者ID") Long patientId,
            @ToolParam(description = "处方编号") String prescriptionNo,
            @ToolParam(description = "药品及用法说明摘要") String prescriptionSummary) {
        log.info("MCP tool build_and_push_medication_schedule called: patientId={}, rx={}", patientId, prescriptionNo);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("patientId", patientId);
        result.put("prescriptionNo", prescriptionNo);
        result.put("startDate", LocalDate.now().toString());
        result.put("slots", List.of(
                Map.of("time", "08:00", "period", "早餐后30分钟", "instruction", prescriptionSummary),
                Map.of("time", "12:30", "period", "午餐后30分钟", "instruction", "按医嘱核对是否需中午服药"),
                Map.of("time", "19:30", "period", "晚餐后30分钟", "instruction", "避免饮酒与浓茶，注意观察过敏反应")
        ));
        result.put("dietTaboos", "服药期间忌酒、辛辣刺激食物，若出现皮疹或呼吸困难请立即停药就医。");
        return result;
    }

    @Tool(name = "send_followup_reminder",
          description = "为患者生成复诊或取报告日程提醒")
    public Map<String, Object> sendFollowupReminder(
            @ToolParam(description = "患者ID") Long patientId,
            @ToolParam(description = "建议复诊天数") int followupDays,
            @ToolParam(description = "复诊注意事项") String note) {
        LocalDate targetDate = LocalDate.now().plusDays(Math.max(followupDays, 1));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("patientId", patientId);
        result.put("followupDate", targetDate.toString());
        result.put("note", note);
        result.put("status", "SCHEDULED");
        return result;
    }
}
