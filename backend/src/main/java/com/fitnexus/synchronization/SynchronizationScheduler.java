package com.fitnexus.synchronization;

import com.fitnexus.synchronization.EtlModels.SyncExecutionReport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Triggers scheduled incremental ETL synchronization (default every 5 minutes).
 */
@Component
@ConditionalOnProperty(prefix = "fitnexus.etl", name = "enabled", havingValue = "true")
public class SynchronizationScheduler {

    private static final Logger log = LoggerFactory.getLogger(SynchronizationScheduler.class);

    private final EtlSynchronizationService synchronizationService;

    public SynchronizationScheduler(EtlSynchronizationService synchronizationService) {
        this.synchronizationService = synchronizationService;
    }

    @Scheduled(cron = "${fitnexus.etl.schedule-cron:0 */5 * * * *}", zone = "Asia/Kolkata")
    public void runScheduledSync() {
        log.info("Starting scheduled FITNEXUS incremental ETL run");
        SyncExecutionReport report = synchronizationService.runAllPipelines();
        log.info("Completed scheduled ETL run in {} ms (lockAcquired={})",
                report.totalDurationMs(), report.lockAcquired());
    }
}
