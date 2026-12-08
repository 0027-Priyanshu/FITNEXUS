package com.fitnexus.common.format;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class IndianNumberFormatterTest {

    @Test
    void formatsInrWithIndianDigitGrouping() {
        assertEquals("1,25,000", IndianNumberFormatter.formatIndianNumber(new BigDecimal("125000"), 0));
        assertEquals("₹1,25,000.00", IndianNumberFormatter.formatInr(new BigDecimal("125000")));
        assertEquals("-₹12,50,000.50", IndianNumberFormatter.formatInr(new BigDecimal("-1250000.5")));
        assertEquals("₹1,00,00,000.00", IndianNumberFormatter.formatInr(new BigDecimal("10000000")));
    }

    @Test
    void formatsCompactLakhsAndCrores() {
        assertEquals("₹1.25 lakh", IndianNumberFormatter.formatInrCompact(new BigDecimal("125000")));
        assertEquals("₹2.50 crore", IndianNumberFormatter.formatInrCompact(new BigDecimal("25000000")));
        assertEquals("₹9,500.00", IndianNumberFormatter.formatInrCompact(new BigDecimal("9500")));
    }
}
