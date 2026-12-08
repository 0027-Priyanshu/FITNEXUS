package com.fitnexus.common.time;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

/**
 * Date and timestamp utilities aligned with India Standard Time (Asia/Kolkata).
 *
 * <p>All timestamps are stored as timezone-aware instants in PostgreSQL ({@code TIMESTAMPTZ})
 * and converted to IST ({@code DD/MM/YYYY}) at presentation boundaries.</p>
 */
public final class IndiaTimeUtils {

    public static final ZoneId IST_ZONE_ID = ZoneId.of("Asia/Kolkata");
    public static final DateTimeFormatter INDIAN_DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    public static final DateTimeFormatter INDIAN_TIMESTAMP_FORMATTER =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss 'IST'");

    private IndiaTimeUtils() {
    }

    public static ZonedDateTime toIst(Instant instant) {
        Objects.requireNonNull(instant, "instant must not be null");
        return instant.atZone(IST_ZONE_ID);
    }

    public static LocalDate toIstDate(Instant instant) {
        return toIst(instant).toLocalDate();
    }

    public static String formatDate(LocalDate date) {
        Objects.requireNonNull(date, "date must not be null");
        return date.format(INDIAN_DATE_FORMATTER);
    }

    public static String formatDate(Instant instant) {
        return formatDate(toIstDate(instant));
    }

    public static String formatTimestampIst(Instant instant) {
        return toIst(instant).format(INDIAN_TIMESTAMP_FORMATTER);
    }
}
