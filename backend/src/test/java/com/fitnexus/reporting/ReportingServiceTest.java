package com.fitnexus.reporting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import com.fitnexus.common.api.PagedResponse;
import com.fitnexus.common.exception.BusinessRuleException;
import com.fitnexus.reporting.ReportingDtos.AttendanceReportResponse;
import com.fitnexus.reporting.ReportingDtos.LocationAttendanceItem;
import com.fitnexus.reporting.ReportingDtos.MembershipReportResponse;
import com.fitnexus.reporting.ReportingDtos.RevenueGroupBy;
import com.fitnexus.reporting.ReportingDtos.RevenueReportResponse;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ReportingServiceTest {

    @Mock
    private ReportingQueryRepository queryRepository;

    private ReportingService reportingService;

    @BeforeEach
    void setUp() {
        reportingService = new ReportingService(queryRepository);
    }

    @Test
    void computesRevenueReportPreservingRawBigDecimalAndIndianFormatting() {
        LocalDate start = LocalDate.of(2026, 4, 1);
        LocalDate end = LocalDate.of(2026, 4, 30);

        when(queryRepository.fetchRevenueTotals(start, end, null)).thenReturn(Map.of(
                "total_revenue", new BigDecimal("150000.00"),
                "total_refunds", new BigDecimal("25000.00"),
                "net_revenue", new BigDecimal("125000.00"),
                "tx_count", 42,
                "rfd_count", 3,
                "last_synced_at", Timestamp.from(Instant.parse("2026-04-30T10:00:00Z"))
        ));
        when(queryRepository.fetchRevenueByLocation(start, end, null)).thenReturn(List.of());
        when(queryRepository.countRevenuePeriods(start, end, null, RevenueGroupBy.DAY)).thenReturn(0L);

        RevenueReportResponse res = reportingService.getRevenueReport(start, end, null, RevenueGroupBy.DAY, 0, 20);

        assertEquals(new BigDecimal("125000.00"), res.netRevenue());
        assertEquals("₹1,25,000.00", res.netRevenueFormatted());
        assertEquals("₹1.25 lakh", res.netRevenueCompact());
        assertEquals("01/04/2026", res.startDateIst());
        assertEquals(PagedResponse.of(List.of(), 0, 20, 0), res.periodBreakdown());
    }

    @Test
    void computesExplicitChurnRateFormulaCorrectly() {
        LocalDate start = LocalDate.of(2026, 5, 1);
        LocalDate end = LocalDate.of(2026, 5, 31);

        // active=95, new=20, renewals=10, cancels=15, expirations=5 => net=+10 => activeAtStart=85 => denom=115 => churn=15/115*100=13.04%
        when(queryRepository.fetchMembershipStatsByLocation(start, end, null)).thenReturn(List.of(Map.ofEntries(
                Map.entry("location_id", 1L),
                Map.entry("location_code", "FNX-BLR-01"),
                Map.entry("location_name", "FITNEXUS Indiranagar"),
                Map.entry("city", "Bengaluru"),
                Map.entry("active_cnt", 95L),
                Map.entry("expired_cnt", 5L),
                Map.entry("paused_cnt", 2L),
                Map.entry("mrr_inr", new BigDecimal("250000.00")),
                Map.entry("new_regs", 20L),
                Map.entry("renewals", 10L),
                Map.entry("cancellations", 15L),
                Map.entry("expirations", 5L)
        )));

        MembershipReportResponse res = reportingService.getMembershipReport(start, end, null);

        assertEquals(115L, res.churnDenominator());
        assertEquals(new BigDecimal("13.04"), res.churnRate());
        assertEquals("₹2,50,000.00", res.monthlyRecurringValueFormatted());
    }

    @Test
    void capsUtilizationPercentageAt100() {
        LocalDate start = LocalDate.of(2026, 6, 1);
        LocalDate end = LocalDate.of(2026, 6, 30);

        when(queryRepository.fetchAttendanceByLocation(start, end, null, null)).thenReturn(List.of(
                new LocationAttendanceItem(1L, "FNX-1", "Studio 1", "Pune", 10, 100, 110, 105, 5, 0, 0, new BigDecimal("100.00"))
        ));
        when(queryRepository.fetchAttendanceByClass(start, end, null, null)).thenReturn(List.of());
        when(queryRepository.fetchLastAttendanceSyncIst(start, end, null)).thenReturn("30/06/2026 18:00:00 IST");

        AttendanceReportResponse res = reportingService.getAttendanceReport(start, end, null, null);

        assertTrue(res.classUtilizationPercentage().compareTo(new BigDecimal("100.00")) <= 0);
        assertEquals(new BigDecimal("100.00"), res.classUtilizationPercentage());
    }

    @Test
    void rejectsInvertedDateRange() {
        assertThrows(BusinessRuleException.class, () -> reportingService.getRevenueReport(
                LocalDate.of(2026, 5, 10), LocalDate.of(2026, 5, 1), null, RevenueGroupBy.DAY, 0, 20));
    }
}
