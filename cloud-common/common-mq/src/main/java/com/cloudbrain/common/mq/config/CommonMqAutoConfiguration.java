package com.cloudbrain.common.mq.config;

import com.cloudbrain.common.mq.ClinicalMqConstants;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
@ConditionalOnClass(TopicExchange.class)
public class CommonMqAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(name = "clinicalTopicExchange")
    public TopicExchange clinicalTopicExchange() {
        return new TopicExchange(ClinicalMqConstants.EXCHANGE_CLINICAL, true, false);
    }

    @Bean
    @ConditionalOnMissingBean
    public MessageConverter jackson2JsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }
}
