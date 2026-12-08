package com.example.fitnexus;

import static org.junit.Assert.assertEquals;

import com.example.fitnexus.util.IndianFormatters;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.Test;

public class IndianFormattersTest {

    @Test
    public void formatInr_usesIndianTwoTwoThreeGrouping() {
        assertEquals("₹1,65,24,169.65", IndianFormatters.formatInr(new BigDecimal("16524169.65")));
        assertEquals("₹45,000.00", IndianFormatters.formatInr(new BigDecimal("45000")));
        assertEquals("₹999.50", IndianFormatters.formatInr(new BigDecimal("999.5")));
        assertEquals("-₹1,25,000.00", IndianFormatters.formatInr(new BigDecimal("-125000")));
        assertEquals("₹0.00", IndianFormatters.formatInr(null));
    }

    @Test
    public void formatInrCompact_formatsLakhsAndCrores() {
        assertEquals("₹1.65 crore", IndianFormatters.formatInrCompact(new BigDecimal("16524169.65")));
        assertEquals("₹15.20 lakh", IndianFormatters.formatInrCompact(new BigDecimal("1520000")));
        assertEquals("₹85,000.00", IndianFormatters.formatInrCompact(new BigDecimal("85000")));
    }

    @Test
    public void formatIndianInteger_andSignedCounts() {
        assertEquals("30,654", IndianFormatters.formatIndianInteger(30654));
        assertEquals("1,73,551", IndianFormatters.formatIndianInteger(173551));
        assertEquals("+875", IndianFormatters.formatSignedIndianInteger(875));
        assertEquals("-12", IndianFormatters.formatSignedIndianInteger(-12));
    }

    @Test
    public void formatDatesAndPercentages_matchesIstStandard() {
        LocalDate d1 = LocalDate.of(2026, 6, 7);
        LocalDate d2 = LocalDate.of(2026, 12, 7);
        assertEquals("07/06/2026", IndianFormatters.formatDateIst(d1));
        assertEquals("07/06/2026 – 07/12/2026", IndianFormatters.formatDateRangeIst(d1, d2));
        assertEquals("46.37%", IndianFormatters.formatPercentage(new BigDecimal("46.37")));
        assertEquals("₹30.8L", IndianFormatters.formatAxisInr(new BigDecimal("3076240.85")));
    }
}
