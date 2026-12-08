package com.fitnexus.synchronization;

import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.synchronization.EtlModels.SyncCheckpoint;
import com.fitnexus.synchronization.EtlModels.SyncRunLogEntry;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Manages ETL watermarks, run history, failed-batch logs, and advisory locks in {@code fitnexus_reporting}.
 */
@Repository
public class ReportingMetadataRepository {

    private final NamedParameterJdbcTemplate reportingJdbc;

    public ReportingMetadataRepository(
            @Qualifier("reportingNamedParameterJdbcTemplate") NamedParameterJdbcTemplate reportingJdbc) {
        this.reportingJdbc = reportingJdbc;
    }

    public boolean tryAcquirePipelineAdvisoryLock(EtlPipelineName pipeline) {
        long lockKey = 7070700L + pipeline.ordinal();
        Boolean acquired = reportingJdbc.queryForObject(
                "SELECT pg_try_advisory_xact_lock(:lockKey)",
                Map.of("lockKey", lockKey),
                Boolean.class
        );
        return Boolean.TRUE.equals(acquired);
    }

    public SyncCheckpoint getCheckpoint(EtlPipelineName pipeline) {
        return reportingJdbc.queryForObject(
                """
                SELECT pipeline_name, last_watermark_ts, last_watermark_id, last_run_status, updated_at
                FROM etl_sync_checkpoint
                WHERE pipeline_name = :pipeline
                """,
                Map.of("pipeline", pipeline.name()),
                (rs, rowNum) -> new SyncCheckpoint(
                        rs.getString("pipeline_name"),
                        rs.getTimestamp("last_watermark_ts").toInstant(),
                        rs.getLong("last_watermark_id"),
                        rs.getString("last_run_status"),
                        rs.getTimestamp("updated_at").toInstant()
                )
        );
    }

    public List<SyncCheckpoint> getAllCheckpoints() {
        return reportingJdbc.query(
                """
                SELECT pipeline_name, last_watermark_ts, last_watermark_id, last_run_status, updated_at
                FROM etl_sync_checkpoint
                ORDER BY pipeline_name
                """,
                (rs, rowNum) -> new SyncCheckpoint(
                        rs.getString("pipeline_name"),
                        rs.getTimestamp("last_watermark_ts").toInstant(),
                        rs.getLong("last_watermark_id"),
                        rs.getString("last_run_status"),
                        rs.getTimestamp("updated_at").toInstant()
                )
        );
    }

    public void updateCheckpoint(
            EtlPipelineName pipeline,
            Instant newWatermarkTs,
            long newWatermarkId,
            String status) {
        reportingJdbc.update(
                """
                UPDATE etl_sync_checkpoint
                SET last_watermark_ts = :ts,
                    last_watermark_id = :id,
                    last_run_status = :status,
                    updated_at = NOW()
                WHERE pipeline_name = :pipeline
                """,
                new MapSqlParameterSource()
                        .addValue("pipeline", pipeline.name())
                        .addValue("ts", Timestamp.from(newWatermarkTs))
                        .addValue("id", newWatermarkId)
                        .addValue("status", status)
        );
    }

    public void updateCheckpointStatusOnly(EtlPipelineName pipeline, String status) {
        reportingJdbc.update(
                """
                UPDATE etl_sync_checkpoint
                SET last_run_status = :status,
                    updated_at = NOW()
                WHERE pipeline_name = :pipeline
                """,
                Map.of("pipeline", pipeline.name(), "status", status)
        );
    }

    public void insertRunLog(
            EtlPipelineName pipeline,
            Instant startedAt,
            Instant finishedAt,
            String status,
            int sourceRowsScanned,
            int dirtyBucketsCount,
            int rowsUpserted,
            String errorMessage,
            long durationMs) {
        reportingJdbc.update(
                """
                INSERT INTO etl_sync_run_log (
                    pipeline_name, started_at, finished_at, status,
                    source_rows_scanned, dirty_buckets_count, rows_upserted,
                    error_message, duration_ms
                ) VALUES (
                    :pipeline, :startedAt, :finishedAt, :status,
                    :scanned, :buckets, :upserted,
                    :errorMessage, :durationMs
                )
                """,
                new MapSqlParameterSource()
                        .addValue("pipeline", pipeline.name())
                        .addValue("startedAt", Timestamp.from(startedAt))
                        .addValue("finishedAt", Timestamp.from(finishedAt))
                        .addValue("status", status)
                        .addValue("scanned", sourceRowsScanned)
                        .addValue("buckets", dirtyBucketsCount)
                        .addValue("upserted", rowsUpserted)
                        .addValue("errorMessage", errorMessage)
                        .addValue("durationMs", durationMs)
        );
    }

    public void insertFailedBatch(
            EtlPipelineName pipeline,
            String bucketKeyJson,
            String errorDetail,
            int retryCount,
            Instant nextRetryAt) {
        reportingJdbc.update(
                """
                INSERT INTO etl_failed_batches (
                    pipeline_name, bucket_key_json, error_detail, retry_count, next_retry_at, resolved
                ) VALUES (
                    :pipeline, :bucketKeyJson, :errorDetail, :retryCount, :nextRetryAt, FALSE
                )
                """,
                new MapSqlParameterSource()
                        .addValue("pipeline", pipeline.name())
                        .addValue("bucketKeyJson", bucketKeyJson)
                        .addValue("errorDetail", errorDetail)
                        .addValue("retryCount", retryCount)
                        .addValue("nextRetryAt", nextRetryAt != null ? Timestamp.from(nextRetryAt) : null)
        );
    }

    public List<SyncRunLogEntry> getRecentRunLogs(int limit) {
        return reportingJdbc.query(
                """
                SELECT run_id, pipeline_name, started_at, finished_at, status,
                       source_rows_scanned, dirty_buckets_count, rows_upserted,
                       duration_ms, error_message
                FROM etl_sync_run_log
                ORDER BY run_id DESC
                LIMIT :limit
                """,
                Map.of("limit", limit),
                (rs, rowNum) -> {
                    Timestamp finished = rs.getTimestamp("finished_at");
                    return new SyncRunLogEntry(
                            rs.getLong("run_id"),
                            rs.getString("pipeline_name"),
                            IndiaTimeUtils.formatTimestampIst(rs.getTimestamp("started_at").toInstant()),
                            finished != null ? IndiaTimeUtils.formatTimestampIst(finished.toInstant()) : null,
                            rs.getString("status"),
                            rs.getInt("source_rows_scanned"),
                            rs.getInt("dirty_buckets_count"),
                            rs.getInt("rows_upserted"),
                            rs.getLong("duration_ms"),
                            rs.getString("error_message")
                    );
                }
        );
    }

    public long countUnresolvedFailures() {
        Long count = reportingJdbc.queryForObject(
                "SELECT COUNT(*) FROM etl_failed_batches WHERE resolved = FALSE",
                Map.of(),
                Long.class
        );
        return count != null ? count : 0L;
    }

    public int resolveFailedBatches(EtlPipelineName pipeline) {
        return reportingJdbc.update(
                """
                UPDATE etl_failed_batches
                SET resolved = TRUE,
                    resolved_at = NOW()
                WHERE pipeline_name = :pipeline
                  AND resolved = FALSE
                """,
                Map.of("pipeline", pipeline.name())
        );
    }
}
