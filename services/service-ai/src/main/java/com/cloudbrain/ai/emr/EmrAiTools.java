package com.cloudbrain.ai.emr;

import com.cloudbrain.ai.core.spi.AiToolProvider;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * Track B Exclusive Package: com.cloudbrain.ai.emr
 * Stateless Spring AI @Tool provider separated from EmrAiController to avoid circular dependency with AiOrchestrator.
 */
@Component
public class EmrAiTools implements AiToolProvider {

    private final EmrRuleFallbackExtractor fallbackExtractor;

    public EmrAiTools(EmrRuleFallbackExtractor fallbackExtractor) {
        this.fallbackExtractor = fallbackExtractor;
    }

    @Override
    public String domain() {
        return "EMR";
    }

    @Tool(name = "extract_emr_draft_from_dialogue",
          description = "从医患问诊对话中快速抽取主诉、现病史、既往史、过敏史与初步诊断草稿及原文溯源句")
    public EmrStructuredDraft extractEmrDraftTool(
            @ToolParam(description = "医患问诊对话原文") String dialogue) {
        return fallbackExtractor.extractFromDialogue(dialogue);
    }
}
