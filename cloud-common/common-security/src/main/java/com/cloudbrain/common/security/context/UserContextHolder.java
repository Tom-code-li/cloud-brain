package com.cloudbrain.common.security.context;

import com.cloudbrain.common.core.api.R;
import com.cloudbrain.common.core.exception.BusinessException;
import com.cloudbrain.common.security.model.UserPrincipal;

public final class UserContextHolder {

    private static final ThreadLocal<UserPrincipal> HOLDER = new ThreadLocal<>();

    private UserContextHolder() {
    }

    public static void set(UserPrincipal principal) {
        HOLDER.set(principal);
    }

    public static UserPrincipal get() {
        return HOLDER.get();
    }

    public static UserPrincipal require() {
        UserPrincipal principal = HOLDER.get();
        if (principal == null || principal.userId() == null) {
            throw new BusinessException(R.CODE_UNAUTHORIZED, 401, "当前请求未认证，请先登录");
        }
        return principal;
    }

    public static Long getUserId() {
        UserPrincipal p = HOLDER.get();
        return p == null ? null : p.userId();
    }

    public static Long getDoctorId() {
        UserPrincipal p = HOLDER.get();
        return p == null ? null : p.doctorId();
    }

    public static Long getPatientId() {
        UserPrincipal p = HOLDER.get();
        return p == null ? null : p.patientId();
    }

    public static Long getDeptId() {
        UserPrincipal p = HOLDER.get();
        return p == null ? null : p.deptId();
    }

    public static String getRoleCode() {
        UserPrincipal p = HOLDER.get();
        return p == null ? null : p.roleCode();
    }

    public static String getDoctorType() {
        UserPrincipal p = HOLDER.get();
        return p == null ? null : p.doctorType();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
