package com.cloudbrain.auth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudbrain.auth.dto.ChangePasswordRequest;
import com.cloudbrain.auth.dto.LoginRequest;
import com.cloudbrain.auth.dto.LoginResponse;
import com.cloudbrain.auth.dto.PatientRegisterRequest;
import com.cloudbrain.auth.entity.Department;
import com.cloudbrain.auth.entity.Doctor;
import com.cloudbrain.auth.entity.Patient;
import com.cloudbrain.auth.entity.SysRole;
import com.cloudbrain.auth.entity.SysUser;
import com.cloudbrain.auth.mapper.DepartmentMapper;
import com.cloudbrain.auth.mapper.DoctorMapper;
import com.cloudbrain.auth.mapper.PatientMapper;
import com.cloudbrain.auth.mapper.SysRoleMapper;
import com.cloudbrain.auth.mapper.SysUserMapper;
import com.cloudbrain.common.core.api.R;
import com.cloudbrain.common.core.constants.DomainStatuses;
import com.cloudbrain.common.core.constants.HeaderConstants;
import com.cloudbrain.common.core.exception.BusinessException;
import com.cloudbrain.common.security.config.JwtProperties;
import com.cloudbrain.common.security.context.UserContextHolder;
import com.cloudbrain.common.security.jwt.JwtTokenProvider;
import com.cloudbrain.common.security.model.UserPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

@Service
public class AuthService {

    private final SysUserMapper sysUserMapper;
    private final SysRoleMapper sysRoleMapper;
    private final DoctorMapper doctorMapper;
    private final PatientMapper patientMapper;
    private final DepartmentMapper departmentMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final JwtProperties jwtProperties;
    private final SessionStore sessionStore;

    public AuthService(SysUserMapper sysUserMapper,
                       SysRoleMapper sysRoleMapper,
                       DoctorMapper doctorMapper,
                       PatientMapper patientMapper,
                       DepartmentMapper departmentMapper,
                       PasswordEncoder passwordEncoder,
                       JwtTokenProvider jwtTokenProvider,
                       JwtProperties jwtProperties,
                       SessionStore sessionStore) {
        this.sysUserMapper = sysUserMapper;
        this.sysRoleMapper = sysRoleMapper;
        this.doctorMapper = doctorMapper;
        this.patientMapper = patientMapper;
        this.departmentMapper = departmentMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.jwtProperties = jwtProperties;
        this.sessionStore = sessionStore;
    }

    public LoginResponse login(LoginRequest request, boolean force) {
        SysUser user = sysUserMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, request.getUsername().trim())
        );
        if (user == null || !verifyPassword(request.getPassword(), user.getPassword())) {
            throw new BusinessException(R.CODE_UNAUTHORIZED, 401, "用户名或密码错误");
        }
        if (!Integer.valueOf(1).equals(user.getStatus())) {
            throw new BusinessException(R.CODE_FORBIDDEN, 403, "账号已被停用，请联系系统管理员");
        }

        SysRole role = sysRoleMapper.selectById(user.getRoleId());
        if (role == null || !Integer.valueOf(1).equals(role.getStatus())) {
            throw new BusinessException(R.CODE_FORBIDDEN, 403, "账号所属角色已停用");
        }

        validatePortalAccess(request.getPortal(), role.getRoleCode());

        Doctor doctor = null;
        Department dept = null;
        Patient patient = null;

        if (DomainStatuses.RoleCode.PATIENT.equals(role.getRoleCode())) {
            patient = patientMapper.selectOne(new LambdaQueryWrapper<Patient>().eq(Patient::getUserId, user.getUserId()));
            if (patient != null && !Integer.valueOf(1).equals(patient.getStatus())) {
                throw new BusinessException(R.CODE_FORBIDDEN, 403, "患者档案已停用");
            }
            if (!force && sessionStore.getActiveSession(user.getUserId()).isPresent()) {
                throw new BusinessException(R.CODE_CONFLICT, 409, "当前账号已在其他设备登录，是否强制登录并下线原设备？");
            }
        } else if (!DomainStatuses.RoleCode.SUPER_ADMIN.equals(role.getRoleCode())) {
            doctor = doctorMapper.selectOne(new LambdaQueryWrapper<Doctor>().eq(Doctor::getUserId, user.getUserId()));
            if (doctor == null || !Integer.valueOf(1).equals(doctor.getStatus())) {
                throw new BusinessException(R.CODE_FORBIDDEN, 403, "医生执业档案未启用或不存在");
            }
            if (doctor.getDeptId() != null) {
                dept = departmentMapper.selectById(doctor.getDeptId());
            }
        }

        String sessionId = UUID.randomUUID().toString().replace("-", "");
        String jti = UUID.randomUUID().toString().replace("-", "");

        UserPrincipal principal = new UserPrincipal(
                user.getUserId(),
                user.getUsername(),
                user.getRealName(),
                role.getRoleCode(),
                doctor != null ? doctor.getDoctorId() : null,
                patient != null ? patient.getPatientId() : null,
                doctor != null ? doctor.getDeptId() : null,
                doctor != null ? doctor.getDoctorType() : null,
                sessionId,
                jti
        );

        String token = jwtTokenProvider.generateToken(principal);
        sessionStore.saveActiveSession(user.getUserId(), sessionId, Duration.ofSeconds(jwtProperties.getTtlSeconds()));

        user.setLastLoginAt(LocalDateTime.now());
        sysUserMapper.updateById(user);

        return buildLoginResponse(token, user, role, doctor, dept, patient);
    }

    @Transactional
    public LoginResponse registerPatient(PatientRegisterRequest request) {
        String username = request.getUsername().trim();
        if (sysUserMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username)) > 0) {
            throw new BusinessException(R.CODE_CONFLICT, 409, "用户名已被注册");
        }
        if (patientMapper.selectCount(new LambdaQueryWrapper<Patient>().eq(Patient::getIdCard, request.getIdCard().trim())) > 0) {
            throw new BusinessException(R.CODE_CONFLICT, 409, "身份证号已存在关联患者档案");
        }
        if (patientMapper.selectCount(new LambdaQueryWrapper<Patient>().eq(Patient::getPhone, request.getPhone().trim())) > 0) {
            throw new BusinessException(R.CODE_CONFLICT, 409, "手机号已被注册");
        }

        SysRole patientRole = sysRoleMapper.selectOne(
                new LambdaQueryWrapper<SysRole>().eq(SysRole::getRoleCode, DomainStatuses.RoleCode.PATIENT)
        );
        if (patientRole == null) {
            throw new BusinessException(R.CODE_INTERNAL_ERROR, 500, "系统未初始化 PATIENT 角色");
        }

        SysUser user = new SysUser();
        user.setRoleId(patientRole.getRoleId());
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setRealName(request.getRealName().trim());
        user.setPhone(request.getPhone().trim());
        user.setEmail(request.getEmail());
        user.setStatus(1);
        sysUserMapper.insert(user);

        Patient patient = new Patient();
        patient.setUserId(user.getUserId());
        patient.setPatientNo("P" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
                + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase());
        patient.setPatientName(request.getRealName().trim());
        patient.setGender(normalizeGender(request.getGender()));
        patient.setBirthday(request.getBirthday());
        patient.setIdCard(request.getIdCard().trim());
        patient.setPhone(request.getPhone().trim());
        patient.setEmergencyContact(request.getEmergencyContact());
        patient.setEmergencyPhone(request.getEmergencyPhone());
        patient.setAddress(request.getAddress());
        patient.setAllergyHistory(request.getAllergyHistory());
        patient.setPastHistory(request.getPastHistory());
        patient.setStatus(1);
        patientMapper.insert(patient);

        LoginRequest autoLogin = new LoginRequest();
        autoLogin.setUsername(username);
        autoLogin.setPassword(request.getPassword());
        autoLogin.setPortal("PATIENT");
        return login(autoLogin, true);
    }

    public void logout(String authHeader) {
        UserPrincipal current = UserContextHolder.get();
        if (current != null && current.userId() != null) {
            sessionStore.clearActiveSession(current.userId());
        }
        if (authHeader != null && authHeader.startsWith(HeaderConstants.BEARER_PREFIX)) {
            String token = authHeader.substring(HeaderConstants.BEARER_PREFIX.length()).trim();
            try {
                UserPrincipal parsed = jwtTokenProvider.parseAndVerify(token);
                sessionStore.clearActiveSession(parsed.userId());
                long remain = jwtTokenProvider.getRemainingSeconds(token);
                sessionStore.blacklistJti(parsed.jti(), Duration.ofSeconds(Math.max(remain, 1L)));
            } catch (BusinessException ignored) {
                // Token already expired or invalid
            }
        }
    }

    public LoginResponse currentUser() {
        UserPrincipal principal = UserContextHolder.require();
        SysUser user = sysUserMapper.selectById(principal.userId());
        if (user == null || !Integer.valueOf(1).equals(user.getStatus())) {
            throw new BusinessException(R.CODE_UNAUTHORIZED, 401, "账号不存在或已停用");
        }
        SysRole role = sysRoleMapper.selectById(user.getRoleId());
        Doctor doctor = doctorMapper.selectOne(new LambdaQueryWrapper<Doctor>().eq(Doctor::getUserId, user.getUserId()));
        Department dept = (doctor != null && doctor.getDeptId() != null)
                ? departmentMapper.selectById(doctor.getDeptId())
                : null;
        Patient patient = patientMapper.selectOne(new LambdaQueryWrapper<Patient>().eq(Patient::getUserId, user.getUserId()));
        return buildLoginResponse(null, user, role, doctor, dept, patient);
    }

    @Transactional
    public void changePassword(ChangePasswordRequest request, String authHeader) {
        UserPrincipal principal = UserContextHolder.require();
        SysUser user = sysUserMapper.selectById(principal.userId());
        if (user == null) {
            throw new BusinessException(R.CODE_NOT_FOUND, 404, "用户不存在");
        }
        if (!verifyPassword(request.getOldPassword(), user.getPassword())) {
            throw new BusinessException(R.CODE_BAD_REQUEST, 400, "原密码不正确");
        }
        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        sysUserMapper.updateById(user);
        logout(authHeader);
    }

    private boolean verifyPassword(String rawPassword, String storedPassword) {
        if (rawPassword == null || storedPassword == null) {
            return false;
        }
        if (storedPassword.startsWith("{bcrypt}")) {
            return passwordEncoder.matches(rawPassword, storedPassword.substring("{bcrypt}".length()));
        }
        if (storedPassword.startsWith("$2a$") || storedPassword.startsWith("$2b$") || storedPassword.startsWith("$2y$")) {
            return passwordEncoder.matches(rawPassword, storedPassword);
        }
        return false;
    }

    private void validatePortalAccess(String portal, String roleCode) {
        if (portal == null || portal.isBlank()) {
            return;
        }
        String p = portal.trim().toUpperCase();
        if ("ADMIN".equals(p) && !DomainStatuses.RoleCode.SUPER_ADMIN.equals(roleCode)) {
            throw new BusinessException(R.CODE_FORBIDDEN, 403, "仅系统管理员可登录管理后台");
        }
        if ("PATIENT".equals(p) && !DomainStatuses.RoleCode.PATIENT.equals(roleCode)) {
            throw new BusinessException(R.CODE_FORBIDDEN, 403, "请使用患者账号登录患者端");
        }
        if ("STAFF".equals(p) && DomainStatuses.RoleCode.PATIENT.equals(roleCode)) {
            throw new BusinessException(R.CODE_FORBIDDEN, 403, "患者账号无权登录医护工作台");
        }
    }

    private String resolveWorkbenchRoute(String roleCode) {
        if (roleCode == null) {
            return "/patients";
        }
        return switch (roleCode) {
            case DomainStatuses.RoleCode.SUPER_ADMIN -> "/dashboard";
            case DomainStatuses.RoleCode.REGISTRATION_DOCTOR -> "/registration/dashboard";
            case DomainStatuses.RoleCode.OUTPATIENT_DOCTOR -> "/patients";
            case DomainStatuses.RoleCode.EXAM_DOCTOR -> "/exam";
            case DomainStatuses.RoleCode.LAB_DOCTOR -> "/lab";
            case DomainStatuses.RoleCode.PHARMACY_DOCTOR -> "/pharmacy/dispatch";
            case DomainStatuses.RoleCode.PATIENT -> "/patient/home";
            default -> "/patients";
        };
    }

    private String normalizeGender(String raw) {
        if ("1".equals(raw) || "male".equalsIgnoreCase(raw) || "男".equals(raw)) {
            return "男";
        }
        if ("2".equals(raw) || "female".equalsIgnoreCase(raw) || "女".equals(raw)) {
            return "女";
        }
        return raw;
    }

    private LoginResponse buildLoginResponse(String token, SysUser user, SysRole role,
                                             Doctor doctor, Department dept, Patient patient) {
        String roleCode = role != null ? role.getRoleCode() : null;
        String roleName = role != null ? role.getRoleName() : null;
        Long doctorId = doctor != null ? doctor.getDoctorId() : null;
        Long patientId = patient != null ? patient.getPatientId() : null;
        Long deptId = doctor != null ? doctor.getDeptId() : null;
        String deptName = dept != null ? dept.getDeptName() : null;
        String doctorType = doctor != null ? doctor.getDoctorType() : null;
        String doctorNo = doctor != null ? doctor.getDoctorNo() : null;

        LoginResponse.UserProfile profile = LoginResponse.UserProfile.builder()
                .userId(user.getUserId())
                .doctorId(doctorId)
                .patientId(patientId)
                .deptId(deptId)
                .deptName(deptName)
                .doctorType(doctorType)
                .username(user.getUsername())
                .realName(user.getRealName())
                .doctorNo(doctorNo)
                .roleCode(roleCode)
                .roleName(roleName)
                .phone(user.getPhone())
                .email(user.getEmail())
                .build();

        return LoginResponse.builder()
                .token(token)
                .userId(user.getUserId())
                .username(user.getUsername())
                .realName(user.getRealName())
                .roleCode(roleCode)
                .roleName(roleName)
                .doctorId(doctorId)
                .patientId(patientId)
                .deptId(deptId)
                .deptName(deptName)
                .doctorType(doctorType)
                .doctorNo(doctorNo)
                .workbenchRoute(resolveWorkbenchRoute(roleCode))
                .user(profile)
                .build();
    }
}
