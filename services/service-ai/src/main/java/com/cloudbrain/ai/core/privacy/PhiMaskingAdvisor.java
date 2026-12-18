package com.cloudbrain.ai.core.privacy;

import com.cloudbrain.ai.core.config.AiCoreProperties;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Spring AI CallAdvisor that transparently strips PHI before outbound LLM requests
 * and restores placeholders in the returned assistant message.
 */
@Component
public class PhiMaskingAdvisor implements CallAdvisor {

    public static final String CTX_PATIENT_NAME = "phiPatientName";

    private final PhiMaskingService maskingService;
    private final AiCoreProperties properties;

    public PhiMaskingAdvisor(PhiMaskingService maskingService, AiCoreProperties properties) {
        this.maskingService = maskingService;
        this.properties = properties;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        if (!properties.isPhiMaskingEnabled()) {
            return chain.nextCall(request);
        }

        String patientName = request.context().get(CTX_PATIENT_NAME) instanceof String s ? s : null;
        Map<String, String> combinedRestoreMap = new LinkedHashMap<>();

        Prompt originalPrompt = request.prompt();
        List<Message> sanitizedMessages = new ArrayList<>();
        for (Message msg : originalPrompt.getInstructions()) {
            if (msg instanceof UserMessage userMsg) {
                PhiMaskingService.MaskResult result = maskingService.mask(userMsg.getText(), patientName);
                combinedRestoreMap.putAll(result.restoreMap());
                sanitizedMessages.add(UserMessage.builder()
                        .text(result.maskedText())
                        .media(userMsg.getMedia())
                        .metadata(userMsg.getMetadata())
                        .build());
            } else {
                sanitizedMessages.add(msg);
            }
        }

        Prompt sanitizedPrompt = new Prompt(sanitizedMessages, originalPrompt.getOptions());
        ChatClientRequest sanitizedRequest = request.mutate().prompt(sanitizedPrompt).build();
        ChatClientResponse response = chain.nextCall(sanitizedRequest);

        if (combinedRestoreMap.isEmpty() || response == null || response.chatResponse() == null) {
            return response;
        }

        ChatResponse rawChat = response.chatResponse();
        Generation gen = rawChat.getResult();
        if (gen == null || gen.getOutput() == null || gen.getOutput().getText() == null) {
            return response;
        }
        String restoredText = maskingService.unmask(gen.getOutput().getText(), combinedRestoreMap);
        Generation restoredGen = new Generation(new AssistantMessage(restoredText), gen.getMetadata());
        ChatResponse restoredChat = new ChatResponse(List.of(restoredGen), rawChat.getMetadata());
        return response.mutate().chatResponse(restoredChat).build();
    }

    @Override
    public String getName() {
        return "PhiMaskingAdvisor";
    }

    @Override
    public int getOrder() {
        return -10;
    }
}
