package com.cloudbrain.common.security.model;

public record UserPrincipal(
        Long userId,
        String username,
        String realName,
        String roleCode,
        Long doctorId,
        Long patientId,
        Long deptId,
        String doctorType,
        String sessionId,
        String jti
) {
}
