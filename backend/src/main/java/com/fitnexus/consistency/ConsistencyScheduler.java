package com.fitnexus.consistency;

import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.consistency.ConsistencyModels.ConsistencyReport;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically reconciles the trailing 14 days (IST) between OLTP and OLAP.
 */
@Component
@ConditionalOnProperty(prefix = "fitnexus.etl", name = "consistency-check-enabled", havingValue = "true")
public class ConsistencyScheduler {

    private static final Logger log = LoggerFactory.getLogger(ConsistencyScheduler.class);

    private final ConsistencyCheckService consistencyCheckService;

    public ConsistencyScheduler(ConsistencyCheckService consistencyCheckService) {
        this.consistencyCheckService = consistencyCheckService;
    }

    @Scheduled(cron = "0 15 * * * *", zone = "Asia/Kolkata")
    public void runHourlyConsistencyCheck() {
        LocalDate end = LocalDate.now(IndiaTimeUtils.IST_ZONE_ID);
        LocalDate start = end.minusDays(14);
        ConsistencyReport report = consistencyCheckService.runCheck(start, end, true);
        log.info("Scheduled consistency check [{} to {}]: overallHealthy={}",
                start, end, report.overallHealthy());
    }
}
