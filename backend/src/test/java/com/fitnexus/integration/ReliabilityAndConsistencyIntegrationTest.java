package com.fitnexus.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fitnexus.attendance.AttendanceDtos.BookingResponse;
import com.fitnexus.attendance.AttendanceDtos.CreateBookingRequest;
import com.fitnexus.attendance.AttendanceDtos.RecordAttendanceRequest;
import com.fitnexus.attendance.AttendanceService;
import com.fitnexus.attendance.AttendanceType;
import com.fitnexus.classmanagement.ClassCategory;
import com.fitnexus.classmanagement.ClassDiscipline;
import com.fitnexus.classmanagement.ClassManagementDtos.ClassResponse;
import com.fitnexus.classmanagement.ClassManagementDtos.CreateClassRequest;
import com.fitnexus.classmanagement.ClassManagementDtos.CreateScheduleRequest;
import com.fitnexus.classmanagement.ClassManagementDtos.ScheduleResponse;
import com.fitnexus.classmanagement.ClassManagementService;
import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.consistency.ConsistencyCheckService;
import com.fitnexus.consistency.ConsistencyModels.ConsistencyReport;
import com.fitnexus.consistency.ConsistencyModels.DomainCheckResult;
import com.fitnexus.location.LocationDtos.CreateLocationRequest;
import com.fitnexus.location.LocationDtos.LocationResponse;
import com.fitnexus.location.LocationService;
import com.fitnexus.location.StudioType;
import com.fitnexus.member.MemberDtos.MemberResponse;
import com.fitnexus.member.MemberDtos.RegisterMemberRequest;
import com.fitnexus.member.MemberService;
import com.fitnexus.membership.MembershipDtos.AssignMembershipRequest;
import com.fitnexus.membership.MembershipDtos.CancelMembershipRequest;
import com.fitnexus.membership.MembershipDtos.CreatePlanRequest;
import com.fitnexus.membership.MembershipDtos.PlanResponse;
import com.fitnexus.membership.MembershipDtos.SubscriptionResponse;
import com.fitnexus.membership.MembershipService;
import com.fitnexus.membership.PlanCategory;
import com.fitnexus.monitoring.SyncHealthIndicator;
import com.fitnexus.payment.PaymentDtos.PaymentResponse;
import com.fitnexus.payment.PaymentDtos.RecordPaymentRequest;
import com.fitnexus.payment.PaymentDtos.RecordRefundRequest;
import com.fitnexus.payment.PaymentMode;
import com.fitnexus.payment.PaymentService;
import com.fitnexus.payment.PaymentStatus;
import com.fitnexus.payment.RefundStatus;
import com.fitnexus.synchronization.EtlModels.SyncExecutionReport;
import com.fitnexus.synchronization.EtlPipelineName;
import com.fitnexus.synchronization.EtlSynchronizationService;
import com.fitnexus.synchronization.ReportingMetadataRepository;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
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
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Automated Phase 3 Consistency (Task 3.1) and ETL Reliability (Task 3.2) verification suite.
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "FITNEXUS_TEST_TX_DB_PASSWORD", matches = ".+")
class ReliabilityAndConsistencyIntegrationTest {

    @Autowired
    @Qualifier("transactionalJdbcTemplate")
    private JdbcTemplate txJdbc;

    @Autowired
    @Qualifier("reportingJdbcTemplate")
    private JdbcTemplate rptJdbc;

    @Autowired
    @Qualifier("reportingTransactionManager")
    private PlatformTransactionManager rptTxManager;

    @Autowired
    private LocationService locationService;

    @Autowired
    private MemberService memberService;

    @Autowired
    private MembershipService membershipService;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private ClassManagementService classManagementService;

    @Autowired
    private AttendanceService attendanceService;

    @Autowired
    private EtlSynchronizationService etlService;

    @Autowired
    private ConsistencyCheckService consistencyService;

    @Autowired
    private ReportingMetadataRepository metadataRepository;

    @Autowired
    private SyncHealthIndicator syncHealthIndicator;

    private LocalDate todayIst;
    private Long locationId;
    private Long memberId;
    private Long member2Id;
    private Long planId;
    private Long subscriptionId;
    private Long paymentId;
    private Long fitnessClassId;
    private Long scheduleId;
    private Long bookingId;

    @BeforeEach
    void resetAndSeedBaselineData() {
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

        Instant now = Instant.now();
        todayIst = IndiaTimeUtils.toIstDate(now);

        LocationResponse loc = locationService.createLocation(new CreateLocationRequest(
                "REL-BLR-01", "FITNEXUS Reliability Studio", StudioType.HYBRID,
                "Bengaluru", "Karnataka", "560038", 60
        ));
        locationId = loc.id();

        MemberResponse m1 = memberService.registerMember(new RegisterMemberRequest(
                locationId, "REL-M-001", "Ananya Rao", "ananya.rao@fitnexus.in",
                "+919800010001", "FEMALE", LocalDate.of(1995, 3, 10), todayIst
        ));
        memberId = m1.id();

        MemberResponse m2 = memberService.registerMember(new RegisterMemberRequest(
                locationId, "REL-M-002", "Rohan Verma", "rohan.verma@fitnexus.in",
                "+919800010002", "MALE", LocalDate.of(1992, 8, 22), todayIst
        ));
        member2Id = m2.id();

        PlanResponse plan = membershipService.createPlan(new CreatePlanRequest(
                null, "REL-PRO", "Reliability Annual", PlanCategory.ALL_ACCESS,
                365, new BigDecimal("18000.00"), new BigDecimal("18.00")
        ));
        planId = plan.id();

        SubscriptionResponse sub = membershipService.assignMembership(new AssignMembershipRequest(
                memberId, planId, locationId, todayIst, true, new BigDecimal("18000.00")
        ));
        subscriptionId = sub.id();

        PaymentResponse pay = paymentService.recordPayment(new RecordPaymentRequest(
                subscriptionId, "REL-PAY-001",
                new BigDecimal("18000.00"), new BigDecimal("2745.76"), BigDecimal.ZERO,
                PaymentMode.UPI, PaymentStatus.CAPTURED, now
        ));
        paymentId = pay.id();

        ClassResponse cls = classManagementService.createClass(new CreateClassRequest(
                locationId, "REL-YOG-01", "Evening Hatha", ClassCategory.YOGA,
                ClassDiscipline.HATHA_YOGA, 60, 20
        ));
        fitnessClassId = cls.id();

        ScheduleResponse sched = classManagementService.createSchedule(new CreateScheduleRequest(
                fitnessClassId, "Shanti Studio", "Acharya Anjali",
                now.minus(1, ChronoUnit.HOURS), now, 20
        ));
        scheduleId = sched.id();

        BookingResponse b1 = attendanceService.createBooking(new CreateBookingRequest(scheduleId, memberId));
        bookingId = b1.id();
        attendanceService.createBooking(new CreateBookingRequest(scheduleId, member2Id));
        attendanceService.recordAttendance(new RecordAttendanceRequest(
                memberId, locationId, scheduleId, AttendanceType.CLASS_SESSION, now
        ));

        SyncExecutionReport initial = etlService.runAllPipelines();
        assertThat(initial.lockAcquired()).isTrue();
        assertThat(initial.pipelines()).allMatch(p -> !"FAILED".equals(p.status()));
    }

    @Test
    void task31_consistencyDetectsCorruptionsMissingRowsAndAutoHealsIdempotently() {
        // Case 1: Healthy data passes all 4 domains
        ConsistencyReport healthy = consistencyService.runCheck(todayIst, todayIst, false);
        assertThat(healthy.overallHealthy()).isTrue();
        assertThat(healthy.domainResults()).extracting(DomainCheckResult::domainName)
                .containsExactly("REVENUE", "MEMBERSHIP_STATUS", "MEMBERSHIP_LIFECYCLE", "BOOKINGS_AND_ATTENDANCE");

        // Case 2: Corrupt monetary totals (daily + monthly)
        rptJdbc.update(
                "UPDATE daily_revenue_summary SET gross_revenue_inr = 500.00, net_revenue_inr = 500.00 "
                        + "WHERE metric_date = ? AND location_id = ?",
                todayIst, locationId
        );
        rptJdbc.update(
                "UPDATE location_revenue_summary SET net_revenue_inr = 500.00 WHERE location_id = ?",
                locationId
        );

        // Case 3: Missing reporting rows (delete lifecycle and attendance rows)
        rptJdbc.update("DELETE FROM membership_lifecycle_metrics WHERE metric_date = ? AND location_id = ?",
                todayIst, locationId);
        rptJdbc.update("DELETE FROM class_attendance_summary WHERE metric_date = ? AND location_id = ?",
                todayIst, locationId);

        ConsistencyReport drift = consistencyService.runCheck(todayIst, todayIst, false);
        assertThat(drift.overallHealthy()).isFalse();
        assertThat(drift.domainResults().stream().filter(DomainCheckResult::driftDetected)
                .map(DomainCheckResult::domainName))
                .contains("REVENUE", "MEMBERSHIP_LIFECYCLE", "BOOKINGS_AND_ATTENDANCE");

        // Case 4 & 6: Auto-heal restores exact OLTP truth
        ConsistencyReport healed = consistencyService.runCheck(todayIst, todayIst, true);
        assertThat(healed.overallHealthy()).isTrue();
        assertThat(healed.domainResults().stream()
                .filter(d -> List.of("REVENUE", "MEMBERSHIP_LIFECYCLE", "BOOKINGS_AND_ATTENDANCE").contains(d.domainName()))
                .allMatch(d -> "AUTO_HEALED".equals(d.remediationStatus())))
                .isTrue();

        // Case 4b: Corrupt attendance pending/attended counts directly and heal
        rptJdbc.update(
                "UPDATE class_attendance_summary SET attended_count = 99, pending_bookings = 0 "
                        + "WHERE metric_date = ? AND location_id = ?",
                todayIst, locationId
        );
        ConsistencyReport attDrift = consistencyService.runCheck(todayIst, todayIst, false);
        assertThat(attDrift.overallHealthy()).isFalse();
        ConsistencyReport attHealed = consistencyService.runCheck(todayIst, todayIst, true);
        assertThat(attHealed.overallHealthy()).isTrue();

        Map<String, Object> attRow = rptJdbc.queryForMap(
                "SELECT total_bookings, attended_count, pending_bookings FROM class_attendance_summary "
                        + "WHERE metric_date = ? AND location_id = ?",
                todayIst, locationId
        );
        assertThat(((Number) attRow.get("total_bookings")).intValue()).isEqualTo(2);
        assertThat(((Number) attRow.get("attended_count")).intValue()).isEqualTo(1);
        assertThat(((Number) attRow.get("pending_bookings")).intValue()).isEqualTo(1);

        // Case 5: Repeated consistency checks remain idempotent and healthy
        ConsistencyReport repeat = consistencyService.runCheck(todayIst, todayIst, true);
        assertThat(repeat.overallHealthy()).isTrue();
        assertThat(repeat.domainResults()).allMatch(d -> "NONE".equals(d.remediationStatus()));
    }

    @Test
    void task32_repeatedSyncAndUpdatedSourceRecordsAreIdempotent() {
        // Scenario 2: Repeated runs within lookback window do not double count
        SyncExecutionReport repeat = etlService.runAllPipelines();
        assertThat(repeat.lockAcquired()).isTrue();
        assertThat(consistencyService.runCheck(todayIst, todayIst, false).overallHealthy()).isTrue();

        // Scenario 7: Updated source records (refund -> PARTIALLY_REFUNDED, cancel subscription, mark booking attended)
        paymentService.recordRefund(new RecordRefundRequest(
                paymentId, "REL-RFD-001", new BigDecimal("3000.00"),
                "Partial adjustment", RefundStatus.PROCESSED, Instant.now()
        ));
        membershipService.cancelMembership(subscriptionId, new CancelMembershipRequest("Relocated"));
        attendanceService.recordAttendance(new RecordAttendanceRequest(
                member2Id, locationId, scheduleId, AttendanceType.CLASS_SESSION, Instant.now()
        ));

        SyncExecutionReport afterUpdates = etlService.runAllPipelines();
        assertThat(afterUpdates.lockAcquired()).isTrue();
        assertThat(afterUpdates.pipelines()).allMatch(p -> !"FAILED".equals(p.status()));

        BigDecimal netRev = rptJdbc.queryForObject(
                "SELECT net_revenue_inr FROM daily_revenue_summary WHERE metric_date = ? AND location_id = ?",
                BigDecimal.class, todayIst, locationId
        );
        assertThat(netRev).isEqualByComparingTo("15000.00");

        Map<String, Object> attRow = rptJdbc.queryForMap(
                "SELECT attended_count, pending_bookings FROM class_attendance_summary "
                        + "WHERE metric_date = ? AND location_id = ?",
                todayIst, locationId
        );
        assertThat(((Number) attRow.get("attended_count")).intValue()).isEqualTo(2);
        assertThat(((Number) attRow.get("pending_bookings")).intValue()).isEqualTo(0);

        Integer cancels = rptJdbc.queryForObject(
                "SELECT cancellations_count FROM membership_lifecycle_metrics WHERE metric_date = ? AND location_id = ?",
                Integer.class, todayIst, locationId
        );
        assertThat(cancels).isEqualTo(1);
        assertThat(consistencyService.runCheck(todayIst, todayIst, false).overallHealthy()).isTrue();
    }

    @Test
    void task32_lateArrivingBackdatedRecordAndRestartRecoveryAreAccurate() {
        // Scenario 9: Late-arriving past-dated payment inserted with current updated_at
        LocalDate pastDate = todayIst.minusDays(25);
        Instant pastInstant = pastDate.atTime(14, 0).atZone(IndiaTimeUtils.IST_ZONE_ID).toInstant();
        paymentService.recordPayment(new RecordPaymentRequest(
                subscriptionId, "REL-PAY-LATE",
                new BigDecimal("4500.00"), new BigDecimal("686.44"), BigDecimal.ZERO,
                PaymentMode.CARD, PaymentStatus.CAPTURED, pastInstant
        ));

        SyncExecutionReport sync = etlService.runAllPipelines();
        assertThat(sync.lockAcquired()).isTrue();

        BigDecimal pastNet = rptJdbc.queryForObject(
                "SELECT net_revenue_inr FROM daily_revenue_summary WHERE metric_date = ? AND location_id = ?",
                BigDecimal.class, pastDate, locationId
        );
        assertThat(pastNet).isEqualByComparingTo("4500.00");
        assertThat(consistencyService.runCheck(pastDate, todayIst, false).overallHealthy()).isTrue();

        // Scenario 5: Restart simulation (watermark left behind after crash + row inserted right after old watermark)
        rptJdbc.update(
                "UPDATE etl_sync_checkpoint SET last_watermark_ts = NOW() - INTERVAL '10 minutes', "
                        + "last_watermark_id = 0 WHERE pipeline_name = 'REVENUE_PAYMENTS'"
        );
        rptJdbc.update("DELETE FROM daily_revenue_summary WHERE metric_date = ? AND location_id = ?",
                pastDate, locationId);

        SyncExecutionReport recovered = etlService.runAllPipelines();
        assertThat(recovered.lockAcquired()).isTrue();
        BigDecimal recoveredNet = rptJdbc.queryForObject(
                "SELECT net_revenue_inr FROM daily_revenue_summary WHERE metric_date = ? AND location_id = ?",
                BigDecimal.class, pastDate, locationId
        );
        assertThat(recoveredNet).isEqualByComparingTo("4500.00");
    }

    @Test
    void task32_bucketMoveReconcilesOldAndNewBucketsViaConsistencyAutoHeal() {
        // Scenario 8: A schedule & its bookings move from todayIst to tomorrowIst.
        // Keyset ETL sees only the after-image (tomorrowIst); ConsistencyCheckService detects & deletes the orphan todayIst bucket!
        LocalDate newDate = todayIst.plusDays(1);
        Timestamp newStart = Timestamp.from(Instant.now().plus(23, ChronoUnit.HOURS));
        Timestamp newEnd = Timestamp.from(Instant.now().plus(24, ChronoUnit.HOURS));

        txJdbc.update(
                "UPDATE class_schedules SET session_date_ist = ?, start_time_ist = ?, end_time_ist = ?, updated_at = NOW() "
                        + "WHERE id = ?",
                Date.valueOf(newDate), newStart, newEnd, scheduleId
        );
        txJdbc.update(
                "UPDATE class_bookings SET business_date_ist = ?, updated_at = NOW() WHERE schedule_id = ?",
                Date.valueOf(newDate), scheduleId
        );
        txJdbc.update(
                "UPDATE attendance_records SET business_date_ist = ?, updated_at = NOW() WHERE schedule_id = ?",
                Date.valueOf(newDate), scheduleId
        );

        etlService.runAllPipelines();

        // New bucket has the moved schedule/bookings
        Integer newCount = rptJdbc.queryForObject(
                "SELECT total_bookings FROM class_attendance_summary WHERE metric_date = ? AND location_id = ?",
                Integer.class, newDate, locationId
        );
        assertThat(newCount).isEqualTo(2);

        // Old bucket still has stale row until consistency check runs
        ConsistencyReport drift = consistencyService.runCheck(todayIst, newDate, false);
        assertThat(drift.overallHealthy()).isFalse();

        // Consistency auto-heal deletes the orphaned todayIst summary row cleanly!
        ConsistencyReport healed = consistencyService.runCheck(todayIst, newDate, true);
        assertThat(healed.overallHealthy()).isTrue();
        Integer oldRowsRemaining = rptJdbc.queryForObject(
                "SELECT COUNT(*) FROM class_attendance_summary WHERE metric_date = ? AND location_id = ?",
                Integer.class, todayIst, locationId
        );
        assertThat(oldRowsRemaining).isZero();
    }

    @Test
    void task32_concurrentTriggersAndAdvisoryLocksPreventDoubleProcessing() throws Exception {
        // Scenario 6a: Concurrent EtlSynchronizationService.runAllPipelines() invocations
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<SyncExecutionReport>> tasks = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            tasks.add(() -> {
                ready.countDown();
                start.await();
                return etlService.runAllPipelines();
            });
        }

        List<Future<SyncExecutionReport>> futures = new ArrayList<>();
        for (Callable<SyncExecutionReport> t : tasks) {
            futures.add(pool.submit(t));
        }
        ready.await();
        start.countDown();

        int acquired = 0;
        int skipped = 0;
        for (Future<SyncExecutionReport> f : futures) {
            SyncExecutionReport rep = f.get();
            if (rep.lockAcquired()) {
                acquired++;
                assertThat(rep.pipelines()).allMatch(p -> !"FAILED".equals(p.status()));
            } else {
                skipped++;
            }
        }
        pool.shutdownNow();

        assertThat(acquired).isGreaterThanOrEqualTo(1);
        assertThat(acquired + skipped).isEqualTo(threads);

        // Scenario 6b: PostgreSQL transaction-scoped advisory lock blocks second session on same pipeline
        TransactionTemplate tx1 = new TransactionTemplate(rptTxManager);
        TransactionTemplate tx2 = new TransactionTemplate(rptTxManager);
        tx2.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx1.executeWithoutResult(status -> {
            assertThat(metadataRepository.tryAcquirePipelineAdvisoryLock(EtlPipelineName.REVENUE_PAYMENTS)).isTrue();
            Boolean secondLock = tx2.execute(
                    s2 -> metadataRepository.tryAcquirePipelineAdvisoryLock(EtlPipelineName.REVENUE_PAYMENTS));
            assertThat(secondLock).isFalse();
        });

        assertThat(syncHealthIndicator.health().getStatus()).isEqualTo(Status.UP);
        assertThat(consistencyService.runCheck(todayIst, todayIst, false).overallHealthy()).isTrue();
    }
}
