package com.cloudbrain.ai.core.privacy;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Masks Protected Health Information (PHI) such as 18-digit Chinese ID cards,
 * 11-digit mobile numbers, and explicit patient names before prompts leave the hospital boundary.
 */
@Component
public class PhiMaskingService {

    private static final Pattern ID_CARD_PATTERN = Pattern.compile("(?<!\\d)\\d{17}[0-9Xx](?!\\d)");
    private static final Pattern PHONE_PATTERN = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");

    public MaskResult mask(String rawText, String patientName) {
        if (rawText == null || rawText.isEmpty()) {
            return new MaskResult(rawText, Map.of());
        }
        Map<String, String> tokenToOriginal = new LinkedHashMap<>();
        String masked = rawText;

        if (patientName != null && !patientName.isBlank() && masked.contains(patientName)) {
            String placeholder = "[PATIENT_NAME]";
            tokenToOriginal.put(placeholder, patientName);
            masked = masked.replace(patientName, placeholder);
        }

        masked = replacePattern(masked, ID_CARD_PATTERN, "ID_CARD", tokenToOriginal);
        masked = replacePattern(masked, PHONE_PATTERN, "PHONE", tokenToOriginal);
        return new MaskResult(masked, tokenToOriginal);
    }

    public String unmask(String maskedResponse, Map<String, String> tokenToOriginal) {
        if (maskedResponse == null || tokenToOriginal == null || tokenToOriginal.isEmpty()) {
            return maskedResponse;
        }
        String restored = maskedResponse;
        for (Map.Entry<String, String> entry : tokenToOriginal.entrySet()) {
            restored = restored.replace(entry.getKey(), entry.getValue());
        }
        return restored;
    }

    private String replacePattern(String input, Pattern pattern, String label, Map<String, String> map) {
        Matcher matcher = pattern.matcher(input);
        StringBuilder sb = new StringBuilder();
        int idx = 1;
        while (matcher.find()) {
            String original = matcher.group();
            String placeholder = "[" + label + "_" + idx++ + "]";
            map.put(placeholder, original);
            matcher.appendReplacement(sb, Matcher.quoteReplacement(placeholder));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    public record MaskResult(String maskedText, Map<String, String> restoreMap) {
    }
}
