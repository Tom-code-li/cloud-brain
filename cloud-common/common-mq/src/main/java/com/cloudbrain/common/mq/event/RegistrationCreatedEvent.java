package com.cloudbrain.common.mq.event;

import java.time.LocalDateTime;

public record RegistrationCreatedEvent(
        Long registrationId,
        String registrationNo,
        Long patientId,
        Long consultationId,
        Long deptId,
        Long doctorId,
        Long scheduleId,
        String source,
        LocalDateTime createdAt
) {
}
