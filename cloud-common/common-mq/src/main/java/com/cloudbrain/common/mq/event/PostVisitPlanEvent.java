package com.cloudbrain.common.mq.event;

import java.time.LocalDateTime;

public record PostVisitPlanEvent(
        Long prescriptionId,
        Long visitId,
        Long patientId,
        String medicationScheduleJson,
        String dietTaboos,
        String icsFileUrl,
        LocalDateTime generatedAt
) {
}
