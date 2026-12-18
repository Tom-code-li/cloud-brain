package com.doctor.platform.outpatient;

import com.cloudbrain.common.api.client.AiGatewayClient;
import com.cloudbrain.common.api.dto.EncounterContextDto;
import com.cloudbrain.common.api.dto.PrescriptionAuditResultDto;
import com.cloudbrain.common.core.api.R;
import com.cloudbrain.common.core.constants.DomainStatuses;
import com.cloudbrain.common.mq.event.ReportPublishedEvent;
import com.cloudbrain.common.security.context.UserContextHolder;
import com.cloudbrain.common.security.model.UserPrincipal;
import com.doctor.platform.examlab.dto.ExamLabOrderSaveResult;
import com.doctor.platform.examlab.dto.ExamLabRequestItem;
import com.doctor.platform.examlab.dto.FrontendExamLabRequest;
import com.doctor.platform.examlab.dto.ReportReviewRequest;
import com.doctor.platform.examlab.service.ExamLabOrderService;
import com.doctor.platform.examlab.service.ExamLabReportService;
import com.doctor.platform.infrastructure.exception.BusinessException;
import com.doctor.platform.modules.outpatient.dto.FinalDiagnosisSaveRequest;
import com.doctor.platform.modules.outpatient.dto.MedicalRecordSaveRequest;
import com.doctor.platform.modules.outpatient.dto.PatientContextResponse;
import com.doctor.platform.modules.outpatient.entity.EncounterContext;
import com.doctor.platform.modules.outpatient.entity.MedicalRecord;
import com.doctor.platform.modules.outpatient.entity.OutpatientVisit;
import com.doctor.platform.modules.outpatient.entity.Registration;
import com.doctor.platform.modules.outpatient.mapper.EncounterContextMapper;
import com.doctor.platform.modules.outpatient.mapper.MedicalRecordMapper;
import com.doctor.platform.modules.outpatient.mapper.OutpatientVisitMapper;
import com.doctor.platform.modules.outpatient.mapper.RegistrationMapper;
import com.doctor.platform.modules.outpatient.service.OutpatientWorkbenchService;
import com.doctor.platform.mq.OutpatientReportEventListener;
import com.doctor.platform.prescription.dto.PrescriptionDetailResponse;
import com.doctor.platform.prescription.dto.PrescriptionItemRequest;
import com.doctor.platform.prescription.dto.PrescriptionSaveRequest;
import com.doctor.platform.prescription.dto.PrescriptionSaveResult;
import com.doctor.platform.prescription.service.PrescriptionService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class TrackBOutpatientFixesTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ExamLabOrderService examLabOrderService;

    @Autowired
    private PrescriptionService prescriptionService;

    @Autowired
    private OutpatientWorkbenchService outpatientWorkbenchService;

    @Autowired
    private ExamLabReportService examLabReportService;

    @Autowired
    private OutpatientReportEventListener reportEventListener;

    @Autowired
    private OutpatientVisitMapper outpatientVisitMapper;

    @Autowired
    private MedicalRecordMapper medicalRecordMapper;

    @Autowired
    private RegistrationMapper registrationMapper;

    @Autowired
    private EncounterContextMapper encounterContextMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private AiGatewayClient aiGatewayClient;

    @AfterEach
    void clearSecurityContext() {
        UserContextHolder.clear();
    }

    @Test
    void examLabOrderUsesAuthoritativePriceRejectsNegativeQuantityAndSplitsByExecuteDept() {
        jdbcTemplate.update("""
            INSERT INTO department(dept_id, dept_code, dept_name, dept_type, status)
            VALUES (4, 'RAD', '放射科', 'EXAM', 1), (5, 'US', '超声科', 'EXAM', 1)
            """);
        jdbcTemplate.update("""
            INSERT INTO medical_item(item_id, item_code, item_name, item_type, dept_id, unit, price, status)
            VALUES
              (101, 'EXAM-CT', '胸部CT平扫', '检查', 4, '次', 260.00, 1),
              (102, 'EXAM-US', '腹部彩超', '检查', 5, '次', 120.00, 1),
              (103, 'EXAM-OLD', '停用旧检查', '检查', 4, '次', 50.00, 0)
            """);

        UserContextHolder.set(new UserPrincipal(10L, "doc_li", "李医生", "OUTPATIENT_DOCTOR", 88L, null, 1L, "OUTPATIENT", "sess-1", "jti-1"));

        // 1. Negative quantity rejected
        ExamLabRequestItem negativeItem = new ExamLabRequestItem();
        negativeItem.setId(101L);
        negativeItem.setPrice(new BigDecimal("-999.00"));
        negativeItem.setQuantity(new BigDecimal("-1"));
        FrontendExamLabRequest negReq = new FrontendExamLabRequest();
        negReq.setPatientId(1L);
        negReq.setVisitId(1L);
        negReq.setRecordId(1L);
        negReq.setExamItems(List.of(negativeItem));
        assertThatThrownBy(() -> examLabOrderService.saveFrontendRequest(negReq, "检查"))
            .isInstanceOf(BusinessException.class)
            .hasMessageContaining("必须大于 0");

        // 2. Disabled item rejected
        ExamLabRequestItem disabledItem = new ExamLabRequestItem();
        disabledItem.setId(103L);
        disabledItem.setQuantity(BigDecimal.ONE);
        FrontendExamLabRequest disabledReq = new FrontendExamLabRequest();
        disabledReq.setPatientId(1L);
        disabledReq.setVisitId(1L);
        disabledReq.setExamItems(List.of(disabledItem));
        assertThatThrownBy(() -> examLabOrderService.saveFrontendRequest(disabledReq, "检查"))
            .isInstanceOf(BusinessException.class)
            .hasMessageContaining("已停用");

        // 3. Tampered price ignored + multi-dept auto-split + UserContext doctorId applied
        ExamLabRequestItem ctItem = new ExamLabRequestItem();
        ctItem.setId(101L);
        ctItem.setName("前端篡改名称");
        ctItem.setPrice(new BigDecimal("0.01"));
        ctItem.setQuantity(BigDecimal.valueOf(2));

        ExamLabRequestItem usItem = new ExamLabRequestItem();
        usItem.setId(102L);
        usItem.setPrice(new BigDecimal("-50.00"));
        usItem.setQuantity(BigDecimal.ONE);

        FrontendExamLabRequest splitReq = new FrontendExamLabRequest();
        splitReq.setPatientId(1L);
        splitReq.setVisitId(1L);
        splitReq.setRecordId(1L);
        splitReq.setExamItems(List.of(ctItem, usItem));

        ExamLabOrderSaveResult result = examLabOrderService.saveFrontendRequest(splitReq, "检查");
        assertThat(result.getOrderIds()).hasSize(2);
        assertThat(result.getFeeOrderIds()).hasSize(2);

        BigDecimal ctOrderTotal = jdbcTemplate.queryForObject(
            "select total_amount from exam_lab_order where order_id = ?", BigDecimal.class, result.getOrderIds().get(0));
        Long ctDept = jdbcTemplate.queryForObject(
            "select execute_dept_id from exam_lab_order where order_id = ?", Long.class, result.getOrderIds().get(0));
        Long ctDoctor = jdbcTemplate.queryForObject(
            "select apply_doctor_id from exam_lab_order where order_id = ?", Long.class, result.getOrderIds().get(0));
        BigDecimal usOrderTotal = jdbcTemplate.queryForObject(
            "select total_amount from exam_lab_order where order_id = ?", BigDecimal.class, result.getOrderIds().get(1));
        Long usDept = jdbcTemplate.queryForObject(
            "select execute_dept_id from exam_lab_order where order_id = ?", Long.class, result.getOrderIds().get(1));

        assertThat(ctOrderTotal).isEqualByComparingTo("520.00");
        assertThat(ctDept).isEqualTo(4L);
        assertThat(ctDoctor).isEqualTo(88L);
        assertThat(usOrderTotal).isEqualByComparingTo("120.00");
        assertThat(usDept).isEqualTo(5L);
    }

    @Test
    void prescriptionValidatesAuthoritativePriceStockAuditGuardrailsAndSupportsListEndpoint() throws Exception {
        // Tampered price & totalAmount ignored, stock checked, BLOCK/WARN/PASS handled
        PrescriptionItemRequest item = new PrescriptionItemRequest();
        item.setDrugId(2L); // 对乙酰氨基酚片 sale_price=8.60, stock=120
        item.setPrice(new BigDecimal("0.01"));
        item.setQuantity(BigDecimal.valueOf(3));
        item.setDays(3);

        // 1. Over-stock rejected
        PrescriptionItemRequest overStockItem = new PrescriptionItemRequest();
        overStockItem.setDrugId(2L);
        overStockItem.setQuantity(BigDecimal.valueOf(500));
        PrescriptionSaveRequest overStockReq = new PrescriptionSaveRequest();
        overStockReq.setPatientId(1L);
        overStockReq.setVisitId(1L);
        overStockReq.setItems(List.of(overStockItem));
        assertThatThrownBy(() -> prescriptionService.savePrescription(overStockReq))
            .isInstanceOf(BusinessException.class)
            .hasMessageContaining("库存不足");

        // 2. BLOCK audit rejected
        when(aiGatewayClient.auditPrescription(any())).thenReturn(R.ok(
            PrescriptionAuditResultDto.builder()
                .riskLevel("BLOCK")
                .blocked(true)
                .issues(List.of(PrescriptionAuditResultDto.AuditIssue.builder()
                    .dimension("ALLERGY")
                    .severity("BLOCK")
                    .drugName("阿莫西林胶囊")
                    .detail("青霉素过敏禁忌")
                    .build()))
                .build()
        ));
        PrescriptionSaveRequest blockReq = new PrescriptionSaveRequest();
        blockReq.setPatientId(1L);
        blockReq.setVisitId(1L);
        blockReq.setRecordId(1L);
        blockReq.setItems(List.of(item));
        assertThatThrownBy(() -> prescriptionService.savePrescription(blockReq))
            .isInstanceOf(BusinessException.class)
            .hasMessageContaining("高危处方");

        // 3. WARN without override reason rejected
        when(aiGatewayClient.auditPrescription(any())).thenReturn(R.ok(
            PrescriptionAuditResultDto.builder()
                .riskLevel("WARN")
                .blocked(false)
                .summary("提示注意肝功能")
                .build()
        ));
        assertThatThrownBy(() -> prescriptionService.savePrescription(blockReq))
            .isInstanceOf(BusinessException.class)
            .hasMessageContaining("临床强制放行理由");

        // 4. WARN with override reason succeeds and computes authoritative total 8.60 * 3 = 25.80
        blockReq.setTotalAmount(new BigDecimal("0.01"));
        blockReq.setOverrideReason("患者肝功能正常，临床权衡受益大于风险");
        UserContextHolder.set(new UserPrincipal(1L, "doc_zhang", "张医生", "OUTPATIENT_DOCTOR", 66L, null, 1L, "OUTPATIENT", "sess-2", "jti-2"));

        PrescriptionSaveResult saved = prescriptionService.savePrescription(blockReq);
        assertThat(saved.getAuditStatus()).isEqualTo(DomainStatuses.AuditStatus.APPROVED);
        assertThat(saved.getAuditNote()).contains("临床强制放行");

        BigDecimal rxTotal = jdbcTemplate.queryForObject(
            "select total_amount from prescription where prescription_id = ?", BigDecimal.class, saved.getPrescriptionId());
        BigDecimal feeTotal = jdbcTemplate.queryForObject(
            "select total_amount from fee_order where fee_order_id = ?", BigDecimal.class, saved.getFeeOrderId());
        Long doctorId = jdbcTemplate.queryForObject(
            "select doctor_id from prescription where prescription_id = ?", Long.class, saved.getPrescriptionId());
        assertThat(rxTotal).isEqualByComparingTo("25.80");
        assertThat(feeTotal).isEqualByComparingTo("25.80");
        assertThat(doctorId).isEqualTo(66L);

        // 5. GET /api/prescriptions?visitId= returns prescription with items
        List<PrescriptionDetailResponse> list = prescriptionService.listPrescriptionsByVisit(1L);
        assertThat(list).isNotEmpty();
        assertThat(list.get(0).getItems()).hasSize(1);
        assertThat(list.get(0).getItems().get(0).getUnitPrice()).isEqualByComparingTo("8.60");

        mockMvc.perform(get("/api/prescriptions").param("visitId", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0))
            .andExpect(jsonPath("$.data[0].prescriptionId").value(saved.getPrescriptionId()))
            .andExpect(jsonPath("$.data[0].items[0].drugName").value("对乙酰氨基酚片"));
    }

    @Test
    void saveMedicalRecordPreventsDuplicateAndNeverRegressesAdvancedVisitStatus() {
        // Visit 1 already has record_id = 1; move visit 1 to 待确诊
        OutpatientVisit visit = outpatientVisitMapper.selectById(1L);
        visit.setStatus(DomainStatuses.VisitStatus.WAITING_DIAGNOSIS);
        outpatientVisitMapper.updateById(visit);

        MedicalRecordSaveRequest req = new MedicalRecordSaveRequest();
        req.setPatientId(1L);
        req.setVisitId(1L);
        req.setRecordId(null); // Simulate frontend missing recordId
        req.setChiefComplaint("更新主诉：咳嗽 3 天");
        req.setStatus(DomainStatuses.MedicalRecordStatus.DRAFT);

        Long returnedId = outpatientWorkbenchService.saveMedicalRecord(req);
        assertThat(returnedId).isEqualTo(1L);

        Integer count = jdbcTemplate.queryForObject("select count(*) from medical_record where visit_id = 1", Integer.class);
        assertThat(count).isEqualTo(1);
        assertThat(outpatientVisitMapper.selectById(1L).getStatus()).isEqualTo(DomainStatuses.VisitStatus.WAITING_DIAGNOSIS);
    }

    @Test
    void saveFinalDiagnosisPopulatesCompletedTimestampsAndRegistrationStatus() {
        // Ensure visit 1 has no pending fees/prescriptions/exam_lab_orders from earlier non-transactional tests
        jdbcTemplate.update("delete from fee_order where visit_id = 1 and status = '待支付'");
        jdbcTemplate.update("delete from prescription where visit_id = 1 and status in ('待缴费', '待发药', '发药中')");
        jdbcTemplate.update("delete from exam_lab_order where visit_id = 1 and status in ('待缴费', '待执行', '执行中')");

        FinalDiagnosisSaveRequest req = new FinalDiagnosisSaveRequest();
        req.setPatientId(1L);
        req.setVisitId(1L);
        req.setRecordId(1L);
        req.setFinalDiagnosis("社区获得性肺炎（确诊）");
        req.setFinalOpinion("继续门诊随访");

        outpatientWorkbenchService.saveFinalDiagnosis(req);

        MedicalRecord record = medicalRecordMapper.selectById(1L);
        OutpatientVisit visit = outpatientVisitMapper.selectById(1L);
        Registration registration = registrationMapper.selectById(1L);
        assertThat(record.getCompletedAt()).isNotNull();
        assertThat(visit.getFinishedAt()).isNotNull();
        assertThat(visit.getStatus()).isEqualTo(DomainStatuses.VisitStatus.COMPLETED);
        assertThat(registration.getStatus()).isEqualTo(DomainStatuses.RegistrationStatus.COMPLETED);
    }

    @Test
    void reportReviewBlocksDraftAndRequiresAllPublishedReportsBeforePendingDiagnosis() {
        // Insert a DRAFT report and a second PUBLISHED report for visit 1
        jdbcTemplate.update("""
            INSERT INTO exam_lab_report(report_id, order_id, order_item_id, patient_id, report_doctor_id, report_no, report_type, findings, conclusion, status)
            VALUES
              (201, 1, 1, 1, 1, 'REP-DRAFT-201', '检查', '草稿所见', '草稿结论', '草稿'),
              (202, 1, 1, 1, 1, 'REP-PUB-202', '检验', '检验所见', '检验结论', '已发布')
            """);

        OutpatientVisit visit = outpatientVisitMapper.selectById(1L);
        visit.setStatus(DomainStatuses.VisitStatus.REPORT_WAITING_REVIEW);
        outpatientVisitMapper.updateById(visit);

        // Draft report must not appear in listReports and must be rejected on review
        assertThat(examLabReportService.listReports(1L, 1L, null))
            .extracting("reportId")
            .doesNotContain(201L)
            .contains(1L, 202L);

        ReportReviewRequest draftReview = new ReportReviewRequest();
        draftReview.setPatientId(1L);
        draftReview.setVisitId(1L);
        draftReview.setReportId(201L);
        assertThatThrownBy(() -> examLabReportService.markReportReviewed(draftReview))
            .isInstanceOf(BusinessException.class)
            .hasMessageContaining("草稿");

        // Reviewing only report 1 leaves report 202 published -> visit stays 报告待回阅
        ReportReviewRequest review1 = new ReportReviewRequest();
        review1.setPatientId(1L);
        review1.setVisitId(1L);
        review1.setReportId(1L);
        examLabReportService.markReportReviewed(review1);
        assertThat(outpatientVisitMapper.selectById(1L).getStatus()).isEqualTo(DomainStatuses.VisitStatus.REPORT_WAITING_REVIEW);

        // Reviewing report 202 completes all published reports -> visit advances to 待确诊
        ReportReviewRequest review2 = new ReportReviewRequest();
        review2.setPatientId(1L);
        review2.setVisitId(1L);
        review2.setReportId(202L);
        examLabReportService.markReportReviewed(review2);
        assertThat(outpatientVisitMapper.selectById(1L).getStatus()).isEqualTo(DomainStatuses.VisitStatus.WAITING_DIAGNOSIS);
    }

    @Test
    void reportPublishedEventAdvancesVisitAndUpdatesEncounterContextAndContextLoadsViaGateway() {
        OutpatientVisit visit = outpatientVisitMapper.selectById(1L);
        visit.setStatus(DomainStatuses.VisitStatus.WAITING_EXAM_LAB);
        outpatientVisitMapper.updateById(visit);

        ReportPublishedEvent event = new ReportPublishedEvent(
            99L, "RPT-20261218-01", 1L, 1L, 1L, 1L, "检验", "白细胞升高提示感染", LocalDateTime.now()
        );
        reportEventListener.onReportPublished(event);

        assertThat(outpatientVisitMapper.selectById(1L).getStatus()).isEqualTo(DomainStatuses.VisitStatus.REPORT_WAITING_REVIEW);
        EncounterContext ctx = encounterContextMapper.selectOne(
            new LambdaQueryWrapper<EncounterContext>().eq(EncounterContext::getVisitId, 1L)
        );
        assertThat(ctx).isNotNull();
        assertThat(ctx.getReportAiSummary()).contains("RPT-20261218-01").contains("白细胞升高提示感染");

        when(aiGatewayClient.getEncounterContext(1L, 1L)).thenReturn(R.ok(
            EncounterContextDto.builder()
                .registrationId(1L)
                .visitId(1L)
                .patientId(1L)
                .preTriageSummary("诊前AI预问诊：发热咳嗽2天")
                .build()
        ));
        PatientContextResponse response = outpatientWorkbenchService.getPatientContext(1L);
        assertThat(response.getEncounterContext()).isNotNull();
        assertThat(response.getEncounterContext().getPreTriageSummary()).contains("诊前AI预问诊");
    }
}
