package com.example.fitnexus.model;

import java.util.List;

public final class SyncModels {

    private SyncModels() {}

    public static class CheckpointView {
        public String pipelineName;
        public String lastWatermarkIst;
        public long lastWatermarkId;
        public String lastRunStatus;
        public String updatedAtIst;
    }

    public static class SyncRunLogEntry {
        public long runId;
        public String pipelineName;
        public String startedAtIst;
        public String finishedAtIst;
        public String status;
        public int sourceRowsScanned;
        public int dirtyBucketsCount;
        public int rowsUpserted;
        public long durationMs;
        public String errorMessage;
    }

    public static class SyncStatusOverviewDto {
        public boolean etlEnabled;
        public String scheduleCron;
        public int batchSize;
        public long unresolvedFailures;
        public List<CheckpointView> checkpoints;
        public List<SyncRunLogEntry> recentRuns;
    }

    public static class PipelineRunSummary {
        public String pipelineName;
        public String status;
        public int sourceRowsScanned;
        public int dirtyBucketsCount;
        public int rowsUpserted;
        public long durationMs;
        public String errorMessage;
    }

    public static class SyncExecutionReportDto {
        public boolean lockAcquired;
        public String startedAtIst;
        public String finishedAtIst;
        public long totalDurationMs;
        public List<PipelineRunSummary> pipelines;
    }
}
