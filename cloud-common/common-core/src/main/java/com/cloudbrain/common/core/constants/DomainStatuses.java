package com.cloudbrain.common.core.constants;

/**
 * Single source of truth for all status strings, role codes, and business types
 * shared across Cloud Brain microservices. Frozen in Part 1 to prevent cross-service drift.
 */
public final class DomainStatuses {

    private DomainStatuses() {
    }

    public static final class RoleCode {
        public static final String SUPER_ADMIN = "SUPER_ADMIN";
        public static final String REGISTRATION_DOCTOR = "REGISTRATION_DOCTOR";
        public static final String OUTPATIENT_DOCTOR = "OUTPATIENT_DOCTOR";
        public static final String EXAM_DOCTOR = "EXAM_DOCTOR";
        public static final String LAB_DOCTOR = "LAB_DOCTOR";
        public static final String PHARMACY_DOCTOR = "PHARMACY_DOCTOR";
        public static final String PATIENT = "PATIENT";
    }

    public static final class DoctorType {
        public static final String REGISTRATION = "REGISTRATION";
        public static final String OUTPATIENT = "OUTPATIENT";
        public static final String EXAM = "EXAM";
        public static final String LAB = "LAB";
        public static final String PHARMACY = "PHARMACY";
    }

    public static final class DeptType {
        public static final String OUTPATIENT = "OUTPATIENT";
        public static final String EXAM = "EXAM";
        public static final String LAB = "LAB";
        public static final String PHARMACY = "PHARMACY";
        public static final String BILLING = "BILLING";
    }

    public static final class ScheduleStatus {
        public static final String AVAILABLE = "可预约";
        public static final String FULL = "约满";
        public static final String STOPPED = "停诊";
        public static final String EXPIRED = "已过期";
    }

    public static final class RegistrationSource {
        public static final String ONLINE = "线上";
        public static final String OFFLINE = "线下";
    }

    public static final class RegistrationStatus {
        public static final String WAITING_PAYMENT = "待支付";
        public static final String WAITING_CONFIRMATION = "待确认";
        public static final String WAITING_VISIT = "待接诊";
        public static final String IN_VISIT = "接诊中";
        public static final String COMPLETED = "已完成";
        public static final String CANCELLED = "已取消";
        public static final String NO_SHOW = "爽约";
    }

    public static final class VisitStatus {
        public static final String WAITING = "待接诊";
        public static final String IN_PROGRESS = "接诊中";
        public static final String WAITING_EXAM_LAB = "待检查检验";
        public static final String EXAM_LAB_IN_PROGRESS = "检查检验中";
        public static final String REPORT_WAITING_REVIEW = "报告待回阅";
        public static final String WAITING_DIAGNOSIS = "待确诊";
        public static final String WAITING_DISPOSAL = "待处置";
        public static final String COMPLETED = "已完成";
    }

    public static final class FeeStatus {
        public static final String WAITING_PAYMENT = "待支付";
        public static final String PAID = "已支付";
        public static final String REFUNDED = "已退费";
        public static final String CANCELLED = "已取消";
    }

    public static final class FeeBusinessType {
        public static final String REGISTRATION = "REGISTRATION";
        public static final String EXAM_LAB_ORDER = "EXAM_LAB_ORDER";
        public static final String PRESCRIPTION = "PRESCRIPTION";
        public static final String OTHER = "OTHER";
    }

    public static final class MedicalRecordStatus {
        public static final String DRAFT = "初诊暂存";
        public static final String PENDING_SUPPLEMENT = "待补充";
        public static final String COMPLETED = "已完成";
        public static final String VOIDED = "已作废";
    }

    public static final class ExamOrderStatus {
        public static final String WAITING_PAYMENT = "待缴费";
        public static final String WAITING_EXECUTION = "待执行";
        public static final String IN_PROGRESS = "执行中";
        public static final String EXECUTED = "已执行";
        public static final String COMPLETED = "已完成";
        public static final String CANCELLED = "已取消";
    }

    public static final class ExamReportStatus {
        public static final String DRAFT = "草稿";
        public static final String PUBLISHED = "已发布";
        public static final String REVIEWED = "已回阅";
    }

    public static final class PrescriptionStatus {
        public static final String WAITING_PAYMENT = "待缴费";
        public static final String WAITING_DISPENSE = "待发药";
        public static final String DISPENSING = "发药中";
        public static final String DISPENSED = "已发药";
        public static final String PARTIAL_RETURNED = "部分退药";
        public static final String RETURNED = "已退药";
        public static final String COMPLETED = "已完成";
        public static final String CANCELLED = "已取消";
    }

    public static final class AuditStatus {
        public static final String PENDING = "待审核";
        public static final String APPROVED = "审核通过";
        public static final String REJECTED = "审核驳回";
    }

    public static final class AiSceneCode {
        public static final String TRIAGE_CONSULT = "TRIAGE_CONSULT";
        public static final String TRIAGE_MULTIMODAL = "TRIAGE_MULTIMODAL";
        public static final String EMR_VOICE_EXTRACT = "EMR_VOICE_EXTRACT";
        public static final String EMR_INITIAL_SUGGESTION = "EMR_INITIAL_SUGGESTION";
        public static final String EMR_POST_REPORT_ANALYSIS = "EMR_POST_REPORT_ANALYSIS";
        public static final String PRESCRIPTION_AUDIT = "PRESCRIPTION_AUDIT";
        public static final String PRESCRIPTION_RECOMMEND = "PRESCRIPTION_RECOMMEND";
        public static final String SCHEDULE_SUGGESTION = "SCHEDULE_SUGGESTION";
        public static final String EXAM_REPORT_DRAFT = "EXAM_REPORT_DRAFT";
    }
}
