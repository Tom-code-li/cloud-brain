package com.cloudbrain.common.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DrugStockCheckDto {
    private Long drugId;
    private String drugCode;
    private String drugName;
    private BigDecimal salePrice;
    private BigDecimal stockQuantity;
    private BigDecimal warningQuantity;
    private Boolean available;
    private String contraindication;
}
