package com.fitnexus.monitoring;

import com.fitnexus.synchronization.EtlModels.SyncCheckpoint;
import com.fitnexus.synchronization.ReportingMetadataRepository;
import java.util.List;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Exposes ETL synchronization health inside Spring Boot Actuator ({@code /actuator/health}).
 */
@Component("fitnexusEtlSync")
public class SyncHealthIndicator implements HealthIndicator {

    private final ReportingMetadataRepository metadataRepository;

    public SyncHealthIndicator(ReportingMetadataRepository metadataRepository) {
        this.metadataRepository = metadataRepository;
    }

    @Override
    public Health health() {
        try {
            List<SyncCheckpoint> checkpoints = metadataRepository.getAllCheckpoints();
            long failedPipelines = checkpoints.stream()
                    .filter(c -> "FAILED".equalsIgnoreCase(c.lastRunStatus()))
                    .count();
            long unresolved = metadataRepository.countUnresolvedFailures();

            if (failedPipelines > 0 || unresolved > 0) {
                return Health.down()
                        .withDetail("failedPipelines", failedPipelines)
                        .withDetail("unresolvedFailures", unresolved)
                        .build();
            }
            return Health.up()
                    .withDetail("pipelinesTracked", checkpoints.size())
                    .withDetail("unresolvedFailures", 0)
                    .build();
        } catch (Exception ex) {
            return Health.down(ex).build();
        }
    }
}
