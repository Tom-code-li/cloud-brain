package com.cloudbrain.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class LoginRequest {
    @NotBlank(message = "用户名不能为空")
    private String username;

    @NotBlank(message = "密码不能为空")
    private String password;

    /**
     * Optional portal hint: ADMIN, STAFF, PATIENT (enforces portal role separation on login).
     */
    private String portal;
}
