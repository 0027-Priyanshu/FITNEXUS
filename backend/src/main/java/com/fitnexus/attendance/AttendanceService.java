package com.fitnexus.attendance;

import com.fitnexus.attendance.AttendanceDtos.AttendanceResponse;
import com.fitnexus.attendance.AttendanceDtos.BookingResponse;
import com.fitnexus.attendance.AttendanceDtos.CreateBookingRequest;
import com.fitnexus.attendance.AttendanceDtos.RecordAttendanceRequest;
import com.fitnexus.classmanagement.ClassManagementService;
import com.fitnexus.classmanagement.ClassSchedule;
import com.fitnexus.classmanagement.ScheduleStatus;
import com.fitnexus.common.exception.BusinessRuleException;
import com.fitnexus.common.exception.DuplicateResourceException;
import com.fitnexus.common.exception.ResourceNotFoundException;
import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.location.Location;
import com.fitnexus.location.LocationService;
import com.fitnexus.member.Member;
import com.fitnexus.member.MemberService;
import com.fitnexus.member.MemberStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(transactionManager = "transactionalTransactionManager")
public class AttendanceService {

    private final ClassBookingRepository bookingRepository;
    private final AttendanceRecordRepository attendanceRepository;
    private final ClassManagementService classManagementService;
    private final MemberService memberService;
    private final LocationService locationService;

    public AttendanceService(
            ClassBookingRepository bookingRepository,
            AttendanceRecordRepository attendanceRepository,
            ClassManagementService classManagementService,
            MemberService memberService,
            LocationService locationService) {
        this.bookingRepository = bookingRepository;
        this.attendanceRepository = attendanceRepository;
        this.classManagementService = classManagementService;
        this.memberService = memberService;
        this.locationService = locationService;
    }

    public BookingResponse createBooking(CreateBookingRequest request) {
        ClassSchedule schedule = classManagementService.findScheduleEntityForUpdate(request.scheduleId());
        if (schedule.getScheduleStatus() != ScheduleStatus.SCHEDULED) {
            throw new BusinessRuleException("Cannot book a class schedule with status: " + schedule.getScheduleStatus());
        }
        Member member = memberService.findActiveEntity(request.memberId());
        if (member.getStatus() != MemberStatus.ACTIVE) {
            throw new BusinessRuleException("Only ACTIVE members can book classes");
        }

        Optional<ClassBooking> existing = bookingRepository.findByScheduleIdAndMemberId(
                schedule.getId(), member.getId());
        if (existing.isPresent() && existing.get().getBookingStatus() != BookingStatus.CANCELLED) {
            throw new DuplicateResourceException("Member already has an active booking for this schedule");
        }

        long activeCount = bookingRepository.countByScheduleIdAndBookingStatusIn(
                schedule.getId(), List.of(BookingStatus.BOOKED, BookingStatus.ATTENDED));
        if (activeCount >= schedule.getMaxCapacity()) {
            throw new BusinessRuleException("Class schedule has reached max capacity (" + schedule.getMaxCapacity() + ")");
        }

        ClassBooking booking = existing.orElseGet(ClassBooking::new);
        booking.setSchedule(schedule);
        booking.setMember(member);
        booking.setLocation(schedule.getLocation());
        booking.setBookingStatus(BookingStatus.BOOKED);
        booking.setBookedAt(Instant.now());
        booking.setCancelledAt(null);
        booking.setBusinessDateIst(schedule.getSessionDateIst());
        return BookingResponse.from(bookingRepository.save(booking));
    }

    public BookingResponse cancelBooking(Long bookingId) {
        ClassBooking booking = findBookingEntityForUpdate(bookingId);
        if (booking.getBookingStatus() != BookingStatus.BOOKED) {
            throw new BusinessRuleException("Only BOOKED reservations can be cancelled");
        }
        booking.setBookingStatus(BookingStatus.CANCELLED);
        booking.setCancelledAt(Instant.now());
        return BookingResponse.from(bookingRepository.save(booking));
    }

    public BookingResponse markNoShow(Long bookingId) {
        ClassBooking booking = findBookingEntityForUpdate(bookingId);
        if (booking.getBookingStatus() != BookingStatus.BOOKED) {
            throw new BusinessRuleException("Only BOOKED reservations can be marked NO_SHOW");
        }
        booking.setBookingStatus(BookingStatus.NO_SHOW);
        return BookingResponse.from(bookingRepository.save(booking));
    }

    public AttendanceResponse recordAttendance(RecordAttendanceRequest request) {
        Member member = memberService.findActiveEntity(request.memberId());
        if (member.getStatus() != MemberStatus.ACTIVE) {
            throw new BusinessRuleException("Only ACTIVE members can check in");
        }
        Instant checkinAt = request.checkinAt() != null ? request.checkinAt() : Instant.now();

        if (request.attendanceType() == AttendanceType.CLASS_SESSION) {
            if (request.scheduleId() == null) {
                throw new BusinessRuleException("scheduleId is required for CLASS_SESSION attendance");
            }
            ClassSchedule schedule = classManagementService.findScheduleEntity(request.scheduleId());
            if (schedule.getScheduleStatus() == ScheduleStatus.CANCELLED) {
                throw new BusinessRuleException("Cannot record attendance for a cancelled class schedule");
            }
            if (attendanceRepository.existsByMemberIdAndScheduleIdAndAttendanceStatusNot(
                    member.getId(), schedule.getId(), AttendanceStatus.VOIDED)) {
                throw new DuplicateResourceException("Duplicate attendance already recorded for this class session");
            }

            ClassBooking booking = bookingRepository
                    .findForUpdateByScheduleIdAndMemberId(schedule.getId(), member.getId())
                    .orElseThrow(() -> new BusinessRuleException(
                            "Class check-in requires an existing BOOKED reservation for schedule: " + schedule.getId()));

            if (attendanceRepository.existsByMemberIdAndScheduleIdAndAttendanceStatusNot(
                    member.getId(), schedule.getId(), AttendanceStatus.VOIDED)) {
                throw new DuplicateResourceException("Duplicate attendance already recorded for this class session");
            }

            if (booking.getBookingStatus() != BookingStatus.BOOKED) {
                throw new BusinessRuleException(
                        "Cannot check in with booking status: " + booking.getBookingStatus() + " (must be BOOKED)");
            }

            booking.setBookingStatus(BookingStatus.ATTENDED);
            bookingRepository.save(booking);

            AttendanceRecord record = new AttendanceRecord();
            record.setMember(member);
            record.setLocation(schedule.getLocation());
            record.setSchedule(schedule);
            record.setAttendanceType(AttendanceType.CLASS_SESSION);
            record.setCheckinAt(checkinAt);
            record.setBusinessDateIst(schedule.getSessionDateIst());
            record.setAttendanceStatus(AttendanceStatus.CHECKED_IN);
            return AttendanceResponse.from(attendanceRepository.save(record));
        }

        if (request.scheduleId() != null) {
            throw new BusinessRuleException("scheduleId must be null for GYM_FLOOR attendance");
        }
        Location location = locationService.findEntity(request.locationId());
        LocalDate businessDateIst = IndiaTimeUtils.toIstDate(checkinAt);
        if (attendanceRepository.existsByMemberIdAndLocationIdAndBusinessDateIstAndScheduleIsNullAndAttendanceStatus(
                member.getId(), location.getId(), businessDateIst, AttendanceStatus.CHECKED_IN)) {
            throw new DuplicateResourceException("Member is already checked in on the gym floor today");
        }

        AttendanceRecord record = new AttendanceRecord();
        record.setMember(member);
        record.setLocation(location);
        record.setSchedule(null);
        record.setAttendanceType(AttendanceType.GYM_FLOOR);
        record.setCheckinAt(checkinAt);
        record.setBusinessDateIst(businessDateIst);
        record.setAttendanceStatus(AttendanceStatus.CHECKED_IN);
        return AttendanceResponse.from(attendanceRepository.save(record));
    }

    public AttendanceResponse checkout(Long attendanceId) {
        AttendanceRecord record = attendanceRepository.findById(attendanceId)
                .orElseThrow(() -> new ResourceNotFoundException("Attendance record not found: " + attendanceId));
        if (record.getAttendanceStatus() != AttendanceStatus.CHECKED_IN) {
            throw new BusinessRuleException("Only CHECKED_IN records can be checked out");
        }
        record.setCheckoutAt(Instant.now());
        record.setAttendanceStatus(AttendanceStatus.CHECKED_OUT);
        return AttendanceResponse.from(attendanceRepository.save(record));
    }

    private ClassBooking findBookingEntityForUpdate(Long id) {
        return bookingRepository.findForUpdateById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found: " + id));
    }
}
