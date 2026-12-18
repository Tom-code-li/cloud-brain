package com.cloudbrain.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoginResponse {
    private String token;
    private Long userId;
    private String username;
    private String realName;
    private String roleCode;
    private String roleName;
    private Long doctorId;
    private Long patientId;
    private Long deptId;
    private String deptName;
    private String doctorType;
    private String doctorNo;
    private String workbenchRoute;
    private UserProfile user;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UserProfile {
        private Long userId;
        private Long doctorId;
        private Long patientId;
        private Long deptId;
        private String deptName;
        private String doctorType;
        private String username;
        private String realName;
        private String doctorNo;
        private String roleCode;
        private String roleName;
        private String phone;
        private String email;
    }
}
