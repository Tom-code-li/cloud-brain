package com.cloudbrain.common.mq;

public final class ClinicalMqConstants {

    private ClinicalMqConstants() {
    }

    public static final String EXCHANGE_CLINICAL = "cloudbrain.clinical.exchange";

    // Routing Keys
    public static final String RK_FEE_PAID = "clinical.fee.paid";
    public static final String RK_FEE_REFUNDED = "clinical.fee.refunded";
    public static final String RK_REGISTRATION_CREATED = "clinical.registration.created";
    public static final String RK_REPORT_PUBLISHED = "clinical.report.published";
    public static final String RK_POST_VISIT_PLAN = "clinical.postvisit.plan";

    // Consumer Queues (isolated per service)
    public static final String QUEUE_EXAM_FEE_EVENTS = "cloudbrain.exam.fee.queue";
    public static final String QUEUE_PHARMACY_FEE_EVENTS = "cloudbrain.pharmacy.fee.queue";
    public static final String QUEUE_OUTPATIENT_REPORT_EVENTS = "cloudbrain.outpatient.report.queue";
    public static final String QUEUE_AI_CLINICAL_EVENTS = "cloudbrain.ai.clinical.queue";
    public static final String QUEUE_PATIENT_REMINDER_EVENTS = "cloudbrain.patient.reminder.queue";
}
