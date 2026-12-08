package com.fitnexus.config;

import com.fitnexus.common.time.IndiaTimeUtils;
import jakarta.annotation.PostConstruct;
import java.time.ZoneId;
import java.util.TimeZone;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Enforces India localization defaults (Asia/Kolkata timezone) across the JVM and Jackson serialization.
 */
@Configuration
public class LocalizationConfig {

    @PostConstruct
    void configureDefaultTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone(IndiaTimeUtils.IST_ZONE_ID));
    }

    @Bean
    public ZoneId businessZoneId() {
        return IndiaTimeUtils.IST_ZONE_ID;
    }

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer istJacksonCustomizer() {
        return builder -> builder.timeZone(TimeZone.getTimeZone(IndiaTimeUtils.IST_ZONE_ID));
    }
}
