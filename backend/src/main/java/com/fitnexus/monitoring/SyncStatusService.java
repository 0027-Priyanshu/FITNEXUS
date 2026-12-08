package com.fitnexus.monitoring;

import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.synchronization.EtlModels.SyncCheckpoint;
import com.fitnexus.synchronization.EtlModels.SyncRunLogEntry;
import com.fitnexus.synchronization.EtlProperties;
import com.fitnexus.synchronization.ReportingMetadataRepository;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class SyncStatusService {

    public record CheckpointView(
            String pipelineName,
            String lastWatermarkIst,
            long lastWatermarkId,
            String lastRunStatus,
            String updatedAtIst
    ) {}

    public record SyncStatusOverview(
            boolean etlEnabled,
            String scheduleCron,
            int batchSize,
            long unresolvedFailures,
            List<CheckpointView> checkpoints,
            List<SyncRunLogEntry> recentRuns
    ) {}

    private final EtlProperties properties;
    private final ReportingMetadataRepository metadataRepository;

    public SyncStatusService(EtlProperties properties, ReportingMetadataRepository metadataRepository) {
        this.properties = properties;
        this.metadataRepository = metadataRepository;
    }

    public SyncStatusOverview getStatusOverview() {
        List<SyncCheckpoint> checkpoints = metadataRepository.getAllCheckpoints();
        List<CheckpointView> views = checkpoints.stream()
                .map(c -> new CheckpointView(
                        c.pipelineName(),
                        IndiaTimeUtils.formatTimestampIst(c.lastWatermarkTs()),
                        c.lastWatermarkId(),
                        c.lastRunStatus(),
                        IndiaTimeUtils.formatTimestampIst(c.updatedAt())
                ))
                .toList();
        return new SyncStatusOverview(
                properties.isEnabled(),
                properties.getScheduleCron(),
                properties.getBatchSize(),
                metadataRepository.countUnresolvedFailures(),
                views,
                metadataRepository.getRecentRunLogs(20)
        );
    }
}
