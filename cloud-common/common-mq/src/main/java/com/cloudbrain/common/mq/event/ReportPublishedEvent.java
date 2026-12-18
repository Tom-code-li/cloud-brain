package com.cloudbrain.common.mq.event;

import java.time.LocalDateTime;

public record ReportPublishedEvent(
        Long reportId,
        String reportNo,
        Long orderId,
        Long orderItemId,
        Long visitId,
        Long patientId,
        String reportType,
        String conclusion,
        LocalDateTime publishedAt
) {
}
