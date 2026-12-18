package com.cloudbrain.ai.emr;

import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Read-only clinical context repository for Track B (com.cloudbrain.ai.emr).
 * Queries patient profile, recent medical records, published/reviewed exam/lab reports,
 * exam_result_feature, and lab_result_item directly from the shared MySQL doctor_platform database,
 * while gracefully returning empty snapshots if JDBC is unavailable in standalone unit tests.
 */
@Slf4j
@Repository
public class EmrClinicalDataRepository {

    private final ObjectProvider<JdbcTemplate> jdbcTemplateProvider;

    public EmrClinicalDataRepository(ObjectProvider<JdbcTemplate> jdbcTemplateProvider) {
        this.jdbcTemplateProvider = jdbcTemplateProvider;
    }

    public PatientSnapshot loadPatient(Long patientId) {
        JdbcTemplate jdbc = jdbcTemplateProvider == null ? null : jdbcTemplateProvider.getIfAvailable();
        if (jdbc == null || patientId == null) {
            return null;
        }
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT patient_id, patient_name, gender, allergy_history, past_history FROM patient WHERE patient_id = ? LIMIT 1",
                patientId
            );
            if (rows.isEmpty()) {
                return null;
            }
            Map<String, Object> row = rows.get(0);
            return PatientSnapshot.builder()
                .patientId(toLong(row.get("patient_id")))
                .patientName(toStringVal(row.get("patient_name")))
                .gender(toStringVal(row.get("gender")))
                .allergyHistory(toStringVal(row.get("allergy_history")))
                .pastHistory(toStringVal(row.get("past_history")))
                .build();
        } catch (Exception ex) {
            log.debug("Patient lookup skipped for patientId={}: {}", patientId, ex.getMessage());
            return null;
        }
    }

    public List<String> loadRecentDiagnoses(Long patientId) {
        JdbcTemplate jdbc = jdbcTemplateProvider == null ? null : jdbcTemplateProvider.getIfAvailable();
        if (jdbc == null || patientId == null) {
            return List.of();
        }
        try {
            return jdbc.queryForList(
                "SELECT COALESCE(NULLIF(final_diagnosis, ''), diagnosis) AS diag FROM medical_record "
                    + "WHERE patient_id = ? ORDER BY updated_at DESC LIMIT 5",
                String.class,
                patientId
            ).stream().filter(StringUtils::hasText).toList();
        } catch (Exception ex) {
            log.debug("Recent diagnosis lookup skipped for patientId={}: {}", patientId, ex.getMessage());
            return List.of();
        }
    }

    public List<PublishedReportSnapshot> loadPublishedReports(Long patientId, Long visitId, Long orderId, Long reportId) {
        JdbcTemplate jdbc = jdbcTemplateProvider == null ? null : jdbcTemplateProvider.getIfAvailable();
        if (jdbc == null || (patientId == null && visitId == null && reportId == null)) {
            return List.of();
        }
        try {
            StringBuilder sql = new StringBuilder("""
                SELECT r.report_id, r.order_id, r.order_item_id, r.report_no, r.report_type,
                       r.findings, r.conclusion, r.doctor_review, r.status,
                       o.order_no, o.order_type, oi.item_name, oi.result_summary
                FROM exam_lab_report r
                LEFT JOIN exam_lab_order o ON r.order_id = o.order_id
                LEFT JOIN exam_lab_order_item oi ON r.order_item_id = oi.order_item_id
                WHERE r.status <> '草稿'
                """);
            List<Object> params = new ArrayList<>();
            if (patientId != null) {
                sql.append(" AND r.patient_id = ?");
                params.add(patientId);
            }
            if (visitId != null) {
                sql.append(" AND o.visit_id = ?");
                params.add(visitId);
            }
            if (orderId != null) {
                sql.append(" AND r.order_id = ?");
                params.add(orderId);
            }
            if (reportId != null) {
                sql.append(" AND r.report_id = ?");
                params.add(reportId);
            }
            sql.append(" ORDER BY r.published_at DESC, r.created_at DESC LIMIT 10");

            List<Map<String, Object>> rows = jdbc.queryForList(sql.toString(), params.toArray());
            List<PublishedReportSnapshot> snapshots = new ArrayList<>();
            for (Map<String, Object> row : rows) {
                Long rId = toLong(row.get("report_id"));
                Long oiId = toLong(row.get("order_item_id"));
                List<StructuredMetric> metrics = loadStructuredMetrics(jdbc, rId, oiId);
                snapshots.add(PublishedReportSnapshot.builder()
                    .reportId(rId)
                    .orderId(toLong(row.get("order_id")))
                    .orderItemId(oiId)
                    .reportNo(toStringVal(row.get("report_no")))
                    .reportType(toStringVal(row.get("report_type")))
                    .itemName(toStringVal(row.get("item_name")))
                    .resultSummary(toStringVal(row.get("result_summary")))
                    .findings(toStringVal(row.get("findings")))
                    .conclusion(toStringVal(row.get("conclusion")))
                    .doctorReview(toStringVal(row.get("doctor_review")))
                    .status(toStringVal(row.get("status")))
                    .metrics(metrics)
                    .build());
            }
            return snapshots;
        } catch (Exception ex) {
            log.debug("Published report lookup skipped: {}", ex.getMessage());
            return List.of();
        }
    }

    private List<StructuredMetric> loadStructuredMetrics(JdbcTemplate jdbc, Long reportId, Long orderItemId) {
        List<StructuredMetric> metrics = new ArrayList<>();
        try {
            List<Map<String, Object>> features = jdbc.queryForList(
                "SELECT feature_name, feature_value, unit, abnormal_flag FROM exam_result_feature "
                    + "WHERE (report_id = ? OR (? IS NOT NULL AND order_item_id = ?)) ORDER BY sort_order ASC, feature_id ASC",
                reportId, orderItemId, orderItemId
            );
            for (Map<String, Object> f : features) {
                metrics.add(StructuredMetric.builder()
                    .category("EXAM_FEATURE")
                    .name(toStringVal(f.get("feature_name")))
                    .value(toStringVal(f.get("feature_value")))
                    .unit(toStringVal(f.get("unit")))
                    .referenceRange("")
                    .abnormalFlag(toStringVal(f.get("abnormal_flag")))
                    .build());
            }
        } catch (Exception ex) {
            log.debug("exam_result_feature lookup skipped: {}", ex.getMessage());
        }

        try {
            List<Map<String, Object>> labs = jdbc.queryForList(
                "SELECT indicator_name, result_value, unit, reference_range, abnormal_flag FROM lab_result_item "
                    + "WHERE (report_id = ? OR (? IS NOT NULL AND order_item_id = ?)) ORDER BY sort_order ASC, result_item_id ASC",
                reportId, orderItemId, orderItemId
            );
            for (Map<String, Object> l : labs) {
                metrics.add(StructuredMetric.builder()
                    .category("LAB_ITEM")
                    .name(toStringVal(l.get("indicator_name")))
                    .value(toStringVal(l.get("result_value")))
                    .unit(toStringVal(l.get("unit")))
                    .referenceRange(toStringVal(l.get("reference_range")))
                    .abnormalFlag(toStringVal(l.get("abnormal_flag")))
                    .build());
            }
        } catch (Exception ex) {
            log.debug("lab_result_item lookup skipped: {}", ex.getMessage());
        }
        return metrics;
    }

    private Long toLong(Object val) {
        if (val instanceof Number n) {
            return n.longValue();
        }
        return null;
    }

    private String toStringVal(Object val) {
        return val == null ? "" : String.valueOf(val);
    }

    @Data
    @Builder
    public static class PatientSnapshot {
        private Long patientId;
        private String patientName;
        private String gender;
        private String allergyHistory;
        private String pastHistory;
    }

    @Data
    @Builder
    public static class PublishedReportSnapshot {
        private Long reportId;
        private Long orderId;
        private Long orderItemId;
        private String reportNo;
        private String reportType;
        private String itemName;
        private String resultSummary;
        private String findings;
        private String conclusion;
        private String doctorReview;
        private String status;
        private List<StructuredMetric> metrics;
    }

    @Data
    @Builder
    public static class StructuredMetric {
        private String category;
        private String name;
        private String value;
        private String unit;
        private String referenceRange;
        private String abnormalFlag;
    }
}
