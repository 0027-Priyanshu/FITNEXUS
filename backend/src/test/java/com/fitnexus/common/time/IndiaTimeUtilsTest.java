package com.fitnexus.common.time;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class IndiaTimeUtilsTest {

    @Test
    void convertsUtcMidnightBoundaryToIstDate() {
        // 2026-04-01T19:00:00Z is 2026-04-02 00:30:00 IST (+05:30)
        Instant instant = Instant.parse("2026-04-01T19:00:00Z");

        assertEquals(LocalDate.of(2026, 4, 2), IndiaTimeUtils.toIstDate(instant));
        assertEquals("02/04/2026", IndiaTimeUtils.formatDate(instant));
        assertEquals("02/04/2026 00:30:00 IST", IndiaTimeUtils.formatTimestampIst(instant));
    }

    @Test
    void formatsLocalDateInDdMmYyyy() {
        assertEquals("15/08/2026", IndiaTimeUtils.formatDate(LocalDate.of(2026, 8, 15)));
    }
}
