package com.doctor.platform.modules.outpatient.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudbrain.common.api.client.AiGatewayClient;
import com.cloudbrain.common.api.dto.EncounterContextDto;
import com.cloudbrain.common.core.api.R;
import com.cloudbrain.common.core.constants.DomainStatuses;
import com.cloudbrain.common.security.context.UserContextHolder;
import com.doctor.platform.examlab.entity.ExamLabOrder;
import com.doctor.platform.examlab.mapper.ExamLabOrderMapper;
import com.doctor.platform.fee.entity.FeeOrder;
import com.doctor.platform.fee.mapper.FeeOrderMapper;
import com.doctor.platform.infrastructure.exception.BusinessException;
import com.doctor.platform.modules.outpatient.dto.EncounterStartRequest;
import com.doctor.platform.modules.outpatient.dto.ExamLabSummaryResponse;
import com.doctor.platform.modules.outpatient.dto.FeeSummaryResponse;
import com.doctor.platform.modules.outpatient.dto.FinalDiagnosisSaveRequest;
import com.doctor.platform.modules.outpatient.dto.MedicalRecordResponse;
import com.doctor.platform.modules.outpatient.dto.MedicalRecordSaveRequest;
import com.doctor.platform.modules.outpatient.dto.PatientContextResponse;
import com.doctor.platform.modules.outpatient.dto.PatientListItemResponse;
import com.doctor.platform.modules.outpatient.dto.PrescriptionSummaryResponse;
import com.doctor.platform.modules.outpatient.dto.RegistrationSummaryResponse;
import com.doctor.platform.modules.outpatient.dto.SkipRequest;
import com.doctor.platform.modules.outpatient.dto.VisitSummaryResponse;
import com.doctor.platform.modules.outpatient.entity.EncounterContext;
import com.doctor.platform.modules.outpatient.entity.MedicalRecord;
import com.doctor.platform.modules.outpatient.entity.OutpatientVisit;
import com.doctor.platform.modules.outpatient.entity.Patient;
import com.doctor.platform.modules.outpatient.entity.Registration;
import com.doctor.platform.modules.outpatient.mapper.EncounterContextMapper;
import com.doctor.platform.modules.outpatient.mapper.MedicalRecordMapper;
import com.doctor.platform.modules.outpatient.mapper.OutpatientVisitMapper;
import com.doctor.platform.modules.outpatient.mapper.PatientMapper;
import com.doctor.platform.modules.outpatient.mapper.RegistrationMapper;
import com.doctor.platform.prescription.entity.Prescription;
import com.doctor.platform.prescription.mapper.PrescriptionMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.List;
import java.util.Set;

@Slf4j
@Service
public class OutpatientWorkbenchService {

    private static final Set<String> ALLOWED_MEDICAL_RECORD_STATUSES = Set.of(
        DomainStatuses.MedicalRecordStatus.DRAFT,
        DomainStatuses.MedicalRecordStatus.PENDING_SUPPLEMENT,
        DomainStatuses.MedicalRecordStatus.COMPLETED,
        DomainStatuses.MedicalRecordStatus.VOIDED
    );

    private static final Set<String> ACTIVE_VISIT_STATUSES = Set.of(
        DomainStatuses.VisitStatus.IN_PROGRESS,
        DomainStatuses.VisitStatus.WAITING_EXAM_LAB,
        DomainStatuses.VisitStatus.EXAM_LAB_IN_PROGRESS,
        DomainStatuses.VisitStatus.REPORT_WAITING_REVIEW,
        DomainStatuses.VisitStatus.WAITING_DIAGNOSIS,
        DomainStatuses.VisitStatus.WAITING_DISPOSAL
    );

    private final PatientMapper patientMapper;
    private final OutpatientVisitMapper outpatientVisitMapper;
    private final MedicalRecordMapper medicalRecordMapper;
    private final ExamLabOrderMapper examLabOrderMapper;
    private final PrescriptionMapper prescriptionMapper;
    private final RegistrationMapper registrationMapper;
    private final FeeOrderMapper feeOrderMapper;
    private final EncounterContextMapper encounterContextMapper;
    private final ObjectProvider<AiGatewayClient> aiGatewayClientProvider;

    public OutpatientWorkbenchService(PatientMapper patientMapper,
                                      OutpatientVisitMapper outpatientVisitMapper,
                                      MedicalRecordMapper medicalRecordMapper,
                                      ExamLabOrderMapper examLabOrderMapper,
                                      PrescriptionMapper prescriptionMapper,
                                      RegistrationMapper registrationMapper,
                                      FeeOrderMapper feeOrderMapper,
                                      EncounterContextMapper encounterContextMapper,
                                      ObjectProvider<AiGatewayClient> aiGatewayClientProvider) {
        this.patientMapper = patientMapper;
        this.outpatientVisitMapper = outpatientVisitMapper;
        this.medicalRecordMapper = medicalRecordMapper;
        this.examLabOrderMapper = examLabOrderMapper;
        this.prescriptionMapper = prescriptionMapper;
        this.registrationMapper = registrationMapper;
        this.feeOrderMapper = feeOrderMapper;
        this.encounterContextMapper = encounterContextMapper;
        this.aiGatewayClientProvider = aiGatewayClientProvider;
    }

    public List<PatientListItemResponse> listPatients(String patientNo, String patientName, String visitStatus, String visitGroup) {
        LambdaQueryWrapper<Patient> patientQuery = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(patientNo)) {
            patientQuery.like(Patient::getPatientNo, patientNo.trim());
        }
        if (StringUtils.hasText(patientName)) {
            patientQuery.like(Patient::getPatientName, patientName.trim());
        }

        return patientMapper.selectList(patientQuery).stream().map(patient -> {
            OutpatientVisit visit = outpatientVisitMapper.selectOne(
                new LambdaQueryWrapper<OutpatientVisit>()
                    .eq(OutpatientVisit::getPatientId, patient.getPatientId())
                    .orderByDesc(OutpatientVisit::getCreatedAt)
                    .last("limit 1")
            );
            Registration registration = visit == null || visit.getRegistrationId() == null
                ? null
                : registrationMapper.selectById(visit.getRegistrationId());
            if (!matchesVisitFilter(visit, visitStatus, visitGroup)) {
                return null;
            }
            String resolvedStatus = visit != null ? visit.getStatus() : DomainStatuses.VisitStatus.WAITING;
            return PatientListItemResponse.builder()
                .patientId(patient.getPatientId())
                .visitId(visit != null ? visit.getVisitId() : null)
                .patientNo(patient.getPatientNo())
                .patientName(patient.getPatientName())
                .gender(patient.getGender())
                .idCard(patient.getIdCard())
                .age(calculateAge(patient.getBirthday()))
                .status(resolvedStatus)
                .visitStatus(resolvedStatus)
                .queueNo(visit != null ? visit.getQueueNo() : null)
                .registeredAt(registration != null ? registration.getRegisteredAt() : null)
                .build();
        }).filter(java.util.Objects::nonNull).toList();
    }

    public PatientContextResponse getPatientContext(Long patientId) {
        Patient patient = patientMapper.selectById(patientId);
        if (patient == null) {
            throw new BusinessException(404, "患者不存在");
        }
        OutpatientVisit visit = outpatientVisitMapper.selectOne(
            new LambdaQueryWrapper<OutpatientVisit>()
                .eq(OutpatientVisit::getPatientId, patientId)
                .orderByDesc(OutpatientVisit::getCreatedAt)
                .last("limit 1")
        );
        Registration registration = visit == null || visit.getRegistrationId() == null
            ? null
            : registrationMapper.selectById(visit.getRegistrationId());

        MedicalRecord medicalRecord = visit == null ? null : medicalRecordMapper.selectOne(
            new LambdaQueryWrapper<MedicalRecord>()
                .eq(MedicalRecord::getVisitId, visit.getVisitId())
                .orderByDesc(MedicalRecord::getRecordId)
                .last("limit 1")
        );

        EncounterContextDto encounterContext = loadEncounterContext(
            registration == null ? null : registration.getRegistrationId(),
            visit == null ? null : visit.getVisitId()
        );

        List<ExamLabSummaryResponse> allOrders = visit == null ? List.of() : examLabOrderMapper.selectList(
            new LambdaQueryWrapper<ExamLabOrder>().eq(ExamLabOrder::getVisitId, visit.getVisitId())
        ).stream().map(order -> ExamLabSummaryResponse.builder()
            .orderId(order.getOrderId())
            .orderNo(order.getOrderNo())
            .orderType(order.getOrderType())
            .purpose(order.getPurpose())
            .status(order.getStatus())
            .totalAmount(order.getTotalAmount())
            .build()).toList();

        List<ExamLabSummaryResponse> examOrders = allOrders.stream()
            .filter(order -> "检查".equals(order.getOrderType()))
            .toList();

        List<ExamLabSummaryResponse> labOrders = allOrders.stream()
            .filter(order -> "检验".equals(order.getOrderType()))
            .toList();

        List<PrescriptionSummaryResponse> prescriptions = visit == null ? List.of() : prescriptionMapper.selectList(
            new LambdaQueryWrapper<Prescription>().eq(Prescription::getVisitId, visit.getVisitId())
        ).stream().map(item -> PrescriptionSummaryResponse.builder()
            .prescriptionId(item.getPrescriptionId())
            .prescriptionNo(item.getPrescriptionNo())
            .diagnosis(item.getDiagnosis())
            .status(item.getStatus())
            .totalAmount(item.getTotalAmount())
            .build()).toList();

        List<FeeSummaryResponse> feeOrders = visit == null ? List.of() : feeOrderMapper.selectList(
            new LambdaQueryWrapper<FeeOrder>().eq(FeeOrder::getVisitId, visit.getVisitId())
        ).stream().map(order -> FeeSummaryResponse.builder()
            .feeOrderId(order.getFeeOrderId())
            .orderNo(order.getOrderNo())
            .visitId(order.getVisitId())
            .businessType(order.getBusinessType())
            .status(order.getStatus())
            .totalAmount(order.getTotalAmount())
            .createdAt(order.getCreatedAt())
            .build()).toList();

        return PatientContextResponse.builder()
            .patientId(patient.getPatientId())
            .patientNo(patient.getPatientNo())
            .patientName(patient.getPatientName())
            .gender(patient.getGender())
            .idCard(patient.getIdCard())
            .phone(patient.getPhone())
            .registration(registration == null ? null : RegistrationSummaryResponse.builder()
                .registrationId(registration.getRegistrationId())
                .registrationNo(registration.getRegistrationNo())
                .queueNo(registration.getQueueNo())
                .feeStatus(registration.getFeeStatus())
                .status(registration.getStatus())
                .registeredAt(registration.getRegisteredAt())
                .build())
            .visit(visit == null ? null : VisitSummaryResponse.builder()
                .visitId(visit.getVisitId())
                .visitNo(visit.getVisitNo())
                .queueNo(visit.getQueueNo())
                .visitStatus(visit.getStatus())
                .startedAt(visit.getStartedAt())
                .finishedAt(visit.getFinishedAt())
                .build())
            .medicalRecord(medicalRecord == null ? null : MedicalRecordResponse.builder()
                .recordId(medicalRecord.getRecordId())
                .chiefComplaint(medicalRecord.getChiefComplaint())
                .presentIllness(medicalRecord.getPresentIllness())
                .currentTreatment(medicalRecord.getCurrentTreatment())
                .pastHistory(medicalRecord.getPastHistory())
                .allergyHistory(medicalRecord.getAllergyHistory())
                .physicalExam(medicalRecord.getPhysicalExam())
                .auxiliaryExam(medicalRecord.getAuxiliaryExam())
                .diagnosis(medicalRecord.getDiagnosis())
                .treatmentAdvice(medicalRecord.getTreatmentAdvice())
                .doctorNote(medicalRecord.getDoctorNote())
                .finalDiagnosis(medicalRecord.getFinalDiagnosis())
                .finalOpinion(medicalRecord.getFinalOpinion())
                .status(medicalRecord.getStatus())
                .build())
            .encounterContext(encounterContext)
            .examOrders(examOrders)
            .labOrders(labOrders)
            .prescriptions(prescriptions)
            .feeOrders(feeOrders)
            .build();
    }

    @Transactional
    public Long saveMedicalRecord(MedicalRecordSaveRequest request) {
        OutpatientVisit visit = outpatientVisitMapper.selectById(request.getVisitId());
        if (visit == null) {
            throw new BusinessException(404, "就诊记录不存在");
        }

        MedicalRecord record;
        if (request.getRecordId() != null) {
            record = medicalRecordMapper.selectById(request.getRecordId());
            if (record == null) {
                throw new BusinessException(404, "病历记录不存在");
            }
        } else {
            // Prevent duplicate medical_record insertion for the same visitId
            record = medicalRecordMapper.selectOne(
                new LambdaQueryWrapper<MedicalRecord>()
                    .eq(MedicalRecord::getVisitId, request.getVisitId())
                    .orderByDesc(MedicalRecord::getRecordId)
                    .last("limit 1")
            );
            if (record == null) {
                record = new MedicalRecord();
            }
        }

        Long resolvedDoctorId = record.getDoctorId() != null
            ? record.getDoctorId()
            : (UserContextHolder.getDoctorId() != null ? UserContextHolder.getDoctorId() : visit.getDoctorId());

        record.setVisitId(request.getVisitId());
        record.setPatientId(request.getPatientId());
        record.setDoctorId(resolvedDoctorId);
        record.setChiefComplaint(request.getChiefComplaint());
        record.setPresentIllness(request.getPresentIllness());
        record.setCurrentTreatment(request.getCurrentTreatment());
        record.setPastHistory(request.getPastHistory());
        record.setAllergyHistory(request.getAllergyHistory());
        record.setPhysicalExam(request.getPhysicalExam());
        record.setAuxiliaryExam(request.getAuxiliaryExam());
        record.setDiagnosis(request.getDiagnosis());
        record.setTreatmentAdvice(request.getTreatmentAdvice());
        record.setDoctorNote(request.getDoctorNote());
        record.setStatus(normalizeMedicalRecordStatus(request.getStatus()));
        if (record.getInitialSavedAt() == null) {
            record.setInitialSavedAt(LocalDateTime.now());
        }

        if (record.getRecordId() == null) {
            medicalRecordMapper.insert(record);
        } else {
            medicalRecordMapper.updateById(record);
        }

        // Only advance WAITING -> IN_PROGRESS; never regress advanced clinical statuses back to IN_PROGRESS
        if (DomainStatuses.VisitStatus.WAITING.equals(visit.getStatus())) {
            visit.setStatus(DomainStatuses.VisitStatus.IN_PROGRESS);
            if (visit.getStartedAt() == null) {
                visit.setStartedAt(LocalDateTime.now());
            }
            outpatientVisitMapper.updateById(visit);
            syncRegistrationStatus(visit.getRegistrationId(), DomainStatuses.RegistrationStatus.IN_VISIT, false);
        }
        return record.getRecordId();
    }

    @Transactional
    public Long saveFinalDiagnosis(FinalDiagnosisSaveRequest request) {
        MedicalRecord record = medicalRecordMapper.selectById(request.getRecordId());
        if (record == null) {
            throw new BusinessException(404, "病历记录不存在");
        }
        OutpatientVisit visit = outpatientVisitMapper.selectById(request.getVisitId());
        if (visit == null) {
            throw new BusinessException(404, "就诊记录不存在");
        }

        LocalDateTime now = LocalDateTime.now();
        Long confirmedDoctorId = UserContextHolder.getDoctorId() != null
            ? UserContextHolder.getDoctorId()
            : (record.getDoctorId() != null ? record.getDoctorId() : visit.getDoctorId());

        record.setFinalDiagnosis(request.getFinalDiagnosis());
        record.setFinalOpinion(request.getFinalOpinion());
        record.setConfirmedDoctorId(confirmedDoctorId);
        record.setConfirmedAt(now);
        record.setCompletedAt(now);
        record.setStatus(DomainStatuses.MedicalRecordStatus.COMPLETED);
        medicalRecordMapper.updateById(record);

        boolean hasPendingFee = feeOrderMapper.selectCount(
            new LambdaQueryWrapper<FeeOrder>()
                .eq(FeeOrder::getVisitId, request.getVisitId())
                .eq(FeeOrder::getStatus, DomainStatuses.FeeStatus.WAITING_PAYMENT)
        ) > 0;
        boolean hasPendingPrescription = prescriptionMapper.selectCount(
            new LambdaQueryWrapper<Prescription>()
                .eq(Prescription::getVisitId, request.getVisitId())
                .in(Prescription::getStatus, List.of(
                    DomainStatuses.PrescriptionStatus.WAITING_PAYMENT,
                    DomainStatuses.PrescriptionStatus.WAITING_DISPENSE,
                    DomainStatuses.PrescriptionStatus.DISPENSING
                ))
        ) > 0;
        boolean hasPendingExamLab = examLabOrderMapper.selectCount(
            new LambdaQueryWrapper<ExamLabOrder>()
                .eq(ExamLabOrder::getVisitId, request.getVisitId())
                .in(ExamLabOrder::getStatus, List.of(
                    DomainStatuses.ExamOrderStatus.WAITING_PAYMENT,
                    DomainStatuses.ExamOrderStatus.WAITING_EXECUTION,
                    DomainStatuses.ExamOrderStatus.IN_PROGRESS
                ))
        ) > 0;

        boolean finishedAll = !(hasPendingFee || hasPendingPrescription || hasPendingExamLab);
        visit.setStatus(finishedAll ? DomainStatuses.VisitStatus.COMPLETED : DomainStatuses.VisitStatus.WAITING_DISPOSAL);
        visit.setFinishedAt(now);
        outpatientVisitMapper.updateById(visit);

        if (finishedAll) {
            syncRegistrationStatus(visit.getRegistrationId(), DomainStatuses.RegistrationStatus.COMPLETED, true);
        } else {
            syncRegistrationStatus(visit.getRegistrationId(), DomainStatuses.RegistrationStatus.IN_VISIT, false);
        }
        return record.getRecordId();
    }

    @Transactional
    public Long skipExam(SkipRequest request) {
        return appendDecisionNote(request, "检查");
    }

    @Transactional
    public Long skipLab(SkipRequest request) {
        return appendDecisionNote(request, "检验");
    }

    @Transactional
    public Long startEncounter(EncounterStartRequest request) {
        OutpatientVisit visit = outpatientVisitMapper.selectById(request.getVisitId());
        if (visit == null) {
            throw new BusinessException(404, "就诊记录不存在");
        }
        if (DomainStatuses.VisitStatus.WAITING.equals(visit.getStatus()) || !StringUtils.hasText(visit.getStatus())) {
            visit.setStatus(DomainStatuses.VisitStatus.IN_PROGRESS);
        }
        if (visit.getStartedAt() == null) {
            visit.setStartedAt(LocalDateTime.now());
        }
        outpatientVisitMapper.updateById(visit);
        syncRegistrationStatus(visit.getRegistrationId(), DomainStatuses.RegistrationStatus.IN_VISIT, false);

        MedicalRecord record = medicalRecordMapper.selectOne(
            new LambdaQueryWrapper<MedicalRecord>()
                .eq(MedicalRecord::getVisitId, visit.getVisitId())
                .orderByDesc(MedicalRecord::getRecordId)
                .last("limit 1")
        );
        if (record == null) {
            record = new MedicalRecord();
            record.setVisitId(visit.getVisitId());
            record.setPatientId(visit.getPatientId());
            record.setDoctorId(UserContextHolder.getDoctorId() != null ? UserContextHolder.getDoctorId() : visit.getDoctorId());
            record.setStatus(DomainStatuses.MedicalRecordStatus.DRAFT);
            medicalRecordMapper.insert(record);
        }
        return visit.getVisitId();
    }

    private Long appendDecisionNote(SkipRequest request, String type) {
        MedicalRecord record = medicalRecordMapper.selectById(request.getRecordId());
        if (record == null) {
            throw new BusinessException(404, "病历记录不存在");
        }
        OutpatientVisit visit = outpatientVisitMapper.selectById(request.getVisitId());
        if (visit == null) {
            throw new BusinessException(404, "就诊记录不存在");
        }
        String decisionLine = "【" + type + "决策】本次无需" + type + "。"
            + (StringUtils.hasText(request.getReason()) ? "原因：" + request.getReason() : "");
        String currentNote = StringUtils.hasText(record.getDoctorNote()) ? record.getDoctorNote() : "";
        if (!currentNote.contains(decisionLine)) {
            record.setDoctorNote(StringUtils.hasText(currentNote) ? currentNote + "\n" + decisionLine : decisionLine);
        }
        medicalRecordMapper.updateById(record);

        if (DomainStatuses.VisitStatus.IN_PROGRESS.equals(visit.getStatus())) {
            visit.setStatus(DomainStatuses.VisitStatus.WAITING_DIAGNOSIS);
            outpatientVisitMapper.updateById(visit);
        }
        return record.getRecordId();
    }

    private void syncRegistrationStatus(Long registrationId, String targetStatus, boolean allowFromInVisit) {
        if (registrationId == null) {
            return;
        }
        Registration registration = registrationMapper.selectById(registrationId);
        if (registration == null) {
            return;
        }
        String current = registration.getStatus();
        if (DomainStatuses.RegistrationStatus.CANCELLED.equals(current)
            || DomainStatuses.RegistrationStatus.COMPLETED.equals(current)) {
            return;
        }
        if (DomainStatuses.RegistrationStatus.WAITING_VISIT.equals(current)
            || (allowFromInVisit && DomainStatuses.RegistrationStatus.IN_VISIT.equals(current))) {
            registration.setStatus(targetStatus);
            registrationMapper.updateById(registration);
        }
    }

    private EncounterContextDto loadEncounterContext(Long registrationId, Long visitId) {
        if (registrationId == null && visitId == null) {
            return null;
        }
        AiGatewayClient client = aiGatewayClientProvider == null ? null : aiGatewayClientProvider.getIfAvailable();
        if (client != null) {
            try {
                R<EncounterContextDto> resp = client.getEncounterContext(registrationId, visitId);
                if (resp != null && resp.isSuccess() && resp.getData() != null) {
                    return resp.getData();
                }
            } catch (Exception ex) {
                log.debug("AiGatewayClient.getEncounterContext fallback to local DB [regId={}, visitId={}]: {}",
                    registrationId, visitId, ex.getMessage());
            }
        }
        return loadEncounterContextLocally(registrationId, visitId);
    }

    private EncounterContextDto loadEncounterContextLocally(Long registrationId, Long visitId) {
        try {
            EncounterContext entity = null;
            if (visitId != null) {
                entity = encounterContextMapper.selectOne(
                    new LambdaQueryWrapper<EncounterContext>()
                        .eq(EncounterContext::getVisitId, visitId)
                        .orderByDesc(EncounterContext::getUpdatedAt)
                        .last("limit 1")
                );
            }
            if (entity == null && registrationId != null) {
                entity = encounterContextMapper.selectOne(
                    new LambdaQueryWrapper<EncounterContext>()
                        .eq(EncounterContext::getRegistrationId, registrationId)
                        .orderByDesc(EncounterContext::getUpdatedAt)
                        .last("limit 1")
                );
            }
            if (entity == null) {
                return null;
            }
            return EncounterContextDto.builder()
                .contextId(entity.getContextId())
                .registrationId(entity.getRegistrationId())
                .visitId(entity.getVisitId())
                .patientId(entity.getPatientId())
                .preTriageSummary(entity.getPreTriageSummary())
                .uploadedMediaAnalysis(entity.getUploadedMediaAnalysis())
                .riskFlags(entity.getRiskFlags())
                .voiceTranscriptUrl(entity.getVoiceTranscriptUrl())
                .emrAiDraft(entity.getEmrAiDraft())
                .reportAiSummary(entity.getReportAiSummary())
                .prescriptionAuditSnapshot(entity.getPrescriptionAuditSnapshot())
                .postVisitPlan(entity.getPostVisitPlan())
                .updatedAt(entity.getUpdatedAt())
                .build();
        } catch (Exception ex) {
            log.debug("Local encounter_context lookup skipped: {}", ex.getMessage());
            return null;
        }
    }

    private Integer calculateAge(LocalDate birthday) {
        if (birthday == null) {
            return null;
        }
        return Period.between(birthday, LocalDate.now()).getYears();
    }

    private String normalizeMedicalRecordStatus(String status) {
        if (!StringUtils.hasText(status)) {
            return DomainStatuses.MedicalRecordStatus.DRAFT;
        }
        String normalized = status.trim();
        if (!ALLOWED_MEDICAL_RECORD_STATUSES.contains(normalized)) {
            throw new BusinessException(400, "病历状态非法，仅允许：初诊暂存、待补充、已完成、已作废");
        }
        return normalized;
    }

    private boolean matchesVisitFilter(OutpatientVisit visit, String visitStatus, String visitGroup) {
        String currentStatus = visit != null ? visit.getStatus() : null;
        if (StringUtils.hasText(visitStatus)) {
            return visitStatus.trim().equals(currentStatus);
        }
        if ("ACTIVE".equalsIgnoreCase(visitGroup)) {
            return currentStatus != null && ACTIVE_VISIT_STATUSES.contains(currentStatus);
        }
        return true;
    }
}
