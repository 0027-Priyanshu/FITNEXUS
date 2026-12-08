package com.fitnexus.synchronization;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class EtlModels {

    private EtlModels() {}

    public record SyncCheckpoint(
            String pipelineName,
            Instant lastWatermarkTs,
            long lastWatermarkId,
            String lastRunStatus,
            Instant updatedAt
    ) {}

    public record DirtyBucketKey(
            Long locationId,
            LocalDate metricDate
    ) {}

    public record PipelineBatchResult(
            int sourceRowsScanned,
            int dirtyBucketsCount,
            int rowsUpserted,
            Instant maxWatermarkTs,
            long maxWatermarkId
    ) {
        public static PipelineBatchResult empty(Instant ts, long id) {
            return new PipelineBatchResult(0, 0, 0, ts, id);
        }
    }

    public record PipelineRunSummary(
            String pipelineName,
            String status,
            int sourceRowsScanned,
            int dirtyBucketsCount,
            int rowsUpserted,
            long durationMs,
            String errorMessage
    ) {}

    public record SyncExecutionReport(
            boolean lockAcquired,
            String startedAtIst,
            String finishedAtIst,
            long totalDurationMs,
            List<PipelineRunSummary> pipelines
    ) {}

    public record SyncRunLogEntry(
            Long runId,
            String pipelineName,
            String startedAtIst,
            String finishedAtIst,
            String status,
            int sourceRowsScanned,
            int dirtyBucketsCount,
            int rowsUpserted,
            long durationMs,
            String errorMessage
    ) {}
}
