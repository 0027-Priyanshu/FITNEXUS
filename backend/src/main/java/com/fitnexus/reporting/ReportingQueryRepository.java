package com.fitnexus.reporting;

import com.fitnexus.classmanagement.ClassCategory;
import com.fitnexus.common.format.IndianNumberFormatter;
import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.reporting.ReportingDtos.ClassAttendanceItem;
import com.fitnexus.reporting.ReportingDtos.LocationAttendanceItem;
import com.fitnexus.reporting.ReportingDtos.LocationMembershipItem;
import com.fitnexus.reporting.ReportingDtos.LocationRevenueItem;
import com.fitnexus.reporting.ReportingDtos.PeriodRevenueItem;
import com.fitnexus.reporting.ReportingDtos.RevenueGroupBy;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Analytical read-only JDBC repository querying {@code fitnexus_reporting} exclusively.
 */
@Repository
public class ReportingQueryRepository {

    private final NamedParameterJdbcTemplate reportingJdbc;

    public ReportingQueryRepository(
            @Qualifier("reportingNamedParameterJdbcTemplate") NamedParameterJdbcTemplate reportingJdbc) {
        this.reportingJdbc = reportingJdbc;
    }

    public Map<String, Object> fetchRevenueTotals(LocalDate startDate, LocalDate endDate, Long locationId) {
        MapSqlParameterSource params = baseParams(startDate, endDate, locationId);
        return reportingJdbc.queryForMap(
                """
                SELECT
                    COALESCE(SUM(gross_revenue_inr), 0.00) AS total_revenue,
                    COALESCE(SUM(refund_amount_inr), 0.00) AS total_refunds,
                    COALESCE(SUM(net_revenue_inr), 0.00)   AS net_revenue,
                    COALESCE(SUM(captured_payment_count), 0) AS tx_count,
                    COALESCE(SUM(refund_count), 0)           AS rfd_count,
                    MAX(last_synced_at)                      AS last_synced_at
                FROM daily_revenue_summary
                WHERE metric_date BETWEEN :startDate AND :endDate
                  AND (:locationId IS NULL OR location_id = :locationId)
                """,
                params
        );
    }

    public List<LocationRevenueItem> fetchRevenueByLocation(LocalDate startDate, LocalDate endDate, Long locationId) {
        return reportingJdbc.query(
                """
                SELECT
                    dl.location_id,
                    dl.location_code,
                    dl.location_name,
                    dl.city,
                    COALESCE(SUM(drs.gross_revenue_inr), 0.00) AS total_revenue,
                    COALESCE(SUM(drs.refund_amount_inr), 0.00) AS total_refunds,
                    COALESCE(SUM(drs.net_revenue_inr), 0.00)   AS net_revenue,
                    COALESCE(SUM(drs.captured_payment_count), 0) AS tx_count,
                    COALESCE(SUM(drs.refund_count), 0)           AS rfd_count
                FROM daily_revenue_summary drs
                JOIN dim_location dl ON dl.location_id = drs.location_id
                WHERE drs.metric_date BETWEEN :startDate AND :endDate
                  AND (:locationId IS NULL OR drs.location_id = :locationId)
                GROUP BY dl.location_id, dl.location_code, dl.location_name, dl.city
                ORDER BY net_revenue DESC, dl.location_code ASC
                """,
                baseParams(startDate, endDate, locationId),
                (rs, rowNum) -> LocationRevenueItem.of(
                        rs.getLong("location_id"),
                        rs.getString("location_code"),
                        rs.getString("location_name"),
                        rs.getString("city"),
                        scale2(rs.getBigDecimal("total_revenue")),
                        scale2(rs.getBigDecimal("total_refunds")),
                        scale2(rs.getBigDecimal("net_revenue")),
                        rs.getInt("tx_count"),
                        rs.getInt("rfd_count")
                )
        );
    }

    public long countRevenuePeriods(LocalDate startDate, LocalDate endDate, Long locationId, RevenueGroupBy groupBy) {
        String sql = switch (groupBy) {
            case DAY -> """
                    SELECT COUNT(DISTINCT metric_date)
                    FROM daily_revenue_summary
                    WHERE metric_date BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR location_id = :locationId)
                    """;
            case MONTH -> """
                    SELECT COUNT(DISTINCT dd.year_month)
                    FROM daily_revenue_summary drs
                    JOIN dim_date dd ON dd.date_key = drs.metric_date
                    WHERE drs.metric_date BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR drs.location_id = :locationId)
                    """;
            case LOCATION -> """
                    SELECT COUNT(DISTINCT location_id)
                    FROM daily_revenue_summary
                    WHERE metric_date BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR location_id = :locationId)
                    """;
        };
        Long count = reportingJdbc.queryForObject(sql, baseParams(startDate, endDate, locationId), Long.class);
        return count != null ? count : 0L;
    }

    public List<PeriodRevenueItem> fetchRevenuePeriods(
            LocalDate startDate, LocalDate endDate, Long locationId, RevenueGroupBy groupBy, int page, int size) {
        MapSqlParameterSource params = baseParams(startDate, endDate, locationId)
                .addValue("limit", size)
                .addValue("offset", (long) page * size);

        String sql = switch (groupBy) {
            case DAY -> """
                    SELECT
                        drs.metric_date::TEXT AS period_key,
                        TO_CHAR(drs.metric_date, 'DD/MM/YYYY') AS period_display,
                        MAX(dd.indian_fy_label) AS fy_label,
                        COALESCE(SUM(drs.gross_revenue_inr), 0.00) AS total_revenue,
                        COALESCE(SUM(drs.refund_amount_inr), 0.00) AS total_refunds,
                        COALESCE(SUM(drs.net_revenue_inr), 0.00)   AS net_revenue,
                        COALESCE(SUM(drs.captured_payment_count), 0) AS tx_count
                    FROM daily_revenue_summary drs
                    JOIN dim_date dd ON dd.date_key = drs.metric_date
                    WHERE drs.metric_date BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR drs.location_id = :locationId)
                    GROUP BY drs.metric_date
                    ORDER BY drs.metric_date DESC
                    LIMIT :limit OFFSET :offset
                    """;
            case MONTH -> """
                    SELECT
                        dd.year_month AS period_key,
                        MAX(dd.month_name) || ' ' || MAX(dd.calendar_year)::TEXT AS period_display,
                        MAX(dd.indian_fy_label) AS fy_label,
                        COALESCE(SUM(drs.gross_revenue_inr), 0.00) AS total_revenue,
                        COALESCE(SUM(drs.refund_amount_inr), 0.00) AS total_refunds,
                        COALESCE(SUM(drs.net_revenue_inr), 0.00)   AS net_revenue,
                        COALESCE(SUM(drs.captured_payment_count), 0) AS tx_count
                    FROM daily_revenue_summary drs
                    JOIN dim_date dd ON dd.date_key = drs.metric_date
                    WHERE drs.metric_date BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR drs.location_id = :locationId)
                    GROUP BY dd.year_month
                    ORDER BY dd.year_month DESC
                    LIMIT :limit OFFSET :offset
                    """;
            case LOCATION -> """
                    SELECT
                        dl.location_code AS period_key,
                        dl.location_name || ' (' || dl.city || ')' AS period_display,
                        '-' AS fy_label,
                        COALESCE(SUM(drs.gross_revenue_inr), 0.00) AS total_revenue,
                        COALESCE(SUM(drs.refund_amount_inr), 0.00) AS total_refunds,
                        COALESCE(SUM(drs.net_revenue_inr), 0.00)   AS net_revenue,
                        COALESCE(SUM(drs.captured_payment_count), 0) AS tx_count
                    FROM daily_revenue_summary drs
                    JOIN dim_location dl ON dl.location_id = drs.location_id
                    WHERE drs.metric_date BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR drs.location_id = :locationId)
                    GROUP BY dl.location_code, dl.location_name, dl.city
                    ORDER BY net_revenue DESC
                    LIMIT :limit OFFSET :offset
                    """;
        };

        return reportingJdbc.query(sql, params, (rs, rowNum) -> {
            BigDecimal totalRev = scale2(rs.getBigDecimal("total_revenue"));
            BigDecimal totalRfd = scale2(rs.getBigDecimal("total_refunds"));
            BigDecimal netRev = scale2(rs.getBigDecimal("net_revenue"));
            return new PeriodRevenueItem(
                    rs.getString("period_key"),
                    rs.getString("period_display"),
                    rs.getString("fy_label"),
                    totalRev,
                    IndianNumberFormatter.formatInr(totalRev),
                    totalRfd,
                    netRev,
                    IndianNumberFormatter.formatInr(netRev),
                    rs.getInt("tx_count")
            );
        });
    }

    public List<Map<String, Object>> fetchMembershipStatsByLocation(LocalDate startDate, LocalDate endDate, Long locationId) {
        return reportingJdbc.queryForList(
                """
                WITH latest_snap AS (
                    SELECT
                        ms.location_id,
                        COALESCE(SUM(ms.active_subscriptions), 0) AS active_cnt,
                        COALESCE(SUM(ms.expired_subscriptions), 0) AS expired_cnt,
                        COALESCE(SUM(ms.paused_subscriptions), 0) AS paused_cnt,
                        COALESCE(SUM(ms.monthly_recurring_value_inr), 0.00) AS mrr_inr,
                        MAX(ms.last_synced_at) AS snap_synced_at
                    FROM membership_summary ms
                    WHERE ms.snapshot_date = (SELECT MAX(snapshot_date) FROM membership_summary)
                      AND (:locationId IS NULL OR ms.location_id = :locationId)
                    GROUP BY ms.location_id
                ),
                lifecycle AS (
                    SELECT
                        mlm.location_id,
                        COALESCE(SUM(mlm.new_signups_count), 0) AS new_regs,
                        COALESCE(SUM(mlm.renewals_count), 0) AS renewals,
                        COALESCE(SUM(mlm.cancellations_count), 0) AS cancellations,
                        COALESCE(SUM(mlm.expirations_count), 0) AS expirations,
                        MAX(mlm.last_synced_at) AS life_synced_at
                    FROM membership_lifecycle_metrics mlm
                    WHERE mlm.metric_date BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR mlm.location_id = :locationId)
                    GROUP BY mlm.location_id
                )
                SELECT
                    dl.location_id,
                    dl.location_code,
                    dl.location_name,
                    dl.city,
                    COALESCE(ls.active_cnt, 0) AS active_cnt,
                    COALESCE(ls.expired_cnt, 0) AS expired_cnt,
                    COALESCE(ls.paused_cnt, 0) AS paused_cnt,
                    COALESCE(ls.mrr_inr, 0.00) AS mrr_inr,
                    COALESCE(lc.new_regs, 0) AS new_regs,
                    COALESCE(lc.renewals, 0) AS renewals,
                    COALESCE(lc.cancellations, 0) AS cancellations,
                    COALESCE(lc.expirations, 0) AS expirations,
                    GREATEST(ls.snap_synced_at, lc.life_synced_at) AS last_synced_at
                FROM dim_location dl
                LEFT JOIN latest_snap ls ON ls.location_id = dl.location_id
                LEFT JOIN lifecycle lc ON lc.location_id = dl.location_id
                WHERE (:locationId IS NULL OR dl.location_id = :locationId)
                  AND (ls.location_id IS NOT NULL OR lc.location_id IS NOT NULL)
                ORDER BY dl.location_code ASC
                """,
                baseParams(startDate, endDate, locationId)
        );
    }

    public List<LocationAttendanceItem> fetchAttendanceByLocation(
            LocalDate startDate, LocalDate endDate, Long locationId, ClassCategory category) {
        MapSqlParameterSource params = baseParams(startDate, endDate, locationId)
                .addValue("category", category != null ? category.name() : null, java.sql.Types.VARCHAR);

        return reportingJdbc.query(
                """
                SELECT
                    dl.location_id,
                    dl.location_code,
                    dl.location_name,
                    dl.city,
                    COALESCE(SUM(cas.sessions_conducted), 0) AS sessions,
                    COALESCE(SUM(cas.total_scheduled_capacity), 0) AS cap,
                    COALESCE(SUM(cas.total_bookings), 0) AS bookings,
                    COALESCE(SUM(cas.attended_count), 0) AS attended,
                    COALESCE(SUM(cas.cancelled_bookings), 0) AS cancelled,
                    COALESCE(SUM(cas.no_show_count), 0) AS no_shows,
                    COALESCE(SUM(cas.pending_bookings), 0) AS pending
                FROM class_attendance_summary cas
                JOIN dim_location dl ON dl.location_id = cas.location_id
                JOIN dim_fitness_class dfc ON dfc.fitness_class_id = cas.fitness_class_id
                WHERE cas.metric_date BETWEEN :startDate AND :endDate
                  AND (:locationId IS NULL OR cas.location_id = :locationId)
                  AND (:category IS NULL OR dfc.category = :category)
                GROUP BY dl.location_id, dl.location_code, dl.location_name, dl.city
                ORDER BY attended DESC, dl.location_code ASC
                """,
                params,
                (rs, rowNum) -> {
                    long cap = rs.getLong("cap");
                    long attended = rs.getLong("attended");
                    return new LocationAttendanceItem(
                            rs.getLong("location_id"),
                            rs.getString("location_code"),
                            rs.getString("location_name"),
                            rs.getString("city"),
                            rs.getLong("sessions"),
                            cap,
                            rs.getLong("bookings"),
                            attended,
                            rs.getLong("cancelled"),
                            rs.getLong("no_shows"),
                            rs.getLong("pending"),
                            computeBoundedPercentage(attended, cap)
                    );
                }
        );
    }

    public List<ClassAttendanceItem> fetchAttendanceByClass(
            LocalDate startDate, LocalDate endDate, Long locationId, ClassCategory category) {
        MapSqlParameterSource params = baseParams(startDate, endDate, locationId)
                .addValue("category", category != null ? category.name() : null, java.sql.Types.VARCHAR);

        return reportingJdbc.query(
                """
                SELECT
                    dfc.fitness_class_id,
                    dfc.class_code,
                    dfc.title,
                    dfc.category,
                    dfc.discipline,
                    dl.location_id,
                    dl.location_name,
                    COALESCE(SUM(cas.sessions_conducted), 0) AS sessions,
                    COALESCE(SUM(cas.total_scheduled_capacity), 0) AS cap,
                    COALESCE(SUM(cas.total_bookings), 0) AS bookings,
                    COALESCE(SUM(cas.attended_count), 0) AS attended,
                    COALESCE(SUM(cas.cancelled_bookings), 0) AS cancelled,
                    COALESCE(SUM(cas.no_show_count), 0) AS no_shows,
                    COALESCE(SUM(cas.pending_bookings), 0) AS pending
                FROM class_attendance_summary cas
                JOIN dim_fitness_class dfc ON dfc.fitness_class_id = cas.fitness_class_id
                JOIN dim_location dl ON dl.location_id = cas.location_id
                WHERE cas.metric_date BETWEEN :startDate AND :endDate
                  AND (:locationId IS NULL OR cas.location_id = :locationId)
                  AND (:category IS NULL OR dfc.category = :category)
                GROUP BY dfc.fitness_class_id, dfc.class_code, dfc.title, dfc.category, dfc.discipline,
                         dl.location_id, dl.location_name
                ORDER BY attended DESC, dfc.class_code ASC
                """,
                params,
                (rs, rowNum) -> {
                    long cap = rs.getLong("cap");
                    long attended = rs.getLong("attended");
                    return new ClassAttendanceItem(
                            rs.getLong("fitness_class_id"),
                            rs.getString("class_code"),
                            rs.getString("title"),
                            rs.getString("category"),
                            rs.getString("discipline"),
                            rs.getLong("location_id"),
                            rs.getString("location_name"),
                            rs.getLong("sessions"),
                            cap,
                            rs.getLong("bookings"),
                            attended,
                            rs.getLong("cancelled"),
                            rs.getLong("no_shows"),
                            rs.getLong("pending"),
                            computeBoundedPercentage(attended, cap)
                    );
                }
        );
    }

    public String fetchLastAttendanceSyncIst(LocalDate startDate, LocalDate endDate, Long locationId) {
        Timestamp ts = reportingJdbc.queryForObject(
                """
                SELECT MAX(last_synced_at)
                FROM class_attendance_summary
                WHERE metric_date BETWEEN :startDate AND :endDate
                  AND (:locationId IS NULL OR location_id = :locationId)
                """,
                baseParams(startDate, endDate, locationId),
                Timestamp.class
        );
        return ts != null ? IndiaTimeUtils.formatTimestampIst(ts.toInstant()) : null;
    }

    public static BigDecimal computeBoundedPercentage(long numerator, long denominator) {
        if (denominator <= 0 || numerator <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(numerator)
                .multiply(new BigDecimal("100.00"))
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP)
                .min(new BigDecimal("100.00"));
    }

    public static BigDecimal scale2(BigDecimal val) {
        return (val != null ? val : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    private MapSqlParameterSource baseParams(LocalDate startDate, LocalDate endDate, Long locationId) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("startDate", Date.valueOf(startDate));
        params.addValue("endDate", Date.valueOf(endDate));
        params.addValue("locationId", locationId, java.sql.Types.BIGINT);
        return params;
    }
}
