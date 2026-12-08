package com.fitnexus.attendance;

import com.fitnexus.attendance.AttendanceDtos.AttendanceResponse;
import com.fitnexus.attendance.AttendanceDtos.BookingResponse;
import com.fitnexus.attendance.AttendanceDtos.CreateBookingRequest;
import com.fitnexus.attendance.AttendanceDtos.RecordAttendanceRequest;
import com.fitnexus.common.api.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/operations/attendance")
@Tag(name = "Operations - Bookings & Attendance", description = "Operational class bookings and check-ins (OLTP)")
public class AttendanceController {

    private final AttendanceService attendanceService;

    public AttendanceController(AttendanceService attendanceService) {
        this.attendanceService = attendanceService;
    }

    @PostMapping("/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Book a member into a scheduled class")
    public ApiResponse<BookingResponse> createBooking(@Valid @RequestBody CreateBookingRequest request) {
        return ApiResponse.ok(attendanceService.createBooking(request));
    }

    @PostMapping("/bookings/{id}/cancel")
    @Operation(summary = "Cancel a class booking")
    public ApiResponse<BookingResponse> cancelBooking(@PathVariable Long id) {
        return ApiResponse.ok(attendanceService.cancelBooking(id));
    }

    @PostMapping("/bookings/{id}/no-show")
    @Operation(summary = "Mark a class booking as NO_SHOW")
    public ApiResponse<BookingResponse> markNoShow(@PathVariable Long id) {
        return ApiResponse.ok(attendanceService.markNoShow(id));
    }

    @PostMapping("/check-ins")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Record class or gym-floor attendance check-in")
    public ApiResponse<AttendanceResponse> recordCheckin(@Valid @RequestBody RecordAttendanceRequest request) {
        return ApiResponse.ok(attendanceService.recordAttendance(request));
    }

    @PostMapping("/check-ins/{id}/checkout")
    @Operation(summary = "Check out an active attendance record")
    public ApiResponse<AttendanceResponse> checkout(@PathVariable Long id) {
        return ApiResponse.ok(attendanceService.checkout(id));
    }
}
