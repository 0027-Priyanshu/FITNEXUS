package com.fitnexus.reporting;

import com.fitnexus.classmanagement.ClassCategory;
import com.fitnexus.common.api.PagedResponse;
import com.fitnexus.common.format.IndianNumberFormatter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class ReportingDtos {

    private ReportingDtos() {}

    public enum RevenueGroupBy {
        DAY,
        MONTH,
        LOCATION
    }

    public record LocationRevenueItem(
            Long locationId,
            String locationCode,
            String locationName,
            String city,
            BigDecimal totalRevenue,
            String totalRevenueFormatted,
            BigDecimal totalRefunds,
            String totalRefundsFormatted,
            BigDecimal netRevenue,
            String netRevenueFormatted,
            int transactionCount,
            int refundCount
    ) {
        public static LocationRevenueItem of(
                Long locationId, String code, String name, String city,
                BigDecimal totalRev, BigDecimal totalRfd, BigDecimal netRev, int txCnt, int rfdCnt) {
            return new LocationRevenueItem(
                    locationId, code, name, city,
                    totalRev, IndianNumberFormatter.formatInr(totalRev),
                    totalRfd, IndianNumberFormatter.formatInr(totalRfd),
                    netRev, IndianNumberFormatter.formatInr(netRev),
                    txCnt, rfdCnt
            );
        }
    }

    public record PeriodRevenueItem(
            String periodKey,
            String periodDisplay,
            String indianFinancialYear,
            BigDecimal totalRevenue,
            String totalRevenueFormatted,
            BigDecimal totalRefunds,
            BigDecimal netRevenue,
            String netRevenueFormatted,
            int transactionCount
    ) {}

    public record RevenueReportResponse(
            LocalDate startDate,
            String startDateIst,
            LocalDate endDate,
            String endDateIst,
            String currency,
            String timezone,
            RevenueGroupBy groupBy,
            String lastSyncedAtIst,
            BigDecimal totalRevenue,
            String totalRevenueFormatted,
            String totalRevenueCompact,
            BigDecimal totalRefunds,
            String totalRefundsFormatted,
            BigDecimal netRevenue,
            String netRevenueFormatted,
            String netRevenueCompact,
            int transactionCount,
            int refundCount,
            List<LocationRevenueItem> locationBreakdown,
            PagedResponse<PeriodRevenueItem> periodBreakdown
    ) {}

    public record LocationMembershipItem(
            Long locationId,
            String locationCode,
            String locationName,
            String city,
            long activeMemberships,
            long expiredMemberships,
            long newRegistrations,
            long renewals,
            long cancellations,
            BigDecimal churnRate,
            BigDecimal monthlyRecurringValueInr,
            String monthlyRecurringValueFormatted
    ) {}

    public record MembershipReportResponse(
            LocalDate startDate,
            String startDateIst,
            LocalDate endDate,
            String endDateIst,
            String timezone,
            String lastSyncedAtIst,
            long activeMemberships,
            long expiredMemberships,
            long pausedMemberships,
            long newRegistrations,
            long renewals,
            long cancellations,
            long expirationsInPeriod,
            long netMemberChange,
            BigDecimal churnRate,
            long churnDenominator,
            String churnFormula,
            BigDecimal monthlyRecurringValueInr,
            String monthlyRecurringValueFormatted,
            List<LocationMembershipItem> locationBreakdown
    ) {}

    public record LocationAttendanceItem(
            Long locationId,
            String locationCode,
            String locationName,
            String city,
            long totalSessions,
            long totalScheduledCapacity,
            long totalBookings,
            long actualAttendance,
            long cancellations,
            long noShows,
            long pendingBookings,
            BigDecimal classUtilizationPercentage
    ) {}

    public record ClassAttendanceItem(
            Long fitnessClassId,
            String classCode,
            String classTitle,
            String category,
            String discipline,
            Long locationId,
            String locationName,
            long totalSessions,
            long totalScheduledCapacity,
            long totalBookings,
            long actualAttendance,
            long cancellations,
            long noShows,
            long pendingBookings,
            BigDecimal classUtilizationPercentage
    ) {}

    public record AttendanceReportResponse(
            LocalDate startDate,
            String startDateIst,
            LocalDate endDate,
            String endDateIst,
            ClassCategory category,
            String timezone,
            String lastSyncedAtIst,
            long totalSessions,
            long totalScheduledCapacity,
            long totalBookings,
            long actualAttendance,
            long cancellations,
            long noShows,
            long pendingBookings,
            BigDecimal classUtilizationPercentage,
            BigDecimal bookingAttendanceConversionPercentage,
            String utilizationFormula,
            List<LocationAttendanceItem> locationBreakdown,
            List<ClassAttendanceItem> classBreakdown
    ) {}
}
