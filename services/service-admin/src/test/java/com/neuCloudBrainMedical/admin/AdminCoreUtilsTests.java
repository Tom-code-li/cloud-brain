package com.neuCloudBrainMedical.admin;

import com.neuCloudBrainMedical.admin.exception.AIServiceException;
import com.neuCloudBrainMedical.admin.exception.BusinessException;
import com.neuCloudBrainMedical.admin.util.Result;
import com.neuCloudBrainMedical.admin.util.ScheduleTimeSlotUtils;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.*;

class AdminCoreUtilsTests {

    @Test
    void resultShouldWrapSuccessWithCodeZeroAndError() {
        Result<Void> empty = Result.success();
        assertEquals(0, empty.getCode());
        assertEquals("success", empty.getMessage());
        assertNull(empty.getData());

        Result<String> data = Result.success("ok");
        assertEquals(0, data.getCode());
        assertEquals("ok", data.getData());

        Result<Object> error = Result.error(403, "denied");
        assertEquals(403, error.getCode());
        assertEquals("denied", error.getMessage());
        assertNull(error.getData());
    }

    @Test
    void businessAndAiExceptionsShouldExposeCodes() {
        BusinessException exception = new BusinessException(409, "conflict");
        assertEquals(409, exception.getCode());
        assertEquals("conflict", exception.getMessage());

        AIServiceException aiEx = new AIServiceException("ai down");
        assertEquals(503, aiEx.getCode());
        assertEquals("ai down", aiEx.getMessage());
    }

    @Test
    void scheduleTimeSlotUtilsShouldNormalizeAndDeriveDefaults() {
        String morning = ScheduleTimeSlotUtils.normalize("MORNING");
        String afternoon = ScheduleTimeSlotUtils.normalize("AFTERNOON");
        String evening = ScheduleTimeSlotUtils.normalize("EVENING");

        assertEquals(morning, ScheduleTimeSlotUtils.displayName("MORNING"));
        assertEquals(LocalTime.of(8, 0), ScheduleTimeSlotUtils.defaultStartTime(morning));
        assertEquals(LocalTime.of(14, 0), ScheduleTimeSlotUtils.defaultStartTime(afternoon));
        assertEquals(LocalTime.of(18, 0), ScheduleTimeSlotUtils.defaultStartTime(evening));
        assertEquals(new BigDecimal("15.00"), ScheduleTimeSlotUtils.defaultFeeByTitle(null));
        assertThrows(BusinessException.class, () -> ScheduleTimeSlotUtils.normalize("INVALID"));
    }
}
