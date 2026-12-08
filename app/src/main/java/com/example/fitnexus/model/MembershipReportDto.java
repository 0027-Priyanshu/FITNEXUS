package com.example.fitnexus.model;

import java.math.BigDecimal;
import java.util.List;

public class MembershipReportDto {
    public String startDate;
    public String startDateIst;
    public String endDate;
    public String endDateIst;
    public String timezone;
    public String lastSyncedAtIst;
    public long activeMemberships;
    public long expiredMemberships;
    public long pausedMemberships;
    public long newRegistrations;
    public long renewals;
    public long cancellations;
    public long expirationsInPeriod;
    public long netMemberChange;
    public BigDecimal churnRate;
    public long churnDenominator;
    public String churnFormula;
    public BigDecimal monthlyRecurringValueInr;
    public String monthlyRecurringValueFormatted;
    public List<LocationMembershipItem> locationBreakdown;

    public static class LocationMembershipItem {
        public long locationId;
        public String locationCode;
        public String locationName;
        public String city;
        public long activeMemberships;
        public long expiredMemberships;
        public long newRegistrations;
        public long renewals;
        public long cancellations;
        public BigDecimal churnRate;
        public BigDecimal monthlyRecurringValueInr;
        public String monthlyRecurringValueFormatted;
    }
}
