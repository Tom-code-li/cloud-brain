package com.doctor.platform.mq;

import com.cloudbrain.common.mq.ClinicalMqConstants;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("!test")
public class OutpatientMqConfig {

    @Bean
    public Queue outpatientReportEventsQueue() {
        return new Queue(ClinicalMqConstants.QUEUE_OUTPATIENT_REPORT_EVENTS, true);
    }

    @Bean
    public Binding outpatientReportEventsBinding(Queue outpatientReportEventsQueue, TopicExchange clinicalTopicExchange) {
        return BindingBuilder.bind(outpatientReportEventsQueue)
            .to(clinicalTopicExchange)
            .with(ClinicalMqConstants.RK_REPORT_PUBLISHED);
    }
}
