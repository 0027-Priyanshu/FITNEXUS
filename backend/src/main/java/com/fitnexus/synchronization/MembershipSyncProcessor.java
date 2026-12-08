package com.fitnexus.synchronization;

import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.synchronization.EtlModels.DirtyBucketKey;
import com.fitnexus.synchronization.EtlModels.PipelineBatchResult;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Incrementally extracts changed {@code member_subscriptions} and recomputes
 * {@code membership_lifecycle_metrics} and {@code membership_summary}.
 */
@Component
public class MembershipSyncProcessor {

    private final NamedParameterJdbcTemplate txJdbc;
    private final NamedParameterJdbcTemplate rptJdbc;

    public MembershipSyncProcessor(
            @Qualifier("transactionalNamedParameterJdbcTemplate") NamedParameterJdbcTemplate txJdbc,
            @Qualifier("reportingNamedParameterJdbcTemplate") NamedParameterJdbcTemplate rptJdbc) {
        this.txJdbc = txJdbc;
        this.rptJdbc = rptJdbc;
    }

    public PipelineBatchResult syncBatch(Instant safeTs, long lastId, int batchSize) {
        List<Map<String, Object>> rows = txJdbc.queryForList(
                """
                SELECT id, location_id, plan_id, start_date, end_date, cancelled_at, updated_at
                FROM member_subscriptions
                WHERE (updated_at, id) > (:ts, :id)
                ORDER BY updated_at ASC, id ASC
                LIMIT :limit
                """,
                new MapSqlParameterSource()
                        .addValue("ts", Timestamp.from(safeTs))
                        .addValue("id", lastId)
                        .addValue("limit", batchSize)
        );
        if (rows.isEmpty()) {
            return PipelineBatchResult.empty(safeTs, lastId);
        }

        Set<DirtyBucketKey> dirtyLifecycleBuckets = new LinkedHashSet<>();
        Set<LocationPlanKey> affectedPlanPairs = new LinkedHashSet<>();
        Instant maxTs = safeTs;
        long maxId = lastId;

        for (Map<String, Object> row : rows) {
            Long locationId = ((Number) row.get("location_id")).longValue();
            Long planId = ((Number) row.get("plan_id")).longValue();
            LocalDate startDate = ((Date) row.get("start_date")).toLocalDate();
            LocalDate endDate = ((Date) row.get("end_date")).toLocalDate();

            dirtyLifecycleBuckets.add(new DirtyBucketKey(locationId, startDate));
            if (!endDate.isAfter(LocalDate.now(IndiaTimeUtils.IST_ZONE_ID))) {
                dirtyLifecycleBuckets.add(new DirtyBucketKey(locationId, endDate));
            }
            Timestamp cancelledTs = (Timestamp) row.get("cancelled_at");
            if (cancelledTs != null) {
                dirtyLifecycleBuckets.add(new DirtyBucketKey(
                        locationId, IndiaTimeUtils.toIstDate(cancelledTs.toInstant())));
            }
            affectedPlanPairs.add(new LocationPlanKey(locationId, planId));

            maxTs = ((Timestamp) row.get("updated_at")).toInstant();
            maxId = ((Number) row.get("id")).longValue();
        }

        int upserted = recomputeLifecycleBuckets(dirtyLifecycleBuckets);
        LocalDate snapshotDate = LocalDate.now(IndiaTimeUtils.IST_ZONE_ID);
        for (LocationPlanKey lp : affectedPlanPairs) {
            upserted += recomputeMembershipSummarySnapshot(snapshotDate, lp.locationId(), lp.planId());
        }

        return new PipelineBatchResult(rows.size(), dirtyLifecycleBuckets.size(), upserted, maxTs, maxId);
    }

    public int recomputeLifecycleBuckets(Set<DirtyBucketKey> dirtyBuckets) {
        if (dirtyBuckets.isEmpty()) {
            return 0;
        }
        int upserted = 0;
        for (DirtyBucketKey bucket : dirtyBuckets) {
            upserted += recomputeSingleLifecycleBucket(bucket.locationId(), bucket.metricDate());
        }
        return upserted;
    }

    private int recomputeSingleLifecycleBucket(Long locationId, LocalDate metricDate) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("locationId", locationId)
                .addValue("metricDate", Date.valueOf(metricDate));

        Map<String, Object> stats = txJdbc.queryForMap(
                """
                SELECT
                    COALESCE(SUM(CASE WHEN start_date = :metricDate AND is_renewal = FALSE THEN 1 ELSE 0 END), 0) AS new_signups,
                    COALESCE(SUM(CASE WHEN start_date = :metricDate AND is_renewal = TRUE THEN 1 ELSE 0 END), 0) AS renewals,
                    COALESCE(SUM(CASE WHEN status = 'CANCELLED' AND cancelled_at IS NOT NULL
                                       AND (cancelled_at AT TIME ZONE 'Asia/Kolkata')::date = :metricDate THEN 1 ELSE 0 END), 0) AS cancellations,
                    COALESCE(SUM(CASE WHEN status = 'EXPIRED' AND end_date = :metricDate THEN 1 ELSE 0 END), 0) AS expirations,
                    COALESCE(SUM(CASE WHEN status = 'PAUSED' AND start_date <= :metricDate AND end_date >= :metricDate THEN 1 ELSE 0 END), 0) AS paused,
                    COALESCE(SUM(CASE WHEN start_date < :metricDate AND end_date >= :metricDate
                                       AND (cancelled_at IS NULL OR (cancelled_at AT TIME ZONE 'Asia/Kolkata')::date >= :metricDate)
                                      THEN 1 ELSE 0 END), 0) AS active_at_start
                FROM member_subscriptions
                WHERE location_id = :locationId
                """,
                params
        );

        int newSignups = ((Number) stats.get("new_signups")).intValue();
        int renewals = ((Number) stats.get("renewals")).intValue();
        int cancellations = ((Number) stats.get("cancellations")).intValue();
        int expirations = ((Number) stats.get("expirations")).intValue();
        int paused = ((Number) stats.get("paused")).intValue();
        int activeAtStart = ((Number) stats.get("active_at_start")).intValue();

        int netChange = (newSignups + renewals) - (cancellations + expirations);
        int denominator = activeAtStart + newSignups + renewals;
        BigDecimal churnRate = denominator > 0
                ? BigDecimal.valueOf(cancellations)
                        .multiply(new BigDecimal("100.00"))
                        .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP)
                        .min(new BigDecimal("100.00"))
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        return rptJdbc.update(
                """
                INSERT INTO membership_lifecycle_metrics (
                    metric_date, location_id, new_signups_count, renewals_count,
                    cancellations_count, expirations_count, paused_count,
                    net_member_change, churn_rate_pct, last_synced_at
                ) VALUES (
                    :metricDate, :locationId, :newSignups, :renewals,
                    :cancellations, :expirations, :paused,
                    :netChange, :churnRate, NOW()
                )
                ON CONFLICT (metric_date, location_id) DO UPDATE SET
                    new_signups_count   = EXCLUDED.new_signups_count,
                    renewals_count      = EXCLUDED.renewals_count,
                    cancellations_count = EXCLUDED.cancellations_count,
                    expirations_count   = EXCLUDED.expirations_count,
                    paused_count        = EXCLUDED.paused_count,
                    net_member_change   = EXCLUDED.net_member_change,
                    churn_rate_pct      = EXCLUDED.churn_rate_pct,
                    last_synced_at      = NOW()
                """,
                new MapSqlParameterSource()
                        .addValue("metricDate", Date.valueOf(metricDate))
                        .addValue("locationId", locationId)
                        .addValue("newSignups", newSignups)
                        .addValue("renewals", renewals)
                        .addValue("cancellations", cancellations)
                        .addValue("expirations", expirations)
                        .addValue("paused", paused)
                        .addValue("netChange", netChange)
                        .addValue("churnRate", churnRate)
        );
    }

    public int recomputeMembershipSummarySnapshot(LocalDate snapshotDate, Long locationId, Long planId) {
        Map<String, Object> snap = txJdbc.queryForMap(
                """
                SELECT
                    COALESCE(SUM(CASE WHEN s.status = 'ACTIVE' THEN 1 ELSE 0 END), 0) AS active_cnt,
                    COALESCE(SUM(CASE WHEN s.status = 'EXPIRED' THEN 1 ELSE 0 END), 0) AS expired_cnt,
                    COALESCE(SUM(CASE WHEN s.status = 'PAUSED' THEN 1 ELSE 0 END), 0) AS paused_cnt,
                    COALESCE(SUM(CASE WHEN s.status = 'CANCELLED' THEN 1 ELSE 0 END), 0) AS cancelled_cnt,
                    COALESCE(SUM(CASE WHEN s.status = 'PENDING' THEN 1 ELSE 0 END), 0) AS pending_cnt,
                    COALESCE(SUM(CASE WHEN s.status = 'ACTIVE' THEN (s.agreed_price_inr * 30.0 / GREATEST(p.duration_days, 1)) ELSE 0 END), 0.00) AS mrr_inr
                FROM member_subscriptions s
                JOIN membership_plans p ON p.id = s.plan_id
                WHERE s.location_id = :locationId
                  AND s.plan_id = :planId
                """,
                Map.of("locationId", locationId, "planId", planId)
        );

        BigDecimal mrr = ((BigDecimal) snap.get("mrr_inr")).setScale(2, RoundingMode.HALF_UP);

        return rptJdbc.update(
                """
                INSERT INTO membership_summary (
                    snapshot_date, location_id, plan_id,
                    active_subscriptions, expired_subscriptions, paused_subscriptions,
                    cancelled_subscriptions, pending_subscriptions,
                    monthly_recurring_value_inr, last_synced_at
                ) VALUES (
                    :snapDate, :locationId, :planId,
                    :activeCnt, :expiredCnt, :pausedCnt,
                    :cancelledCnt, :pendingCnt,
                    :mrr, NOW()
                )
                ON CONFLICT (snapshot_date, location_id, plan_id) DO UPDATE SET
                    active_subscriptions        = EXCLUDED.active_subscriptions,
                    expired_subscriptions       = EXCLUDED.expired_subscriptions,
                    paused_subscriptions        = EXCLUDED.paused_subscriptions,
                    cancelled_subscriptions     = EXCLUDED.cancelled_subscriptions,
                    pending_subscriptions       = EXCLUDED.pending_subscriptions,
                    monthly_recurring_value_inr = EXCLUDED.monthly_recurring_value_inr,
                    last_synced_at              = NOW()
                """,
                new MapSqlParameterSource()
                        .addValue("snapDate", Date.valueOf(snapshotDate))
                        .addValue("locationId", locationId)
                        .addValue("planId", planId)
                        .addValue("activeCnt", ((Number) snap.get("active_cnt")).intValue())
                        .addValue("expiredCnt", ((Number) snap.get("expired_cnt")).intValue())
                        .addValue("pausedCnt", ((Number) snap.get("paused_cnt")).intValue())
                        .addValue("cancelledCnt", ((Number) snap.get("cancelled_cnt")).intValue())
                        .addValue("pendingCnt", ((Number) snap.get("pending_cnt")).intValue())
                        .addValue("mrr", mrr)
        );
    }

    private record LocationPlanKey(Long locationId, Long planId) {}
}
