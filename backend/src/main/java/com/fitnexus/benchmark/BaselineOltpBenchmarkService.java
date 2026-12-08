package com.fitnexus.benchmark;

import com.fitnexus.classmanagement.ClassCategory;
import com.fitnexus.common.api.PagedResponse;
import com.fitnexus.common.exception.BusinessRuleException;
import com.fitnexus.common.format.IndianNumberFormatter;
import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.reporting.ReportingDtos.AttendanceReportResponse;
import com.fitnexus.reporting.ReportingDtos.ClassAttendanceItem;
import com.fitnexus.reporting.ReportingDtos.LocationAttendanceItem;
import com.fitnexus.reporting.ReportingDtos.LocationMembershipItem;
import com.fitnexus.reporting.ReportingDtos.LocationRevenueItem;
import com.fitnexus.reporting.ReportingDtos.MembershipReportResponse;
import com.fitnexus.reporting.ReportingDtos.PeriodRevenueItem;
import com.fitnexus.reporting.ReportingDtos.RevenueGroupBy;
import com.fitnexus.reporting.ReportingDtos.RevenueReportResponse;
import com.fitnexus.reporting.ReportingQueryRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Baseline OLTP analytical service used strictly under {@code benchmark} profile to quantify
 * pre-optimization query latency, throughput, and transactional DB contention.
 */
@Service
@Profile("benchmark")
@Transactional(transactionManager = "transactionalTransactionManager", readOnly = true)
public class BaselineOltpBenchmarkService {

    private static final String CHURN_FORMULA =
            "cancellations / (activeAtPeriodStart + newRegistrations + renewals) * 100";
    private static final String UTILIZATION_FORMULA =
            "LEAST(100.00, actualAttendance / totalScheduledCapacity * 100)";

    private final BaselineOltpQueryRepository queryRepository;

    public BaselineOltpBenchmarkService(BaselineOltpQueryRepository queryRepository) {
        this.queryRepository = queryRepository;
    }

    public RevenueReportResponse getRevenueReport(
            LocalDate startDate,
            LocalDate endDate,
            Long locationId,
            RevenueGroupBy groupBy,
            int page,
            int size) {
        validateDateRange(startDate, endDate);
        RevenueGroupBy effectiveGroup = groupBy != null ? groupBy : RevenueGroupBy.DAY;

        Map<String, Object> totals = queryRepository.fetchRevenueTotals(startDate, endDate, locationId);
        BigDecimal totalRevenue = ReportingQueryRepository.scale2((BigDecimal) totals.get("total_revenue"));
        BigDecimal totalRefunds = ReportingQueryRepository.scale2((BigDecimal) totals.get("total_refunds"));
        BigDecimal netRevenue = ReportingQueryRepository.scale2((BigDecimal) totals.get("net_revenue"));
        int txCount = ((Number) totals.get("tx_count")).intValue();
        int rfdCount = ((Number) totals.get("rfd_count")).intValue();

        List<LocationRevenueItem> locationBreakdown = queryRepository.fetchRevenueByLocation(startDate, endDate, locationId);
        long totalPeriods = queryRepository.countRevenuePeriods(startDate, endDate, locationId, effectiveGroup);
        List<PeriodRevenueItem> periods = totalPeriods == 0
                ? List.of()
                : queryRepository.fetchRevenuePeriods(startDate, endDate, locationId, effectiveGroup, page, size);

        return new RevenueReportResponse(
                startDate,
                IndiaTimeUtils.formatDate(startDate),
                endDate,
                IndiaTimeUtils.formatDate(endDate),
                "INR",
                IndiaTimeUtils.IST_ZONE_ID.getId(),
                effectiveGroup,
                "BASELINE_LIVE_OLTP",
                totalRevenue,
                IndianNumberFormatter.formatInr(totalRevenue),
                IndianNumberFormatter.formatInrCompact(totalRevenue),
                totalRefunds,
                IndianNumberFormatter.formatInr(totalRefunds),
                netRevenue,
                IndianNumberFormatter.formatInr(netRevenue),
                IndianNumberFormatter.formatInrCompact(netRevenue),
                txCount,
                rfdCount,
                locationBreakdown,
                PagedResponse.of(periods, page, size, totalPeriods)
        );
    }

    public MembershipReportResponse getMembershipReport(
            LocalDate startDate, LocalDate endDate, Long locationId) {
        validateDateRange(startDate, endDate);

        List<Map<String, Object>> rows = queryRepository.fetchMembershipStatsByLocation(startDate, endDate, locationId);
        long totalActive = 0;
        long totalExpired = 0;
        long totalPaused = 0;
        long totalNew = 0;
        long totalRenewals = 0;
        long totalCancellations = 0;
        long totalExpirationsInPeriod = 0;
        BigDecimal totalMrr = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        List<LocationMembershipItem> breakdown = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            long active = ((Number) row.get("active_cnt")).longValue();
            long expired = ((Number) row.get("expired_cnt")).longValue();
            long paused = ((Number) row.get("paused_cnt")).longValue();
            long newRegs = ((Number) row.get("new_regs")).longValue();
            long renewals = ((Number) row.get("renewals")).longValue();
            long cancels = ((Number) row.get("cancellations")).longValue();
            long expInPeriod = ((Number) row.get("expirations")).longValue();
            BigDecimal mrr = ReportingQueryRepository.scale2((BigDecimal) row.get("mrr_inr"));

            long locNetChange = (newRegs + renewals) - (cancels + expInPeriod);
            long locActiveStart = Math.max(0L, active - locNetChange);
            long locChurnDenom = locActiveStart + newRegs + renewals;
            BigDecimal locChurn = ReportingQueryRepository.computeBoundedPercentage(cancels, locChurnDenom);

            breakdown.add(new LocationMembershipItem(
                    ((Number) row.get("location_id")).longValue(),
                    (String) row.get("location_code"),
                    (String) row.get("location_name"),
                    (String) row.get("city"),
                    active,
                    expired,
                    newRegs,
                    renewals,
                    cancels,
                    locChurn,
                    mrr,
                    IndianNumberFormatter.formatInr(mrr)
            ));

            totalActive += active;
            totalExpired += expired;
            totalPaused += paused;
            totalNew += newRegs;
            totalRenewals += renewals;
            totalCancellations += cancels;
            totalExpirationsInPeriod += expInPeriod;
            totalMrr = totalMrr.add(mrr);
        }

        long netMemberChange = (totalNew + totalRenewals) - (totalCancellations + totalExpirationsInPeriod);
        long activeAtPeriodStart = Math.max(0L, totalActive - netMemberChange);
        long churnDenominator = activeAtPeriodStart + totalNew + totalRenewals;
        BigDecimal churnRate = ReportingQueryRepository.computeBoundedPercentage(totalCancellations, churnDenominator);

        return new MembershipReportResponse(
                startDate,
                IndiaTimeUtils.formatDate(startDate),
                endDate,
                IndiaTimeUtils.formatDate(endDate),
                IndiaTimeUtils.IST_ZONE_ID.getId(),
                "BASELINE_LIVE_OLTP",
                totalActive,
                totalExpired,
                totalPaused,
                totalNew,
                totalRenewals,
                totalCancellations,
                totalExpirationsInPeriod,
                netMemberChange,
                churnRate,
                churnDenominator,
                CHURN_FORMULA,
                totalMrr,
                IndianNumberFormatter.formatInr(totalMrr),
                breakdown
        );
    }

    public AttendanceReportResponse getAttendanceReport(
            LocalDate startDate, LocalDate endDate, Long locationId, ClassCategory category) {
        validateDateRange(startDate, endDate);

        List<LocationAttendanceItem> locationBreakdown =
                queryRepository.fetchAttendanceByLocation(startDate, endDate, locationId, category);
        List<ClassAttendanceItem> classBreakdown =
                queryRepository.fetchAttendanceByClass(startDate, endDate, locationId, category);

        long totalSessions = 0;
        long totalCap = 0;
        long totalBookings = 0;
        long actualAttendance = 0;
        long cancellations = 0;
        long noShows = 0;
        long pendingBookings = 0;

        for (LocationAttendanceItem item : locationBreakdown) {
            totalSessions += item.totalSessions();
            totalCap += item.totalScheduledCapacity();
            totalBookings += item.totalBookings();
            actualAttendance += item.actualAttendance();
            cancellations += item.cancellations();
            noShows += item.noShows();
            pendingBookings += item.pendingBookings();
        }

        BigDecimal utilizationPct = ReportingQueryRepository.computeBoundedPercentage(actualAttendance, totalCap);
        long activeBookings = Math.max(0L, totalBookings - cancellations);
        BigDecimal conversionPct = ReportingQueryRepository.computeBoundedPercentage(actualAttendance, activeBookings);

        return new AttendanceReportResponse(
                startDate,
                IndiaTimeUtils.formatDate(startDate),
                endDate,
                IndiaTimeUtils.formatDate(endDate),
                category,
                IndiaTimeUtils.IST_ZONE_ID.getId(),
                "BASELINE_LIVE_OLTP",
                totalSessions,
                totalCap,
                totalBookings,
                actualAttendance,
                cancellations,
                noShows,
                pendingBookings,
                utilizationPct,
                conversionPct,
                UTILIZATION_FORMULA,
                locationBreakdown,
                classBreakdown
        );
    }

    private void validateDateRange(LocalDate startDate, LocalDate endDate) {
        if (endDate.isBefore(startDate)) {
            throw new BusinessRuleException("endDate (" + endDate + ") must not be before startDate (" + startDate + ")");
        }
    }
}
