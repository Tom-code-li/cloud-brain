package com.doctor.platform.mq;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudbrain.common.core.constants.DomainStatuses;
import com.cloudbrain.common.mq.ClinicalMqConstants;
import com.cloudbrain.common.mq.event.ReportPublishedEvent;
import com.doctor.platform.modules.outpatient.entity.EncounterContext;
import com.doctor.platform.modules.outpatient.entity.OutpatientVisit;
import com.doctor.platform.modules.outpatient.mapper.EncounterContextMapper;
import com.doctor.platform.modules.outpatient.mapper.OutpatientVisitMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.ExchangeTypes;
import org.springframework.amqp.rabbit.annotation.Exchange;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.QueueBinding;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Set;

@Slf4j
@Component
public class OutpatientReportEventListener {

    private static final Set<String> REPORT_ADVANCEABLE_VISIT_STATUSES = Set.of(
        DomainStatuses.VisitStatus.IN_PROGRESS,
        DomainStatuses.VisitStatus.WAITING_EXAM_LAB,
        DomainStatuses.VisitStatus.EXAM_LAB_IN_PROGRESS
    );

    private final OutpatientVisitMapper outpatientVisitMapper;
    private final EncounterContextMapper encounterContextMapper;

    public OutpatientReportEventListener(OutpatientVisitMapper outpatientVisitMapper,
                                         EncounterContextMapper encounterContextMapper) {
        this.outpatientVisitMapper = outpatientVisitMapper;
        this.encounterContextMapper = encounterContextMapper;
    }

    @RabbitListener(bindings = @QueueBinding(
        value = @Queue(value = ClinicalMqConstants.QUEUE_OUTPATIENT_REPORT_EVENTS, durable = "true"),
        exchange = @Exchange(value = ClinicalMqConstants.EXCHANGE_CLINICAL, type = ExchangeTypes.TOPIC, durable = "true"),
        key = ClinicalMqConstants.RK_REPORT_PUBLISHED
    ))
    @Transactional
    public void onReportPublished(ReportPublishedEvent event) {
        if (event == null || event.visitId() == null) {
            return;
        }
        OutpatientVisit visit = outpatientVisitMapper.selectById(event.visitId());
        if (visit != null && REPORT_ADVANCEABLE_VISIT_STATUSES.contains(visit.getStatus())) {
            visit.setStatus(DomainStatuses.VisitStatus.REPORT_WAITING_REVIEW);
            outpatientVisitMapper.updateById(visit);
        }

        upsertReportSummaryContext(event, visit);
        log.info("Processed ReportPublishedEvent [reportId={}, visitId={}, reportNo={}]",
            event.reportId(), event.visitId(), event.reportNo());
    }

    private void upsertReportSummaryContext(ReportPublishedEvent event, OutpatientVisit visit) {
        Long patientId = event.patientId() != null ? event.patientId() : (visit == null ? null : visit.getPatientId());
        if (patientId == null) {
            return;
        }
        Long registrationId = visit == null ? null : visit.getRegistrationId();
        EncounterContext context = encounterContextMapper.selectOne(
            new LambdaQueryWrapper<EncounterContext>()
                .eq(EncounterContext::getVisitId, event.visitId())
                .orderByDesc(EncounterContext::getUpdatedAt)
                .last("limit 1")
        );
        if (context == null && registrationId != null) {
            context = encounterContextMapper.selectOne(
                new LambdaQueryWrapper<EncounterContext>()
                    .eq(EncounterContext::getRegistrationId, registrationId)
                    .orderByDesc(EncounterContext::getUpdatedAt)
                    .last("limit 1")
            );
        }

        String summaryLine = buildSummaryLine(event);
        LocalDateTime now = LocalDateTime.now();
        if (context == null) {
            context = new EncounterContext();
            context.setRegistrationId(registrationId);
            context.setVisitId(event.visitId());
            context.setPatientId(patientId);
            context.setReportAiSummary(summaryLine);
            context.setCreatedAt(now);
            context.setUpdatedAt(now);
            encounterContextMapper.insert(context);
        } else {
            if (context.getVisitId() == null) {
                context.setVisitId(event.visitId());
            }
            String existing = context.getReportAiSummary();
            if (!StringUtils.hasText(existing)) {
                context.setReportAiSummary(summaryLine);
            } else if (!existing.contains(summaryLine)) {
                context.setReportAiSummary(existing + "\n" + summaryLine);
            }
            context.setUpdatedAt(now);
            encounterContextMapper.updateById(context);
        }
    }

    private String buildSummaryLine(ReportPublishedEvent event) {
        String type = StringUtils.hasText(event.reportType()) ? event.reportType() : "检查/检验";
        String reportNo = StringUtils.hasText(event.reportNo()) ? event.reportNo() : String.valueOf(event.reportId());
        String conclusion = StringUtils.hasText(event.conclusion()) ? event.conclusion().trim() : "已发布，请医生回阅";
        return "[" + type + "报告 " + reportNo + "] " + conclusion;
    }
}
