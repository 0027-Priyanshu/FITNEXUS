package com.fitnexus.attendance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fitnexus.attendance.AttendanceDtos.AttendanceResponse;
import com.fitnexus.attendance.AttendanceDtos.RecordAttendanceRequest;
import com.fitnexus.attendance.AttendanceDtos.CreateBookingRequest;
import com.fitnexus.classmanagement.ClassManagementService;
import com.fitnexus.classmanagement.ClassSchedule;
import com.fitnexus.classmanagement.ScheduleStatus;
import com.fitnexus.common.exception.BusinessRuleException;
import com.fitnexus.common.exception.DuplicateResourceException;
import com.fitnexus.location.Location;
import com.fitnexus.location.LocationService;
import com.fitnexus.member.Member;
import com.fitnexus.member.MemberService;
import com.fitnexus.member.MemberStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AttendanceServiceTest {

    @Mock
    private ClassBookingRepository bookingRepository;
    @Mock
    private AttendanceRecordRepository attendanceRepository;
    @Mock
    private ClassManagementService classManagementService;
    @Mock
    private MemberService memberService;
    @Mock
    private LocationService locationService;

    private AttendanceService attendanceService;
    private ClassSchedule schedule;
    private Member member;
    private Location location;

    @BeforeEach
    void setUp() {
        attendanceService = new AttendanceService(
                bookingRepository, attendanceRepository, classManagementService, memberService, locationService);
        location = new Location();
        location.setCode("FNX-PUN-01");
        member = new Member();
        member.setStatus(MemberStatus.ACTIVE);
        schedule = new ClassSchedule();
        schedule.setLocation(location);
        schedule.setMaxCapacity(15);
        schedule.setScheduleStatus(ScheduleStatus.SCHEDULED);
        schedule.setSessionDateIst(LocalDate.of(2026, 7, 10));
    }

    @Test
    void rejectsBookingWhenClassIsFull() {
        when(classManagementService.findScheduleEntityForUpdate(5L)).thenReturn(schedule);
        when(memberService.findActiveEntity(10L)).thenReturn(member);
        when(bookingRepository.findByScheduleIdAndMemberId(any(), any())).thenReturn(Optional.empty());
        when(bookingRepository.countByScheduleIdAndBookingStatusIn(any(), any())).thenReturn(15L);

        assertThrows(BusinessRuleException.class, () ->
                attendanceService.createBooking(new CreateBookingRequest(5L, 10L)));
    }

    @Test
    void preventsDuplicateClassAttendanceRecord() {
        when(memberService.findActiveEntity(10L)).thenReturn(member);
        when(classManagementService.findScheduleEntity(5L)).thenReturn(schedule);
        when(attendanceRepository.existsByMemberIdAndScheduleIdAndAttendanceStatusNot(
                any(), any(), any())).thenReturn(true);

        assertThrows(DuplicateResourceException.class, () ->
                attendanceService.recordAttendance(new RecordAttendanceRequest(
                        10L, 1L, 5L, AttendanceType.CLASS_SESSION, Instant.now())));
    }

    @Test
    void recordsClassAttendanceAndUpdatesExistingBooking() {
        ClassBooking booking = new ClassBooking();
        booking.setBookingStatus(BookingStatus.BOOKED);

        when(memberService.findActiveEntity(10L)).thenReturn(member);
        when(classManagementService.findScheduleEntity(5L)).thenReturn(schedule);
        when(attendanceRepository.existsByMemberIdAndScheduleIdAndAttendanceStatusNot(
                any(), any(), any())).thenReturn(false);
        when(bookingRepository.findForUpdateByScheduleIdAndMemberId(any(), any())).thenReturn(Optional.of(booking));
        when(attendanceRepository.save(any(AttendanceRecord.class))).thenAnswer(inv -> inv.getArgument(0));

        AttendanceResponse res = attendanceService.recordAttendance(new RecordAttendanceRequest(
                10L, 1L, 5L, AttendanceType.CLASS_SESSION, Instant.parse("2026-07-10T01:30:00Z")));

        assertEquals(BookingStatus.ATTENDED, booking.getBookingStatus());
        assertEquals(AttendanceStatus.CHECKED_IN, res.attendanceStatus());
    }

    @Test
    void rejectsClassAttendanceWithoutBooking() {
        when(memberService.findActiveEntity(10L)).thenReturn(member);
        when(classManagementService.findScheduleEntity(5L)).thenReturn(schedule);
        when(attendanceRepository.existsByMemberIdAndScheduleIdAndAttendanceStatusNot(
                any(), any(), any())).thenReturn(false);
        when(bookingRepository.findForUpdateByScheduleIdAndMemberId(any(), any())).thenReturn(Optional.empty());

        assertThrows(BusinessRuleException.class, () ->
                attendanceService.recordAttendance(new RecordAttendanceRequest(
                        10L, 1L, 5L, AttendanceType.CLASS_SESSION, Instant.now())));
        verify(attendanceRepository, never()).save(any());
    }

    @Test
    void rejectsClassAttendanceWhenBookingCancelledOrNoShow() {
        ClassBooking cancelled = new ClassBooking();
        cancelled.setBookingStatus(BookingStatus.CANCELLED);

        when(memberService.findActiveEntity(10L)).thenReturn(member);
        when(classManagementService.findScheduleEntity(5L)).thenReturn(schedule);
        when(attendanceRepository.existsByMemberIdAndScheduleIdAndAttendanceStatusNot(
                any(), any(), any())).thenReturn(false);
        when(bookingRepository.findForUpdateByScheduleIdAndMemberId(any(), any())).thenReturn(Optional.of(cancelled));

        assertThrows(BusinessRuleException.class, () ->
                attendanceService.recordAttendance(new RecordAttendanceRequest(
                        10L, 1L, 5L, AttendanceType.CLASS_SESSION, Instant.now())));

        ClassBooking noShow = new ClassBooking();
        noShow.setBookingStatus(BookingStatus.NO_SHOW);
        when(bookingRepository.findForUpdateByScheduleIdAndMemberId(any(), any())).thenReturn(Optional.of(noShow));

        assertThrows(BusinessRuleException.class, () ->
                attendanceService.recordAttendance(new RecordAttendanceRequest(
                        10L, 1L, 5L, AttendanceType.CLASS_SESSION, Instant.now())));
        verify(attendanceRepository, never()).save(any());
    }

    @Test
    void recordsGymFloorWalkinWithoutBooking() {
        when(memberService.findActiveEntity(10L)).thenReturn(member);
        when(locationService.findEntity(1L)).thenReturn(location);
        when(attendanceRepository.existsByMemberIdAndLocationIdAndBusinessDateIstAndScheduleIsNullAndAttendanceStatus(
                any(), any(), any(), any())).thenReturn(false);
        when(attendanceRepository.save(any(AttendanceRecord.class))).thenAnswer(inv -> inv.getArgument(0));

        AttendanceResponse res = attendanceService.recordAttendance(new RecordAttendanceRequest(
                10L, 1L, null, AttendanceType.GYM_FLOOR, Instant.parse("2026-07-10T01:30:00Z")));

        assertNull(res.scheduleId());
        assertEquals(AttendanceType.GYM_FLOOR, res.attendanceType());
        assertEquals(AttendanceStatus.CHECKED_IN, res.attendanceStatus());
        verify(bookingRepository, never()).findForUpdateByScheduleIdAndMemberId(any(), any());
    }
}
