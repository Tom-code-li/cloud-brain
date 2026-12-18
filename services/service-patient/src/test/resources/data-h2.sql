INSERT INTO sys_role(role_id, role_code, role_name, status) VALUES
  (1, 'SUPER_ADMIN', '系统管理员', 1),
  (3, 'OUTPATIENT_DOCTOR', '门诊医生', 1),
  (12, 'PATIENT', '患者', 1);

INSERT INTO sys_user(user_id, role_id, username, password, real_name, phone, status) VALUES
  (11, 3, 'doc_out_zhou', 'hash', '周彦博', '13800020006', 1),
  (31, 12, 'patient_guo', 'hash', '郭晓彤', '13900030001', 1);

INSERT INTO department(dept_id, dept_code, dept_name, dept_type, status) VALUES
  (1, 'OUT-CARD', '心血管内科', 'OUTPATIENT', 1);

INSERT INTO doctor(doctor_id, user_id, dept_id, doctor_no, doctor_type, title, status) VALUES
  (6, 11, 1, 'D20260006', 'OUTPATIENT', '主治医师', 1);

INSERT INTO patient(patient_id, user_id, patient_no, patient_name, gender, birthday, id_card, phone, status) VALUES
  (1, 31, 'P20260001', '郭晓彤', '女', DATE '1994-03-12', '310101199403120021', '13900030001', 1);

INSERT INTO doctor_schedule(schedule_id, doctor_id, dept_id, work_date, time_period, start_time, end_time, total_quota, remain_quota, registration_fee, status) VALUES
  (1, 6, 1, DATE '2026-12-30', '上午', TIME '08:00:00', TIME '12:00:00', 20, 10, 25.00, '可预约');
