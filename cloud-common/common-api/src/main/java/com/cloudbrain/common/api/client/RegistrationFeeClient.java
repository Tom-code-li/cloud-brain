package com.cloudbrain.common.api.client;

import com.cloudbrain.common.api.dto.FeeChargeCommand;
import com.cloudbrain.common.api.dto.FeeOrderSummaryDto;
import com.cloudbrain.common.core.api.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * Frozen OpenFeign contract for service-registration (Single authoritative billing & registration hub).
 */
@FeignClient(name = "service-registration", contextId = "registrationFeeClient")
public interface RegistrationFeeClient {

    @PostMapping("/registration/fee/order/charge")
    R<FeeOrderSummaryDto> chargeFeeOrder(@RequestBody FeeChargeCommand command);

    @GetMapping("/registration/fee/pending")
    R<List<FeeOrderSummaryDto>> listPendingFees(
            @RequestParam(value = "patientId", required = false) Long patientId,
            @RequestParam(value = "registrationId", required = false) Long registrationId);

    @GetMapping("/registration/schedules")
    R<List<Map<String, Object>>> listAvailableSchedules(
            @RequestParam(value = "deptId", required = false) Long deptId,
            @RequestParam(value = "doctorId", required = false) Long doctorId,
            @RequestParam(value = "workDate", required = false) String workDate);

    @GetMapping("/registration/departments")
    R<List<Map<String, Object>>> listActiveDepartments();
}
