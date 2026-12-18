package com.cloudbrain.ai.emr;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Structured EMR extraction draft returned by Spring AI BeanOutputConverter
 * or the local clinical rule fallback engine.
 * Every field carries value, sourceQuote (for dialogue highlighting), and confidence (HIGH/MEDIUM/LOW).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EmrStructuredDraft {

    private EmrFieldDraft chiefComplaint;
    private EmrFieldDraft presentIllness;
    private EmrFieldDraft pastHistory;
    private EmrFieldDraft allergyHistory;
    private EmrFieldDraft physicalExam;
    private EmrFieldDraft preliminaryDiagnosis;
    private EmrFieldDraft treatmentAdvice;

    public void normalize() {
        chiefComplaint = normalizeField(chiefComplaint);
        presentIllness = normalizeField(presentIllness);
        pastHistory = normalizeField(pastHistory);
        allergyHistory = normalizeField(allergyHistory);
        physicalExam = normalizeField(physicalExam);
        preliminaryDiagnosis = normalizeField(preliminaryDiagnosis);
        treatmentAdvice = normalizeField(treatmentAdvice);
    }

    public List<String> lowConfidenceFields() {
        List<String> fields = new ArrayList<>();
        checkLow(fields, "chiefComplaint", chiefComplaint);
        checkLow(fields, "presentIllness", presentIllness);
        checkLow(fields, "pastHistory", pastHistory);
        checkLow(fields, "allergyHistory", allergyHistory);
        checkLow(fields, "physicalExam", physicalExam);
        checkLow(fields, "preliminaryDiagnosis", preliminaryDiagnosis);
        checkLow(fields, "treatmentAdvice", treatmentAdvice);
        return fields;
    }

    private void checkLow(List<String> list, String key, EmrFieldDraft field) {
        if (field == null || "LOW".equalsIgnoreCase(field.getConfidence())) {
            list.add(key);
        }
    }

    private EmrFieldDraft normalizeField(EmrFieldDraft field) {
        if (field == null) {
            return EmrFieldDraft.builder()
                .value("")
                .sourceQuote("")
                .confidence("LOW")
                .build();
        }
        String conf = field.getConfidence() == null ? "LOW" : field.getConfidence().trim().toUpperCase(Locale.ROOT);
        if (!"HIGH".equals(conf) && !"MEDIUM".equals(conf) && !"LOW".equals(conf)) {
            conf = "LOW";
        }
        return EmrFieldDraft.builder()
            .value(field.getValue() == null ? "" : field.getValue().trim())
            .sourceQuote(field.getSourceQuote() == null ? "" : field.getSourceQuote().trim())
            .confidence(conf)
            .build();
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EmrFieldDraft {
        private String value;
        private String sourceQuote;
        /** HIGH, MEDIUM, LOW */
        private String confidence;
    }
}
