package com.cloudbrain.mcp;

import com.cloudbrain.mcp.tools.HospitalPostVisitTools;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
@EnableFeignClients(basePackages = "com.cloudbrain.common.api.client")
public class McpHospitalServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(McpHospitalServerApplication.class, args);
    }

    @Bean
    public ToolCallbackProvider hospitalMcpToolCallbackProvider(HospitalPostVisitTools tools) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(tools)
                .build();
    }
}
