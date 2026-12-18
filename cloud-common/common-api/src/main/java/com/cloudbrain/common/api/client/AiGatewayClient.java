package com.cloudbrain.common.api.client;

import com.cloudbrain.common.api.dto.EncounterContextDto;
import com.cloudbrain.common.api.dto.PrescriptionAuditRequestDto;
import com.cloudbrain.common.api.dto.PrescriptionAuditResultDto;
import com.cloudbrain.common.core.api.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Frozen OpenFeign contract for service-ai (Cross-module AI prescription audit & encounter context relay).
 */
@FeignClient(name = "service-ai", contextId = "aiGatewayClient")
public interface AiGatewayClient {

    @PostMapping("/api/ai/prescription/audit")
    R<PrescriptionAuditResultDto> auditPrescription(@RequestBody PrescriptionAuditRequestDto request);

    @GetMapping("/api/ai/context")
    R<EncounterContextDto> getEncounterContext(
            @RequestParam(value = "registrationId", required = false) Long registrationId,
            @RequestParam(value = "visitId", required = false) Long visitId);
}
