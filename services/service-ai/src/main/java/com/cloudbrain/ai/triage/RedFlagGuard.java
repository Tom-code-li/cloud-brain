package com.cloudbrain.ai.triage;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Track A (Owned by Patient + AI Triage):
 * Deterministic Red-Flag Emergency Guardrail running BEFORE LLM inference to intercept
 * life-threatening symptoms and direct patients immediately to the Emergency Department.
 */
@Component
public class RedFlagGuard {

    private static final List<RedFlagRule> RULES = List.of(
            new RedFlagRule("ACUTE_CHEST_PAIN", List.of("胸痛", "大汗"), "疑似急性冠脉综合征/心肌梗死风险，请立即前往急诊科或拨打 120！"),
            new RedFlagRule("ACUTE_STROKE", List.of("肢体无力", "口角歪斜"), "疑似急性脑卒中风险，请立即前往急诊绿色通道！"),
            new RedFlagRule("SEVERE_DYSPNEA", List.of("呼吸困难", "嘴唇发紫"), "疑似急性呼吸衰竭/重度缺氧，请立即拨打 120 急诊救治！"),
            new RedFlagRule("HIGH_FEVER_SEIZURE", List.of("高热", "抽搐"), "疑似高热惊厥或中枢感染，请立即前往急诊科！")
    );

    public Optional<RedFlagMatch> evaluate(String symptomText) {
        if (symptomText == null || symptomText.isBlank()) {
            return Optional.empty();
        }
        for (RedFlagRule rule : RULES) {
            boolean allMatched = rule.keywords().stream().allMatch(symptomText::contains);
            if (allMatched) {
                return Optional.of(new RedFlagMatch(rule.code(), rule.emergencyWarning()));
            }
        }
        return Optional.empty();
    }

    private record RedFlagRule(String code, List<String> keywords, String emergencyWarning) {
    }

    public record RedFlagMatch(String ruleCode, String warningMessage) {
    }
}
