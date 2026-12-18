package com.cloudbrain.common.security.web;

import com.cloudbrain.common.core.api.R;
import com.cloudbrain.common.core.constants.HeaderConstants;
import com.cloudbrain.common.core.exception.BusinessException;
import com.cloudbrain.common.security.annotation.RequireRole;
import com.cloudbrain.common.security.config.GatewayTrustProperties;
import com.cloudbrain.common.security.context.UserContextHolder;
import com.cloudbrain.common.security.model.UserPrincipal;
import com.cloudbrain.common.security.util.HeaderCodec;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Arrays;

public class UserContextInterceptor implements HandlerInterceptor {

    private final GatewayTrustProperties gatewayTrustProperties;

    public UserContextInterceptor(GatewayTrustProperties gatewayTrustProperties) {
        this.gatewayTrustProperties = gatewayTrustProperties;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String uri = request.getRequestURI();
        if (isPublicInfraPath(uri)) {
            return true;
        }

        if (gatewayTrustProperties.isEnforceSecret()) {
            String secret = request.getHeader(HeaderConstants.X_GATEWAY_SECRET);
            if (secret == null || !secret.equals(gatewayTrustProperties.getSecret())) {
                throw new BusinessException(R.CODE_FORBIDDEN, 403, "禁止绕过统一网关直接访问内部服务");
            }
        }

        Long userId = parseLong(request.getHeader(HeaderConstants.X_USER_ID));
        Long doctorId = parseLong(request.getHeader(HeaderConstants.X_DOCTOR_ID));
        Long patientId = parseLong(request.getHeader(HeaderConstants.X_PATIENT_ID));
        Long deptId = parseLong(request.getHeader(HeaderConstants.X_DEPT_ID));
        String roleCode = request.getHeader(HeaderConstants.X_ROLE_CODE);
        String doctorType = HeaderCodec.decode(request.getHeader(HeaderConstants.X_DOCTOR_TYPE));

        if (userId != null || doctorId != null || patientId != null || roleCode != null) {
            UserPrincipal principal = new UserPrincipal(
                    userId,
                    request.getHeader(HeaderConstants.X_USERNAME),
                    HeaderCodec.decode(request.getHeader(HeaderConstants.X_REAL_NAME)),
                    roleCode,
                    doctorId,
                    patientId,
                    deptId,
                    doctorType,
                    request.getHeader(HeaderConstants.X_SESSION_ID),
                    null
            );
            UserContextHolder.set(principal);
        }

        if (handler instanceof HandlerMethod handlerMethod) {
            RequireRole requireRole = handlerMethod.getMethodAnnotation(RequireRole.class);
            if (requireRole == null) {
                requireRole = handlerMethod.getBeanType().getAnnotation(RequireRole.class);
            }
            if (requireRole != null && requireRole.value().length > 0) {
                UserPrincipal current = UserContextHolder.require();
                boolean allowed = Arrays.stream(requireRole.value())
                        .anyMatch(r -> r.equalsIgnoreCase(current.roleCode()));
                if (!allowed) {
                    throw new BusinessException(R.CODE_FORBIDDEN, 403, "当前角色无权执行此操作");
                }
            }
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        UserContextHolder.clear();
    }

    private boolean isPublicInfraPath(String uri) {
        if (uri == null) {
            return false;
        }
        return uri.startsWith("/actuator/")
                || uri.startsWith("/v3/api-docs")
                || uri.startsWith("/swagger-ui")
                || uri.equals("/error");
    }

    private static Long parseLong(String val) {
        if (val == null || val.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(val.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
