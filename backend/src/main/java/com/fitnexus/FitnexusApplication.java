package com.fitnexus;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point for FITNEXUS — Fitness Business Intelligence & Reporting Platform.
 *
 * <p>FlywayAutoConfiguration is excluded because FITNEXUS manages two physically isolated
 * PostgreSQL databases (fitnexus_transactional and fitnexus_reporting), each with its own
 * dedicated Flyway migration runner and DataSource configuration.</p>
 */
@SpringBootApplication(exclude = {FlywayAutoConfiguration.class})
@EnableScheduling
public class FitnexusApplication {

    public static void main(String[] args) {
        SpringApplication.run(FitnexusApplication.class, args);
    }
}
