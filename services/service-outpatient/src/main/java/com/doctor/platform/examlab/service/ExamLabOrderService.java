package com.doctor.platform.examlab.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudbrain.common.core.constants.DomainStatuses;
import com.cloudbrain.common.security.context.UserContextHolder;
import com.doctor.platform.examlab.dto.ExamLabOrderDetailResponse;
import com.doctor.platform.examlab.dto.ExamLabOrderItemDetailResponse;
import com.doctor.platform.examlab.dto.ExamLabOrderSaveRequest;
import com.doctor.platform.examlab.dto.ExamLabOrderSaveResult;
import com.doctor.platform.examlab.dto.ExamLabRequestForm;
import com.doctor.platform.examlab.dto.ExamLabRequestItem;
import com.doctor.platform.examlab.dto.FrontendExamLabRequest;
import com.doctor.platform.examlab.entity.ExamLabOrder;
import com.doctor.platform.examlab.entity.ExamLabOrderItem;
import com.doctor.platform.examlab.entity.MedicalItem;
import com.doctor.platform.examlab.mapper.ExamLabOrderItemMapper;
import com.doctor.platform.examlab.mapper.ExamLabOrderMapper;
import com.doctor.platform.examlab.mapper.MedicalItemMapper;
import com.doctor.platform.fee.dto.FeeOrderItemCommand;
import com.doctor.platform.fee.service.FeeOrderService;
import com.doctor.platform.infrastructure.exception.BusinessException;
import com.doctor.platform.modules.outpatient.entity.OutpatientVisit;
import com.doctor.platform.modules.outpatient.mapper.OutpatientVisitMapper;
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

@Service
public class ExamLabOrderService {

    private final ExamLabOrderMapper examLabOrderMapper;
    private final ExamLabOrderItemMapper examLabOrderItemMapper;
    private final MedicalItemMapper medicalItemMapper;
    private final FeeOrderService feeOrderService;
    private final OutpatientVisitMapper outpatientVisitMapper;

    public ExamLabOrderService(ExamLabOrderMapper examLabOrderMapper,
                               ExamLabOrderItemMapper examLabOrderItemMapper,
                               MedicalItemMapper medicalItemMapper,
                               FeeOrderService feeOrderService,
                               OutpatientVisitMapper outpatientVisitMapper) {
        this.examLabOrderMapper = examLabOrderMapper;
        this.examLabOrderItemMapper = examLabOrderItemMapper;
        this.medicalItemMapper = medicalItemMapper;
        this.feeOrderService = feeOrderService;
        this.outpatientVisitMapper = outpatientVisitMapper;
    }

    private Long resolveApplyDoctorId(OutpatientVisit visit) {
        Long doctorId = UserContextHolder.getDoctorId();
        if (doctorId != null) {
            return doctorId;
        }
        if (visit != null && visit.getDoctorId() != null) {
            return visit.getDoctorId();
        }
        throw new BusinessException(401, "缺少当前接诊医生身份信息");
    }

    private Long resolveDefaultExecuteDeptId(String orderType) {
        MedicalItem sampleItem = medicalItemMapper.selectOne(
            new LambdaQueryWrapper<MedicalItem>()
                .eq(StringUtils.hasText(orderType), MedicalItem::getItemType, orderType)
                .eq(MedicalItem::getStatus, 1)
                .isNotNull(MedicalItem::getDeptId)
                .orderByAsc(MedicalItem::getItemId)
                .last("limit 1")
        );
        if (sampleItem == null || sampleItem.getDeptId() == null) {
            throw new BusinessException(400, "未找到可用的执行科室配置");
        }
        return sampleItem.getDeptId();
    }

    @Transactional
    public Long saveOrder(ExamLabOrderSaveRequest request) {
        OutpatientVisit visit = outpatientVisitMapper.selectById(request.getVisitId());
        if (visit == null) {
            throw new BusinessException(404, "就诊记录不存在");
        }
        BigDecimal totalAmount = request.getTotalAmount() == null ? BigDecimal.ZERO : request.getTotalAmount();
        if (totalAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(400, "医嘱金额不能为负数");
        }
        Long executeDeptId = request.getExecuteDeptId() != null
            ? request.getExecuteDeptId()
            : resolveDefaultExecuteDeptId(request.getOrderType());

        ExamLabOrder order = new ExamLabOrder();
        order.setOrderNo("EXL-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        order.setVisitId(request.getVisitId());
        order.setRecordId(request.getRecordId());
        order.setPatientId(request.getPatientId());
        order.setApplyDoctorId(resolveApplyDoctorId(visit));
        order.setExecuteDeptId(executeDeptId);
        order.setOrderType(request.getOrderType());
        order.setClinicalDiagnosis(request.getClinicalDiagnosis());
        order.setPurpose(request.getPurpose());
        order.setTotalAmount(totalAmount);
        order.setFeeStatus(DomainStatuses.FeeStatus.WAITING_PAYMENT);
        order.setStatus(DomainStatuses.ExamOrderStatus.WAITING_PAYMENT);
        order.setAppliedAt(LocalDateTime.now());
        examLabOrderMapper.insert(order);
        return order.getOrderId();
    }

    @Transactional
    public ExamLabOrderSaveResult saveFrontendRequest(FrontendExamLabRequest request, String orderType) {
        List<ExamLabRequestItem> items = "检查".equals(orderType) ? request.getExamItems() : request.getLabItems();
        if (items == null || items.isEmpty()) {
            throw new BusinessException(400, "请至少选择一个" + orderType + "项目");
        }

        OutpatientVisit visit = outpatientVisitMapper.selectById(request.getVisitId());
        if (visit == null) {
            throw new BusinessException(404, "就诊记录不存在");
        }
        Long applyDoctorId = resolveApplyDoctorId(visit);

        // Validate every item against authoritative medical_item table and group by execute dept_id
        Map<Long, List<ValidatedMedicalItem>> groupedByDept = new LinkedHashMap<>();
        for (ExamLabRequestItem requestItem : items) {
            Long itemId = resolveItemId(requestItem);
            if (itemId == null) {
                throw new BusinessException(400, "检查/检验项目 ID 不能为空");
            }
            BigDecimal quantity = validateQuantity(requestItem.getQuantity());
            MedicalItem dbItem = medicalItemMapper.selectById(itemId);
            if (dbItem == null) {
                throw new BusinessException(404, "检查/检验项目不存在: " + itemId);
            }
            if (!Integer.valueOf(1).equals(dbItem.getStatus())) {
                throw new BusinessException(400, "项目已停用，无法开立: " + dbItem.getItemName());
            }
            if (StringUtils.hasText(dbItem.getItemType()) && !orderType.equals(dbItem.getItemType())) {
                throw new BusinessException(400, "项目类型不匹配，无法作为" + orderType + "项目开立: " + dbItem.getItemName());
            }
            if (dbItem.getPrice() == null || dbItem.getPrice().compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException(400, "项目单价配置异常: " + dbItem.getItemName());
            }
            if (dbItem.getDeptId() == null) {
                throw new BusinessException(400, "项目未配置执行科室: " + dbItem.getItemName());
            }
            BigDecimal amount = dbItem.getPrice().multiply(quantity);
            groupedByDept
                .computeIfAbsent(dbItem.getDeptId(), k -> new ArrayList<>())
                .add(new ValidatedMedicalItem(dbItem, quantity, amount));
        }

        ExamLabRequestForm form = request.getForm() == null ? new ExamLabRequestForm() : request.getForm();
        List<Long> orderIds = new ArrayList<>();
        List<Long> feeOrderIds = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();

        for (Map.Entry<Long, List<ValidatedMedicalItem>> entry : groupedByDept.entrySet()) {
            Long executeDeptId = entry.getKey();
            List<ValidatedMedicalItem> deptItems = entry.getValue();
            BigDecimal orderTotal = deptItems.stream()
                .map(ValidatedMedicalItem::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

            ExamLabOrder order = new ExamLabOrder();
            order.setOrderNo("EXL-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
            order.setVisitId(request.getVisitId());
            order.setRecordId(request.getRecordId());
            order.setPatientId(request.getPatientId());
            order.setApplyDoctorId(applyDoctorId);
            order.setExecuteDeptId(executeDeptId);
            order.setOrderType(orderType);
            order.setClinicalDiagnosis(null);
            order.setPurpose(resolvePurpose(form));
            order.setExamSite(form.getSite());
            order.setSpecimenType(form.getSpecimen());
            order.setRemark(form.getNotes());
            order.setPriority(form.getPriority());
            order.setCollectionWay(form.getCollectionWay());
            order.setTotalAmount(orderTotal);
            order.setFeeStatus(DomainStatuses.FeeStatus.WAITING_PAYMENT);
            order.setStatus(DomainStatuses.ExamOrderStatus.WAITING_PAYMENT);
            order.setAppliedAt(now);
            examLabOrderMapper.insert(order);

            List<FeeOrderItemCommand> feeCommands = new ArrayList<>();
            for (ValidatedMedicalItem validated : deptItems) {
                MedicalItem dbItem = validated.item();
                ExamLabOrderItem orderItem = new ExamLabOrderItem();
                orderItem.setOrderId(order.getOrderId());
                orderItem.setItemId(dbItem.getItemId());
                orderItem.setItemName(dbItem.getItemName());
                orderItem.setItemType(orderType);
                orderItem.setUnitPrice(dbItem.getPrice());
                orderItem.setQuantity(validated.quantity());
                orderItem.setAmount(validated.amount());
                orderItem.setStatus(DomainStatuses.ExamOrderStatus.WAITING_PAYMENT);
                orderItem.setCreatedAt(now);
                examLabOrderItemMapper.insert(orderItem);

                feeCommands.add(FeeOrderItemCommand.builder()
                    .itemType(orderType)
                    .itemId(dbItem.getItemId())
                    .itemCode(dbItem.getItemCode())
                    .itemName(dbItem.getItemName())
                    .itemSpec(dbItem.getUnit())
                    .unitPrice(dbItem.getPrice())
                    .quantity(validated.quantity())
                    .build());
            }

            Long feeOrderId = feeOrderService.createPendingFeeOrder(
                request.getPatientId(),
                request.getVisitId(),
                DomainStatuses.FeeBusinessType.EXAM_LAB_ORDER,
                order.getOrderId(),
                feeCommands
            );
            orderIds.add(order.getOrderId());
            feeOrderIds.add(feeOrderId);
        }

        if (!DomainStatuses.VisitStatus.COMPLETED.equals(visit.getStatus())) {
            visit.setStatus(DomainStatuses.VisitStatus.WAITING_EXAM_LAB);
            outpatientVisitMapper.updateById(visit);
        }

        return ExamLabOrderSaveResult.builder()
            .orderId(orderIds.get(0))
            .feeOrderId(feeOrderIds.get(0))
            .orderIds(orderIds)
            .feeOrderIds(feeOrderIds)
            .build();
    }

    private String resolvePurpose(ExamLabRequestForm form) {
        if (StringUtils.hasText(form.getPurpose())) {
            return form.getPurpose();
        }
        if (StringUtils.hasText(form.getNotes())) {
            return form.getNotes();
        }
        return null;
    }

    private Long resolveItemId(ExamLabRequestItem item) {
        return item.getItemId() != null ? item.getItemId() : item.getId();
    }

    private BigDecimal validateQuantity(BigDecimal quantity) {
        if (quantity == null) {
            return BigDecimal.ONE;
        }
        if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(400, "检查/检验项目数量必须大于 0");
        }
        return quantity;
    }

    public List<ExamLabOrderDetailResponse> listOrdersByVisit(Long visitId, String orderType) {
        LambdaQueryWrapper<ExamLabOrder> query = new LambdaQueryWrapper<ExamLabOrder>()
            .eq(ExamLabOrder::getVisitId, visitId)
            .orderByDesc(ExamLabOrder::getAppliedAt)
            .orderByDesc(ExamLabOrder::getOrderId);

        if (StringUtils.hasText(orderType)) {
            query.eq(ExamLabOrder::getOrderType, orderType.trim());
        }

        return examLabOrderMapper.selectList(query).stream()
            .map(order -> ExamLabOrderDetailResponse.builder()
                .orderId(order.getOrderId())
                .orderNo(order.getOrderNo())
                .visitId(order.getVisitId())
                .orderType(order.getOrderType())
                .purpose(order.getPurpose())
                .examSite(order.getExamSite())
                .specimenType(order.getSpecimenType())
                .remark(order.getRemark())
                .priority(order.getPriority())
                .collectionWay(order.getCollectionWay())
                .status(order.getStatus())
                .feeStatus(order.getFeeStatus())
                .totalAmount(order.getTotalAmount())
                .appliedAt(order.getAppliedAt())
                .items(examLabOrderItemMapper.selectList(
                    new LambdaQueryWrapper<ExamLabOrderItem>()
                        .eq(ExamLabOrderItem::getOrderId, order.getOrderId())
                        .orderByAsc(ExamLabOrderItem::getOrderItemId)
                ).stream().map(item -> ExamLabOrderItemDetailResponse.builder()
                    .orderItemId(item.getOrderItemId())
                    .itemId(item.getItemId())
                    .itemName(item.getItemName())
                    .itemType(item.getItemType())
                    .unitPrice(item.getUnitPrice())
                    .quantity(item.getQuantity())
                    .amount(item.getAmount())
                    .status(item.getStatus())
                    .resultSummary(item.getResultSummary())
                    .build()).toList())
                .build())
            .toList();
    }

    private record ValidatedMedicalItem(MedicalItem item, BigDecimal quantity, BigDecimal amount) {
    }
}
