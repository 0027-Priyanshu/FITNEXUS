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
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Incrementally extracts changed payments and refunds via {@code (updated_at, id)} keyset pagination
 * and idempotently recomputes affected {@code daily_revenue_summary} and {@code location_revenue_summary} buckets.
 */
@Component
public class RevenueSyncProcessor {

    private static final DateTimeFormatter YEAR_MONTH_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    private final NamedParameterJdbcTemplate txJdbc;
    private final NamedParameterJdbcTemplate rptJdbc;

    public RevenueSyncProcessor(
            @Qualifier("transactionalNamedParameterJdbcTemplate") NamedParameterJdbcTemplate txJdbc,
            @Qualifier("reportingNamedParameterJdbcTemplate") NamedParameterJdbcTemplate rptJdbc) {
        this.txJdbc = txJdbc;
        this.rptJdbc = rptJdbc;
    }

    public PipelineBatchResult syncPaymentsBatch(Instant safeTs, long lastId, int batchSize) {
        List<Map<String, Object>> rows = txJdbc.queryForList(
                """
                SELECT id, location_id, business_date_ist, paid_at, updated_at
                FROM payments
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

        Set<DirtyBucketKey> dirtyBuckets = new LinkedHashSet<>();
        Instant maxTs = safeTs;
        long maxId = lastId;

        for (Map<String, Object> row : rows) {
            Long locationId = ((Number) row.get("location_id")).longValue();
            LocalDate bizDate = ((Date) row.get("business_date_ist")).toLocalDate();
            dirtyBuckets.add(new DirtyBucketKey(locationId, bizDate));

            Timestamp paidAtTs = (Timestamp) row.get("paid_at");
            if (paidAtTs != null) {
                dirtyBuckets.add(new DirtyBucketKey(locationId, IndiaTimeUtils.toIstDate(paidAtTs.toInstant())));
            }
            maxTs = ((Timestamp) row.get("updated_at")).toInstant();
            maxId = ((Number) row.get("id")).longValue();
        }

        int upserted = recomputeRevenueBuckets(dirtyBuckets);
        return new PipelineBatchResult(rows.size(), dirtyBuckets.size(), upserted, maxTs, maxId);
    }

    public PipelineBatchResult syncRefundsBatch(Instant safeTs, long lastId, int batchSize) {
        List<Map<String, Object>> rows = txJdbc.queryForList(
                """
                SELECT r.id, r.location_id, r.business_date_ist, r.processed_at,
                       p.business_date_ist AS payment_biz_date_ist, r.updated_at
                FROM refunds r
                JOIN payments p ON p.id = r.payment_id
                WHERE (r.updated_at, r.id) > (:ts, :id)
                ORDER BY r.updated_at ASC, r.id ASC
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

        Set<DirtyBucketKey> dirtyBuckets = new LinkedHashSet<>();
        Instant maxTs = safeTs;
        long maxId = lastId;

        for (Map<String, Object> row : rows) {
            Long locationId = ((Number) row.get("location_id")).longValue();
            LocalDate rfdDate = ((Date) row.get("business_date_ist")).toLocalDate();
            LocalDate payDate = ((Date) row.get("payment_biz_date_ist")).toLocalDate();
            dirtyBuckets.add(new DirtyBucketKey(locationId, rfdDate));
            dirtyBuckets.add(new DirtyBucketKey(locationId, payDate));

            Timestamp processedTs = (Timestamp) row.get("processed_at");
            if (processedTs != null) {
                dirtyBuckets.add(new DirtyBucketKey(locationId, IndiaTimeUtils.toIstDate(processedTs.toInstant())));
            }
            maxTs = ((Timestamp) row.get("updated_at")).toInstant();
            maxId = ((Number) row.get("id")).longValue();
        }

        int upserted = recomputeRevenueBuckets(dirtyBuckets);
        return new PipelineBatchResult(rows.size(), dirtyBuckets.size(), upserted, maxTs, maxId);
    }

    public int recomputeRevenueBuckets(Set<DirtyBucketKey> dirtyBuckets) {
        if (dirtyBuckets.isEmpty()) {
            return 0;
        }
        int upserted = 0;
        Set<LocationMonthKey> affectedMonths = new LinkedHashSet<>();

        for (DirtyBucketKey bucket : dirtyBuckets) {
            upserted += recomputeDailyBucket(bucket.locationId(), bucket.metricDate());
            affectedMonths.add(new LocationMonthKey(bucket.locationId(), YearMonth.from(bucket.metricDate())));
        }
        for (LocationMonthKey monthKey : affectedMonths) {
            upserted += recomputeMonthlyLocationSummary(monthKey.locationId(), monthKey.yearMonth());
        }
        return upserted;
    }

    private int recomputeDailyBucket(Long locationId, LocalDate metricDate) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("locationId", locationId)
                .addValue("metricDate", Date.valueOf(metricDate));

        Map<String, Object> payAgg = txJdbc.queryForMap(
                """
                SELECT
                    COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN net_paid_inr ELSE 0 END), 0.00) AS gross_rev,
                    COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN tax_amount_inr ELSE 0 END), 0.00) AS tax_col,
                    COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN discount_amount_inr ELSE 0 END), 0.00) AS disc_tot,
                    COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') AND payment_mode = 'UPI' THEN net_paid_inr ELSE 0 END), 0.00) AS upi_rev,
                    COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') AND payment_mode = 'CARD' THEN net_paid_inr ELSE 0 END), 0.00) AS card_rev,
                    COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') AND payment_mode = 'NET_BANKING' THEN net_paid_inr ELSE 0 END), 0.00) AS nb_rev,
                    COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') AND payment_mode = 'CASH' THEN net_paid_inr ELSE 0 END), 0.00) AS cash_rev,
                    COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN 1 ELSE 0 END), 0) AS captured_cnt,
                    COALESCE(SUM(CASE WHEN payment_status = 'FAILED' THEN 1 ELSE 0 END), 0) AS failed_cnt
                FROM payments
                WHERE location_id = :locationId
                  AND business_date_ist = :metricDate
                """,
                params
        );

        Map<String, Object> rfdAgg = txJdbc.queryForMap(
                """
                SELECT
                    COALESCE(SUM(CASE WHEN refund_status = 'PROCESSED' THEN refund_amount_inr ELSE 0 END), 0.00) AS refund_amt,
                    COALESCE(SUM(CASE WHEN refund_status = 'PROCESSED' THEN 1 ELSE 0 END), 0) AS refund_cnt
                FROM refunds
                WHERE location_id = :locationId
                  AND business_date_ist = :metricDate
                """,
                params
        );

        BigDecimal gross = toMoney(payAgg.get("gross_rev"));
        BigDecimal refundAmt = toMoney(rfdAgg.get("refund_amt"));
        BigDecimal netRevenue = gross.subtract(refundAmt).setScale(2, RoundingMode.HALF_UP);

        return rptJdbc.update(
                """
                INSERT INTO daily_revenue_summary (
                    metric_date, location_id, gross_revenue_inr, tax_collected_inr, discount_total_inr,
                    refund_amount_inr, net_revenue_inr, upi_revenue_inr, card_revenue_inr,
                    net_banking_revenue_inr, cash_revenue_inr, captured_payment_count,
                    failed_payment_count, refund_count, last_synced_at
                ) VALUES (
                    :metricDate, :locationId, :gross, :tax, :discount,
                    :refundAmt, :netRevenue, :upi, :card,
                    :nb, :cash, :capturedCnt,
                    :failedCnt, :refundCnt, NOW()
                )
                ON CONFLICT (metric_date, location_id) DO UPDATE SET
                    gross_revenue_inr       = EXCLUDED.gross_revenue_inr,
                    tax_collected_inr       = EXCLUDED.tax_collected_inr,
                    discount_total_inr      = EXCLUDED.discount_total_inr,
                    refund_amount_inr       = EXCLUDED.refund_amount_inr,
                    net_revenue_inr         = EXCLUDED.net_revenue_inr,
                    upi_revenue_inr         = EXCLUDED.upi_revenue_inr,
                    card_revenue_inr        = EXCLUDED.card_revenue_inr,
                    net_banking_revenue_inr = EXCLUDED.net_banking_revenue_inr,
                    cash_revenue_inr        = EXCLUDED.cash_revenue_inr,
                    captured_payment_count  = EXCLUDED.captured_payment_count,
                    failed_payment_count    = EXCLUDED.failed_payment_count,
                    refund_count            = EXCLUDED.refund_count,
                    last_synced_at          = NOW()
                """,
                new MapSqlParameterSource()
                        .addValue("metricDate", Date.valueOf(metricDate))
                        .addValue("locationId", locationId)
                        .addValue("gross", gross)
                        .addValue("tax", toMoney(payAgg.get("tax_col")))
                        .addValue("discount", toMoney(payAgg.get("disc_tot")))
                        .addValue("refundAmt", refundAmt)
                        .addValue("netRevenue", netRevenue)
                        .addValue("upi", toMoney(payAgg.get("upi_rev")))
                        .addValue("card", toMoney(payAgg.get("card_rev")))
                        .addValue("nb", toMoney(payAgg.get("nb_rev")))
                        .addValue("cash", toMoney(payAgg.get("cash_rev")))
                        .addValue("capturedCnt", ((Number) payAgg.get("captured_cnt")).intValue())
                        .addValue("failedCnt", ((Number) payAgg.get("failed_cnt")).intValue())
                        .addValue("refundCnt", ((Number) rfdAgg.get("refund_cnt")).intValue())
        );
    }

    private int recomputeMonthlyLocationSummary(Long locationId, YearMonth ym) {
        LocalDate monthStart = ym.atDay(1);
        LocalDate monthEnd = ym.atEndOfMonth();
        String yearMonthStr = ym.format(YEAR_MONTH_FMT);

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("locationId", locationId)
                .addValue("monthStart", Date.valueOf(monthStart))
                .addValue("monthEnd", Date.valueOf(monthEnd));

        Map<String, Object> payStats = txJdbc.queryForMap(
                """
                SELECT
                    COALESCE(SUM(CASE WHEN p.payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN p.net_paid_inr ELSE 0 END), 0.00) AS gross_rev,
                    COALESCE(SUM(CASE WHEN p.payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN 1 ELSE 0 END), 0) AS captured_cnt,
                    COUNT(DISTINCT CASE WHEN p.payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN p.member_id END) AS paying_members,
                    COALESCE(MAX(l.total_capacity), 1) AS total_cap
                FROM locations l
                LEFT JOIN payments p
                  ON p.location_id = l.id
                 AND p.business_date_ist BETWEEN :monthStart AND :monthEnd
                WHERE l.id = :locationId
                """,
                params
        );

        Map<String, Object> rfdStats = txJdbc.queryForMap(
                """
                SELECT
                    COALESCE(SUM(CASE WHEN refund_status = 'PROCESSED' THEN refund_amount_inr ELSE 0 END), 0.00) AS refund_amt,
                    COALESCE(SUM(CASE WHEN refund_status = 'PROCESSED' THEN 1 ELSE 0 END), 0) AS refund_cnt
                FROM refunds
                WHERE location_id = :locationId
                  AND business_date_ist BETWEEN :monthStart AND :monthEnd
                """,
                params
        );

        BigDecimal gross = toMoney(payStats.get("gross_rev"));
        BigDecimal refundAmt = toMoney(rfdStats.get("refund_amt"));
        BigDecimal net = gross.subtract(refundAmt).setScale(2, RoundingMode.HALF_UP);
        int capturedCnt = ((Number) payStats.get("captured_cnt")).intValue();
        int refundCnt = ((Number) rfdStats.get("refund_cnt")).intValue();
        int payingMembers = ((Number) payStats.get("paying_members")).intValue();
        int capacity = Math.max(1, ((Number) payStats.get("total_cap")).intValue());

        BigDecimal avgTicket = capturedCnt > 0
                ? gross.divide(BigDecimal.valueOf(capturedCnt), 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal revPerCap = net.divide(BigDecimal.valueOf(capacity), 2, RoundingMode.HALF_UP);

        return rptJdbc.update(
                """
                INSERT INTO location_revenue_summary (
                    year_month, location_id, gross_revenue_inr, refund_amount_inr,
                    net_revenue_inr, avg_ticket_size_inr, captured_payment_count,
                    refund_count, active_paying_members, revenue_per_capacity_inr, last_synced_at
                ) VALUES (
                    :ym, :locationId, :gross, :refundAmt,
                    :net, :avgTicket, :capturedCnt,
                    :refundCnt, :payingMembers, :revPerCap, NOW()
                )
                ON CONFLICT (year_month, location_id) DO UPDATE SET
                    gross_revenue_inr        = EXCLUDED.gross_revenue_inr,
                    refund_amount_inr        = EXCLUDED.refund_amount_inr,
                    net_revenue_inr          = EXCLUDED.net_revenue_inr,
                    avg_ticket_size_inr      = EXCLUDED.avg_ticket_size_inr,
                    captured_payment_count   = EXCLUDED.captured_payment_count,
                    refund_count             = EXCLUDED.refund_count,
                    active_paying_members    = EXCLUDED.active_paying_members,
                    revenue_per_capacity_inr = EXCLUDED.revenue_per_capacity_inr,
                    last_synced_at           = NOW()
                """,
                new MapSqlParameterSource()
                        .addValue("ym", yearMonthStr)
                        .addValue("locationId", locationId)
                        .addValue("gross", gross)
                        .addValue("refundAmt", refundAmt)
                        .addValue("net", net)
                        .addValue("avgTicket", avgTicket)
                        .addValue("capturedCnt", capturedCnt)
                        .addValue("refundCnt", refundCnt)
                        .addValue("payingMembers", payingMembers)
                        .addValue("revPerCap", revPerCap)
        );
    }

    private BigDecimal toMoney(Object value) {
        if (value == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return ((BigDecimal) value).setScale(2, RoundingMode.HALF_UP);
    }

    private record LocationMonthKey(Long locationId, YearMonth yearMonth) {}
}
