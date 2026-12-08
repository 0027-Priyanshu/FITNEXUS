package com.fitnexus.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI / Swagger configuration for FITNEXUS BI & Reporting APIs.
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI fitnexusOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("FITNEXUS — Fitness Business Intelligence & Reporting Platform API")
                        .version("0.1.0-phase1")
                        .description("Owner-facing Business Intelligence and Reporting API for multi-location "
                                + "gyms and yoga studios. All analytical queries run exclusively against the "
                                + "isolated fitnexus_reporting read-model database using INR (₹) and IST (Asia/Kolkata).")
                        .contact(new Contact().name("FITNEXUS Architecture Team")));
    }
}
