package com.doctor.platform.prescription.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudbrain.common.api.client.AiGatewayClient;
import com.cloudbrain.common.api.dto.PrescriptionAuditRequestDto;
import com.cloudbrain.common.api.dto.PrescriptionAuditResultDto;
import com.cloudbrain.common.core.api.R;
import com.cloudbrain.common.core.constants.DomainStatuses;
import com.cloudbrain.common.security.context.UserContextHolder;
import com.doctor.platform.fee.dto.FeeOrderItemCommand;
import com.doctor.platform.fee.service.FeeOrderService;
import com.doctor.platform.infrastructure.exception.BusinessException;
import com.doctor.platform.modules.outpatient.entity.MedicalRecord;
import com.doctor.platform.modules.outpatient.entity.OutpatientVisit;
import com.doctor.platform.modules.outpatient.entity.Patient;
import com.doctor.platform.modules.outpatient.mapper.MedicalRecordMapper;
import com.doctor.platform.modules.outpatient.mapper.OutpatientVisitMapper;
import com.doctor.platform.modules.outpatient.mapper.PatientMapper;
import com.doctor.platform.pharmacy.entity.Drug;
import com.doctor.platform.pharmacy.mapper.DrugMapper;
import com.doctor.platform.prescription.dto.PrescriptionDetailResponse;
import com.doctor.platform.prescription.dto.PrescriptionItemRequest;
import com.doctor.platform.prescription.dto.PrescriptionItemResponse;
import com.doctor.platform.prescription.dto.PrescriptionSaveRequest;
import com.doctor.platform.prescription.dto.PrescriptionSaveResult;
import com.doctor.platform.prescription.entity.Prescription;
import com.doctor.platform.prescription.entity.PrescriptionItem;
import com.doctor.platform.prescription.mapper.PrescriptionItemMapper;
import com.doctor.platform.prescription.mapper.PrescriptionMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
public class PrescriptionService {

    private final PrescriptionMapper prescriptionMapper;
    private final PrescriptionItemMapper prescriptionItemMapper;
    private final DrugMapper drugMapper;
    private final FeeOrderService feeOrderService;
    private final OutpatientVisitMapper outpatientVisitMapper;
    private final PatientMapper patientMapper;
    private final MedicalRecordMapper medicalRecordMapper;
    private final ObjectProvider<AiGatewayClient> aiGatewayClientProvider;

    public PrescriptionService(PrescriptionMapper prescriptionMapper,
                               PrescriptionItemMapper prescriptionItemMapper,
                               DrugMapper drugMapper,
                               FeeOrderService feeOrderService,
                               OutpatientVisitMapper outpatientVisitMapper,
                               PatientMapper patientMapper,
                               MedicalRecordMapper medicalRecordMapper,
                               ObjectProvider<AiGatewayClient> aiGatewayClientProvider) {
        this.prescriptionMapper = prescriptionMapper;
        this.prescriptionItemMapper = prescriptionItemMapper;
        this.drugMapper = drugMapper;
        this.feeOrderService = feeOrderService;
        this.outpatientVisitMapper = outpatientVisitMapper;
        this.patientMapper = patientMapper;
        this.medicalRecordMapper = medicalRecordMapper;
        this.aiGatewayClientProvider = aiGatewayClientProvider;
    }

    @Transactional
    public PrescriptionSaveResult savePrescription(PrescriptionSaveRequest request) {
        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new BusinessException(400, "请至少选择一个药品");
        }

        OutpatientVisit visit = outpatientVisitMapper.selectById(request.getVisitId());
        if (visit == null) {
            throw new BusinessException(404, "就诊记录不存在");
        }
        Long doctorId = resolveDoctorId(visit);

        // 1. Validate all items against authoritative drug catalog & aggregate quantities per drugId
        List<ValidatedDrugItem> validatedItems = new ArrayList<>();
        Map<Long, BigDecimal> totalQtyByDrugId = new LinkedHashMap<>();
        Map<Long, Drug> drugsById = new LinkedHashMap<>();

        for (PrescriptionItemRequest requestItem : request.getItems()) {
            Long drugId = requestItem.getDrugId();
            if (drugId == null) {
                throw new BusinessException(400, "药品 ID 不能为空");
            }
            BigDecimal quantity = validateQuantity(requestItem);
            if (requestItem.getDays() != null && requestItem.getDays() <= 0) {
                throw new BusinessException(400, "用药天数必须大于 0");
            }

            Drug drug = drugsById.computeIfAbsent(drugId, id -> {
                Drug found = drugMapper.selectById(id);
                if (found == null) {
                    throw new BusinessException(404, "药品不存在: " + id);
                }
                return found;
            });
            if (!Integer.valueOf(1).equals(drug.getStatus())) {
                throw new BusinessException(400, "药品已停用，无法开立: " + drug.getDrugName());
            }
            if (drug.getSalePrice() == null || drug.getSalePrice().compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException(400, "药品零售价配置异常: " + drug.getDrugName());
            }

            totalQtyByDrugId.merge(drugId, quantity, BigDecimal::add);
            BigDecimal amount = drug.getSalePrice().multiply(quantity);
            validatedItems.add(new ValidatedDrugItem(drug, requestItem, quantity, amount));
        }

        // 2. Verify stock availability on aggregated requested quantity
        for (Map.Entry<Long, BigDecimal> entry : totalQtyByDrugId.entrySet()) {
            Drug drug = drugsById.get(entry.getKey());
            BigDecimal stock = drug.getStockQuantity() == null ? BigDecimal.ZERO : drug.getStockQuantity();
            if (stock.compareTo(entry.getValue()) < 0) {
                throw new BusinessException(409, "药品库存不足，无法开立: " + drug.getDrugName()
                    + "（当前库存 " + stock.stripTrailingZeros().toPlainString()
                    + "，申请 " + entry.getValue().stripTrailingZeros().toPlainString() + "）");
            }
        }

        // 3. Invoke Smart Prescription Audit via AiGatewayClient
        AuditDecision auditDecision = evaluatePrescriptionAudit(request, validatedItems, doctorId);

        // 4. Compute authoritative total amount consistently for prescription & fee order
        BigDecimal totalAmount = validatedItems.stream()
            .map(ValidatedDrugItem::amount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        LocalDateTime now = LocalDateTime.now();
        Prescription prescription = new Prescription();
        prescription.setPrescriptionNo("PRE-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        prescription.setVisitId(request.getVisitId());
        prescription.setRecordId(request.getRecordId());
        prescription.setPatientId(request.getPatientId());
        prescription.setDoctorId(doctorId);
        prescription.setDiagnosis(request.getDiagnosis());
        prescription.setUsageNote(request.getUsageNote());
        prescription.setTotalAmount(totalAmount);
        prescription.setFeeStatus(DomainStatuses.FeeStatus.WAITING_PAYMENT);
        prescription.setAuditStatus(auditDecision.auditStatus());
        prescription.setAuditNote(truncate(auditDecision.auditNote(), 255));
        prescription.setAuditDoctorId(auditDecision.auditDoctorId());
        prescription.setAuditedAt(auditDecision.auditedAt());
        prescription.setStatus(DomainStatuses.PrescriptionStatus.WAITING_PAYMENT);
        prescriptionMapper.insert(prescription);

        List<FeeOrderItemCommand> feeCommands = new ArrayList<>();
        for (ValidatedDrugItem validated : validatedItems) {
            Drug drug = validated.drug();
            PrescriptionItemRequest reqItem = validated.requestItem();
            PrescriptionItem item = new PrescriptionItem();
            item.setPrescriptionId(prescription.getPrescriptionId());
            item.setDrugId(drug.getDrugId());
            item.setDrugName(drug.getDrugName());
            item.setSpecification(drug.getSpecification());
            item.setUnitPrice(drug.getSalePrice());
            item.setQuantity(validated.quantity());
            item.setAmount(validated.amount());
            item.setDosage(reqItem.getDosage());
            item.setFrequency(reqItem.getFrequency());
            item.setUsageMethod(resolveUsageMethod(reqItem));
            item.setDays(reqItem.getDays());
            item.setStatus(DomainStatuses.PrescriptionStatus.WAITING_DISPENSE);
            item.setCreatedAt(now);
            prescriptionItemMapper.insert(item);

            feeCommands.add(FeeOrderItemCommand.builder()
                .itemType("药品")
                .itemId(drug.getDrugId())
                .itemCode(drug.getDrugCode())
                .itemName(drug.getDrugName())
                .itemSpec(drug.getSpecification())
                .unitPrice(drug.getSalePrice())
                .quantity(validated.quantity())
                .build());
        }

        Long feeOrderId = feeOrderService.createPendingFeeOrder(
            request.getPatientId(),
            request.getVisitId(),
            DomainStatuses.FeeBusinessType.PRESCRIPTION,
            prescription.getPrescriptionId(),
            feeCommands
        );

        if (!DomainStatuses.VisitStatus.COMPLETED.equals(visit.getStatus())) {
            visit.setStatus(DomainStatuses.VisitStatus.WAITING_DISPOSAL);
            outpatientVisitMapper.updateById(visit);
        }

        return PrescriptionSaveResult.builder()
            .prescriptionId(prescription.getPrescriptionId())
            .feeOrderId(feeOrderId)
            .auditStatus(prescription.getAuditStatus())
            .auditNote(prescription.getAuditNote())
            .build();
    }

    public List<PrescriptionDetailResponse> listPrescriptionsByVisit(Long visitId) {
        if (visitId == null) {
            throw new BusinessException(400, "visitId 不能为空");
        }
        List<Prescription> prescriptions = prescriptionMapper.selectList(
            new LambdaQueryWrapper<Prescription>()
                .eq(Prescription::getVisitId, visitId)
                .orderByDesc(Prescription::getCreatedAt)
                .orderByDesc(Prescription::getPrescriptionId)
        );
        return prescriptions.stream()
            .map(prescription -> {
                List<PrescriptionItemResponse> items = prescriptionItemMapper.selectList(
                    new LambdaQueryWrapper<PrescriptionItem>()
                        .eq(PrescriptionItem::getPrescriptionId, prescription.getPrescriptionId())
                        .orderByAsc(PrescriptionItem::getPrescriptionItemId)
                ).stream().map(item -> PrescriptionItemResponse.builder()
                    .prescriptionItemId(item.getPrescriptionItemId())
                    .drugId(item.getDrugId())
                    .drugName(item.getDrugName())
                    .specification(item.getSpecification())
                    .unitPrice(item.getUnitPrice())
                    .quantity(item.getQuantity())
                    .amount(item.getAmount())
                    .dosage(item.getDosage())
                    .frequency(item.getFrequency())
                    .usageMethod(item.getUsageMethod())
                    .days(item.getDays())
                    .status(item.getStatus())
                    .build()).toList();

                return PrescriptionDetailResponse.builder()
                    .prescriptionId(prescription.getPrescriptionId())
                    .prescriptionNo(prescription.getPrescriptionNo())
                    .visitId(prescription.getVisitId())
                    .recordId(prescription.getRecordId())
                    .patientId(prescription.getPatientId())
                    .doctorId(prescription.getDoctorId())
                    .totalAmount(prescription.getTotalAmount())
                    .feeStatus(prescription.getFeeStatus())
                    .auditStatus(prescription.getAuditStatus())
                    .auditNote(prescription.getAuditNote())
                    .status(prescription.getStatus())
                    .diagnosis(prescription.getDiagnosis())
                    .usageNote(prescription.getUsageNote())
                    .auditedAt(prescription.getAuditedAt())
                    .createdAt(prescription.getCreatedAt())
                    .items(items)
                    .build();
            })
            .toList();
    }

    private AuditDecision evaluatePrescriptionAudit(PrescriptionSaveRequest request,
                                                    List<ValidatedDrugItem> validatedItems,
                                                    Long doctorId) {
        AiGatewayClient client = aiGatewayClientProvider == null ? null : aiGatewayClientProvider.getIfAvailable();
        if (client == null) {
            return new AuditDecision(DomainStatuses.AuditStatus.PENDING, "AI 审方服务未接入，已转待审核", null, null);
        }

        Patient patient = request.getPatientId() == null ? null : patientMapper.selectById(request.getPatientId());
        MedicalRecord record = resolveMedicalRecord(request);
        String allergyHistory = mergeNonBlank(
            record == null ? null : record.getAllergyHistory(),
            patient == null ? null : patient.getAllergyHistory()
        );
        String pastHistory = mergeNonBlank(
            record == null ? null : record.getPastHistory(),
            patient == null ? null : patient.getPastHistory()
        );
        String diagnosis = StringUtils.hasText(request.getDiagnosis())
            ? request.getDiagnosis()
            : (record != null && StringUtils.hasText(record.getFinalDiagnosis())
                ? record.getFinalDiagnosis()
                : (record == null ? null : record.getDiagnosis()));

        List<PrescriptionAuditRequestDto.PrescriptionDrugItemDto> auditItems = validatedItems.stream()
            .map(v -> PrescriptionAuditRequestDto.PrescriptionDrugItemDto.builder()
                .drugId(v.drug().getDrugId())
                .drugCode(v.drug().getDrugCode())
                .drugName(v.drug().getDrugName())
                .dosage(v.requestItem().getDosage())
                .frequency(v.requestItem().getFrequency())
                .days(v.requestItem().getDays())
                .quantity(v.quantity().intValue())
                .build())
            .toList();

        PrescriptionAuditRequestDto auditRequest = PrescriptionAuditRequestDto.builder()
            .patientId(request.getPatientId())
            .visitId(request.getVisitId())
            .diagnosis(diagnosis)
            .allergyHistory(allergyHistory)
            .pastHistory(pastHistory)
            .items(auditItems)
            .build();

        try {
            R<PrescriptionAuditResultDto> response = client.auditPrescription(auditRequest);
            if (response == null || !response.isSuccess() || response.getData() == null) {
                log.warn("Smart prescription audit returned empty/unsuccessful response for visitId={}", request.getVisitId());
                return new AuditDecision(DomainStatuses.AuditStatus.PENDING, "AI 审方返回异常，已转药师待审核", null, null);
            }
            PrescriptionAuditResultDto result = response.getData();
            String riskLevel = result.getRiskLevel() == null ? "" : result.getRiskLevel().trim().toUpperCase();
            if (result.isBlocked() || "BLOCK".equals(riskLevel)) {
                String issueDetail = formatIssues(result.getIssues(), result.getSummary());
                throw new BusinessException(409, "智慧审方拦截高危处方：" + issueDetail);
            }
            if ("WARN".equals(riskLevel)) {
                String overrideReason = resolveOverrideReason(request);
                if (!StringUtils.hasText(overrideReason)) {
                    String warnDetail = formatIssues(result.getIssues(), result.getSummary());
                    throw new BusinessException(400, "处方存在警示级用药风险，请填写临床强制放行理由：" + warnDetail);
                }
                return new AuditDecision(
                    DomainStatuses.AuditStatus.APPROVED,
                    "[临床强制放行] " + overrideReason,
                    doctorId,
                    LocalDateTime.now()
                );
            }
            String passNote = StringUtils.hasText(request.getAuditNote())
                ? request.getAuditNote().trim()
                : (StringUtils.hasText(result.getSummary()) ? result.getSummary() : "智慧审方通过");
            return new AuditDecision(DomainStatuses.AuditStatus.APPROVED, passNote, doctorId, LocalDateTime.now());
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("Smart prescription audit service unreachable for visitId={}: {}", request.getVisitId(), ex.getMessage());
            return new AuditDecision(DomainStatuses.AuditStatus.PENDING, "AI 审方服务暂不可用，已转药师待审核", null, null);
        }
    }

    private MedicalRecord resolveMedicalRecord(PrescriptionSaveRequest request) {
        if (request.getRecordId() != null) {
            return medicalRecordMapper.selectById(request.getRecordId());
        }
        if (request.getVisitId() != null) {
            return medicalRecordMapper.selectOne(
                new LambdaQueryWrapper<MedicalRecord>()
                    .eq(MedicalRecord::getVisitId, request.getVisitId())
                    .orderByDesc(MedicalRecord::getRecordId)
                    .last("limit 1")
            );
        }
        return null;
    }

    private String resolveOverrideReason(PrescriptionSaveRequest request) {
        if (StringUtils.hasText(request.getOverrideReason())) {
            return request.getOverrideReason().trim();
        }
        if (StringUtils.hasText(request.getAuditNote())) {
            return request.getAuditNote().trim();
        }
        return null;
    }

    private String formatIssues(List<PrescriptionAuditResultDto.AuditIssue> issues, String fallbackSummary) {
        if (issues != null && !issues.isEmpty()) {
            return issues.stream()
                .map(issue -> (StringUtils.hasText(issue.getDrugName()) ? issue.getDrugName() + "：" : "") + issue.getDetail())
                .collect(Collectors.joining("；"));
        }
        return StringUtils.hasText(fallbackSummary) ? fallbackSummary : "存在用药风险冲突";
    }

    private String mergeNonBlank(String primary, String secondary) {
        boolean hasPrimary = StringUtils.hasText(primary);
        boolean hasSecondary = StringUtils.hasText(secondary);
        if (hasPrimary && hasSecondary && !primary.trim().equals(secondary.trim())) {
            return primary.trim() + "；" + secondary.trim();
        }
        return hasPrimary ? primary.trim() : (hasSecondary ? secondary.trim() : "");
    }

    private Long resolveDoctorId(OutpatientVisit visit) {
        Long doctorId = UserContextHolder.getDoctorId();
        if (doctorId != null) {
            return doctorId;
        }
        if (visit != null && visit.getDoctorId() != null) {
            return visit.getDoctorId();
        }
        throw new BusinessException(401, "缺少当前接诊医生身份信息");
    }

    private BigDecimal validateQuantity(PrescriptionItemRequest item) {
        if (item.getQuantity() != null) {
            if (item.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException(400, "药品数量必须大于 0");
            }
            return item.getQuantity();
        }
        if (item.getCount() != null) {
            if (item.getCount() <= 0) {
                throw new BusinessException(400, "药品数量必须大于 0");
            }
            return BigDecimal.valueOf(item.getCount());
        }
        throw new BusinessException(400, "药品数量不能为空");
    }

    private String resolveUsageMethod(PrescriptionItemRequest item) {
        return StringUtils.hasText(item.getUsageMethod()) ? item.getUsageMethod() : item.getUsage();
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    private record ValidatedDrugItem(Drug drug, PrescriptionItemRequest requestItem, BigDecimal quantity, BigDecimal amount) {
    }

    private record AuditDecision(String auditStatus, String auditNote, Long auditDoctorId, LocalDateTime auditedAt) {
    }
}
