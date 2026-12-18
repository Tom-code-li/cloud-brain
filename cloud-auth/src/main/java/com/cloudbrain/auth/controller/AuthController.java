package com.cloudbrain.auth.controller;

import com.cloudbrain.auth.dto.ChangePasswordRequest;
import com.cloudbrain.auth.dto.LoginRequest;
import com.cloudbrain.auth.dto.LoginResponse;
import com.cloudbrain.auth.dto.PatientRegisterRequest;
import com.cloudbrain.auth.service.AuthService;
import com.cloudbrain.common.core.api.R;
import com.cloudbrain.common.core.constants.HeaderConstants;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public R<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return R.ok(authService.login(request, false));
    }

    @PostMapping("/login-force")
    public R<LoginResponse> forceLogin(@Valid @RequestBody LoginRequest request) {
        return R.ok(authService.login(request, true));
    }

    @PostMapping("/register")
    public R<LoginResponse> registerPatient(@Valid @RequestBody PatientRegisterRequest request) {
        return R.ok(authService.registerPatient(request));
    }

    @PostMapping("/logout")
    public R<Void> logout(@RequestHeader(value = HeaderConstants.AUTHORIZATION, required = false) String authHeader) {
        authService.logout(authHeader);
        return R.ok();
    }

    @GetMapping({"/me", "/info"})
    public R<LoginResponse> currentUser() {
        return R.ok(authService.currentUser());
    }

    @PostMapping("/change-password")
    public R<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request,
                                  @RequestHeader(value = HeaderConstants.AUTHORIZATION, required = false) String authHeader) {
        authService.changePassword(request, authHeader);
        return R.ok();
    }
}
