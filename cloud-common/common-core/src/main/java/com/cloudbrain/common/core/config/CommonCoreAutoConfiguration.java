package com.cloudbrain.common.core.config;

import com.cloudbrain.common.core.exception.GlobalExceptionHandler;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
public class CommonCoreAutoConfiguration {

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnMissingBean(name = "globalExceptionHandler")
    public GlobalExceptionHandler cloudBrainGlobalExceptionHandler() {
        return new GlobalExceptionHandler();
    }
}
