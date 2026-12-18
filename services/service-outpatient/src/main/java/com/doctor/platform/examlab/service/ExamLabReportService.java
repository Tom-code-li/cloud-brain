package com.doctor.platform.examlab.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudbrain.common.core.constants.DomainStatuses;
import com.doctor.platform.examlab.dto.ExamLabReportResponse;
import com.doctor.platform.examlab.dto.ExamResultFeatureResponse;
import com.doctor.platform.examlab.dto.LabResultItemResponse;
import com.doctor.platform.examlab.dto.ReportReviewRequest;
import com.doctor.platform.examlab.entity.ExamLabOrder;
import com.doctor.platform.examlab.entity.ExamLabOrderItem;
import com.doctor.platform.examlab.entity.ExamLabReport;
import com.doctor.platform.examlab.entity.ExamResultFeature;
import com.doctor.platform.examlab.entity.LabResultItem;
import com.doctor.platform.examlab.mapper.ExamLabOrderItemMapper;
import com.doctor.platform.examlab.mapper.ExamLabOrderMapper;
import com.doctor.platform.examlab.mapper.ExamLabReportMapper;
import com.doctor.platform.examlab.mapper.ExamResultFeatureMapper;
import com.doctor.platform.examlab.mapper.LabResultItemMapper;
import com.doctor.platform.infrastructure.exception.BusinessException;
import com.doctor.platform.modules.outpatient.entity.OutpatientVisit;
import com.doctor.platform.modules.outpatient.mapper.OutpatientVisitMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ExamLabReportService {

    private final ExamLabReportMapper examLabReportMapper;
    private final ExamLabOrderMapper examLabOrderMapper;
    private final ExamLabOrderItemMapper examLabOrderItemMapper;
    private final ExamResultFeatureMapper examResultFeatureMapper;
    private final LabResultItemMapper labResultItemMapper;
    private final OutpatientVisitMapper outpatientVisitMapper;

    public ExamLabReportService(ExamLabReportMapper examLabReportMapper,
                                ExamLabOrderMapper examLabOrderMapper,
                                ExamLabOrderItemMapper examLabOrderItemMapper,
                                ExamResultFeatureMapper examResultFeatureMapper,
                                LabResultItemMapper labResultItemMapper,
                                OutpatientVisitMapper outpatientVisitMapper) {
        this.examLabReportMapper = examLabReportMapper;
        this.examLabOrderMapper = examLabOrderMapper;
        this.examLabOrderItemMapper = examLabOrderItemMapper;
        this.examResultFeatureMapper = examResultFeatureMapper;
        this.labResultItemMapper = labResultItemMapper;
        this.outpatientVisitMapper = outpatientVisitMapper;
    }

    public List<ExamLabReportResponse> listReports(Long patientId, Long visitId, Long orderId) {
        LambdaQueryWrapper<ExamLabReport> query = new LambdaQueryWrapper<ExamLabReport>()
            .ne(ExamLabReport::getStatus, DomainStatuses.ExamReportStatus.DRAFT)
            .orderByDesc(ExamLabReport::getPublishedAt)
            .orderByDesc(ExamLabReport::getCreatedAt);

        if (patientId != null) {
            query.eq(ExamLabReport::getPatientId, patientId);
        }

        // Filter by visitId via exam_lab_order BEFORE applying LIMIT so reports are never truncated out
        if (visitId != null) {
            LambdaQueryWrapper<ExamLabOrder> orderQuery = new LambdaQueryWrapper<ExamLabOrder>()
                .eq(ExamLabOrder::getVisitId, visitId);
            if (orderId != null) {
                orderQuery.eq(ExamLabOrder::getOrderId, orderId);
            }
            List<Long> visitOrderIds = examLabOrderMapper.selectList(orderQuery).stream()
                .map(ExamLabOrder::getOrderId)
                .toList();
            if (visitOrderIds.isEmpty()) {
                return List.of();
            }
            query.in(ExamLabReport::getOrderId, visitOrderIds);
        } else if (orderId != null) {
            query.eq(ExamLabReport::getOrderId, orderId);
        }

        query.last("limit 50");
        return examLabReportMapper.selectList(query).stream()
            .map(this::toResponse)
            .toList();
    }

    private ExamLabReportResponse toResponse(ExamLabReport report) {
        ExamLabOrder order = report.getOrderId() == null ? null : examLabOrderMapper.selectById(report.getOrderId());
        ExamLabOrderItem item = report.getOrderItemId() == null ? null : examLabOrderItemMapper.selectById(report.getOrderItemId());
        List<ExamResultFeatureResponse> examFeatures = loadExamFeatures(report.getReportId(), report.getOrderItemId());
        List<LabResultItemResponse> labResultItems = loadLabResultItems(report.getReportId(), report.getOrderItemId());

        return ExamLabReportResponse.builder()
            .reportId(report.getReportId())
            .orderId(report.getOrderId())
            .orderItemId(report.getOrderItemId())
            .orderNo(order == null ? null : order.getOrderNo())
            .orderType(order == null ? null : order.getOrderType())
            .itemName(item == null ? null : item.getItemName())
            .itemType(item == null ? null : item.getItemType())
            .resultSummary(item == null ? null : item.getResultSummary())
            .reportNo(report.getReportNo())
            .reportType(report.getReportType())
            .findings(report.getFindings())
            .conclusion(report.getConclusion())
            .aiDraft(report.getAiDraft())
            .doctorReview(report.getDoctorReview())
            .status(report.getStatus())
            .publishedAt(report.getPublishedAt())
            .examFeatures(examFeatures)
            .labResultItems(labResultItems)
            .build();
    }

    private List<ExamResultFeatureResponse> loadExamFeatures(Long reportId, Long orderItemId) {
        return examResultFeatureMapper.selectList(
            new LambdaQueryWrapper<ExamResultFeature>()
                .eq(reportId != null, ExamResultFeature::getReportId, reportId)
                .eq(orderItemId != null, ExamResultFeature::getOrderItemId, orderItemId)
                .orderByAsc(ExamResultFeature::getSortOrder)
                .orderByAsc(ExamResultFeature::getFeatureId)
        ).stream().map(item -> ExamResultFeatureResponse.builder()
            .featureId(item.getFeatureId())
            .featureName(item.getFeatureName())
            .featureValue(item.getFeatureValue())
            .unit(item.getUnit())
            .abnormalFlag(item.getAbnormalFlag())
            .sortOrder(item.getSortOrder())
            .build()).toList();
    }

    private List<LabResultItemResponse> loadLabResultItems(Long reportId, Long orderItemId) {
        return labResultItemMapper.selectList(
            new LambdaQueryWrapper<LabResultItem>()
                .eq(reportId != null, LabResultItem::getReportId, reportId)
                .eq(orderItemId != null, LabResultItem::getOrderItemId, orderItemId)
                .orderByAsc(LabResultItem::getSortOrder)
                .orderByAsc(LabResultItem::getResultItemId)
        ).stream().map(item -> LabResultItemResponse.builder()
            .resultItemId(item.getResultItemId())
            .itemCode(item.getItemCode())
            .indicatorCode(item.getIndicatorCode())
            .indicatorName(item.getIndicatorName())
            .resultValue(item.getResultValue())
            .unit(item.getUnit())
            .referenceRange(item.getReferenceRange())
            .abnormalFlag(item.getAbnormalFlag())
            .sortOrder(item.getSortOrder())
            .build()).toList();
    }

    @Transactional
    public Long markReportReviewed(ReportReviewRequest request) {
        ExamLabReport report = examLabReportMapper.selectById(request.getReportId());
        if (report == null) {
            throw new BusinessException(404, "检查/检验报告不存在");
        }
        if (DomainStatuses.ExamReportStatus.DRAFT.equals(report.getStatus())) {
            throw new BusinessException(400, "草稿报告尚未发布，禁止回阅");
        }
        if (!DomainStatuses.ExamReportStatus.PUBLISHED.equals(report.getStatus())
            && !DomainStatuses.ExamReportStatus.REVIEWED.equals(report.getStatus())) {
            throw new BusinessException(400, "仅允许回阅已发布的报告，当前状态：" + report.getStatus());
        }

        ExamLabOrder order = report.getOrderId() == null ? null : examLabOrderMapper.selectById(report.getOrderId());
        Long resolvedVisitId = request.getVisitId() != null
            ? request.getVisitId()
            : (order == null ? null : order.getVisitId());
        if (request.getVisitId() != null && order != null && order.getVisitId() != null
            && !request.getVisitId().equals(order.getVisitId())) {
            throw new BusinessException(400, "报告与当前就诊记录不匹配");
        }

        if (DomainStatuses.ExamReportStatus.PUBLISHED.equals(report.getStatus())) {
            report.setStatus(DomainStatuses.ExamReportStatus.REVIEWED);
            examLabReportMapper.updateById(report);
        }

        if (resolvedVisitId != null) {
            OutpatientVisit visit = outpatientVisitMapper.selectById(resolvedVisitId);
            if (visit == null) {
                throw new BusinessException(404, "就诊记录不存在");
            }
            if (DomainStatuses.VisitStatus.REPORT_WAITING_REVIEW.equals(visit.getStatus())
                && areAllPublishedReportsReviewed(resolvedVisitId)) {
                visit.setStatus(DomainStatuses.VisitStatus.WAITING_DIAGNOSIS);
                outpatientVisitMapper.updateById(visit);
            }
        }
        return report.getReportId();
    }

    private boolean areAllPublishedReportsReviewed(Long visitId) {
        List<Long> orderIds = examLabOrderMapper.selectList(
            new LambdaQueryWrapper<ExamLabOrder>().eq(ExamLabOrder::getVisitId, visitId)
        ).stream().map(ExamLabOrder::getOrderId).toList();
        if (orderIds.isEmpty()) {
            return true;
        }
        Long unreviewedPublishedCount = examLabReportMapper.selectCount(
            new LambdaQueryWrapper<ExamLabReport>()
                .in(ExamLabReport::getOrderId, orderIds)
                .eq(ExamLabReport::getStatus, DomainStatuses.ExamReportStatus.PUBLISHED)
        );
        return unreviewedPublishedCount == null || unreviewedPublishedCount == 0L;
    }
}
