package com.fitnexus.benchmark;

import com.fitnexus.classmanagement.ClassCategory;
import com.fitnexus.common.api.ApiResponse;
import com.fitnexus.reporting.ReportingDtos.AttendanceReportResponse;
import com.fitnexus.reporting.ReportingDtos.MembershipReportResponse;
import com.fitnexus.reporting.ReportingDtos.RevenueGroupBy;
import com.fitnexus.reporting.ReportingDtos.RevenueReportResponse;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import org.springframework.context.annotation.Profile;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controlled benchmark-only REST controller mounted ONLY when {@code benchmark} profile is active.
 * Production reporting endpoints under {@code /api/v1/reports/**} remain 100% isolated on {@code fitnexus_reporting}.
 */
@RestController
@Profile("benchmark")
@RequestMapping("/api/v1/benchmark/baseline")
@Validated
@Hidden
public class BaselineOltpBenchmarkController {

    private final BaselineOltpBenchmarkService benchmarkService;

    public BaselineOltpBenchmarkController(BaselineOltpBenchmarkService benchmarkService) {
        this.benchmarkService = benchmarkService;
    }

    @GetMapping("/revenue")
    public ApiResponse<RevenueReportResponse> baselineRevenueReport(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long locationId,
            @RequestParam(defaultValue = "DAY") RevenueGroupBy groupBy,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return ApiResponse.ok(benchmarkService.getRevenueReport(startDate, endDate, locationId, groupBy, page, size));
    }

    @GetMapping("/memberships")
    public ApiResponse<MembershipReportResponse> baselineMembershipReport(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long locationId) {
        return ApiResponse.ok(benchmarkService.getMembershipReport(startDate, endDate, locationId));
    }

    @GetMapping("/attendance")
    public ApiResponse<AttendanceReportResponse> baselineAttendanceReport(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long locationId,
            @RequestParam(required = false) ClassCategory category) {
        return ApiResponse.ok(benchmarkService.getAttendanceReport(startDate, endDate, locationId, category));
    }
}
