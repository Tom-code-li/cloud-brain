package com.doctor.platform.examlab.dto;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class ExamLabOrderSaveResult {

    private Long orderId;
    private Long feeOrderId;
    private List<Long> orderIds;
    private List<Long> feeOrderIds;
}
