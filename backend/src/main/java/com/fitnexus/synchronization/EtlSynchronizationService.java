package com.fitnexus.synchronization;

import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.synchronization.EtlModels.DirtyBucketKey;
import com.fitnexus.synchronization.EtlModels.PipelineBatchResult;
import com.fitnexus.synchronization.EtlModels.PipelineRunSummary;
import com.fitnexus.synchronization.EtlModels.SyncCheckpoint;
import com.fitnexus.synchronization.EtlModels.SyncExecutionReport;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Orchestrates incremental ETL pipelines with per-pipeline watermarks, advisory locking,
 * exponential backoff retries, and atomic checkpoint advancement on {@code fitnexus_reporting}.
 */
@Service
public class EtlSynchronizationService {

    private static final Logger log = LoggerFactory.getLogger(EtlSynchronizationService.class);
    private static final int MAX_CHUNKS_PER_RUN = 100;

    private final EtlProperties properties;
    private final ReportingMetadataRepository metadataRepository;
    private final DimensionSyncProcessor dimensionSyncProcessor;
    private final RevenueSyncProcessor revenueSyncProcessor;
    private final MembershipSyncProcessor membershipSyncProcessor;
    private final AttendanceUtilizationSyncProcessor attendanceUtilizationSyncProcessor;
    private final TransactionTemplate reportingTxTemplate;
    private final AtomicBoolean inProgress = new AtomicBoolean(false);

    public EtlSynchronizationService(
            EtlProperties properties,
            ReportingMetadataRepository metadataRepository,
            DimensionSyncProcessor dimensionSyncProcessor,
            RevenueSyncProcessor revenueSyncProcessor,
            MembershipSyncProcessor membershipSyncProcessor,
            AttendanceUtilizationSyncProcessor attendanceUtilizationSyncProcessor,
            @Qualifier("reportingTransactionManager") PlatformTransactionManager reportingTxManager) {
        this.properties = properties;
        this.metadataRepository = metadataRepository;
        this.dimensionSyncProcessor = dimensionSyncProcessor;
        this.revenueSyncProcessor = revenueSyncProcessor;
        this.membershipSyncProcessor = membershipSyncProcessor;
        this.attendanceUtilizationSyncProcessor = attendanceUtilizationSyncProcessor;
        this.reportingTxTemplate = new TransactionTemplate(reportingTxManager);
        this.reportingTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public SyncExecutionReport runAllPipelines() {
        Instant totalStart = Instant.now();
        if (!inProgress.compareAndSet(false, true)) {
            log.warn("Skipping ETL run: another synchronization cycle is already active.");
            return new SyncExecutionReport(
                    false,
                    IndiaTimeUtils.formatTimestampIst(totalStart),
                    IndiaTimeUtils.formatTimestampIst(Instant.now()),
                    0L,
                    List.of()
            );
        }

        List<PipelineRunSummary> summaries = new ArrayList<>();
        try {
            for (EtlPipelineName pipeline : EtlPipelineName.values()) {
                summaries.add(executePipelineWithRetry(pipeline));
            }
        } finally {
            inProgress.set(false);
        }

        Instant totalFinish = Instant.now();
        return new SyncExecutionReport(
                true,
                IndiaTimeUtils.formatTimestampIst(totalStart),
                IndiaTimeUtils.formatTimestampIst(totalFinish),
                totalFinish.toEpochMilli() - totalStart.toEpochMilli(),
                summaries
        );
    }

    public void healDirtyBuckets(
            Set<DirtyBucketKey> revenueBuckets,
            Set<DirtyBucketKey> membershipBuckets,
            Set<DirtyBucketKey> attendanceBuckets,
            Set<DirtyBucketKey> utilizationBuckets) {
        reportingTxTemplate.executeWithoutResult(status -> {
            if (!revenueBuckets.isEmpty()) {
                revenueSyncProcessor.recomputeRevenueBuckets(revenueBuckets);
            }
            if (!membershipBuckets.isEmpty()) {
                membershipSyncProcessor.recomputeLifecycleBuckets(membershipBuckets);
            }
            if (!attendanceBuckets.isEmpty()) {
                attendanceUtilizationSyncProcessor.recomputeClassAttendanceBuckets(attendanceBuckets);
            }
            if (!utilizationBuckets.isEmpty()) {
                attendanceUtilizationSyncProcessor.recomputeStudioUtilizationBuckets(utilizationBuckets);
            }
        });
    }

    private PipelineRunSummary executePipelineWithRetry(EtlPipelineName pipeline) {
        Instant pipelineStart = Instant.now();
        int maxRetries = Math.max(1, properties.getMaxRetries());
        Exception lastError = null;

        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            try {
                return executeSinglePipeline(pipeline, pipelineStart);
            } catch (Exception ex) {
                lastError = ex;
                log.warn("ETL pipeline {} attempt {}/{} failed: {}", pipeline, attempt, maxRetries, ex.getMessage());
                if (attempt < maxRetries) {
                    try {
                        Thread.sleep(Math.min(2000L * attempt, 5000L));
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }

        Instant failedAt = Instant.now();
        long duration = failedAt.toEpochMilli() - pipelineStart.toEpochMilli();
        String errMsg = lastError != null ? lastError.getMessage() : "Unknown ETL failure";
        recordFailureSafely(pipeline, pipelineStart, failedAt, errMsg, duration, maxRetries);
        return new PipelineRunSummary(pipeline.name(), "FAILED", 0, 0, 0, duration, errMsg);
    }

    private PipelineRunSummary executeSinglePipeline(EtlPipelineName pipeline, Instant pipelineStart) {
        int batchSize = Math.max(50, properties.getBatchSize());
        long lookbackSeconds = Math.max(0, properties.getLookbackSeconds());

        SyncCheckpoint initialCheckpoint = metadataRepository.getCheckpoint(pipeline);
        Instant safeStartTs = initialCheckpoint.lastWatermarkTs().minusSeconds(lookbackSeconds);
        if (safeStartTs.isBefore(Instant.EPOCH)) {
            safeStartTs = Instant.EPOCH;
        }
        // When rewinding by lookbackSeconds, reset cursor ID to 0 so rows in the safety window are re-evaluated
        Instant cursorTs = safeStartTs;
        long cursorId = 0L;

        int totalScanned = 0;
        int totalDirtyBuckets = 0;
        int totalUpserted = 0;

        for (int chunk = 0; chunk < MAX_CHUNKS_PER_RUN; chunk++) {
            final Instant chunkTs = cursorTs;
            final long chunkId = cursorId;

            PipelineBatchResult batchResult = reportingTxTemplate.execute(txStatus -> {
                if (!metadataRepository.tryAcquirePipelineAdvisoryLock(pipeline)) {
                    throw new IllegalStateException("Could not acquire advisory lock for pipeline " + pipeline);
                }
                PipelineBatchResult res = switch (pipeline) {
                    case DIMENSIONS -> dimensionSyncProcessor.syncBatch(chunkTs, chunkId, batchSize);
                    case REVENUE_PAYMENTS -> revenueSyncProcessor.syncPaymentsBatch(chunkTs, chunkId, batchSize);
                    case REVENUE_REFUNDS -> revenueSyncProcessor.syncRefundsBatch(chunkTs, chunkId, batchSize);
                    case MEMBERSHIP_LIFECYCLE -> membershipSyncProcessor.syncBatch(chunkTs, chunkId, batchSize);
                    case CLASS_ATTENDANCE -> attendanceUtilizationSyncProcessor.syncClassAttendanceBatch(chunkTs, chunkId, batchSize);
                    case STUDIO_UTILIZATION -> attendanceUtilizationSyncProcessor.syncStudioUtilizationBatch(chunkTs, chunkId, batchSize);
                };

                if (res.sourceRowsScanned() > 0) {
                    Instant nextWatermarkTs = res.maxWatermarkTs().isAfter(initialCheckpoint.lastWatermarkTs())
                            ? res.maxWatermarkTs()
                            : initialCheckpoint.lastWatermarkTs();
                    long nextWatermarkId = res.maxWatermarkTs().isAfter(initialCheckpoint.lastWatermarkTs())
                            ? res.maxWatermarkId()
                            : Math.max(initialCheckpoint.lastWatermarkId(), res.maxWatermarkId());
                    metadataRepository.updateCheckpoint(pipeline, nextWatermarkTs, nextWatermarkId, "SUCCESS");
                }
                return res;
            });

            if (batchResult == null || batchResult.sourceRowsScanned() == 0) {
                break;
            }

            totalScanned += batchResult.sourceRowsScanned();
            totalDirtyBuckets += batchResult.dirtyBucketsCount();
            totalUpserted += batchResult.rowsUpserted();

            boolean advanced = batchResult.maxWatermarkTs().isAfter(cursorTs)
                    || (batchResult.maxWatermarkTs().equals(cursorTs) && batchResult.maxWatermarkId() > cursorId);
            cursorTs = batchResult.maxWatermarkTs();
            cursorId = batchResult.maxWatermarkId();

            if (batchResult.sourceRowsScanned() < batchSize || !advanced) {
                break;
            }
        }

        Instant finished = Instant.now();
        long duration = finished.toEpochMilli() - pipelineStart.toEpochMilli();
        String finalStatus = totalScanned == 0 ? "NO_OP" : "SUCCESS";
        final int finalScanned = totalScanned;
        final int finalBuckets = totalDirtyBuckets;
        final int finalUpserted = totalUpserted;

        reportingTxTemplate.executeWithoutResult(tx -> {
            if (finalScanned == 0) {
                metadataRepository.updateCheckpointStatusOnly(pipeline, "NO_OP");
            }
            metadataRepository.resolveFailedBatches(pipeline);
            metadataRepository.insertRunLog(
                    pipeline, pipelineStart, finished, finalStatus,
                    finalScanned, finalBuckets, finalUpserted, null, duration
            );
        });

        return new PipelineRunSummary(
                pipeline.name(), finalStatus, totalScanned, totalDirtyBuckets, totalUpserted, duration, null
        );
    }

    private void recordFailureSafely(
            EtlPipelineName pipeline,
            Instant startedAt,
            Instant finishedAt,
            String errMsg,
            long duration,
            int retries) {
        try {
            reportingTxTemplate.executeWithoutResult(tx -> {
                metadataRepository.updateCheckpointStatusOnly(pipeline, "FAILED");
                metadataRepository.insertRunLog(pipeline, startedAt, finishedAt, "FAILED", 0, 0, 0, errMsg, duration);
                metadataRepository.insertFailedBatch(
                        pipeline,
                        "{\"pipeline\":\"" + pipeline.name() + "\"}",
                        errMsg,
                        retries,
                        finishedAt.plusSeconds(300)
                );
            });
        } catch (Exception loggingError) {
            log.error("Failed to persist ETL failure log for {}", pipeline, loggingError);
        }
    }
}
