package com.cloudbrain.auth;

import com.cloudbrain.auth.dto.LoginRequest;
import com.cloudbrain.auth.dto.LoginResponse;
import com.cloudbrain.auth.entity.Patient;
import com.cloudbrain.auth.entity.SysRole;
import com.cloudbrain.auth.entity.SysUser;
import com.cloudbrain.auth.mapper.*;
import com.cloudbrain.auth.service.AuthService;
import com.cloudbrain.auth.service.SessionStore;
import com.cloudbrain.common.core.constants.DomainStatuses;
import com.cloudbrain.common.core.exception.BusinessException;
import com.cloudbrain.common.security.config.JwtProperties;
import com.cloudbrain.common.security.context.UserContextHolder;
import com.cloudbrain.common.security.jwt.JwtTokenProvider;
import com.cloudbrain.common.security.model.UserPrincipal;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AuthServiceTest {

    private SysUserMapper sysUserMapper;
    private SysRoleMapper sysRoleMapper;
    private DoctorMapper doctorMapper;
    private PatientMapper patientMapper;
    private DepartmentMapper departmentMapper;
    private BCryptPasswordEncoder passwordEncoder;
    private JwtTokenProvider jwtTokenProvider;
    private Map<Long, String> sessions;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        sysUserMapper = mock(SysUserMapper.class);
        sysRoleMapper = mock(SysRoleMapper.class);
        doctorMapper = mock(DoctorMapper.class);
        patientMapper = mock(PatientMapper.class);
        departmentMapper = mock(DepartmentMapper.class);
        passwordEncoder = new BCryptPasswordEncoder();
        JwtProperties jwtProps = new JwtProperties();
        jwtProps.setSecret("auth-unit-test-secret-key-with-at-least-32-bytes!");
        jwtTokenProvider = new JwtTokenProvider(jwtProps);
        sessions = new ConcurrentHashMap<>();

        SessionStore sessionStore = new SessionStore() {
            @Override
            public Optional<String> getActiveSession(Long userId) {
                return Optional.ofNullable(sessions.get(userId));
            }
            @Override
            public void saveActiveSession(Long userId, String sessionId, Duration ttl) {
                sessions.put(userId, sessionId);
            }
            @Override
            public void clearActiveSession(Long userId) {
                sessions.remove(userId);
            }
            @Override
            public void blacklistJti(String jti, Duration ttl) {
            }
        };

        authService = new AuthService(
                sysUserMapper, sysRoleMapper, doctorMapper, patientMapper, departmentMapper,
                passwordEncoder, jwtTokenProvider, jwtProps, sessionStore
        );
    }

    @AfterEach
    void tearDown() {
        UserContextHolder.clear();
    }

    @Test
    void bcryptLoginSingleDeviceConflictAndLogoutNeverMutatesUserStatus() throws Exception {
        SysUser user = new SysUser();
        user.setUserId(31L);
        user.setRoleId(12L);
        user.setUsername("patient_guo");
        user.setPassword(passwordEncoder.encode("Patient@123"));
        user.setRealName("郭晓彤");
        user.setStatus(1);

        SysRole role = new SysRole();
        role.setRoleId(12L);
        role.setRoleCode(DomainStatuses.RoleCode.PATIENT);
        role.setRoleName("患者");
        role.setStatus(1);

        Patient patient = new Patient();
        patient.setPatientId(1L);
        patient.setUserId(31L);
        patient.setStatus(1);

        when(sysUserMapper.selectOne(any())).thenReturn(user);
        when(sysRoleMapper.selectById(12L)).thenReturn(role);
        when(patientMapper.selectOne(any())).thenReturn(patient);

        LoginRequest req = new LoginRequest();
        req.setUsername("patient_guo");
        req.setPassword("Patient@123");
        req.setPortal("PATIENT");

        LoginResponse resp = authService.login(req, false);
        assertNotNull(resp.getToken());
        assertEquals("/patient/home", resp.getWorkbenchRoute());
        assertEquals(1L, resp.getPatientId());

        // Password must NEVER leak into serialized JSON
        String json = new ObjectMapper().writeValueAsString(resp);
        assertFalse(json.contains("Patient@123"));
        assertFalse(json.contains("password"));

        // Second login without force triggers 409 conflict via Redis session (NOT sys_user.status)
        BusinessException conflict = assertThrows(BusinessException.class, () -> authService.login(req, false));
        assertEquals(409, conflict.getHttpStatus());

        // Force login succeeds
        LoginResponse forced = authService.login(req, true);
        assertNotNull(forced.getToken());

        // Logout clears session store and NEVER sets sys_user.status = 0
        UserContextHolder.set(new UserPrincipal(31L, "patient_guo", "郭晓彤", "PATIENT", null, 1L, null, null, "s", "j"));
        authService.logout("Bearer " + forced.getToken());
        assertTrue(sessions.isEmpty());
        assertEquals(1, user.getStatus());
    }

    @Test
    void nonAdminCannotLoginAdminPortal() {
        SysUser user = new SysUser();
        user.setUserId(31L);
        user.setRoleId(12L);
        user.setUsername("patient_guo");
        user.setPassword(passwordEncoder.encode("Patient@123"));
        user.setStatus(1);

        SysRole role = new SysRole();
        role.setRoleId(12L);
        role.setRoleCode(DomainStatuses.RoleCode.PATIENT);
        role.setStatus(1);

        when(sysUserMapper.selectOne(any())).thenReturn(user);
        when(sysRoleMapper.selectById(12L)).thenReturn(role);

        LoginRequest req = new LoginRequest();
        req.setUsername("patient_guo");
        req.setPassword("Patient@123");
        req.setPortal("ADMIN");

        BusinessException ex = assertThrows(BusinessException.class, () -> authService.login(req, false));
        assertEquals(403, ex.getHttpStatus());
    }
}
