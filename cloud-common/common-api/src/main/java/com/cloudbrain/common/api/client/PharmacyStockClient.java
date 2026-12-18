package com.cloudbrain.common.api.client;

import com.cloudbrain.common.api.dto.DrugStockCheckDto;
import com.cloudbrain.common.core.api.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * Frozen OpenFeign contract for service-pharmacy (Real-time stock & drug rule queries).
 */
@FeignClient(name = "service-pharmacy", contextId = "pharmacyStockClient")
public interface PharmacyStockClient {

    @GetMapping("/api/pharmacy/stock")
    R<List<DrugStockCheckDto>> listStock(
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "status", required = false) String status);
}
