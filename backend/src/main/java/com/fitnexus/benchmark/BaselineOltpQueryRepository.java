package com.fitnexus.benchmark;

import com.fitnexus.classmanagement.ClassCategory;
import com.fitnexus.common.format.IndianNumberFormatter;
import com.fitnexus.reporting.ReportingDtos.ClassAttendanceItem;
import com.fitnexus.reporting.ReportingDtos.LocationAttendanceItem;
import com.fitnexus.reporting.ReportingDtos.LocationRevenueItem;
import com.fitnexus.reporting.ReportingDtos.PeriodRevenueItem;
import com.fitnexus.reporting.ReportingDtos.RevenueGroupBy;
import com.fitnexus.reporting.ReportingQueryRepository;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Types;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Controlled benchmark-only repository executing equivalent analytical aggregations directly
 * against normalized {@code fitnexus_transactional} (OLTP) tables.
 * Activated ONLY when the {@code benchmark} Spring profile is explicitly enabled.
 */
@Repository
@Profile("benchmark")
public class BaselineOltpQueryRepository {

    private final NamedParameterJdbcTemplate txJdbc;

    public BaselineOltpQueryRepository(
            @Qualifier("transactionalNamedParameterJdbcTemplate") NamedParameterJdbcTemplate txJdbc) {
        this.txJdbc = txJdbc;
    }

    public Map<String, Object> fetchRevenueTotals(LocalDate startDate, LocalDate endDate, Long locationId) {
        return txJdbc.queryForMap(
                """
                WITH pay AS (
                    SELECT
                        COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN net_paid_inr ELSE 0 END), 0.00) AS total_revenue,
                        COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN 1 ELSE 0 END), 0) AS tx_count
                    FROM payments
                    WHERE business_date_ist BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR location_id = :locationId)
                ),
                rfd AS (
                    SELECT
                        COALESCE(SUM(CASE WHEN refund_status = 'PROCESSED' THEN refund_amount_inr ELSE 0 END), 0.00) AS total_refunds,
                        COALESCE(SUM(CASE WHEN refund_status = 'PROCESSED' THEN 1 ELSE 0 END), 0) AS rfd_count
                    FROM refunds
                    WHERE business_date_ist BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR location_id = :locationId)
                )
                SELECT
                    pay.total_revenue,
                    rfd.total_refunds,
                    (pay.total_revenue - rfd.total_refunds) AS net_revenue,
                    pay.tx_count,
                    rfd.rfd_count
                FROM pay CROSS JOIN rfd
                """,
                baseParams(startDate, endDate, locationId)
        );
    }

    public List<LocationRevenueItem> fetchRevenueByLocation(LocalDate startDate, LocalDate endDate, Long locationId) {
        return txJdbc.query(
                """
                WITH pay AS (
                    SELECT location_id,
                           COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN net_paid_inr ELSE 0 END), 0.00) AS total_revenue,
                           COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN 1 ELSE 0 END), 0) AS tx_count
                    FROM payments
                    WHERE business_date_ist BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR location_id = :locationId)
                    GROUP BY location_id
                ),
                rfd AS (
                    SELECT location_id,
                           COALESCE(SUM(CASE WHEN refund_status = 'PROCESSED' THEN refund_amount_inr ELSE 0 END), 0.00) AS total_refunds,
                           COALESCE(SUM(CASE WHEN refund_status = 'PROCESSED' THEN 1 ELSE 0 END), 0) AS rfd_count
                    FROM refunds
                    WHERE business_date_ist BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR location_id = :locationId)
                    GROUP BY location_id
                )
                SELECT
                    l.id AS location_id,
                    l.code AS location_code,
                    l.name AS location_name,
                    l.city,
                    COALESCE(pay.total_revenue, 0.00) AS total_revenue,
                    COALESCE(rfd.total_refunds, 0.00) AS total_refunds,
                    (COALESCE(pay.total_revenue, 0.00) - COALESCE(rfd.total_refunds, 0.00)) AS net_revenue,
                    COALESCE(pay.tx_count, 0) AS tx_count,
                    COALESCE(rfd.rfd_count, 0) AS rfd_count
                FROM locations l
                LEFT JOIN pay ON pay.location_id = l.id
                LEFT JOIN rfd ON rfd.location_id = l.id
                WHERE (:locationId IS NULL OR l.id = :locationId)
                  AND (pay.location_id IS NOT NULL OR rfd.location_id IS NOT NULL)
                ORDER BY net_revenue DESC, l.code ASC
                """,
                baseParams(startDate, endDate, locationId),
                (rs, rowNum) -> LocationRevenueItem.of(
                        rs.getLong("location_id"),
                        rs.getString("location_code"),
                        rs.getString("location_name"),
                        rs.getString("city"),
                        ReportingQueryRepository.scale2(rs.getBigDecimal("total_revenue")),
                        ReportingQueryRepository.scale2(rs.getBigDecimal("total_refunds")),
                        ReportingQueryRepository.scale2(rs.getBigDecimal("net_revenue")),
                        rs.getInt("tx_count"),
                        rs.getInt("rfd_count")
                )
        );
    }

    public long countRevenuePeriods(LocalDate startDate, LocalDate endDate, Long locationId, RevenueGroupBy groupBy) {
        String sql = switch (groupBy) {
            case DAY -> """
                    SELECT COUNT(*) FROM (
                        SELECT business_date_ist FROM payments
                        WHERE business_date_ist BETWEEN :startDate AND :endDate
                          AND (:locationId IS NULL OR location_id = :locationId)
                        UNION
                        SELECT business_date_ist FROM refunds
                        WHERE business_date_ist BETWEEN :startDate AND :endDate
                          AND (:locationId IS NULL OR location_id = :locationId)
                    ) d
                    """;
            case MONTH -> """
                    SELECT COUNT(*) FROM (
                        SELECT TO_CHAR(business_date_ist, 'YYYY-MM') AS ym FROM payments
                        WHERE business_date_ist BETWEEN :startDate AND :endDate
                          AND (:locationId IS NULL OR location_id = :locationId)
                        UNION
                        SELECT TO_CHAR(business_date_ist, 'YYYY-MM') AS ym FROM refunds
                        WHERE business_date_ist BETWEEN :startDate AND :endDate
                          AND (:locationId IS NULL OR location_id = :locationId)
                    ) m
                    """;
            case LOCATION -> """
                    SELECT COUNT(*) FROM (
                        SELECT location_id FROM payments
                        WHERE business_date_ist BETWEEN :startDate AND :endDate
                          AND (:locationId IS NULL OR location_id = :locationId)
                        UNION
                        SELECT location_id FROM refunds
                        WHERE business_date_ist BETWEEN :startDate AND :endDate
                          AND (:locationId IS NULL OR location_id = :locationId)
                    ) l
                    """;
        };
        Long count = txJdbc.queryForObject(sql, baseParams(startDate, endDate, locationId), Long.class);
        return count != null ? count : 0L;
    }

    public List<PeriodRevenueItem> fetchRevenuePeriods(
            LocalDate startDate, LocalDate endDate, Long locationId, RevenueGroupBy groupBy, int page, int size) {
        MapSqlParameterSource params = baseParams(startDate, endDate, locationId)
                .addValue("limit", size)
                .addValue("offset", (long) page * size);

        String sql = switch (groupBy) {
            case DAY -> """
                    WITH pay AS (
                        SELECT business_date_ist AS dt,
                               COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN net_paid_inr ELSE 0 END), 0.00) AS total_revenue,
                               COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN 1 ELSE 0 END), 0) AS tx_count
                        FROM payments
                        WHERE business_date_ist BETWEEN :startDate AND :endDate
                          AND (:locationId IS NULL OR location_id = :locationId)
                        GROUP BY business_date_ist
                    ),
                    rfd AS (
                        SELECT business_date_ist AS dt,
                               COALESCE(SUM(CASE WHEN refund_status = 'PROCESSED' THEN refund_amount_inr ELSE 0 END), 0.00) AS total_refunds
                        FROM refunds
                        WHERE business_date_ist BETWEEN :startDate AND :endDate
                          AND (:locationId IS NULL OR location_id = :locationId)
                        GROUP BY business_date_ist
                    ),
                    all_dt AS (
                        SELECT dt FROM pay UNION SELECT dt FROM rfd
                    )
                    SELECT
                        ad.dt::TEXT AS period_key,
                        TO_CHAR(ad.dt, 'DD/MM/YYYY') AS period_display,
                        'FY ' || (CASE WHEN EXTRACT(MONTH FROM ad.dt) >= 4 THEN EXTRACT(YEAR FROM ad.dt)::INT ELSE EXTRACT(YEAR FROM ad.dt)::INT - 1 END)
                            || '-' || RIGHT((CASE WHEN EXTRACT(MONTH FROM ad.dt) >= 4 THEN EXTRACT(YEAR FROM ad.dt)::INT + 1 ELSE EXTRACT(YEAR FROM ad.dt)::INT END)::TEXT, 2) AS fy_label,
                        COALESCE(pay.total_revenue, 0.00) AS total_revenue,
                        COALESCE(rfd.total_refunds, 0.00) AS total_refunds,
                        (COALESCE(pay.total_revenue, 0.00) - COALESCE(rfd.total_refunds, 0.00)) AS net_revenue,
                        COALESCE(pay.tx_count, 0) AS tx_count
                    FROM all_dt ad
                    LEFT JOIN pay ON pay.dt = ad.dt
                    LEFT JOIN rfd ON rfd.dt = ad.dt
                    ORDER BY ad.dt DESC
                    LIMIT :limit OFFSET :offset
                    """;
            case MONTH -> """
                    WITH pay AS (
                        SELECT TO_CHAR(business_date_ist, 'YYYY-MM') AS ym,
                               MIN(business_date_ist) AS sample_dt,
                               COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN net_paid_inr ELSE 0 END), 0.00) AS total_revenue,
                               COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN 1 ELSE 0 END), 0) AS tx_count
                        FROM payments
                        WHERE business_date_ist BETWEEN :startDate AND :endDate
                          AND (:locationId IS NULL OR location_id = :locationId)
                        GROUP BY TO_CHAR(business_date_ist, 'YYYY-MM')
                    ),
                    rfd AS (
                        SELECT TO_CHAR(business_date_ist, 'YYYY-MM') AS ym,
                               MIN(business_date_ist) AS sample_dt,
                               COALESCE(SUM(CASE WHEN refund_status = 'PROCESSED' THEN refund_amount_inr ELSE 0 END), 0.00) AS total_refunds
                        FROM refunds
                        WHERE business_date_ist BETWEEN :startDate AND :endDate
                          AND (:locationId IS NULL OR location_id = :locationId)
                        GROUP BY TO_CHAR(business_date_ist, 'YYYY-MM')
                    ),
                    all_ym AS (
                        SELECT ym, MIN(sample_dt) AS sample_dt FROM (
                            SELECT ym, sample_dt FROM pay UNION ALL SELECT ym, sample_dt FROM rfd
                        ) s GROUP BY ym
                    )
                    SELECT
                        ay.ym AS period_key,
                        TRIM(TO_CHAR(ay.sample_dt, 'Month')) || ' ' || EXTRACT(YEAR FROM ay.sample_dt)::INT::TEXT AS period_display,
                        'FY ' || (CASE WHEN EXTRACT(MONTH FROM ay.sample_dt) >= 4 THEN EXTRACT(YEAR FROM ay.sample_dt)::INT ELSE EXTRACT(YEAR FROM ay.sample_dt)::INT - 1 END)
                            || '-' || RIGHT((CASE WHEN EXTRACT(MONTH FROM ay.sample_dt) >= 4 THEN EXTRACT(YEAR FROM ay.sample_dt)::INT + 1 ELSE EXTRACT(YEAR FROM ay.sample_dt)::INT END)::TEXT, 2) AS fy_label,
                        COALESCE(pay.total_revenue, 0.00) AS total_revenue,
                        COALESCE(rfd.total_refunds, 0.00) AS total_refunds,
                        (COALESCE(pay.total_revenue, 0.00) - COALESCE(rfd.total_refunds, 0.00)) AS net_revenue,
                        COALESCE(pay.tx_count, 0) AS tx_count
                    FROM all_ym ay
                    LEFT JOIN pay ON pay.ym = ay.ym
                    LEFT JOIN rfd ON rfd.ym = ay.ym
                    ORDER BY ay.ym DESC
                    LIMIT :limit OFFSET :offset
                    """;
            case LOCATION -> """
                    WITH pay AS (
                        SELECT location_id,
                               COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN net_paid_inr ELSE 0 END), 0.00) AS total_revenue,
                               COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN 1 ELSE 0 END), 0) AS tx_count
                        FROM payments
                        WHERE business_date_ist BETWEEN :startDate AND :endDate
                          AND (:locationId IS NULL OR location_id = :locationId)
                        GROUP BY location_id
                    ),
                    rfd AS (
                        SELECT location_id,
                               COALESCE(SUM(CASE WHEN refund_status = 'PROCESSED' THEN refund_amount_inr ELSE 0 END), 0.00) AS total_refunds
                        FROM refunds
                        WHERE business_date_ist BETWEEN :startDate AND :endDate
                          AND (:locationId IS NULL OR location_id = :locationId)
                        GROUP BY location_id
                    )
                    SELECT
                        l.code AS period_key,
                        l.name || ' (' || l.city || ')' AS period_display,
                        '-' AS fy_label,
                        COALESCE(pay.total_revenue, 0.00) AS total_revenue,
                        COALESCE(rfd.total_refunds, 0.00) AS total_refunds,
                        (COALESCE(pay.total_revenue, 0.00) - COALESCE(rfd.total_refunds, 0.00)) AS net_revenue,
                        COALESCE(pay.tx_count, 0) AS tx_count
                    FROM locations l
                    LEFT JOIN pay ON pay.location_id = l.id
                    LEFT JOIN rfd ON rfd.location_id = l.id
                    WHERE (:locationId IS NULL OR l.id = :locationId)
                      AND (pay.location_id IS NOT NULL OR rfd.location_id IS NOT NULL)
                    ORDER BY net_revenue DESC
                    LIMIT :limit OFFSET :offset
                    """;
        };

        return txJdbc.query(sql, params, (rs, rowNum) -> {
            BigDecimal totalRev = ReportingQueryRepository.scale2(rs.getBigDecimal("total_revenue"));
            BigDecimal totalRfd = ReportingQueryRepository.scale2(rs.getBigDecimal("total_refunds"));
            BigDecimal netRev = ReportingQueryRepository.scale2(rs.getBigDecimal("net_revenue"));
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
        return txJdbc.queryForList(
                """
                WITH snap AS (
                    SELECT
                        s.location_id,
                        COALESCE(SUM(CASE WHEN s.status = 'ACTIVE' THEN 1 ELSE 0 END), 0) AS active_cnt,
                        COALESCE(SUM(CASE WHEN s.status = 'EXPIRED' THEN 1 ELSE 0 END), 0) AS expired_cnt,
                        COALESCE(SUM(CASE WHEN s.status = 'PAUSED' THEN 1 ELSE 0 END), 0) AS paused_cnt,
                        COALESCE(SUM(CASE WHEN s.status = 'ACTIVE'
                                          THEN (s.agreed_price_inr * 30.0 / GREATEST(p.duration_days, 1))
                                          ELSE 0 END), 0.00) AS mrr_inr
                    FROM member_subscriptions s
                    JOIN membership_plans p ON p.id = s.plan_id
                    WHERE (:locationId IS NULL OR s.location_id = :locationId)
                    GROUP BY s.location_id
                ),
                lifecycle AS (
                    SELECT
                        s.location_id,
                        COALESCE(SUM(CASE WHEN s.start_date BETWEEN :startDate AND :endDate AND s.is_renewal = FALSE THEN 1 ELSE 0 END), 0) AS new_regs,
                        COALESCE(SUM(CASE WHEN s.start_date BETWEEN :startDate AND :endDate AND s.is_renewal = TRUE THEN 1 ELSE 0 END), 0) AS renewals,
                        COALESCE(SUM(CASE WHEN s.status = 'CANCELLED' AND s.cancelled_at IS NOT NULL
                                           AND (s.cancelled_at AT TIME ZONE 'Asia/Kolkata')::date BETWEEN :startDate AND :endDate THEN 1 ELSE 0 END), 0) AS cancellations,
                        COALESCE(SUM(CASE WHEN s.status = 'EXPIRED' AND s.end_date BETWEEN :startDate AND :endDate THEN 1 ELSE 0 END), 0) AS expirations
                    FROM member_subscriptions s
                    WHERE (:locationId IS NULL OR s.location_id = :locationId)
                    GROUP BY s.location_id
                )
                SELECT
                    l.id AS location_id,
                    l.code AS location_code,
                    l.name AS location_name,
                    l.city,
                    COALESCE(sn.active_cnt, 0) AS active_cnt,
                    COALESCE(sn.expired_cnt, 0) AS expired_cnt,
                    COALESCE(sn.paused_cnt, 0) AS paused_cnt,
                    COALESCE(sn.mrr_inr, 0.00) AS mrr_inr,
                    COALESCE(lc.new_regs, 0) AS new_regs,
                    COALESCE(lc.renewals, 0) AS renewals,
                    COALESCE(lc.cancellations, 0) AS cancellations,
                    COALESCE(lc.expirations, 0) AS expirations
                FROM locations l
                LEFT JOIN snap sn ON sn.location_id = l.id
                LEFT JOIN lifecycle lc ON lc.location_id = l.id
                WHERE (:locationId IS NULL OR l.id = :locationId)
                  AND (sn.location_id IS NOT NULL OR lc.location_id IS NOT NULL)
                ORDER BY l.code ASC
                """,
                baseParams(startDate, endDate, locationId)
        );
    }

    public List<LocationAttendanceItem> fetchAttendanceByLocation(
            LocalDate startDate, LocalDate endDate, Long locationId, ClassCategory category) {
        MapSqlParameterSource params = baseParams(startDate, endDate, locationId)
                .addValue("category", category != null ? category.name() : null, Types.VARCHAR);

        return txJdbc.query(
                """
                WITH sched_agg AS (
                    SELECT
                        s.location_id,
                        s.fitness_class_id,
                        COUNT(DISTINCT CASE WHEN s.schedule_status <> 'CANCELLED' THEN s.id END) AS sessions,
                        COALESCE(SUM(CASE WHEN s.schedule_status <> 'CANCELLED' THEN s.max_capacity ELSE 0 END), 0) AS cap
                    FROM class_schedules s
                    JOIN fitness_classes fc ON fc.id = s.fitness_class_id
                    WHERE s.session_date_ist BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR s.location_id = :locationId)
                      AND (:category IS NULL OR fc.category = :category)
                    GROUP BY s.location_id, s.fitness_class_id
                ),
                book_agg AS (
                    SELECT
                        s.location_id,
                        s.fitness_class_id,
                        COUNT(cb.id) AS bookings,
                        COALESCE(SUM(CASE WHEN cb.booking_status = 'ATTENDED' THEN 1 ELSE 0 END), 0) AS book_attended,
                        COALESCE(SUM(CASE WHEN cb.booking_status = 'CANCELLED' THEN 1 ELSE 0 END), 0) AS cancelled,
                        COALESCE(SUM(CASE WHEN cb.booking_status = 'NO_SHOW' THEN 1 ELSE 0 END), 0) AS no_shows,
                        COALESCE(SUM(CASE WHEN cb.booking_status = 'BOOKED' THEN 1 ELSE 0 END), 0) AS pending
                    FROM class_schedules s
                    JOIN fitness_classes fc ON fc.id = s.fitness_class_id
                    LEFT JOIN class_bookings cb ON cb.schedule_id = s.id
                    WHERE s.session_date_ist BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR s.location_id = :locationId)
                      AND (:category IS NULL OR fc.category = :category)
                    GROUP BY s.location_id, s.fitness_class_id
                ),
                phys_agg AS (
                    SELECT
                        s.location_id,
                        s.fitness_class_id,
                        COUNT(ar.id) AS phys_attended
                    FROM class_schedules s
                    JOIN fitness_classes fc ON fc.id = s.fitness_class_id
                    LEFT JOIN attendance_records ar ON ar.schedule_id = s.id AND ar.attendance_status <> 'VOIDED'
                    WHERE s.session_date_ist BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR s.location_id = :locationId)
                      AND (:category IS NULL OR fc.category = :category)
                    GROUP BY s.location_id, s.fitness_class_id
                ),
                class_daily AS (
                    SELECT
                        sa.location_id,
                        sa.fitness_class_id,
                        sa.sessions,
                        sa.cap,
                        COALESCE(ba.bookings, 0) AS bookings,
                        GREATEST(COALESCE(ba.book_attended, 0), COALESCE(pa.phys_attended, 0)) AS attended,
                        COALESCE(ba.cancelled, 0) AS cancelled,
                        COALESCE(ba.no_shows, 0) AS no_shows,
                        COALESCE(ba.pending, 0) AS pending
                    FROM sched_agg sa
                    LEFT JOIN book_agg ba ON ba.location_id = sa.location_id AND ba.fitness_class_id = sa.fitness_class_id
                    LEFT JOIN phys_agg pa ON pa.location_id = sa.location_id AND pa.fitness_class_id = sa.fitness_class_id
                )
                SELECT
                    l.id AS location_id,
                    l.code AS location_code,
                    l.name AS location_name,
                    l.city,
                    COALESCE(SUM(cd.sessions), 0) AS sessions,
                    COALESCE(SUM(cd.cap), 0) AS cap,
                    COALESCE(SUM(cd.bookings), 0) AS bookings,
                    COALESCE(SUM(cd.attended), 0) AS attended,
                    COALESCE(SUM(cd.cancelled), 0) AS cancelled,
                    COALESCE(SUM(cd.no_shows), 0) AS no_shows,
                    COALESCE(SUM(cd.pending), 0) AS pending
                FROM class_daily cd
                JOIN locations l ON l.id = cd.location_id
                GROUP BY l.id, l.code, l.name, l.city
                ORDER BY attended DESC, l.code ASC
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
                            ReportingQueryRepository.computeBoundedPercentage(attended, cap)
                    );
                }
        );
    }

    public List<ClassAttendanceItem> fetchAttendanceByClass(
            LocalDate startDate, LocalDate endDate, Long locationId, ClassCategory category) {
        MapSqlParameterSource params = baseParams(startDate, endDate, locationId)
                .addValue("category", category != null ? category.name() : null, Types.VARCHAR);

        return txJdbc.query(
                """
                WITH sched_agg AS (
                    SELECT
                        s.location_id,
                        s.fitness_class_id,
                        COUNT(DISTINCT CASE WHEN s.schedule_status <> 'CANCELLED' THEN s.id END) AS sessions,
                        COALESCE(SUM(CASE WHEN s.schedule_status <> 'CANCELLED' THEN s.max_capacity ELSE 0 END), 0) AS cap
                    FROM class_schedules s
                    JOIN fitness_classes fc ON fc.id = s.fitness_class_id
                    WHERE s.session_date_ist BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR s.location_id = :locationId)
                      AND (:category IS NULL OR fc.category = :category)
                    GROUP BY s.location_id, s.fitness_class_id
                ),
                book_agg AS (
                    SELECT
                        s.location_id,
                        s.fitness_class_id,
                        COUNT(cb.id) AS bookings,
                        COALESCE(SUM(CASE WHEN cb.booking_status = 'ATTENDED' THEN 1 ELSE 0 END), 0) AS book_attended,
                        COALESCE(SUM(CASE WHEN cb.booking_status = 'CANCELLED' THEN 1 ELSE 0 END), 0) AS cancelled,
                        COALESCE(SUM(CASE WHEN cb.booking_status = 'NO_SHOW' THEN 1 ELSE 0 END), 0) AS no_shows,
                        COALESCE(SUM(CASE WHEN cb.booking_status = 'BOOKED' THEN 1 ELSE 0 END), 0) AS pending
                    FROM class_schedules s
                    JOIN fitness_classes fc ON fc.id = s.fitness_class_id
                    LEFT JOIN class_bookings cb ON cb.schedule_id = s.id
                    WHERE s.session_date_ist BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR s.location_id = :locationId)
                      AND (:category IS NULL OR fc.category = :category)
                    GROUP BY s.location_id, s.fitness_class_id
                ),
                phys_agg AS (
                    SELECT
                        s.location_id,
                        s.fitness_class_id,
                        COUNT(ar.id) AS phys_attended
                    FROM class_schedules s
                    JOIN fitness_classes fc ON fc.id = s.fitness_class_id
                    LEFT JOIN attendance_records ar ON ar.schedule_id = s.id AND ar.attendance_status <> 'VOIDED'
                    WHERE s.session_date_ist BETWEEN :startDate AND :endDate
                      AND (:locationId IS NULL OR s.location_id = :locationId)
                      AND (:category IS NULL OR fc.category = :category)
                    GROUP BY s.location_id, s.fitness_class_id
                )
                SELECT
                    fc.id AS fitness_class_id,
                    fc.class_code,
                    fc.title,
                    fc.category,
                    fc.discipline,
                    l.id AS location_id,
                    l.name AS location_name,
                    sa.sessions,
                    sa.cap,
                    COALESCE(ba.bookings, 0) AS bookings,
                    GREATEST(COALESCE(ba.book_attended, 0), COALESCE(pa.phys_attended, 0)) AS attended,
                    COALESCE(ba.cancelled, 0) AS cancelled,
                    COALESCE(ba.no_shows, 0) AS no_shows,
                    COALESCE(ba.pending, 0) AS pending
                FROM sched_agg sa
                JOIN fitness_classes fc ON fc.id = sa.fitness_class_id
                JOIN locations l ON l.id = sa.location_id
                LEFT JOIN book_agg ba ON ba.location_id = sa.location_id AND ba.fitness_class_id = sa.fitness_class_id
                LEFT JOIN phys_agg pa ON pa.location_id = sa.location_id AND pa.fitness_class_id = sa.fitness_class_id
                ORDER BY attended DESC, fc.class_code ASC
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
                            ReportingQueryRepository.computeBoundedPercentage(attended, cap)
                    );
                }
        );
    }

    private MapSqlParameterSource baseParams(LocalDate startDate, LocalDate endDate, Long locationId) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("startDate", Date.valueOf(startDate));
        params.addValue("endDate", Date.valueOf(endDate));
        params.addValue("locationId", locationId, Types.BIGINT);
        return params;
    }
}
