package com.fitnexus.classmanagement;

import com.fitnexus.classmanagement.ClassManagementDtos.ClassResponse;
import com.fitnexus.classmanagement.ClassManagementDtos.CreateClassRequest;
import com.fitnexus.classmanagement.ClassManagementDtos.CreateScheduleRequest;
import com.fitnexus.classmanagement.ClassManagementDtos.ScheduleResponse;
import com.fitnexus.common.api.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/operations/classes")
@Tag(name = "Operations - Classes & Schedules", description = "Operational gym/yoga class definitions and schedules (OLTP)")
public class ClassManagementController {

    private final ClassManagementService classManagementService;

    public ClassManagementController(ClassManagementService classManagementService) {
        this.classManagementService = classManagementService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a gym or yoga fitness class")
    public ApiResponse<ClassResponse> createClass(@Valid @RequestBody CreateClassRequest request) {
        return ApiResponse.ok(classManagementService.createClass(request));
    }

    @GetMapping
    @Operation(summary = "List active classes for a location")
    public ApiResponse<List<ClassResponse>> listClasses(@RequestParam Long locationId) {
        return ApiResponse.ok(classManagementService.listClassesByLocation(locationId));
    }

    @PostMapping("/schedules")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Schedule a class session")
    public ApiResponse<ScheduleResponse> createSchedule(@Valid @RequestBody CreateScheduleRequest request) {
        return ApiResponse.ok(classManagementService.createSchedule(request));
    }

    @GetMapping("/schedules")
    @Operation(summary = "List scheduled sessions for a location and IST date range")
    public ApiResponse<List<ScheduleResponse>> listSchedules(
            @RequestParam Long locationId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return ApiResponse.ok(classManagementService.listSchedules(locationId, startDate, endDate));
    }

    @PatchMapping("/schedules/{id}/status")
    @Operation(summary = "Update schedule status (SCHEDULED, COMPLETED, CANCELLED)")
    public ApiResponse<ScheduleResponse> updateScheduleStatus(
            @PathVariable Long id,
            @RequestParam ScheduleStatus status) {
        return ApiResponse.ok(classManagementService.updateScheduleStatus(id, status));
    }
}
