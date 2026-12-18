package com.neuCloudBrainMedical.admin;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

class AdminApplicationTests {

    private ConfigurableApplicationContext context;

    @AfterEach
    void tearDown() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    void contextLoadsWithSingleMysqlDatasource() {
        context = new SpringApplicationBuilder(AdminApplication.class)
                .properties(
                        "spring.main.web-application-type=none",
                        "spring.cloud.nacos.discovery.enabled=false",
                        "spring.datasource.driver-class-name=org.h2.Driver",
                        "spring.datasource.url=jdbc:h2:mem:admin_single_ds_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                        "spring.datasource.username=sa",
                        "spring.datasource.password=")
                .run();
    }
}
