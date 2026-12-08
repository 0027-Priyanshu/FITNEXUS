package com.fitnexus.synchronization;

import com.fitnexus.synchronization.EtlModels.PipelineBatchResult;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Incrementally synchronizes {@code dim_location}, {@code dim_membership_plan}, and
 * {@code dim_fitness_class} from {@code fitnexus_transactional}.
 */
@Component
public class DimensionSyncProcessor {

    private final NamedParameterJdbcTemplate txJdbc;
    private final NamedParameterJdbcTemplate rptJdbc;

    public DimensionSyncProcessor(
            @Qualifier("transactionalNamedParameterJdbcTemplate") NamedParameterJdbcTemplate txJdbc,
            @Qualifier("reportingNamedParameterJdbcTemplate") NamedParameterJdbcTemplate rptJdbc) {
        this.txJdbc = txJdbc;
        this.rptJdbc = rptJdbc;
    }

    public PipelineBatchResult syncBatch(Instant safeWatermarkTs, long lastWatermarkId, int batchSize) {
        int scanned = 0;
        int upserted = 0;
        Instant maxTs = safeWatermarkTs;
        long maxId = lastWatermarkId;

        // 1. Locations
        List<Map<String, Object>> locations = txJdbc.queryForList(
                """
                SELECT id, code, name, studio_type, city, state, total_capacity, status, updated_at
                FROM locations
                WHERE (updated_at, id) > (:ts, :id)
                ORDER BY updated_at ASC, id ASC
                LIMIT :limit
                """,
                new MapSqlParameterSource()
                        .addValue("ts", Timestamp.from(safeWatermarkTs))
                        .addValue("id", lastWatermarkId)
                        .addValue("limit", batchSize)
        );
        for (Map<String, Object> row : locations) {
            scanned++;
            upserted += rptJdbc.update(
                    """
                    INSERT INTO dim_location (
                        location_id, location_code, location_name, studio_type,
                        city, state, total_capacity, status, synced_at
                    ) VALUES (
                        :id, :code, :name, :studio_type,
                        :city, :state, :total_capacity, :status, NOW()
                    )
                    ON CONFLICT (location_id) DO UPDATE SET
                        location_code  = EXCLUDED.location_code,
                        location_name  = EXCLUDED.location_name,
                        studio_type    = EXCLUDED.studio_type,
                        city           = EXCLUDED.city,
                        state          = EXCLUDED.state,
                        total_capacity = EXCLUDED.total_capacity,
                        status         = EXCLUDED.status,
                        synced_at      = NOW()
                    """,
                    row
            );
            Instant rowTs = ((Timestamp) row.get("updated_at")).toInstant();
            long rowId = ((Number) row.get("id")).longValue();
            if (rowTs.isAfter(maxTs) || (rowTs.equals(maxTs) && rowId > maxId)) {
                maxTs = rowTs;
                maxId = rowId;
            }
        }

        // 2. Membership Plans (sync any plans updated after safeWatermarkTs)
        List<Map<String, Object>> plans = txJdbc.queryForList(
                """
                SELECT id, plan_code, name, category, duration_days, price_inr, is_active, updated_at
                FROM membership_plans
                WHERE updated_at >= :ts
                ORDER BY updated_at ASC, id ASC
                """,
                new MapSqlParameterSource().addValue("ts", Timestamp.from(safeWatermarkTs))
        );
        for (Map<String, Object> row : plans) {
            scanned++;
            upserted += rptJdbc.update(
                    """
                    INSERT INTO dim_membership_plan (
                        plan_id, plan_code, plan_name, category,
                        duration_days, list_price_inr, is_active, synced_at
                    ) VALUES (
                        :id, :plan_code, :name, :category,
                        :duration_days, :price_inr, :is_active, NOW()
                    )
                    ON CONFLICT (plan_id) DO UPDATE SET
                        plan_code      = EXCLUDED.plan_code,
                        plan_name      = EXCLUDED.plan_name,
                        category       = EXCLUDED.category,
                        duration_days  = EXCLUDED.duration_days,
                        list_price_inr = EXCLUDED.list_price_inr,
                        is_active      = EXCLUDED.is_active,
                        synced_at      = NOW()
                    """,
                    row
            );
            Instant rowTs = ((Timestamp) row.get("updated_at")).toInstant();
            if (rowTs.isAfter(maxTs)) {
                maxTs = rowTs;
            }
        }

        // 3. Fitness Classes
        List<Map<String, Object>> classes = txJdbc.queryForList(
                """
                SELECT id, location_id, class_code, title, category, discipline,
                       duration_minutes, default_capacity, is_active, updated_at
                FROM fitness_classes
                WHERE updated_at >= :ts
                ORDER BY updated_at ASC, id ASC
                """,
                new MapSqlParameterSource().addValue("ts", Timestamp.from(safeWatermarkTs))
        );
        for (Map<String, Object> row : classes) {
            scanned++;
            upserted += rptJdbc.update(
                    """
                    INSERT INTO dim_fitness_class (
                        fitness_class_id, location_id, class_code, title, category,
                        discipline, duration_minutes, default_capacity, is_active, synced_at
                    ) VALUES (
                        :id, :location_id, :class_code, :title, :category,
                        :discipline, :duration_minutes, :default_capacity, :is_active, NOW()
                    )
                    ON CONFLICT (fitness_class_id) DO UPDATE SET
                        location_id      = EXCLUDED.location_id,
                        class_code       = EXCLUDED.class_code,
                        title            = EXCLUDED.title,
                        category         = EXCLUDED.category,
                        discipline       = EXCLUDED.discipline,
                        duration_minutes = EXCLUDED.duration_minutes,
                        default_capacity = EXCLUDED.default_capacity,
                        is_active        = EXCLUDED.is_active,
                        synced_at        = NOW()
                    """,
                    row
            );
            Instant rowTs = ((Timestamp) row.get("updated_at")).toInstant();
            if (rowTs.isAfter(maxTs)) {
                maxTs = rowTs;
            }
        }

        return new PipelineBatchResult(scanned, upserted, upserted, maxTs, maxId);
    }
}
