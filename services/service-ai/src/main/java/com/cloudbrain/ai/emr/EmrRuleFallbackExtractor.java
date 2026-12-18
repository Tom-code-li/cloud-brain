package com.cloudbrain.ai.emr;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Local Chinese clinical NLP/rule extractor used both as a genuine degraded fallback
 * (when DASHSCOPE_API_KEY is absent) and as a sourceQuote alignment verifier so UI
 * dialogue highlighting ALWAYS matches an exact substring of the original transcript.
 */
@Component
public class EmrRuleFallbackExtractor {

    private static final Pattern SENTENCE_SPLIT = Pattern.compile("(?<=[。！？!?；;\\n])");
    private static final Pattern SPEAKER_TURN_SPLIT = Pattern.compile("(?=(?:医生|大夫|医师|患者|病人)[:：])");
    private static final Pattern DURATION_PATTERN = Pattern.compile("(\\d+|[一二两三四五六七八九十半]+)\\s*(天|日|小时|周|个?月|年)");
    private static final Pattern SYMPTOM_PATTERN = Pattern.compile(
        "(发热|发烧|咳嗽|咳痰|胸闷|胸痛|心悸|气促|呼吸困难|头痛|头晕|腹痛|腹泻|恶心|呕吐|咽痛|乏力|皮疹|多饮|多尿|消瘦|失眠|腰痛|关节痛|鼻塞|流涕)"
    );
    private static final Pattern PRESENT_ILLNESS_CUE = Pattern.compile(
        "(体温|高热|黄痰|白痰|干咳|退烧|退热|服药|吃了|伴随|加重|缓解|昨晚|今天|前天|以来|发作|劳累|饭后|受凉)"
    );
    private static final Pattern PAST_HISTORY_CUE = Pattern.compile(
        "(高血压|糖尿病|冠心病|哮喘|慢性|既往|以前|病史|手术|外伤|肝炎|结核|平时身体|体健|没有高血压|无慢性病)"
    );
    private static final Pattern ALLERGY_CUE = Pattern.compile(
        "(过敏|青霉素|头孢|阿莫西林|磺胺|阿司匹林|海鲜|花粉|不过敏|无药物过敏|无过敏)"
    );
    private static final Pattern PHYSICAL_EXAM_CUE = Pattern.compile(
        "(听诊|呼吸音|湿啰音|干啰音|咽部|扁桃体|血压|心率|心律|叩诊|压痛|反跳痛|双肺|心界|水肿|体格检查|查体|体温\\s*\\d)"
    );
    private static final Pattern DIAGNOSIS_CUE = Pattern.compile(
        "(考虑|诊断|待排|待查|疑似|提示|肺炎|上呼吸道感染|支气管炎|高血压|糖尿病|冠心病|胃炎|心律失常)"
    );
    private static final Pattern TREATMENT_CUE = Pattern.compile(
        "(血常规|C反应蛋白|CRP|胸片|胸部DR|胸部CT|心电图|彩超|血糖|糖化|开具|先开|先做|检查|检验|注意|多饮水|休息|避开|复查|随访|用药|口服|治疗)"
    );

    public EmrStructuredDraft extractFromDialogue(String dialogue) {
        if (!StringUtils.hasText(dialogue)) {
            EmrStructuredDraft empty = new EmrStructuredDraft();
            empty.normalize();
            return empty;
        }

        List<Utterance> utterances = parseUtterances(dialogue);
        EmrStructuredDraft draft = EmrStructuredDraft.builder()
            .chiefComplaint(extractChiefComplaint(utterances))
            .presentIllness(extractPresentIllness(utterances))
            .pastHistory(extractPastHistory(utterances))
            .allergyHistory(extractAllergyHistory(utterances))
            .physicalExam(extractPhysicalExam(utterances))
            .preliminaryDiagnosis(extractDiagnosis(utterances))
            .treatmentAdvice(extractTreatmentAdvice(utterances))
            .build();
        draft.normalize();
        return draft;
    }

    /**
     * Ensures every field's sourceQuote matches an exact substring in the dialogue,
     * aligning close matches to the best utterance so UI highlighting never fails.
     */
    public void alignQuotes(EmrStructuredDraft draft, String dialogue) {
        if (draft == null || !StringUtils.hasText(dialogue)) {
            return;
        }
        List<Utterance> utterances = parseUtterances(dialogue);
        alignField(draft.getChiefComplaint(), dialogue, utterances);
        alignField(draft.getPresentIllness(), dialogue, utterances);
        alignField(draft.getPastHistory(), dialogue, utterances);
        alignField(draft.getAllergyHistory(), dialogue, utterances);
        alignField(draft.getPhysicalExam(), dialogue, utterances);
        alignField(draft.getPreliminaryDiagnosis(), dialogue, utterances);
        alignField(draft.getTreatmentAdvice(), dialogue, utterances);
    }

    private void alignField(EmrStructuredDraft.EmrFieldDraft field, String dialogue, List<Utterance> utterances) {
        if (field == null) {
            return;
        }
        String quote = field.getSourceQuote();
        if (StringUtils.hasText(quote) && dialogue.contains(quote)) {
            return;
        }
        String anchor = StringUtils.hasText(quote) ? quote : field.getValue();
        if (!StringUtils.hasText(anchor)) {
            field.setSourceQuote("");
            return;
        }
        Utterance best = null;
        int bestScore = 0;
        for (Utterance u : utterances) {
            int score = overlapScore(anchor, u.cleanText);
            if (score > bestScore) {
                bestScore = score;
                best = u;
            }
        }
        if (best != null && bestScore >= 2) {
            field.setSourceQuote(best.rawFragment);
        } else {
            field.setSourceQuote("");
        }
    }

    private EmrStructuredDraft.EmrFieldDraft extractChiefComplaint(List<Utterance> utterances) {
        for (Utterance u : utterances) {
            if ("医生".equals(u.speaker)) {
                continue;
            }
            Set<String> symptoms = findMatches(SYMPTOM_PATTERN, u.cleanText);
            if (!symptoms.isEmpty()) {
                Matcher dur = DURATION_PATTERN.matcher(u.cleanText);
                String duration = dur.find() ? dur.group(0).replaceAll("\\s+", "") : "";
                String summary = String.join("、", symptoms) + (duration.isEmpty() ? "" : " " + duration);
                return EmrStructuredDraft.EmrFieldDraft.builder()
                    .value(summary)
                    .sourceQuote(u.rawFragment)
                    .confidence(duration.isEmpty() ? "MEDIUM" : "HIGH")
                    .build();
            }
        }
        return EmrStructuredDraft.EmrFieldDraft.builder()
            .value("主诉信息待补充")
            .sourceQuote("")
            .confidence("LOW")
            .build();
    }

    private EmrStructuredDraft.EmrFieldDraft extractPresentIllness(List<Utterance> utterances) {
        List<Utterance> hits = new ArrayList<>();
        for (Utterance u : utterances) {
            if ("医生".equals(u.speaker)) {
                continue;
            }
            if (SYMPTOM_PATTERN.matcher(u.cleanText).find() || PRESENT_ILLNESS_CUE.matcher(u.cleanText).find()) {
                hits.add(u);
            }
        }
        if (!hits.isEmpty()) {
            String value = hits.stream().map(u -> u.cleanText).distinct().reduce((a, b) -> a + " " + b).orElse("");
            return EmrStructuredDraft.EmrFieldDraft.builder()
                .value(value)
                .sourceQuote(hits.get(0).rawFragment)
                .confidence(hits.size() >= 1 ? "HIGH" : "MEDIUM")
                .build();
        }
        return EmrStructuredDraft.EmrFieldDraft.builder()
            .value("现病史描述不充分，请医生补充核对")
            .sourceQuote("")
            .confidence("LOW")
            .build();
    }

    private EmrStructuredDraft.EmrFieldDraft extractPastHistory(List<Utterance> utterances) {
        for (Utterance u : utterances) {
            if ("医生".equals(u.speaker)) {
                continue;
            }
            if (PAST_HISTORY_CUE.matcher(u.cleanText).find()) {
                String text = u.cleanText;
                String value;
                if (text.contains("平时身体") || text.contains("体健") || text.contains("没有高血压") || text.contains("无慢性病")) {
                    value = "既往体健，否认高血压、糖尿病等慢性病史";
                } else {
                    value = text;
                }
                return EmrStructuredDraft.EmrFieldDraft.builder()
                    .value(value)
                    .sourceQuote(u.rawFragment)
                    .confidence("HIGH")
                    .build();
            }
        }
        return EmrStructuredDraft.EmrFieldDraft.builder()
            .value("对话未明确提及既往史，请医生核对")
            .sourceQuote("")
            .confidence("LOW")
            .build();
    }

    private EmrStructuredDraft.EmrFieldDraft extractAllergyHistory(List<Utterance> utterances) {
        for (Utterance u : utterances) {
            if ("医生".equals(u.speaker)) {
                continue;
            }
            if (ALLERGY_CUE.matcher(u.cleanText).find()) {
                String text = u.cleanText;
                if (text.contains("不过敏") || text.contains("无药物过敏") || text.contains("没有过敏") || text.contains("无过敏")) {
                    return EmrStructuredDraft.EmrFieldDraft.builder()
                        .value("否认药物及食物过敏史")
                        .sourceQuote(u.rawFragment)
                        .confidence("HIGH")
                        .build();
                }
                Set<String> allergens = new LinkedHashSet<>();
                for (String key : List.of("青霉素", "头孢", "阿莫西林", "磺胺", "阿司匹林", "海鲜", "花粉")) {
                    if (text.contains(key)) {
                        allergens.add(key);
                    }
                }
                String value = allergens.isEmpty() ? text : String.join("、", allergens) + "过敏";
                return EmrStructuredDraft.EmrFieldDraft.builder()
                    .value(value)
                    .sourceQuote(u.rawFragment)
                    .confidence("HIGH")
                    .build();
            }
        }
        return EmrStructuredDraft.EmrFieldDraft.builder()
            .value("对话未明确提及过敏史，用药前请务必核实")
            .sourceQuote("")
            .confidence("LOW")
            .build();
    }

    private EmrStructuredDraft.EmrFieldDraft extractPhysicalExam(List<Utterance> utterances) {
        for (Utterance u : utterances) {
            if (PHYSICAL_EXAM_CUE.matcher(u.cleanText).find() && !"患者".equals(u.speaker)) {
                return EmrStructuredDraft.EmrFieldDraft.builder()
                    .value(u.cleanText)
                    .sourceQuote(u.rawFragment)
                    .confidence("HIGH")
                    .build();
            }
        }
        return EmrStructuredDraft.EmrFieldDraft.builder()
            .value("对话未记录体格检查结果，请医生查体后补录")
            .sourceQuote("")
            .confidence("LOW")
            .build();
    }

    private EmrStructuredDraft.EmrFieldDraft extractDiagnosis(List<Utterance> utterances) {
        for (Utterance u : utterances) {
            if (!"患者".equals(u.speaker) && DIAGNOSIS_CUE.matcher(u.cleanText).find()) {
                return EmrStructuredDraft.EmrFieldDraft.builder()
                    .value(u.cleanText)
                    .sourceQuote(u.rawFragment)
                    .confidence("HIGH")
                    .build();
            }
        }
        // Infer preliminary impression from symptoms when doctor hasn't stated explicit diagnosis yet
        String allText = utterances.stream().map(u -> u.cleanText).reduce("", (a, b) -> a + " " + b);
        Utterance firstSymptom = utterances.stream()
            .filter(u -> SYMPTOM_PATTERN.matcher(u.cleanText).find())
            .findFirst().orElse(null);
        if (allText.contains("胸痛") || allText.contains("胸闷") || allText.contains("心悸")) {
            return EmrStructuredDraft.EmrFieldDraft.builder()
                .value("胸闷/胸痛待查（建议排查冠心病及心律失常）")
                .sourceQuote(firstSymptom != null ? firstSymptom.rawFragment : "")
                .confidence("MEDIUM")
                .build();
        }
        if (allText.contains("发热") || allText.contains("咳嗽") || allText.contains("咽痛")) {
            return EmrStructuredDraft.EmrFieldDraft.builder()
                .value("急性呼吸道感染（社区获得性肺炎待排）")
                .sourceQuote(firstSymptom != null ? firstSymptom.rawFragment : "")
                .confidence("MEDIUM")
                .build();
        }
        if (allText.contains("腹痛") || allText.contains("腹泻") || allText.contains("呕吐")) {
            return EmrStructuredDraft.EmrFieldDraft.builder()
                .value("急性胃肠炎待排")
                .sourceQuote(firstSymptom != null ? firstSymptom.rawFragment : "")
                .confidence("MEDIUM")
                .build();
        }
        if (allText.contains("多饮") || allText.contains("多尿") || allText.contains("血糖")) {
            return EmrStructuredDraft.EmrFieldDraft.builder()
                .value("血糖异常 / 2型糖尿病待进一步评估")
                .sourceQuote(firstSymptom != null ? firstSymptom.rawFragment : "")
                .confidence("MEDIUM")
                .build();
        }
        return EmrStructuredDraft.EmrFieldDraft.builder()
            .value("症状待查，请结合检查检验明确诊断")
            .sourceQuote(firstSymptom != null ? firstSymptom.rawFragment : "")
            .confidence("LOW")
            .build();
    }

    private EmrStructuredDraft.EmrFieldDraft extractTreatmentAdvice(List<Utterance> utterances) {
        for (Utterance u : utterances) {
            if (!"患者".equals(u.speaker) && TREATMENT_CUE.matcher(u.cleanText).find()) {
                return EmrStructuredDraft.EmrFieldDraft.builder()
                    .value(u.cleanText)
                    .sourceQuote(u.rawFragment)
                    .confidence("HIGH")
                    .build();
            }
        }
        return EmrStructuredDraft.EmrFieldDraft.builder()
            .value("建议完善相关辅助检查检验，结合过敏史个体化制定处置方案")
            .sourceQuote("")
            .confidence("LOW")
            .build();
    }

    private List<Utterance> parseUtterances(String dialogue) {
        List<Utterance> result = new ArrayList<>();
        String[] lines = dialogue.split("\\r?\\n");
        for (String line : lines) {
            String trimmedLine = line.trim();
            if (trimmedLine.isEmpty()) {
                continue;
            }
            String[] speakerTurns = SPEAKER_TURN_SPLIT.split(trimmedLine);
            for (String turn : speakerTurns) {
                String trimmedTurn = turn.trim();
                if (trimmedTurn.isEmpty()) {
                    continue;
                }
                String speaker = "未知";
                String content = trimmedTurn;
                if (trimmedTurn.startsWith("医生：") || trimmedTurn.startsWith("医生:")
                    || trimmedTurn.startsWith("大夫：") || trimmedTurn.startsWith("大夫:")
                    || trimmedTurn.startsWith("医师：") || trimmedTurn.startsWith("医师:")) {
                    speaker = "医生";
                    content = trimmedTurn.substring(3).trim();
                } else if (trimmedTurn.startsWith("患者：") || trimmedTurn.startsWith("患者:")
                    || trimmedTurn.startsWith("病人：") || trimmedTurn.startsWith("病人:")) {
                    speaker = "患者";
                    content = trimmedTurn.substring(3).trim();
                }
                String[] fragments = SENTENCE_SPLIT.split(content);
                for (String frag : fragments) {
                    String clean = frag.trim();
                    if (!clean.isEmpty()) {
                        result.add(new Utterance(speaker, clean, clean));
                    }
                }
            }
        }
        return result;
    }

    private Set<String> findMatches(Pattern pattern, String text) {
        Set<String> found = new LinkedHashSet<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            found.add(matcher.group(1));
        }
        return found;
    }

    private int overlapScore(String a, String b) {
        int score = 0;
        for (int i = 0; i < a.length() - 1; i++) {
            String bigram = a.substring(i, i + 2);
            if (!bigram.isBlank() && b.contains(bigram)) {
                score++;
            }
        }
        return score;
    }

    private record Utterance(String speaker, String cleanText, String rawFragment) {
    }
}
