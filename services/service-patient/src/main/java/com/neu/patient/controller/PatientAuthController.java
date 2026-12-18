package com.neu.patient.controller;

import com.cloudbrain.common.core.api.R;
import com.cloudbrain.common.core.exception.BusinessException;
import com.cloudbrain.common.security.context.UserContextHolder;
import com.neu.patient.common.Result;
import com.neu.patient.entity.Patient;
import com.neu.patient.service.PatientService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/**
 * Patient Profile Controller.
 * Note: Authentication (login / register / logout / change-password) is now unified in cloud-auth (/api/auth/*).
 */
@RestController
@RequestMapping("/api/patient")
public class PatientAuthController {

    @Autowired
    private PatientService patientService;

    @GetMapping("/info/{userId}")
    public Result<Patient> getPatientInfo(@PathVariable Long userId) {
        Long currentUserId = UserContextHolder.getUserId();
        if (currentUserId != null && !currentUserId.equals(userId)
                && !"SUPER_ADMIN".equals(UserContextHolder.getRoleCode())) {
            throw new BusinessException(R.CODE_FORBIDDEN, 403, "无权查看其他患者档案");
        }
        Patient patient = patientService.getPatientByUserId(userId);
        return patient != null ? Result.ok(patient) : Result.fail("未找到患者信息");
    }

    @PutMapping("/update")
    public Result<?> updatePatient(@RequestBody Patient patient) {
        Long currentPatientId = UserContextHolder.getPatientId();
        if (currentPatientId != null && patient.getPatientId() != null
                && !currentPatientId.equals(patient.getPatientId())
                && !"SUPER_ADMIN".equals(UserContextHolder.getRoleCode())) {
            throw new BusinessException(R.CODE_FORBIDDEN, 403, "无权修改其他患者档案");
        }
        return patientService.updatePatient(patient) ? Result.ok("修改成功") : Result.fail("修改失败");
    }
}
