package com.fitnexus.consistency;

import com.fitnexus.common.api.ApiResponse;
import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.consistency.ConsistencyModels.ConsistencyHistoryEntry;
import com.fitnexus.consistency.ConsistencyModels.ConsistencyReport;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/consistency")
@Validated
@Tag(name = "Admin - Consistency Checker", description = "Administrative OLTP-vs-OLAP reconciliation and auto-healing endpoints")
public class ConsistencyAdminController {

    private final ConsistencyCheckService consistencyCheckService;

    public ConsistencyAdminController(ConsistencyCheckService consistencyCheckService) {
        this.consistencyCheckService = consistencyCheckService;
    }

    @PostMapping("/check")
    @Operation(summary = "Run bucket-level consistency verification between OLTP and OLAP")
    public ApiResponse<ConsistencyReport> runCheck(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(defaultValue = "true") boolean autoHeal) {
        LocalDate effectiveEnd = endDate != null ? endDate : LocalDate.now(IndiaTimeUtils.IST_ZONE_ID);
        LocalDate effectiveStart = startDate != null ? startDate : effectiveEnd.minusDays(90);
        return ApiResponse.ok(consistencyCheckService.runCheck(effectiveStart, effectiveEnd, autoHeal));
    }

    @GetMapping("/history")
    @Operation(summary = "View recent consistency reconciliation audit logs")
    public ApiResponse<List<ConsistencyHistoryEntry>> history(
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
        return ApiResponse.ok(consistencyCheckService.getHistory(limit));
    }
}
