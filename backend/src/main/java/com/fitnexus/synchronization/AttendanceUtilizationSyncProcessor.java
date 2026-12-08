package com.fitnexus.synchronization;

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
 * Incrementally extracts class schedule, booking, and attendance changes and recomputes
 * {@code class_attendance_summary} and {@code studio_utilization_summary}.
 */
@Component
public class AttendanceUtilizationSyncProcessor {

    private final NamedParameterJdbcTemplate txJdbc;
    private final NamedParameterJdbcTemplate rptJdbc;

    public AttendanceUtilizationSyncProcessor(
            @Qualifier("transactionalNamedParameterJdbcTemplate") NamedParameterJdbcTemplate txJdbc,
            @Qualifier("reportingNamedParameterJdbcTemplate") NamedParameterJdbcTemplate rptJdbc) {
        this.txJdbc = txJdbc;
        this.rptJdbc = rptJdbc;
    }

    public PipelineBatchResult syncClassAttendanceBatch(Instant safeTs, long lastId, int batchSize) {
        // Extract changed bookings using (updated_at, id) keyset pagination
        List<Map<String, Object>> bookings = txJdbc.queryForList(
                """
                SELECT id, location_id, business_date_ist, updated_at
                FROM class_bookings
                WHERE (updated_at, id) > (:ts, :id)
                ORDER BY updated_at ASC, id ASC
                LIMIT :limit
                """,
                new MapSqlParameterSource()
                        .addValue("ts", Timestamp.from(safeTs))
                        .addValue("id", lastId)
                        .addValue("limit", batchSize)
        );

        // Also capture any schedule updates (new/cancelled schedules without bookings yet)
        List<Map<String, Object>> schedules = txJdbc.queryForList(
                """
                SELECT id, location_id, session_date_ist, updated_at
                FROM class_schedules
                WHERE updated_at >= :ts
                ORDER BY updated_at ASC, id ASC
                LIMIT :limit
                """,
                new MapSqlParameterSource()
                        .addValue("ts", Timestamp.from(safeTs))
                        .addValue("limit", batchSize)
        );

        if (bookings.isEmpty() && schedules.isEmpty()) {
            return PipelineBatchResult.empty(safeTs, lastId);
        }

        Set<DirtyBucketKey> dirtyBuckets = new LinkedHashSet<>();
        Instant maxTs = safeTs;
        long maxId = lastId;

        for (Map<String, Object> row : bookings) {
            Long locationId = ((Number) row.get("location_id")).longValue();
            LocalDate bizDate = ((Date) row.get("business_date_ist")).toLocalDate();
            dirtyBuckets.add(new DirtyBucketKey(locationId, bizDate));
            maxTs = ((Timestamp) row.get("updated_at")).toInstant();
            maxId = ((Number) row.get("id")).longValue();
        }
        for (Map<String, Object> row : schedules) {
            Long locationId = ((Number) row.get("location_id")).longValue();
            LocalDate sessDate = ((Date) row.get("session_date_ist")).toLocalDate();
            dirtyBuckets.add(new DirtyBucketKey(locationId, sessDate));
            Instant rowTs = ((Timestamp) row.get("updated_at")).toInstant();
            if (rowTs.isAfter(maxTs)) {
                maxTs = rowTs;
            }
        }

        int upserted = recomputeClassAttendanceBuckets(dirtyBuckets);
        return new PipelineBatchResult(
                bookings.size() + schedules.size(),
                dirtyBuckets.size(),
                upserted,
                maxTs,
                maxId
        );
    }

    public PipelineBatchResult syncStudioUtilizationBatch(Instant safeTs, long lastId, int batchSize) {
        List<Map<String, Object>> rows = txJdbc.queryForList(
                """
                SELECT id, location_id, business_date_ist, updated_at
                FROM attendance_records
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
            maxTs = ((Timestamp) row.get("updated_at")).toInstant();
            maxId = ((Number) row.get("id")).longValue();
        }

        int upserted = recomputeStudioUtilizationBuckets(dirtyBuckets);
        // Also refresh class attendance buckets for class check-ins
        upserted += recomputeClassAttendanceBuckets(dirtyBuckets);

        return new PipelineBatchResult(rows.size(), dirtyBuckets.size(), upserted, maxTs, maxId);
    }

    public int recomputeClassAttendanceBuckets(Set<DirtyBucketKey> dirtyBuckets) {
        if (dirtyBuckets.isEmpty()) {
            return 0;
        }
        int upserted = 0;
        for (DirtyBucketKey bucket : dirtyBuckets) {
            upserted += recomputeSingleClassBucket(bucket.locationId(), bucket.metricDate());
        }
        return upserted;
    }

    private int recomputeSingleClassBucket(Long locationId, LocalDate metricDate) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("locationId", locationId)
                .addValue("metricDate", Date.valueOf(metricDate));

        List<Map<String, Object>> classRows = txJdbc.queryForList(
                """
                SELECT
                    s.fitness_class_id,
                    COUNT(DISTINCT CASE WHEN s.schedule_status <> 'CANCELLED' THEN s.id END) AS sessions_conducted,
                    COALESCE(SUM(CASE WHEN s.schedule_status <> 'CANCELLED' THEN s.max_capacity ELSE 0 END), 0) AS total_capacity
                FROM class_schedules s
                WHERE s.location_id = :locationId
                  AND s.session_date_ist = :metricDate
                GROUP BY s.fitness_class_id
                """,
                params
        );

        int upserted = 0;
        java.util.List<Long> activeClassIds = new java.util.ArrayList<>();
        for (Map<String, Object> row : classRows) {
            Long fitnessClassId = ((Number) row.get("fitness_class_id")).longValue();
            activeClassIds.add(fitnessClassId);
            int sessionsConducted = ((Number) row.get("sessions_conducted")).intValue();
            int totalCapacity = ((Number) row.get("total_capacity")).intValue();

            MapSqlParameterSource classParams = new MapSqlParameterSource()
                    .addValue("locationId", locationId)
                    .addValue("metricDate", Date.valueOf(metricDate))
                    .addValue("fitnessClassId", fitnessClassId);

            Map<String, Object> bookingStats = txJdbc.queryForMap(
                    """
                    SELECT
                        COUNT(cb.id) AS total_bookings,
                        COALESCE(SUM(CASE WHEN cb.booking_status = 'CANCELLED' THEN 1 ELSE 0 END), 0) AS cancelled_bookings,
                        COALESCE(SUM(CASE WHEN cb.booking_status = 'NO_SHOW' THEN 1 ELSE 0 END), 0) AS no_show_count,
                        COALESCE(SUM(CASE WHEN cb.booking_status = 'BOOKED' THEN 1 ELSE 0 END), 0) AS pending_bookings,
                        COALESCE(SUM(CASE WHEN cb.booking_status = 'ATTENDED' THEN 1 ELSE 0 END), 0) AS booking_attended_count
                    FROM class_schedules s
                    LEFT JOIN class_bookings cb ON cb.schedule_id = s.id
                    WHERE s.location_id = :locationId
                      AND s.session_date_ist = :metricDate
                      AND s.fitness_class_id = :fitnessClassId
                    """,
                    classParams
            );

            Integer physicalClassAttendance = txJdbc.queryForObject(
                    """
                    SELECT COUNT(ar.id)
                    FROM attendance_records ar
                    JOIN class_schedules s ON s.id = ar.schedule_id
                    WHERE s.location_id = :locationId
                      AND s.session_date_ist = :metricDate
                      AND s.fitness_class_id = :fitnessClassId
                      AND ar.attendance_status <> 'VOIDED'
                    """,
                    classParams,
                    Integer.class
            );

            int totalBookings = ((Number) bookingStats.get("total_bookings")).intValue();
            int cancelledBookings = ((Number) bookingStats.get("cancelled_bookings")).intValue();
            int noShowCount = ((Number) bookingStats.get("no_show_count")).intValue();
            int pendingBookings = ((Number) bookingStats.get("pending_bookings")).intValue();
            int bookingAttended = ((Number) bookingStats.get("booking_attended_count")).intValue();
            int attendedCount = Math.max(bookingAttended, physicalClassAttendance != null ? physicalClassAttendance : 0);

            BigDecimal fillRatePct = totalCapacity > 0
                    ? BigDecimal.valueOf(attendedCount)
                            .multiply(new BigDecimal("100.00"))
                            .divide(BigDecimal.valueOf(totalCapacity), 2, RoundingMode.HALF_UP)
                            .min(new BigDecimal("100.00"))
                    : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

            int activeBookings = Math.max(0, totalBookings - cancelledBookings);
            BigDecimal conversionPct = activeBookings > 0
                    ? BigDecimal.valueOf(attendedCount)
                            .multiply(new BigDecimal("100.00"))
                            .divide(BigDecimal.valueOf(activeBookings), 2, RoundingMode.HALF_UP)
                            .min(new BigDecimal("100.00"))
                    : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

            upserted += rptJdbc.update(
                    """
                    INSERT INTO class_attendance_summary (
                        metric_date, location_id, fitness_class_id,
                        sessions_conducted, total_scheduled_capacity,
                        total_bookings, cancelled_bookings, attended_count, no_show_count, pending_bookings,
                        fill_rate_pct, attendance_conversion_pct, last_synced_at
                    ) VALUES (
                        :metricDate, :locationId, :fitnessClassId,
                        :sessionsConducted, :totalCapacity,
                        :totalBookings, :cancelledBookings, :attendedCount, :noShowCount, :pendingBookings,
                        :fillRatePct, :conversionPct, NOW()
                    )
                    ON CONFLICT (metric_date, location_id, fitness_class_id) DO UPDATE SET
                        sessions_conducted        = EXCLUDED.sessions_conducted,
                        total_scheduled_capacity  = EXCLUDED.total_scheduled_capacity,
                        total_bookings            = EXCLUDED.total_bookings,
                        cancelled_bookings        = EXCLUDED.cancelled_bookings,
                        attended_count            = EXCLUDED.attended_count,
                        no_show_count             = EXCLUDED.no_show_count,
                        pending_bookings          = EXCLUDED.pending_bookings,
                        fill_rate_pct             = EXCLUDED.fill_rate_pct,
                        attendance_conversion_pct = EXCLUDED.attendance_conversion_pct,
                        last_synced_at            = NOW()
                    """,
                    new MapSqlParameterSource()
                            .addValue("metricDate", Date.valueOf(metricDate))
                            .addValue("locationId", locationId)
                            .addValue("fitnessClassId", fitnessClassId)
                            .addValue("sessionsConducted", sessionsConducted)
                            .addValue("totalCapacity", totalCapacity)
                            .addValue("totalBookings", totalBookings)
                            .addValue("cancelledBookings", cancelledBookings)
                            .addValue("attendedCount", attendedCount)
                            .addValue("noShowCount", noShowCount)
                            .addValue("pendingBookings", pendingBookings)
                            .addValue("fillRatePct", fillRatePct)
                            .addValue("conversionPct", conversionPct)
            );
        }

        // Clean up stale rows if schedules moved out of (metricDate, locationId)
        if (activeClassIds.isEmpty()) {
            rptJdbc.update(
                    "DELETE FROM class_attendance_summary WHERE metric_date = :metricDate AND location_id = :locationId",
                    params
            );
        } else {
            rptJdbc.update(
                    """
                    DELETE FROM class_attendance_summary
                    WHERE metric_date = :metricDate
                      AND location_id = :locationId
                      AND fitness_class_id NOT IN (:activeClassIds)
                    """,
                    new MapSqlParameterSource()
                            .addValue("metricDate", Date.valueOf(metricDate))
                            .addValue("locationId", locationId)
                            .addValue("activeClassIds", activeClassIds)
            );
        }
        return upserted;
    }

    public int recomputeStudioUtilizationBuckets(Set<DirtyBucketKey> dirtyBuckets) {
        if (dirtyBuckets.isEmpty()) {
            return 0;
        }
        int upserted = 0;
        for (DirtyBucketKey bucket : dirtyBuckets) {
            upserted += recomputeSingleUtilizationBucket(bucket.locationId(), bucket.metricDate());
        }
        return upserted;
    }

    private int recomputeSingleUtilizationBucket(Long locationId, LocalDate metricDate) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("locationId", locationId)
                .addValue("metricDate", Date.valueOf(metricDate));

        Map<String, Object> util = txJdbc.queryForMap(
                """
                SELECT
                    l.total_capacity AS studio_capacity,
                    COALESCE(SUM(CASE WHEN ar.attendance_type = 'GYM_FLOOR' AND ar.attendance_status <> 'VOIDED' THEN 1 ELSE 0 END), 0) AS floor_checkins,
                    COALESCE(SUM(CASE WHEN ar.attendance_type = 'CLASS_SESSION' AND ar.attendance_status <> 'VOIDED' THEN 1 ELSE 0 END), 0) AS class_checkins,
                    COUNT(DISTINCT CASE WHEN ar.attendance_status <> 'VOIDED' THEN ar.member_id END) AS unique_visitors
                FROM locations l
                LEFT JOIN attendance_records ar
                  ON ar.location_id = l.id
                 AND ar.business_date_ist = :metricDate
                WHERE l.id = :locationId
                GROUP BY l.total_capacity
                """,
                params
        );

        List<Map<String, Object>> peakRows = txJdbc.queryForList(
                """
                SELECT
                    EXTRACT(HOUR FROM checkin_at AT TIME ZONE 'Asia/Kolkata')::SMALLINT AS hr_ist,
                    COUNT(*) AS cnt
                FROM attendance_records
                WHERE location_id = :locationId
                  AND business_date_ist = :metricDate
                  AND attendance_status <> 'VOIDED'
                GROUP BY hr_ist
                ORDER BY cnt DESC, hr_ist ASC
                LIMIT 1
                """,
                params
        );

        Integer peakHour = null;
        int peakCheckins = 0;
        if (!peakRows.isEmpty()) {
            peakHour = ((Number) peakRows.get(0).get("hr_ist")).intValue();
            peakCheckins = ((Number) peakRows.get(0).get("cnt")).intValue();
        }

        int studioCap = ((Number) util.get("studio_capacity")).intValue();
        int floorCheckins = ((Number) util.get("floor_checkins")).intValue();
        int classCheckins = ((Number) util.get("class_checkins")).intValue();
        int uniqueVisitors = ((Number) util.get("unique_visitors")).intValue();

        BigDecimal utilPct = studioCap > 0
                ? BigDecimal.valueOf(uniqueVisitors)
                        .multiply(new BigDecimal("100.00"))
                        .divide(BigDecimal.valueOf(studioCap), 2, RoundingMode.HALF_UP)
                        .min(new BigDecimal("100.00"))
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        return rptJdbc.update(
                """
                INSERT INTO studio_utilization_summary (
                    metric_date, location_id, total_studio_capacity,
                    gym_floor_checkins, class_checkins, total_unique_visitors,
                    peak_hour_ist, peak_hour_checkins, daily_capacity_utilization_pct, last_synced_at
                ) VALUES (
                    :metricDate, :locationId, :studioCap,
                    :floorCheckins, :classCheckins, :uniqueVisitors,
                    :peakHour, :peakCheckins, :utilPct, NOW()
                )
                ON CONFLICT (metric_date, location_id) DO UPDATE SET
                    total_studio_capacity          = EXCLUDED.total_studio_capacity,
                    gym_floor_checkins             = EXCLUDED.gym_floor_checkins,
                    class_checkins                 = EXCLUDED.class_checkins,
                    total_unique_visitors          = EXCLUDED.total_unique_visitors,
                    peak_hour_ist                  = EXCLUDED.peak_hour_ist,
                    peak_hour_checkins             = EXCLUDED.peak_hour_checkins,
                    daily_capacity_utilization_pct = EXCLUDED.daily_capacity_utilization_pct,
                    last_synced_at                 = NOW()
                """,
                new MapSqlParameterSource()
                        .addValue("metricDate", Date.valueOf(metricDate))
                        .addValue("locationId", locationId)
                        .addValue("studioCap", studioCap)
                        .addValue("floorCheckins", floorCheckins)
                        .addValue("classCheckins", classCheckins)
                        .addValue("uniqueVisitors", uniqueVisitors)
                        .addValue("peakHour", peakHour)
                        .addValue("peakCheckins", peakCheckins)
                        .addValue("utilPct", utilPct)
        );
    }
}
