package com.cloudbrain.mcp;

import com.cloudbrain.mcp.tools.HospitalPostVisitTools;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class HospitalPostVisitToolsTest {

    @Test
    void buildsMedicationScheduleAndFollowupReminder() {
        HospitalPostVisitTools tools = new HospitalPostVisitTools();
        Map<String, Object> schedule = tools.buildAndPushMedicationSchedule(1L, "RX2026001", "阿莫西林胶囊 每日3次 每次1粒");
        assertEquals(1L, schedule.get("patientId"));
        assertNotNull(schedule.get("slots"));
        assertNotNull(schedule.get("dietTaboos"));

        Map<String, Object> reminder = tools.sendFollowupReminder(1L, 7, "复查血常规");
        assertEquals("SCHEDULED", reminder.get("status"));
    }
}
