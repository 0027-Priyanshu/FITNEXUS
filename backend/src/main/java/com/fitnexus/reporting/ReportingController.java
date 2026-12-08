package com.fitnexus.reporting;

import com.fitnexus.classmanagement.ClassCategory;
import com.fitnexus.common.api.ApiResponse;
import com.fitnexus.reporting.ReportingDtos.AttendanceReportResponse;
import com.fitnexus.reporting.ReportingDtos.MembershipReportResponse;
import com.fitnexus.reporting.ReportingDtos.RevenueGroupBy;
import com.fitnexus.reporting.ReportingDtos.RevenueReportResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reports")
@Validated
@Tag(name = "Business Intelligence Reports", description = "Owner-facing analytical APIs querying exclusively fitnexus_reporting (OLAP)")
public class ReportingController {

    private final ReportingService reportingService;

    public ReportingController(ReportingService reportingService) {
        this.reportingService = reportingService;
    }

    @GetMapping("/revenue")
    @Operation(
            summary = "Revenue Analytics Report (INR / IST)",
            description = "Returns gross revenue, refunds, net revenue, and transaction counts grouped by day, month, or location."
    )
    public ApiResponse<RevenueReportResponse> revenueReport(
            @Parameter(description = "Start business date in IST (YYYY-MM-DD)", required = true)
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @Parameter(description = "End business date in IST (YYYY-MM-DD)", required = true)
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long locationId,
            @RequestParam(defaultValue = "DAY") RevenueGroupBy groupBy,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return ApiResponse.ok(reportingService.getRevenueReport(startDate, endDate, locationId, groupBy, page, size));
    }

    @GetMapping("/memberships")
    @Operation(
            summary = "Membership Lifecycle & Churn Analytics Report",
            description = "Returns active, expired, paused, new registrations, renewals, cancellations, and churn rate by location."
    )
    public ApiResponse<MembershipReportResponse> membershipReport(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long locationId) {
        return ApiResponse.ok(reportingService.getMembershipReport(startDate, endDate, locationId));
    }

    @GetMapping("/attendance")
    @Operation(
            summary = "Class Attendance & Studio Utilization Report",
            description = "Returns bookings, actual attendance, cancellations, no-shows, and class utilization percentages."
    )
    public ApiResponse<AttendanceReportResponse> attendanceReport(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long locationId,
            @RequestParam(required = false) ClassCategory category) {
        return ApiResponse.ok(reportingService.getAttendanceReport(startDate, endDate, locationId, category));
    }
}
