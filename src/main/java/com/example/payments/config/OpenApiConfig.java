package com.example.payments.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI paymentProcessingOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Payment Processing System")
                .version("1.0.0")
                .description("Payment processing with fraud detection, durable audit logging "
                        + "and user management. APPROVED / FLAGGED / DECLINED are business "
                        + "outcomes returned with HTTP 200; errors use ProblemDetail (RFC 7807)."));
    }
}
