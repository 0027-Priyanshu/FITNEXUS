package com.fitnexus.common.api;

import com.fitnexus.common.time.IndiaTimeUtils;
import java.time.Instant;

/**
 * Consistent API envelope for FITNEXUS responses with IST timestamp metadata.
 */
public record ApiResponse<T>(
        boolean success,
        String timestampIst,
        String timezone,
        T data
) {
    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(
                true,
                IndiaTimeUtils.formatTimestampIst(Instant.now()),
                IndiaTimeUtils.IST_ZONE_ID.getId(),
                data
        );
    }
}
