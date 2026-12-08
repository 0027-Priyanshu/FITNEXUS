package com.fitnexus.attendance;

import com.fitnexus.common.time.IndiaTimeUtils;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.time.LocalDate;

public final class AttendanceDtos {

    private AttendanceDtos() {}

    public record CreateBookingRequest(
            @NotNull Long scheduleId,
            @NotNull Long memberId
    ) {}

    public record BookingResponse(
            Long id,
            Long scheduleId,
            Long memberId,
            Long locationId,
            BookingStatus bookingStatus,
            LocalDate businessDateIst,
            String businessDateIstFormatted
    ) {
        public static BookingResponse from(ClassBooking b) {
            return new BookingResponse(
                    b.getId(),
                    b.getSchedule().getId(),
                    b.getMember().getId(),
                    b.getLocation().getId(),
                    b.getBookingStatus(),
                    b.getBusinessDateIst(),
                    IndiaTimeUtils.formatDate(b.getBusinessDateIst())
            );
        }
    }

    public record RecordAttendanceRequest(
            @NotNull Long memberId,
            @NotNull Long locationId,
            Long scheduleId,
            @NotNull AttendanceType attendanceType,
            Instant checkinAt
    ) {}

    public record AttendanceResponse(
            Long id,
            Long memberId,
            Long locationId,
            Long scheduleId,
            AttendanceType attendanceType,
            AttendanceStatus attendanceStatus,
            LocalDate businessDateIst,
            String businessDateIstFormatted,
            String checkinAtIst
    ) {
        public static AttendanceResponse from(AttendanceRecord a) {
            return new AttendanceResponse(
                    a.getId(),
                    a.getMember().getId(),
                    a.getLocation().getId(),
                    a.getSchedule() != null ? a.getSchedule().getId() : null,
                    a.getAttendanceType(),
                    a.getAttendanceStatus(),
                    a.getBusinessDateIst(),
                    IndiaTimeUtils.formatDate(a.getBusinessDateIst()),
                    IndiaTimeUtils.formatTimestampIst(a.getCheckinAt())
            );
        }
    }
}
