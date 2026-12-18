package com.cloudbrain.ai.prescription;

import com.cloudbrain.ai.core.spi.AiToolProvider;
import com.cloudbrain.common.api.client.PharmacyStockClient;
import com.cloudbrain.common.api.dto.DrugStockCheckDto;
import com.cloudbrain.common.api.dto.PrescriptionAuditRequestDto;
import com.cloudbrain.common.api.dto.PrescriptionAuditResultDto;
import com.cloudbrain.common.core.api.R;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;

/**
 * Track C Exclusive Package: com.cloudbrain.ai.prescription
 * Starter plugin for Smart Prescription 5-Dimension Hard-Rule Guardrail + RAG Citation Audit.
 */
@RestController
@RequestMapping("/api/ai/prescription")
public class PrescriptionAiController implements AiToolProvider {

    private final ObjectProvider<PharmacyStockClient> pharmacyStockClientProvider;

    public PrescriptionAiController(ObjectProvider<PharmacyStockClient> pharmacyStockClientProvider) {
        this.pharmacyStockClientProvider = pharmacyStockClientProvider;
    }

    @Override
    public String domain() {
        return "PRESCRIPTION";
    }

    @PostMapping("/audit")
    public R<PrescriptionAuditResultDto> auditPrescription(@RequestBody PrescriptionAuditRequestDto request) {
        List<PrescriptionAuditResultDto.AuditIssue> issues = new ArrayList<>();
        String allergy = request.getAllergyHistory() == null ? "" : request.getAllergyHistory();

        if (request.getItems() != null) {
            for (var item : request.getItems()) {
                String name = item.getDrugName() == null ? "" : item.getDrugName();
                if (allergy.contains("青霉素") && (name.contains("阿莫西林") || name.contains("青霉素"))) {
                    issues.add(PrescriptionAuditResultDto.AuditIssue.builder()
                            .dimension("ALLERGY")
                            .severity("BLOCK")
                            .drugName(name)
                            .detail("患者存在青霉素过敏史，严禁开具青霉素类抗菌药物（" + name + "）")
                            .suggestion("请更换为大环内酯类（如阿奇霉素分散片）或结合药敏调整")
                            .build());
                }
            }
        }

        boolean blocked = issues.stream().anyMatch(i -> "BLOCK".equals(i.getSeverity()));
        String riskLevel = blocked ? "BLOCK" : (issues.isEmpty() ? "PASS" : "WARN");

        PrescriptionAuditResultDto result = PrescriptionAuditResultDto.builder()
                .riskLevel(riskLevel)
                .blocked(blocked)
                .degraded(false)
                .issues(issues)
                .citations(List.of(PrescriptionAuditResultDto.RagCitation.builder()
                        .docName("国家基本药物临床应用指南（基线规则）")
                        .section("抗菌药物过敏禁忌条款")
                        .snippet("青霉素类药物存在严重过敏性休克风险，青霉素过敏史患者严禁使用阿莫西林等青霉素类制剂。")
                        .build()))
                .summary(blocked ? "检测到高危用药冲突，已触发硬性拦截" : "基础硬规则审查通过（Track C 将接入完整 drug_interaction_rule 与 Redis RAG）")
                .build();
        return R.ok(result);
    }

    @Tool(name = "check_pharmacy_realtime_stock",
          description = "查询药房指定药品的实时库存数量与安全预警阈值")
    public List<DrugStockCheckDto> checkPharmacyRealTimeStock(
            @ToolParam(description = "药品名称或编码关键字") String keyword) {
        PharmacyStockClient client = pharmacyStockClientProvider.getIfAvailable();
        if (client == null) {
            return List.of();
        }
        try {
            R<List<DrugStockCheckDto>> resp = client.listStock(keyword, null);
            return resp != null && resp.isSuccess() && resp.getData() != null ? resp.getData() : List.of();
        } catch (Exception ex) {
            return List.of();
        }
    }
}
