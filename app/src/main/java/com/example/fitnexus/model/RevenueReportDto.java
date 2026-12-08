package com.example.fitnexus.model;

import java.math.BigDecimal;
import java.util.List;

public class RevenueReportDto {
    public String startDate;
    public String startDateIst;
    public String endDate;
    public String endDateIst;
    public String currency;
    public String timezone;
    public String groupBy;
    public String lastSyncedAtIst;
    public BigDecimal totalRevenue;
    public String totalRevenueFormatted;
    public String totalRevenueCompact;
    public BigDecimal totalRefunds;
    public String totalRefundsFormatted;
    public BigDecimal netRevenue;
    public String netRevenueFormatted;
    public String netRevenueCompact;
    public int transactionCount;
    public int refundCount;
    public List<LocationRevenueItem> locationBreakdown;
    public PagedResponse<PeriodRevenueItem> periodBreakdown;

    public static class LocationRevenueItem {
        public long locationId;
        public String locationCode;
        public String locationName;
        public String city;
        public BigDecimal totalRevenue;
        public String totalRevenueFormatted;
        public BigDecimal totalRefunds;
        public String totalRefundsFormatted;
        public BigDecimal netRevenue;
        public String netRevenueFormatted;
        public int transactionCount;
        public int refundCount;
    }

    public static class PeriodRevenueItem {
        public String periodKey;
        public String periodDisplay;
        public String indianFinancialYear;
        public BigDecimal totalRevenue;
        public String totalRevenueFormatted;
        public BigDecimal totalRefunds;
        public BigDecimal netRevenue;
        public String netRevenueFormatted;
        public int transactionCount;
    }
}
