package com.example.fitnexus.data;

import com.example.fitnexus.model.AttendanceReportDto;
import com.example.fitnexus.model.MembershipReportDto;
import com.example.fitnexus.model.RevenueReportDto;
import com.example.fitnexus.model.SyncModels.SyncStatusOverviewDto;

public class DashboardSummaryBundle {
    public final RevenueReportDto revenue;
    public final MembershipReportDto memberships;
    public final AttendanceReportDto attendance;
    public final SyncStatusOverviewDto syncStatus;

    public DashboardSummaryBundle(
            RevenueReportDto revenue,
            MembershipReportDto memberships,
            AttendanceReportDto attendance,
            SyncStatusOverviewDto syncStatus) {
        this.revenue = revenue;
        this.memberships = memberships;
        this.attendance = attendance;
        this.syncStatus = syncStatus;
    }
}
