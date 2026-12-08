package com.fitnexus.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fitnexus.attendance.AttendanceDtos.AttendanceResponse;
import com.fitnexus.attendance.AttendanceDtos.BookingResponse;
import com.fitnexus.attendance.AttendanceDtos.CreateBookingRequest;
import com.fitnexus.attendance.AttendanceDtos.RecordAttendanceRequest;
import com.fitnexus.attendance.AttendanceService;
import com.fitnexus.attendance.AttendanceStatus;
import com.fitnexus.attendance.AttendanceType;
import com.fitnexus.attendance.BookingStatus;
import com.fitnexus.classmanagement.ClassCategory;
import com.fitnexus.classmanagement.ClassDiscipline;
import com.fitnexus.classmanagement.ClassManagementDtos.ClassResponse;
import com.fitnexus.classmanagement.ClassManagementDtos.CreateClassRequest;
import com.fitnexus.classmanagement.ClassManagementDtos.CreateScheduleRequest;
import com.fitnexus.classmanagement.ClassManagementDtos.ScheduleResponse;
import com.fitnexus.classmanagement.ClassManagementService;
import com.fitnexus.classmanagement.ScheduleStatus;
import com.fitnexus.common.exception.BusinessRuleException;
import com.fitnexus.common.exception.DuplicateResourceException;
import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.consistency.ConsistencyCheckService;
import com.fitnexus.consistency.ConsistencyModels.ConsistencyReport;
import com.fitnexus.location.LocationDtos.CreateLocationRequest;
import com.fitnexus.location.LocationDtos.LocationResponse;
import com.fitnexus.location.LocationService;
import com.fitnexus.location.StudioType;
import com.fitnexus.member.MemberDtos.MemberResponse;
import com.fitnexus.member.MemberDtos.RegisterMemberRequest;
import com.fitnexus.member.MemberService;
import com.fitnexus.synchronization.EtlModels.SyncExecutionReport;
import com.fitnexus.synchronization.EtlSynchronizationService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * PostgreSQL integration tests verifying FITNEXUS Option A attendance business rules:
 * - GYM_FLOOR walk-ins succeed without bookings
 * - CLASS_SESSION check-ins strictly require an existing BOOKED booking
 * - Concurrent duplicate check-ins and concurrent over-capacity bookings are safely prevented
 * - ETL and ConsistencyCheckService reconcile cleanly
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "FITNEXUS_TEST_TX_DB_PASSWORD", matches = ".+")
class AttendanceOptionAIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    @Qualifier("transactionalJdbcTemplate")
    private JdbcTemplate txJdbc;

    @Autowired
    @Qualifier("reportingJdbcTemplate")
    private JdbcTemplate rptJdbc;

    @Autowired
    private LocationService locationService;

    @Autowired
    private MemberService memberService;

    @Autowired
    private ClassManagementService classManagementService;

    @Autowired
    private AttendanceService attendanceService;

    @Autowired
    private EtlSynchronizationService etlService;

    @Autowired
    private ConsistencyCheckService consistencyService;

    private Instant now;
    private LocalDate todayIst;
    private Long locationId;
    private Long member1Id;
    private Long member2Id;
    private Long member3Id;
    private Long member4Id;
    private Long fitnessClassId;
    private Long scheduleId;

    @BeforeEach
    void resetAndSeed() {
        txJdbc.execute("""
                TRUNCATE TABLE attendance_records, class_bookings, class_schedules, fitness_classes,
                               refunds, payments, member_subscriptions, membership_plans, members, locations
                RESTART IDENTITY CASCADE
                """);
        rptJdbc.execute("""
                TRUNCATE TABLE consistency_check_log, etl_failed_batches, etl_sync_run_log,
                               studio_utilization_summary, class_attendance_summary,
                               membership_lifecycle_metrics, membership_summary,
                               location_revenue_summary, daily_revenue_summary,
                               dim_fitness_class, dim_membership_plan, dim_location
                RESTART IDENTITY CASCADE
                """);
        rptJdbc.update("""
                UPDATE etl_sync_checkpoint
                SET last_watermark_ts = '1970-01-01T00:00:00Z',
                    last_watermark_id = 0,
                    last_run_status = 'NEVER_RUN',
                    updated_at = NOW()
                """);

        now = Instant.now();
        todayIst = IndiaTimeUtils.toIstDate(now);

        LocationResponse loc = locationService.createLocation(new CreateLocationRequest(
                "OPTA-BLR-01", "FITNEXUS Option-A Studio", StudioType.HYBRID,
                "Bengaluru", "Karnataka", "560001", 50
        ));
        locationId = loc.id();

        member1Id = registerMember("OPTA-M-01", "Kavya Iyer", "kavya@fitnexus.in", "+919811100001");
        member2Id = registerMember("OPTA-M-02", "Arjun Mehta", "arjun@fitnexus.in", "+919811100002");
        member3Id = registerMember("OPTA-M-03", "Neha Kulkarni", "neha@fitnexus.in", "+919811100003");
        member4Id = registerMember("OPTA-M-04", "Vikram Singh", "vikram@fitnexus.in", "+919811100004");

        ClassResponse cls = classManagementService.createClass(new CreateClassRequest(
                locationId, "OPTA-YOG-01", "Power Vinyasa", ClassCategory.YOGA,
                ClassDiscipline.VINYASA_YOGA, 60, 10
        ));
        fitnessClassId = cls.id();

        ScheduleResponse sched = classManagementService.createSchedule(new CreateScheduleRequest(
                fitnessClassId, "Studio 1", "Coach Priya",
                now.minus(30, ChronoUnit.MINUTES), now.plus(30, ChronoUnit.MINUTES), 10
        ));
        scheduleId = sched.id();
    }

    private Long registerMember(String code, String name, String email, String phone) {
        MemberResponse m = memberService.registerMember(new RegisterMemberRequest(
                locationId, code, name, email, phone, "FEMALE",
                LocalDate.of(1995, 1, 15), todayIst
        ));
        return m.id();
    }

    @Test
    void gymFloorWalkInWithoutBookingSucceeds() throws Exception {
        RecordAttendanceRequest request = new RecordAttendanceRequest(
                member1Id, locationId, null, AttendanceType.GYM_FLOOR, now
        );

        mockMvc.perform(post("/api/v1/operations/attendance/check-ins")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.attendanceType").value("GYM_FLOOR"))
                .andExpect(jsonPath("$.data.attendanceStatus").value("CHECKED_IN"))
                .andExpect(jsonPath("$.data.scheduleId").isEmpty());

        Integer bookings = txJdbc.queryForObject("SELECT COUNT(*) FROM class_bookings", Integer.class);
        assertThat(bookings).isZero();

        SyncExecutionReport sync = etlService.runAllPipelines();
        assertThat(sync.lockAcquired()).isTrue();
        assertThat(sync.pipelines()).allMatch(p -> !"FAILED".equals(p.status()));

        Integer floorCheckins = rptJdbc.queryForObject(
                "SELECT gym_floor_checkins FROM studio_utilization_summary WHERE metric_date = ? AND location_id = ?",
                Integer.class, todayIst, locationId
        );
        assertThat(floorCheckins).isEqualTo(1);

        ConsistencyReport report = consistencyService.runCheck(todayIst, todayIst, false);
        assertThat(report.overallHealthy()).isTrue();
    }

    @Test
    void classSessionCheckInWithoutBookingFails() throws Exception {
        RecordAttendanceRequest request = new RecordAttendanceRequest(
                member1Id, locationId, scheduleId, AttendanceType.CLASS_SESSION, now
        );

        mockMvc.perform(post("/api/v1/operations/attendance/check-ins")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value("BUSINESS_RULE_VIOLATION"));

        Integer attCount = txJdbc.queryForObject("SELECT COUNT(*) FROM attendance_records", Integer.class);
        Integer bookingCount = txJdbc.queryForObject("SELECT COUNT(*) FROM class_bookings", Integer.class);
        assertThat(attCount).isZero();
        assertThat(bookingCount).isZero();
    }

    @Test
    void classSessionCheckInWithBookedBookingSucceedsAndUpdatesBookingToAttended() throws Exception {
        BookingResponse booking = attendanceService.createBooking(new CreateBookingRequest(scheduleId, member1Id));
        assertThat(booking.bookingStatus()).isEqualTo(BookingStatus.BOOKED);

        RecordAttendanceRequest request = new RecordAttendanceRequest(
                member1Id, locationId, scheduleId, AttendanceType.CLASS_SESSION, now
        );

        mockMvc.perform(post("/api/v1/operations/attendance/check-ins")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.attendanceType").value("CLASS_SESSION"))
                .andExpect(jsonPath("$.data.attendanceStatus").value("CHECKED_IN"))
                .andExpect(jsonPath("$.data.scheduleId").value(scheduleId));

        String statusAfter = txJdbc.queryForObject(
                "SELECT booking_status FROM class_bookings WHERE id = ?", String.class, booking.id());
        assertThat(statusAfter).isEqualTo("ATTENDED");

        Integer attCount = txJdbc.queryForObject(
                "SELECT COUNT(*) FROM attendance_records WHERE member_id = ? AND schedule_id = ?",
                Integer.class, member1Id, scheduleId
        );
        assertThat(attCount).isEqualTo(1);
    }

    @Test
    void classSessionCheckInWithCancelledOrNoShowBookingFails() throws Exception {
        BookingResponse bCancelled = attendanceService.createBooking(new CreateBookingRequest(scheduleId, member1Id));
        attendanceService.cancelBooking(bCancelled.id());

        BookingResponse bNoShow = attendanceService.createBooking(new CreateBookingRequest(scheduleId, member2Id));
        attendanceService.markNoShow(bNoShow.id());

        RecordAttendanceRequest cancelledReq = new RecordAttendanceRequest(
                member1Id, locationId, scheduleId, AttendanceType.CLASS_SESSION, now
        );
        mockMvc.perform(post("/api/v1/operations/attendance/check-ins")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(cancelledReq)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value("BUSINESS_RULE_VIOLATION"));

        assertThatThrownBy(() -> attendanceService.recordAttendance(new RecordAttendanceRequest(
                member2Id, locationId, scheduleId, AttendanceType.CLASS_SESSION, now)))
                .isInstanceOf(BusinessRuleException.class);

        assertThat(txJdbc.queryForObject("SELECT booking_status FROM class_bookings WHERE id = ?",
                String.class, bCancelled.id())).isEqualTo("CANCELLED");
        assertThat(txJdbc.queryForObject("SELECT booking_status FROM class_bookings WHERE id = ?",
                String.class, bNoShow.id())).isEqualTo("NO_SHOW");
        assertThat(txJdbc.queryForObject("SELECT COUNT(*) FROM attendance_records", Integer.class)).isZero();
    }

    @Test
    void duplicateClassCheckInFails() throws Exception {
        attendanceService.createBooking(new CreateBookingRequest(scheduleId, member1Id));
        attendanceService.recordAttendance(new RecordAttendanceRequest(
                member1Id, locationId, scheduleId, AttendanceType.CLASS_SESSION, now
        ));

        RecordAttendanceRequest duplicate = new RecordAttendanceRequest(
                member1Id, locationId, scheduleId, AttendanceType.CLASS_SESSION, now.plusSeconds(10)
        );
        mockMvc.perform(post("/api/v1/operations/attendance/check-ins")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(duplicate)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"));

        Integer attCount = txJdbc.queryForObject(
                "SELECT COUNT(*) FROM attendance_records WHERE member_id = ? AND schedule_id = ?",
                Integer.class, member1Id, scheduleId
        );
        assertThat(attCount).isEqualTo(1);
    }

    @Test
    void cancelledScheduleCheckInFails() {
        BookingResponse booking = attendanceService.createBooking(new CreateBookingRequest(scheduleId, member1Id));
        classManagementService.updateScheduleStatus(scheduleId, ScheduleStatus.CANCELLED);

        assertThatThrownBy(() -> attendanceService.recordAttendance(new RecordAttendanceRequest(
                member1Id, locationId, scheduleId, AttendanceType.CLASS_SESSION, now)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("cancelled class schedule");

        assertThat(txJdbc.queryForObject("SELECT booking_status FROM class_bookings WHERE id = ?",
                String.class, booking.id())).isEqualTo("BOOKED");
        assertThat(txJdbc.queryForObject("SELECT COUNT(*) FROM attendance_records", Integer.class)).isZero();
    }

    @Test
    void concurrentDuplicateCheckInsAndConcurrentOverCapacityBookingsArePrevented() throws Exception {
        // Part A: Concurrent duplicate check-ins for same member & BOOKED booking
        BookingResponse booking = attendanceService.createBooking(new CreateBookingRequest(scheduleId, member1Id));
        int checkInThreads = 6;
        ExecutorService checkInPool = Executors.newFixedThreadPool(checkInThreads);
        CountDownLatch ready = new CountDownLatch(checkInThreads);
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<Boolean>> checkInTasks = new ArrayList<>();
        for (int i = 0; i < checkInThreads; i++) {
            checkInTasks.add(() -> {
                ready.countDown();
                start.await();
                try {
                    AttendanceResponse res = attendanceService.recordAttendance(new RecordAttendanceRequest(
                            member1Id, locationId, scheduleId, AttendanceType.CLASS_SESSION, now));
                    return res.attendanceStatus() == AttendanceStatus.CHECKED_IN;
                } catch (DuplicateResourceException | BusinessRuleException expected) {
                    return false;
                }
            });
        }
        List<Future<Boolean>> checkInFutures = new ArrayList<>();
        for (Callable<Boolean> task : checkInTasks) {
            checkInFutures.add(checkInPool.submit(task));
        }
        ready.await();
        start.countDown();

        int succeededCheckIns = 0;
        for (Future<Boolean> f : checkInFutures) {
            if (f.get()) {
                succeededCheckIns++;
            }
        }
        checkInPool.shutdownNow();

        assertThat(succeededCheckIns).isEqualTo(1);
        assertThat(txJdbc.queryForObject(
                "SELECT COUNT(*) FROM attendance_records WHERE member_id = ? AND schedule_id = ?",
                Integer.class, member1Id, scheduleId)).isEqualTo(1);
        assertThat(txJdbc.queryForObject("SELECT booking_status FROM class_bookings WHERE id = ?",
                String.class, booking.id())).isEqualTo("ATTENDED");

        // Part B: Concurrent bookings against maxCapacity = 1 schedule cannot exceed capacity
        ScheduleResponse tightSched = classManagementService.createSchedule(new CreateScheduleRequest(
                fitnessClassId, "Studio Tight", "Coach Priya",
                now.plus(2, ChronoUnit.HOURS), now.plus(3, ChronoUnit.HOURS), 1
        ));
        List<Long> candidates = List.of(member1Id, member2Id, member3Id, member4Id);
        ExecutorService bookPool = Executors.newFixedThreadPool(candidates.size());
        CountDownLatch bookReady = new CountDownLatch(candidates.size());
        CountDownLatch bookStart = new CountDownLatch(1);
        List<Future<Long>> bookFutures = new ArrayList<>();
        for (Long mId : candidates) {
            bookFutures.add(bookPool.submit(() -> {
                bookReady.countDown();
                bookStart.await();
                try {
                    BookingResponse br = attendanceService.createBooking(
                            new CreateBookingRequest(tightSched.id(), mId));
                    return br.memberId();
                } catch (BusinessRuleException full) {
                    return null;
                }
            }));
        }
        bookReady.await();
        bookStart.countDown();

        List<Long> winners = new ArrayList<>();
        for (Future<Long> f : bookFutures) {
            Long winnerId = f.get();
            if (winnerId != null) {
                winners.add(winnerId);
            }
        }
        bookPool.shutdownNow();

        assertThat(winners).hasSize(1);
        Long winnerId = winners.getFirst();
        attendanceService.recordAttendance(new RecordAttendanceRequest(
                winnerId, locationId, tightSched.id(), AttendanceType.CLASS_SESSION, now));
        for (Long loserId : candidates) {
            if (!loserId.equals(winnerId)) {
                assertThatThrownBy(() -> attendanceService.recordAttendance(new RecordAttendanceRequest(
                        loserId, locationId, tightSched.id(), AttendanceType.CLASS_SESSION, now)))
                        .isInstanceOf(BusinessRuleException.class);
            }
        }
        assertThat(txJdbc.queryForObject(
                "SELECT COUNT(*) FROM attendance_records WHERE schedule_id = ?",
                Integer.class, tightSched.id())).isEqualTo(1);
    }

    @Test
    void etlAndConsistencyReconciliationRemainHealthyAfterValidClassAndGymFloorOperations() {
        // 1 ATTENDED, 1 BOOKED (pending), 1 CANCELLED, 1 NO_SHOW, plus 1 GYM_FLOOR walk-in
        attendanceService.createBooking(new CreateBookingRequest(scheduleId, member1Id));
        attendanceService.recordAttendance(new RecordAttendanceRequest(
                member1Id, locationId, scheduleId, AttendanceType.CLASS_SESSION, now));

        attendanceService.createBooking(new CreateBookingRequest(scheduleId, member2Id));

        BookingResponse b3 = attendanceService.createBooking(new CreateBookingRequest(scheduleId, member3Id));
        attendanceService.cancelBooking(b3.id());

        BookingResponse b4 = attendanceService.createBooking(new CreateBookingRequest(scheduleId, member4Id));
        attendanceService.markNoShow(b4.id());

        attendanceService.recordAttendance(new RecordAttendanceRequest(
                member2Id, locationId, null, AttendanceType.GYM_FLOOR, now));

        SyncExecutionReport sync = etlService.runAllPipelines();
        assertThat(sync.lockAcquired()).isTrue();
        assertThat(sync.pipelines()).allMatch(p -> !"FAILED".equals(p.status()));

        Map<String, Object> classSummary = rptJdbc.queryForMap(
                "SELECT total_bookings, attended_count, cancelled_bookings, no_show_count, pending_bookings "
                        + "FROM class_attendance_summary WHERE metric_date = ? AND location_id = ? AND fitness_class_id = ?",
                todayIst, locationId, fitnessClassId
        );
        assertThat(((Number) classSummary.get("total_bookings")).intValue()).isEqualTo(4);
        assertThat(((Number) classSummary.get("attended_count")).intValue()).isEqualTo(1);
        assertThat(((Number) classSummary.get("cancelled_bookings")).intValue()).isEqualTo(1);
        assertThat(((Number) classSummary.get("no_show_count")).intValue()).isEqualTo(1);
        assertThat(((Number) classSummary.get("pending_bookings")).intValue()).isEqualTo(1);

        Map<String, Object> utilSummary = rptJdbc.queryForMap(
                "SELECT gym_floor_checkins, class_checkins FROM studio_utilization_summary "
                        + "WHERE metric_date = ? AND location_id = ?",
                todayIst, locationId
        );
        assertThat(((Number) utilSummary.get("gym_floor_checkins")).intValue()).isEqualTo(1);
        assertThat(((Number) utilSummary.get("class_checkins")).intValue()).isEqualTo(1);

        ConsistencyReport report = consistencyService.runCheck(todayIst, todayIst, false);
        assertThat(report.overallHealthy()).isTrue();
        assertThat(report.domainResults()).allSatisfy(d -> {
            assertThat(d.driftDetected()).isFalse();
            assertThat(d.remediationStatus()).isEqualTo("NONE");
        });
    }
}
