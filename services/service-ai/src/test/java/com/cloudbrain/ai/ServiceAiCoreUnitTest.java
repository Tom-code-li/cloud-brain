package com.cloudbrain.ai;

import com.cloudbrain.ai.core.privacy.PhiMaskingService;
import com.cloudbrain.ai.triage.RedFlagGuard;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ServiceAiCoreUnitTest {

    @Test
    void masksAndUnmasksChinesePhiCorrectly() {
        PhiMaskingService service = new PhiMaskingService();
        String raw = "患者郭晓彤，手机号13900030001，身份证310101199403120021，主诉咳嗽3天。";
        var masked = service.mask(raw, "郭晓彤");

        assertFalse(masked.maskedText().contains("郭晓彤"));
        assertFalse(masked.maskedText().contains("13900030001"));
        assertFalse(masked.maskedText().contains("310101199403120021"));
        assertTrue(masked.maskedText().contains("[PATIENT_NAME]"));

        String aiReply = "建议[PATIENT_NAME]（联系方式[PHONE_1]）前往呼吸科复查。";
        String restored = service.unmask(aiReply, masked.restoreMap());
        assertEquals("建议郭晓彤（联系方式13900030001）前往呼吸科复查。", restored);
    }

    @Test
    void redFlagGuardInterceptsAcuteEmergency() {
        RedFlagGuard guard = new RedFlagGuard();
        var hit = guard.evaluate("突发胸痛伴大汗淋漓30分钟");
        assertTrue(hit.isPresent());
        assertEquals("ACUTE_CHEST_PAIN", hit.get().ruleCode());

        assertTrue(guard.evaluate("轻微流鼻涕两天").isEmpty());
    }
}
