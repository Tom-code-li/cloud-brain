package com.cloudbrain.common.api.config;

import com.cloudbrain.common.core.constants.HeaderConstants;
import com.cloudbrain.common.security.config.GatewayTrustProperties;
import com.cloudbrain.common.security.context.UserContextHolder;
import com.cloudbrain.common.security.model.UserPrincipal;
import com.cloudbrain.common.security.util.HeaderCodec;
import feign.RequestInterceptor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
@ConditionalOnClass(RequestInterceptor.class)
public class CommonFeignAutoConfiguration {

    @Bean
    public RequestInterceptor cloudBrainFeignContextInterceptor(GatewayTrustProperties gatewayTrustProperties) {
        return template -> {
            if (gatewayTrustProperties.getSecret() != null && !gatewayTrustProperties.getSecret().isBlank()) {
                template.header(HeaderConstants.X_GATEWAY_SECRET, gatewayTrustProperties.getSecret());
            }
            UserPrincipal principal = UserContextHolder.get();
            if (principal != null) {
                if (principal.userId() != null) {
                    template.header(HeaderConstants.X_USER_ID, String.valueOf(principal.userId()));
                }
                if (principal.username() != null) {
                    template.header(HeaderConstants.X_USERNAME, principal.username());
                }
                if (principal.realName() != null) {
                    template.header(HeaderConstants.X_REAL_NAME, HeaderCodec.encode(principal.realName()));
                }
                if (principal.roleCode() != null) {
                    template.header(HeaderConstants.X_ROLE_CODE, principal.roleCode());
                }
                if (principal.doctorId() != null) {
                    template.header(HeaderConstants.X_DOCTOR_ID, String.valueOf(principal.doctorId()));
                }
                if (principal.patientId() != null) {
                    template.header(HeaderConstants.X_PATIENT_ID, String.valueOf(principal.patientId()));
                }
                if (principal.deptId() != null) {
                    template.header(HeaderConstants.X_DEPT_ID, String.valueOf(principal.deptId()));
                }
                if (principal.doctorType() != null) {
                    template.header(HeaderConstants.X_DOCTOR_TYPE, HeaderCodec.encode(principal.doctorType()));
                }
            }
        };
    }
}
