package com.example.fitnexus.model;

import java.math.BigDecimal;
import java.util.List;

public class AttendanceReportDto {
    public String startDate;
    public String startDateIst;
    public String endDate;
    public String endDateIst;
    public String category;
    public String timezone;
    public String lastSyncedAtIst;
    public long totalSessions;
    public long totalScheduledCapacity;
    public long totalBookings;
    public long actualAttendance;
    public long cancellations;
    public long noShows;
    public long pendingBookings;
    public BigDecimal classUtilizationPercentage;
    public BigDecimal bookingAttendanceConversionPercentage;
    public String utilizationFormula;
    public List<LocationAttendanceItem> locationBreakdown;
    public List<ClassAttendanceItem> classBreakdown;

    public static class LocationAttendanceItem {
        public long locationId;
        public String locationCode;
        public String locationName;
        public String city;
        public long totalSessions;
        public long totalScheduledCapacity;
        public long totalBookings;
        public long actualAttendance;
        public long cancellations;
        public long noShows;
        public long pendingBookings;
        public BigDecimal classUtilizationPercentage;
    }

    public static class ClassAttendanceItem {
        public long fitnessClassId;
        public String classCode;
        public String classTitle;
        public String category;
        public String discipline;
        public long locationId;
        public String locationName;
        public long totalSessions;
        public long totalScheduledCapacity;
        public long totalBookings;
        public long actualAttendance;
        public long cancellations;
        public long noShows;
        public long pendingBookings;
        public BigDecimal classUtilizationPercentage;
    }
}
