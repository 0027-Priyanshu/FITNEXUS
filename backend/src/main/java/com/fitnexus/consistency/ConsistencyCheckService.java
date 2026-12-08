package com.fitnexus.consistency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.consistency.ConsistencyModels.BucketDiscrepancy;
import com.fitnexus.consistency.ConsistencyModels.ConsistencyHistoryEntry;
import com.fitnexus.consistency.ConsistencyModels.ConsistencyReport;
import com.fitnexus.consistency.ConsistencyModels.DomainCheckResult;
import com.fitnexus.synchronization.EtlModels.DirtyBucketKey;
import com.fitnexus.synchronization.EtlSynchronizationService;
import com.fitnexus.synchronization.MembershipSyncProcessor;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Verifies bucket-level consistency between {@code fitnexus_transactional} (OLTP) and
 * {@code fitnexus_reporting} (OLAP), logs discrepancies, and performs targeted auto-healing.
 */
@Service
public class ConsistencyCheckService {

    private static final BigDecimal MONEY_TOLERANCE = new BigDecimal("0.00");

    private final NamedParameterJdbcTemplate txJdbc;
    private final NamedParameterJdbcTemplate rptJdbc;
    private final EtlSynchronizationService synchronizationService;
    private final MembershipSyncProcessor membershipSyncProcessor;
    private final ObjectMapper objectMapper;

    public ConsistencyCheckService(
            @Qualifier("transactionalNamedParameterJdbcTemplate") NamedParameterJdbcTemplate txJdbc,
            @Qualifier("reportingNamedParameterJdbcTemplate") NamedParameterJdbcTemplate rptJdbc,
            EtlSynchronizationService synchronizationService,
            MembershipSyncProcessor membershipSyncProcessor,
            ObjectMapper objectMapper) {
        this.txJdbc = txJdbc;
        this.rptJdbc = rptJdbc;
        this.synchronizationService = synchronizationService;
        this.membershipSyncProcessor = membershipSyncProcessor;
        this.objectMapper = objectMapper;
    }

    public ConsistencyReport runCheck(LocalDate startDate, LocalDate endDate, boolean autoHeal) {
        Instant now = Instant.now();
        Set<DirtyBucketKey> revenueHeal = new LinkedHashSet<>();
        Set<DirtyBucketKey> membershipHeal = new LinkedHashSet<>();
        Set<DirtyBucketKey> attendanceHeal = new LinkedHashSet<>();
        Set<DirtyBucketKey> utilizationHeal = new LinkedHashSet<>();

        DomainCheckResult revenueResult = checkRevenue(startDate, endDate, revenueHeal);
        DomainCheckResult membershipStatusResult = checkMembershipSnapshot(endDate);
        DomainCheckResult membershipLifecycleResult = checkMembershipLifecycle(startDate, endDate, membershipHeal);
        DomainCheckResult attendanceResult = checkBookingsAndAttendance(
                startDate, endDate, attendanceHeal, utilizationHeal);

        if (autoHeal) {
            boolean needsHeal = !revenueHeal.isEmpty() || !membershipHeal.isEmpty()
                    || !attendanceHeal.isEmpty() || !utilizationHeal.isEmpty();
            if (needsHeal) {
                synchronizationService.healDirtyBuckets(
                        revenueHeal, membershipHeal, attendanceHeal, utilizationHeal);
            }
            if (membershipStatusResult.driftDetected()) {
                healMembershipSnapshots();
            }

            if (revenueResult.driftDetected()) {
                revenueHeal.clear();
                revenueResult = withRemediation(checkRevenue(startDate, endDate, revenueHeal));
            }
            if (membershipStatusResult.driftDetected()) {
                membershipStatusResult = withRemediation(checkMembershipSnapshot(endDate));
            }
            if (membershipLifecycleResult.driftDetected()) {
                membershipHeal.clear();
                membershipLifecycleResult = withRemediation(
                        checkMembershipLifecycle(startDate, endDate, membershipHeal));
            }
            if (attendanceResult.driftDetected()) {
                attendanceHeal.clear();
                utilizationHeal.clear();
                attendanceResult = withRemediation(
                        checkBookingsAndAttendance(startDate, endDate, attendanceHeal, utilizationHeal));
            }
        }

        List<DomainCheckResult> results = List.of(
                revenueResult, membershipStatusResult, membershipLifecycleResult, attendanceResult);
        for (DomainCheckResult res : results) {
            persistCheckLog(now, startDate, endDate, res);
        }

        boolean healthy = results.stream().noneMatch(DomainCheckResult::driftDetected);
        return new ConsistencyReport(
                startDate,
                endDate,
                IndiaTimeUtils.formatTimestampIst(now),
                healthy,
                autoHeal,
                results
        );
    }

    public List<ConsistencyHistoryEntry> getHistory(int limit) {
        return rptJdbc.query(
                """
                SELECT check_id, checked_at, domain_name, window_start_date, window_end_date,
                       oltp_control_value, olap_control_value, discrepancy_count,
                       drift_detected, remediation_status, details_json
                FROM consistency_check_log
                ORDER BY check_id DESC
                LIMIT :limit
                """,
                Map.of("limit", limit),
                (rs, rowNum) -> new ConsistencyHistoryEntry(
                        rs.getLong("check_id"),
                        IndiaTimeUtils.formatTimestampIst(rs.getTimestamp("checked_at").toInstant()),
                        rs.getString("domain_name"),
                        rs.getDate("window_start_date").toLocalDate(),
                        rs.getDate("window_end_date").toLocalDate(),
                        rs.getBigDecimal("oltp_control_value"),
                        rs.getBigDecimal("olap_control_value"),
                        rs.getInt("discrepancy_count"),
                        rs.getBoolean("drift_detected"),
                        rs.getString("remediation_status"),
                        rs.getString("details_json")
                )
        );
    }

    private DomainCheckResult checkRevenue(LocalDate startDate, LocalDate endDate, Set<DirtyBucketKey> dirtyOut) {
        MapSqlParameterSource params = dateParams(startDate, endDate);

        Map<DirtyBucketKey, RevenueBucketVal> oltpBuckets = new HashMap<>();
        txJdbc.query(
                """
                WITH pay AS (
                    SELECT location_id, business_date_ist AS dt,
                           COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN net_paid_inr ELSE 0 END), 0.00) AS gross_rev,
                           COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN 1 ELSE 0 END), 0) AS pay_cnt
                    FROM payments
                    WHERE business_date_ist BETWEEN :startDate AND :endDate
                    GROUP BY location_id, business_date_ist
                ),
                rfd AS (
                    SELECT location_id, business_date_ist AS dt,
                           COALESCE(SUM(CASE WHEN refund_status = 'PROCESSED' THEN refund_amount_inr ELSE 0 END), 0.00) AS rfd_amt,
                           COALESCE(SUM(CASE WHEN refund_status = 'PROCESSED' THEN 1 ELSE 0 END), 0) AS rfd_cnt
                    FROM refunds
                    WHERE business_date_ist BETWEEN :startDate AND :endDate
                    GROUP BY location_id, business_date_ist
                )
                SELECT COALESCE(pay.location_id, rfd.location_id) AS location_id,
                       COALESCE(pay.dt, rfd.dt) AS dt,
                       COALESCE(pay.gross_rev, 0.00) AS gross_rev,
                       COALESCE(rfd.rfd_amt, 0.00) AS rfd_amt,
                       COALESCE(pay.pay_cnt, 0) AS pay_cnt,
                       COALESCE(rfd.rfd_cnt, 0) AS rfd_cnt
                FROM pay
                FULL OUTER JOIN rfd ON pay.location_id = rfd.location_id AND pay.dt = rfd.dt
                """,
                params,
                rs -> {
                    DirtyBucketKey key = new DirtyBucketKey(
                            rs.getLong("location_id"), rs.getDate("dt").toLocalDate());
                    BigDecimal gross = rs.getBigDecimal("gross_rev").setScale(2, RoundingMode.HALF_UP);
                    BigDecimal rfd = rs.getBigDecimal("rfd_amt").setScale(2, RoundingMode.HALF_UP);
                    oltpBuckets.put(key, new RevenueBucketVal(
                            gross, rfd, gross.subtract(rfd), rs.getInt("pay_cnt"), rs.getInt("rfd_cnt")));
                }
        );

        Map<DirtyBucketKey, RevenueBucketVal> olapBuckets = new HashMap<>();
        rptJdbc.query(
                """
                SELECT location_id, metric_date, gross_revenue_inr, refund_amount_inr,
                       net_revenue_inr, captured_payment_count, refund_count
                FROM daily_revenue_summary
                WHERE metric_date BETWEEN :startDate AND :endDate
                """,
                params,
                rs -> {
                    DirtyBucketKey key = new DirtyBucketKey(
                            rs.getLong("location_id"), rs.getDate("metric_date").toLocalDate());
                    olapBuckets.put(key, new RevenueBucketVal(
                            rs.getBigDecimal("gross_revenue_inr").setScale(2, RoundingMode.HALF_UP),
                            rs.getBigDecimal("refund_amount_inr").setScale(2, RoundingMode.HALF_UP),
                            rs.getBigDecimal("net_revenue_inr").setScale(2, RoundingMode.HALF_UP),
                            rs.getInt("captured_payment_count"),
                            rs.getInt("refund_count")));
                }
        );

        Set<DirtyBucketKey> allKeys = new LinkedHashSet<>(oltpBuckets.keySet());
        allKeys.addAll(olapBuckets.keySet());

        List<BucketDiscrepancy> discrepancies = new ArrayList<>();
        BigDecimal oltpSum = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal olapSum = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        for (DirtyBucketKey key : allKeys) {
            RevenueBucketVal oltp = oltpBuckets.getOrDefault(key, RevenueBucketVal.ZERO);
            RevenueBucketVal olap = olapBuckets.getOrDefault(key, RevenueBucketVal.ZERO);
            oltpSum = oltpSum.add(oltp.netRevenue());
            olapSum = olapSum.add(olap.netRevenue());

            boolean grossMismatch = exceedsMoneyTolerance(oltp.grossRevenue(), olap.grossRevenue());
            boolean refundMismatch = exceedsMoneyTolerance(oltp.refundAmount(), olap.refundAmount());
            boolean netMismatch = exceedsMoneyTolerance(oltp.netRevenue(), olap.netRevenue());
            boolean countMismatch = oltp.payCount() != olap.payCount() || oltp.rfdCount() != olap.rfdCount();
            if (grossMismatch || refundMismatch || netMismatch || countMismatch) {
                dirtyOut.add(key);
                discrepancies.add(new BucketDiscrepancy(
                        "REVENUE",
                        key.locationId(),
                        key.metricDate(),
                        "gross/refund/net/counts",
                        "gross=" + oltp.grossRevenue() + ",rfd=" + oltp.refundAmount()
                                + ",net=" + oltp.netRevenue() + " (p=" + oltp.payCount() + ",r=" + oltp.rfdCount() + ")",
                        "gross=" + olap.grossRevenue() + ",rfd=" + olap.refundAmount()
                                + ",net=" + olap.netRevenue() + " (p=" + olap.payCount() + ",r=" + olap.rfdCount() + ")"
                ));
            }
        }

        // Also cross-check monthly location_revenue_summary rollups for months intersecting [startDate, endDate]
        LocalDate monthStart = startDate.withDayOfMonth(1);
        LocalDate monthEnd = endDate.withDayOfMonth(endDate.lengthOfMonth());
        Map<LocMonthKey, BigDecimal> oltpMonthlyNet = new HashMap<>();
        txJdbc.query(
                """
                WITH pay AS (
                    SELECT location_id, TO_CHAR(business_date_ist, 'YYYY-MM') AS ym,
                           COALESCE(SUM(CASE WHEN payment_status IN ('CAPTURED', 'PARTIALLY_REFUNDED', 'REFUNDED') THEN net_paid_inr ELSE 0 END), 0.00) AS gross_rev
                    FROM payments
                    WHERE business_date_ist BETWEEN :mStart AND :mEnd
                    GROUP BY location_id, TO_CHAR(business_date_ist, 'YYYY-MM')
                ),
                rfd AS (
                    SELECT location_id, TO_CHAR(business_date_ist, 'YYYY-MM') AS ym,
                           COALESCE(SUM(CASE WHEN refund_status = 'PROCESSED' THEN refund_amount_inr ELSE 0 END), 0.00) AS rfd_amt
                    FROM refunds
                    WHERE business_date_ist BETWEEN :mStart AND :mEnd
                    GROUP BY location_id, TO_CHAR(business_date_ist, 'YYYY-MM')
                )
                SELECT COALESCE(pay.location_id, rfd.location_id) AS location_id,
                       COALESCE(pay.ym, rfd.ym) AS ym,
                       COALESCE(pay.gross_rev, 0.00) - COALESCE(rfd.rfd_amt, 0.00) AS net_rev
                FROM pay
                FULL OUTER JOIN rfd ON pay.location_id = rfd.location_id AND pay.ym = rfd.ym
                """,
                new MapSqlParameterSource()
                        .addValue("mStart", Date.valueOf(monthStart))
                        .addValue("mEnd", Date.valueOf(monthEnd)),
                rs -> {
                    oltpMonthlyNet.put(
                            new LocMonthKey(rs.getLong("location_id"), rs.getString("ym")),
                            rs.getBigDecimal("net_rev").setScale(2, RoundingMode.HALF_UP));
                }
        );

        Map<LocMonthKey, BigDecimal> olapMonthlyNet = new HashMap<>();
        rptJdbc.query(
                """
                SELECT location_id, year_month, net_revenue_inr
                FROM location_revenue_summary
                WHERE year_month BETWEEN :ymStart AND :ymEnd
                """,
                new MapSqlParameterSource()
                        .addValue("ymStart", YearMonth.from(startDate).toString())
                        .addValue("ymEnd", YearMonth.from(endDate).toString()),
                rs -> {
                    olapMonthlyNet.put(
                            new LocMonthKey(rs.getLong("location_id"), rs.getString("year_month")),
                            rs.getBigDecimal("net_revenue_inr").setScale(2, RoundingMode.HALF_UP));
                }
        );

        Set<LocMonthKey> allMonthKeys = new LinkedHashSet<>(oltpMonthlyNet.keySet());
        allMonthKeys.addAll(olapMonthlyNet.keySet());
        for (LocMonthKey mk : allMonthKeys) {
            BigDecimal txVal = oltpMonthlyNet.getOrDefault(mk, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            BigDecimal rpVal = olapMonthlyNet.getOrDefault(mk, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            if (exceedsMoneyTolerance(txVal, rpVal)) {
                LocalDate repDate = YearMonth.parse(mk.yearMonth()).atDay(1);
                dirtyOut.add(new DirtyBucketKey(mk.locationId(), repDate));
                discrepancies.add(new BucketDiscrepancy(
                        "REVENUE",
                        mk.locationId(),
                        repDate,
                        "location_revenue_summary.net_revenue_inr (" + mk.yearMonth() + ")",
                        txVal.toPlainString(),
                        rpVal.toPlainString()
                ));
            }
        }

        boolean drift = !discrepancies.isEmpty();
        return new DomainCheckResult(
                "REVENUE",
                oltpSum,
                olapSum,
                discrepancies.size(),
                drift,
                drift ? "REQUIRES_ATTENTION" : "NONE",
                discrepancies
        );
    }

    private DomainCheckResult checkMembershipSnapshot(LocalDate endDate) {
        Map<Long, Map<String, Long>> oltpByLoc = new HashMap<>();
        txJdbc.query(
                """
                SELECT location_id, status, COUNT(*) AS cnt
                FROM member_subscriptions
                GROUP BY location_id, status
                """,
                rs -> {
                    long locId = rs.getLong("location_id");
                    oltpByLoc.computeIfAbsent(locId, k -> new HashMap<>())
                            .put(rs.getString("status"), rs.getLong("cnt"));
                }
        );

        Map<Long, Map<String, Long>> olapByLoc = new HashMap<>();
        rptJdbc.query(
                """
                SELECT location_id,
                       COALESCE(SUM(active_subscriptions), 0) AS active_cnt,
                       COALESCE(SUM(expired_subscriptions), 0) AS expired_cnt,
                       COALESCE(SUM(paused_subscriptions), 0) AS paused_cnt,
                       COALESCE(SUM(cancelled_subscriptions), 0) AS cancelled_cnt,
                       COALESCE(SUM(pending_subscriptions), 0) AS pending_cnt
                FROM membership_summary
                WHERE snapshot_date = (SELECT MAX(snapshot_date) FROM membership_summary)
                GROUP BY location_id
                """,
                rs -> {
                    long locId = rs.getLong("location_id");
                    Map<String, Long> counts = new HashMap<>();
                    counts.put("ACTIVE", rs.getLong("active_cnt"));
                    counts.put("EXPIRED", rs.getLong("expired_cnt"));
                    counts.put("PAUSED", rs.getLong("paused_cnt"));
                    counts.put("CANCELLED", rs.getLong("cancelled_cnt"));
                    counts.put("PENDING", rs.getLong("pending_cnt"));
                    olapByLoc.put(locId, counts);
                }
        );

        Set<Long> allLocs = new LinkedHashSet<>(oltpByLoc.keySet());
        allLocs.addAll(olapByLoc.keySet());
        List<BucketDiscrepancy> discrepancies = new ArrayList<>();
        long oltpTotal = 0;
        long olapTotal = 0;

        for (Long locId : allLocs) {
            Map<String, Long> txMap = oltpByLoc.getOrDefault(locId, Map.of());
            Map<String, Long> rpMap = olapByLoc.getOrDefault(locId, Map.of());
            for (String status : List.of("ACTIVE", "EXPIRED", "PAUSED", "CANCELLED", "PENDING")) {
                long txCnt = txMap.getOrDefault(status, 0L);
                long rpCnt = rpMap.getOrDefault(status, 0L);
                oltpTotal += txCnt;
                olapTotal += rpCnt;
                if (txCnt != rpCnt) {
                    discrepancies.add(new BucketDiscrepancy(
                            "MEMBERSHIP_STATUS",
                            locId,
                            endDate,
                            "status_" + status,
                            String.valueOf(txCnt),
                            String.valueOf(rpCnt)
                    ));
                }
            }
        }

        boolean drift = !discrepancies.isEmpty();
        return new DomainCheckResult(
                "MEMBERSHIP_STATUS",
                BigDecimal.valueOf(oltpTotal).setScale(2, RoundingMode.HALF_UP),
                BigDecimal.valueOf(olapTotal).setScale(2, RoundingMode.HALF_UP),
                discrepancies.size(),
                drift,
                drift ? "REQUIRES_ATTENTION" : "NONE",
                discrepancies
        );
    }

    private DomainCheckResult checkMembershipLifecycle(
            LocalDate startDate, LocalDate endDate, Set<DirtyBucketKey> dirtyOut) {
        MapSqlParameterSource params = dateParams(startDate, endDate);

        Map<DirtyBucketKey, LifecycleBucketVal> oltpBuckets = new HashMap<>();
        txJdbc.query(
                """
                WITH new_reg AS (
                    SELECT location_id, start_date AS dt, COUNT(*) AS cnt
                    FROM member_subscriptions
                    WHERE start_date BETWEEN :startDate AND :endDate AND is_renewal = FALSE
                    GROUP BY location_id, start_date
                ),
                ren AS (
                    SELECT location_id, start_date AS dt, COUNT(*) AS cnt
                    FROM member_subscriptions
                    WHERE start_date BETWEEN :startDate AND :endDate AND is_renewal = TRUE
                    GROUP BY location_id, start_date
                ),
                can AS (
                    SELECT location_id, (cancelled_at AT TIME ZONE 'Asia/Kolkata')::date AS dt, COUNT(*) AS cnt
                    FROM member_subscriptions
                    WHERE status = 'CANCELLED' AND cancelled_at IS NOT NULL
                      AND (cancelled_at AT TIME ZONE 'Asia/Kolkata')::date BETWEEN :startDate AND :endDate
                    GROUP BY location_id, (cancelled_at AT TIME ZONE 'Asia/Kolkata')::date
                ),
                exp AS (
                    SELECT location_id, end_date AS dt, COUNT(*) AS cnt
                    FROM member_subscriptions
                    WHERE status = 'EXPIRED' AND end_date BETWEEN :startDate AND :endDate
                    GROUP BY location_id, end_date
                ),
                all_keys AS (
                    SELECT location_id, dt FROM new_reg
                    UNION SELECT location_id, dt FROM ren
                    UNION SELECT location_id, dt FROM can
                    UNION SELECT location_id, dt FROM exp
                )
                SELECT ak.location_id, ak.dt,
                       COALESCE(n.cnt, 0) AS new_cnt,
                       COALESCE(r.cnt, 0) AS ren_cnt,
                       COALESCE(c.cnt, 0) AS can_cnt,
                       COALESCE(e.cnt, 0) AS exp_cnt
                FROM all_keys ak
                LEFT JOIN new_reg n ON n.location_id = ak.location_id AND n.dt = ak.dt
                LEFT JOIN ren r ON r.location_id = ak.location_id AND r.dt = ak.dt
                LEFT JOIN can c ON c.location_id = ak.location_id AND c.dt = ak.dt
                LEFT JOIN exp e ON e.location_id = ak.location_id AND e.dt = ak.dt
                """,
                params,
                rs -> {
                    DirtyBucketKey key = new DirtyBucketKey(
                            rs.getLong("location_id"), rs.getDate("dt").toLocalDate());
                    oltpBuckets.put(key, new LifecycleBucketVal(
                            rs.getInt("new_cnt"),
                            rs.getInt("ren_cnt"),
                            rs.getInt("can_cnt"),
                            rs.getInt("exp_cnt")));
                }
        );

        Map<DirtyBucketKey, LifecycleBucketVal> olapBuckets = new HashMap<>();
        rptJdbc.query(
                """
                SELECT location_id, metric_date, new_signups_count, renewals_count,
                       cancellations_count, expirations_count
                FROM membership_lifecycle_metrics
                WHERE metric_date BETWEEN :startDate AND :endDate
                """,
                params,
                rs -> {
                    DirtyBucketKey key = new DirtyBucketKey(
                            rs.getLong("location_id"), rs.getDate("metric_date").toLocalDate());
                    olapBuckets.put(key, new LifecycleBucketVal(
                            rs.getInt("new_signups_count"),
                            rs.getInt("renewals_count"),
                            rs.getInt("cancellations_count"),
                            rs.getInt("expirations_count")));
                }
        );

        Set<DirtyBucketKey> allKeys = new LinkedHashSet<>(oltpBuckets.keySet());
        allKeys.addAll(olapBuckets.keySet());

        List<BucketDiscrepancy> discrepancies = new ArrayList<>();
        long oltpControl = 0;
        long olapControl = 0;

        for (DirtyBucketKey key : allKeys) {
            LifecycleBucketVal tx = oltpBuckets.getOrDefault(key, LifecycleBucketVal.ZERO);
            LifecycleBucketVal rp = olapBuckets.getOrDefault(key, LifecycleBucketVal.ZERO);
            oltpControl += tx.totalEvents();
            olapControl += rp.totalEvents();

            if (!tx.equals(rp)) {
                dirtyOut.add(key);
                discrepancies.add(new BucketDiscrepancy(
                        "MEMBERSHIP_LIFECYCLE",
                        key.locationId(),
                        key.metricDate(),
                        "new/ren/can/exp",
                        tx.newSignups() + "/" + tx.renewals() + "/" + tx.cancellations() + "/" + tx.expirations(),
                        rp.newSignups() + "/" + rp.renewals() + "/" + rp.cancellations() + "/" + rp.expirations()
                ));
            }
        }

        boolean drift = !discrepancies.isEmpty();
        return new DomainCheckResult(
                "MEMBERSHIP_LIFECYCLE",
                BigDecimal.valueOf(oltpControl).setScale(2, RoundingMode.HALF_UP),
                BigDecimal.valueOf(olapControl).setScale(2, RoundingMode.HALF_UP),
                discrepancies.size(),
                drift,
                drift ? "REQUIRES_ATTENTION" : "NONE",
                discrepancies
        );
    }

    private DomainCheckResult checkBookingsAndAttendance(
            LocalDate startDate,
            LocalDate endDate,
            Set<DirtyBucketKey> attendanceHeal,
            Set<DirtyBucketKey> utilizationHeal) {
        MapSqlParameterSource params = dateParams(startDate, endDate);

        Map<ClassBucketKey, BookingBucketVal> oltpBookings = new HashMap<>();
        txJdbc.query(
                """
                WITH book_agg AS (
                    SELECT s.location_id,
                           s.session_date_ist AS dt,
                           s.fitness_class_id,
                           COUNT(cb.id) AS total_cnt,
                           COALESCE(SUM(CASE WHEN cb.booking_status = 'ATTENDED' THEN 1 ELSE 0 END), 0) AS book_att_cnt,
                           COALESCE(SUM(CASE WHEN cb.booking_status = 'CANCELLED' THEN 1 ELSE 0 END), 0) AS cancelled_cnt,
                           COALESCE(SUM(CASE WHEN cb.booking_status = 'NO_SHOW' THEN 1 ELSE 0 END), 0) AS no_show_cnt,
                           COALESCE(SUM(CASE WHEN cb.booking_status = 'BOOKED' THEN 1 ELSE 0 END), 0) AS pending_cnt
                    FROM class_schedules s
                    LEFT JOIN class_bookings cb ON cb.schedule_id = s.id
                    WHERE s.session_date_ist BETWEEN :startDate AND :endDate
                    GROUP BY s.location_id, s.session_date_ist, s.fitness_class_id
                ),
                phys_agg AS (
                    SELECT s.location_id,
                           s.session_date_ist AS dt,
                           s.fitness_class_id,
                           COUNT(ar.id) AS phys_att_cnt
                    FROM class_schedules s
                    LEFT JOIN attendance_records ar
                      ON ar.schedule_id = s.id
                     AND ar.attendance_status <> 'VOIDED'
                    WHERE s.session_date_ist BETWEEN :startDate AND :endDate
                    GROUP BY s.location_id, s.session_date_ist, s.fitness_class_id
                )
                SELECT b.location_id,
                       b.dt,
                       b.fitness_class_id,
                       b.total_cnt,
                       GREATEST(b.book_att_cnt, COALESCE(p.phys_att_cnt, 0)) AS attended_cnt,
                       b.cancelled_cnt,
                       b.no_show_cnt,
                       b.pending_cnt
                FROM book_agg b
                LEFT JOIN phys_agg p
                  ON p.location_id = b.location_id
                 AND p.dt = b.dt
                 AND p.fitness_class_id = b.fitness_class_id
                """,
                params,
                rs -> {
                    oltpBookings.put(
                            new ClassBucketKey(
                                    rs.getLong("location_id"),
                                    rs.getDate("dt").toLocalDate(),
                                    rs.getLong("fitness_class_id")),
                            new BookingBucketVal(
                                    rs.getLong("total_cnt"),
                                    rs.getLong("attended_cnt"),
                                    rs.getLong("cancelled_cnt"),
                                    rs.getLong("no_show_cnt"),
                                    rs.getLong("pending_cnt")));
                }
        );

        Map<ClassBucketKey, BookingBucketVal> olapBookings = new HashMap<>();
        rptJdbc.query(
                """
                SELECT location_id, metric_date, fitness_class_id,
                       total_bookings AS total_cnt,
                       attended_count AS attended_cnt,
                       cancelled_bookings AS cancelled_cnt,
                       no_show_count AS no_show_cnt,
                       pending_bookings AS pending_cnt
                FROM class_attendance_summary
                WHERE metric_date BETWEEN :startDate AND :endDate
                """,
                params,
                rs -> {
                    olapBookings.put(
                            new ClassBucketKey(
                                    rs.getLong("location_id"),
                                    rs.getDate("metric_date").toLocalDate(),
                                    rs.getLong("fitness_class_id")),
                            new BookingBucketVal(
                                    rs.getLong("total_cnt"),
                                    rs.getLong("attended_cnt"),
                                    rs.getLong("cancelled_cnt"),
                                    rs.getLong("no_show_cnt"),
                                    rs.getLong("pending_cnt")));
                }
        );

        Map<DirtyBucketKey, Long> oltpAtt = new HashMap<>();
        txJdbc.query(
                """
                SELECT location_id, business_date_ist, COUNT(*) AS cnt
                FROM attendance_records
                WHERE business_date_ist BETWEEN :startDate AND :endDate
                  AND attendance_status <> 'VOIDED'
                GROUP BY location_id, business_date_ist
                """,
                params,
                rs -> {
                    oltpAtt.put(
                            new DirtyBucketKey(rs.getLong("location_id"), rs.getDate("business_date_ist").toLocalDate()),
                            rs.getLong("cnt"));
                }
        );

        Map<DirtyBucketKey, Long> olapAtt = new HashMap<>();
        rptJdbc.query(
                """
                SELECT location_id, metric_date,
                       COALESCE(SUM(gym_floor_checkins + class_checkins), 0) AS cnt
                FROM studio_utilization_summary
                WHERE metric_date BETWEEN :startDate AND :endDate
                GROUP BY location_id, metric_date
                """,
                params,
                rs -> {
                    olapAtt.put(
                            new DirtyBucketKey(rs.getLong("location_id"), rs.getDate("metric_date").toLocalDate()),
                            rs.getLong("cnt"));
                }
        );

        Set<ClassBucketKey> allClassKeys = new LinkedHashSet<>();
        allClassKeys.addAll(oltpBookings.keySet());
        allClassKeys.addAll(olapBookings.keySet());

        Set<DirtyBucketKey> allUtilKeys = new LinkedHashSet<>();
        allUtilKeys.addAll(oltpAtt.keySet());
        allUtilKeys.addAll(olapAtt.keySet());

        List<BucketDiscrepancy> discrepancies = new ArrayList<>();
        long oltpSum = 0;
        long olapSum = 0;

        for (ClassBucketKey key : allClassKeys) {
            BookingBucketVal txB = oltpBookings.getOrDefault(key, BookingBucketVal.ZERO);
            BookingBucketVal rpB = olapBookings.getOrDefault(key, BookingBucketVal.ZERO);
            oltpSum += txB.total();
            olapSum += rpB.total();

            if (!txB.equals(rpB)) {
                attendanceHeal.add(new DirtyBucketKey(key.locationId(), key.metricDate()));
                discrepancies.add(new BucketDiscrepancy(
                        "BOOKINGS_AND_ATTENDANCE",
                        key.locationId(),
                        key.metricDate(),
                        "class[" + key.fitnessClassId() + "]bookings(tot/att/can/noshow/booked)",
                        txB.total() + "/" + txB.attended() + "/" + txB.cancelled() + "/" + txB.noShow() + "/" + txB.pending(),
                        rpB.total() + "/" + rpB.attended() + "/" + rpB.cancelled() + "/" + rpB.noShow() + "/" + rpB.pending()
                ));
            }
        }

        for (DirtyBucketKey key : allUtilKeys) {
            long txA = oltpAtt.getOrDefault(key, 0L);
            long rpA = olapAtt.getOrDefault(key, 0L);
            oltpSum += txA;
            olapSum += rpA;

            if (txA != rpA) {
                utilizationHeal.add(key);
                discrepancies.add(new BucketDiscrepancy(
                        "BOOKINGS_AND_ATTENDANCE", key.locationId(), key.metricDate(),
                        "total_attendance_checkins", String.valueOf(txA), String.valueOf(rpA)));
            }
        }

        boolean drift = !discrepancies.isEmpty();
        return new DomainCheckResult(
                "BOOKINGS_AND_ATTENDANCE",
                BigDecimal.valueOf(oltpSum).setScale(2, RoundingMode.HALF_UP),
                BigDecimal.valueOf(olapSum).setScale(2, RoundingMode.HALF_UP),
                discrepancies.size(),
                drift,
                drift ? "REQUIRES_ATTENTION" : "NONE",
                discrepancies
        );
    }

    private boolean exceedsMoneyTolerance(BigDecimal expected, BigDecimal actual) {
        return expected.subtract(actual).abs().compareTo(MONEY_TOLERANCE) > 0;
    }

    private void healMembershipSnapshots() {
        LocalDate snapDate = LocalDate.now(IndiaTimeUtils.IST_ZONE_ID);
        List<Map<String, Object>> pairs = txJdbc.queryForList(
                "SELECT DISTINCT location_id, plan_id FROM member_subscriptions",
                Map.of()
        );
        for (Map<String, Object> pair : pairs) {
            membershipSyncProcessor.recomputeMembershipSummarySnapshot(
                    snapDate,
                    ((Number) pair.get("location_id")).longValue(),
                    ((Number) pair.get("plan_id")).longValue()
            );
        }
    }

    private DomainCheckResult withRemediation(DomainCheckResult afterHeal) {
        return new DomainCheckResult(
                afterHeal.domainName(),
                afterHeal.oltpControlValue(),
                afterHeal.olapControlValue(),
                afterHeal.discrepancyCount(),
                afterHeal.driftDetected(),
                afterHeal.driftDetected() ? "FAILED" : "AUTO_HEALED",
                afterHeal.discrepancies()
        );
    }

    private void persistCheckLog(Instant checkedAt, LocalDate startDate, LocalDate endDate, DomainCheckResult res) {
        String detailsJson;
        try {
            detailsJson = objectMapper.writeValueAsString(res.discrepancies());
        } catch (JsonProcessingException e) {
            detailsJson = "[]";
        }
        rptJdbc.update(
                """
                INSERT INTO consistency_check_log (
                    checked_at, domain_name, window_start_date, window_end_date,
                    oltp_control_value, olap_control_value, discrepancy_count,
                    drift_detected, details_json, remediation_status
                ) VALUES (
                    :checkedAt, :domain, :startDate, :endDate,
                    :oltpVal, :olapVal, :discCnt,
                    :drift, :detailsJson, :remStatus
                )
                """,
                new MapSqlParameterSource()
                        .addValue("checkedAt", Timestamp.from(checkedAt))
                        .addValue("domain", res.domainName())
                        .addValue("startDate", Date.valueOf(startDate))
                        .addValue("endDate", Date.valueOf(endDate))
                        .addValue("oltpVal", res.oltpControlValue())
                        .addValue("olapVal", res.olapControlValue())
                        .addValue("discCnt", res.discrepancyCount())
                        .addValue("drift", res.driftDetected())
                        .addValue("detailsJson", detailsJson)
                        .addValue("remStatus", res.remediationStatus())
        );
    }

    private MapSqlParameterSource dateParams(LocalDate startDate, LocalDate endDate) {
        return new MapSqlParameterSource()
                .addValue("startDate", Date.valueOf(startDate))
                .addValue("endDate", Date.valueOf(endDate));
    }

    private record RevenueBucketVal(
            BigDecimal grossRevenue, BigDecimal refundAmount, BigDecimal netRevenue, int payCount, int rfdCount) {
        static final RevenueBucketVal ZERO = new RevenueBucketVal(
                BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                0,
                0);
    }

    private record LifecycleBucketVal(int newSignups, int renewals, int cancellations, int expirations) {
        static final LifecycleBucketVal ZERO = new LifecycleBucketVal(0, 0, 0, 0);

        long totalEvents() {
            return (long) newSignups + renewals + cancellations + expirations;
        }
    }

    private record BookingBucketVal(long total, long attended, long cancelled, long noShow, long pending) {
        static final BookingBucketVal ZERO = new BookingBucketVal(0, 0, 0, 0, 0);
    }

    private record ClassBucketKey(Long locationId, LocalDate metricDate, Long fitnessClassId) {}

    private record LocMonthKey(Long locationId, String yearMonth) {}
}
